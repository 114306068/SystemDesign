package tw.gigradar.crawler;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** KKTIX 與 Sappho 回應的解析（不連網、不需要資料庫）。 */
class FeedParseTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 10);

    @Test
    void kktixKeepsUpcomingEventsAtTheVenue() throws Exception {
        String body = """
                {"title":"The Wall 近期公開活動","entry":[
                  {"url":"https://thewalllivehouse.kktix.cc/events/a","published":"2026-12-12T19:30:00.000+08:00",
                   "title":"甲樂團《冬季專場》","summary":"專場簡介",
                   "content":"時間：2026/12/12 19:30(+0800)\\n地點：THE WALL LIVE HOUSE / 台北市文山區羅斯福路四段200號B1"},
                  {"url":"https://thewalllivehouse.kktix.cc/events/b","published":"2026-12-01T20:00:00.000+08:00",
                   "title":"已經結束的演出","summary":"",
                   "content":"地點：THE WALL LIVE HOUSE / 台北市文山區羅斯福路四段200號B1"},
                  {"url":"https://thewalllivehouse.kktix.cc/events/c","published":"2026-12-20T20:00:00.000+08:00",
                   "title":"主辦方在別的場地辦的活動","summary":"",
                   "content":"地點：台中某展演空間 / 台中市西區"}
                ]}""";
        var venue = KktixVenueFeed.VENUES.stream()
                .filter(v -> v.organizer().equals("thewalllivehouse")).findFirst().orElseThrow();

        List<RawEvent> events = new KktixVenueFeed().parse(body, venue, TODAY);

        assertThat(events).hasSize(1);
        RawEvent ev = events.get(0);
        assertThat(ev.title()).isEqualTo("甲樂團《冬季專場》");
        assertThat(ev.venueName()).isEqualTo("The Wall Live House");
        assertThat(ev.dateText()).isEqualTo("2026/12/12");
        assertThat(ev.timeText()).isEqualTo("19:30");
        assertThat(ev.ticketUrl()).isEqualTo("https://thewalllivehouse.kktix.cc/events/a");
        assertThat(ev.sourceUrl()).isEqualTo("https://thewalllivehouse.kktix.cc/events/a");
        assertThat(ev.description()).isEqualTo("專場簡介");
        assertThat(ev.performers()).containsExactly("甲樂團");
    }

    @Test
    void sapphoParsesEventsAndSkipsPastOnes() throws Exception {
        String body = """
                {"events":[
                  {"title":"Roy Patterson Quartet + Late Night Jam","start_date":"2026-12-12 21:00:00","all_day":false,
                   "url":"https://www.sappholive.com/event/roy/","website":"","cost":"$400",
                   "description":"<p>Jazz &amp; friends</p>"},
                  {"title":"Old Show","start_date":"2026-12-09 21:00:00","all_day":false,
                   "url":"https://www.sappholive.com/event/old/","website":"","cost":"","description":""},
                  {"title":"Closed All Day","start_date":"2026-12-24 00:00:00","all_day":true,
                   "url":"https://www.sappholive.com/event/closed/","website":"","cost":"","description":""}
                ]}""";

        List<RawEvent> events = new SapphoEventsFeed().parse(new ObjectMapper().readTree(body), TODAY);

        assertThat(events).hasSize(1);
        RawEvent ev = events.get(0);
        assertThat(ev.venueName()).isEqualTo(SapphoEventsFeed.VENUE_NAME);
        assertThat(ev.dateText()).isEqualTo("2026/12/12");
        assertThat(ev.timeText()).isEqualTo("21:00");
        assertThat(ev.genre()).isEqualTo("jazz");
        assertThat(ev.ticketUrl()).isNull();
        assertThat(ev.sourceUrl()).isEqualTo("https://www.sappholive.com/event/roy/");
        assertThat(ev.description()).isEqualTo("票價：$400\nJazz & friends");
        assertThat(ev.performers()).contains("Roy Patterson Quartet");
    }
}
