<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../api/client'
import ItemPhotos from './ItemPhotos.vue'
import { conditions, deliveryMethods } from '../data/tradeLabels'

const props = defineProps({ user: Object, statusNames: Object })
const emit = defineEmits(['open-item', 'open-order', 'expired'])

const items = ref([])
const orders = ref([])
const categories = ref([])
const loading = ref(false)
const busy = ref(false)
const error = ref('')
const tab = ref('ALL')
const showEdit = ref(false)
const editTarget = ref(null)
const editForm = ref({
  title: '',
  description: '',
  price: '',
  categoryId: '',
  itemCondition: 'LIKE_NEW',
  deliveryMethod: 'IN_PERSON',
})

const tabs = [
  ['ALL', '全部'],
  ['ACTIVE', '在售 / 预订'],
  ['PENDING', '待审核'],
  ['SOLD', '已售出'],
  ['OFFLINE', '草稿与已下架'],
  ['FROZEN', '已冻结'],
]
const groups = {
  ALL: null,
  ACTIVE: ['LISTED', 'RESERVED'],
  PENDING: ['PENDING_REVIEW'],
  SOLD: ['SOLD'],
  OFFLINE: ['DRAFT', 'REJECTED', 'DELISTED'],
  FROZEN: ['FROZEN'],
}
const editable = ['DRAFT', 'REJECTED', 'LISTED', 'DELISTED']
const returnActions = ['ACCEPT_RETURN', 'REFUSE_RETURN', 'RECEIVE_RETURN']
const actionNames = {
  ACCEPT_RETURN: '同意退货',
  REFUSE_RETURN: '拒绝退货并转交裁决',
  RECEIVE_RETURN: '确认实物已退回',
}
const orderNames = {
  PENDING_SELLER_CONFIRM: '待我确认',
  PENDING_HANDOVER: '待交付',
  RETURNING: '退货中',
  DISPUTED: '纠纷裁决中',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
}

// 售后卡片的一句话状态：退货中 / 等待确认实物 / 已转裁决，避免买家动作前后提示不变。
function salesHint(order) {
  if (order.status === 'DISPUTED') return '纠纷裁决中 · 管理员裁决后自动处理'
  if (order.awaitingPhysicalReturn) return '已取消 · 等待你确认收到退回的实物'
  if (order.status === 'RETURNING') return '退货中 · 买家申请退货，等待你处理'
  return orderNames[order.status] || order.status
}

function label(status) {
  return props.statusNames?.[status] || status
}
function time(value) {
  return value ? value.replace('T', ' ').slice(0, 16) : '—'
}
function priceText(value) {
  const number = Number(value)
  return Number.isFinite(number) ? number.toFixed(2) : '—'
}

const rows = computed(() =>
  items.value.map((row) => ({
    ...row,
    priceText: priceText(row.price),
    statusLabel: label(row.status),
    created: time(row.createdAt),
    published: time(row.publishedAt),
  })),
)
const counts = computed(() => {
  const result = { ALL: rows.value.length }
  Object.entries(groups).forEach(([key, statuses]) => {
    if (!statuses) return
    result[key] = rows.value.filter((row) => statuses.includes(row.status)).length
  })
  return result
})
const visible = computed(() => {
  const statuses = groups[tab.value]
  return statuses ? rows.value.filter((row) => statuses.includes(row.status)) : rows.value
})
const salesOrders = computed(() => orders.value.filter((order) => order.sellerId === props.user?.id))
const afterSales = computed(() =>
  salesOrders.value.filter((order) =>
    (order.allowedActions || []).some((action) => returnActions.includes(action)),
  ),
)
// 退款不是平台代收代付：这里处理的是“退货 + 订单取消”，金额与交付记录都在订单详情里。
const pendingRefundCount = computed(() => afterSales.value.length)
const returnCases = ref({})

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [mine, list, cats] = await Promise.all([
      api.myItems(),
      api.listOrders(),
      categories.value.length ? Promise.resolve(categories.value) : api.categories(),
    ])
    items.value = Array.isArray(mine) ? mine : []
    orders.value = Array.isArray(list) ? list : []
    categories.value = Array.isArray(cats) ? cats : []
    // 退货理由与裁决结论不在订单列表里，按订单逐个取，取不到不影响页面。
    const relevant = orders.value.filter(
      (order) => order.status === 'RETURNING' || order.status === 'DISPUTED' || order.awaitingPhysicalReturn,
    )
    const cases = await Promise.all(relevant.map((order) => api.orderCases(order.id).catch(() => [])))
    const next = {}
    relevant.forEach((order, index) => {
      next[order.id] = (cases[index] || [])[0] || null
    })
    returnCases.value = next
  } catch (e) {
    error.value = e.message
    if (e.status === 401) emit('expired', e)
  } finally {
    loading.value = false
  }
}

