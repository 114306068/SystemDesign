package tw.gigradar.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import tw.gigradar.model.Transaction;

/**
 * D7 交易（一筆要付的錢）。gross_amount 是付款金額，commission_amount 是其中平台的收入。
 * description 是給人看的說明，例如「媒合場租：北岸 Live House 12/05」。
 */
public record TransactionOut(Integer id, String txnType, String description, BigDecimal grossAmount,
                             BigDecimal commissionRate, BigDecimal commissionAmount, String paymentStatus,
                             String paymentRef, LocalDateTime createdAt, LocalDateTime paidAt) {

    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("MM/dd");

    public static TransactionOut from(Transaction t) {
        return new TransactionOut(t.getId(), t.getTxnType().name(), describe(t), t.getGrossAmount(),
                t.getCommissionRate(), t.getCommissionAmount(), t.getPaymentStatus().name(), t.getPaymentRef(),
                t.getCreatedAt(), t.getPaidAt());
    }

    /** 可為 null 的版本（例如訂單還沒建立交易時）。 */
    public static TransactionOut fromNullable(Transaction t) {
        return t == null ? null : from(t);
    }

    private static String describe(Transaction t) {
        return switch (t.getTxnType()) {
            case match_commission -> {
                var slot = t.getMatchRequest().getSlot();
                yield "媒合場租：" + slot.getVenue().getName() + " " + slot.getSlotDate().format(MONTH_DAY);
            }
            case merch_commission -> "周邊訂單 #" + t.getOrder().getId();
            case promotion -> {
                var p = t.getPromotion();
                yield "付費曝光：" + p.getStartDate().format(MONTH_DAY) + "～" + p.getEndDate().format(MONTH_DAY);
            }
        };
    }
}
