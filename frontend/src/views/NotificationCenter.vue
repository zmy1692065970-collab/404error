<script setup>
/*
 * S5 通知中心（独立视图组件）。
 *
 * 数据全部来自真实接口（GET /api/notifications 等），**没有演示数据回退**：
 * 按 Q-15，接口失败时展示“加载失败 + 重试”，绝不本地伪造一条成功通知。
 * 管理端区域只在管理员访问通过（后端返回成功）时展示，前端隐藏只是体验措施，
 * 真正的权限边界在服务端（@PreAuthorize hasRole('ADMIN')）。
 *
 * 本文件只做「读得更清楚」的展示层改造：类型图标、未读高亮、相对时间、
 * 空态与加载骨架。接口、字段与权限判定一律保持原样。
 */
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { Bell, ChatDotRound, Clock, Goods, Select, Tickets, User, Warning } from '@element-plus/icons-vue'
import { notificationApi } from '../api/notifications'
import { api } from '../api/client'

const emit = defineEmits(['open-order', 'open-item', 'changed'])
const props = defineProps({ admin: Boolean })

// 类型只做视觉映射：图标 + 中文名 + 主题色，不参与任何业务判断。
const typeMeta = {
    ORDER: { icon: Tickets, label: '订单', tone: 'order' },
    ITEM: { icon: Goods, label: '商品', tone: 'item' },
    REPORT: { icon: Warning, label: '举报', tone: 'report' },
    ACCOUNT: { icon: User, label: '账号', tone: 'account' },
}
const fallbackMeta = { icon: Bell, label: '业务记录', tone: 'default' }

const loading = ref(false)
const error = ref('')
const items = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(10)
const reportId = ref('')
const reportDetail = ref(null)
const reportError = ref('')
let reportRequest = 0

async function loadReport(id) {
    const request = ++reportRequest
    reportId.value = id
    reportDetail.value = null
    reportError.value = ''
    try {
        const detail = await api.request('/reports/' + encodeURIComponent(id))
        if (request === reportRequest) reportDetail.value = detail
    } catch (e) {
        if (request === reportRequest) reportError.value = e.message
    }
}
const unreadOnly = ref(false)
const unread = ref(0)

const tab = ref('mine')
const isAdmin = ref(false)
const queue = ref([])
const queueStatus = ref('RETRYING')
const stats = ref(null)
const tasks = ref([])
const busy = ref(false)

// 状态文案与颜色（接口返回的是稳定编码，中文由前端映射，符合 §9.1 约定）
const statusText = { PENDING: '待投递', RETRYING: '待补发', DEAD: '待人工处理', DELIVERED: '已投递' }
const statusType = { PENDING: 'info', RETRYING: 'warning', DEAD: 'danger', DELIVERED: 'success' }
const taskStatusText = { RUNNING: '执行中', SUCCEEDED: '成功', FAILED: '失败', SKIPPED: '跳过' }

const totalPages = computed(() => Math.max(1, Math.ceil(total.value / pageSize.value)))
const hasItems = computed(() => items.value.length > 0)
// 概览里的「最近收到」只取当前页第一条，避免为了一个时间点再发一次请求。
const latest = computed(() => items.value[0]?.createdAt || '')

function pad(value)
{
    return String(value).padStart(2, '0')
}

