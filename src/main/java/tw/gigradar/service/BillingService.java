package tw.gigradar.service;

import static tw.gigradar.service.Errors.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tw.gigradar.dto.BillingDtos.CommissionRuleCreate;
import tw.gigradar.dto.BillingDtos.DepositSummary;
import tw.gigradar.dto.BillingDtos.MonthlyReport;
import tw.gigradar.dto.BillingDtos.PromotionCreate;
import tw.gigradar.dto.BillingDtos.PromotionOut;
import tw.gigradar.dto.BillingDtos.ReportRow;
import tw.gigradar.dto.CommissionRuleOut;
import tw.gigradar.dto.TransactionOut;
import tw.gigradar.model.*;
import tw.gigradar.model.enums.CommissionRuleType;
import tw.gigradar.model.enums.OrderStatus;
import tw.gigradar.model.enums.PaymentStatus;
import tw.gigradar.model.enums.TxnType;
import tw.gigradar.repository.*;
import tw.gigradar.security.AppUserDetails;

/**
 * 5.0 結算抽成與推廣。
 *
 * <ul>
 *   <li>5.1 抽成：媒合成交、周邊下單時建立一筆交易（待付款），抽成比例取當下生效的規則並存進交易，日後改規則不影響舊帳。</li>
 *   <li>5.2 付費曝光：表演者花 NT$500 讓演出在查詢結果置頂。</li>
 *   <li>5.3 模擬金流：付款人按「付款」後回傳成功 / 失敗。周邊訂單付款成功才會變成 paid、才能取貨。</li>
 *   <li>5.4 月報表：依交易類型加總已付款的金額與平台收入。</li>
 * </ul>
 *
 * <p>誰付款：媒合場租與曝光費由表演者付，周邊訂單由買家付。
 */
@Service
@Transactional(readOnly = true)
public class BillingService {

    public static final BigDecimal PROMOTION_FEE = BigDecimal.valueOf(500);
    public static final int PROMOTION_MAX_DAYS = 30;

    private final CommissionRuleRepository rules;
    private final TransactionRepository transactions;
    private final PromotionRepository promotions;
    private final EventRepository events;
    private final UserRepository users;
    private final Guard guard;
    private final NotifyService notifications;
    private final DepositService deposits;
    private final DepositRepository depositRecords;

    public BillingService(CommissionRuleRepository rules, TransactionRepository transactions,
                          PromotionRepository promotions, EventRepository events, UserRepository users, Guard guard,
                          NotifyService notifications, DepositService deposits, DepositRepository depositRecords) {
        this.deposits = deposits;
        this.depositRecords = depositRecords;
        this.rules = rules;
        this.transactions = transactions;
        this.promotions = promotions;
        this.events = events;
        this.users = users;
        this.guard = guard;
        this.notifications = notifications;
    }

    /** 指定日期當下生效的抽成規則。 */
    public Optional<CommissionRule> currentRule(CommissionRuleType type, LocalDate on) {
        return rules.findFirstByRuleTypeAndEffectiveFromLessThanEqualOrderByEffectiveFromDescIdDesc(type, on);
    }

    // ---------- 5.1 建立交易 ----------

    /** 媒合成交：交易金額 = 成交場租。 */
    @Transactional
    public Transaction chargeMatch(MatchRequest request) {
        Transaction t = commission(TxnType.match_commission, CommissionRuleType.match, request.getFinalRent());
        t.setMatchRequest(request);
        return transactions.save(t);
    }

    /** 周邊下單：交易金額 = 訂單總額。 */
    @Transactional
    public Transaction chargeOrder(Order order) {
        Transaction t = commission(TxnType.merch_commission, CommissionRuleType.merch, order.getTotalAmount());
        t.setOrder(order);
        return transactions.save(t);
    }

    /** 抽成金額 = 交易金額 × 當下比例，四捨五入到元。沒有設定規則時不抽成。 */
    private Transaction commission(TxnType txnType, CommissionRuleType ruleType, BigDecimal gross) {
        BigDecimal rate = currentRule(ruleType, LocalDate.now()).map(CommissionRule::getRate).orElse(BigDecimal.ZERO);
        BigDecimal amount = gross.multiply(rate).setScale(0, RoundingMode.HALF_UP);
        return new Transaction(txnType, gross, rate, amount);
    }

    // ---------- 5.2 付費曝光 ----------

