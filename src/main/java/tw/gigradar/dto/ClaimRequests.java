package tw.gigradar.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** 認領 / 建立表演者與場館的輸入格式。 */
public final class ClaimRequests {

    private ClaimRequests() {}

    /**
     * 表演者資料：填 performer_id 是認領爬蟲已建立的表演者；不填就用 name / genre 建立新的。
     */
    public record PerformerSetup(
            Integer performerId,
            @Size(max = 150, message = "名稱最多 150 字") String name,
            @Size(max = 50, message = "風格最多 50 字") String genre) {}

    /** 登記一間平台上還沒有的場館（建立後等管理者審核）。 */
    public record VenueRegister(
            @NotBlank(message = "請輸入場館名稱") @Size(max = 150, message = "名稱最多 150 字") String name,
            @NotBlank(message = "請輸入地區") @Size(max = 20, message = "地區最多 20 字") String district,
            @Size(max = 255, message = "地址最多 255 字") String address,
            @Min(value = 1, message = "容納人數至少 1 人") @Max(value = 100000, message = "容納人數太大") Integer capacity) {}
}
