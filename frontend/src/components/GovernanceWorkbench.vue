<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api } from '../api/client'

const props = defineProps({ user: Object })

const tab = ref('queue')
const loading = ref(false)
const error = ref('')

const rows = ref([])
const filters = reactive({ status: '', targetType: '' })

const drawer = ref(false)
const detail = ref(null)
const evidence = ref([])
const evidenceLoaded = ref(false)
const detailLoading = ref(false)

const sanctions = ref([])
const sanctionFilters = reactive({ status: '', type: '' })
const appeals = ref([])
const appealStatus = ref('PENDING')
const stats = ref(null)
const statsDates = ref([])
const statsCategory = ref('')
const categories = ref([])
const statsParams = computed(() => ({ from: statsDates.value?.[0], to: statsDates.value?.[1], categoryId: statsCategory.value }))
const metricLabels = {
  total: '合计', disputed: '期间进入纠纷', claimed: '期间受理次数', reversed: '期间改判', reviewed: '本人审核量', newListings: '期间首次上架', created: '期间创建', completed: '期间完成', cancelled: '期间取消',
  registered: '期间注册', verified: '当前已认证', ACTIVE: '正常', BANNED: '封禁', RESTRICTED: '限权', UNVERIFIED: '未认证', VERIFYING: '认证中',
  DRAFT: '草稿', PENDING_REVIEW: '待审核', REJECTED: '已驳回', LISTED: '当前在架', RESERVED: '已预订', SOLD: '已售', DELISTED: '已下架', FROZEN: '已冻结',
  PENDING_SELLER_CONFIRM: '待卖家确认', PENDING_HANDOVER: '待交付', COMPLETED: '已完成', CANCELLED: '已取消',
  RETURNING: '退货中', DISPUTED: '纠纷中',
}
const groups = [
  ['review', '本人商品审核', '按审核时间计数。'],
  ['items', '商品', '首次审核通过记入期间上架量，历史导入商品使用上架时间。状态为当前库存。'],
  ['orders', '订单', '期间创建、完成、取消与纠纷分别按各自发生时间统计。其余状态为当前订单存量。'],
  ['users', '学生账号', '注册按期间统计。认证与账号状态为当前数量，覆盖所有分类。'],
  ['reports', '举报', '受理次数按领取日期统计；其余按提交日期筛选，显示当前处理状态。'],
  ['sanctions', '处置', '按执行日期筛选，分别按处置类型与当前状态计数。'],
  ['appeals', '申诉', '期间改判按复核日期统计；其余按提交日期筛选，显示当前复核结果。'],
]
function metricLabel(group, key) {
  if (group === 'reports') return statusNames[key] || metricLabels[key] || key
  if (group === 'appeals') return appealNames[key] || metricLabels[key] || key
  if (group === 'sanctions') return sanctionNames[key] || sanctionStatusNames[key.replace('status_', '')] || metricLabels[key] || key
  return metricLabels[key] || key
}
function selectPeriod(days) {
  const today = new Date()
  const start = new Date(today)
  start.setDate(start.getDate() - days + 1)
  const localDay = d => [d.getFullYear(), String(d.getMonth() + 1).padStart(2, '0'), String(d.getDate()).padStart(2, '0')].join('-')
  statsDates.value = [localDay(start), localDay(today)]
  loadStats()
}

const evidenceRequestDialog = ref(false)
const evidenceReason = ref('')
const dismissDialog = ref(false)
const dismissForm = reactive({ reason: '' })
const suggestDialog = ref(false)
const suggestForm = reactive({ outcome: 'SANCTION', sanctionType: 'WARNING', basisItems: '', reason: '' })
const sanctionDialog = ref(false)
const sanctionForm = reactive({
  type: 'WARNING',
  basisItems: '',
  reason: '',
  endsAt: '',
  confirm: false,
})
const reviewDialog = ref(false)
const reviewForm = reactive({ upheld: true, reason: '', confirm: false })
const reviewTarget = ref(null)
const submitting = ref(false)

const isAdmin = computed(() => props.user?.role === 'ADMIN')
const isAuditor = computed(() => props.user?.role === 'AUDITOR')

