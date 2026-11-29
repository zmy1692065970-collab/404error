<script setup>
import { ref, watch } from 'vue'
import { api } from '../api/client'

const props = defineProps({ id: String, title: String, gallery: Boolean, preview: Boolean, revision: Number })
const emit = defineEmits(['cover'])
const images = ref([])
const failed = ref(false)
const previewIndex = ref(null)
watch(
  () => [props.id, props.revision],
  async ([id], _, onCleanup) => {
    let current = true
    onCleanup(() => {
      current = false
    })
    previewIndex.value = null
    images.value = []
    failed.value = false
    if (!id) return
    try {
      const result = await api.request('/items/' + id + '/images')
      if (current) {
        images.value = result
        if (result[0]?.url) emit('cover', result[0].url)
      }
    } catch {
      if (current) failed.value = true
    }
  },
  { immediate: true },
)
</script>
<template>
  <div v-if="preview && images.length" class="audit-photos">
    <button
      v-for="(photo, index) in images"
      :key="photo.id"
      type="button"
      :aria-label="'放大' + title + '第' + (index + 1) + '张图片'"
      @click="previewIndex = index"
    >
      <img :src="photo.url" alt="" loading="lazy" />
    </button>
    <el-image-viewer
      v-if="previewIndex !== null"
      :url-list="images.map(photo => photo.url)"
      :initial-index="previewIndex"
      teleported
      @close="previewIndex = null"
    />
  </div>
  <div v-else-if="gallery && images.length" class="photo-gallery">
    <img
      v-for="photo in images"
      :key="photo.id"
      :src="photo.url"
      :alt="title || '商品图片'"
      loading="lazy"
    />
  </div>
  <img v-else-if="images.length" :src="images[0].url" :alt="title || '商品图片'" loading="lazy" />
  <span v-else class="no-photo">{{ failed ? '图片暂不可用' : '暂无图片' }}</span>
</template>
<style scoped>
.audit-photos {
  display: grid;
  grid-template-columns: repeat(2, max-content);
  gap: 4px;
}
.audit-photos button {
  border: 0;
  padding: 0;
  background: transparent;
  cursor: zoom-in;
}
.audit-photos img {
  display: block;
}
.photo-gallery {
  display: grid;
  gap: 8px;
}
.photo-gallery img {
  max-width: 100%;
  object-fit: contain;
}
.no-photo {
  display: grid;
  place-content: center;
  min-height: 64px;
  color: #607569;
}
</style>
