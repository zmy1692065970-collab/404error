const API_BASE = import.meta.env.VITE_API_BASE || '/api'
const tokenKey = 'campus-market-token'

async function request(path, options = {}) {
  const controller = new AbortController()
  const timer = setTimeout(() => controller.abort(), 5000)
  try {
    const headers = { 'Content-Type': 'application/json', ...(options.headers || {}) }
    const token = localStorage.getItem(tokenKey)
    if (token) headers.Authorization = `Bearer ${token}`
    const response = await fetch(`${API_BASE}${path}`, { ...options, headers, signal: controller.signal })
    if (!response.ok) throw new Error(`HTTP ${response.status}`)
    const payload = await response.json()
    if (payload.code !== undefined && payload.code !== 0) throw new Error(payload.message || '请求失败')
    return payload.data ?? payload
  } finally { clearTimeout(timer) }
}

const conditionMap = { '全新': 'BRAND_NEW', '9成新': 'LIKE_NEW', '8成新': 'LIGHTLY_USED', '有明显使用痕迹': 'HEAVILY_USED' }
const categoryMap = { '数码电子': 'cat-electronics', '书籍教材': 'cat-textbook', '生活用品': 'cat-daily', '运动户外': 'cat-sports', '服饰鞋包': 'cat-daily', '美妆个护': 'cat-daily', '其他': 'cat-other' }

export const api = {
  request,
  async login(body) {
    return request('/auth/login', { method: 'POST', body: JSON.stringify({ studentId: body.studentId || body.username, password: body.password }) })
  },
  async register(body) {
    const studentId = body.studentId || body.username
    return request('/auth/register', { method: 'POST', body: JSON.stringify({ studentId, nickname: body.nickname || studentId.slice(-4), realName: body.realName || body.nickname || '校园用户', college: body.college || '待补充', password: body.password }) })
  },
  async listItems(params = {}) { return request(`/items?${new URLSearchParams(params)}`) },
  async getItem(id) { return request(`/items/${id}`) },
  async createItem(body) {
    const payload = { categoryId: body.categoryId || categoryMap[body.category] || 'cat-other', title: body.title, description: body.description, price: Number(body.price), itemCondition: body.itemCondition || conditionMap[body.condition] || 'LIKE_NEW', deliveryMethod: body.deliveryMethod || 'IN_PERSON' }
    return request('/items', { method: 'POST', body: JSON.stringify(payload) })
  },
  async favorite(id, active) { return request(`/items/${id}/favorite`, { method: active ? 'POST' : 'DELETE' }) },
  async listOrders() { return request('/orders') },
  async createOrder(itemId) { return request('/orders', { method: 'POST', body: JSON.stringify({ itemId, agreedDeliveryTime: new Date(Date.now() + 86400000).toISOString().slice(0, 19), agreedDeliveryPlace: '校内待约定' }) }) },
  async listMessages() { return request('/messages') },
  async adminAudit() { return request('/admin/items/pending') },
  async approveItem(id, approved = true, rejectReason = '') { return request(`/admin/items/${id}/audit`, { method: 'POST', body: JSON.stringify({ approved, rejectReason }) }) }
}

export { tokenKey }

