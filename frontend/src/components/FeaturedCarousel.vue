<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'

defineProps({ items: { type: Array, required: true }, covers: { type: Object, required: true } })
const emit = defineEmits(['open', 'image-error'])
const carousel = ref(null)
const active = ref(0)
const motion = window.matchMedia('(prefers-reduced-motion: reduce)')
const paused = ref(motion.matches)
const focused = ref(false)
const hovered = ref(false)
const hidden = ref(document.hidden)
const syncVisibility = () => { hidden.value = document.hidden }
const syncMotion = () => { paused.value = motion.matches }
onMounted(() => {
  document.addEventListener('visibilitychange', syncVisibility)
  motion.addEventListener('change', syncMotion)
})
onBeforeUnmount(() => {
  document.removeEventListener('visibilitychange', syncVisibility)
  motion.removeEventListener('change', syncMotion)
})
</script>

<template>
  <section class="featured-window" aria-label="本期选物" aria-roledescription="轮播"
           @mouseenter="hovered = true" @mouseleave="hovered = false"
           @focusin="focused = !!$event.target.closest('.feature-product')" @focusout="focused = false">
    <el-carousel ref="carousel" height="100%" arrow="never" indicator-position="none"
                 :interval="4000" :pause-on-hover="false" :autoplay="items.length > 1 && !paused && !focused && !hovered && !hidden"
                 @change="index => active = index">
      <el-carousel-item v-for="(item, index) in items" :key="item.id" :name="item.id" :aria-hidden="index !== active">
        <button class="feature-product" :tabindex="index === active ? 0 : -1" @click="emit('open', item)">
          <img :src="covers[item.id]" alt="" @error="emit('image-error', item.id)" />
          <span class="feature-caption">
            <small>本期选物 · {{ item.category }}</small>
            <strong>{{ item.title }}</strong>
            <span>¥{{ item.price.toLocaleString() }} <el-icon><Right /></el-icon></span>
          </span>
        </button>
      </el-carousel-item>
    </el-carousel>
    <div v-if="items.length > 1" class="feature-controls" role="group" aria-label="轮播控制">
      <button type="button" aria-label="上一件商品" @click="carousel.prev()"><el-icon><ArrowLeft /></el-icon></button>
      <span>{{ active + 1 }} / {{ items.length }}</span>
      <button type="button" aria-label="下一件商品" @click="carousel.next()"><el-icon><ArrowRight /></el-icon></button>
      <button type="button" :aria-label="paused ? '播放轮播' : '暂停轮播'" @click="paused = !paused"><el-icon><VideoPlay v-if="paused" /><VideoPause v-else /></el-icon></button>
    </div>
  </section>
</template>

<style scoped>
.featured-window { position: relative; align-self: center; min-width: 0; height: clamp(210px, 19vw, 270px); margin: 18px; border-radius: 12px; overflow: hidden; background: #3c4a44; }
.el-carousel, .feature-product, .feature-product img { width: 100%; height: 100%; }
.feature-controls { position: absolute; top: 10px; right: 10px; z-index: 3; display: flex; align-items: center; color: #fff; background: rgb(14 31 23 / 80%); border-radius: 20px; }
.feature-controls button { display: grid; place-items: center; width: 32px; height: 32px; padding: 0; color: inherit; }
.feature-controls span { font-size: 12px; font-variant-numeric: tabular-nums; }
@media (hover: hover) and (pointer: fine) {
  .feature-controls { opacity: 0; pointer-events: none; transition: opacity 160ms ease; }
  .featured-window:hover .feature-controls,
  .featured-window:has(:focus-visible) .feature-controls { opacity: 1; pointer-events: auto; }
}
@media (max-width: 680px) { .featured-window { height: clamp(160px, 42vw, 210px); margin: 0 14px 14px; } }
@media (prefers-reduced-motion: reduce) {
  .featured-window :deep(.el-carousel__item), .feature-controls { transition: none; }
}
</style>
