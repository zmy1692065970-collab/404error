<script setup>
import { ref } from 'vue'
import { Goods } from '@element-plus/icons-vue'
import { api } from '../api/client'

const props = defineProps({ threadId: String, sharedIds: { type: Array, required: true } })
const emit = defineEmits(['shared', 'publish', 'expired'])
const open = ref(false), loading = ref(false), error = ref(''), items = ref([]), selected = ref('')
function fail(e) {
  error.value = e.message
  if (e.status === 401) emit('expired', e)
}
async function choose() {
  open.value = true; loading.value = true; error.value = ''; selected.value = ''; items.value = []
  try { items.value = (await api.myItems()).filter(item => item.status === 'LISTED') }
  catch (e) { fail(e) } finally { loading.value = false }
}
async function share() {
  if (!selected.value || props.sharedIds.includes(selected.value) || loading.value) return
  loading.value = true; error.value = ''
  try {
    await api.request('/consultations/' + props.threadId + '/items', { method: 'POST', body: JSON.stringify({ itemId: selected.value }) })
    open.value = false; emit('shared')
  } catch (e) { fail(e) } finally { loading.value = false }
}
</script>
<template>
  <aside class="share-tools">
    <el-button :icon="Goods" size="small" plain native-type="button" @click="choose">发送我的商品</el-button>
    <el-dialog v-model="open" title="发送我的商品" width="min(440px, 94vw)" append-to-body>
      <p v-if="loading" role="status">正在处理…</p>
      <el-alert v-if="error" :title="error" type="error" :closable="false" />
      <div v-if="items.length" class="share-list" role="radiogroup" aria-label="我的在售商品">
        <label v-for="item in items" :key="item.id" :class="{ chosen: selected === item.id }">
          <input v-model="selected" type="radio" :value="item.id" :disabled="sharedIds.includes(item.id)" />
          <span>{{ item.title }}<small v-if="sharedIds.includes(item.id)">已发送</small></span>
          <strong>¥{{ item.price }}</strong>
        </label>
      </div>
      <p v-else-if="!loading && !error">还没有在售商品。发布并通过审核后，回到这段私聊发送给买家。</p>
      <template #footer>
        <el-button @click="emit('publish')">去发布商品</el-button>
        <el-button type="primary" :disabled="!selected || sharedIds.includes(selected) || loading" @click="share">发送商品</el-button>
      </template>
    </el-dialog>
  </aside>
</template>
<style scoped>
.share-tools { margin-block: 6px; }
.share-list { display: grid; gap: 8px; max-height: 48vh; overflow-y: auto; }
.share-list label { display: flex; gap: 10px; align-items: center; padding: 12px; border: 1px solid #dce4dd; border-radius: 10px; cursor: pointer; }
.share-list label.chosen { background: #eef5ee; border-color: #628472; }
.share-list input { accent-color: #24543e; }
.share-list span { flex: 1; overflow-wrap: anywhere; }
.share-list small { display: block; color: #65756b; }
.share-list strong { color: #234a38; }
</style>
