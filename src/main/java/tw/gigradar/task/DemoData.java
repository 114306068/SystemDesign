package tw.gigradar.task;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;
import tw.gigradar.model.*;
import tw.gigradar.model.enums.ClaimStatus;
import tw.gigradar.model.enums.CommissionRuleType;
import tw.gigradar.model.enums.EventSource;
import tw.gigradar.model.enums.UserRole;
import tw.gigradar.repository.*;
import tw.gigradar.service.PasswordHasher;

/**
 * 系統初始種子資料：建立示範帳號、台北三大真實 Live House 場館、示範表演者/別名/演出、
 * 場地空檔、抽成規則與爬蟲來源。
 */
@Component
public class DemoData {

    public static final String PASSWORD = "demo1234";

    private record VenueSeed(String name, String district, int capacity, String address, List<String> aliases) {}

    private record PerformerSeed(String name, String genre, List<String> aliases) {}

    private static final List<VenueSeed> VENUES = List.of(
            new VenueSeed(
                    "The Wall Live House",
                    "文山區",
                    600,
                    "台北市文山區羅斯福路四段200號B1",
                    List.of("The Wall", "THE WALL", "這牆音樂藝文展演空間", "公館The Wall")),
            new VenueSeed(
                    "女巫店",
                    "大安區",
                    80,
                    "台北市大安區新生南路三段56巷7號",
                    List.of("Witch House", "WITCH HOUSE", "台大女巫店")),
            new VenueSeed(
                    "Legacy Taipei",
                    "中正區",
                    1200,
                    "台北市中正區八德路一段1號（華山1914創意文化園區中5A館）",
                    List.of("Legacy", "LEGACY", "Legacy Taipei 傳 音樂展演空間", "永豐 Legacy Taipei")));

    private static final List<PerformerSeed> PERFORMERS = List.of(
            new PerformerSeed("霧島樂隊", "indie", List.of("Kirishima Band", "霧島")),
            new PerformerSeed("午夜爵士三重奏", "jazz", List.of("Midnight Jazz Trio")),
            new PerformerSeed("海風民謠社", "folk", List.of("Sea Breeze Folk")));

    private final UserRepository users;
    private final VenueRepository venues;
    private final PerformerRepository performers;
    private final EventRepository events;
    private final VenueSlotRepository slots;
    private final ProductRepository products;
    private final CommissionRuleRepository rules;
    private final FollowRepository follows;
    private final CrawlSourceRepository crawlSources;

    public DemoData(UserRepository users, VenueRepository venues, PerformerRepository performers,
                    EventRepository events, VenueSlotRepository slots, ProductRepository products,
                    CommissionRuleRepository rules, FollowRepository follows, CrawlSourceRepository crawlSources) {
        this.users = users;
        this.venues = venues;
        this.performers = performers;
        this.events = events;
        this.slots = slots;
        this.products = products;
        this.rules = rules;
        this.follows = follows;
        this.crawlSources = crawlSources;
    }

    @Transactional
    public void seed() {
        LocalDate today = LocalDate.now();

        User audience = users.save(new User("audience@demo.tw", "示範觀眾", UserRole.audience, PasswordHasher.hash(PASSWORD)));
        users.save(new User("band@demo.tw", "示範樂團（帳號）", UserRole.performer, PasswordHasher.hash(PASSWORD)));
        User venueOwner = users.save(new User("venue@demo.tw", "The Wall 場地方（帳號）", UserRole.venue, PasswordHasher.hash(PASSWORD)));
        User admin = users.save(new User("admin@demo.tw", "平台管理者", UserRole.admin, PasswordHasher.hash(PASSWORD)));
        audience.setPhone("0912-345-678");
        audience.setDistrict("大安區");
        audience.setFavoriteGenre("indie");

        List<Venue> v = new ArrayList<>();
        for (VenueSeed s : VENUES) {
            Venue venue = new Venue(s.name(), s.district());
            venue.setCapacity(s.capacity());
            venue.setAddress(s.address());
            s.aliases().forEach(venue::addAlias);
            v.add(venue);
        }
        v.get(0).setOwner(venueOwner);
        v.get(0).setClaimStatus(ClaimStatus.approved);
        venues.saveAll(v);

        List<Performer> p = new ArrayList<>();
        for (PerformerSeed ps : PERFORMERS) {
            Performer perf = new Performer(ps.name());
            perf.setGenre(ps.genre());
            ps.aliases().forEach(perf::addAlias);
            p.add(perf);
        }
        performers.saveAll(p);

        Event e1 = new Event("霧島樂隊《秋夜巡迴》台北站", v.get(0), today.plusDays(2), LocalTime.of(19, 30), EventSource.manual);
        e1.setGenre("indie");
        e1.getPerformers().add(p.get(0));

        Event e2 = new Event("深夜爵士即興夜", v.get(1), today.plusDays(5), LocalTime.of(21, 0), EventSource.manual);
        e2.setGenre("jazz");
        e2.getPerformers().add(p.get(1));

        Event e3 = new Event("跨界共演：霧島 × 海風民謠", v.get(2), today.plusDays(8), LocalTime.of(20, 0), EventSource.manual);
        e3.setGenre("folk");
        e3.getPerformers().add(p.get(0));
        e3.getPerformers().add(p.get(2));
        events.saveAll(List.of(e1, e2, e3));

        int[][] slotPlan = {{0, 4, 30000, 18000, 0}, {1, 6, 12000, 8000, 1}, {2, 9, 45000, 0, 0}};
        for (int[] s : slotPlan) {
            LocalDate slotDate = today.plusDays(s[1]);
            VenueSlot slot = new VenueSlot(v.get(s[0]), slotDate, LocalTime.of(19, 0), LocalTime.of(22, 0), BigDecimal.valueOf(s[2]));
            slot.setLastMinuteRent(s[3] > 0 ? BigDecimal.valueOf(s[3]) : null);
            slot.setApplyDeadline(slotDate.minusDays(2).atTime(23, 59));
            slot.setAllowCoPerformance(s[4] == 1);
            slot.setMaxPerformers(s[4] == 1 ? 2 : 1);
            slots.save(slot);
        }

        rules.saveAll(List.of(
                new CommissionRule(CommissionRuleType.match, new BigDecimal("0.10"), today.minusDays(30), admin),
                new CommissionRule(CommissionRuleType.merch, new BigDecimal("0.10"), today.minusDays(30), admin)));

        follows.saveAll(List.of(
                Follow.performer(audience, p.get(0)),
                Follow.genre(audience, "jazz")));

        crawlSources.save(new CrawlSource("台北三大 Live House 官網爬蟲", "taipei-livehouse-web", 1));
    }
}