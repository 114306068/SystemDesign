package tw.gigradar.security;

import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.stereotype.Component;
import tw.gigradar.model.User;

/** 帳號身分改變後（加開 / 切換身分），用最新資料更新 Session 裡的登入狀態，權限立刻生效。 */
@Component
@ConditionalOnWebApplication
public class SessionUpdater {

    private final SecurityContextRepository contextRepository;

    public SessionUpdater(SecurityContextRepository contextRepository) {
        this.contextRepository = contextRepository;
    }

    public void refresh(User user, HttpServletRequest request, HttpServletResponse response) {
        AppUserDetails principal = new AppUserDetails(user);
        principal.eraseCredentials();
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(
                principal, null, principal.getAuthorities()));
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
    }
}
