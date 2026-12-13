package tw.gigradar.service;

import static tw.gigradar.service.Errors.conflict;
import static tw.gigradar.service.Errors.forbidden;
import static tw.gigradar.service.Errors.notFound;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tw.gigradar.dto.ChatDtos.ChatMessageOut;
import tw.gigradar.dto.ChatDtos.ChatSend;
import tw.gigradar.dto.ChatDtos.ChatThreadOut;
import tw.gigradar.model.MatchMessage;
import tw.gigradar.model.MatchMessage.Side;
import tw.gigradar.model.MatchRequest;
import tw.gigradar.model.User;
import tw.gigradar.model.enums.MatchStatus;
import tw.gigradar.model.enums.UserRole;
import tw.gigradar.repository.MatchMessageRepository;
import tw.gigradar.repository.MatchRequestRepository;
import tw.gigradar.repository.UserRepository;
import tw.gigradar.security.AppUserDetails;

/** 主辦方與場地方針對一筆租借申請協商：只有申請的主辦方與該場館的場地方看得到。 */
@Service
@Transactional
public class MatchChatService {

    private static final DateTimeFormatter MD = DateTimeFormatter.ofPattern("M/d");

    private final MatchRequestRepository requests;
    private final MatchMessageRepository messages;
    private final UserRepository users;
    private final NotifyService notifyService;

    public MatchChatService(MatchRequestRepository requests, MatchMessageRepository messages, UserRepository users,
                            NotifyService notifyService) {
        this.requests = requests;
        this.messages = messages;
        this.users = users;
        this.notifyService = notifyService;
    }

    /** 讀取聊天室，同時把自己這邊標記為已讀。 */
    public ChatThreadOut thread(AppUserDetails me, Integer requestId) {
        MatchRequest r = find(requestId);
        Side side = sideOf(me, r);
        markRead(r, side);
        return ChatThreadOut.from(r, side, canSend(r),
                messages.findByRequestIdOrderByCreatedAtAscIdAsc(r.getId()).stream()
                        .map(m -> ChatMessageOut.from(m, side)).toList());
    }

    public ChatMessageOut send(AppUserDetails me, Integer requestId, ChatSend req) {
        MatchRequest r = find(requestId);
        Side side = sideOf(me, r);
        if (!canSend(r)) throw conflict("這筆申請已經結束，只能查看先前的訊息");
        Side other = side == Side.performer ? Side.venue : Side.performer;
        boolean otherHadUnread = unread(r, other) > 0;

        User sender = users.getReferenceById(me.getId());
        MatchMessage saved = messages.save(new MatchMessage(r, sender, side, req.body().strip()));
        markRead(r, side);

        // 對方原本沒有未讀才發通知，避免連續訊息洗版
        User recipient = other == Side.venue ? r.getSlot().getVenue().getOwner() : r.getPerformer().getUser();
        if (!otherHadUnread && recipient != null) {
            var slot = r.getSlot();
            String who = side == Side.performer ? "主辦方「" + r.getPerformer().getName() + "」" : "場館「" + slot.getVenue().getName() + "」";
            notifyService.notifyUserMessage(recipient, who + "針對 " + slot.getSlotDate().format(MD) + " 檔期的租借申請傳來新訊息");
        }
        return ChatMessageOut.from(saved, side);
    }

    /** 這一方還沒讀的訊息數（對方在自己最後讀取之後傳的訊息）。 */
    @Transactional(readOnly = true)
    public long unread(MatchRequest r, Side side) {
        Side other = side == Side.performer ? Side.venue : Side.performer;
        LocalDateTime readAt = side == Side.performer ? r.getPerformerReadAt() : r.getVenueReadAt();
        return readAt == null
                ? messages.countByRequestIdAndSenderSide(r.getId(), other)
                : messages.countByRequestIdAndSenderSideAndCreatedAtAfter(r.getId(), other, readAt);
    }

    private static boolean canSend(MatchRequest r) {
        return r.getStatus() == MatchStatus.pending || r.getStatus() == MatchStatus.accepted;
    }

    private static void markRead(MatchRequest r, Side side) {
        if (side == Side.performer) r.setPerformerReadAt(LocalDateTime.now());
        else r.setVenueReadAt(LocalDateTime.now());
    }

    private MatchRequest find(Integer requestId) {
        return requests.findById(requestId).orElseThrow(() -> notFound("找不到這筆申請"));
    }

    /** 依登入者目前的身分判斷是哪一方；兩邊都不是就拒絕。 */
    private static Side sideOf(AppUserDetails me, MatchRequest r) {
        if (me == null) throw forbidden("請先登入");
        boolean isPerformer = r.getPerformer().getUser() != null && r.getPerformer().getUser().getId().equals(me.getId());
        var venueOwner = r.getSlot().getVenue().getOwner();
        boolean isVenue = venueOwner != null && venueOwner.getId().equals(me.getId());
        if (isPerformer && isVenue) return me.getRole() == UserRole.venue ? Side.venue : Side.performer;
        if (isPerformer) return Side.performer;
        if (isVenue) return Side.venue;
        throw forbidden("只有申請的主辦方與該場館的場地方可以查看這段對話");
    }
}
