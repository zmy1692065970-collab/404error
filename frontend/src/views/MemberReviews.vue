<script setup>
import { ref, onMounted } from 'vue'
import { api } from '../api/client'
const props = defineProps({ memberId: String })
const emit = defineEmits(['expired'])
const profile = ref(null)
const page = ref(1)
const error = ref('')
const loading = ref(false)
async function load(number = 1) {
  if (loading.value) return
  loading.value = true
  error.value = ''
  try {
    profile.value = await api.request('/members/' + encodeURIComponent(props.memberId) + '/reviews?page=' + number)
    page.value = number
  } catch (e) {
    error.value = e.message
    if (e.status === 401) emit('expired', e)
  } finally { loading.value = false }
}
onMounted(() => load())
</script>
<template>
  <section class="member-reviews" :aria-busy="loading">
    <p v-if="error" role="alert">{{ error }} <el-button link @click="load(page)">重新读取</el-button></p>
    <p v-if="!profile && loading">正在读取交易评价…</p>
    <template v-if="profile">
      <header><span class="avatar large">{{ profile.nickname?.slice(0, 1) }}</span><div><h2>{{ profile.nickname }}</h2><small>{{ profile.college }}</small></div></header>
      <div class="review-summary"><h3>收到的评价 <small>（{{ profile.total }}）</small></h3><strong v-if="profile.average != null">{{ profile.average.toFixed(1) }} 分</strong></div>
      <p v-if="!profile.total">这位同学还没有收到交易评价。</p>
      <article v-for="(entry, index) in profile.entries" :key="page + '-' + index">
        <div class="review-line"><b>{{ entry.author }}</b><small>{{ entry.memberRole === 'SELLER' ? '买家给卖家的评价' : '卖家给买家的评价' }}</small><time>{{ entry.date }}</time></div>
        <el-rate :model-value="entry.rating" disabled show-score score-template="{value} 分" />
        <p>{{ entry.content || '此条评价仅评分。' }}</p>
      </article>
      <el-pagination v-if="profile.total > profile.pageSize" layout="prev, pager, next" :disabled="loading" :current-page="page" :page-size="profile.pageSize" :total="profile.total" @current-change="load" />
    </template>
  </section>
</template>
<style scoped>
.member-reviews { max-width: 760px; margin: 24px auto 56px; padding: clamp(20px, 4vw, 40px); background: white; border: 1px solid #dfe7df; border-radius: 16px; }
.member-reviews header, .review-line, .review-summary { display: flex; align-items: center; gap: 12px; flex-wrap: wrap; }
.member-reviews h2, .member-reviews h3 { margin: 0; }
.member-reviews small, .member-reviews time { color: #55675e; }
.review-summary { justify-content: space-between; margin-top: 28px; padding-bottom: 12px; }
.member-reviews article { border-top: 1px solid #e1e7e3; padding: 18px 0 12px; }
.member-reviews time { margin-left: auto; font-size: 13px; }
.member-reviews p { overflow-wrap: anywhere; white-space: pre-wrap; margin: 6px 0 12px; }
</style>
