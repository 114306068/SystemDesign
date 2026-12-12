package tw.gigradar.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Index;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.LocalDateTime;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.OnDelete;
import org.hibernate.annotations.OnDeleteAction;

@Entity
@Table(name = "performer_posts", indexes = @Index(name = "ix_performer_posts_feed", columnList = "performer_id, created_at"))
public class PerformerPost {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "performer_id", nullable = false)
    @OnDelete(action = OnDeleteAction.CASCADE)
    private Performer performer;

    @Column(nullable = false, columnDefinition = "text")
    private String content;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected PerformerPost() {}

    public PerformerPost(Performer performer, String content) {
        this.performer = performer;
        this.content = content;
    }

    public Integer getId() { return id; }
    public Performer getPerformer() { return performer; }
    public String getContent() { return content; }
    public LocalDateTime getCreatedAt() { return createdAt; }
}
