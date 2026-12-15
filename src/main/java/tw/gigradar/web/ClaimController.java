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
import tw.gigradar.dto.MyPerformerOut;
import tw.gigradar.dto.PerformerClaimOut;
import tw.gigradar.dto.PerformerProfileUpdate;
import tw.gigradar.dto.VenueClaimOut;
import tw.gigradar.dto.VenueOut;
import tw.gigradar.security.AppUserDetails;
import tw.gigradar.service.ClaimService;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import org.springframework.core.io.FileSystemResource;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.multipart.MultipartFile;

/** D1 認領：表演者 / 場館與帳號綁定；認領已有的表演者與場館都要管理者審核。 */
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
    public MyPerformerOut myPerformer(@AuthenticationPrincipal AppUserDetails me) {
        return claims.myPerformer(me);
    }

    @PostMapping("/me/performer")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "申請認領表演者（填 performer_id，要管理者審核）或建立新的（填 name、genre）")
    public MyPerformerOut setupPerformer(@AuthenticationPrincipal AppUserDetails me, @Valid @RequestBody PerformerSetup req) {
        return claims.setupPerformer(me, req);
    }

    @PutMapping("/me/performer")
    @Operation(summary = "修改自己的表演者名稱、風格、簡介與社群連結")
    public MyPerformerOut updatePerformerProfile(@AuthenticationPrincipal AppUserDetails me,
                                                 @Valid @RequestBody PerformerProfileUpdate req) {
        return claims.updatePerformerProfile(me, req);
    }

    @PostMapping(value = "/me/performer/claim-proof", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "上傳表演者認領證明（審核中或被駁回時），可附說明")
    public MyPerformerOut uploadPerformerClaimProof(@AuthenticationPrincipal AppUserDetails me,
                                                    @RequestParam("file") MultipartFile file,
                                                    @RequestParam(value = "note", required = false) String note) {
        return claims.uploadPerformerClaimProof(me, file, note);
    }

    @DeleteMapping("/me/performer/claim")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    @Operation(summary = "取消還沒通過的表演者認領申請")
    public void cancelPerformerClaim(@AuthenticationPrincipal AppUserDetails me) {
        claims.cancelPerformerClaim(me);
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

    @PostMapping(value = "/me/venues/{venueId}/proof", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "上傳場地方審核證明")
    public VenueOut uploadVenueProof(@AuthenticationPrincipal AppUserDetails me,
                                     @PathVariable int venueId,
                                     @RequestParam("file") MultipartFile file) {
        return claims.uploadVenueProof(me, venueId, file);
    }

    @PostMapping(value = "/me/venues/{venueId}/tech-spec", consumes = org.springframework.http.MediaType.MULTIPART_FORM_DATA_VALUE)
    @Operation(summary = "上傳或更換場地技術規格表（PDF、圖片、Word、Excel）")
    public VenueOut uploadVenueTechSpec(@AuthenticationPrincipal AppUserDetails me,
                                        @PathVariable int venueId,
                                        @RequestParam("file") MultipartFile file) {
        return claims.uploadVenueTechSpec(me, venueId, file);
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

    @GetMapping("/admin/performer-claims")
    @Operation(summary = "待審核的表演者認領（管理者）")
    public List<PerformerClaimOut> pendingPerformerClaims() {
        return claims.pendingPerformerClaims();
    }

    @PostMapping("/admin/performers/{performerId}/approve")
    @Operation(summary = "核准表演者認領（管理者）")
    public PerformerClaimOut approvePerformer(@PathVariable int performerId) {
        return claims.decidePerformer(performerId, true);
    }

    @PostMapping("/admin/performers/{performerId}/reject")
    @Operation(summary = "駁回表演者認領（管理者）")
    public PerformerClaimOut rejectPerformer(@PathVariable int performerId) {
        return claims.decidePerformer(performerId, false);
    }

    @GetMapping("/admin/performers/{performerId}/claim-proof")
    @Operation(summary = "管理者下載表演者認領證明")
    public ResponseEntity<Resource> performerClaimProof(@PathVariable int performerId) {
        return fileResponse(claims.performerClaimProofPath(performerId));
    }

    @GetMapping("/admin/venues/{venueId}/proof")
    @Operation(summary = "管理者下載場館審核證明")
    public ResponseEntity<Resource> venueProof(@PathVariable int venueId) {
        return fileResponse(claims.venueProofPath(venueId));
    }

    @GetMapping("/admin/venues/{venueId}/tech-spec")
    @Operation(summary = "管理者下載場地技術規格表")
    public ResponseEntity<Resource> venueTechSpec(@PathVariable int venueId) {
        return fileResponse(claims.venueTechSpecPath(venueId));
    }

    private static ResponseEntity<Resource> fileResponse(java.nio.file.Path path) {
        String name = path.getFileName().toString();
        String lower = name.toLowerCase();
        MediaType mediaType = lower.endsWith(".pdf") ? MediaType.APPLICATION_PDF : MediaType.APPLICATION_OCTET_STREAM;
        Resource resource = new FileSystemResource(path);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename*=UTF-8''" +
                                java.net.URLEncoder.encode(name, StandardCharsets.UTF_8).replace("+", "%20"))
                .contentType(mediaType)
                .body(resource);
    }
}
