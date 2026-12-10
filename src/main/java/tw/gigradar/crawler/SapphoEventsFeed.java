package tw.gigradar.crawler;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import org.jsoup.Jsoup;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Sappho Live Jazz（薩珀爵士）官網的活動 API（WordPress The Events Calendar 外掛提供的公開 JSON）。
 * robots.txt 沒有禁止 /wp-json/。
 */
@Component
public class SapphoEventsFeed {

    public static final String VENUE_NAME = "Sappho Live Jazz";

    private static final Logger log = LoggerFactory.getLogger(SapphoEventsFeed.class);
    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
    private static final String API = "https://www.sappholive.com/wp-json/tribe/events/v1/events";
    private static final int TIMEOUT_MS = 15_000;
    private static final int MAX_PAGES = 4;
    private static final int MAX_DESCRIPTION_LENGTH = 1500;
    private static final DateTimeFormatter API_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy/MM/dd");
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("HH:mm");

    private final ObjectMapper json = new ObjectMapper();

    public List<RawEvent> fetchAll(LocalDate today) {
        List<RawEvent> all = new ArrayList<>();
        String url = API + "?per_page=50&start_date=" + today;
        try {
            for (int page = 0; page < MAX_PAGES && url != null; page++) {
                String body = FeedHttp.get(url, USER_AGENT, TIMEOUT_MS);
                JsonNode root = json.readTree(body);
                all.addAll(parse(root, today));
                String next = root.path("next_rest_url").asText("");
                url = next.isBlank() ? null : next;
            }
            log.info("[Sappho] 抓到 {} 筆近期演出", all.size());
        } catch (Exception e) {
            log.warn("[Sappho] 抓取失敗：{}", e.toString());
        }
        return all;
    }

    /** 解析一頁 API 回應，只留今天以後、非整天的場次。 */
    List<RawEvent> parse(JsonNode root, LocalDate today) {
        List<RawEvent> list = new ArrayList<>();
        for (JsonNode e : root.path("events")) {
            if (e.path("all_day").asBoolean(false)) continue;
            String title = Jsoup.parse(e.path("title").asText("")).text().strip();
            if (title.isEmpty()) continue;

            LocalDateTime startsAt;
            try {
                startsAt = LocalDateTime.parse(e.path("start_date").asText(""), API_TIME);
            } catch (DateTimeParseException ex) {
                continue;
            }
            if (startsAt.toLocalDate().isBefore(today)) continue;

            String eventUrl = e.path("url").asText(null);
            String website = e.path("website").asText("").strip();
            String description = Jsoup.parse(e.path("description").asText("")).text().strip();
            String cost = e.path("cost").asText("").strip();
            if (!cost.isEmpty()) {
                description = ("票價：" + cost + "\n" + description).strip();
            }
            if (description.length() > MAX_DESCRIPTION_LENGTH) {
                description = description.substring(0, MAX_DESCRIPTION_LENGTH) + "…";
            }

            list.add(new RawEvent(
                    title,
                    VENUE_NAME,
                    startsAt.toLocalDate().format(DATE),
                    startsAt.toLocalTime().format(TIME),
                    LiveHouseWebSource.extractPerformers(title),
                    "jazz",
                    website.isEmpty() ? null : website,
                    eventUrl,
                    description.isEmpty() ? null : description
            ));
        }
        return list;
    }
}
