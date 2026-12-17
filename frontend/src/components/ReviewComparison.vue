<script setup>
import { computed, ref } from 'vue'
import { api } from '../api/client'
import { conditions, deliveryMethods } from '../data/tradeLabels'

const props = defineProps({ item: Object, categoryName: Function })
const data = ref(null), loading = ref(false), error = ref('')
const open = ref(false), onlyChanged = ref(false)
const fields = { title: '名称', categoryId: '分类', price: '价格', description: '描述', itemCondition: '成色', deliveryMethod: '交付方式' }
const changes = computed(() => {
  if (!data.value?.previous) return []
  const { previous, current } = data.value
  return [...Object.keys(fields), 'photos'].filter(key => key === 'photos'
    ? previous.photos.length !== current.photos.length || previous.photos.some((id, index) => id !== current.photos[index])
    : previous[key] !== current[key])
})
const visibleFields = computed(() => Object.keys(fields).filter(key => !onlyChanged.value || changes.value.includes(key)))
function display(key, value) {
  if (key === 'price') return '¥' + value
  if (key === 'categoryId') return props.categoryName(value)
  if (key === 'itemCondition') return conditions[value]
  if (key === 'deliveryMethod') return deliveryMethods[value]
  return value
}
async function load() {
  if (loading.value) return
  loading.value = true
  data.value = null
  onlyChanged.value = false
  error.value = ''
  try { data.value = await api.request('/review-queue/' + props.item.id + '/comparison?version=' + props.item.version) }
  catch (e) { error.value = e.message }
  finally { loading.value = false }
}
</script>
<template>
  <el-button text @click="open = true">查看送审对照</el-button>
  <el-dialog v-model="open" append-to-body width="min(760px, 94vw)" title="送审对照" @open="load">
    <p class="comparison-title">{{ item.title }}</p>
    <p v-if="loading" role="status">正在读取…</p><p v-else-if="error" role="alert">{{ error }} <el-button @click="load">重试</el-button></p>
    <template v-else-if="data">
      <p v-if="!data.reason">上次送审没有驳回记录。</p>
      <template v-else>
        <p class="review-reason"><strong>上次驳回意见</strong>{{ data.reason }}</p>
        <p v-if="!data.previous">这次驳回发生在对照功能启用前，仅保留了审核意见。</p>
        <template v-else>
        <div class="comparison-tools"><strong>{{ changes.length ? '共修改 ' + changes.length + ' 项' : '送审内容与上次一致' }}</strong>
          <el-switch v-model="onlyChanged" :disabled="!changes.length" active-text="只看修改项" />
        </div>
        <table>
          <thead><tr><th>项目</th><th>上次驳回时</th><th>本次送审</th></tr></thead>
          <tbody><tr v-for="key in visibleFields" :key="key" :class="{ changed: changes.includes(key) }">
            <th scope="row">{{ fields[key] }}<small v-if="changes.includes(key)">已修改</small></th>
            <td>{{ display(key, data.previous[key]) }}</td><td>{{ display(key, data.current[key]) }}</td>
          </tr><tr v-if="!onlyChanged || changes.includes('photos')" :class="{ changed: changes.includes('photos') }"><th scope="row">图片<small v-if="changes.includes('photos')">已修改</small></th>
            <td v-for="side in ['previous','current']" :key="side"><span v-if="!data[side].photos.length">无图片</span>
              <a v-for="(digest, index) in data[side].photos" :key="digest" :href="data.photoUrls[digest]" target="_blank" rel="noopener"><img :src="data.photoUrls[digest]" :alt="(side === 'previous' ? '原图' : '现图') + (index + 1)" /></a>
            </td></tr></tbody>
        </table>
        </template>
      </template>
    </template>
  </el-dialog>
</template>
<style scoped>
.comparison-title { font-size: 1.12rem; margin: 0 0 12px; font-weight: 650; }
.review-reason { background: #f7f3eb; padding: 12px 14px; border-radius: 8px; white-space: pre-wrap; overflow-wrap: anywhere; }
.review-reason strong, th small { display: block; }
.comparison-tools { display: flex; align-items: center; justify-content: space-between; gap: 8px; flex-wrap: wrap; margin: 16px 0 8px; }
table { border-collapse: collapse; width: 100%; table-layout: fixed; }
td, th { padding: 8px; text-align: left; vertical-align: top; overflow-wrap: anywhere; border-bottom: 1px solid #dde6df; white-space: pre-wrap; }
thead th:first-child { width: 20%; }
th small { font-weight: 400; color: #376749; }
.changed { background: #edf5ee; }
img { width: 68px; max-width: 100%; height: 68px; margin: 2px; border-radius: 6px; object-fit: cover; }
</style>
