package tw.gigradar.model;

import jakarta.persistence.*;
import java.time.LocalDateTime;
import org.hibernate.annotations.CreationTimestamp;

/** 主辦方與場地方針對一筆租借申請的協商訊息。 */
@Entity
@Table(name = "match_messages", indexes = @Index(name = "idx_match_message_request", columnList = "request_id, created_at"))
public class MatchMessage {

    /** 發訊息的一方。 */
    public enum Side { performer, venue }

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "request_id", nullable = false)
    private MatchRequest request;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "sender_id", nullable = false)
    private User sender;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private Side senderSide;

    @Column(nullable = false, columnDefinition = "text")
    private String body;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected MatchMessage() {}

    public MatchMessage(MatchRequest request, User sender, Side senderSide, String body) {
        this.request = request;
        this.sender = sender;
        this.senderSide = senderSide;
        this.body = body;
    }

    public Integer getId() { return id; }
    public MatchRequest getRequest() { return request; }
    public User getSender() { return sender; }
    public Side getSenderSide() { return senderSide; }
    public String getBody() { return body; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
