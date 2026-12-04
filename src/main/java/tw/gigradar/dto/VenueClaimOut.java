package tw.gigradar.dto;

import tw.gigradar.model.Venue;

/** 管理者審核用：場館與申請認領的帳號。 */
public record VenueClaimOut(VenueOut venue, String ownerName, String ownerEmail) {

    public static VenueClaimOut from(Venue v) {
        return new VenueClaimOut(VenueOut.from(v),
                v.getOwner() != null ? v.getOwner().getDisplayName() : null,
                v.getOwner() != null ? v.getOwner().getEmail() : null);
    }
}
