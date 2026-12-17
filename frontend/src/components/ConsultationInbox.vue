<script setup>
/*
 * 商品咨询：两种渲染模式共用一份数据逻辑。
 *
 * 1) focused=false —— 消息中心的「商品咨询」标签页：左侧会话列表 + 右侧气泡对话（本次改版）。
 * 2) focused=true  —— 订单协商弹窗里的紧凑聊天窗（沿用原协商面板结构与样式，勿改动其类名）。
 *
 * 两种模式都定时更新当前会话，回看历史时保留阅读位置。
 */
import { onMounted, onBeforeUnmount, nextTick, ref } from 'vue'
import { ArrowLeft, ChatDotRound, Refresh, Promotion, Warning } from '@element-plus/icons-vue'
import WantedChatActions from './WantedChatActions.vue'
import { api, tokenKey } from '../api/client'

const props = defineProps({ userId: { type: String, required: true }, initial: Object, focused: Boolean, canPublish: Boolean })
const emit = defineEmits(['expired', 'item', 'publish', 'read'])
const threads = ref([])
const active = ref(props.initial || null)
const messages = ref([])
const historyList = ref(null)
const hasNewMessages = ref(false)
const draft = ref('')
const drafts = new Map()
const readThrough = new Map()
const listError = ref('')
const messageError = ref('')
const sendError = ref('')
const loadingList = ref(false)
const loadingMessages = ref(false)
const sending = ref(false)
const token = localStorage.getItem(tokenKey)
let mounted = true
let messageRevision = 0
let selectionRevision = 0
const current = () => mounted && token === localStorage.getItem(tokenKey)

/** 头像占位：取昵称首字，空值兜底。 */
function initial(name) {
  const text = String(name || '').trim()
  return text ? text.slice(0, 1) : '?'
}

/** 是否是自己发的消息：决定气泡靠左还是靠右。 */
function isMine(message) {
  return message.senderId === props.userId
}

function formatTime(value) {
  if (!value) return ''
  const text = String(value)
  return /^\d{4}-\d{2}-\d{2}/.test(text) ? text.replace('T', ' ').slice(0, 16) : text
}

function handleError(error, target) {
  target.value = error.message
  if (error.status === 401) emit('expired', error)
}

async function loadList() {
  if (loadingList.value) return
  loadingList.value = true
  listError.value = ''
  try {
    const rows = await api.request('/consultations')
    if (current()) {
      threads.value = rows
      const latest = rows.find(thread => thread.id === active.value?.id)
      if (latest) active.value = latest
    }
  } catch (error) {
    if (current()) handleError(error, listError)
  } finally {
    if (current()) loadingList.value = false
  }
}

function nearBottom(list) {
  return list.scrollHeight - list.scrollTop - list.clientHeight < 32
}

function showLatest() {
  const list = historyList.value
  if (list) list.scrollTop = list.scrollHeight
  hasNewMessages.value = false
}

let fetching = false
async function loadMessages(background = false) {
  const revision = ++messageRevision
  const path = '/consultations/' + active.value.id + '/messages'
  fetching = true
  loadingMessages.value = background !== true
  messageError.value = ''
  try {
    const rows = await api.request(path)
    if (current() && revision === messageRevision) {
      const list = historyList.value
      const atBottom = !list || nearBottom(list)
      const changed = messages.value.at(-1)?.id !== rows.at(-1)?.id
      messages.value = rows
      if (changed && atBottom) {
        await nextTick()
        if (current() && revision === messageRevision) showLatest()
      } else if (changed) hasNewMessages.value = true
      const last = rows.at(-1)?.id
      if (!document.hidden && current() && revision === messageRevision && last && readThrough.get(path) !== last) {
        await api.request('/consultations/' + active.value.id + '/read/' + last, { method: 'PUT' })
        readThrough.set(path, last)
        if (current()) emit('read')
        if (current() && revision === messageRevision && !props.focused) await loadList()
      }
    }
  } catch (error) {
    if (current() && revision === messageRevision) handleError(error, messageError)
  } finally {
    if (current() && revision === messageRevision) {
      loadingMessages.value = false
      fetching = false
    }
  }
}

