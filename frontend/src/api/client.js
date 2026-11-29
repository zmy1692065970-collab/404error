const API_BASE = import.meta.env.DEV ? '/api' : import.meta.env.VITE_API_BASE || '/api'
const tokenKey = 'campus-market-token'

// 所有业务请求在这里统一附加令牌、设置超时，并将服务端错误传回页面。
async function request(path, options = {}) {
  const controller = new AbortController()
  const multipart = options.body instanceof FormData
  const timer = setTimeout(() => controller.abort(), multipart ? 60000 : 15000)
  try {
    const headers = {
      ...(multipart ? {} : { 'Content-Type': 'application/json' }),
      ...options.headers,
    }
    const token = localStorage.getItem(tokenKey)
    if (token) headers.Authorization = `Bearer ${token}`
    const response = await fetch(`${API_BASE}${path}`, {
      ...options,
      headers,
      signal: controller.signal,
    })
    const payload = await response.json().catch(() => null)
    if (!response.ok) {
      const known = {
        'invalid credentials': '学号或密码错误',
        'studentId already registered': '该学号已注册',
        'item is not listed': '商品已下架或已被预订',
        'seller cannot buy own item': '不能购买自己发布的商品',
      }
      const message = payload?.message
      const error = new Error(
        known[message] ||
          message ||
          { 400: '请检查填写的资料', 401: '登录已失效，请重新登录', 403: '当前账号没有操作权限' }[
            response.status
          ] ||
          '请求失败，请稍后重试',
      )
      error.status = response.status
      error.code = payload?.code
      throw error
    }
    if (!payload) throw new Error('服务返回的数据无效')
    if (payload.code !== undefined && payload.code !== 0)
      throw new Error(payload.message || '请求失败')
    return payload.data ?? payload
  } catch (error) {
    if (error.name === 'AbortError' || error instanceof TypeError)
      throw new Error('连接失败，请检查网络后刷新确认结果')
    throw error
  } finally {
    clearTimeout(timer)
  }
}

const conditionMap = {
  全新: 'BRAND_NEW',
  '9成新': 'LIKE_NEW',
  '8成新': 'LIGHTLY_USED',
  有明显使用痕迹: 'HEAVILY_USED',
}
const categoryMap = {
  数码电子: 'cat-electronics',
  书籍教材: 'cat-textbook',
  生活用品: 'cat-daily',
  运动户外: 'cat-sports',
  服饰鞋包: 'cat-daily',
  美妆个护: 'cat-daily',
  其他: 'cat-other',
}

function query(params) {
  const search = new URLSearchParams()
  Object.entries(params).forEach(([key, value]) => {
    if (value !== undefined && value !== null && value !== '') search.append(key, value)
  })
  const text = search.toString()
  return text ? `?${text}` : ''
}

