# Gig Radar 演出雷達｜ERD

由期中報告的 DFD 七個資料儲存（D1–D7）展開成 25 張資料表。
完整欄位定義以 `src/main/java/tw/gigradar/model/` 為準，`db/schema.sql` 由 `.\mvnw spring-boot:run "-Dspring-boot.run.arguments=export-schema"` 自動產生。

## 資料儲存 → 資料表對照

| DFD 資料儲存 | 資料表 | 對應處理程序 |
|---|---|---|
| D1 會員資料 | `users`、`performers`、`performer_aliases`、`venues`、`venue_aliases` | 全部；場館認領由管理者審核 |
| D2 演出資訊 | `events`、`event_performers`、`crawl_sources`、`crawl_runs` | 1.1–1.3 寫入、2.1 查詢、3.5 建立 |
| D3 場地檔期 | `venue_slots` | 3.1 上架空檔、3.2 查詢、3.4 更新狀態 |
| D4 媒合紀錄 | `match_requests` | 3.3 受理、3.4 確認、5.1 讀取成交場租 |
| D5 追蹤、社群互動與通知 | `follows`、`notifications`、`performer_posts`、`performer_post_likes`、`performer_post_comments` | 2.2 設定追蹤、表演者動態互動、2.3 通知 |
| D6 商品與訂單 | `products`、`orders`、`order_items` | 4.1–4.3、5.1 讀取訂單金額 |
| D7 交易紀錄 | `transactions`、`commission_rules`、`promotions` | 5.1–5.4 |

## ERD

```mermaid
erDiagram
    users ||--o| performers : "認領"
    users ||--o{ venues : "認領 (owner)"
    performers ||--o{ performer_aliases : "別名"
    performers ||--o{ performer_social_links : "社群連結"
    venues ||--o{ venue_aliases : "別名"

    venues ||--o{ events : "舉辦"
    events }o--o{ performers : "event_performers"
    crawl_sources ||--o{ events : "來源"
    crawl_sources ||--o{ crawl_runs : "抓取紀錄"

    venues ||--o{ venue_slots : "檔期"
    venue_slots |o--o| events : "媒合後建立"
    venue_slots ||--o{ match_requests : "申請"
    performers ||--o{ match_requests : "提出"

    users ||--o{ follows : "追蹤"
    performers |o--o{ follows : ""
    venues |o--o{ follows : ""
    performers ||--o{ performer_posts : "發布動態"
    performer_posts ||--o{ performer_post_likes : "按讚"
    performer_posts ||--o{ performer_post_comments : "留言"
    users ||--o{ performer_post_likes : "按讚者"
    users ||--o{ performer_post_comments : "留言者"
    users ||--o{ notifications : "收到"
    events |o--o{ notifications : "演出通知（訂單通知可無）"

    performers ||--o{ products : "上架"
    products ||--o{ product_images : "照片"
    products ||--o{ product_options : "規格"
    users ||--o{ orders : "預購"
    performers ||--o{ orders : "賣方"
    events |o--o{ orders : "取貨場次"
    orders ||--|{ order_items : "明細"
    products ||--o{ order_items : ""

    performers ||--o{ promotions : "購買曝光"
    match_requests |o--o{ transactions : "媒合抽成"
    orders |o--o{ transactions : "周邊抽成"
    promotions |o--o{ transactions : "曝光費"
    users |o--o{ commission_rules : "設定"

    users {
        int id PK
        string email UK
        string password_hash
        string display_name
        enum role "audience/performer/venue/admin, 每個帳號單一角色"
        string phone "選填"
        string district "選填, 所在地區"
        string favorite_genre "選填, 喜好風格"
        datetime updated_at
    }
    performers {
        int id PK
        int user_id FK "nullable, 未認領為空"
        string name UK
        string genre
        string bio
        string avatar_url
        string cover_url
        string social_url "主要社群連結"
    }
    performer_social_links {
        int performer_id FK
        int link_order
        string social_url
    }
    venues {
        int id PK
        string name UK
        string district "例: 大安區"
        int owner_user_id FK
        enum claim_status "unclaimed/pending/approved/rejected"
    }
    events {
        int id PK
        int venue_id FK
        date event_date
        time start_time
        string genre
        string ticket_url "導回售票網站"
        enum source_type "crawler/performer/match"
        string source_url
        datetime updated_at "最後更新時間"
    }
    venue_slots {
        int id PK
        int venue_id FK
        date slot_date
        time start_time
        decimal rent
        decimal last_minute_rent "即期優惠"
        datetime apply_deadline
        bool allow_co_performance "共演招募"
        enum status "open/booked/closed"
        int event_id FK
    }
    match_requests {
        int id PK
        int slot_id FK
        int performer_id FK
        enum status "pending/accepted/rejected/cancelled"
        decimal final_rent "成交場租"
    }
    follows {
        int id PK
        int user_id FK
        enum target_type "performer/venue/genre"
        int performer_id FK
        int venue_id FK
        string genre
    }
    performer_posts {
        int id PK
        int performer_id FK
        string content
        datetime created_at
    }
    performer_post_likes {
        int id PK
        int post_id FK
        int user_id FK
        datetime created_at
    }
    performer_post_comments {
        int id PK
        int post_id FK
        int user_id FK
        string content
        datetime created_at
    }
    products {
        int id PK
        int performer_id FK
        decimal price
        int stock
    }
    product_images {
        int product_id FK
        int image_order
        string image_url
    }
    product_options {
        int id PK
        int product_id FK
        string name "尺寸／顏色等"
        decimal price
        int stock
        bool active
    }
    orders {
        int id PK
        int user_id FK
        int event_id FK "現場取貨時使用"
        enum fulfillment "pickup/shipping"
        enum delivery_method "宅配/超商"
        enum store_provider "超商品牌"
        decimal shipping_fee
        string recipient_name
        string recipient_phone
        string shipping_address
        string store_name "超商門市名稱"
        string store_address "舊訂單相容欄位"
        enum shipping_status
        enum status
        string pickup_code UK "取貨憑證"
    }
    order_items {
        int id PK
        int order_id FK
        int product_id FK
        int product_option_id "選項識別快照"
        string option_name "下單時規格快照"
        int quantity
        decimal unit_price "下單時價格快照"
    }
    transactions {
        int id PK
        enum txn_type "match/merch/promotion"
        decimal gross_amount
        decimal commission_amount
        enum payment_status
    }
```

