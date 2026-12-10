/*
 * 顶栏「消息」未读角标（纯前端实现，不新增任何后端接口）。
 *
 * 数据来源只有一条真实接口 GET /api/notifications/unread-count（S5 通知中心的同一张表），
 * 不伪造数字：后端未启动、未登录或网络异常时保持上一次的值并静默等待下一轮（Q-15）。
 *
 * 「点开查看后红点消失」的判定放在本地：
 * 每个账号在 localStorage 里记住最近一次进入消息中心时的未读数（seen），
 * 只有出现比它更大的未读数才算「有新消息」，图标才重新闪烁。
 * 这样不必把通知批量改成已读，未读筛选和 FR-11-03 的未读持久化都保持原样。
 */
import { computed, onBeforeUnmount, ref } from 'vue'
import { notificationApi } from '../api/notifications'

// 30 秒轮询一次：既能及时提醒，又不会把接口打满。
const POLL_MS = 30000
// 未读数超过 99 时角标显示 99+，避免把顶栏撑开。
const MAX_VISIBLE = 99

export function useMessageBadge() {
  const unread = ref(0)
  const seen = ref(0)
  const accountId = ref('')
  let timer = null
  // 版本号：账号切换或连续刷新时，丢弃过期的响应，避免旧数字覆盖新数字。
  let revision = 0

  const hasNew = computed(() => unread.value > 0 && unread.value > seen.value)
  const badgeText = computed(() => (unread.value > MAX_VISIBLE ? MAX_VISIBLE + '+' : String(unread.value)))

  function storageKey() {
    return 'campus-message-seen-' + accountId.value
  }

  function persistSeen() {
    if (!accountId.value) return
    try {
      localStorage.setItem(storageKey(), String(seen.value))
    } catch {
      // 隐私模式禁用存储时忽略：只是丢失「已查看」的跨刷新记忆，功能不受影响。
    }
  }

  function restoreSeen() {
    try {
      const saved = Number(localStorage.getItem(storageKey()))
      return Number.isFinite(saved) && saved > 0 ? saved : 0
    } catch {
      return 0
    }
  }

  /** 读取未读数；失败返回 null（调用方据此保留旧值）。 */
  async function fetchUnread() {
    const ticket = ++revision
    try {
      const data = await notificationApi.unreadCount()
      if (ticket !== revision) return null
      const count = Number(data?.unread)
      return Number.isFinite(count) && count >= 0 ? Math.floor(count) : 0
    } catch {
      return null
    }
  }

  /** 自动轮询用：只更新数字，不动「已查看」基准。 */
  async function refresh() {
    // 未登录（或已退出）时不再发请求，避免把上一位用户的数字写回来。
    if (!accountId.value) return
    const count = await fetchUnread()
    if (count === null) return
    unread.value = count
    // 已读会让未读数下降；基准也要跟着下调，否则之后一条新消息会被旧基准吃掉。
    if (seen.value > count) {
      seen.value = count
      persistSeen()
    }
  }

  /** 进入消息中心时调用：以最新未读数为基准，红点随之熄灭。 */
  async function markSeen() {
    if (!accountId.value) return
    const count = await fetchUnread()
    if (count === null) {
      // 接口不可用时退化为用本地已知的数字收尾，至少不让红点一直闪。
      seen.value = unread.value
    } else {
      unread.value = count
      seen.value = count
    }
    persistSeen()
  }

  /** 登录/恢复会话后开始跟踪；换账号会先停掉上一轮计时器。 */
  function start(userId) {
    stop()
    if (!userId) return
    accountId.value = userId
    unread.value = 0
    seen.value = restoreSeen()
    refresh()
    timer = setInterval(() => {
      // 页面在后台时不轮询，回到前台由 visibilitychange 补一次。
      if (typeof document === 'undefined' || document.visibilityState === 'visible') refresh()
    }, POLL_MS)
  }

  /** 退出登录时清空，避免把上一位用户的数字留在顶栏。 */
  function stop() {
    if (timer) {
      clearInterval(timer)
      timer = null
    }
    revision++
    accountId.value = ''
    unread.value = 0
    seen.value = 0
  }

  function onVisibilityChange() {
    if (document.visibilityState === 'visible' && accountId.value) refresh()
  }

  if (typeof document !== 'undefined') document.addEventListener('visibilitychange', onVisibilityChange)
  onBeforeUnmount(() => {
    if (typeof document !== 'undefined') document.removeEventListener('visibilitychange', onVisibilityChange)
    stop()
  })

  return { unread, seen, hasNew, badgeText, start, stop, refresh, markSeen }
}
