package tw.gigradar.repository;

import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import tw.gigradar.model.MatchRequest;
import tw.gigradar.model.enums.MatchStatus;

public interface MatchRequestRepository extends JpaRepository<MatchRequest, Integer> {
    java.util.List<MatchRequest> findByStatus(tw.gigradar.model.enums.MatchStatus status);
    List<MatchRequest> findBySlotIdOrderByCreatedAtAscIdAsc(Integer slotId);

    List<MatchRequest> findByPerformerIdOrderByCreatedAtDescIdDesc(Integer performerId);

    List<MatchRequest> findBySlotIdAndStatus(Integer slotId, MatchStatus status);

    long countBySlotIdAndStatus(Integer slotId, MatchStatus status);

    boolean existsBySlotIdAndPerformerId(Integer slotId, Integer performerId);
}
