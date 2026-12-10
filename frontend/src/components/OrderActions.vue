<script setup>
import { computed, ref } from 'vue'
import { api } from '../api/client'
import { deliveryMethods } from '../data/tradeLabels'

const props = defineProps({ order: Object, userId: String })
const emit = defineEmits(['refresh', 'expired', 'busy', 'negotiate'])
const paths = {
  TERMINATE: 'termination', AGREE_TERMINATION: 'termination/agree', WITHDRAW_TERMINATION: 'termination/withdraw',
  RETURN: 'returns', ACCEPT_RETURN: 'returns/accept', REFUSE_RETURN: 'returns/refuse',
  RECEIVE_RETURN: 'returns/receive',
  ACCEPT: 'seller-confirm',
  REJECT: 'reject',
  CANCEL: 'cancel',
  HANDOVER: 'handover',
  COMPLETE: 'complete',
  REVIEW: 'reviews',
  MARK_PAID: 'paid',
}
const names = {
  TERMINATE: '申请协商终止', AGREE_TERMINATION: '同意终止交易', WITHDRAW_TERMINATION: '撤回取消申请',
  RETURN: '申请退货', ACCEPT_RETURN: '同意退货', REFUSE_RETURN: '拒绝退货并转交裁决',
  RECEIVE_RETURN: '确认实物已退回',
  ACCEPT: '确认接单',
  REJECT: '拒绝订单',
  CANCEL: '取消订单',
  HANDOVER: '登记交付',
  COMPLETE: '确认收货',
  REVIEW: '评价对方',
  MARK_PAID: '登记线下收款',
}
const cancellation = {
  'cancelled by buyer': '买家已取消',
  'cancelled by seller': '卖家已取消',
  'seller confirmation timeout (24h)': '卖家超时未确认，订单已取消',
}
const warnings = {
  CANCEL: '确认取消本次预订？',
  COMPLETE: '请确认已经收到并验过商品。',
  MARK_PAID: '请确认已经收到这笔订单的线下款项。',
}
const at = (value) => value?.replace('T', ' ').slice(0, 16)
const available = computed(() =>
  (props.order.allowedActions || []).filter((action) => paths[action]),
)
const action = ref('')
const time = ref('')
const place = ref('')
const method = ref('')
const reason = ref('')
const rating = ref('')
const content = ref('')
const anonymous = ref(false)
const uploads = ref([])
const busy = ref(false)
const error = ref('')
const caseDetail = ref(null)
const caseRead = ref(false)
const evidence = ref(null)
const photoBusy = ref(false)
const base = computed(() => '/orders/' + encodeURIComponent(props.order.id))
const reviews = computed(() =>
  [
    ['我的评价', props.order.myReview],
    ['收到的评价', props.order.counterpartyReview],
  ].filter((entry) => entry[1]),
)

function choose(next) {
  error.value = ''
  reason.value = ''
  action.value = next
  time.value = next === 'ACCEPT' ? props.order.agreedDeliveryTime?.slice(0, 16) || '' : ''
  place.value = ['ACCEPT', 'HANDOVER'].includes(next) ? props.order.agreedDeliveryPlace || '' : ''
  method.value = props.order.deliveryMethod
  uploads.value = []
}

function selectFiles(event) {
  const files = [...event.target.files]
  uploads.value = []
  error.value = ''
  if (
    files.length > 3 ||
    files.some(
      (file) =>
        file.size > 5 * 1024 * 1024 ||
        !['image/jpeg', 'image/png', 'image/webp'].includes(file.type),
    )
  ) {
    error.value = '请选择 1 至 3 张 JPEG、PNG 或 WebP 图片，每张最多 5 MB'
    event.target.value = ''
    return
  }
  uploads.value = files.map((file) => ({ file, id: null }))
}

