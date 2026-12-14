package tw.gigradar.model.enums;

/**
 * 周邊訂單的付款方式：
 * online 線上付款（模擬金流）、on_site 演出現場取貨時付款、cash_on_delivery 寄送時貨到付款。
 */
public enum PaymentMethod {
    online,
    on_site,
    cash_on_delivery
}
