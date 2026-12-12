package tw.gigradar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.HashSet;
import java.util.Set;
import java.util.stream.StreamSupport;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import tw.gigradar.model.CrawlSource;
import tw.gigradar.model.Event;
import tw.gigradar.model.enums.EventSource;
import tw.gigradar.repository.CrawlSourceRepository;
import tw.gigradar.repository.EventRepository;
import tw.gigradar.repository.VenueRepository;
import tw.gigradar.support.TestDemoData;
import tw.gigradar.task.DemoData;

/** API 測試：每個測試前放入示範資料，測試結束自動復原（@Transactional）。不需要 MySQL。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ApiTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TestDemoData demoData;
    @Autowired CrawlSourceRepository crawlSources;
    @Autowired EventRepository events;
    @Autowired VenueRepository venues;

    @BeforeEach
    void seed() {
        demoData.seed();
    }

    private JsonNode getJson(String url) throws Exception {
        String body = mvc.perform(get(url)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return json.readTree(body);
    }

    private static Iterable<JsonNode> each(JsonNode array) {
        return array::elements;
    }

    @Test
    void health() throws Exception {
        assertThat(getJson("/api/health").get("status").asText()).isEqualTo("ok");
    }

    @Test
    void searchByDistrict() throws Exception {
        JsonNode events = getJson("/api/events?district=中正區");
        assertThat(events).isNotEmpty();
        for (JsonNode e : each(events)) {
            assertThat(e.at("/venue/district").asText()).isEqualTo("中正區");
        }
    }

    @Test
    void searchByPerformerAlias() throws Exception {
        // 用英文別名也找得到霧島樂隊（含共演場）
        JsonNode events = getJson("/api/events?performer=Kirishima");
        assertThat(events).hasSize(2);
        for (JsonNode e : each(events)) {
            assertThat(StreamSupport.stream(each(e.get("performers")).spliterator(), false)
                    .anyMatch(p -> p.get("name").asText().equals("霧島樂隊"))).isTrue();
        }
    }

    @Test
    void publicPerformerProfilesOnlyIncludeClaimedPerformers() throws Exception {
        JsonNode profiles = getJson("/api/performers?profiles_only=true");
        assertThat(profiles).hasSize(1);
        int profileId = profiles.get(0).get("id").asInt();
        assertThat(getJson("/api/performers/" + profileId).at("/performer/id").asInt()).isEqualTo(profileId);

        JsonNode allPerformers = getJson("/api/performers");
        int unclaimedId = StreamSupport.stream(each(allPerformers).spliterator(), false)
                .filter(performer -> performer.get("id").asInt() != profileId)
                .findFirst().orElseThrow().get("id").asInt();
        mvc.perform(get("/api/performers/" + unclaimedId)).andExpect(status().isNotFound());

        JsonNode directory = getJson("/api/performers/directory");
        assertThat(directory).hasSize(allPerformers.size());
        assertThat(directory.findValuesAsText("profile_enabled")).contains("true");
        assertThat(directory.findValuesAsText("profile_enabled")).contains("false");
    }

    @Test
    void searchBySourceType() throws Exception {
        CrawlSource source = crawlSources.save(new CrawlSource("Test crawler", "test-crawler", 1));
        Event crawlerEvent = new Event("Crawler event", venues.findAll().get(0), LocalDate.now().plusDays(2),
                LocalTime.of(19, 0), EventSource.crawler);
        crawlerEvent.setCrawlSource(source);
        events.save(crawlerEvent);

        JsonNode performerEvents = getJson("/api/events?source_type=performer");
        assertThat(performerEvents).isNotEmpty();
        for (JsonNode event : each(performerEvents)) {
            assertThat(event.get("source_type").asText()).isEqualTo("performer");
        }

        JsonNode crawlerEvents = getJson("/api/events?source_type=crawler");
        assertThat(crawlerEvents).hasSize(1);
        assertThat(crawlerEvents.get(0).get("source_type").asText()).isEqualTo("crawler");
    }

    @Test
    void eventSearchPagesWithTotalHeaders() throws Exception {
        int total = getJson("/api/events?limit=200").size();
        assertThat(total).isGreaterThan(2);

        var first = mvc.perform(get("/api/events?limit=2&page=0")).andExpect(status().isOk()).andReturn().getResponse();
        assertThat(first.getHeader("X-Total-Count")).isEqualTo(String.valueOf(total));
        assertThat(first.getHeader("X-Total-Pages")).isEqualTo(String.valueOf((total + 1) / 2));
        JsonNode page0 = json.readTree(first.getContentAsString());
        JsonNode page1 = getJson("/api/events?limit=2&page=1");
        assertThat(page0).hasSize(2);
        assertThat(page1).isNotEmpty();

        Set<Integer> ids = new HashSet<>();
        for (JsonNode e : each(page0)) ids.add(e.get("id").asInt());
        for (JsonNode e : each(page1)) assertThat(ids.add(e.get("id").asInt())).isTrue(); // 兩頁不重複

        assertThat(getJson("/api/events?limit=2&page=" + total)).isEmpty(); // 超過最後一頁 → 空陣列
    }

    @Test
    void eventJsonUsesSnakeCase() throws Exception {
        JsonNode e = getJson("/api/events").get(0);
        assertThat(e.has("event_date")).isTrue();
        assertThat(e.has("ticket_url")).isTrue();
        assertThat(e.at("/start_time").asText()).matches("\\d{2}:\\d{2}(:\\d{2})?");
    }

    @Test
    void missingEventReturns404WithDetail() throws Exception {
        String body = mvc.perform(get("/api/events/999999")).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(body).get("detail").asText()).isEqualTo("找不到這場演出");
    }

    @Test
    void openSlotsUseLastMinuteRent() throws Exception {
        JsonNode slots = getJson("/api/slots");
        assertThat(slots).hasSize(4);
        JsonNode deal = StreamSupport.stream(each(slots).spliterator(), false)
                .filter(s -> !s.get("last_minute_rent").isNull()).findFirst().orElseThrow();
        assertThat(deal.get("effective_rent").decimalValue()).isEqualByComparingTo(deal.get("last_minute_rent").decimalValue());
    }

    @Test
    void coPerformanceFilter() throws Exception {
        JsonNode slots = getJson("/api/slots?co_performance_only=true");
        assertThat(slots).isNotEmpty();
        for (JsonNode s : each(slots)) {
            assertThat(s.get("allow_co_performance").asBoolean()).isTrue();
        }
    }

    @Test
    void currentCommissionRulesForAdmin() throws Exception {
        String body = mvc.perform(get("/api/admin/commission-rules/current").with(user("admin@demo.tw").roles("ADMIN")))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        Set<String> types = new HashSet<>();
        for (JsonNode r : each(json.readTree(body))) {
            types.add(r.get("rule_type").asText());
        }
        assertThat(types).containsExactlyInAnyOrder("match", "merch");
    }

    @Test
    void adminApiIsClosedToOthers() throws Exception {
        mvc.perform(get("/api/admin/commission-rules/current")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/commission-rules/current").with(user("audience@demo.tw").roles("AUDIENCE")))
                .andExpect(status().isForbidden());
    }

    @Test
    void frontendIsServed() throws Exception {
        mvc.perform(get("/index.html")).andExpect(status().isOk());
        mvc.perform(get("/slots.html")).andExpect(status().isOk());
        mvc.perform(get("/login.html")).andExpect(status().isOk());
        mvc.perform(get("/register.html")).andExpect(status().isOk());
        mvc.perform(get("/account.html")).andExpect(status().isOk());
        for (String page : new String[] {
                "/merch.html", "/performer.html", "/performers.html", "/performer-public.html", "/venue.html", "/admin.html"
        }) {
            mvc.perform(get(page)).andExpect(status().isOk());
        }
    }
}