function select(thread) {
  if (active.value?.id === thread?.id) return
  selectionRevision++
  if (active.value) drafts.set(active.value.id, draft.value)
  active.value = thread
  draft.value = drafts.get(thread?.id) || ''
  sendError.value = ''
  messages.value = []
  hasNewMessages.value = false
  sending.value = false
  if (thread) loadMessages()
  else {
    messageRevision++
    fetching = loadingMessages.value = false
  }
}

async function send() {
  const content = draft.value.trim()
  if (!content || sending.value) return
  const revision = selectionRevision
  const threadId = active.value.id
  sending.value = true
  sendError.value = ''
  try {
    await api.request('/consultations/' + active.value.id + '/messages', {
      method: 'POST',
      body: JSON.stringify({ content }),
    })
    if (selectionRevision !== revision && drafts.get(threadId)?.trim() === content) drafts.delete(threadId)
    if (!current() || selectionRevision !== revision) return
    draft.value = ''
    await loadMessages()
  } catch (error) {
    if (current() && selectionRevision === revision) handleError(error, sendError)
  } finally {
    if (current() && selectionRevision === revision) sending.value = false
  }
}

let pollTimer
onMounted(() => {
  if (!props.focused) loadList()
  pollTimer = window.setInterval(() => {
    if (!document.hidden && !props.focused) loadList()
    if (active.value && !document.hidden && !fetching) loadMessages(true)
  }, 3000)
  if (active.value) loadMessages()
})
onBeforeUnmount(() => {
  window.clearInterval(pollTimer)
  mounted = false
})
</script>

