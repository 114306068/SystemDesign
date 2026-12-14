// 周邊預購清單：商品頁（merch.html）與結帳頁（checkout.html）共用，存在 sessionStorage
const CART_STORAGE_KEY = "gig-radar-merch-cart";
const CART_MAX_QUANTITY = 20;

function cartKey(productId, optionId = null) {
  return `${productId}:${optionId || 0}`;
}

// 一列清單對應的商品、規格與數量
function cartLineOf(products, key, quantity) {
  const [productId, optionId] = key.split(":").map(Number);
  const product = products.find(item => item.id === productId);
  const option = optionId ? product?.options?.find(item => item.id === optionId) : null;
  return { product, option, productId, optionId: optionId || null, quantity };
}

function cartUnitPrice(line) {
  return Number(line.option?.price ?? line.product?.price ?? 0);
}

function cartLineStock(line) {
  return line.option?.stock ?? line.product?.stock ?? 0;
}

function cartSubtotal(products, cart) {
  return [...cart.entries()].reduce((sum, [key, count]) => {
    const line = cartLineOf(products, key, count);
    return sum + (line.product ? cartUnitPrice(line) * count : 0);
  }, 0);
}

function saveCart(cart, performerId) {
  if (!cart.size) {
    sessionStorage.removeItem(CART_STORAGE_KEY);
    return;
  }
  sessionStorage.setItem(CART_STORAGE_KEY, JSON.stringify({ performerId, items: [...cart.entries()] }));
}

function savedCartPerformerId() {
  try {
    const id = Number(JSON.parse(sessionStorage.getItem(CART_STORAGE_KEY) || "null")?.performerId);
    return id || null;
  } catch {
    return null;
  }
}

// 讀回清單，並拿掉已下架、缺貨或不屬於同一位表演者的商品；回傳 { cart, performerId }
function loadCart(products) {
  const cart = new Map();
  const saved = sessionStorage.getItem(CART_STORAGE_KEY);
  if (!saved) return { cart, performerId: null };
  try {
    const parsed = JSON.parse(saved);
    const performerId = Number(parsed.performerId);
    (Array.isArray(parsed.items) ? parsed.items : []).forEach(([savedKey, quantity]) => {
      const [productId, optionId = "0"] = String(savedKey).split(":");
      const key = cartKey(Number(productId), Number(optionId));
      const line = cartLineOf(products, key, Number(quantity));
      const optionOk = line.product?.options?.length ? line.option && line.option.active : !line.optionId;
      const stock = cartLineStock(line);
      if (line.product && line.product.performer_id === performerId && optionOk && line.quantity > 0 && stock > 0) {
        cart.set(key, Math.min(CART_MAX_QUANTITY, line.quantity, stock));
      }
    });
    return { cart, performerId: cart.size ? performerId : null };
  } catch {
    sessionStorage.removeItem(CART_STORAGE_KEY);
    return { cart, performerId: null };
  }
}
