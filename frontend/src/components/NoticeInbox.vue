<script setup>
/*
 * 交易与审核记录（读 /api/me/notifications）。
 *
 * 与「通知中心」的区别：这里展示审核、订单、账号状态这类业务记录本身，
 * 数据来自 s1_notification，字段更偏「发生了什么」；通知中心展示的是投递出去的站内信。
 *
 * 本次只改展示：类型图标、状态色、相对时间、未读高亮、空态与加载态。
 * 接口、分页方式（before 游标 + 每页 50 条）和已读逻辑保持不变。
 */
import { onMounted, ref } from 'vue'
import { api } from '../api/client'
import { Bell, Goods, Tickets, User, Warning } from '@element-plus/icons-vue'

const emit = defineEmits(['open-order', 'supplement'])

// 类型 → 图标与中文名；类型只是展示维度，后端返回什么就显示什么。
const typeMeta = {
  ORDER: { icon: Tickets, label: '订单' },
  ITEM: { icon: Goods, label: '商品' },
  REPORT: { icon: Warning, label: '举报' },
  ACCOUNT: { icon: User, label: '账号' },
}
const fallbackType = { icon: Bell, label: '业务记录' }

const names = {
  LISTED: '已通过审核',
  REJECTED: '已驳回',
  VERIFIED: '认证通过',
  UNVERIFIED: '未认证',
  ACTIVE: '已认证',
  EVIDENCE_EXPIRED: '补证到期，待人工核实',
  EVIDENCE_REQUIRED: '要求补充证据',
  PENDING: '待处理',
  VERIFYING: '审核中',
  PENDING_SELLER_CONFIRM: '待卖家确认',
  RETURNING: '退货中',
  DISPUTED: '纠纷中',
  PENDING_HANDOVER: '待交付',
  COMPLETED: '交易完成',
  CANCELLED: '订单已取消',
}
// 状态色只影响视觉：通过类偏绿、驳回类偏红、进行中偏橙。
const successStates = ['LISTED', 'VERIFIED', 'ACTIVE', 'COMPLETED']
const dangerStates = ['REJECTED', 'UNVERIFIED', 'CANCELLED', 'EVIDENCE_EXPIRED']
const warningStates = [
  'PENDING', 'VERIFYING', 'PENDING_SELLER_CONFIRM', 'PENDING_HANDOVER',
  'RETURNING', 'DISPUTED', 'EVIDENCE_REQUIRED',
]

const notices = ref([])
const error = ref('')
const busy = ref(false)
const more = ref(false)

function pad(value) {
  return String(value).padStart(2, '0')
}

function typeOf(item) {
  return typeMeta[item?.type] || fallbackType
}

function stateTone(state) {
  if (successStates.includes(state)) return 'ok'
  if (dangerStates.includes(state)) return 'danger'
  if (warningStates.includes(state)) return 'warn'
  return 'plain'
}

function formatTime(value) {
  if (!value) return ''
  const text = String(value)
  return /^\d{4}-\d{2}-\d{2}/.test(text) ? text.replace('T', ' ').slice(0, 16) : text
}

/** 相对时间让「什么时候发生的」一眼可读，悬停仍显示完整时间。 */
function relativeTime(value) {
  if (!value) return ''
  const date = new Date(value)
  if (Number.isNaN(date.getTime())) return formatTime(value)
  const diff = Date.now() - date.getTime()
  const minute = 60000
  const hour = minute * 60
  const day = hour * 24
  if (diff < 0) return formatTime(value)
  if (diff < minute) return '刚刚'
  if (diff < hour) return `${Math.floor(diff / minute)} 分钟前`
  if (diff < day) return `${Math.floor(diff / hour)} 小时前`
  if (diff < day * 2) return `昨天 ${pad(date.getHours())}:${pad(date.getMinutes())}`
  if (diff < day * 7) return `${Math.floor(diff / day)} 天前`
  return formatTime(value)
}

