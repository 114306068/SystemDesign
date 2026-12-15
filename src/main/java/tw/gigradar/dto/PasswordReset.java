package tw.gigradar.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 用重設連結裡的 token 設定新密碼。 */
public record PasswordReset(
        @NotBlank(message = "重設連結無效") String token,
        @NotBlank(message = "請輸入新密碼") @Size(min = 8, max = 100, message = "新密碼至少 8 個字元") String newPassword) {}
