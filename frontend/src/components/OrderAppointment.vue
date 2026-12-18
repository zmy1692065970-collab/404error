<script setup>
import { ref, watch } from 'vue'
import { api } from '../api/client'
import PriceOffers from './PriceOffers.vue'
import { nextMeetingMinute } from '../data/meetingTime'

const props = defineProps({ item: Object, userId: String, canAct: Boolean })
const emit = defineEmits(['created', 'close', 'expired'])
const draftKey = JSON.stringify(['order-appointment', props.userId, props.item.id])
const draft = JSON.parse(sessionStorage.getItem(draftKey) || '{}')
const time = ref(draft.agreedDeliveryTime || '')
const earliestMeeting = ref(nextMeetingMinute())
const place = ref(draft.agreedDeliveryPlace || '')
const remark = ref(draft.remark || '')
const busy = ref(false)
const error = ref('')
const mode = ref(props.canAct ? 'reserve' : 'offer')
const offerSaving = ref(false)
const checkoutPrice = ref(null)
const quoteError = ref('')
let quoteRequest = 0

async function loadQuote() {
  const request = ++quoteRequest
  checkoutPrice.value = null
  quoteError.value = ''
  try {
    const offers = await api.request('/price-offers/' + props.item.id)
    if (request === quoteRequest) checkoutPrice.value = offers.find(row => row.status === 'ACCEPTED')?.amount ?? props.item.price
  } catch (e) {
    if (request !== quoteRequest) return
    quoteError.value = e.message
    if (e.status === 401) emit('expired', e)
  }
}
watch(mode, value => { if (value === 'reserve') loadQuote() }, { immediate: true })

async function submit() {
  if (busy.value || !props.canAct || checkoutPrice.value == null) return
  earliestMeeting.value = nextMeetingMinute()
  if (time.value && time.value < earliestMeeting.value) {
    error.value = '期望交付时间已过，请重新选择'
    return
  }
  const body = {
    itemId: props.item.id,
    expectedPrice: checkoutPrice.value,
    agreedDeliveryTime: time.value || null,
    agreedDeliveryPlace: place.value.trim() || null,
    remark: remark.value.trim() || null,
  }
  sessionStorage.setItem(draftKey, JSON.stringify(body))
  error.value = ''
  busy.value = true
  try {
    const order = await api.orderCommand(props.userId, '/orders', body)
    sessionStorage.removeItem(draftKey)
    emit('created', order)
  } catch (e) {
    error.value = e.message
    if (e.status === 401) emit('expired', e)
  } finally {
    busy.value = false
  }
}
</script>
<template>
  <el-dialog
    :model-value="true"
    title="我想要"
    class="purchase-dialog"
    width="min(480px, 94vw)"
    :close-on-click-modal="false"
    :show-close="!busy && !offerSaving"
    :close-on-press-escape="!busy && !offerSaving"
    @close="emit('close')"
  >
    <div class="purchase-product"><h3>{{ item.title }}</h3><span>商品标价 <b>¥{{ item.price.toLocaleString() }}</b></span></div>
    <el-tabs v-model="mode" stretch>
      <el-tab-pane v-if="canAct" name="reserve" label="预约交付" :disabled="offerSaving">
        <form class="trade-order-form" @submit.prevent="submit">
          <fieldset :disabled="busy">
            <div class="purchase-quote" aria-live="polite">预约价格 <strong v-if="checkoutPrice != null">¥{{ checkoutPrice.toLocaleString() }}</strong><span v-else>{{ quoteError ? '暂未获取' : '读取中…' }}</span></div>
            <p v-if="quoteError" role="alert" class="trade-error">{{ quoteError }} <el-button link @click="loadQuote">重试</el-button></p>
            <label>期望交付时间（选填）<input v-model="time" type="datetime-local" :min="earliestMeeting" @focus="earliestMeeting = nextMeetingMinute()" /></label>
            <label
              >期望交付地点（选填）<input
                v-model.trim="place"
                maxlength="255"
                placeholder="如：图书馆南门"
            /></label>
            <label>给卖家留言（选填）<textarea v-model="remark" maxlength="200" /></label>
            <p v-if="error" role="alert" class="trade-error">{{ error }}</p>
            <el-button type="primary" native-type="submit" :loading="busy" :disabled="checkoutPrice == null">提交预约</el-button>
          </fieldset>
        </form>
      </el-tab-pane>
      <el-tab-pane name="offer" label="议价" :disabled="busy">
        <PriceOffers v-if="mode === 'offer'" :item="item" :user-id="userId" :can-act="canAct" @saving="offerSaving = $event" @expired="emit('expired', $event)" />
      </el-tab-pane>
    </el-tabs>
  </el-dialog>
</template>

<style scoped>
.purchase-product { display: grid; gap: 6px; margin-bottom: 14px; }
.purchase-product h3 { margin: 0; color: var(--ink); font-size: 18px; overflow-wrap: anywhere; }
.purchase-product span { font-size: 13px; color: #58665f; }
.purchase-product b { margin-left: 4px; }
.purchase-quote { display: flex; align-items: baseline; justify-content: space-between; padding: 12px 14px; border-radius: 8px; color: var(--green); background: var(--mint); }
.purchase-quote strong { font-size: 21px; font-variant-numeric: tabular-nums; }
</style>
