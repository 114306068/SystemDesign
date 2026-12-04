package tw.gigradar.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import tw.gigradar.model.Product;

public interface ProductRepository extends JpaRepository<Product, Integer> {
    /** 公開的商品列表（只列上架中的）。 */
    List<Product> findByPerformerIdAndActiveTrueOrderByIdAsc(Integer performerId);

    /** 表演者自己看：包含已下架的。 */
    List<Product> findByPerformerIdOrderByIdAsc(Integer performerId);
}
