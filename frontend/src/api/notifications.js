/*
 * S5 站内通知 API（后端 com.campus.trade.notify）。
 *
 * 复用 client.js 暴露的 api.request：自动带 JWT、5 秒超时、解包 {code,message,data} 信封。
 * 这里只新增接口，不修改 client.js —— 组员正在改的消息/收藏相关方法保持原样。
 * 注意：client.js 只把 request 挂在 api 对象上（没有具名导出），所以这里从 api 取。
 */

import { api } from './client'

const request = api.request

export const notificationApi =
{
    /**
     * 本人通知分页列表（API-24）。
     * @param {{page?: number, pageSize?: number, unreadOnly?: boolean}} query
     */
    list({ page = 1, pageSize = 10, unreadOnly = false } = {})
    {
        const params = new URLSearchParams({ page: String(page), pageSize: String(pageSize), unreadOnly: String(unreadOnly) })
        return request(`/notifications?${params.toString()}`)
    },
    /** 未读数量 */
    unreadCount()
    {
        return request('/notifications/unread-count')
    },
    /** 标记单条已读（只能标记本人的） */
    markRead(id)
    {
        return request(`/notifications/${id}/read`, { method: 'PUT' })
    },
    /** 一键全部已读 */
    markAllRead()
    {
        return request('/notifications/read-all', { method: 'PUT' })
    },

    // ---- 以下为管理端能力，非 ADMIN 会被后端 403，界面据此隐藏 ----

    /** 补发队列（默认 JSON 里的 status 为空表示不限） */
    outbox(status = '')
    {
        const query = status ? `?status=${encodeURIComponent(status)}&limit=50` : '?limit=50'
        return request(`/admin/notifications/outbox${query}`)
    },
    /** 队列积压统计 */
    stats()
    {
        return request('/admin/notifications/stats')
    },
    /** 立即执行一次补发任务 */
    relay()
    {
        return request('/admin/notifications/relay', { method: 'POST' })
    },
    /** 立即执行一次状态扫描补偿 */
    scan()
    {
        return request('/admin/notifications/scan', { method: 'POST' })
    },
    /** 手动补发某条事件 */
    retry(id)
    {
        return request(`/admin/notifications/outbox/${id}/retry`, { method: 'POST' })
    },
    /** 定时任务执行留痕 */
    tasks()
    {
        return request('/admin/notifications/tasks')
    },
    /** 通道自检 / 故障注入演示 */
    selfTest(failTimes = 0)
    {
        return request(`/admin/notifications/self-test?failTimes=${failTimes}`, { method: 'POST' })
    }
}
