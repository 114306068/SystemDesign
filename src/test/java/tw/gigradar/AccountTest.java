package tw.gigradar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import tw.gigradar.model.Event;
import tw.gigradar.model.Notification;
import tw.gigradar.model.User;
import tw.gigradar.repository.EventRepository;
import tw.gigradar.repository.NotificationRepository;
import tw.gigradar.repository.UserRepository;
import tw.gigradar.support.TestDemoData;
import tw.gigradar.task.DemoData;

/** 登入、註冊、個人資料、我的追蹤與通知。走真正的登入 API，用 Session 帶著登入狀態。 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class AccountTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired TestDemoData demoData;
    @Autowired UserRepository users;
    @Autowired EventRepository events;
    @Autowired NotificationRepository notifications;
    @Autowired tw.gigradar.service.AccountService accountService;

    @BeforeEach
    void seed() {
        demoData.seed();
    }

    // ---------- 小工具 ----------

    private MockHttpServletRequestBuilder withJson(MockHttpServletRequestBuilder req, Object body) throws Exception {
        return req.contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)).with(csrf());
    }

    private ResultActions call(MockHttpServletRequestBuilder req, MockHttpSession session) throws Exception {
        return mvc.perform(session == null ? req : req.session(session));
    }

    private JsonNode body(ResultActions result) throws Exception {
        String s = result.andReturn().getResponse().getContentAsString();
        return s.isEmpty() ? null : json.readTree(s);
    }

    /** 登入並回傳帶著登入狀態的 Session。 */
    private MockHttpSession login(String email, String password) throws Exception {
        ResultActions r = mvc.perform(withJson(post("/api/auth/login"), Map.of("email", email, "password", password)))
                .andExpect(status().isOk());
        return (MockHttpSession) r.andReturn().getRequest().getSession(false);
    }

    private MockHttpSession loginAudience() throws Exception {
        return login("audience@demo.tw", DemoData.PASSWORD);
    }

    // ---------- 登入 / 註冊 ----------

    @Test
    void loginWithDemoAccount() throws Exception {
        MockHttpSession session = login("Audience@Demo.tw ", DemoData.PASSWORD); // 不分大小寫、會去空白
        JsonNode me = body(call(get("/api/me"), session).andExpect(status().isOk()));
        assertThat(me.get("email").asText()).isEqualTo("audience@demo.tw");
        assertThat(me.get("role").asText()).isEqualTo("audience");
        assertThat(me.get("district").asText()).isEqualTo("大安區");
        assertThat(me.has("password_hash")).isFalse();
    }

    @Test
    void wrongPasswordIsRejected() throws Exception {
        JsonNode err = body(mvc.perform(withJson(post("/api/auth/login"),
                Map.of("email", "audience@demo.tw", "password", "wrong-password"))).andExpect(status().isUnauthorized()));
        assertThat(err.get("detail").asText()).isEqualTo("Email 或密碼錯誤");
        // 不存在的帳號回一樣的訊息
        mvc.perform(withJson(post("/api/auth/login"), Map.of("email", "nobody@demo.tw", "password", "whatever1")))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void meRequiresLogin() throws Exception {
        JsonNode err = body(mvc.perform(get("/api/me")).andExpect(status().isUnauthorized()));
        assertThat(err.get("detail").asText()).isEqualTo("請先登入");
    }

    @Test
    void postWithoutCsrfTokenIsBlocked() throws Exception {
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"audience@demo.tw\",\"password\":\"demo1234\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    void registerThenLoggedIn() throws Exception {
        ResultActions r = mvc.perform(withJson(post("/api/auth/register"), Map.of(
                "email", "New.Fan@Example.com", "password", "secret123", "display_name", " 新樂迷 ", "role", "audience")))
                .andExpect(status().isCreated());
        MockHttpSession session = (MockHttpSession) r.andReturn().getRequest().getSession(false);

        JsonNode me = body(call(get("/api/me"), session).andExpect(status().isOk()));
        assertThat(me.get("email").asText()).isEqualTo("new.fan@example.com");
        assertThat(me.get("display_name").asText()).isEqualTo("新樂迷");

        User saved = users.findByEmail("new.fan@example.com").orElseThrow();
        assertThat(saved.getPasswordHash()).startsWith("pbkdf2_sha256$").doesNotContain("secret123");
    }

    @Test
    void resendVerificationNeverRevealsTheToken() throws Exception {
        ResultActions r = mvc.perform(withJson(post("/api/auth/register"), Map.of(
                "email", "verify-me@example.test", "password", "secret123", "display_name", "待驗證", "role", "venue")))
                .andExpect(status().isCreated());
        MockHttpSession session = (MockHttpSession) r.andReturn().getRequest().getSession(false);
        assertThat(body(call(get("/api/me"), session)).get("email_verified").asBoolean()).isFalse();

        // 測試環境沒有 SMTP：寄不出去要明確回報錯誤，而且回應裡不能有驗證碼
        String response = call(post("/api/auth/resend-verification").with(csrf()), session)
                .andExpect(status().isServiceUnavailable())
                .andReturn().getResponse().getContentAsString();
        String token = users.findByEmail("verify-me@example.test").orElseThrow().getEmailVerificationToken();
        assertThat(token).isNotBlank();
        assertThat(response).doesNotContain(token).doesNotContain("verification_token");

        // 只有拿到信裡的連結才能完成驗證
        mvc.perform(get("/api/auth/verify-email").param("token", "guess")).andExpect(status().isBadRequest());
        mvc.perform(get("/api/auth/verify-email").param("token", token)).andExpect(status().isOk());
        assertThat(body(call(get("/api/me"), session)).get("email_verified").asBoolean()).isTrue();
    }

    @Test
    void registerRejectsBadInput() throws Exception {
        JsonNode dup = body(mvc.perform(withJson(post("/api/auth/register"), Map.of(
                "email", "audience@demo.tw", "password", "secret123", "display_name", "x", "role", "audience")))
                .andExpect(status().isConflict()));
        assertThat(dup.get("detail").asText()).isEqualTo("這個 Email 已經註冊過。要用同一個帳號加開身分，請輸入原本的密碼");

        JsonNode shortPw = body(mvc.perform(withJson(post("/api/auth/register"), Map.of(
                "email", "a@b.tw", "password", "123", "display_name", "x", "role", "audience")))
                .andExpect(status().isBadRequest()));
        assertThat(shortPw.get("detail").asText()).isEqualTo("密碼至少 8 個字元");

        mvc.perform(withJson(post("/api/auth/register"), Map.of(
                "email", "boss@b.tw", "password", "secret123", "display_name", "x", "role", "admin")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void logoutEndsSession() throws Exception {
        MockHttpSession session = loginAudience();
        call(post("/api/auth/logout").with(csrf()), session).andExpect(status().isNoContent());
        mvc.perform(get("/api/me").session(session)).andExpect(status().isUnauthorized());
    }

    // ---------- 個人資料 ----------

    @Test
    void updateProfile() throws Exception {
        MockHttpSession session = loginAudience();
        JsonNode me = body(call(withJson(put("/api/me"), Map.of(
                "display_name", "改名後", "phone", "", "district", "信義區", "favorite_genre", "jazz")), session)
                .andExpect(status().isOk()));
        assertThat(me.get("display_name").asText()).isEqualTo("改名後");
        assertThat(me.get("phone").isNull()).isTrue(); // 空字串 = 清除
        assertThat(me.get("district").asText()).isEqualTo("信義區");

        call(withJson(put("/api/me"), Map.of("display_name", "x", "phone", "abc")), session)
                .andExpect(status().isBadRequest());
    }

    @Test
    void changePassword() throws Exception {
        MockHttpSession session = loginAudience();
        JsonNode err = body(call(withJson(put("/api/me/password"),
                Map.of("current_password", "wrong", "new_password", "newpass123")), session)
                .andExpect(status().isBadRequest()));
        assertThat(err.get("detail").asText()).isEqualTo("目前的密碼不正確");

        call(withJson(put("/api/me/password"),
                Map.of("current_password", DemoData.PASSWORD, "new_password", "newpass123")), session)
                .andExpect(status().isNoContent());
        login("audience@demo.tw", "newpass123"); // 新密碼可以登入
        mvc.perform(withJson(post("/api/auth/login"), Map.of("email", "audience@demo.tw", "password", DemoData.PASSWORD)))
                .andExpect(status().isUnauthorized()); // 舊密碼不行
    }

    // ---------- 我的追蹤 ----------

    @Test
    void followAndUnfollow() throws Exception {
        MockHttpSession session = loginAudience();
        // 示範資料裡觀眾已追蹤 霧島樂隊 與 jazz
        assertThat(body(call(get("/api/me/follows"), session).andExpect(status().isOk()))).hasSize(2);

        int venueId = events.findAll().get(0).getVenue().getId();
        JsonNode created = body(call(withJson(post("/api/me/follows"),
                Map.of("target_type", "venue", "venue_id", venueId)), session).andExpect(status().isCreated()));
        assertThat(created.at("/venue/id").asInt()).isEqualTo(venueId);

        call(withJson(post("/api/me/follows"), Map.of("target_type", "venue", "venue_id", venueId)), session)
                .andExpect(status().isConflict()); // 重複追蹤
        call(withJson(post("/api/me/follows"), Map.of("target_type", "genre", "genre", "jazz")), session)
                .andExpect(status().isConflict());
        call(withJson(post("/api/me/follows"), Map.of("target_type", "performer", "performer_id", 999999)), session)
                .andExpect(status().isNotFound());

        call(delete("/api/me/follows/" + created.get("id").asInt()).with(csrf()), session).andExpect(status().isNoContent());
        assertThat(body(call(get("/api/me/follows"), session))).hasSize(2);
    }

    @Test
    void cannotTouchOthersFollows() throws Exception {
        int audienceFollowId = body(call(get("/api/me/follows"), loginAudience())).get(0).get("id").asInt();
        MockHttpSession band = login("band@demo.tw", DemoData.PASSWORD);
        call(delete("/api/me/follows/" + audienceFollowId).with(csrf()), band).andExpect(status().isNotFound());
    }

    // ---------- 我的通知 ----------

    @Test
    void notificationsAreMineOnly() throws Exception {
        User audience = users.findByEmail("audience@demo.tw").orElseThrow();
        Event event = events.findAll().get(0);
        Notification n = notifications.save(new Notification(audience, event, "霧島樂隊 有新演出"));
        Notification orderNotification = notifications.save(new Notification(audience, "周邊訂單 #99 已成功建立"));

        MockHttpSession session = loginAudience();
        JsonNode list = body(call(get("/api/me/notifications"), session).andExpect(status().isOk()));
        assertThat(list).hasSize(2);
        assertThat(list.findValuesAsText("message")).contains("周邊訂單 #99 已成功建立");
        assertThat(list.findValues("event_id")).anySatisfy(eventId -> assertThat(eventId.isNull()).isTrue());

        // 別人不能把我的通知標成已讀
        call(post("/api/me/notifications/" + n.getId() + "/read").with(csrf()), login("band@demo.tw", DemoData.PASSWORD))
                .andExpect(status().isNotFound());

        JsonNode read = body(call(post("/api/me/notifications/" + n.getId() + "/read").with(csrf()), session)
                .andExpect(status().isOk()));
        assertThat(read.get("is_read").asBoolean()).isTrue();
        call(post("/api/me/notifications/" + orderNotification.getId() + "/read").with(csrf()), session)
                .andExpect(status().isOk());
        assertThat(body(call(get("/api/me/notifications?unread_only=true"), session))).isEmpty();
    }

    // ---------- 一個帳號多個身分 ----------

    private ResultActions register(String email, String password, String role) throws Exception {
        return mvc.perform(withJson(post("/api/auth/register"),
                Map.of("email", email, "password", password, "display_name", "雙身分", "role", role)));
    }

    @Test
    void registerSameEmailWithPasswordAddsRole() throws Exception {
        register("both@example.com", "secret123", "audience").andExpect(status().isCreated());

        // 同 Email、同密碼、不同身分 → 原帳號加開身分，並直接以新身分登入
        ResultActions again = register("Both@Example.com", "secret123", "performer").andExpect(status().isCreated());
        MockHttpSession session = (MockHttpSession) again.andReturn().getRequest().getSession(false);
        JsonNode me = body(call(get("/api/me"), session).andExpect(status().isOk()));
        assertThat(me.get("role").asText()).isEqualTo("performer");
        assertThat(me.get("roles")).extracting(JsonNode::asText).containsExactly("audience", "performer");
        assertThat(users.findAll().stream().filter(u -> u.getEmail().equals("both@example.com"))).hasSize(1);

        // 已經有的身分不能再註冊一次
        JsonNode dup = body(register("both@example.com", "secret123", "performer").andExpect(status().isConflict()));
        assertThat(dup.get("detail").asText()).isEqualTo("這個帳號已經有這個身分了，請直接登入");
    }

    @Test
    void addAndSwitchRolesChangesPermissions() throws Exception {
        MockHttpSession session = loginAudience();
        call(get("/api/me/performer"), session).andExpect(status().isForbidden());

        // 沒有的身分不能切換
        call(withJson(post("/api/me/active-role"), Map.of("role", "performer")), session).andExpect(status().isForbidden());

        // 加開表演者 → 自動切換過去，權限立刻生效（還沒建表演者資料所以是 404，不再是 403）
        JsonNode added = body(call(withJson(post("/api/me/roles"), Map.of("role", "performer")), session)
                .andExpect(status().isCreated()));
        assertThat(added.get("role").asText()).isEqualTo("performer");
        assertThat(added.get("roles")).extracting(JsonNode::asText).containsExactly("audience", "performer");
        call(get("/api/me/performer"), session).andExpect(status().isNotFound());

        // 切回觀眾，表演者功能又不能用
        JsonNode back = body(call(withJson(post("/api/me/active-role"), Map.of("role", "audience")), session)
                .andExpect(status().isOk()));
        assertThat(back.get("role").asText()).isEqualTo("audience");
        call(get("/api/me/performer"), session).andExpect(status().isForbidden());

        // 重複加開、加開管理者都不行
        call(withJson(post("/api/me/roles"), Map.of("role", "performer")), session).andExpect(status().isConflict());
        call(withJson(post("/api/me/roles"), Map.of("role", "admin")), session).andExpect(status().isBadRequest());
        call(get("/api/admin/venue-claims"), session).andExpect(status().isForbidden());
    }

    // ---------- 忘記密碼 ----------

    @Test
    void forgotPasswordResetsWithOneTimeLink() throws Exception {
        // 有沒有註冊都回一樣的訊息（不透露 Email 有沒有帳號），而且不用登入
        JsonNode known = body(call(withJson(post("/api/auth/forgot-password"), Map.of("email", "audience@demo.tw")), null)
                .andExpect(status().isOk()));
        JsonNode unknown = body(call(withJson(post("/api/auth/forgot-password"), Map.of("email", "nobody@demo.tw")), null)
                .andExpect(status().isOk()));
        assertThat(known.get("message").asText()).isEqualTo(unknown.get("message").asText());
        call(withJson(post("/api/auth/forgot-password"), Map.of("email", "not-an-email")), null)
                .andExpect(status().isBadRequest());

        // 資料庫只存雜湊；1 分鐘內不會再產生新連結
        User user = users.findByEmail("audience@demo.tw").orElseThrow();
        assertThat(user.getPasswordResetTokenHash()).hasSize(64);
        assertThat(accountService.requestPasswordReset("audience@demo.tw")).isEmpty();

        // 過了冷卻時間再申請：拿到新連結，舊的失效
        user.setPasswordResetExpiry(java.time.LocalDateTime.now().plusMinutes(28));
        String token = accountService.requestPasswordReset(" Audience@Demo.tw ").orElseThrow();
        assertThat(user.getPasswordResetTokenHash()).isNotEqualTo(token);

        assertThat(body(call(get("/api/auth/reset-password").param("token", token), null)).get("valid").asBoolean()).isTrue();
        assertThat(body(call(get("/api/auth/reset-password").param("token", "wrong"), null)).get("valid").asBoolean()).isFalse();

        // 新密碼太短不行；錯的連結不行
        call(withJson(post("/api/auth/reset-password"), Map.of("token", token, "new_password", "short")), null)
                .andExpect(status().isBadRequest());
        call(withJson(post("/api/auth/reset-password"), Map.of("token", "wrong", "new_password", "brand-new-pass")), null)
                .andExpect(status().isBadRequest());

        call(withJson(post("/api/auth/reset-password"), Map.of("token", token, "new_password", "brand-new-pass")), null)
                .andExpect(status().isOk());
        login("audience@demo.tw", "brand-new-pass");
        mvc.perform(withJson(post("/api/auth/login"), Map.of("email", "audience@demo.tw", "password", DemoData.PASSWORD)))
                .andExpect(status().isUnauthorized());

        // 連結只能用一次
        JsonNode reused = body(call(withJson(post("/api/auth/reset-password"),
                Map.of("token", token, "new_password", "another-pass")), null).andExpect(status().isBadRequest()));
        assertThat(reused.get("detail").asText()).contains("重設連結無效或已過期");
    }

    @Test
    void expiredResetLinkCannotBeUsed() throws Exception {
        String token = accountService.requestPasswordReset("band@demo.tw").orElseThrow();
        users.findByEmail("band@demo.tw").orElseThrow().setPasswordResetExpiry(java.time.LocalDateTime.now().minusSeconds(1));
        assertThat(body(call(get("/api/auth/reset-password").param("token", token), null)).get("valid").asBoolean()).isFalse();
        call(withJson(post("/api/auth/reset-password"), Map.of("token", token, "new_password", "brand-new-pass")), null)
                .andExpect(status().isBadRequest());
        login("band@demo.tw", DemoData.PASSWORD);
    }

    @Test
    void resetPasswordAlsoVerifiesEmail() throws Exception {
        mvc.perform(withJson(post("/api/auth/register"), Map.of(
                "email", "forgetful@example.test", "password", "secret123", "display_name", "健忘的人", "role", "audience")))
                .andExpect(status().isCreated());
        assertThat(users.findByEmail("forgetful@example.test").orElseThrow().isEmailVerified()).isFalse();
        String token = accountService.requestPasswordReset("forgetful@example.test").orElseThrow();
        call(withJson(post("/api/auth/reset-password"), Map.of("token", token, "new_password", "remembered-now")), null)
                .andExpect(status().isOk());
        assertThat(users.findByEmail("forgetful@example.test").orElseThrow().isEmailVerified()).isTrue();
    }
}
