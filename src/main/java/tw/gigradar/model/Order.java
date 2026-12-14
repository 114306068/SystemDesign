package tw.gigradar.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import org.hibernate.annotations.CreationTimestamp;
import tw.gigradar.model.enums.Fulfillment;
import tw.gigradar.model.enums.OrderStatus;
import tw.gigradar.model.enums.DeliveryMethod;
import tw.gigradar.model.enums.ConvenienceStoreProvider;
import tw.gigradar.model.enums.ShippingStatus;
import tw.gigradar.model.enums.PaymentMethod;

/** D6 預購訂單（主檔）。買了哪些商品記在 {@link OrderItem}（明細）。 */
@Entity
@Table(name = "orders") // ORDER 是 SQL 保留字，所以表名用複數
public class Order {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    /** 賣方 */
    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "performer_id", nullable = false)
    private Performer performer;

    /** 現場取貨場次；寄送訂單為空。 */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "event_id")
    private Event event;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private Fulfillment fulfillment = Fulfillment.pickup;

    @Enumerated(EnumType.STRING)
    private DeliveryMethod deliveryMethod;

    /** 付款方式；舊訂單沒有這欄，視為線上付款 */
    @Enumerated(EnumType.STRING)
    @Column(length = 20)
    private PaymentMethod paymentMethod;

    @Enumerated(EnumType.STRING)
    private ConvenienceStoreProvider storeProvider;

    @Enumerated(EnumType.STRING)
    private ShippingStatus shippingStatus;

    @Column(length = 100)
    private String recipientName;

    @Column(length = 30)
    private String recipientPhone;

    @Column(length = 300)
    private String shippingAddress;

    @Column(length = 100)
    private String storeName;

    @Column(length = 300)
    private String storeAddress;

    @Column(precision = 10, scale = 0)
    private BigDecimal shippingFee = BigDecimal.ZERO;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private OrderStatus status = OrderStatus.pending_payment;

    @Column(nullable = false, precision = 10, scale = 0)
    private BigDecimal totalAmount;

    /** 取貨憑證 */
    @Column(unique = true, length = 20)
    private String pickupCode;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    private LocalDateTime pickedUpAt;

    @OneToMany(mappedBy = "order", cascade = CascadeType.ALL, orphanRemoval = true)
    private List<OrderItem> items = new ArrayList<>();

    protected Order() {}

    public Order(User user, Performer performer, Event event, BigDecimal totalAmount) {
        this.user = user;
        this.performer = performer;
        this.event = event;
        this.totalAmount = totalAmount;
    }

    public Integer getId() { return id; }
    public User getUser() { return user; }
    public Performer getPerformer() { return performer; }
    public Event getEvent() { return event; }
    public void setEvent(Event event) { this.event = event; }
    public Fulfillment getFulfillment() { return fulfillment; }
    public PaymentMethod getPaymentMethod() { return paymentMethod == null ? PaymentMethod.online : paymentMethod; }
    public void setPaymentMethod(PaymentMethod paymentMethod) { this.paymentMethod = paymentMethod; }
    public void setFulfillment(Fulfillment fulfillment) { this.fulfillment = fulfillment; }
    public DeliveryMethod getDeliveryMethod() { return deliveryMethod; }
    public void setDeliveryMethod(DeliveryMethod deliveryMethod) { this.deliveryMethod = deliveryMethod; }
    public ConvenienceStoreProvider getStoreProvider() { return storeProvider; }
    public void setStoreProvider(ConvenienceStoreProvider storeProvider) { this.storeProvider = storeProvider; }
    public ShippingStatus getShippingStatus() { return shippingStatus; }
    public void setShippingStatus(ShippingStatus shippingStatus) { this.shippingStatus = shippingStatus; }
    public String getRecipientName() { return recipientName; }
    public void setRecipientName(String recipientName) { this.recipientName = recipientName; }
    public String getRecipientPhone() { return recipientPhone; }
    public void setRecipientPhone(String recipientPhone) { this.recipientPhone = recipientPhone; }
    public String getShippingAddress() { return shippingAddress; }
    public void setShippingAddress(String shippingAddress) { this.shippingAddress = shippingAddress; }
    public String getStoreName() { return storeName; }
    public void setStoreName(String storeName) { this.storeName = storeName; }
    public String getStoreAddress() { return storeAddress; }
    public void setStoreAddress(String storeAddress) { this.storeAddress = storeAddress; }
    public BigDecimal getShippingFee() { return shippingFee; }
    public void setShippingFee(BigDecimal shippingFee) { this.shippingFee = shippingFee; }
    public OrderStatus getStatus() { return status; }
    public void setStatus(OrderStatus status) { this.status = status; }
    public BigDecimal getTotalAmount() { return totalAmount; }
    public void setTotalAmount(BigDecimal totalAmount) { this.totalAmount = totalAmount; }
    public String getPickupCode() { return pickupCode; }
    public void setPickupCode(String pickupCode) { this.pickupCode = pickupCode; }
    public LocalDateTime getCreatedAt() { return createdAt; }

    /** 線上付款、尚未付款的訂單要在這個時間前付款；其他訂單回傳 null。 */
    public LocalDateTime getPaymentDeadline() {
        boolean awaitingOnline = status == OrderStatus.pending_payment
                && getPaymentMethod() == PaymentMethod.online && createdAt != null;
        return awaitingOnline ? createdAt.plus(PAYMENT_WINDOW) : null;
    }

    /** 線上付款期限：下單後 20 分鐘 */
    public static final java.time.Duration PAYMENT_WINDOW = java.time.Duration.ofMinutes(20);
    public LocalDateTime getPickedUpAt() { return pickedUpAt; }
    public void setPickedUpAt(LocalDateTime pickedUpAt) { this.pickedUpAt = pickedUpAt; }
    public List<OrderItem> getItems() { return items; }
}
