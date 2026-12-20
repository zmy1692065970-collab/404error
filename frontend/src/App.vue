<script setup>
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, tokenKey } from './api/client'
import { conditions, deliveryMethods } from './data/tradeLabels'
import ItemPhotos from './components/ItemPhotos.vue'
import FeaturedCarousel from './components/FeaturedCarousel.vue'
import MarketEditor from './components/MarketEditor.vue'
import ReviewComparison from './components/ReviewComparison.vue'
import TradeTodos from './components/TradeTodos.vue'
import WantedBoard from './components/WantedBoard.vue'
import IdentityPanel from './components/IdentityPanel.vue'
import ConsultationInbox from './components/ConsultationInbox.vue'
import OrderActions from './components/OrderActions.vue'
import PriceOffers from './components/PriceOffers.vue'
import SellerItems from './components/SellerItems.vue'
import OrderAppointment from './components/OrderAppointment.vue'
import MemberReviews from './views/MemberReviews.vue'
import NoticeInbox from './components/NoticeInbox.vue'
import NotificationCenter from './views/NotificationCenter.vue'
import RestockSubscriptions from './components/RestockSubscriptions.vue'
import ReportDialog from './components/ReportDialog.vue'
import FooterHelp from './components/FooterHelp.vue'
import MyGovernance from './components/MyGovernance.vue'
import DisputeWorkbench from './components/DisputeWorkbench.vue'
import GovernanceWorkbench from './components/GovernanceWorkbench.vue'
import { useMessageBadge } from './composables/useMessageBadge'

const router = useRouter()
const route = useRoute()
const ready = ref(false)
const marketPage = ref(1)
const marketTotal = ref(0)
const pageSize = 10
const marketQuery = ref({})
const detailError = ref('')
const page = ref('home')
const query = ref('')
const activeCategory = ref('')
const sortBy = ref('newest')
const minPrice = ref('')
const maxPrice = ref('')
const condition = ref('')
const delivery = ref('')
const appliedQuery = ref('')
let marketRevision = 0
const messageTab = ref('notices')
const initialConsultation = ref(null)
const startingConsultation = ref(false)
let sessionRevision = 0
const selectedItem = ref(null)
const showAuth = ref(false)
const authMode = ref('login')
const user = ref(null)
const isLoggedIn = computed(() => Boolean(user.value))
const studentView = computed(() => !user.value || user.value.role === 'STUDENT')
const canReadTrades = computed(() => user.value?.role === 'STUDENT' &&
  user.value.verificationStatus === 'VERIFIED' && ['ACTIVE', 'RESTRICTED'].includes(user.value.accountStatus))
const canStartTrade = computed(() => canReadTrades.value && user.value.accountStatus === 'ACTIVE')
const canAudit = computed(() => user.value?.role === 'AUDITOR')
// 治理工作台对管理员与审核员同时开放：审核员领取核实，管理员决定处置与复核。
const canGovern = computed(() => ['ADMIN', 'AUDITOR'].includes(user.value?.role))
const showReport = ref(false)
const reportItem = ref(null)
const {
  unread: messageUnread, notices: unreadNotices, chats: unreadChats,
  badgeText: messageBadgeText,
  start: startMessageBadge,
  stop: stopMessageBadge,
  refresh: refreshMessageBadge,
} = useMessageBadge(canReadTrades)
// 「我的商品」里点编辑时带上商品 id，发布页据此预载该商品，可补图后再提交审核。
const publishEditId = computed(() => route.name === 'publish' && typeof route.query.edit === 'string' ? route.query.edit : '')

function openEditItem(id) {
  router.push({ name: 'publish', query: { edit: id } })
}

function openReport(item) {
  if (!requireLogin()) return
  reportItem.value = item
  showReport.value = true
}
const busy = ref(false)

const categoryRows = ref([])
const categories = computed(() => [{ id: '', name: '全部' }, ...categoryRows.value])
const statusNames = {
  DRAFT: '草稿',
  REJECTED: '已驳回',
  PENDING_REVIEW: '待审核',
  LISTED: '已上架',
  RESERVED: '已预订',
  SOLD: '已售出',
  DELISTED: '已下架',
  FROZEN: '已冻结',
}
const orderNames = {
  PENDING_SELLER_CONFIRM: '待卖家确认',
  RETURNING: '退货中',
  DISPUTED: '纠纷中',
  PENDING_HANDOVER: '待交付',
  NEGOTIATING: '取消协商中',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
}
const orderError = ref('')
const auditError = ref('')
const listError = computed(() => page.value === 'orders' ? orderError.value : page.value === 'admin' ? auditError.value : '')
let listRevision = 0
const loading = ref(false)
const marketError = ref('')
const favoriteRows = ref([])
const favoriteIds = computed(() => new Set(favoriteRows.value.map(row => row.itemId)))
const favoriteLoading = ref(false)
const favoriteError = ref('')
let favoriteRevision = 0
const items = ref([])
// 精选复用商品列表已取得的照片。
const covers = ref({})
const featured = computed(() => {
  if (loading.value) return []
  const photographed = items.value.filter(item => covers.value[item.id])
  const products = photographed.filter(item => !item.title.startsWith('【工作台测试】'))
  return products.length ? products : photographed
})
const appliedAdvancedFilters = computed(() => ['minPrice', 'maxPrice', 'condition', 'delivery']
  .filter(key => marketQuery.value[key]).length)
const orders = ref([])
const orderTab = ref('all')
const selectedOrderId = ref(null)
const selectedOrder = computed(() => orders.value.find(order => order.id === selectedOrderId.value))
const orderLoading = ref(false)
const buying = ref(false)
const orderSaving = ref(false)
const showOrderDetail = ref(false)
const negotiationId = ref(null)
const negotiation = computed(() => orders.value.find(row => row.id === negotiationId.value))
const conversation = ref(null)
const chatError = ref('')
let seenNegotiations = new Set()

function pendingNegotiation(order) {
  return order.status === 'PENDING_HANDOVER' && order.terminationRequester
}

watch(orders, rows => {
  const pending = rows.filter(pendingNegotiation)
  const active = new Set(pending.map(row => row.id))
  for (const id of seenNegotiations) if (!active.has(id)) seenNegotiations.delete(id)
  if (negotiationId.value && !active.has(negotiationId.value)) negotiationId.value = null
  // 待办与订单详情已有取消入口，自动对话框会遮住正在处理的订单。
  if (showOrderDetail.value && active.has(selectedOrderId.value)) seenNegotiations.add(selectedOrderId.value)
  if (negotiationId.value || showOrderDetail.value || route.name === 'todos') return
  const next = pending.find(row => !seenNegotiations.has(row.id))
  if (next) {
    seenNegotiations.add(next.id)
    negotiationId.value = next.id
  }
})

// Keep both participants informed even if one is still looking at the marketplace.
watch(() => canReadTrades.value && user.value?.id, (actor, previous, onCleanup) => {
  negotiationId.value = null
  seenNegotiations.clear()
  if (!actor) return
  let active = true
  let polling = false
  async function poll() {
    if (polling || document.hidden || orderSaving.value || orderLoading.value) return
    polling = true
    const revision = listRevision
    try {
      const rows = await api.listOrders()
      if (active && revision === listRevision && !orderSaving.value) orders.value = rows.map(orderRow)
    } catch (error) {
      if (active && error.status === 401) reportError(error)
    } finally { polling = false }
  }
  poll()
  const timer = window.setInterval(poll, 5000)
  onCleanup(() => { active = false; window.clearInterval(timer) })
})

async function loadConversation(id) {
  const session = sessionRevision
  chatError.value = ''
  try {
    const thread = await api.request('/orders/' + encodeURIComponent(id) + '/termination/chat', { method: 'POST' })
    if (session === sessionRevision && negotiationId.value === id) conversation.value = thread
  } catch (error) {
    if (session === sessionRevision && negotiationId.value === id) chatError.value = error.message
  }
}
watch(negotiationId, id => {
  conversation.value = null
  chatError.value = ''
  if (id) loadConversation(id)
})
const auditRows = ref([])
const auditLoading = ref(false)
const form = ref({
  username: '',
  password: '',
  realName: '',
  college: '',
})

