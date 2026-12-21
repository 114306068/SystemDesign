package tw.gigradar.dto;

import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;
import tw.gigradar.model.MatchRequest;
import tw.gigradar.model.Transaction;
import tw.gigradar.model.VenueSlot;

/** 3.0 媒合的輸入與輸出格式。 */
public final class MatchingDtos {

    private MatchingDtos() {}

    /** 3.1 上架空檔 */
    public record SlotCreate(
            @NotNull(message = "請選擇場館") Integer venueId,
            @NotNull(message = "請選擇日期") LocalDate slotDate,
            @NotNull(message = "請輸入開始時間") LocalTime startTime,
            @NotNull(message = "請輸入結束時間") LocalTime endTime,
            @NotNull(message = "請輸入場租") @DecimalMin(value = "0", message = "場租不能是負數") BigDecimal rent,
            @DecimalMin(value = "0", message = "即期優惠價不能是負數") BigDecimal lastMinuteRent,
            LocalDateTime applyDeadline,
            boolean allowCoPerformance,
            @Min(value = 1, message = "共演組數至少 1 組") @Max(value = 5, message = "共演最多 5 組") Integer maxPerformers) {}

    /** 3.3 申請空檔：主辦方填寫的申請表單 */
    public record ApplyRequest(
            @NotBlank(message = "請填寫演出名稱") @Size(max = 100, message = "演出名稱最多 100 字") String eventTitle,
            @NotNull(message = "請填寫預估觀眾人數") @Min(value = 1, message = "預估觀眾人數至少 1 人")
            @Max(value = 100000, message = "預估觀眾人數太大") Integer expectedAudience,
            @Min(value = 1, message = "演出人數至少 1 人") @Max(value = 200, message = "演出人數最多 200 人") Integer performerCount,
            LocalTime loadInTime,
            @Min(value = 0, message = "票價不能是負數") @Max(value = 100000, message = "票價太高") Integer ticketPrice,
            @Size(max = 1000, message = "技術需求最多 1000 字") String techNeeds,
            @NotBlank(message = "請填寫聯絡人") @Size(max = 50, message = "聯絡人最多 50 字") String contactName,
            @NotBlank(message = "請填寫聯絡電話")
            @Pattern(regexp = "^[0-9+()#\\- ]{6,30}$", message = "聯絡電話格式不正確") String contactPhone,
            @Size(max = 500, message = "留言最多 500 字") String message) {}

    /** 申請表單內容（給場地方與主辦方看）。 */
    public record ApplicationForm(String eventTitle, Integer expectedAudience, Integer performerCount,
                                  LocalTime loadInTime, Integer ticketPrice, String techNeeds,
                                  String contactName, String contactPhone) {
        public static ApplicationForm from(MatchRequest r) {
            if (r.getEventTitle() == null) return null;   // 舊申請沒有表單
            return new ApplicationForm(r.getEventTitle(), r.getExpectedAudience(), r.getPerformerCount(),
                    r.getLoadInTime(), r.getTicketPrice(), r.getTechNeeds(), r.getContactName(), r.getContactPhone());
        }
    }

    /** 場地方看自己的檔期：連同申請一起列出。 */
    public record MySlotOut(SlotOut slot, Integer eventId, List<MatchRequestOut> requests) {
        public static MySlotOut from(VenueSlot s, List<MatchRequestOut> requests) {
            return new MySlotOut(SlotOut.from(s), s.getEvent() != null ? s.getEvent().getId() : null, requests);
        }
    }

    /** 表演者看自己的申請：連同檔期與要付的場租。 */
    public record MyRequestOut(Integer id, String status, String message, BigDecimal finalRent,
                               LocalDateTime createdAt, SlotOut slot, Integer eventId, TransactionOut payment,
                               ApplicationForm form, long unreadMessages,
                               LocalDateTime paymentDeadline, boolean paymentExpired, DepositOut deposit) {
        public static MyRequestOut from(MatchRequest r, Transaction payment) {
            return from(r, payment, 0);
        }

        public static MyRequestOut from(MatchRequest r, Transaction payment, long unreadMessages) {
            var slot = r.getSlot();
            return new MyRequestOut(r.getId(), r.getStatus().name(), r.getMessage(), r.getFinalRent(),
                    r.getCreatedAt(), SlotOut.from(slot), slot.getEvent() != null ? slot.getEvent().getId() : null,
                    TransactionOut.fromNullable(payment), ApplicationForm.from(r), unreadMessages,
                    payment != null && payment.getPaymentStatus() == tw.gigradar.model.enums.PaymentStatus.paid
                            ? null : r.getRentPaymentDeadline(),
                    r.isPaymentExpired(), null);
        }

        public MyRequestOut withDeposit(tw.gigradar.model.Deposit d) {
            return new MyRequestOut(id, status, message, finalRent, createdAt, slot, eventId, payment, form,
                    unreadMessages, paymentDeadline, paymentExpired, DepositOut.fromNullable(d));
        }
    }
}
