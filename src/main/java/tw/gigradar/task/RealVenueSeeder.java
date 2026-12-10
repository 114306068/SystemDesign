package tw.gigradar.task;

import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tw.gigradar.model.CrawlSource;
import tw.gigradar.model.Event;
import tw.gigradar.model.Order;
import tw.gigradar.model.Performer;
import tw.gigradar.model.Product;
import tw.gigradar.model.User;
import tw.gigradar.model.Venue;
import tw.gigradar.model.VenueAlias;
import tw.gigradar.model.enums.EventSource;
import tw.gigradar.repository.CrawlSourceRepository;
import tw.gigradar.repository.EventRepository;
import tw.gigradar.repository.OrderRepository;
import tw.gigradar.repository.PerformerRepository;
import tw.gigradar.repository.ProductRepository;
import tw.gigradar.repository.UserRepository;
import tw.gigradar.repository.VenueAliasRepository;
import tw.gigradar.repository.VenueRepository;

/**
 * 1. 確保真實場館（The Wall / 女巫店 / Legacy Taipei / 河岸留言 / PIPE / Corner House / NUZONE / Sappho）、
 *    場館別名與爬蟲來源存在。
 * 2. 清除資料庫中所有歷史殘留的預設假資料（虛構場館、假樂團、假演出、假空檔、假周邊與假訂單）。
 */
@Component
public class RealVenueSeeder {

    private static final Logger log = LoggerFactory.getLogger(RealVenueSeeder.class);
    private static final String CRAWL_SOURCE_NAME = "台北 Live House 官網與 KKTIX 爬蟲";

    private static final Set<String> FAKE_VENUE_NAMES = Set.of(
            "北岸 Live House",
            "公館地下室",
            "大稻埕倉庫",
            "信義聲響廳",
            "師大巷弄小劇場",
            "松菸邊角",
            "西門回聲"
    );

    private static final Set<String> FAKE_PERFORMER_NAMES = Set.of(
            "霧島樂隊",
            "藍調三重奏",
            "午夜電台",
            "小島民謠社",
            "合成器少年",
            "午夜爵士三重奏",
            "海風民謠社"
    );

    private static final Set<String> FAKE_EVENT_TITLES = Set.of(
            "霧島樂隊 現場演出",
            "藍調三重奏 現場演出",
            "午夜電台 現場演出",
            "小島民謠社 現場演出",
            "合成器少年 現場演出",
            "冬夜共演之夜",
            "霧島樂隊《秋夜巡迴》台北站",
            "深夜爵士即興夜",
            "跨界共演：霧島 × 海風民謠"
    );

    private static final Set<String> FAKE_PRODUCT_NAMES = Set.of(
            "霧島 巡演 T-shirt",
            "霧島 首張 EP（CD）",
            "藍調三重奏 帆布袋"
    );

    private final VenueRepository venues;
    private final VenueAliasRepository aliases;
    private final CrawlSourceRepository crawlSources;
    private final EventRepository events;
    private final PerformerRepository performers;
    private final ProductRepository products;
    private final OrderRepository orders;
    private final UserRepository users;
    private final EntityManager em;
    private final TransactionTemplate tx;

    public RealVenueSeeder(
            VenueRepository venues,
            VenueAliasRepository aliases,
            CrawlSourceRepository crawlSources,
            EventRepository events,
            PerformerRepository performers,
            ProductRepository products,
            OrderRepository orders,
            UserRepository users,
            EntityManager em,
            PlatformTransactionManager txManager) {
        this.venues = venues;
        this.aliases = aliases;
        this.crawlSources = crawlSources;
        this.events = events;
        this.performers = performers;
        this.products = products;
        this.orders = orders;
        this.users = users;
        this.em = em;
        this.tx = new TransactionTemplate(Objects.requireNonNull(txManager));
    }