const pageMeta = computed(() => {
  // 从「我的商品」进来编辑时，标题跟着变成「编辑商品」，避免与发布新商品混淆。
  if (page.value === 'publish' && publishEditId.value) {
    return ['编辑商品', '补全信息与照片后重新提交审核']
  }
  return (
    ({
      home: ['发现好物', '在校园里，遇见刚刚好的需要'],
      favorites: ['我的收藏', '喜欢的好物，先替你保管'],
      publish: ['发布闲置', '让物品继续流转，让校园更有温度'],
      mine: ['我的商品', '管理已发布的商品，处理退货与退款'],
      messages: ['消息中心', '查看交易与审核通知，收发商品咨询'],
      orders: ['我的订单', '每一次交接，都值得被认真记录'],
      todos: ['我的待办', '处理交易请求、买家报价和被驳回的商品'],
      wanted: ['校园求购', '发布你想找的物品，私聊商量价格和交付方式'],
      member: ['交易主页', '查看这位同学作为买家和卖家收到的评价'],
      profile: ['个人中心', '管理资料、认证与交易记录'],
      admin: ['治理工作台', '审核商品、受理举报，共同维护校园交易秩序'],
    })[page.value] || ['拾光校园', '让闲置找到下一位主人']
  )
})

const isCompletedOrder = order => order.status === 'COMPLETED'
const orderSides = [{ value: 'buy', label: '我买到的' }, { value: 'sell', label: '我卖出的' }]
const orderSide = ref('buy')
const sideOrders = computed(() => orders.value.filter(order =>
  (orderSide.value === 'buy' ? order.buyerId : order.sellerId) === user.value?.id))
const orderFilters = [{ value: 'all', label: '全部订单' },
  ...Object.entries(orderNames).map(([value, label]) => ({ value, label }))]
const orderCounts = computed(() => {
  const counts = { all: sideOrders.value.length }
  for (const order of sideOrders.value) counts[order.displayStatus] = (counts[order.displayStatus] || 0) + 1
  return counts
})
const filteredOrders = computed(() => orderTab.value === 'all' ? sideOrders.value
  : sideOrders.value.filter(order => order.displayStatus === orderTab.value))
const orderEmpty = computed(() => {
  if (orderTab.value !== 'all') return { icon: '⌕', title: '暂无' + orderNames[orderTab.value] + '订单', text: '可以切换状态查看其他订单' }
  return orderSide.value === 'sell'
    ? { icon: '⌕', title: '还没有卖出记录', text: '买家预约你的商品后，订单会出现在这里' }
    : { icon: '⌕', title: '还没有买入记录', text: '预约商品后可以在这里查看进度' }
})
function rememberOrders(id = '') {
  if (user.value) sessionStorage.setItem('campus-order-page', JSON.stringify([user.value.id, id, orderSide.value, orderTab.value]))
}
watch([orderSide, orderTab], () => {
  if (page.value === 'orders') rememberOrders(selectedOrderId.value || '')
})

function closeOrderDetail() {
  showOrderDetail.value = false
  selectedOrderId.value = null
  if (page.value === 'orders') rememberOrders()
}

function navigate(target) {
  const allowed = allowedPage(target)
  if (!allowed) return
  if (target === 'messages') {
    messageTab.value = unreadChats.value && !unreadNotices.value ? 'consultations' : 'notices'
    initialConsultation.value = null
  }
  const location = { name: allowed, query: allowed === 'home' ? marketQuery.value : {} }
  if (router.resolve(location).fullPath === route.fullPath) activateRoute()
  else router.push(location)
}

function allowedPage(target) {
  if (
    ['orders', 'publish', 'admin', 'profile', 'messages', 'favorites', 'mine', 'todos', 'wanted', 'member'].includes(target) &&
    !requireLogin()
  )
    return
  if (['mine', 'publish', 'orders', 'favorites', 'todos', 'wanted'].includes(target) && !studentView.value) return
  if (['orders', 'todos', 'wanted'].includes(target) && !canReadTrades.value) {
    ElMessage.info('完成学生认证后即可使用校园交易功能')
    target = 'profile'
  }
  if (target === 'admin' && !canGovern.value) return
  return target
}

async function activateRoute() {
  const target = allowedPage(route.name)
  if (!target || target !== route.name) {
    await router.replace({ name: target || 'home' })
    return
  }
  buying.value = false
  const previous = page.value
  page.value = target
  orderError.value = ''
  auditError.value = ''
  orderLoading.value = false
  auditLoading.value = false
  listRevision++
  detailRequest++
  detailError.value = ''
  selectedItem.value = null
  if (target !== 'orders') {
    showOrderDetail.value = false
    sessionStorage.removeItem('campus-order-page')
  }
  if (target === 'orders' || target === 'admin') loadList(target)
  if (target === 'favorites') loadFavorites()
  if (target === 'home' || target === 'detail') readMarketQuery(route.query)
  if (target === 'home') loadRemote(previous === 'detail')
  if (target === 'detail') loadDetail(route.params.id)
  if (target === 'messages') refreshMessageBadge()
  if (previous !== target) window.scrollTo({ top: 0 })
}

function readMarketQuery(params) {
  const value = key => typeof params[key] === 'string' ? params[key] : ''
  query.value = appliedQuery.value = value('q')
  activeCategory.value = value('category')
  minPrice.value = value('minPrice')
  maxPrice.value = value('maxPrice')
  condition.value = value('condition')
  delivery.value = value('delivery')
  sortBy.value = value('sort') || 'newest'
  const number = Number(value('page'))
  marketPage.value = Number.isSafeInteger(number) && number > 0 ? number : 1
  marketQuery.value = { ...params }
}

function applyFilters() {
  const params = { q: query.value.trim(), category: activeCategory.value, minPrice: minPrice.value,
    maxPrice: maxPrice.value, condition: condition.value, delivery: delivery.value,
    sort: sortBy.value === 'newest' ? '' : sortBy.value }
  if (marketQuery.value.exactTitle === 'true' && params.q === marketQuery.value.q &&
      params.category === marketQuery.value.category) params.exactTitle = 'true'
  const queryParams = Object.fromEntries(Object.entries(params).filter(([, value]) => value !== ''))
  const location = { name: 'home', query: queryParams }
  if (router.resolve(location).fullPath === route.fullPath) {
    readMarketQuery(queryParams)
    loadRemote()
  } else router.push(location)
}

function pageLocation(number) {
  const params = { ...marketQuery.value }
  if (number > 1) params.page = String(number)
  else delete params.page
  return { name: 'home', query: params }
}

function resetFilters() {
  query.value = activeCategory.value = minPrice.value = maxPrice.value = ''
  condition.value = delivery.value = ''
  sortBy.value = 'newest'
  applyFilters()
}

function selectCategory(id) {
  activeCategory.value = id
  applyFilters()
}

const approvalText = ref('')
let detailRequest = 0

function openItem(item) {
  if (page.value === 'home') sessionStorage.setItem('campus-market-scroll', JSON.stringify([route.fullPath, window.scrollY]))
  router.push({ name: 'detail', params: { id: item.id }, query: marketQuery.value })
}

async function loadDetail(id) {
  const revision = ++detailRequest
  detailError.value = ''
  try {
    const detail = await api.getItem(id)
    if (revision !== detailRequest) return
    selectedItem.value = marketItem(detail)
    approvalText.value = detail.lastApprovedAt
      ? '最近审核通过于 ' + displayTime(detail.lastApprovedAt) : '暂无审核通过记录'
  } catch (error) {
    if (revision !== detailRequest) return
    detailError.value = error.status === 404 ? '商品已下架或不存在' : error.message
  }
}

function openTodoOrder(id) {
  if (!canReadTrades.value) return navigate('orders')
  navigate('orders')
  orderTab.value = 'all'
  openOrderDetail({ id })
}

function openNotifiedOrder(id) {
  if (page.value !== 'messages') return
  if (!canReadTrades.value) {
    ElMessage.info('当前账号无法查看交易订单')
    return
  }
  openOrderDetail({ id }, { remember: false })
  loadList('orders')
}

