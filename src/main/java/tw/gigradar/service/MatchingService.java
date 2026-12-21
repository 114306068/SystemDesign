package tw.gigradar.service;

import static tw.gigradar.service.Errors.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tw.gigradar.dto.MatchRequestOut;
import tw.gigradar.dto.MatchingDtos.ApplyRequest;
import tw.gigradar.dto.MatchingDtos.MyRequestOut;
import tw.gigradar.dto.MatchingDtos.MySlotOut;
import tw.gigradar.dto.MatchingDtos.SlotCreate;
import tw.gigradar.dto.SlotOut;
import tw.gigradar.model.*;
import tw.gigradar.model.enums.EventSource;
import tw.gigradar.model.enums.MatchStatus;
import tw.gigradar.model.enums.PaymentStatus;
import tw.gigradar.model.enums.SlotStatus;
import tw.gigradar.model.enums.UserRole;
import tw.gigradar.repository.EventRepository;
import tw.gigradar.repository.MatchRequestRepository;
import tw.gigradar.repository.TransactionRepository;
import tw.gigradar.repository.VenueSlotRepository;
import tw.gigradar.security.AppUserDetails;

/**
 * 3.0 管理檔期與預訂。
 *
 * <pre>
 * 3.1 場地方上架空檔（open）
 * 3.3 表演者申請（pending）
 * 3.4 場地方確認（accepted）→ 檔期額滿時改成 booked，其他申請自動婉拒
 * 3.5 確認時建立演出（source_type = match）→ 通知追蹤者（2.3）→ 建立場租交易（5.1）
 * </pre>
 *
 * 共演檔期（max_performers &gt; 1）：每確認一組就把該團加進同一場演出；成交場租 = 實際場租 ÷ 組數。
 *
 * <p>押金（{@link DepositService}）：申請時要付場租分攤額的 20%，付了場地方才能核准；
 * 婉拒、額滿、下架、核准前取消就退還，付清場租時抵扣，核准後逾期沒付場租就沒收給場地方。
 *
 * <p>申請、取消、確認、婉拒與逾期取消都會改到同一個檔期的名額，所以動手前先鎖住檔期（SELECT … FOR UPDATE），
 * 同一個檔期的這些操作就會一筆一筆來，例如場地方同時按兩個「核准」也不會超過名額。
 */
@Service
@Transactional
public class MatchingService {

    private final VenueSlotRepository slots;
    private final MatchRequestRepository requests;
    private final EventRepository events;
    private final TransactionRepository transactions;
    private final NotifyService notifyService;
    private final BillingService billing;
    private final Guard guard;
    private final VenueCalendarService venueCalendar;
    private final MatchChatService chat;
    private final DepositService deposits;
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager entityManager;

    public MatchingService(VenueSlotRepository slots, MatchRequestRepository requests, EventRepository events,
                           TransactionRepository transactions, NotifyService notifyService, BillingService billing,
                           Guard guard, VenueCalendarService venueCalendar, MatchChatService chat,
                           DepositService deposits) {
        this.chat = chat;
        this.deposits = deposits;
        this.slots = slots;
        this.venueCalendar = venueCalendar;
        this.requests = requests;
        this.events = events;
        this.transactions = transactions;
        this.notifyService = notifyService;
        this.billing = billing;
        this.guard = guard;
    }

    @Transactional(readOnly = true)
    public SlotOut get(Integer slotId) {
        return SlotOut.from(findSlot(slotId));
    }

    // ---------- 3.1 場地方：上架 / 下架空檔 ----------

