// 押金：狀態標籤與模擬付款（場地空檔、場地方後台、主辦方後台、管理者後台共用）
// 申請檔期押金 = 場租分攤額的 20%；自行發布演出押金 NT$300。20 分鐘內沒付款就作廢。

const DEPOSIT_LABEL = {
  unpaid: "待付押金",
  held: "押金保管中",
  refunded: "押金已退還",
  applied: "押金已抵扣場租",
  forfeited: "押金已沒收",
  voided: "押金已作廢"
};

function depositEsc(s) {
  return String(s ?? "").replace(/[&<>"']/g, (c) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;", "'": "&#39;" })[c]);
}

const depositMoney = (n) => `NT$${Number(n).toLocaleString("zh-TW")}`;

// 押金期限是台灣時間、不帶時區
function depositDeadline(d) {
  if (!d || !d.pay_deadline) return "";
  const t = new Date(String(d.pay_deadline).slice(0, 19) + "+08:00");
  return `${String(t.getHours()).padStart(2, "0")}:${String(t.getMinutes()).padStart(2, "0")}`;
}

// <span class="deposit-tag held">押金保管中 NT$4,000</span>（附上原因或付款期限）
function depositTagHtml(d) {
  if (!d) return "";
  const extra = d.status === "unpaid" && depositDeadline(d)
    ? `，請於 ${depositDeadline(d)} 前付款`
    : d.note && ["refunded", "forfeited", "voided"].includes(d.status) ? `（${depositEsc(d.note)}）` : "";
  return `<span class="deposit-tag ${depositEsc(d.status)}">${DEPOSIT_LABEL[d.status] || depositEsc(d.status)} ${depositMoney(d.amount)}${extra}</span>`;
}

function depositCsrf() {
  const m = document.cookie.match(/(?:^|;\s*)XSRF-TOKEN=([^;]+)/);
  return m ? decodeURIComponent(m[1]) : "";
}

// 模擬金流付押金；成功回傳押金資料，取消或失敗回傳 null
async function payDepositNow(d, question) {
  if (!d) return null;
  if (!confirm(question || `確定付押金 ${depositMoney(d.amount)} 嗎？（模擬金流，不會實際扣款）`)) return null;
  if (!depositCsrf()) await fetch("/api/health?t=" + Date.now(), { credentials: "same-origin" }).catch(() => {});
  try {
    const res = await fetch(`/api/deposits/${d.id}/mock-pay`, {
      method: "POST",
      credentials: "same-origin",
      headers: { "Content-Type": "application/json", "X-XSRF-TOKEN": depositCsrf() },
      body: JSON.stringify({ success: true })
    });
    const data = await res.json().catch(() => ({}));
    if (!res.ok) throw new Error(data.message || data.detail || "付款失敗，請稍後再試");
    alert(`押金付款成功（${data.payment_ref}）`);
    window.dispatchEvent(new Event("gr:notifications-changed"));
    return data;
  } catch (err) {
    alert(err.message);
    return null;
  }
}