function openOrderDetail(order, { remember = true } = {}) {
  selectedOrderId.value = order.id
  if (remember) rememberOrders(order.id)
  showOrderDetail.value = true
}

function findSimilar(order) {
  showOrderDetail.value = false
  router.push({ name: 'home', query: { q: order.itemTitle, category: order.itemCategoryId, exactTitle: 'true' } })
}

// 卖家商品管理页：点“查看”时按公开详情渲染，已下架/冻结的商品没有公开详情。
function openOwnItem(id) {
  openItem({ id })
}

// 售后处理完成后直接跳到订单详情，卖家可继续确认实物退回或查看交付记录。
function openOwnOrder(id) {
  navigate('orders')
  openOrderDetail({ id })
}

async function loadFavorites() {
  if (!user.value) return
  const revision = ++favoriteRevision
  favoriteError.value = ''
  if (!canReadTrades.value) {
    favoriteError.value = '收藏功能仅对已认证学生开放'
    favoriteRows.value = []
    return
  }
  favoriteLoading.value = true
  try {
    const rows = await api.request('/me/favorites')
    if (revision === favoriteRevision) favoriteRows.value = rows
  } catch (error) {
    if (revision !== favoriteRevision) return
    favoriteError.value = error.message
    if (error.status === 401) reportError(error)
  } finally {
    if (revision === favoriteRevision) favoriteLoading.value = false
  }
}

async function toggleFavorite(item) {
  if (!requireLogin() || busy.value || favoriteLoading.value) return
  const session = sessionRevision
  const add = !favoriteIds.value.has(item.id)
  busy.value = true
  try {
    await api.favorite(item.id, add)
    if (session !== sessionRevision) return
    if (!add) favoriteRows.value = favoriteRows.value.filter(row => row.itemId !== item.id)
    await loadFavorites()
    if (session === sessionRevision) {
      const watching = add && favoriteRows.value.some(row => row.itemId === item.id && row.priceAlerts)
      ElMessage.success(watching ? '已收藏，降价时会通知你' : add ? '已收藏' : '已取消收藏')
    }
  } catch (error) {
    if (session === sessionRevision) reportError(error)
  } finally {
    if (session === sessionRevision) busy.value = false
  }
}

async function changePriceAlerts(row, enabled) {
  const session = sessionRevision
  busy.value = true
  try {
    await api.request('/items/' + row.itemId + '/favorite?enabled=' + enabled, { method: 'PUT' })
    if (session === sessionRevision) await loadFavorites()
  } catch (e) { if (session === sessionRevision) reportError(e) }
  finally { if (session === sessionRevision) busy.value = false }
}

function openConversation(thread) {
  navigate('messages')
  messageTab.value = 'consultations'
  initialConsultation.value = thread
}

async function startConsultation(item) {
  if (!requireLogin() || startingConsultation.value) return
  const session = sessionRevision
  const detail = detailRequest
  startingConsultation.value = true
  try {
    const thread = await api.request('/consultations', {
      method: 'POST', body: JSON.stringify({ itemId: item.id }),
    })
    if (session !== sessionRevision || detail !== detailRequest || page.value !== 'detail') return
    openConversation(thread)
  } catch (error) {
    if (session === sessionRevision && detail === detailRequest && page.value === 'detail') reportError(error)
  } finally {
    if (session === sessionRevision) startingConsultation.value = false
  }
}

function requireLogin() {
  if (user.value) return true
  authMode.value = 'login'
  showAuth.value = true
  return false
}

function clearSession() {
  if (!['home', 'detail'].includes(page.value)) page.value = 'home'
  localStorage.removeItem(tokenKey)
  user.value = null
  stopMessageBadge()
  sessionRevision++
  orderSaving.value = false
  favoriteRevision++
  busy.value = false
  startingConsultation.value = false
  favoriteLoading.value = false
  favoriteError.value = ''
  favoriteRows.value = []
  initialConsultation.value = null
  listRevision++
  orders.value = []
  orderSide.value = 'buy'
  orderTab.value = 'all'
  auditRows.value = []

  sessionStorage.removeItem('campus-order-page')
  buying.value = false
  selectedOrderId.value = null
  showOrderDetail.value = false
}

function reportError(error) {
  if (error.status === 401) {
    clearSession()
    navigate('home')
    requireLogin()
  }
  ElMessage.error(error.message)
}
// 注册成功后回到登录框；只有登录接口返回令牌和账号信息，才建立本地会话。
async function submitAuth() {
  if (busy.value) return
  if (!form.value.username.trim() || !form.value.password)
    return ElMessage.warning('请填写学号和密码')
  if (authMode.value === 'register') {
    if (!form.value.realName.trim() || !form.value.college.trim())
      return ElMessage.warning('请填写姓名和学院')
    const length = form.value.password.length
    if (length < 8 || length > 72) return ElMessage.warning('注册密码长度须为 8～72 个字符')
  }
  busy.value = true
  try {
    const credentials = { username: form.value.username.trim(), password: form.value.password }
    if (authMode.value === 'register') {
      await api.register({
        ...credentials,
        realName: form.value.realName.trim(),
        college: form.value.college.trim(),
      })
      authMode.value = 'login'
      form.value.password = ''
      ElMessage.success('注册成功，请使用学号和密码登录')
      return
    }
    const result = await api.login(credentials)
    if (!result?.token || !result.user?.id) throw new Error('登录响应缺少账号信息，请重试')
    sessionRevision++
    localStorage.setItem(tokenKey, result.token)
    user.value = result.user
    startMessageBadge(result.user.id)
    await loadFavorites()
    form.value.password = ''
    showAuth.value = false
    ElMessage.success('登录成功')
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    busy.value = false
  }
}

function logout() {
  clearSession()
  navigate('home')
  ElMessage.success('已退出登录')
}

function displayTime(value) {
  return value?.replace('T', ' ').slice(0, 16)
}

function participantName(nickname, id) {
  const name = nickname || '昵称未提供'
  return id === user.value?.id ? name + '（我）' : name
}

function orderProgress(order) {
  if (order.reschedule) return order.reschedule.requester === user.value?.id ? '等对方确认改期' : '等我确认改期'
  if (order.displayStatus === 'NEGOTIATING') return order.statusLabel
  const actions = order.allowedActions || []
  if (actions.includes('AGREE_TERMINATION')) return '等我回应终止申请'
  if (actions.includes('WITHDRAW_TERMINATION')) return '等对方回应取消申请'
  if (actions.includes('ACCEPT')) return '等我接单'
  if (actions.includes('HANDOVER')) return '等我登记交付'
  if (actions.includes('HANDOVER_CODE')) return '验货后向卖家出示确认码'
  if (actions.includes('COMPLETE')) return '等我确认收货'
  if (actions.includes('ACCEPT_RETURN')) return '等我处理退货'
  if (actions.includes('RECEIVE_RETURN')) return '等我确认退回实物'
  if (order.status === 'PENDING_HANDOVER' && !order.handover) return '等卖家登记交付'
  if (order.status === 'PENDING_HANDOVER' && !order.itemFrozen && !order.manualReview) return '等买家确认收货'
  return order.statusLabel
}

const tradeEventNames = { PENDING_SELLER_CONFIRM: '提交订单', PENDING_HANDOVER: '接受订单', DELIVERED: '登记交付',
  RETURN_ACCEPTED: '同意退货，订单已取消', DISPUTE_REVOKED: '裁决撤销交易，进入退回流程',
  RETURNING: '申请退货', DISPUTED: '拒绝退货，转入纠纷裁决', COMPLETED: '完成交易', CANCELLED: '取消订单', RETURN_RECEIVED: '确认收到退回实物', REQUESTED: '申请取消订单', WITHDRAWN: '撤回取消申请', AGREED: '同意取消，订单已结束', PAID: '登记线下收款',
  PROPOSAL_SENT: '提出改期', PROPOSAL_ACCEPTED: '同意改期', PROPOSAL_DECLINED: '拒绝改期', PROPOSAL_CLOSED: '结束了本次改期提议' }
