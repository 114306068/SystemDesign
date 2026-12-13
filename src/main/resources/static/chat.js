// 場地租借申請的協商聊天視窗（主辦方 ↔ 場地方），slots.html 與 venue.html 共用。
// 用法：openMatchChat(requestId, { onClose })
(function () {
  const POLL_MS = 5000;
  let state = null; // { requestId, timer, onClose, lastCount }

  function csrf() {
    const m = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
    return m ? decodeURIComponent(m[1]) : null;
  }

  async function call(url, method = "GET", body) {
    if (method !== "GET" && !csrf()) {
      await fetch("/api/health", { credentials: "same-origin", cache: "no-store" }).catch(() => {});
    }
    const res = await fetch(url, {
      method,
      credentials: "same-origin",
      cache: "no-store",
      headers: {
        "Content-Type": "application/json",
        ...(method !== "GET" && csrf() ? { "X-XSRF-TOKEN": csrf() } : {})
      },
      ...(body !== undefined ? { body: JSON.stringify(body) } : {})
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) throw new Error(data.detail || data.message || `HTTP ${res.status}`);
    return data;
  }

  const escHtml = (s) =>
    String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" }[c]));

  const STATUS = { pending: "審核中", accepted: "已核准", rejected: "已婉拒", cancelled: "已取消" };

  function ensureDom() {
    let root = document.getElementById("match-chat");
    if (root) return root;
    root = document.createElement("div");
    root.id = "match-chat";
    root.className = "chat-backdrop";
    root.hidden = true;
    root.innerHTML = `
      <section class="chat-window" role="dialog" aria-modal="true" aria-labelledby="chat-title">
        <div class="chat-head">
          <div>
            <h2 id="chat-title">協商聊天</h2>
            <p class="muted" id="chat-sub"></p>
          </div>
          <button type="button" class="secondary" id="chat-close" aria-label="關閉">✕</button>
        </div>
        <ol class="chat-messages" id="chat-messages" aria-live="polite"></ol>
        <form class="chat-form" id="chat-form">
          <textarea id="chat-input" rows="2" maxlength="1000" placeholder="輸入訊息，Enter 送出、Shift+Enter 換行"></textarea>
          <button type="submit" id="chat-send">送出</button>
        </form>
        <p class="msg" id="chat-msg"></p>
      </section>`;
    document.body.appendChild(root);

    root.addEventListener("click", (e) => { if (e.target === root) close(); });
    root.querySelector("#chat-close").addEventListener("click", close);
    document.addEventListener("keydown", (e) => { if (e.key === "Escape" && !root.hidden) close(); });
    const input = root.querySelector("#chat-input");
    input.addEventListener("keydown", (e) => {
      if (e.key === "Enter" && !e.shiftKey && !e.isComposing) {
        e.preventDefault();
        root.querySelector("#chat-form").requestSubmit();
      }
    });
    root.querySelector("#chat-form").addEventListener("submit", async (e) => {
      e.preventDefault();
      const text = input.value.trim();
      if (!text || !state) return;
      const sendBtn = root.querySelector("#chat-send");
      sendBtn.disabled = true;
      try {
        await call(`/api/requests/${state.requestId}/messages`, "POST", { body: text });
        input.value = "";
        setMsg("");
        await refresh(true);
      } catch (err) {
        setMsg(err.message);
      }
      sendBtn.disabled = false;
      input.focus();
    });
    return root;
  }

  function setMsg(text) {
    const el = document.getElementById("chat-msg");
    el.className = text ? "msg error" : "msg";
    el.textContent = text;
  }

  function fmtTime(iso) {
    return iso ? String(iso).replace("T", " ").slice(5, 16).replace("-", "/") : "";
  }

  async function refresh(forceScroll) {
    if (!state) return;
    let t;
    try {
      t = await call(`/api/requests/${state.requestId}/messages`);
    } catch (err) {
      setMsg(err.message);
      return;
    }
    const otherName = t.my_side === "venue" ? t.performer_name : t.venue_name;
    document.getElementById("chat-title").textContent = `與 ${otherName} 協商`;
    document.getElementById("chat-sub").textContent =
      `${t.venue_name}｜${t.slot_date} ${String(t.start_time).slice(0, 5)}–${String(t.end_time).slice(0, 5)}` +
      (t.event_title ? `｜${t.event_title}` : "") + `｜${STATUS[t.status] || t.status}`;

    const list = document.getElementById("chat-messages");
    const atBottom = list.scrollHeight - list.scrollTop - list.clientHeight < 40;
    list.innerHTML = t.messages.length
      ? t.messages.map((m) => `
          <li class="chat-bubble ${m.mine ? "mine" : "theirs"}">
            <span class="chat-meta">${m.mine ? "我" : escHtml(m.sender_side === "venue" ? t.venue_name : t.performer_name)}・${fmtTime(m.created_at)}</span>
            <span class="chat-body">${escHtml(m.body)}</span>
          </li>`).join("")
      : `<li class="chat-empty">還沒有訊息。可以在這裡討論進場時間、器材、場租或其他細節。</li>`;
    if (forceScroll || atBottom || t.messages.length !== state.lastCount) list.scrollTop = list.scrollHeight;
    state.lastCount = t.messages.length;

    const input = document.getElementById("chat-input");
    const sendBtn = document.getElementById("chat-send");
    input.disabled = sendBtn.disabled = !t.can_send;
    if (!t.can_send) input.placeholder = "這筆申請已結束，只能查看先前的訊息";
  }

  function close() {
    const root = document.getElementById("match-chat");
    if (!root || root.hidden) return;
    root.hidden = true;
    const done = state && state.onClose;
    if (state) clearInterval(state.timer);
    state = null;
    if (typeof done === "function") done();
  }

  window.openMatchChat = async function (requestId, opts = {}) {
    const root = ensureDom();
    if (state) clearInterval(state.timer);
    state = { requestId, onClose: opts.onClose, lastCount: -1, timer: null };
    document.getElementById("chat-messages").innerHTML = '<li class="chat-empty">載入中…</li>';
    document.getElementById("chat-input").value = "";
    document.getElementById("chat-input").placeholder = "輸入訊息，Enter 送出、Shift+Enter 換行";
    setMsg("");
    root.hidden = false;
    await refresh(true);
    if (state) {
      state.timer = setInterval(() => { if (!document.hidden) refresh(false); }, POLL_MS);
      document.getElementById("chat-input").focus();
    }
  };
})();
