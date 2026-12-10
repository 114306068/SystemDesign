package tw.gigradar.crawler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * KKTIX 場館售票頁的公開活動清單（https://{主辦代號}.kktix.cc/events.json）。
 * KKTIX 的 robots.txt 允許抓取；清單內含活動時間、地點、簡介與售票連結。
 * 要多抓一間在 KKTIX 售票的場館，只要在 {@link #VENUES} 加一行。
 */
@Component
public class KktixVenueFeed {

    private static final Logger log = LoggerFactory.getLogger(KktixVenueFeed.class);
    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
    private static final int TIMEOUT_MS = 15_000;
    private static final int MAX_DESCRIPTION_LENGTH = 1500;
    private static final Pattern LOCATION = Pattern.compile("地點[：:]\\s*([^\\n]*)");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    /**
     * @param organizer        KKTIX 主辦代號（網址 xxx.kktix.cc 的 xxx）
     * @param venueName        對應 venues.name
     * @param genre            抓不到風格時的保底值
     * @param locationKeywords 活動「地點」須含其一（不分大小寫），用來排除主辦方在別的場地辦的活動
     */
    public record KktixVenue(String organizer, String venueName, String genre, List<String> locationKeywords) {}

    public static final List<KktixVenue> VENUES = List.of(
            new KktixVenue("thewalllivehouse", "The Wall Live House", "rock", List.of("the wall", "羅斯福路四段200號")),
            new KktixVenue("riversidelivehouse", "河岸留言西門紅樓展演館", "indie", List.of("河岸留言", "西寧南路177號")),
            new KktixVenue("pipelivemusic", "PIPE Live Music", "indie", List.of("pipe", "水管音樂")),
            new KktixVenue("cornerhouse", "Corner House 角落文創展演空間", "indie", List.of("corner house", "忠孝東路六段21號")),
            new KktixVenue("nuzone", "NUZONE 展演空間", "indie", List.of("nuzone", "市民大道三段198號"))
    );

    private final ObjectMapper json = new ObjectMapper();

    public List<RawEvent> fetchAll(LocalDate today) {
        List<RawEvent> all = new ArrayList<>();
        for (KktixVenue venue : VENUES) {
            String url = "https://" + venue.organizer() + ".kktix.cc/events.json";
            try {
                String body = FeedHttp.get(url, USER_AGENT, TIMEOUT_MS);
                List<RawEvent> found = parse(body, venue, today);
                log.info("[KKTIX] {} 抓到 {} 筆近期演出", venue.venueName(), found.size());
                all.addAll(found);
            } catch (Exception e) {
                log.warn("[KKTIX] {} 抓取失敗：{}", venue.venueName(), e.toString());
            }
        }
        return all;
    }

    /** 解析 events.json，只留今天以後、地點符合的場次。 */
    List<RawEvent> parse(String body, KktixVenue venue, LocalDate today) throws java.io.IOException {
        List<RawEvent> list = new ArrayList<>();
        for (JsonNode entry : json.readTree(body).path("entry")) {
            String title = entry.path("title").asText("").strip();
            String start = entry.path("published").asText("");
            String eventUrl = entry.path("url").asText(null);
            if (title.isEmpty() || start.isEmpty()) continue;

            OffsetDateTime startsAt;
            try {
                startsAt = OffsetDateTime.parse(start);
            } catch (DateTimeParseException e) {
                continue;
            }
            if (startsAt.toLocalDate().isBefore(today)) continue;

            String content = entry.path("content").asText("");
            Matcher loc = LOCATION.matcher(content);
            if (loc.find() && !matchesVenue(loc.group(1), venue.locationKeywords())) continue;

            String summary = entry.path("summary").asText("").strip();
            String description = summary.isEmpty() ? content.strip() : summary;
            if (description.length() > MAX_DESCRIPTION_LENGTH) {
                description = description.substring(0, MAX_DESCRIPTION_LENGTH) + "…";
            }

            list.add(new RawEvent(
                    title,
                    venue.venueName(),
                    startsAt.toLocalDate().format(DATE),
                    startsAt.toLocalTime().format(TIME),
                    LiveHouseWebSource.extractPerformers(title),
                    venue.genre(),
                    eventUrl,
                    eventUrl,
                    description.isEmpty() ? null : description
            ));
        }
        return list;
    }

    private static boolean matchesVenue(String location, List<String> keywords) {
        String lower = location.toLowerCase(Locale.ROOT);
        for (String kw : keywords) {
            if (lower.contains(kw.toLowerCase(Locale.ROOT))) return true;
        }
        return false;
    }
}
