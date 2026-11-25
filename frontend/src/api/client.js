/*
 * 前端 API 访问层：应用里所有后端请求都从这里走。
 * 统一处理四件事：后端地址、JWT 注入、5 秒超时、{code,message,data} 信封解包。
 */

const API_BASE = import.meta.env.VITE_API_BASE || '/api'
const tokenKey = 'campus-market-token'

/**
 * 发起一次请求并解包响应。
 * - 超时 5 秒（AbortController），超时会抛错由调用方 catch；
 * - 自动带上 localStorage 里的 token；
 * - HTTP 非 2xx 或业务 code!=0 都视为失败并抛 Error；
 * - 成功时返回 data（无 data 时返回整个信封）。
 */
async function request(path, options = {})
{
    const controller = new AbortController()
    const timer = setTimeout(() => controller.abort(), 5000)
    try
    {
        const headers = { 'Content-Type': 'application/json', ...(options.headers || {}) }
        const token = localStorage.getItem(tokenKey)
        if (token)
            headers.Authorization = `Bearer ${token}`
        const response = await fetch(`${API_BASE}${path}`, { ...options, headers, signal: controller.signal })
        if (!response.ok)
            throw new Error(`HTTP ${response.status}`)
        const payload = await response.json()
        if (payload.code !== undefined && payload.code !== 0)
            throw new Error(payload.message || '请求失败')
        return payload.data ?? payload
    }
    finally
    {
        clearTimeout(timer)
    }
}

// 界面中文成色 -> 后端 ItemCondition 枚举
const conditionMap = { '全新': 'BRAND_NEW', '9成新': 'LIKE_NEW', '8成新': 'LIGHTLY_USED', '有明显使用痕迹': 'HEAVILY_USED' }
// 界面中文分类 -> 后端 category.id（注意：服饰鞋包/美妆个护 目前都归到 cat-daily）
const categoryMap = { '数码电子': 'cat-electronics', '书籍教材': 'cat-textbook', '生活用品': 'cat-daily', '运动户外': 'cat-sports', '服饰鞋包': 'cat-daily', '美妆个护': 'cat-daily', '其他': 'cat-other' }

export const api =
{
    request,
    /** 登录，返回 { token, user } */
    async login(body)
    {
        return request('/auth/login', { method: 'POST', body: JSON.stringify({ studentId: body.studentId || body.username, password: body.password }) })
    },
    /** 注册：缺省字段自动补齐（昵称取学号后 4 位、学院填“待补充”） */
    async register(body)
    {
        const studentId = body.studentId || body.username
        return request('/auth/register', { method: 'POST', body: JSON.stringify({ studentId, nickname: body.nickname || studentId.slice(-4), realName: body.realName || body.nickname || '校园用户', college: body.college || '待补充', password: body.password }) })
    },
    /** 商品列表/搜索，params 支持 q 与 category */
    async listItems(params = {})
    {
        return request(`/items?${new URLSearchParams(params)}`)
    },
    /** 商品详情 */
    async getItem(id)
    {
        return request(`/items/${id}`)
    },
    /** 发布商品：把中文成色/分类翻译成后端枚举与分类 id 后提交（新商品为草稿，需再提交审核） */
    async createItem(body)
    {
        const payload = { categoryId: body.categoryId || categoryMap[body.category] || 'cat-other', title: body.title, description: body.description, price: Number(body.price), itemCondition: body.itemCondition || conditionMap[body.condition] || 'LIKE_NEW', deliveryMethod: body.deliveryMethod || 'IN_PERSON' }
        return request('/items', { method: 'POST', body: JSON.stringify(payload) })
    },
    /** 收藏（POST）或取消收藏（DELETE） */
    async favorite(id, active)
    {
        return request(`/items/${id}/favorite`, { method: active ? 'POST' : 'DELETE' })
    },
    /** 我的订单列表 */
    async listOrders()
    {
        return request('/orders')
    },
    /** 下单：交付时间固定填“现在 + 1 天”，地点填“校内待约定”（演示用的简化处理） */
    async createOrder(itemId)
    {
        return request('/orders', { method: 'POST', body: JSON.stringify({ itemId, agreedDeliveryTime: new Date(Date.now() + 86400000).toISOString().slice(0, 19), agreedDeliveryPlace: '校内待约定' }) })
    },
    // 注意：后端目前没有 /messages 接口，此方法调用会 404，属于预留代码。
    /** 站内消息列表（预留） */
    async listMessages()
    {
        return request('/messages')
    },
    /** 管理端：待审核商品列表 */
    async adminAudit()
    {
        return request('/admin/items/pending')
    },
    /** 管理端：审核商品，approved=false 时带上驳回理由 */
    async approveItem(id, approved = true, rejectReason = '')
    {
        return request(`/admin/items/${id}/audit`, { method: 'POST', body: JSON.stringify({ approved, rejectReason }) })
    }
}

export { tokenKey }