const statusNames = {
  PENDING: '待受理',
  VERIFYING: '核实中',
  DISMISSED: '已驳回',
  SANCTIONED: '已处置',
  APPEALING: '申诉复核中',
  EFFECTIVE: '处置生效',
}
const typeNames = {
  ITEM: '商品',
  USER: '用户',
}
const reportTypeNames = {
  FALSE_INFO: '虚假信息',
  PROHIBITED_ITEM: '违禁物品',
  FRAUD: '诈骗',
  HARASSMENT: '骚扰',
  INFRINGEMENT: '侵权',
}
const sanctionNames = {
  WARNING: '警告',
  ITEM_DELIST: '下架商品',
  RESTRICT_POSTING: '限制发布与咨询',
  BAN: '封禁账号',
}
const sanctionStatusNames = { ACTIVE: '生效中', LIFTED: '已撤销', EXPIRED: '已期满' }
const appealNames = { PENDING: '待复核', UPHELD: '维持原处置', REVERSED: '改判撤销' }

function day(value) {
  return value ? String(value).slice(0, 10) : '—'
}
function time(value) {
  return value ? String(value).replace('T', ' ').slice(0, 16) : '—'
}
function statusTag(status) {
  if (status === 'PENDING') return 'warning'
  if (status === 'VERIFYING' || status === 'APPEALING') return 'primary'
  if (status === 'SANCTIONED' || status === 'EFFECTIVE') return 'danger'
  return 'info'
}

async function loadQueue() {
  loading.value = true
  error.value = ''
  try {
    rows.value = (await api.adminReports(filters)) || []
  } catch (exception) {
    error.value = exception.message
  } finally {
    loading.value = false
  }
}

async function loadSanctions() {
  loading.value = true
  error.value = ''
  try {
    sanctions.value = (await api.adminSanctions(sanctionFilters)) || []
  } catch (exception) {
    error.value = exception.message
  } finally {
    loading.value = false
  }
}

async function loadAppeals() {
  loading.value = true
  error.value = ''
  try {
    appeals.value = (await api.adminAppeals({ status: appealStatus.value })) || []
  } catch (exception) {
    error.value = exception.message
  } finally {
    loading.value = false
  }
}

let statsRequest = 0
async function loadStats() {
  const revision = ++statsRequest
  stats.value = null
  loading.value = true
  error.value = ''
  try {
    const [data, options] = await Promise.all([api.governanceStats(statsParams.value), categories.value.length ? categories.value : api.categories()])
    if (revision !== statsRequest) return
    stats.value = data
    categories.value = options
  } catch (exception) {
    if (revision === statsRequest) error.value = exception.message
  } finally {
    if (revision === statsRequest) loading.value = false
  }
}

function loadTab() {
  if (tab.value === 'queue') loadQueue()
  else if (tab.value === 'sanctions') loadSanctions()
  else if (tab.value === 'appeals') loadAppeals()
  else loadStats()
}

async function copyTargetId(report) {
  try {
    await navigator.clipboard.writeText(report.reportedItemId || report.reportedUserId)
    ElMessage.success('已复制对象编号')
  } catch {
    ElMessage.warning('请选中编号后手动复制')
  }
}

async function openDetail(row) {
  drawer.value = true
  detailLoading.value = true
  detail.value = null
  evidence.value = []
  evidenceLoaded.value = false
  try {
    detail.value = await api.adminReport(row.id)
  } catch (exception) {
    ElMessage.error(exception.message)
  } finally {
    detailLoading.value = false
  }
}

async function loadEvidence() {
  if (!detail.value) return
  // 每次查看证据都会写审计留痕，这里显式提示，避免无意重复查看。
  try {
    await ElMessageBox.confirm(
      '查看举报证据会记录查看人与查看时间（举报单号已关联），请仅在核实需要时查看。',
      '查看证据',
      { confirmButtonText: '查看', cancelButtonText: '取消', type: 'warning' },
    )
  } catch {
    return
  }
  try {
    evidence.value = (await api.adminReportEvidence(detail.value.report.id)) || []
    evidenceLoaded.value = true
  } catch (exception) {
    ElMessage.error(exception.message)
  }
}

async function claim(row) {
  try {
    await api.claimReport(row.id)
    ElMessage.success('已领取，举报进入核实中')
    await loadQueue()
  } catch (exception) {
    ElMessage.error(exception.message)
  }
}

