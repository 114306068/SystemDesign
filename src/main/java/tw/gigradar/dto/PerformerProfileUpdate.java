package tw.gigradar.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.List;

public record PerformerProfileUpdate(
        @NotBlank(message = "請輸入表演者名稱") @Size(max = 150, message = "名稱最多 150 字") String name,
        @Size(max = 50, message = "風格最多 50 字") String genre,
        @Size(max = 3000, message = "簡介最多 3000 字") String bio,
        @Size(max = 500) @Pattern(regexp = "^$|^https?://\\S+$|^/api/products/images/[0-9a-f-]+\\.(jpg|png|gif)$",
                message = "頭像必須是 http 或 https 網址或已上傳的圖片") String avatarUrl,
        @Size(max = 500) @Pattern(regexp = "^$|^https?://\\S+$|^/api/products/images/[0-9a-f-]+\\.(jpg|png|gif)$",
                message = "封面必須是 http 或 https 網址或已上傳的圖片") String coverUrl,
        @NotNull @Size(max = 6, message = "最多新增 6 個社群連結")
        List<@NotBlank @Size(max = 500) @Pattern(regexp = "^https?://\\S+$", message = "社群連結必須是 http 或 https 網址") String> socialLinks) {}
