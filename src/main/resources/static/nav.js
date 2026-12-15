/**
 * Gig Radar 角色動態橫欄與頁面分流控制器（對齊 GET /api/me 與 Spring Security CSRF）
 * - 未登入：登入、註冊（login.html / register.html）
 * - 觀眾：演出資訊、周邊預購、我的帳號
 * - 主辦方：演出資訊發布、主辦方資料、場地租借、周邊管理
 * - 場地方：場地租借後台
 */

// 自動將各頁面舊的 /api/auth/me 請求轉向後端真實端點 /api/me
(function patchAuthMeEndpoint() {
  const origFetch = window.fetch.bind(window);
  window.fetch = function (input, init) {
    if (typeof input === "string" && input.startsWith("/api/auth/me")) {
      input = input.replace("/api/auth/me", "/api/me");
    }
    return origFetch(input, init);
  };
})();

(async function initRoleBasedNav() {
  const currentFile = (location.pathname.split("/").pop() || "index.html").toLowerCase();

  let header = document.querySelector("header");
  if (!header) {
    header = document.createElement("header");
    header.innerHTML = `<h1>Gig Radar <span>演出雷達</span></h1><nav></nav>`;
    document.body.prepend(header);
  }
  let nav = header.querySelector("nav");
  if (!nav) {
    nav = document.createElement("nav");
    header.appendChild(nav);
  }

  if (!document.getElementById("gr-nav-style")) {
    const style = document.createElement("style");
    style.id = "gr-nav-style";
    style.textContent = `
      header {
        display: flex;
        justify-content: space-between;
        align-items: center;
        flex-wrap: wrap;
        gap: 0.75rem;
        padding: 0.9rem 1.5rem;
        background: #111827;
        color: #ffffff;
      }
      header h1 {
        margin: 0;
        font-size: 1.2rem;
        color: #ffffff;
      }
      header h1 span {
        font-size: 0.85rem;
        font-weight: 400;
        color: #9ca3af;
        margin-left: 0.4rem;
      }
      header nav {
        display: flex;
        align-items: center;
        flex-wrap: wrap;
        gap: 0.5rem;
      }
      header nav a {
        color: #d1d5db;
        text-decoration: none;
        padding: 0.4rem 0.85rem;
        border-radius: 6px;
        font-size: 0.92rem;
        font-weight: 500;
        transition: background 0.15s, color 0.15s;
      }
      header nav a:hover {
        background: rgba(255, 255, 255, 0.12);
        color: #ffffff;
      }
      header nav a.active {
        background: #ffffff;
        color: #111827;
        font-weight: 700;
      }
      /* 頂端橫欄（深色）裡的角色切換 */
      .gr-role-current { color: #d1d5db; }
      .gr-role-current strong { color: #ffffff; }
      .gr-role-name, .gr-role-label { color: #9ca3af; }
      .gr-role-label { font-size: 0.8rem; }
      .gr-role-btn {
        padding: 0.28rem 0.65rem;
        border-radius: 6px;
        border: 1px solid rgba(255,255,255,0.28);
        background: transparent;
        color: #e5e7eb;
        font-size: 0.8rem;
        font-weight: 500;
        cursor: pointer;
      }
      .gr-role-btn:hover { background: rgba(255,255,255,0.12); color: #ffffff; }
      .gr-role-btn.current { background: #ffffff; border-color: #ffffff; color: #111827; font-weight: 700; cursor: default; }
      .gr-role-btn.unowned { border-style: dashed; color: #9ca3af; }
      .gr-role-btn:disabled { background: transparent; color: #9ca3af; opacity: 0.8; cursor: wait; }
      .gr-logout-btn { border-color: rgba(252,165,165,0.6); color: #fca5a5; }
      .gr-logout-btn:hover { background: rgba(252,165,165,0.15); color: #fecaca; }
      /* 頁面上方的功能分頁列（白底） */
      .gr-feature-tabs a { color: #6b7280; }
      .gr-feature-tabs a:hover { color: #111827; background: #f3f4f6; }
      .gr-feature-tabs a.active { color: #111827; background: #f3f4f6; font-weight: 700; }
      .gr-notifications {
        position: relative;
      }
      .gr-notification-toggle {
        position: relative;
        display: inline-flex;
        align-items: center;
        justify-content: center;
        min-width: 40px;
        min-height: 38px;
        padding: 0.35rem 0.55rem;
        border: 1px solid rgba(255,255,255,0.28);
        border-radius: 8px;
        background: transparent;
        color: #ffffff;
        cursor: pointer;
      }
      .gr-notification-toggle:hover,
      .gr-notification-toggle[aria-expanded="true"] {
        background: rgba(255,255,255,0.12);
      }
      .gr-notification-count {
        position: absolute;
        top: -0.35rem;
        right: -0.35rem;
        min-width: 1.15rem;
        padding: 0.08rem 0.25rem;
        border-radius: 999px;
        background: #dc2626;
        color: #ffffff;
        font-size: 0.68rem;
        font-weight: 700;
        line-height: 1.25rem;
        text-align: center;
      }
      .gr-notification-count[hidden],
      .gr-notification-panel[hidden] {
        display: none;
      }
      .gr-notification-panel {
        position: absolute;
        z-index: 20;
        top: calc(100% + 0.55rem);
        right: 0;
        width: min(360px, calc(100vw - 2rem));
        max-height: min(440px, calc(100vh - 7rem));
        overflow: auto;
        padding: 0.85rem;
        border: 1px solid #e5e7eb;
        border-radius: 10px;
        background: #ffffff;
        color: #111827;
        box-shadow: 0 12px 30px rgba(17,24,39,0.2);
      }
      .gr-notification-heading {
        display: flex;
        justify-content: space-between;
        align-items: center;
        margin-bottom: 0.55rem;
      }
      .gr-notification-list {
        display: grid;
        gap: 0.5rem;
        margin: 0;
        padding: 0;
        list-style: none;
      }
      .gr-notification-item {
        display: flex;
        justify-content: space-between;
        align-items: flex-start;
        gap: 0.65rem;
        padding: 0.65rem;
        border-radius: 8px;
        background: #f9fafb;
        font-size: 0.86rem;
      }
      .gr-notification-item.unread {
        background: #eff6ff;
      }
      .gr-notification-item time {
        display: block;
        margin-top: 0.2rem;
        color: #6b7280;
        font-size: 0.75rem;
      }
      .gr-notification-read {
        flex: 0 0 auto;
        padding: 0.25rem 0.4rem;
        font-size: 0.75rem;
      }
      .gr-notification-status {
        margin: 0.4rem 0;
        color: #6b7280;
        font-size: 0.82rem;
      }
      @media (max-width: 520px) {
        .gr-notification-panel {
          position: fixed;
          top: 4.5rem;
          right: 0.75rem;
        }
      }
    `;
    document.head.appendChild(style);
  }

  function getCsrfToken() {
    const m = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
    return m ? decodeURIComponent(m[1]) : "";
  }

  async function ensureCsrfCookie() {
    let token = getCsrfToken();
    if (!token) {
      await fetch("/api/health?t=" + Date.now(), {
        credentials: "same-origin",
        cache: "no-store"
      }).catch(() => {});
      token = getCsrfToken();
    }
    return token;
  }

  async function postJsonWithCsrf(url, payload) {
    const token = await ensureCsrfCookie();
    const doFetch = (csrfVal) =>
      fetch(url, {
        method: "POST",
        credentials: "same-origin",
        headers: {
          "Content-Type": "application/json",
          ...(csrfVal ? { "X-XSRF-TOKEN": csrfVal } : {})
        },
        ...(payload !== undefined ? { body: JSON.stringify(payload) } : {})
      });

    let res = await doFetch(token);
    if (res.status === 403) {
      const freshToken = getCsrfToken();
      if (freshToken && freshToken !== token) {
        res = await doFetch(freshToken);
      }
    }
    return res;
  }

  function normalizeRole(raw) {
    if (!raw) return "";
    const cleaned = String(raw).replace(/^ROLE_/i, "").trim().toLowerCase();
    return ["audience", "performer", "venue", "admin"].includes(cleaned) ? cleaned : "";
  }

  // 呼叫後端真實個人資料端點 GET /api/me
  async function fetchCurrentUser() {
    try {
      const res = await fetch("/api/me?t=" + Date.now(), {
        credentials: "same-origin",
        cache: "no-store"
      });
      if (!res.ok) return null;
      const data = await res.json();
      if (data && (data.email || data.id || data.role)) {
        return data;
      }
    } catch (_) {}
    return null;
  }

  const me = await fetchCurrentUser();
  const role = me ? normalizeRole(me.role) || "audience" : "guest";

  const ROLE_HOME = {
    guest: "login.html",
    audience: "index.html",
    performer: "performer.html?tab=events",
    venue: "venue.html",
    admin: "admin.html"
  };

  const ALLOWED_PAGES = {
    guest: ["login.html", "register.html", "merch.html", "checkout.html", "artist.html"],
    audience: ["index.html", "merch.html", "checkout.html", "account.html", "artist.html"],
    performer: ["performer.html", "performer-profile.html", "slots.html", "artist.html"],
    venue: ["venue.html", "artist.html"],
    admin: ["admin.html", "performer.html", "slots.html", "venue.html", "index.html", "merch.html", "checkout.html", "account.html", "artist.html"]
  };

  // 頁面分流：未登入只能在 login.html / register.html；已登入若停留在非該角色頁面則自動導向專屬首頁
  const allowed = ALLOWED_PAGES[role] || ALLOWED_PAGES.guest;
  // 重設密碼頁從信裡的連結打開，不管有沒有登入都能用
  if (!allowed.includes(currentFile) && currentFile !== "reset-password.html") {
    location.replace(ROLE_HOME[role] || "login.html");
    return;
  }

  // 各角色專屬上方橫欄選單
  const menus = {
    guest: [
      { href: "artist.html", label: "樂團與主辦方" },
      { href: "merch.html", label: "周邊預購" },
      { href: "login.html", label: "登入" },
      { href: "register.html", label: "註冊" }
    ],
    audience: [
      { href: "index.html", label: "演出資訊" },
      { href: "artist.html", label: "樂團與主辦方" },
      { href: "merch.html", label: "周邊預購" },
      { href: "account.html", label: "我的帳號" }
    ],
    performer: [
      { href: "performer.html?tab=events", label: "演出資訊發布" },
      { href: "performer-profile.html", label: "主辦方資料" },
      { href: "slots.html", label: "場地租借" },
      { href: "performer.html?tab=merch", label: "周邊管理" }
    ],
    venue: [
      { href: "venue.html", label: "場地租借後台" }
    ],
    admin: [
      { href: "admin.html", label: "平台管理後台" }
    ]
  };

  const items = menus[role] || menus.guest;
  const currentTab = new URLSearchParams(location.search).get("tab") || (location.hash === "#merch" ? "merch" : "events");

  const linksHtml = items
    .map((item) => {
      let isActive = false;
      if (role === "performer" && currentFile === "performer.html") {
        isActive = currentTab === "merch"
          ? item.href.includes("tab=merch")
          : item.href.includes("tab=events");
      } else {
        isActive = currentFile === item.href.split("?")[0].split("#")[0].toLowerCase();
      }
      return `<a href="${item.href}"${isActive ? ' class="active"' : ""}>${item.label}</a>`;
    })
    .join("");

  // 已登入：功能分頁放在頁面上方的分頁列，頂端橫欄改放角色切換與通知
  const pageMain = document.querySelector("main") || document.body;
  if (role !== "guest") {
    const tabs = document.createElement("nav");
    tabs.className = "gr-feature-tabs";
    tabs.setAttribute("aria-label", "功能");
    tabs.innerHTML = linksHtml;
    pageMain.prepend(tabs);
    nav.innerHTML = "";
    nav.classList.add("gr-header-tools");
  } else {
    nav.innerHTML = linksHtml;
  }

  if (me) {
    const root = document.createElement("div");
    root.className = "gr-notifications";
    root.innerHTML = `
      <button type="button" class="gr-notification-toggle" id="gr-notification-toggle"
        aria-label="通知" aria-expanded="false" aria-controls="gr-notification-panel" title="通知">
        <span aria-hidden="true">🔔</span>
        <span class="gr-notification-count" id="gr-notification-count" hidden></span>
      </button>
      <section class="gr-notification-panel" id="gr-notification-panel" aria-label="通知" hidden>
        <div class="gr-notification-heading"><strong>通知</strong><span id="gr-notification-total" class="muted"></span></div>
        <p id="gr-notification-status" class="gr-notification-status" role="status"></p>
        <ul id="gr-notification-list" class="gr-notification-list"></ul>
      </section>
    `;
    nav.appendChild(root);

    const toggle = root.querySelector("#gr-notification-toggle");
    const panel = root.querySelector("#gr-notification-panel");
    const count = root.querySelector("#gr-notification-count");
    const total = root.querySelector("#gr-notification-total");
    const status = root.querySelector("#gr-notification-status");
    const list = root.querySelector("#gr-notification-list");

    function setUnreadCount(value) {
      count.textContent = value > 99 ? "99+" : String(value);
      count.hidden = value === 0;
      toggle.setAttribute("aria-label", value ? `通知，${value} 則未讀` : "通知");
    }

    async function getNotifications(unreadOnly = false) {
      const url = unreadOnly ? "/api/me/notifications?unread_only=true" : "/api/me/notifications";
      const response = await fetch(url, { credentials: "same-origin", cache: "no-store" });
      const data = await response.json().catch(() => null);
      if (!response.ok) throw new Error(data?.detail || `載入通知失敗（${response.status}）`);
      return data;
    }

    async function refreshUnreadCount() {
      try {
        const unread = await getNotifications(true);
        setUnreadCount(unread.length);
        if (!panel.hidden) await loadNotificationList();
      } catch (error) {
        console.error(error);
        status.textContent = error.message;
      }
    }

    async function loadNotificationList() {
      status.textContent = "正在載入通知…";
      try {
        const notifications = await getNotifications();
        const unreadCount = notifications.filter((notification) => !notification.is_read).length;
        setUnreadCount(unreadCount);
        total.textContent = unreadCount ? `${unreadCount} 則未讀` : "";
        list.replaceChildren();
        notifications.forEach((notification) => {
          const item = document.createElement("li");
          item.className = `gr-notification-item${notification.is_read ? "" : " unread"}`;
          const content = document.createElement("span");
          content.append(document.createTextNode(notification.message));
          const createdAt = document.createElement("time");
          createdAt.dateTime = notification.created_at;
          createdAt.textContent = new Date(notification.created_at).toLocaleString("zh-TW");
          content.appendChild(createdAt);
          item.appendChild(content);
          if (!notification.is_read) {
            const readButton = document.createElement("button");
            readButton.type = "button";
            readButton.className = "secondary gr-notification-read";
            readButton.dataset.notificationId = notification.id;
            readButton.textContent = "已讀";
            item.appendChild(readButton);
          }
          list.appendChild(item);
        });
        status.textContent = notifications.length ? "" : "目前沒有通知。";
      } catch (error) {
        console.error(error);
        status.textContent = error.message;
      }
    }

    toggle.addEventListener("click", async () => {
      const open = panel.hidden;
      panel.hidden = !open;
      toggle.setAttribute("aria-expanded", String(open));
      if (open) await loadNotificationList();
    });

    list.addEventListener("click", async (event) => {
      const button = event.target.closest("[data-notification-id]");
      if (!button) return;
      button.disabled = true;
      try {
        const response = await postJsonWithCsrf(`/api/me/notifications/${button.dataset.notificationId}/read`);
        const data = await response.json().catch(() => null);
        if (!response.ok) throw new Error(data?.detail || `更新通知失敗（${response.status}）`);
        await loadNotificationList();
      } catch (error) {
        console.error(error);
        status.textContent = error.message;
        button.disabled = false;
      }
    });

    document.addEventListener("click", (event) => {
      if (!root.contains(event.target)) {
        panel.hidden = true;
        toggle.setAttribute("aria-expanded", "false");
      }
    });
    document.addEventListener("keydown", (event) => {
      if (event.key === "Escape" && !panel.hidden) {
        panel.hidden = true;
        toggle.setAttribute("aria-expanded", "false");
        toggle.focus();
      }
    });
    window.addEventListener("gr:notifications-changed", refreshUnreadCount);
    refreshUnreadCount();
    window.setInterval(refreshUnreadCount, 60_000);
  }

  // 主辦方在 performer.html 依上方橫欄分頁切換顯示區塊（演出資訊發布 vs 周邊管理）
  if (role === "performer" && currentFile === "performer.html") {
    const applyPerformerTabView = () => {
      // performer.html 已經用 #tab-events-view / #tab-merch-view 自己切換分頁，不用再依標題猜
      if (document.getElementById("tab-merch-view")) return;
      const panels = Array.from(document.querySelectorAll("main .panel, main section"));
      if (panels.length < 2) return;

      panels.forEach((panel) => {
        const headingText = (panel.querySelector("h2, h3")?.textContent || "").trim();
        const isMerchSection = /周邊|商品|訂單|規格|照片|取貨|銷售/.test(headingText);
        if (currentTab === "merch") {
          panel.style.display = isMerchSection ? "" : "none";
        } else {
          panel.style.display = isMerchSection ? "none" : "";
        }
      });
    };

    if (document.readyState === "loading") {
      window.addEventListener("DOMContentLoaded", applyPerformerTabView);
    } else {
      applyPerformerTabView();
    }
  }

  function escapeAttr(value) {
    return String(value ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
  }

  const ROLE_LABELS = {
    guest: "未登入",
    audience: "🎧 觀眾",
    performer: "🎸 主辦方",
    venue: "🏛️ 場地方",
    admin: "🛡️ 管理者"
  };

  const QUICK_ROLES = [
    { role: "audience", email: "audience@demo.tw", displayName: "示範觀眾", label: "🎧 觀眾", home: "index.html" },
    { role: "performer", email: "band@demo.tw", displayName: "示範主辦方", label: "🎸 主辦方", home: "performer.html?tab=events" },
    { role: "venue", email: "venue@demo.tw", displayName: "The Wall 場地方", label: "🏛️ 場地方", home: "venue.html" }
  ];

  async function quickSwitchAccount(target) {
    try {
      // 先嘗試直接登入該角色帳號（AuthController.signIn 會自動覆蓋 Session 並輪替 ID）
      let res = await postJsonWithCsrf("/api/auth/login", {
        email: target.email,
        password: "demo1234"
      });

      // 若資料庫尚無此示範帳號，呼叫 /api/auth/register（後端註冊成功即自動登入）
      if (!res.ok) {
        res = await postJsonWithCsrf("/api/auth/register", {
          email: target.email,
          password: "demo1234",
          display_name: target.displayName,
          role: target.role
        });
      }

      if (res.ok) {
        location.href = target.home;
      } else {
        const errData = await res.json().catch(() => ({}));
        alert("切換角色失敗：" + (errData.detail || errData.message || `HTTP ${res.status}`));
        location.href = "login.html";
      }
    } catch (err) {
      alert("切換角色連線錯誤：" + err.message);
      location.href = "login.html";
    }
  }

  // 已登入時在頂端橫欄顯示目前角色與一鍵切換
  if (role !== "guest") {
    const bar = document.createElement("div");
    bar.className = "gr-role-bar";

    const displayName = me?.display_name || me?.name || me?.email || "";
    // 一鍵切換會登入共用的 @demo.tw 示範帳號，只在示範帳號登入時提供，避免把自己註冊的帳號登出
    const isDemoAccount = /@demo\.tw$/i.test(String(me?.email || "").trim());
    const switchButtonsHtml = !isDemoAccount ? "" : QUICK_ROLES.map((r) => {
      const isCurrent = role === r.role;
      return `<button type="button" class="nav-role-switch-btn gr-role-btn${isCurrent ? " current" : ""}" data-role="${r.role}">${r.label}</button>`;
    }).join("");

    // 自己註冊的帳號：可以切換到已擁有的身分，或加開還沒有的身分（同一組 Email / 密碼）
    const SELF_ROLES = ["audience", "performer", "venue"];
    const ownedRoles = (Array.isArray(me?.roles) ? me.roles : [me?.role]).map(normalizeRole).filter(Boolean);
    // 管理者身分不能自己加開（由 ADMIN_EMAILS 指定），有的話才顯示切換按鈕
    const roleButtons = ownedRoles.includes("admin") ? [...SELF_ROLES, "admin"] : SELF_ROLES;
    const ownRoleButtonsHtml = isDemoAccount ? "" : roleButtons.map((r) => {
      const owned = ownedRoles.includes(r);
      const isCurrent = role === r;
      const label = owned ? ROLE_LABELS[r] : "＋" + ROLE_LABELS[r].replace(/^\S+\s/, "");
      return `<button type="button" class="nav-own-role-btn gr-role-btn${isCurrent ? " current" : ""}${owned ? "" : " unowned"}" data-role="${r}" data-owned="${owned}" title="${
        owned ? (isCurrent ? "目前身分" : "切換成這個身分") : "為這個帳號加開這個身分"
      }">${label}</button>`;
    }).join("");

    bar.innerHTML = `
      <span class="gr-role-current" title="${displayName ? escapeAttr(displayName) : ""}">目前角色：<strong>${ROLE_LABELS[role] || role}</strong>${displayName ? `<span class="gr-role-name">（${escapeAttr(displayName)}）</span>` : ""}</span>
      <span class="gr-role-buttons">
        ${switchButtonsHtml ? `<span class="gr-role-label">切換角色：</span>${switchButtonsHtml}` : ""}
        ${ownRoleButtonsHtml ? `<span class="gr-role-label">我的身分：</span>${ownRoleButtonsHtml}` : ""}
        <button type="button" id="nav-logout-btn" class="gr-role-btn gr-logout-btn">登出</button>
      </span>
    `;
    nav.prepend(bar);

    bar.querySelectorAll(".nav-role-switch-btn").forEach((btn) => {
      btn.addEventListener("click", () => {
        const target = QUICK_ROLES.find((r) => r.role === btn.dataset.role);
        if (target && target.role !== role) {
          btn.disabled = true;
          btn.textContent = "切換中…";
          quickSwitchAccount(target);
        }
      });
    });

    bar.querySelectorAll(".nav-own-role-btn").forEach((btn) => {
      btn.addEventListener("click", async () => {
        const target = btn.dataset.role;
        if (target === role) return;
        const owned = btn.dataset.owned === "true";
        const roleName = ROLE_LABELS[target].replace(/^\S+\s/, "");
        if (!owned && !confirm(`要為這個帳號加開「${roleName}」身分嗎？之後可以在這裡隨時切換。`)) return;
        btn.disabled = true;
        btn.textContent = owned ? "切換中…" : "加開中…";
        const res = await postJsonWithCsrf(owned ? "/api/me/active-role" : "/api/me/roles", { role: target }).catch(() => null);
        if (res && res.ok) {
          location.href = ROLE_HOME[target] || "index.html";
          return;
        }
        const errData = res ? await res.json().catch(() => ({})) : {};
        alert((owned ? "切換身分失敗：" : "加開身分失敗：") + (errData.detail || errData.message || (res ? `HTTP ${res.status}` : "連線錯誤")));
        location.reload();
      });
    });

    const logoutBtn = document.getElementById("nav-logout-btn");
    if (logoutBtn) {
      logoutBtn.addEventListener("click", async () => {
        logoutBtn.disabled = true;
        await postJsonWithCsrf("/api/auth/logout").catch(() => {});
        location.href = "login.html";
      });
    }
  }
})();