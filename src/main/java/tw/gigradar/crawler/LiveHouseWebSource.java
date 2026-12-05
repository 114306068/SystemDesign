package tw.gigradar.crawler;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import tw.gigradar.task.RealVenueSeeder;

/**
 * 真實場館節目爬蟲（Legacy Taipei / 女巫店）。
 * 直接解析 Legacy 官方首頁與節目頁、以及女巫店官方演出頁（https://www.witchhouse.org/performance）。
 */
@Component
public class LiveHouseWebSource implements Source {

    private static final Logger log = LoggerFactory.getLogger(LiveHouseWebSource.class);
    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
    private static final int TIMEOUT_MS = 15_000;

    // 支援 2026-12-04、2026/12/04、2026.12.04
    private static final Pattern FULL_DATE = Pattern.compile("(20\\d{2})\\s*[/\\-.年]\\s*(\\d{1,2})\\s*[/\\-.月]\\s*(\\d{1,2})");
    // 支援無年份的近期日期（如 12/05、12-05、12.05、12月5日）
    private static final Pattern SHORT_DATE = Pattern.compile("(?<!\\d)(\\d{1,2})\\s*[/\\-.月]\\s*(\\d{1,2})\\s*日?(?!\\d)");
    private static final Pattern PROGRAM_DATE = Pattern.compile("(?:演出日期|日期|時間)\\s*[:：]?\\s*(20\\d{2}\\s*[/\\-.年]\\s*\\d{1,2}\\s*[/\\-.月]\\s*\\d{1,2})");
    private static final Pattern TIME_IN_TEXT = Pattern.compile("(?:上午|下午|晚上|晚間)?\\s*(\\d{1,2})\\s*[:：點]\\s*(\\d{1,2})?");
    private static final Pattern AFTERNOON_HINT = Pattern.compile("(下午|晚上|晚間|pm|PM)");
    private static final Pattern WITCH_HEADER = Pattern.compile(
            "(\\d{1,2})\\s*\\.\\s*(\\d{1,2})\\s+(?:Mon|Tue|Wed|Thu|Fri|Sat|Sun)\\s+(\\d{1,2}:\\d{2})\\s+to\\s+\\d{1,2}:\\d{2}"
    );

    private final RealVenueSeeder seeder;

    public LiveHouseWebSource(RealVenueSeeder seeder) {
        this.seeder = seeder;
    }

    @Override
    public String moduleName() {
        return "taipei-livehouse-web";
    }

    @Override
    public List<RawEvent> fetch() {
        // 先清除舊的爬蟲演出，避免殘留錯亂或空白標題資料
        seeder.purgeOldCrawledEvents();

        List<RawEvent> results = new ArrayList<>();
        Set<String> seen = new HashSet<>();

        for (RawEvent ev : fetchLegacyOfficial()) {
            if (seen.add(ev.venueName() + "|" + ev.dateText() + "|" + ev.title())) {
                results.add(ev);
            }
        }

        for (RawEvent ev : fetchTheWallOfficial()) {
            if (seen.add(ev.venueName() + "|" + ev.dateText() + "|" + ev.title())) {
                results.add(ev);
            }
        }

        for (RawEvent ev : fetchWitchHouseOfficial()) {
            if (seen.add(ev.venueName() + "|" + ev.dateText() + "|" + ev.title())) {
                results.add(ev);
            }
        }

        if (results.isEmpty()) {
            log.warn("本次未從官方頁面抓到任何有效演出");
        }
        return results;
    }