    public SlotOut create(AppUserDetails me, SlotCreate req) {
        Venue venue = guard.myApprovedVenue(me, req.venueId());
        // 不能上架當天的檔期（以台灣時間判斷，雲端主機是 UTC）
        if (!req.slotDate().isAfter(LocalDate.now(java.time.ZoneId.of("Asia/Taipei")))) {
            throw badRequest("不能上架當天或過去的檔期，最早只能上架明天");
        }
        if (!req.endTime().isAfter(req.startTime())) throw badRequest("結束時間要晚於開始時間");
        if (req.lastMinuteRent() != null && req.lastMinuteRent().compareTo(req.rent()) > 0) {
            throw badRequest("即期優惠價不能高於原場租");
        }
        LocalDateTime start = req.slotDate().atTime(req.startTime());
        if (req.applyDeadline() != null && req.applyDeadline().isAfter(start)) {
            throw badRequest("申請截止時間要早於檔期開始");
        }
        int max = req.allowCoPerformance() ? (req.maxPerformers() == null ? 2 : req.maxPerformers()) : 1;
        if (req.allowCoPerformance() && max < 2) throw badRequest("共演至少要 2 組");
        if (slots.existsByVenueIdAndSlotDateAndStartTime(venue.getId(), req.slotDate(), req.startTime())) {
            throw conflict("這個時段已經上架過了");
        }
        venueCalendar.requireSlotFree(venue, req.slotDate(), req.startTime(), req.endTime());
        VenueSlot slot = new VenueSlot(venue, req.slotDate(), req.startTime(), req.endTime(), req.rent());
        slot.setLastMinuteRent(req.lastMinuteRent());
        slot.setApplyDeadline(req.applyDeadline());
        slot.setAllowCoPerformance(req.allowCoPerformance());
        slot.setMaxPerformers(max);
        return SlotOut.from(slots.save(slot));
    }

    /** 下架：還在等待的申請一併婉拒。 */
    public SlotOut close(AppUserDetails me, Integer slotId) {
        VenueSlot slot = mySlot(me, slotId);
        if (slot.getStatus() != SlotStatus.open) throw conflict("只有開放中的檔期可以下架");
        slot.setStatus(SlotStatus.closed);
        rejectPending(slot, "檔期已下架");
        return SlotOut.from(slot);
    }

    @Transactional(readOnly = true)
    public List<MySlotOut> mySlots(AppUserDetails me) {
        guard.requireRole(me, UserRole.venue, "場地方");
        return slots.findByVenueOwnerIdOrderBySlotDateAscStartTimeAsc(me.getId()).stream()
                .map(s -> MySlotOut.from(s, requests.findBySlotIdOrderByCreatedAtAscIdAsc(s.getId()).stream()
                        .map(r -> MatchRequestOut.from(r, chat.unread(r, MatchMessage.Side.venue),
                                transactions.findByMatchRequestId(r.getId()).orElse(null))
                                .withDeposit(deposits.ofRequest(r).orElse(null)))
                        .toList()))
                .toList();
    }

    /** 某檔期的申請：只有該場館的場地方能看（申請留言不公開）。 */
    @Transactional(readOnly = true)
    public List<MatchRequestOut> slotRequests(AppUserDetails me, Integer slotId) {
        VenueSlot slot = mySlot(me, slotId);
        return requests.findBySlotIdOrderByCreatedAtAscIdAsc(slot.getId()).stream()
                .map(r -> MatchRequestOut.from(r, chat.unread(r, MatchMessage.Side.venue),
                        transactions.findByMatchRequestId(r.getId()).orElse(null))
                        .withDeposit(deposits.ofRequest(r).orElse(null))).toList();
    }

    // ---------- 3.3 表演者：申請 / 取消 ----------

    public MyRequestOut apply(AppUserDetails me, Integer slotId, ApplyRequest req) {
        Performer performer = guard.myPerformer(me);
        VenueSlot slot = lockSlot(findSlot(slotId));
        if (slot.getStatus() != SlotStatus.open) throw conflict("這個檔期已經不開放申請");
        if (slot.getSlotDate().isBefore(LocalDate.now())) throw conflict("這個檔期已經過了");
        if (slot.getApplyDeadline() != null && LocalDateTime.now().isAfter(slot.getApplyDeadline())) {
            throw conflict("已經超過申請截止時間");
        }
        if (requests.existsBySlotIdAndPerformerId(slotId, performer.getId())) throw conflict("你已經申請過這個檔期了");
        MatchRequest r = new MatchRequest(slot, performer, blankToNull(req.message()));
        r.fillForm(req.eventTitle().strip(), req.expectedAudience(), req.performerCount(), req.loadInTime(),
                req.ticketPrice(), blankToNull(req.techNeeds()), req.contactName().strip(), req.contactPhone().strip());
        requests.save(r);
        Deposit deposit = deposits.requireForApplication(r, me.getId()); // 付押金後場地方才能核准
        return MyRequestOut.from(r, null).withDeposit(deposit);
    }

