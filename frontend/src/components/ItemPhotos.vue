<script setup>
import { ref, watch } from 'vue'
import { api } from '../api/client'

const props = defineProps({ id: String, title: String, gallery: Boolean, revision: Number })
const images = ref([])
const failed = ref(false)
watch(
  () => [props.id, props.revision],
  async ([id], _, onCleanup) => {
    let current = true
    onCleanup(() => {
      current = false
    })
    images.value = []
    failed.value = false
    if (!id) return
    try {
      const result = await api.request('/items/' + id + '/images')
      if (current) images.value = result
    } catch {
      if (current) failed.value = true
    }
  },
  { immediate: true },
)
</script>
<template>
  <div v-if="gallery && images.length" class="photo-gallery">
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
