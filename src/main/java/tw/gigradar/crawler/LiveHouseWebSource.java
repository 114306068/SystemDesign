package tw.gigradar.crawler;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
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
 * 真實場館節目爬蟲（Legacy Taipei / The Wall Live House / 女巫店）。
 * 1. 「來源 (sourceUrl)」記錄該場演出的官方活動詳情網址。
 * 2. 「立即購票 (ticketUrl)」深入活動內頁擷取實際售票網站連結（iNDIEVOX / KKTIX / 拓元 / Accupass 等）。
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
    // 支援女巫店標題格式：「12 . 05 Sat 19:30 to 21:00」或「12.05 Sat 19:30 to 21:00」
    private static final Pattern WITCH_HEADER = Pattern.compile(
            "(\\d{1,2})\\s*\\.\\s*(\\d{1,2})\\s+(?:Mon|Tue|Wed|Thu|Fri|Sat|Sun)\\s+(\\d{1,2}:\\d{2})\\s+to\\s+\\d{1,2}:\\d{2}"
    );
    private static final Pattern WALL_CN_DATE = Pattern.compile("(?:(20\\d{2})\\s*年\\s*)?(\\d{1,2})\\s*月\\s*(\\d{1,2})\\s*日");
    private static final Pattern WALL_TIME = Pattern.compile("[·•|]\\s*(\\d{1,2}:\\d{2})");
    private static final Pattern URL_IN_TEXT = Pattern.compile("https?://[^\\s<>\"'）)】」』]+");
    private static final Pattern WITCH_TICKET_TAG = Pattern.compile("\\[TICKET:(https?://[^\\]]+)\\]");

    private static final List<String> TICKETING_DOMAINS = List.of(
            "indievox.com",
            "kktix.cc",
            "kktix.com",
            "tixcraft.com",
            "accupass.com",
            "ticketplus.com.tw",
            "opentix.life",
            "klook.com",
            "famiticket.com",
            "ibon.com.tw",
            "udnfunlife.com",
            "ticket.com.tw",
            "walkieticket.com",
            "peatix.com",
            "eventbrite.com",
            "forms.gle",
            "docs.google.com/forms"
    );

    private static final List<String> NON_TICKET_DOMAINS = List.of(
            "legacy.com.tw",
            "artists.tw",
            "witchhouse.org",
            "facebook.com",
            "instagram.com",
            "youtube.com",
            "youtu.be",
            "spotify.com",
            "music.apple.com",
            "maps.google.com",
            "google.com/maps"
    );

    private final RealVenueSeeder seeder;
    private final Map<String, String> detailTicketCache = new HashMap<>();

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
        detailTicketCache.clear();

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

            for (Element candidate : doc.select("li, tr, article, section, a[href], div")) {
                String cText = normalizeSpaces(candidate.text());
                if (cText.length() < 8 || cText.length() > 1400) continue;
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

                int dateCount = 0;
                Matcher countMatcher = FULL_DATE.matcher(cText);
                while (countMatcher.find()) {
                    dateCount++;
                    if (dateCount > 2) break;
                }
                if (dateCount > 2) continue;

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

                String eventPageUrl = extractPrimaryEventLink(candidate, url);
                String ticketUrl = resolveTicketUrl(candidate, eventPageUrl);

                if (!dedupKeys.add(dateStr + "|" + title)) continue;

                list.add(new RawEvent(
                        title,
                        "Legacy Taipei",
                        dateStr,
                        extractTime(cText, "20:00"),
                        extractPerformers(title),
                        "indie",
                        ticketUrl,
                        eventPageUrl
                ));
                log.debug("[Legacy Taipei 官網] 納入場次：{} | {} | 來源={} | 購票={}", dateStr, title, eventPageUrl, ticketUrl);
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

                String eventPageUrl = extractPrimaryEventLink(candidate, url);
                // 排除非演出之音樂新聞或專欄文章連結
                if (eventPageUrl.contains("/news/") || eventPageUrl.contains("/article/") || eventPageUrl.contains("/blog/")) {
                    continue;
                }

                String dateStr = null;
                Matcher wallCnMatcher = WALL_CN_DATE.matcher(cText);
                if (wallCnMatcher.find()) {
                    int month = Integer.parseInt(wallCnMatcher.group(2));
                    int day = Integer.parseInt(wallCnMatcher.group(3));
                    if (month >= 1 && month <= 12 && day >= 1 && day <= 31) {
                        String year = wallCnMatcher.group(1) != null
                                ? wallCnMatcher.group(1)
                                : (month <= 4 ? "2027" : "2026");
                        dateStr = year + "-" + pad2(wallCnMatcher.group(2)) + "-" + pad2(wallCnMatcher.group(3));
                    }
                } else {
                    Matcher fullMatcher = FULL_DATE.matcher(cText);
                    if (fullMatcher.find()) {
                        dateStr = fullMatcher.group(1) + "-" + pad2(fullMatcher.group(2)) + "-" + pad2(fullMatcher.group(3));
                    } else {
                        Matcher shortMatcher = SHORT_DATE.matcher(cText);
                        if (shortMatcher.find()) {
                            int month = Integer.parseInt(shortMatcher.group(1));
                            int day = Integer.parseInt(shortMatcher.group(2));
                            if (month >= 1 && month <= 12 && day >= 1 && day <= 31) {
                                String year = month <= 4 ? "2027" : "2026";
                                dateStr = year + "-" + pad2(shortMatcher.group(1)) + "-" + pad2(shortMatcher.group(2));
                            }
                        }
                    }
                }
                if (dateStr == null) continue;

                int dateHits = 0;
                Matcher countFull = FULL_DATE.matcher(cText);
                while (countFull.find()) {
                    dateHits++;
                    if (dateHits > 2) break;
                }
                if (dateHits > 2) continue;

                String title = extractTheWallTitle(candidate, cText);
                if (isBadTitle(title)) continue;

                if (title.length() < 4 || title.matches("^(?:週[一二三四五六日天]|星期[一二三四五六日天]|NT\\$.*|購票|詳情).*")) {
                    String fallbackTitle = cleanLegacyTitle(cText, "");
                    if (!isBadTitle(fallbackTitle) && fallbackTitle.length() >= 4) {
                        title = fallbackTitle.length() > 90 ? fallbackTitle.substring(0, 90).trim() : fallbackTitle;
                    }
                }

                String ticketUrl = resolveTicketUrl(candidate, eventPageUrl);

                if (!dedupKeys.add(dateStr + "|" + title)) continue;

                list.add(new RawEvent(
                        title,
                        "The Wall Live House",
                        dateStr,
                        extractWallTime(cText, "20:00"),
                        extractPerformers(title),
                        "rock",
                        ticketUrl,
                        eventPageUrl
                ));
                log.debug("[The Wall 官網] 納入場次：{} | {} | 來源={} | 購票={}", dateStr, title, eventPageUrl, ticketUrl);
            }
        } catch (Exception e) {
            log.warn("抓取 The Wall 失敗: {}", e.getMessage());
        }
        log.info("[The Wall 官網] 抓到 {} 筆", list.size());
        return list;
    }

    /** 從 Legacy 節目卡片元素擷取乾淨活動標題 */
    private static String extractLegacyProgramTitle(Element candidate, String cText) {
        for (Element heading : candidate.select("h1, h2, h3, h4, .title, .program-title, .name, strong, b")) {
            String hText = cleanLegacyTitle(normalizeSpaces(heading.text()), "");
            if (!isBadTitle(hText) && hText.length() >= 3) {
                return hText;
            }
        }
        return cleanLegacyTitle(cText, "");
    }

    /** 從 The Wall 節目卡片元素擷取乾淨活動標題 */
    private static String extractTheWallTitle(Element candidate, String cText) {
        for (Element heading : candidate.select("h1, h2, h3, h4, .title, .gig-title, .event-title, .name, strong, b")) {
            String hText = cleanLegacyTitle(normalizeSpaces(heading.text()), "");
            if (!isBadTitle(hText) && hText.length() >= 3) {
                return hText;
            }
        }
        for (Element a : candidate.select("a[href]")) {
            String href = a.absUrl("href");
            if (href.contains("/gigs/") && !href.contains("/venue/") && !href.contains("/artist/")) {
                String aText = cleanLegacyTitle(normalizeSpaces(a.text()), "");
                if (!isBadTitle(aText) && aText.length() >= 3) {
                    return aText;
                }
            }
        }
        return cleanLegacyTitle(cText, "");
    }

    /** 優先解析 The Wall 常見的「· 20:00」時間標記，找不到則退回通用時間解析 */
    private static String extractWallTime(String text, String fallback) {
        if (text != null && !text.isBlank()) {
            Matcher wm = WALL_TIME.matcher(text);
            if (wm.find()) {
                return wm.group(1);
            }
        }
        return extractTime(text, fallback);
    }

    /** 擷取該場演出的專屬活動網址（優先取場館官網或節目單頁的單場活動連結，作為「來源」網址） */
    private static String extractPrimaryEventLink(Element candidate, String fallbackUrl) {
        if ("a".equals(candidate.tagName())) {
            String href = candidate.absUrl("href");
            if (!href.isBlank() && !href.startsWith("javascript:") && !isTicketingDomain(href)) {
                return href;
            }
        }
        // 第一輪：優先尋找單場活動詳細頁（如 /gigs/xxx、/program/xxx、/event/xxx）
        for (Element a : candidate.select("a[href]")) {
            String href = a.absUrl("href");
            if (href.isBlank() || href.startsWith("javascript:") || href.equals(fallbackUrl) || isTicketingDomain(href)) {
                continue;
            }
            if ((href.contains("/gigs/") && !href.contains("/venue/") && !href.contains("/artist/"))
                    || href.contains("/program/")
                    || href.contains("/event/")) {
                return href;
            }
        }
        // 第二輪：取非售票平台且非列表首頁的站內連結
        for (Element a : candidate.select("a[href]")) {
            String href = a.absUrl("href");
            if (!href.isBlank() && !href.startsWith("javascript:") && !href.equals(fallbackUrl) && !isTicketingDomain(href)) {
                return href;
            }
        }
        return fallbackUrl;
    }

    /** 先從列表卡片尋找售票網址；若無則自動進入該場活動內頁（eventPageUrl）抓取實際售票網站 */
    private String resolveTicketUrl(Element candidate, String eventPageUrl) {
        String cardTicket = findBestTicketUrlInElement(candidate, eventPageUrl);
        if (cardTicket != null && !cardTicket.equals(eventPageUrl)) {
            return cardTicket;
        }
        if (eventPageUrl == null || eventPageUrl.isBlank()
                || eventPageUrl.equals("https://www.legacy.com.tw/page/programlist/")
                || eventPageUrl.equals("https://www.artists.tw/gigs/venue/the-wall/")) {
            return eventPageUrl;
        }
        return fetchTicketUrlFromDetailPage(eventPageUrl);
    }

    /** 進入單場活動內頁爬取實際售票平台網址（具網址快取，避免重複連線） */
    private String fetchTicketUrlFromDetailPage(String eventPageUrl) {
        if (detailTicketCache.containsKey(eventPageUrl)) {
            return detailTicketCache.get(eventPageUrl);
        }
        String resolved = eventPageUrl;
        try {
            Document detailDoc = Jsoup.connect(eventPageUrl)
                    .userAgent(USER_AGENT)
                    .referrer(eventPageUrl)
                    .timeout(8_000)
                    .get();
            String found = findBestTicketUrlInElement(detailDoc.body(), eventPageUrl);
            if (found != null && !found.isBlank()) {
                resolved = found;
            }
        } catch (Exception e) {
            log.debug("讀取活動內頁售票連結略過 ({}): {}", eventPageUrl, e.getMessage());
        }
        detailTicketCache.put(eventPageUrl, resolved);
        return resolved;
    }

    /** 從指定 DOM 區塊與純文字中擷取最精準的售票網站網址 */
    private static String findBestTicketUrlInElement(Element root, String eventPageUrl) {
        if (root == null) return null;

        // 1. 優先比對已知售票平台網域（iNDIEVOX / KKTIX / 拓元 / Accupass / Ticket Plus / OPENTIX 等）
        for (Element a : root.select("a[href]")) {
            String href = a.absUrl("href");
            if (href.isBlank() || href.startsWith("javascript:")) continue;
            if (isTicketingDomain(href)) {
                return href;
            }
        }

        // 2. 次之尋找帶有「購票 / 售票 / 預售 / BUY / Ticket」字樣且非場館資訊頁的外部連結
        // 3. 若內頁將售票網址貼成純文字或放在 data-href / onclick / script 中，從文字與 HTML 擷取售票平台網址
        Matcher textUrlMatcher = URL_IN_TEXT.matcher(root.text());
        while (textUrlMatcher.find()) {
            String candidateUrl = textUrlMatcher.group(0).replaceAll("[.,;:!?]+$", "");
            if (isTicketingDomain(candidateUrl)) {
                return candidateUrl;
            }
        }

        Matcher htmlUrlMatcher = URL_IN_TEXT.matcher(root.outerHtml());
        while (htmlUrlMatcher.find()) {
            String candidateUrl = htmlUrlMatcher.group(0).replaceAll("[.,;:!?\"'\\\\]+$", "");
            if (isTicketingDomain(candidateUrl)) {
                return candidateUrl;
            }
        }

        // 4. 若仍未命中已知售票網域，尋找活動內頁中明確另開視窗（target=_blank）的外部活動/報名連結
        for (Element a : root.select("a[target=_blank][href]")) {
            String href = a.absUrl("href");
            if (href.isBlank() || href.startsWith("javascript:") || href.equals(eventPageUrl)) continue;
            if (!isNonTicketDomain(href)) {
                return href;
            }
        }
        return null;
    }

    private static boolean isTicketingDomain(String url) {
        if (url == null) return false;
        String lower = url.toLowerCase();
        for (String domain : TICKETING_DOMAINS) {
            if (lower.contains(domain)) return true;
        }
        return false;
    }

    private static boolean isNonTicketDomain(String url) {
        if (url == null) return true;
        String lower = url.toLowerCase();
        for (String domain : NON_TICKET_DOMAINS) {
            if (lower.contains(domain)) return true;
        }
        return false;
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
            Document cloned = doc.clone();
            for (Element a : cloned.select("a[href]")) {
                String href = a.absUrl("href");
                if (isTicketingDomain(href)) {
                    a.after(" [TICKET:" + href + "] ");
                }
            }
            String bodyText = normalizeSpaces(cloned.body().text());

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
                String ticketUrl = url;
                Matcher tm = WITCH_TICKET_TAG.matcher(segment);
                if (tm.find()) {
                    ticketUrl = tm.group(1);
                } else {
                    Matcher plainUrl = URL_IN_TEXT.matcher(segment);
                    while (plainUrl.find()) {
                        String foundUrl = plainUrl.group(0).replaceAll("[.,;:!?]+$", "");
                        if (isTicketingDomain(foundUrl)) {
                            ticketUrl = foundUrl;
                            break;
                        }
                    }
                }

                String cleanedSegment = WITCH_TICKET_TAG.matcher(segment).replaceAll(" ");
                String title = cleanWitchTitle(cleanedSegment);
                if (isBadTitle(title)) continue;

                String year = month <= 4 ? "2027" : "2026";
                String dateStr = year + "-" + pad2(String.valueOf(month)) + "-" + pad2(String.valueOf(day));
                if (!dedupKeys.add(dateStr + "|" + title)) continue;

                list.add(new RawEvent(
                        title,
                        "女巫店",
                        dateStr,
                        startTime,
                        extractPerformers(title),
                        "folk",
                        ticketUrl,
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