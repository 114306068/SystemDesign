package tw.gigradar.dto;

import com.fasterxml.jackson.annotation.JsonUnwrapped;
import java.time.LocalDateTime;
import tw.gigradar.model.Performer;

/** 主辦方看自己的表演者資料：公開欄位再加上認領審核進度。 */
public record MyPerformerOut(@JsonUnwrapped PerformerOut performer, String claimStatus, String claimNote,
                             String claimProofOriginalName, LocalDateTime claimProofSubmittedAt) {

    public static MyPerformerOut from(Performer p) {
        return new MyPerformerOut(PerformerOut.from(p), p.effectiveClaimStatus().name(), p.getClaimNote(),
                p.getClaimProofOriginalName(), p.getClaimProofSubmittedAt());
    }
}
