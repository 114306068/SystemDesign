package tw.gigradar.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import tw.gigradar.model.enums.DeliveryMethod;
import tw.gigradar.model.enums.ConvenienceStoreProvider;
import tw.gigradar.model.enums.ShippingStatus;

public record MerchSalesOut(long orderCount, long paidOrderCount, long itemsSold, long pickedUpOrderCount,
                            BigDecimal grossSales, List<ProductSales> products, List<RecentOrder> recentOrders) {
    public record ProductSales(Integer productId, String name, int stock, boolean active,
                               long unitsSold, BigDecimal grossSales) {}

    public record RecentOrder(Integer orderId, String buyerName, String status, BigDecimal totalAmount,
                              LocalDateTime createdAt, String eventTitle, List<String> items,
                              String fulfillment, DeliveryMethod deliveryMethod, BigDecimal shippingFee,
                              ShippingStatus shippingStatus, String recipientName, String recipientPhone,
                              ConvenienceStoreProvider storeProvider, String shippingAddress,
                              String storeName, String storeAddress,
                              tw.gigradar.model.enums.PaymentMethod paymentMethod) {}
}
