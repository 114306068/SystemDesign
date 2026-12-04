package tw.gigradar.repository;

import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import tw.gigradar.model.Promotion;
import tw.gigradar.model.enums.PaymentStatus;

public interface PromotionRepository extends JpaRepository<Promotion, Integer> {
    List<Promotion> findByPerformerIdOrderByCreatedAtDescIdDesc(Integer performerId);

    /** 指定日期正在生效、而且已經付款的付費曝光。 */
    @Query("""
            select p from Promotion p
            where p.startDate <= :on and p.endDate >= :on
              and exists (select t from Transaction t where t.promotion = p and t.paymentStatus = :paid)""")
    List<Promotion> findActivePaid(@Param("on") LocalDate on, @Param("paid") PaymentStatus paid);
}
