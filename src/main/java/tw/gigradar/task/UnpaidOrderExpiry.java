package tw.gigradar.task;

import java.time.LocalDateTime;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;
import tw.gigradar.service.MatchingService;
import tw.gigradar.service.MerchService;

/**
 * 付款期限檢查，每 30 秒一次：
 * 線上付款的周邊訂單 20 分鐘內沒付款自動取消；場地租借核准後 3 天內（且演出前）沒付場租自動取消；
 * 押金 20 分鐘內沒付就作廢，到期的押金退還。
 */
@Configuration
@EnableScheduling
@Profile("!seed & !crawl & !export-schema")
public class UnpaidOrderExpiry {

    private static final Logger log = LoggerFactory.getLogger(UnpaidOrderExpiry.class);

    private final MerchService merch;
    private final MatchingService matching;
    private final tw.gigradar.service.DepositService deposits;

    public UnpaidOrderExpiry(MerchService merch, MatchingService matching,
                             tw.gigradar.service.DepositService deposits) {
        this.merch = merch;
        this.matching = matching;
        this.deposits = deposits;
    }

    @Scheduled(fixedDelay = 30_000, initialDelay = 30_000)
    public void cancelExpired() {
        int cancelled = merch.cancelExpiredUnpaidOrders(LocalDateTime.now());
        if (cancelled > 0) log.info("[訂單] 自動取消 {} 筆超過付款期限的線上付款訂單", cancelled);
        int rents = matching.cancelExpiredUnpaidRents(LocalDateTime.now());
        if (rents > 0) log.info("[場地租借] 自動取消 {} 筆超過期限未付場租的租借", rents);
        int settled = deposits.settleDue(LocalDateTime.now());
        if (settled > 0) log.info("[押金] 作廢或退還 {} 筆押金", settled);
    }
}
