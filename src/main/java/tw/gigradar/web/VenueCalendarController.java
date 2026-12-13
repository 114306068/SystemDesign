package tw.gigradar.web;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tw.gigradar.dto.CalendarDtos.BlockoutCreate;
import tw.gigradar.dto.CalendarDtos.BlockoutOut;
import tw.gigradar.dto.CalendarDtos.VenueCalendarOut;
import tw.gigradar.security.AppUserDetails;
import tw.gigradar.service.VenueCalendarService;

/** 場地方行事曆。 */
@RestController
@RequestMapping("/api/me/venues/{venueId}")
public class VenueCalendarController {

    private final VenueCalendarService calendar;

    public VenueCalendarController(VenueCalendarService calendar) {
        this.calendar = calendar;
    }

    @GetMapping("/calendar")
    @Operation(summary = "場館某個月的行事曆：可租借空檔、場館演出、不開放時段")
    public VenueCalendarOut calendar(@AuthenticationPrincipal AppUserDetails me, @PathVariable int venueId,
                                     @RequestParam(required = false) String month) {
        YearMonth ym;
        try {
            ym = month == null || month.isBlank() ? YearMonth.now() : YearMonth.parse(month);
        } catch (DateTimeParseException e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "月份格式應為 YYYY-MM");
        }
        return calendar.calendar(me, venueId, ym);
    }

    @PostMapping("/blockouts")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "標記不開放／私人包場時段（不填時間代表整天）")
    public BlockoutOut addBlockout(@AuthenticationPrincipal AppUserDetails me, @PathVariable int venueId,
                                   @Valid @RequestBody BlockoutCreate req) {
        return calendar.addBlockout(me, venueId, req);
    }

    @DeleteMapping("/blockouts/{blockoutId}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "取消不開放時段")
    public void deleteBlockout(@AuthenticationPrincipal AppUserDetails me, @PathVariable int venueId,
                               @PathVariable int blockoutId) {
        calendar.deleteBlockout(me, venueId, blockoutId);
    }
}
