package tw.gigradar.repository;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import tw.gigradar.model.VenueBlockout;

public interface VenueBlockoutRepository extends JpaRepository<VenueBlockout, Integer> {

    List<VenueBlockout> findByVenueIdAndBlockDateBetweenOrderByBlockDateAscStartTimeAsc(
            Integer venueId, LocalDate from, LocalDate to);

    List<VenueBlockout> findByVenueIdAndBlockDate(Integer venueId, LocalDate date);
}
