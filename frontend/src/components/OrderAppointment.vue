<script setup>
import { ref } from 'vue'
import { api } from '../api/client'

const props = defineProps({ item: Object, userId: String })
const emit = defineEmits(['created', 'close', 'expired'])
const draftKey = JSON.stringify(['order-appointment', props.userId, props.item.id])
const draft = JSON.parse(sessionStorage.getItem(draftKey) || '{}')
const time = ref(draft.agreedDeliveryTime || '')
const place = ref(draft.agreedDeliveryPlace || '')
const remark = ref(draft.remark || '')
const busy = ref(false)
const error = ref('')

async function submit() {
  if (busy.value) return
  const body = {
    itemId: props.item.id,
    expectedPrice: props.item.price,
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
    title="预约交付"
    width="min(460px, 94vw)"
    :close-on-click-modal="false"
    :show-close="!busy"
    :close-on-press-escape="!busy"
    @close="emit('close')"
  >
    <h3>{{ item.title }} · ¥{{ item.price }}</h3>
    <form class="trade-order-form" @submit.prevent="submit">
      <fieldset :disabled="busy">
        <label>期望交付时间（选填）<input v-model="time" type="datetime-local" /></label>
        <label
          >期望交付地点（选填）<input
            v-model.trim="place"
            maxlength="255"
            placeholder="如：图书馆南门"
        /></label>
        <label>给卖家留言（选填）<textarea v-model="remark" maxlength="200" /></label>
        <p v-if="error" role="alert" class="trade-error">{{ error }}</p>
        <el-button type="primary" native-type="submit" :loading="busy">提交预约</el-button>
      </fieldset>
    </form>
  </el-dialog>
</template>
