package tw.gigradar.task;

import java.util.Arrays;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tw.gigradar.model.User;
import tw.gigradar.model.enums.UserRole;
import tw.gigradar.repository.UserRepository;
import tw.gigradar.security.AppUserDetailsService;

/**
 * 管理者不能自己註冊，改用環境變數 ADMIN_EMAILS（逗號分隔）指定：
 * 啟動時幫這些「已經註冊好的帳號」加上管理者身分，登入後在角色列切換成管理者即可。不碰密碼。
 */
@Component
@Profile("!export-schema")
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);

    private final UserRepository users;
    private final String adminEmails;

    public AdminBootstrap(UserRepository users, @Value("${app.admin-emails:}") String adminEmails) {
        this.users = users;
        this.adminEmails = adminEmails;
    }

    @Override
    @Transactional
    public void run(ApplicationArguments args) {
        Arrays.stream(adminEmails.split(","))
                .map(String::strip)
                .filter(email -> !email.isEmpty())
                .map(AppUserDetailsService::normalizeEmail)
                .forEach(email -> users.findByEmail(email).ifPresentOrElse(this::grantAdmin,
                        () -> log.warn("[管理者] ADMIN_EMAILS 裡有帳號還沒註冊：{}", mask(email))));
    }

    private void grantAdmin(User user) {
        if (user.hasRole(UserRole.admin)) return;
        user.addRole(UserRole.admin);
        users.save(user);
        log.info("[管理者] 已為 {} 加上管理者身分", mask(user.getEmail()));
    }

    /** 紀錄裡不寫完整 Email。 */
    private static String mask(String email) {
        int at = email.indexOf('@');
        return at <= 1 ? "***" + email.substring(Math.max(at, 0)) : email.charAt(0) + "***" + email.substring(at);
    }
}
