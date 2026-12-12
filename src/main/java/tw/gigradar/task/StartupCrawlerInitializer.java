package tw.gigradar.task;

import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionTemplate;
import tw.gigradar.crawler.CrawlerPipeline;
import tw.gigradar.model.CrawlRun;
import tw.gigradar.model.CrawlSource;
import tw.gigradar.model.User;
import tw.gigradar.model.Venue;
import tw.gigradar.model.enums.ClaimStatus;
import tw.gigradar.model.enums.EventSource;
import tw.gigradar.model.enums.UserRole;
import tw.gigradar.repository.CrawlSourceRepository;
import tw.gigradar.repository.EventRepository;
import tw.gigradar.repository.UserRepository;
import tw.gigradar.repository.VenueRepository;
import tw.gigradar.service.PasswordHasher;

/**
 * 網站啟動完成後自動檢查資料庫：
 * 1. 若資料庫為空，建立真實場館、抽成規則與真實官網爬蟲來源。
 * 2. 自動清除資料庫中所有歷史殘留的預設假資料（虛構場館、假樂團、假演出、假空檔、假周邊與假訂單）。
 * 3. 若資料庫尚無真實爬蟲演出，或需更新活動來源與售票網址，立即執行真實官網爬蟲。
 *
 * <p>測試環境以 gigradar.startup-init.enabled=false 關閉整個初始化；
 * gigradar.startup-init.crawl.enabled=false 則只略過啟動爬蟲，保留基本資料與示範帳號。
 */
@Component
@ConditionalOnProperty(name = "gigradar.startup-init.enabled", havingValue = "true", matchIfMissing = true)
public class StartupCrawlerInitializer {

    private static final Logger log = LoggerFactory.getLogger(StartupCrawlerInitializer.class);

    private final DemoData demoData;
    private final RealVenueSeeder seeder;
    private final CrawlSourceRepository crawlSources;
    private final EventRepository events;
    private final UserRepository users;
    private final VenueRepository venues;
    private final CrawlerPipeline pipeline;
    private final TransactionTemplate tx;
    private final boolean crawlEnabled;

    public StartupCrawlerInitializer(
            DemoData demoData,
            RealVenueSeeder seeder,
            CrawlSourceRepository crawlSources,
            EventRepository events,
            UserRepository users,
            VenueRepository venues,
            CrawlerPipeline pipeline,
            TransactionTemplate tx,
            @Value("${gigradar.startup-init.crawl.enabled:true}") boolean crawlEnabled) {
        this.demoData = demoData;
        this.seeder = seeder;
        this.crawlSources = crawlSources;
        this.events = events;
        this.users = users;
        this.venues = venues;
        this.pipeline = pipeline;
        this.tx = tx;
        this.crawlEnabled = crawlEnabled;
    }

    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        try {
            if (users.count() == 0) {
                log.info("[啟動自動初始化] 初始化真實場館、抽成規則與爬蟲來源設定…");
                demoData.seed();
            }
        } catch (Exception e) {
            log.warn("[啟動自動初始化] 基礎資料初始化略過：{}", e.getMessage());
        }

        try {
            seeder.purgeAllFakeDemoData();
        } catch (Exception e) {
            log.warn("[啟動自動初始化] 清理預設假資料時略過：{}", e.getMessage());
        }

        try {
            seeder.ensureRealVenues();
        } catch (Exception e) {
            log.warn("[啟動自動初始化] 確認真實場館時略過：{}", e.getMessage());
        }

        try {
            ensureDemoAccountsReady();
        } catch (Exception e) {
            log.warn("[啟動自動初始化] 確認基礎帳號時略過：{}", e.getMessage());
        }

        if (!crawlEnabled) {
            log.info("[啟動自動爬蟲] 已停用，略過連外同步。");
        } else {
            try {
                long crawledCount = countCrawledEvents();
                if (crawledCount == 0 || hasUnresolvedTicketUrls()) {
                    List<CrawlSource> sources = crawlSources.findAll().stream()
                            .filter(s -> !"sample_json".equals(s.getModule()))
                            .toList();
                    log.info("[啟動自動爬蟲] 開始同步 {} 個真實爬蟲來源並擷取活動內頁售票連結…", sources.size());
                    for (CrawlSource source : sources) {
                        CrawlRun run = pipeline.runSource(source);
                        log.info("[啟動自動爬蟲] 來源「{}」完成：抓取 {} 筆、新增 {} 筆、合併 {} 筆（狀態：{}）",
                                source.getName(),
                                run.getFetchedCount(),
                                run.getInsertedCount(),
                                run.getMergedCount(),
                                run.getStatus());
                    }
                }
            } catch (Exception e) {
                log.warn("[啟動自動爬蟲] 執行爬蟲時發生異常：{}", e.getMessage());
            }
        }
    }

    private long countCrawledEvents() {
        return events.findAll().stream()
                .filter(e -> e.getSourceType() == EventSource.crawler || e.getCrawlSource() != null)
                .count();
    }

    private boolean hasUnresolvedTicketUrls() {
        return events.findAll().stream()
                .filter(e -> e.getSourceType() == EventSource.crawler || e.getCrawlSource() != null)
                .anyMatch(e -> e.getSourceUrl() == null
                        || e.getSourceUrl().isBlank()
                        || e.getTicketUrl() == null
                        || e.getTicketUrl().equals(e.getSourceUrl()));
    }

    private void ensureDemoAccountsReady() {
        tx.executeWithoutResult(status -> {
            String hashed = PasswordHasher.hash("demo1234");
            upsertDemoUser("audience@demo.tw", "一般觀眾", UserRole.audience, hashed);
            upsertDemoUser("band@demo.tw", "表演者", UserRole.performer, hashed);
            User venueUser = upsertDemoUser("venue@demo.tw", "The Wall 場地方", UserRole.venue, hashed);

            for (Venue v : venues.findAll()) {
                if ("The Wall Live House".equals(v.getName()) && v.getOwner() == null) {
                    v.setOwner(venueUser);
                    v.setClaimStatus(ClaimStatus.approved);
                    venues.save(v);
                    break;
                }
            }
        });
    }

    private User upsertDemoUser(String email, String name, UserRole role, String hashedPassword) {
        User u = null;
        for (User existing : users.findAll()) {
            if (existing.getEmail() != null && existing.getEmail().equalsIgnoreCase(email)) {
                u = existing;
                break;
            }
        }
        if (u == null) {
            u = new User(email, name, role, hashedPassword);
        } else {
            u.setPasswordHash(hashedPassword);
            u.setRole(role);
        }
        return users.save(u);
    }
}