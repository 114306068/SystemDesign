package tw.gigradar.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.format.annotation.DateTimeFormat.ISO;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;
import tw.gigradar.dto.MatchRequestOut;
import tw.gigradar.dto.MatchingDtos.ApplyRequest;
import tw.gigradar.dto.MatchingDtos.MyRequestOut;
import tw.gigradar.dto.MatchingDtos.MySlotOut;
import tw.gigradar.dto.MatchingDtos.SlotCreate;
import tw.gigradar.dto.SlotOut;
import tw.gigradar.repository.VenueSlotRepository;
import tw.gigradar.security.AppUserDetails;
import tw.gigradar.service.MatchingService;

/** 3.0 管理檔期與預訂（規則見 MatchingService）。 */
@RestController
@RequestMapping("/api")
@Tag(name = "3.0 場地媒合")
public class MatchingController {

    private final VenueSlotRepository slots;
    private final MatchingService matching;

    public MatchingController(VenueSlotRepository slots, MatchingService matching) {
        this.slots = slots;
        this.matching = matching;
    }

    // ---------- 3.2 查詢（不用登入） ----------

    @GetMapping("/slots")
    @Transactional(readOnly = true)
    @Operation(summary = "3.2 查詢可用空檔：只列 open、且尚未超過申請時限的檔期")
    public List<SlotOut> openSlots(
            @RequestParam(name = "date_from", required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate dateFrom,
            @RequestParam(name = "date_to", required = false) @DateTimeFormat(iso = ISO.DATE) LocalDate dateTo,
            @RequestParam(required = false) String district,
            @RequestParam(name = "co_performance_only", defaultValue = "false") boolean coPerformanceOnly) {
        var spec = EventSpecs.openSlots(dateFrom != null ? dateFrom : LocalDate.now(), dateTo, district, coPerformanceOnly);
        return slots.findAll(spec, Sort.by("slotDate", "startTime")).stream().map(SlotOut::from).toList();
    }

    @GetMapping("/slots/{slotId}")
    public SlotOut slot(@PathVariable int slotId) {
        return matching.get(slotId);
    }

    // ---------- 3.1 場地方 ----------

    @PostMapping("/slots")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "3.1 上架空檔（場地方，場館需已通過認領審核）")
    public SlotOut create(@AuthenticationPrincipal AppUserDetails me, @Valid @RequestBody SlotCreate req) {
        return matching.create(me, req);
    }

    @PostMapping("/slots/{slotId}/close")
    @Operation(summary = "下架空檔（等待中的申請一併婉拒）")
    public SlotOut close(@AuthenticationPrincipal AppUserDetails me, @PathVariable int slotId) {
        return matching.close(me, slotId);
    }

    @GetMapping("/me/slots")
    @Operation(summary = "我上架的檔期與收到的申請（場地方）")
    public List<MySlotOut> mySlots(@AuthenticationPrincipal AppUserDetails me) {
        return matching.mySlots(me);
    }

    @GetMapping("/slots/{slotId}/requests")
    @Operation(summary = "某檔期收到的申請（只有該場館的場地方能看）")
    public List<MatchRequestOut> requests(@AuthenticationPrincipal AppUserDetails me, @PathVariable int slotId) {
        return matching.slotRequests(me, slotId);
    }

    @PostMapping("/requests/{requestId}/accept")
    @Operation(summary = "3.4 確認申請 → 3.5 建立演出、通知追蹤者、建立場租交易")
    public MatchRequestOut accept(@AuthenticationPrincipal AppUserDetails me, @PathVariable int requestId) {
        return matching.accept(me, requestId);
    }

    @PostMapping("/requests/{requestId}/reject")
    @Operation(summary = "婉拒申請")
    public MatchRequestOut reject(@AuthenticationPrincipal AppUserDetails me, @PathVariable int requestId) {
        return matching.reject(me, requestId);
    }

    // ---------- 3.3 表演者 ----------

    @PostMapping("/slots/{slotId}/requests")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "3.3 申請空檔（表演者）")
    public MyRequestOut apply(@AuthenticationPrincipal AppUserDetails me, @PathVariable int slotId,
                              @Valid @RequestBody(required = false) ApplyRequest req) {
        return matching.apply(me, slotId, req);
    }

    @GetMapping("/me/requests")
    @Operation(summary = "我送出的申請（表演者），成交後附場租帳單")
    public List<MyRequestOut> myRequests(@AuthenticationPrincipal AppUserDetails me) {
        return matching.myRequests(me);
    }

    @PostMapping("/requests/{requestId}/cancel")
    @Operation(summary = "取消等待中的申請（表演者）")
    public MyRequestOut cancel(@AuthenticationPrincipal AppUserDetails me, @PathVariable int requestId) {
        return matching.cancel(me, requestId);
    }
}
