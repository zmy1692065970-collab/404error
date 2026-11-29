<script setup>
/*
 * S5 通知中心（独立视图组件）。
 *
 * 数据全部来自真实接口（GET /api/notifications 等），**没有演示数据回退**：
 * 按 Q-15，接口失败时展示“加载失败 + 重试”，绝不本地伪造一条成功通知。
 * 管理端区域只在管理员访问通过（后端返回成功）时展示，前端隐藏只是体验措施，
 * 真正的权限边界在服务端（@PreAuthorize hasRole('ADMIN')）。
 */
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { notificationApi } from '../api/notifications'

const emit = defineEmits(['open-order'])
const refTypes = { ORDER: '订单', ITEM: '商品', REPORT: '举报', ACCOUNT: '账号' }
const props = defineProps({ admin: Boolean })
const loading = ref(false)
const error = ref('')
const items = ref([])
const total = ref(0)
const page = ref(1)
const pageSize = ref(10)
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

function formatTime(value)
{
    if (!value)
        return ''
    const date = new Date(value)
    if (Number.isNaN(date.getTime()))
        return value
    const pad = (n) => String(n).padStart(2, '0')
    return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())} ${pad(date.getHours())}:${pad(date.getMinutes())}`
}

/** 读取本人通知；失败只报错，不伪造数据 */
async function loadMine()
{
    loading.value = true
    error.value = ''
    try
    {
        const data = await notificationApi.list({ page: page.value, pageSize: pageSize.value, unreadOnly: unreadOnly.value })
        items.value = data?.items || []
        total.value = data?.total || 0
        unread.value = data?.unread || 0
    }
    catch (e)
    {
        items.value = []
        total.value = 0
        error.value = e?.message === 'HTTP 403' ? '请先登录后再查看通知' : `通知加载失败：${e?.message || '服务不可用'}`
    }
    finally
    {
        loading.value = false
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
        item.read = true
        unread.value = Math.max(0, unread.value - 1)
    }
    catch (e)
    {
        ElMessage.error(`标记已读失败：${e?.message || '请求失败'}`)
    }
}

async function openOrder(item) {
    await readOne(item)
    emit('open-order', item.refId)
}

async function readAll()
{
    try
    {
        const result = await notificationApi.markAllRead()
        ElMessage.success(`已标记 ${result?.updated ?? 0} 条为已读`)
        await loadMine()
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
        <div class="notify-tabs">
            <button :class="{ active: tab === 'mine' }" @click="tab = 'mine'">我的通知 <i>{{ unread }}</i></button>
            <button v-if="isAdmin" :class="{ active: tab === 'queue' }" @click="tab = 'queue'; loadAdmin()">通知补发队列 <i>{{ stats ? stats.retrying + stats.dead : 0 }}</i></button>
            <span class="notify-hint">站内信是唯一开通的通知通道（外部推送通道未开通）</span>
        </div>

        <template v-if="tab === 'mine'">
            <div class="notify-toolbar">
                <div class="filter-group">
                    <button :class="{ selected: !unreadOnly }" @click="changeFilter(false)">全部</button>
                    <button :class="{ selected: unreadOnly }" @click="changeFilter(true)">未读</button>
                </div>
                <div class="toolbar-right">
                    <el-button size="small" :disabled="loading" @click="loadMine">刷新</el-button>
                    <el-button size="small" type="primary" plain :disabled="!unread" @click="readAll">全部已读</el-button>
                </div>
            </div>

            <div v-if="loading" class="state-box">正在加载通知…</div>
            <div v-else-if="error" class="state-box error">
                <p>{{ error }}</p>
                <el-button size="small" @click="loadMine">重试</el-button>
            </div>
            <div v-else-if="!hasItems" class="state-box">
                <h3>{{ unreadOnly ? '没有未读通知' : '还没有收到通知' }}</h3>
                <p>下单、审核结果、交付与收货进展都会在这里留一条记录。</p>
            </div>
            <ul v-else class="notify-list">
                <li v-for="item in items" :key="item.id" class="notify-item" :class="{ unread: !item.read }" @click="readOne(item)">
                    <span class="dot" :class="{ on: !item.read }"></span>
                    <div class="notify-main">
                        <div class="notify-head">
                            <b>{{ item.title }}</b>
                            <el-tag v-if="item.transitionCode" size="small" effect="plain">{{ item.transitionCode }}</el-tag>
                        </div>
                        <p>{{ item.content }}</p>
                        <small>{{ formatTime(item.createdAt) }} · {{ refTypes[item.refType] || '业务记录' }} {{ item.refId }}</small>
                    </div>
                    <el-button v-if="item.refType === 'ORDER' && item.refId" link type="primary"
                               @click.stop="openOrder(item)">查看订单</el-button>
                    <el-tag v-if="!item.read" type="warning" effect="plain" size="small">未读</el-tag>
                    <el-tag v-else type="info" effect="plain" size="small">已读</el-tag>
                </li>
            </ul>

            <div v-if="!loading && !error && total > pageSize" class="pager">
                <el-button size="small" :disabled="page <= 1" @click="goPage(page - 1)">上一页</el-button>
                <span>{{ page }} / {{ totalPages }}</span>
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
    opacity: .8;
}

.notify-hint
{
    margin-left: auto;
    font-size: 12px;
    color: #8a9a94;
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

.notify-list
{
    list-style: none;
    margin: 0;
    padding: 0;
    display: flex;
    flex-direction: column;
    gap: 10px;
}

.notify-item
{
    display: flex;
    align-items: flex-start;
    gap: 12px;
    padding: 14px 16px;
    border: 1px solid #eef1ef;
    border-radius: 12px;
    cursor: pointer;
    transition: border-color .2s, box-shadow .2s;
}

.notify-item:hover
{
    border-color: #cfe0d8;
    box-shadow: 0 6px 18px rgba(21, 61, 50, .06);
}

.notify-item.unread
{
    background: #fbfdfb;
    border-color: #e2eee7;
}

.dot
{
    width: 8px;
    height: 8px;
    border-radius: 50%;
    background: #d7e2dc;
    margin-top: 7px;
    flex: 0 0 auto;
}

.dot.on
{
    background: #1f8a5f;
}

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
    margin-bottom: 4px;
}

.notify-main p
{
    margin: 0 0 6px;
    color: #4b5f57;
    line-height: 1.6;
    font-size: 13px;
}

.notify-main small
{
    color: #93a29c;
    font-size: 12px;
}

.state-box
{
    padding: 40px 20px;
    text-align: center;
    color: #7d8f88;
    border: 1px dashed #e2e9e5;
    border-radius: 12px;
}

.state-box h3
{
    margin: 0 0 6px;
    color: #33453e;
}

.state-box.error
{
    border-color: #f2d4d4;
    color: #a24a4a;
}

.pager
{
    display: flex;
    align-items: center;
    justify-content: center;
    gap: 12px;
    margin-top: 18px;
    font-size: 13px;
    color: #6d7f78;
}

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
</style>
