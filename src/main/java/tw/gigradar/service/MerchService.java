package tw.gigradar.service;

import static tw.gigradar.service.Errors.*;

import java.math.BigDecimal;
import java.security.SecureRandom;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tw.gigradar.dto.MerchDtos.OrderCreate;
import tw.gigradar.dto.MerchDtos.OrderItemRequest;
import tw.gigradar.dto.MerchDtos.OrderOut;
import tw.gigradar.dto.MerchDtos.ProductRequest;
import tw.gigradar.dto.ProductOut;
import tw.gigradar.model.*;
import tw.gigradar.model.enums.OrderStatus;
import tw.gigradar.model.enums.PaymentStatus;
import tw.gigradar.repository.*;
import tw.gigradar.security.AppUserDetails;

/**
 * 4.0 處理周邊預購。
 *
 * <pre>
 * 4.1 表演者上架商品
 * 4.2 觀眾預購：檢查庫存、鎖定單價、扣庫存、產生取貨碼 → 建立待付款交易（5.1）
 *     付款成功（5.3）後訂單變成 paid，才看得到取貨碼
 * 4.3 演出當天：表演者看取貨清單，輸入觀眾的取貨碼核銷（picked_up）
 * </pre>
 */
@Service
@Transactional
public class MerchService {

    /** 取貨碼字元：去掉容易看錯的 0 / O / 1 / I */
    private static final String CODE_CHARS = "ABCDEFGHJKLMNPQRSTUVWXYZ23456789";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final ProductRepository products;
    private final OrderRepository orders;
    private final EventRepository events;
    private final UserRepository users;
    private final TransactionRepository transactions;
    private final BillingService billing;
    private final Guard guard;

    public MerchService(ProductRepository products, OrderRepository orders, EventRepository events,
                        UserRepository users, TransactionRepository transactions, BillingService billing, Guard guard) {
        this.products = products;
        this.orders = orders;
        this.events = events;
        this.users = users;
        this.transactions = transactions;
        this.billing = billing;
        this.guard = guard;
    }

    // ---------- 4.1 商品 ----------

    @Transactional(readOnly = true)
    public List<ProductOut> myProducts(AppUserDetails me) {
        Performer performer = guard.myPerformer(me);
        return products.findByPerformerIdOrderByIdAsc(performer.getId()).stream().map(ProductOut::from).toList();
    }

    public ProductOut addProduct(AppUserDetails me, Integer performerId, ProductRequest req) {
        Performer performer = guard.myPerformer(me);
        if (!performer.getId().equals(performerId)) throw forbidden("只能上架自己的商品");
        Product product = new Product(performer, req.name().strip(), req.price(), req.stock());
        apply(product, req);
        return ProductOut.from(products.save(product));
    }

    public ProductOut updateProduct(AppUserDetails me, Integer productId, ProductRequest req) {
        Performer performer = guard.myPerformer(me);
        Product product = products.findById(productId)
                .filter(p -> p.getPerformer().getId().equals(performer.getId()))
                .orElseThrow(() -> notFound("找不到這個商品"));
        product.setName(req.name().strip());
        product.setPrice(req.price()); // 已下單的訂單存的是下單當時的單價，不受影響
        product.setStock(req.stock());
        apply(product, req);
        return ProductOut.from(product);
    }

    private static void apply(Product product, ProductRequest req) {
        product.setDescription(req.description() == null || req.description().isBlank() ? null : req.description().strip());
        product.setImageUrl(req.imageUrl() == null || req.imageUrl().isBlank() ? null : req.imageUrl().strip());
        if (req.active() != null) product.setActive(req.active());
    }

    // ---------- 4.2 預購 ----------

