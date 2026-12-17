<script setup>
import { computed, onMounted, ref } from 'vue'
import { api } from '../api/client'

const props = defineProps({ item: Object, userId: String, canAct: Boolean })
const emit = defineEmits(['expired', 'saving'])
const seller = computed(() => props.item.sellerId === props.userId)
const offers = ref([])
const amount = ref('')
const error = ref('')
const busy = ref(false)
const loaded = ref(false)
const active = computed(() => offers.value.find(row => row.status !== 'REJECTED'))
const pendingCount = computed(() => offers.value.filter(row => row.status === 'PENDING').length)
const statusNames = { PENDING: '待卖家处理', ACCEPTED: '已接受', REJECTED: '已拒绝' }
const path = '/price-offers/' + props.item.id

async function run(action) {
  if (busy.value) return
  busy.value = true
  if (action) emit('saving', true)
  error.value = ''
  try {
    if (action) await action()
    offers.value = await api.request(path)
    loaded.value = true
  } catch (e) {
    error.value = e.message
    if (e.status === 401) emit('expired', e)
  } finally {
    if (action) emit('saving', false)
    busy.value = false
  }
}
function submit() {
  return run(() => api.orderCommand(props.userId, path, { amount: Number(amount.value) }))
}
function decide(id, accept) {
  return run(() => api.request(path + '/' + id, { method: 'PUT', body: JSON.stringify({ accept }) }))
}
onMounted(() => run())
</script>

<template>
  <section class="price-offers" :class="{ 'seller-offers': seller }" aria-label="商品议价">
    <header class="offers-heading">
      <h3>{{ seller ? '买家出价' : '我的议价' }}</h3>
      <small v-if="seller && pendingCount">{{ pendingCount }} 条待处理</small>
      <el-button text size="small" :loading="busy" @click="run()"><el-icon><Refresh /></el-icon>刷新</el-button>
    </header>
    <p v-if="error" role="alert" class="trade-error">{{ error }}</p>
    <p v-if="!loaded && busy" class="offer-note" role="status">正在读取报价…</p>
    <p v-if="loaded && !offers.length && (seller || !canAct)" class="offer-note">{{ seller ? '暂时没有买家出价' : '暂无议价记录' }}</p>
    <ul v-if="offers.length" class="offer-list">
      <li v-for="row in offers" :key="row.id" class="offer-row">
        <span class="offer-person">{{ seller ? row.nickname : '我的出价' }}</span>
        <span class="offer-amount"><small>¥</small>{{ Number(row.amount).toFixed(2) }}</span>
        <span class="offer-status" :class="row.status.toLowerCase()">{{ seller && row.status === 'PENDING' ? '待处理' : statusNames[row.status] }}</span>
        <div v-if="seller && canAct && row.status === 'PENDING'" class="offer-actions">
          <el-button size="small" :disabled="busy" @click="decide(row.id, false)">拒绝</el-button>
          <el-button size="small" type="primary" :disabled="busy" @click="decide(row.id, true)">接受出价</el-button>
        </div>
      </li>
    </ul>
    <p v-if="!seller && active?.status === 'ACCEPTED'" class="offer-note">预约时将使用已接受的出价。</p>
    <p v-if="loaded && canAct && !seller && !active && item.price <= item.minimumOfferPrice" class="offer-note">商品已是最低可出价金额。</p>
    <form v-if="loaded && canAct && !seller && !active && item.price > item.minimumOfferPrice" class="offer-form" @submit.prevent="submit">
      <label>我的出价（元）<input v-model="amount" type="number" required :min="item.minimumOfferPrice" step="0.01" :max="(item.price - 0.01).toFixed(2)" :placeholder="'最低 ' + item.minimumOfferPrice + ' 元'" /></label>
      <el-button type="primary" native-type="submit" :loading="busy">提交出价</el-button>
    </form>
  </section>
</template>

<style scoped>
.price-offers { --el-color-primary: var(--green); color: var(--ink); }
.seller-offers { padding: 14px 18px; margin-block: 18px 14px; border: 1px solid var(--line); border-radius: 12px; background: #fff; }
.offers-heading { display: flex; align-items: center; gap: 8px; }
.offers-heading h3 { margin: 0; font-size: 16px; }
.offers-heading small { color: #855922; }
.offers-heading button { margin-left: auto; color: #52665b; }
.offer-list { padding: 0; margin: 8px 0 0; list-style: none; }
.offer-row { display: grid; grid-template-columns: minmax(0, 1fr) auto; align-items: baseline; gap: 4px 12px; border-top: 1px solid var(--line); padding: 12px 0; }
.offer-row:last-child { padding-bottom: 3px; }
.offer-person { font-weight: 600; overflow-wrap: anywhere; }
.offer-amount { color: var(--green); font-size: 21px; font-weight: 600; font-variant-numeric: tabular-nums; }
.offer-amount small { font-size: 13px; margin-right: 2px; }
.offer-status { justify-self: start; align-self: center; padding: 2px 7px; border-radius: 5px; background: #f1f2ef; color: #57625c; font-size: 12px; }
.offer-status.pending { background: #faf0dd; color: #795119; }
.offer-status.accepted { background: var(--mint); color: var(--green); }
.offer-actions { justify-self: end; }
.offer-actions button + button { margin-left: 6px; }
.offer-form { display: flex; flex-wrap: wrap; align-items: end; gap: 10px; margin-top: 14px; }
.offer-form label { display: grid; gap: 6px; flex: 1 1 140px; font-size: 13px; }
.offer-form input { min-width: 0; width: 100%; height: 36px; padding: 0 10px; border: 1px solid #a9b7af; border-radius: 6px; }
.offer-form button { height: 36px; }
.offer-note { margin: 10px 0 2px; color: #54655b; font-size: 13px; }
</style>
