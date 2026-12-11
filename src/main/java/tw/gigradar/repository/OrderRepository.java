package tw.gigradar.repository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import tw.gigradar.model.Order;
import tw.gigradar.model.enums.OrderStatus;

public interface OrderRepository extends JpaRepository<Order, Integer> {
    List<Order> findByUserIdOrderByCreatedAtDescIdDesc(Integer userId);
    List<Order> findByPerformerIdOrderByCreatedAtDescIdDesc(Integer performerId);

    /** 4.3 取貨清單：某場演出、某表演者的訂單。 */
    List<Order> findByEventIdAndPerformerIdAndStatusInOrderByIdAsc(Integer eventId, Integer performerId,
                                                                  Collection<OrderStatus> statuses);

    Optional<Order> findByPickupCode(String pickupCode);

    boolean existsByPickupCode(String pickupCode);
}