    @Transactional
    public PromotionOut buyPromotion(AppUserDetails me, PromotionCreate req) {
        Performer performer = guard.myPerformer(me);
        LocalDate today = LocalDate.now();
        if (req.startDate().isBefore(today)) throw badRequest("開始日期不能早於今天");
        if (req.endDate().isBefore(req.startDate())) throw badRequest("結束日期不能早於開始日期");
        if (req.startDate().plusDays(PROMOTION_MAX_DAYS - 1).isBefore(req.endDate())) {
            throw badRequest("一次最多推廣 " + PROMOTION_MAX_DAYS + " 天");
        }
        Event event = null;
        if (req.eventId() != null) {
            event = events.findById(req.eventId()).orElseThrow(() -> notFound("找不到這場演出"));
            if (!event.getPerformers().contains(performer)) throw forbidden("只能推廣自己的演出");
            if (event.isHidden()) throw conflict("這場演出還沒公開（押金未付或已下架），不能推廣");
        }
        Promotion promotion = promotions.save(new Promotion(performer, event, req.startDate(), req.endDate()));
        // 曝光費全部是平台收入
        Transaction t = new Transaction(TxnType.promotion, PROMOTION_FEE, BigDecimal.ONE, PROMOTION_FEE);
        t.setPromotion(promotion);
        return PromotionOut.from(promotion, transactions.save(t));
    }

    public List<PromotionOut> myPromotions(AppUserDetails me) {
        Performer performer = guard.myPerformer(me);
        return promotions.findByPerformerIdOrderByCreatedAtDescIdDesc(performer.getId()).stream()
                .map(p -> PromotionOut.from(p, transactions.findByPromotionId(p.getId()).orElse(null)))
                .toList();
    }

    /** 判斷演出今天是否在推廣中（已付款的曝光：指定該場，或沒指定場次但是該表演者的演出）。 */
    public Predicate<Event> promotedToday() {
        List<Promotion> active = promotions.findActivePaid(LocalDate.now(), PaymentStatus.paid);
        return event -> active.stream().anyMatch(p -> p.getEvent() != null
                ? p.getEvent().getId().equals(event.getId())
                : event.getPerformers().contains(p.getPerformer()));
    }

    // ---------- 5.3 模擬金流 ----------

    public List<TransactionOut> myPayments(AppUserDetails me) {
        return transactions.findByPayer(me.getId()).stream().map(TransactionOut::from).toList();
    }

    @Transactional
    public TransactionOut mockPay(AppUserDetails me, Integer txnId, boolean success) {
        Transaction t = transactions.findById(txnId).orElseThrow(() -> notFound("找不到這筆交易"));
        if (!me.getId().equals(payerId(t))) throw notFound("找不到這筆交易"); // 別人的帳單不透露存在
        if (t.getPaymentStatus() == PaymentStatus.paid) throw conflict("這筆已經付款了");
        Order order = t.getOrder();
        if (order != null && order.getStatus() == OrderStatus.cancelled) throw conflict("訂單已取消，不能付款");
        if (order != null && order.getPaymentMethod() != tw.gigradar.model.enums.PaymentMethod.online) {
            throw conflict("這筆訂單選擇現場付款或貨到付款，不需要線上付款");
        }
        if (order != null && order.getPaymentDeadline() != null && LocalDateTime.now().isAfter(order.getPaymentDeadline())) {
            throw conflict("已超過 20 分鐘付款期限，訂單會自動取消，請重新下單");
        }
        MatchRequest match = t.getMatchRequest();
        if (match != null && match.getStatus() != tw.gigradar.model.enums.MatchStatus.accepted) {
            throw conflict("這筆場地租借已經取消，不能付款");
        }
        if (match != null && match.getRentPaymentDeadline() != null
                && LocalDateTime.now().isAfter(match.getRentPaymentDeadline())) {
            throw conflict("已超過場租付款期限，這筆租借會自動取消");
        }

        // 模擬第三方金流回傳的交易編號
        t.setPaymentRef("MOCK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        if (success) {
            t.setPaymentStatus(PaymentStatus.paid);
            t.setPaidAt(LocalDateTime.now());
            if (order != null) {
                order.setStatus(OrderStatus.paid);
                notifications.notifyOrderPaid(order);
            }
            if (match != null) {
                deposits.applyToRent(match); // 押金抵扣場租
                notifications.notifyRentPaid(match, t);
            }
        } else {
            t.setPaymentStatus(PaymentStatus.failed); // 失敗可以再付一次
        }
        return TransactionOut.from(t);
    }

