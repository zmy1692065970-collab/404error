<script setup>
import { onMounted, onBeforeUnmount, nextTick, ref } from 'vue'
import { api, tokenKey } from '../api/client'

const props = defineProps({ userId: { type: String, required: true }, initial: Object, focused: Boolean })
const emit = defineEmits(['expired'])
const threads = ref([])
const active = ref(props.initial || null)
const messages = ref([])
const historyList = ref(null)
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
    if (current() && revision === messageRevision) {
      const list = historyList.value
      const atBottom = list && list.scrollHeight - list.scrollTop - list.clientHeight < 32
      const changed = messages.value.at(-1)?.id !== rows.at(-1)?.id
      messages.value = rows
      if (props.focused && changed && atBottom) {
        await nextTick()
        list.scrollTop = list.scrollHeight
      }
    }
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

let pollTimer
onMounted(() => {
  if (!props.focused) loadList()
  else pollTimer = window.setInterval(() => {
    if (!document.hidden && !loadingMessages.value) loadMessages()
  }, 3000)
  if (active.value) loadMessages()
})
onBeforeUnmount(() => {
  window.clearInterval(pollTimer)
  mounted = false
})
</script>

<template>
  <section :class="focused ? 'negotiation-inbox' : 'form-card consult-layout'">
    <aside v-if="!focused">
      <div class="split-title">
        <h2>商品咨询</h2>
        <el-button :loading="loadingList" @click="loadList">刷新列表</el-button>
      </div>
      <el-alert v-if="listError" :title="listError" type="error" :closable="false" />
      <p v-else-if="!loadingList && !threads.length">暂无咨询。可从商品详情页联系卖家。</p>
      <button
        v-for="thread in threads"
        :key="thread.id"
        class="thread-row"
        :aria-pressed="active?.id === thread.id"
        @click="select(thread)"
      >
        <strong>{{ thread.itemTitle }}</strong>
        <small>{{ thread.peerNickname }}</small>
      </button>
    </aside>
    <section v-if="active" :class="focused ? 'negotiation-chat' : 'conversation'">
      <div class="split-title">
        <div>
          <h3 v-if="!focused">{{ active.itemTitle }}</h3>
          <small>与 {{ active.peerNickname }} 的对话</small>
        </div>
        <el-button v-if="!focused" :loading="loadingMessages" @click="loadMessages">刷新消息</el-button>
      </div>
      <el-alert v-if="messageError" :title="messageError" type="error" :closable="false" />
      <p v-else-if="!messages.length && !loadingMessages && !focused">还没有消息，可以先问问商品情况。</p>
      <ol ref="historyList" class="chat-history" aria-live="polite">
        <li v-if="focused && !messages.length" class="empty-chat">还没有消息，可以先说说你的想法。</li>
        <li v-for="message in messages" :key="message.id" :class="{ 'own-bubble': focused && message.senderId === userId }">
          <small
            >{{ message.senderId === userId ? '我' : active.peerNickname }} ·
            {{ message.createdAt?.replace('T', ' ').slice(0, 16) }}</small
          >
          <p>{{ message.content }}</p>
        </li>
      </ol>
      <form @submit.prevent="send">
        <p v-if="!focused">请勿在未确认身份前进行转账。</p>
        <el-input
          v-model="draft"
          type="textarea"
          aria-label="咨询内容"
          :placeholder="focused ? '输入协商消息…' : '输入咨询内容'"
          maxlength="1000"
          show-word-limit
          :rows="focused ? 2 : 3"
          :disabled="sending"
        />
        <el-alert v-if="sendError" :title="sendError" type="error" :closable="false" />
        <el-button type="primary" native-type="submit" :loading="sending" :disabled="!draft.trim()"
          >{{ focused ? '发送' : '发送消息' }}</el-button
        >
      </form>
    </section>
    <p v-else-if="threads.length">请选择一条咨询查看消息。</p>
  </section>
</template>

<style scoped>
.consult-layout {
  display: grid;
  grid-template-columns: minmax(220px, 1fr) minmax(0, 2fr);
  gap: 32px;
}
.thread-row {
  display: grid;
  gap: 4px;
  width: 100%;
  text-align: left;
  padding: 12px;
  border-bottom: 1px solid #deded7;
  overflow-wrap: anywhere;
}
.thread-row[aria-pressed='true'] {
  background: #eff5ec;
}
.chat-history {
  padding: 0;
  list-style: none;
  max-height: 26rem;
  overflow: auto;
}
.chat-history li {
  margin: 12px 0;
}
.chat-history p {
  margin: 4px 0;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.conversation form {
  display: grid;
  gap: 10px;
  justify-items: start;
}
@media (max-width: 720px) {
  .consult-layout {
    grid-template-columns: 1fr;
  }
}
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
