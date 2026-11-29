<script setup>
import { onMounted, onBeforeUnmount, ref } from 'vue'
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
  <section class="form-card consult-layout">
    <aside>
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
    <section v-if="active" class="conversation">
      <div class="split-title">
        <div>
          <h3>{{ active.itemTitle }}</h3>
          <small>与 {{ active.peerNickname }} 的对话</small>
        </div>
        <el-button :loading="loadingMessages" @click="loadMessages">刷新消息</el-button>
      </div>
      <el-alert v-if="messageError" :title="messageError" type="error" :closable="false" />
      <p v-else-if="!messages.length && !loadingMessages">还没有消息，可以先问问商品情况。</p>
      <ol class="chat-history" aria-live="polite">
        <li v-for="message in messages" :key="message.id">
          <small
            >{{ message.senderId === userId ? '我' : active.peerNickname }} ·
            {{ message.createdAt?.replace('T', ' ').slice(0, 16) }}</small
          >
          <p>{{ message.content }}</p>
        </li>
      </ol>
      <form @submit.prevent="send">
        <p>请勿在未确认身份前进行转账。</p>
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
        <el-button type="primary" native-type="submit" :loading="sending" :disabled="!draft.trim()"
          >发送消息</el-button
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
</style>
