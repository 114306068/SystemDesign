package tw.gigradar.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.hibernate.annotations.CreationTimestamp;
import tw.gigradar.model.enums.MatchStatus;

/** D4 媒合紀錄：表演者對某個空檔提出的申請。同一團對同一空檔只能申請一次。 */
@Entity
@Table(
        name = "match_requests",
        uniqueConstraints = @UniqueConstraint(name = "uq_match_once", columnNames = {"slot_id", "performer_id"}))
public class MatchRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "slot_id", nullable = false)
    private VenueSlot slot;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "performer_id", nullable = false)
    private Performer performer;

    @Column(columnDefinition = "text")
    private String message;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private MatchStatus status = MatchStatus.pending;

    /** 成交場租（共演時為分攤後金額） */
    @Column(precision = 10, scale = 0)
    private BigDecimal finalRent;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    private LocalDateTime decidedAt;

    /** 核准後超過付款期限沒付場租而被取消（舊資料為空） */
    private Boolean paymentExpired;

    /** 核准後要在 3 天內付場租 */
    public static final java.time.Duration RENT_PAYMENT_WINDOW = java.time.Duration.ofDays(3);

    // ---- 申請表單（舊資料沒有這些欄位，都可為空）----
    @Column(length = 100)
    private String eventTitle;

    private Integer expectedAudience;

    private Integer performerCount;

    private LocalTime loadInTime;

    private Integer ticketPrice;

    @Column(columnDefinition = "text")
    private String techNeeds;

    @Column(length = 50)
    private String contactName;

    @Column(length = 30)
    private String contactPhone;

    // ---- 協商聊天：雙方最後讀取時間，用來算未讀 ----
    private LocalDateTime performerReadAt;

    private LocalDateTime venueReadAt;

    protected MatchRequest() {}

    public MatchRequest(VenueSlot slot, Performer performer, String message) {
        this.slot = slot;
        this.performer = performer;
        this.message = message;
    }

    public Integer getId() { return id; }
    public VenueSlot getSlot() { return slot; }
    public Performer getPerformer() { return performer; }
    public String getMessage() { return message; }
    public void setMessage(String message) { this.message = message; }
    public MatchStatus getStatus() { return status; }
    public void setStatus(MatchStatus status) { this.status = status; }
    public BigDecimal getFinalRent() { return finalRent; }
    public void setFinalRent(BigDecimal finalRent) { this.finalRent = finalRent; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getDecidedAt() { return decidedAt; }
    public boolean isPaymentExpired() { return Boolean.TRUE.equals(paymentExpired); }
    public void setPaymentExpired(boolean paymentExpired) { this.paymentExpired = paymentExpired; }

    /** 場租付款期限：核准後 3 天，但不晚於演出開始。只有已核准的申請才有。 */
    public LocalDateTime getRentPaymentDeadline() {
        if (status != tw.gigradar.model.enums.MatchStatus.accepted || decidedAt == null) return null;
        LocalDateTime threeDays = decidedAt.plus(RENT_PAYMENT_WINDOW);
        LocalDateTime showStart = slot.getSlotDate().atTime(slot.getStartTime());
        return threeDays.isBefore(showStart) ? threeDays : showStart;
    }
    public void setDecidedAt(LocalDateTime decidedAt) { this.decidedAt = decidedAt; }

    public String getEventTitle() { return eventTitle; }
    public Integer getExpectedAudience() { return expectedAudience; }
    public Integer getPerformerCount() { return performerCount; }
    public LocalTime getLoadInTime() { return loadInTime; }
    public Integer getTicketPrice() { return ticketPrice; }
    public String getTechNeeds() { return techNeeds; }
    public String getContactName() { return contactName; }
    public String getContactPhone() { return contactPhone; }

    public void fillForm(String eventTitle, Integer expectedAudience, Integer performerCount, LocalTime loadInTime,
                         Integer ticketPrice, String techNeeds, String contactName, String contactPhone) {
        this.eventTitle = eventTitle;
        this.expectedAudience = expectedAudience;
        this.performerCount = performerCount;
        this.loadInTime = loadInTime;
        this.ticketPrice = ticketPrice;
        this.techNeeds = techNeeds;
        this.contactName = contactName;
        this.contactPhone = contactPhone;
    }

    public LocalDateTime getPerformerReadAt() { return performerReadAt; }
    public void setPerformerReadAt(LocalDateTime performerReadAt) { this.performerReadAt = performerReadAt; }
    public LocalDateTime getVenueReadAt() { return venueReadAt; }
    public void setVenueReadAt(LocalDateTime venueReadAt) { this.venueReadAt = venueReadAt; }
}
