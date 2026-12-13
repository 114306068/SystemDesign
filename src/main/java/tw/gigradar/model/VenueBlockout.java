package tw.gigradar.model;

import jakarta.persistence.*;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import org.hibernate.annotations.CreationTimestamp;

/** 場地方在行事曆標記的「不開放／私人包場」時段；沒有時間代表整天。 */
@Entity
@Table(name = "venue_blockouts", indexes = @Index(name = "idx_blockout_venue_date", columnList = "venue_id, block_date"))
public class VenueBlockout {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Integer id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "venue_id", nullable = false)
    private Venue venue;

    @Column(name = "block_date", nullable = false)
    private LocalDate blockDate;

    private LocalTime startTime;

    private LocalTime endTime;

    @Column(length = 100)
    private String note;

    @CreationTimestamp
    @Column(nullable = false, updatable = false)
    private LocalDateTime createdAt;

    protected VenueBlockout() {}

    public VenueBlockout(Venue venue, LocalDate blockDate, LocalTime startTime, LocalTime endTime, String note) {
        this.venue = venue;
        this.blockDate = blockDate;
        this.startTime = startTime;
        this.endTime = endTime;
        this.note = note;
    }

    public Integer getId() { return id; }
    public Venue getVenue() { return venue; }
    public LocalDate getBlockDate() { return blockDate; }
    public LocalTime getStartTime() { return startTime; }
    public LocalTime getEndTime() { return endTime; }
    public String getNote() { return note; }
    public boolean isAllDay() { return startTime == null; }
}
