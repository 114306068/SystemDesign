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
import tw.gigradar.repository.NotificationRepository;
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
    private JsonNode send(MockHttpSession who, String url, Object body, ResultMatcher expect) throws Exception {
        return call(who, post(url), body, expect);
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
        send(admin, "/api/admin/venues/" + gongguan + "/approve", null, status().isOk());

        // 通過後就能上架
        JsonNode created = send(venue2, "/api/slots", slot, status().isCreated());
        assertThat(created.get("status").asText()).isEqualTo("open");
        send(venue2, "/api/slots", slot, status().isConflict()); // 同時段不能重複上架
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
    void performerCreatesProfileWithoutClaimingExistingRecords() throws Exception {
        MockHttpSession newBand = registerPerformer("newband@demo.tw");
        call(newBand, get("/api/me/performer"), null, status().isNotFound());
        // 還沒建立表演者資料就不能申請檔期
        int slotId = fetch(null, "/api/slots").get(0).get("id").asInt();
        send(newBand, "/api/slots/" + slotId + "/requests", Map.of(), status().isForbidden());

        int existing = idOf(fetch(null, "/api/performers"), "/name", "小島民謠社");
        send(newBand, "/api/me/performer", Map.of("performer_id", existing), status().isBadRequest());
        send(newBand, "/api/me/performer", Map.of("name", "小島民謠社"), status().isConflict());
        call(newBand, get("/api/me/performer"), null, status().isNotFound());

        JsonNode mine = send(newBand, "/api/me/performer", Map.of("name", "新建測試樂團"), status().isCreated());
        assertThat(mine.get("name").asText()).isEqualTo("新建測試樂團");
        send(newBand, "/api/me/performer", Map.of("name", "第二團"), status().isConflict()); // 一個帳號一團
    }

    @Test
    void performerUpdatesOwnPublicProfile() throws Exception {
        JsonNode updated = call(band, put("/api/me/performer"),
                Map.of("name", "霧島樂隊", "genre", "indie", "bio", "來自台北的樂團",
                        "avatar_url", "https://example.com/avatar.jpg",
                        "cover_url", "/api/products/images/550e8400-e29b-41d4-a716-446655440000.jpg",
                        "social_links", List.of("https://instagram.com/kirishima", "https://example.com")),
                status().isOk());
        assertThat(updated.get("bio").asText()).isEqualTo("來自台北的樂團");
        assertThat(updated.get("avatar_url").asText()).isEqualTo("https://example.com/avatar.jpg");
        assertThat(updated.get("cover_url").asText())
                .isEqualTo("/api/products/images/550e8400-e29b-41d4-a716-446655440000.jpg");
        assertThat(updated.get("social_links").get(0).asText()).isEqualTo("https://instagram.com/kirishima");
        assertThat(updated.get("social_links").get(1).asText()).isEqualTo("https://example.com");
        assertThat(fetch(null, "/api/performers").findValuesAsText("bio")).contains("來自台北的樂團");
        call(audience, put("/api/me/performer"),
                Map.of("name", "不屬於我的團", "social_links", List.of()), status().isForbidden());
        call(band, put("/api/me/performer"),
                Map.of("name", "霧島樂隊", "avatar_url", "javascript:alert(1)", "social_links", List.of()),
                status().isBadRequest());
    }

    @Test
    void organizerSocialProfileSupportsPostsLikesCommentsAndCrawlerFollowOnly() throws Exception {
        int organizerId = idOf(fetch(null, "/api/performers"), "/name", "霧島樂隊");
        int crawlerId = idOf(fetch(null, "/api/performers"), "/name", "小島民謠社");
        JsonNode publicProfile = fetch(audience, "/api/performers/" + organizerId);
        assertThat(publicProfile.get("can_interact").asBoolean()).isTrue();
        assertThat(publicProfile.get("follower_count").asLong()).isPositive();

        JsonNode created = send(band, "/api/me/performer/posts",
                Map.of("content", "新歌正在準備中，期待很快和大家見面！"), status().isCreated());
        int postId = created.get("id").asInt();
        JsonNode feed = fetch(null, "/api/performers/" + organizerId + "/posts");
        assertThat(feed).hasSize(1);
        assertThat(feed.get(0).get("content").asText()).contains("新歌正在準備中");

        call(audience, post("/api/performer-posts/" + postId + "/likes"), null, status().isNoContent());
        JsonNode comment = send(audience, "/api/performer-posts/" + postId + "/comments",
                Map.of("content", "期待新歌！"), status().isCreated());
        assertThat(comment.get("content").asText()).isEqualTo("期待新歌！");

        JsonNode updatedFeed = fetch(audience, "/api/performers/" + organizerId + "/posts");
        assertThat(updatedFeed.get(0).get("like_count").asLong()).isEqualTo(1);
        assertThat(updatedFeed.get(0).get("comment_count").asLong()).isEqualTo(1);
        assertThat(updatedFeed.get(0).get("comments").get(0).get("mine").asBoolean()).isTrue();
        call(venue, post("/api/performer-posts/" + postId + "/likes"), null, status().isForbidden());

        JsonNode ownerProfile = fetch(band, "/api/performers/" + organizerId);
        assertThat(ownerProfile.get("owner").asBoolean()).isTrue();
        assertThat(ownerProfile.get("can_interact").asBoolean()).isFalse();
        JsonNode ownerPost = send(band, "/api/me/performer/posts",
                Map.of("content", "主辦方身分可直接管理自己的公開頁。"), status().isCreated());

        send(audience, "/api/me/follows",
                Map.of("target_type", "performer", "performer_id", crawlerId), status().isCreated());
        call(audience, get("/api/performers/" + crawlerId), null, status().isNotFound());
        call(audience, get("/api/performers/" + crawlerId + "/posts"), null, status().isNotFound());
        JsonNode directory = fetch(audience, "/api/performers/directory");
        assertThat(directory.findValuesAsText("following")).contains("true");

        call(band, delete("/api/me/performer/posts/" + ownerPost.get("id").asInt()), null, status().isNoContent());
        call(band, delete("/api/me/performer/posts/" + postId), null, status().isNoContent());
        assertThat(fetch(null, "/api/performers/" + organizerId + "/posts")).isEmpty();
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

        // 2.3 示範觀眾追蹤霧島 → 收到通知
        assertThat(notifications.count()).isGreaterThan(before);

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
        send(admin, "/api/admin/venues/" + gongguan + "/approve", null, status().isOk());
        JsonNode slot = fetch(venue2, "/api/me/slots").get(0).get("slot");
        assertThat(slot.get("max_performers").asInt()).isEqualTo(2);
        int slotId = slot.get("id").asInt();

        MockHttpSession folk = registerPerformer("folk@demo.tw");
        send(folk, "/api/me/performer", Map.of("name", "新民謠團", "genre", "folk"), status().isCreated());

        int r1 = send(band, "/api/slots/" + slotId + "/requests", Map.of("message", "想共演"), status().isCreated()).get("id").asInt();
        send(band, "/api/slots/" + slotId + "/requests", Map.of(), status().isConflict()); // 不能重複申請
        int r2 = send(folk, "/api/slots/" + slotId + "/requests", Map.of(), status().isCreated()).get("id").asInt();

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
        send(band, "/api/slots/" + ownSlot + "/requests", Map.of(), status().isConflict()); // 下架後不能申請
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

        // 發布者的表演者資料會掛在演出上，觀眾預購周邊時就能選這場取貨
        assertThat(fetch(null, "/api/performers/" + kirishima + "/events").findValuesAsText("id"))
                .contains(created.get("id").asText());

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
        String orderCreatedMessage = "周邊訂單 #" + order.get("id").asInt() + " 已成功建立，請完成模擬付款。";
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
}
