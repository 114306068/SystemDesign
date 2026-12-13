package tw.gigradar.service;

import static tw.gigradar.service.Errors.badRequest;
import static tw.gigradar.service.Errors.conflict;
import static tw.gigradar.service.Errors.notFound;

import java.time.LocalDate;
import java.time.LocalTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tw.gigradar.dto.CalendarDtos.BlockoutCreate;
import tw.gigradar.dto.CalendarDtos.BlockoutOut;
import tw.gigradar.dto.CalendarDtos.CalendarEvent;
import tw.gigradar.dto.CalendarDtos.CalendarSlot;
import tw.gigradar.dto.CalendarDtos.VenueCalendarOut;
import tw.gigradar.model.Event;
import tw.gigradar.model.Venue;
import tw.gigradar.model.VenueBlockout;
import tw.gigradar.model.VenueSlot;
import tw.gigradar.model.enums.SlotStatus;
import tw.gigradar.repository.EventRepository;
import tw.gigradar.repository.MatchRequestRepository;
import tw.gigradar.repository.VenueBlockoutRepository;
import tw.gigradar.repository.VenueSlotRepository;
import tw.gigradar.security.AppUserDetails;

/** 場地方行事曆：彙整空檔、場館演出、不開放時段，並檢查時段衝突。 */
@Service
@Transactional
public class VenueCalendarService {

    /** 演出沒有結束時間，先當作佔用開演後 3 小時。 */
    static final int EVENT_HOURS = 3;
    private static final DateTimeFormatter HM = DateTimeFormatter.ofPattern("HH:mm");

    private final VenueSlotRepository slots;
    private final EventRepository events;
    private final VenueBlockoutRepository blockouts;
    private final MatchRequestRepository requests;
    private final Guard guard;

    public VenueCalendarService(VenueSlotRepository slots, EventRepository events, VenueBlockoutRepository blockouts,
                                MatchRequestRepository requests, Guard guard) {
        this.slots = slots;
        this.events = events;
        this.blockouts = blockouts;
        this.requests = requests;
        this.guard = guard;
    }

    @Transactional(readOnly = true)
    public VenueCalendarOut calendar(AppUserDetails me, Integer venueId, YearMonth month) {
        Venue venue = guard.myOwnedVenue(me, venueId);
        LocalDate from = month.atDay(1);
        LocalDate to = month.atEndOfMonth();
        List<VenueSlot> monthSlots = slots.findByVenueIdAndSlotDateBetweenOrderBySlotDateAscStartTimeAsc(venue.getId(), from, to);
        Set<Integer> slotEventIds = slotEventIds(monthSlots);
        return new VenueCalendarOut(venue.getId(), month.toString(),
                monthSlots.stream()
                        .map(s -> CalendarSlot.from(s, requests.findBySlotIdOrderByCreatedAtAscIdAsc(s.getId())))
                        .toList(),
                events.findByVenueIdAndEventDateBetweenOrderByEventDateAscStartTimeAsc(venue.getId(), from, to).stream()
                        .filter(e -> !e.isHidden() && !slotEventIds.contains(e.getId()))   // 媒合成功的演出已經顯示在空檔上
                        .map(CalendarEvent::from)
                        .toList(),
                blockouts.findByVenueIdAndBlockDateBetweenOrderByBlockDateAscStartTimeAsc(venue.getId(), from, to).stream()
                        .map(BlockoutOut::from)
                        .toList());
    }