export const api = {
  request,
  async login(body) {
    return request('/auth/login', {
      method: 'POST',
      body: JSON.stringify({ studentId: body.studentId || body.username, password: body.password }),
    })
  },
  async register(body) {
    const studentId = body.studentId || body.username
    return request('/auth/register', {
      method: 'POST',
      body: JSON.stringify({
        studentId,
        nickname: body.nickname || studentId.slice(-4),
        realName: body.realName,
        college: body.college,
        password: body.password,
      }),
    })
  },
  me: () => request('/auth/me'),
  categories: () => request('/categories'),
  myItems: () => request('/me/items'),
  submitItem: (id) => request(`/items/${id}/submit`, { method: 'POST' }),
  async listItems(params = {}) {
    return request(`/items?${new URLSearchParams(params)}`)
  },
  async getItem(id) {
    return request(`/items/${id}`)
  },
  async createItem(body) {
    const payload = {
      categoryId: body.categoryId || categoryMap[body.category] || 'cat-other',
      title: body.title,
      description: body.description,
      price: Number(body.price),
      itemCondition: body.itemCondition || conditionMap[body.condition] || 'LIKE_NEW',
      deliveryMethod: body.deliveryMethod || 'IN_PERSON',
    }
    return request('/items', { method: 'POST', body: JSON.stringify(payload) })
  },
  async favorite(id, active) {
    return request(`/items/${id}/favorite`, { method: active ? 'POST' : 'DELETE' })
  },
  async listOrders() {
    return request('/orders')
  },
  async orderCases(orderId) {
    return request(`/orders/${orderId}/returns`)
  },
  async orderCommand(userId, path, body) {
    const payload = body == null ? undefined : JSON.stringify(body)
    // 响应丢失时保留同一请求键，避免买家重试产生第二次业务操作。
    const slot = JSON.stringify(['campus-order-retry', userId, path, payload])
    let key = sessionStorage.getItem(slot)
    if (!key) {
      key = Array.from(crypto.getRandomValues(new Uint8Array(16)), value => value.toString(16).padStart(2, '0')).join('')
      sessionStorage.setItem(slot, key)
    }
    try {
      const result = await request(path, {
        method: 'POST', body: payload, headers: { 'Idempotency-Key': key },
      })
      sessionStorage.removeItem(slot)
      return result
    } catch (error) {
      if (error.status >= 400 && error.status < 500 && ![408, 429].includes(error.status)) {
        sessionStorage.removeItem(slot)
      }
      throw error
    }
  },
  async listMessages() {
    return request('/messages')
  },
  async adminAudit() {
    return request('/review-queue')
  },
  claimItem(id, expectedVersion) {
    return request('/review-queue/' + id + '/claim', {
      method: 'PUT',
      body: JSON.stringify({ expectedVersion }),
    })
  },
  async approveItem(id, expectedVersion, approved, rejectReason) {
    return request(`/review-queue/${id}/${approved ? 'approve' : 'reject'}`, {
      method: 'PUT',
      body: JSON.stringify({ expectedVersion, rejectReason }),
    })
  },

  // 举报与治理：举报人身份只在治理工作台内部可见，学生端只返回本人摘要。
  async uploadReportEvidence(file) {
    const form = new FormData()
    form.append('file', file)
    return request('/reports/evidence', { method: 'POST', body: form })
  },
  createReport: (userId, body) => api.orderCommand(userId, '/reports', body),
  myReports: () => request('/reports/mine'),
  myReport: (id) => request(`/reports/${id}`),
  appealReport: (reportId, reason) =>
    request(`/reports/${reportId}/appeal`, { method: 'POST', body: JSON.stringify({ reason }) }),
  supplementReport: (reportId, evidence) =>
    request(`/reports/${reportId}/evidence`, { method: 'POST', body: JSON.stringify({ evidence }) }),
  mySanctions: () => request('/me/sanctions'),
  myAppeals: () => request('/me/appeals'),

  adminReports: (params = {}) => request(`/admin/reports${query(params)}`),
  adminReport: (id) => request(`/admin/reports/${id}`),
  adminReportEvidence: (id) => request(`/admin/reports/${id}/evidence`),
  claimReport: (id) => request(`/admin/reports/${id}/claim`, { method: 'POST' }),
  requestReportEvidence: (id, reason) =>
    request(`/admin/reports/${id}/request-evidence`, { method: 'POST', body: JSON.stringify({ reason }) }),
  suggestReport: (id, body) =>
    request(`/admin/reports/${id}/suggestion`, { method: 'POST', body: JSON.stringify(body) }),
  dismissReport: (id, reason) =>
    request(`/admin/reports/${id}/dismiss`, { method: 'POST', body: JSON.stringify({ reason }) }),
  sanctionReport: (userId, id, body) => api.orderCommand(userId, '/admin/reports/' + id + '/sanction', body),
  adminSanctions: (params = {}) => request(`/admin/sanctions${query(params)}`),
  adminAppeals: (params = {}) => request(`/admin/appeals${query(params)}`),
  reviewAppeal: (id, body) =>
    request(`/admin/appeals/${id}/review`, { method: 'POST', body: JSON.stringify(body) }),
  governanceStats: (params = {}) => request('/admin/statistics' + query(params)),
  async exportGovernanceCsv(params = {}) {
    // 统计导出只含汇总数字，需要令牌但返回 CSV，不能走 JSON 解析。
    const token = localStorage.getItem(tokenKey)
    const response = await fetch(`${API_BASE}/admin/statistics.csv${query(params)}`, {
      headers: token ? { Authorization: `Bearer ${token}` } : {},
    })
    if (!response.ok) throw new Error('导出失败，请确认当前账号具备管理权限')
    return response.blob()
  },
}

export { tokenKey }
