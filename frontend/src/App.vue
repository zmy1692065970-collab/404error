<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, tokenKey } from './api/client'
import ItemPhotos from './components/ItemPhotos.vue'
import MarketEditor from './components/MarketEditor.vue'
import IdentityPanel from './components/IdentityPanel.vue'
import NoticeInbox from './components/NoticeInbox.vue'

const page = ref('home')
const query = ref('')
const activeCategory = ref('全部')
const sortBy = ref('最新发布')
const selectedItem = ref(null)
const showAuth = ref(false)
const authMode = ref('login')
const user = ref(null)
const isLoggedIn = computed(() => Boolean(user.value))
const canAudit = computed(() => user.value?.role === 'AUDITOR')
const busy = ref(false)

const categoryRows = ref([])
const categories = computed(() => ['全部', ...categoryRows.value.map((row) => row.name)])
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
  PENDING_HANDOVER: '待交付',
  COMPLETED: '已完成',
  CANCELLED: '已取消',
}
const listError = ref('')
let listRevision = 0
const loading = ref(false)
const marketError = ref('')
const favoriteIds = ref(new Set())
const items = ref([])
const orders = ref([])
const orderTab = ref('all')
const selectedOrder = ref(null)
const showOrderDetail = ref(false)
const auditRows = ref([])
const form = ref({
  username: '',
  password: '',
  realName: '',
  college: '',
})

const pageMeta = computed(
  () =>
    ({
      home: ['发现好物', '在校园里，遇见刚刚好的需要'],
      favorites: ['我的收藏', '喜欢的好物，先替你保管'],
      publish: ['发布闲置', '让物品继续流转，让校园更有温度'],
      messages: ['消息中心', '查看商品审核和学生认证的处理结果'],
      orders: ['我的订单', '每一次交接，都值得被认真记录'],
      profile: ['个人中心', '管理资料、认证与交易记录'],
      admin: ['审核工作台', '守护每一件在校园里流转的好物'],
    })[page.value] || ['拾光校园', '让闲置找到下一位主人'],
)

const filteredItems = computed(() => {
  const key = query.value.trim().toLowerCase()
  let result = items.value.filter(
    (item) => activeCategory.value === '全部' || item.category === activeCategory.value,
  )
  if (key)
    result = result.filter((item) =>
      `${item.title}${item.category}${item.location}`.toLowerCase().includes(key),
    )
  if (sortBy.value === '价格最低') result = [...result].sort((a, b) => a.price - b.price)
  if (sortBy.value === '价格最高') result = [...result].sort((a, b) => b.price - a.price)
  return result
})
const favoriteItems = computed(() => items.value.filter((item) => favoriteIds.value.has(item.id)))
const COMPLETED_STATUSES = ['已完成', '已交付']
const isCompletedOrder = (order) => COMPLETED_STATUSES.includes(order.status)
const pendingOrders = computed(() => orders.value.filter((order) => order.status === '待交付'))
const completedOrders = computed(() => orders.value.filter(isCompletedOrder))
const orderCounts = computed(() => ({
  all: orders.value.length,
  pending: pendingOrders.value.length,
  completed: completedOrders.value.length,
}))
const filteredOrders = computed(() => {
  if (orderTab.value === 'pending') return pendingOrders.value
  if (orderTab.value === 'completed') return completedOrders.value
  return orders.value
})
const orderEmpty = computed(() => {
  if (orderTab.value === 'completed')
    return { icon: '✓', title: '还没有已完成的订单', text: '完成一次面交后，订单会归档到这里' }
  if (orderTab.value === 'pending')
    return { icon: '⌕', title: '暂时没有待交付的订单', text: '去集市看看，挑一件喜欢的好物吧' }
  return { icon: '⌕', title: '还没有订单', text: '下单后可以在这里查看交付进度' }
})
const orderTip = computed(() => selectedOrder.value?.cancelReason || selectedOrder.value?.status)

function navigate(target) {
  if (
    ['orders', 'publish', 'admin', 'profile', 'messages', 'favorites'].includes(target) &&
    !requireLogin()
  )
    return
  if (target === 'admin' && !canAudit.value) return
  listError.value = ''
  listRevision++
  if (['orders', 'admin'].includes(target)) loadList(target)
  if (target === 'home') loadRemote()
  page.value = target
  selectedItem.value = null
  window.scrollTo({ top: 0, behavior: 'smooth' })
}

