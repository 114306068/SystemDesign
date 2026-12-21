package tw.gigradar.dto;

import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.NotNull;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import tw.gigradar.model.Promotion;
import tw.gigradar.model.Transaction;
import tw.gigradar.model.enums.CommissionRuleType;

/** 5.0 抽成、付款、付費曝光、報表的輸入與輸出格式。 */
public final class BillingDtos {

    private BillingDtos() {}

    /** 5.2 購買付費曝光：可指定某場演出，不指定就是推廣該表演者所有演出。 */
    public record PromotionCreate(
            Integer eventId,
            @NotNull(message = "請選擇開始日期") LocalDate startDate,
            @NotNull(message = "請選擇結束日期") LocalDate endDate) {}

    public record PromotionOut(Integer id, PerformerOut performer, Integer eventId, String eventTitle, BigDecimal fee,
                               LocalDate startDate, LocalDate endDate, TransactionOut payment) {
        public static PromotionOut from(Promotion p, Transaction payment) {
            return new PromotionOut(p.getId(), PerformerOut.from(p.getPerformer()),
                    p.getEvent() != null ? p.getEvent().getId() : null,
                    p.getEvent() != null ? p.getEvent().getTitle() : null,
                    p.getFee(), p.getStartDate(), p.getEndDate(), TransactionOut.fromNullable(payment));
        }
    }

    /** 5.3 模擬金流：success=false 可以模擬付款失敗（不填視為成功）。 */
    public record MockPayRequest(Boolean success) {}

    /** 管理者調整抽成比例（新增一筆，從 effective_from 起生效）。 */
    public record CommissionRuleCreate(
            @NotNull(message = "請選擇規則類型") CommissionRuleType ruleType,
            @NotNull(message = "請輸入抽成比例")
            @DecimalMin(value = "0", message = "比例不能是負數")
            @DecimalMax(value = "0.5", message = "比例最高 0.5（50%）") BigDecimal rate,
            @NotNull(message = "請選擇生效日") LocalDate effectiveFrom) {}

    /** 5.4 月報表的一列：某一種交易已付款的筆數與金額。 */
    public record ReportRow(String txnType, long count, BigDecimal grossAmount, BigDecimal commissionAmount) {}

    /** 押金不是平台收入，另外列：本月收到多少、退還多少、抵扣場租多少、沒收多少。 */
    public record DepositSummary(long collectedCount, BigDecimal collectedAmount,
                                 long refundedCount, BigDecimal refundedAmount,
                                 long appliedCount, BigDecimal appliedAmount,
                                 long forfeitedCount, BigDecimal forfeitedAmount) {}

    public record MonthlyReport(String month, List<ReportRow> rows, BigDecimal totalGross,
                                BigDecimal totalCommission, long unpaidCount, DepositSummary deposits) {}
}
