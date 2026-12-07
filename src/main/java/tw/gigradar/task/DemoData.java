package tw.gigradar.task;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tw.gigradar.model.CommissionRule;
import tw.gigradar.model.CrawlSource;
import tw.gigradar.model.User;
import tw.gigradar.model.Venue;
import tw.gigradar.model.enums.ClaimStatus;
import tw.gigradar.model.enums.CommissionRuleType;
import tw.gigradar.model.enums.UserRole;
import tw.gigradar.repository.CommissionRuleRepository;
import tw.gigradar.repository.CrawlSourceRepository;
import tw.gigradar.repository.UserRepository;
import tw.gigradar.repository.VenueRepository;
import tw.gigradar.service.PasswordHasher;

/**
 * 系統基礎初始化：
 * 僅建立台北三大真實 Live House 場館、平台抽成規則、真實官網爬蟲來源與基礎登入帳號，
 * 不再產生任何虛構場館、假樂團、假演出、假空檔或假周邊訂單資料。
 */
@Component
public class DemoData {

    public static final String PASSWORD = "demo1234";

    private final UserRepository users;
    private final VenueRepository venues;
    private final CommissionRuleRepository rules;
    private final CrawlSourceRepository crawlSources;

    public DemoData(
            UserRepository users,
            VenueRepository venues,
            CommissionRuleRepository rules,
            CrawlSourceRepository crawlSources) {
        this.users = users;
        this.venues = venues;
        this.rules = rules;
        this.crawlSources = crawlSources;
    }

    @Transactional
    public void seed() {
        LocalDate today = LocalDate.now();

        // 基礎角色登入帳號（供切換觀眾 / 表演者 / 場地方 / 管理者視角）
        users.save(new User("audience@demo.tw", "一般觀眾", UserRole.audience, PasswordHasher.hash(PASSWORD)));
        users.save(new User("band@demo.tw", "表演者／主辦方", UserRole.performer, PasswordHasher.hash(PASSWORD)));
        User venueOwner = users.save(new User("venue@demo.tw", "The Wall 場地方", UserRole.venue, PasswordHasher.hash(PASSWORD)));
        User admin = users.save(new User("admin@demo.tw", "平台管理者", UserRole.admin, PasswordHasher.hash(PASSWORD)));

        // 台北三大真實 Live House（供真實官網爬蟲 taipei-livehouse-web 對應）
        Venue theWall = new Venue("The Wall Live House", "文山區");
        theWall.setCapacity(600);
        theWall.setAddress("台北市文山區羅斯福路四段200號B1");
        theWall.setOwner(venueOwner);
        theWall.setClaimStatus(ClaimStatus.approved);
        List.of("The Wall", "THE WALL", "這牆音樂藝文展演空間", "公館The Wall").forEach(theWall::addAlias);

        Venue witchHouse = new Venue("女巫店", "大安區");
        witchHouse.setCapacity(80);
        witchHouse.setAddress("台北市大安區新生南路三段56巷7號");
        List.of("Witch House", "WITCH HOUSE", "台大女巫店").forEach(witchHouse::addAlias);

        Venue legacyTaipei = new Venue("Legacy Taipei", "中正區");
        legacyTaipei.setCapacity(1200);
        legacyTaipei.setAddress("台北市中正區八德路一段1號（華山1914創意文化園區中5A館）");
        List.of("Legacy", "LEGACY", "Legacy Taipei 傳 音樂展演空間", "永豐 Legacy Taipei").forEach(legacyTaipei::addAlias);

        venues.saveAll(List.of(theWall, witchHouse, legacyTaipei));

        // 平台抽成規則設定
        rules.saveAll(List.of(
                new CommissionRule(CommissionRuleType.match, new BigDecimal("0.10"), today.minusDays(30), admin),
                new CommissionRule(CommissionRuleType.merch, new BigDecimal("0.10"), today.minusDays(30), admin)));

        // 僅註冊台北三大 Live House 真實官網爬蟲來源
        crawlSources.save(new CrawlSource("台北三大 Live House 官網爬蟲", "taipei-livehouse-web", 1));
    }
}