function resetFilters() {
  query.value = ''
  activeCategory.value = '全部'
}

function selectCategory(category) {
  activeCategory.value = category
  page.value = 'home'
}

function openItem(item) {
  selectedItem.value = item
  page.value = 'detail'
}

function openOrderDetail(order) {
  selectedOrder.value = order
  showOrderDetail.value = true
}

function openNotices() {
  showOrderDetail.value = false
  navigate('messages')
}

function buyAgain(order) {
  showOrderDetail.value = false
  const item = items.value.find((candidate) => candidate.id === order.itemId)
  if (item) {
    openItem(item)
    return
  }
  ElMessage.info('这件商品已下架，去逛逛其他好物吧')
  navigate('home')
}

async function loadFavorites() {
  const accountId = user.value?.id
  if (!accountId || user.value.role !== 'STUDENT' || user.value.verificationStatus !== 'VERIFIED') return
  try {
    const rows = await api.request('/me/favorites')
    if (user.value?.id === accountId) favoriteIds.value = new Set(rows.map((row) => row.itemId))
  } catch (error) {
    reportError(error)
  }
}

async function toggleFavorite(item) {
  if (!requireLogin() || busy.value) return
  busy.value = true
  try {
    const add = !favoriteIds.value.has(item.id)
    await api.favorite(item.id, add)
    if (add) favoriteIds.value.add(item.id)
    else favoriteIds.value.delete(item.id)
    ElMessage.success(add ? '已收藏' : '已取消收藏')
  } catch (error) {
    reportError(error)
  } finally {
    busy.value = false
  }
}

function requireLogin() {
  if (user.value) return true
  authMode.value = 'login'
  showAuth.value = true
  return false
}

function clearSession() {
  localStorage.removeItem(tokenKey)
  user.value = null
  favoriteIds.value = new Set()
  listRevision++
  orders.value = []
  auditRows.value = []

  selectedOrder.value = null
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
    localStorage.setItem(tokenKey, result.token)
    user.value = result.user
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

function orderRow(record) {
  return {
    ...record,
    title: record.itemTitle || '商品 ' + record.itemId,
    amount: Number(record.price),
    status: orderNames[record.status] || record.status,
    statusType: record.status === 'COMPLETED' ? 'success' : 'info',
    buyer: record.buyerId === user.value?.id ? '我' : record.buyerId,
    date: record.createdAt?.replace('T', ' ').slice(0, 16),
  }
}
// 切换页面或账号后，较早请求的响应可能最后返回。用版本号避免旧结果覆盖当前列表。
async function loadList(target) {
  const revision = ++listRevision
  listError.value = ''
  try {
    if (target === 'orders') {
      const rows = await api.listOrders()
      if (revision === listRevision) orders.value = rows.map(orderRow)
    } else if (target === 'admin') {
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
      listError.value = error.message
      reportError(error)
    }
  }
}

async function submitOrder(item) {
  if (!requireLogin() || busy.value) return
  busy.value = true
  try {
    // 使用服务端订单号和状态；请求失败时保留商品详情，供买家查看错误。
    const order = await api.createOrder(item.id)
    orders.value = [orderRow(order), ...orders.value.filter((row) => row.id !== order.id)]
    items.value = items.value.filter((row) => row.id !== item.id)
    orderTab.value = 'all'
    navigate('orders')
    ElMessage.success('下单成功，等待卖家确认')
  } catch (error) {
    reportError(error)
  } finally {
    busy.value = false
  }
}

async function claim(row) {
  if (busy.value) return
  busy.value = true
  try {
    await api.request('/review-queue/' + row.id + '/claim', { method: 'PUT' })
    await loadList('admin')
  } catch (error) {
    reportError(error)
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
        inputValidator: (value) => Boolean(value?.trim()) || '请填写驳回原因',
      })
      reason = input.value.trim()
    }
    await api.approveItem(row.id, approved, reason)
    await loadList('admin')
    ElMessage.success(approved ? '已通过审核' : '已驳回商品')
  } catch (error) {
    if (error instanceof Error) reportError(error)
  } finally {
    busy.value = false
  }
}

function categoryName(id) {
  return categoryRows.value.find((row) => row.id === id)?.name || id
}