    @Transactional
    public void ensureRealVenues() {
        try {
            venues.count();
        } catch (Exception e) {
            throw new IllegalStateException("資料庫尚未建立資料表，請先啟動一次伺服器初始化結構", e);
        }

        upsertVenue(
                "The Wall Live House",
                "台北市文山區羅斯福路四段200號B1",
                "文山區",
                600,
                List.of("The Wall", "這牆音樂藝文展演空間", "公館The Wall")
        );

        upsertVenue(
                "女巫店",
                "台北市大安區新生南路三段56巷7號",
                "大安區",
                80,
                List.of("Witch House", "台大女巫店")
        );

        upsertVenue(
                "Legacy Taipei",
                "台北市中正區八德路一段1號（華山1914創意文化園區中5A館）",
                "中正區",
                1200,
                List.of("Legacy", "Legacy Taipei 傳 音樂展演空間", "永豐 Legacy Taipei")
        );

        // 以下場館的演出來自 KKTIX 場館售票頁（KktixVenueFeed）與 Sappho 官網 API（SapphoEventsFeed）
        upsertVenue(
                "河岸留言西門紅樓展演館",
                "台北市萬華區西寧南路177號",
                "萬華區",
                null,
                List.of("河岸留言", "河岸留言西門紅樓", "Riverside Live House")
        );

        upsertVenue(
                "PIPE Live Music",
                "台北市中正區思源街1號（公館水岸廣場）",
                "中正區",
                null,
                List.of("PIPE", "水管音樂", "PIPE 水管音樂")
        );

        upsertVenue(
                "Corner House 角落文創展演空間",
                "台北市南港區忠孝東路六段21號1樓",
                "南港區",
                null,
                List.of("Corner House", "角落文創展演空間")
        );

        upsertVenue(
                "NUZONE 展演空間",
                "台北市大安區市民大道三段198號2樓（統創大樓2樓）",
                "大安區",
                null,
                List.of("NUZONE", "NUZONE展演空間")
        );

        upsertVenue(
                "Sappho Live Jazz",
                "台北市中山區林森北路500號B1",
                "中山區",
                null,
                List.of("Sappho", "薩珀音樂餐坊", "Sappho Live Jazz (薩珀音樂餐坊)")
        );

        ensureCrawlSource();
    }

