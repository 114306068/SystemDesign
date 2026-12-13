package tw.gigradar.repository;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import tw.gigradar.model.VenueSlot;

public interface VenueSlotRepository extends JpaRepository<VenueSlot, Integer>, JpaSpecificationExecutor<VenueSlot> {
    /** 場地方自己所有場館的檔期。 */
    List<VenueSlot> findByVenueOwnerIdOrderBySlotDateAscStartTimeAsc(Integer ownerUserId);

    boolean existsByVenueIdAndSlotDateAndStartTime(Integer venueId, LocalDate slotDate, LocalTime startTime);

    List<VenueSlot> findByVenueIdAndSlotDateBetweenOrderBySlotDateAscStartTimeAsc(
            Integer venueId, LocalDate from, LocalDate to);

    List<VenueSlot> findByVenueIdAndSlotDate(Integer venueId, LocalDate slotDate);
}