onMounted(load)

function canEdit(row) {
  return editable.includes(row.status)
}
function canSubmit(row) {
  return ['DRAFT', 'REJECTED', 'DELISTED'].includes(row.status)
}
function openEdit(row) {
  editTarget.value = row
  editForm.value = {
    title: row.title || '',
    description: row.description || '',
    price: String(row.price ?? ''),
    categoryId: row.categoryId || '',
    itemCondition: row.itemCondition || 'LIKE_NEW',
    deliveryMethod: row.deliveryMethod || 'IN_PERSON',
  }
  showEdit.value = true
}
async function saveEdit() {
  if (busy.value || !editTarget.value) return
  const form = editForm.value
  if (!form.title.trim() || form.title.trim().length < 4) {
    ElMessage.warning('标题至少 4 个字')
    return
  }
  if (!(Number(form.price) > 0)) {
    ElMessage.warning('请填写有效价格')
    return
  }
  busy.value = true
  try {
    await api.request('/items/' + encodeURIComponent(editTarget.value.id), {
      method: 'PUT',
      body: JSON.stringify({
        title: form.title.trim(),
        description: form.description.trim(),
        price: Number(form.price),
        categoryId: form.categoryId,
        itemCondition: form.itemCondition,
        deliveryMethod: form.deliveryMethod,
      }),
    })
    showEdit.value = false
    ElMessage.success('商品已保存' + (editTarget.value.status === 'LISTED' ? '，价格变动会重新提交审核' : ''))
    await load()
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    busy.value = false
  }
}
async function command(row, path, message) {
  if (busy.value) return
  busy.value = true
  try {
    await api.request('/items/' + encodeURIComponent(row.id) + '/' + path, { method: 'POST' })
    ElMessage.success(message)
    await load()
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    busy.value = false
  }
}
async function submitReview(row) {
  await command(row, 'submit', '已提交审核，等待审核员处理')
}
async function offShelf(row) {
  await command(row, 'off-shelf', '商品已下架')
}
async function onShelf(row) {
  await command(row, 'on-shelf', '已重新提交审核，通过后恢复在售')
}

async function handleReturn(order, action) {
  if (busy.value) return
  if (action === 'RECEIVE_RETURN') {
    const confirmed = await ElMessageBox.confirm(
      '确认已经收到买家退回的实物？确认后商品才会恢复可预约。',
      '确认实物已退回',
      { type: 'warning', confirmButtonText: '已收到实物', cancelButtonText: '再等等' },
    ).catch(() => null)
    if (!confirmed) return
  } else if (action === 'ACCEPT_RETURN') {
    const input = await ElMessageBox.prompt(
      '同意退货会取消订单并暂扣商品，直到你确认收到退回的实物。可填写给买家的说明：',
      '同意退货',
      {
        inputValue: '已同意退货，请按约定把商品退回。',
        inputValidator: (value) => Boolean(value?.trim()) || '请填写说明',
      },
    ).catch(() => null)
    if (!input) return
    order._reason = input.value.trim()
  } else {
    const input = await ElMessageBox.prompt(
      '拒绝退货会转交管理员裁决，请说明理由：',
      '拒绝退货',
      { inputValidator: (value) => Boolean(value?.trim()) || '请填写拒绝理由' },
    ).catch(() => null)
    if (!input) return
    order._reason = input.value.trim()
  }
  busy.value = true
  try {
    const path = '/orders/' + encodeURIComponent(order.id) + '/returns/' + action.split('_')[0].toLowerCase()
    const body = action === 'RECEIVE_RETURN' ? { reason: '卖家确认已收到退回实物' } : { reason: order._reason }
    await api.orderCommand(props.user.id, path, body)
    ElMessage.success(action === 'RECEIVE_RETURN' ? '已确认收货，商品恢复可预约' : '已提交处理')
    await load()
  } catch (e) {
    ElMessage.error(e.message)
  } finally {
    order._reason = ''
    busy.value = false
  }
}
</script>

