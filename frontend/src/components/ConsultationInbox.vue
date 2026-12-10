<script setup>
/*
 * 商品咨询（买卖双方的会话列表 + 对话窗口）。
 *
 * 本次改造只动展示层：会话列表加头像与选中态、聊天气泡区分「我 / 对方」、
 * 空态与加载态、发送区排版。接口路径、刷新逻辑、过期令牌处理都保持原样。
 */
import { onMounted, onBeforeUnmount, ref } from 'vue'
import { ArrowRight, ChatDotRound, Warning } from '@element-plus/icons-vue'
import { api, tokenKey } from '../api/client'

const props = defineProps({ userId: { type: String, required: true }, initial: Object })
const emit = defineEmits(['expired'])
const threads = ref([])
const active = ref(props.initial || null)
const messages = ref([])
const draft = ref('')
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
    if (current()) threads.value = rows
  } catch (error) {
    if (current()) handleError(error, listError)
  } finally {
    if (current()) loadingList.value = false
  }
}

async function loadMessages() {
  const revision = ++messageRevision
  const path = '/consultations/' + active.value.id + '/messages'
  loadingMessages.value = true
  messageError.value = ''
  try {
    const rows = await api.request(path)
    if (current() && revision === messageRevision) messages.value = rows
  } catch (error) {
    if (current() && revision === messageRevision) handleError(error, messageError)
  } finally {
    if (current() && revision === messageRevision) loadingMessages.value = false
  }
}

function select(thread) {
  if (active.value?.id === thread.id) return
  selectionRevision++
  active.value = thread
  draft.value = ''
  sendError.value = ''
  messages.value = []
  sending.value = false
  loadMessages()
}

async function send() {
  const content = draft.value.trim()
  if (!content || sending.value) return
  const revision = selectionRevision
  sending.value = true
  sendError.value = ''
  try {
    await api.request('/consultations/' + active.value.id + '/messages', {
      method: 'POST',
      body: JSON.stringify({ content }),
    })
    if (!current() || selectionRevision !== revision) return
    draft.value = ''
    await loadMessages()
  } catch (error) {
    if (current() && selectionRevision === revision) handleError(error, sendError)
  } finally {
    if (current() && selectionRevision === revision) sending.value = false
  }
}

onMounted(() => {
  loadList()
  if (active.value) loadMessages()
})
onBeforeUnmount(() => {
  mounted = false
})
</script>

<template>
  <section class="consult-card">
    <!-- 左侧：会话列表 -->
    <aside class="thread-panel">
      <div class="panel-head">
        <div>
          <h2>商品咨询</h2>
          <p>{{ threads.length }} 个会话</p>
        </div>
        <el-button size="small" :loading="loadingList" @click="loadList">刷新</el-button>
      </div>

      <el-alert v-if="listError" :title="listError" type="error" :closable="false" show-icon />

      <div v-else-if="!threads.length && !loadingList" class="panel-empty">
        <el-icon><ChatDotRound /></el-icon>
        <h3>还没有咨询</h3>
        <p>在商品详情页点「咨询卖家」即可开始对话。</p>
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
              <strong>{{ thread.itemTitle }}</strong>
              <small>{{ thread.peerNickname }}</small>
            </span>
            <el-icon class="thread-arrow"><ArrowRight /></el-icon>
          </button>
        </li>
      </ul>
    </aside>

    <!-- 右侧：对话窗口 -->
    <section v-if="active" class="conversation">
      <header class="conv-head">
        <div class="conv-title">
          <h3>{{ active.itemTitle }}</h3>
          <p>与 {{ active.peerNickname }} 的对话</p>
        </div>
        <el-button size="small" :loading="loadingMessages" @click="loadMessages">刷新</el-button>
      </header>

      <el-alert v-if="messageError" :title="messageError" type="error" :closable="false" show-icon />

      <div v-else-if="loadingMessages && !messages.length" class="chat-state" aria-busy="true">
        正在加载消息…
      </div>
      <div v-else-if="!messages.length" class="chat-state">
        <el-icon><ChatDotRound /></el-icon>
        <p>还没有消息，可以先问问商品情况。</p>
      </div>
      <ol v-else class="chat-history" aria-live="polite">
        <li v-for="message in messages" :key="message.id" class="chat-item" :class="{ mine: isMine(message) }">
          <span class="chat-avatar">{{ initial(isMine(message) ? '我' : active.peerNickname) }}</span>
          <div class="chat-body">
            <div class="chat-meta">
              <span>{{ isMine(message) ? '我' : active.peerNickname }}</span>
              <time>{{ formatTime(message.createdAt) }}</time>
            </div>
            <p class="bubble">{{ message.content }}</p>
          </div>
        </li>
      </ol>

      <form class="composer" @submit.prevent="send">
        <p class="composer-hint">
          <el-icon><Warning /></el-icon>
          请勿在未确认身份前进行转账。
        </p>
        <el-input
          v-model="draft"
          type="textarea"
          aria-label="咨询内容"
          placeholder="输入咨询内容"
          maxlength="1000"
          show-word-limit
          :rows="3"
          :disabled="sending"
        />
        <el-alert v-if="sendError" :title="sendError" type="error" :closable="false" />
        <div class="composer-actions">
          <el-button type="primary" native-type="submit" :loading="sending" :disabled="!draft.trim()">
            发送消息
          </el-button>
        </div>
      </form>
    </section>

    <!-- 右侧占位：还没选中会话 -->
    <div v-else class="conversation placeholder">
      <el-icon><ChatDotRound /></el-icon>
      <h3>{{ threads.length ? '选择左侧的一条咨询' : '还没有进行中的咨询' }}</h3>
      <p>{{ threads.length ? '点击后即可查看历史消息并继续对话。' : '从商品详情页点「咨询卖家」开始第一段对话。' }}</p>
    </div>
  </section>
