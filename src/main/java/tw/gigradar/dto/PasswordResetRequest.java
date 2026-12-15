package tw.gigradar.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;

/** 忘記密碼：輸入註冊的 Email，寄出重設連結。 */
public record PasswordResetRequest(
        @NotBlank(message = "請輸入 Email") @Email(message = "Email 格式不正確") String email) {}
