# Gig Radar 演出雷達｜演出資訊整合及場館媒合平台

系統分析與設計 第 7 組（張皓鈞、李宥叡、黃鼎淯、賈茹茵）

技術：Java 21 · Spring Boot 3.5 · Spring Data JPA（Hibernate）· MySQL 8 · 純 HTML/CSS/JS 前端

## 線上版本

**<https://gig-radar-69bt.onrender.com>**（部署在 Render，資料庫為 Render Postgres）

- 登入：<https://gig-radar-69bt.onrender.com/login.html>、註冊：<https://gig-radar-69bt.onrender.com/register.html>
- API 文件：<https://gig-radar-69bt.onrender.com/docs>
- 示範帳號：登入頁的快速登入按鈕（觀眾 / 表演者 / 場地方），密碼皆為 `demo1234`
- `main` 有新的 commit 時會自動重新部署（約 5–8 分鐘）
- 免費方案：閒置 15 分鐘會休眠，第一次打開要等約 1 分鐘喚醒
- 雲端主機抓不到 The Wall 的演出（artists.tw 擋雲端機房 IP），只有 Legacy 與女巫店；本機執行則三間都抓得到

## 快速開始（Windows PowerShell）

需要先裝好 **JDK 21**。Maven 不用另外裝，專案附了 Maven Wrapper（`mvnw.cmd`），第一次執行會自動下載。

```powershell
# 1. 準備 MySQL（擇一）
docker compose up -d               # A. 用 Docker（要先開 Docker Desktop）
# B. 自己的 MySQL：執行下面的 SQL 建資料庫與帳號
#    CREATE DATABASE gig_radar CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci;
#    CREATE USER 'gigradar'@'localhost' IDENTIFIED BY 'gigradar';
#    GRANT ALL ON gig_radar.* TO 'gigradar'@'localhost';

copy .env.example .env             # 帳密不同的話改 .env；沒有 MySQL 也可以照 .env 裡的說明改用 H2

# 2. 建表 + 放示範資料（會清空資料庫）
.\mvnw spring-boot:run "-Dspring-boot.run.arguments=seed"

# 3. 跑一次範例爬蟲（會合併重複演出、對樂團別名、通知追蹤者）
.\mvnw spring-boot:run "-Dspring-boot.run.arguments=crawl"

# 4. 啟動網站（停止：在同一個視窗按 Ctrl+C）
.\mvnw spring-boot:run
```

macOS / Linux 把 `.\mvnw` 換成 `./mvnw`、`copy` 換成 `cp`。

- 前端：<http://127.0.0.1:8000/>（演出查詢）、<http://127.0.0.1:8000/slots.html>（場地空檔）
- API 文件（可直接在網頁上試打）：<http://127.0.0.1:8000/docs>
- 登入：<http://127.0.0.1:8000/login.html>、註冊：<http://127.0.0.1:8000/register.html>（每個 Email 固定一種角色；不同角色請使用不同 Email）。示範帳號密碼皆為 `demo1234`；導覽列的示範帳號按鈕會登入不同帳號：

  | 帳號 | 角色 | 可以示範 |
  |---|---|---|
  | `audience@demo.tw` | 觀眾 | 共用導覽列通知、追蹤、個人資料、周邊訂單（已有一筆付款完成，取貨碼 `DEMO2345`）；現場取貨或模擬寄送 |
  | `band@demo.tw` | 表演者（霧島樂隊） | 表演者工作台：演出、公開個人頁與動態、周邊商品與訂單、取貨核銷、模擬配送 |
  | `venue@demo.tw` | 場地方（北岸 Live House） | 場地後台：上架空檔、確認 / 婉拒申請（已有一筆霧島的申請等確認） |
  | `venue2@demo.tw` | 場地方（公館地下室，審核中） | 認領還沒通過，不能上架空檔 → 管理者核准後就可以 |
  | `admin@demo.tw` | 平台管理者 | 管理後台：場館認領審核、抽成規則、月營運報表 |

- 完整流程示範：`venue@demo.tw` 確認申請 → 自動建立演出、`audience@demo.tw` 收到通知 → `band@demo.tw` 付場租 → `admin@demo.tw` 月報表看到平台收入
- 在 /docs 試需要登入的 API：先在同一個瀏覽器登入網站，再回 /docs 按 Try it out

測試不需要 MySQL（用 H2 記憶體資料庫）：`.\mvnw test`

用 IntelliJ IDEA / VS Code 開啟：直接開專案資料夾，IDE 會讀 `pom.xml`；執行 `GigRadarApplication` 的 `main` 就是啟動網站。

## 專案結構（對應期中報告 DFD）

