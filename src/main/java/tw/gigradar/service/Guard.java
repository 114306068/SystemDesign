package tw.gigradar.service;

import static tw.gigradar.service.Errors.forbidden;
import static tw.gigradar.service.Errors.notFound;

import org.springframework.stereotype.Component;
import tw.gigradar.model.Performer;
import tw.gigradar.model.Venue;
import tw.gigradar.model.enums.ClaimStatus;
import tw.gigradar.model.enums.UserRole;
import tw.gigradar.repository.PerformerRepository;
import tw.gigradar.repository.VenueRepository;
import tw.gigradar.security.AppUserDetails;

/**
 * 角色與擁有權檢查：「這個人能不能動這筆資料」。
 * 網址層級的規則（要不要登入、是不是管理者）在 SecurityConfig；這裡處理要查資料庫才知道的部分。
 */
@Component
public class Guard {

    private final PerformerRepository performers;
    private final VenueRepository venues;

    public Guard(PerformerRepository performers, VenueRepository venues) {
        this.performers = performers;
        this.venues = venues;
    }

    public void requireRole(AppUserDetails me, UserRole role, String roleName) {
        if (me.getRole() != role) {
            throw forbidden("只有" + roleName + "帳號可以使用這個功能");
        }
    }

    /** 登入者認領的表演者。還沒認領就不能申請檔期、上架商品、買曝光。 */
    public Performer myPerformer(AppUserDetails me) {
        requireRole(me, UserRole.performer, "表演者");
        Performer performer = performers.findByUserId(me.getId())
                .orElseThrow(() -> forbidden("請先到「主辦方資料」建立或認領你的表演者資料"));
        switch (performer.effectiveClaimStatus()) {
            case pending -> throw forbidden("你的表演者認領還在等管理者審核，通過後才能使用這個功能");
            case rejected -> throw forbidden("你的表演者認領未通過審核，請到「主辦方資料」補件或改建立新的表演者");
            default -> { }
        }
        return performer;
    }

    /** 登入者管理的場館（不論審核狀態），例如查看行事曆、標記不開放日。 */
    public Venue myOwnedVenue(AppUserDetails me, Integer venueId) {
        requireRole(me, UserRole.venue, "場地方");
        Venue venue = venues.findById(venueId).orElseThrow(() -> notFound("找不到這個場館"));
        if (!isOwner(me, venue)) {
            throw forbidden("這不是你管理的場館");
        }
        return venue;
    }

    /** 登入者管理、而且已通過審核的場館。 */
    public Venue myApprovedVenue(AppUserDetails me, Integer venueId) {
        requireRole(me, UserRole.venue, "場地方");
        Venue venue = venues.findById(venueId).orElseThrow(() -> notFound("找不到這個場館"));
        if (!isOwner(me, venue)) {
            throw forbidden("這不是你管理的場館");
        }
        if (venue.getClaimStatus() != ClaimStatus.approved) {
            throw forbidden("場館認領通過管理者審核後，才能管理檔期");
        }
        return venue;
    }

    public static boolean isOwner(AppUserDetails me, Venue venue) {
        return venue.getOwner() != null && venue.getOwner().getId().equals(me.getId());
    }
}