    /** 依外鍵從子表到父表順序，透過獨立子交易徹底清除所有預設假資料 */
    public void purgeAllFakeDemoData() {
        List<Integer> fakeVenueIds = new ArrayList<>();
        for (Venue v : venues.findAll()) {
            if (v.getId() != null && FAKE_VENUE_NAMES.contains(v.getName())) {
                fakeVenueIds.add(v.getId());
            }
        }

        List<Integer> fakePerformerIds = new ArrayList<>();
        for (Performer p : performers.findAll()) {
            if (p.getId() != null && FAKE_PERFORMER_NAMES.contains(p.getName())) {
                fakePerformerIds.add(p.getId());
            }
        }

        List<Integer> fakeEventIds = new ArrayList<>();
        tx.executeWithoutResult(status -> {
            for (Event ev : events.findAll()) {
                if (ev.getId() != null && isFakeEvent(ev)) {
                    fakeEventIds.add(ev.getId());
                }
            }
        });

        List<Integer> fakeProductIds = new ArrayList<>();
        tx.executeWithoutResult(status -> {
            for (Product prod : products.findAll()) {
                boolean byName = FAKE_PRODUCT_NAMES.contains(prod.getName());
                boolean byPerf = prod.getPerformer() != null && FAKE_PERFORMER_NAMES.contains(prod.getPerformer().getName());
                if (prod.getId() != null && (byName || byPerf)) {
                    fakeProductIds.add(prod.getId());
                }
            }
        });

        List<Integer> fakeOrderIds = new ArrayList<>();
        tx.executeWithoutResult(status -> {
            for (Order ord : orders.findAll()) {
                boolean byCode = "DEMO2345".equals(ord.getPickupCode());
                boolean byEvent = ord.getEvent() != null && ord.getEvent().getId() != null && fakeEventIds.contains(ord.getEvent().getId());
                boolean byPerf = ord.getPerformer() != null && FAKE_PERFORMER_NAMES.contains(ord.getPerformer().getName());
                if (ord.getId() != null && (byCode || byEvent || byPerf)) {
                    fakeOrderIds.add(ord.getId());
                }
            }
        });

        List<Integer> fakeSourceIds = new ArrayList<>();
        for (CrawlSource cs : crawlSources.findAll()) {
            if (cs.getId() != null && "sample_json".equals(cs.getModule())) {
                fakeSourceIds.add(cs.getId());
            }
        }

        int removed = 0;

        // 1. 清除假交易與假預購訂單明細、訂單
        removed += execDelete("DELETE FROM transactions WHERE payment_ref = 'MOCK-DEMO'");
        if (!fakeOrderIds.isEmpty()) {
            removed += execDeleteWithIds("DELETE FROM transactions WHERE order_id IN (:ids)", fakeOrderIds);
            removed += execDeleteWithIds("DELETE FROM order_items WHERE order_id IN (:ids)", fakeOrderIds);
            removed += execDeleteWithIds("DELETE FROM orders WHERE id IN (:ids)", fakeOrderIds);
        }

        // 2. 清除假周邊商品
        if (!fakeProductIds.isEmpty()) {
            removed += execDeleteWithIds("DELETE FROM order_items WHERE product_id IN (:ids)", fakeProductIds);
            removed += execDeleteWithIds("DELETE FROM products WHERE id IN (:ids)", fakeProductIds);
        }

        // 3. 清除假場地租借申請與假場地空檔
        if (!fakeVenueIds.isEmpty()) {
            removed += execDeleteWithIds("DELETE FROM match_requests WHERE slot_id IN (SELECT id FROM venue_slots WHERE venue_id IN (:ids))", fakeVenueIds);
            removed += execDeleteWithIds("DELETE FROM venue_slots WHERE venue_id IN (:ids)", fakeVenueIds);
        }
        if (!fakePerformerIds.isEmpty()) {
            removed += execDeleteWithIds("DELETE FROM match_requests WHERE performer_id IN (:ids)", fakePerformerIds);
        }

        // 4. 清除假演出與關聯表
        if (!fakeEventIds.isEmpty()) {
            removed += execDeleteWithIds("DELETE FROM notifications WHERE event_id IN (:ids)", fakeEventIds);
            removed += execDeleteWithIds("DELETE FROM event_performers WHERE event_id IN (:ids)", fakeEventIds);
            removed += execDeleteWithIds("DELETE FROM events WHERE id IN (:ids)", fakeEventIds);
        }

        // 5. 清除假追蹤紀錄、表演者別名與假表演者
        if (!fakePerformerIds.isEmpty()) {
            removed += execDeleteWithIds("DELETE FROM notifications WHERE performer_id IN (:ids)", fakePerformerIds);
            removed += execDeleteWithIds("DELETE FROM follows WHERE performer_id IN (:ids)", fakePerformerIds);
            removed += execDeleteWithIds("DELETE FROM event_performers WHERE performer_id IN (:ids)", fakePerformerIds);
            removed += execDeleteWithIds("DELETE FROM performer_aliases WHERE performer_id IN (:ids)", fakePerformerIds);
            removed += execDeleteWithIds("DELETE FROM performers WHERE id IN (:ids)", fakePerformerIds);
        }

        // 6. 清除 7 間虛構場館及其別名
        if (!fakeVenueIds.isEmpty()) {
            removed += execDeleteWithIds("DELETE FROM notifications WHERE venue_id IN (:ids)", fakeVenueIds);
            removed += execDeleteWithIds("DELETE FROM follows WHERE venue_id IN (:ids)", fakeVenueIds);
            removed += execDeleteWithIds("DELETE FROM venue_aliases WHERE venue_id IN (:ids)", fakeVenueIds);
            removed += execDeleteWithIds("DELETE FROM venues WHERE id IN (:ids)", fakeVenueIds);
        }

        // 7. 移除虛構場館帳號 venue2@demo.tw
        for (User u : new ArrayList<>(users.findAll())) {
            if ("venue2@demo.tw".equalsIgnoreCase(u.getEmail()) && u.getId() != null) {
                removed += execDeleteWithIds("DELETE FROM users WHERE id IN (:ids)", List.of(u.getId()));
            }
        }

        // 8. 移除範例 JSON 爬蟲來源
        if (!fakeSourceIds.isEmpty()) {
            removed += execDeleteWithIds("DELETE FROM crawl_runs WHERE source_id IN (:ids)", fakeSourceIds);
            removed += execDeleteWithIds("DELETE FROM crawl_runs WHERE crawl_source_id IN (:ids)", fakeSourceIds);
            removed += execDeleteWithIds("DELETE FROM crawl_sources WHERE id IN (:ids)", fakeSourceIds);
        }

        if (removed > 0) {
            log.info("[啟動清理假資料] 已成功清除 {} 筆預設假資料記錄", removed);
        }
    }

