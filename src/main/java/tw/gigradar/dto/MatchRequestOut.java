package tw.gigradar.dto;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import tw.gigradar.model.MatchRequest;

public record MatchRequestOut(Integer id, Integer slotId, String status, String message, BigDecimal finalRent,
                              LocalDateTime createdAt, PerformerOut performer,
                              MatchingDtos.ApplicationForm form, long unreadMessages) {

    public static MatchRequestOut from(MatchRequest r) {
        return from(r, 0);
    }

    public static MatchRequestOut from(MatchRequest r, long unreadMessages) {
        return new MatchRequestOut(r.getId(), r.getSlot().getId(), r.getStatus().name(), r.getMessage(),
                r.getFinalRent(), r.getCreatedAt(), PerformerOut.from(r.getPerformer()),
                MatchingDtos.ApplicationForm.from(r), unreadMessages);
    }
}
