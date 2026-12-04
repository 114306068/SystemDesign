package tw.gigradar.repository;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tw.gigradar.model.Event;

/** 演出查詢條件是動態組合的，所以另外繼承 JpaSpecificationExecutor（見 web.EventSpecs）。 */
public interface EventRepository extends JpaRepository<Event, Integer>, JpaSpecificationExecutor<Event> {
    List<Event> findByVenueIdAndEventDate(Integer venueId, LocalDate eventDate);

    List<Event> findByEventDate(LocalDate eventDate);

    @Query("select distinct e.genre from Event e where e.genre is not null order by e.genre")
    List<String> findDistinctGenres();

    /** 某表演者今天以後的演出（預購周邊時選取貨場次）。 */
    @Query("""
            select e from Event e join e.performers p
            where p.id = :performerId and e.eventDate >= :from
            order by e.eventDate, e.startTime""")
    List<Event> findUpcomingByPerformer(@Param("performerId") Integer performerId, @Param("from") LocalDate from);

    boolean existsByVenueIdAndEventDateAndStartTime(Integer venueId, LocalDate eventDate, LocalTime startTime);
}
