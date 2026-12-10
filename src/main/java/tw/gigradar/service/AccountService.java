package tw.gigradar.service;

import java.security.SecureRandom;
import java.time.LocalDateTime;
import java.util.Base64;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;
import tw.gigradar.dto.PasswordChange;
import tw.gigradar.dto.ProfileUpdate;
import tw.gigradar.dto.RegisterRequest;
import tw.gigradar.model.User;
import tw.gigradar.model.enums.UserRole;
import tw.gigradar.repository.UserRepository;
import tw.gigradar.security.AppUserDetailsService;

/** 會員帳號：註冊、修改個人資料、修改密碼（D1）。 */
@Service
@Transactional
public class AccountService {

    private final UserRepository users;
    private final PasswordEncoder passwordEncoder;

    public AccountService(UserRepository users, PasswordEncoder passwordEncoder) {
        this.users = users;
        this.passwordEncoder = passwordEncoder;
    }

    public User register(RegisterRequest req) {
        if (req.role() == UserRole.admin) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不能自行註冊管理者帳號");
        }
        String email = AppUserDetailsService.normalizeEmail(req.email());
        User existing = users.findByEmail(email).orElse(null);
        if (existing != null) {
            // 同一個人想多一個身分：密碼對就幫原帳號加開這個身分，不另外建帳號
            if (!passwordEncoder.matches(req.password(), existing.getPasswordHash())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT,
                        "這個 Email 已經註冊過。要用同一個帳號加開身分，請輸入原本的密碼");
            }
            if (existing.hasRole(req.role())) {
                throw new ResponseStatusException(HttpStatus.CONFLICT, "這個帳號已經有這個身分了，請直接登入");
            }
            existing.addRole(req.role());
            existing.switchRole(req.role());
            return existing;
        }
        User user = new User(email, req.displayName().strip(), req.role(), passwordEncoder.encode(req.password()));
        user.setEmailVerified(false);
        createEmailVerification(user);
        return users.save(user);
    }

    @Transactional(readOnly = true)
    public User get(Integer userId) {
        return users.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "帳號不存在，請重新登入"));
    }

    public User updateProfile(Integer userId, ProfileUpdate req) {
        User user = get(userId);
        user.setDisplayName(req.displayName().strip());
        user.setPhone(blankToNull(req.phone()));
        user.setDistrict(blankToNull(req.district()));
        user.setFavoriteGenre(blankToNull(req.favoriteGenre()));
        return user; // 交易結束時 JPA 自動把修改寫回資料庫
    }

    /** 加開身分，並切換成這個身分。 */
    public User addRole(Integer userId, UserRole role) {
        if (role == UserRole.admin) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "不能自行加開管理者身分");
        }
        User user = get(userId);
        if (user.hasRole(role)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "這個帳號已經有這個身分了");
        }
        user.addRole(role);
        user.switchRole(role);
        return user;
    }

    /** 切換目前使用中的身分（只能切到已擁有的身分）。 */
    public User switchRole(Integer userId, UserRole role) {
        User user = get(userId);
        if (!user.hasRole(role)) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN, "這個帳號沒有這個身分，請先加開");
        }
        user.switchRole(role);
        return user;
    }

    public void changePassword(Integer userId, PasswordChange req) {
        User user = get(userId);
        if (!passwordEncoder.matches(req.currentPassword(), user.getPasswordHash())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "目前的密碼不正確");
        }
        user.setPasswordHash(passwordEncoder.encode(req.newPassword()));
    }

    public boolean isEmailVerified(Integer userId) {
        return get(userId).isEmailVerified();
    }

    @Transactional(readOnly = true)
    public boolean isEmailVerifiedByEmail(String email) {
        return users.findByEmail(AppUserDetailsService.normalizeEmail(email))
                .map(User::isEmailVerified)
                .orElse(false);
    }

    public String resendEmailVerification(Integer userId) {
        User user = get(userId);
        if (user.isEmailVerified()) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Email 已經驗證完成");
        }
        return createEmailVerification(user);
    }

    public void verifyEmail(String token) {
        if (token == null || token.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "驗證連結無效");
        }
        User user = users.findByEmailVerificationToken(token)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "驗證連結無效或已失效"));
        if (user.getEmailVerificationExpiry() == null ||
                user.getEmailVerificationExpiry().isBefore(LocalDateTime.now())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "驗證連結已過期，請重新寄送");
        }
        user.setEmailVerified(true);
        user.setEmailVerificationToken(null);
        user.setEmailVerificationExpiry(null);
    }

    private String createEmailVerification(User user) {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        user.setEmailVerificationToken(token);
        user.setEmailVerificationExpiry(LocalDateTime.now().plusHours(24));
        return token;
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