function openEvidenceRequest(row) {
  currentRow.value = row
  evidenceReason.value = ''
  evidenceRequestDialog.value = true
}

async function requestEvidence() {
  const reason = evidenceReason.value.trim()
  if (!reason || submitting.value) return
  submitting.value = true
  try {
    await api.requestReportEvidence(currentRow.value.id, reason)
    evidenceRequestDialog.value = false
    ElMessage.success('已通知举报人补充指定证据')
    await loadQueue()
  } catch (exception) {
    ElMessage.error(exception.message)
  } finally {
    submitting.value = false
  }
}

function openDismiss(row) {
  detail.value = detail.value && detail.value.report.id === row.id ? detail.value : null
  dismissForm.reason = ''
  dismissDialog.value = true
  currentRow.value = row
}

function openSuggest(row) {
  currentRow.value = row
  suggestForm.outcome = 'SANCTION'
  suggestForm.sanctionType = 'WARNING'
  suggestForm.basisItems = ''
  suggestForm.reason = ''
  suggestDialog.value = true
}

function openSanction(row) {
  currentRow.value = row
  sanctionForm.type = row.suggestedType || 'WARNING'
  sanctionForm.basisItems = row.suggestedBasis || ''
  sanctionForm.reason = row.suggestedReason || ''
  sanctionForm.endsAt = ''
  sanctionForm.confirm = false
  sanctionDialog.value = true
}

const currentRow = ref(null)

async function submitDismiss() {
  const reason = dismissForm.reason.trim()
  if (reason.length < 5) return ElMessage.warning('请填写至少 5 字的驳回理由')
  submitting.value = true
  try {
    await api.dismissReport(currentRow.value.id, reason)
    ElMessage.success('已驳回该举报，双方会收到通知')
    dismissDialog.value = false
    await loadQueue()
  } catch (exception) {
    ElMessage.error(exception.message)
  } finally {
    submitting.value = false
  }
}

async function submitSuggest() {
  const reason = suggestForm.reason.trim()
  if (reason.length < 5) return ElMessage.warning('请填写核实说明')
  const payload = { outcome: suggestForm.outcome, reason }
  if (suggestForm.outcome === 'SANCTION') {
    const basis = suggestForm.basisItems.trim()
    if (!/^(BR|FR)-\d{2,3}$/.test(basis))
      return ElMessage.warning('依据条目须填写规则编号，如 BR-13')
    payload.sanctionType = suggestForm.sanctionType
    payload.basisItems = basis
  }
  submitting.value = true
  try {
    await api.suggestReport(currentRow.value.id, payload)
    ElMessage.success('核实建议已提交，等待管理员决定执行')
    suggestDialog.value = false
    await loadQueue()
  } catch (exception) {
    ElMessage.error(exception.message)
  } finally {
    submitting.value = false
  }
}

async function submitSanction() {
  if (!/^(BR|FR)-\d{2,3}$/.test(sanctionForm.basisItems.trim()))
    return ElMessage.warning('依据条目须填写规则编号，如 BR-13')
  if (sanctionForm.reason.trim().length < 5) return ElMessage.warning('请填写处置理由')
  submitting.value = true
  try {
    const body = {
      type: sanctionForm.type,
      basisItems: sanctionForm.basisItems.trim(),
      reason: sanctionForm.reason.trim(),
      confirm: sanctionForm.confirm,
    }
    if (sanctionForm.endsAt) body.endsAt = sanctionForm.endsAt.length === 16 ? `${sanctionForm.endsAt}:00` : sanctionForm.endsAt
    await api.sanctionReport(props.user.id, currentRow.value.id, body)
    ElMessage.success('处置已执行，被处置人可在 7 日内申诉')
    sanctionDialog.value = false
    await loadQueue()
  } catch (exception) {
    ElMessage.error(exception.message)
  } finally {
    submitting.value = false
  }
}

function openReview(row) {
  reviewTarget.value = row
  reviewForm.upheld = true
  reviewForm.reason = ''
  reviewForm.confirm = false
  reviewDialog.value = true
}

