package tw.gigradar.repository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tw.gigradar.model.Transaction;
import tw.gigradar.model.enums.PaymentStatus;

public interface TransactionRepository extends JpaRepository<Transaction, Integer> {
    Optional<Transaction> findByOrderId(Integer orderId);

    Optional<Transaction> findByMatchRequestId(Integer matchRequestId);

    Optional<Transaction> findByPromotionId(Integer promotionId);

    /** 要由這個使用者付款的交易：媒合場租與付費曝光由表演者付，周邊訂單由買家付。 */
    @Query("""
            select t from Transaction t
              left join t.matchRequest m left join m.performer mp
              left join t.promotion p left join p.performer pp
              left join t.order o
            where mp.user.id = :userId or pp.user.id = :userId or o.user.id = :userId
            order by t.createdAt desc, t.id desc""")
    List<Transaction> findByPayer(@Param("userId") Integer userId);

    /** 5.4 月報表：期間內已付款的交易依類型加總，每列是 [類型, 筆數, 交易金額, 平台收入]。 */
    @Query("""
            select t.txnType, count(t), coalesce(sum(t.grossAmount), 0), coalesce(sum(t.commissionAmount), 0)
            from Transaction t
            where t.paymentStatus = :paid and t.paidAt >= :from and t.paidAt < :to
            group by t.txnType""")
    List<Object[]> sumPaidByType(@Param("paid") PaymentStatus paid,
                                 @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);

    /** 期間內建立、但還沒付款成功的交易數。 */
    @Query("select count(t) from Transaction t where t.paymentStatus <> :paid and t.createdAt >= :from and t.createdAt < :to")
    long countUnpaid(@Param("paid") PaymentStatus paid, @Param("from") LocalDateTime from, @Param("to") LocalDateTime to);
}
