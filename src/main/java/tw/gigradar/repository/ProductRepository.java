package tw.gigradar.repository;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tw.gigradar.model.Event;
import tw.gigradar.model.Product;

public interface ProductRepository extends JpaRepository<Product, Integer> {
    /** 公開的商品列表（只列上架中的）。 */
    List<Product> findByPerformerIdAndActiveTrueOrderByIdAsc(Integer performerId);

    /** 表演者自己看：包含已下架的。 */
    List<Product> findByPerformerIdOrderByIdAsc(Integer performerId);

    /** 某一場演出販售中的商品。 */
    @Query("select p from Product p join p.events e where e.id = :eventId and p.active = true order by p.id")
    List<Product> findActiveByEventId(@Param("eventId") Integer eventId);

    /** 之後有販售周邊的演出場次（周邊預購頁第一步）。 */
    @Query("""
            select distinct e from Product p join p.events e
            where p.active = true and e.eventDate >= :from
            order by e.eventDate, e.startTime""")
    List<Event> findUpcomingEventsWithActiveProducts(@Param("from") LocalDate from);
}
