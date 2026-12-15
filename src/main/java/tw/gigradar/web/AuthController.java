package tw.gigradar.web;

import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;
import tw.gigradar.dto.LoginRequest;
import tw.gigradar.dto.MeOut;
import tw.gigradar.dto.PasswordReset;
import tw.gigradar.dto.PasswordResetRequest;
import tw.gigradar.dto.RegisterRequest;
import tw.gigradar.model.User;
import tw.gigradar.security.AppUserDetails;
import tw.gigradar.security.AppUserDetailsService;
import tw.gigradar.service.AccountService;
import tw.gigradar.service.EmailVerificationService;
import java.util.Map;

/**
 * 註冊與登入。登出是 POST /api/auth/logout（由 SecurityConfig 處理，回 204）。
 * 登入成功後，登入狀態存在 Session，之後的請求瀏覽器會自動帶上 JSESSIONID cookie。
 */
@RestController
@RequestMapping("/api/auth")
@Tag(name = "會員登入")
@ConditionalOnWebApplication
public class AuthController {

    private final AuthenticationManager authManager;
    private final SecurityContextRepository contextRepository;
    private final AccountService accounts;
    private final EmailVerificationService emailVerification;

    public AuthController(AuthenticationManager authManager, SecurityContextRepository contextRepository,
                          AccountService accounts, EmailVerificationService emailVerification) {
        this.authManager = authManager;
        this.contextRepository = contextRepository;
        this.accounts = accounts;
        this.emailVerification = emailVerification;
    }

    @PostMapping("/register")
    @ResponseStatus(HttpStatus.CREATED)
    @Operation(summary = "註冊（成功後直接登入）")
    public MeOut register(@Valid @RequestBody RegisterRequest req, HttpServletRequest request, HttpServletResponse response) {
        User user = accounts.register(req);
        signIn(user.getEmail(), req.password(), request, response);
        emailVerification.sendVerification(user);
        return MeOut.from(user);
    }

    @PostMapping("/login")
    @Operation(summary = "登入")
    public MeOut login(@Valid @RequestBody LoginRequest req, HttpServletRequest request, HttpServletResponse response) {
        AppUserDetails me = signIn(AppUserDetailsService.normalizeEmail(req.email()), req.password(), request, response);
        return MeOut.from(accounts.get(me.getId()));
    }

    @GetMapping("/verify-email")
    @Operation(summary = "驗證 Email")
    public Map<String, Object> verifyEmail(@RequestParam String token) {
        accounts.verifyEmail(token);
        return Map.of("verified", true, "message", "Email 驗證完成");
    }

    @PostMapping("/resend-verification")
    @Operation(summary = "重新寄送 Email 驗證信")
    public Map<String, Object> resendVerification(
            @org.springframework.security.core.annotation.AuthenticationPrincipal AppUserDetails me) {
        if (me == null) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "請先登入");
        }
        accounts.resendEmailVerification(me.getId());
        // 驗證碼只能透過信件取得，不放在回應裡，否則不用收信也能自行完成驗證
        if (!emailVerification.sendVerification(accounts.get(me.getId()))) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,
                    "驗證信寄送失敗，請稍後再試或聯絡平台管理者");
        }
        return Map.of("verification_requested", true, "message", "驗證信已寄出，請到信箱點擊驗證連結");
    }

    @PostMapping("/forgot-password")
    @Operation(summary = "忘記密碼：寄出重設密碼連結")
    public Map<String, Object> forgotPassword(@Valid @RequestBody PasswordResetRequest req) {
        // 在背景寄信：有註冊和沒註冊的 Email 回應時間一樣，也不會讓使用者等 SMTP
        accounts.requestPasswordReset(req.email()).ifPresentOrElse(token -> {
            User user = accounts.getByEmail(req.email());
            java.util.concurrent.CompletableFuture.runAsync(() -> emailVerification.sendPasswordReset(user, token));
        }, () -> org.slf4j.LoggerFactory.getLogger(AuthController.class)
                .info("[忘記密碼] 沒有寄信：Email 未註冊或 1 分鐘內剛寄過（{}）", maskEmail(req.email())));
        // 不管 Email 有沒有註冊都回一樣的訊息，避免被用來查哪些 Email 有帳號
        return Map.of("requested", true,
                "message", "如果這個 Email 有註冊，我們已寄出重設密碼連結，請在 30 分鐘內到信箱點擊連結。");
    }

    @GetMapping("/reset-password")
    @Operation(summary = "檢查重設密碼連結是否還有效")
    public Map<String, Object> checkResetToken(@RequestParam String token) {
        return Map.of("valid", accounts.isPasswordResetTokenValid(token));
    }

    @PostMapping("/reset-password")
    @Operation(summary = "用重設連結設定新密碼")
    public Map<String, Object> resetPassword(@Valid @RequestBody PasswordReset req) {
        accounts.resetPassword(req.token(), req.newPassword());
        return Map.of("reset", true, "message", "密碼已重設，請用新密碼登入");
    }

    private static String maskEmail(String email) {
        String e = email == null ? "" : email.strip();
        int at = e.indexOf('@');
        return at <= 0 ? "***" : e.charAt(0) + "***" + e.substring(at);
    }

    /** 驗證帳密，成功就把登入狀態存進 Session。 */
    private AppUserDetails signIn(String email, String password, HttpServletRequest request, HttpServletResponse response) {
        Authentication auth;
        try {
            auth = authManager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(email, password));
        } catch (AuthenticationException e) {
            // 不說是帳號還是密碼錯，避免別人用來猜哪些 Email 有註冊
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Email 或密碼錯誤");
        }
        if (request.getSession(false) != null) {
            request.changeSessionId(); // 登入後換新的 Session ID，防止 Session 固定攻擊
        }
        SecurityContext context = SecurityContextHolder.createEmptyContext();
        context.setAuthentication(auth);
        SecurityContextHolder.setContext(context);
        contextRepository.saveContext(context, request, response);
        return (AppUserDetails) auth.getPrincipal();
    }
}
