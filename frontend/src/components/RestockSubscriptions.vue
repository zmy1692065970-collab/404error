<script setup>
import { computed, onMounted, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../api/client'

const props = defineProps({
  title: String, categoryId: String, categories: Array, editable: Boolean, initialMaxPrice: String,
})
const emit = defineEmits(['expired'])
const path = '/me/restock-subscriptions'
const rows = ref([])
const loading = ref(true)
const saving = ref(false)
const error = ref('')
const budget = ref('')
const editing = ref(null)
const dialog = ref(false)
const match = computed(() => rows.value.find(row => row.categoryId === props.categoryId &&
  row.title.toLowerCase() === props.title?.trim().toLowerCase()))

function report(err) {
  error.value = err.message
  if (err.status === 401) emit('expired', err)
}
async function load() {
  loading.value = true
  error.value = ''
  try { rows.value = await api.request(path) }
  catch (err) { report(err) }
  finally { loading.value = false }
}
onMounted(load)
function open(row) {
  editing.value = row || null
  budget.value = row ? String(row.maxPrice ?? '') : props.initialMaxPrice || ''
  dialog.value = true
}
async function save() {
  if (saving.value) return
  const value = String(budget.value).trim()
  if (value && !/^[0-9]{1,8}(?:[.][0-9]{1,2})?$/.test(value)) {
    ElMessage.warning('预算须在 0 至 99999999.99 元之间，最多两位小数')
    return
  }
  saving.value = true
  try {
    const row = editing.value
    const maxPrice = value || null
    await api.request(row ? path + '/' + row.id : path, {
      method: row ? 'PUT' : 'POST',
      body: JSON.stringify(row ? { maxPrice } : { title: props.title, categoryId: props.categoryId, maxPrice }),
    })
    dialog.value = false
    ElMessage.success(row ? '已更新订阅预算' : '已订阅同款到货提醒')
    await load()
  } catch (err) { report(err); ElMessage.error(err.message) }
  finally { saving.value = false }
}
async function cancel(row) {
  if (saving.value) return
  saving.value = true
  try {
    await api.request(path + '/' + row.id, { method: 'DELETE' })
    rows.value = rows.value.filter(entry => entry.id !== row.id)
    ElMessage.success('已取消到货提醒')
  } catch (err) { report(err) }
  finally { saving.value = false }
}
</script>

<template>
  <section :aria-label="title ? '订阅同款' : '同款到货订阅'" class="restock-panel">
    <h2 v-if="!title">同款到货订阅</h2>
    <div v-if="error" role="alert">{{ error }} <el-button link @click="load">重试</el-button></div>
    <div v-else-if="loading">正在读取订阅…</div>
    <el-button v-else-if="title" type="primary" :disabled="saving || !editable" @click="open(match)">{{ match ? '修改到货提醒预算' : '订阅同款到货提醒' }}</el-button>
    <p v-else-if="!rows.length">暂无同款到货订阅。</p>
    <article v-else v-for="row in rows" :key="row.id" class="restock-row">
      <div><strong>{{ row.title }}</strong><p>{{ categories?.find(c => c.id === row.categoryId)?.name || row.categoryId }} · {{ row.maxPrice == null ? '不限预算' : '最高 ¥' + row.maxPrice }}</p></div>
      <div><el-button v-if="editable" :disabled="saving" @click="open(row)">修改预算</el-button><el-button :disabled="saving" @click="cancel(row)">取消订阅</el-button></div>
    </article>
    <el-dialog v-model="dialog" title="同款到货提醒" width="min(420px, 90vw)" append-to-body>
      <p>当「{{ editing?.title || title }}」在同一分类上架且符合预算时，你会收到站内消息。</p>
      <label>最高预算（元）<el-input v-model="budget" inputmode="decimal" placeholder="留空表示不限预算" @keyup.enter="save" /></label>
      <template #footer><el-button @click="dialog = false">关闭</el-button><el-button type="primary" :loading="saving" @click="save">保存订阅</el-button></template>
    </el-dialog>
  </section>
</template>

<style scoped>
.restock-panel { margin-block: 1rem; }
.restock-row { display: flex; align-items: center; justify-content: space-between; flex-wrap: wrap; gap: 1rem; padding-block: 0.75rem; border-bottom: 1px solid var(--el-border-color-light); }
.restock-row p { margin-block: 0.25rem; }
</style>
