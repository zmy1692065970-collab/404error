<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { ElMessage } from 'element-plus'
import { api } from '../api/client'

const props = defineProps({ modelValue: Boolean, item: Object, userId: String })
const emit = defineEmits(['update:modelValue', 'submitted'])

const visible = computed({
  get: () => props.modelValue,
  set: (value) => emit('update:modelValue', value),
})

const reportTypes = [
  { value: 'FALSE_INFO', label: '虚假信息' },
  { value: 'PROHIBITED_ITEM', label: '违禁物品' },
  { value: 'FRAUD', label: '诈骗' },
  { value: 'HARASSMENT', label: '骚扰' },
  { value: 'INFRINGEMENT', label: '侵权' },
]

const form = reactive({ reportType: '', description: '' })
const files = ref([])
const uploadedEvidence = new WeakMap()
const submitting = ref(false)

watch(
  () => props.modelValue,
  (open) => {
    if (open) {
      form.reportType = ''
      form.description = ''
      files.value = []
    }
  },
)

function pick(event) {
  const chosen = Array.from(event.target.files || []).filter((file) => file.type.startsWith('image/'))
  if (!chosen.length) return
  files.value = [...files.value, ...chosen].slice(0, 3)
  event.target.value = ''
}

function remove(index) {
  files.value = files.value.filter((_, position) => position !== index)
}

async function submit() {
  if (submitting.value) return
  if (!form.reportType) return ElMessage.warning('请选择举报类型')
  const description = form.description.trim()
  if (description.length < 10) return ElMessage.warning('请填写至少 10 字的事实描述')
  if (!files.value.length) return ElMessage.warning('请上传至少 1 张证据截图')
  submitting.value = true
  try {
    const evidence = []
    for (const file of files.value) {
      if (!uploadedEvidence.has(file)) {
        uploadedEvidence.set(file, (await api.uploadReportEvidence(file)).id)
      }
      evidence.push(uploadedEvidence.get(file))
    }
    await api.createReport(props.userId, {
      targetType: 'ITEM',
      targetId: props.item.id,
      reportType: form.reportType,
      description,
      evidence,
    })
    ElMessage.success('举报已提交，平台会隐藏你的身份并通过站内信告知处理结果')
    visible.value = false
    emit('submitted')
  } catch (error) {
    ElMessage.error(error.message)
  } finally {
    submitting.value = false
  }
}
</script>

<template>
  <el-dialog v-model="visible" title="举报商品" width="min(520px, 94vw)">
    <div class="report-target">
      <b>{{ item?.title }}</b>
      <small>卖家：{{ item?.seller }}</small>
    </div>
    <el-form label-position="top">
      <el-form-item label="举报类型">
        <el-select v-model="form.reportType" placeholder="请选择举报类型" style="width: 100%">
          <el-option
            v-for="type in reportTypes"
            :key="type.value"
            :label="type.label"
            :value="type.value"
          />
        </el-select>
      </el-form-item>
      <el-form-item label="事实描述（10–1000 字，平台不会向被举报人展示你的身份）">
        <el-input
          v-model="form.description"
          type="textarea"
          :rows="4"
          maxlength="1000"
          show-word-limit
          placeholder="请具体描述商品存在的问题，例如描述与实际不符、要求私下转账等"
        />
      </el-form-item>
      <el-form-item label="证据截图（1–3 张）">
        <div class="evidence-picker">
          <div v-for="(file, index) in files" :key="index" class="evidence-chip">
            {{ file.name }}
            <button type="button" @click="remove(index)">×</button>
          </div>
          <label v-if="files.length < 3" class="evidence-add">
            + 添加图片
            <input type="file" accept="image/*" multiple hidden @change="pick" />
          </label>
        </div>
      </el-form-item>
    </el-form>
    <template #footer>
      <el-button @click="visible = false">取消</el-button>
      <el-button type="danger" :loading="submitting" @click="submit">提交举报</el-button>
    </template>
  </el-dialog>
</template>

<style scoped>
.report-target {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 12px 14px;
  margin-bottom: 16px;
  border-radius: 12px;
  background: #f7f3ec;
}

.report-target small {
  color: #8a8175;
}

.evidence-picker {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.evidence-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 10px;
  border-radius: 999px;
  background: #eef4ef;
  font-size: 12px;
}

.evidence-chip button {
  border: none;
  background: none;
  cursor: pointer;
  color: #8a8175;
}

.evidence-add {
  display: inline-flex;
  align-items: center;
  padding: 6px 12px;
  border: 1px dashed #c9bfae;
  border-radius: 999px;
  font-size: 12px;
  cursor: pointer;
}
</style>
