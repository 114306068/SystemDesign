package tw.gigradar.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import tw.gigradar.model.enums.DeliveryMethod;
import tw.gigradar.model.enums.ConvenienceStoreProvider;
import tw.gigradar.model.enums.Fulfillment;
import tw.gigradar.model.enums.ShippingStatus;
import tw.gigradar.model.Order;
import tw.gigradar.model.Transaction;
import tw.gigradar.model.enums.OrderStatus;

/** 4.0 周邊預購的輸入與輸出格式。 */
public final class MerchDtos {

    private MerchDtos() {}

    /** 4.1 上架 / 修改商品 */
    public record ProductRequest(
            @NotBlank(message = "請輸入商品名稱") @Size(max = 150, message = "名稱最多 150 字") String name,
            @Size(max = 2000, message = "說明最多 2000 字") String description,
            @NotNull(message = "請輸入價格") @DecimalMin(value = "1", message = "價格至少 1 元") BigDecimal price,
            @NotNull(message = "請輸入庫存") @Min(value = 0, message = "庫存不能是負數") Integer stock,
            @Size(max = 500, message = "圖片網址最多 500 字")
            @Pattern(regexp = "^\\s*(https?://\\S+)?\\s*$", message = "圖片網址要用 http:// 或 https:// 開頭")
            String imageUrl,
            Boolean active,
            @Size(max = 8) List<@NotBlank @Size(max = 500) @jakarta.validation.constraints.Pattern(
                    regexp = "^(https?://\\S+|/api/products/images/[0-9a-f-]+\\.(jpg|jpeg|png|gif))$",
                    message = "商品照片必須是網址或已上傳的照片") String> imageUrls,
            @Size(max = 30) List<@Valid ProductOptionRequest> options) {}

    public record ProductOptionRequest(
            Integer id,
            @NotBlank(message = "請輸入規格名稱") @Size(max = 120) String name,
            @NotNull(message = "請輸入規格價格") @DecimalMin(value = "1", message = "規格價格至少 1 元") BigDecimal price,
            @NotNull(message = "請輸入規格庫存") @Min(value = 0, message = "規格庫存不能是負數") Integer stock) {}

    public record OrderItemRequest(
            @NotNull(message = "請選擇商品") Integer productId,
            @NotNull @Min(value = 1, message = "數量至少 1") @Max(value = 20, message = "每樣商品最多買 20 件") Integer quantity,
            Integer optionId) {}

    /** 4.2 預購：選商品及現場取貨或模擬寄送。 */
    public record OrderCreate(
            Integer eventId,
            Fulfillment fulfillment,
            DeliveryMethod deliveryMethod,
            @Size(max = 100) String recipientName,
            @Size(max = 30) String recipientPhone,
            @Size(max = 300) String shippingAddress,
            ConvenienceStoreProvider storeProvider,
            @Size(max = 100) String storeName,
            @Size(max = 300) String storeAddress,
            @NotEmpty(message = "請至少選一件商品") List<@Valid OrderItemRequest> items,
            tw.gigradar.model.enums.PaymentMethod paymentMethod) {}

    /** 現場核銷：輸入觀眾出示的取貨碼 */
    public record PickupRequest(@NotBlank(message = "請輸入取貨碼") String pickupCode) {}

    public record ShippingStatusRequest(@NotNull ShippingStatus status) {}

    public record OrderItemOut(Integer productId, String name, String optionName, int quantity, BigDecimal unitPrice) {}

    /** pickup_code 付款後才顯示（沒付款不能取貨）。 */
    public record OrderOut(Integer id, String status, BigDecimal totalAmount, String pickupCode,
                           LocalDateTime createdAt, LocalDateTime pickedUpAt, String buyerName,
                           PerformerOut performer, EventOut event, List<OrderItemOut> items, TransactionOut payment,
                           String fulfillment, DeliveryMethod deliveryMethod, BigDecimal shippingFee,
                           ShippingStatus shippingStatus, String recipientName, String recipientPhone,
                           ConvenienceStoreProvider storeProvider,
                           String shippingAddress, String storeName, String storeAddress,
                           tw.gigradar.model.enums.PaymentMethod paymentMethod, LocalDateTime paymentDeadline) {
        public static OrderOut from(Order o, Transaction payment) {
            boolean paid = o.getStatus() == OrderStatus.paid || o.getStatus() == OrderStatus.picked_up;
            // 現場付款的訂單還沒付錢也要有取貨碼，到現場出示後當場付款
            boolean payAtPickup = o.getStatus() == OrderStatus.pending_payment
                    && o.getPaymentMethod() == tw.gigradar.model.enums.PaymentMethod.on_site;
            return new OrderOut(o.getId(), o.getStatus().name(), o.getTotalAmount(),
                    paid || payAtPickup ? o.getPickupCode() : null,
                    o.getCreatedAt(), o.getPickedUpAt(), o.getUser().getDisplayName(),
                    PerformerOut.from(o.getPerformer()), o.getEvent() != null ? EventOut.from(o.getEvent()) : null,
                    o.getItems().stream()
                            .map(i -> new OrderItemOut(i.getProduct().getId(), i.getProduct().getName(), i.getOptionName(),
                                    i.getQuantity(), i.getUnitPrice()))
                            .toList(),
                    TransactionOut.fromNullable(payment), o.getFulfillment().name(), o.getDeliveryMethod(),
                    o.getShippingFee() == null ? BigDecimal.ZERO : o.getShippingFee(), o.getShippingStatus(),
                    o.getRecipientName(), o.getRecipientPhone(), o.getStoreProvider(), o.getShippingAddress(),
                    o.getStoreName(), o.getStoreAddress(), o.getPaymentMethod(), o.getPaymentDeadline());
        }
    }
}