    /** 抓取 Legacy Taipei 官網演出節目頁近期台北場次 */
    private List<RawEvent> fetchLegacyOfficial() {
        List<RawEvent> list = new ArrayList<>();
        String url = "https://www.legacy.com.tw/page/programlist/";
        try {
            Document doc = Jsoup.connect(url)
                    .userAgent(USER_AGENT)
                    .referrer("https://www.legacy.com.tw/")
                    .timeout(TIMEOUT_MS)
                    .get();
            Set<String> dedupKeys = new HashSet<>();

            // 優先解析節目清單區塊（放寬卡片文字長度上限與元素範圍，避免遺漏較長的簡介卡片）
            for (Element candidate : doc.select("li, tr, article, section, a[href], div")) {
                String cText = normalizeSpaces(candidate.text());
                if (cText.length() < 8 || cText.length() > 1400) continue;
                // 排除頁尾場館總覽說明（含「電話：(02)」「Email: service@legacy.com.tw」）
                if (cText.contains("service@legacy.com.tw") || cText.contains("電話：")) continue;

                Matcher pdm = PROGRAM_DATE.matcher(cText);
                String dateStr = null;
                if (pdm.find()) {
                    Matcher innerDate = FULL_DATE.matcher(pdm.group(1));
                    if (innerDate.find()) {
                        dateStr = innerDate.group(1) + "-" + pad2(innerDate.group(2)) + "-" + pad2(innerDate.group(3));
                    }
                } else {
                    Matcher dm = FULL_DATE.matcher(cText);
                    if (dm.find()) {
                        dateStr = dm.group(1) + "-" + pad2(dm.group(2)) + "-" + pad2(dm.group(3));
                    } else {
                        Matcher sdm = SHORT_DATE.matcher(cText);
                        if (sdm.find()) {
                            int m = Integer.parseInt(sdm.group(1));
                            int d = Integer.parseInt(sdm.group(2));
                            if (m >= 1 && m <= 12 && d >= 1 && d <= 31) {
                                String year = m == 1 ? "2027" : "2026";
                                dateStr = year + "-" + pad2(sdm.group(1)) + "-" + pad2(sdm.group(2));
                            }
                        }
                    }
                }
                if (dateStr == null) continue;

                // 僅在完整日期出現超過 2 次時視為包住多筆節目的外層容器，避免誤殺單一活動卡片
                int dateCount = 0;
                Matcher countMatcher = FULL_DATE.matcher(cText);
                while (countMatcher.find()) {
                    dateCount++;
                    if (dateCount > 2) break;
                }
                if (dateCount > 2) continue;

                // 僅保留台北相關場地（Legacy Taipei / Legacy TERA / Legacy mini / Legacy MAX / 華山 / 台北），排除台中場
                boolean isTaipeiVenue = cText.contains("Legacy Taipei")
                        || cText.contains("Legacy TERA")
                        || cText.contains("Legacy mini")
                        || cText.contains("Legacy MAX")
                        || cText.contains("台北")
                        || cText.contains("臺北")
                        || cText.contains("華山");
                boolean isTaichung = cText.contains("Legacy Taichung") || cText.contains("台中") || cText.contains("臺中");
                if (!isTaipeiVenue || isTaichung) continue;

                String title = extractLegacyProgramTitle(candidate, cText);
                if (isBadTitle(title)) continue;

                String link = "a".equals(candidate.tagName()) ? candidate.absUrl("href") : "";
                if (link.isBlank()) {
                    Element innerA = candidate.selectFirst("a[href]");
                    if (innerA != null) link = innerA.absUrl("href");
                }
                if (link.isBlank()) link = url;

                if (!dedupKeys.add(dateStr + "|" + title)) continue;

                list.add(new RawEvent(
                        title,
                        "Legacy Taipei",
                        dateStr,
                        extractTime(cText, "20:00"),
                        extractPerformers(title),
                        "indie",
                        link,
                        url
                ));
                log.debug("[Legacy Taipei 官網] 納入場次：{} | {}", dateStr, title);
            }
        } catch (Exception e) {
            log.warn("抓取 Legacy 失敗: {}", e.getMessage());
        }
        log.info("[Legacy Taipei 官網] 抓到 {} 筆", list.size());
        return list;
    }

