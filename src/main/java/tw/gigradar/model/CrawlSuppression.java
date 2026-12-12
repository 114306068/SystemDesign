package tw.gigradar.model;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.hibernate.annotations.CreationTimestamp;

/**
 * 管理者修正或隱藏爬蟲演出時，記下原本的「場館＋日期＋開演時間」。
 * 爬蟲之後再抓到同一組資料就跳過，不會把改掉的錯誤資料或隱藏的演出加回來。
 */
@Entity
@Table(name = "crawl_suppressions")
public class CrawlSuppression {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @Column(nullable = false)
    private Integer venueId;

    @Column(nullable = false)
    private LocalDate eventDate;

    private LocalTime startTime;

    @Column(length = 255)
    private String note;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected CrawlSuppression() {}

    public CrawlSuppression(Integer venueId, LocalDate eventDate, LocalTime startTime, String note) {
        this.venueId = venueId;
        this.eventDate = eventDate;
        this.startTime = startTime;
        this.note = note;
    }

    public Integer getId() { return id; }
    public Integer getVenueId() { return venueId; }
    public LocalDate getEventDate() { return eventDate; }
    public LocalTime getStartTime() { return startTime; }
    public String getNote() { return note; }
}
