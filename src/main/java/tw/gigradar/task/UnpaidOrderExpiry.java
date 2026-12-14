package tw.gigradar.task;

import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import tw.gigradar.service.MerchService;

/** 線上付款的訂單要在下單後 20 分鐘內付款，逾時自動取消並補回庫存。每 30 秒檢查一次。 */
@Configuration
@EnableScheduling
@Profile("!seed & !crawl & !export-schema")
public class UnpaidOrderExpiry {

    private static final Logger log = LoggerFactory.getLogger(UnpaidOrderExpiry.class);

    private final MerchService merch;

    public UnpaidOrderExpiry(MerchService merch) {
        this.merch = merch;
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 30_000)
    public void cancelExpired() {
        int cancelled = merch.cancelExpiredUnpaidOrders(LocalDateTime.now());
        if (cancelled > 0) log.info("[訂單] 自動取消 {} 筆超過付款期限的線上付款訂單", cancelled);
    }
}
