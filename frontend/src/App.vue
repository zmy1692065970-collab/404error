<script setup>
import { computed, nextTick, onMounted, ref } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { api, tokenKey } from './api/client'
import { categories, demoAudit, demoItems, demoMessages, demoOrders } from './data/demo'
// S5：通知中心视图（独立组件，页面内容全部来自真实接口）
import NotificationCenter from './views/NotificationCenter.vue'

const page = ref('home')
const query = ref('')
const activeCategory = ref('全部')
const sortBy = ref('最新发布')
const selectedItem = ref(null)
const showAuth = ref(false)
const authMode = ref('login')
const isLoggedIn = ref(Boolean(localStorage.getItem(tokenKey)))
const loading = ref(false)
const apiOnline = ref(false)
const favoriteIds = ref(new Set(demoItems.filter((item) => item.favorite).map((item) => item.id)))
const items = ref([...demoItems])
const messages = ref([...demoMessages])
const activeConversationId = ref(demoMessages[0]?.id ?? null)
const chatBody = ref(null)
const orders = ref([...demoOrders])
const orderTab = ref('all')
const selectedOrder = ref(null)
const showOrderDetail = ref(false)
const auditRows = ref([...demoAudit])
const form = ref({ username: '', password: '', phone: '', title: '', category: '数码电子', price: '', originalPrice: '', condition: '9成新', location: '', description: '' })

const pageMeta = computed(() => ({
    home: ['发现好物', '在校园里，遇见刚刚好的需要'],
    favorites: ['我的收藏', '喜欢的好物，先替你保管'],
    publish: ['发布闲置', '让物品继续流转，让校园更有温度'],
    messages: ['消息中心', '和同校同学放心沟通'],
    orders: ['我的订单', '每一次交接，都值得被认真记录'],
    notifications: ['通知中心', '交易与审核进展，都会在这里留一条记录'],
    profile: ['个人中心', '管理资料、认证与交易记录'],
    admin: ['审核工作台', '守护每一件在校园里流转的好物']
}[page.value] || ['拾光校园', '让闲置找到下一位主人']))

const filteredItems = computed(() => {
    const key = query.value.trim().toLowerCase()
    let result = items.value.filter((item) => activeCategory.value === '全部' || item.category === activeCategory.value)
    if (key) result = result.filter((item) => `${item.title}${item.category}${item.location}`.toLowerCase().includes(key))
    if (sortBy.value === '价格最低') result = [...result].sort((a, b) => a.price - b.price)
    if (sortBy.value === '价格最高') result = [...result].sort((a, b) => b.price - a.price)
    return result
})
const favoriteItems = computed(() => items.value.filter((item) => favoriteIds.value.has(item.id)))
const unreadCount = computed(() => messages.value.reduce((total, item) => total + item.unread, 0))
const activeConversation = computed(() => messages.value.find((conversation) => conversation.id === activeConversationId.value) || messages.value[0] || null)
const activeMessages = computed(() => activeConversation.value?.messages || [])
const chatDraft = computed(
{
    get: () => activeConversation.value?.draft || '',
    set: (value) =>
    {
        if (activeConversation.value)
            activeConversation.value.draft = value
    }
})

const COMPLETED_STATUSES = ['已完成', '已交付']
const isCompletedOrder = (order) => COMPLETED_STATUSES.includes(order.status)
const pendingOrders = computed(() => orders.value.filter((order) => order.status === '待交付'))
const completedOrders = computed(() => orders.value.filter(isCompletedOrder))
const orderCounts = computed(() => ({ all: orders.value.length, pending: pendingOrders.value.length, completed: completedOrders.value.length }))
const filteredOrders = computed(() =>
{
    if (orderTab.value === 'pending')
        return pendingOrders.value
    if (orderTab.value === 'completed')
        return completedOrders.value
    return orders.value
})
const orderEmpty = computed(() =>
{
      if (orderTab.value === 'completed')
          return { icon: '✓', title: '还没有已完成的订单', text: '完成一次面交后，订单会归档到这里' }
      if (orderTab.value === 'pending')
          return { icon: '⌕', title: '暂时没有待交付的订单', text: '去集市看看，挑一件喜欢的好物吧' }
      return { icon: '⌕', title: '还没有订单', text: '下单后可以在这里查看交付进度' }
})
const orderTip = computed(() => selectedOrder.value?.status === '待交付' ? '请与卖家确认交付时间和地点，当面验货无误后再完成交接。' : '该订单已完成交付，感谢你让闲置在校园里继续流转。')