## 幾個設計決定（報告時可以講）

1. **演出去重**：`events` 上有 `UNIQUE(venue_id, event_date, start_time)`，對應提案書「日期＋場館＋開演時間」規則。爬蟲沒抓到開演時間時，MySQL 的 UNIQUE 不會擋 NULL，所以 `DedupService.findDuplicateEvent()` 在程式裡再比一次。
2. **別名表**：`performer_aliases` 與 `venue_aliases` 處理「樂團名稱不一致」與「場館名稱對應」兩個爬蟲難點。
3. **場館兩階段**：爬蟲先建立 `claim_status = unclaimed` 的場館；場地方認領後經管理者審核變成 `approved`，才能管理 `venue_slots`。
4. **共演**：不另開資料表，`venue_slots.allow_co_performance` + `max_performers` 允許多組表演者申請同一空檔，成交場租平分寫在各自的 `match_requests.final_rent`。
5. **抽成規則有歷史**：`commission_rules` 以 `effective_from` 保存每次調整，交易時把當下的比例存進 `transactions.commission_rate`，日後改規則不影響舊帳。
6. **模擬配送與付款**：現場取貨可選演出場次；宅配與超商寄送不需演出場次，使用展示用固定運費（宅配 NT$80、超商 NT$60）。不串接真實物流或金流，買家使用 `transactions.payment_ref` 的模擬付款，表演者手動更新備貨／寄出／送達狀態。
7. **登入與帳號**：四種角色共用 `users` 一張表，以 `role` 區分權限（Spring Security：`/api/admin/**` 限管理者、`/api/me/**` 需登入）。密碼只存 PBKDF2 雜湊；email 一律存小寫，登入不分大小寫。登入狀態存在伺服器 Session，「我的追蹤 / 通知」一律依登入者查詢，不從網址傳 user_id，避免看到別人的資料。
8. **媒合成交一次寫三個地方**（3.4 → 3.5 → 2.3 → 5.1，同一個交易）：`match_requests.status = accepted` 並寫入 `final_rent`；第一組成交時建立 `events`（`source_type = match`）並記在 `venue_slots.event_id`，共演檔期後面成交的團加進同一場的 `event_performers`；接著通知追蹤者、建立一筆待付款的 `transactions`。檔期額滿（成交組數 = `max_performers`）時改成 `booked`，其餘申請自動婉拒。
9. **付款與交易同一張表**：每筆要付的錢（場租、周邊訂單、曝光費）都是一筆 `transactions`，`gross_amount` 是含模擬運費的訂單金額、`commission_amount` 是其中平台的收入。付款人由交易類型決定（場租與曝光費是表演者、周邊是買家），不另存欄位。周邊訂單付款成功後 `orders.status` 才變成 `paid`、才顯示 `pickup_code`。
10. **擁有權檢查**：網址規則（要登入、限管理者）在 Spring Security；「這筆資料是不是你的」要查資料庫才知道，集中在 `Guard`。查別人的訂單或帳單一律回 404，不透露資料存在。
