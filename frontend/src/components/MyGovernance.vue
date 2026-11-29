<script setup>
import { onMounted, reactive, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../api/client'

const props = defineProps({ user: Object, requestedReport: String })
const emit = defineEmits(['handled'])

const sanctions = ref([])
const appeals = ref([])
const reports = ref([])
const loading = ref(false)
const error = ref('')
const showAppeal = ref(false)
const appealTarget = ref(null)
const appealForm = reactive({ reason: '' })
const submitting = ref(false)
const showSupplement = ref(false)
const supplementTarget = ref(null)
const supplementFiles = ref([])
const supplementing = ref(false)

const sanctionNames = {
  WARNING: '警告',
  ITEM_DELIST: '下架商品',
  RESTRICT_POSTING: '限制发布与咨询',
  BAN: '封禁账号',
}
const claimNames = {
  ACTIVE: '生效中',
  LIFTED: '已撤销',
  EXPIRED: '已期满',
}
const appealNames = {
  PENDING: '待复核',
  UPHELD: '维持原处置',
  REVERSED: '改判撤销',
}
const reportNames = {
  PENDING: '待受理',
  VERIFYING: '核实中',
  DISMISSED: '已驳回',
  SANCTIONED: '已处置',
  APPEALING: '申诉复核中',
  EFFECTIVE: '处置生效',
}

function reportStatusLabel(row) {
  if (row.canSupplement) return '待补充证据'
  if (row.status === 'PENDING' && row.evidenceDeadline) return '补证已截止'
  return reportNames[row.status] || row.status
}

function supplementDeadline(row) {
  if (row.evidenceDeadline) return row.evidenceDeadline.replace('T', ' ').slice(0, 16)
  return row.canSupplement ? '未设期限' : '—'
}

function day(value) {
  return value ? String(value).slice(0, 10) : '—'
}

function period(row) {
  if (!row.endsAt) return '长期'
  return `至 ${day(row.endsAt)}`
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    const [ownSanctions, ownAppeals, ownReports] = await Promise.all([
      api.mySanctions(),
      api.myAppeals(),
      api.myReports(),
    ])
    sanctions.value = ownSanctions || []
    appeals.value = ownAppeals || []
    reports.value = ownReports || []
    if (props.requestedReport && !showSupplement.value) {
      const row = reports.value.find(report => report.id === props.requestedReport)
      if (row?.canSupplement) openSupplement(row)
      else {
        ElMessage.info('这条举报当前无需补交材料')
        emit('handled')
      }
    }
  } catch (exception) {
    error.value = exception.message
  } finally {
    loading.value = false
  }
}

function openAppeal(row) {
  appealTarget.value = row
  appealForm.reason = ''
  showAppeal.value = true
}

async function submitAppeal() {
  const reason = appealForm.reason.trim()
  if (reason.length < 5) return ElMessage.warning('请填写至少 5 字的申诉理由')
  submitting.value = true
  try {
    await api.appealReport(appealTarget.value.reportId, reason)
    ElMessage.success('申诉已提交，管理员复核后会通过站内信通知结果')
    showAppeal.value = false
    await load()
  } catch (exception) {
    ElMessage.error(exception.message)
  } finally {
    submitting.value = false
  }
}

onMounted(load)

function openSupplement(row) {
  supplementTarget.value = row
  supplementFiles.value = []
  showSupplement.value = true
}

function pickSupplement(event) {
  const chosen = Array.from(event.target.files || []).filter((file) => file.type.startsWith('image/'))
  if (!chosen.length) return
  supplementFiles.value = [...supplementFiles.value, ...chosen].slice(0, 3)
  event.target.value = ''
}

function removeSupplement(index) {
  supplementFiles.value = supplementFiles.value.filter((_, position) => position !== index)
}

async function submitSupplement() {
  if (!supplementFiles.value.length) return ElMessage.warning('请至少选择 1 张补充证据')
  supplementing.value = true
  try {
    const evidence = []
    for (const file of supplementFiles.value) {
      const uploaded = await api.uploadReportEvidence(file)
      evidence.push(uploaded.id)
    }
    await api.supplementReport(supplementTarget.value.id, evidence)
    ElMessage.success('补充证据已提交，举报将重新进入待受理')
    showSupplement.value = false
    if (!props.requestedReport) await load()
  } catch (exception) {
    ElMessage.error(exception.message)
  } finally {
    supplementing.value = false
  }
}
</script>

