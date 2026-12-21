package tw.gigradar.service;

import static tw.gigradar.service.Errors.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tw.gigradar.dto.DepositOut;
import tw.gigradar.model.Deposit;
import tw.gigradar.model.Event;
import tw.gigradar.model.MatchRequest;
import tw.gigradar.model.User;
import tw.gigradar.model.VenueSlot;
import tw.gigradar.model.enums.MatchStatus;
import tw.gigradar.repository.DepositRepository;
import tw.gigradar.repository.EventRepository;
import tw.gigradar.repository.UserRepository;
import tw.gigradar.security.AppUserDetails;

/**
 * 押金：防止主辦方亂申請檔期、亂發演出（規則見 {@link Deposit}）。
 *
 * <p>押金只用模擬金流，不會有真的錢進出。押金不是平台收入：檔期押金沒收時補償給場地方，
 * 演出押金沒收時由平台處理。
 */
@Service
@Transactional
public class DepositService {

    /** 檔期申請押金 = 場租分攤額 × 20%（四捨五入到元；場租為 0 時不收押金） */
    public static final BigDecimal SLOT_RATE = new BigDecimal("0.20");
    /** 自行發布演出的押金 */
    public static final BigDecimal EVENT_DEPOSIT = BigDecimal.valueOf(300);
    /** 演出結束後幾天退還演出押金（這段時間讓觀眾檢舉、管理者處理） */
    public static final int EVENT_REFUND_AFTER_DAYS = 3;

    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("MM/dd");

    private final DepositRepository deposits;
    private final EventRepository events;
    private final UserRepository users;
    private final NotifyService notifications;

    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    public DepositService(DepositRepository deposits, EventRepository events, UserRepository users,
                          NotifyService notifications) {
        this.deposits = deposits;
        this.events = events;
        this.users = users;
        this.notifications = notifications;
    }

    /** 檔期申請押金金額（依目前場租、名額分攤）。 */
    public static BigDecimal slotDepositOf(VenueSlot slot) {
        BigDecimal share = slot.getEffectiveRent()
                .divide(BigDecimal.valueOf(slot.getMaxPerformers()), 0, RoundingMode.HALF_UP);
        return share.multiply(SLOT_RATE).setScale(0, RoundingMode.HALF_UP);
    }

    // ---------- 建立 ----------

    /** 申請檔期時建立待付款的押金；場租為 0 時不收，回傳 null。 */
    public Deposit requireForApplication(MatchRequest r, Integer payerId) {
        BigDecimal amount = slotDepositOf(r.getSlot());
        if (amount.signum() <= 0) return null;
        VenueSlot slot = r.getSlot();
        String label = "檔期申請押金：" + slot.getVenue().getName() + " " + slot.getSlotDate().format(MONTH_DAY);
        return deposits.save(Deposit.forApplication(r, users.getReferenceById(payerId), label, amount,
                LocalDateTime.now()));
    }

    /** 主辦方自行發布演出時建立待付款的押金；付款前演出不公開。 */
    public Deposit requireForEvent(Event event, Integer payerId) {
        String label = "演出押金：" + event.getTitle() + " " + event.getEventDate().format(MONTH_DAY);
        if (label.length() > 200) label = label.substring(0, 200);
        return deposits.save(Deposit.forEvent(event, users.getReferenceById(payerId), label, EVENT_DEPOSIT,
                LocalDateTime.now()));
    }

    // ---------- 查詢 ----------

    @Transactional(readOnly = true)
    public List<DepositOut> mine(AppUserDetails me) {
        return deposits.findByPayerIdOrderByCreatedAtDescIdDesc(me.getId()).stream().map(DepositOut::from).toList();
    }

    @Transactional(readOnly = true)
    public Optional<Deposit> ofRequest(MatchRequest r) {
        return deposits.findByMatchRequestId(r.getId());
    }

    // ---------- 付款（模擬金流） ----------

