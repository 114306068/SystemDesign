/**
 * Gig Radar 角色動態橫欄與頁面分流控制器（對齊 GET /api/me 與 Spring Security CSRF）
 * - 未登入：登入、註冊（login.html / register.html）
 * - 觀眾：演出資訊、周邊預購、我的帳號
 * - 主辦方：演出資訊發布、場地租借、周邊預購後台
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
    guest: ["login.html", "register.html"],
    audience: ["index.html", "merch.html", "account.html"],
    performer: ["performer.html", "slots.html"],
    venue: ["venue.html"],
    admin: ["admin.html", "performer.html", "slots.html", "venue.html", "index.html", "merch.html", "account.html"]
  };

  // 頁面分流：未登入只能在 login.html / register.html；已登入若停留在非該角色頁面則自動導向專屬首頁
  const allowed = ALLOWED_PAGES[role] || ALLOWED_PAGES.guest;
  if (!allowed.includes(currentFile)) {
    location.replace(ROLE_HOME[role] || "login.html");
    return;
  }

  // 各角色專屬上方橫欄選單
  const menus = {
    guest: [
      { href: "login.html", label: "登入" },
      { href: "register.html", label: "註冊" }
    ],
    audience: [
      { href: "index.html", label: "演出資訊" },
      { href: "merch.html", label: "周邊預購" },
      { href: "account.html", label: "我的帳號" }
    ],
    performer: [
      { href: "performer.html?tab=events", label: "演出資訊發布" },
      { href: "slots.html", label: "場地租借" },
      { href: "performer.html?tab=merch", label: "周邊預購後台" }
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

  nav.innerHTML = items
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

  // 主辦方在 performer.html 依上方橫欄分頁切換顯示區塊（演出資訊發布 vs 周邊預購後台）
  if (role === "performer" && currentFile === "performer.html") {
    const applyPerformerTabView = () => {
      // performer.html 已經用 #tab-events-view / #tab-merch-view 自己切換分頁，不用再依標題猜
      if (document.getElementById("tab-merch-view")) return;
      const panels = Array.from(document.querySelectorAll("main .panel, main section"));
      if (panels.length < 2) return;

      panels.forEach((panel) => {
        const headingText = (panel.querySelector("h2, h3")?.textContent || "").trim();
        const isMerchSection = /周邊|商品|訂單/.test(headingText);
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

  // 已登入時在頂部顯示目前角色與一鍵切換列
  const main = document.querySelector("main") || document.body;
  if (role !== "guest") {
    const bar = document.createElement("div");
    bar.style.cssText =
      "display:flex; justify-content:space-between; align-items:center; flex-wrap:wrap; gap:0.6rem; " +
      "background:#ffffff; border:1px solid #e5e7eb; border-radius:8px; padding:0.6rem 1rem; margin:0.9rem auto 1.15rem; max-width:1100px; font-size:0.86rem;";

    const displayName = me?.display_name || me?.name || me?.email || "";
    // 一鍵切換會登入共用的 @demo.tw 示範帳號，只在示範帳號登入時提供，避免把自己註冊的帳號登出
    const isDemoAccount = /@demo\.tw$/i.test(String(me?.email || "").trim());
    const switchButtonsHtml = !isDemoAccount ? "" : QUICK_ROLES.map((r) => {
      const isCurrent = role === r.role;
      return `<button type="button" class="nav-role-switch-btn" data-role="${r.role}" style="padding:0.28rem 0.65rem; border-radius:6px; border:1px solid ${
        isCurrent ? "#111827" : "#d1d5db"
      }; background:${isCurrent ? "#111827" : "#f9fafb"}; color:${
        isCurrent ? "#ffffff" : "#111827"
      }; font-size:0.8rem; cursor:pointer; font-weight:${isCurrent ? "600" : "500"};">${r.label}</button>`;
    }).join("");

    // 自己註冊的帳號：可以切換到已擁有的身分，或加開還沒有的身分（同一組 Email / 密碼）
    const SELF_ROLES = ["audience", "performer", "venue"];
    const ownedRoles = (Array.isArray(me?.roles) ? me.roles : [me?.role]).map(normalizeRole).filter(Boolean);
    const ownRoleButtonsHtml = isDemoAccount ? "" : SELF_ROLES.map((r) => {
      const owned = ownedRoles.includes(r);
      const isCurrent = role === r;
      const label = owned ? ROLE_LABELS[r] : "＋" + ROLE_LABELS[r].replace(/^\S+\s/, "");
      return `<button type="button" class="nav-own-role-btn" data-role="${r}" data-owned="${owned}" title="${
        owned ? (isCurrent ? "目前身分" : "切換成這個身分") : "為這個帳號加開這個身分"
      }" style="padding:0.28rem 0.65rem; border-radius:6px; border:1px ${owned ? "solid" : "dashed"} ${
        isCurrent ? "#111827" : "#d1d5db"
      }; background:${isCurrent ? "#111827" : owned ? "#f9fafb" : "#ffffff"}; color:${
        isCurrent ? "#ffffff" : owned ? "#111827" : "#6b7280"
      }; font-size:0.8rem; cursor:${isCurrent ? "default" : "pointer"}; font-weight:${isCurrent ? "600" : "500"};">${label}</button>`;
    }).join("");

    bar.innerHTML = `
      <span>目前角色：<strong>${ROLE_LABELS[role] || role}</strong>${displayName ? `（${displayName}）` : ""}</span>
      <span style="display:flex; flex-wrap:wrap; gap:0.4rem; align-items:center;">
        ${switchButtonsHtml ? `<span style="color:#6b7280; font-size:0.8rem;">切換角色：</span>${switchButtonsHtml}` : ""}
        ${ownRoleButtonsHtml ? `<span style="color:#6b7280; font-size:0.8rem;">我的身分：</span>${ownRoleButtonsHtml}` : ""}
        <button type="button" id="nav-logout-btn" style="padding:0.28rem 0.65rem; border-radius:6px; border:1px solid #fca5a5; background:#fef2f2; color:#b91c1c; font-size:0.8rem; cursor:pointer;">登出</button>
      </span>
    `;
    main.prepend(bar);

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