package tw.gigradar.web;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import java.time.LocalDate;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import tw.gigradar.dto.AdminDtos.AdminEventOut;
import tw.gigradar.dto.AdminDtos.AdminEventPage;
import tw.gigradar.dto.AdminDtos.AdminEventUpdate;
import tw.gigradar.service.AdminEventService;

/** 管理者後台：修正有瑕疵的爬蟲演出資料（/api/admin/** 只限管理者，見 SecurityConfig）。 */
@RestController
@RequestMapping("/api/admin/events")
public class AdminController {

    private final AdminEventService adminEvents;

    public AdminController(AdminEventService adminEvents) {
        this.adminEvents = adminEvents;
    }

    @GetMapping
    @Operation(summary = "搜尋演出（含已隱藏），用演出名稱或表演者名稱")
    public AdminEventPage search(@RequestParam(required = false) String q,
                                 @RequestParam(name = "date_from", required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate from,
                                 @RequestParam(name = "show_hidden", defaultValue = "true") boolean showHidden,
                                 @RequestParam(defaultValue = "0") int page) {
        return adminEvents.search(q, from, showHidden, page);
    }

    @PutMapping("/{eventId}")
    @Operation(summary = "修正演出資料（之後爬蟲不再覆蓋）")
    public AdminEventOut update(@PathVariable int eventId, @Valid @RequestBody AdminEventUpdate req) {
        return adminEvents.update(eventId, req);
    }

    @PostMapping("/{eventId}/hide")
    @Operation(summary = "隱藏演出（爬錯、重複、不是演出；爬蟲不會再加回來）")
    public AdminEventOut hide(@PathVariable int eventId) {
        return adminEvents.setHidden(eventId, true);
    }

    @PostMapping("/{eventId}/unhide")
    @Operation(summary = "取消隱藏")
    public AdminEventOut unhide(@PathVariable int eventId) {
        return adminEvents.setHidden(eventId, false);
    }
}
