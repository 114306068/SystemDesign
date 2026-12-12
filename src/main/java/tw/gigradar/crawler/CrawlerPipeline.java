package tw.gigradar.crawler;

import java.time.DateTimeException;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;
import tw.gigradar.model.CrawlRun;
import tw.gigradar.model.CrawlSource;
import tw.gigradar.model.Event;
import tw.gigradar.model.Performer;
import tw.gigradar.model.Venue;
import tw.gigradar.model.enums.CrawlRunStatus;
import tw.gigradar.model.enums.EventSource;
import tw.gigradar.repository.CrawlRunRepository;
import tw.gigradar.repository.CrawlSuppressionRepository;
import tw.gigradar.repository.EventRepository;
import tw.gigradar.service.DedupService;
import tw.gigradar.service.NotifyService;

/** 爬蟲流程：1.1 擷取 → 1.2 整理格式 → 1.3 比對並寫入 D2。所有來源共用。 */
@Service
public class CrawlerPipeline {

    private static final Logger log = LoggerFactory.getLogger(CrawlerPipeline.class);

    private final Map<String, Source> sources;
    private final DedupService dedup;
    private final NotifyService notify;
    private final EventRepository events;
    private final CrawlRunRepository runs;
    private final TransactionTemplate tx;
    private final CrawlSuppressionRepository suppressions;

    public CrawlerPipeline(List<Source> sources, DedupService dedup, NotifyService notify,
                           EventRepository events, CrawlRunRepository runs, PlatformTransactionManager txManager,
                           CrawlSuppressionRepository suppressions) {
        this.sources = sources.stream().collect(Collectors.toMap(Source::moduleName, Function.identity()));
        this.dedup = dedup;
        this.notify = notify;
        this.events = events;
        this.runs = runs;
        this.tx = new TransactionTemplate(txManager);
        this.suppressions = suppressions;
    }

    // ---------- 1.2 整理資料格式 ----------

    private static final Pattern FULL_DATE = Pattern.compile("(\\d{4})\\s*[/\\-.年]\\s*(\\d{1,2})\\s*[/\\-.月]\\s*(\\d{1,2})");
    private static final Pattern MONTH_DAY = Pattern.compile("(\\d{1,2})\\s*[/月]\\s*(\\d{1,2})");
    private static final Pattern TIME = Pattern.compile("(\\d{1,2})\\s*[:：點]\\s*(\\d{1,2})?");
    private static final Pattern AFTERNOON = Pattern.compile("(下午|晚上|晚間|pm|PM)");

