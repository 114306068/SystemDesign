package tw.gigradar.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import tw.gigradar.model.Performer;

public interface PerformerRepository extends JpaRepository<Performer, Integer> {
    List<Performer> findAllByOrderByNameAsc();

    List<Performer> findAllByUserIsNotNullOrderByNameAsc();

    /** 這個帳號建立的表演者公開資料（一個帳號最多一團）。 */
    Optional<Performer> findByUserId(Integer userId);

    boolean existsByName(String name);

    /** 有上架中商品的表演者（周邊預購頁的選單）。 */
    @Query("select distinct pr.performer from Product pr where pr.active = true order by pr.performer.name")
    List<Performer> findWithActiveProducts();
}
