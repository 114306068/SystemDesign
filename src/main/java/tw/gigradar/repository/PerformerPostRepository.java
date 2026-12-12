package tw.gigradar.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import tw.gigradar.model.PerformerPost;

public interface PerformerPostRepository extends JpaRepository<PerformerPost, Integer> {
    List<PerformerPost> findTop30ByPerformerIdOrderByCreatedAtDescIdDesc(Integer performerId);

    Optional<PerformerPost> findByIdAndPerformerId(Integer id, Integer performerId);
}