    public OrderOut createOrder(AppUserDetails me, OrderCreate req) {
        Event event = events.findById(req.eventId()).orElseThrow(() -> notFound("找不到取貨場次"));
        if (event.getEventDate().isBefore(LocalDate.now())) throw badRequest("這場演出已經結束，不能選為取貨場次");

        // 同一個商品選兩次就合併數量
        Map<Integer, Integer> quantities = new LinkedHashMap<>();
        for (OrderItemRequest item : req.items()) {
            quantities.merge(item.productId(), item.quantity(), Integer::sum);
        }

        Performer seller = null;
        BigDecimal total = BigDecimal.ZERO;
        Map<Product, Integer> lines = new LinkedHashMap<>();
        for (var entry : quantities.entrySet()) {
            Product product = products.findById(entry.getKey()).orElseThrow(() -> notFound("找不到商品"));
            int qty = entry.getValue();
            if (!product.isActive()) throw conflict("「" + product.getName() + "」已經下架了");
            if (seller != null && !seller.getId().equals(product.getPerformer().getId())) {
                throw badRequest("一張訂單只能買同一組表演者的商品");
            }
            seller = product.getPerformer();
            if (product.getStock() < qty) {
                throw conflict("「" + product.getName() + "」庫存不足（剩 " + product.getStock() + " 件）");
            }
            lines.put(product, qty);
            total = total.add(product.getPrice().multiply(BigDecimal.valueOf(qty)));
        }
        if (!event.getPerformers().contains(seller)) throw badRequest("取貨場次必須是這組表演者的演出");

        Order order = new Order(users.getReferenceById(me.getId()), seller, event, total);
        lines.forEach((product, qty) -> {
            order.getItems().add(new OrderItem(order, product, qty, product.getPrice())); // 鎖定下單當時的單價
            product.setStock(product.getStock() - qty);
        });
        order.setPickupCode(newPickupCode());
        orders.save(order);
        return OrderOut.from(order, billing.chargeOrder(order));
    }

    @Transactional(readOnly = true)
    public List<OrderOut> myOrders(AppUserDetails me) {
        return orders.findByUserIdOrderByCreatedAtDescIdDesc(me.getId()).stream().map(this::toOut).toList();
    }

    /** 未付款的訂單可以取消，庫存補回去。 */
    public OrderOut cancelOrder(AppUserDetails me, Integer orderId) {
        Order order = orders.findById(orderId)
                .filter(o -> o.getUser().getId().equals(me.getId()))
                .orElseThrow(() -> notFound("找不到這筆訂單"));
        if (order.getStatus() != OrderStatus.pending_payment) throw conflict("只有尚未付款的訂單可以取消");
        order.getItems().forEach(i -> i.getProduct().setStock(i.getProduct().getStock() + i.getQuantity()));
        order.setStatus(OrderStatus.cancelled);
        transactions.findByOrderId(order.getId()).ifPresent(t -> t.setPaymentStatus(PaymentStatus.failed));
        return toOut(order);
    }

    // ---------- 4.3 取貨 ----------

    @Transactional(readOnly = true)
    public List<OrderOut> pickupList(AppUserDetails me, Integer eventId) {
        Performer performer = guard.myPerformer(me);
        Event event = events.findById(eventId).orElseThrow(() -> notFound("找不到這場演出"));
        if (!event.getPerformers().contains(performer)) throw forbidden("這不是你的演出");
        return orders.findByEventIdAndPerformerIdAndStatusInOrderByIdAsc(eventId, performer.getId(),
                        List.of(OrderStatus.paid, OrderStatus.picked_up))
                .stream().map(this::toOut).toList();
    }

    public OrderOut pickup(AppUserDetails me, String code) {
        Performer performer = guard.myPerformer(me);
        Order order = orders.findByPickupCode(code.strip().toUpperCase())
                .filter(o -> o.getPerformer().getId().equals(performer.getId()))
                .orElseThrow(() -> notFound("查無此取貨碼"));
        if (order.getStatus() == OrderStatus.picked_up) throw conflict("這筆訂單已經取貨過了");
        if (order.getStatus() != OrderStatus.paid) throw conflict("這筆訂單還沒付款，不能取貨");
        order.setStatus(OrderStatus.picked_up);
        order.setPickedUpAt(LocalDateTime.now());
        return toOut(order);
    }

    private OrderOut toOut(Order order) {
        return OrderOut.from(order, transactions.findByOrderId(order.getId()).orElse(null));
    }

    private String newPickupCode() {
        String code;
        do {
            StringBuilder sb = new StringBuilder(8);
            for (int i = 0; i < 8; i++) sb.append(CODE_CHARS.charAt(RANDOM.nextInt(CODE_CHARS.length())));
            code = sb.toString();
        } while (orders.existsByPickupCode(code));
        return code;
    }
}
