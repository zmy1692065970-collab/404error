<script setup>
import { computed, onMounted, ref } from 'vue'
import { api } from '../api/client'

const props = defineProps({ item: Object, userId: String, canAct: Boolean })
const emit = defineEmits(['expired'])
const seller = computed(() => props.item.sellerId === props.userId)
const offers = ref([])
const amount = ref('')
const error = ref('')
const busy = ref(false)
const loaded = ref(false)
const active = computed(() => offers.value.find(row => row.status !== 'REJECTED'))
const statusNames = { PENDING: '待卖家处理', ACCEPTED: '已接受', REJECTED: '已拒绝' }
const path = '/price-offers/' + props.item.id

async function run(action) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    if (action) await action()
    offers.value = await api.request(path)
    loaded.value = true
  } catch (e) {
    error.value = e.message
    if (e.status === 401) emit('expired', e)
  } finally {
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
  <section class="price-offers" aria-label="商品议价">
    <header><strong>{{ seller ? '买家出价' : '我的议价' }}</strong><button type="button" :disabled="busy" @click="run()">刷新</button></header>
    <p v-if="error" role="alert" class="trade-error">{{ error }}</p>
    <p v-if="loaded && !offers.length && seller">暂无买家出价</p>
    <ul v-if="offers.length">
      <li v-for="row in offers" :key="row.id">
        <span>{{ seller ? row.nickname : '我的出价' }} · ¥{{ Number(row.amount).toFixed(2) }} · {{ statusNames[row.status] }}</span>
        <template v-if="seller && canAct && row.status === 'PENDING'">
          <button type="button" :disabled="busy" @click="decide(row.id, true)">接受</button>
          <button type="button" :disabled="busy" @click="decide(row.id, false)">拒绝</button>
        </template>
      </li>
    </ul>
    <p v-if="!seller && active?.status === 'ACCEPTED'">你的预约成交价为 ¥{{ Number(active.amount).toFixed(2) }}。</p>
    <form v-if="loaded && canAct && !seller && !active && item.price > item.minimumOfferPrice" @submit.prevent="submit">
      <label>我的出价（元） <input v-model="amount" type="number" required :min="item.minimumOfferPrice" step="0.01" :max="(item.price - 0.01).toFixed(2)" /></label>
      <button :disabled="busy">提交出价</button>
    </form>
  </section>
</template>

<style scoped>
.price-offers { margin-block: 1rem; border-block-start: 1px solid #d8ddda; padding-block-start: .75rem; }
header, form, li { display: flex; align-items: center; gap: .65rem; flex-wrap: wrap; }
header { justify-content: space-between; }
ul { padding: 0; list-style: none; }
li, form { margin-block: .6rem; }
button, input { font: inherit; }
input { width: 7rem; }
</style>
