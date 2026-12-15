package tw.gigradar.service;

import static tw.gigradar.service.Errors.*;

import java.util.List;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDateTime;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tw.gigradar.dto.ClaimRequests.PerformerSetup;
import tw.gigradar.dto.ClaimRequests.VenueRegister;
import tw.gigradar.dto.MyPerformerOut;
import tw.gigradar.dto.PerformerClaimOut;
import tw.gigradar.dto.PerformerProfileUpdate;
import tw.gigradar.dto.VenueClaimOut;
import tw.gigradar.dto.VenueOut;
import tw.gigradar.model.Performer;
import tw.gigradar.model.Venue;
import tw.gigradar.model.enums.ClaimStatus;
import tw.gigradar.model.enums.UserRole;
import tw.gigradar.repository.PerformerRepository;
import tw.gigradar.repository.UserRepository;
import tw.gigradar.repository.VenueRepository;
import tw.gigradar.security.AppUserDetails;
import org.springframework.web.multipart.MultipartFile;

/**
 * D1 認領：爬蟲先建立表演者 / 場館（沒有帳號），之後由本人認領。
 *
 * <ul>
 *   <li>表演者：建立新的馬上生效；認領已有的要上傳證明 → pending → 管理者審核（一個帳號一團）。</li>
 *   <li>場館：場地方申請認領或登記新場館 → pending → 管理者審核 approved / rejected。
 *       通過後才能上架空檔（3.1）。</li>
 * </ul>
 */
@Service
@Transactional
public class ClaimService {

    private final PerformerRepository performers;
    private final VenueRepository venues;
    private final UserRepository users;
    private final Guard guard;
    private final NotifyService notify;

    public ClaimService(PerformerRepository performers, VenueRepository venues, UserRepository users, Guard guard,
                        NotifyService notify) {
        this.performers = performers;
        this.venues = venues;
        this.users = users;
        this.guard = guard;
        this.notify = notify;
    }

    // ---------- 表演者 ----------

    @Transactional(readOnly = true)
    public MyPerformerOut myPerformer(AppUserDetails me) {
        guard.requireRole(me, UserRole.performer, "表演者");
        return performers.findByUserId(me.getId()).map(MyPerformerOut::from)
                .orElseThrow(() -> notFound("還沒有表演者資料"));
    }

    /**
     * 建立新的表演者：馬上生效。
     * 認領平台上已有的表演者：先進入審核中，上傳證明、管理者核准後才能用這個名義發布與販售。
     */
    public MyPerformerOut setupPerformer(AppUserDetails me, PerformerSetup req) {
        guard.requireRole(me, UserRole.performer, "表演者");
        var existing = performers.findByUserId(me.getId());
        if (existing.isPresent()) {
            if (existing.get().effectiveClaimStatus() != ClaimStatus.rejected) {
                throw conflict("你已經有表演者資料了");
            }
            // 被駁回的認領可以放掉，改認領或建立別的
            existing.get().releaseClaim();
            performers.flush();
        }
        Performer performer;
        if (req.performerId() != null) {
            performer = performers.findById(req.performerId()).orElseThrow(() -> notFound("找不到這個表演者"));
            ClaimStatus status = performer.effectiveClaimStatus();
            if (status == ClaimStatus.pending) {
                throw conflict("這個表演者已經有人申請認領，正在審核中");
            }
            if (status == ClaimStatus.approved) {
                throw conflict("這個表演者已經被其他帳號認領了");
            }
            if (status == ClaimStatus.rejected) {
                performer.releaseClaim(); // 別人被駁回的申請不擋新的申請
                performers.flush();
            }
            performer.setClaimStatus(ClaimStatus.pending);
        } else {
            String name = req.name() == null ? "" : req.name().strip();
            if (name.isEmpty()) {
                throw badRequest("請選擇要認領的表演者，或輸入新的表演者名稱");
            }
            if (performers.existsByName(name)) {
                throw conflict("已經有同名的表演者，請改用「認領」");
            }
            String genre = req.genre() == null || req.genre().isBlank() ? null : req.genre().strip();
            performer = performers.save(new Performer(name, genre));
            performer.setClaimStatus(ClaimStatus.approved);
        }
        performer.setUser(users.getReferenceById(me.getId()));
        return MyPerformerOut.from(performer);
    }