async function commandBody() {
  switch (action.value) {
    case 'ACCEPT':
      return { agreedDeliveryTime: time.value, agreedDeliveryPlace: place.value }
    case 'TERMINATE':
    case 'RETURN':
    case 'ACCEPT_RETURN':
    case 'REFUSE_RETURN':
    case 'REJECT':
      return { reason: reason.value }
    case 'REVIEW':
      return {
        revieweeId:
          props.userId === props.order.buyerId ? props.order.sellerId : props.order.buyerId,
        rating: Number(rating.value),
        content: content.value,
        anonymous: anonymous.value,
      }
    case 'HANDOVER': {
      if (!uploads.value.length) throw new Error('请上传交付凭证')
      // 每张图片单独保存已返回的凭证编号，重试时只补传未成功的图片。
      for (const entry of uploads.value) {
        if (entry.id) continue
        const data = new FormData()
        data.append('file', entry.file)
        const uploaded = await api.request(base.value + '/evidence', { method: 'POST', body: data })
        entry.id = uploaded.id
      }
      return {
        actualDeliveryTime: time.value,
        deliveryPlace: place.value,
        deliveryMethod: method.value,
        evidenceIds: uploads.value.map((entry) => entry.id),
      }
    }
  }
}

function showError(e) {
  error.value = e.message
  if (e.status === 401) emit('expired', e)
}

async function submit() {
  if (busy.value || !available.value.includes(action.value)) return
  busy.value = true
  emit('busy', true)
  error.value = ''
  try {
    const body = await commandBody()
    await api.orderCommand(props.userId, base.value + '/' + paths[action.value], body)
    action.value = ''
    emit('refresh')
  } catch (e) {
    showError(e)
  } finally {
    busy.value = false
    emit('busy', false)
  }
}

async function viewCase() {
  try {
    caseDetail.value = (await api.request(base.value + '/returns'))[0] || null
    caseRead.value = true
  } catch (e) { showError(e) }
}

