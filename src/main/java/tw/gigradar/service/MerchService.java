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
import tw.gigradar.dto.MerchDtos.ProductOptionRequest;
import tw.gigradar.dto.MerchDtos.ProductRequest;
import tw.gigradar.dto.MerchDtos.ShippingStatusRequest;
import tw.gigradar.dto.MerchSalesOut;
import tw.gigradar.dto.MerchSalesOut.ProductSales;
import tw.gigradar.dto.MerchSalesOut.RecentOrder;
import tw.gigradar.dto.ProductOut;
import tw.gigradar.model.*;
import tw.gigradar.model.enums.DeliveryMethod;
import tw.gigradar.model.enums.Fulfillment;
import tw.gigradar.model.enums.OrderStatus;
import tw.gigradar.model.enums.PaymentMethod;
import tw.gigradar.model.enums.PaymentStatus;
import tw.gigradar.model.enums.ShippingStatus;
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

    private static final BigDecimal HOME_DELIVERY_FEE = BigDecimal.valueOf(80);
    private static final BigDecimal CONVENIENCE_STORE_FEE = BigDecimal.valueOf(60);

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
    private final NotifyService notifications;

    /** 改庫存前用來鎖住商品那一列，避免同時下單互相蓋掉數量（超賣）。 */
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    public MerchService(ProductRepository products, OrderRepository orders, EventRepository events,
                        UserRepository users, TransactionRepository transactions, BillingService billing, Guard guard,
                        NotifyService notifications) {
        this.products = products;
        this.orders = orders;
        this.events = events;
        this.users = users;
        this.transactions = transactions;
        this.billing = billing;
        this.guard = guard;
        this.notifications = notifications;
    }

    // ---------- 4.1 商品 ----------

    @Transactional(readOnly = true)
    public List<ProductOut> myProducts(AppUserDetails me) {
        Performer performer = guard.myPerformer(me);
        return products.findByPerformerIdOrderByIdAsc(performer.getId()).stream().map(ProductOut::from).toList();
    }

    @Transactional(readOnly = true)
    public MerchSalesOut mySales(AppUserDetails me) {
        Performer performer = guard.myPerformer(me);
        List<Product> myProducts = products.findByPerformerIdOrderByIdAsc(performer.getId());
        List<Order> myOrders = orders.findByPerformerIdOrderByCreatedAtDescIdDesc(performer.getId());
        Map<Integer, long[]> totalsByProduct = new LinkedHashMap<>();
        Map<Integer, BigDecimal> salesByProduct = new LinkedHashMap<>();
        myProducts.forEach(product -> {
            totalsByProduct.put(product.getId(), new long[1]);
            salesByProduct.put(product.getId(), BigDecimal.ZERO);
        });

        long paidOrderCount = 0;
        long pickedUpOrderCount = 0;
        long itemsSold = 0;
        BigDecimal grossSales = BigDecimal.ZERO;
        for (Order order : myOrders) {
            if (order.getStatus() != OrderStatus.paid && order.getStatus() != OrderStatus.picked_up) continue;
            paidOrderCount++;
            if (order.getStatus() == OrderStatus.picked_up) pickedUpOrderCount++;
            grossSales = grossSales.add(order.getTotalAmount());
            for (OrderItem item : order.getItems()) {
                Integer productId = item.getProduct().getId();
                if (!totalsByProduct.containsKey(productId)) continue;
                long quantity = item.getQuantity();
                itemsSold += quantity;
                totalsByProduct.get(productId)[0] += quantity;
                salesByProduct.put(productId, salesByProduct.get(productId).add(
                        item.getUnitPrice().multiply(BigDecimal.valueOf(quantity))));
            }
        }

        List<ProductSales> productSales = myProducts.stream().map(product -> new ProductSales(
                product.getId(), product.getName(), product.getStock(), product.isActive(),
                totalsByProduct.get(product.getId())[0], salesByProduct.get(product.getId()))).toList();
        List<RecentOrder> recentOrders = myOrders.stream().limit(20).map(order -> new RecentOrder(
                order.getId(), order.getUser().getDisplayName(), order.getStatus().name(), order.getTotalAmount(),
                order.getCreatedAt(), order.getEvent() != null ? order.getEvent().getTitle() : null,
            order.getItems().stream().map(item -> item.getProduct().getName()
                    + (item.getOptionName() == null ? "" : "（" + item.getOptionName() + "）")
                    + " × " + item.getQuantity()).toList(),
            order.getFulfillment().name(), order.getDeliveryMethod(),
            order.getShippingFee() == null ? BigDecimal.ZERO : order.getShippingFee(),
            order.getShippingStatus(), order.getRecipientName(), order.getRecipientPhone(), order.getStoreProvider(),
            order.getShippingAddress(), order.getStoreName(), order.getStoreAddress(), order.getPaymentMethod()
        )).toList();

        return new MerchSalesOut(myOrders.size(), paidOrderCount, itemsSold, pickedUpOrderCount,
                grossSales, productSales, recentOrders);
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
        lockForStockChange(product); // 改庫存時不能和正在進行的下單同時寫
        product.setName(req.name().strip());
        apply(product, req);
        return ProductOut.from(product);
    }

    private static void apply(Product product, ProductRequest req) {
        product.setDescription(req.description() == null || req.description().isBlank() ? null : req.description().strip());
        List<String> imageUrls = req.imageUrls() == null ? List.of() : req.imageUrls().stream()
                .map(String::strip).filter(url -> !url.isEmpty()).distinct().toList();
        if (imageUrls.isEmpty() && req.imageUrl() != null && !req.imageUrl().isBlank()) {
            imageUrls = List.of(req.imageUrl().strip());
        }
        product.getImageUrls().clear();
        product.getImageUrls().addAll(imageUrls);
        product.setImageUrl(imageUrls.isEmpty() ? null : imageUrls.get(0));
        if (req.options() == null || req.options().isEmpty()) {
            product.getOptions().forEach(option -> option.setActive(false));
            product.setPrice(req.price());
            product.setStock(req.stock());
        } else {
            product.getOptions().forEach(option -> option.setActive(false));
            for (ProductOptionRequest optionRequest : req.options()) {
                ProductOption option;
                if (optionRequest.id() == null) {
                    option = new ProductOption(optionRequest.name().strip(), optionRequest.price(), optionRequest.stock());
                    option.setProduct(product);
                    product.getOptions().add(option);
                } else {
                    option = product.getOptions().stream()
                            .filter(existing -> existing.getId().equals(optionRequest.id()))
                            .findFirst().orElseThrow(() -> badRequest("商品規格資料已更新，請重新載入後再試"));
                    option.setActive(true);
                }
                option.setName(optionRequest.name().strip());
                option.setPrice(optionRequest.price());
                option.setStock(optionRequest.stock());
            }
            List<ProductOption> activeOptions = product.getOptions().stream().filter(ProductOption::isActive).toList();
            if (activeOptions.isEmpty()) throw badRequest("至少保留一個商品規格，或移除全部規格");
            product.setPrice(activeOptions.stream().map(ProductOption::getPrice).min(BigDecimal::compareTo).orElseThrow());
            product.setStock(activeOptions.stream().mapToInt(ProductOption::getStock).sum());
        }
        if (req.active() != null) product.setActive(req.active());
    }

    // ---------- 4.2 預購 ----------

    public OrderOut createOrder(AppUserDetails me, OrderCreate req) {
        Fulfillment fulfillment = req.fulfillment() == null ? Fulfillment.pickup : req.fulfillment();
        PaymentMethod paymentMethod = req.paymentMethod() == null ? PaymentMethod.online : req.paymentMethod();
        if (paymentMethod == PaymentMethod.on_site && fulfillment != Fulfillment.pickup) {
            throw badRequest("現場付款只適用於演出現場取貨");
        }
        if (paymentMethod == PaymentMethod.cash_on_delivery && fulfillment != Fulfillment.shipping) {
            throw badRequest("貨到付款只適用於寄送訂單");
        }
        Event event = null;
        BigDecimal shippingFee = BigDecimal.ZERO;
        if (fulfillment == Fulfillment.shipping) {
            if (req.deliveryMethod() == null) throw badRequest("請選擇宅配或超商取貨");
            requireText(req.recipientName(), "請輸入收件人姓名");
            if (req.recipientPhone() == null
                    || !req.recipientPhone().matches("(?=.*\\d)[0-9+() -]{6,30}")) {
                throw badRequest("請輸入有效的收件電話");
            }
            if (req.deliveryMethod() == DeliveryMethod.home_delivery) {
                requireText(req.shippingAddress(), "請輸入宅配地址");
                shippingFee = HOME_DELIVERY_FEE;
            } else {
                if (req.storeProvider() == null) throw badRequest("請選擇超商");
                requireText(req.storeName(), "請輸入超商名稱與門市");
                shippingFee = CONVENIENCE_STORE_FEE;
            }
        } else {
            if (req.eventId() == null) throw badRequest("請選擇演出現場取貨場次");
            event = events.findById(req.eventId()).filter(e -> !e.isHidden())
                    .orElseThrow(() -> notFound("找不到取貨場次"));
            if (event.getEventDate().isBefore(LocalDate.now())) throw badRequest("這場演出已經結束，不能選為取貨場次");
        }

        Map<OrderLineKey, Integer> quantities = new LinkedHashMap<>();
        for (OrderItemRequest item : req.items()) {
            quantities.merge(new OrderLineKey(item.productId(), item.optionId()), item.quantity(), Integer::sum);
        }
        // 先依商品編號順序鎖住要買的商品，再讀庫存：同時下單的人會排隊，不會讀到同一個舊庫存。
        // 固定順序上鎖，兩張訂單買同樣幾件商品時不會互相卡住（deadlock）。
        quantities.keySet().stream().map(OrderLineKey::productId).distinct().sorted().forEach(id ->
                lockForStockChange(products.findById(id).orElseThrow(() -> notFound("找不到商品"))));

        Performer seller = null;
        BigDecimal total = BigDecimal.ZERO;
        List<OrderLine> lines = new java.util.ArrayList<>();
        for (var entry : quantities.entrySet()) {
            Product product = products.findById(entry.getKey().productId()).orElseThrow(() -> notFound("找不到商品"));
            int qty = entry.getValue();
            if (!product.isActive()) throw conflict("「" + product.getName() + "」已經下架了");
            if (seller != null && !seller.getId().equals(product.getPerformer().getId())) {
                throw badRequest("一張訂單只能買同一組表演者的商品");
            }
            seller = product.getPerformer();
            ProductOption option = null;
            List<ProductOption> activeOptions = product.getOptions().stream().filter(ProductOption::isActive).toList();
            if (!activeOptions.isEmpty()) {
                if (entry.getKey().optionId() == null) throw badRequest("請選擇「" + product.getName() + "」的規格");
                option = activeOptions.stream().filter(item -> item.getId().equals(entry.getKey().optionId()))
                        .findFirst().orElseThrow(() -> badRequest("商品規格已下架，請重新選擇"));
            } else if (entry.getKey().optionId() != null) {
                throw badRequest("這個商品沒有可選規格");
            }
            int stock = option == null ? product.getStock() : option.getStock();
            if (stock < qty) {
                throw conflict("「" + product.getName() + "」" + (option == null ? "" : "（" + option.getName() + "）")
                        + "庫存不足（剩 " + stock + " 件）");
            }
            BigDecimal price = option == null ? product.getPrice() : option.getPrice();
            lines.add(new OrderLine(product, option, qty, price));
            total = total.add(price.multiply(BigDecimal.valueOf(qty)));
        }
        if (fulfillment == Fulfillment.pickup && !event.getPerformers().contains(seller)) {
            throw badRequest("取貨場次必須是這組表演者的演出");
        }

        total = total.add(shippingFee);
        Order order = new Order(users.getReferenceById(me.getId()), seller, event, total);
        order.setFulfillment(fulfillment);
        order.setPaymentMethod(paymentMethod);
        order.setShippingFee(shippingFee);
        if (fulfillment == Fulfillment.shipping) {
            order.setDeliveryMethod(req.deliveryMethod());
            order.setShippingStatus(ShippingStatus.preparing);
            order.setRecipientName(req.recipientName().strip());
            order.setRecipientPhone(req.recipientPhone().strip());
            if (req.deliveryMethod() == DeliveryMethod.home_delivery) {
                order.setShippingAddress(req.shippingAddress().strip());
            } else {
                order.setStoreProvider(req.storeProvider());
                order.setStoreName(req.storeName().strip());
            }
        }
        for (OrderLine line : lines) {
            order.getItems().add(new OrderItem(order, line.product(), line.quantity(), line.price(),
                    line.option() == null ? null : line.option().getName(),
                    line.option() == null ? null : line.option().getId()));
            line.product().setStock(line.product().getStock() - line.quantity());
            if (line.option() != null) line.option().setStock(line.option().getStock() - line.quantity());
        }
        order.setPickupCode(newPickupCode());
        orders.save(order);
        var payment = billing.chargeOrder(order);
        notifications.notifyOrderCreated(order);
        return OrderOut.from(order, payment);
    }

    private static void requireText(String value, String message) {
        if (value == null || value.isBlank()) throw badRequest(message);
    }

    private record OrderLineKey(Integer productId, Integer optionId) {}
    private record OrderLine(Product product, ProductOption option, int quantity, BigDecimal price) {}

    @Transactional(readOnly = true)
    public List<OrderOut> myOrders(AppUserDetails me) {
        return orders.findByUserIdOrderByCreatedAtDescIdDesc(me.getId()).stream().map(this::toOut).toList();
    }

    /** 未付款的訂單可以取消，庫存補回去。貨到付款下單後就不能取消。 */
    public OrderOut cancelOrder(AppUserDetails me, Integer orderId) {
        Order order = orders.findById(orderId)
                .filter(o -> o.getUser().getId().equals(me.getId()))
                .orElseThrow(() -> notFound("找不到這筆訂單"));
        if (order.getStatus() != OrderStatus.pending_payment) throw conflict("只有尚未付款的訂單可以取消");
        if (order.getPaymentMethod() == PaymentMethod.cash_on_delivery) throw conflict("貨到付款的訂單下單後就不能取消");
        cancelAndRestock(order);
        return toOut(order);
    }

    /** 線上付款超過期限還沒付款的訂單自動取消，回傳取消了幾筆。 */
    public int cancelExpiredUnpaidOrders(LocalDateTime now) {
        List<Order> expired = orders.findExpiredUnpaidOnline(now.minus(Order.PAYMENT_WINDOW));
        expired.forEach(order -> {
            cancelAndRestock(order);
            notifications.notifyOrderExpired(order);
        });
        return expired.size();
    }

    private void cancelAndRestock(Order order) {
        order.getItems().stream().map(i -> i.getProduct()).distinct()
                .sorted(java.util.Comparator.comparing(Product::getId))
                .forEach(this::lockForStockChange);
        order.getItems().forEach(i -> {
            i.getProduct().setStock(i.getProduct().getStock() + i.getQuantity());
            if (i.getProductOptionId() != null) {
                i.getProduct().getOptions().stream()
                        .filter(option -> option.getId().equals(i.getProductOptionId()))
                        .findFirst().ifPresent(option -> option.setStock(option.getStock() + i.getQuantity()));
            }
        });
        order.setStatus(OrderStatus.cancelled);
        transactions.findByOrderId(order.getId()).ifPresent(t -> t.setPaymentStatus(PaymentStatus.failed));
    }

    // ---------- 4.3 取貨 ----------

    @Transactional(readOnly = true)
    public List<OrderOut> pickupList(AppUserDetails me, Integer eventId) {
        Performer performer = guard.myPerformer(me);
        Event event = events.findById(eventId).orElseThrow(() -> notFound("找不到這場演出"));
        if (!event.getPerformers().contains(performer)) throw forbidden("這不是你的演出");
        // 已付款的訂單，加上選擇現場付款、還沒付錢的訂單
        return orders.findByEventIdAndPerformerIdAndStatusInOrderByIdAsc(eventId, performer.getId(),
                        List.of(OrderStatus.paid, OrderStatus.picked_up, OrderStatus.pending_payment))
                .stream()
                .filter(o -> o.getStatus() != OrderStatus.pending_payment || o.getPaymentMethod() == PaymentMethod.on_site)
                .map(this::toOut).toList();
    }

    public OrderOut pickup(AppUserDetails me, String code) {
        Performer performer = guard.myPerformer(me);
        Order order = orders.findByPickupCode(code.strip().toUpperCase())
                .filter(o -> o.getPerformer().getId().equals(performer.getId()))
                .orElseThrow(() -> notFound("查無此取貨碼"));
        if (order.getStatus() == OrderStatus.picked_up) throw conflict("這筆訂單已經取貨過了");
        // 現場付款：核銷取貨碼時一併確認收款
        if (order.getStatus() == OrderStatus.pending_payment && order.getPaymentMethod() == PaymentMethod.on_site) {
            billing.collectOffline(order, "ONSITE");
        }
        if (order.getStatus() != OrderStatus.paid) throw conflict("這筆訂單還沒付款，不能取貨");
        order.setStatus(OrderStatus.picked_up);
        order.setPickedUpAt(LocalDateTime.now());
        notifications.notifyPickupCompleted(order);
        return toOut(order);
    }

    public OrderOut updateShippingStatus(AppUserDetails me, Integer orderId, ShippingStatusRequest req) {
        Performer performer = guard.myPerformer(me);
        Order order = orders.findById(orderId)
                .filter(item -> item.getPerformer().getId().equals(performer.getId()))
                .orElseThrow(() -> notFound("找不到這筆訂單"));
        if (order.getFulfillment() != Fulfillment.shipping) throw badRequest("只有寄送訂單可以更新配送狀態");
        boolean cashOnDelivery = order.getStatus() == OrderStatus.pending_payment
                && order.getPaymentMethod() == PaymentMethod.cash_on_delivery;
        if (order.getStatus() != OrderStatus.paid && !cashOnDelivery) throw conflict("訂單付款後才能更新配送狀態");
        ShippingStatus current = order.getShippingStatus() == null ? ShippingStatus.preparing : order.getShippingStatus();
        ShippingStatus expected = current == ShippingStatus.preparing ? ShippingStatus.shipped
                : current == ShippingStatus.shipped ? ShippingStatus.delivered : null;
        if (req.status() != expected) throw conflict("配送狀態只能依序更新：備貨中 → 已寄出 → 已送達");
        order.setShippingStatus(req.status());
        // 貨到付款：送達時代表已經收到貨款
        if (cashOnDelivery && req.status() == ShippingStatus.delivered) billing.collectOffline(order, "COD");
        notifications.notifyShippingStatus(order, req.status());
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

    /**
     * 鎖住商品那一列（SELECT ... FOR UPDATE）並重新讀出最新庫存與規格庫存。
     * 同一時間只有一個交易能改這件商品的庫存，其他人要等前一個交易結束才讀得到。
     */
    private void lockForStockChange(Product product) {
        // 這個交易已經鎖過就不用再鎖；重新讀取前先把還沒寫入的變更送出，
        // 否則 refresh 會把同一個交易裡剛改的庫存（例如一次取消多張訂單的補回）蓋掉。
        if (entityManager.getLockMode(product) == jakarta.persistence.LockModeType.PESSIMISTIC_WRITE) return;
        entityManager.flush();
        entityManager.refresh(product, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
    }
}