async function load(append = false) {
  busy.value = true
  error.value = ''
  try {
    const list = await api.request(
      '/me/notifications' + (append ? '?before=' + notices.value.at(-1).id : ''),
    )
    notices.value = append ? [...notices.value, ...list] : list
    // 后端每页固定 50 条：拿满一页就认为可能还有更早的记录。
    more.value = list.length === 50
  } catch (e) {
    error.value = e.message
  } finally {
    busy.value = false
  }
}

async function mark(n) {
  try {
    await api.request('/me/notifications/' + n.id + '/read', { method: 'PUT' })
    n.read = true
  } catch (e) {
    error.value = e.message
  }
}

async function openNotice(n, action) {
  if (!n.read) await mark(n)
  emit(action, n.targetId)
}

onMounted(() => load())
</script>

<template>
  <section class="records-card">
    <div class="records-head">
      <div>
        <h2>交易与审核记录</h2>
        <p>商品审核、订单流转与账号状态变化的完整留痕，按时间倒序排列。</p>
      </div>
      <el-button :disabled="busy" @click="load()">刷新</el-button>
    </div>

    <el-alert v-if="error" :title="error" type="error" :closable="false" show-icon />

    <!-- 加载态 -->
    <div v-if="busy && !notices.length" class="records-list" aria-busy="true">
      <div v-for="n in 3" :key="n" class="record-row skeleton">
        <span class="sk-avatar"></span>
        <span class="sk-body"><b></b><i></i></span>
      </div>
    </div>

    <!-- 空态 -->
    <div v-else-if="!notices.length && !error" class="records-empty">
      <el-icon><Bell /></el-icon>
      <h3>还没有交易或审核记录</h3>
      <p>发布商品等待审核、下单或收到处置结果后，这里会出现对应记录。</p>
    </div>

    <!-- 记录列表 -->
    <ul v-else class="records-list">
      <li v-for="n in notices" :key="n.id" class="record-row" :class="[String(n.type || '').toLowerCase(), { unread: !n.read }]">
        <span class="record-avatar">
          <el-icon><component :is="typeOf(n).icon" /></el-icon>
        </span>

        <div class="record-main">
          <div class="record-title">
            <b v-if="n.type === 'ORDER'">订单 · {{ n.title || n.targetId }}</b>
            <b v-else>{{ n.title || typeOf(n).label }}</b>
            <span class="state-chip" :class="stateTone(n.state)">{{ names[n.state] || n.state }}</span>
            <span v-if="!n.read" class="new-dot" aria-label="未读"></span>
          </div>

          <p v-if="n.reason" class="record-reason">{{ n.reason }}</p>

          <small :title="formatTime(n.createdAt)">
            {{ relativeTime(n.createdAt) }}
            <span class="meta-sep">·</span>
            {{ typeOf(n).label }}
          </small>
        </div>

        <div class="record-actions">
          <el-button v-if="n.type === 'ORDER'" link type="primary" @click="openNotice(n, 'open-order')">查看订单</el-button>
          <el-button v-if="n.canSupplement" link type="primary" @click="openNotice(n, 'supplement')">去补充证据</el-button>
          <el-button v-if="!n.read" link @click="mark(n)">标为已读</el-button>
          <span v-else class="read-flag">已读</span>
        </div>
      </li>
    </ul>

    <div v-if="more" class="records-more">
      <el-button :loading="busy" @click="load(true)">查看更早的通知</el-button>
    </div>
  </section>
</template>

<style scoped>
.records-card {
  background: #fff;
  border-radius: 16px;
  padding: 22px 26px 26px;
  box-shadow: 0 12px 32px rgba(21, 61, 50, 0.08);
}

.records-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  padding-bottom: 14px;
  margin-bottom: 14px;
  border-bottom: 1px solid #eef1ef;
}

.records-head h2 {
  margin: 0 0 4px;
  font-size: 16px;
  color: #22332d;
}

.records-head p {
  margin: 0;
  font-size: 12px;
  color: #8a9a94;
}

