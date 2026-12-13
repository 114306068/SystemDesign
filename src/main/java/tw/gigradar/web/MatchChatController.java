package tw.gigradar.web;

import io.swagger.v3.oas.annotations.Operation;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import tw.gigradar.dto.ChatDtos.ChatMessageOut;
import tw.gigradar.dto.ChatDtos.ChatSend;
import tw.gigradar.dto.ChatDtos.ChatThreadOut;
import tw.gigradar.security.AppUserDetails;
import tw.gigradar.service.MatchChatService;

/** 租借申請的協商聊天：主辦方 ↔ 場地方。 */
@RestController
@RequestMapping("/api/requests/{requestId}/messages")
public class MatchChatController {

    private final MatchChatService chat;

    public MatchChatController(MatchChatService chat) {
        this.chat = chat;
    }

    @GetMapping
    @Operation(summary = "讀取協商訊息（並標記為已讀）")
    public ChatThreadOut thread(@AuthenticationPrincipal AppUserDetails me, @PathVariable int requestId) {
        return chat.thread(me, requestId);
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "傳送協商訊息")
    public ChatMessageOut send(@AuthenticationPrincipal AppUserDetails me, @PathVariable int requestId,
                               @Valid @RequestBody ChatSend req) {
        return chat.send(me, requestId, req);
    }
}
