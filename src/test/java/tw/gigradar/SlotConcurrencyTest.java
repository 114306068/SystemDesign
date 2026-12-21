package tw.gigradar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.multipart;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import tw.gigradar.support.TestDemoData;

/**
 * 場地方同時核准同一個共演檔期的多筆申請（例如開兩個分頁各按一次），核准組數不能超過名額。
 * 和 StockConcurrencyTest 一樣要真的送出交易，所以不加 @Transactional，用獨立的記憶體資料庫。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:slotconcurrency;MODE=MySQL;DB_CLOSE_DELAY=-1")
class SlotConcurrencyTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TestDemoData demoData;

    @Test
    void concurrentAcceptsNeverExceedSlotCapacity() throws Exception {
        demoData.seed();
        MockHttpSession venue2 = login("venue2@demo.tw");
        MockHttpSession admin = login("admin@demo.tw");

        // 公館地下室的共演空檔：最多 2 組
        int gongguan = 0;
        for (JsonNode v : fetch(null, "/api/venues")) {
            if (v.get("name").asText().equals("公館地下室")) gongguan = v.get("id").asInt();
        }
        MockMultipartFile spec = new MockMultipartFile("file", "tech-spec.pdf", MediaType.APPLICATION_PDF_VALUE,
                "%PDF-1.4 stage".getBytes(StandardCharsets.UTF_8));
        assertThat(mvc.perform(multipart("/api/me/venues/" + gongguan + "/tech-spec").file(spec).session(venue2).with(csrf()))
                .andReturn().getResponse().getStatus()).isEqualTo(200);
        assertThat(status(admin, "/api/admin/venues/" + gongguan + "/approve", null)).isEqualTo(200);
        JsonNode slot = fetch(venue2, "/api/me/slots").get(0).get("slot");
        int capacity = slot.get("max_performers").asInt();
        assertThat(capacity).isEqualTo(2);
        int slotId = slot.get("id").asInt();

        // 6 組樂團都來申請
        int bands = 6;
        List<Integer> requestIds = new ArrayList<>();
        for (int i = 0; i < bands; i++) {
            MockHttpSession band = register("slot-band-" + i + "@example.test");
            assertThat(status(band, "/api/me/performer", Map.of("name", "共演測試團" + i, "genre", "indie"))).isEqualTo(201);
            MvcResult r = post(band, "/api/slots/" + slotId + "/requests", Map.of(
                    "event_title", "共演之夜", "expected_audience", 100, "performer_count", 4, "load_in_time", "16:00",
                    "ticket_price", 500, "tech_needs", "鼓組", "contact_name", "王小明", "contact_phone", "0912-345-678"));
            assertThat(r.getResponse().getStatus()).isEqualTo(201);
            JsonNode applied = json.readTree(r.getResponse().getContentAsString());
            requestIds.add(applied.get("id").asInt());
            // 付了押金場地方才能核准
            assertThat(status(band, "/api/deposits/" + applied.at("/deposit/id").asInt() + "/mock-pay", Map.of()))
                    .isEqualTo(200);
        }

        // 場地方同時按下 6 個「核准」
        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(bands);
        List<Future<Integer>> results = new ArrayList<>();
        for (int id : requestIds) {
            results.add(pool.submit(() -> {
                start.await();
                return status(venue2, "/api/requests/" + id + "/accept", null);
            }));
        }
        start.countDown();
        List<Integer> codes = new ArrayList<>();
        for (Future<Integer> f : results) codes.add(f.get());
        pool.shutdown();

        assertThat(codes.stream().filter(c -> c == 200).count()).as("status codes %s", codes).isEqualTo(capacity);
        assertThat(codes).filteredOn(c -> c != 200).containsOnly(409); // 其他人：已額滿或已被婉拒
        JsonNode mine = fetch(venue2, "/api/me/slots").get(0);
        assertThat(mine.at("/slot/status").asText()).isEqualTo("booked");
        JsonNode event = fetch(null, "/api/events/" + mine.get("event_id").asInt());
        assertThat(event.get("performers")).hasSize(capacity);
    }

    private MockHttpSession login(String email) throws Exception {
        MvcResult r = post(null, "/api/auth/login", Map.of("email", email, "password", TestDemoData.PASSWORD));
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return (MockHttpSession) r.getRequest().getSession(false);
    }

    private MockHttpSession register(String email) throws Exception {
        MvcResult r = post(null, "/api/auth/register", Map.of("email", email, "password", "password123",
                "display_name", "測試", "role", "performer"));
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        return (MockHttpSession) r.getRequest().getSession(false);
    }

    private JsonNode fetch(MockHttpSession who, String url) throws Exception {
        var req = get(url);
        if (who != null) req.session(who);
        MvcResult r = mvc.perform(req).andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return json.readTree(r.getResponse().getContentAsString(StandardCharsets.UTF_8));
    }

    private int status(MockHttpSession who, String url, Object body) throws Exception {
        return post(who, url, body).getResponse().getStatus();
    }

    private MvcResult post(MockHttpSession who, String url, Object body) throws Exception {
        var req = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url).with(csrf());
        if (who != null) req.session(who);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        return mvc.perform(req).andReturn();
    }
}