.records-list {
  list-style: none;
  margin: 0;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.record-row {
  position: relative;
  display: flex;
  align-items: flex-start;
  gap: 14px;
  padding: 14px 16px;
  border: 1px solid #f0f2f0;
  border-radius: 12px;
  transition: border-color 0.2s, background 0.2s, box-shadow 0.2s;
}

.record-row:hover {
  border-color: #dbe6e0;
  box-shadow: 0 8px 20px rgba(21, 61, 50, 0.06);
}

.record-row.unread {
  background: #fbfdfc;
  border-color: #e2ebe6;
}

.record-row.unread::before {
  content: '';
  position: absolute;
  left: 0;
  top: 12px;
  bottom: 12px;
  width: 3px;
  border-radius: 0 3px 3px 0;
  background: #de6d3d;
}

.record-avatar {
  flex: 0 0 auto;
  width: 34px;
  height: 34px;
  border-radius: 10px;
  display: grid;
  place-items: center;
  font-size: 16px;
  background: #eef4f0;
  color: #2d6653;
}

.record-row.order .record-avatar { background: #eaf1fb; color: #3a6ea8; }
.record-row.item .record-avatar { background: #eef6ec; color: #3f7a4a; }
.record-row.report .record-avatar { background: #fbeeea; color: #c2553a; }
.record-row.account .record-avatar { background: #f3effa; color: #6a55a8; }

.record-main {
  flex: 1 1 auto;
  min-width: 0;
}

.record-title {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 4px;
}

.record-title b {
  font-size: 14px;
  color: #22332d;
  font-weight: 600;
  overflow-wrap: anywhere;
}

.state-chip {
  font-size: 11px;
  line-height: 1;
  padding: 4px 8px;
  border-radius: 8px;
  background: #f1f4f2;
  color: #6d7f78;
  white-space: nowrap;
}

.state-chip.ok { background: #e9f5ee; color: #2c7a52; }
.state-chip.warn { background: #fdf1e4; color: #b5712d; }
.state-chip.danger { background: #fbeae6; color: #b8503a; }

.new-dot {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: #de6d3d;
  box-shadow: 0 0 0 3px rgba(222, 109, 61, 0.14);
}

.record-reason {
  margin: 4px 0 6px;
  padding: 8px 10px;
  border-radius: 8px;
  background: #f7f9f8;
  border-left: 2px solid #d9e3de;
  font-size: 12px;
  line-height: 1.6;
  color: #4b5f57;
  overflow-wrap: anywhere;
}

.record-main small {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 12px;
  color: #93a29c;
}

.meta-sep {
  color: #cfd8d3;
}

.record-actions {
  flex: 0 0 auto;
  display: flex;
  align-items: center;
  gap: 4px;
  align-self: center;
}

.read-flag {
  font-size: 12px;
  color: #a8b4af;
}

/* 骨架 */
.record-row.skeleton {
  align-items: center;
  cursor: default;
}

.sk-avatar {
  width: 34px;
  height: 34px;
  border-radius: 10px;
  background: #eff3f1;
  flex: 0 0 auto;
}

.sk-body {
  display: flex;
  flex-direction: column;
  gap: 8px;
  flex: 1 1 auto;
}

.sk-body b,
.sk-body i {
  display: block;
  height: 10px;
  border-radius: 6px;
  background: #eff3f1;
  animation: skeleton-pulse 1.4s ease-in-out infinite;
}

.sk-body b { width: 30%; height: 12px; }
.sk-body i { width: 72%; }

@keyframes skeleton-pulse {
  0%, 100% { opacity: 1; }
  50% { opacity: 0.5; }
}

/* 空态 */
.records-empty {
  text-align: center;
  padding: 46px 20px;
  border: 1px dashed #e2e9e5;
  border-radius: 14px;
  background: #fcfdfc;
  color: #7d8f88;
}

.records-empty .el-icon {
  font-size: 26px;
  color: #b7c7c0;
  margin-bottom: 8px;
}

.records-empty h3 {
  margin: 0 0 6px;
  font-size: 15px;
  color: #33453e;
}

.records-empty p {
  margin: 0;
  font-size: 13px;
}

.records-more {
  display: flex;
  justify-content: center;
  margin-top: 16px;
}

@media (max-width: 720px) {
  .record-row {
    flex-wrap: wrap;
  }

  .record-actions {
    width: 100%;
    justify-content: flex-end;
    align-self: stretch;
  }
}
</style>
