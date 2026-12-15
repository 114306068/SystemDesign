package tw.gigradar.repository;

import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import tw.gigradar.model.User;

public interface UserRepository extends JpaRepository<User, Integer> {

    Optional<User> findByEmail(String email);
    Optional<User> findByEmailVerificationToken(String emailVerificationToken);
    Optional<User> findByPasswordResetTokenHash(String passwordResetTokenHash);

    boolean existsByEmail(String email);
}