    private int execDelete(String sql) {
        try {
            Integer count = tx.execute(status -> em.createNativeQuery(sql).executeUpdate());
            return count != null ? count : 0;
        } catch (Exception ignored) {
            return 0;
        }
    }

    private int execDeleteWithIds(String sql, List<Integer> ids) {
        try {
            Integer count = tx.execute(status -> em.createNativeQuery(sql)
                    .setParameter("ids", ids)
                    .executeUpdate());
            return count != null ? count : 0;
        } catch (Exception ignored) {
            return 0;
        }
    }

    private boolean isFakeEvent(Event ev) {
        if (ev.getVenue() != null && FAKE_VENUE_NAMES.contains(ev.getVenue().getName())) {
            return true;
        }
        if (ev.getTitle() != null && FAKE_EVENT_TITLES.contains(ev.getTitle())) {
            return true;
        }
        if (ev.getTicketUrl() != null && ev.getTicketUrl().contains("tickets.example.com")) {
            return true;
        }
        if (ev.getSourceType() != EventSource.crawler && ev.getPerformers() != null) {
            for (Performer p : ev.getPerformers()) {
                if (p != null && FAKE_PERFORMER_NAMES.contains(p.getName())) {
                    return true;
                }
            }
        }
        if (ev.getCrawlSource() != null && "sample_json".equals(ev.getCrawlSource().getModule())) {
            return true;
        }
        return false;
    }

    @Transactional
    @SuppressWarnings("unchecked")
    public void purgeOldCrawledEvents() {
        try {
            List<Number> rawIds = em.createNativeQuery("SELECT id FROM events WHERE source_type = 'crawler' OR crawl_source_id IS NOT NULL")
                    .getResultList();
            List<Integer> ids = new ArrayList<>();
            for (Number rawId : rawIds) {
                if (rawId != null) {
                    ids.add(rawId.intValue());
                }
            }
            if (!ids.isEmpty()) {
                em.createNativeQuery("DELETE FROM notifications WHERE event_id IN (:ids)")
                        .setParameter("ids", ids).executeUpdate();
                em.createNativeQuery("DELETE FROM event_performers WHERE event_id IN (:ids)")
                        .setParameter("ids", ids).executeUpdate();
                em.createNativeQuery("DELETE FROM events WHERE id IN (:ids)")
                        .setParameter("ids", ids).executeUpdate();
                em.flush();
            }
        } catch (Exception ignored) {
            // 若資料表尚未建立或欄位差異，略過以避免阻斷初始化
        }
    }

    private void upsertVenue(String name, String address, String district, Integer capacity, List<String> aliasList) {
        Venue foundVenue = null;
        for (Venue v : venues.findAll()) {
            if (name.equals(v.getName())) {
                foundVenue = v;
                break;
            }
        }
        Venue venue = foundVenue;
        if (venue == null) {
            Venue v = new Venue(name, district);
            v.setAddress(address);
            v.setCapacity(capacity);
            venue = venues.save(v);
        }

        List<String> existing = new ArrayList<>();
        for (VenueAlias va : aliases.findAll()) {
            existing.add(va.getAlias());
        }
        for (String alias : aliasList) {
            // MySQL 的比對不分大小寫，這裡也不分，避免撞到唯一鍵
            if (existing.stream().noneMatch(a -> a.equalsIgnoreCase(alias))) {
                aliases.save(new VenueAlias(venue, alias));
            }
        }
    }

    private void ensureCrawlSource() {
        Optional<CrawlSource> found = crawlSources.findAll().stream()
                .filter(s -> "taipei-livehouse-web".equals(s.getModule()))
                .findFirst();
        if (found.isEmpty()) {
            CrawlSource cs = new CrawlSource(CRAWL_SOURCE_NAME, "taipei-livehouse-web", 1);
            crawlSources.save(cs);
        } else if (!CRAWL_SOURCE_NAME.equals(found.get().getName())) {
            found.get().setName(CRAWL_SOURCE_NAME);
            crawlSources.save(found.get());
        }
    }
}