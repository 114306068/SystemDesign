package tw.gigradar.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import tw.gigradar.model.Performer;

public interface PerformerRepository extends JpaRepository<Performer, Integer> {
    List<Performer> findAllByOrderByNameAsc();

    /** 有演出或已被帳號認領的表演者；爬蟲舊版留下、已經沒有演出的長名稱不會列出。 */
    @Query("select p from Performer p where p.user is not null"
            + " or exists (select e from Event e join e.performers ep where ep = p) order by p.name")
    List<Performer> findListed();

    /** 這個帳號認領的表演者（一個帳號最多一團）。 */
    Optional<Performer> findByUserId(Integer userId);

    List<Performer> findByClaimStatusOrderByIdAsc(tw.gigradar.model.enums.ClaimStatus status);

    boolean existsByName(String name);

    /** 有上架中商品的表演者（周邊預購頁的選單）。 */
    @Query("select distinct pr.performer from Product pr where pr.active = true order by pr.performer.name")
    List<Performer> findWithActiveProducts();
}