async function viewEvidence() {
  if (photoBusy.value) return
  photoBusy.value = true
  error.value = ''
  try {
    evidence.value = await api.request(base.value + '/evidence')
  } catch (e) {
    evidence.value = null
    showError(e)
  } finally {
    photoBusy.value = false
  }
}
</script>
<template>
  <section class="order-workflow">
    <p v-if="order.terminationRequester && order.status === 'PENDING_HANDOVER'">协商终止申请 · {{ order.terminationReason }} · 等待对方同意</p>
    <el-button v-if="order.terminationRequester && order.status === 'PENDING_HANDOVER' && !order.handover" @click="emit('negotiate')">与对方沟通</el-button>
    <p v-if="order.manualReview || (order.itemFrozen && ['PENDING_SELLER_CONFIRM','PENDING_HANDOVER','RETURNING','DISPUTED'].includes(order.status))">订单等待人工处理。</p>
    <p v-if="order.awaitingPhysicalReturn">等待卖家确认收到退回的实物。</p>
    <template v-if="order.handover && ['RETURNING','DISPUTED','COMPLETED','CANCELLED'].includes(order.status)">
      <el-button plain @click="viewCase">查看退货记录</el-button>
      <p v-if="caseRead && !caseDetail">此订单没有退货记录。</p>
      <p v-if="caseDetail">买家申请 · {{ caseDetail.buyerReason }}<br />卖家答复 · {{ caseDetail.sellerResponse || '待答复' }}<br v-if="caseDetail.decision" />{{ caseDetail.decision ? '裁决 · ' + (caseDetail.decision === 'UPHOLD' ? '交易有效' : '撤销交易') + ' · ' + caseDetail.reason : '' }}</p>
    </template>
    <p v-if="order.cancelReason">
      取消原因 · {{ cancellation[order.cancelReason] || order.cancelReason }}
    </p>
    <template v-if="order.handover">
      <h4>交付记录</h4>
      <p>
        {{ at(order.handover.actualDeliveryTime) }} · {{ order.handover.deliveryPlace }} ·
        {{ deliveryMethods[order.handover.deliveryMethod] }}
      </p>
      <el-button plain :loading="photoBusy" @click="viewEvidence">{{
        evidence ? '刷新交付凭证' : '查看交付凭证'
      }}</el-button>
      <p v-if="evidence && !evidence.length">该订单未留存凭证图片</p>
      <div v-else-if="evidence" class="order-evidence">
        <a
          v-for="(photo, index) in evidence"
          :key="photo.id"
          :href="photo.url"
          target="_blank"
          rel="noreferrer"
          ><img :src="photo.url" :alt="'交付凭证 ' + (index + 1)"
        /></a>
      </div>
    </template>
    <p v-if="order.status === 'PENDING_SELLER_CONFIRM' && userId === order.buyerId">
      等待卖家确认预约。
    </p>
    <p v-if="order.status === 'PENDING_HANDOVER' && !order.handover && !order.terminationRequester && userId === order.buyerId">
      卖家登记实际交付后，你可以确认收货。
    </p>
    <p v-if="order.status === 'PENDING_HANDOVER' && order.handover && userId === order.sellerId">
      交付已登记，等待买家确认收货。
    </p>
    <p v-if="order.completedAt">完成时间 · {{ at(order.completedAt) }}</p>
    <p v-if="order.reviewDeadline">评价截止 · {{ at(order.reviewDeadline) }}</p>
    <p v-for="[label, review] in reviews" :key="label">
      <b>{{ label }} · {{ review.rating }} 分</b>{{ review.anonymous ? '（匿名）' : '' }}<br />{{
        review.content
      }}
    </p>
    <div v-if="!action" class="order-buttons">
      <el-button
        v-for="option in available"
        :key="option"
        :type="['CANCEL', 'REJECT'].includes(option) ? 'default' : 'primary'"
        @click="choose(option)"
        >{{ names[option] }}</el-button
      >
    </div>
    <form v-else class="trade-order-form" @submit.prevent="submit">
      <fieldset :disabled="busy">
        <legend>{{ names[action] }}</legend>
        <template v-if="['ACCEPT', 'HANDOVER'].includes(action)">
          <label
            >{{ action === 'ACCEPT' ? '约定交付时间' : '实际交付时间'
            }}<input v-model="time" type="datetime-local" required
          /></label>
          <label
            >{{ action === 'ACCEPT' ? '约定交付地点' : '实际交付地点'
            }}<input v-model.trim="place" required maxlength="255"
          /></label>
        </template>
        <template v-if="action === 'HANDOVER'">
          <label
            >实际交付方式<select v-model="method" required>
              <option v-for="(label, value) in deliveryMethods" :key="value" :value="value">
                {{ label }}
              </option>
            </select></label
          >
          <label
            >交付凭证（1 至 3 张，每张最多 5 MB）<input
              type="file"
              multiple
              required
              accept="image/jpeg,image/png,image/webp"
              @change="selectFiles"
          /></label>
        </template>
        <label v-if="['REJECT','TERMINATE','RETURN','ACCEPT_RETURN','REFUSE_RETURN'].includes(action)"
          >原因说明<textarea v-model.trim="reason" required maxlength="255" />
        </label>
        <template v-if="action === 'REVIEW'">
          <label
            >给对方评分<select v-model="rating" required>
              <option value="" disabled>请选择</option>
              <option v-for="n in 5" :key="n" :value="n">{{ n }} 分</option>
            </select></label
          >
          <label>交易评价<textarea v-model.trim="content" maxlength="500" /></label>
          <label class="order-checkbox"
            ><input v-model="anonymous" type="checkbox" /> 匿名发表</label
          >
        </template>
        <p v-if="warnings[action]">{{ warnings[action] }}</p>
        <div class="order-buttons">
          <el-button @click="choose('')" :disabled="busy">返回</el-button
          ><el-button type="primary" native-type="submit" :loading="busy"
            >提交{{ names[action] }}</el-button
          >
        </div>
      </fieldset>
    </form>
    <p v-if="error" role="alert" class="trade-error">{{ error }}</p>
  </section>
</template>
