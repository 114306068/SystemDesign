package tw.gigradar.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import tw.gigradar.model.MatchRequest;
import tw.gigradar.model.Transaction;
import tw.gigradar.model.VenueSlot;

/** 3.0 媒合的輸入與輸出格式。 */
public final class MatchingDtos {

    private MatchingDtos() {}

    /** 3.1 上架空檔 */
    public record SlotCreate(
            @NotNull(message = "請選擇場館") Integer venueId,
            @NotNull(message = "請選擇日期") LocalDate slotDate,
            @NotNull(message = "請輸入開始時間") LocalTime startTime,
            @NotNull(message = "請輸入結束時間") LocalTime endTime,
            @NotNull(message = "請輸入場租") @DecimalMin(value = "0", message = "場租不能是負數") BigDecimal rent,
            @DecimalMin(value = "0", message = "即期優惠價不能是負數") BigDecimal lastMinuteRent,
            LocalDateTime applyDeadline,
            boolean allowCoPerformance,
            @Min(value = 1, message = "共演組數至少 1 組") @Max(value = 5, message = "共演最多 5 組") Integer maxPerformers) {}

    /** 3.3 申請空檔 */
    public record ApplyRequest(@Size(max = 500, message = "留言最多 500 字") String message) {}

    /** 場地方看自己的檔期：連同申請一起列出。 */
    public record MySlotOut(SlotOut slot, Integer eventId, List<MatchRequestOut> requests) {
        public static MySlotOut from(VenueSlot s, List<MatchRequest> requests) {
            return new MySlotOut(SlotOut.from(s), s.getEvent() != null ? s.getEvent().getId() : null,
                    requests.stream().map(MatchRequestOut::from).toList());
        }
    }

    /** 表演者看自己的申請：連同檔期與要付的場租。 */
    public record MyRequestOut(Integer id, String status, String message, BigDecimal finalRent,
                               LocalDateTime createdAt, SlotOut slot, Integer eventId, TransactionOut payment) {
        public static MyRequestOut from(MatchRequest r, Transaction payment) {
            var slot = r.getSlot();
            return new MyRequestOut(r.getId(), r.getStatus().name(), r.getMessage(), r.getFinalRent(),
                    r.getCreatedAt(), SlotOut.from(slot), slot.getEvent() != null ? slot.getEvent().getId() : null,
                    TransactionOut.fromNullable(payment));
        }
    }
}