async function loadRemote() {
  loading.value = true
  try {
    const data = await api.listItems()
    if (Array.isArray(data)) {
      items.value = data.map((item) => ({
        id: item.id,
        title: item.title,
        description: item.description,
        price: Number(item.price),
        category: categoryName(item.categoryId),
        location: '校内待约定',
        seller: '校园用户',
        sellerSchool: '校园卖家',
        condition: item.itemCondition || 'LIKE_NEW',
        views: item.viewCount || 0,
        favorite: false,
        tags: [],

        posted: item.createdAt ? new Date(item.createdAt).toLocaleDateString('zh-CN') : '刚刚',
      }))
      marketError.value = ''
    }
  } catch (error) {
    marketError.value = error.message
    items.value = []
  } finally {
    loading.value = false
  }
}
// 刷新页面时由后端验证已有令牌，再恢复账号菜单和权限。
onMounted(async () => {
  if (localStorage.getItem(tokenKey)) {
    try {
      user.value = await api.me()
      await loadFavorites()
    } catch (error) {
      if ([401, 403, 404].includes(error.status)) clearSession()
      else ElMessage.error(error.message)
    }
  }
  try {
    categoryRows.value = await api.categories()
  } catch (error) {
    ElMessage.error(error.message)
  }
  await loadRemote()
})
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
          <button :class="{ active: page === 'publish' }" @click="navigate('publish')">
            发布闲置
          </button>
          <button :class="{ active: page === 'orders' }" @click="navigate('orders')">
            我的订单
          </button>
        </nav>
        <div class="top-actions">
          <button class="icon-button" title="消息" @click="navigate('messages')">
            <el-icon><Bell /></el-icon>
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
                <el-dropdown-item @click="navigate('favorites')">我的收藏</el-dropdown-item>
                <el-dropdown-item v-if="canAudit" @click="navigate('admin')">
                  审核工作台
                </el-dropdown-item>
                <el-dropdown-item divided @click="logout">退出登录</el-dropdown-item>
              </el-dropdown-menu>
            </template>
          </el-dropdown>
        </div>
      </div>
    </header>

    <div v-if="page !== 'home' && page !== 'detail'" class="page-heading">
      <div class="content-width">
        <div>
          <span class="eyebrow">拾光 · {{ page === 'admin' ? '管理端' : '个人空间' }}</span>
          <h1>{{ pageMeta[0] }}</h1>
          <p>{{ pageMeta[1] }}</p>
        </div>
      </div>
    </div>

    <main class="content-width" :class="{ 'home-main': page === 'home' }">
      <el-alert v-if="listError" :title="listError" type="error" :closable="false">
        <el-button @click="loadList(page)">重试</el-button>
      </el-alert>
      <template v-if="page === 'home'">
        <section class="hero">
          <div class="hero-copy">
            <span class="eyebrow">CAMPUS MARKETPLACE · 2026</span>
            <h1>
              让闲置物品
              <br />
              <em>遇见对的人。</em>
            </h1>
            <p>同校交易，面对面交付。把用不到的好东西，留给真正需要它的人。</p>
            <div class="hero-search">
              <el-icon><Search /></el-icon>
              <input
                v-model="query"
                placeholder="搜索商品、教材、生活用品…"
                @keyup.enter="loadRemote"
              />
              <button @click="loadRemote">搜索</button>
            </div>
            <div class="quick-search">
              <span>大家都在搜：</span>
              <button
                v-for="key in ['考研资料', '宿舍好物', '数码电子']"
                :key="key"
                @click="query = key"
              >
                {{ key }}
              </button>
            </div>
          </div>
        </section>
        <section class="market-layout">
          <aside class="category-panel">
            <div class="panel-label">发现好物</div>
            <button
              v-for="category in categories"
              :key="category"
              :class="{ selected: activeCategory === category }"
              @click="selectCategory(category)"
            >
              <span class="cat-icon">{{ category === '全部' ? '✦' : category.slice(0, 1) }}</span>
              {{ category }}
              <el-icon v-if="activeCategory === category"><ArrowRight /></el-icon>
            </button>
            <div class="aside-card">
              <span>想让闲置变现？</span>
              <b>发布一件商品</b>
              <button @click="navigate('publish')">
                开始发布
                <el-icon><ArrowRight /></el-icon>
              </button>
            </div>
          </aside>
          <section class="listing">
            <div class="section-toolbar">
              <div>
                <span class="eyebrow">
                  {{ activeCategory === '全部' ? '校园新鲜货' : activeCategory }}
                </span>
                <h2>
                  {{ query ? `“${query}”的搜索结果` : '刚刚上新' }}
                  <small>{{ filteredItems.length }} 件</small>
                </h2>
              </div>
              <el-select v-model="sortBy" size="large" class="sort-select">
                <el-option label="最新发布" value="最新发布" />
                <el-option label="价格最低" value="价格最低" />
                <el-option label="价格最高" value="价格最高" />
              </el-select>
            </div>
            <div v-if="marketError" class="empty-state">
              {{ marketError }}
              <el-button @click="loadRemote">重试</el-button>
            </div>
            <div v-else-if="loading" class="empty-state">正在寻找好物…</div>
            <div v-else-if="!filteredItems.length" class="empty-state">
              <div class="empty-icon">⌕</div>
              <h3>暂时没有找到相关商品</h3>
              <p>换个关键词，或看看其他分类吧</p>
              <el-button @click="resetFilters">查看全部</el-button>
            </div>
            <div v-else class="item-grid">
              <article
                v-for="item in filteredItems"
                :key="item.id"
                class="item-card"
                @click="openItem(item)"
              >
                <div class="item-image">
                  <ItemPhotos :id="item.id" :title="item.title" />
                  <span class="condition">{{ item.condition }}</span>
                  <button
                    class="heart"
                    :class="{ liked: favoriteIds.has(item.id) }"
                    @click.stop="toggleFavorite(item)"
                  >
                    <el-icon>
                      <StarFilled v-if="favoriteIds.has(item.id)" />
                      <Star v-else />
                    </el-icon>
                  </button>
                </div>
                <div class="item-body">
                  <div class="item-category">{{ item.category }} · {{ item.location }}</div>
                  <h3>{{ item.title }}</h3>
                  <div class="item-footer">
                    <strong>¥{{ item.price.toLocaleString() }}</strong>
                    <span>{{ item.posted }}</span>
                  </div>
                  <div class="seller-line">
                    <span class="mini-avatar">{{ item.seller.slice(0, 1) }}</span>
                    {{ item.seller }}
                  </div>
                </div>
              </article>
            </div>
          </section>
        </section>
      </template>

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
                <span v-for="tag in selectedItem.tags" :key="tag">{{ tag }}</span>
              </div>
              <div class="seller-card">
                <span class="avatar large">{{ selectedItem.seller.slice(0, 1) }}</span>
                <div>
                  <b>{{ selectedItem.seller }}</b>
                  <small>{{ selectedItem.sellerSchool }}</small>
                </div>
                <el-button text @click="navigate('messages')">
                  查看审核通知
                  <el-icon><ArrowRight /></el-icon>
                </el-button>
              </div>
              <div class="detail-actions">
                <el-button size="large" @click="toggleFavorite(selectedItem)">
                  <el-icon>
                    <StarFilled v-if="favoriteIds.has(selectedItem?.id)" />
                    <Star v-else />
                  </el-icon>
                  {{ favoriteIds.has(selectedItem?.id) ? '已收藏' : '收藏' }}
                </el-button>
                <el-button
                  type="primary"
                  size="large"
                  :disabled="busy"
                  @click="submitOrder(selectedItem)"
                >
                  我想要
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

      <template v-else-if="page === 'favorites'">
        <div v-if="favoriteItems.length" class="item-grid favorites-grid">
          <article
            v-for="item in favoriteItems"
            :key="item.id"
            class="item-card"
            @click="openItem(item)"
          >
            <div class="item-image">
              <ItemPhotos :id="item.id" :title="item.title" />
              <span class="condition">{{ item.condition }}</span>
              <button class="heart liked" @click.stop="toggleFavorite(item)">
                <el-icon><StarFilled /></el-icon>
              </button>
            </div>
            <div class="item-body">
              <div class="item-category">{{ item.category }} · {{ item.location }}</div>
              <h3>{{ item.title }}</h3>
              <div class="item-footer">
                <strong>¥{{ item.price.toLocaleString() }}</strong>
              </div>
            </div>
          </article>
        </div>
        <div v-else class="empty-state">
          <div class="empty-icon">♡</div>
          <h3>还没有收藏商品</h3>
          <p>遇到喜欢的商品，点一下星标就能在这里找到</p>
          <el-button type="primary" @click="navigate('home')">去逛一逛</el-button>
        </div>
      </template>

      <MarketEditor
        v-else-if="page === 'publish'"
        :user="user"
        :categories="categoryRows"
        :status-names="statusNames"
        @profile="navigate('profile')"
      />
      <NoticeInbox v-else-if="page === 'messages'" />
      <template v-else-if="page === 'orders'">
        <section class="orders-card">
          <div class="order-tabs">
            <button :class="{ active: orderTab === 'all' }" @click="orderTab = 'all'">
              全部订单
              <i>{{ orderCounts.all }}</i>
            </button>
            <button :class="{ active: orderTab === 'pending' }" @click="orderTab = 'pending'">
              待交付
              <i>{{ orderCounts.pending }}</i>
            </button>
            <button :class="{ active: orderTab === 'completed' }" @click="orderTab = 'completed'">
              已完成
              <i>{{ orderCounts.completed }}</i>
            </button>
          </div>
          <div v-if="!filteredOrders.length && !listError" class="empty-state orders-empty">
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
              <small>{{ order.date }} · 线下面交</small>
            </div>
            <strong>¥{{ order.amount.toLocaleString() }}</strong>
            <el-tag :type="order.statusType" effect="plain">{{ order.status }}</el-tag>
            <el-button type="primary" plain @click="openOrderDetail(order)">查看详情</el-button>
            <el-button v-if="isCompletedOrder(order)" text @click="buyAgain(order)">
              再次购买
            </el-button>
          </article>
        </section>
      </template>

      <IdentityPanel v-else-if="page === 'profile'" :user="user" @updated="user = $event" />
      <template v-else-if="page === 'admin'">
        <section class="admin-page">
          <div class="form-card audit-card">
            <div class="split-title">
              <div>
                <span class="eyebrow">MODERATION QUEUE</span>
                <h2>商品审核</h2>
              </div>
              <el-button @click="loadList('admin')">刷新队列</el-button>
            </div>
            <el-table :data="auditRows" style="width: 100%">
              <el-table-column label="商品" min-width="280">
                <template #default="{ row }">
                  <div class="table-product">
                    <ItemPhotos :id="row.id" :title="row.title" gallery />
                    <span>
                      <b>{{ row.title }}</b>
                      <small>{{ row.category }} · ¥{{ row.price }}</small>
                      <small>{{ row.description }}</small>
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
        <div class="footer-links">
          <span>关于拾光</span>
          <span>交易须知</span>
          <span>安全中心</span>
          <span>联系管理员</span>
        </div>
        <small>© 2026 拾光校园 · 仅供校园教学演示</small>
      </div>
    </footer>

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

    <el-dialog v-model="showOrderDetail" width="520px" class="order-dialog" title="订单详情">
      <div v-if="selectedOrder" class="order-detail">
        <div class="order-detail-product">
          <ItemPhotos :id="selectedOrder.itemId" :title="selectedOrder.title" />
          <div>
            <span class="eyebrow">订单号 {{ selectedOrder.id }}</span>
            <h3>{{ selectedOrder.title }}</h3>
            <el-tag :type="selectedOrder.statusType" effect="plain">
              {{ selectedOrder.status }}
            </el-tag>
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
            <dd>线下面交</dd>
          </div>
          <div>
            <dt>买家</dt>
            <dd>{{ selectedOrder.buyer }}</dd>
          </div>
        </dl>
        <p class="order-detail-tip">
          <el-icon><CircleCheck /></el-icon>
          <span>{{ orderTip }}</span>
        </p>
      </div>
      <template #footer>
        <el-button @click="showOrderDetail = false">关闭</el-button>
        <el-button
          v-if="selectedOrder && selectedOrder.status === '待交付'"
          type="primary"
          @click="openNotices"
        >
          查看审核通知
        </el-button>
        <el-button
          v-else-if="selectedOrder && isCompletedOrder(selectedOrder)"
          type="primary"
          @click="buyAgain(selectedOrder)"
        >
          再次购买
        </el-button>
      </template>
    </el-dialog>
  </div>
</template>