<template>
  <div class="my-governance">
    <div class="split-title">
      <div>
        <span class="eyebrow">COMPLIANCE</span>
        <h2>我的处置与申诉</h2>
      </div>
      <el-button :loading="loading" @click="load">刷新</el-button>
    </div>
    <el-alert v-if="error" :title="error" type="error" :closable="false" />
    <template v-else>
      <h3 class="governance-subtitle">处置记录</h3>
      <el-table :data="sanctions" empty-text="暂无处置记录" style="width: 100%">
        <el-table-column label="处置" min-width="150">
          <template #default="{ row }">
            <b>{{ sanctionNames[row.type] || row.type }}</b>
            <small class="muted"> · 处置编号 {{ row.id }}</small>
          </template>
        </el-table-column>
        <el-table-column prop="itemTitle" label="涉及商品" min-width="140" />
        <el-table-column prop="basisItems" label="依据" width="120" />
        <el-table-column label="状态" width="100">
          <template #default="{ row }">
            <el-tag :type="row.status === 'ACTIVE' ? 'warning' : 'info'" effect="plain">
              {{ claimNames[row.status] || row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column label="期限" width="120">
          <template #default="{ row }">{{ period(row) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="120">
          <template #default="{ row }">
            <el-button
              v-if="row.status === 'ACTIVE'"
              link
              type="primary"
              @click="openAppeal({ reportId: row.reportId, id: row.id })"
            >
              提交申诉
            </el-button>
          </template>
        </el-table-column>
      </el-table>

      <h3 class="governance-subtitle">申诉记录</h3>
      <el-table :data="appeals" empty-text="暂无申诉记录" style="width: 100%">
        <el-table-column prop="reason" label="申诉理由" min-width="220" />
        <el-table-column label="状态" width="120">
          <template #default="{ row }">
            <el-tag :type="row.status === 'PENDING' ? 'warning' : 'success'" effect="plain">
              {{ appealNames[row.status] || row.status }}
            </el-tag>
          </template>
        </el-table-column>
        <el-table-column prop="decisionReason" label="复核意见" min-width="180" />
        <el-table-column label="提交时间" width="120">
          <template #default="{ row }">{{ day(row.createdAt) }}</template>
        </el-table-column>
      </el-table>

      <h3 class="governance-subtitle">我提交的举报</h3>
      <el-table :data="reports" empty-text="暂无举报记录" style="width: 100%">
        <el-table-column prop="reportTypeLabel" label="类型" width="110" />
        <el-table-column prop="description" label="描述" min-width="240" />
        <el-table-column label="状态" width="110">
          <template #default="{ row }">
            <el-tag effect="plain">{{ reportStatusLabel(row) }}</el-tag>
          </template>
        </el-table-column>
        <el-table-column label="提交日期" width="120">
          <template #default="{ row }">{{ day(row.createdAt) }}</template>
        </el-table-column>
        <el-table-column label="补充截止" min-width="155">
          <template #default="{ row }">{{ supplementDeadline(row) }}</template>
        </el-table-column>
        <el-table-column label="操作" width="120">
          <template #default="{ row }">
            <el-button
              v-if="row.canSupplement"
              link
              type="primary"
              @click="openSupplement(row)"
            >
              补充证据
            </el-button>
          </template>
        </el-table-column>
      </el-table>
    </template>

    <el-dialog v-model="showAppeal" title="提交申诉" width="min(480px, 94vw)">
      <p class="muted">每笔处置仅可申诉一次，请在处置生效后 7 日内提交，并说明事实依据。</p>
      <el-input
        v-model="appealForm.reason"
        type="textarea"
        :rows="4"
        maxlength="1000"
        show-word-limit
        placeholder="请填写申诉理由（至少 5 字）"
      />
      <template #footer>
        <el-button @click="showAppeal = false">取消</el-button>
        <el-button type="primary" :loading="submitting" @click="submitAppeal">提交申诉</el-button>
      </template>
    </el-dialog>

    <el-dialog v-model="showSupplement" @closed="props.requestedReport && emit('handled')" title="补充证据" width="min(480px, 94vw)">
      <p>{{ supplementTarget?.description }}</p>
      <p v-if="supplementTarget?.evidenceRequestReason"><strong>审核员要求补充的材料</strong><br />{{ supplementTarget.evidenceRequestReason }}</p>
      <p class="muted">
        请在补充截止日期前重新上传证据截图（1–3 张），提交后举报会重新进入待受理并等待工作人员核实。
      </p>
      <input type="file" accept="image/*" multiple @change="pickSupplement" />
      <ul v-if="supplementFiles.length" class="plain-list">
        <li v-for="(file, index) in supplementFiles" :key="file.name + index">
          {{ file.name }}
          <el-button link type="danger" @click="removeSupplement(index)">移除</el-button>
        </li>
      </ul>
      <template #footer>
        <el-button @click="showSupplement = false">取消</el-button>
        <el-button type="primary" :loading="supplementing" @click="submitSupplement">提交证据</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<style scoped>
.my-governance {
  margin-top: 28px;
}

.governance-subtitle {
  margin: 22px 0 10px;
  font-size: 15px;
}

.plain-list {
  margin: 8px 0 0;
  padding-left: 18px;
  line-height: 1.9;
}
</style>
