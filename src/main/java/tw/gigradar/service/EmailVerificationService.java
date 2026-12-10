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

    public EmailVerificationService(JavaMailSender mailSender,
                                    @Value("${app.mail.from}") String fromAddress,
                                    @Value("${app.public-base-url}") String publicBaseUrl) {
        this.mailSender = mailSender;
        this.fromAddress = fromAddress;
        this.publicBaseUrl = publicBaseUrl;
    }

    public void sendVerification(User user) {
        if (user.getEmailVerificationToken() == null) {
            return;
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
        } catch (Exception e) {
            log.warn("Email verification mail could not be sent to {}: {}", user.getEmail(), e.getMessage());
        }
    }
}
