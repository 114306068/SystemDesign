package tw.gigradar.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tw.gigradar.dto.ClaimRequests.PerformerSetup;
import tw.gigradar.dto.ClaimRequests.VenueRegister;
import tw.gigradar.dto.PerformerOut;
import tw.gigradar.dto.VenueClaimOut;
import tw.gigradar.dto.VenueOut;
import tw.gigradar.security.AppUserDetails;
import tw.gigradar.service.ClaimService;

/** D1 認領：表演者 / 場館與帳號綁定，場館認領要管理者審核。 */
@RestController
@RequestMapping("/api")
@Tag(name = "認領與審核")
public class ClaimController {

    private final ClaimService claims;

    public ClaimController(ClaimService claims) {
        this.claims = claims;
    }

    // ---------- 表演者 ----------

    @GetMapping("/me/performer")
    @Operation(summary = "我的表演者資料（表演者帳號；還沒建立回 404）")
    public PerformerOut myPerformer(@AuthenticationPrincipal AppUserDetails me) {
        return claims.myPerformer(me);
    }

    @PostMapping("/me/performer")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "認領表演者（填 performer_id）或建立新的（填 name、genre）")
    public PerformerOut setupPerformer(@AuthenticationPrincipal AppUserDetails me, @Valid @RequestBody PerformerSetup req) {
        return claims.setupPerformer(me, req);
    }

    // ---------- 場館 ----------

    @GetMapping("/me/venues")
    @Operation(summary = "我管理 / 申請中的場館（場地方帳號）")
    public List<VenueOut> myVenues(@AuthenticationPrincipal AppUserDetails me) {
        return claims.myVenues(me);
    }

    @PostMapping("/me/venues")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "登記新場館（等管理者審核）")
    public VenueOut registerVenue(@AuthenticationPrincipal AppUserDetails me, @Valid @RequestBody VenueRegister req) {
        return claims.registerVenue(me, req);
    }

    @PostMapping("/venues/{venueId}/claim")
    @Operation(summary = "申請認領場館（爬蟲建立的場館，等管理者審核）")
    public VenueOut claimVenue(@AuthenticationPrincipal AppUserDetails me, @PathVariable int venueId) {
        return claims.claimVenue(me, venueId);
    }

    // ---------- 管理者 ----------

    @GetMapping("/admin/venue-claims")
    @Operation(summary = "待審核的場館認領（管理者）")
    public List<VenueClaimOut> pendingClaims() {
        return claims.pendingClaims();
    }

    @PostMapping("/admin/venues/{venueId}/approve")
    @Operation(summary = "核准場館認領（管理者）")
    public VenueClaimOut approve(@PathVariable int venueId) {
        return claims.decide(venueId, true);
    }

    @PostMapping("/admin/venues/{venueId}/reject")
    @Operation(summary = "駁回場館認領（管理者）")
    public VenueClaimOut reject(@PathVariable int venueId) {
        return claims.decide(venueId, false);
    }
}
