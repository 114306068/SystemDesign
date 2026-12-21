package tw.gigradar.model;

import jakarta.persistence.*;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.LocalDateTime;
import org.hibernate.annotations.CreationTimestamp;

/**
 * D7 押金：防止主辦方亂申請檔期或亂發演出。只會填 matchRequest / event 其中一個。
 *
 * <ul>
 *   <li>申請檔期（slot_application）：場租分攤額的 20%。婉拒、額滿、核准前取消就退還；
 *       核准後付清場租時抵扣場租；核准後逾期沒付場租就沒收，補償給場地方。</li>
 *   <li>自行發布演出（event_publish）：固定 NT$300。付款後演出才公開；演出結束 3 天後退還；
 *       管理者判定是假活動時沒收並下架。</li>
 * </ul>
 *
 * <p>押金不是平台收入，所以不放在 transactions 表，月報表另外列。
 * 建立後 20 分鐘內沒付款就作廢（申請一併取消、演出一併刪除）。
 */
@Entity
@Table(name = "deposits", indexes = {
        @Index(name = "ix_deposits_status", columnList = "status"),
        @Index(name = "ix_deposits_match_request", columnList = "match_request_id"),
        @Index(name = "ix_deposits_event", columnList = "event_id")
})
public class Deposit {

    public static final Duration PAY_WINDOW = Duration.ofMinutes(20);

    public enum Kind { slot_application, event_publish }

    /** unpaid 待付款；held 平台保管中；refunded 已退還；applied 已抵扣場租；forfeited 已沒收；voided 未付款作廢 */
    public enum Status { unpaid, held, refunded, applied, forfeited, voided }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Kind kind;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "match_request_id")
    private MatchRequest matchRequest;

    /** 演出被刪除（未付款作廢）時清成 null，label 還留著 */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "event_id")
    private Event event;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "payer_id", nullable = false)
    private User payer;

    /** 給人看的說明，例如「檔期申請押金：北岸 Live House 12/05」 */
    @Column(nullable = false, length = 200)
    private String label;

    @Column(nullable = false, precision = 10, scale = 0)
    private BigDecimal amount;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Status status = Status.unpaid;

    /** 模擬金流回傳編號 */
    @Column(length = 100)
    private String paymentRef;

    /** 退還、抵扣、沒收、作廢的原因 */
    @Column(length = 200)
    private String note;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    @Column(nullable = false)
    private LocalDateTime payDeadline;

    private LocalDateTime paidAt;

    /** 退還、抵扣、沒收、作廢的時間 */
    private LocalDateTime settledAt;

    protected Deposit() {}

    private Deposit(Kind kind, User payer, String label, BigDecimal amount, LocalDateTime now) {
        this.kind = kind;
        this.payer = payer;
        this.label = label;
        this.amount = amount;
        this.payDeadline = now.plus(PAY_WINDOW);
    }

    public static Deposit forApplication(MatchRequest request, User payer, String label, BigDecimal amount,
                                         LocalDateTime now) {
        Deposit d = new Deposit(Kind.slot_application, payer, label, amount, now);
        d.matchRequest = request;
        return d;
    }

    public static Deposit forEvent(Event event, User payer, String label, BigDecimal amount, LocalDateTime now) {
        Deposit d = new Deposit(Kind.event_publish, payer, label, amount, now);
        d.event = event;
        return d;
    }

    public void markPaid(String paymentRef, LocalDateTime now) {
        this.status = Status.held;
        this.paymentRef = paymentRef;
        this.paidAt = now;
    }

    /** 結清：退還、抵扣、沒收或作廢。 */
    public void settle(Status result, String note, LocalDateTime now) {
        this.status = result;
        this.note = note;
        this.settledAt = now;
    }

    public Integer getId() { return id; }
    public Kind getKind() { return kind; }
    public MatchRequest getMatchRequest() { return matchRequest; }
    public Event getEvent() { return event; }
    public void clearEvent() { this.event = null; }
    public User getPayer() { return payer; }
    public String getLabel() { return label; }
    public BigDecimal getAmount() { return amount; }
    public Status getStatus() { return status; }
    public String getPaymentRef() { return paymentRef; }
    public String getNote() { return note; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getPayDeadline() { return payDeadline; }
    public LocalDateTime getPaidAt() { return paidAt; }
    public LocalDateTime getSettledAt() { return settledAt; }
}