function eventTitle(event, order) {
  const role = event.actorId === order.buyerId ? '买家' : event.actorId === order.sellerId ? '卖家'
    : !event.actorId || event.actorId === 'SYSTEM' ? '系统' : '管理方'
  return role + (tradeEventNames[event.action] || event.action)
}
const eventTime = value => value?.replace('T', ' ').slice(0, 19)

function orderRow(record) {
  const negotiating = pendingNegotiation(record)
  const displayStatus = negotiating ? 'NEGOTIATING' : record.status
  const requesterRole = record.terminationRequester === record.buyerId ? '买家' : '卖家'
  const responderRole = requesterRole === '买家' ? '卖家' : '买家'
  return {
    ...record,
    title: record.itemTitle || '商品 ' + record.itemId,
    amount: Number(record.price),
    displayStatus,
    statusLabel: orderNames[displayStatus] || displayStatus,
    statusType: negotiating ? 'warning' : record.status === 'COMPLETED' ? 'success' : 'info',
    negotiationHint: negotiating && (record.terminationRequester === user.value?.id
      ? '等待' + responderRole + '处理，你可以撤回申请。'
      : requesterRole + '申请取消，你可以与对方沟通或同意取消。'),
    buyer: participantName(record.buyerNickname, record.buyerId),
    seller: participantName(record.sellerNickname, record.sellerId),
    delivery: deliveryMethods[record.deliveryMethod] || '尚未约定',
    date: displayTime(record.createdAt) || '暂无记录',
  }
}
// 切换页面或账号后，较早请求的响应可能最后返回。用版本号避免旧结果覆盖当前列表。
async function loadList(target) {
  const revision = ++listRevision
  const requestError = target === 'orders' ? orderError : auditError
  requestError.value = ''
  try {
    if (target === 'orders') {
      orderLoading.value = true
      const rows = await api.listOrders()
      if (revision === listRevision) {
        orders.value = rows.map(orderRow)
        if (page.value === 'orders' && showOrderDetail.value && selectedOrder.value)
          orderSide.value = selectedOrder.value.buyerId === user.value.id ? 'buy' : 'sell'
      }
    } else if (target === 'admin') {
      // 商品审核队列只对审核员开放（/api/admin/items/pending 需要 ROLE_AUDITOR），
      // 管理员进治理工作台时不应再请求它，否则会收到 403 并显示“没有操作权限”。
      if (!canAudit.value) return
      auditLoading.value = true
      const rows = await api.adminAudit()
      if (revision === listRevision)
        auditRows.value = rows.map((row) => ({
          ...row,
          status: statusNames[row.status],
          category: categoryName(row.categoryId),
          seller: row.sellerId,
          created: row.publishedAt?.replace('T', ' ').slice(0, 16),
        }))
    }
  } catch (error) {
    if (revision === listRevision) {
      requestError.value = error.message
      if (error.status === 401) reportError(error)
    }
  } finally {
    if (revision === listRevision && target === 'orders') orderLoading.value = false
    if (revision === listRevision && target === 'admin') auditLoading.value = false
  }
}

function startOrder() {
  if (!requireLogin()) return
  if (user.value.role !== 'STUDENT' || user.value.verificationStatus !== 'VERIFIED') {
    ElMessage.warning('下单前请先完成学生认证')
    navigate('profile')
    return
  }
  buying.value = true
}

function orderCreated(order) {
  buying.value = false
  items.value = items.value.filter(row => row.id !== order.itemId)
  orderSide.value = 'buy'
  orderTab.value = 'all'
  navigate('orders')
  openOrderDetail(order)
  ElMessage.success('已提交预约，等待卖家确认')
}

async function claim(row) {
  if (busy.value) return
  busy.value = true
  try {
    await api.claimItem(row.id, row.version)
    await loadList('admin')
  } catch (error) {
    reportError(error)
    if (error.status === 409) await loadList('admin')
  } finally {
    busy.value = false
  }
}

async function audit(row, approved) {
  if (busy.value) return
  busy.value = true
  try {
    let reason = ''
    if (!approved) {
      const input = await ElMessageBox.prompt('请输入给卖家的驳回原因', '驳回商品', {
        inputValidator: (value) => {
          const reason = value?.trim() || ''
          if (!reason) return '请填写驳回原因'
          return reason.length <= 255 || '驳回原因最多 255 字'
        },
      })
      reason = input.value.trim()
    }
    await api.approveItem(row.id, row.version, approved, reason)
    await loadList('admin')
    ElMessage.success(approved ? '已通过审核' : '已驳回商品')
  } catch (error) {
    if (error instanceof Error) {
      reportError(error)
      if (error.status === 409) await loadList('admin')
    }
  } finally {
    busy.value = false
  }
}

function categoryName(id) {
  return categoryRows.value.find((row) => row.id === id)?.name || id
}

function marketItem(item) {
  return {
    id: item.id,
    sellerId: item.sellerId,
    title: item.title,
    description: item.description,
    price: Number(item.price),
    minimumOfferPrice: item.minimumOfferPrice,
    category: categoryName(item.categoryId),
    delivery: deliveryMethods[item.deliveryMethod] || '交付方式尚未约定',
    sellerReviewCount: item.sellerReviewCount,
    sellerRating: item.sellerReviewCount > 0 && item.sellerAverageRating != null
      ? Number(item.sellerAverageRating).toFixed(1) + ' 分 · ' + item.sellerReviewCount + ' 条评价'
      : '暂无评价',
    seller: item.sellerNickname || '昵称未提供',
    sellerSchool: item.sellerCollege || '学院未填写',
    completedTrades: item.sellerCompletedTrades,
    ratingBreakdown: (item.sellerRatingDistribution || [])
      .map((count, index) => ({ stars: index + 1, count }))
      .filter(entry => entry.count > 0)
      .reverse()
      .map(entry => entry.stars + ' 星 ' + entry.count + ' 条')
      .join('，'),
    condition: conditions[item.itemCondition] || '成色未填写',
    posted: (item.listedAt || item.createdAt)?.slice(0, 10) || '暂无日期',
  }
}

async function loadRemote(restoreScroll = false) {
  const revision = ++marketRevision
  marketError.value = ''
  const filters = { ...marketQuery.value, page: marketPage.value, pageSize }
  loading.value = true
  try {
    if ([minPrice.value, maxPrice.value].some(value => value !== '' && (!Number.isFinite(Number(value)) || Number(value) < 0)))
      throw new Error('请输入有效的非负价格')
    if (minPrice.value !== '' && maxPrice.value !== '' && Number(minPrice.value) > Number(maxPrice.value))
      throw new Error('最低价不能高于最高价，请调整后重新筛选')
    const params = Object.fromEntries(Object.entries(filters).filter(([, value]) => value != null && value !== ''))
    const data = await api.listItems(params)
    if (revision !== marketRevision) return
    marketTotal.value = data.total
    const lastPage = Math.max(1, Math.ceil(data.total / pageSize))
    if (marketPage.value > lastPage && route.name === 'home') {
      await router.replace(pageLocation(lastPage))
      return
    }
    covers.value = {}
    items.value = data.items.map(marketItem)
  } catch (error) {
    if (revision !== marketRevision) return
    marketTotal.value = 0
    marketError.value = error.message
    items.value = []
  } finally {
    if (revision === marketRevision) {
      loading.value = false
      const saved = restoreScroll === true && sessionStorage.getItem('campus-market-scroll')
      if (saved && page.value === 'home') {
        const [source, top] = JSON.parse(saved)
        await nextTick()
        if (route.fullPath === source) window.scrollTo({ top })
      }
    }
  }
}
// 刷新页面时由后端验证已有令牌，再恢复账号菜单和权限。
onMounted(async () => {
  const savedToken = localStorage.getItem(tokenKey)
  const restoreRevision = sessionRevision
  if (savedToken) {
    try {
      const restored = await api.me()
      if (restoreRevision === sessionRevision && localStorage.getItem(tokenKey) === savedToken) {
        user.value = restored
        startMessageBadge(restored.id)
        await loadFavorites()
      }
    } catch (error) {
      if (restoreRevision === sessionRevision && localStorage.getItem(tokenKey) === savedToken) {
        if ([401, 403, 404].includes(error.status)) clearSession()
        else ElMessage.error(error.message)
      }
    }
  }
  try {
    categoryRows.value = await api.categories()
  } catch (error) {
    ElMessage.error(error.message)
  }
  ready.value = true
  await activateRoute()
  if (page.value === 'orders' && user.value) {
    const saved = sessionStorage.getItem('campus-order-page')
    if (saved) {
      const [account, orderId, side, tab] = JSON.parse(saved)
      if (account === user.value.id) {
        orderSide.value = side === 'sell' ? 'sell' : 'buy'
        orderTab.value = orderFilters.some(filter => filter.value === tab) ? tab : 'all'
        if (orderId) openOrderDetail({ id: orderId })
      }
    }
  }
})
watch(() => route.fullPath, () => { if (ready.value) activateRoute() })
</script>

