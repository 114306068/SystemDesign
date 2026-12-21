package tw.gigradar.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import tw.gigradar.model.Event;

/** 管理者後台：修正爬蟲演出資料。 */
public final class AdminDtos {

    private AdminDtos() {}

    /** 後台列表多顯示：是否隱藏、是否已人工修正、資料來源、主辦方自行發布時的押金。 */
    public record AdminEventOut(EventOut event, boolean hidden, boolean adminEdited, String crawlSourceName,
                                tw.gigradar.dto.DepositOut deposit) {
        public static AdminEventOut from(Event e) {
            return from(e, null);
        }

        public static AdminEventOut from(Event e, tw.gigradar.model.Deposit deposit) {
            return new AdminEventOut(EventOut.from(e), e.isHidden(), e.isAdminEdited(),
                    e.getCrawlSource() != null ? e.getCrawlSource().getName() : null,
                    tw.gigradar.dto.DepositOut.fromNullable(deposit));
        }
    }

    /** 沒收演出押金的原因（可空白）。 */
    public record ForfeitRequest(@Size(max = 150, message = "原因最多 150 字") String reason) {}

    public record AdminEventPage(List<AdminEventOut> items, int page, int totalPages, long total) {}

    /** 修正演出：整筆覆蓋；performers 是表演者名稱清單（沒有的會自動建立）。 */
    public record AdminEventUpdate(
            @NotBlank(message = "請輸入演出名稱") @Size(max = 255, message = "演出名稱最多 255 字") String title,
            @NotNull(message = "請選擇場館") Integer venueId,
            @NotNull(message = "請輸入演出日期") LocalDate eventDate,
            LocalTime startTime,
            @Size(max = 50) String category,
            @Size(max = 50) String genre,
            String description,
            @Size(max = 500, message = "購票連結最多 500 字") String ticketUrl,
            @Size(max = 500, message = "資料來源連結最多 500 字") String sourceUrl,
            @Size(max = 20, message = "表演者最多 20 位")
            List<@NotBlank(message = "表演者名稱不能空白") @Size(max = 100, message = "表演者名稱最多 100 字") String> performers) {}
}
