<script setup>
import { conditions } from '../data/tradeLabels'
import { computed, ref, watch, onMounted } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../api/client'

const props = defineProps({
  user: Object,
  categories: Array,
  statusNames: Object,
  // 从「我的商品」点编辑时传入商品 id，进入本页直接载入该商品（含已有照片），
  // 这样草稿与已下架的商品可以在发布页补图后再提交审核。
  editItemId: { type: String, default: '' },
})
const emit = defineEmits(['profile'])
const verified = computed(
  () =>
    props.user?.verificationStatus === 'VERIFIED' &&
    props.user?.accountStatus === 'ACTIVE' &&
    props.user?.role === 'STUDENT',
)
const blank = () => ({
  title: '',
  description: '',
  categoryId: null,
  price: null,
  itemCondition: 'LIKE_NEW',
  deliveryMethod: 'IN_PERSON',
})
const draft = ref(blank()),
  id = ref(null),
  rows = ref([]),
  images = ref([]),
  pending = ref([])
const busy = ref(false),
  warning = ref(''),
  fileInput = ref(null)

const editable = (row) => ['DRAFT', 'REJECTED', 'LISTED', 'DELISTED'].includes(row.status)
const editingRejectedItem = computed(() =>
  rows.value.find((row) => row.id === id.value && row.status === 'REJECTED'),
)
const path = (key) => '/items/' + key
const cacheKey = 'campus-publish-draft:' + props.user?.id
function savedDraft() {
  try { return JSON.parse(localStorage.getItem(cacheKey)) } catch { return null }
}
const recoverable = ref(savedDraft())
function recover(keep) {
  const saved = recoverable.value
  recoverable.value = null
  if (keep) draft.value = { ...blank(), ...saved }
  else localStorage.removeItem(cacheKey)
}
watch(draft, value => {
  if (!verified.value || id.value || recoverable.value) return
  try {
    if (JSON.stringify(value) === JSON.stringify(blank())) localStorage.removeItem(cacheKey)
    else localStorage.setItem(cacheKey, JSON.stringify(value))
  } catch { warning.value = '本机暂存不可用，请使用保存草稿。' }
}, { deep: true, flush: 'sync' })
function reset() {
  recoverable.value = savedDraft()
  draft.value = blank()
  id.value = null
  pending.value = []
  images.value = []
  warning.value = ''
  if (fileInput.value) fileInput.value.value = ''
}
async function refresh() {
  rows.value = await api.myItems()
}
const listed = computed(() =>
  rows.value.some((row) => row.id === id.value && row.status === 'LISTED'),
)
async function run(action = null) {
  if (busy.value) return
  busy.value = true
  warning.value = ''
  try {
    if (action) await action()
  } catch (error) {
    warning.value = error.message
  } finally {
    try {
      await refresh()
    } catch (error) {
      warning.value ||= error.message
    }
    busy.value = false
  }
}
async function loadForEdit(itemId) {
  await run(async () => {
    reset()
    const mine = await api.myItems()
    rows.value = Array.isArray(mine) ? mine : []
    const row = rows.value.find((entry) => entry.id === itemId)
    if (!row) {
      warning.value = '没有找到这件商品，可能已被删除'
      return
    }
    id.value = row.id
    draft.value = Object.fromEntries(
      Object.keys(blank()).map((key) => [key, row[key] ?? blank()[key]]),
    )
    images.value = await api.request(path(row.id) + '/images')
  })
}
watch(
  () => props.editItemId,
  (value) => {
    if (value) loadForEdit(value)
  },
)
function edit(row) {
  run(async () => {
    reset()
    id.value = row.id
    draft.value = Object.fromEntries(
      Object.keys(blank()).map((key) => [key, row[key] ?? blank()[key]]),
    )
    images.value = await api.request(path(row.id) + '/images')
  })
}
function pick(event) {
  const files = Array.from(event.target.files)
  event.target.value = ''
  if (images.value.length + pending.value.length + files.length > 9) {
    warning.value = '最多上传 9 张图片'
    return
  }
  if (
    files.some(
      (f) =>
        f.size > 5 * 1024 * 1024 || !['image/jpeg', 'image/png', 'image/webp'].includes(f.type),
    )
  ) {
    warning.value = '请选择不超过 5 MB 的 JPEG、PNG 或 WebP 图片'
    return
  }
  pending.value.push(...files)
  warning.value = ''
}
async function save(send) {
  await run(async () => {
    const payload = { ...draft.value, price: draft.value.price === '' ? null : draft.value.price }
    const item = await api.request(id.value ? path(id.value) : '/items', {
      method: id.value ? 'PUT' : 'POST',
      body: JSON.stringify(payload),
    })
    if (!id.value) localStorage.removeItem(cacheKey)
    id.value = item.id
    // 每张成功后立即移出待上传队列。后续上传失败时可在同一草稿中继续。
    while (pending.value.length) {
      const data = new FormData()
      data.append('file', pending.value[0])
      await api.request(path(id.value) + '/images', { method: 'POST', body: data })
      pending.value.shift()
    }
    images.value = await api.request(path(id.value) + '/images')
    if (send && item.status !== 'PENDING_REVIEW') await api.submitItem(id.value)
    ElMessage.success(send || item.status === 'PENDING_REVIEW' ? '已提交审核' : '修改已保存')
    reset()
  })
}
function removeImage(image) {
  run(async () => {
    await api.request(path(id.value) + '/images/' + image.id, { method: 'DELETE' })
    images.value = images.value.filter((p) => p.id !== image.id)
  })
}
function changeShelf(row) {
  run(async () => {
    await api.request(path(row.id) + (row.status === 'LISTED' ? '/off-shelf' : '/on-shelf'), {
      method: 'POST',
    })
    reset()
  })
}
onMounted(() => {
  if (props.editItemId) loadForEdit(props.editItemId)
  else run()
})
</script>
<template>
  <section class="form-card publish-panel">
    <h2>{{ id ? '编辑商品' : '发布闲置' }}</h2>
    <el-alert
      v-if="editingRejectedItem?.rejectReason"
      title="请按审核意见修改后重新送审"
      :description="editingRejectedItem.rejectReason"
      type="warning"
      :closable="false"
    />
    <el-alert v-if="warning" :title="warning" type="error" :closable="false" />
    <p v-if="!verified">
      发布商品需要已认证的学生账号。
      <el-button @click="emit('profile')">前往个人中心</el-button>
    </p>
    <div v-else-if="recoverable && !id && !busy" class="draft-recovery">
      <p>找到上次未完成的发布：{{ recoverable.title || '未命名商品' }}。恢复后可以继续填写，图片需要重新选择。</p>
      <el-button type="primary" @click="recover(true)">继续编辑</el-button>
      <el-button @click="recover(false)">放弃草稿</el-button>
    </div>
    <el-form v-else label-position="top" :disabled="busy" @submit.prevent>
      <el-form-item label="商品名称">
        <el-input v-model="draft.title" maxlength="40" placeholder="至少 4 个字" />
      </el-form-item>
      <div class="form-row">
        <el-form-item label="分类">
          <el-select v-model="draft.categoryId">
            <el-option v-for="c in categories" :key="c.id" :value="c.id" :label="c.name" />
          </el-select>
        </el-form-item>
        <el-form-item label="转让价（元）">
          <el-input v-model="draft.price" inputmode="decimal" placeholder="0.10～5000.00" />
        </el-form-item>
        <el-form-item label="成色">
          <el-select v-model="draft.itemCondition">
            <el-option v-for="(name, key) in conditions" :key="key" :value="key" :label="name" />
          </el-select>
        </el-form-item>
      </div>
      <el-form-item label="交付方式">
        <el-select v-model="draft.deliveryMethod">
          <el-option value="IN_PERSON" label="当面交付" />
          <el-option value="CAMPUS_DELIVERY" label="校园内送达" />
        </el-select>
      </el-form-item>
      <el-form-item label="商品描述">
        <el-input v-model="draft.description" type="textarea" maxlength="1000" :rows="4" />
      </el-form-item>
      <p v-if="listed">
        修改在售商品价格会重新送审。如需调整图片，请先在下方「我的发布」下架商品，改好后重新送审。
      </p>
      <el-form-item v-else label="实物图片（1～9 张，每张最多 5 MB）">
        <input
          ref="fileInput"
          type="file"
          multiple
          accept="image/jpeg,image/png,image/webp"
          :disabled="busy"
          @change="pick"
        />
      </el-form-item>
      <div v-for="image in images" :key="image.id">
        <img :src="image.url" alt="商品图片" width="80" />
        <el-button v-if="!listed" :disabled="busy" @click="removeImage(image)">移除</el-button>
      </div>
      <div v-for="(file, index) in pending" :key="index">
        {{ file.name }}
        <el-button link @click="pending.splice(index, 1)">移除</el-button>
      </div>
      <el-button @click="save(false)">{{ id ? '保存修改' : '保存草稿' }}</el-button>
      <el-button
        v-if="!['LISTED', 'RESERVED'].includes(rows.find((r) => r.id === id)?.status)"
        type="primary"
        @click="save(true)"
      >
        提交审核
      </el-button>
      <el-button v-if="id" @click="reset">结束编辑</el-button>
    </el-form>
  </section>
  <section class="form-card publish-panel">
    <header class="list-heading">
      <h2>我的发布</h2>
      <el-button :disabled="busy" @click="run()">刷新状态</el-button>
    </header>
    <el-table :data="rows" empty-text="暂无发布记录">
      <el-table-column label="商品">
        <template #default="{ row }">{{ row.title || '未命名草稿' }}</template>
      </el-table-column>
      <el-table-column label="状态">
        <template #default="{ row }">{{ statusNames[row.status] }}</template>
      </el-table-column>
      <el-table-column prop="rejectReason" label="驳回原因" />
      <el-table-column label="操作">
        <template #default="{ row }">
          <el-button v-if="editable(row)" link :disabled="busy" @click="edit(row)">编辑</el-button>
          <el-button
            v-if="['LISTED', 'DELISTED'].includes(row.status)"
            link
            :disabled="busy"
            @click="changeShelf(row)"
          >
            {{ row.status === 'LISTED' ? '下架' : '重新送审' }}
          </el-button>
        </template>
      </el-table-column>
    </el-table>
  </section>
</template>

<style scoped>
.publish-panel {
  min-width: 0;
  padding: clamp(18px, 3vw, 36px);
  margin-bottom: 24px;
}
.publish-panel h2 {
  margin: 0 0 20px;
}
.list-heading {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 16px;
  margin-bottom: 16px;
}
.list-heading h2 {
  margin: 0;
}
@media (max-width: 640px) {
  .publish-panel .form-row {
    grid-template-columns: 1fr;
  }
}
</style>