<template>
  <section class="seller-items">
    <div class="seller-head">
      <div>
        <span class="eyebrow">SELLER CONSOLE</span>
        <h2>我的商品</h2>
        <p class="muted">发布后的商品都在这里：改价、上下架、提交审核；买家申请退货时，在下方「售后待处理」处理。</p>
      </div>
      <el-button :loading="loading" @click="load">刷新</el-button>
    </div>

    <el-alert v-if="error" :title="error" type="error" :closable="false" />

    <div class="seller-stats">
      <div class="seller-stat"><b>{{ counts.ALL || 0 }}</b><span>全部商品</span></div>
      <div class="seller-stat"><b>{{ counts.ACTIVE || 0 }}</b><span>在售 / 预订</span></div>
      <div class="seller-stat"><b>{{ counts.PENDING || 0 }}</b><span>待审核</span></div>
      <div class="seller-stat"><b>{{ counts.SOLD || 0 }}</b><span>已售出</span></div>
      <div class="seller-stat"><b>{{ pendingRefundCount }}</b><span>售后待处理</span></div>
    </div>

    <section class="form-card after-sales-card">
      <div class="split-title">
        <div>
          <span class="eyebrow">AFTER SALES</span>
          <h3>售后待处理<template v-if="pendingRefundCount"> · {{ pendingRefundCount }} 笔</template></h3>
        </div>
      </div>
      <div v-if="!afterSales.length" class="empty-state compact">当前没有需要处理的退货或退款。买家申请退货后会出现在这里。</div>
      <article v-for="order in afterSales" :key="order.id" class="after-sales-row">
        <div class="after-sales-main">
          <span class="eyebrow">订单 {{ order.id }}</span>
          <h4>{{ order.itemTitle || '商品' }} · ¥{{ priceText(order.price) }}</h4>
          <small class="muted">{{ salesHint(order) }}</small>
          <p v-if="returnCases[order.id]?.buyerReason" class="return-reason">
            退货理由：{{ returnCases[order.id].buyerReason }}
          </p>
          <p v-if="returnCases[order.id]?.decision" class="return-reason">
            管理员裁决：{{ returnCases[order.id].decision === 'UPHOLD' ? '维持成交' : '撤销订单' }}
            <template v-if="returnCases[order.id].reason"> · {{ returnCases[order.id].reason }}</template>
          </p>
        </div>
        <div class="after-sales-actions">
          <el-button
            v-for="action in (order.allowedActions || []).filter((item) => returnActions.includes(item))"
            :key="action"
            :type="action === 'REFUSE_RETURN' ? 'default' : 'primary'"
            :disabled="busy"
            @click="handleReturn(order, action)"
          >{{ actionNames[action] }}</el-button>
          <el-button text @click="emit('open-order', order.id)">订单详情</el-button>
        </div>
      </article>
    </section>

    <section class="form-card">
      <div class="order-tabs">
        <button
          v-for="[key, name] in tabs"
          :key="key"
          :class="{ active: tab === key }"
          @click="tab = key"
        >{{ name }}<i>{{ counts[key] || 0 }}</i></button>
      </div>
      <div v-if="loading" class="empty-state">正在读取商品…</div>
      <div v-else-if="!visible.length" class="empty-state compact">
        <p>这个分类下还没有商品。</p>
        <el-button type="primary" plain @click="$emit('open-publish')">去发布闲置</el-button>
      </div>
      <el-table v-else :data="visible" style="width: 100%">
        <el-table-column label="商品" min-width="280">
          <template #default="{ row }">
            <div class="table-product">
              <ItemPhotos :id="row.id" :title="row.title" />
              <span>
                <b>{{ row.title }}</b>
                <small>¥{{ row.priceText }} · {{ conditions[row.itemCondition] || '成色未填' }} · {{ deliveryMethods[row.deliveryMethod] || '交付方式未填' }}</small>
                <small v-if="row.rejectReason" class="reject-reason">驳回原因：{{ row.rejectReason }}</small>
                <small v-else-if="row.status === 'FROZEN'" class="muted">处置冻结中，解除后可继续上架</small>
              </span>
            </div>
          </template>
        </el-table-column>
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag
              :type="row.status === 'LISTED' ? 'success' : row.status === 'FROZEN' || row.status === 'REJECTED' ? 'danger' : 'info'"
              effect="plain"
            >{{ row.statusLabel }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="发布/更新时间" width="150">
          <template #default="{ row }">{{ row.published !== '—' ? row.published : row.created }}</template>
        </el-table-column>
        <el-table-column label="操作" width="250">
          <template #default="{ row }">
            <el-button v-if="row.status === 'LISTED'" link type="primary" :disabled="busy" @click="offShelf(row)">下架</el-button>
            <el-button v-if="row.status === 'DELISTED'" link type="primary" :disabled="busy" @click="onShelf(row)">重新上架</el-button>
            <el-button v-if="canSubmit(row)" link type="primary" :disabled="busy" @click="submitReview(row)">提交审核</el-button>
            <el-button v-if="canEdit(row)" link type="primary" :disabled="busy" @click="openEdit(row)">编辑</el-button>
            <el-button v-if="['LISTED', 'RESERVED'].includes(row.status)" link @click="emit('open-item', row.id)">查看</el-button>
            <el-button v-if="['RESERVED', 'SOLD'].includes(row.status)" link @click="emit('open-orders')">订单</el-button>
          </template>
        </el-table-column>
      </el-table>
    </section>

    <el-dialog v-model="showEdit" title="编辑商品" width="min(560px, 94vw)" :close-on-click-modal="!busy">
      <form class="seller-edit-form" @submit.prevent="saveEdit">
        <label>标题<input v-model.trim="editForm.title" maxlength="60" required /></label>
        <label>描述<textarea v-model.trim="editForm.description" maxlength="1000" rows="4" /></label>
        <div class="seller-edit-grid">
          <label>价格<input v-model="editForm.price" type="number" min="0.01" step="0.01" required /></label>
          <label>分类
            <select v-model="editForm.categoryId" required>
              <option v-for="category in categories" :key="category.id" :value="category.id">{{ category.name }}</option>
            </select>
          </label>
          <label>成色
            <select v-model="editForm.itemCondition">
              <option v-for="(name, value) in conditions" :key="value" :value="value">{{ name }}</option>
            </select>
          </label>
          <label>交付方式
            <select v-model="editForm.deliveryMethod">
              <option v-for="(name, value) in deliveryMethods" :key="value" :value="value">{{ name }}</option>
            </select>
          </label>
        </div>
        <p class="muted">在售商品改价后会重新进入审核；改标题或描述不影响在售状态。</p>
        <div class="seller-edit-actions">
          <el-button :disabled="busy" @click="showEdit = false">取消</el-button>
          <el-button type="primary" native-type="submit" :loading="busy">保存</el-button>
        </div>
      </form>
    </el-dialog>
  </section>
</template>

<style scoped>
.seller-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 18px;
}
.seller-head h2 {
  margin: 4px 0 6px;
}
.seller-stats {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 12px;
  margin: 16px 0 20px;
}
.seller-stat {
  background: #fff;
  border: 1px solid #e8e3d9;
  border-radius: 14px;
  padding: 14px 16px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}
