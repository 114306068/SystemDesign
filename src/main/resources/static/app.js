// 共用小工具：呼叫 API、登入狀態、填下拉選單、格式化

// Spring Security 把 CSRF token 放在 XSRF-TOKEN cookie；送出 POST / PUT / DELETE 時要放進標頭
function csrfToken() {
  const m = document.cookie.match(/(?:^|; )XSRF-TOKEN=([^;]*)/);
  return m ? decodeURIComponent(m[1]) : null;
}

// 呼叫後端 API。失敗時丟出 Error，訊息是後端回傳的 detail（例如「Email 或密碼錯誤」）
async function api(path, { method = 'GET', body } = {}) {
  const headers = {};
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  if (method !== 'GET') {
    const token = csrfToken();
    if (token) headers['X-XSRF-TOKEN'] = token;
  }
  const res = await fetch(path, {
    method, headers, credentials: 'same-origin',
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  if (res.status === 204) return null;
  const data = await res.json().catch(() => null);
  if (!res.ok) {
    const err = new Error(data?.detail || `錯誤 ${res.status}`);
    err.status = res.status;
    throw err;
  }
  return data;
}

// 目前登入者；沒登入回傳 null
async function currentUser() {
  try {
    return await api('/api/me');
  } catch (e) {
    if (e.status === 401) return null;
    throw e;
  }
}

const ROLE_LABEL = { audience: '觀眾', performer: '表演者', venue: '場地方', admin: '平台管理者' };

// 各種狀態的中文
const MATCH_LABEL = { pending: '等待確認', accepted: '已成交', rejected: '已婉拒', cancelled: '已取消' };
const SLOT_LABEL = { open: '開放申請', booked: '已額滿', closed: '已下架' };
const CLAIM_LABEL = { unclaimed: '未認領', pending: '審核中', approved: '已通過', rejected: '已駁回' };
const ORDER_LABEL = { pending_payment: '待付款', paid: '已付款', picked_up: '已取貨', cancelled: '已取消' };
const PAY_LABEL = { pending: '待付款', paid: '已付款', failed: '付款失敗' };
const TXN_LABEL = { match_commission: '媒合抽成', merch_commission: '周邊抽成', promotion: '付費曝光' };

// 依角色多一個後台連結
const DASHBOARD = {
  performer: ['performer.html?tab=events', '主辦方工作台'],
  venue: ['venue.html', '場地後台'],
  admin: ['admin.html', '管理後台'],
};

function navLink(nav, href, text) {
  // nav.js 已經放了同一個連結就不要重複加（例如兩個「登入」）
  nav = document.querySelector('.gr-feature-tabs') || nav;
  if ([...document.querySelectorAll('header nav a, .gr-feature-tabs a')].some(a => a.getAttribute('href') === href)) return;
  const link = document.createElement('a');
  link.href = href;
  link.textContent = text;
  if (location.pathname.endsWith('/' + href)) link.classList.add('active');
  nav.appendChild(link);
}

// 導覽列右邊：沒登入顯示「登入」，登入後顯示後台與暱稱（連到我的帳號）
async function renderNav() {
  const nav = document.querySelector('header nav');
  const me = await currentUser().catch(() => null);
  if (!nav) return me;
  if (me && DASHBOARD[me.role]) navLink(nav, ...DASHBOARD[me.role]);
  navLink(nav, me ? 'account.html' : 'login.html', me ? `👤 ${me.display_name}` : '登入');
  return me;
}

// 後台頁面用：沒登入去登入頁、角色不對回首頁
async function requireRole(role) {
  const me = await meReady;
  if (!me) { location.href = 'login.html'; return null; }
  if (role && me.role !== role) {
    document.querySelector('main').innerHTML =
      `<p class="msg error">這一頁只有${ROLE_LABEL[role]}帳號可以使用。</p>`;
    return null;
  }
  return me;
}

// 每個頁面載入 app.js 後就會開始畫導覽列；頁面可以用 meReady.then(me => ...) 取得登入者
const meReady = renderNav();

async function fillSelect(select, path) {
  for (const value of await api(path)) select.add(new Option(value, value));
}

const WEEK = '日一二三四五六';
function fmtDate(iso) {
  const d = new Date(iso + 'T00:00:00');
  return `${d.getMonth() + 1}/${d.getDate()}（${WEEK[d.getDay()]}）`;
}

const money = n => Number(n).toLocaleString('zh-TW');

function esc(s) {
  return String(s ?? '').replace(/[&<>"']/g, c => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' })[c]);
}

const fmtDateTime = iso => iso ? iso.replace('T', ' ').slice(0, 16) : '';

// 在表單下方顯示成功 / 錯誤訊息
function showMsg(el, text, ok = false) {
  el.textContent = text;
  el.className = ok ? 'msg ok' : 'msg error';
}

// 狀態小標籤：<span class="badge paid">已付款</span>
function badge(status, labels) {
  return `<span class="badge ${esc(status)}">${esc(labels[status] ?? status)}</span>`;
}

// 一筆帳單：已付款顯示金流編號，沒付款顯示「付款」按鈕（5.3 模擬金流）
function paymentHtml(p) {
  if (!p) return '';
  if (p.payment_status === 'paid') {
    return `<span class="muted">${badge('paid', PAY_LABEL)} NT$${money(p.gross_amount)}（${esc(p.payment_ref)}）</span>`;
  }
  return `<span>${p.payment_status === 'failed' ? badge('failed', PAY_LABEL) + ' ' : ''}
    <button onclick="payNow(${p.id}, true)">付款 NT$${money(p.amount_due ?? p.gross_amount)}</button>
    <button class="secondary" onclick="payNow(${p.id}, false)" title="模擬金流回傳失敗">模擬失敗</button></span>`;
}

// 呼叫模擬金流，完成後重新整理頁面上的資料（每個頁面自己定義 reloadAll）
async function payNow(txnId, success) {
  try {
    const t = await api(`/api/payments/${txnId}/mock-pay`, { method: 'POST', body: { success } });
    alert(t.payment_status === 'paid' ? `付款成功（${t.payment_ref}）` : '付款失敗（模擬），可以再試一次');
    if (t.payment_status === 'paid') window.dispatchEvent(new Event('gr:notifications-changed'));
  } catch (e) {
    alert(e.message);
  }
  if (typeof reloadAll === 'function') reloadAll();
}

// 表單內容轉成物件：空字串變 null、數字欄位轉數字、checkbox 轉 true/false
function formBody(form) {
  const body = {};
  for (const el of form.elements) {
    if (!el.name) continue;
    if (el.type === 'checkbox') body[el.name] = el.checked;
    else if (el.value === '') body[el.name] = null;
    else if (el.type === 'number') body[el.name] = Number(el.value);
    else body[el.name] = el.value;
  }
  return body;
}

// 送出表單：成功顯示訊息並清空，失敗顯示後端的錯誤
function onSubmit(formId, msgId, handler, okText) {
  document.getElementById(formId).addEventListener('submit', async ev => {
    ev.preventDefault();
    const msg = document.getElementById(msgId);
    try {
      await handler(ev.target);
      showMsg(msg, okText, true);
    } catch (e) {
      showMsg(msg, e.message);
    }
  });
}

const emptyLi = text => `<li class="empty">${text}</li>`;


// ---------- 線上付款期限倒數 ----------
// payment_deadline 是台灣時間、不帶時區，補上 +08:00 再換算
function deadlineTime(iso) {
  return iso ? new Date(String(iso).slice(0, 19) + '+08:00').getTime() : NaN;
}

function deadlineHtml(iso) {
  if (!iso) return '';
  const t = new Date(deadlineTime(iso));
  const hhmm = `${String(t.getHours()).padStart(2, '0')}:${String(t.getMinutes()).padStart(2, '0')}`;
  return `<span class="pay-deadline" data-deadline="${esc(iso)}">請於 ${hhmm} 前付款，剩 <b>--:--</b></span>`;
}

function tickDeadlines() {
  document.querySelectorAll('.pay-deadline[data-deadline]').forEach(el => {
    const left = Math.floor((deadlineTime(el.dataset.deadline) - Date.now()) / 1000);
    if (left > 0) {
      el.querySelector('b').textContent = `${Math.floor(left / 60)}:${String(left % 60).padStart(2, '0')}`;
      el.classList.toggle('urgent', left < 180);
      return;
    }
    // 逾期：停用同一張卡片裡的付款按鈕
    el.removeAttribute('data-deadline');
    el.classList.add('expired');
    el.textContent = '已超過 20 分鐘付款期限，訂單將自動取消';
    el.closest('li, .checkout-done')?.querySelectorAll('button[onclick^="payNow"]').forEach(b => { b.disabled = true; });
  });
}
setInterval(tickDeadlines, 1000);
