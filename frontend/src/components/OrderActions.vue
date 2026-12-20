<script setup>
import { computed, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../api/client'
import { deliveryMethods } from '../data/tradeLabels'
import { nextMeetingMinute } from '../data/meetingTime'

const props = defineProps({ order: Object, userId: String })
const emit = defineEmits(['refresh', 'expired', 'busy', 'negotiate'])
const paths = {
  RESCHEDULE: 'reschedules', ACCEPT_RESCHEDULE: 'accept', DECLINE_RESCHEDULE: 'decline',
  TERMINATE: 'termination', AGREE_TERMINATION: 'termination/agree', WITHDRAW_TERMINATION: 'termination/withdraw',
  RETURN: 'returns', ACCEPT_RETURN: 'returns/accept', REFUSE_RETURN: 'returns/refuse',
  RECEIVE_RETURN: 'returns/receive',
  ACCEPT: 'seller-confirm',
  REJECT: 'reject',
  CANCEL: 'cancel',
  HANDOVER: 'handover',
  HANDOVER_CODE: 'handover-code',
  COMPLETE: 'complete',
  REVIEW: 'reviews',
}
const names = {
  RESCHEDULE: '申请改期', ACCEPT_RESCHEDULE: '同意改期', DECLINE_RESCHEDULE: '拒绝改期',
  TERMINATE: '申请协商终止', AGREE_TERMINATION: '同意终止交易', WITHDRAW_TERMINATION: '撤回取消申请',
  RETURN: '申请退货', ACCEPT_RETURN: '同意退货', REFUSE_RETURN: '拒绝退货并转交裁决',
  RECEIVE_RETURN: '确认实物已退回',
  ACCEPT: '确认接单',
  REJECT: '拒绝订单',
  CANCEL: '取消订单',
  HANDOVER: '登记交付',
  HANDOVER_CODE: '验货后生成确认码',
  COMPLETE: '确认收货',
  REVIEW: '评价对方',
}
const cancellation = {
  'cancelled by buyer': '买家已取消',
  'cancelled by seller': '卖家已取消',
  'seller confirmation timeout (24h)': '卖家超时未确认，订单已取消',
}
const warnings = {
  CANCEL: '确认取消本次预订？',
  COMPLETE: '请确认已经收到并验过商品。',
}
const at = (value) => value?.replace('T', ' ').slice(0, 16)
const available = computed(() =>
  (props.order.allowedActions || []).filter((action) => paths[action]),
)
const action = ref('')
const proposalId = ref(null)
const time = ref('')
const earliestMeeting = ref(nextMeetingMinute())
const place = ref('')
const confirmationCode = ref('')
const issuedCode = ref(null)
const inspectionRevision = computed(() => (props.order.tradeEvents || [])
  .filter(event => ['PROPOSAL_ACCEPTED', 'REQUESTED'].includes(event.action)).at(-1)?.id)
const reason = ref('')
const rating = ref('')
const content = ref('')
const anonymous = ref(false)
const uploads = ref([])
const busy = ref(false)
const error = ref('')
const caseDetail = ref(null)
const handoverTimeIssue = computed(() => {
  const { handover, createdAt, completedAt, cancelledAt } = props.order
  if (!handover) return ''
  const actual = Date.parse(handover.actualDeliveryTime)
  if (!Number.isFinite(actual)) return '历史记录缺少有效的交付时间，待核实'
  if (actual < Date.parse(createdAt)) return '历史记录的交付时间早于下单时间，待核实'
  if (actual > Date.parse(completedAt || cancelledAt) || actual > Date.now()) return '历史记录的交付时间超出交易时段，待核实'
  return ''
})
const evidence = ref(null)
const photoBusy = ref(false)
const base = computed(() => '/orders/' + encodeURIComponent(props.order.id))
const reviews = computed(() =>
  [
    ['我的评价', props.order.myReview],
    ['收到的评价', props.order.counterpartyReview],
  ].filter((entry) => entry[1]),
)

watch(inspectionRevision, () => {
  issuedCode.value = null
  confirmationCode.value = ''
})
watch(available, options => {
  if (!options.includes('HANDOVER_CODE')) issuedCode.value = null
  if (action.value && !options.includes(action.value)) choose('')
})
watch(() => props.order.reschedule?.id, id => {
  if (['ACCEPT_RESCHEDULE', 'DECLINE_RESCHEDULE'].includes(action.value) && proposalId.value !== id) choose('')
})

function choose(next) {
  error.value = ''
  reason.value = ''
  action.value = next
  earliestMeeting.value = nextMeetingMinute()
  proposalId.value = props.order.reschedule?.id
  time.value = ['RESCHEDULE', 'ACCEPT'].includes(next) ? props.order.agreedDeliveryTime?.slice(0, 16) || '' : ''
  place.value = ['RESCHEDULE', 'ACCEPT', 'HANDOVER'].includes(next) ? props.order.agreedDeliveryPlace || '' : ''
  confirmationCode.value = ''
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
    case 'RESCHEDULE':
      earliestMeeting.value = nextMeetingMinute()
      if (time.value < earliestMeeting.value) throw new Error('约定交付时间已过，请重新选择')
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
        deliveryPlace: place.value,
        deliveryMethod: props.order.deliveryMethod,
        confirmationCode: props.order.deliveryMethod === 'IN_PERSON' ? confirmationCode.value : undefined,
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
    const responds = ['ACCEPT_RESCHEDULE', 'DECLINE_RESCHEDULE'].includes(action.value)
    const path = (responds ? 'reschedules/' + proposalId.value + '/' : '') + paths[action.value]
    if (action.value === 'HANDOVER_CODE') {
      const revision = inspectionRevision.value
      issuedCode.value = null
      const code = await api.request(base.value + '/' + path, { method: 'POST' })
      if (inspectionRevision.value === revision && available.value.includes('HANDOVER_CODE')) issuedCode.value = code
      action.value = ''
      return
    } else if (action.value === 'HANDOVER') {
      await api.request(base.value + '/' + path, { method: 'POST', body: JSON.stringify(body) })
      confirmationCode.value = ''
    } else {
      await api.orderCommand(props.userId, base.value + '/' + path, body)
    }
    action.value = ''
    emit('refresh')
  } catch (e) {
    showError(e)
    if (e.status === 409) {
      ElMessage.warning(e.message)
      emit('refresh')
    }
  } finally {
    busy.value = false
    emit('busy', false)
  }
}

