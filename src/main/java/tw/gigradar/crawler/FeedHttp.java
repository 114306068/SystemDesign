package tw.gigradar.crawler;

import java.io.IOException;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URI;
import java.nio.charset.StandardCharsets;

/**
 * 抓 JSON 用的簡單 HTTP GET。KKTIX 會送出空名字的 cookie，Jsoup 會因此丟例外，
 * 所以 JSON 來源改用 HttpURLConnection（不處理 cookie）。
 */
final class FeedHttp {

    private FeedHttp() {}

    static String get(String url, String userAgent, int timeoutMs) throws IOException {
        HttpURLConnection conn = (HttpURLConnection) URI.create(url).toURL().openConnection();
        try {
            conn.setInstanceFollowRedirects(true);
            conn.setConnectTimeout(timeoutMs);
            conn.setReadTimeout(timeoutMs);
            conn.setRequestProperty("User-Agent", userAgent);
            conn.setRequestProperty("Accept", "application/json");
            int status = conn.getResponseCode();
            if (status != 200) {
                throw new IOException("HTTP " + status + "：" + url);
            }
            try (InputStream in = conn.getInputStream()) {
                return new String(in.readAllBytes(), StandardCharsets.UTF_8);
            }
        } finally {
            conn.disconnect();
        }
    }
}
