<script setup>
import { ref, onMounted } from 'vue'
import { api } from '../api/client'
const emit = defineEmits(['open-order', 'supplement'])
const typeNames = { REPORT: '举报', ITEM: '商品', ORDER: '订单', ACCOUNT: '账号' }
const notices = ref([]),
  error = ref(''),
  busy = ref(false),
  more = ref(false)
const names = {
  LISTED: '已通过审核',
  REJECTED: '已驳回',
  VERIFIED: '认证通过',
  UNVERIFIED: '未认证',
  ACTIVE: '已认证',
  EVIDENCE_EXPIRED: '补证到期，待人工核实',
  EVIDENCE_REQUIRED: '要求补充证据',
  PENDING: '待处理',
  VERIFYING: '审核中',
  PENDING_SELLER_CONFIRM: '待卖家确认',
  RETURNING: '退货中',
  DISPUTED: '纠纷中',
  PENDING_HANDOVER: '待交付',
  COMPLETED: '交易完成',
  CANCELLED: '订单已取消',
}
async function load(append = false) {
  busy.value = true
  error.value = ''
  try {
    const list = await api.request(
      '/me/notifications' + (append ? '?before=' + notices.value.at(-1).id : ''),
    )
    notices.value = append ? [...notices.value, ...list] : list
    more.value = list.length === 50
  } catch (e) {
    error.value = e.message
  } finally {
    busy.value = false
  }
}
async function mark(n) {
  try {
    await api.request('/me/notifications/' + n.id + '/read', { method: 'PUT' })
    n.read = true
  } catch (e) {
    error.value = e.message
  }
}
async function openNotice(n, action) {
  if (!n.read) await mark(n)
  emit(action, n.targetId)
}
onMounted(() => load())
</script>
<template>
  <section class="form-card">
    <div class="split-title">
      <h2>交易与审核通知</h2>
      <el-button :disabled="busy" @click="load()">刷新</el-button>
    </div>
    <el-alert v-if="error" :title="error" type="error" />
    <p v-if="!notices.length && !busy && !error">暂无通知。</p>
    <article v-for="n in notices" :key="n.id" class="notice">
      <div>
        <strong v-if="n.type === 'ORDER'">订单 · {{ n.title || n.targetId }}</strong>
        <strong v-else>{{ n.type === 'ITEM' && n.title ? n.title : typeNames[n.type] || '业务记录' }}</strong>
        · {{ names[n.state] || n.state }}
        <p v-if="n.reason">{{ n.reason }}</p>
        <small>{{ n.createdAt.replace('T', ' ').slice(0, 16) }}</small>
      </div>
      <div>
        <el-button v-if="n.type === 'ORDER'" link type="primary" @click="openNotice(n, 'open-order')">查看订单</el-button>
        <el-button v-if="n.canSupplement" link type="primary" @click="openNotice(n, 'supplement')">去补充证据</el-button>
        <el-button v-if="!n.read" link @click="mark(n)">标为已读</el-button>
      </div>
    </article>
    <el-button v-if="more" :disabled="busy" @click="load(true)">查看更早通知</el-button>
  </section>
</template>
<style scoped>
.notice {
  display: flex;
  justify-content: space-between;
  padding: 12px 0;
  border-bottom: 1px solid #deded7;
}
</style>