</template>

<style scoped>
.consult-card {
  display: grid;
  grid-template-columns: minmax(240px, 1fr) minmax(0, 2fr);
  gap: 18px;
  align-items: start;
}

.thread-panel,
.conversation {
  background: #fff;
  border-radius: 16px;
  box-shadow: 0 12px 32px rgba(21, 61, 50, 0.08);
  padding: 18px 20px 20px;
}

.thread-panel {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.panel-head,
.conv-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  padding-bottom: 12px;
  border-bottom: 1px solid #eef1ef;
}

.panel-head h2,
.conv-head h3 {
  margin: 0 0 3px;
  font-size: 15px;
  color: #22332d;
}

.panel-head p,
.conv-head p {
  margin: 0;
  font-size: 12px;
  color: #8a9a94;
}

/* 会话列表 */
.thread-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 6px;
  max-height: 30rem;
  overflow: auto;
}

.thread-row {
  display: flex;
  align-items: center;
  gap: 10px;
  width: 100%;
  text-align: left;
  padding: 10px 12px;
  border-radius: 12px;
  border: 1px solid transparent;
  transition: background 0.2s, border-color 0.2s;
  overflow-wrap: anywhere;
}

.thread-row:hover {
  background: #f6f9f7;
}

.thread-row.active {
  background: #eef5f0;
  border-color: #d6e5dc;
}

.thread-avatar,
.chat-avatar {
  flex: 0 0 auto;
  width: 32px;
  height: 32px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  font-size: 13px;
  font-weight: 600;
  background: #eef4f0;
  color: #2d6653;
}

.thread-info {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
  flex: 1 1 auto;
}

.thread-info strong {
  font-size: 13px;
  color: #22332d;
  font-weight: 600;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.thread-info small {
  font-size: 12px;
  color: #8a9a94;
}

.thread-arrow {
  color: #c3cfc9;
  font-size: 13px;
}

.panel-empty {
  text-align: center;
  padding: 34px 16px;
  border: 1px dashed #e2e9e5;
  border-radius: 14px;
  background: #fcfdfc;
  color: #7d8f88;
}

.panel-empty .el-icon {
  font-size: 24px;
  color: #b7c7c0;
  margin-bottom: 6px;
}

.panel-empty h3 {
  margin: 0 0 4px;
  font-size: 14px;
  color: #33453e;
}

.panel-empty p {
  margin: 0;
  font-size: 12px;
  line-height: 1.6;
}

/* 对话区 */
.conversation {
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-height: 26rem;
}

.chat-history {
  list-style: none;
  margin: 0;
  padding: 4px 2px;
  max-height: 26rem;
  overflow: auto;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.chat-item {
  display: flex;
  gap: 10px;
  align-items: flex-start;
}

/* 自己发的消息靠右：头像与气泡顺序反转 */
.chat-item.mine {
  flex-direction: row-reverse;
}

.chat-item.mine .chat-meta {
  flex-direction: row-reverse;
}

.chat-item.mine .chat-body {
  align-items: flex-end;
}

.chat-body {
  display: flex;
  flex-direction: column;
  gap: 4px;
  min-width: 0;
  max-width: 78%;
}

.chat-item.mine .chat-avatar {
  background: #153d32;
  color: #fff;
}

.chat-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 11px;
  color: #9aa8a2;
}

.bubble {
  margin: 0;
  padding: 9px 13px;
  border-radius: 12px 12px 12px 4px;
  background: #f2f6f3;
  color: #33453e;
  font-size: 13px;
  line-height: 1.65;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.chat-item.mine .bubble {
  background: #153d32;
  color: #fff;
  border-radius: 12px 12px 4px 12px;
}

.chat-state {
  flex: 1 1 auto;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  min-height: 12rem;
  color: #8a9a94;
  font-size: 13px;
}

.chat-state .el-icon {
  font-size: 24px;
  color: #b7c7c0;
}

/* 发送区 */
.composer {
  display: flex;
  flex-direction: column;
  gap: 8px;
  border-top: 1px solid #eef1ef;
  padding-top: 12px;
}

.composer-hint {
  margin: 0;
  display: flex;
  align-items: center;
  gap: 5px;
  font-size: 12px;
  color: #b5712d;
}

.composer-actions {
  display: flex;
  justify-content: flex-end;
}

/* 右侧占位 */
.conversation.placeholder {
  align-items: center;
  justify-content: center;
  text-align: center;
  color: #8a9a94;
  border: 1px dashed #e2e9e5;
  background: #fcfdfc;
  box-shadow: none;
}

.conversation.placeholder .el-icon {
  font-size: 30px;
  color: #b7c7c0;
}

.conversation.placeholder h3 {
  margin: 4px 0;
  font-size: 15px;
  color: #33453e;
}

.conversation.placeholder p {
  margin: 0;
  font-size: 12px;
}

@media (max-width: 860px) {
  .consult-card {
    grid-template-columns: 1fr;
  }
}
</style>
