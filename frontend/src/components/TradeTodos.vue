<script setup>
import { computed, onMounted, onBeforeUnmount, ref } from 'vue'
import { api } from '../api/client'

const props = defineProps({ canPublish: Boolean })
const emit = defineEmits(['order','edit','item','expired'])
const rows = ref([]), loading = ref(true), errors = ref([]), tab = ref('全部')
const filters = ['全部','订单','商品']
const visible = computed(() => rows.value.filter(r => tab.value === '全部' || r.group === tab.value))
const actions = [ ['AGREE_TERMINATION','回应取消申请'], ['ACCEPT_RESCHEDULE','回应改期提议'],
  ['ACCEPT_RETURN','处理退货申请'], ['RECEIVE_RETURN','确认实物退回'], ['ACCEPT','处理接单'],
  ['COMPLETE','确认收货'], ['HANDOVER','登记交付'], ['HANDOVER_CODE','验货后出示交付码'], ['REVIEW','评价交易对方'] ]
let revision = 0
async function refresh() {
  const token = ++revision
  loading.value = true
  const queries = [
    ['订单', api.listOrders, orders => orders.flatMap(order => {
      const action = actions.find(([code]) => order.allowedActions?.includes(code))
      return action ? [{id:order.id, title:order.itemTitle, label:action[1], target:'order', group:'订单'}] : []
    })],
  ]
  if (props.canPublish) queries.push(
    ['驳回商品', api.myItems, items => items.filter(item => item.status === 'REJECTED').map(item =>
      ({id:item.id, title:item.title, label:'修改后重新送审', detail:item.rejectReason, target:'edit', group:'商品'}))],
    ['买家报价', () => api.request('/price-offers/pending-for-me'), offers =>
      [...new Map(offers.map(offer => [offer.itemId,{id:offer.itemId,title:offer.itemTitle,label:'处理买家报价',target:'item',group:'商品'}])).values()]],
  )
  const results = await Promise.allSettled(queries.map(async ([,fetch,format]) => format(await fetch())))
  if (token !== revision) return
  const expired = results.find(result => result.status === 'rejected' && result.reason.status === 401)
  if (expired) { emit('expired', expired.reason); return }
  rows.value = results.flatMap(result => result.status === 'fulfilled' ? result.value : [])
  errors.value = results.flatMap((result,i) => result.status === 'rejected' ? [queries[i][0] + '：' + result.reason.message] : [])
  loading.value = false
}
function resume() { if (!document.hidden) refresh() }
onMounted(() => { refresh(); document.addEventListener('visibilitychange',resume) })
onBeforeUnmount(() => { revision++; document.removeEventListener('visibilitychange',resume) })
</script>
<template>
  <section class="todo-list"><div class="todo-top"><div role="group" aria-label="待办分类"><button v-for="name in filters" :key="name" :aria-pressed="tab === name" @click="tab = name">{{ name }}</button></div><el-button :loading="loading" @click="refresh">刷新待办</el-button></div>
    <p role="alert" v-for="message in errors" :key="message">{{ message }}</p>
    <p v-if="loading" role="status">正在读取待办…</p>
    <div v-else-if="visible.length"><article v-for="row in visible" :key="row.target + row.id">
      <div><small>{{ row.label }}</small><h3>{{ row.title }}</h3><p v-if="row.detail">{{ row.detail }}</p></div>
      <el-button plain @click="emit(row.target,row.id)">去处理</el-button></article></div>
    <div v-else-if="!errors.length" class="empty-state"><h3>{{ tab === '全部' ? '暂无待办事项' : '暂无' + tab + '待办' }}</h3></div>
  </section>
</template>
<style scoped>
.todo-list { margin:24px 0 48px; } .todo-top, article { display:flex; align-items:center; justify-content:space-between; gap:12px; }
.todo-top { margin-bottom:16px; flex-wrap:wrap; } .todo-top button[aria-pressed] { border-radius:16px; border:1px solid #d2dad4; background:transparent; padding:6px 14px; margin-right:6px; cursor:pointer; color:inherit; }
.todo-top button[aria-pressed=true] { background:#254a3d; color:white; } article { padding:16px 20px; border-bottom:1px solid #dce4dd; background:white; } article h3 { margin:4px 0; } article p { margin:4px 0 0; } article div { overflow-wrap:anywhere; }
</style>
