<script setup>
import { onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../api/client'

const props = defineProps({ canPublish: Boolean })
const emit = defineEmits(['item','expired'])
const posts = ref([]), mine = ref(false), page = ref(1), hasMore = ref(false)
const loading = ref(false), saving = ref(false), error = ref('')
const formOpen = ref(false), title = ref(''), budget = ref(''), description = ref('')
const active = ref(null), replies = ref([]), choices = ref([]), selected = ref(''), dialogError = ref(''), reading = ref(false)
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
  active.value = post; selected.value = ''; dialogError.value = ''; reading.value = true
  replies.value = []; choices.value = []
  try {
    const [matches, inventory] = await Promise.all([api.request('/wanted/' + post.id + '/replies'),
      !post.mine && !post.closed && props.canPublish ? api.myItems() : []])
    if (token !== replyRevision) return
    replies.value = matches
    choices.value = inventory.filter(item => item.status === 'LISTED' && !matches.some(match => match.itemId === item.id))
  } catch (e) { if (token === replyRevision) showError(dialogError, e) }
  finally { if (token === replyRevision) reading.value = false }
}
async function respond(close) {
  if (saving.value || !active.value) return
  const post = active.value
  saving.value = true; dialogError.value = ''
  try {
    await api.request('/wanted/' + post.id + (close ? '/close' : '/replies'), close ? { method:'PUT' }
      : { method:'POST', body:JSON.stringify({itemId:selected.value}) })
    ElMessage.success(close ? '求购已结束' : '已向求购者推荐商品')
    if (close) active.value = null
    else if (active.value?.id === post.id) await inspect(post)
    await load()
  } catch (e) { showError(dialogError, e) } finally { saving.value = false }
}
onMounted(load)
</script>
<template>
  <section class="board">
    <div class="board-bar"><div class="view-tabs"><button :aria-pressed="!mine" @click="filter(false)">进行中</button><button :aria-pressed="mine" @click="filter(true)">我的求购</button></div>
      <el-button v-if="canPublish" type="primary" @click="dialogError = ''; formOpen = true">发布求购</el-button></div>
    <p v-if="error" role="alert">{{ error }} <el-button @click="load">重试</el-button></p>
    <p v-else-if="loading" role="status">正在读取求购…</p>
    <div v-else-if="!posts.length" class="empty-state"><h3>{{ mine ? '你还没有发布求购' : '暂时没有进行中的求购' }}</h3><p>填写想找的物品和预算，有合适闲置的同学可以回应。</p></div>
    <div v-else class="wanted-grid"><article v-for="post in posts" :key="post.id">
      <small>{{ post.nickname }} · {{ post.createdAt?.slice(0,10) }}{{ post.closed ? ' · 已结束' : '' }}</small>
      <h2>{{ post.title }}</h2><p v-if="post.description">{{ post.description }}</p>
      <div class="card-bottom"><strong>预算 ¥{{ post.budget }}</strong><el-button plain @click="inspect(post)">{{ post.mine || post.closed || !canPublish ? '查看回应' : '查看与回应' }}（{{ post.replyCount }}）</el-button></div>
    </article></div>
    <div v-if="page > 1 || hasMore" class="pager"><el-button :disabled="page === 1 || loading" @click="turn(-1)">上一页</el-button> 第 {{ page }} 页 <el-button :disabled="!hasMore || loading" @click="turn(1)">下一页</el-button></div>
    <el-dialog v-model="formOpen" title="发布求购" width="min(500px, 94vw)" :before-close="done => !saving && done()">
      <form class="wanted-form" @submit.prevent="publish"><label>想找什么<input required maxlength="60" v-model="title" placeholder="例如：高等数学同济第七版" /></label>
        <label>预算（元）<input required type="number" min="0.01" max="99999999.99" step="0.01" v-model="budget" /></label>
        <label>补充要求（选填）<textarea rows="3" maxlength="500" v-model="description" placeholder="版本、成色或方便见面的地点" /></label>
        <p v-if="dialogError" role="alert">{{ dialogError }}</p><el-button type="primary" native-type="submit" :loading="saving">发布求购</el-button></form>
    </el-dialog>
    <el-dialog :model-value="!!active" :title="active?.title" width="min(540px, 94vw)" :before-close="done => !saving && done()" @update:model-value="active = null; replyRevision++">
      <template v-if="active"><p v-if="reading">正在读取回应…</p>
        <p v-if="dialogError" role="alert">{{ dialogError }} <el-button @click="inspect(active)">重新读取</el-button></p>
        <template v-if="!reading"><h3>推荐的在售商品</h3><p v-if="!replies.length">暂无在售商品回应。</p>
        <div v-for="reply in replies" :key="reply.itemId" class="card-bottom"><span>{{ reply.title }} · ¥{{ reply.price }} · {{ reply.nickname }}</span><el-button link @click="emit('item',reply.itemId)">查看商品</el-button></div>
        <div v-if="!active.mine && !active.closed && canPublish" class="wanted-form"><label>用我的在售商品回应<select v-model="selected"><option value="">请选择商品</option><option v-for="item in choices" :key="item.id" :value="item.id">{{ item.title }} · ¥{{ item.price }}</option></select></label>
        <small v-if="!choices.length">暂无可推荐的在售商品。</small><el-button type="primary" :disabled="!selected" :loading="saving" @click="respond(false)">推荐给求购者</el-button></div>
        <el-popconfirm v-if="active.mine && !active.closed" title="结束后将停止接收新回应，确认结束？" @confirm="respond(true)"><template #reference><el-button :loading="saving">结束求购</el-button></template></el-popconfirm>
        </template></template>
    </el-dialog>
  </section>
</template>
<style scoped>
.board { margin: 24px 0 48px; } .board-bar,.card-bottom,.view-tabs,.pager { display:flex; align-items:center; gap:12px; flex-wrap:wrap; }
.board-bar,.card-bottom { justify-content:space-between; } .view-tabs button { padding:8px 14px; border-radius:20px; background:transparent; color:inherit; border:1px solid #d2dad4; cursor:pointer; }
.view-tabs button[aria-pressed=true] { color:white; background:#254a3d; } .wanted-grid { display:grid; grid-template-columns:repeat(auto-fit,minmax(min(100%,280px),1fr)); gap:16px; margin:16px 0; }
article { background:white; border:1px solid #dce4dd; border-radius:16px; padding:20px; overflow-wrap:anywhere; } article h2 { margin:10px 0; font-size:1.2rem; } article p { white-space:pre-wrap; } .card-bottom { margin:12px 0; }
.wanted-form,.wanted-form label { display:grid; gap:7px; } .wanted-form { gap:16px; margin:16px 0; } .wanted-form input,.wanted-form textarea,.wanted-form select { padding:10px; border-radius:6px; border:1px solid #afbeb4; color:inherit; font:inherit; width:100%; box-sizing:border-box; } .pager { justify-content:center; }
</style>