function navigate(target)
{
    page.value = target
    selectedItem.value = null
    window.scrollTo({ top: 0, behavior: 'smooth' })
    if (target === 'messages')
    {
        if (activeConversation.value)
            activeConversation.value.unread = 0
        nextTick(scrollChatToBottom)
    }
}
function selectCategory(category)
{
    activeCategory.value = category;
    page.value = 'home'
}
function openItem(item)
{
    selectedItem.value = item;
    page.value = 'detail'
}
function scrollChatToBottom()
{
    const body = chatBody.value
    if (body)
        body.scrollTop = body.scrollHeight
}
function selectConversation(conversation)
{
    activeConversationId.value = conversation.id
    conversation.unread = 0
    nextTick(scrollChatToBottom)
}
function currentClock()
{
    const now = new Date()
    return `${String(now.getHours()).padStart(2, '0')}:${String(now.getMinutes()).padStart(2, '0')}`
}
function sendMessage()
{
    const text = chatDraft.value.trim()
    const conversation = activeConversation.value
    if (!text || !conversation)
        return
    if (!Array.isArray(conversation.messages))
        conversation.messages = []
    const clock = currentClock()
    conversation.messages.push({ id: `${conversation.id}-${Date.now()}`, from: 'me', text, time: `今天 ${clock}` })
    conversation.preview = text
    conversation.time = clock
    chatDraft.value = ''
    nextTick(scrollChatToBottom)
}
function handleChatEnter(event)
{
    if (event.isComposing)
        return
    sendMessage()
}
function openOrderDetail(order)
{
    selectedOrder.value = order;
    showOrderDetail.value = true
}
function contactSeller()
{
    showOrderDetail.value = false;
    navigate('messages')
}
function buyAgain(order)
{
    showOrderDetail.value = false
    const item = items.value.find((candidate) => candidate.title === order.title)
    if (item)
    {
        openItem(item);
        return
    }
    ElMessage.info('这件商品已下架，去逛逛其他好物吧')
    navigate('home')
}
function toggleFavorite(item)
{
    const next = new Set(favoriteIds.value)
    if (next.has(item.id))
    {
        next.delete(item.id);
        ElMessage.success('已取消收藏')
    }
    else
    {
        next.add(item.id);
        ElMessage.success('已收藏，之后可以在「我的收藏」找到')
    }
    favoriteIds.value = next
    api.favorite(item.id, next.has(item.id)).catch(() => {})
}
async function submitOrder(item)
{
    if (!isLoggedIn.value)
    {
        authMode.value = 'login';
        showAuth.value = true; return
    }
    try
    {
        await api.createOrder(item.id)
    }
    catch
    {
        /* demo fallback */
    }
    orders.value.unshift({ id: `SG${Date.now()}`, title: item.title, amount: item.price, status: '待交付', statusType: 'warning', buyer: '我', date: new Date().toISOString().slice(0, 10), image: item.image })
    ElMessage.success('下单成功，请与卖家确认交付时间')
    orderTab.value = 'all'
    navigate('orders')
}
async function submitAuth()
{
    if (!form.value.username || !form.value.password)
        return ElMessage.warning('请填写账号和密码')
    try
    {
        const result = authMode.value === 'login' ? await api.login({ username: form.value.username, password: form.value.password }) : await api.register({ username: form.value.username, password: form.value.password, phone: form.value.phone })
        if (result?.token)
            localStorage.setItem(tokenKey, result.token)
        apiOnline.value = true
    }
    catch
    {
        localStorage.setItem(tokenKey, 'demo-token');
        ElMessage.info('当前为演示模式，已为你创建本地登录状态')
    }
    isLoggedIn.value = true;
    showAuth.value = false;
    ElMessage.success(authMode.value === 'login' ? '欢迎回来' : '注册成功，欢迎加入拾光校园')
}
async function submitPublish()
{
    if (!form.value.title || !form.value.price || !form.value.description)
        return ElMessage.warning('请至少填写标题、价格和描述')
    try
    {
        await api.createItem({ ...form.value }) }
    catch
    {
        /* demo fallback */
    }
    const newItem = { ...form.value, id: Date.now(), price: Number(form.value.price), originalPrice: Number(form.value.originalPrice || form.value.price), views: 0, seller: '我', sellerSchool: '已认证学生', location: form.value.location || '待约定', posted: '刚刚', tags: ['待审核'], image: demoItems[0].image }
    items.value.unshift(newItem);
    form.value = { ...form.value, title: '', price: '', originalPrice: '', location: '', description: '' }
    ElMessage.success('发布成功，审核通过后会在集市展示');
    navigate('home')
}
function logout()
{
    localStorage.removeItem(tokenKey);
    isLoggedIn.value = false;
    ElMessage.success('已退出登录');
    navigate('home')
}
async function audit(row, approved)
{
    try
    {
        await api.approveItem(row.id, approved)
    }
    catch
    {
        /* demo fallback */
    }
    row.status = approved ? '已通过' : '已驳回';
    ElMessage.success(approved ? '已通过审核' : '已驳回商品')
}
async function loadRemote()
{
    try
    {
        const data = await api.listItems();
        if (Array.isArray(data))
        {
            items.value = data.map((item) => ({ id: item.id, title: item.title, description: item.description, price: Number(item.price), originalPrice: Number(item.price), category: item.categoryId || '其他', location: '校内待约定', seller: '校园用户', sellerSchool: '已认证学生', condition: item.itemCondition || 'LIKE_NEW', views: item.viewCount || 0, favorite: false, tags: [], image: demoItems[0].image, posted: item.createdAt ? new Date(item.createdAt).toLocaleDateString('zh-CN') : '刚刚' }));
            apiOnline.value = true
        }
    }
    catch
    {
        apiOnline.value = false
    }
}
onMounted(loadRemote)
</script>

