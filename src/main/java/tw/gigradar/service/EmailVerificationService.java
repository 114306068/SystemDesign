package tw.gigradar.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.stereotype.Service;
import tw.gigradar.model.User;

@Service
public class EmailVerificationService {
    private static final Logger log = LoggerFactory.getLogger(EmailVerificationService.class);

    private final JavaMailSender mailSender;
    private final String fromAddress;
    private final String publicBaseUrl;
    private final boolean mailConfigured;

    public EmailVerificationService(JavaMailSender mailSender,
                                    @Value("${app.mail.from}") String fromAddress,
                                    @Value("${app.public-base-url}") String publicBaseUrl,
                                    @Value("${spring.mail.host:}") String mailHost) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
        this.publicBaseUrl = publicBaseUrl;
        this.mailConfigured = mailHost != null && !mailHost.isBlank();
    }

    /** 寄出重設密碼連結；寄送失敗只記錄，不丟例外（回應不能透露 Email 有沒有註冊）。 */
    public boolean sendPasswordReset(User user, String token) {
        String link = publicBaseUrl.replaceAll("/+$", "") + "/reset-password.html?token=" + token;
        if (!mailConfigured) {
            // 本機開發沒設定 SMTP：把連結印在紀錄裡方便測試（正式環境有設定 SMTP 就不會印）
            log.warn("[忘記密碼] 沒有設定 SMTP，無法寄信。{} 的重設連結：{}", user.getEmail(), link);
            return false;
        }
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromAddress);
            message.setTo(user.getEmail());
            message.setSubject("Gig Radar 重設密碼");
            message.setText(user.getDisplayName() + " 您好：\n\n"
                    + "我們收到重設 Gig Radar 密碼的申請，請在 30 分鐘內點擊以下連結設定新密碼（連結只能使用一次）：\n"
                    + link + "\n\n"
                    + "如果不是您本人申請，請忽略這封信，您的密碼不會被更改。");
            mailSender.send(message);
            return true;
        } catch (Exception e) {
            log.warn("Password reset mail could not be sent to {}: {}", user.getEmail(), e.getMessage());
            return false;
        }
    }

    /** 寄出驗證信；寄送失敗（例如沒設定 SMTP）回傳 false，只記錄紀錄不丟例外。 */
    public boolean sendVerification(User user) {
        if (user.getEmailVerificationToken() == null) {
            return false;
        }
        String link = publicBaseUrl.replaceAll("/+$", "") +
                "/register.html?verify=" + user.getEmailVerificationToken();
        try {
            SimpleMailMessage message = new SimpleMailMessage();
            message.setFrom(fromAddress);
            message.setTo(user.getEmail());
            message.setSubject("Gig Radar Email 驗證");
            message.setText("請在 24 小時內點擊以下連結完成 Email 驗證：\n" + link);
            mailSender.send(message);
            return true;
        } catch (Exception e) {
            log.warn("Email verification mail could not be sent to {}: {}", user.getEmail(), e.getMessage());
            return false;
        }
    }
}