    /** 抓取 The Wall Live House 近期演出資訊（https://www.artists.tw/gigs/venue/the-wall/） */
    private List<RawEvent> fetchTheWallOfficial() {
        List<RawEvent> list = new ArrayList<>();
        String url = "https://www.artists.tw/gigs/venue/the-wall/";
        Set<String> dedupKeys = new HashSet<>();

        try {
            Document doc = Jsoup.connect(url)
                    .userAgent(USER_AGENT)
                    .referrer("https://www.artists.tw/")
                    .timeout(TIMEOUT_MS)
                    .get();

            for (Element candidate : doc.select("article, li, tr, .gig, .gigs, .event, .card, .item, a[href], div")) {
                String cText = normalizeSpaces(candidate.text());
                if (cText.length() < 6 || cText.length() > 900) continue;
                if (cText.contains("©") || cText.contains("隱私權政策") || cText.contains("使用條款")) continue;

                String dateStr = null;
                Matcher fullMatcher = FULL_DATE.matcher(cText);
                if (fullMatcher.find()) {
                    dateStr = fullMatcher.group(1) + "-" + pad2(fullMatcher.group(2)) + "-" + pad2(fullMatcher.group(3));
                } else {
                    Matcher shortMatcher = SHORT_DATE.matcher(cText);
                    if (shortMatcher.find()) {
                        int month = Integer.parseInt(shortMatcher.group(1));
                        int day = Integer.parseInt(shortMatcher.group(2));
                        if (month >= 1 && month <= 12 && day >= 1 && day <= 31) {
                            String year = month == 1 ? "2027" : "2026";
                            dateStr = year + "-" + pad2(shortMatcher.group(1)) + "-" + pad2(shortMatcher.group(2));
                        }
                    }
                }
                if (dateStr == null) continue;

                // 避免抓到包住多場演出的大型外層容器
                int dateHits = 0;
                Matcher countFull = FULL_DATE.matcher(cText);
                while (countFull.find()) {
                    dateHits++;
                    if (dateHits > 2) break;
                }
                if (dateHits > 2) continue;

                String title = extractTheWallTitle(candidate, cText);
                if (isBadTitle(title)) continue;

                String link = "a".equals(candidate.tagName()) ? candidate.absUrl("href") : "";
                if (link.isBlank()) {
                    Element innerLink = candidate.selectFirst("a[href]");
                    if (innerLink != null) link = innerLink.absUrl("href");
                }
                if (link.isBlank()) link = url;

                if (!dedupKeys.add(dateStr + "|" + title)) continue;

                list.add(new RawEvent(
                        title,
                        "The Wall Live House",
                        dateStr,
                        extractTime(cText, "20:00"),
                        extractPerformers(title),
                        "rock",
                        link,
                        url
                ));
            }
        } catch (Exception e) {
            log.warn("抓取 The Wall 失敗: {}", e.getMessage());
        }

        log.info("[The Wall 官網] 抓到 {} 筆", list.size());
        return list;
    }

    private static String extractLegacyProgramTitle(Element candidate, String cText) {
        for (Element heading : candidate.select("h1, h2, h3, h4, .title, .name, a[href]")) {
            String hText = normalizeSpaces(heading.text());
            if (!hText.isBlank()
                    && hText.length() >= 2
                    && !hText.equalsIgnoreCase("BUY")
                    && !hText.equals("購票")
                    && !hText.equals("更多資訊")) {
                String cleaned = cleanLegacyTitle(hText, "");
                if (!isBadTitle(cleaned)) {
                    return cleaned.length() > 90 ? cleaned.substring(0, 90).trim() : cleaned;
                }
            }
        }
        return cleanLegacyTitle(cText, "");
    }

    private static String extractTheWallTitle(Element candidate, String cText) {
        for (Element heading : candidate.select("h1, h2, h3, h4, .title, .name, a[href]")) {
            String hText = normalizeSpaces(heading.text());
            if (!hText.isBlank()
                    && hText.length() >= 2
                    && !hText.equalsIgnoreCase("The Wall")
                    && !hText.equalsIgnoreCase("The Wall Live House")
                    && !hText.equalsIgnoreCase("BUY")
                    && !hText.equals("購票")) {
                String cleaned = cleanLegacyTitle(hText, "");
                if (!isBadTitle(cleaned)) {
                    return cleaned.length() > 90 ? cleaned.substring(0, 90).trim() : cleaned;
                }
            }
        }
        return cleanLegacyTitle(cText, "");
    }

    /** 抓取女巫店官方演出頁（https://www.witchhouse.org/performance） */
    private List<RawEvent> fetchWitchHouseOfficial() {
        List<RawEvent> list = new ArrayList<>();
        String url = "https://www.witchhouse.org/performance";
        try {
            Document doc = Jsoup.connect(url)
                    .userAgent(USER_AGENT)
                    .referrer("https://www.witchhouse.org/")
                    .timeout(TIMEOUT_MS)
                    .get();
            String bodyText = normalizeSpaces(doc.body().text());

            Matcher m = WITCH_HEADER.matcher(bodyText);
            List<int[]> spans = new ArrayList<>();
            List<String[]> metaList = new ArrayList<>();
            while (m.find()) {
                spans.add(new int[]{m.start(), m.end()});
                metaList.add(new String[]{m.group(1), m.group(2), m.group(3)});
            }

            Set<String> dedupKeys = new HashSet<>();
            for (int i = 0; i < spans.size(); i++) {
                int bodyStart = spans.get(i)[1];
                int bodyEnd = (i + 1 < spans.size()) ? spans.get(i + 1)[0] : bodyText.length();
                if (bodyStart >= bodyEnd) continue;

                int month = Integer.parseInt(metaList.get(i)[0]);
                int day = Integer.parseInt(metaList.get(i)[1]);
                String startTime = metaList.get(i)[2];
                if (month < 1 || month > 12 || day < 1 || day > 31) continue;

                String segment = bodyText.substring(bodyStart, bodyEnd);
                String title = cleanWitchTitle(segment);
                if (isBadTitle(title)) continue;

                String year = month == 1 ? "2027" : "2026";
                String dateStr = year + "/" + month + "/" + day;
                if (!dedupKeys.add(dateStr + "|" + title)) continue;

                list.add(new RawEvent(
                        title,
                        "女巫店",
                        dateStr,
                        startTime,
                        extractPerformers(title),
                        "folk",
                        url,
                        url
                ));
            }
        } catch (Exception e) {
            log.warn("抓取女巫店失敗: {}", e.getMessage());
        }
        log.info("[女巫店官網] 抓到 {} 筆", list.size());
        return list;
    }