function formatTime(value)
{
    if (!value)
        return ''
    const date = new Date(value)
    if (Number.isNaN(date.getTime()))
        return value
    return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

/** 相对时间：刚收到时看「几分钟前」比看完整日期更直观，hover 仍可看到绝对时间。 */
function relativeTime(value)
{
    if (!value)
        return ''
    const date = new Date(value)
    if (Number.isNaN(date.getTime()))
        return value
    const diff = Date.now() - date.getTime()
    const minute = 60000
    const hour = minute * 60
    const day = hour * 24
    if (diff < 0)
        return formatTime(value)
    if (diff < minute)
        return '刚刚'
    if (diff < hour)
        return `${Math.floor(diff / minute)} 分钟前`
    if (diff < day)
        return `${Math.floor(diff / hour)} 小时前`
    if (diff < day * 2)
        return `昨天 ${pad(date.getHours())}:${pad(date.getMinutes())}`
    if (diff < day * 7)
        return `${Math.floor(diff / day)} 天前`
    return formatTime(value)
}

function metaOf(item)
{
    return typeMeta[item?.refType] || fallbackMeta
}

function typeLabel(item)
{
    return metaOf(item).label
}

/** 读取本人通知；失败只报错，不伪造数据 */
let listRequest = 0
async function loadMine()
{
    const request = ++listRequest
    loading.value = true
    error.value = ''
    try
    {
        const data = await notificationApi.list({ page: page.value, pageSize: pageSize.value, unreadOnly: unreadOnly.value })
        if (request !== listRequest) return
        total.value = data?.total || 0
        unread.value = data?.unread || 0
        if (page.value > totalPages.value)
        {
            page.value = totalPages.value
            if (total.value > 0) return loadMine()
        }
        items.value = data?.items || []
    }
    catch (e)
    {
        if (request !== listRequest) return
        items.value = []
        total.value = 0
        error.value = e?.message === 'HTTP 403' ? '请先登录后再查看通知' : `通知加载失败：${e?.message || '服务不可用'}`
    }
    finally
    {
        if (request === listRequest) loading.value = false
    }
}

/** 管理端数据：403 表示当前账号不是管理员，直接隐藏管理区域 */
async function loadAdmin()
{
    try
    {
        stats.value = await notificationApi.stats()
        queue.value = (await notificationApi.outbox(queueStatus.value)) || []
        tasks.value = (await notificationApi.tasks()) || []
        isAdmin.value = true
    }
    catch
    {
        isAdmin.value = false
        if (tab.value === 'queue')
            tab.value = 'mine'
    }
}

async function changeFilter(onlyUnread)
{
    if (unreadOnly.value === onlyUnread && page.value === 1)
        return
    unreadOnly.value = onlyUnread
    page.value = 1
    await loadMine()
}

async function goPage(target)
{
    if (target < 1 || target > totalPages.value)
        return
    page.value = target
    await loadMine()
}

async function readOne(item)
{
    if (item.read)
        return
    try
    {
        await notificationApi.markRead(item.id)
        if (unreadOnly.value)
        {
            // 已读会改变分页边界，由服务端返回当前页的新内容和总数。
            loadMine()
        }
        else if (!item.read)
        {
            item.read = true
            unread.value = Math.max(0, unread.value - 1)
        }
        // 通知顶栏角标同步一次，红点不必等下一次轮询才消失。
        emit('changed')
    }
    catch (e)
    {
        ElMessage.error(`标记已读失败：${e?.message || '请求失败'}`)
    }
}

async function openOrder(item)
{
    await readOne(item)
    emit(item.refType === 'ITEM' ? 'open-item' : 'open-order', item.refId)
}

async function readAll()
{
    try
    {
        const result = await notificationApi.markAllRead()
        ElMessage.success(`已标记 ${result?.updated ?? 0} 条为已读`)
        await loadMine()
        emit('changed')
    }
    catch (e)
    {
        ElMessage.error(`操作失败：${e?.message || '请求失败'}`)
    }
}

async function runRelay()
{
    busy.value = true
    try
    {
        const outcome = await notificationApi.relay()
        const report = outcome?.result
        ElMessage.success(report
            ? `补发完成：成功 ${report.delivered}，待补发 ${report.retrying}，待人工处理 ${report.dead}`
            : `补发任务结果：${outcome?.status || '未知'}`)
        await Promise.all([loadAdmin(), loadMine()])
    }
    catch (e)
    {
        ElMessage.error(`补发失败：${e?.message || '请求失败'}`)
    }
    finally
    {
        busy.value = false
    }
}

async function runScan()
{
    busy.value = true
    try
    {
        const outcome = await notificationApi.scan()
        ElMessage.success(outcome?.result ? `扫描完成：${outcome.result}` : '扫描任务已跳过（防重入/已执行）')
        await Promise.all([loadAdmin(), loadMine()])
    }
    catch (e)
    {
        ElMessage.error(`扫描失败：${e?.message || '请求失败'}`)
    }
    finally
    {
        busy.value = false
    }
}

async function retryEvent(row)
{
    busy.value = true
    try
    {
        const result = await notificationApi.retry(row.id)
        ElMessage.success(`补发完成，当前状态：${statusText[result?.status] || result?.status}`)
        await Promise.all([loadAdmin(), loadMine()])
    }
    catch (e)
    {
        ElMessage.error(`补发失败：${e?.message || '请求失败'}`)
    }
    finally
    {
        busy.value = false
    }
}

async function selfTest(failTimes)
{
    busy.value = true
    try
    {
        const result = await notificationApi.selfTest(failTimes)
        ElMessage.success(`自检完成：事件状态 ${statusText[result?.event?.status] || '已创建'}`)
        await Promise.all([loadAdmin(), loadMine()])
    }
    catch (e)
    {
        ElMessage.error(`自检失败：${e?.message || '请求失败'}`)
    }
    finally
    {
        busy.value = false
    }
}

async function switchQueueStatus(status)
{
    queueStatus.value = status
    await loadAdmin()
}

onMounted(async () =>
{
    await loadMine()
    if (props.admin) await loadAdmin()
})
</script>

<template>
    <section class="notify-page">
        <!-- 概览条：不做大标题，避免和页面已有的「消息中心」标题重复 -->
        <div class="notify-overview">
            <div class="overview-cell" :class="{ highlight: unread > 0 }">
                <span class="overview-num">{{ unread }}</span>
                <span class="overview-label">未读通知</span>
            </div>
            <div class="overview-cell">
                <span class="overview-num">{{ total }}</span>
                <span class="overview-label">{{ unreadOnly ? '未读总数' : '通知总数' }}</span>
            </div>
            <div class="overview-cell wide">
                <span class="overview-num small">{{ latest ? relativeTime(latest) : '—' }}</span>
                <span class="overview-label">最近一条</span>
            </div>
            <p class="overview-hint">
                <el-icon><ChatDotRound /></el-icon>
                站内信是当前唯一开通的通知通道（外部推送未开通）
            </p>
        </div>

        <div class="notify-tabs">
            <button :class="{ active: tab === 'mine' }" @click="tab = 'mine'">
                我的通知
                <i>{{ unread }}</i>
            </button>
            <button v-if="isAdmin" :class="{ active: tab === 'queue' }" @click="tab = 'queue'; loadAdmin()">
                通知补发队列
                <i>{{ stats ? stats.retrying + stats.dead : 0 }}</i>
            </button>
        </div>

        <template v-if="tab === 'mine'">
            <div class="notify-toolbar">
                <div class="filter-group" role="group" aria-label="通知筛选">
                    <button :class="{ selected: !unreadOnly }" @click="changeFilter(false)">全部</button>
                    <button :class="{ selected: unreadOnly }" @click="changeFilter(true)">只看未读</button>
                </div>
                <div class="toolbar-right">
                    <el-button size="small" :disabled="loading" @click="loadMine">
                        <el-icon><Clock /></el-icon>
                        刷新
                    </el-button>
                    <el-button size="small" type="primary" plain :disabled="!unread" @click="readAll">
                        全部已读
                    </el-button>
                </div>
            </div>

            <!-- 加载骨架：比一行“正在加载”更接近最终排版，减少跳动 -->
            <div v-if="loading" class="notify-list" aria-busy="true" aria-label="正在加载通知">
                <div v-for="n in 3" :key="n" class="notify-card skeleton">
                    <span class="sk-avatar"></span>
                    <span class="sk-body">
                        <b></b>
                        <i></i>
                        <i class="short"></i>
                    </span>
                </div>
            </div>

            <div v-else-if="error" class="state-box error">
                <el-icon class="state-icon"><Warning /></el-icon>
                <p>{{ error }}</p>
                <el-button size="small" @click="loadMine">重试</el-button>
            </div>

            <div v-else-if="!hasItems" class="state-box empty">
                <el-icon class="state-icon"><Bell /></el-icon>
                <h3>{{ unreadOnly ? '没有未读通知' : '还没有收到通知' }}</h3>
                <p>{{ unreadOnly ? '所有通知都已读过，可以切回「全部」查看历史。' : '商品审核、订单进度、举报处置的结果都会在这里留一条记录。' }}</p>
                <el-button v-if="unreadOnly" size="small" @click="changeFilter(false)">查看全部通知</el-button>
            </div>

            <ul v-else class="notify-list">
                <li v-for="item in items" :key="item.id" class="notify-card"
                    :class="[metaOf(item).tone, { unread: !item.read }]" @click="readOne(item)">
                    <span class="notify-avatar">
                        <el-icon><component :is="metaOf(item).icon" /></el-icon>
                    </span>

                    <div class="notify-main">
                        <div class="notify-head">
                            <b>{{ item.title }}</b>
                            <span v-if="!item.read" class="new-pill">未读</span>
                            <el-tag v-if="item.transitionCode" size="small" effect="plain">{{ item.transitionCode }}</el-tag>
                        </div>
                        <p class="notify-content">{{ item.content }}</p>
                        <div class="notify-meta">
                            <span class="meta-type">{{ typeLabel(item) }}</span>
                            <span v-if="item.refId" class="meta-sep">·</span>
                            <span v-if="item.refId" class="meta-id">编号 {{ item.refId }}</span>
                            <span class="meta-sep">·</span>
                            <time :title="formatTime(item.createdAt)">{{ relativeTime(item.createdAt) }}</time>
                        </div>
                    </div>

                    <div class="notify-actions">
                        <el-button v-if="item.canViewReport" size="small" type="primary" plain @click.stop="loadReport(item.refId); readOne(item)">查看举报详情</el-button>
                        <el-button v-if="item.refType === 'ORDER' && item.refId" size="small" type="primary" plain
                                   @click.stop="openOrder(item)">查看订单</el-button>
                        <el-button v-if="item.refType === 'ITEM' && ['FAVORITE_PRICE_DROP', 'RESTOCK_MATCH', 'PRICE_OFFER', 'WANTED_REPLY'].includes(item.templateCode) && item.refId" size="small" type="primary" plain @click.stop="openOrder(item)">查看商品</el-button>
                        <el-button v-if="!item.read" size="small" text @click.stop="readOne(item)">标为已读</el-button>
                        <span v-else class="read-flag">
                            <el-icon><Select /></el-icon>
                            已读
                        </span>
                    </div>
                </li>
            </ul>

            <div v-if="!loading && !error && total > pageSize" class="pager">
                <el-button size="small" :disabled="page <= 1" @click="goPage(page - 1)">上一页</el-button>
                <span>第 {{ page }} / {{ totalPages }} 页 · 共 {{ total }} 条</span>
                <el-button size="small" :disabled="page >= totalPages" @click="goPage(page + 1)">下一页</el-button>
            </div>
        </template>

        <template v-else>
            <div class="stat-grid" v-if="stats">
                <div class="stat-card"><span>待投递</span><strong>{{ stats.pending }}</strong></div>
                <div class="stat-card"><span>待补发</span><strong>{{ stats.retrying }}</strong></div>
                <div class="stat-card warning"><span>待人工处理</span><strong>{{ stats.dead }}</strong></div>
                <div class="stat-card"><span>历史已投递</span><strong>{{ stats.delivered }}</strong></div>
            </div>
            <div class="notify-toolbar">
                <div class="filter-group">
                    <button v-for="status in ['RETRYING', 'DEAD', 'PENDING', 'DELIVERED']" :key="status" :class="{ selected: queueStatus === status }" @click="switchQueueStatus(status)">{{ statusText[status] }}</button>
                </div>
                <div class="toolbar-right">
                    <el-button size="small" :disabled="busy" @click="runRelay">立即补发</el-button>
                    <el-button size="small" :disabled="busy" @click="runScan">扫描补偿</el-button>
                    <el-button size="small" type="warning" plain :disabled="busy" @click="selfTest(1)">故障注入自检</el-button>
                </div>
            </div>

            <el-table :data="queue" size="small" style="width: 100%" empty-text="队列为空">
                <el-table-column prop="eventType" label="事件类型" width="200" />
                <el-table-column prop="transitionCode" label="状态转换" width="140" />
                <el-table-column label="标题" min-width="200">
                    <template #default="{ row }">{{ row.title }}</template>
                </el-table-column>
                <el-table-column label="状态" width="110">
                    <template #default="{ row }">
                        <el-tag :type="statusType[row.status] || 'info'" effect="plain" size="small">{{ statusText[row.status] || row.status }}</el-tag>
                    </template>
                </el-table-column>
                <el-table-column prop="attempts" label="失败次数" width="90" />
                <el-table-column label="下次尝试" width="170">
                    <template #default="{ row }">{{ formatTime(row.nextAttemptAt) }}</template>
                </el-table-column>
                <el-table-column label="最近错误" min-width="200">
                    <template #default="{ row }"><span class="error-text">{{ row.lastError || '—' }}</span></template>
                </el-table-column>
                <el-table-column label="操作" width="110">
                    <template #default="{ row }">
                        <el-button link type="primary" :disabled="busy" @click="retryEvent(row)">手动补发</el-button>
                    </template>
                </el-table-column>
            </el-table>

            <div class="task-block">
                <h3>定时任务执行留痕</h3>
                <p class="task-hint">防重入、幂等与补偿重跑的证据：同一（任务名 + 工作单元）只会成功执行一次。</p>
                <el-table :data="tasks" size="small" style="width: 100%" empty-text="暂无执行记录">
                    <el-table-column prop="taskName" label="任务" min-width="220" />
                    <el-table-column prop="runKey" label="工作单元" width="160" />
                    <el-table-column label="状态" width="100">
                        <template #default="{ row }">
                            <el-tag :type="row.status === 'FAILED' ? 'danger' : row.status === 'SKIPPED' ? 'info' : 'success'" effect="plain" size="small">{{ taskStatusText[row.status] || row.status }}</el-tag>
                        </template>
                    </el-table-column>
                    <el-table-column prop="attempts" label="尝试次数" width="90" />
                    <el-table-column label="开始时间" width="170">
                        <template #default="{ row }">{{ formatTime(row.startedAt) }}</template>
                    </el-table-column>
                    <el-table-column prop="message" label="结果" min-width="200" />
                </el-table>
            </div>
        </template>
        <el-dialog :model-value="Boolean(reportId)" title="举报详情" width="min(480px, 94vw)" @close="reportId = ''; reportRequest++">
            <div v-if="reportError" role="alert">{{ reportError }} <el-button link @click="loadReport(reportId)">重试</el-button></div>
            <div v-else-if="reportDetail" class="report-result">
                <el-tag>{{ reportDetail.statusLabel }}</el-tag>
                <h3>{{ reportDetail.status === 'DISMISSED' ? '未认定违规的原因' : '处理说明' }}</h3>
                <p>{{ reportDetail.resolutionReason || reportDetail.evidenceRequestReason || (reportDetail.resolvedAt ? '此记录未附处理说明。' : '等待平台核实。') }}</p>
                <small v-if="reportDetail.resolvedAt">处理时间 · {{ formatTime(reportDetail.resolvedAt) }}</small>
                <hr /><h4>{{ reportDetail.reportTypeLabel }} · 举报内容</h4><p>{{ reportDetail.description }}</p>
            </div>
            <p v-else role="status">正在读取举报详情…</p>
        </el-dialog>
    </section>
</template>

<style scoped>
.notify-page
{
    background: #fff;
    border-radius: 16px;
    padding: 22px 26px 30px;
    box-shadow: 0 12px 32px rgba(21, 61, 50, .08);
}

/* ---- 概览条 ---- */
.notify-overview
{
    display: flex;
    align-items: center;
    gap: 28px;
    padding: 16px 20px;
    margin-bottom: 18px;
    border-radius: 14px;
    background: linear-gradient(135deg, #f4f9f6 0%, #eef4f0 100%);
    border: 1px solid #e6eee9;
    flex-wrap: wrap;
}

.overview-cell
{
    display: flex;
    flex-direction: column;
    gap: 2px;
    min-width: 76px;
}

.overview-num
{
    font-size: 24px;
    font-weight: 700;
    color: #153d32;
    line-height: 1.1;
    font-variant-numeric: tabular-nums;
}

.overview-num.small
{
    font-size: 16px;
    font-weight: 600;
    color: #33453e;
}

.overview-cell.highlight .overview-num
{
    color: #de6d3d;
}

.overview-label
{
    font-size: 12px;
    color: #8a9a94;
}

.overview-hint
{
    margin: 0 0 0 auto;
    display: flex;
    align-items: center;
    gap: 6px;
    font-size: 12px;
    color: #8a9a94;
}

/* ---- 切换与工具栏 ---- */
.notify-tabs
{
    display: flex;
    align-items: center;
    gap: 10px;
    border-bottom: 1px solid #eef1ef;
    padding-bottom: 12px;
    margin-bottom: 16px;
    flex-wrap: wrap;
}

.notify-tabs button
{
    border: none;
    background: #f3f6f4;
    color: #40534c;
    border-radius: 999px;
    padding: 8px 16px;
    cursor: pointer;
    font-size: 14px;
    transition: background .2s, color .2s;
}

.notify-tabs button:hover
{
    background: #e9efeb;
}

.notify-tabs button.active
{
    background: #153d32;
    color: #fff;
}

.notify-tabs button i
{
    font-style: normal;
    margin-left: 6px;
    font-size: 11px;
    padding: 1px 7px;
    border-radius: 8px;
    background: rgba(255, 255, 255, .18);
    vertical-align: 1px;
}

.notify-tabs button:not(.active) i
{
    background: #e3ece7;
    color: #2d6653;
}

.notify-toolbar
{
    display: flex;
    align-items: center;
    justify-content: space-between;
    gap: 12px;
    margin-bottom: 14px;
    flex-wrap: wrap;
}

.filter-group
{
    display: flex;
    gap: 8px;
}

.filter-group button
{
    border: 1px solid #dfe7e3;
    background: #fff;
    color: #40534c;
    border-radius: 999px;
    padding: 6px 14px;
    font-size: 13px;
    cursor: pointer;
    transition: all .2s;
}

.filter-group button:hover
{
    border-color: #b9cdc2;
}

.filter-group button.selected
{
    border-color: #153d32;
    background: #e8f1ed;
    color: #153d32;
    font-weight: 600;
}

.toolbar-right
{
    display: flex;
    gap: 8px;
}

/* ---- 通知列表 ---- */
.notify-list
{
    list-style: none;
    margin: 0;
    padding: 0;
    display: flex;
    flex-direction: column;
    gap: 10px;
}

.notify-card
{
    position: relative;
    display: flex;
    align-items: flex-start;
    gap: 14px;
    padding: 16px 18px;
    border: 1px solid #eef1ef;
    border-radius: 14px;
    cursor: pointer;
    background: #fff;
    transition: border-color .2s, box-shadow .2s, transform .2s;
}

.notify-card:hover
{
    border-color: #cfe0d8;
    box-shadow: 0 10px 24px rgba(21, 61, 50, .07);
    transform: translateY(-1px);
}

.notify-card.unread
{
    background: #fbfdfc;
    border-color: #dfece5;
}

/* 未读左侧强调条，比整块变色更克制 */
.notify-card.unread::before
{
    content: '';
    position: absolute;
    left: 0;
    top: 14px;
    bottom: 14px;
    width: 3px;
    border-radius: 0 3px 3px 0;
    background: #de6d3d;
}

.notify-avatar
{
    flex: 0 0 auto;
    width: 38px;
    height: 38px;
    border-radius: 12px;
    display: grid;
    place-items: center;
    font-size: 18px;
    background: #eef4f0;
    color: #2d6653;
}

.notify-card.order .notify-avatar { background: #eaf1fb; color: #3a6ea8; }
.notify-card.item .notify-avatar { background: #eef6ec; color: #3f7a4a; }
.notify-card.report .notify-avatar { background: #fbeeea; color: #c2553a; }
.notify-card.account .notify-avatar { background: #f3effa; color: #6a55a8; }

.notify-main
{
    flex: 1 1 auto;
    min-width: 0;
}

.notify-head
{
    display: flex;
    align-items: center;
    gap: 8px;
    margin-bottom: 5px;
    flex-wrap: wrap;
}

.notify-head b
{
    font-size: 14px;
    color: #22332d;
    font-weight: 600;
}

.new-pill
{
    font-size: 11px;
    line-height: 1;
    padding: 4px 7px;
    border-radius: 7px;
    background: #fbe8e2;
    color: #c2553a;
    font-weight: 600;
}

.notify-content
{
    margin: 0 0 8px;
    color: #4b5f57;
    line-height: 1.65;
    font-size: 13px;
    overflow-wrap: anywhere;
}

.notify-meta
{
    display: flex;
    align-items: center;
    gap: 6px;
    flex-wrap: wrap;
    font-size: 12px;
    color: #93a29c;
}

.meta-type
{
    color: #6d7f78;
}

.meta-sep
{
    color: #cfd8d3;
}

.meta-id
{
    font-variant-numeric: tabular-nums;
}

.notify-actions
{
    flex: 0 0 auto;
    display: flex;
    align-items: center;
    gap: 6px;
    align-self: center;
}

.read-flag
{
    display: inline-flex;
    align-items: center;
    gap: 3px;
    font-size: 12px;
    color: #a8b4af;
}

/* ---- 骨架 ---- */
.notify-card.skeleton
{
    cursor: default;
    align-items: center;
}

.notify-card.skeleton:hover
{
    transform: none;
    box-shadow: none;
    border-color: #eef1ef;
}

.sk-avatar
{
    width: 38px;
    height: 38px;
    border-radius: 12px;
    background: #eff3f1;
    flex: 0 0 auto;
}

.sk-body
{
    display: flex;
    flex-direction: column;
    gap: 8px;
    flex: 1 1 auto;
}

.sk-body b,
.sk-body i
{
    display: block;
    height: 10px;
    border-radius: 6px;
    background: #eff3f1;
    animation: skeleton-pulse 1.4s ease-in-out infinite;
}

.sk-body b { width: 34%; height: 12px; }
.sk-body i { width: 92%; }
.sk-body i.short { width: 58%; }

@keyframes skeleton-pulse
{
    0%, 100% { opacity: 1; }
    50% { opacity: .5; }
}

/* ---- 空态 / 错误态 ---- */
.state-box
{
    padding: 46px 20px;
    text-align: center;
    color: #7d8f88;
    border: 1px dashed #e2e9e5;
    border-radius: 14px;
    background: #fcfdfc;
}

.state-icon
{
    font-size: 26px;
    color: #b7c7c0;
    margin-bottom: 8px;
}

.state-box h3
{
    margin: 0 0 6px;
    color: #33453e;
    font-size: 15px;
}

.state-box p
{
    margin: 0 0 12px;
    font-size: 13px;
}

.state-box.error
{
    border-color: #f2d4d4;
    color: #a24a4a;
    background: #fdfafa;
}

.state-box.error .state-icon
{
    color: #d79a9a;
}

/* ---- 分页 ---- */
.pager
{
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 12px;
    margin-top: 18px;
    font-size: 13px;
    color: #6d7f78;
    font-variant-numeric: tabular-nums;
}

/* ---- 管理端 ---- */
.stat-grid
{
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(150px, 1fr));
    gap: 12px;
    margin-bottom: 16px;
}

.stat-card
{
    border: 1px solid #eef1ef;
    border-radius: 12px;
    padding: 14px 16px;
    display: flex;
    flex-direction: column;
    gap: 6px;
}

.stat-card span
{
    font-size: 12px;
    color: #8a9a94;
}

.stat-card strong
{
    font-size: 22px;
    color: #153d32;
}

.stat-card.warning strong
{
    color: #c1743d;
}

.error-text
{
    color: #a24a4a;
    font-size: 12px;
}

.task-block
{
    margin-top: 24px;
    border-top: 1px dashed #e6ece9;
    padding-top: 16px;
}

.task-block h3
{
    margin: 0 0 6px;
    font-size: 15px;
    color: #22332d;
}

.task-hint
{
    margin: 0 0 12px;
    font-size: 12px;
    color: #8a9a94;
}

/* 窄屏：操作按钮移到内容下方，避免挤成一列 */
@media (max-width: 720px)
{
    .notify-card
    {
        flex-wrap: wrap;
    }

    .notify-actions
    {
        width: 100%;
        justify-content: flex-end;
        align-self: stretch;
    }

    .overview-hint
    {
        margin-left: 0;
    }
}
</style>