    public DepositOut pay(AppUserDetails me, Integer depositId, boolean success) {
        Deposit d = deposits.lockById(depositId)
                .filter(x -> x.getPayer().getId().equals(me.getId()))
                .orElseThrow(() -> notFound("找不到這筆押金")); // 別人的押金不透露存在
        if (d.getStatus() != Deposit.Status.unpaid) throw conflict("這筆押金不是待付款狀態");
        if (LocalDateTime.now().isAfter(d.getPayDeadline())) {
            throw conflict("已超過 20 分鐘付款期限，" + (d.getKind() == Deposit.Kind.slot_application
                    ? "申請會自動取消，請重新申請" : "演出會自動刪除，請重新發布"));
        }
        MatchRequest r = d.getMatchRequest();
        if (r != null && r.getStatus() != MatchStatus.pending) throw conflict("這筆申請已經結束，不需要付押金");
        if (d.getKind() == Deposit.Kind.event_publish && d.getEvent() == null) throw conflict("這場演出已經刪除");
        if (!success) return DepositOut.from(d); // 模擬付款失敗：維持待付款，可以再付一次

        d.markPaid("MOCK-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(), LocalDateTime.now());
        if (d.getEvent() != null) d.getEvent().setHidden(false); // 付了押金演出才公開
        return DepositOut.from(d);
    }

    // ---------- 檔期申請押金：核准、退還、抵扣、沒收 ----------

    /** 場地方核准前：有押金就要先付。舊的申請（功能上線前）沒有押金，不擋。 */
    @Transactional(readOnly = true)
    public void checkPaidBeforeAccept(MatchRequest r) {
        deposits.findByMatchRequestId(r.getId())
                .filter(d -> d.getStatus() == Deposit.Status.unpaid)
                .ifPresent(d -> { throw conflict("主辦方還沒付押金，付款後才能核准"); });
    }

    /** 保管中的押金金額（核准時拿來抵扣場租），沒有就是 0。 */
    @Transactional(readOnly = true)
    public BigDecimal heldAmount(MatchRequest r) {
        return deposits.findByMatchRequestId(r.getId())
                .filter(d -> d.getStatus() == Deposit.Status.held)
                .map(Deposit::getAmount).orElse(BigDecimal.ZERO);
    }

    /** 申請沒成（婉拒、額滿、下架、主辦方取消）：已付的退還，還沒付的作廢。 */
    public void release(MatchRequest r, String reason) {
        deposits.findByMatchRequestId(r.getId()).ifPresent(d -> {
            if (d.getStatus() == Deposit.Status.held) {
                d.settle(Deposit.Status.refunded, reason, LocalDateTime.now());
                notifications.notifyUserMessage(d.getPayer(), d.getLabel() + " NT$" + d.getAmount().toPlainString()
                        + " 已退還（" + reason + "）。");
            } else if (d.getStatus() == Deposit.Status.unpaid) {
                d.settle(Deposit.Status.voided, reason, LocalDateTime.now());
            }
        });
    }

    /** 付清場租：押金抵扣場租。 */
    public void applyToRent(MatchRequest r) {
        deposits.findByMatchRequestId(r.getId())
                .filter(d -> d.getStatus() == Deposit.Status.held)
                .ifPresent(d -> d.settle(Deposit.Status.applied, "已抵扣場租", LocalDateTime.now()));
    }

    /** 核准後逾期沒付場租：押金沒收，補償給場地方。 */
    public void forfeit(MatchRequest r) {
        deposits.findByMatchRequestId(r.getId())
                .filter(d -> d.getStatus() == Deposit.Status.held)
                .ifPresent(d -> {
                    d.settle(Deposit.Status.forfeited, "核准後逾期未付場租，押金補償給場地方", LocalDateTime.now());
                    String amount = "NT$" + d.getAmount().toPlainString();
                    notifications.notifyUserMessage(d.getPayer(), d.getLabel() + " " + amount
                            + " 因逾期未付場租已沒收，補償給場地方。");
                    User owner = r.getSlot().getVenue().getOwner();
                    if (owner != null) {
                        notifications.notifyUserMessage(owner, "主辦方「" + r.getPerformer().getName()
                                + "」逾期未付場租，押金 " + amount + " 補償給場館。");
                    }
                });
    }

    // ---------- 演出押金：管理者沒收 ----------

    /** 管理者判定是假活動：沒收押金並下架演出。 */
    public DepositOut forfeitEvent(Integer eventId, String reason) {
        Deposit d = deposits.findByEventId(eventId).orElseThrow(() -> notFound("這場演出沒有押金"));
        if (d.getStatus() != Deposit.Status.held) throw conflict("只有保管中的押金可以沒收");
        String why = reason == null || reason.isBlank() ? "管理者判定為不實活動" : reason.strip();
        if (why.length() > 150) why = why.substring(0, 150);
        d.settle(Deposit.Status.forfeited, why, LocalDateTime.now());
        d.getEvent().setHidden(true);
        notifications.notifyUserMessage(d.getPayer(), d.getLabel() + " NT$" + d.getAmount().toPlainString()
                + " 已沒收，演出已下架（" + why + "）。");
        return DepositOut.from(d);
    }

    // ---------- 排程：逾期作廢、到期退還 ----------

    /**
     * 每 30 秒由排程呼叫：
     * 待付款超過 20 分鐘的押金作廢（申請一併取消、演出一併刪除）；
     * 檔期已過、場地方都沒處理的申請押金退還；演出結束 3 天後退還演出押金。回傳處理了幾筆。
     */
    public int settleDue(LocalDateTime now) {
        int count = 0;
        for (Deposit candidate : deposits.findByStatusAndPayDeadlineBefore(Deposit.Status.unpaid, now)) {
            Deposit d = candidate;
            entityManager.refresh(d, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE); // 鎖住並重新讀取
            if (d.getStatus() != Deposit.Status.unpaid) continue; // 剛好在這之前付款了
            d.settle(Deposit.Status.voided, "超過 20 分鐘未付押金", now);
            MatchRequest r = d.getMatchRequest();
            if (r != null && r.getStatus() == MatchStatus.pending) {
                r.setStatus(MatchStatus.cancelled);
                r.setDecidedAt(now);
                notifications.notifyUserMessage(d.getPayer(), "場地租借申請（" + d.getLabel().replace("檔期申請押金：", "")
                        + "）超過 20 分鐘未付押金，已自動取消。");
            }
            Event event = d.getEvent();
            if (event != null && event.isHidden()) {
                d.clearEvent();
                events.delete(event); // 沒付押金的演出從來沒公開過，直接刪掉，讓出這個場館時段
                notifications.notifyUserMessage(d.getPayer(), "演出「" + event.getTitle()
                        + "」超過 20 分鐘未付押金，已取消發布。");
            }
            count++;
        }
        LocalDate today = now.toLocalDate();
        for (Deposit d : deposits.findByKindAndStatus(Deposit.Kind.slot_application, Deposit.Status.held)) {
            MatchRequest r = d.getMatchRequest();
            if (r.getStatus() == MatchStatus.pending && r.getSlot().getSlotDate().isBefore(today)) {
                release(r, "檔期已過，場地方未處理申請");
                count++;
            }
        }
        for (Deposit d : deposits.findByKindAndStatus(Deposit.Kind.event_publish, Deposit.Status.held)) {
            Event event = d.getEvent();
            if (event == null || event.getEventDate().plusDays(EVENT_REFUND_AFTER_DAYS).isBefore(today)) {
                d.settle(Deposit.Status.refunded, "演出已結束", now);
                notifications.notifyUserMessage(d.getPayer(), d.getLabel() + " NT$" + d.getAmount().toPlainString()
                        + " 已退還（演出已結束）。");
                count++;
            }
        }
        return count;
    }
}
