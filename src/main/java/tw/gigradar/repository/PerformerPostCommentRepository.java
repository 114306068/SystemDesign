package tw.gigradar.repository;

import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import tw.gigradar.model.PerformerPostComment;

public interface PerformerPostCommentRepository extends JpaRepository<PerformerPostComment, Integer> {
    long countByPostId(Integer postId);

    List<PerformerPostComment> findTop20ByPostIdOrderByCreatedAtDescIdDesc(Integer postId);

    Optional<PerformerPostComment> findByIdAndPostId(Integer id, Integer postId);
}
