<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { ChatDotRound, Plus } from '@element-plus/icons-vue'
import { api } from '../api/client'

const props = defineProps({ canPublish: Boolean })
const emit = defineEmits(['chat','expired'])
const posts = ref([]), mine = ref(false), page = ref(1), hasMore = ref(false)
const loading = ref(false), saving = ref(false), error = ref('')
const formOpen = ref(false), title = ref(''), budget = ref(''), description = ref('')
const active = ref(null), threads = ref([]), dialogError = ref(''), reading = ref(false)
let revision = 0, replyRevision = 0
function showError(target, cause) {
  if (cause.status === 401) emit('expired', cause)
  else target.value = cause.message
}
async function load() {
  const token = ++revision
  error.value = ''; loading.value = true
  try {
    const data = await api.request('/wanted?mine=' + mine.value + '&page=' + page.value)
    if (token !== revision) return
    posts.value = data.items; hasMore.value = data.hasMore
    if (!data.items.length && page.value > 1) { page.value--; await load() }
  } catch (e) { if (token === revision) showError(error, e) }
  finally { if (token === revision) loading.value = false }
}
function filter(value) { mine.value = value; page.value = 1; load() }
function turn(step) { page.value += step; load() }
async function publish() {
  if (saving.value) return
  saving.value = true; dialogError.value = ''
  try {
    await api.request('/wanted', { method: 'POST', body: JSON.stringify({ title: title.value.trim(), description: description.value.trim(), budget: budget.value }) })
    title.value = description.value = budget.value = ''; formOpen.value = false
    filter(true); ElMessage.success('求购已发布')
  } catch (e) { showError(dialogError, e) } finally { saving.value = false }
}
async function inspect(post) {
  const token = ++replyRevision
  active.value = post; dialogError.value = ''; reading.value = true
  threads.value = []
  try {
    const conversations = await api.request('/wanted/' + post.id + '/consultations')
    if (token !== replyRevision) return
    threads.value = conversations
  } catch (e) { if (token === replyRevision) showError(dialogError, e) }
  finally { if (token === replyRevision) reading.value = false }
}
async function contact() {
  if (saving.value || !active.value) return
  saving.value = true; dialogError.value = ''
  try {
    const thread = await api.request('/wanted/' + active.value.id + '/consultations', { method: 'POST' })
    emit('chat', thread)
  } catch (e) { showError(dialogError, e) } finally { saving.value = false }
}
async function closePost() {
  if (saving.value || !active.value) return
  saving.value = true; dialogError.value = ''
  try {
    await api.request('/wanted/' + active.value.id + '/close', { method: 'PUT' })
    ElMessage.success('求购已结束'); active.value = null; await load()
  } catch (e) { showError(dialogError, e) } finally { saving.value = false }
}
onMounted(load)
</script>
<template>
  <section class="board">
    <div class="board-bar"><div class="view-tabs"><button :aria-pressed="!mine" @click="filter(false)">进行中</button><button :aria-pressed="mine" @click="filter(true)">我的求购</button></div>
      <el-button v-if="canPublish" class="publish" :icon="Plus" type="primary" @click="dialogError = ''; formOpen = true">发布求购</el-button></div>
    <p v-if="error" role="alert">{{ error }} <el-button @click="load">重试</el-button></p>
    <p v-else-if="loading" role="status">正在读取求购…</p>
    <div v-else-if="!posts.length" class="empty-state"><h3>{{ mine ? '你还没有发布求购' : '暂时没有进行中的求购' }}</h3><p>填写想找的物品和预算，有合适闲置的同学可以回应。</p></div>
    <div v-else class="wanted-grid">
      <article v-for="post in posts" :key="post.id" class="wanted-card">
        <header class="card-meta">
          <span class="author"><span class="avatar" aria-hidden="true">{{ post.nickname?.slice(0,1) }}</span>{{ post.nickname }}</span>
          <time :datetime="post.createdAt">{{ post.createdAt?.slice(0,10) }}</time>
        </header>
        <h2>{{ post.title }}</h2>
        <p v-if="post.description" class="excerpt">{{ post.description }}</p>
        <footer class="card-foot">
          <span class="budget"><small>预算</small><strong><i>¥</i>{{ post.budget }}</strong></span>
          <button class="reply-link" @click="inspect(post)"><el-icon><ChatDotRound /></el-icon>{{ post.mine || post.closed || !canPublish ? '查看回应' : '查看与回应' }}<span>{{ post.replyCount }}</span></button>
        </footer>
        <span v-if="post.closed" class="closed">已结束</span>
      </article>
    </div>
    <div v-if="page > 1 || hasMore" class="pager"><el-button :disabled="page === 1 || loading" @click="turn(-1)">上一页</el-button> 第 {{ page }} 页 <el-button :disabled="!hasMore || loading" @click="turn(1)">下一页</el-button></div>
    <el-dialog v-model="formOpen" class="wanted-dialog" title="发布求购" width="min(500px, 94vw)" :before-close="done => !saving && done()">
      <form class="wanted-form" @submit.prevent="publish"><label>想找什么<input required maxlength="60" v-model="title" placeholder="例如：高等数学同济第七版" /></label>
        <label>预算（元）<input required type="number" min="0.01" max="99999999.99" step="0.01" v-model="budget" /></label>
        <label>补充要求（选填）<textarea rows="3" maxlength="500" v-model="description" placeholder="版本、成色或方便见面的地点" /></label>
        <p v-if="dialogError" role="alert">{{ dialogError }}</p><el-button type="primary" native-type="submit" :loading="saving">发布求购</el-button></form>
    </el-dialog>
    <el-dialog :model-value="!!active" class="wanted-dialog" :title="active?.title" width="min(540px, 94vw)" :before-close="done => !saving && done()" @update:model-value="active = null; replyRevision++">
      <template v-if="active">
        <div class="request-summary">
          <div class="summary-meta"><span>{{ active.nickname }} · {{ active.createdAt?.slice(0,10) }}</span><strong>预算 ¥{{ active.budget }}</strong></div>
          <p v-if="active.description">{{ active.description }}</p>
        </div>
        <p v-if="reading">正在读取回应…</p>
        <p v-if="dialogError" role="alert">{{ dialogError }} <el-button @click="inspect(active)">重新读取</el-button></p>
        <template v-if="!reading && !dialogError">
        <h3>{{ active.mine ? '收到的私聊' : '与求购者沟通' }}</h3>
        <p v-if="active.mine && !threads.length">暂时没有同学发来消息。</p>
        <div v-for="thread in threads" :key="thread.id" class="reply-row">
          <div><strong>{{ thread.peerNickname }}</strong><small>{{ thread.lastMessage || '尚未发送消息' }}</small></div>
          <el-button @click="emit('chat',thread)">继续沟通{{ thread.unreadCount ? '（' + thread.unreadCount + '）' : '' }}</el-button>
        </div>
        <template v-if="!active.mine && !active.closed && canPublish && !threads.length">
          <p>先聊聊成色、价格和交付方式，谈妥后再发布商品。</p>
          <el-button type="primary" :loading="saving" @click="contact">联系求购者</el-button>
        </template>
        <el-popconfirm v-if="active.mine && !active.closed" title="结束后将停止接收新回应，确认结束？" @confirm="closePost"><template #reference><el-button :loading="saving">结束求购</el-button></template></el-popconfirm>
        </template></template>
    </el-dialog>
  </section>
