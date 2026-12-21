package tw.gigradar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import javax.imageio.ImageIO;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.ResultMatcher;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tw.gigradar.crawler.CrawlerPipeline;
import tw.gigradar.crawler.RawEvent;
import tw.gigradar.model.CrawlSource;
import tw.gigradar.model.enums.UserRole;
import tw.gigradar.repository.CrawlSourceRepository;
import tw.gigradar.repository.CrawlSuppressionRepository;
import tw.gigradar.repository.NotificationRepository;
import tw.gigradar.repository.UserRepository;
import tw.gigradar.task.AdminBootstrap;
import tw.gigradar.support.TestDemoData;
import tw.gigradar.task.DemoData;

/**
 * 場館認領審核、3.0 媒合、4.0 周邊預購、5.0 抽成與推廣。
 * 每個測試用示範帳號登入，走完整個流程（測試結束自動復原）。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ModulesTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TestDemoData demoData;
    @Autowired NotificationRepository notifications;
    @Autowired CrawlerPipeline pipeline;
    @Autowired CrawlSourceRepository crawlSources;
    @Autowired CrawlSuppressionRepository suppressions;
    @Autowired UserRepository users;

    MockHttpSession audience, band, venue, venue2, admin;

    @BeforeEach
    void setUp() throws Exception {
        demoData.seed();
        audience = login("audience@demo.tw");
        band = login("band@demo.tw");
        venue = login("venue@demo.tw");
        venue2 = login("venue2@demo.tw");
        admin = login("admin@demo.tw");
    }

    // ---------- 小工具 ----------

    private MockHttpSession login(String email) throws Exception {
        var r = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON).with(csrf())
                        .content(json.writeValueAsString(Map.of("email", email, "password", DemoData.PASSWORD))))
                .andExpect(status().isOk());
        return (MockHttpSession) r.andReturn().getRequest().getSession(false);
    }

    private JsonNode call(MockHttpSession who, MockHttpServletRequestBuilder req, Object body, ResultMatcher expect)
            throws Exception {
        if (who != null) req.session(who);
        if (body != null) req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        ResultActions r = mvc.perform(req.with(csrf())).andExpect(expect);
        String s = r.andReturn().getResponse().getContentAsString();
        return s.isEmpty() ? null : json.readTree(s);
    }

    /** GET 並預期 200 */
    private JsonNode fetch(MockHttpSession who, String url) throws Exception {
        return call(who, get(url), null, status().isOk());
    }

    /** POST JSON 並檢查狀態碼 */
    /** 付申請檔期的押金（申請的回應裡有 deposit）。 */
    private void payDeposit(MockHttpSession who, JsonNode applied) throws Exception {
        send(who, "/api/deposits/" + applied.at("/deposit/id").asInt() + "/mock-pay", Map.of(), status().isOk());
    }

    private JsonNode send(MockHttpSession who, String url, Object body, ResultMatcher expect) throws Exception {
        return call(who, post(url), body, expect);
    }

    /** 申請空檔時填的表單。 */
    private static Map<String, Object> applyForm(String title) {
        Map<String, Object> form = new java.util.HashMap<>(Map.of(
                "event_title", title, "expected_audience", 150, "performer_count", 4, "load_in_time", "16:00",
                "ticket_price", 600, "tech_needs", "鼓組、4 支麥克風", "contact_name", "王小明", "contact_phone", "0912-345-678"));
        return form;
    }

    private static int idOf(JsonNode array, String field, String value) {
        for (JsonNode n : (Iterable<JsonNode>) array::elements) {
            if (n.at(field).asText().equals(value)) return n.get("id").asInt();
        }
        throw new AssertionError("找不到 " + field + "=" + value);
    }

    // ---------- 場館認領與審核 ----------

    @Test
    void venueClaimNeedsAdminApproval() throws Exception {
        int gongguan = idOf(fetch(null, "/api/venues"), "/name", "公館地下室");
        // 公館地下室已經是 venue2 申請中，別人不能再申請
        send(venue, "/api/venues/" + gongguan + "/claim", null, status().isConflict());

        // 審核前不能上架空檔
        Map<String, Object> slot = Map.of("venue_id", gongguan, "slot_date", LocalDate.now().plusDays(20).toString(),
                "start_time", "19:00", "end_time", "22:00", "rent", 10000);
        send(venue2, "/api/slots", slot, status().isForbidden());

        // 只有管理者能審核
        send(venue2, "/api/admin/venues/" + gongguan + "/approve", null, status().isForbidden());
        JsonNode pending = fetch(admin, "/api/admin/venue-claims");
        assertThat(pending.findValuesAsText("owner_email")).contains("venue2@demo.tw");

        // 還沒上傳場地技術規格表不能核准
        send(admin, "/api/admin/venues/" + gongguan + "/approve", null, status().isConflict());
        uploadTechSpec(venue2, gongguan);
        assertThat(fetch(admin, "/api/admin/venue-claims").findValuesAsText("tech_spec_original_name"))
                .contains("tech-spec.pdf");
        mvc.perform(get("/api/admin/venues/" + gongguan + "/tech-spec").session(admin))
                .andExpect(status().isOk());
        send(admin, "/api/admin/venues/" + gongguan + "/approve", null, status().isOk());

        // 通過後就能上架
        JsonNode created = send(venue2, "/api/slots", slot, status().isCreated());
        assertThat(created.get("status").asText()).isEqualTo("open");
        send(venue2, "/api/slots", slot, status().isConflict()); // 同時段不能重複上架
    }

    /** 場地方上傳場地技術規格表（測試檔存在已被 gitignore 的 uploads/）。 */
    private void uploadTechSpec(MockHttpSession who, int venueId) throws Exception {
        MockMultipartFile spec = new MockMultipartFile("file", "tech-spec.pdf", MediaType.APPLICATION_PDF_VALUE,
                "%PDF-1.4 stage 6x4m, PA, lights".getBytes(StandardCharsets.UTF_8));
        String body = mvc.perform(multipart("/api/me/venues/" + venueId + "/tech-spec").file(spec).session(who).with(csrf()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        assertThat(json.readTree(body).get("tech_spec_name").asText()).isEqualTo("tech-spec.pdf");
    }

    @Test
    void venueTechSpecUploadRules() throws Exception {
        int gongguan = idOf(fetch(null, "/api/venues"), "/name", "公館地下室");
        MockMultipartFile exe = new MockMultipartFile("file", "spec.exe", "application/octet-stream", new byte[] {1, 2});
        mvc.perform(multipart("/api/me/venues/" + gongguan + "/tech-spec").file(exe).session(venue2).with(csrf()))
                .andExpect(status().isBadRequest());
        MockMultipartFile xlsx = new MockMultipartFile("file", "器材清單.xlsx", "application/octet-stream", new byte[] {1, 2});
        // 別人的場館不能上傳；觀眾不能上傳
        mvc.perform(multipart("/api/me/venues/" + gongguan + "/tech-spec").file(xlsx).session(venue).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/api/me/venues/" + gongguan + "/tech-spec").file(xlsx).session(audience).with(csrf()))
                .andExpect(status().isForbidden());
        mvc.perform(multipart("/api/me/venues/" + gongguan + "/tech-spec").file(xlsx).session(venue2).with(csrf()))
                .andExpect(status().isOk());
        // 只有管理者能下載
        mvc.perform(get("/api/admin/venues/" + gongguan + "/tech-spec").session(venue2)).andExpect(status().isForbidden());
    }

    @Test
    void venueOwnerRegistersNewVenue() throws Exception {
        JsonNode v = send(venue, "/api/me/venues",
                Map.of("name", "新場館 Live", "district", "松山區", "capacity", 150), status().isCreated());
        assertThat(v.get("claim_status").asText()).isEqualTo("pending");
        assertThat(fetch(venue, "/api/me/venues").findValuesAsText("name")).contains("新場館 Live", "北岸 Live House");
        send(audience, "/api/me/venues", Map.of("name", "觀眾的場館", "district", "中山區"), status().isForbidden());
    }

    @Test
    void performerCreatesOrClaimsProfile() throws Exception {
        MockHttpSession newBand = registerPerformer("newband@demo.tw");
        call(newBand, get("/api/me/performer"), null, status().isNotFound());
        // 還沒建立表演者資料就不能申請檔期
        int slotId = fetch(null, "/api/slots").get(0).get("id").asInt();
        send(newBand, "/api/slots/" + slotId + "/requests", applyForm("新樂團專場"), status().isForbidden());

        // 霧島已被 band@demo.tw 認領
        int kirishima = idOf(fetch(null, "/api/performers"), "/name", "霧島樂隊");
        send(newBand, "/api/me/performer", Map.of("performer_id", kirishima), status().isConflict());

        int folk = idOf(fetch(null, "/api/performers"), "/name", "小島民謠社");
        JsonNode mine = send(newBand, "/api/me/performer", Map.of("performer_id", folk), status().isCreated());
        assertThat(mine.get("name").asText()).isEqualTo("小島民謠社");
        assertThat(mine.get("claim_status").asText()).isEqualTo("pending");
        send(newBand, "/api/me/performer", Map.of("name", "第二團"), status().isConflict()); // 一個帳號一團

        // 建立新的表演者不用審核，馬上可以用
        MockHttpSession fresh = registerPerformer("fresh@demo.tw");
        JsonNode created = send(fresh, "/api/me/performer", Map.of("name", "全新樂團"), status().isCreated());
        assertThat(created.get("claim_status").asText()).isEqualTo("approved");
    }

    @Test
    void performerClaimNeedsAdminApproval() throws Exception {
        MockHttpSession claimant = registerPerformer("claimant@demo.tw");
        int folk = idOf(fetch(null, "/api/performers"), "/name", "小島民謠社");
        send(claimant, "/api/me/performer", Map.of("performer_id", folk), status().isCreated());

        // 審核中：不能改公開資料、不能上架商品、不能申請檔期，公開頁也還不算已認領
        call(claimant, put("/api/me/performer"), Map.of("name", "冒名改名", "social_links", List.of()),
                status().isForbidden());
        send(claimant, "/api/performers/" + folk + "/products", Map.of("name", "貼紙", "price", 50, "stock", 5),
                status().isForbidden());
        int slotId = fetch(null, "/api/slots").get(0).get("id").asInt();
        send(claimant, "/api/slots/" + slotId + "/requests", applyForm("冒名專場"), status().isForbidden());
        assertThat(fetch(null, "/api/performers/" + folk + "/profile").get("claimed").asBoolean()).isFalse();

        // 別人不能同時申請同一團
        MockHttpSession other = registerPerformer("other@demo.tw");
        send(other, "/api/me/performer", Map.of("performer_id", folk), status().isConflict());

        // 只有管理者能審；沒驗證 Email、沒上傳證明都不能核准
        send(claimant, "/api/admin/performers/" + folk + "/approve", null, status().isForbidden());
        assertThat(fetch(admin, "/api/admin/performer-claims").findValuesAsText("claimant_email"))
                .contains("claimant@demo.tw");
        send(admin, "/api/admin/performers/" + folk + "/approve", null, status().isConflict());
        users.findByEmail("claimant@demo.tw").orElseThrow().setEmailVerified(true);
        send(admin, "/api/admin/performers/" + folk + "/approve", null, status().isConflict());

        // 先駁回一次，補件後回到審核中
        send(admin, "/api/admin/performers/" + folk + "/reject", null, status().isOk());
        assertThat(fetch(claimant, "/api/me/performer").get("claim_status").asText()).isEqualTo("rejected");
        JsonNode resubmitted = uploadClaimProof(claimant, "官方 IG 後台截圖");
        assertThat(resubmitted.get("claim_status").asText()).isEqualTo("pending");
        assertThat(resubmitted.get("claim_proof_original_name").asText()).isEqualTo("ig-admin.png");
        mvc.perform(get("/api/admin/performers/" + folk + "/claim-proof").session(admin)).andExpect(status().isOk());

        send(admin, "/api/admin/performers/" + folk + "/approve", null, status().isOk());
        assertThat(fetch(claimant, "/api/me/performer").get("claim_status").asText()).isEqualTo("approved");
        assertThat(fetch(null, "/api/performers/" + folk + "/profile").get("claimed").asBoolean()).isTrue();
        call(claimant, put("/api/me/performer"), Map.of("name", "小島民謠社", "bio", "本人", "social_links", List.of()),
                status().isOk());
        // 通過後不能再取消
        call(claimant, delete("/api/me/performer/claim"), null, status().isConflict());
    }

    @Test
    void performerCanCancelPendingClaim() throws Exception {
        MockHttpSession claimant = registerPerformer("cancel@demo.tw");
        int folk = idOf(fetch(null, "/api/performers"), "/name", "小島民謠社");
        send(claimant, "/api/me/performer", Map.of("performer_id", folk), status().isCreated());
        call(claimant, delete("/api/me/performer/claim"), null, status().isNoContent());
        call(claimant, get("/api/me/performer"), null, status().isNotFound());
        // 放掉之後別人可以申請
        MockHttpSession other = registerPerformer("other2@demo.tw");
        send(other, "/api/me/performer", Map.of("performer_id", folk), status().isCreated());
    }

    private JsonNode uploadClaimProof(MockHttpSession who, String note) throws Exception {
        MockMultipartFile proof = new MockMultipartFile("file", "ig-admin.png", MediaType.IMAGE_PNG_VALUE,
                new byte[] {(byte) 0x89, 'P', 'N', 'G'});
        String body = mvc.perform(multipart("/api/me/performer/claim-proof").file(proof).param("note", note)
                        .session(who).with(csrf()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(StandardCharsets.UTF_8);
        return json.readTree(body);
    }

    @Test
    void performerUpdatesOwnPublicProfile() throws Exception {
        JsonNode updated = call(band, put("/api/me/performer"),
                Map.of("name", "霧島樂隊", "genre", "indie", "bio", "來自台北的樂團",
                        "social_links", List.of("https://instagram.com/kirishima", "https://example.com")),
                status().isOk());
        assertThat(updated.get("bio").asText()).isEqualTo("來自台北的樂團");
        assertThat(updated.get("social_links").get(0).asText()).isEqualTo("https://instagram.com/kirishima");
        assertThat(updated.get("social_links").get(1).asText()).isEqualTo("https://example.com");
        assertThat(fetch(null, "/api/performers").findValuesAsText("bio")).contains("來自台北的樂團");
        call(audience, put("/api/me/performer"),
                Map.of("name", "不屬於我的團", "social_links", List.of()), status().isForbidden());
    }

    private MockHttpSession registerPerformer(String email) throws Exception {
        var r = mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).with(csrf())
                        .content(json.writeValueAsString(Map.of("email", email, "password", "password123",
                                "display_name", "新樂團", "role", "performer"))))
                .andExpect(status().isCreated());
        return (MockHttpSession) r.andReturn().getRequest().getSession(false);
    }

    // ---------- 3.0 媒合 ----------

    @Test
    void acceptRequestCreatesEventNotifiesFollowersAndBillsRent() throws Exception {
        JsonNode mySlots = fetch(venue, "/api/me/slots");
        JsonNode slot = mySlots.get(0);
        JsonNode request = slot.get("requests").get(0);
        assertThat(request.get("status").asText()).isEqualTo("pending");
        int requestId = request.get("id").asInt();

        // 申請留言只有場地方看得到
        call(null, get("/api/slots/" + slot.at("/slot/id").asInt() + "/requests"), null,
                status().isUnauthorized());
        call(band, get("/api/slots/" + slot.at("/slot/id").asInt() + "/requests"), null,
                status().isForbidden());

        long before = notifications.count();
        send(band, "/api/requests/" + requestId + "/accept", null, status().isForbidden()); // 表演者不能自己確認
        JsonNode accepted = send(venue, "/api/requests/" + requestId + "/accept", null, status().isOk());
        assertThat(accepted.get("status").asText()).isEqualTo("accepted");
        assertThat(accepted.get("final_rent").asInt()).isEqualTo(18000); // 即期優惠價
        send(venue, "/api/requests/" + requestId + "/accept", null, status().isConflict());

        // 3.5 建立演出：查得到，檔期變成 booked
        JsonNode after = fetch(venue, "/api/me/slots").get(0);
        assertThat(after.at("/slot/status").asText()).isEqualTo("booked");
        JsonNode event = fetch(null, "/api/events/" + after.get("event_id").asInt());
        assertThat(event.get("source_type").asText()).isEqualTo("match");
        assertThat(event.findValuesAsText("name")).contains("霧島樂隊");

        // 2.3 示範觀眾追蹤霧島 → 收到這場演出的通知；沒追蹤的觀眾收不到
        assertThat(notifications.count()).isGreaterThan(before);
        int eventId = event.get("id").asInt();
        assertThat(fetch(audience, "/api/me/notifications").findValuesAsText("event_id"))
                .containsOnlyOnce(String.valueOf(eventId));
        var stranger = (MockHttpSession) mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON).with(csrf())
                        .content(json.writeValueAsString(Map.of("email", "stranger@demo.tw", "password", "password123",
                                "display_name", "路人", "role", "audience"))))
                .andExpect(status().isCreated()).andReturn().getRequest().getSession(false);
        assertThat(fetch(stranger, "/api/me/notifications").findValuesAsText("event_id"))
                .doesNotContain(String.valueOf(eventId));

        // 5.1 表演者收到場租帳單，平台抽 10%
        JsonNode myRequest = fetch(band, "/api/me/requests").get(0);
        assertThat(myRequest.at("/payment/gross_amount").asInt()).isEqualTo(18000);
        assertThat(myRequest.at("/payment/commission_amount").asInt()).isEqualTo(1800);
        assertThat(myRequest.at("/payment/payment_status").asText()).isEqualTo("pending");
    }

    @Test
    void coPerformanceSlotSplitsRentAndJoinsOneEvent() throws Exception {
        // 公館地下室的共演空檔先核准給 venue2
        int gongguan = idOf(fetch(null, "/api/venues"), "/name", "公館地下室");
        uploadTechSpec(venue2, gongguan);
        send(admin, "/api/admin/venues/" + gongguan + "/approve", null, status().isOk());
        JsonNode slot = fetch(venue2, "/api/me/slots").get(0).get("slot");
        assertThat(slot.get("max_performers").asInt()).isEqualTo(2);
        int slotId = slot.get("id").asInt();

        MockHttpSession folk = registerPerformer("folk@demo.tw");
        send(folk, "/api/me/performer", Map.of("name", "新民謠團", "genre", "folk"), status().isCreated());

        Map<String, Object> bandForm = applyForm("霧島共演夜");
        bandForm.put("message", "想共演");
        JsonNode applied1 = send(band, "/api/slots/" + slotId + "/requests", bandForm, status().isCreated());
        int r1 = applied1.get("id").asInt();
        send(band, "/api/slots/" + slotId + "/requests", applyForm("霧島共演夜"), status().isConflict()); // 不能重複申請
        JsonNode applied2 = send(folk, "/api/slots/" + slotId + "/requests", applyForm("民謠之夜"), status().isCreated());
        int r2 = applied2.get("id").asInt();
        // 共演各付各的押金：即期 8000 ÷ 2 組 = 4000，押金 20% = 800
        assertThat(applied1.at("/deposit/amount").asInt()).isEqualTo(800);
        assertThat(applied2.at("/deposit/amount").asInt()).isEqualTo(800);
        payDeposit(band, applied1);
        payDeposit(folk, applied2);

        JsonNode a1 = send(venue2, "/api/requests/" + r1 + "/accept", null, status().isOk());
        assertThat(a1.get("final_rent").asInt()).isEqualTo(4000); // 即期 8000 ÷ 2 組
        assertThat(fetch(null, "/api/slots/" + slotId).get("status").asText()).isEqualTo("open"); // 還差一組
        send(venue2, "/api/requests/" + r2 + "/accept", null, status().isOk());

        JsonNode mine = fetch(venue2, "/api/me/slots").get(0);
        assertThat(mine.at("/slot/status").asText()).isEqualTo("booked");
        JsonNode event = fetch(null, "/api/events/" + mine.get("event_id").asInt());
        assertThat(event.get("performers")).hasSize(2);
        assertThat(event.get("title").asText()).endsWith("共演");
    }

    @Test
    void performerCancelsAndVenueRejectsOrCloses() throws Exception {
        int requestId = fetch(band, "/api/me/requests").get(0).get("id").asInt();
        send(band, "/api/requests/" + requestId + "/cancel", null, status().isOk());
        send(venue, "/api/requests/" + requestId + "/accept", null, status().isConflict());

        int othersSlot = idOf(fetch(null, "/api/slots"), "/venue/name", "信義聲響廳");
        send(venue, "/api/slots/" + othersSlot + "/close", null, status().isForbidden()); // 不是 venue 的檔期
        int ownSlot = fetch(venue, "/api/me/slots").get(0).at("/slot/id").asInt();
        send(venue, "/api/slots/" + ownSlot + "/close", null, status().isOk());
        send(band, "/api/slots/" + ownSlot + "/requests", applyForm("下架測試"), status().isConflict()); // 下架後不能申請
    }

    @Test
    void slotValidation() throws Exception {
        int northShore = idOf(fetch(null, "/api/venues"), "/name", "北岸 Live House");
        String day = LocalDate.now().plusDays(30).toString();
        send(venue, "/api/slots", Map.of("venue_id", northShore, "slot_date", day, "start_time", "22:00",
                "end_time", "19:00", "rent", 10000), status().isBadRequest());
        send(venue, "/api/slots", Map.of("venue_id", northShore, "slot_date", day, "start_time", "19:00",
                "end_time", "22:00", "rent", 10000, "last_minute_rent", 20000), status().isBadRequest());
        send(venue, "/api/slots", Map.of("venue_id", northShore, "slot_date", LocalDate.now().minusDays(1).toString(),
                "start_time", "19:00", "end_time", "22:00", "rent", 10000), status().isBadRequest());
        // 當天的檔期也不能上架（以台灣時間判斷）
        send(venue, "/api/slots", Map.of("venue_id", northShore,
                "slot_date", LocalDate.now(java.time.ZoneId.of("Asia/Taipei")).toString(),
                "start_time", "23:00", "end_time", "23:30", "rent", 10000), status().isBadRequest());
        int other = idOf(fetch(null, "/api/venues"), "/name", "西門回聲");
        send(venue, "/api/slots", Map.of("venue_id", other, "slot_date", day, "start_time", "19:00",
                "end_time", "22:00", "rent", 10000), status().isForbidden());
    }

    // ---------- 4.0 周邊預購 ----------

    @Test
    void preorderPayAndPickup() throws Exception {
        int kirishima = idOf(fetch(null, "/api/performers"), "/name", "霧島樂隊");
        JsonNode products = fetch(null, "/api/performers/" + kirishima + "/products");
        int shirt = idOf(products, "/name", "霧島 巡演 T-shirt");
        int stockBefore = products.get(0).get("stock").asInt();
        int eventId = fetch(null, "/api/performers/" + kirishima + "/events").get(0).get("id").asInt();

        JsonNode order = send(audience, "/api/orders",
                Map.of("event_id", eventId, "items", List.of(Map.of("product_id", shirt, "quantity", 2))),
                status().isCreated());
        assertThat(order.get("status").asText()).isEqualTo("pending_payment");
        assertThat(order.get("total_amount").asInt()).isEqualTo(1300);
        assertThat(order.get("pickup_code").isNull()).isTrue(); // 付款前看不到取貨碼
        assertThat(fetch(null, "/api/performers/" + kirishima + "/products").get(0).get("stock").asInt())
                .isEqualTo(stockBefore - 2);

        // 5.3 模擬付款：失敗一次再成功
        int txnId = order.at("/payment/id").asInt();
        send(band, "/api/payments/" + txnId + "/mock-pay", Map.of(), status().isNotFound()); // 不是他的帳單
        JsonNode failed = send(audience, "/api/payments/" + txnId + "/mock-pay", Map.of("success", false), status().isOk());
        assertThat(failed.get("payment_status").asText()).isEqualTo("failed");
        JsonNode paid = send(audience, "/api/payments/" + txnId + "/mock-pay", Map.of(), status().isOk());
        assertThat(paid.get("payment_status").asText()).isEqualTo("paid");
        assertThat(paid.get("commission_amount").asInt()).isEqualTo(130);

        JsonNode myOrder = fetch(audience, "/api/me/orders").get(0);
        assertThat(myOrder.get("status").asText()).isEqualTo("paid");
        String code = myOrder.get("pickup_code").asText();
        assertThat(code).hasSize(8);

        // 4.3 表演者看取貨清單、核銷
        JsonNode list = fetch(band, "/api/events/" + eventId + "/pickup-list");
        assertThat(list.findValuesAsText("pickup_code")).contains(code, "DEMO2345");
        call(audience, get("/api/events/" + eventId + "/pickup-list"), null, status().isForbidden());
        send(band, "/api/orders/pickup", Map.of("pickup_code", code.toLowerCase()), status().isOk());
        assertThat(fetch(audience, "/api/me/notifications").findValuesAsText("message"))
                .contains("周邊訂單 #" + myOrder.get("id").asInt() + " 已完成現場取貨。");
        send(band, "/api/orders/pickup", Map.of("pickup_code", code), status().isConflict());
        send(band, "/api/orders/pickup", Map.of("pickup_code", "NOPE0000"), status().isNotFound());
    }

    @Test
    void orderRules() throws Exception {
        int kirishima = idOf(fetch(null, "/api/performers"), "/name", "霧島樂隊");
        int blueTrio = idOf(fetch(null, "/api/performers"), "/name", "藍調三重奏");
        int shirt = fetch(null, "/api/performers/" + kirishima + "/products").get(0).get("id").asInt();
        int bag = fetch(null, "/api/performers/" + blueTrio + "/products").get(0).get("id").asInt();
        int kirishimaEvent = fetch(null, "/api/performers/" + kirishima + "/events").get(0).get("id").asInt();
        int blueEvent = fetch(null, "/api/performers/" + blueTrio + "/events").get(0).get("id").asInt();

        send(audience, "/api/orders", Map.of("event_id", kirishimaEvent,
                "items", List.of(Map.of("product_id", shirt, "quantity", 1), Map.of("product_id", bag, "quantity", 1))),
                status().isBadRequest()); // 不同表演者
        send(audience, "/api/orders", Map.of("event_id", blueEvent,
                "items", List.of(Map.of("product_id", shirt, "quantity", 1))), status().isBadRequest()); // 不是他的演出
        send(audience, "/api/orders", Map.of("event_id", kirishimaEvent,
                "items", List.of(Map.of("product_id", shirt, "quantity", 20), Map.of("product_id", shirt, "quantity", 20))),
                status().isConflict()); // 合併後 40 件 > 庫存 39
        send(audience, "/api/orders", Map.of("event_id", kirishimaEvent, "items", List.of()), status().isBadRequest());

        // 取消未付款訂單會補回庫存
        JsonNode order = send(audience, "/api/orders", Map.of("event_id", kirishimaEvent,
                "items", List.of(Map.of("product_id", shirt, "quantity", 3))), status().isCreated());
        int stock = fetch(null, "/api/performers/" + kirishima + "/products").get(0).get("stock").asInt();
        send(audience, "/api/orders/" + order.get("id").asInt() + "/cancel", null, status().isOk());
        assertThat(fetch(null, "/api/performers/" + kirishima + "/products").get(0).get("stock").asInt()).isEqualTo(stock + 3);
        send(audience, "/api/payments/" + order.at("/payment/id").asInt() + "/mock-pay", Map.of(), status().isConflict());
    }

    @Test
    void performerManagesProducts() throws Exception {
        int kirishima = idOf(fetch(null, "/api/performers"), "/name", "霧島樂隊");
        int blueTrio = idOf(fetch(null, "/api/performers"), "/name", "藍調三重奏");
        Map<String, Object> poster = Map.of("name", "簽名海報", "price", 300, "stock", 10);
        send(band, "/api/performers/" + blueTrio + "/products", poster, status().isForbidden());
        JsonNode created = send(band, "/api/performers/" + kirishima + "/products", poster, status().isCreated());
        send(band, "/api/performers/" + kirishima + "/products", Map.of("name", "", "price", 0, "stock", -1),
                status().isBadRequest());

        // 下架後公開列表看不到，自己的列表看得到
        call(band, put("/api/products/" + created.get("id").asInt()),
                Map.of("name", "簽名海報", "price", 300, "stock", 10, "active", false), status().isOk());
        assertThat(fetch(null, "/api/performers/" + kirishima + "/products").findValuesAsText("name")).doesNotContain("簽名海報");
        assertThat(fetch(band, "/api/me/products").findValuesAsText("name")).contains("簽名海報");

        // 重新上架後公開列表又看得到
        call(band, put("/api/products/" + created.get("id").asInt()),
                Map.of("name", "簽名海報", "price", 300, "stock", 10, "active", true), status().isOk());
        assertThat(fetch(null, "/api/performers/" + kirishima + "/products").findValuesAsText("name")).contains("簽名海報");

        // 圖片網址只接受 http(s)，避免在頁面上被當成程式執行
        send(band, "/api/performers/" + kirishima + "/products",
                Map.of("name", "貼紙", "price", 50, "stock", 5, "image_url", "javascript:alert(1)"), status().isBadRequest());
        JsonNode withImage = send(band, "/api/performers/" + kirishima + "/products",
                Map.of("name", "貼紙", "price", 50, "stock", 5, "image_url", "https://example.com/sticker.png"),
                status().isCreated());
        assertThat(withImage.get("image_url").asText()).isEqualTo("https://example.com/sticker.png");
    }

    @Test
    void publishedEventBecomesPickupOptionForOwnPerformer() throws Exception {
        int kirishima = idOf(fetch(null, "/api/performers"), "/name", "霧島樂隊");
        int venueId = fetch(null, "/api/venues").get(0).get("id").asInt();
        String date = LocalDate.now().plusDays(45).toString();
        JsonNode created = send(band, "/api/events",
                Map.of("title", "霧島樂隊 預購取貨測試場", "venue_id", venueId, "event_date", date, "start_time", "19:45"),
                status().isCreated());
        // 押金付款前演出不公開，也不能選為取貨場次
        assertThat(fetch(null, "/api/performers/" + kirishima + "/events").findValuesAsText("id"))
                .doesNotContain(created.get("id").asText());
        payEventDeposit(band, created.get("id").asInt());

        // 發布者的表演者資料會掛在演出上，觀眾預購周邊時就能選這場取貨
        assertThat(fetch(null, "/api/performers/" + kirishima + "/events").findValuesAsText("id"))
                .contains(created.get("id").asText());

    }

    @Test
    void publishEventAtCustomVenue() throws Exception {
        String date = LocalDate.now().plusDays(40).toString();
        // 選「其他」但沒填名稱或地區 → 擋下
        send(band, "/api/events", Map.of("title", "自訂場館測試", "event_date", date, "start_time", "20:00"),
                status().isBadRequest());
        send(band, "/api/events", Map.of("title", "自訂場館測試", "custom_venue_name", "小地方展演空間",
                "event_date", date, "start_time", "20:00"), status().isBadRequest());

        // 清單沒有的場館 → 新增一個場館，之後場館清單也看得到
        JsonNode created = send(band, "/api/events", Map.of("title", "自訂場館測試",
                "custom_venue_name", "小地方展演空間", "custom_venue_district", "中正區",
                "custom_venue_address", "台北市中正區八德路一段1號",
                "event_date", date, "start_time", "20:00"), status().isCreated());
        assertThat(created.at("/venue/name").asText()).isEqualTo("小地方展演空間");
        int newVenueId = created.at("/venue/id").asInt();
        assertThat(fetch(null, "/api/venues").findValuesAsText("name")).contains("小地方展演空間");

        // 再輸入同名場館 → 沿用同一個，不會重複新增
        JsonNode again = send(band, "/api/events", Map.of("title", "自訂場館第二場",
                "custom_venue_name", "小地方展演空間", "event_date", date, "start_time", "21:30"), status().isCreated());
        assertThat(again.at("/venue/id").asInt()).isEqualTo(newVenueId);

        // 觀眾不能發布
        send(audience, "/api/events", Map.of("title", "x", "custom_venue_name", "觀眾亂加的場館",
                "custom_venue_district", "大安區", "event_date", date, "start_time", "20:00"), status().isForbidden());
        assertThat(fetch(null, "/api/venues").findValuesAsText("name")).doesNotContain("觀眾亂加的場館");
    }

    @Test
    void performerSalesStayScoped() throws Exception {
        JsonNode sales = fetch(band, "/api/me/merch/sales");
        assertThat(sales.get("items_sold").asInt()).isEqualTo(2);
        assertThat(sales.get("gross_sales").asInt()).isEqualTo(1050);
        assertThat(sales.findValuesAsText("name")).doesNotContain("藍調三重奏 帆布袋");
        call(audience, get("/api/me/merch/sales"), null, status().isForbidden());
    }

    @Test
    void performerCanUploadAndServeProductImage() throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        ImageIO.write(new BufferedImage(1, 1, BufferedImage.TYPE_INT_RGB), "png", bytes);
        MockMultipartFile image = new MockMultipartFile(
                "file", "product.png", MediaType.IMAGE_PNG_VALUE, bytes.toByteArray());

        call(audience, multipart("/api/me/products/images").file(image), null, status().isForbidden());
        String upload = mvc.perform(multipart("/api/me/products/images").file(image).session(band).with(csrf()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String url = json.readTree(upload).get("url").asText();
        Path stored = Path.of("uploads", "product-images", url.substring(url.lastIndexOf('/') + 1));
        try {
            assertThat(url).matches("/api/products/images/[0-9a-f-]+\\.png");
            mvc.perform(get(url))
                    .andExpect(status().isOk())
                    .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.content()
                            .contentType(MediaType.IMAGE_PNG));
        } finally {
            Files.deleteIfExists(stored);
        }
    }

    @Test
    void productOptionsImagesAndShippingOrder() throws Exception {
        int kirishima = idOf(fetch(null, "/api/performers"), "/name", "霧島樂隊");
        JsonNode created = send(band, "/api/performers/" + kirishima + "/products", Map.of(
                "name", "多規格巡演上衣",
                "description", "尺寸與顏色可選",
                "price", 300,
                "stock", 6,
                "image_urls", List.of("https://example.com/shirt-front.jpg", "https://example.com/shirt-back.jpg"),
                "options", List.of(
                        Map.of("name", "S / 黑色", "price", 300, "stock", 2),
                        Map.of("name", "M / 白色", "price", 350, "stock", 4))),
                status().isCreated());
        assertThat(created.get("price").asInt()).isEqualTo(300);
        assertThat(created.get("stock").asInt()).isEqualTo(6);
        assertThat(created.get("image_urls").get(0).asText()).isEqualTo("https://example.com/shirt-front.jpg");
        assertThat(created.get("image_urls").get(1).asText()).isEqualTo("https://example.com/shirt-back.jpg");
        JsonNode firstOption = created.get("options").get(0);

        JsonNode order = send(audience, "/api/orders", Map.of(
                "fulfillment", "shipping",
                "delivery_method", "convenience_store",
                "recipient_name", "小明",
                "recipient_phone", "0912345678",
                "store_provider", "family_mart",
                "store_name", "台北示範店",
                "items", List.of(Map.of("product_id", created.get("id").asInt(),
                        "option_id", firstOption.get("id").asInt(), "quantity", 1))),
                status().isCreated());
        assertThat(order.get("event").isNull()).isTrue();
        assertThat(order.get("fulfillment").asText()).isEqualTo("shipping");
        assertThat(order.get("shipping_fee").asInt()).isEqualTo(60);
        assertThat(order.get("total_amount").asInt()).isEqualTo(360);
        assertThat(order.at("/items/0/option_name").asText()).isEqualTo("S / 黑色");
        assertThat(order.get("store_provider").asText()).isEqualTo("family_mart");
        assertThat(order.get("store_name").asText()).isEqualTo("台北示範店");
        assertThat(order.get("store_address").isNull()).isTrue();
        assertThat(fetch(audience, "/api/me/orders").findValuesAsText("store_provider")).contains("family_mart");
        String orderCreatedMessage = "周邊訂單 #" + order.get("id").asInt() + " 已成功建立，請在 20 分鐘內完成模擬付款，逾時會自動取消。";
        assertThat(fetch(audience, "/api/me/notifications").findValuesAsText("message"))
                .contains(orderCreatedMessage);
        assertThat(fetch(band, "/api/me/notifications").findValuesAsText("message"))
                .contains("收到新的周邊訂單 #" + order.get("id").asInt() + "，請至周邊管理查看。");

        JsonNode homeDelivery = send(audience, "/api/orders", Map.of(
                "fulfillment", "shipping",
                "delivery_method", "home_delivery",
                "recipient_name", "小華",
                "recipient_phone", "0912345678",
                "shipping_address", "台北市大安區測試路 2 號",
                "items", List.of(Map.of("product_id", created.get("id").asInt(),
                        "option_id", created.get("options").get(1).get("id").asInt(), "quantity", 1))),
                status().isCreated());
        assertThat(homeDelivery.get("shipping_fee").asInt()).isEqualTo(80);
        assertThat(homeDelivery.get("total_amount").asInt()).isEqualTo(430);
        assertThat(homeDelivery.get("shipping_address").asText()).isEqualTo("台北市大安區測試路 2 號");

        call(band, put("/api/me/merch/orders/" + order.get("id").asInt() + "/shipping-status"),
                Map.of("status", "delivered"), status().isConflict());
        int txnId = order.at("/payment/id").asInt();
        send(audience, "/api/payments/" + txnId + "/mock-pay", Map.of("success", true), status().isOk());
        assertThat(fetch(audience, "/api/me/notifications").findValuesAsText("message"))
                .contains("周邊訂單 #" + order.get("id").asInt() + " 已完成付款。");
        assertThat(fetch(band, "/api/me/notifications").findValuesAsText("message"))
                .contains("周邊訂單 #" + order.get("id").asInt() + " 已付款，可以開始備貨。");
        JsonNode shipping = call(band, put("/api/me/merch/orders/" + order.get("id").asInt() + "/shipping-status"),
                Map.of("status", "shipped"), status().isOk());
        assertThat(shipping.get("shipping_status").asText()).isEqualTo("shipped");
        assertThat(fetch(audience, "/api/me/notifications").findValuesAsText("message"))
                .contains("周邊訂單 #" + order.get("id").asInt() + " 已寄出。");
        assertThat(fetch(band, "/api/me/merch/sales").at("/recent_orders").findValuesAsText("recipient_name"))
                .contains("小明", "小華");
        call(band, put("/api/me/merch/orders/" + order.get("id").asInt() + "/shipping-status"),
                Map.of("status", "delivered"), status().isOk());
        assertThat(fetch(audience, "/api/me/notifications").findValuesAsText("message"))
                .contains("周邊訂單 #" + order.get("id").asInt() + " 已送達，請確認收件。");
        call(audience, put("/api/me/merch/orders/" + order.get("id").asInt() + "/shipping-status"),
                Map.of("status", "delivered"), status().isForbidden());

    }

    // ---------- 5.0 抽成、曝光、報表 ----------

    @Test
    void promotionPutsEventsOnTopAfterPayment() throws Exception {
        String today = LocalDate.now().toString();
        int folkEvent = idOf(fetch(null, "/api/events"), "/title", "小島民謠社 現場演出");
        send(band, "/api/promotions", Map.of("event_id", folkEvent, "start_date", today, "end_date", today),
                status().isForbidden()); // 不是自己的演出
        send(band, "/api/promotions", Map.of("start_date", today, "end_date", LocalDate.now().plusDays(40).toString()),
                status().isBadRequest()); // 超過 30 天

        JsonNode promo = send(band, "/api/promotions",
                Map.of("start_date", today, "end_date", LocalDate.now().plusDays(6).toString()), status().isCreated());
        assertThat(promo.at("/payment/gross_amount").asInt()).isEqualTo(500);
        JsonNode first = fetch(null, "/api/events").get(0);
        assertThat(first.get("promoted").asBoolean()).isFalse(); // 還沒付款不生效

        send(band, "/api/payments/" + promo.at("/payment/id").asInt() + "/mock-pay", Map.of(), status().isOk());
        JsonNode events = fetch(null, "/api/events");
        assertThat(events.get(0).get("promoted").asBoolean()).isTrue();
        assertThat(events.get(0).findValuesAsText("name")).contains("霧島樂隊");
        assertThat(fetch(band, "/api/me/payments").findValuesAsText("payment_status")).contains("paid");
    }

    @Test
    void adminRulesAndMonthlyReport() throws Exception {
        send(admin, "/api/admin/commission-rules", Map.of("rule_type", "merch", "rate", 0.15,
                "effective_from", LocalDate.now().minusDays(1).toString()), status().isBadRequest());
        send(admin, "/api/admin/commission-rules", Map.of("rule_type", "merch", "rate", 0.9,
                "effective_from", LocalDate.now().toString()), status().isBadRequest());
        send(admin, "/api/admin/commission-rules", Map.of("rule_type", "merch", "rate", 0.15,
                "effective_from", LocalDate.now().toString()), status().isCreated());
        send(audience, "/api/admin/commission-rules", Map.of("rule_type", "merch", "rate", 0.15,
                "effective_from", LocalDate.now().toString()), status().isForbidden());

        JsonNode rules = fetch(admin, "/api/admin/commission-rules/current");
        for (JsonNode r : (Iterable<JsonNode>) rules::elements) {
            if (r.get("rule_type").asText().equals("merch")) assertThat(r.get("rate").decimalValue()).isEqualByComparingTo("0.15");
        }

        // 示範資料有一筆已付款的周邊訂單：1050 元，平台收入 105
        JsonNode report = fetch(admin, "/api/admin/reports/monthly");
        assertThat(report.get("rows")).hasSize(3);
        assertThat(report.get("total_gross").asInt()).isEqualTo(1050);
        assertThat(report.get("total_commission").asInt()).isEqualTo(105);
        call(admin, get("/api/admin/reports/monthly?month=12-2026"), null, status().isBadRequest());
        call(venue, get("/api/admin/reports/monthly"), null, status().isForbidden());
    }

    // ---------- 管理者後台：修正爬蟲資料 ----------

    /** 用爬蟲流程建立一場 2027-01-15 在北岸的演出，回傳 id。 */
    private int crawlOneEvent(CrawlSource source, String title, String time, List<String> performers) throws Exception {
        pipeline.upsertEvents(source, List.of(CrawlerPipeline.normalize(new RawEvent(title, "北岸 LIVE HOUSE",
                "2027/01/15", time, performers, "rock", null, null))));
        JsonNode found = call(admin, get("/api/admin/events").param("date_from", "2027-01-15")
                .param("q", title.substring(0, 6)), null, status().isOk());
        assertThat(found.at("/items/0/event/id").asInt()).as(found.toString()).isPositive();
        return found.at("/items/0/event/id").asInt();
    }

    private JsonNode publicEventsOn(String date) throws Exception {
        return fetch(null, "/api/events?date_from=" + date + "&date_to=" + date);
    }

    @Test
    void adminFixesCrawledEventAndCrawlerKeepsTheFix() throws Exception {
        CrawlSource source = crawlSources.save(new CrawlSource("後台測試爬蟲", "test", 0));
        String badTitle = "2027 謝和弦《夠愛》巡迴 主辦單位：某公司";
        int id = crawlOneEvent(source, badTitle, "20:00", List.of(badTitle));
        int northShore = idOf(fetch(null, "/api/venues"), "/name", "北岸 Live House");

        // 只有管理者能用
        call(audience, get("/api/admin/events"), null, status().isForbidden());
        call(venue, put("/api/admin/events/" + id), Map.of(), status().isForbidden());

        Map<String, Object> fix = new java.util.HashMap<>(Map.of(
                "title", "謝和弦《夠愛》20週年巡迴演唱會", "venue_id", northShore, "event_date", "2027-01-15",
                "start_time", "19:30", "genre", "pop", "category", "music",
                "performers", List.of("謝和弦"), "ticket_url", "https://ticket.example/1"));
        fix.put("ticket_url", "ftp://bad");
        call(admin, put("/api/admin/events/" + id), fix, status().isBadRequest());
        fix.put("ticket_url", "https://ticket.example/1");
        JsonNode saved = call(admin, put("/api/admin/events/" + id), fix, status().isOk());
        assertThat(saved.get("admin_edited").asBoolean()).isTrue();
        assertThat(saved.at("/event/start_time").asText()).startsWith("19:30");
        assertThat(saved.at("/event/performers").findValuesAsText("name")).containsExactly("謝和弦");

        // 爬蟲再抓到原本的錯誤資料（20:00）：不會新增一場，也不會改回來
        pipeline.upsertEvents(source, List.of(CrawlerPipeline.normalize(new RawEvent(badTitle, "北岸 LIVE HOUSE",
                "2027/01/15", "20:00", List.of(badTitle), "rock", null, null))));
        JsonNode day = publicEventsOn("2027-01-15");
        assertThat(day.findValuesAsText("title")).containsExactly("謝和弦《夠愛》20週年巡迴演唱會");
        assertThat(suppressions.isSuppressed(northShore, LocalDate.of(2027, 1, 15), java.time.LocalTime.of(20, 0))).isTrue();

        // 同場館同時段（19:30，剛修正的那場）已有其他演出 → 409
        int other = crawlOneEvent(source, "另一場測試演出 Live", "21:00", List.of("測試樂團"));
        Map<String, Object> clash = new java.util.HashMap<>(fix);
        clash.put("title", "另一場測試演出 Live");
        call(admin, put("/api/admin/events/" + other), clash, status().isConflict());
    }

    @Test
    void adminHidesCrawledEventAndCrawlerDoesNotBringItBack() throws Exception {
        CrawlSource source = crawlSources.save(new CrawlSource("後台測試爬蟲二", "test", 0));
        String junk = "Tuesday Jazz Jam 每週例行";
        int id = crawlOneEvent(source, junk, "20:00", List.of());
        assertThat(publicEventsOn("2027-01-15").findValuesAsText("title")).contains(junk);

        JsonNode hidden = send(admin, "/api/admin/events/" + id + "/hide", null, status().isOk());
        assertThat(hidden.get("hidden").asBoolean()).isTrue();
        assertThat(publicEventsOn("2027-01-15").findValuesAsText("title")).doesNotContain(junk);
        call(null, get("/api/events/" + id), null, status().isNotFound());
        // 後台仍看得到；可選擇不顯示已隱藏
        assertThat(fetch(admin, "/api/admin/events?date_from=2027-01-15").findValuesAsText("title")).contains(junk);
        assertThat(fetch(admin, "/api/admin/events?date_from=2027-01-15&show_hidden=false").findValuesAsText("title"))
                .doesNotContain(junk);

        // 爬蟲重抓不會加回來
        pipeline.upsertEvents(source, List.of(CrawlerPipeline.normalize(new RawEvent(junk, "北岸 LIVE HOUSE",
                "2027/01/15", "20:00", List.of(), "jazz", null, null))));
        assertThat(publicEventsOn("2027-01-15").findValuesAsText("title")).doesNotContain(junk);

        send(admin, "/api/admin/events/" + id + "/unhide", null, status().isOk());
        assertThat(publicEventsOn("2027-01-15").findValuesAsText("title")).contains(junk);
    }

    @Test
    void adminEmailsSettingGrantsAdminRoleToExistingAccount() throws Exception {
        new AdminBootstrap(users, " Audience@Demo.tw , nobody@example.test ")
                .run(new org.springframework.boot.DefaultApplicationArguments(new String[0]));
        assertThat(users.findByEmail("audience@demo.tw").orElseThrow().hasRole(UserRole.admin)).isTrue();
        // 自己不能加開管理者身分
        send(band, "/api/me/roles", Map.of("role", "admin"), status().isBadRequest());
    }

    @Test
    void venueCreatedByVenueAccountNeedsApprovalBeforePublishingSlots() throws Exception {
        MockHttpSession newVenue = (MockHttpSession) mvc.perform(post("/api/auth/register").with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                                "email", "new-venue@example.test", "password", "testpass123",
                                "display_name", "新場地方", "role", "venue"))))
                .andExpect(status().isCreated()).andReturn().getRequest().getSession(false);
        JsonNode created = send(newVenue, "/api/venues", Map.of(
                "name", "測試新場館", "district", "大安區", "address", "台北市大安區測試路 1 號", "capacity", 120),
                status().isCreated());
        int venueId = created.get("id").asInt();
        assertThat(created.get("claim_status").asText()).isEqualTo("pending");

        Map<String, Object> slot = Map.of("venue_id", venueId, "slot_date", "2027-03-01", "start_time", "19:00",
                "end_time", "22:00", "rent", 20000, "allow_co_performance", false, "max_performers", 1);
        send(newVenue, "/api/slots", slot, status().isForbidden());
        assertThat(fetch(admin, "/api/admin/venue-claims").findValuesAsText("name")).contains("測試新場館");

        // Email 未驗證、沒有技術規格表 → 不能核准
        send(admin, "/api/admin/venues/" + venueId + "/approve", null, status().isConflict());
        users.findByEmail("new-venue@example.test").orElseThrow().setEmailVerified(true);
        uploadTechSpec(newVenue, venueId);
        send(admin, "/api/admin/venues/" + venueId + "/approve", null, status().isOk());

        send(newVenue, "/api/slots", slot, status().isCreated());
    }

    // ---------- 場館行事曆 ----------

    private Map<String, Object> slotOn(int venueId, String date, String start, String end) {
        return Map.of("venue_id", venueId, "slot_date", date, "start_time", start, "end_time", end,
                "rent", 20000, "allow_co_performance", false, "max_performers", 1);
    }

    @Test
    void venueCalendarShowsScheduleAndBlocksConflicts() throws Exception {
        int northShore = fetch(venue, "/api/venues/mine").get(0).get("id").asInt();
        String base = "/api/me/venues/" + northShore;

        // 整天不開放 → 那天不能上架空檔
        JsonNode allDay = send(venue, base + "/blockouts", Map.of("date", "2027-01-10", "note", "私人包場"),
                status().isCreated());
        JsonNode blocked = send(venue, "/api/slots", slotOn(northShore, "2027-01-10", "19:00", "22:00"),
                status().isConflict());
        assertThat(blocked.get("detail").asText()).contains("不開放").contains("私人包場");

        // 空檔時間重疊 → 409；不重疊 → 可以
        send(venue, "/api/slots", slotOn(northShore, "2027-01-11", "19:00", "22:00"), status().isCreated());
        send(venue, "/api/slots", slotOn(northShore, "2027-01-11", "20:00", "23:00"), status().isConflict());
        send(venue, "/api/slots", slotOn(northShore, "2027-01-11", "14:00", "17:00"), status().isCreated());

        // 不開放時段不能壓到已上架的空檔；只填一個時間也不行
        send(venue, base + "/blockouts", Map.of("date", "2027-01-11", "start_time", "18:00", "end_time", "20:00"),
                status().isConflict());
        send(venue, base + "/blockouts", Map.of("date", "2027-01-11", "start_time", "08:00"), status().isBadRequest());
        send(venue, base + "/blockouts", Map.of("date", "2027-01-11", "start_time", "08:00", "end_time", "12:00"),
                status().isCreated());

        // 場館已有演出（20:00 開演，視為佔用 3 小時）→ 21:00 的空檔衝突，23:00 之後可以
        crawlOneEvent(crawlSources.save(new CrawlSource("行事曆測試爬蟲", "test", 0)), "行事曆測試演出", "20:00", List.of());
        JsonNode eventClash = send(venue, "/api/slots", slotOn(northShore, "2027-01-15", "21:00", "23:30"),
                status().isConflict());
        assertThat(eventClash.get("detail").asText()).contains("行事曆測試演出");
        send(venue, "/api/slots", slotOn(northShore, "2027-01-15", "16:00", "19:30"), status().isCreated());

        JsonNode cal = fetch(venue, base + "/calendar?month=2027-01");
        assertThat(cal.get("month").asText()).isEqualTo("2027-01");
        assertThat(cal.get("slots").findValuesAsText("date")).containsExactly("2027-01-11", "2027-01-11", "2027-01-15");
        assertThat(cal.get("blockouts").findValuesAsText("date")).containsExactly("2027-01-10", "2027-01-11");
        assertThat(cal.get("events").findValuesAsText("title")).contains("行事曆測試演出");
        assertThat(fetch(venue, base + "/calendar?month=2027-02").get("slots")).isEmpty();
        call(venue, get(base + "/calendar").param("month", "2027/01"), null, status().isBadRequest());

        // 別人的場館看不到、也不能改
        call(venue2, get(base + "/calendar"), null, status().isForbidden());
        call(venue2, delete(base + "/blockouts/" + allDay.get("id").asInt()), null, status().isForbidden());

        // 取消整天不開放後就能上架
        call(venue, delete(base + "/blockouts/" + allDay.get("id").asInt()), null, status().isNoContent());
        send(venue, "/api/slots", slotOn(northShore, "2027-01-10", "19:00", "22:00"), status().isCreated());
    }

    // ---------- 申請表單與協商聊天 ----------

    @Test
    void organizerAppliesWithFormAndNegotiatesInChat() throws Exception {
        int northShore = fetch(venue, "/api/venues/mine").get(0).get("id").asInt();
        int slotId = send(venue, "/api/slots", slotOn(northShore, "2027-02-06", "19:00", "22:00"), status().isCreated())
                .get("id").asInt();
        String applyUrl = "/api/slots/" + slotId + "/requests";

        // 表單必填與格式檢查
        Map<String, Object> noTitle = applyForm("x");
        noTitle.remove("event_title");
        send(band, applyUrl, noTitle, status().isBadRequest());
        Map<String, Object> badPhone = applyForm("霧島冬季專場");
        badPhone.put("contact_phone", "call me");
        send(band, applyUrl, badPhone, status().isBadRequest());

        JsonNode mine = send(band, applyUrl, applyForm("霧島冬季專場"), status().isCreated());
        int requestId = mine.get("id").asInt();
        payDeposit(band, mine);
        assertThat(mine.at("/form/expected_audience").asInt()).isEqualTo(150);

        // 場地方看得到完整表單
        JsonNode venueView = fetch(venue, "/api/slots/" + slotId + "/requests").get(0);
        assertThat(venueView.at("/form/event_title").asText()).isEqualTo("霧島冬季專場");
        assertThat(venueView.at("/form/contact_phone").asText()).isEqualTo("0912-345-678");
        assertThat(venueView.at("/form/load_in_time").asText()).startsWith("16:00");

        // 聊天：只有雙方看得到
        String chatUrl = "/api/requests/" + requestId + "/messages";
        call(audience, get(chatUrl), null, status().isForbidden());
        call(venue2, get(chatUrl), null, status().isForbidden());
        call(null, get(chatUrl), null, status().isUnauthorized());

        JsonNode thread = fetch(band, chatUrl);
        assertThat(thread.get("my_side").asText()).isEqualTo("performer");
        assertThat(thread.get("can_send").asBoolean()).isTrue();
        assertThat(thread.get("messages")).isEmpty();

        long before = notifications.count();
        send(band, chatUrl, Map.of("body", "請問可以提早到 15:00 進場嗎？"), status().isCreated());
        send(band, chatUrl, Map.of("body", "另外需要一台 Bass 音箱"), status().isCreated());
        send(band, chatUrl, Map.of("body", " "), status().isBadRequest());
        assertThat(notifications.count()).isEqualTo(before + 1);   // 連續訊息只通知一次

        JsonNode slotRequest = fetch(venue, "/api/me/slots").findValues("requests").stream()
                .flatMap(a -> java.util.stream.StreamSupport.stream(a.spliterator(), false))
                .filter(r -> r.get("id").asInt() == requestId).findFirst().orElseThrow();
        assertThat(slotRequest.get("unread_messages").asLong()).isEqualTo(2);

        JsonNode venueThread = fetch(venue, chatUrl);   // 讀取後標記為已讀
        assertThat(venueThread.get("my_side").asText()).isEqualTo("venue");
        assertThat(venueThread.get("messages").findValuesAsText("body")).containsExactly(
                "請問可以提早到 15:00 進場嗎？", "另外需要一台 Bass 音箱");
        assertThat(venueThread.at("/messages/0/mine").asBoolean()).isFalse();
        assertThat(fetch(venue, "/api/slots/" + slotId + "/requests").get(0).get("unread_messages").asLong()).isZero();

        send(venue, chatUrl, Map.of("body", "可以，15:00 進場沒問題"), status().isCreated());
        JsonNode myRequest = fetch(band, "/api/me/requests").findParents("unread_messages").stream()
                .filter(r -> r.get("id").asInt() == requestId).findFirst().orElseThrow();
        assertThat(myRequest.get("unread_messages").asLong()).isEqualTo(1);

        // 核准後用表單上的演出名稱建立演出，仍可以繼續聊
        send(venue, "/api/requests/" + requestId + "/accept", null, status().isOk());
        int eventId = fetch(venue, "/api/me/slots").findParents("event_id").stream()
                .filter(n -> n.has("slot") && n.at("/slot/id").asInt() == slotId).findFirst().orElseThrow()
                .get("event_id").asInt();
        assertThat(fetch(null, "/api/events/" + eventId).get("title").asText()).isEqualTo("霧島冬季專場");
        send(band, chatUrl, Map.of("body", "謝謝！"), status().isCreated());

        // 婉拒後只能看、不能再傳
        int slot2 = send(venue, "/api/slots", slotOn(northShore, "2027-02-07", "19:00", "22:00"), status().isCreated())
                .get("id").asInt();
        int rejected = send(band, "/api/slots/" + slot2 + "/requests", applyForm("第二場"), status().isCreated())
                .get("id").asInt();
        send(venue, "/api/requests/" + rejected + "/reject", null, status().isOk());
        assertThat(fetch(band, "/api/requests/" + rejected + "/messages").get("can_send").asBoolean()).isFalse();
        send(band, "/api/requests/" + rejected + "/messages", Map.of("body", "可以再考慮嗎"), status().isConflict());
    }

    // ---------- 樂團／主辦方個人頁 ----------

    @Test
    void performerHasPublicProfilePage() throws Exception {
        int mist = idOf(fetch(null, "/api/performers"), "/name", "霧島樂隊");
        String url = "/api/performers/" + mist + "/profile";

        JsonNode profile = fetch(null, url);   // 不用登入
        assertThat(profile.at("/performer/name").asText()).isEqualTo("霧島樂隊");
        assertThat(profile.get("claimed").asBoolean()).isTrue();
        assertThat(profile.get("upcoming_events").isArray()).isTrue();
        assertThat(profile.get("past_events").isArray()).isTrue();
        call(null, get("/api/performers/999999/profile"), null, status().isNotFound());

        // 追蹤數
        long followers = profile.get("follower_count").asLong();
        MockHttpSession fan = registerPerformer("new-fan@example.test");
        send(fan, "/api/me/follows", Map.of("target_type", "performer", "performer_id", mist), status().isCreated());
        assertThat(fetch(null, url).get("follower_count").asLong()).isEqualTo(followers + 1);

        // 本人設定身分類型
        Map<String, Object> update = new java.util.HashMap<>(Map.of("name", "霧島樂隊", "genre", "indie",
                "bio", "來自基隆的獨立樂團", "social_links", List.of("https://instagram.com/mist"), "profile_type", "organizer"));
        call(band, put("/api/me/performer"), update, status().isOk());
        JsonNode updated = fetch(null, url);
        assertThat(updated.at("/performer/profile_type").asText()).isEqualTo("organizer");
        assertThat(updated.at("/performer/bio").asText()).isEqualTo("來自基隆的獨立樂團");
        update.put("profile_type", "dj");
        call(band, put("/api/me/performer"), update, status().isBadRequest());

        // 隱藏的演出不會出現在個人頁
        crawlOneEvent(crawlSources.save(new CrawlSource("個人頁測試爬蟲", "test", 0)), "霧島樂隊 個人頁測試場", "20:00",
                List.of("霧島樂隊"));
        JsonNode withEvent = fetch(null, url);
        assertThat(withEvent.get("upcoming_events").findValuesAsText("title")).contains("霧島樂隊 個人頁測試場");
        int eventId = fetch(admin, "/api/admin/events?date_from=2027-01-15").at("/items/0/event/id").asInt();
        send(admin, "/api/admin/events/" + eventId + "/hide", null, status().isOk());
        assertThat(fetch(null, url).get("upcoming_events").findValuesAsText("title")).doesNotContain("霧島樂隊 個人頁測試場");
    }

    // ---------- 付款方式：線上／現場付款／貨到付款 ----------

    @Test
    void payOnSiteAtPickup() throws Exception {
        int kirishima = idOf(fetch(null, "/api/performers"), "/name", "霧島樂隊");
        int shirt = idOf(fetch(null, "/api/performers/" + kirishima + "/products"), "/name", "霧島 巡演 T-shirt");
        int eventId = fetch(null, "/api/performers/" + kirishima + "/events").get(0).get("id").asInt();
        List<Map<String, Object>> items = List.of(Map.of("product_id", shirt, "quantity", 1));

        // 現場付款不能搭配寄送、貨到付款不能搭配現場取貨
        send(audience, "/api/orders", Map.of("event_id", eventId, "payment_method", "cash_on_delivery", "items", items),
                status().isBadRequest());
        send(audience, "/api/orders", Map.of("fulfillment", "shipping", "delivery_method", "home_delivery",
                "recipient_name", "小明", "recipient_phone", "0912345678", "shipping_address", "台北市測試路 1 號",
                "payment_method", "on_site", "items", items), status().isBadRequest());

        JsonNode order = send(audience, "/api/orders",
                Map.of("event_id", eventId, "payment_method", "on_site", "items", items), status().isCreated());
        assertThat(order.get("payment_method").asText()).isEqualTo("on_site");
        assertThat(order.get("status").asText()).isEqualTo("pending_payment");
        String code = order.get("pickup_code").asText();
        assertThat(code).hasSize(8); // 還沒付款也拿得到取貨碼
        // 不能走線上付款
        send(audience, "/api/payments/" + order.at("/payment/id").asInt() + "/mock-pay", Map.of(),
                status().isConflict());

        assertThat(fetch(band, "/api/events/" + eventId + "/pickup-list").findValuesAsText("pickup_code")).contains(code);
        JsonNode picked = send(band, "/api/orders/pickup", Map.of("pickup_code", code), status().isOk());
        assertThat(picked.get("status").asText()).isEqualTo("picked_up");
        assertThat(picked.at("/payment/payment_status").asText()).isEqualTo("paid");
        assertThat(picked.at("/payment/payment_ref").asText()).startsWith("ONSITE-");
    }

    @Test
    void cashOnDeliveryIsPaidWhenDelivered() throws Exception {
        int kirishima = idOf(fetch(null, "/api/performers"), "/name", "霧島樂隊");
        int shirt = idOf(fetch(null, "/api/performers/" + kirishima + "/products"), "/name", "霧島 巡演 T-shirt");
        JsonNode order = send(audience, "/api/orders", Map.of("fulfillment", "shipping",
                "delivery_method", "convenience_store", "store_provider", "seven_eleven", "store_name", "台北信義店",
                "recipient_name", "小明", "recipient_phone", "0912345678", "payment_method", "cash_on_delivery",
                "items", List.of(Map.of("product_id", shirt, "quantity", 1))), status().isCreated());
        int id = order.get("id").asInt();
        assertThat(order.get("payment_method").asText()).isEqualTo("cash_on_delivery");
        assertThat(fetch(audience, "/api/me/notifications").findValuesAsText("message"))
                .contains("周邊訂單 #" + id + " 已成功建立，商品送達時再付款（貨到付款）。");

        // 貨到付款下單後就不能取消；未付款也能出貨
        send(audience, "/api/orders/" + id + "/cancel", null, status().isConflict());
        String url = "/api/me/merch/orders/" + id + "/shipping-status";
        call(band, put(url), Map.of("status", "shipped"), status().isOk());
        JsonNode delivered = call(band, put(url), Map.of("status", "delivered"), status().isOk());
        assertThat(delivered.get("status").asText()).isEqualTo("paid");
        assertThat(delivered.at("/payment/payment_ref").asText()).startsWith("COD-");
    }

    // ---------- 線上付款 20 分鐘期限 ----------

    @Autowired
    private tw.gigradar.service.MerchService merchService;

    @Test
    void unpaidOnlineOrderIsCancelledAfterTwentyMinutes() throws Exception {
        int kirishima = idOf(fetch(null, "/api/performers"), "/name", "霧島樂隊");
        String productsUrl = "/api/performers/" + kirishima + "/products";
        int shirt = idOf(fetch(null, productsUrl), "/name", "霧島 巡演 T-shirt");
        int eventId = fetch(null, "/api/performers/" + kirishima + "/events").get(0).get("id").asInt();
        List<Map<String, Object>> items = List.of(Map.of("product_id", shirt, "quantity", 2));
        int stockBefore = idStock(fetch(null, productsUrl), shirt);

        JsonNode online = send(audience, "/api/orders", Map.of("event_id", eventId, "items", items), status().isCreated());
        JsonNode onSite = send(audience, "/api/orders",
                Map.of("event_id", eventId, "payment_method", "on_site", "items", items), status().isCreated());
        java.time.LocalDateTime created = java.time.LocalDateTime.parse(online.get("created_at").asText());
        assertThat(java.time.LocalDateTime.parse(online.get("payment_deadline").asText()))
                .isEqualTo(created.plusMinutes(20));
        assertThat(onSite.get("payment_deadline").isNull()).isTrue(); // 現場付款沒有線上付款期限
        assertThat(idStock(fetch(null, productsUrl), shirt)).isEqualTo(stockBefore - 4);

        // 還沒到期不會取消
        merchService.cancelExpiredUnpaidOrders(created.plusMinutes(19));
        assertThat(orderStatus(online.get("id").asInt())).isEqualTo("pending_payment");

        // 超過 20 分鐘：線上付款訂單自動取消、補回庫存；現場付款訂單不受影響
        assertThat(merchService.cancelExpiredUnpaidOrders(created.plusMinutes(21))).isGreaterThanOrEqualTo(1);
        assertThat(orderStatus(online.get("id").asInt())).isEqualTo("cancelled");
        assertThat(orderStatus(onSite.get("id").asInt())).isEqualTo("pending_payment");
        assertThat(idStock(fetch(null, productsUrl), shirt)).isEqualTo(stockBefore - 2);
        assertThat(fetch(audience, "/api/me/notifications").findValuesAsText("message"))
                .contains("周邊訂單 #" + online.get("id").asInt() + " 超過 20 分鐘未完成付款，已自動取消。");
        send(audience, "/api/payments/" + online.at("/payment/id").asInt() + "/mock-pay", Map.of(), status().isConflict());
    }

    @Test
    void expiringSeveralOrdersOfSameProductRestocksAll() throws Exception {
        int kirishima = idOf(fetch(null, "/api/performers"), "/name", "霧島樂隊");
        String productsUrl = "/api/performers/" + kirishima + "/products";
        int shirt = idOf(fetch(null, productsUrl), "/name", "霧島 巡演 T-shirt");
        int eventId = fetch(null, "/api/performers/" + kirishima + "/events").get(0).get("id").asInt();
        int stockBefore = idStock(fetch(null, productsUrl), shirt);

        java.time.LocalDateTime created = null;
        for (int i = 0; i < 3; i++) {
            JsonNode order = send(audience, "/api/orders", Map.of("event_id", eventId,
                    "items", List.of(Map.of("product_id", shirt, "quantity", 2))), status().isCreated());
            created = java.time.LocalDateTime.parse(order.get("created_at").asText());
        }
        assertThat(idStock(fetch(null, productsUrl), shirt)).isEqualTo(stockBefore - 6);

        // 同一次排程取消三張訂單，三次補回都要算到，不能互相蓋掉
        assertThat(merchService.cancelExpiredUnpaidOrders(created.plusMinutes(21))).isGreaterThanOrEqualTo(3);
        assertThat(idStock(fetch(null, productsUrl), shirt)).isEqualTo(stockBefore);
    }

    private String orderStatus(int orderId) throws Exception {
        for (JsonNode o : fetch(audience, "/api/me/orders")) {
            if (o.get("id").asInt() == orderId) return o.get("status").asText();
        }
        throw new AssertionError("找不到訂單 " + orderId);
    }

    private static int idStock(JsonNode products, int productId) {
        for (JsonNode p : products) if (p.get("id").asInt() == productId) return p.get("stock").asInt();
        throw new AssertionError("找不到商品 " + productId);
    }

    // ---------- 場地租借：核准後 3 天內付場租 ----------

    @Autowired
    private tw.gigradar.service.MatchingService matchingService;

    @Test
    void acceptedBookingMustPayRentWithinThreeDays() throws Exception {
        int northShore = fetch(venue, "/api/venues/mine").get(0).get("id").asInt();
        String date = LocalDate.now().plusDays(20).toString();

        // 準時付款：場地方看得到已付款、平台抽成與實收
        int paidSlot = send(venue, "/api/slots", slotOn(northShore, date, "14:00", "16:00"), status().isCreated())
                .get("id").asInt();
        JsonNode paidApplied = send(band, "/api/slots/" + paidSlot + "/requests", applyForm("準時付款場"),
                status().isCreated());
        int paidReq = paidApplied.get("id").asInt();
        payDeposit(band, paidApplied);
        JsonNode accepted = send(venue, "/api/requests/" + paidReq + "/accept", null, status().isOk());
        // 押金 4000（場租 20000 的 20%）抵扣場租，實付 16000，抽成仍以整筆場租計算
        assertThat(accepted.at("/payment/deposit_credit").asInt()).isEqualTo(4000);
        assertThat(accepted.at("/payment/amount_due").asInt()).isEqualTo(16000);
        java.time.LocalDateTime deadline = java.time.LocalDateTime.parse(accepted.get("payment_deadline").asText());
        assertThat(deadline).isAfter(java.time.LocalDateTime.now().plusDays(2).plusHours(23));
        assertThat(fetch(band, "/api/me/notifications").findValuesAsText("message"))
                .anyMatch(m -> m.contains("已核准，請在") && m.contains("前付場租 NT$16000（場租 NT$20000，已扣除押金）"));

        JsonNode mine = findById(fetch(band, "/api/me/requests"), paidReq);
        assertThat(mine.get("payment_deadline").asText()).isEqualTo(accepted.get("payment_deadline").asText());
        send(band, "/api/payments/" + mine.at("/payment/id").asInt() + "/mock-pay", Map.of(), status().isOk());
        JsonNode venueView = findById(fetch(venue, "/api/slots/" + paidSlot + "/requests"), paidReq);
        assertThat(venueView.at("/payment/payment_status").asText()).isEqualTo("paid");
        assertThat(venueView.at("/payment/commission_amount").asInt()).isEqualTo(2000);
        assertThat(venueView.at("/deposit/status").asText()).isEqualTo("applied"); // 付清場租時押金抵扣
        assertThat(venueView.get("payment_deadline").isNull()).isTrue();
        assertThat(fetch(venue, "/api/me/notifications").findValuesAsText("message"))
                .anyMatch(m -> m.contains("已付清場地租借") && m.contains("NT$20000"));

        // 逾期未付：自動取消、檔期重新開放、演出下架，之後不能再付款
        int lateSlot = send(venue, "/api/slots", slotOn(northShore, date, "18:00", "20:00"), status().isCreated())
                .get("id").asInt();
        JsonNode lateApplied = send(band, "/api/slots/" + lateSlot + "/requests", applyForm("逾期未付場"),
                status().isCreated());
        int lateReq = lateApplied.get("id").asInt();
        payDeposit(band, lateApplied);
        send(venue, "/api/requests/" + lateReq + "/accept", null, status().isOk());
        JsonNode lateMine = findById(fetch(band, "/api/me/requests"), lateReq);
        int eventId = lateMine.get("event_id").asInt();
        assertThat(fetch(null, "/api/events/" + eventId).get("title").asText()).isEqualTo("逾期未付場");

        assertThat(matchingService.cancelExpiredUnpaidRents(java.time.LocalDateTime.now().plusDays(2))).isZero();
        assertThat(matchingService.cancelExpiredUnpaidRents(java.time.LocalDateTime.now().plusDays(4))).isEqualTo(1);

        JsonNode cancelled = findById(fetch(band, "/api/me/requests"), lateReq);
        assertThat(cancelled.get("status").asText()).isEqualTo("cancelled");
        assertThat(cancelled.get("payment_expired").asBoolean()).isTrue();
        assertThat(cancelled.at("/payment/payment_status").asText()).isEqualTo("failed");
        assertThat(cancelled.at("/deposit/status").asText()).isEqualTo("forfeited"); // 押金沒收，補償給場地方
        assertThat(fetch(venue, "/api/me/notifications").findValuesAsText("message"))
                .anyMatch(m -> m.contains("押金 NT$4000 補償給場館"));
        assertThat(fetch(null, "/api/slots/" + lateSlot).get("status").asText()).isEqualTo("open");
        assertThat(fetch(null, "/api/events").findValuesAsText("title")).doesNotContain("逾期未付場");
        send(band, "/api/payments/" + lateMine.at("/payment/id").asInt() + "/mock-pay", Map.of(), status().isConflict());
        assertThat(fetch(venue, "/api/me/notifications").findValuesAsText("message"))
                .anyMatch(m -> m.contains("未在期限內付場租") && m.contains("檔期重新開放"));

        // 已付款的租借不受影響；重新開放的檔期可以再核准給別人
        assertThat(findById(fetch(band, "/api/me/requests"), paidReq).get("status").asText()).isEqualTo("accepted");
        MockHttpSession other = registerPerformer("late-other@example.test");
        send(other, "/api/me/performer", Map.of("name", "接手樂團", "genre", "rock"), status().isCreated());
        JsonNode otherApplied = send(other, "/api/slots/" + lateSlot + "/requests", applyForm("接手場"),
                status().isCreated());
        int otherReq = otherApplied.get("id").asInt();
        assertThat(otherApplied.at("/deposit/status").asText()).isEqualTo("unpaid");
        JsonNode notPaid = send(venue, "/api/requests/" + otherReq + "/accept", null, status().isConflict());
        assertThat(notPaid.toString()).contains("主辦方還沒付押金");
        payDeposit(other, otherApplied);
        send(venue, "/api/requests/" + otherReq + "/accept", null, status().isOk());
        JsonNode reused = fetch(null, "/api/events/" + eventId);   // 同一場演出換人重新上架
        assertThat(reused.get("title").asText()).isEqualTo("接手場");
        assertThat(reused.get("performers").findValuesAsText("name")).containsExactly("接手樂團");
    }

    // ---------- 押金 ----------

    @Autowired
    private tw.gigradar.service.DepositService depositService;

    /** 付自行發布演出的押金（從「我的押金」找到這場演出的那筆）。 */
    private JsonNode payEventDeposit(MockHttpSession who, int eventId) throws Exception {
        JsonNode deposit = depositOfEvent(who, eventId);
        return send(who, "/api/deposits/" + deposit.get("id").asInt() + "/mock-pay", Map.of(), status().isOk());
    }

    private JsonNode depositOfEvent(MockHttpSession who, int eventId) throws Exception {
        for (JsonNode d : fetch(who, "/api/me/deposits")) {
            if (d.get("event_id").asInt() == eventId) return d;
        }
        throw new AssertionError("找不到演出 " + eventId + " 的押金");
    }

    private JsonNode depositOf(MockHttpSession who, int requestId) throws Exception {
        return findById(fetch(who, "/api/me/requests"), requestId).get("deposit");
    }

    private JsonNode applyTo(MockHttpSession who, int slotId, String title) throws Exception {
        return send(who, "/api/slots/" + slotId + "/requests", applyForm(title), status().isCreated());
    }

    @Test
    void slotDepositRefundedOrVoidedWhenApplicationDoesNotGoThrough() throws Exception {
        int northShore = fetch(venue, "/api/venues/mine").get(0).get("id").asInt();
        String date = LocalDate.now().plusDays(25).toString();
        MockHttpSession other = registerPerformer("deposit-other@example.test");
        send(other, "/api/me/performer", Map.of("name", "押金測試團", "genre", "rock"), status().isCreated());

        // 申請時建立待付款押金：場租 20000 的 20%
        int slotA = send(venue, "/api/slots", slotOn(northShore, date, "13:00", "14:00"), status().isCreated())
                .get("id").asInt();
        JsonNode bandA = applyTo(band, slotA, "押金 A");
        assertThat(bandA.at("/deposit/amount").asInt()).isEqualTo(4000);
        assertThat(bandA.at("/deposit/status").asText()).isEqualTo("unpaid");
        assertThat(bandA.at("/deposit/pay_deadline").isNull()).isFalse();
        // 別人不能付這筆押金，也看不出它存在
        send(other, "/api/deposits/" + bandA.at("/deposit/id").asInt() + "/mock-pay", Map.of(), status().isNotFound());
        // 模擬付款失敗：維持待付款，可以再付
        assertThat(send(band, "/api/deposits/" + bandA.at("/deposit/id").asInt() + "/mock-pay",
                Map.of("success", false), status().isOk()).get("status").asText()).isEqualTo("unpaid");
        payDeposit(band, bandA);
        assertThat(depositOf(band, bandA.get("id").asInt()).get("status").asText()).isEqualTo("held");
        send(band, "/api/deposits/" + bandA.at("/deposit/id").asInt() + "/mock-pay", Map.of(), status().isConflict());

        // 額滿自動婉拒：被婉拒的人押金退還；被核准的人押金繼續保管，等付場租時抵扣
        JsonNode otherA = applyTo(other, slotA, "押金 A 對手");
        payDeposit(other, otherA);
        send(venue, "/api/requests/" + bandA.get("id").asInt() + "/accept", null, status().isOk());
        assertThat(depositOf(other, otherA.get("id").asInt()).get("status").asText()).isEqualTo("refunded");
        assertThat(depositOf(other, otherA.get("id").asInt()).get("note").asText()).isEqualTo("檔期已額滿");
        assertThat(depositOf(band, bandA.get("id").asInt()).get("status").asText()).isEqualTo("held");
        assertThat(fetch(other, "/api/me/notifications").findValuesAsText("message"))
                .anyMatch(m -> m.contains("NT$4000 已退還（檔期已額滿）"));

        // 場地方婉拒 → 退還
        int slotB = send(venue, "/api/slots", slotOn(northShore, date, "15:00", "16:00"), status().isCreated())
                .get("id").asInt();
        JsonNode bandB = applyTo(band, slotB, "押金 B");
        payDeposit(band, bandB);
        send(venue, "/api/requests/" + bandB.get("id").asInt() + "/reject", null, status().isOk());
        assertThat(depositOf(band, bandB.get("id").asInt()).get("status").asText()).isEqualTo("refunded");

        // 檔期下架 → 退還；還沒付就自己取消 → 作廢
        int slotC = send(venue, "/api/slots", slotOn(northShore, date, "17:00", "18:00"), status().isCreated())
                .get("id").asInt();
        JsonNode bandC = applyTo(band, slotC, "押金 C");
        JsonNode otherC = applyTo(other, slotC, "押金 C 對手");
        payDeposit(other, otherC);
        send(band, "/api/requests/" + bandC.get("id").asInt() + "/cancel", null, status().isOk());
        assertThat(depositOf(band, bandC.get("id").asInt()).get("status").asText()).isEqualTo("voided");
        send(venue, "/api/slots/" + slotC + "/close", null, status().isOk());
        assertThat(depositOf(other, otherC.get("id").asInt()).get("status").asText()).isEqualTo("refunded");

        // 20 分鐘內沒付押金 → 作廢、申請自動取消，之後不能再付
        int slotD = send(venue, "/api/slots", slotOn(northShore, date, "19:00", "20:00"), status().isCreated())
                .get("id").asInt();
        JsonNode bandD = applyTo(band, slotD, "押金 D");
        depositService.settleDue(java.time.LocalDateTime.now().plusMinutes(19));
        assertThat(depositOf(band, bandD.get("id").asInt()).get("status").asText()).isEqualTo("unpaid");
        depositService.settleDue(java.time.LocalDateTime.now().plusMinutes(21));
        JsonNode expired = findById(fetch(band, "/api/me/requests"), bandD.get("id").asInt());
        assertThat(expired.get("status").asText()).isEqualTo("cancelled");
        assertThat(expired.at("/deposit/status").asText()).isEqualTo("voided");
        send(band, "/api/deposits/" + bandD.at("/deposit/id").asInt() + "/mock-pay", Map.of(), status().isConflict());
        assertThat(fetch(band, "/api/me/notifications").findValuesAsText("message"))
                .anyMatch(m -> m.contains("超過 20 分鐘未付押金，已自動取消"));

        // 場地方看得到每筆申請的押金狀態
        JsonNode venueView = findById(fetch(venue, "/api/slots/" + slotB + "/requests"), bandB.get("id").asInt());
        assertThat(venueView.at("/deposit/status").asText()).isEqualTo("refunded");
    }

    @Test
    void eventDepositKeepsEventPrivateUntilPaidAndCanBeForfeited() throws Exception {
        int venueId = fetch(null, "/api/venues").get(0).get("id").asInt();
        String date = LocalDate.now().plusDays(30).toString();

        // 主辦方發布：先不公開，押金 NT$300 待付款
        int eventId = send(band, "/api/events", Map.of("title", "押金測試演出", "venue_id", venueId,
                "event_date", date, "start_time", "20:00"), status().isCreated()).get("id").asInt();
        call(null, get("/api/events/" + eventId), null, status().isNotFound());
        JsonNode deposit = depositOfEvent(band, eventId);
        assertThat(deposit.get("amount").asInt()).isEqualTo(300);
        assertThat(deposit.get("status").asText()).isEqualTo("unpaid");
        assertThat(deposit.get("kind").asText()).isEqualTo("event_publish");

        // 付款後公開；演出結束 3 天內還保管，之後退還
        assertThat(payEventDeposit(band, eventId).get("status").asText()).isEqualTo("held");
        assertThat(fetch(null, "/api/events/" + eventId).get("title").asText()).isEqualTo("押金測試演出");
        LocalDate eventDate = LocalDate.parse(date);
        depositService.settleDue(eventDate.plusDays(3).atTime(12, 0));
        assertThat(depositOfEvent(band, eventId).get("status").asText()).isEqualTo("held");
        depositService.settleDue(eventDate.plusDays(4).atTime(12, 0));
        assertThat(depositOfEvent(band, eventId).get("status").asText()).isEqualTo("refunded");

        // 20 分鐘內沒付：演出刪除、讓出時段，可以重新發布
        Map<String, Object> second = Map.of("title", "沒付押金的演出", "venue_id", venueId,
                "event_date", date, "start_time", "16:00");
        int unpaidEvent = send(band, "/api/events", second, status().isCreated()).get("id").asInt();
        int unpaidDeposit = depositOfEvent(band, unpaidEvent).get("id").asInt();
        depositService.settleDue(java.time.LocalDateTime.now().plusMinutes(21));
        call(null, get("/api/events/" + unpaidEvent), null, status().isNotFound());
        assertThat(fetch(admin, "/api/admin/events?q=沒付押金").get("items")).isEmpty();
        JsonNode voided = findById(fetch(band, "/api/me/deposits"), unpaidDeposit);
        assertThat(voided.get("status").asText()).isEqualTo("voided");
        assertThat(voided.get("label").asText()).contains("沒付押金的演出");
        send(band, "/api/events", second, status().isCreated());

        // 管理者判定不實活動：沒收押金並下架；一般帳號不能沒收
        int fakeEvent = send(band, "/api/events", Map.of("title", "不實演出", "venue_id", venueId,
                "event_date", date, "start_time", "22:00"), status().isCreated()).get("id").asInt();
        payEventDeposit(band, fakeEvent);
        JsonNode adminRow = fetch(admin, "/api/admin/events?q=不實演出").get("items").get(0);
        assertThat(adminRow.at("/deposit/status").asText()).isEqualTo("held");
        send(band, "/api/admin/events/" + fakeEvent + "/forfeit-deposit", Map.of(), status().isForbidden());
        JsonNode forfeited = send(admin, "/api/admin/events/" + fakeEvent + "/forfeit-deposit",
                Map.of("reason", "查無此演出"), status().isOk());
        assertThat(forfeited.get("status").asText()).isEqualTo("forfeited");
        assertThat(forfeited.get("note").asText()).isEqualTo("查無此演出");
        call(null, get("/api/events/" + fakeEvent), null, status().isNotFound());
        send(admin, "/api/admin/events/" + fakeEvent + "/forfeit-deposit", Map.of(), status().isConflict());
        assertThat(fetch(band, "/api/me/notifications").findValuesAsText("message"))
                .anyMatch(m -> m.contains("NT$300 已沒收，演出已下架（查無此演出）"));

        // 管理者自己發布不用押金，直接公開
        int adminEvent = send(admin, "/api/events", Map.of("title", "管理者發布", "venue_id", venueId,
                "event_date", date, "start_time", "12:00"), status().isCreated()).get("id").asInt();
        assertThat(fetch(null, "/api/events/" + adminEvent).get("title").asText()).isEqualTo("管理者發布");
        assertThat(fetch(admin, "/api/me/deposits")).isEmpty();

        // 月報表：押金另外列，不算平台收入
        JsonNode report = fetch(admin, "/api/admin/reports/monthly");
        assertThat(report.at("/deposits/collected_count").asInt()).isEqualTo(2);
        assertThat(report.at("/deposits/collected_amount").asInt()).isEqualTo(600);
        assertThat(report.at("/deposits/forfeited_amount").asInt()).isEqualTo(300);
        assertThat(report.get("rows").findValuesAsText("txn_type")).doesNotContain("deposit");
    }

    private static JsonNode findById(JsonNode array, int id) {
        for (JsonNode n : array) if (n.get("id").asInt() == id) return n;
        throw new AssertionError("找不到 id " + id);
    }
}