    /** 現場付款／貨到付款：由表演者在取貨或送達時確認收款。prefix 是交易編號前綴（ONSITE / COD）。 */
    @Transactional
    public void collectOffline(Order order, String prefix) {
        Transaction t = transactions.findByOrderId(order.getId())
                .orElseThrow(() -> conflict("找不到這筆訂單的帳單"));
        t.setPaymentRef(prefix + "-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase());
        t.setPaymentStatus(PaymentStatus.paid);
        t.setPaidAt(LocalDateTime.now());
        order.setStatus(OrderStatus.paid);
        notifications.notifyOfflinePaymentCollected(order);
    }

    private static Integer payerId(Transaction t) {
        User payer = switch (t.getTxnType()) {
            case match_commission -> t.getMatchRequest().getPerformer().getUser();
            case promotion -> t.getPromotion().getPerformer().getUser();
            case merch_commission -> t.getOrder().getUser();
        };
        return payer == null ? null : payer.getId();
    }

    // ---------- 管理者：抽成規則與 5.4 月報表 ----------

    @Transactional
    public CommissionRuleOut addRule(AppUserDetails me, CommissionRuleCreate req) {
        if (req.effectiveFrom().isBefore(LocalDate.now())) {
            throw badRequest("生效日不能早於今天（已成交的帳不能回頭改）");
        }
        CommissionRule rule = new CommissionRule(req.ruleType(), req.rate(), req.effectiveFrom(),
                users.getReferenceById(me.getId()));
        return CommissionRuleOut.from(rules.save(rule));
    }

    public MonthlyReport monthlyReport(YearMonth month) {
        LocalDateTime from = month.atDay(1).atStartOfDay();
        LocalDateTime to = month.plusMonths(1).atDay(1).atStartOfDay();

        Map<TxnType, ReportRow> byType = new EnumMap<>(TxnType.class);
        for (Object[] r : transactions.sumPaidByType(PaymentStatus.paid, from, to)) {
            TxnType type = (TxnType) r[0];
            byType.put(type, new ReportRow(type.name(), ((Number) r[1]).longValue(), toDecimal(r[2]), toDecimal(r[3])));
        }
        List<ReportRow> rows = new ArrayList<>();
        BigDecimal totalGross = BigDecimal.ZERO;
        BigDecimal totalCommission = BigDecimal.ZERO;
        for (TxnType type : TxnType.values()) { // 沒有交易的類型也列出來（0 筆）
            ReportRow row = byType.getOrDefault(type, new ReportRow(type.name(), 0, BigDecimal.ZERO, BigDecimal.ZERO));
            rows.add(row);
            totalGross = totalGross.add(row.grossAmount());
            totalCommission = totalCommission.add(row.commissionAmount());
        }
        long unpaid = transactions.countUnpaid(PaymentStatus.paid, from, to);
        return new MonthlyReport(month.toString(), rows, totalGross, totalCommission, unpaid,
                depositSummary(from, to));
    }

    private DepositSummary depositSummary(LocalDateTime from, LocalDateTime to) {
        Object[] collected = depositRecords.sumCollected(from, to).get(0);
        Map<Deposit.Status, Object[]> settled = new EnumMap<>(Deposit.Status.class);
        for (Object[] r : depositRecords.sumSettledByStatus(from, to)) settled.put((Deposit.Status) r[0], r);
        Object[] none = {null, 0L, BigDecimal.ZERO};
        Object[] refunded = settled.getOrDefault(Deposit.Status.refunded, none);
        Object[] applied = settled.getOrDefault(Deposit.Status.applied, none);
        Object[] forfeited = settled.getOrDefault(Deposit.Status.forfeited, none);
        return new DepositSummary(
                ((Number) collected[0]).longValue(), toDecimal(collected[1]),
                ((Number) refunded[1]).longValue(), toDecimal(refunded[2]),
                ((Number) applied[1]).longValue(), toDecimal(applied[2]),
                ((Number) forfeited[1]).longValue(), toDecimal(forfeited[2]));
    }

    private static BigDecimal toDecimal(Object o) {
        return o instanceof BigDecimal b ? b : new BigDecimal(o.toString());
    }
}
