package tw.gigradar.dto;

import java.time.LocalDateTime;
import java.util.List;
import tw.gigradar.model.User;

/** 登入者自己的資料（不含密碼）；roles 保留為單一目前角色的相容欄位。 */
public record MeOut(Integer id, String email, String displayName, String role, List<String> roles, String phone,
                    String district, String favoriteGenre, boolean emailVerified, LocalDateTime createdAt) {

    public static MeOut from(User u) {
        return new MeOut(u.getId(), u.getEmail(), u.getDisplayName(), u.getRole().name(),
                List.of(u.getRole().name()), u.getPhone(),
                u.getDistrict(), u.getFavoriteGenre(), u.isEmailVerified(), u.getCreatedAt());
    }
}
