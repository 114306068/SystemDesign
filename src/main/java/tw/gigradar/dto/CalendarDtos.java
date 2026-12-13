package tw.gigradar.dto;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import tw.gigradar.model.Event;
import tw.gigradar.model.MatchRequest;
import tw.gigradar.model.Performer;
import tw.gigradar.model.VenueBlockout;
import tw.gigradar.model.VenueSlot;
import tw.gigradar.model.enums.MatchStatus;

/** 場地方行事曆：一個月內的可租借空檔、場館演出、不開放時段。 */
public final class CalendarDtos {

    private CalendarDtos() {}

    public record VenueCalendarOut(Integer venueId, String month, List<CalendarSlot> slots,
                                   List<CalendarEvent> events, List<BlockoutOut> blockouts) {}

    public record CalendarSlot(Integer id, LocalDate date, LocalTime startTime, LocalTime endTime, String status,
                               BigDecimal rent, BigDecimal lastMinuteRent, long pendingRequests,
                               List<String> acceptedPerformers, Integer eventId) {
        public static CalendarSlot from(VenueSlot s, List<MatchRequest> requests) {
            return new CalendarSlot(s.getId(), s.getSlotDate(), s.getStartTime(), s.getEndTime(), s.getStatus().name(),
                    s.getRent(), s.getLastMinuteRent(),
                    requests.stream().filter(r -> r.getStatus() == MatchStatus.pending).count(),
                    requests.stream().filter(r -> r.getStatus() == MatchStatus.accepted)
                            .map(r -> r.getPerformer().getName()).toList(),
                    s.getEvent() == null ? null : s.getEvent().getId());
        }
    }

    public record CalendarEvent(Integer id, LocalDate date, LocalTime startTime, String title, String sourceType,
                                List<String> performers) {
        public static CalendarEvent from(Event e) {
            return new CalendarEvent(e.getId(), e.getEventDate(), e.getStartTime(), e.getTitle(),
                    e.getSourceType() == null ? null : e.getSourceType().name(),
                    e.getPerformers().stream().map(Performer::getName).toList());
        }
    }

    public record BlockoutOut(Integer id, LocalDate date, LocalTime startTime, LocalTime endTime, String note) {
        public static BlockoutOut from(VenueBlockout b) {
            return new BlockoutOut(b.getId(), b.getBlockDate(), b.getStartTime(), b.getEndTime(), b.getNote());
        }
    }

    /** 新增不開放時段；開始與結束時間都不填代表整天。 */
    public record BlockoutCreate(@NotNull(message = "請選擇日期") LocalDate date,
                                 LocalTime startTime, LocalTime endTime,
                                 @Size(max = 100, message = "說明最多 100 字") String note) {}
}
