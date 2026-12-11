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
            Boolean active) {}

    public record OrderItemRequest(
            @NotNull(message = "請選擇商品") Integer productId,
            @NotNull @Min(value = 1, message = "數量至少 1") @Max(value = 20, message = "每樣商品最多買 20 件") Integer quantity) {}

    /** 4.2 預購：選商品與取貨場次 */
    public record OrderCreate(
            @NotNull(message = "請選擇取貨場次") Integer eventId,
            @NotEmpty(message = "請至少選一件商品") List<@Valid OrderItemRequest> items) {}

    /** 現場核銷：輸入觀眾出示的取貨碼 */
    public record PickupRequest(@NotBlank(message = "請輸入取貨碼") String pickupCode) {}

    public record OrderItemOut(Integer productId, String name, int quantity, BigDecimal unitPrice) {}

    /** pickup_code 付款後才顯示（沒付款不能取貨）。 */
    public record OrderOut(Integer id, String status, BigDecimal totalAmount, String pickupCode,
                           LocalDateTime createdAt, LocalDateTime pickedUpAt, String buyerName,
                           PerformerOut performer, EventOut event, List<OrderItemOut> items, TransactionOut payment) {
        public static OrderOut from(Order o, Transaction payment) {
            boolean paid = o.getStatus() == OrderStatus.paid || o.getStatus() == OrderStatus.picked_up;
            return new OrderOut(o.getId(), o.getStatus().name(), o.getTotalAmount(), paid ? o.getPickupCode() : null,
                    o.getCreatedAt(), o.getPickedUpAt(), o.getUser().getDisplayName(),
                    PerformerOut.from(o.getPerformer()), o.getEvent() != null ? EventOut.from(o.getEvent()) : null,
                    o.getItems().stream()
                            .map(i -> new OrderItemOut(i.getProduct().getId(), i.getProduct().getName(),
                                    i.getQuantity(), i.getUnitPrice()))
                            .toList(),
                    TransactionOut.fromNullable(payment));
        }
    }
}
