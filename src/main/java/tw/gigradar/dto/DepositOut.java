package tw.gigradar.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import tw.gigradar.model.Deposit;

/**
 * D7 押金。status：unpaid 待付款、held 平台保管中、refunded 已退還、applied 已抵扣場租、
 * forfeited 已沒收、voided 未付款作廢。pay_deadline 只在待付款時有值。
 */
public record DepositOut(Integer id, String kind, String label, BigDecimal amount, String status,
                         String paymentRef, String note, LocalDateTime createdAt, LocalDateTime payDeadline,
                         LocalDateTime paidAt, LocalDateTime settledAt, Integer matchRequestId, Integer eventId) {

    public static DepositOut from(Deposit d) {
        return new DepositOut(d.getId(), d.getKind().name(), d.getLabel(), d.getAmount(), d.getStatus().name(),
                d.getPaymentRef(), d.getNote(), d.getCreatedAt(),
                d.getStatus() == Deposit.Status.unpaid ? d.getPayDeadline() : null,
                d.getPaidAt(), d.getSettledAt(),
                d.getMatchRequest() != null ? d.getMatchRequest().getId() : null,
                d.getEvent() != null ? d.getEvent().getId() : null);
    }

    public static DepositOut fromNullable(Deposit d) {
        return d == null ? null : from(d);
    }
}
