package tw.gigradar.repository;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.Objects;
import org.springframework.data.jpa.repository.JpaRepository;
import tw.gigradar.model.CrawlSuppression;

public interface CrawlSuppressionRepository extends JpaRepository<CrawlSuppression, Integer> {

    List<CrawlSuppression> findByVenueIdAndEventDate(Integer venueId, LocalDate eventDate);

    /** 同場館、同日期、同開演時間（都沒有時間也算）就視為被管理者擋下。 */
    default boolean isSuppressed(Integer venueId, LocalDate eventDate, LocalTime startTime) {
        return findByVenueIdAndEventDate(venueId, eventDate).stream()
                .anyMatch(s -> Objects.equals(s.getStartTime(), startTime));
    }
}
