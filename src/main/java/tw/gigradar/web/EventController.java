package tw.gigradar.web;

import com.fasterxml.jackson.annotation.JsonAlias;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tw.gigradar.dto.EventOut;
import tw.gigradar.model.Event;
import tw.gigradar.model.Performer;
import tw.gigradar.model.Venue;
import tw.gigradar.model.enums.EventSource;
import tw.gigradar.repository.EventRepository;
import tw.gigradar.repository.PerformerRepository;
import tw.gigradar.repository.VenueRepository;
import tw.gigradar.security.AppUserDetails;
import tw.gigradar.service.BillingService;

/** 2.0 查詢與發布演出。 */
@RestController
@RequestMapping("/api/events")
@Tag(name = "2.0 演出查詢")
public class EventController {

    private final EventRepository events;
    private final VenueRepository venues;
    private final BillingService billing;
    private final PerformerRepository performers;
    private final tw.gigradar.service.DepositService deposits;

    public EventController(EventRepository events, VenueRepository venues, BillingService billing,
                           PerformerRepository performers,
                           tw.gigradar.service.DepositService deposits) {
        this.events = events;
        this.venues = venues;
        this.billing = billing;
        this.performers = performers;
        this.deposits = deposits;
    }

    public record EventCreate(
            @NotBlank(message = "請輸入演出名稱") String title,
            @JsonAlias({"venue_id", "venueId"}) Integer venueId,
            // 選「其他」時自己輸入的場館：venueId 留空，填名稱與地區
            @JsonAlias({"custom_venue_name", "customVenueName"}) String customVenueName,
            @JsonAlias({"custom_venue_district", "customVenueDistrict"}) String customVenueDistrict,
            @JsonAlias({"custom_venue_address", "customVenueAddress"}) String customVenueAddress,
            @NotNull(message = "請選擇演出日期") @JsonAlias({"event_date", "eventDate"}) LocalDate eventDate,
            @NotNull(message = "請輸入開演時間") @JsonAlias({"start_time", "startTime"}) LocalTime startTime,
            String category,
            String genre,
            String description,
            @JsonAlias({"ticket_url", "ticketUrl"}) String ticketUrl) {}

    @GetMapping
    @Transactional(readOnly = true)
    public List<EventOut> search(
            @Parameter(description = "起始日期（預設今天）")
            @RequestParam(name = "date_from", required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate dateFrom,
            @RequestParam(name = "date_to", required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate dateTo,
            @Parameter(description = "地區，例：大安區") @RequestParam(required = false) String district,
            @RequestParam(name = "venue_id", required = false) Integer venueId,
            @Parameter(description = "表演者名稱或別名（部分符合）") @RequestParam(required = false) String performer,
            @Parameter(description = "表演類型：music / comedy / theater / talk / other")
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String genre,
            @Parameter(description = "關鍵字（演出名稱）") @RequestParam(required = false) String q,
            @RequestParam(name = "source_type", required = false) EventSource sourceType,
            @Parameter(description = "每頁筆數") @RequestParam(defaultValue = "50") @Min(1) @Max(200) int limit,
            @Parameter(description = "第幾頁，從 0 開始。總筆數在回應標頭 X-Total-Count")
            @RequestParam(defaultValue = "0") @Min(0) int page,
            jakarta.servlet.http.HttpServletResponse response) {
        var spec = EventSpecs.searchEvents(dateFrom != null ? dateFrom : LocalDate.now(), dateTo, district, venueId,
                performer, category, genre, q, sourceType);
        var pageable = PageRequest.of(page, limit, Sort.by("eventDate", "startTime"));
        var promoted = billing.promotedToday();
        var result = events.findAll(spec, pageable);
        response.setHeader("X-Total-Count", String.valueOf(result.getTotalElements()));
        response.setHeader("X-Total-Pages", String.valueOf(result.getTotalPages()));
        return result.stream()
                .map(e -> EventOut.from(e, promoted.test(e)))
                .sorted(Comparator.comparing(EventOut::promoted).reversed())
                .toList();
    }

    @GetMapping("/{eventId}")
    @Transactional(readOnly = true)
    public EventOut get(@PathVariable int eventId) {
        return events.findById(eventId)
                .filter(e -> !e.isHidden())
                .map(EventOut::from)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到這場演出"));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    @Operation(summary = "主辦方 / 表演者發布新演出資訊（主辦方要付 NT$300 押金，付款後才公開，見 /api/me/deposits）")
    public EventOut create(@AuthenticationPrincipal AppUserDetails me,
                           @Valid @RequestBody EventCreate req) {
        if (me == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "請先登入");
        }
        boolean isAdmin = me.getAuthorities().stream().anyMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()));
        boolean isPerformerOrAdmin = isAdmin || me.getAuthorities().stream()
                .anyMatch(a -> "ROLE_PERFORMER".equals(a.getAuthority()));
        if (!isPerformerOrAdmin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有主辦方 / 表演者帳號可以發布演出");
        }

        Venue venue = resolveVenue(req);

        Event event = new Event(
                req.title().trim(),
                venue,
                req.eventDate(),
                req.startTime(),
                EventSource.performer
        );
        if (req.category() != null && !req.category().isBlank()) {
            event.setCategory(req.category().trim());
        }
        if (req.genre() != null && !req.genre().isBlank()) {
            event.setGenre(req.genre().trim());
        }
        if (req.description() != null && !req.description().isBlank()) {
            event.setDescription(req.description().trim());
        }
        if (req.ticketUrl() != null && !req.ticketUrl().isBlank()) {
            event.setTicketUrl(req.ticketUrl().trim());
        }
        // 發布者有表演者資料就掛上去：觀眾預購周邊時，取貨場次要是這組表演者的演出
        performers.findByUserId(me.getId()).filter(Performer::isClaimApproved)
                .ifPresent(p -> event.getPerformers().add(p));

        // 防止亂發活動：主辦方要先付押金，付款前演出不公開；20 分鐘內沒付就取消發布（管理者不用押金）
        if (!isAdmin) event.setHidden(true);
        try {
            Event saved = events.saveAndFlush(event);
            if (!isAdmin) deposits.requireForEvent(saved, me.getId());
            return EventOut.from(saved);
        } catch (DataIntegrityViolationException e) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "該場館在此日期與時間已有演出排程，請調整時間");
        }
    }

    /** 從清單選的場館直接用；選「其他」時同名場館沿用，沒有就新增一個未認領的場館。 */
    private Venue resolveVenue(EventCreate req) {
        if (req.venueId() != null) {
            return venues.findById(req.venueId())
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "找不到指定的演出場館"));
        }
        String name = req.customVenueName() == null ? "" : req.customVenueName().trim();
        String district = req.customVenueDistrict() == null ? "" : req.customVenueDistrict().trim();
        String address = req.customVenueAddress() == null ? "" : req.customVenueAddress().trim();
        if (name.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "請選擇演出場館，或輸入其他場館名稱");
        }
        if (name.length() > 150) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "場館名稱最多 150 個字");
        }
        var existing = venues.findFirstByNameIgnoreCase(name);
        if (existing.isPresent()) {
            return existing.get();
        }
        if (district.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "請選擇新場館所在地區");
        }
        if (district.length() > 20) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "地區名稱最多 20 個字");
        }
        if (address.length() > 255) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "場館地址最多 255 個字");
        }
        Venue created = new Venue(name, district);
        if (!address.isEmpty()) {
            created.setAddress(address);
        }
        return venues.saveAndFlush(created);
    }
}
