package tw.gigradar.crawler;

import java.time.LocalDate;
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
 * 真實場館節目爬蟲：Legacy Taipei / The Wall Live House / 女巫店官網，
 * 加上 KKTIX 場館售票頁（{@link KktixVenueFeed}）與 Sappho 官網活動 API（{@link SapphoEventsFeed}）。
 * 1. 「來源 (sourceUrl)」記錄該場演出的官方活動詳情網址。
 * 2. 「立即購票 (ticketUrl)」深入活動內頁擷取實際售票網站連結（iNDIEVOX / KKTIX / 拓元 / Accupass 等）。
 * 3. 「演出簡介 (description)」擷取活動內文、演出陣容說明、票價與進場時間。
 */
@Component
public class LiveHouseWebSource implements Source {

    private static final Logger log = LoggerFactory.getLogger(LiveHouseWebSource.class);
    private static final String USER_AGENT = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36";
    private static final int TIMEOUT_MS = 15_000;
    private static final int MAX_DESCRIPTION_LENGTH = 1500;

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
    private static final Pattern WITCH_META_BREAK = Pattern.compile(
            "\\s*(?=(?:日期｜|時間｜|票價｜|啟售｜|open：|OPEN：|start：|START：|演出配置：|好朋友點名簿：|注意事項：))"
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

    private record DetailPageInfo(String ticketUrl, String description) {}

    private final RealVenueSeeder seeder;
    private final KktixVenueFeed kktix;
    private final SapphoEventsFeed sappho;
    private final Map<String, DetailPageInfo> detailPageCache = new HashMap<>();

    public LiveHouseWebSource(RealVenueSeeder seeder, KktixVenueFeed kktix, SapphoEventsFeed sappho) {
        this.seeder = seeder;
        this.kktix = kktix;
        this.sappho = sappho;
    }

    @Override
    public String moduleName() {
        return "taipei-livehouse-web";
    }

    @Override
    public List<RawEvent> fetch() {
        // 先清除舊的爬蟲演出，避免殘留錯亂或空白標題資料
        seeder.purgeOldCrawledEvents();
        detailPageCache.clear();

        List<RawEvent> results = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        // KKTIX / Sappho 的資料有準確的開演時間與售票連結，先收；
        // 官網頁面若同一場館同一天已有這些資料，就不再重複加入（例如 The Wall 同時在 artists.tw 與 KKTIX）
        Set<String> feedVenueDays = new HashSet<>();
        LocalDate today = LocalDate.now();

        List<RawEvent> feedEvents = new ArrayList<>(kktix.fetchAll(today));
        feedEvents.addAll(sappho.fetchAll(today));
        for (RawEvent ev : feedEvents) {
            if (seen.add(ev.venueName() + "|" + ev.dateText() + "|" + ev.timeText() + "|" + ev.title())) {
                results.add(ev);
                feedVenueDays.add(ev.venueName() + "|" + ev.dateText());
            }
        }

        List<RawEvent> officialEvents = new ArrayList<>(fetchLegacyOfficial());
        officialEvents.addAll(fetchTheWallOfficial());
        officialEvents.addAll(fetchWitchHouseOfficial());
        for (RawEvent ev : officialEvents) {
            if (feedVenueDays.contains(ev.venueName() + "|" + normalizeDateKey(ev.dateText()))) continue;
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

                if (!dedupKeys.add(dateStr + "|" + title)) continue;

                String eventPageUrl = extractPrimaryEventLink(candidate, url);
                DetailPageInfo detail = resolveDetailPage(candidate, eventPageUrl, title);

                list.add(new RawEvent(
                        title,
                        "Legacy Taipei",
                        dateStr,
                        extractTime(cText, "20:00"),
                        extractPerformers(title),
                        "indie",
                        detail.ticketUrl(),
                        eventPageUrl,
                        detail.description()
                ));
                log.debug("[Legacy Taipei 官網] 納入場次：{} | {} | 來源={} | 購票={}", dateStr, title, eventPageUrl, detail.ticketUrl());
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

                if (!dedupKeys.add(dateStr + "|" + title)) continue;

                DetailPageInfo detail = resolveDetailPage(candidate, eventPageUrl, title);

                list.add(new RawEvent(
                        title,
                        "The Wall Live House",
                        dateStr,
                        extractWallTime(cText, "20:00"),
                        extractPerformers(title),
                        "rock",
                        detail.ticketUrl(),
                        eventPageUrl,
                        detail.description()
                ));
                log.debug("[The Wall 官網] 納入場次：{} | {} | 來源={} | 購票={}", dateStr, title, eventPageUrl, detail.ticketUrl());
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
        for (Element a : candidate.select("a[href]")) {
            String href = a.absUrl("href");
            if (!href.isBlank() && !href.startsWith("javascript:") && !href.equals(fallbackUrl) && !isTicketingDomain(href)) {
                return href;
            }
        }
        return fallbackUrl;
    }

    /** 整合擷取購票連結與活動詳情內文（同一活動內頁只連線一次） */
    private DetailPageInfo resolveDetailPage(Element candidate, String eventPageUrl, String title) {
        String cardTicket = findBestTicketUrlInElement(candidate, eventPageUrl);
        String cardSummary = extractCardFallbackDescription(candidate, title);

        if (eventPageUrl == null || eventPageUrl.isBlank()
                || eventPageUrl.equals("https://www.legacy.com.tw/page/programlist/")
                || eventPageUrl.equals("https://www.artists.tw/gigs/venue/the-wall/")) {
            return new DetailPageInfo(cardTicket != null ? cardTicket : eventPageUrl, cardSummary);
        }

        DetailPageInfo cached = fetchDetailPageInfo(eventPageUrl, title);
        String finalTicket = (cardTicket != null && !cardTicket.equals(eventPageUrl))
                ? cardTicket
                : cached.ticketUrl();
        String finalDesc = (cached.description() != null && !cached.description().isBlank())
                ? cached.description()
                : cardSummary;
        return new DetailPageInfo(finalTicket, finalDesc);
    }

    /** 進入單場活動內頁同時爬取售票平台網址與活動介紹內文 */
    private DetailPageInfo fetchDetailPageInfo(String eventPageUrl, String title) {
        if (detailPageCache.containsKey(eventPageUrl)) {
            return detailPageCache.get(eventPageUrl);
        }
        String resolvedTicket = eventPageUrl;
        String description = null;
        try {
            Document detailDoc = Jsoup.connect(eventPageUrl)
                    .userAgent(USER_AGENT)
                    .referrer(eventPageUrl)
                    .timeout(8_000)
                    .get();
            String foundTicket = findBestTicketUrlInElement(detailDoc.body(), eventPageUrl);
            if (foundTicket != null && !foundTicket.isBlank()) {
                resolvedTicket = foundTicket;
            }
            description = extractDetailPageDescription(detailDoc, title);
        } catch (Exception e) {
            log.debug("讀取活動內頁略過 ({}): {}", eventPageUrl, e.getMessage());
        }
        DetailPageInfo info = new DetailPageInfo(resolvedTicket, description);
        detailPageCache.put(eventPageUrl, info);
        return info;
    }

    /** 從活動詳情頁擷取乾淨的節目介紹、票價與入場時間資訊 */
    private static String extractDetailPageDescription(Document doc, String title) {
        if (doc == null || doc.body() == null) return null;
        Element root = doc.body().clone();
        root.select("script, style, nav, header, footer, iframe, noscript, button, svg, form, " +
                ".breadcrumb, .breadcrumbs, .related, .recommend, .share, .social, .cookie, .modal").remove();

        Element container = null;
        for (String selector : List.of(
                "article", "main", ".entry-content", ".post-content", ".program-content",
                ".event-content", ".gig-content", ".content", ".detail", "[class*=content]", "[class*=detail]")) {
            Element el = root.selectFirst(selector);
            if (el != null && normalizeSpaces(el.text()).length() >= 30) {
                container = el;
                break;
            }
        }
        if (container == null) {
            container = root;
        }

        container.select("br").after("\\n");
        container.select("p, li, h2, h3, h4, tr").after("\\n");
        String rawText = container.text().replace("\\n", "\n");

        List<String> lines = new ArrayList<>();
        Set<String> seenLines = new HashSet<>();
        String normalizedTitle = normalizeSpaces(title);

        for (String rawLine : rawText.split("\n")) {
            String line = normalizeSpaces(rawLine);
            if (line.length() < 2) continue;
            if (line.equals(normalizedTitle)) continue;
            if (isBoilerplateLine(line)) continue;
            if (seenLines.add(line)) {
                lines.add(line);
            }
        }

        if (lines.isEmpty()) return null;
        String joined = String.join("\n", lines).trim();
        return truncateCleanly(joined, MAX_DESCRIPTION_LENGTH);
    }

    /** 若沒有獨立內頁時，嘗試從列表卡片擷取票價或補充資訊 */
    private static String extractCardFallbackDescription(Element candidate, String title) {
        if (candidate == null) return null;
        String full = normalizeSpaces(candidate.text());
        if (full.length() <= title.length() + 8) return null;
        String stripped = full.replace(title, "").trim();
        if (stripped.length() < 8 || isBoilerplateLine(stripped)) return null;
        return truncateCleanly(stripped, 300);
    }

    private static boolean isBoilerplateLine(String line) {
        String lower = line.toLowerCase();
        return line.contains("©")
                || line.contains("隱私權政策")
                || line.contains("使用條款")
                || line.contains("service@legacy.com.tw")
                || line.equals("立即購票")
                || line.equals("購票")
                || line.equals("BUY")
                || line.equals("回上一頁")
                || line.equals("分享")
                || lower.startsWith("http://")
                || lower.startsWith("https://");
    }

    private static String truncateCleanly(String text, int maxLen) {
        if (text == null || text.length() <= maxLen) return text;
        int cut = text.lastIndexOf('\n', maxLen);
        if (cut < maxLen / 2) {
            cut = text.lastIndexOf(' ', maxLen);
        }
        return (cut > maxLen / 2 ? text.substring(0, cut) : text.substring(0, maxLen)).trim() + "…";
    }

    /** 從指定 DOM 區塊與純文字中擷取最精準的售票網站網址 */
    private static String findBestTicketUrlInElement(Element root, String eventPageUrl) {
        if (root == null) return null;

        for (Element a : root.select("a[href]")) {
            String href = a.absUrl("href");
            if (href.isBlank() || href.startsWith("javascript:")) continue;
            if (isTicketingDomain(href)) {
                return href;
            }
        }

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

                String description = formatWitchDescription(cleanedSegment);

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
                        url,
                        description
                ));
            }
        } catch (Exception e) {
            log.warn("抓取女巫店失敗: {}", e.getMessage());
        }
        log.info("[女巫店官網] 抓到 {} 筆", list.size());
        return list;
    }

    /** 將女巫店完整活動段落整理成易讀的多行介紹（含日期、時間、票價、演出配置與介紹內文） */
    private static String formatWitchDescription(String rawSegment) {
        if (rawSegment == null || rawSegment.isBlank()) return null;
        String withoutFooter = rawSegment.split("(?:©\\s*Witch\\s*House|台北市新生南路三段56巷7號)")[0];
        String normalized = normalizeSpaces(withoutFooter);
        if (normalized.length() < 6) return null;
        String formatted = WITCH_META_BREAK.matcher(normalized).replaceAll("\n").trim();
        return truncateCleanly(formatted, MAX_DESCRIPTION_LENGTH);
    }

    /** 把官網的日期字串轉成 yyyy/MM/dd，好跟 KKTIX / Sappho 的場次比對；轉不了就原樣回傳。 */
    private static String normalizeDateKey(String dateText) {
        try {
            return CrawlerPipeline.parseDate(dateText, LocalDate.now()).format(java.time.format.DateTimeFormatter.ofPattern("yyyy/MM/dd"));
        } catch (RuntimeException e) {
            return dateText;
        }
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
        if (s.length() > 80) {
            int cut = s.lastIndexOf(' ', 80);
            s = cut > 12 ? s.substring(0, cut).trim() : s.substring(0, 80).trim();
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

    /** 標題裡這些字之後通常是節目名稱，不是表演者名字。 */
    private static final Pattern PERFORMER_NAME_STOP = Pattern.compile(
            "[\\d一二三四五六七八九十百]+\\s*[週周]年|\\d+(?:st|nd|rd|th)\\b|Anniversary"
                    + "|首張|新專輯|專輯|發片|巡迴|演唱會|音樂會|講唱會|首次|(?:台灣|台北|全台)?首場|專場|簽唱|見面會|大師班|聯袂"
                    + "|\\b(?:World\\s+|Live\\s+)?Tour\\b|\\s(?:19|20)\\d{2}\\b|\\b(?:TAIPEI|Taipei)\\b|台北場|[\"“]|演出$",
            Pattern.CASE_INSENSITIVE);

    /** 整段是活動名稱而不是表演者時會有的字，例如「冬幻季限定」「台灣原創之夜」「最終站」「New Year Party」。 */
    private static final Pattern EVENT_SEGMENT = Pattern.compile(
            "限定|之夜|站$|計劃|大會|耶誕|聖誕|忘年會|跨年|\\bNight\\b|\\bParty\\b|\\bJam\\b", Pattern.CASE_INSENSITIVE);

    private static final Pattern CJK_NAME_THEN_TEXT = Pattern.compile("^(\\p{IsHan}{2,4})\\s+\\p{IsHan}.*$");

    /** 括號類：裡面通常是節目名稱，當作斷點。 */
    private static final String BRACKETS = "《[^》]*》|【[^】]*】|「[^」]*」|\\([^)]*\\)|（[^）]*）|\\{[^}]*\\}|｛[^｝]*｝|\\*[^*]*\\*";

    /**
     * 從演出標題猜表演者。例如「2027 謝和弦《夠愛》20週年巡迴演唱會 R-chord Love Enough Live Tour」只取「謝和弦」：
     * <ol>
     *   <li>拿掉「主辦單位：…」「演出場地：…」之後的字、日期（12/15–12/16）、裝飾符號、「Late Night Jam Hosted by」。</li>
     *   <li>括號當斷點只看第一段；整個標題都在括號裡時才用括號裡的字。</li>
     *   <li>再用「｜ - — －」切段，跳過像活動名稱的段落（限定、之夜、最終站、Party…）。</li>
     *   <li>拿掉開頭年份，遇到「巡迴、演唱會、專場、首張、週年、Tour…」或句號逗號就截斷。</li>
     *   <li>用「× x / feat. & + 、」分成多位表演者。整段都是活動名稱時回傳空清單。</li>
     * </ol>
     */
    @SuppressWarnings("null")
    static List<String> extractPerformers(String title) {
        String t = title
                .replaceAll("(?:主辦|協辦|承辦|贊助)單位\\s*[:：].*$", "")
                .replaceAll("演出(?:場地|地址)\\s*[:：].*$", "")
                .replaceAll("(?i)Late\\s+Night\\s+Jam\\s+Hosted\\s+by\\s+", "")
                .replaceAll("\\d{1,2}/\\d{1,2}(?:\\s*[–\\-~～]\\s*\\d{1,2}/\\d{1,2})?", " ")
                .replaceAll("[⟡⊹࣪˖✦✧★☆♪♫❤️]+", " ")
                .replaceAll("[\\p{So}\\p{Cn}]+", " ")
                .trim();
        String main = firstSegment(t.split(BRACKETS));
        if (main.isBlank()) {
            // 整個標題都在括號裡，例如「【Damien Rice "O' 25th Anniversary tour】」
            Matcher inner = Pattern.compile(BRACKETS).matcher(t);
            String innerText = inner.find() ? inner.group().substring(1, inner.group().length() - 1).trim() : "";
            String innerFirst = firstSegment(innerText.split(BRACKETS));
            main = innerFirst.isBlank() ? innerText : innerFirst;
        }

        List<String> segments = Arrays.stream(main.split("\\s*[｜|]\\s*|\\s+[-–—－]\\s*|\\s*[–—－]\\s*|\\s*——\\s*"))
                .map(String::trim)
                .filter(seg -> !seg.isBlank())
                .toList();
        // 有好幾段時跳過像活動名稱的段落；只有一段時留著，後面再逐個名字過濾
        main = segments.size() == 1 ? segments.get(0)
                : segments.stream().filter(seg -> !EVENT_SEGMENT.matcher(seg).find()).findFirst().orElse("");
        if (main.isBlank()) return List.of();

        String withoutYear = main.replaceFirst("^(?:19|20)\\d{2}\\s*年?\\s*", "");
        if (!withoutYear.isBlank()) main = withoutYear;
        main = main.split("[。，！？!?,]")[0];
        Matcher stop = PERFORMER_NAME_STOP.matcher(main);
        if (stop.find() && stop.start() >= 2) main = main.substring(0, stop.start());
        main = main.replaceAll("^[\\s\\-–—:：|｜,，、*]+|[\\s\\-–—:：|｜,，、*]+$", "");
        if (main.isBlank()) return List.of();

        String[] parts = main.split("\\s+[xX×]\\s+|\\s*×\\s*|\\s*/\\s*|\\s*(?:w/|W/|feat\\.?|FEAT\\.?|ft\\.)\\s*|\\s*[&＆+、]\\s*");
        List<String> names = Arrays.stream(parts)
                .map(String::trim)
                // 「謝博安 今年秋天很鮮明…」「鄒序 年底」：中文名字後面接空白和一段中文，只留名字
                .map(name -> CJK_NAME_THEN_TEXT.matcher(name).replaceFirst("$1"))
                .filter(name -> name.length() >= 2 && name.length() <= 40)
                .filter(name -> !EVENT_SEGMENT.matcher(name).find())
                .distinct()
                .toList();
        if (!names.isEmpty() || EVENT_SEGMENT.matcher(main).find()) return names;
        return main.length() >= 2 ? List.of(main.length() > 40 ? main.substring(0, 40).trim() : main) : List.of();
    }

    private static String firstSegment(String[] parts) {
        return Arrays.stream(parts).map(String::trim).filter(part -> !part.isBlank()).findFirst().orElse("");
    }
}