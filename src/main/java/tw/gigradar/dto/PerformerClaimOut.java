package tw.gigradar.dto;

import java.time.LocalDateTime;
import tw.gigradar.model.Performer;

/** 管理者審核表演者認領時看的資料。 */
public record PerformerClaimOut(PerformerOut performer, String claimStatus, String claimantName, String claimantEmail,
                                boolean emailVerified, String claimNote, String proofOriginalName,
                                LocalDateTime proofSubmittedAt) {

    public static PerformerClaimOut from(Performer p) {
        var u = p.getUser();
        return new PerformerClaimOut(PerformerOut.from(p), p.effectiveClaimStatus().name(),
                u != null ? u.getDisplayName() : null,
                u != null ? u.getEmail() : null,
                u != null && u.isEmailVerified(),
                p.getClaimNote(), p.getClaimProofOriginalName(), p.getClaimProofSubmittedAt());
    }
}
