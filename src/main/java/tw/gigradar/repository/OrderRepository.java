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

    /** 超過付款期限、還沒付款的線上付款訂單（舊訂單沒有付款方式，視為線上付款）。 */
    @org.springframework.data.jpa.repository.Query("""
            select o from Order o
            where o.status = tw.gigradar.model.enums.OrderStatus.pending_payment
              and (o.paymentMethod is null or o.paymentMethod = tw.gigradar.model.enums.PaymentMethod.online)
              and o.createdAt < :createdBefore""")
    List<Order> findExpiredUnpaidOnline(
            @org.springframework.data.repository.query.Param("createdBefore") java.time.LocalDateTime createdBefore);

    boolean existsByPickupCode(String pickupCode);
}
