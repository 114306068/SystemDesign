package tw.gigradar.dto;

import java.time.LocalDateTime;
import java.util.List;
import tw.gigradar.model.User;

/** 登入者自己的資料（不含密碼）。role 是目前使用中的身分，roles 是擁有的所有身分。 */
public record MeOut(Integer id, String email, String displayName, String role, List<String> roles, String phone,
                    String district, String favoriteGenre, boolean emailVerified, LocalDateTime createdAt) {

    public static MeOut from(User u) {
        return new MeOut(u.getId(), u.getEmail(), u.getDisplayName(), u.getRole().name(),
                u.getRoles().stream().map(Enum::name).toList(), u.getPhone(),
                u.getDistrict(), u.getFavoriteGenre(), u.isEmailVerified(), u.getCreatedAt());
    }
}