    public BlockoutOut addBlockout(AppUserDetails me, Integer venueId, BlockoutCreate req) {
        Venue venue = guard.myOwnedVenue(me, venueId);
        if (req.date().isBefore(LocalDate.now())) throw badRequest("日期不能早於今天");
        if ((req.startTime() == null) != (req.endTime() == null)) {
            throw badRequest("開始與結束時間要一起填；整天不開放就都不要填");
        }
        if (req.startTime() != null && !req.endTime().isAfter(req.startTime())) {
            throw badRequest("結束時間要晚於開始時間");
        }
        for (VenueSlot s : slots.findByVenueIdAndSlotDate(venue.getId(), req.date())) {
            if (s.getStatus() != SlotStatus.closed
                    && overlaps(req.startTime(), req.endTime(), s.getStartTime(), s.getEndTime())) {
                throw conflict("這段時間已有" + (s.getStatus() == SlotStatus.booked ? "已媒合的檔期" : "可租借空檔")
                        + "（" + range(s.getStartTime(), s.getEndTime()) + "）"
                        + (s.getStatus() == SlotStatus.open ? "，請先下架該空檔" : ""));
            }
        }
        String note = req.note() == null || req.note().isBlank() ? null : req.note().strip();
        return BlockoutOut.from(blockouts.save(new VenueBlockout(venue, req.date(), req.startTime(), req.endTime(), note)));
    }

    public void deleteBlockout(AppUserDetails me, Integer venueId, Integer blockoutId) {
        Venue venue = guard.myOwnedVenue(me, venueId);
        VenueBlockout b = blockouts.findById(blockoutId)
                .filter(x -> Objects.equals(x.getVenue().getId(), venue.getId()))
                .orElseThrow(() -> notFound("找不到這個不開放時段"));
        blockouts.delete(b);
    }

    /** 上架空檔前檢查：同場館同一天的其他空檔、不開放時段、已排定的演出。有衝突就丟 409。 */
    @Transactional(readOnly = true)
    public void requireSlotFree(Venue venue, LocalDate date, LocalTime start, LocalTime end) {
        List<VenueSlot> daySlots = slots.findByVenueIdAndSlotDate(venue.getId(), date);
        for (VenueSlot s : daySlots) {
            if (s.getStatus() != SlotStatus.closed && overlaps(start, end, s.getStartTime(), s.getEndTime())) {
                throw conflict("和已上架的空檔（" + range(s.getStartTime(), s.getEndTime()) + "）時間重疊");
            }
        }
        for (VenueBlockout b : blockouts.findByVenueIdAndBlockDate(venue.getId(), date)) {
            if (overlaps(start, end, b.getStartTime(), b.getEndTime())) {
                throw conflict("這段時間已標記為不開放"
                        + (b.isAllDay() ? "（整天）" : "（" + range(b.getStartTime(), b.getEndTime()) + "）")
                        + (b.getNote() == null ? "" : "：" + b.getNote()));
            }
        }
        Set<Integer> slotEventIds = slotEventIds(daySlots);
        for (Event e : events.findByVenueIdAndEventDate(venue.getId(), date)) {
            if (e.isHidden() || slotEventIds.contains(e.getId())) continue;
            LocalTime eStart = e.getStartTime();
            LocalTime eEnd = eStart == null ? null : eventEnd(eStart);
            if (overlaps(start, end, eStart, eEnd)) {
                throw conflict("這段時間場館已有演出「" + e.getTitle() + "」"
                        + (eStart == null ? "（未提供開演時間，視為整天）" : "（" + eStart.format(HM) + " 開演）"));
            }
        }
    }

    private static Set<Integer> slotEventIds(List<VenueSlot> list) {
        return list.stream().map(VenueSlot::getEvent).filter(Objects::nonNull).map(Event::getId).collect(Collectors.toSet());
    }

    private static LocalTime eventEnd(LocalTime start) {
        LocalTime end = start.plusHours(EVENT_HOURS);
        return end.isBefore(start) ? LocalTime.MAX : end;   // 跨午夜就算到當天結束
    }

    /** 兩段時間是否重疊；沒有時間代表整天。 */
    static boolean overlaps(LocalTime aStart, LocalTime aEnd, LocalTime bStart, LocalTime bEnd) {
        if (aStart == null || bStart == null) return true;
        return aStart.isBefore(bEnd) && bStart.isBefore(aEnd);
    }

    private static String range(LocalTime start, LocalTime end) {
        return start.format(HM) + "–" + end.format(HM);
    }
}