```
src/main/java/tw/gigradar/
  GigRadarApplication.java   程式進入點；第一個參數是 seed / crawl / export-schema 時改跑該工作
  model/                     資料表（JPA Entity），依 D1–D7 分檔（見 docs/ERD.md）
    enums/                   狀態欄位的列舉值
  repository/                資料存取（Spring Data，大多只要宣告方法名稱）
  dto/                       API 回傳格式（決定哪些欄位給外面看）
  web/
    EventController          2.1 查詢演出                    ✅
    AuthController           註冊 / 登入（登出由 SecurityConfig 處理）✅
    MeController             個人資料、改密碼、2.2 追蹤、跨身分通知 ✅
    ClaimController          建立表演者資料、場館認領與管理者審核 ✅
    MatchingController       3.0 檔期與媒合（3.1–3.5）        ✅
    MerchController          4.0 周邊預購（4.1–4.3）          ✅
    BillingController        5.0 抽成、模擬付款、付費曝光、月報表 ✅
    CatalogController        場館 / 表演者 / 地區 / 類型下拉選單、表演者近期演出
    EventSpecs               動態查詢條件（有填才加進 WHERE）
  security/                  Spring Security 設定：Session 登入、CSRF、哪些 API 要登入 / 限管理者
  service/
    AccountService           註冊、個人資料、改密碼
    FollowService            2.2 追蹤 / 取消、2.3 我的通知、標為已讀
    ClaimService             建立表演者資料、場館認領與管理者審核
    MatchingService          3.1 上架空檔、3.3 申請、3.4 確認、3.5 建立演出並通知
    MerchService             商品規格與圖片、現場取貨／模擬寄送、訂單與配送狀態
    Guard                    角色與擁有權檢查（這個人能不能動這筆資料）
    DedupService             1.3 去重（日期＋場館＋開演時間）與別名比對
    NotifyService            新演出、周邊下單、付款、配送與取貨通知
    BillingService           5.1 抽成、5.2 付費曝光、5.3 模擬金流、5.4 月報表
    NameNormalizer           名稱正規化（全半形、大小寫、空白）
    PasswordHasher           密碼雜湊（PBKDF2）
  crawler/
    RawEvent / Source        統一格式 + 來源介面
    CrawlerPipeline          1.1 擷取 → 1.2 整理格式 → 1.3 比對寫入，含抓取筆數異常偵測
    sources/                 每個來源一個 class；SampleJsonSource 是不連網的範例
  task/                      seed 示範資料、crawl 爬蟲、export-schema 產生 db/schema.sql
src/main/resources/
  application.properties     設定（資料庫帳密從 .env 讀）
  application-*.properties   各工作（seed / crawl / export-schema）專用設定
  static/                    前端：index（演出）、slots（空檔）、merch（周邊商店）、login、account（我的帳號）、
                             performers / performer-public（表演者探索、公開個人頁與動態）、performer（工作台）、
                             performer-profile（公開檔案設定）、venue / admin、app.js、style.css
  crawler/sample_events.json 範例爬蟲資料
src/test/java/               JUnit 測試
db/schema.sql                MySQL DDL（自動產生，交 ERD 作業可附）
docs/ERD.md                  ERD（Mermaid，GitHub 上直接顯示圖）與設計決定
```

每個 Service 檔案最上面的註解寫了該模組的流程與規則，報告時可以對照 DFD 說明。

## 改資料表的流程

1. 改 `model/` 裡的 class
2. `.\mvnw spring-boot:run "-Dspring-boot.run.arguments=export-schema"` 更新 `db/schema.sql`
3. 同步更新 `docs/ERD.md`
4. 開發階段可直接跑 `seed` 重建；舊資料庫的周邊通知結構會在啟動時自動相容。

## 新增爬蟲來源（期中後第 2 週 PoC）

1. 複製 `crawler/sources/SampleJsonSource.java` → `crawler/sources/<來源名>Source.java`，改 `moduleName()`
2. `fetch()` 裡改成抓網頁（建議在 `pom.xml` 加 `jsoup`），輸出 `RawEvent` 清單；只擷取事實欄位並附 `sourceUrl`
3. 在 `crawl_sources` 新增一筆（`module` 填 `moduleName()`、`expected_min_count` 填正常情況下至少會抓到幾筆）
4. `.\mvnw spring-boot:run "-Dspring-boot.run.arguments=crawl <來源名>"`
   爬到不認得的場館會被跳過並列出來 → 在 `venue_aliases` 加對應名稱即可

## 下一步（雛型開發 I）

核心流程：**空檔上架 → 媒合 → 演出上架 → 通知追蹤者 → 周邊現場取貨或模擬寄送**

- [x] 登入 / 註冊、個人資料
- [x] 3.1 / 3.3 / 3.4 / 3.5 媒合流程（成交時建立 Event 並呼叫 `NotifyService.notifyFollowers`）
- [x] 2.2 新增 / 取消追蹤、2.3 新演出通知；周邊訂單／付款／到貨通知集中在共用導覽列鈴鐺
- [x] 表演者社群個人頁：頭像與封面、演出／近況動態、追蹤、按讚及留言；爬蟲資料僅提供追蹤
- [x] 周邊相簿圖片上傳、尺寸／顏色價格規格、選規格與數量預購、現場取貨或模擬宅配／超商配送及訂單追蹤
- 商品相片會保存在 `uploads/product-images`；部署時可用 `PRODUCT_IMAGES_DIR` 指定持久化磁碟路徑。
- [x] 5.1 成交時寫入 transactions 抽成；5.2 付費曝光；5.3 模擬付款；5.4 月報表
- [x] 場館認領與管理者審核
- [ ] 第一個真實爬蟲來源 PoC