    public static LocalDate parseDate(String text, LocalDate today) {
        Matcher m = FULL_DATE.matcher(text);
        if (m.find()) {
            return LocalDate.of(Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)), Integer.parseInt(m.group(3)));
        }
        m = MONTH_DAY.matcher(text);
        if (m.find()) {
            LocalDate d = LocalDate.of(today.getYear(), Integer.parseInt(m.group(1)), Integer.parseInt(m.group(2)));
            return d.isBefore(today) ? d.plusYears(1) : d;
        }
        throw new IllegalArgumentException("無法解析日期：'" + text + "'");
    }

    public static LocalTime parseTime(String text) {
        if (text == null || text.isBlank()) return null;
        Matcher m = TIME.matcher(text);
        if (!m.find()) return null;
        int hour = Integer.parseInt(m.group(1));
        int minute = m.group(2) != null ? Integer.parseInt(m.group(2)) : 0;
        if (hour < 12 && AFTERNOON.matcher(text).find()) hour += 12;
        return LocalTime.of(hour, minute);
    }

    public record CleanEvent(RawEvent raw, LocalDate eventDate, LocalTime startTime) {}

    public static CleanEvent normalize(RawEvent raw, LocalDate today) {
        try {
            return new CleanEvent(raw, parseDate(raw.dateText(), today), parseTime(raw.timeText()));
        } catch (DateTimeException e) {
            throw new IllegalArgumentException("日期時間不合理：" + raw.dateText() + " " + raw.timeText(), e);
        }
    }

    public static CleanEvent normalize(RawEvent raw) {
        return normalize(raw, LocalDate.now());
    }

    // ---------- 表演類型與風格判定（表演者優先 → 標題/陣容關鍵字 → 活動內文關鍵字 → 場館保底） ----------

    private record Classification(String category, String genre) {}

    private Classification classifyEvent(RawEvent raw, List<Performer> existingPerformers) {
        // 1. 優先採用資料庫既有表演者的類型與風格（例如表演者自行認領設定、或先前已辨識過）
        for (Performer p : existingPerformers) {
            if (p.getGenre() != null && !p.getGenre().isBlank()) {
                String cat = (p.getCategory() != null && !p.getCategory().isBlank())
                        ? p.getCategory()
                        : defaultCategoryForGenre(p.getGenre());
                return new Classification(cat, p.getGenre());
            }
        }

        // 2. 依演出標題與表演者名稱關鍵字推論
        String primaryText = (raw.title() + " " + String.join(" ", raw.performers())).toLowerCase(Locale.ROOT);
        Classification fromTitle = matchKeywords(primaryText);
        if (fromTitle != null) {
            return fromTitle;
        }

        // 3. 若標題為純意象命名，進一步從官網抓回的活動簡介推論
        if (raw.description() != null && !raw.description().isBlank()) {
            Classification fromDesc = matchKeywords(raw.description().toLowerCase(Locale.ROOT));
            if (fromDesc != null) {
                return fromDesc;
            }
        }

        // 4. 最後才退回爬蟲提供的場館預設保底值
        String fallbackGenre = (raw.genre() != null && !raw.genre().isBlank()) ? raw.genre().trim() : "indie";
        return new Classification(defaultCategoryForGenre(fallbackGenre), fallbackGenre);
    }

    private static Classification matchKeywords(String text) {
        if (containsAny(text, "漫才", "manzai")) {
            return new Classification("comedy", "manzai");
        }
        if (containsAny(text, "即興劇", "improv")) {
            return new Classification("comedy", "improv");
        }
        if (containsAny(text, "脫口秀", "單口", "stand-up", "standup", "open mic", "喜劇", "comedy", "卡米地")) {
            return new Classification("comedy", "standup");
        }
        if (containsAny(text, "舞台劇", "劇場", "讀劇", "戲劇", "默劇", "theater", "theatre")) {
            return new Classification("theater", "other");
        }
        if (containsAny(text, "講座", "對談", "座談", "工作坊", "分享會", "talk")) {
            return new Classification("talk", "other");
        }
        if (containsAny(text, "jazz", "爵士", "藍調", "blues", "swing", "bossa")) {
            return new Classification("music", "jazz");
        }
        if (containsAny(text, "electronic", "電子", "電音", "dj", "techno", "house", "synth", "合成器", "hip-hop", "hiphop", "嘻哈", "饒舌", "rap")) {
            return new Classification("music", "electronic");
        }
        if (containsAny(text, "folk", "民謠", "不插電", "acoustic", "木吉他", "唱作", "吟唱")) {
            return new Classification("music", "folk");
        }
        if (containsAny(text, "metal", "金屬", "龐克", "punk", "hardcore", "硬核", "post-rock", "後搖", "rock", "搖滾")) {
            return new Classification("music", "rock");
        }
        if (containsAny(text, "r&b", "soul", "靈魂", "流行", "pop")) {
            return new Classification("music", "pop");
        }
        return null;
    }

    private static String defaultCategoryForGenre(String genre) {
        if (genre == null) return "music";
        return switch (genre.toLowerCase(Locale.ROOT)) {
            case "standup", "manzai", "improv", "comedy" -> "comedy";
            default -> "music";
        };
    }

    private static boolean containsAny(String text, String... keywords) {
        for (String kw : keywords) {
            if (text.contains(kw)) return true;
        }
        return false;
    }

    // ---------- 1.3 比對並寫入 ----------

    public static class RunResult {
        public int fetched;
        public int inserted;
        public int merged;
        public int notified;
        public final List<String> skipped = new ArrayList<>();
    }

    @Transactional
    public RunResult upsertEvents(CrawlSource source, List<CleanEvent> cleaned) {
        RunResult result = new RunResult();
        result.fetched = cleaned.size();
        for (CleanEvent ce : cleaned) {
            RawEvent raw = ce.raw();
            Venue venue = dedup.findVenue(raw.venueName()).orElse(null);
            if (venue == null) {
                result.skipped.add("未知場館「" + raw.venueName() + "」：" + raw.title());
                continue;
            }

            // 標題裡的場館名稱不是表演者（例如「河岸留言26th Take A Jam」猜出「河岸留言」）
            String venueKey = venue.getName().replaceAll("\\s+", "").toLowerCase(Locale.ROOT);
            raw = raw.withPerformers(raw.performers().stream()
                    .filter(name -> !venueKey.contains(name.replaceAll("\\s+", "").toLowerCase(Locale.ROOT)))
                    .toList());

            List<Performer> existingPerformers = raw.performers().stream()
                    .map(dedup::findPerformer)
                    .flatMap(Optional::stream)
                    .toList();
            Classification cls = classifyEvent(raw, existingPerformers);

            List<Performer> performers = raw.performers().stream()
                    .map(name -> dedup.findOrCreatePerformer(name, cls.category(), cls.genre()))
                    .toList();

            // 管理者修正或隱藏過的場次：不再新增也不再覆蓋
            if (suppressions.isSuppressed(venue.getId(), ce.eventDate(), ce.startTime())) {
                result.merged++;
                continue;
            }
            Event existing = dedup.findDuplicateEvent(venue.getId(), ce.eventDate(), ce.startTime()).orElse(null);
            if (existing != null && existing.isAdminEdited()) {
                result.merged++;
                continue;
            }
            if (existing != null) {
                boolean crawledBefore = existing.getCrawlSource() != null;
                if (existing.getStartTime() == null) existing.setStartTime(ce.startTime());
                if (raw.ticketUrl() != null && !raw.ticketUrl().isBlank()) existing.setTicketUrl(raw.ticketUrl());
                if (existing.getCategory() == null) existing.setCategory(cls.category());
                if (existing.getGenre() == null) existing.setGenre(cls.genre());
                if ((existing.getDescription() == null || existing.getDescription().isBlank())
                        && raw.description() != null && !raw.description().isBlank()) {
                    existing.setDescription(raw.description().strip());
                }
                if (raw.sourceUrl() != null && !raw.sourceUrl().isBlank()) existing.setSourceUrl(raw.sourceUrl());
                if (existing.getCrawlSource() == null) existing.setCrawlSource(source);
                if ((existing.getTitle() == null || existing.getTitle().isBlank()) && raw.title() != null && !raw.title().isBlank()) {
                    existing.setTitle(raw.title());
                }
                // 舊版爬蟲把整串標題當成表演者（例如「2027 謝和弦《夠愛》…」），
                // 這次猜得比較準時，把包含新名字的舊長名稱換掉（只動爬蟲建立的演出，不碰主辦方自己發布的）
                // 舊版直接拿標題開頭當名字的（長度 12 字以上、是標題的開頭、這次沒猜到）也一併拿掉
                String eventTitle = existing.getTitle() == null ? "" : existing.getTitle();
                if (crawledBefore) existing.getPerformers().removeIf(old -> !performers.contains(old)
                        && ((old.getName().length() >= 12 && eventTitle.startsWith(old.getName()))
                            || performers.stream().anyMatch(p -> old.getName().length() > p.getName().length()
                                    && old.getName().contains(p.getName()))));
                for (Performer p : performers) {
                    if (!existing.getPerformers().contains(p)) existing.getPerformers().add(p);
                }
                events.save(existing);
                result.merged++;
                continue;
            }

            Event event = new Event(raw.title(), venue, ce.eventDate(), ce.startTime(), EventSource.crawler);
            event.setCategory(cls.category());
            event.setGenre(cls.genre());
            if (raw.description() != null && !raw.description().isBlank()) {
                event.setDescription(raw.description().strip());
            }
            event.setTicketUrl(raw.ticketUrl());
            event.setCrawlSource(source);
            event.setSourceUrl(raw.sourceUrl());
            event.getPerformers().addAll(performers);
            events.saveAndFlush(event);
            result.inserted++;
            result.notified += notify.notifyFollowers(event);
        }
        return result;
    }

    public CrawlRun runSource(CrawlSource source) {
        LocalDateTime startedAt = LocalDateTime.now();
        CrawlRun run;
        try {
            run = tx.execute(status -> {
                Source impl = sources.get(source.getModule());
                if (impl == null) throw new IllegalStateException("找不到爬蟲模組：" + source.getModule());
                List<RawEvent> raws = impl.fetch();
                List<CleanEvent> cleaned = new ArrayList<>();
                List<String> problems = new ArrayList<>();
                for (RawEvent r : raws) {
                    try {
                        cleaned.add(normalize(r));
                    } catch (IllegalArgumentException e) {
                        problems.add(e.getMessage());
                    }
                }
                RunResult result = upsertEvents(source, cleaned);
                problems.addAll(result.skipped);

                CrawlRun r = new CrawlRun(source, startedAt);
                r.setFetchedCount(raws.size());
                r.setInsertedCount(result.inserted);
                r.setMergedCount(result.merged);
                r.setStatus(raws.size() < source.getExpectedMinCount() ? CrawlRunStatus.anomaly : CrawlRunStatus.success);
                r.setMessage(problems.isEmpty() ? null : String.join("\n", problems));
                r.setFinishedAt(LocalDateTime.now());
                return runs.save(r);
            });
        } catch (RuntimeException e) {
            CrawlRun failed = new CrawlRun(source, startedAt);
            failed.setStatus(CrawlRunStatus.failed);
            failed.setMessage(e.toString());
            failed.setFinishedAt(LocalDateTime.now());
            run = tx.execute(status -> runs.save(failed));
        }
        if (run.getStatus() != CrawlRunStatus.success) {
            log.warn("[警告] 來源 {} 狀態 {}：{}", source.getName(), run.getStatus(), run.getMessage());
        }
        return run;
    }
}