<template>
  <!-- 模式一：订单协商弹窗内的紧凑聊天 -->
  <section v-if="focused" class="negotiation-inbox">
    <section v-if="active" class="negotiation-chat">
      <div class="split-title">
        <div>
          <small>与 {{ active.peerNickname }} 的对话</small>
        </div>
      </div>
      <el-alert v-if="messageError" :title="messageError" type="error" :closable="false" />
      <ol ref="historyList" class="chat-history" aria-live="polite">
        <li v-if="!messages.length" class="empty-chat">还没有消息，可以先说说你的想法。</li>
        <li v-for="message in messages" :key="message.id" :class="{ 'own-bubble': isMine(message) }">
          <small>{{ isMine(message) ? '我' : active.peerNickname }} · {{ formatTime(message.createdAt) }}</small>
          <p>{{ message.content }}</p>
        </li>
      </ol>
      <form @submit.prevent="send">
        <el-input
          v-model="draft"
          type="textarea"
          aria-label="咨询内容"
          placeholder="输入协商消息…"
          maxlength="1000"
          show-word-limit
          :rows="2"
          :disabled="sending"
        />
        <el-alert v-if="sendError" :title="sendError" type="error" :closable="false" />
        <el-button type="primary" native-type="submit" :loading="sending" :disabled="!draft.trim()">发送</el-button>
      </form>
    </section>
    <div v-else class="chat-state">正在加载协商会话…</div>
  </section>

  <!-- 模式二：消息中心的商品咨询页 -->
  <section v-else class="consult-card" :class="{ 'thread-open': active }">
    <aside class="thread-panel">
      <div class="panel-head">
        <div>
          <h2>咨询会话 <small>{{ threads.length }}</small></h2>
        </div>
        <button type="button" class="chat-tool" aria-label="刷新会话列表" title="刷新会话列表" @click="loadList"><el-icon><Refresh /></el-icon></button>
      </div>

      <el-alert v-if="listError" :title="listError" type="error" :closable="false" show-icon />

      <div v-else-if="!threads.length && !loadingList" class="panel-empty">
        <el-icon><ChatDotRound /></el-icon>
        <h3>还没有咨询</h3>
        <p>从商品详情或校园求购发起私聊。</p>
      </div>

      <ul v-else class="thread-list">
        <li v-for="thread in threads" :key="thread.id">
          <button
            class="thread-row"
            :class="{ active: active?.id === thread.id }"
            :aria-pressed="active?.id === thread.id"
            @click="select(thread)"
          >
            <span class="thread-avatar">{{ initial(thread.peerNickname) }}</span>
            <span class="thread-info">
              <strong>{{ thread.wantedId ? '求购 · ' : '' }}{{ thread.itemTitle }}</strong>
              <small class="thread-preview">{{ thread.peerNickname }}<template v-if="thread.lastMessage"> · {{ thread.lastMessage }}</template></small>
            </span>
            <strong v-if="thread.unreadCount" class="thread-unread" :aria-label="thread.unreadCount + ' 条未读'">{{ thread.unreadCount }}</strong>
          </button>
        </li>
      </ul>
    </aside>

    <section v-if="active" class="consult-dialogue" aria-label="当前对话">
      <header class="conv-head">
        <button type="button" class="chat-tool thread-back" aria-label="返回会话列表" @click="select(null)"><el-icon><ArrowLeft /></el-icon></button>
        <div class="conv-title">
          <h3>{{ active.peerNickname }}</h3>
          <p>{{ active.wantedId ? '求购 · ' : '' }}{{ active.itemTitle }}</p>
        </div>
        <button type="button" class="chat-tool" aria-label="刷新当前对话" title="刷新当前对话" :disabled="loadingMessages" @click="loadMessages()"><el-icon><Refresh /></el-icon></button>
      </header>

      <el-alert v-if="messageError" :title="messageError" type="error" :closable="false" show-icon />

      <div v-else-if="loadingMessages && !messages.length" class="chat-state" aria-busy="true">
        正在加载消息…
      </div>
      <div v-else-if="!messages.length" class="chat-state">
        <el-icon><ChatDotRound /></el-icon>
        <p>还没有消息，可以先问问商品情况。</p>
      </div>
      <ol v-if="messages.length" ref="historyList" class="chat-history" aria-live="polite"
          @scroll="hasNewMessages && nearBottom($event.currentTarget) && (hasNewMessages = false)">
        <li v-for="message in messages" :key="message.id" class="chat-item" :class="{ mine: isMine(message) }">
          <span class="chat-avatar">{{ initial(isMine(message) ? '我' : active.peerNickname) }}</span>
          <div class="message-content">
            <div class="chat-meta">
              <span>{{ isMine(message) ? '我' : active.peerNickname }}</span>
              <time>{{ formatTime(message.createdAt) }}</time>
            </div>
            <div v-if="message.sharedItemId" class="message-text shared-product">
              <strong>{{ message.content }}</strong>
              <el-button v-if="message.itemStatus === 'LISTED'" size="small" @click="emit('item', message.sharedItemId)">{{ isMine(message) ? '查看商品' : '核对商品并购买' }}</el-button>
              <small v-else>商品已不可购买</small>
            </div>
            <p v-else class="message-text">{{ message.content }}</p>
          </div>
        </li>
      </ol>

      <el-button v-if="hasNewMessages" text type="primary" @click="showLatest">有新消息，查看最新</el-button>
      <form class="composer" @submit.prevent="send">
        <el-input
          v-model="draft"
          type="textarea"
          aria-label="咨询内容"
          :placeholder="'给' + active.peerNickname + '发消息…'"
          maxlength="1000"
          show-word-limit
          :rows="2"
          resize="none"
          :disabled="sending"
        />
        <el-alert v-if="sendError" :title="sendError" type="error" :closable="false" />
        <WantedChatActions v-if="active.wantedId && active.sellerId === userId && canPublish && !active.closed"
          :key="active.id" :thread-id="active.id" :shared-ids="messages.map(m => m.sharedItemId).filter(Boolean)"
          @publish="emit('publish')" @shared="loadMessages()" @expired="e => emit('expired',e)" />
        <div class="composer-actions">
          <p class="composer-hint"><el-icon><Warning /></el-icon>确认身份后再转账</p>
          <el-button type="primary" native-type="submit" :loading="sending" :disabled="!draft.trim()">
            <el-icon><Promotion /></el-icon>发送消息
          </el-button>
        </div>
      </form>
    </section>

    <div v-else class="consult-placeholder">
      <el-icon><ChatDotRound /></el-icon>
      <h3>{{ threads.length ? '选择会话，继续聊天' : '暂无对话' }}</h3>
    </div>
  </section>
</template>

