package tw.gigradar.task;

import jakarta.persistence.EntityManager;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tw.gigradar.model.CrawlSource;
import tw.gigradar.model.Venue;
import tw.gigradar.model.VenueAlias;
import tw.gigradar.repository.CrawlSourceRepository;
import tw.gigradar.repository.VenueAliasRepository;
import tw.gigradar.repository.VenueRepository;

/**
 * 確保真實場館（The Wall / 女巫店 / Legacy Taipei）、場館別名與爬蟲來源存在，
 * 且保留系統原有的示範資料與訂單關聯，避免觸發外鍵限制與破壞整合測試。
 */
@Component
public class RealVenueSeeder {

    private final VenueRepository venues;
    private final VenueAliasRepository aliases;
    private final CrawlSourceRepository crawlSources;
    private final EntityManager em;

    public RealVenueSeeder(
            VenueRepository venues,
            VenueAliasRepository aliases,
            CrawlSourceRepository crawlSources,
            EntityManager em) {
        this.venues = venues;
        this.aliases = aliases;
        this.crawlSources = crawlSources;
        this.em = em;
    }

    @Transactional
    @SuppressWarnings("null")
    public void ensureRealVenues() {
        try {
            venues.count();
        } catch (Exception e) {
            throw new IllegalStateException("資料庫尚未建立資料表，請先執行一次：.\\mvnw spring-boot:run \"-Dspring-boot.run.arguments=seed\"", e);
        }

        upsertVenue(
                "The Wall Live House",
                "台北市文山區羅斯福路四段200號B1",
                "文山區",
                600,
                List.of("The Wall", "THE WALL", "這牆音樂藝文展演空間", "公館The Wall")
        );

        upsertVenue(
                "女巫店",
                "台北市大安區新生南路三段56巷7號",
                "大安區",
                80,
                List.of("Witch House", "WITCH HOUSE", "台大女巫店")
        );

        upsertVenue(
                "Legacy Taipei",
                "台北市中正區八德路一段1號（華山1914創意文化園區中5A館）",
                "中正區",
                1200,
                List.of("Legacy", "LEGACY", "Legacy Taipei 傳 音樂展演空間", "永豐 Legacy Taipei")
        );

        ensureCrawlSource();
    }

    @Transactional
    @SuppressWarnings({"unchecked", "null"})
    public void purgeOldCrawledEvents() {
        try {
            List<Number> rawIds = em.createNativeQuery("SELECT id FROM events WHERE crawl_source_id IS NOT NULL")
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

    @SuppressWarnings("null")
    private void upsertVenue(String name, String address, String district, int capacity, List<String> aliasList) {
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
            if (!existing.contains(alias)) {
                aliases.save(new VenueAlias(venue, alias));
            }
        }
    }

    @SuppressWarnings("null")
    private void ensureCrawlSource() {
        Optional<CrawlSource> found = crawlSources.findAll().stream()
                .filter(s -> "taipei-livehouse-web".equals(s.getModule()))
                .findFirst();
        if (found.isEmpty()) {
            CrawlSource cs = new CrawlSource("台北三大 Live House 官網爬蟲", "taipei-livehouse-web", 1);
            crawlSources.save(cs);
        }
    }
}