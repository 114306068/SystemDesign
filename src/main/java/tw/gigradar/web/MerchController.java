package tw.gigradar.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import tw.gigradar.dto.MerchDtos.OrderCreate;
import tw.gigradar.dto.MerchDtos.OrderOut;
import tw.gigradar.dto.MerchDtos.PickupRequest;
import tw.gigradar.dto.MerchDtos.ProductRequest;
import tw.gigradar.dto.ProductOut;
import tw.gigradar.repository.ProductRepository;
import tw.gigradar.security.AppUserDetails;
import tw.gigradar.service.MerchService;

/** 4.0 處理周邊預購（規則見 MerchService）。 */
@RestController
@RequestMapping("/api")
@Tag(name = "4.0 周邊預購")
public class MerchController {

    private final ProductRepository products;
    private final MerchService merch;

    public MerchController(ProductRepository products, MerchService merch) {
        this.products = products;
        this.merch = merch;
    }

    @GetMapping("/performers/{performerId}/products")
    @Transactional(readOnly = true)
    @Operation(summary = "表演者上架中的商品（不用登入）")
    public List<ProductOut> products(@PathVariable int performerId) {
        return products.findByPerformerIdAndActiveTrueOrderByIdAsc(performerId).stream().map(ProductOut::from).toList();
    }

    // ---------- 4.1 表演者 ----------

    @PostMapping("/performers/{performerId}/products")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "4.1 上架商品（只能上架自己的）")
    public ProductOut addProduct(@AuthenticationPrincipal AppUserDetails me, @PathVariable int performerId,
                                 @Valid @RequestBody ProductRequest req) {
        return merch.addProduct(me, performerId, req);
    }

    @PutMapping("/products/{productId}")
    @Operation(summary = "修改商品（價格、庫存、上下架）")
    public ProductOut updateProduct(@AuthenticationPrincipal AppUserDetails me, @PathVariable int productId,
                                    @Valid @RequestBody ProductRequest req) {
        return merch.updateProduct(me, productId, req);
    }

    @GetMapping("/me/products")
    @Operation(summary = "我的商品（含已下架）")
    public List<ProductOut> myProducts(@AuthenticationPrincipal AppUserDetails me) {
        return merch.myProducts(me);
    }

    // ---------- 4.2 觀眾 ----------

    @PostMapping("/orders")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "4.2 預購（扣庫存、鎖單價、產生取貨碼；付款後才能取貨）")
    public OrderOut order(@AuthenticationPrincipal AppUserDetails me, @Valid @RequestBody OrderCreate req) {
        return merch.createOrder(me, req);
    }

    @GetMapping("/me/orders")
    @Operation(summary = "我的訂單")
    public List<OrderOut> myOrders(@AuthenticationPrincipal AppUserDetails me) {
        return merch.myOrders(me);
    }

    @PostMapping("/orders/{orderId}/cancel")
    @Operation(summary = "取消未付款的訂單（庫存補回）")
    public OrderOut cancel(@AuthenticationPrincipal AppUserDetails me, @PathVariable int orderId) {
        return merch.cancelOrder(me, orderId);
    }

    // ---------- 4.3 取貨（表演者） ----------

    @GetMapping("/events/{eventId}/pickup-list")
    @Operation(summary = "4.3 演出當日取貨清單（該場表演者）")
    public List<OrderOut> pickupList(@AuthenticationPrincipal AppUserDetails me, @PathVariable int eventId) {
        return merch.pickupList(me, eventId);
    }

    @PostMapping("/orders/pickup")
    @Operation(summary = "現場核銷：輸入觀眾出示的取貨碼")
    public OrderOut pickup(@AuthenticationPrincipal AppUserDetails me, @Valid @RequestBody PickupRequest req) {
        return merch.pickup(me, req.pickupCode());
    }
}
