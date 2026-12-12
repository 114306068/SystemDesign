package tw.gigradar.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import java.time.LocalDate;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tw.gigradar.dto.EventOut;
import tw.gigradar.dto.PerformerOut;
import tw.gigradar.dto.PerformerSocialDtos.DirectoryEntry;
import tw.gigradar.dto.PerformerSocialDtos.Profile;
import tw.gigradar.dto.VenueOut;
import tw.gigradar.model.User;
import tw.gigradar.model.Venue;
import tw.gigradar.model.enums.ClaimStatus;
import tw.gigradar.repository.EventRepository;
import tw.gigradar.repository.PerformerRepository;
import tw.gigradar.repository.VenueRepository;
import tw.gigradar.security.AppUserDetails;
import tw.gigradar.service.AccountService;
import tw.gigradar.service.PerformerSocialService;

/** 場館與表演者的基本資料（D1）。 */
@RestController
@RequestMapping("/api")
@Tag(name = "基本資料")
public class CatalogController {

    private final VenueRepository venues;
    private final PerformerRepository performers;
    private final EventRepository events;
    private final AccountService accounts;
    private final PerformerSocialService performerSocial;

    public CatalogController(VenueRepository venues, PerformerRepository performers,
                             EventRepository events, AccountService accounts, PerformerSocialService performerSocial) {
        this.venues = venues;
        this.performers = performers;
        this.events = events;
        this.accounts = accounts;
        this.performerSocial = performerSocial;
    }

    public record VenueCreate(
            @NotBlank(message = "請輸入場館名稱") String name,
            @NotBlank(message = "請選擇行政區") String district,
            @NotBlank(message = "請輸入詳細地址") String address,
            @NotNull(message = "請輸入容納人數") @Min(value = 1, message = "容納人數至少 1 人") Integer capacity) {}

    @GetMapping("/venues")
    @Transactional(readOnly = true)
    public List<VenueOut> venues(@RequestParam(required = false) String district) {
        var list = EventSpecs.has(district)
                ? venues.findByDistrictOrderByNameAsc(district)
                : venues.findAllByOrderByDistrictAscNameAsc();
        return list.stream().map(VenueOut::from).toList();
    }

    @GetMapping("/venues/mine")
    @Transactional(readOnly = true)
    @Operation(summary = "查詢目前場地方帳號管理的專屬場館")
    public List<VenueOut> myVenues(@AuthenticationPrincipal AppUserDetails me) {
        if (me == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "請先登入");
        }
        return venues.findAllByOrderByDistrictAscNameAsc().stream()
                .filter(v -> v.getOwner() != null && v.getOwner().getId().equals(me.getId()))
                .map(VenueOut::from)
                .toList();
    }

    @PostMapping("/venues")
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    @Operation(summary = "建立場地方專屬場館（每個場地方帳號限管理一個場館）")
    public VenueOut createVenue(@AuthenticationPrincipal AppUserDetails me,
                                @Valid @RequestBody VenueCreate req) {
        if (me == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "請先登入");
        }
        boolean isVenueOrAdmin = me.getAuthorities().stream()
                .anyMatch(a -> "ROLE_VENUE".equals(a.getAuthority()) || "ROLE_ADMIN".equals(a.getAuthority()));
        if (!isVenueOrAdmin) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "只有場地方帳號可以建立場館");
        }

        List<Venue> allVenues = venues.findAllByOrderByDistrictAscNameAsc();
        boolean alreadyHasVenue = allVenues.stream()
                .anyMatch(v -> v.getOwner() != null && v.getOwner().getId().equals(me.getId()));
        if (alreadyHasVenue) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "此場地方帳號已建立專屬場館，無需重複建立");
        }

        String trimmedName = req.name().trim();
        boolean duplicateName = allVenues.stream()
                .anyMatch(v -> v.getName().equalsIgnoreCase(trimmedName));
        if (duplicateName) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "場館名稱「" + trimmedName + "」已存在，請使用其他名稱");
        }

        User owner = accounts.get(me.getId());
        Venue venue = new Venue(trimmedName, req.district().trim());
        venue.setAddress(req.address().trim());
        venue.setCapacity(req.capacity());
        venue.setOwner(owner);
        venue.setClaimStatus(ClaimStatus.approved);

        return VenueOut.from(venues.save(venue));
    }

    @GetMapping("/districts")
    @Transactional(readOnly = true)
    public List<String> districts() {
        return venues.findDistinctDistricts();
    }

    @GetMapping("/genres")
    @Transactional(readOnly = true)
    public List<String> genres() {
        return events.findDistinctGenres();
    }

    @GetMapping("/performers")
    @Transactional(readOnly = true)
    public List<PerformerOut> performers(
            @RequestParam(name = "has_products", defaultValue = "false") boolean hasProducts,
            @RequestParam(name = "profiles_only", defaultValue = "false") boolean profilesOnly) {
        var list = hasProducts
                ? performers.findWithActiveProducts()
                : profilesOnly ? performers.findAllByUserIsNotNullOrderByNameAsc() : performers.findAllByOrderByNameAsc();
        if (hasProducts && profilesOnly) {
            list = list.stream().filter(performer -> performer.getUser() != null).toList();
        }
        return list.stream().map(PerformerOut::from).toList();
    }

    @GetMapping("/performers/directory")
    @Transactional(readOnly = true)
    public List<DirectoryEntry> performerDirectory(@AuthenticationPrincipal AppUserDetails me) {
        return performerSocial.directory(me);
    }

    @GetMapping("/performers/{performerId}")
    public Profile publicPerformerProfile(@PathVariable int performerId,
                                          @AuthenticationPrincipal AppUserDetails me) {
        return performerSocial.profile(performerId, me);
    }

    /** 表演者之後的演出（預購周邊時選取貨場次）。 */
    @GetMapping("/performers/{performerId}/events")
    @Transactional(readOnly = true)
    public List<EventOut> performerEvents(@PathVariable int performerId) {
        return events.findUpcomingByPerformer(performerId, LocalDate.now()).stream().map(EventOut::from).toList();
    }
}