    public MyPerformerOut updatePerformerProfile(AppUserDetails me, PerformerProfileUpdate req) {
        Performer performer = guard.myPerformer(me); // 認領通過審核才能改公開資料
        String name = req.name().strip();
        if (!performer.getName().equalsIgnoreCase(name) && performers.existsByName(name)) {
            throw conflict("已經有同名的表演者，請改用其他名稱");
        }
        performer.setName(name);
        performer.setGenre(req.genre() == null || req.genre().isBlank() ? null : req.genre().strip());
        performer.setBio(req.bio() == null || req.bio().isBlank() ? null : req.bio().strip());
        if (req.profileType() != null) performer.setProfileType(req.profileType());
        List<String> links = req.socialLinks().stream().map(String::strip).filter(link -> !link.isEmpty()).toList();
        performer.getSocialLinks().clear();
        performer.getSocialLinks().addAll(links);
        performer.setSocialUrl(links.isEmpty() ? null : links.get(0));
        return MyPerformerOut.from(performer);
    }

    /** 上傳認領證明（例如官方社群帳號後台截圖、經紀合約），可附一段說明。被駁回後補件會重新送審。 */
    public MyPerformerOut uploadPerformerClaimProof(AppUserDetails me, MultipartFile file, String note) {
        guard.requireRole(me, UserRole.performer, "表演者");
        Performer performer = performers.findByUserId(me.getId()).orElseThrow(() -> notFound("還沒有表演者資料"));
        ClaimStatus status = performer.effectiveClaimStatus();
        if (status != ClaimStatus.pending && status != ClaimStatus.rejected) {
            throw conflict("這份表演者資料不需要審核");
        }
        String cleanNote = note == null ? null : note.strip();
        if (cleanNote != null && cleanNote.length() > 500) {
            throw badRequest("說明最多 500 個字");
        }
        StoredFile stored = storeVenueFile(file, "performer-claim-proofs", "認領證明文件", PROOF_EXTENSIONS);
        performer.setClaimProofOriginalName(stored.originalName());
        performer.setClaimProofStoragePath(stored.path());
        performer.setClaimProofSubmittedAt(LocalDateTime.now());
        performer.setClaimNote(cleanNote == null || cleanNote.isEmpty() ? null : cleanNote);
        performer.setClaimStatus(ClaimStatus.pending);
        return MyPerformerOut.from(performer);
    }

    /** 取消還沒通過的認領申請，之後可以改認領別的或自己建立。 */
    public void cancelPerformerClaim(AppUserDetails me) {
        guard.requireRole(me, UserRole.performer, "表演者");
        Performer performer = performers.findByUserId(me.getId()).orElseThrow(() -> notFound("還沒有表演者資料"));
        if (performer.isClaimApproved()) {
            throw conflict("已通過審核的表演者資料不能取消");
        }
        performer.releaseClaim();
    }

    // ---------- 場館 ----------

    @Transactional(readOnly = true)
    public List<VenueOut> myVenues(AppUserDetails me) {
        guard.requireRole(me, UserRole.venue, "場地方");
        return venues.findByOwnerIdOrderByNameAsc(me.getId()).stream().map(VenueOut::from).toList();
    }

    /** 申請認領爬蟲建立的場館。被拒絕過的場館可以重新申請。 */
    public VenueOut claimVenue(AppUserDetails me, Integer venueId) {
        guard.requireRole(me, UserRole.venue, "場地方");
        Venue venue = venues.findById(venueId).orElseThrow(() -> notFound("找不到這個場館"));
        if (venue.getClaimStatus() == ClaimStatus.pending || venue.getClaimStatus() == ClaimStatus.approved) {
            throw conflict(Guard.isOwner(me, venue) ? "你已經申請過這個場館了" : "這個場館已經有人認領或正在審核中");
        }
        venue.setOwner(users.getReferenceById(me.getId()));
        venue.setClaimStatus(ClaimStatus.pending);
        return VenueOut.from(venue);
    }

