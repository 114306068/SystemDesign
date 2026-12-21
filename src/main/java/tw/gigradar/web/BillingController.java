package tw.gigradar.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.Parameter;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.format.DateTimeParseException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tw.gigradar.dto.BillingDtos.CommissionRuleCreate;
import tw.gigradar.dto.BillingDtos.MockPayRequest;
import tw.gigradar.dto.BillingDtos.MonthlyReport;
import tw.gigradar.dto.BillingDtos.PromotionCreate;
import tw.gigradar.dto.BillingDtos.PromotionOut;
import tw.gigradar.dto.CommissionRuleOut;
import tw.gigradar.dto.TransactionOut;
import tw.gigradar.model.enums.CommissionRuleType;
import tw.gigradar.security.AppUserDetails;
import tw.gigradar.service.BillingService;
import tw.gigradar.service.Errors;

/** 5.0 結算抽成與推廣（規則見 BillingService）。 */
@RestController
@RequestMapping("/api")
@Tag(name = "5.0 帳務與推廣")
public class BillingController {

    private final BillingService billing;
    private final tw.gigradar.service.DepositService deposits;

    public BillingController(BillingService billing, tw.gigradar.service.DepositService deposits) {
        this.billing = billing;
        this.deposits = deposits;
    }

    // ---------- 押金 ----------

    @GetMapping("/me/deposits")
    @Operation(summary = "我的押金（申請檔期、自行發布演出）")
    public List<tw.gigradar.dto.DepositOut> myDeposits(@AuthenticationPrincipal AppUserDetails me) {
        return deposits.mine(me);
    }

    @PostMapping("/deposits/{depositId}/mock-pay")
    @Operation(summary = "模擬金流付押金（success=false 模擬失敗），20 分鐘內要付")
    public tw.gigradar.dto.DepositOut payDeposit(@AuthenticationPrincipal AppUserDetails me,
                                                 @PathVariable int depositId,
                                                 @RequestBody(required = false) MockPayRequest req) {
        boolean success = req == null || req.success() == null || req.success();
        return deposits.pay(me, depositId, success);
    }

    // ---------- 5.3 付款 ----------

    @GetMapping("/me/payments")
    @Operation(summary = "我要付的帳單（場租、曝光費、周邊訂單）")
    public List<TransactionOut> myPayments(@AuthenticationPrincipal AppUserDetails me) {
        return billing.myPayments(me);
    }

    @PostMapping("/payments/{txnId}/mock-pay")
    @Operation(summary = "5.3 模擬金流付款（success=false 模擬失敗）")
    public TransactionOut mockPay(@AuthenticationPrincipal AppUserDetails me, @PathVariable int txnId,
                                  @RequestBody(required = false) MockPayRequest req) {
        boolean success = req == null || req.success() == null || req.success();
        return billing.mockPay(me, txnId, success);
    }

    // ---------- 5.2 付費曝光 ----------

    @PostMapping("/promotions")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "5.2 購買付費曝光（NT$500，付款後演出在查詢結果置頂）")
    public PromotionOut buyPromotion(@AuthenticationPrincipal AppUserDetails me, @Valid @RequestBody PromotionCreate req) {
        return billing.buyPromotion(me, req);
    }

    @GetMapping("/me/promotions")
    @Operation(summary = "我買的付費曝光")
    public List<PromotionOut> myPromotions(@AuthenticationPrincipal AppUserDetails me) {
        return billing.myPromotions(me);
    }

    // ---------- 管理者 ----------

    @GetMapping("/admin/commission-rules/current")
    @Operation(summary = "目前生效的抽成規則（管理者）")
    public List<CommissionRuleOut> currentRules() {
        LocalDate today = LocalDate.now();
        return Arrays.stream(CommissionRuleType.values())
                .map(type -> billing.currentRule(type, today))
                .flatMap(Optional::stream)
                .map(CommissionRuleOut::from)
                .toList();
    }

    @PostMapping("/admin/commission-rules")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "調整抽成比例（新增一筆，從生效日起適用，舊帳不變）")
    public CommissionRuleOut addRule(@AuthenticationPrincipal AppUserDetails me,
                                     @Valid @RequestBody CommissionRuleCreate req) {
        return billing.addRule(me, req);
    }

    @GetMapping("/admin/reports/monthly")
    @Operation(summary = "5.4 月營運報表")
    public MonthlyReport monthlyReport(
            @Parameter(description = "月份，例：2026-12（預設本月）") @RequestParam(required = false) String month) {
        YearMonth ym;
        try {
            ym = month == null || month.isBlank() ? YearMonth.now() : YearMonth.parse(month);
        } catch (DateTimeParseException e) {
            throw Errors.badRequest("月份格式要像 2026-12");
        }
        return billing.monthlyReport(ym);
    }
}
