/**
 * Gig Radar 全站角色動態導覽列與權限分流控制器
 * 1. 根據 /api/auth/me 動態切換導覽列選單（一般觀眾 / 表演者・主辦方 / 場地方 / 管理者）
 * 2. 在頁面頂部顯示目前登入身分徽章與「切換角色 / 登出」快捷鍵，讓角色差異一目了然
 */
(async function initRoleBasedNav() {
  const nav = document.querySelector("header nav");
  if (!nav) return;

  const currentFile = (location.pathname.split("/").pop() || "index.html").toLowerCase();

  let me = null;
  try {
    const res = await fetch("/api/auth/me?t=" + Date.now(), {
      credentials: "same-origin",
      cache: "no-store"
    });
    if (res.ok) {
      me = await res.json();
    }
  } catch (_) {}

  const role = me?.role || "guest";

  const ROLE_LABELS = {
    guest: "未登入訪客",
    audience: "🎧 一般觀眾",
    performer: "🎸 表演者 / 主辦方",
    venue: "🏛️ 場地方（Live House）",
    admin: "🛡️ 平台管理者"
  };

  // 角色專屬選單定義
  const menus = {
    guest: [
      { href: "index.html", label: "演出查詢" },
      { href: "merch.html", label: "周邊預購" },
      { href: "login.html", label: "登入 / 註冊" }
    ],
    audience: [
      { href: "index.html", label: "演出查詢" },
      { href: "merch.html", label: "周邊預購" },
      { href: "account.html", label: "我的帳號" }
    ],
    performer: [
      { href: "index.html", label: "演出查詢" },
      { href: "slots.html", label: "場地空檔（找場地）" },
      { href: "merch.html", label: "周邊預購" },
      { href: "performer.html", label: "表演者後台" },
      { href: "account.html", label: "我的帳號" }
    ],
    venue: [
      { href: "index.html", label: "演出查詢" },
      { href: "venue.html", label: "場地管理後台" },
      { href: "account.html", label: "我的帳號" }
    ],
    admin: [
      { href: "index.html", label: "演出查詢" },
      { href: "slots.html", label: "場地空檔" },
      { href: "merch.html", label: "周邊預購" },
      { href: "admin.html", label: "管理者後台" },
      { href: "account.html", label: "我的帳號" }
    ]
  };

  const items = menus[role] || menus.guest;

  nav.innerHTML = items
    .map((item) => {
      const isActive = currentFile === item.href.toLowerCase();
      return `<a href="${item.href}"${isActive ? ' class="active"' : ""}>${item.label}</a>`;
    })
    .join("");

  // 在 main 最上方顯示目前登入角色狀態列（非登入頁時顯示），方便隨時確認目前身分與切換角色
  const main = document.querySelector("main");
  if (main && currentFile !== "login.html") {
    const bar = document.createElement("div");
    bar.style.cssText =
      "display:flex; justify-content:space-between; align-items:center; flex-wrap:wrap; gap:0.5rem; " +
      "background:#ffffff; border:1px solid #e5e7eb; border-radius:8px; padding:0.55rem 1rem; margin-bottom:1.15rem; font-size:0.86rem;";
    if (me) {
      bar.innerHTML = `
        <span>目前身分：<strong>${ROLE_LABELS[role] || role}</strong>（${me.name || me.email}）</span>
        <span style="display:flex; gap:0.6rem; align-items:center;">
          <a href="login.html" style="color:#111827; font-weight:600; text-decoration:underline;">切換其他角色登入</a>
        </span>
      `;
    } else {
      bar.innerHTML = `
        <span style="color:#6b7280;">目前為<strong>未登入訪客</strong>（僅可瀏覽演出與周邊）</span>
        <a href="login.html" style="color:#111827; font-weight:600; text-decoration:underline;">登入體驗觀眾 / 表演者 / 場地方視角 →</a>
      `;
    }
    main.prepend(bar);
  }

  // 權限保護提示：一般觀眾或場地方直接輸入網址進入「場地空檔」時顯示分流引導
  if (currentFile === "slots.html" && (role === "guest" || role === "audience" || role === "venue")) {
    if (main) {
      const tip = document.createElement("div");
      tip.className = "panel";
      tip.style.marginBottom = "1.25rem";
      tip.innerHTML =
        role === "venue"
          ? `<strong>分流提示：</strong>你目前以「場地方」身分登入，管理自家場館空檔與審核租借申請請前往 <a href="venue.html">場地管理後台</a>。`
          : `<strong>分流提示：</strong>「場地空檔租借」為表演者／主辦方專屬功能。若你要申請場地舉辦演出，請先 <a href="login.html">切換為表演者帳號</a>。`;
      main.prepend(tip);
    }
  }
})();