</template>
<style scoped>
.board { --pine: #163f33; --muted: #5e7066; --line: #dce3da; margin: 24px 0 48px; }
.board-bar, .card-meta, .card-foot, .reply-row, .summary-meta, .pager { display: flex; align-items: center; justify-content: space-between; gap: 12px; }
.board-bar { margin-bottom: 20px; flex-wrap: wrap; }
.view-tabs { display: inline-flex; gap: 3px; padding: 4px; border-radius: 12px; background: #e8ede6; }
.view-tabs button, .reply-link { border: 0; font: inherit; cursor: pointer; }
.view-tabs button { padding: 8px 14px; border-radius: 9px; background: transparent; color: var(--muted); }
.view-tabs button[aria-pressed=true] { background: white; color: var(--pine); box-shadow: 0 1px 4px #223c291a; font-weight: 650; }
.publish { --el-button-bg-color: var(--pine); --el-button-border-color: var(--pine); --el-button-hover-bg-color: #295a49; --el-button-hover-border-color: #295a49; height: 38px; border-radius: 10px; }
.wanted-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(min(100%, 295px), 1fr)); gap: 18px; }
.wanted-card { display: flex; flex-direction: column; min-width: 0; background: #fffefa; border: 1px solid var(--line); border-radius: 16px; padding: 20px; overflow-wrap: anywhere; }
.card-meta { color: var(--muted); font-size: 13px; }
.author { display: inline-flex; align-items: center; gap: 8px; }
.avatar { display: grid; place-items: center; width: 29px; height: 29px; flex: none; background: #e5eee7; border-radius: 50%; color: var(--pine); font-weight: 650; }
.card-meta time { flex: none; font-variant-numeric: tabular-nums; }
.wanted-card h2 { margin: 17px 0 7px; font-size: 20px; line-height: 1.45; color: #173d32; }
.excerpt, .request-summary p { white-space: pre-wrap; line-height: 1.65; }
.excerpt { display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 3; overflow: hidden; margin: 0; font-size: 14px; color: #52635a; }
.card-foot { margin-top: auto; padding-top: 16px; position: relative; flex-wrap: wrap; }
.card-foot::before { content: ''; width: 100%; border-top: 1px solid #e7ebe3; }
.budget { display: inline-flex; align-items: baseline; gap: 6px; }
.budget small { color: var(--muted); font-size: 12px; }
.budget strong { font: 600 25px/1.1 Georgia, serif; color: #1f493b; }
.budget i { font-size: 15px; font-style: normal; margin-right: 2px; }
.reply-link { display: inline-flex; align-items: center; gap: 5px; padding: 7px 10px; background: #edf3ed; border-radius: 9px; color: var(--pine); font-size: 13px; }
.reply-link:hover, .reply-link:focus-visible { background: #dce9dd; }
.closed { align-self: flex-start; margin-top: 8px; font-size: 12px; color: var(--muted); }
.pager { justify-content: center; margin-top: 22px; }
.request-summary { background: #eff4ee; border-radius: 12px; padding: 14px 16px; }
.summary-meta { flex-wrap: wrap; color: #465e52; }
.request-summary p { margin: 8px 0 0; overflow-wrap: anywhere; }
.reply-row { padding: 12px 0; border-top: 1px solid #e1e7df; overflow-wrap: anywhere; }
.reply-row small { display: block; margin-top: 5px; color: #5e7066; }
.wanted-form, .wanted-form label { display: grid; gap: 7px; }
.wanted-form { gap: 16px; margin: 16px 0 0; }
.wanted-form input, .wanted-form textarea, .wanted-form select { padding: 10px 12px; border-radius: 8px; border: 1px solid #afbeb4; color: inherit; font: inherit; width: 100%; box-sizing: border-box; }
.wanted-form textarea { resize: vertical; }
:global(.el-dialog.wanted-dialog) { border-radius: 18px; padding: 24px; max-width: calc(100vw - 24px); }
@media (max-width: 540px) { .wanted-card { padding: 16px; } .wanted-grid { gap: 12px; } }
</style>
