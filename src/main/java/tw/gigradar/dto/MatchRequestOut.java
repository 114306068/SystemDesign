package tw.gigradar.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import tw.gigradar.model.MatchRequest;

public record MatchRequestOut(Integer id, Integer slotId, String status, String message, BigDecimal finalRent,
                              LocalDateTime createdAt, PerformerOut performer,
                              MatchingDtos.ApplicationForm form, long unreadMessages,
                              TransactionOut payment, LocalDateTime paymentDeadline, boolean paymentExpired,
                              DepositOut deposit) {

    public static MatchRequestOut from(MatchRequest r) {
        return from(r, 0, null);
    }

    public static MatchRequestOut from(MatchRequest r, long unreadMessages, tw.gigradar.model.Transaction payment) {
        boolean paid = payment != null && payment.getPaymentStatus() == tw.gigradar.model.enums.PaymentStatus.paid;
        return new MatchRequestOut(r.getId(), r.getSlot().getId(), r.getStatus().name(), r.getMessage(),
                r.getFinalRent(), r.getCreatedAt(), PerformerOut.from(r.getPerformer()),
                MatchingDtos.ApplicationForm.from(r), unreadMessages, TransactionOut.fromNullable(payment),
                paid ? null : r.getRentPaymentDeadline(), r.isPaymentExpired(), null);
    }

    public MatchRequestOut withDeposit(tw.gigradar.model.Deposit d) {
        return new MatchRequestOut(id, slotId, status, message, finalRent, createdAt, performer, form, unreadMessages,
                payment, paymentDeadline, paymentExpired, DepositOut.fromNullable(d));
    }
}
