package tw.gigradar.repository;

import java.time.LocalDateTime;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import tw.gigradar.model.MatchMessage;

public interface MatchMessageRepository extends JpaRepository<MatchMessage, Integer> {

    List<MatchMessage> findByRequestIdOrderByCreatedAtAscIdAsc(Integer requestId);

    long countByRequestIdAndSenderSide(Integer requestId, MatchMessage.Side senderSide);

    long countByRequestIdAndSenderSideAndCreatedAtAfter(Integer requestId, MatchMessage.Side senderSide, LocalDateTime after);
}
