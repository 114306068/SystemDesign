package tw.gigradar.crawler;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static tw.gigradar.crawler.CrawlerPipeline.parseDate;
import static tw.gigradar.crawler.CrawlerPipeline.parseTime;
import static tw.gigradar.crawler.LiveHouseWebSource.extractPerformers;

import java.time.LocalDate;
import java.time.LocalTime;
import org.junit.jupiter.api.Test;
import tw.gigradar.service.NameNormalizer;
import tw.gigradar.service.PasswordHasher;

/** 不需要資料庫的單元測試：1.2 整理格式、名稱正規化、密碼雜湊。 */
class ParseTest {

    @Test
    void parseDateFormats() {
        LocalDate today = LocalDate.of(2026, 11, 17);
        assertThat(parseDate("2026/12/05", today)).isEqualTo(LocalDate.of(2026, 12, 5));
        assertThat(parseDate("2026-12-05", today)).isEqualTo(LocalDate.of(2026, 12, 5));
        assertThat(parseDate("12月5日(六)", today)).isEqualTo(LocalDate.of(2026, 12, 5));
        assertThat(parseDate("1/10", today)).isEqualTo(LocalDate.of(2027, 1, 10)); // 沒寫年份 → 往後推
        assertThatThrownBy(() -> parseDate("近期公布", today)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void parseTimeFormats() {
        assertThat(parseTime("19:30")).isEqualTo(LocalTime.of(19, 30));
        assertThat(parseTime("晚上7:30")).isEqualTo(LocalTime.of(19, 30));
        assertThat(parseTime("下午3點")).isEqualTo(LocalTime.of(15, 0));
        assertThat(parseTime(null)).isNull();
    }

    @Test
    void normalizeIgnoresWidthCaseSpaces() {
        assertThat(NameNormalizer.normalize("北岸 LIVE HOUSE")).isEqualTo(NameNormalizer.normalize("北岸Live House"));
        assertThat(NameNormalizer.normalize("ＡＢＣ　Band")).isEqualTo("abcband");
    }

    @Test
    void passwordHashRoundTrip() {
        String stored = PasswordHasher.hash("demo1234");
        assertThat(stored).startsWith("pbkdf2_sha256$200000$");
        assertThat(PasswordHasher.verify("demo1234", stored)).isTrue();
        assertThat(PasswordHasher.verify("wrong", stored)).isFalse();
    }

    @Test
    void extractPerformersKeepsOnlyTheArtistName() {
        assertThat(extractPerformers("2027 謝和弦《夠愛》20週年巡迴演唱會 R-chord Love Enough Live Tour 2027 主辦單位： 馬槽音樂整合行銷股份有限公司 演出"))
                .containsExactly("謝和弦");
        assertThat(extractPerformers("廖欸登 Adam Liao 首張專輯發片專場 12 月登 THE WALL")).containsExactly("廖欸登 Adam Liao");
        assertThat(extractPerformers("古川麦 × 王雁盟《聆聽貝殼裡的宇宙》（Special Guest 橋本翼）")).containsExactly("古川麦", "王雁盟");
        assertThat(extractPerformers("《世界探戈日---探戈熠章》Momoko Aida x TANVOLUTION")).containsExactly("Momoko Aida", "TANVOLUTION");
        assertThat(extractPerformers("甲樂團《冬季專場》")).containsExactly("甲樂團");
        assertThat(extractPerformers("Roy Patterson Quartet + Late Night Jam")).containsExactly("Roy Patterson Quartet", "Late Night Jam");
        assertThat(extractPerformers("{Masterclass} – Uri Caine 大師班")).containsExactly("Uri Caine");
        assertThat(extractPerformers("1976")).containsExactly("1976"); // 樂團名就是年份時不能被清空
    }
}