<template>
    <div class="app-shell">
        <header class="topbar">
            <div class="topbar-inner">
                <button class="brand" @click="navigate('home')"><span class="brand-mark">拾</span><span><b>拾光校园</b><small>校园二手集市</small></span></button>
                <nav class="main-nav">
                    <button :class="{ active: page === 'home' || page === 'detail' }" @click="navigate('home')">逛一逛</button>
                    <button :class="{ active: page === 'publish' }" @click="navigate('publish')">发布闲置</button>
                    <button :class="{ active: page === 'orders' }" @click="navigate('orders')">我的订单</button>
                    <button :class="{ active: page === 'notifications' }" @click="navigate('notifications')">通知</button>
                </nav>
                <div class="top-actions">
                    <button class="icon-button" title="消息" @click="navigate('messages')"><el-icon><Bell /></el-icon><i v-if="unreadCount" class="unread-badge">{{ unreadCount }}</i></button>
                    <el-button v-if="!isLoggedIn" class="login-btn" @click="authMode = 'login'; showAuth = true">登录 / 注册</el-button>
                    <el-dropdown v-else trigger="click">
                        <button class="user-chip"><span class="avatar">Z</span><span class="user-name">周同学</span><el-icon><ArrowDown /></el-icon></button>
                        <template #dropdown><el-dropdown-menu><el-dropdown-item @click="navigate('profile')">个人中心</el-dropdown-item><el-dropdown-item @click="navigate('favorites')">我的收藏</el-dropdown-item><el-dropdown-item @click="navigate('admin')">审核工作台</el-dropdown-item><el-dropdown-item divided @click="logout">退出登录</el-dropdown-item></el-dropdown-menu></template>
                    </el-dropdown>
                </div>
            </div>
        </header>

        <div v-if="page !== 'home' && page !== 'detail'" class="page-heading"><div class="content-width"><div><span class="eyebrow">拾光 · {{ page === 'admin' ? '管理端' : '个人空间' }}</span><h1>{{ pageMeta[0] }}</h1><p>{{ pageMeta[1] }}</p></div><el-button v-if="page === 'publish'" type="primary" size="large" @click="submitPublish"><el-icon><Check /></el-icon>提交发布</el-button></div></div>

        <main class="content-width" :class="{ 'home-main': page === 'home' }">
            <template v-if="page === 'home'">
                <section class="hero"><div class="hero-copy"><span class="eyebrow">CAMPUS MARKETPLACE · 2026</span><h1>让闲置物品<br /><em>遇见对的人。</em></h1><p>同校交易，面对面交付。把用不到的好东西，留给真正需要它的人。</p><div class="hero-search"><el-icon><Search /></el-icon><input v-model="query" placeholder="搜索商品、教材、生活用品…" @keyup.enter="loadRemote" /><button @click="loadRemote">搜索</button></div><div class="quick-search"><span>大家都在搜：</span><button v-for="key in ['考研资料', '宿舍好物', '数码电子']" :key="key" @click="query = key">{{ key }}</button></div></div><div class="hero-note"><span class="note-dot"></span><b>本周已有 328 件闲置<br />在校园里重新流转</b><small>每一次认真描述，都让交易更轻松</small></div></section>
                <section class="market-layout"><aside class="category-panel"><div class="panel-label">发现好物</div><button v-for="category in categories" :key="category" :class="{ selected: activeCategory === category }" @click="selectCategory(category)"><span class="cat-icon">{{ category === '全部' ? '✦' : category.slice(0, 1) }}</span>{{ category }}<el-icon v-if="activeCategory === category"><ArrowRight /></el-icon></button><div class="aside-card"><span>想让闲置变现？</span><b>发布一件商品</b><button @click="navigate('publish')">开始发布 <el-icon><ArrowRight /></el-icon></button></div></aside><section class="listing"><div class="section-toolbar"><div><span class="eyebrow">{{ activeCategory === '全部' ? '校园新鲜货' : activeCategory }}</span><h2>{{ query ? `“${query}”的搜索结果` : '刚刚上新' }} <small>{{ filteredItems.length }} 件</small></h2></div><el-select v-model="sortBy" size="large" class="sort-select"><el-option label="最新发布" value="最新发布" /><el-option label="价格最低" value="价格最低" /><el-option label="价格最高" value="价格最高" /></el-select></div><div v-if="loading" class="empty-state">正在寻找好物…</div><div v-else-if="!filteredItems.length" class="empty-state"><div class="empty-icon">⌕</div><h3>暂时没有找到相关商品</h3><p>换个关键词，或看看其他分类吧</p><el-button @click="query = ''; activeCategory = '全部'">查看全部</el-button></div><div v-else class="item-grid"><article v-for="item in filteredItems" :key="item.id" class="item-card" @click="openItem(item)"><div class="item-image"><img :src="item.image" :alt="item.title" loading="lazy" /><span class="condition">{{ item.condition }}</span><button class="heart" :class="{ liked: favoriteIds.has(item.id) }" @click.stop="toggleFavorite(item)"><el-icon><StarFilled v-if="favoriteIds.has(item.id)" /><Star v-else /></el-icon></button></div><div class="item-body"><div class="item-category">{{ item.category }} · {{ item.location }}</div><h3>{{ item.title }}</h3><div class="item-footer"><strong>¥{{ item.price.toLocaleString() }}</strong><del>¥{{ item.originalPrice.toLocaleString() }}</del><span>{{ item.posted }}</span></div><div class="seller-line"><span class="mini-avatar">{{ item.seller.slice(0, 1) }}</span>{{ item.seller }}<span class="verified">✓ 已认证</span></div></div></article></div></section></section>
            </template>

            <template v-else-if="page === 'detail' && selectedItem"><div class="detail-page"><button class="back-link" @click="navigate('home')"><el-icon><ArrowLeft /></el-icon>返回商品列表</button><div class="detail-layout"><div class="detail-photo"><img :src="selectedItem.image" :alt="selectedItem.title" /></div><div class="detail-info"><span class="eyebrow">{{ selectedItem.category }} · {{ selectedItem.condition }}</span><h1>{{ selectedItem.title }}</h1><div class="detail-price">¥{{ selectedItem.price.toLocaleString() }} <del>¥{{ selectedItem.originalPrice.toLocaleString() }}</del></div><p class="detail-desc">{{ selectedItem.description }}</p><div class="detail-tags"><span v-for="tag in selectedItem.tags" :key="tag">{{ tag }}</span></div><div class="seller-card"><span class="avatar large">{{ selectedItem.seller.slice(0, 1) }}</span><div><b>{{ selectedItem.seller }} <span class="verified">✓ 已认证</span></b><small>{{ selectedItem.sellerSchool }} · 信用良好</small></div><el-button text @click="navigate('messages')">联系卖家 <el-icon><ArrowRight /></el-icon></el-button></div><div class="detail-actions"><el-button size="large" @click="toggleFavorite(selectedItem)"><el-icon><StarFilled v-if="favoriteIds.has(selectedItem.id)" /><Star v-else /></el-icon>{{ favoriteIds.has(selectedItem.id) ? '已收藏' : '收藏' }}</el-button><el-button type="primary" size="large" @click="submitOrder(selectedItem)">我想要</el-button></div><p class="safe-note"><el-icon><CircleCheck /></el-icon> 建议在校内公共区域当面验货，确认无误后再完成交付；确认对方身份前，不要提前转账或支付定金</p></div></div></div></template>

            <template v-else-if="page === 'favorites'"><div v-if="favoriteItems.length" class="item-grid favorites-grid"><article v-for="item in favoriteItems" :key="item.id" class="item-card" @click="openItem(item)"><div class="item-image"><img :src="item.image" :alt="item.title" /><span class="condition">{{ item.condition }}</span><button class="heart liked" @click.stop="toggleFavorite(item)"><el-icon><StarFilled /></el-icon></button></div><div class="item-body"><div class="item-category">{{ item.category }} · {{ item.location }}</div><h3>{{ item.title }}</h3><div class="item-footer"><strong>¥{{ item.price.toLocaleString() }}</strong><del>¥{{ item.originalPrice.toLocaleString() }}</del></div></div></article></div><div v-else class="empty-state"><div class="empty-icon">♡</div><h3>还没有收藏商品</h3><p>遇到喜欢的商品，点一下星标就能在这里找到</p><el-button type="primary" @click="navigate('home')">去逛一逛</el-button></div></template>

            <template v-else-if="page === 'publish'"><section class="form-card publish-card"><div class="form-intro"><span class="eyebrow">SELL SOMETHING</span><h2>把闲置交给下一位同学</h2><p>真实描述、合理定价，能让你的商品更快找到新主人。</p><div class="publish-tips"><div><b>01</b><span>拍清晰的实物照片</span></div><div><b>02</b><span>写明新旧程度与瑕疵</span></div><div><b>03</b><span>约定校内安全交付点</span></div></div></div><el-form label-position="top" class="publish-form"><el-form-item label="商品名称"><el-input v-model="form.title" placeholder="例如：iPad Air 5 64G 紫色" size="large" maxlength="40" show-word-limit /></el-form-item><div class="form-row"><el-form-item label="分类"><el-select v-model="form.category" size="large"><el-option v-for="category in categories.slice(1)" :key="category" :label="category" :value="category" /></el-select></el-form-item><el-form-item label="成色"><el-select v-model="form.condition" size="large"><el-option label="全新" value="全新" /><el-option label="9成新" value="9成新" /><el-option label="8成新" value="8成新" /><el-option label="有明显使用痕迹" value="有明显使用痕迹" /></el-select></el-form-item></div><div class="form-row"><el-form-item label="转让价（元）"><el-input v-model="form.price" size="large" placeholder="0.00"><template #prefix>¥</template></el-input></el-form-item><el-form-item label="原价（元）"><el-input v-model="form.originalPrice" size="large" placeholder="选填"><template #prefix>¥</template></el-input></el-form-item></div><el-form-item label="交付地点"><el-input v-model="form.location" size="large" placeholder="例如：东校区图书馆一楼" /></el-form-item><el-form-item label="商品描述"><el-input v-model="form.description" type="textarea" :rows="5" maxlength="300" show-word-limit placeholder="描述使用时间、功能状态、配件和希望的交付方式…" /></el-form-item><div class="upload-placeholder"><el-icon><Picture /></el-icon><b>拖拽图片到这里，或点击上传</b><small>最多 6 张，第一张将作为封面（演示版暂使用示例图）</small></div><el-button type="primary" size="large" class="submit-wide" @click="submitPublish">提交审核</el-button></el-form></section></template>

            <!-- S5：通知中心（真实接口；未登录/失败都有明确状态，不做演示数据回退） -->
            <template v-else-if="page === 'notifications'">
                <NotificationCenter />
            </template>

            <template v-else-if="page === 'messages'">
                <section class="split-card messages-card">
                    <div class="conversation-list">
                        <div class="split-title"><h2>最近消息</h2><span>{{ unreadCount }} 条未读</span></div>
                        <button v-for="message in messages" :key="message.id" class="conversation" :class="{ current: message.id === activeConversationId }" @click="selectConversation(message)"><span class="avatar">{{ message.avatar }}</span><span class="conversation-text"><b>{{ message.name }}</b><small>{{ message.preview }}</small></span><time>{{ message.time }}</time><i v-if="message.unread">{{ message.unread }}</i></button>
                    </div>
                    <div v-if="activeConversation" class="chat-panel">
                        <div class="chat-header"><span class="avatar">{{ activeConversation.avatar }}</span><div><b>{{ activeConversation.name }}</b><small>{{ activeConversation.status }}</small></div></div>
                        <div ref="chatBody" class="chat-body">
                            <div class="date-divider">{{ activeConversation.date }}</div>
                            <div v-for="message in activeMessages" :key="message.id" class="bubble" :class="message.from === 'me' ? 'outgoing' : 'incoming'">{{ message.text }}</div>
                            <p v-if="!activeMessages.length" class="chat-empty">还没有消息，发一句问候开始交流吧</p>
                        </div>
                        <div class="chat-input"><el-input v-model="chatDraft" placeholder="输入消息…" maxlength="200" @keyup.enter="handleChatEnter" /><el-button type="primary" :disabled="!chatDraft.trim()" @click="sendMessage">发送</el-button></div>
                    </div>
                    <div v-else class="chat-panel"><p class="chat-empty">选择一个会话开始聊天</p></div>
                </section>
            </template>

            <template v-else-if="page === 'orders'"><section class="orders-card"><div class="order-tabs"><button :class="{ active: orderTab === 'all' }" @click="orderTab = 'all'">全部订单 <i>{{ orderCounts.all }}</i></button><button :class="{ active: orderTab === 'pending' }" @click="orderTab = 'pending'">待交付 <i>{{ orderCounts.pending }}</i></button><button :class="{ active: orderTab === 'completed' }" @click="orderTab = 'completed'">已完成 <i>{{ orderCounts.completed }}</i></button></div><div v-if="!filteredOrders.length" class="empty-state orders-empty"><div class="empty-icon">{{ orderEmpty.icon }}</div><h3>{{ orderEmpty.title }}</h3><p>{{ orderEmpty.text }}</p><el-button type="primary" @click="navigate('home')">去逛一逛</el-button></div><article v-for="order in filteredOrders" :key="order.id" class="order-row"><img :src="order.image" :alt="order.title" /><div class="order-main"><span>订单号 {{ order.id }}</span><h3>{{ order.title }}</h3><small>{{ order.date }} · 线下面交</small></div><strong>¥{{ order.amount.toLocaleString() }}</strong><el-tag :type="order.statusType" effect="plain">{{ order.status }}</el-tag><el-button type="primary" plain @click="openOrderDetail(order)">查看详情</el-button><el-button v-if="isCompletedOrder(order)" text @click="buyAgain(order)">再次购买</el-button></article></section></template>

            <template v-else-if="page === 'profile'"><section class="profile-layout"><aside class="profile-sidebar"><div class="profile-user"><span class="avatar xl">Z</span><h2>周同学</h2><span class="verified">✓ 学生认证</span><p>计算机学院 · 2023级</p></div><button class="selected">个人资料</button><button @click="navigate('favorites')">我的收藏 <span>{{ favoriteItems.length }}</span></button><button @click="navigate('orders')">我的订单 <span>{{ orders.length }}</span></button><button @click="navigate('messages')">消息中心 <span>{{ unreadCount }}</span></button></aside><section class="profile-content"><div class="form-card"><div class="split-title"><div><span class="eyebrow">PROFILE</span><h2>个人资料</h2></div><el-button>编辑资料</el-button></div><div class="profile-fields"><label>昵称 <b>周同学</b></label><label>校园身份 <b>计算机学院 2023级</b></label><label>常用校区 <b>东校区</b></label><label>联系方式 <b>仅在交易时向对方展示</b></label></div></div><div class="form-card security-card"><div><span class="eyebrow">SAFETY FIRST</span><h2>交易安全提醒</h2><p>建议在白天、人员较多的公共区域完成面交。确认身份前不要转账、不扫码、不点陌生链接，任何“先付定金”的要求都应拒绝。</p></div><el-icon><Lock /></el-icon></div></section></section></template>

            <template v-else-if="page === 'admin'"><section class="admin-page"><div class="admin-stats"><div><span>待审核商品</span><strong>{{ auditRows.filter(row => row.status === '待审核').length }}</strong><small>较昨日 <em>+4</em></small></div><div><span>今日新增举报</span><strong>3</strong><small>需要及时处理</small></div><div><span>本月成交笔数</span><strong>286</strong><small>环比 <em>+18.6%</em></small></div><div><span>审核通过率</span><strong>96.8%</strong><small>保持良好</small></div></div><div class="form-card audit-card"><div class="split-title"><div><span class="eyebrow">MODERATION QUEUE</span><h2>商品审核</h2></div><el-button>导出记录</el-button></div><el-table :data="auditRows" style="width: 100%"><el-table-column label="商品" min-width="280"><template #default="{ row }"><div class="table-product"><img :src="row.image" /><span><b>{{ row.title }}</b><small>{{ row.category }} · {{ row.seller }}</small></span></div></template></el-table-column><el-table-column prop="created" label="提交时间" width="150" /><el-table-column label="状态" width="110"><template #default="{ row }"><el-tag :type="row.status === '待审核' ? 'warning' : 'success'" effect="plain">{{ row.status }}</el-tag></template></el-table-column><el-table-column label="操作" width="190"><template #default="{ row }"><template v-if="row.status === '待审核'"><el-button type="primary" link @click="audit(row, true)">通过</el-button><el-button type="danger" link @click="audit(row, false)">驳回</el-button></template><span v-else class="muted">已处理</span></template></el-table-column></el-table></div></section></template>
        </main>

        <footer class="footer"><div class="content-width"><div><span class="brand-mark small">拾</span><b>拾光校园</b><p>让闲置物品，在校园里继续发光。</p></div><div class="footer-links"><span>关于拾光</span><span>交易须知</span><span>安全中心</span><span>联系管理员</span></div><small>© 2026 拾光校园 · 仅供校园教学演示</small></div></footer>

        <el-dialog v-model="showAuth" width="420px" class="auth-dialog" :show-close="false"><div class="auth-head"><span class="brand-mark">拾</span><button @click="showAuth = false"><el-icon><Close /></el-icon></button></div><h2>{{ authMode === 'login' ? '欢迎回到拾光' : '加入拾光校园' }}</h2><p>{{ authMode === 'login' ? '登录后，和同校同学放心交易' : '注册一个账号，开始你的校园闲置之旅' }}</p><el-form label-position="top"><el-form-item label="学号 / 手机号"><el-input v-model="form.username" size="large" placeholder="请输入学号或手机号" /></el-form-item><el-form-item v-if="authMode === 'register'" label="手机号"><el-input v-model="form.phone" size="large" placeholder="用于交易联系（可选）" /></el-form-item><el-form-item label="密码"><el-input v-model="form.password" size="large" type="password" show-password placeholder="请输入密码" /></el-form-item><el-button type="primary" size="large" class="submit-wide" @click="submitAuth">{{ authMode === 'login' ? '登录' : '注册' }}</el-button></el-form><button class="switch-auth" @click="authMode = authMode === 'login' ? 'register' : 'login'">{{ authMode === 'login' ? '还没有账号？去注册' : '已有账号？去登录' }}</button><small class="demo-hint">演示环境可直接使用任意账号密码体验</small></el-dialog>

        <el-dialog v-model="showOrderDetail" width="520px" class="order-dialog" title="订单详情">
            <div v-if="selectedOrder" class="order-detail">
                <div class="order-detail-product"><img :src="selectedOrder.image" :alt="selectedOrder.title" /><div><span class="eyebrow">订单号 {{ selectedOrder.id }}</span><h3>{{ selectedOrder.title }}</h3><el-tag :type="selectedOrder.statusType" effect="plain">{{ selectedOrder.status }}</el-tag></div></div>
                <dl class="order-detail-grid"><div><dt>订单金额</dt><dd class="order-amount">¥{{ selectedOrder.amount.toLocaleString() }}</dd></div><div><dt>下单时间</dt><dd>{{ selectedOrder.date }}</dd></div><div><dt>交付方式</dt><dd>线下面交</dd></div><div><dt>买家</dt><dd>{{ selectedOrder.buyer }}</dd></div></dl>
                <p class="order-detail-tip"><el-icon><CircleCheck /></el-icon><span>{{ orderTip }}</span></p>
            </div>
            <template #footer><el-button @click="showOrderDetail = false">关闭</el-button><el-button v-if="selectedOrder && selectedOrder.status === '待交付'" type="primary" @click="contactSeller">联系卖家</el-button><el-button v-else-if="selectedOrder" type="primary" @click="buyAgain(selectedOrder)">再次购买</el-button></template>
        </el-dialog>
    </div>
</template>