async function viewCase() {
  try {
    caseDetail.value = (await api.request(base.value + '/returns'))[0] || null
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
    <div v-if="order.reschedule" class="reschedule-summary">
      <strong>{{ order.reschedule.requester === userId ? '已申请改期，等待对方确认' : '对方提出改期，请确认新约定' }}</strong>
      <p>原约定 · {{ at(order.agreedDeliveryTime) }} · {{ order.agreedDeliveryPlace }}</p>
      <p>新提议 · {{ at(order.reschedule.time) }} · {{ order.reschedule.place }}</p>
    </div>
    <p v-if="order.terminationRequester && order.status === 'PENDING_HANDOVER'">取消原因 · {{ order.terminationReason }}</p>
    <el-button v-if="order.terminationRequester && order.status === 'PENDING_HANDOVER'" @click="emit('negotiate')">与对方沟通</el-button>
    <p v-if="order.manualReview || (order.itemFrozen && ['PENDING_SELLER_CONFIRM','PENDING_HANDOVER','RETURNING','DISPUTED'].includes(order.status))">订单等待人工处理。</p>
    <p v-if="order.awaitingPhysicalReturn">等待卖家确认收到退回的实物。</p>
    <template v-if="order.hasReturnRecord">
      <el-button plain @click="viewCase">查看退货记录</el-button>
      <p v-if="caseDetail">买家申请 · {{ caseDetail.buyerReason }}<br />卖家答复 · {{ caseDetail.sellerResponse || '待答复' }}<br v-if="caseDetail.decision" />{{ caseDetail.decision ? '裁决 · ' + (caseDetail.decision === 'UPHOLD' ? '交易有效' : '撤销交易') + ' · ' + caseDetail.reason : '' }}</p>
    </template>
    <p v-if="order.cancelReason">
      取消原因 · {{ cancellation[order.cancelReason] || order.cancelReason }}
    </p>
    <template v-if="order.handover">
      <h4>交付记录</h4>
      <p v-if="handoverTimeIssue" class="trade-error">{{ handoverTimeIssue }}</p>
      <p>
        {{ at(order.handover.actualDeliveryTime) }} · {{ order.handover.deliveryPlace }} ·
        {{ deliveryMethods[order.handover.deliveryMethod] }}
      </p>
      <el-button v-if="order.hasHandoverEvidence" plain :loading="photoBusy" @click="viewEvidence">{{
        evidence ? '刷新交付凭证' : '查看交付凭证'
      }}</el-button>
      <p v-if="!order.hasHandoverEvidence || (evidence && !evidence.length)">该订单未留存凭证图片</p>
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
      <template v-if="order.deliveryMethod === 'IN_PERSON'">当面验货后生成确认码，交给本单卖家。</template>
      卖家登记实际交付后，你可以确认收货。
    </p>
    <div v-if="issuedCode && userId === order.buyerId && available.includes('HANDOVER_CODE')" class="inspection-code" role="status">
      <b>向本单卖家出示确认码</b>
      <strong>{{ issuedCode.code }}</strong>
      <span>有效至 {{ at(issuedCode.expiresAt) }}。重新生成、双方同意改期或申请取消后，旧码失效。</span>
    </div>
    <p v-if="order.status === 'PENDING_HANDOVER' && order.handover && !order.terminationRequester && userId === order.sellerId">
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
        >{{ option === 'HANDOVER_CODE' && issuedCode ? '重新生成确认码' : names[option] }}</el-button
      >
    </div>
    <form v-else class="trade-order-form" @submit.prevent="submit">
      <fieldset :disabled="busy">
        <legend>{{ names[action] }}</legend>
        <template v-if="['ACCEPT', 'HANDOVER', 'RESCHEDULE'].includes(action)">
          <p v-if="action === 'HANDOVER'">请在实际交付后提交，系统会记录提交时间。</p>
          <label v-else>约定交付时间<input v-model="time" type="datetime-local" :min="earliestMeeting" @focus="earliestMeeting = nextMeetingMinute()" required /></label>
          <label
            >{{ action === 'HANDOVER' ? '实际交付地点' : '约定交付地点'
            }}<input v-model.trim="place" required maxlength="255"
          /></label>
        </template>
        <template v-if="action === 'HANDOVER'">
          <p>交付方式 · {{ deliveryMethods[order.deliveryMethod] }}</p>
          <label v-if="order.deliveryMethod === 'IN_PERSON'">买家验货确认码
            <input v-model.trim="confirmationCode" inputmode="numeric" pattern="[0-9]{8}" maxlength="8" autocomplete="off" required placeholder="输入买家提供的 8 位数字" />
          </label>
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
        <p v-if="action === 'HANDOVER_CODE'">请先当面检查商品。确认码有效期为 10 分钟，生成后仅向本单卖家出示。</p>
        <div class="order-buttons">
          <el-button @click="choose('')" :disabled="busy">返回</el-button
          ><el-button type="primary" native-type="submit" :loading="busy"
            >{{ action === 'HANDOVER_CODE' ? '已验货，生成确认码' : '提交' + names[action] }}</el-button
          >
        </div>
      </fieldset>
    </form>
    <p v-if="error" role="alert" class="trade-error">{{ error }}</p>
  </section>
</template>

<style scoped>
.inspection-code { display: grid; gap: 6px; padding: 14px 16px; margin: 12px 0; border: 1px solid #cbdcd1; border-radius: 10px; background: var(--mint); color: var(--green); }
.inspection-code strong { font: 700 clamp(24px, 5vw, 32px)/1.3 monospace; letter-spacing: .12em; user-select: all; }
.inspection-code span { font-size: 13px; line-height: 1.5; }
</style>
