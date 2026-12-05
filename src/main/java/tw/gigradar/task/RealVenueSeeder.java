package tw.gigradar.task;

import jakarta.annotation.PostConstruct;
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
 * 並在每次啟動（包含啟動網站與執行爬蟲）時自動清除舊虛擬資料。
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

    @PostConstruct
    @Transactional
    public void onStartupCleanup() {
        try {
            purgeDemoEventsAndVenues();
        } catch (Exception ignored) {
        }
    }

    @Transactional
    @SuppressWarnings("null")
    public void ensureRealVenues() {
        try {
            purgeDemoEventsAndVenues();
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

    @SuppressWarnings("null")
    public void purgeDemoEventsAndVenues() {
        List<String> fakeVenueNames = List.of(
                "北岸 Live House", "北岸 LIVE HOUSE", "公館地下室", "大稻埕倉庫",
                "信義聲響廳", "師大巷弄小劇場", "松菸邊角", "西門回聲", "藍調角落");
        List<Venue> fakeVenues = new ArrayList<>();
        for (Venue v : venues.findAll()) {
            if (fakeVenueNames.contains(v.getName())) {
                fakeVenues.add(v);
            }
        }
        if (!fakeVenues.isEmpty()) {
            List<Integer> fakeVenueIds = new ArrayList<>();
            for (Venue v : fakeVenues) {
                if (v.getId() != null) {
                    fakeVenueIds.add(v.getId());
                }
            }
            if (!fakeVenueIds.isEmpty()) {
                em.createNativeQuery("DELETE FROM notifications WHERE event_id IN (SELECT id FROM events WHERE venue_id IN (:ids))")
                        .setParameter("ids", fakeVenueIds).executeUpdate();
                em.createNativeQuery("DELETE FROM event_performers WHERE event_id IN (SELECT id FROM events WHERE venue_id IN (:ids))")
                        .setParameter("ids", fakeVenueIds).executeUpdate();
                em.createNativeQuery("DELETE FROM events WHERE venue_id IN (:ids)")
                        .setParameter("ids", fakeVenueIds).executeUpdate();
                em.createNativeQuery("DELETE FROM venue_slots WHERE venue_id IN (:ids)")
                        .setParameter("ids", fakeVenueIds).executeUpdate();
                em.createNativeQuery("DELETE FROM follows WHERE venue_id IN (:ids)")
                        .setParameter("ids", fakeVenueIds).executeUpdate();
                em.createNativeQuery("DELETE FROM venue_aliases WHERE venue_id IN (:ids)")
                        .setParameter("ids", fakeVenueIds).executeUpdate();
            }
            venues.deleteAll(fakeVenues);
        }

        List<String> fakePerformerNames = List.of(
                "霧島樂隊", "藍調三重奏", "午夜電台", "小島民謠社",
                "合成器少年", "午夜爵士三重奏", "海風民謠社",
                "Kirishima Band", "霧島", "Blue Trio", "Midnight Radio", "Synth Boy");
        // 先清掉與舊虛擬表演者有關的演出關聯與通知，避免舊演出殘留
        em.createNativeQuery("DELETE FROM notifications WHERE event_id IN (SELECT DISTINCT event_id FROM event_performers WHERE performer_id IN (SELECT id FROM performers WHERE name IN (:names)))")
                .setParameter("names", fakePerformerNames).executeUpdate();
        em.createNativeQuery("DELETE FROM events WHERE id IN (SELECT DISTINCT event_id FROM event_performers WHERE performer_id IN (SELECT id FROM performers WHERE name IN (:names)))")
                .setParameter("names", fakePerformerNames).executeUpdate();
        em.createNativeQuery("DELETE FROM event_performers WHERE performer_id IN (SELECT id FROM performers WHERE name IN (:names))")
                .setParameter("names", fakePerformerNames).executeUpdate();
        em.createNativeQuery("DELETE FROM follows WHERE performer_id IN (SELECT id FROM performers WHERE name IN (:names))")
                .setParameter("names", fakePerformerNames).executeUpdate();
        em.createNativeQuery("DELETE FROM products WHERE performer_id IN (SELECT id FROM performers WHERE name IN (:names))")
                .setParameter("names", fakePerformerNames).executeUpdate();
        em.createNativeQuery("DELETE FROM performers WHERE name IN (:names)")
                .setParameter("names", fakePerformerNames).executeUpdate();
        em.flush();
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