    @Transactional(readOnly = true)
    public List<MyRequestOut> myRequests(AppUserDetails me) {
        Performer performer = guard.myPerformer(me);
        return requests.findByPerformerIdOrderByCreatedAtDescIdDesc(performer.getId()).stream()
                .map(r -> MyRequestOut.from(r, transactions.findByMatchRequestId(r.getId()).orElse(null),
                        chat.unread(r, MatchMessage.Side.performer)).withDeposit(deposits.ofRequest(r).orElse(null)))
                .toList();
    }

    public MyRequestOut cancel(AppUserDetails me, Integer requestId) {
        Performer performer = guard.myPerformer(me);
        MatchRequest r = requests.findById(requestId)
                .filter(x -> x.getPerformer().getId().equals(performer.getId()))
                .orElseThrow(() -> notFound("找不到這筆申請"));
        lockSlotOf(r);
        if (r.getStatus() != MatchStatus.pending) throw conflict("只有等待中的申請可以取消");
        r.setStatus(MatchStatus.cancelled);
        r.setDecidedAt(LocalDateTime.now());
        deposits.release(r, "主辦方取消申請");
        return MyRequestOut.from(r, null).withDeposit(deposits.ofRequest(r).orElse(null));
    }

    // ---------- 3.4 場地方：確認 / 婉拒，3.5 建立演出 ----------

    public MatchRequestOut accept(AppUserDetails me, Integer requestId) {
        MatchRequest r = pendingRequestOfMySlot(me, requestId);
        VenueSlot slot = r.getSlot();
        if (slot.getStatus() != SlotStatus.open) throw conflict("這個檔期已經額滿或下架");
        deposits.checkPaidBeforeAccept(r);

        BigDecimal share = slot.getEffectiveRent()
                .divide(BigDecimal.valueOf(slot.getMaxPerformers()), 0, RoundingMode.HALF_UP);
        r.setStatus(MatchStatus.accepted);
        r.setFinalRent(share);
        r.setDecidedAt(LocalDateTime.now());

        Event event = addToEvent(slot, r.getPerformer(), r.getEventTitle());
        if (requests.countBySlotIdAndStatus(slot.getId(), MatchStatus.accepted) >= slot.getMaxPerformers()) {
            slot.setStatus(SlotStatus.booked);
            rejectPending(slot, "檔期已額滿"); // 額滿了，其他人的申請自動婉拒、押金退還
        }
        notifyService.notifyFollowers(event); // 2.3 通知追蹤這個表演者 / 場館 / 風格的人
        var payment = billing.chargeMatch(r); // 5.1 建立場租交易（表演者付款，平台抽成）
        payment.setDepositCredit(deposits.heldAmount(r).min(share)); // 已付的押金抵扣場租
        notifyService.notifyRentDue(r, payment.getAmountDue());
        return MatchRequestOut.from(r, 0, payment).withDeposit(deposits.ofRequest(r).orElse(null));
    }

    public MatchRequestOut reject(AppUserDetails me, Integer requestId) {
        MatchRequest r = pendingRequestOfMySlot(me, requestId);
        r.setStatus(MatchStatus.rejected);
        r.setDecidedAt(LocalDateTime.now());
        deposits.release(r, "場地方婉拒");
        return MatchRequestOut.from(r).withDeposit(deposits.ofRequest(r).orElse(null));
    }

    /** 3.5 第一組確認時建立演出；共演檔期之後確認的團加進同一場。 */
    private Event addToEvent(VenueSlot slot, Performer performer, String formTitle) {
        Event event = slot.getEvent();
        if (event != null && event.isHidden() && event.getPerformers().isEmpty()) {
            // 之前因逾期未付場租而下架的演出：換成這次的主辦方重新上架
            event.setHidden(false);
            event.setTitle(formTitle != null ? formTitle : performer.getName() + " 現場演出");
            event.setGenre(performer.getGenre());
        }
        if (event == null) {
            if (events.existsByVenueIdAndEventDateAndStartTime(slot.getVenue().getId(), slot.getSlotDate(), slot.getStartTime())) {
                throw conflict("這個場館在同一時段已經有其他演出");
            }
            String title = formTitle != null ? formTitle : performer.getName() + " 現場演出";
            event = new Event(title, slot.getVenue(), slot.getSlotDate(),
                    slot.getStartTime(), EventSource.match);
            event.setGenre(performer.getGenre());
            event = events.save(event);
            slot.setEvent(event);
        }
        event.getPerformers().add(performer);
        if (event.getPerformers().size() > 1) {
            event.setTitle(event.getPerformers().stream().map(Performer::getName).collect(Collectors.joining("、")) + " 共演");
        }
        return event;
    }

