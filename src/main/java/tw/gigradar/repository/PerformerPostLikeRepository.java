package tw.gigradar.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import tw.gigradar.model.PerformerPostLike;

public interface PerformerPostLikeRepository extends JpaRepository<PerformerPostLike, Integer> {
    long countByPostId(Integer postId);

    boolean existsByPostIdAndUserId(Integer postId, Integer userId);

    Optional<PerformerPostLike> findByPostIdAndUserId(Integer postId, Integer userId);
}
