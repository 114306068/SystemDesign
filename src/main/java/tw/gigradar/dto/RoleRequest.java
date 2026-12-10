package tw.gigradar.dto;

import jakarta.validation.constraints.NotNull;
import tw.gigradar.model.enums.UserRole;

/** 加開或切換身分：audience / performer / venue（不能自行加開管理者）。 */
public record RoleRequest(@NotNull(message = "請選擇身分") UserRole role) {}
