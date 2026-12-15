package tw.gigradar;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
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
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

/**
 * 多人同時搶購同一件限量商品，不能超賣。
 * 這裡要真的送出交易讓別的執行緒看得到，所以不加 @Transactional，改用一個獨立的記憶體資料庫，
 * 留下的資料不會影響其他測試。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:stockconcurrency;MODE=MySQL;DB_CLOSE_DELAY=-1")
class StockConcurrencyTest {

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    @Test
    void concurrentOrdersNeverOversell() throws Exception {
        int stock = 3;
        int buyers = 10;

        MockHttpSession seller = register("stock-seller@example.test", "performer");
        int performerId = send(seller, "/api/me/performer", Map.of("name", "搶購測試樂團", "genre", "indie")).get("id").asInt();
        int productId = send(seller, "/api/performers/" + performerId + "/products",
                Map.of("name", "限量 T-shirt", "price", 500, "stock", stock)).get("id").asInt();

        List<MockHttpSession> sessions = new ArrayList<>();
        for (int i = 0; i < buyers; i++) {
            sessions.add(register("stock-buyer-" + i + "@example.test", "audience"));
        }
        Map<String, Object> order = Map.of(
                "fulfillment", "shipping", "delivery_method", "home_delivery",
                "recipient_name", "測試", "recipient_phone", "0912345678", "shipping_address", "台北市測試路1號",
                "payment_method", "cash_on_delivery",
                "items", List.of(Map.of("product_id", productId, "quantity", 1)));
        String body = json.writeValueAsString(order);

        CountDownLatch start = new CountDownLatch(1);
        ExecutorService pool = Executors.newFixedThreadPool(buyers);
        List<Future<Integer>> results = new ArrayList<>();
        for (MockHttpSession buyer : sessions) {
            results.add(pool.submit(() -> {
                start.await();
                return mvc.perform(post("/api/orders").session(buyer).with(csrf())
                                .contentType(MediaType.APPLICATION_JSON).content(body))
                        .andReturn().getResponse().getStatus();
            }));
        }
        start.countDown(); // 大家同時按下單
        List<Integer> codes = new ArrayList<>();
        for (Future<Integer> f : results) codes.add(f.get());
        pool.shutdown();

        assertThat(codes.stream().filter(c -> c == 201).count()).as("status codes %s", codes).isEqualTo(stock);
        assertThat(codes).filteredOn(c -> c != 201).containsOnly(409); // 其他人收到「庫存不足」
        JsonNode products = json.readTree(mvc.perform(get("/api/performers/" + performerId + "/products"))
                .andReturn().getResponse().getContentAsString());
        assertThat(products.get(0).get("stock").asInt()).isZero();
        JsonNode sales = json.readTree(mvc.perform(get("/api/me/merch/sales").session(seller))
                .andReturn().getResponse().getContentAsString());
        assertThat(sales.get("order_count").asInt()).isEqualTo(stock); // 賣家那邊也只看到 3 張訂單
    }

    private MockHttpSession register(String email, String role) throws Exception {
        MvcResult r = mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).with(csrf())
                        .content(json.writeValueAsString(Map.of("email", email, "password", "password123",
                                "display_name", "測試", "role", role))))
                .andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        return (MockHttpSession) r.getRequest().getSession(false);
    }

    private JsonNode send(MockHttpSession who, String url, Object body) throws Exception {
        MvcResult r = mvc.perform(post(url).session(who).with(csrf())
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andReturn();
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
        return json.readTree(r.getResponse().getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
    }
}