async function submitReview() {
  if (reviewForm.reason.trim().length < 5) return ElMessage.warning('请填写复核理由')
  submitting.value = true
  try {
    await api.reviewAppeal(reviewTarget.value.id, {
      upheld: reviewForm.upheld,
      reason: reviewForm.reason.trim(),
      confirm: reviewForm.confirm,
    })
    ElMessage.success(reviewForm.upheld ? '已维持原处置' : '已改判，相关状态已按规则恢复')
    reviewDialog.value = false
    await loadAppeals()
  } catch (exception) {
    ElMessage.error(exception.message)
  } finally {
    submitting.value = false
  }
}

async function downloadCsv() {
  try {
    const blob = await api.exportGovernanceCsv(statsParams.value)
    const url = URL.createObjectURL(blob)
    const link = document.createElement('a')
    link.href = url
    link.download = `平台统计-${day(new Date().toISOString())}.csv`
    link.click()
    URL.revokeObjectURL(url)
  } catch (exception) {
    ElMessage.error(exception.message)
  }
}

onMounted(loadQueue)
</script>

<template>
  <div class="governance workbench-panel">
    <header class="workbench-heading">
      <div>
        <h2>举报与处置</h2>
        <p>{{ isAdmin ? '查看核实意见，决定处置方式并跟进申诉。' : '领取举报，核实证据并向管理员提交处理建议。' }}</p>
      </div>
      <el-button :loading="loading" @click="loadTab">刷新</el-button>
    </header>
    <el-alert v-if="error" :title="error" type="error" :closable="false" />

    <el-tabs v-model="tab" @tab-change="loadTab">
      <el-tab-pane label="举报队列" name="queue">
        <div class="toolbar">
          <el-select v-model="filters.status" placeholder="全部状态" clearable style="width: 140px" @change="loadQueue">
            <el-option v-for="(label, value) in statusNames" :key="value" :label="label" :value="value" />
          </el-select>
          <el-select v-model="filters.targetType" placeholder="全部对象" clearable style="width: 120px" @change="loadQueue">
            <el-option label="商品" value="ITEM" />
            <el-option label="用户" value="USER" />
          </el-select>
        </div>
        <el-table :data="rows" v-loading="loading" empty-text="暂无举报" style="width: 100%">
          <el-table-column label="对象" min-width="150">
            <template #default="{ row }">
              <b>{{ row.targetType === 'ITEM' ? row.reportedItemTitle || '商品名称未留存' : '用户' }}</b>
              <small v-if="row.targetType === 'USER'" class="muted"> · {{ row.reportedUserId }}</small>
            </template>
          </el-table-column>
          <el-table-column label="类型" width="110">
            <template #default="{ row }">{{ reportTypeNames[row.reportType] || row.reportType }}</template>
          </el-table-column>
          <el-table-column label="状态" width="120">
            <template #default="{ row }">
              <el-tag :type="statusTag(row.status)" effect="plain">
                {{ row.status === 'PENDING' && row.evidenceRequested ? '待补充证据' : statusNames[row.status] || row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="提交日期" width="120">
            <template #default="{ row }">{{ day(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="320">
            <template #default="{ row }">
              <el-button link type="primary" @click="openDetail(row)">详情</el-button>
              <el-button v-if="row.status === 'PENDING' && !row.evidenceDeadline" link type="primary" @click="claim(row)">{{ row.evidenceRequested ? '继续核实' : '领取' }}</el-button>
              <template v-if="row.status === 'VERIFYING'">
                <el-button
                  v-if="isAuditor && row.claimedBy === user.id"
                  link
                  type="warning"
                  @click="openEvidenceRequest(row)"
                >
                  要求补充
                </el-button>
                <el-button
                  v-if="isAuditor && row.claimedBy === user.id"
                  link
                  type="primary"
                  @click="openSuggest(row)"
                >
                  核实建议
                </el-button>
                <el-button v-if="isAdmin" link type="info" @click="openDismiss(row)">驳回</el-button>
                <el-button v-if="isAdmin" link type="danger" @click="openSanction(row)">处置</el-button>
              </template>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="处置记录" name="sanctions">
        <div class="toolbar">
          <el-select v-model="sanctionFilters.status" placeholder="全部状态" clearable style="width: 140px" @change="loadSanctions">
            <el-option v-for="(label, value) in sanctionStatusNames" :key="value" :label="label" :value="value" />
          </el-select>
          <el-select v-model="sanctionFilters.type" placeholder="全部类型" clearable style="width: 160px" @change="loadSanctions">
            <el-option v-for="(label, value) in sanctionNames" :key="value" :label="label" :value="value" />
          </el-select>
        </div>
        <el-table :data="sanctions" v-loading="loading" empty-text="暂无处置记录" style="width: 100%">
          <el-table-column label="处置" min-width="170">
            <template #default="{ row }">
              <b>{{ sanctionNames[row.type] || row.type }}</b>
              <small class="muted"> · {{ row.id }}</small>
            </template>
          </el-table-column>
          <el-table-column label="等级" width="80">
            <template #default="{ row }">{{ row.level }} 级</template>
          </el-table-column>
          <el-table-column prop="basisItems" label="依据" width="110" />
          <el-table-column label="状态" width="110">
            <template #default="{ row }">
              <el-tag :type="row.status === 'ACTIVE' ? 'warning' : 'info'" effect="plain">
                {{ sanctionStatusNames[row.status] || row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column label="执行时间" width="150">
            <template #default="{ row }">{{ time(row.executedAt) }}</template>
          </el-table-column>
          <el-table-column label="期限" width="120">
            <template #default="{ row }">{{ row.endsAt ? day(row.endsAt) : '长期' }}</template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="申诉复核" name="appeals">
        <p class="appeal-guidance">每项处置仅可申诉一次，由原执行人以外的管理员复核。</p>
        <div class="toolbar">
          <el-select v-model="appealStatus" placeholder="全部状态" clearable style="width: 150px" @change="loadAppeals">
            <el-option v-for="(label, value) in appealNames" :key="value" :label="label" :value="value" />
          </el-select>
        </div>
        <el-table :data="appeals" v-loading="loading" empty-text="暂无申诉" style="width: 100%">
          <el-table-column prop="reason" label="申诉理由" min-width="240" />
          <el-table-column label="状态" width="130">
            <template #default="{ row }">
              <el-tag :type="row.status === 'PENDING' ? 'warning' : 'success'" effect="plain">
                {{ appealNames[row.status] || row.status }}
              </el-tag>
            </template>
          </el-table-column>
          <el-table-column prop="decisionReason" label="复核意见" min-width="180" />
          <el-table-column label="提交时间" width="150">
            <template #default="{ row }">{{ time(row.createdAt) }}</template>
          </el-table-column>
          <el-table-column label="操作" width="110">
            <template #default="{ row }">
              <el-button
                v-if="isAdmin && row.status === 'PENDING'"
                link
                type="primary"
                @click="openReview(row)"
              >
                复核
              </el-button>
            </template>
          </el-table-column>
        </el-table>
      </el-tab-pane>

      <el-tab-pane label="统计看板" name="stats">
        <div class="toolbar">
          <el-date-picker v-model="statsDates" type="daterange" value-format="YYYY-MM-DD" start-placeholder="开始日期" end-placeholder="结束日期" @change="loadStats" />
          <el-button v-for="[days, title] in [[1,'今天'],[7,'近七天'],[30,'近三十天']]" :key="days" @click="selectPeriod(days)">{{ title }}</el-button>
          <el-select v-model="statsCategory" clearable placeholder="全部分类" style="width:150px" @change="loadStats">
            <el-option v-for="c in categories" :key="c.id" :value="c.id" :label="c.name" />
          </el-select>
          <el-button v-if="isAdmin" :disabled="!stats" @click="downloadCsv">导出统计 CSV</el-button>
        </div>
        <template v-if="stats">
          <section v-for="[key, title, note] in groups.filter(g => stats[g[0]])" :key="key">
            <h3 class="governance-subtitle">{{ title }}</h3>
            <p class="muted">{{ note }}</p>
            <div class="stat-grid">
              <div v-for="(value, metric) in stats[key]" :key="metric" class="stat-card">
                <span class="muted">{{ metricLabel(key, metric) }}</span><b>{{ value }}</b>
              </div>
            </div>
          </section>
        </template>
      </el-tab-pane>
    </el-tabs>

    <el-drawer v-model="drawer" title="举报详情" size="min(560px, 96vw)">
      <div v-loading="detailLoading">
        <template v-if="detail">
          <h3 class="governance-subtitle">{{ reportTypeNames[detail.report.reportType] }} · {{ statusNames[detail.report.status] }}</h3>
          <el-descriptions :column="1" border size="small">
            <el-descriptions-item label="举报编号">{{ detail.report.id }}</el-descriptions-item>
            <el-descriptions-item label="对象">
              {{ detail.report.targetType === 'ITEM' ? detail.report.reportedItemTitle || '商品名称未留存' : '用户' }}
            </el-descriptions-item>
            <el-descriptions-item label="对象编号">
              {{ detail.report.reportedItemId || detail.report.reportedUserId }}
              <el-button link @click="copyTargetId(detail.report)">复制编号</el-button>
            </el-descriptions-item>
            <el-descriptions-item label="举报人">{{ detail.report.reporterId }}</el-descriptions-item>
            <el-descriptions-item label="事实描述">{{ detail.report.description }}</el-descriptions-item>
            <el-descriptions-item label="领取人">{{ detail.report.claimedBy || '未领取' }}</el-descriptions-item>
            <el-descriptions-item label="提交日期">{{ day(detail.report.createdAt) }}</el-descriptions-item>
            <el-descriptions-item v-if="detail.report.evidenceRequestReason" label="最近补证要求">
              {{ detail.report.evidenceRequestReason }}
            </el-descriptions-item>
            <el-descriptions-item v-if="detail.report.evidenceDeadline" label="补充截止">
              {{ time(detail.report.evidenceDeadline) }}
            </el-descriptions-item>
            <el-descriptions-item v-if="detail.report.suggestion" label="核实建议">
              {{ detail.report.suggestion }} · {{ detail.report.suggestedType ? sanctionNames[detail.report.suggestedType] : '' }}
              {{ detail.report.suggestedBasis }} {{ detail.report.suggestedReason }}
            </el-descriptions-item>
            <el-descriptions-item v-if="detail.report.resolutionReason" label="处理理由">
              {{ detail.report.resolutionReason }}
            </el-descriptions-item>
          </el-descriptions>

          <h3 class="governance-subtitle">证据（已查看 {{ detail.evidenceViews }} 次）</h3>
          <el-button v-if="!evidenceLoaded" size="small" @click="loadEvidence">查看证据</el-button>
          <div v-else class="evidence-list">
            <a v-for="item in evidence" :key="item.id" :href="item.url" target="_blank" rel="noopener">
              证据 {{ item.id }}
            </a>
            <p v-if="!evidence.length" class="muted">该举报没有关联证据。</p>
          </div>

          <h3 class="governance-subtitle">处置记录</h3>
          <p v-if="!detail.sanctions.length" class="muted">尚未执行处置。</p>
          <ul v-else class="plain-list">
            <li v-for="item in detail.sanctions" :key="item.id">
              {{ sanctionNames[item.type] }}（{{ item.level }} 级）· {{ item.basisItems }} ·
              {{ sanctionStatusNames[item.status] }} · {{ day(item.executedAt) }}
            </li>
          </ul>

          <h3 class="governance-subtitle">申诉</h3>
          <p v-if="!detail.appeal" class="muted">暂无申诉。</p>
          <p v-else>
            {{ appealNames[detail.appeal.status] }} · {{ detail.appeal.reason }}
            <span v-if="detail.appeal.decisionReason"> · 复核意见：{{ detail.appeal.decisionReason }}</span>
          </p>
        </template>
      </div>
    </el-drawer>

    <el-dialog v-model="evidenceRequestDialog" title="要求补充证据" width="min(480px, 94vw)"
               :close-on-click-modal="!submitting" :close-on-press-escape="!submitting" :show-close="!submitting">
      <label for="evidence-reason">请说明缺少哪些证据，以及举报人需要补交什么。</label>
      <el-input id="evidence-reason" v-model="evidenceReason" type="textarea" :rows="4"
                maxlength="300" show-word-limit :disabled="submitting"
                placeholder="例如：现有照片只拍到了外包装，请补充商品页标注亮度档位的截图。" />
      <template #footer>
        <el-button :disabled="submitting" @click="evidenceRequestDialog = false">取消</el-button>
        <el-button type="primary" :disabled="!evidenceReason.trim()" :loading="submitting" @click="requestEvidence">
          发送补证要求
        </el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="dismissDialog" title="驳回举报" width="min(480px, 94vw)">
      <el-input v-model="dismissForm.reason" type="textarea" :rows="4" maxlength="300" show-word-limit placeholder="请填写驳回理由（对举报人可见）" />
      <template #footer>
        <el-button @click="dismissDialog = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitDismiss">确认驳回</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="suggestDialog" title="核实建议" width="min(520px, 94vw)">
      <el-form label-width="96px">
        <el-form-item label="结论">
          <el-radio-group v-model="suggestForm.outcome">
            <el-radio value="SANCTION">建议处置</el-radio>
            <el-radio value="DISMISS">不构成违规</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item v-if="suggestForm.outcome === 'SANCTION'" label="处置类型">
          <el-select v-model="suggestForm.sanctionType" style="width: 100%">
            <el-option v-for="(label, value) in sanctionNames" :key="value" :label="label" :value="value" />
          </el-select>
        </el-form-item>
        <el-form-item v-if="suggestForm.outcome === 'SANCTION'" label="依据条目">
          <el-input v-model="suggestForm.basisItems" placeholder="如 BR-13" />
        </el-form-item>
        <el-form-item label="核实说明">
          <el-input v-model="suggestForm.reason" type="textarea" :rows="4" maxlength="500" show-word-limit />
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="suggestDialog = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitSuggest">提交建议</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="sanctionDialog" title="执行处置" width="min(540px, 94vw)">
      <el-form label-width="96px">
        <el-form-item label="处置类型">
          <el-select v-model="sanctionForm.type" style="width: 100%">
            <el-option v-for="(label, value) in sanctionNames" :key="value" :label="label" :value="value" />
          </el-select>
        </el-form-item>
        <el-form-item label="依据条目">
          <el-input v-model="sanctionForm.basisItems" placeholder="必填规则编号，如 BR-13、FR-09-06" />
        </el-form-item>
        <el-form-item label="处置理由">
          <el-input v-model="sanctionForm.reason" type="textarea" :rows="4" maxlength="300" show-word-limit />
        </el-form-item>
        <el-form-item label="到期时间">
          <el-date-picker v-model="sanctionForm.endsAt" type="datetime" value-format="YYYY-MM-DDTHH:mm:ss" placeholder="警告/封禁可留空（长期）" style="width: 100%" />
        </el-form-item>
        <el-form-item v-if="sanctionForm.type === 'BAN'" label="二次确认">
          <el-checkbox v-model="sanctionForm.confirm">确认封禁该账号（在售商品将全部下架冻结）</el-checkbox>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="sanctionDialog = false">取消</el-button>
        <el-button type="danger" :loading="submitting" @click="submitSanction">执行处置</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="reviewDialog" title="申诉复核" width="min(520px, 94vw)">
      <el-form label-width="96px">
        <el-form-item label="复核结论">
          <el-radio-group v-model="reviewForm.upheld">
            <el-radio :value="true">维持原处置</el-radio>
            <el-radio :value="false">改判撤销</el-radio>
          </el-radio-group>
        </el-form-item>
        <el-form-item label="复核理由">
          <el-input v-model="reviewForm.reason" type="textarea" :rows="4" maxlength="500" show-word-limit />
        </el-form-item>
        <el-form-item v-if="!reviewForm.upheld" label="二次确认">
          <el-checkbox v-model="reviewForm.confirm">确认改判并恢复相关账号与商品状态</el-checkbox>
        </el-form-item>
      </el-form>
      <template #footer>
        <el-button @click="reviewDialog = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitReview">提交复核</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.appeal-guidance {
  color: #465d53;
  font-size: 14px;
  line-height: 1.6;
}

.governance-subtitle {
  margin: 22px 0 10px;
  font-size: 15px;
}

.toolbar {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  align-items: center;
  margin: 4px 0 18px;
}

.stat-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(130px, 1fr));
  gap: 10px;
}

.stat-card {
  display: flex;
  flex-direction: column;
  gap: 8px;
  background: #f5f8f5;
  font-variant-numeric: tabular-nums;
  padding: 16px;
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
}

.evidence-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.plain-list {
  margin: 0;
  padding-left: 18px;
  line-height: 1.8;
}
</style>
