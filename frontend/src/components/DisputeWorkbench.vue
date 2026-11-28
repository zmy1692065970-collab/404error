<script setup>
import { onMounted, ref } from 'vue'
import { api } from '../api/client'

const rows = ref([])
const selected = ref(null)
const photos = ref([])
const decision = ref('')
const reason = ref('')
const busy = ref(false)
const error = ref('')
async function load() {
  busy.value = true
  error.value = ''
  try { rows.value = await api.request('/admin/disputes') }
  catch (e) { error.value = e.message }
  finally { busy.value = false }
}
async function inspect(row) {
  selected.value = row
  decision.value = ''
  reason.value = ''
  photos.value = []
  error.value = ''
  busy.value = true
  try { photos.value = await api.request('/orders/' + encodeURIComponent(row.orderId) + '/evidence') }
  catch (e) { error.value = e.message }
  finally { busy.value = false }
}
async function resolve() {
  busy.value = true
  error.value = ''
  try {
    await api.request('/admin/disputes/' + encodeURIComponent(selected.value.orderId) + '/decision', {
      method: 'POST', body: JSON.stringify({ decision: decision.value, reason: reason.value }),
    })
    selected.value = null
    await load()
  } catch (e) { error.value = e.message }
  finally { busy.value = false }
}
onMounted(load)
</script>
<template>
  <section class="workbench-panel">
    <header class="workbench-heading">
      <div>
        <h2>交易纠纷</h2>
        <p>查看买卖双方的说明与交付凭证，记录裁决结果。</p>
      </div>
      <el-button :disabled="busy" @click="load">刷新工单</el-button>
    </header>
    <p v-if="!busy && !rows.length && !error" class="workbench-empty">暂无纠纷工单</p>
    <p v-for="row in rows" :key="row.orderId" class="dispute-row">
      <strong>{{ row.itemTitle }}</strong>
      <el-tag :type="row.decision ? 'info' : 'warning'" effect="plain">{{ row.decision ? '已裁决' : '待裁决' }}</el-tag>
      <el-button :disabled="busy" @click="inspect(row)">查看工单</el-button>
    </p>
    <article v-if="selected">
      <h3>{{ selected.itemTitle }}</h3>
      <p>订单 {{ selected.orderId }}</p>
      <p>买家申请 · {{ selected.buyerReason }}</p><p>卖家答复 · {{ selected.sellerResponse }}</p>
      <a v-for="(photo,i) in photos" :key="photo.id" :href="photo.url" target="_blank" rel="noreferrer">交付凭证 {{ i+1 }} </a>
      <p v-if="selected.decision">{{ selected.decision === 'UPHOLD' ? '确认交易有效' : '撤销交易' }} · {{ selected.reason }}</p>
      <form v-else class="trade-order-form" @submit.prevent="resolve">
        <fieldset :disabled="busy">
          <label>裁决结果<select v-model="decision" required><option value="" disabled>请选择</option><option value="UPHOLD">确认交易有效</option><option value="REVOKE">撤销交易</option></select></label>
          <label>裁决依据<textarea v-model.trim="reason" required maxlength="255" /></label>
          <el-button native-type="submit" type="primary">提交裁决</el-button>
        </fieldset>
      </form>
    </article>
    <p v-if="error" role="alert">{{ error }}</p>
  </section>
</template>
