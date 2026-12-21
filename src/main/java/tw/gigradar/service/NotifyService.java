package tw.gigradar.service;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tw.gigradar.model.Event;
import tw.gigradar.model.MatchRequest;
import tw.gigradar.model.Follow;
import tw.gigradar.model.Notification;
import tw.gigradar.model.Order;
import tw.gigradar.model.Performer;
import tw.gigradar.model.User;
import tw.gigradar.model.enums.FollowTarget;
import tw.gigradar.model.enums.ShippingStatus;
import tw.gigradar.repository.FollowRepository;
import tw.gigradar.repository.NotificationRepository;
import tw.gigradar.repository.UserRepository;

/** 建立追蹤演出與周邊訂單狀態通知。 */
@Service
@Transactional
public class NotifyService {

    private static final DateTimeFormatter MONTH_DAY = DateTimeFormatter.ofPattern("MM/dd");

    private final FollowRepository follows;
    private final NotificationRepository notifications;
    private final UserRepository users;

    public NotifyService(FollowRepository follows, NotificationRepository notifications, UserRepository users) {
        this.follows = follows;
        this.notifications = notifications;
        this.users = users;
    }

    /** @return 新建立的通知數 */
    public int notifyFollowers(Event event) {
        List<Integer> performerIds = event.getPerformers().stream().map(Performer::getId).toList();

        Set<Integer> userIds = new TreeSet<>(); // TreeSet：依 user id 排序，結果穩定
        addUsers(userIds, follows.findByTargetTypeAndVenueId(FollowTarget.venue, event.getVenue().getId()));
        if (!performerIds.isEmpty()) {
            addUsers(userIds, follows.findByTargetTypeAndPerformerIdIn(FollowTarget.performer, performerIds));
        }
        if (event.getGenre() != null) {
            addUsers(userIds, follows.findByTargetTypeAndGenre(FollowTarget.genre, event.getGenre()));
        }

        // 同一場演出不重複通知同一個人
        notifications.findByEventId(event.getId()).forEach(n -> userIds.remove(n.getUser().getId()));

        String names = event.getPerformers().isEmpty()
                ? event.getTitle()
                : event.getPerformers().stream().map(Performer::getName).collect(Collectors.joining("、"));
        String message = names + " 有新演出：" + event.getEventDate().format(MONTH_DAY) + " @ " + event.getVenue().getName();

        for (Integer uid : userIds) {
            notifications.save(new Notification(users.getReferenceById(uid), event, message));
        }
        notifications.flush();
        // TODO(2.3)：寄 Email —— 之後加一個排程掃 emailed_at IS NULL 的通知寄出
        return userIds.size();
    }

    public void notifyOrderCreated(Order order) {
        String buyerNote = switch (order.getPaymentMethod()) {
            case on_site -> "請在演出現場取貨時出示取貨碼並付款。";
            case cash_on_delivery -> "商品送達時再付款（貨到付款）。";
            case online -> "請在 20 分鐘內完成模擬付款，逾時會自動取消。";
        };
        notifyUser(order.getUser(), "周邊訂單 #" + order.getId() + " 已成功建立，" + buyerNote);
        User seller = order.getPerformer().getUser();
        if (seller != null && !seller.getId().equals(order.getUser().getId())) {
            String sellerNote = switch (order.getPaymentMethod()) {
                case on_site -> "（現場付款）";
                case cash_on_delivery -> "（貨到付款，可以開始備貨）";
                case online -> "";
            };
            notifyUser(seller, "收到新的周邊訂單 #" + order.getId() + sellerNote + "，請至周邊管理查看。");
        }
    }

    // ---------- 場地租借：場租付款 ----------

    private static final java.time.format.DateTimeFormatter MD_HM = java.time.format.DateTimeFormatter.ofPattern("M/d HH:mm");

    private static String slotLabel(MatchRequest r) {
        return r.getSlot().getVenue().getName() + " " + r.getSlot().getSlotDate().format(java.time.format.DateTimeFormatter.ofPattern("M/d"));
    }

    public void notifyRentDue(MatchRequest r, java.math.BigDecimal amountDue) {
        User performer = r.getPerformer().getUser();
        if (performer == null) return;
        boolean credited = amountDue.compareTo(r.getFinalRent()) < 0;
        notifyUser(performer, "場地租借（" + slotLabel(r) + "）已核准，請在 " + r.getRentPaymentDeadline().format(MD_HM)
                + " 前付場租 NT$" + amountDue.toPlainString()
                + (credited ? "（場租 NT$" + r.getFinalRent().toPlainString() + "，已扣除押金）" : "")
                + "，逾期會自動取消，押金也會沒收。");
    }

    public void notifyRentPaid(MatchRequest r, tw.gigradar.model.Transaction t) {
        User owner = r.getSlot().getVenue().getOwner();
        if (owner == null) return;
        notifyUser(owner, "主辦方「" + r.getPerformer().getName() + "」已付清場地租借（" + slotLabel(r) + "）的場租 NT$"
                + t.getGrossAmount().toPlainString() + "。");
    }

    public void notifyRentExpired(MatchRequest r) {
        User performer = r.getPerformer().getUser();
        if (performer != null) {
            notifyUser(performer, "場地租借（" + slotLabel(r) + "）超過付款期限未付場租，已自動取消。");
        }
        User owner = r.getSlot().getVenue().getOwner();
        if (owner != null) {
            notifyUser(owner, "主辦方「" + r.getPerformer().getName() + "」未在期限內付場租，場地租借（" + slotLabel(r)
                    + "）已自動取消，檔期重新開放。");
        }
    }

    public void notifyOrderExpired(Order order) {
        notifyUser(order.getUser(), "周邊訂單 #" + order.getId() + " 超過 20 分鐘未完成付款，已自動取消。");
    }

    /** 現場付款／貨到付款收到錢時，只通知買家（賣家自己按的收款）。 */
    public void notifyOfflinePaymentCollected(Order order) {
        notifyUser(order.getUser(), "周邊訂單 #" + order.getId() + " 已完成付款。");
    }

    public void notifyOrderPaid(Order order) {
        notifyUser(order.getUser(), "周邊訂單 #" + order.getId() + " 已完成付款。");
        User seller = order.getPerformer().getUser();
        if (seller != null && !seller.getId().equals(order.getUser().getId())) {
            notifyUser(seller, "周邊訂單 #" + order.getId() + " 已付款，可以開始備貨。");
        }
    }

    public void notifyShippingStatus(Order order, ShippingStatus status) {
        String message = switch (status) {
            case shipped -> "周邊訂單 #" + order.getId() + " 已寄出。";
            case delivered -> "周邊訂單 #" + order.getId() + " 已送達，請確認收件。";
            case preparing -> null;
        };
        if (message != null) notifyUser(order.getUser(), message);
    }

    public void notifyPickupCompleted(Order order) {
        notifyUser(order.getUser(), "周邊訂單 #" + order.getId() + " 已完成現場取貨。");
    }

    /** 給單一使用者的一般通知，例如租借協商有新訊息。 */
    public void notifyUserMessage(User user, String message) {
        notifyUser(user, message);
    }

    private void notifyUser(User user, String message) {
        notifications.save(new Notification(user, message));
    }

    private static void addUsers(Set<Integer> userIds, List<Follow> matched) {
        matched.forEach(f -> userIds.add(f.getUser().getId()));
    }
}
