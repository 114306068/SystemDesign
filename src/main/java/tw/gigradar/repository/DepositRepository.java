package tw.gigradar.repository;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tw.gigradar.model.Deposit;

public interface DepositRepository extends JpaRepository<Deposit, Integer> {

    /** 鎖住這筆押金再讀（付款與逾期作廢同時發生時，依序處理）。 */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("select d from Deposit d where d.id = :id")
    Optional<Deposit> lockById(@Param("id") Integer id);

    Optional<Deposit> findByMatchRequestId(Integer matchRequestId);

    Optional<Deposit> findByEventId(Integer eventId);

    List<Deposit> findByMatchRequestIdIn(Collection<Integer> matchRequestIds);

    List<Deposit> findByPayerIdOrderByCreatedAtDescIdDesc(Integer payerId);

    List<Deposit> findByStatusAndPayDeadlineBefore(Deposit.Status status, LocalDateTime now);

    List<Deposit> findByKindAndStatus(Deposit.Kind kind, Deposit.Status status);

    /** 月報表：期間內收到的押金，每列是 [筆數, 金額]。 */
    @Query("""
            select count(d), coalesce(sum(d.amount), 0) from Deposit d
            where d.paidAt >= :from and d.paidAt < :to""")
    List<Object[]> sumCollected(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** 月報表：期間內結清的押金依結果加總，每列是 [狀態, 筆數, 金額]。 */
    @Query("""
            select d.status, count(d), coalesce(sum(d.amount), 0) from Deposit d
            where d.paidAt is not null and d.settledAt >= :from and d.settledAt < :to
            group by d.status""")
    List<Object[]> sumSettledByStatus(@Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
}