    private static String normalizeSpaces(String s) {
        if (s == null) return "";
        return s.replace('\u200d', ' ')
                .replace('\u00a0', ' ')
                .replaceAll("\\s+", " ")
                .trim();
    }

    private static String pad2(String num) {
        int v = Integer.parseInt(num);
        return (v < 10 ? "0" : "") + v;
    }

    /** 從區塊文字擷取演出時間（例如 20:00、晚上 7:30），找不到則回傳預設時間。 */
    private static String extractTime(String text, String fallback) {
        if (text == null || text.isBlank()) {
            return fallback;
        }
        Matcher m = TIME_IN_TEXT.matcher(text);
        while (m.find()) {
            int hour = Integer.parseInt(m.group(1));
            int minute = m.group(2) != null ? Integer.parseInt(m.group(2)) : 0;
            // 排除年份前綴誤判，僅接受合理小時與分鐘
            if (hour >= 0 && hour <= 23 && minute >= 0 && minute <= 59) {
                if (hour < 12 && AFTERNOON_HINT.matcher(m.group(0)).find()) {
                    hour += 12;
                }
                return String.format("%02d:%02d", hour, minute);
            }
        }
        return fallback;
    }

    private static String cleanLegacyTitle(String raw, String matchedDateRaw) {
        String s = raw.replace(matchedDateRaw, "")
                .replaceAll("20\\d{2}[/\\-.年]\\d{1,2}[/\\-.月]\\d{1,2}日?", "")
                .replaceAll("(?<!\\d)\\d{1,2}[/\\-.月]\\d{1,2}日?(?!\\d)", "")
                .replaceAll("\\([一二三四五六日]\\)|（[一二三四五六日]）", "")
                .replaceAll("\\bBUY\\b|台北|臺北|台中|華山|\\|", "")
                .replaceAll("\\s+", " ")
                .trim();
        return s.length() > 80 ? s.substring(0, 80).trim() : s;
    }

    private static String cleanWitchTitle(String raw) {
        if (raw == null) return "";
        String cutBeforeMeta = raw.split("(?:日期｜|時間｜|票價｜|啟售｜|open：|start：|演出配置：|好朋友點名簿：|©\\s*Witch\\s*House)")[0];
        String s = normalizeSpaces(cutBeforeMeta);
        if (s.length() > 55) {
            int cut = s.lastIndexOf(' ', 55);
            s = cut > 12 ? s.substring(0, cut).trim() : s.substring(0, 55).trim();
        }
        return s;
    }

    private static boolean isBadTitle(String title) {
        if (title == null || title.isBlank() || title.length() < 2) return true;
        return title.matches("^[0-9/\\-.:()（）\\s]+$")
                || title.equalsIgnoreCase("BUY")
                || title.equalsIgnoreCase("Legacy Taipei")
                || title.equals("女巫店");
    }

    @SuppressWarnings("null")
    static List<String> extractPerformers(String title) {
        String main = title.replaceAll("《[^》]*》", "")
                           .replaceAll("【[^】]*】", "")
                           .replaceAll("\\([^)]*\\)", "")
                           .trim();
        if (main.isBlank()) main = title;

        String[] parts = main.split("\\s*(?:×|x|X|/|w/|W/|feat\\.|FEAT\\.|&|\\+)\\s*");
        List<String> names = Arrays.stream(parts)
                .map(String::trim)
                .filter(s -> s.length() >= 2 && s.length() <= 40)
                .distinct()
                .toList();
        return names.isEmpty() ? List.of(title.length() > 40 ? title.substring(0, 40) : title) : names;
    }
}