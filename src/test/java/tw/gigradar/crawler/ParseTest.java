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
        assertThat(extractPerformers("Roy Patterson Quartet + Late Night Jam")).containsExactly("Roy Patterson Quartet"); // Late Night Jam 是活動，不是表演者
        assertThat(extractPerformers("{Masterclass} – Uri Caine 大師班")).containsExactly("Uri Caine");
        assertThat(extractPerformers("1976")).containsExactly("1976"); // 樂團名就是年份時不能被清空
    }

    @Test
    void extractPerformersHandlesOtherRealTitles() {
        assertThat(extractPerformers("《古典·爵士·當代·跨界》URI CAINE TAIPEI 2026 尤里·凱恩 與新藝術管弦樂團")).containsExactly("URI CAINE");
        assertThat(extractPerformers("《Concert》12/15–12/16｜URI CAINE &The Taiwan Jazz Ensemble 尤里・凱恩與台灣爵士樂團聯袂演出"))
                .containsExactly("URI CAINE", "The Taiwan Jazz Ensemble 尤里・凱恩與台灣爵士樂團");
        assertThat(extractPerformers("自然人・冬幻季限定｜昆蟲白—小白＆包子 insecteens guitar duo set")).containsExactly("昆蟲白");
        assertThat(extractPerformers("Taiwan Original Night｜台灣原創之夜 + Late Night Jam Hosted by Michael Wang Trio")).isEmpty();
        assertThat(extractPerformers("Roy Patterson Quartet + Late Night Jam Hosted by Michael Wang Trio"))
                .containsExactly("Roy Patterson Quartet", "Michael Wang Trio");
        assertThat(extractPerformers("Thomas Hu’s Xmas Quartet + Late Night Jam Hosted by Davis Tsai Trio"))
                .containsExactly("Thomas Hu’s Xmas Quartet", "Davis Tsai Trio");
        assertThat(extractPerformers("⟡Ἰ4河岸留言26th Take A Jam - 耶誕歐噴濺Ἰ4⟡")).isEmpty();
        assertThat(extractPerformers("* New Year Party!* 盜魂銅管樂團 Soul Heist Brass Band")).containsExactly("盜魂銅管樂團 Soul Heist Brass Band");
        assertThat(extractPerformers("杜郢POLO&口袋音樂Pocket Music－去浪漫化deromanticize小專場「你才浪漫，你全家都浪漫」"))
                .containsExactly("杜郢POLO", "口袋音樂Pocket Music");
        assertThat(extractPerformers("EGO EMO 4.0 Ego party pt.4")).isEmpty();
        assertThat(extractPerformers("馬思唯 MASIWEI - 樂透人生 2027 巡迴演唱會 – 站 主辦單位： ICON Promotions 演出場地： Legacy TERA 演出地址："))
                .containsExactly("馬思唯 MASIWEI");
        assertThat(extractPerformers("《走唱計劃白皮書 S3：異國追夢》最終站｜谷川晃熙 teruki 台灣首場專場")).containsExactly("谷川晃熙 teruki");
        assertThat(extractPerformers("【Damien Rice \"O' 25th Anniversary tour -Taipei】 主辦單位： 華貴娛樂、有種傳媒 演出場地： Legacy TER"))
                .containsExactly("Damien Rice");
        assertThat(extractPerformers("Swing Era Ukulele 搖擺年代烏克麗麗樂團《A Decade of Joy｜Swing Era 10th Anniversary Live》"))
                .containsExactly("Swing Era Ukulele 搖擺年代烏克麗麗樂團");
        assertThat(extractPerformers("Quintette du Petit Café")).containsExactly("Quintette du Petit Café");
        assertThat(extractPerformers("《聖誕》─ 王欣茹 X 吳思岑 X 林哲安 X 謝博安 今年秋天很鮮明 換季時約朋友出去玩"))
                .containsExactly("王欣茹", "吳思岑", "林哲安", "謝博安");
        assertThat(extractPerformers("【王大文 「別害羞」 演唱會】")).containsExactly("王大文");
        assertThat(extractPerformers("張倚瑄 guä 首次個人專場《TAKE26：FADE》 多虧有了時間")).containsExactly("張倚瑄 guä");
        assertThat(extractPerformers("2027 熱NOW忘年會-場 主辦單位： 若谷股份有限公司")).isEmpty();
        assertThat(extractPerformers("｛倒數開始的重新快樂｝守夜人&鄒序 年底，還來的及重新想起快樂。")).containsExactly("守夜人", "鄒序");
        assertThat(extractPerformers("段芸芸 Cloudie《麻雀雖小 Little Sparrow》創作專場")).containsExactly("段芸芸 Cloudie");
    }
}