    /** 登記平台上還沒有的場館，同樣要等管理者審核。 */
    public VenueOut registerVenue(AppUserDetails me, VenueRegister req) {
        guard.requireRole(me, UserRole.venue, "場地方");
        String name = req.name().strip();
        if (venues.existsByName(name)) {
            throw conflict("已經有同名的場館，請改用「申請認領」");
        }
        Venue venue = new Venue(name, req.district().strip());
        venue.setAddress(req.address() == null || req.address().isBlank() ? null : req.address().strip());
        venue.setCapacity(req.capacity());
        venue.setOwner(users.getReferenceById(me.getId()));
        venue.setClaimStatus(ClaimStatus.pending);
        return VenueOut.from(venues.save(venue));
    }

    public VenueOut uploadVenueProof(AppUserDetails me, Integer venueId, MultipartFile file) {
        Venue venue = ownVenueForUpload(me, venueId);
        StoredFile stored = storeVenueFile(file, "venue-proofs", "場地證明文件", PROOF_EXTENSIONS);
        venue.setProofOriginalName(stored.originalName());
        venue.setProofStoragePath(stored.path());
        venue.setProofSubmittedAt(LocalDateTime.now());
        if (venue.getClaimStatus() == ClaimStatus.rejected) {
            venue.setClaimStatus(ClaimStatus.pending);
        }
        return VenueOut.from(venue);
    }

    /** 上傳或更換場地技術規格表（舞台尺寸、音響燈光、器材清單等）。 */
    public VenueOut uploadVenueTechSpec(AppUserDetails me, Integer venueId, MultipartFile file) {
        Venue venue = ownVenueForUpload(me, venueId);
        StoredFile stored = storeVenueFile(file, "venue-tech-specs", "場地技術規格表", TECH_SPEC_EXTENSIONS);
        venue.setTechSpecOriginalName(stored.originalName());
        venue.setTechSpecStoragePath(stored.path());
        venue.setTechSpecSubmittedAt(LocalDateTime.now());
        if (venue.getClaimStatus() == ClaimStatus.rejected) {
            venue.setClaimStatus(ClaimStatus.pending);
        }
        return VenueOut.from(venue);
    }

    private static final List<String> PROOF_EXTENSIONS = List.of(".pdf", ".jpg", ".jpeg", ".png");
    private static final List<String> TECH_SPEC_EXTENSIONS =
            List.of(".pdf", ".jpg", ".jpeg", ".png", ".doc", ".docx", ".xls", ".xlsx");

    private record StoredFile(String originalName, String path) {}

    private Venue ownVenueForUpload(AppUserDetails me, Integer venueId) {
        guard.requireRole(me, UserRole.venue, "場地方");
        Venue venue = venues.findById(venueId).orElseThrow(() -> notFound("找不到這個場館"));
        if (!Guard.isOwner(me, venue)) {
            throw forbidden("只能上傳自己場館的文件");
        }
        return venue;
    }

    private StoredFile storeVenueFile(MultipartFile file, String folder, String label, List<String> extensions) {
        if (file == null || file.isEmpty()) {
            throw badRequest("請上傳" + label);
        }
        if (file.getSize() > 10 * 1024 * 1024) {
            throw badRequest(label + "不能超過 10 MB");
        }
        String originalName = file.getOriginalFilename();
        String lowerName = originalName == null ? "" : originalName.toLowerCase();
        String extension = extensions.stream().filter(lowerName::endsWith).findFirst()
                .orElseThrow(() -> badRequest(label + "僅支援 " + String.join("、",
                        extensions.stream().map(ext -> ext.substring(1).toUpperCase()).distinct().toList())));
        try {
            Path uploadDir = Path.of("uploads", folder);
            Files.createDirectories(uploadDir);
            Path target = uploadDir.resolve(UUID.randomUUID() + extension);
            Files.copy(file.getInputStream(), target, StandardCopyOption.REPLACE_EXISTING);
            return new StoredFile(originalName, target.toAbsolutePath().normalize().toString());
        } catch (IOException e) {
            throw badRequest(label + "儲存失敗：" + e.getMessage());
        }
    }