    /**
     * 核准後超過付款期限還沒付場租：取消這筆媒合、帳單作廢，把主辦方從演出移除；
     * 演出沒有其他表演者就下架，檔期重新開放（還沒過期的話）。回傳取消了幾筆。
     */
    public int cancelExpiredUnpaidRents(LocalDateTime now) {
        int count = 0;
        for (MatchRequest r : requests.findByStatus(MatchStatus.accepted)) {
            LocalDateTime deadline = r.getRentPaymentDeadline();
            if (deadline == null || !now.isAfter(deadline)) continue;
            var payment = transactions.findByMatchRequestId(r.getId()).orElse(null);
            if (payment == null || payment.getPaymentStatus() == PaymentStatus.paid) continue;
            lockSlotOf(r);
            if (r.getStatus() != MatchStatus.accepted) continue;

            payment.setPaymentStatus(PaymentStatus.failed);
            r.setStatus(MatchStatus.cancelled);
            r.setPaymentExpired(true);
            deposits.forfeit(r); // 押金沒收，補償給場地方
            VenueSlot slot = r.getSlot();
            Event event = slot.getEvent();
            if (event != null) {
                event.getPerformers().remove(r.getPerformer());
                // 沒有其他表演者就下架；演出留在檔期上，下次核准時重新使用（同場館同時段只能有一場演出）
                if (event.getPerformers().isEmpty()) event.setHidden(true);
            }
            if (slot.getStatus() == SlotStatus.booked && !slot.getSlotDate().isBefore(now.toLocalDate())) {
                slot.setStatus(SlotStatus.open);
            }
            notifyService.notifyRentExpired(r);
            count++;
        }
        return count;
    }

    private void rejectPending(VenueSlot slot, String reason) {
        for (MatchRequest other : requests.findBySlotIdAndStatus(slot.getId(), MatchStatus.pending)) {
            other.setStatus(MatchStatus.rejected);
            other.setDecidedAt(LocalDateTime.now());
            deposits.release(other, reason);
        }
    }

    private MatchRequest pendingRequestOfMySlot(AppUserDetails me, Integer requestId) {
        MatchRequest r = requests.findById(requestId).orElseThrow(() -> notFound("找不到這筆申請"));
        guard.myApprovedVenue(me, r.getSlot().getVenue().getId());
        lockSlotOf(r); // 等前一個核准做完，再看這筆申請是不是已經因額滿被婉拒
        if (r.getStatus() != MatchStatus.pending) throw conflict("這筆申請已經處理過了");
        return r;
    }

    private VenueSlot mySlot(AppUserDetails me, Integer slotId) {
        VenueSlot slot = findSlot(slotId);
        guard.myApprovedVenue(me, slot.getVenue().getId());
        return slot;
    }

    /** 鎖住檔期並重新讀取；同一個交易裡已經鎖過就不再鎖。 */
    private VenueSlot lockSlot(VenueSlot slot) {
        if (entityManager.getLockMode(slot) != jakarta.persistence.LockModeType.PESSIMISTIC_WRITE) {
            entityManager.flush(); // refresh 會丟掉還沒寫進資料庫的修改，先寫進去
            entityManager.refresh(slot, jakarta.persistence.LockModeType.PESSIMISTIC_WRITE);
        }
        return slot;
    }

    /** 鎖住申請所屬的檔期，再重新讀取這筆申請（拿鎖的期間別人可能已經改過它）。 */
    private void lockSlotOf(MatchRequest r) {
        lockSlot(r.getSlot());
        entityManager.refresh(r);
    }

    private VenueSlot findSlot(Integer slotId) {
        return slots.findById(slotId).orElseThrow(() -> notFound("找不到這個檔期"));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.strip();
    }
}