.seller-stat b {
  font-size: 24px;
  line-height: 1.1;
}
.seller-stat span {
  color: #7a7568;
  font-size: 13px;
}
.after-sales-card {
  margin-bottom: 20px;
}
.after-sales-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  padding: 14px 0;
  border-top: 1px dashed #e8e3d9;
}
.after-sales-row:first-of-type {
  border-top: none;
}
.after-sales-main h4 {
  margin: 4px 0;
}
.return-reason {
  margin: 6px 0 0;
  max-width: 620px;
  color: #6b5b4a;
  font-size: 13px;
  line-height: 1.6;
  word-break: break-word;
}
.after-sales-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.empty-state.compact {
  padding: 18px 0;
}
.reject-reason {
  color: #c45656;
}
.seller-edit-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}
.seller-edit-form label {
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 14px;
}
.seller-edit-form input,
.seller-edit-form select,
.seller-edit-form textarea {
  border: 1px solid #ddd6c8;
  border-radius: 10px;
  padding: 9px 12px;
  font: inherit;
  background: #fff;
}
.seller-edit-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}
.seller-edit-actions {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
}
@media (max-width: 860px) {
  .seller-stats {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
  .after-sales-row {
    align-items: flex-start;
    flex-direction: column;
  }
  .seller-edit-grid {
    grid-template-columns: 1fr;
  }
}
</style>
