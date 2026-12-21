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

    List<Event> findByVenueIdAndEventDateBetweenOrderByEventDateAscStartTimeAsc(
            Integer venueId, LocalDate from, LocalDate to);

    /** 管理者後台搜尋：演出名稱或表演者名稱（pattern 已轉小寫、含 %），可選擇是否包含已隱藏的演出。 */
    @org.springframework.data.jpa.repository.Query(
            value = "select distinct e from Event e left join e.performers p"
                    + " where e.eventDate >= :from"
                    + " and (lower(e.title) like :pattern or lower(p.name) like :pattern)"
                    + " and (:showHidden = true or e.hidden is null or e.hidden = false)"
                    + " order by e.eventDate, e.id",
            countQuery = "select count(distinct e) from Event e left join e.performers p"
                    + " where e.eventDate >= :from"
                    + " and (lower(e.title) like :pattern or lower(p.name) like :pattern)"
                    + " and (:showHidden = true or e.hidden is null or e.hidden = false)")
    org.springframework.data.domain.Page<Event> adminSearch(LocalDate from, String pattern, boolean showHidden,
                                                            org.springframework.data.domain.Pageable pageable);

    List<Event> findByEventDate(LocalDate eventDate);

    @Query("select distinct e.genre from Event e where e.genre is not null order by e.genre")
    List<String> findDistinctGenres();

    /** 某表演者今天以後的公開演出（預購周邊時選取貨場次）；隱藏的（下架、押金未付）不算。 */
    @Query("""
            select e from Event e join e.performers p
            where p.id = :performerId and e.eventDate >= :from and (e.hidden is null or e.hidden = false)
            order by e.eventDate, e.startTime""")
    List<Event> findUpcomingByPerformer(@Param("performerId") Integer performerId, @Param("from") LocalDate from);

    @Query("""
            select e from Event e join e.performers p
            where p.id = :performerId and e.eventDate < :before and (e.hidden is null or e.hidden = false)
            order by e.eventDate desc, e.startTime desc""")
    List<Event> findPastByPerformer(@Param("performerId") Integer performerId, @Param("before") LocalDate before,
                                    org.springframework.data.domain.Pageable page);

    boolean existsByVenueIdAndEventDateAndStartTime(Integer venueId, LocalDate eventDate, LocalTime startTime);
}
