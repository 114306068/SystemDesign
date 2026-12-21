package tw.gigradar.service;

import static tw.gigradar.service.Errors.*;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.LinkedHashSet;
import java.util.Locale;
import java.util.Objects;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tw.gigradar.dto.AdminDtos.AdminEventOut;
import tw.gigradar.dto.AdminDtos.AdminEventPage;
import tw.gigradar.dto.AdminDtos.AdminEventUpdate;
import tw.gigradar.model.CrawlSuppression;
import tw.gigradar.model.Event;
import tw.gigradar.model.Performer;
import tw.gigradar.model.Venue;
import tw.gigradar.model.enums.EventSource;
import tw.gigradar.repository.CrawlSuppressionRepository;
import tw.gigradar.repository.EventRepository;
import tw.gigradar.repository.VenueRepository;

/**
 * 管理者修正有瑕疵的爬蟲演出：改名稱、時間、場館、陣容，或隱藏。
 * 改過的演出會標記 adminEdited，之後爬蟲合併時不覆蓋；爬蟲演出改了場館／日期／時間或被隱藏時，
 * 記下原本的組合（CrawlSuppression），爬蟲再抓到同一組資料就跳過。
 */
@Service
@Transactional
public class AdminEventService {

    private static final int PAGE_SIZE = 30;

    private final EventRepository events;
    private final VenueRepository venues;
    private final CrawlSuppressionRepository suppressions;
    private final DedupService dedup;
    private final tw.gigradar.repository.DepositRepository deposits;

    public AdminEventService(EventRepository events, VenueRepository venues,
                             CrawlSuppressionRepository suppressions, DedupService dedup,
                             tw.gigradar.repository.DepositRepository deposits) {
        this.events = events;
        this.venues = venues;
        this.suppressions = suppressions;
        this.dedup = dedup;
        this.deposits = deposits;
    }

    @Transactional(readOnly = true)
    public AdminEventPage search(String q, LocalDate from, boolean showHidden, int page) {
        String pattern = "%" + (q == null ? "" : q.strip().toLowerCase(Locale.ROOT)
                .replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")) + "%";
        LocalDate since = from != null ? from : LocalDate.now().minusDays(7);
        Page<Event> result = events.adminSearch(since, pattern, showHidden, PageRequest.of(Math.max(page, 0), PAGE_SIZE));
        return new AdminEventPage(result.getContent().stream().map(this::withDeposit).toList(),
                result.getNumber(), result.getTotalPages(), result.getTotalElements());
    }

    public AdminEventOut update(Integer eventId, AdminEventUpdate req) {
        Event event = events.findById(eventId).orElseThrow(() -> notFound("找不到這場演出"));
        Venue venue = venues.findById(req.venueId()).orElseThrow(() -> notFound("找不到這個場館"));
        requireHttpUrl(req.ticketUrl(), "購票連結");
        requireHttpUrl(req.sourceUrl(), "資料來源連結");

        boolean keyChanged = !Objects.equals(event.getVenue().getId(), venue.getId())
                || !Objects.equals(event.getEventDate(), req.eventDate())
                || !Objects.equals(event.getStartTime(), req.startTime());
        if (keyChanged) {
            boolean taken = events.findByVenueIdAndEventDate(venue.getId(), req.eventDate()).stream()
                    .anyMatch(other -> !other.getId().equals(event.getId())
                            && Objects.equals(other.getStartTime(), req.startTime()));
            if (taken) throw conflict("這個場館在同一天同一時間已經有其他演出");
            suppressOriginal(event, "管理者修正場館／日期／時間");
            event.setVenue(venue);
            event.setEventDate(req.eventDate());
            event.setStartTime(req.startTime());
        }

        event.setTitle(req.title().strip());
        event.setCategory(blankToNull(req.category()));
        event.setGenre(blankToNull(req.genre()));
        event.setDescription(blankToNull(req.description()));
        event.setTicketUrl(blankToNull(req.ticketUrl()));
        event.setSourceUrl(blankToNull(req.sourceUrl()));

        if (req.performers() != null) {
            LinkedHashSet<Performer> lineup = new LinkedHashSet<>();
            for (String name : req.performers()) {
                lineup.add(dedup.findOrCreatePerformer(name.strip(), event.getCategory(), event.getGenre()));
            }
            event.getPerformers().clear();
            event.getPerformers().addAll(lineup);
        }
        event.setAdminEdited(true);
        return withDeposit(events.save(event));
    }

    public AdminEventOut setHidden(Integer eventId, boolean hidden) {
        Event event = events.findById(eventId).orElseThrow(() -> notFound("找不到這場演出"));
        if (hidden) suppressOriginal(event, "管理者隱藏");
        event.setHidden(hidden);
        event.setAdminEdited(true);
        return withDeposit(event);
    }

    /** 爬蟲來的演出才需要擋：記下目前的場館＋日期＋時間（已經記過就不重複）。 */
    private void suppressOriginal(Event event, String note) {
        boolean crawled = event.getSourceType() == EventSource.crawler || event.getCrawlSource() != null;
        if (!crawled) return;
        Integer venueId = event.getVenue().getId();
        LocalDate date = event.getEventDate();
        LocalTime time = event.getStartTime();
        if (!suppressions.isSuppressed(venueId, date, time)) {
            suppressions.save(new CrawlSuppression(venueId, date, time, note + "：" + event.getTitle()));
        }
    }

    private static void requireHttpUrl(String url, String label) {
        if (url != null && !url.isBlank() && !url.strip().matches("(?i)^https?://\\S+$")) {
            throw badRequest(label + "要用 http:// 或 https:// 開頭");
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }

    private AdminEventOut withDeposit(Event e) {
        return AdminEventOut.from(e, deposits.findByEventId(e.getId()).orElse(null));
    }
}
