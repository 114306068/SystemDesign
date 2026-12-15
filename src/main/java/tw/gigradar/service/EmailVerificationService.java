package tw.gigradar.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import tw.gigradar.model.User;

/**
 * 寄系統信（Email 驗證、重設密碼）。
 * 有設定 BREVO_API_KEY 就走 Brevo 的 HTTPS API（Render 免費方案封鎖 SMTP 的 25/465/587 埠，只能走 HTTPS）；
 * 否則用 SMTP（MAIL_HOST 等設定）；兩個都沒設定就不寄，只把連結印在紀錄裡方便本機測試。
 */
@Service
public class EmailVerificationService {
    private static final Logger log = LoggerFactory.getLogger(EmailVerificationService.class);
    private static final String BREVO_URL = "https://api.brevo.com/v3/smtp/email";

    private final JavaMailSender mailSender;
    private final String fromAddress;
    private final String fromName;
    private final String publicBaseUrl;
    private final boolean smtpConfigured;
    private final String brevoApiKey;
    /** 第一次用 Brevo 寄信時才建立（沒設定 Brevo 就不需要） */
    private volatile HttpClient http;
    private final ObjectMapper json = new ObjectMapper();

    public EmailVerificationService(JavaMailSender mailSender,
                                    @Value("${app.mail.from}") String fromAddress,
                                    @Value("${app.mail.from-name:Gig Radar 演出雷達}") String fromName,
                                    @Value("${app.public-base-url}") String publicBaseUrl,
                                    @Value("${spring.mail.host:}") String mailHost,
                                    @Value("${app.mail.brevo-api-key:}") String brevoApiKey) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
        this.fromName = fromName;
        this.publicBaseUrl = publicBaseUrl;
        this.smtpConfigured = mailHost != null && !mailHost.isBlank();
        this.brevoApiKey = brevoApiKey == null ? "" : brevoApiKey.strip();
    }

    /** 寄出驗證信；寄送失敗（例如沒設定寄信服務）回傳 false，只記錄紀錄不丟例外。 */
    public boolean sendVerification(User user) {
        if (user.getEmailVerificationToken() == null) {
            return false;
        }
        String link = baseUrl() + "/register.html?verify=" + user.getEmailVerificationToken();
        return send(user.getEmail(), "Gig Radar Email 驗證",
                "請在 24 小時內點擊以下連結完成 Email 驗證：\n" + link, "Email 驗證", link);
    }

    /** 寄出重設密碼連結；寄送失敗只記錄，不丟例外（回應不能透露 Email 有沒有註冊）。 */
    public boolean sendPasswordReset(User user, String token) {
        String link = baseUrl() + "/reset-password.html?token=" + token;
        return send(user.getEmail(), "Gig Radar 重設密碼",
                user.getDisplayName() + " 您好：\n\n"
                        + "我們收到重設 Gig Radar 密碼的申請，請在 30 分鐘內點擊以下連結設定新密碼（連結只能使用一次）：\n"
                        + link + "\n\n"
                        + "如果不是您本人申請，請忽略這封信，您的密碼不會被更改。",
                "忘記密碼", link);
    }

    private boolean send(String to, String subject, String text, String kind, String link) {
        if (!brevoApiKey.isEmpty()) return sendWithBrevo(to, subject, text, kind);
        if (smtpConfigured) return sendWithSmtp(to, subject, text, kind);
        // 本機開發沒設定寄信服務：把連結印在紀錄裡方便測試（正式環境有設定就不會印）
        log.warn("[{}] 沒有設定寄信服務（BREVO_API_KEY 或 MAIL_HOST），無法寄信。{} 的連結：{}", kind, to, link);
        return false;
    }

    private boolean sendWithBrevo(String to, String subject, String text, String kind) {
        try {
            String body = json.writeValueAsString(Map.of(
                    "sender", Map.of("name", fromName, "email", fromAddress),
                    "to", List.of(Map.of("email", to)),
                    "subject", subject,
                    "textContent", text));
            HttpRequest req = HttpRequest.newBuilder(URI.create(BREVO_URL))
                    .timeout(Duration.ofSeconds(20))
                    .header("api-key", brevoApiKey)
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> res = httpClient().send(req, HttpResponse.BodyHandlers.ofString());
            if (res.statusCode() / 100 == 2) {
                log.info("[{}] 已透過 Brevo 寄信給 {}", kind, mask(to));
                return true;
            }
            log.warn("[{}] Brevo 寄信給 {} 失敗：HTTP {} {}", kind, mask(to), res.statusCode(), res.body());
            return false;
        } catch (Exception e) {
            log.warn("[{}] Brevo 寄信給 {} 失敗：{}", kind, mask(to), e.toString());
            return false;
        }
    }

    private boolean sendWithSmtp(String to, String subject, String text, String kind) {
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromAddress);
            message.setTo(to);
            message.setSubject(subject);
            message.setText(text);
            mailSender.send(message);
            log.info("[{}] 已透過 SMTP 寄信給 {}", kind, mask(to));
            return true;
        } catch (Exception e) {
            log.warn("[{}] SMTP 寄信給 {} 失敗：{}", kind, mask(to), e.getMessage());
            return false;
        }
    }

    private HttpClient httpClient() {
        if (http == null) {
            synchronized (this) {
                if (http == null) http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(10)).build();
            }
        }
        return http;
    }

    private String baseUrl() {
        return publicBaseUrl.replaceAll("/+$", "");
    }

    /** 紀錄裡不留完整 Email：abc@gmail.com → a***@gmail.com */
    static String mask(String email) {
        int at = email == null ? -1 : email.indexOf('@');
        if (at <= 0) return "***";
        return email.charAt(0) + "***" + email.substring(at);
    }
}
