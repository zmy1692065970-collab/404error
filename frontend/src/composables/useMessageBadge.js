import { computed, onBeforeUnmount, ref } from 'vue'
import { notificationApi } from '../api/notifications'

import { api } from '../api/client'

const POLL_MS = 30000

export function useMessageBadge(canReadTrades) {
  const notices = ref(0), chats = ref(0)
  const unread = computed(() => notices.value + chats.value)
  const badgeText = computed(() => unread.value > 99 ? '99+' : String(unread.value))
  let accountId = ''
  let timer = null
  let revision = 0

  async function refresh() {
    if (!accountId) return
    const ticket = ++revision
    const [notice, chat] = await Promise.allSettled([
      notificationApi.unreadCount(), canReadTrades.value ? api.request('/consultations/unread-count') : 0,
    ])
    if (ticket !== revision) return
    if (notice.status === 'fulfilled' && Number.isSafeInteger(notice.value?.unread)) notices.value = notice.value.unread
    if (chat.status === 'fulfilled' && Number.isSafeInteger(chat.value)) chats.value = chat.value
  }

  function refreshIfVisible() {
    if (document.visibilityState === 'visible') refresh()
  }

  function start(userId) {
    stop()
    if (!userId) return
    accountId = userId
    refresh()
    timer = setInterval(refreshIfVisible, POLL_MS)
  }

  function stop() {
    clearInterval(timer)
    timer = null
    revision++
    accountId = ''
    notices.value = 0
    chats.value = 0
  }

  if (typeof document !== 'undefined') document.addEventListener('visibilitychange', refreshIfVisible)
  onBeforeUnmount(() => {
    if (typeof document !== 'undefined') document.removeEventListener('visibilitychange', refreshIfVisible)
    stop()
  })

  return { unread, notices, chats, badgeText, start, stop, refresh }
}
