package tw.gigradar.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import tw.gigradar.model.MatchMessage;
import tw.gigradar.model.MatchRequest;

/** 租借申請的協商聊天。 */
public final class ChatDtos {

    private ChatDtos() {}

    public record ChatMessageOut(Integer id, String senderSide, String senderName, String body,
                                 LocalDateTime createdAt, boolean mine) {
        public static ChatMessageOut from(MatchMessage m, MatchMessage.Side mySide) {
            return new ChatMessageOut(m.getId(), m.getSenderSide().name(), m.getSender().getDisplayName(), m.getBody(),
                    m.getCreatedAt(), m.getSenderSide() == mySide);
        }
    }

    /** 聊天室：申請摘要＋訊息。canSend=false 代表申請已結束，只能查看。 */
    public record ChatThreadOut(Integer requestId, String status, String mySide, String performerName,
                                String venueName, LocalDate slotDate, LocalTime startTime, LocalTime endTime,
                                String eventTitle, boolean canSend, List<ChatMessageOut> messages) {
        public static ChatThreadOut from(MatchRequest r, MatchMessage.Side mySide, boolean canSend,
                                         List<ChatMessageOut> messages) {
            var slot = r.getSlot();
            return new ChatThreadOut(r.getId(), r.getStatus().name(), mySide.name(), r.getPerformer().getName(),
                    slot.getVenue().getName(), slot.getSlotDate(), slot.getStartTime(), slot.getEndTime(),
                    r.getEventTitle(), canSend, messages);
        }
    }

    public record ChatSend(@NotBlank(message = "請輸入訊息") @Size(max = 1000, message = "訊息最多 1000 字") String body) {}
}