<style scoped>
.shared-product { display: grid; justify-items: start; gap: 8px; }
.consult-card {
  display: grid;
  grid-template-columns: clamp(240px, 28%, 310px) minmax(0, 1fr);
  height: clamp(460px, 59dvh, 660px);
  margin: 16px 0 36px;
  overflow: hidden;
  background: white;
  border: 1px solid #dbe3dd;
  border-radius: 16px;
  box-shadow: 0 8px 24px rgb(24 48 39 / 5%);
  color: var(--ink);
}
.thread-panel, .consult-dialogue { display: flex; flex-direction: column; min-height: 0; min-width: 0; }
.thread-panel { background: #f9faf7; border-right: 1px solid var(--line); }
.panel-head, .conv-head { display: flex; flex: none; align-items: center; justify-content: space-between; gap: 10px; min-height: 70px; padding: 12px 18px; border-bottom: 1px solid var(--line); }
.panel-head h2, .conv-title h3 { margin: 0; font-size: 17px; line-height: 1.4; color: var(--green); }
.panel-head small { margin-left: 3px; font-size: 12px; font-weight: 500; color: #50665a; }
.conv-head { padding-inline: 22px; }
.conv-title { min-width: 0; flex: 1; }
.conv-title p { margin: 2px 0 0; color: #627068; font-size: 13px; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.chat-tool { flex: none; display: grid; place-items: center; width: 34px; height: 34px; border-radius: 8px; color: #53675b; font-size: 17px; }
.chat-tool:hover { background: var(--mint); }
.thread-back { display: none; }
.thread-list { overflow: auto; padding: 8px; margin: 0; list-style: none; }
.thread-row { width: 100%; display: flex; align-items: center; gap: 10px; padding: 13px 10px; text-align: left; border-radius: 9px; }
.thread-row:hover { background: #f0f3ed; }
.thread-row.active { background: #e4ede5; box-shadow: inset 3px 0 var(--green-2); }
.thread-row:focus-visible, .chat-tool:focus-visible { outline: 2px solid var(--green-2); outline-offset: -2px; }
.thread-avatar, .chat-avatar { flex: none; display: grid; place-items: center; border-radius: 12px; background: #e1eae1; color: #395847; font-weight: 600; }
.thread-avatar { width: 36px; height: 36px; }
.thread-info { flex: 1; min-width: 0; display: grid; gap: 4px; }
.thread-info strong, .thread-preview { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.thread-info strong { font-size: 14px; }
.thread-preview, .panel-empty p { color: #65736a; font-size: 12px; }
.thread-unread { padding: 2px 7px; background: var(--green); color: white; font-size: 12px; border-radius: 12px; }
.consult-dialogue, .consult-placeholder { background: #f4f6f2; }
.conv-head, .composer { background: #fff; }
.consult-dialogue .chat-history { flex: 1; min-height: 0; overflow: auto; list-style: none; display: flex; flex-direction: column; gap: 16px; padding: 20px 22px; margin: 0; scrollbar-width: thin; }
.chat-item { display: flex; align-items: flex-start; gap: 9px; }
.chat-item.mine, .mine .chat-meta { flex-direction: row-reverse; }
.chat-avatar { width: 30px; height: 30px; border-radius: 10px; font-size: 12px; }
.mine .chat-avatar { background: #d2e3d7; }
.message-content { min-width: 0; max-width: 78%; display: flex; flex-direction: column; align-items: flex-start; gap: 4px; }
.mine .message-content { align-items: flex-end; }
.chat-meta { display: flex; gap: 8px; align-items: baseline; flex-wrap: wrap; font-size: 11px; color: #637068; }
.message-text { margin: 0; padding: 9px 13px; border-radius: 2px 13px 13px; background: white; border: 1px solid var(--line); color: var(--ink); font-size: 14px; line-height: 1.6; white-space: pre-wrap; overflow-wrap: anywhere; max-width: 100%; }
.mine .message-text { border-radius: 13px 2px 13px 13px; background: var(--green); color: white; border-color: var(--green); }
.panel-empty, .chat-state, .consult-placeholder { display: grid; place-content: center; justify-items: center; gap: 8px; padding: 16px; text-align: center; color: #607268; }
.chat-state, .panel-empty { flex: 1; }
.chat-state p, .panel-empty p, .panel-empty h3, .consult-placeholder h3 { margin: 0; }
.chat-state, .panel-empty h3, .consult-placeholder h3 { font-size: 14px; }
.chat-state > .el-icon, .consult-placeholder > .el-icon, .panel-empty > .el-icon { width: 46px; height: 46px; font-size: 23px; color: #51715e; background: #e4ece3; border-radius: 15px; }
.composer { margin-top: auto; flex: none; border-top: 1px solid var(--line); padding: 12px 20px; display: grid; gap: 8px; }
.composer :deep(.el-textarea__inner) { box-shadow: none; padding: 8px 10px 16px; background: #f6f8f5; border-radius: 8px; font-size: 14px; }
.composer :deep(.el-textarea__inner:focus) { box-shadow: inset 0 0 0 1px var(--green-2); }
.composer :deep(.el-input__count) { background: transparent; font-size: 10px; }
.composer-actions { display: flex; gap: 10px; align-items: center; justify-content: space-between; }
.composer-hint { display: flex; align-items: center; gap: 5px; margin: 0; font-size: 12px; color: #746545; }
.composer-actions .el-button { --el-button-bg-color: var(--green); --el-button-border-color: var(--green); --el-button-hover-bg-color: var(--green-2); --el-button-disabled-bg-color: #e7eee8; --el-button-disabled-border-color: #e7eee8; --el-button-disabled-text-color: #62736a; border-radius: 8px; }
.composer-actions .el-button .el-icon { margin-right: 5px; }
@media (max-width: 700px) {
  .consult-card { grid-template-columns: minmax(0, 1fr); height: clamp(350px, 66dvh, 560px); margin-block: 12px 24px; }
  .thread-panel { border-right: 0; }
  .thread-open .thread-panel, .consult-placeholder { display: none; }
  .thread-back { display: grid; }
  .conv-head { min-height: 60px; padding: 8px 12px; }
  .consult-dialogue .chat-history { padding: 14px 12px; }
  .composer { padding: 10px 12px; }
}

/* ===== 模式一：订单协商弹窗内的紧凑聊天（沿用原有结构与样式） ===== */
.negotiation-chat { display: flex; flex-direction: column; padding: 0 22px 14px; }
.negotiation-chat .split-title { padding: 16px 0 7px; }
.negotiation-chat .split-title small { font-size: 13px; font-weight: 600; color: var(--green); }
.negotiation-chat .chat-history { display: flex; flex-direction: column; gap: 12px; height: clamp(110px, 26dvh, 232px); margin: 0 0 12px; padding: 6px 3px; scrollbar-width: thin; }
.negotiation-chat .chat-history li { align-self: flex-start; max-width: 84%; margin: 0; }
.negotiation-chat .chat-history .own-bubble { align-self: flex-end; text-align: right; }
.negotiation-chat .chat-history small { font-size: 11px; line-height: 1.5; color: #68776f; }
.negotiation-chat .chat-history p { width: fit-content; margin: 3px 0 0; padding: 8px 12px; border-radius: 2px 12px 12px; background: #f1f3ef; color: var(--ink); text-align: left; font-size: 14px; line-height: 1.55; }
.negotiation-chat .own-bubble p { margin-left: auto; background: #e2eee6; border-radius: 12px 2px 12px 12px; }
.negotiation-chat .chat-history .empty-chat { align-self: center; margin: auto; font-size: 13px; color: #657269; }
.negotiation-chat form { padding: 9px; border: 1px solid #cbd6ce; border-radius: 12px; display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 8px; align-items: end; }
.negotiation-chat form:focus-within { border-color: var(--green-2); }
.negotiation-chat form :deep(.el-textarea__inner) { padding: 2px 4px 15px; box-shadow: none; resize: none; }
.negotiation-chat form :deep(.el-input__count) { bottom: 0; font-size: 10px; }
.negotiation-chat form .el-alert { grid-column: 1 / -1; }
.negotiation-chat form .el-button { grid-column: 2; border-radius: 8px; --el-button-bg-color: var(--green); --el-button-border-color: var(--green); --el-button-hover-bg-color: var(--green-2); --el-button-disabled-bg-color: #e5ebe6; --el-button-disabled-border-color: #e5ebe6; --el-button-disabled-text-color: #66746b; }
@media (max-width: 480px) {
  .negotiation-chat { padding-inline: 15px; }
}
</style>