<template>
  <div class="app-shell">
    <header class="topbar">
      <div class="topbar-inner">
        <button class="brand" @click="navigate('home')">
          <span class="brand-mark">拾</span>
          <span>
            <b>拾光校园</b>
            <small>校园二手集市</small>
          </span>
        </button>
        <nav class="main-nav">
          <button
            :class="{ active: page === 'home' || page === 'detail' }"
            @click="navigate('home')"
          >
            逛一逛
          </button>
          <button v-if="studentView" :class="{ active: page === 'publish' }" @click="navigate('publish')">
            发布闲置
          </button>
          <button
            v-if="user?.role === 'STUDENT'"
            :class="{ active: page === 'mine' }"
            @click="navigate('mine')"
          >
            我的商品
          </button>
          <button v-if="studentView" :class="{ active: page === 'orders' }" @click="navigate('orders')">
            我的订单
          </button>
          <button v-if="canGovern" :class="{ active: page === 'admin' }" @click="navigate('admin')">
            治理工作台
          </button>
          <button v-if="studentView" :class="{ active: page === 'wanted' }" @click="navigate('wanted')">校园求购</button>
        </nav>
        <div class="top-actions">
          <button
            class="icon-button"
            :class="{ 'is-alerting': messageUnread > 0 }"
            :title="messageUnread ? `有 ${messageUnread} 条未读消息` : '消息中心'"
            :aria-label="messageUnread ? `消息中心，${messageUnread} 条未读消息` : '消息中心'"
            @click="navigate('messages')"
          >
            <el-icon><Bell /></el-icon>
            <i v-if="messageUnread > 0" class="unread-badge">{{ messageBadgeText }}</i>
          </button>
          <el-button v-if="!isLoggedIn" class="login-btn" @click="requireLogin">
            登录 / 注册
          </el-button>
          <el-dropdown v-else trigger="click">
            <button class="user-chip">
              <span class="avatar">{{ user.nickname.slice(0, 1) }}</span>
              <span class="user-name">{{ user.nickname }}</span>
              <el-icon><ArrowDown /></el-icon>
            </button>
            <template #dropdown>
              <el-dropdown-menu>
                <el-dropdown-item @click="navigate('profile')">个人中心</el-dropdown-item>
                <el-dropdown-item v-if="studentView" @click="router.push({ name: 'member', params: { id: user.id } })">我的交易主页</el-dropdown-item>
                <el-dropdown-item v-if="studentView" @click="navigate('todos')">我的待办</el-dropdown-item>
                <el-dropdown-item v-if="studentView" class="mobile-wanted-link" @click="navigate('wanted')">校园求购</el-dropdown-item>
                <el-dropdown-item v-if="studentView" @click="navigate('mine')">我的商品</el-dropdown-item>
                <el-dropdown-item v-if="studentView" @click="navigate('favorites')">我的收藏</el-dropdown-item>
                <el-dropdown-item v-if="canGovern" @click="navigate('admin')">
                  治理工作台
                </el-dropdown-item>
                <el-dropdown-item divided @click="logout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </div>
    </header>

    <div v-if="page !== 'home' && page !== 'detail'" class="page-heading" :class="{ 'workbench-banner': page === 'admin', 'space-heading': ['favorites','profile','todos'].includes(page) }">
      <div class="content-width">
        <div>
          <span class="eyebrow">{{ page === 'admin' ? (canAudit ? '审核员工作区' : '管理员工作区') : '拾光 · 个人空间' }}</span>
          <h1>{{ pageMeta[0] }}</h1>
          <p v-if="page === 'admin'">{{ canAudit ? '审核待上架商品，核实校园交易举报。' : '处理交易纠纷、决定举报处置，并复核申诉。' }}</p>
          <p v-else>{{ pageMeta[1] }}</p>
        </div>
      </div>
    </div>

    <main class="content-width" :class="{ 'home-main': page === 'home' }">
      <el-alert v-if="listError" :title="listError" type="error" :closable="false">
        <el-button @click="loadList(page)">重试</el-button>
      </el-alert>
      <template v-if="page === 'home'">
        <section class="collection-intro" :class="{ 'with-feature': featured.length }">
          <div class="collection-copy">
            <h1>校园选物<span aria-hidden="true">.</span></h1>
            <p>逛逛同学们正在转让的教材、数码和生活好物。</p>
            <form class="collection-search" role="search" @submit.prevent="applyFilters">
              <el-icon><Search /></el-icon>
              <input v-model="query" type="search" aria-label="搜索在售商品" placeholder="搜索商品或教材" />
              <button type="submit">搜索</button>
            </form>
          </div>
          <FeaturedCarousel v-if="featured.length" :items="featured" :covers="covers"
                            @open="openItem" @image-error="id => delete covers[id]" />
        </section>
        <section class="collection-market">
          <nav class="collection-categories" aria-label="商品分类">
            <button v-for="category in categories" :key="category.id" :aria-pressed="activeCategory === category.id"
                    @click="selectCategory(category.id)">{{ category.id ? category.name : '全部商品' }}</button>
          </nav>
          <section class="listing">
            <div class="section-toolbar">
              <h2>{{ marketQuery.exactTitle === 'true' ? '“' + appliedQuery + '”的在售同款' : appliedQuery ? '“' + appliedQuery + '”的搜索结果' : activeCategory ? categoryName(activeCategory) : '在售好物' }} <small>{{ marketTotal }} 件</small></h2>
              <el-select v-model="sortBy" aria-label="商品排序" class="sort-select" @change="applyFilters">
                <el-option label="最新发布" value="newest" />
                <el-option label="价格最低" value="priceAsc" />
                <el-option label="价格最高" value="priceDesc" />
              </el-select>
            </div>
            <details class="collection-filter" :open="appliedAdvancedFilters > 0">
              <summary><el-icon><Operation /></el-icon> 按价格、成色和交付方式筛选 <b v-if="appliedAdvancedFilters">{{ appliedAdvancedFilters }}</b></summary>
            <form class="market-filters" @submit.prevent="applyFilters">
              <label>最低价（元）<input v-model="minPrice" type="number" min="0" step="0.01" placeholder="不限" /></label>
              <label>最高价（元）<input v-model="maxPrice" type="number" min="0" step="0.01" placeholder="不限" /></label>
              <label>商品成色<select v-model="condition"><option value="">不限</option><option v-for="(name, key) in conditions" :key="key" :value="key">{{ name }}</option></select></label>
              <label>交付方式<select v-model="delivery"><option value="">不限</option><option v-for="(name, key) in deliveryMethods" :key="key" :value="key">{{ name }}</option></select></label>
              <el-button native-type="submit" type="primary" plain>筛选</el-button>
              <el-button @click="resetFilters">重置</el-button>
            </form>
            </details>
            <div v-if="marketError" class="empty-state">
              {{ marketError }}
              <el-button @click="loadRemote">重试</el-button>
            </div>
            <div v-else-if="loading" class="empty-state">正在寻找好物…</div>
            <div v-else-if="!items.length" class="empty-state">
              <div class="empty-icon">⌕</div>
              <h3>{{ marketQuery.exactTitle === 'true' ? '当前条件下没有在售同款' : '暂时没有找到相关商品' }}</h3>
              <p>{{ marketQuery.exactTitle === 'true' ? '可以看看这个分类里的其他在售商品。' : '换个关键词，或看看其他分类吧' }}</p>
              <RestockSubscriptions v-if="canStartTrade && marketQuery.exactTitle === 'true' && marketQuery.q && marketQuery.category"
                                    :key="JSON.stringify([user.id, marketQuery])" :title="marketQuery.q" :category-id="marketQuery.category"
                                    :initial-max-price="marketQuery.maxPrice" editable @expired="reportError" />
              <el-button v-if="marketQuery.exactTitle === 'true' && activeCategory" type="primary" @click="router.push({ name: 'home', query: { category: activeCategory } })">查看同分类商品</el-button>
              <el-button @click="resetFilters">查看全部</el-button>
            </div>
            <div v-else class="item-grid">
              <article
                v-for="item in items"
                :key="item.id"
                class="item-card"
                @click="openItem(item)"
              >
                <div class="item-image">
                  <ItemPhotos :id="item.id" :title="item.title" @cover="url => covers[item.id] = url" />
                </div>
                <div class="item-body">
                  <div class="item-card-tools">
                    <span class="condition">{{ item.condition }}</span>
                    <button
                      v-if="!user || canStartTrade || (canReadTrades && favoriteIds.has(item.id))"
                      class="heart"
                      :aria-label="favoriteIds.has(item.id) ? '取消收藏' : '收藏商品'"
                      :aria-pressed="favoriteIds.has(item.id)"
                      :class="{ liked: favoriteIds.has(item.id) }"
                      @click.stop="toggleFavorite(item)"
                    >
                      <el-icon>
                        <StarFilled v-if="favoriteIds.has(item.id)" />
                        <Star v-else />
                      </el-icon>
                    </button>
                  </div>
                  <div class="item-category">{{ item.category }} · {{ item.delivery }}</div>
                  <h3><button class="product-title" @click.stop="openItem(item)">{{ item.title }}</button></h3>
                  <div class="item-footer">
                    <strong>¥{{ item.price.toLocaleString() }}</strong>
                    <span>{{ item.posted }}</span>
                  </div>
                  <div class="seller-line">
                    <span class="mini-avatar">{{ item.seller.slice(0, 1) }}</span>
                    {{ item.seller }}
                    <small class="seller-rating">{{ item.sellerRating }}</small>
                  </div>
                </div>
              </article>
            </div>
            <el-pagination v-if="!loading && !marketError && marketTotal > pageSize" class="market-pagination"
                           layout="prev, pager, next" :pager-count="5" :total="marketTotal" :page-size="pageSize"
                           :current-page="marketPage" @current-change="number => router.push(pageLocation(number))" />
          </section>
        </section>
      </template>
      <section v-else-if="page === 'detail' && !selectedItem" class="empty-state" role="status">
        <p>{{ detailError || '正在读取商品…' }}</p>
        <el-button v-if="detailError" @click="loadDetail(route.params.id)">重试</el-button>
        <el-button @click="navigate('home')">返回商品列表</el-button>
      </section>
      <template v-else-if="page === 'detail' && selectedItem">
        <div class="detail-page">
          <button class="back-link" @click="navigate('home')">
            <el-icon><ArrowLeft /></el-icon>
            返回商品列表
          </button>
          <div class="detail-layout">
            <div class="detail-photo">
              <ItemPhotos :id="selectedItem.id" :title="selectedItem.title" gallery />
            </div>
            <div class="detail-info">
              <span class="eyebrow">
                {{ selectedItem.category }} · {{ selectedItem.condition }}
              </span>
              <h1>{{ selectedItem.title }}</h1>
              <div class="detail-price">
                ¥{{ selectedItem.price.toLocaleString() }}
              </div>
              <p class="detail-desc">{{ selectedItem.description }}</p>
              <div class="detail-tags">
                <span>{{ selectedItem.delivery }}</span>
                <span>{{ approvalText }}</span>
              </div>
              <div class="seller-card">
                <span class="avatar large">{{ selectedItem.seller.slice(0, 1) }}</span>
                <div>
                  <b>{{ selectedItem.seller }}</b>
                  <small>{{ selectedItem.sellerSchool }}</small>
                  <small v-if="selectedItem.completedTrades != null">已完成 {{ selectedItem.completedTrades }} 笔交易</small>
                  <small>交易评价 · {{ selectedItem.sellerRating }}</small>
                  <small v-if="selectedItem.ratingBreakdown">{{ selectedItem.ratingBreakdown }}</small>
                  <button v-if="selectedItem.sellerId && selectedItem.sellerReviewCount > 0" class="member-link" @click="requireLogin() && router.push({ name: 'member', params: { id: selectedItem.sellerId } })">查看评价主页 ›</button>
                </div>
                <el-button v-if="!user || (canStartTrade && selectedItem.sellerId !== user.id)" text :loading="startingConsultation" @click="startConsultation(selectedItem)">
                  咨询卖家
                  <el-icon><ArrowRight /></el-icon>
                </el-button>
              </div>
              <PriceOffers v-if="canReadTrades && selectedItem.sellerId === user.id" :key="user.id + selectedItem.id" :item="selectedItem" :user-id="user.id" :can-act="canStartTrade" @expired="reportError" />
              <div class="detail-actions" :class="{ 'seller-detail-actions': selectedItem.sellerId === user?.id }">
                <el-button v-if="!user || canStartTrade || (canReadTrades && favoriteIds.has(selectedItem.id))" size="large" @click="toggleFavorite(selectedItem)">
                  <el-icon>
                    <StarFilled v-if="favoriteIds.has(selectedItem?.id)" />
                    <Star v-else />
                  </el-icon>
                  {{ favoriteIds.has(selectedItem?.id) ? '已收藏' : '收藏' }}
                </el-button>
                <el-button
                  type="primary"
                  size="large"
                  v-if="(!user || canReadTrades) && selectedItem.sellerId !== user?.id"
                  @click="startOrder"
                >
                  我想要
                </el-button>
                <el-button
                  v-if="canStartTrade && selectedItem.sellerId !== user.id"
                  size="large"
                  @click="openReport(selectedItem)"
                >
                  举报商品
                </el-button>
              </div>
              <p class="safe-note">
                <el-icon><CircleCheck /></el-icon>
                建议在校内公共区域当面验货，确认无误后再完成交付；确认对方身份前，不要提前转账或支付定金
              </p>
            </div>
          </div>
        </div>
      </template>

      <section v-else-if="page === 'favorites'" class="saved-layout">
        <div class="saved-list">
          <header><h2>收藏记录 <small v-if="!favoriteLoading && !favoriteError">{{ favoriteRows.length }} 件</small></h2><el-button :loading="favoriteLoading" @click="loadFavorites">刷新收藏</el-button></header>
          <el-alert v-if="favoriteError" :title="favoriteError" type="error" :closable="false">
            <el-button v-if="user.role === 'STUDENT' && user.verificationStatus !== 'VERIFIED'" link @click="navigate('profile')">查看认证进度</el-button>
          </el-alert>
          <p v-else-if="favoriteLoading" role="status">正在读取收藏…</p>
          <div v-else-if="favoriteRows.length">
            <article v-for="row in favoriteRows" :key="row.id" class="saved-row">
              <button v-if="row.status === 'LISTED' && row.item" type="button" class="saved-photo" :aria-label="'查看' + row.item.title" @click="openItem(marketItem(row.item))"><ItemPhotos :id="row.itemId" :title="row.item.title" /></button>
              <div v-else class="saved-photo"><ItemPhotos v-if="row.item" :id="row.itemId" :title="row.item.title" /><el-icon v-else><Goods /></el-icon></div>
              <div class="saved-info"><h3>{{ row.item?.title || '商品暂不可查看' }}</h3>
                <strong v-if="row.item">¥{{ row.item.price }}</strong><small v-else>{{ statusNames[row.status] || '不可用' }}</small>
                <small>收藏于 {{ displayTime(row.createdAt) }}</small>
              </div>
              <div class="saved-actions"><el-button v-if="row.status === 'LISTED' && row.item" plain @click="openItem(marketItem(row.item))">查看商品</el-button>
                <el-button text :disabled="busy" @click="toggleFavorite({ id: row.itemId })">移除收藏</el-button></div>
              <el-switch class="saved-alert" :model-value="row.priceAlerts" active-text="降价提醒" :disabled="busy || (!row.priceAlerts && !row.item)" @change="enabled => changePriceAlerts(row, enabled)" />
            </article>
          </div>
          <div v-else class="saved-empty"><p>还没有收藏商品</p><el-button @click="navigate('home')">去逛一逛</el-button></div>
        </div>
        <RestockSubscriptions v-if="canReadTrades" class="saved-subscriptions" :key="user.id" :editable="canStartTrade" :categories="categoryRows" @expired="reportError" />
      </section>

      <MemberReviews v-else-if="page === 'member'" :key="route.params.id" :member-id="route.params.id" @expired="reportError" />
      <TradeTodos v-else-if="page === 'todos'" :key="user.id" :can-publish="canStartTrade" @order="openTodoOrder" @edit="openEditItem" @item="openOwnItem" @expired="reportError" />
      <WantedBoard @chat="openConversation" v-else-if="page === 'wanted'" :key="user.id" :can-publish="canStartTrade" @expired="reportError" />
      <MarketEditor
        v-else-if="page === 'publish'"
        :user="user"
        :categories="categoryRows"
        :status-names="statusNames"
        :key="JSON.stringify([user?.id, publishEditId])"
        :edit-item-id="publishEditId"
        @profile="navigate('profile')"
      />
      <template v-else-if="page === 'messages' && user">
        <div class="order-tabs">
          <button :class="{ active: messageTab === 'notices' }" @click="messageTab = 'notices'">
            通知中心
            <i v-if="unreadNotices">{{ unreadNotices }}</i>
          </button>
          <button :class="{ active: messageTab === 'records' }" @click="messageTab = 'records'">交易与审核记录</button>
          <button v-if="canReadTrades" :class="{ active: messageTab === 'consultations' }" @click="messageTab = 'consultations'">交易私聊 <i v-if="unreadChats">{{ unreadChats }}</i></button>
        </div>
        <NotificationCenter v-if="messageTab === 'notices'" :key="user.id" :admin="user.role === 'ADMIN'"
                            @open-order="openNotifiedOrder" @open-item="openOwnItem" @changed="refreshMessageBadge" />
        <NoticeInbox v-else-if="messageTab === 'records'" :key="user.id" @open-order="openNotifiedOrder"
                     @supplement="id => router.push({ name: 'profile', query: { supplement: id } })" />
        <ConsultationInbox v-else @read="refreshMessageBadge" :can-publish="canStartTrade" @publish="navigate('publish')" @item="openOwnItem" :key="user.id" :user-id="user.id" :initial="initialConsultation" @expired="reportError" />
      </template>
      <template v-else-if="page === 'mine' && user">
        <SellerItems
          :key="user.id"
          :user="user"
          :status-names="statusNames"
          @open-item="openOwnItem"
          @open-order="openOwnOrder"
          @open-orders="navigate('orders')"
          @open-publish="navigate('publish')"
          @edit-item="openEditItem"
          @expired="reportError"
        />
      </template>
      <template v-else-if="page === 'orders'">
        <section class="orders-card">
          <div class="order-side" aria-label="订单身份">
            <button v-for="side in orderSides" :key="side.value" :aria-pressed="orderSide === side.value"
                    @click="orderSide = side.value; orderTab = 'all'">{{ side.label }}</button>
          </div>
          <div class="order-filter-bar">
            <label for="order-status">订单状态</label>
            <select id="order-status" v-model="orderTab">
              <option v-for="filter in orderFilters" :key="filter.value" :value="filter.value">
                {{ filter.label }}（{{ orderCounts[filter.value] || 0 }}）
              </option>
            </select>
            <el-button text :loading="orderLoading" @click="loadList('orders')">刷新订单</el-button>
          </div>
          <div v-if="orderLoading" class="empty-state">正在读取订单…</div>
          <div v-else-if="!filteredOrders.length && !listError" class="empty-state orders-empty">
            <div class="empty-icon">{{ orderEmpty.icon }}</div>
            <h3>{{ orderEmpty.title }}</h3>
            <p>{{ orderEmpty.text }}</p>
            <el-button type="primary" @click="navigate('home')">去逛一逛</el-button>
          </div>
          <article v-for="order in filteredOrders" :key="order.id" class="order-row">
            <ItemPhotos :id="order.itemId" :title="order.title" />
            <div class="order-main">
              <span>订单号 {{ order.id }}</span>
              <h3>{{ order.title }}</h3>
              <small>{{ order.date }} · {{ order.delivery }}</small>
              <small v-if="order.negotiationHint">{{ order.negotiationHint }}</small>
              <small v-else-if="order.status === 'PENDING_HANDOVER'">
                已确认的交付约定：{{ displayTime(order.agreedDeliveryTime) || '时间待定' }} ·
                {{ order.agreedDeliveryPlace || '地点待定' }}
              </small>
            </div>
            <strong>¥{{ order.amount.toLocaleString() }}</strong>
            <el-tag :type="order.statusType" effect="plain">{{ orderProgress(order) }}</el-tag>
            <el-button type="primary" plain @click="openOrderDetail(order)">查看详情</el-button>
            <el-button v-if="orderSide === 'buy' && isCompletedOrder(order)" text @click="findSimilar(order)">
              找同款
            </el-button>
          </article>
        </section>
      </template>

      <template v-else-if="page === 'profile'">
        <IdentityPanel :user="user" @updated="user = $event" />
        <MyGovernance :key="route.fullPath" :user="user" :requested-report="typeof route.query.supplement === 'string' ? route.query.supplement : ''"
                      @handled="router.replace({ name: 'profile' })" />
      </template>
      <template v-else-if="page === 'admin'">
        <section class="admin-page">
          <div v-if="canAudit" class="workbench-panel">
            <header class="workbench-heading">
              <div>
                <h2>商品审核</h2>
                <p>领取待审核商品，查看图片和发布信息后决定是否上架。</p>
              </div>
              <el-button :loading="auditLoading" @click="loadList('admin')">刷新队列</el-button>
            </header>
            <el-table v-loading="auditLoading" :data="auditRows" row-key="id" :empty-text="listError ? '审核队列读取失败' : '暂无待审核商品'">
              <el-table-column label="商品" min-width="280">
                <template #default="{ row }">
                  <div class="table-product">
                    <ItemPhotos :id="row.id" :title="row.title" :revision="row.version" preview />
                    <span>
                      <b>{{ row.title }}</b>
                      <small>{{ row.category }} · ¥{{ row.price }}</small>
                      <small>{{ conditions[row.itemCondition] || '成色未填写' }} · {{ deliveryMethods[row.deliveryMethod] || '交付方式未填写' }}</small>
                      <small>{{ row.description }}</small>
                      <ReviewComparison v-if="!row.claimedBy || row.claimedBy === user.id" :key="row.id + ':' + row.version" :item="row" :category-name="categoryName" />
                    </span>
                  </div>
                </template>
              </el-table-column>
              <el-table-column prop="created" label="提交时间" width="150" />
              <el-table-column label="状态" width="110">
                <template #default="{ row }">
                  <el-tag :type="row.status === '待审核' ? 'warning' : 'success'" effect="plain">
                    {{ row.status }}
                  </el-tag>
                </template>
              </el-table-column>
              <el-table-column label="操作" width="190">
                <template #default="{ row }">
                  <template v-if="row.claimedBy === user.id">
                    <el-button type="primary" link :disabled="busy" @click="audit(row, true)">
                      通过
                    </el-button>
                    <el-button type="danger" link :disabled="busy" @click="audit(row, false)">
                      驳回
                    </el-button>
                  </template>
                  <el-button v-else-if="!row.claimedBy" link :disabled="busy" @click="claim(row)">
                    领取审核
                  </el-button>
                  <span v-else class="muted">其他审核员已领取</span>
                </template>
              </el-table-column>
            </el-table>
          </div>
          <DisputeWorkbench v-if="user.role === 'ADMIN'" />
          <GovernanceWorkbench :user="user" />
        </section>
      </template>
    </main>

    <footer class="footer">
      <div class="content-width">
        <div>
          <span class="brand-mark small">拾</span>
          <b>拾光校园</b>
          <p>让闲置物品，在校园里继续发光。</p>
        </div>
        <FooterHelp @profile="navigate('profile')" />
        <small>© 2026 拾光校园 · 仅供校园教学演示</small>
      </div>
    </footer>

    <ReportDialog v-model="showReport" :item="reportItem" :user-id="user?.id" />

    <el-dialog v-model="showAuth" width="420px" class="auth-dialog" :show-close="false">
      <div class="auth-head">
        <span class="brand-mark">拾</span>
        <button @click="showAuth = false">
          <el-icon><Close /></el-icon>
        </button>
      </div>
      <h2>{{ authMode === 'login' ? '欢迎回到拾光' : '加入拾光校园' }}</h2>
      <p>
        {{
          authMode === 'login' ? '登录后，和同校同学放心交易' : '注册一个账号，开始你的校园闲置之旅'
        }}
      </p>
      <el-form label-position="top">
        <el-form-item label="学号">
          <el-input v-model="form.username" size="large" placeholder="请输入学号" />
        </el-form-item>
        <el-form-item v-if="authMode === 'register'" label="姓名">
          <el-input v-model="form.realName" maxlength="40" />
        </el-form-item>
        <el-form-item v-if="authMode === 'register'" label="学院">
          <el-input v-model="form.college" maxlength="80" />
        </el-form-item>
        <el-form-item label="密码">
          <el-input
            v-model="form.password"
            size="large"
            type="password"
            show-password
            :placeholder="authMode === 'register' ? '请输入 8～72 个字符的密码' : '请输入密码'"
          />
        </el-form-item>
        <el-button
          type="primary"
          size="large"
          class="submit-wide"
          :disabled="busy"
          @click="submitAuth"
        >
          {{ authMode === 'login' ? '登录' : '注册' }}
        </el-button>
      </el-form>
      <button class="switch-auth" @click="authMode = authMode === 'login' ? 'register' : 'login'">
        {{ authMode === 'login' ? '还没有账号？去注册' : '已有账号？去登录' }}
      </button>
    </el-dialog>

    <OrderAppointment v-if="buying && selectedItem && user" :key="user.id + selectedItem.id" :item="selectedItem" :user-id="user.id" :can-act="canStartTrade" @close="buying = false" @created="orderCreated" @expired="reportError" />
    <el-dialog :model-value="Boolean(negotiationId)" title="协商取消订单" class="negotiation-dialog"
      width="min(520px, calc(100vw - 24px))" align-center append-to-body
      @update:model-value="value => { if (!value) negotiationId = null }">
      <template #header="{ titleId }">
        <div class="negotiation-heading"><el-icon aria-hidden="true"><ChatDotRound /></el-icon>
          <h2 :id="titleId">协商取消订单</h2>
        </div>
      </template>
      <template v-if="negotiation">
        <div class="negotiation-summary">
          <div><strong>{{ negotiation.title }}</strong><span class="negotiation-status">{{ negotiation.handover ? '收货和退货已暂停' : '交付已暂停' }}</span></div>
          <p><span>{{ negotiation.terminationRequester === user.id ? '你的取消原因' : '对方的取消原因' }}</span>{{ negotiation.terminationReason }}</p>
        </div>
        <ConsultationInbox v-if="conversation" :key="conversation.id" :user-id="user.id" :initial="conversation" focused @expired="reportError" />
        <div v-else class="negotiation-loading">
          <template v-if="chatError"><el-alert :title="chatError" type="error" /><el-button @click="loadConversation(negotiationId)">重试</el-button></template>
          <span v-else>正在打开对话…</span>
        </div>
      </template>
      <template #footer><small>{{ negotiation?.terminationRequester === user?.id ? (negotiation?.handover ? '撤回申请后可继续确认收货或申请退货' : '撤回申请后可继续交付') : '同意申请后将取消订单' }}</small>
        <el-button text @click="openOwnOrder(negotiationId); negotiationId = null">处理订单 <el-icon><ArrowRight /></el-icon></el-button></template>
    </el-dialog>
    <el-dialog v-model="showOrderDetail" width="min(560px, 94vw)" class="order-dialog" title="订单详情" :close-on-click-modal="!orderSaving" :close-on-press-escape="!orderSaving" :show-close="!orderSaving" @close="closeOrderDetail">
      <el-alert v-if="orderError" :title="orderError" type="error" :closable="false" />
      <div v-else-if="orderLoading || !selectedOrder" class="muted">{{ orderLoading ? '正在读取订单…' : '未找到该订单' }}</div>
      <div v-if="!orderError && selectedOrder" v-show="!orderLoading" class="order-detail">
        <div class="order-detail-product">
          <ItemPhotos :id="selectedOrder.itemId" :title="selectedOrder.title" />
          <div>
            <span class="eyebrow">订单号 {{ selectedOrder.id }}</span>
            <h3>{{ selectedOrder.title }}</h3>
            <el-tag :type="selectedOrder.statusType" effect="plain">
              {{ selectedOrder.statusLabel }}
            </el-tag>
            <p v-if="selectedOrder.negotiationHint" class="negotiation-hint">{{ selectedOrder.negotiationHint }}</p>
          </div>
        </div>
        <dl class="order-detail-grid">
          <div>
            <dt>订单金额</dt>
            <dd class="order-amount">¥{{ selectedOrder.amount.toLocaleString() }}</dd>
          </div>
          <div>
            <dt>下单时间</dt>
            <dd>{{ selectedOrder.date }}</dd>
          </div>
          <div>
            <dt>交付方式</dt>
            <dd>{{ selectedOrder.delivery }}</dd>
          </div>
          <div>
            <dt>买家</dt>
            <dd><router-link class="member-link" :to="{ name: 'member', params: { id: selectedOrder.buyerId } }">{{ selectedOrder.buyer }} · 查看评价</router-link></dd>
          </div>
          <div>
            <dt>卖家</dt>
            <dd><router-link class="member-link" :to="{ name: 'member', params: { id: selectedOrder.sellerId } }">{{ selectedOrder.seller }} · 查看评价</router-link></dd>
          </div>
          <div>
            <dt>约定交付时间</dt>
            <dd>{{ displayTime(selectedOrder.agreedDeliveryTime) || '尚未约定' }}</dd>
          </div>
          <div>
            <dt>约定交付地点</dt>
            <dd>{{ selectedOrder.agreedDeliveryPlace || '尚未约定' }}</dd>
          </div>
          <div v-if="selectedOrder.remark">
            <dt>买家留言</dt>
            <dd>{{ selectedOrder.remark }}</dd>
          </div>
        </dl>
        <OrderActions :key="selectedOrder.id" :order="selectedOrder" :user-id="user.id" @negotiate="negotiationId = selectedOrder.id" @refresh="loadList('orders')" @busy="orderSaving = $event" @expired="reportError" />
        <section v-if="selectedOrder.tradeEvents?.length" class="order-trade-history" aria-label="订单操作记录">
          <h4>订单操作记录</h4>
          <ol>
            <li v-for="event in selectedOrder.tradeEvents" :key="event.id">
              <time :datetime="event.recordedAt">{{ eventTime(event.recordedAt) }}</time>
              <span>{{ eventTitle(event, selectedOrder) }}</span>
              <p v-if="event.detail && event.detail.trim() !== eventTitle(event, selectedOrder)">{{ event.detail }}</p>
            </li>
          </ol>
        </section>
      </div>
      <template #footer>
        <el-button :disabled="orderSaving" @click="closeOrderDetail">关闭</el-button>
        <el-button :disabled="orderSaving" :loading="orderLoading" @click="loadList('orders')">刷新订单</el-button>
      </template>
    </el-dialog>
  </div>
</template>