    public Path venueTechSpecPath(Integer venueId) {
        Venue venue = venues.findById(venueId).orElseThrow(() -> notFound("找不到這個場館"));
        if (venue.getTechSpecStoragePath() == null) {
            throw notFound("這個場館尚未上傳場地技術規格表");
        }
        return Path.of(venue.getTechSpecStoragePath());
    }

    public Path venueProofPath(Integer venueId) {
        Venue venue = venues.findById(venueId).orElseThrow(() -> notFound("找不到這個場館"));
        if (venue.getProofStoragePath() == null) {
            throw notFound("這個場館尚未上傳證明文件");
        }
        return Path.of(venue.getProofStoragePath());
    }

    // ---------- 管理者審核 ----------

    @Transactional(readOnly = true)
    public List<VenueClaimOut> pendingClaims() {
        return venues.findByClaimStatusOrderByIdAsc(ClaimStatus.pending).stream().map(VenueClaimOut::from).toList();
    }

    public VenueClaimOut decide(Integer venueId, boolean approve) {
        Venue venue = venues.findById(venueId).orElseThrow(() -> notFound("找不到這個場館"));
        if (venue.getClaimStatus() != ClaimStatus.pending) {
            throw conflict("這個場館目前沒有待審核的認領申請");
        }
        if (approve && (venue.getOwner() == null || !venue.getOwner().isEmailVerified())) {
            throw conflict("申請人尚未完成 Email 驗證，暫不能核准");
        }
        if (approve && venue.getTechSpecStoragePath() == null) {
            throw conflict("場地方尚未上傳場地技術規格表，暫不能核准");
        }
        venue.setClaimStatus(approve ? ClaimStatus.approved : ClaimStatus.rejected);
        return VenueClaimOut.from(venue);
    }

    @Transactional(readOnly = true)
    public List<PerformerClaimOut> pendingPerformerClaims() {
        return performers.findByClaimStatusOrderByIdAsc(ClaimStatus.pending).stream()
                .map(PerformerClaimOut::from).toList();
    }

    public PerformerClaimOut decidePerformer(Integer performerId, boolean approve) {
        Performer performer = performers.findById(performerId).orElseThrow(() -> notFound("找不到這個表演者"));
        if (performer.effectiveClaimStatus() != ClaimStatus.pending) {
            throw conflict("這個表演者目前沒有待審核的認領申請");
        }
        if (approve && !performer.getUser().isEmailVerified()) {
            throw conflict("申請人尚未完成 Email 驗證，暫不能核准");
        }
        if (approve && performer.getClaimProofStoragePath() == null) {
            throw conflict("申請人尚未上傳認領證明，暫不能核准");
        }
        performer.setClaimStatus(approve ? ClaimStatus.approved : ClaimStatus.rejected);
        notify.notifyUserMessage(performer.getUser(), approve
                ? "你認領「" + performer.getName() + "」的申請已通過，現在可以用這個名義發布演出與上架周邊。"
                : "你認領「" + performer.getName() + "」的申請未通過，可以補上證明文件重新送審，或改建立新的表演者資料。");
        return PerformerClaimOut.from(performer);
    }

    public Path performerClaimProofPath(Integer performerId) {
        Performer performer = performers.findById(performerId).orElseThrow(() -> notFound("找不到這個表演者"));
        if (performer.getClaimProofStoragePath() == null) {
            throw notFound("這個表演者尚未上傳認領證明");
        }
        return Path.of(performer.getClaimProofStoragePath());
    }
}
