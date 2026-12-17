<script setup>
import { ref } from 'vue'

const emit = defineEmits(['profile'])
const topics = ['关于拾光', '交易须知', '安全中心', '联系管理员']
const topic = ref('')
const visible = ref(false)
const supportEmail = import.meta.env.VITE_SUPPORT_EMAIL?.trim()

function openTopic(title) {
  topic.value = title
  visible.value = true
}

function openProfile() {
  visible.value = false
  emit('profile')
}
</script>

<template>
  <nav class="footer-links" aria-label="页脚帮助">
    <button v-for="title in topics" :key="title" type="button" aria-haspopup="dialog" @click="openTopic(title)">
      {{ title }}
    </button>
  </nav>
  <el-dialog v-model="visible" :title="topic" width="min(440px, 92vw)" append-to-body>
    <section class="help-copy">
      <p v-if="topic === '关于拾光'">拾光校园是供校园教学演示的二手集市。同学们可以在这里发布闲置、咨询商品，并约定在校内交付。</p>
      <ol v-else-if="topic === '交易须知'">
        <li>完成学生认证后，在商品详情中点击「咨询卖家」，确认成色、配件和价格。</li>
        <li>点击「我想要」可以预约交付，也可以先议价。卖家接受出价后，预约时会使用议定价格。在「我的订单」查看接单状态和交付约定。</li>
        <li>见面时先验货。拿到商品并核对无误后，再在订单里确认收货。</li>
      </ol>
      <template v-else-if="topic === '安全中心'">
        <p>选择校内公共区域交付，保留商品描述和沟通记录。遇到要求提前转账、提供验证码或点击陌生付款链接的情况，请停止交易。</p>
        <p>发现可疑商品时，使用已认证且可交易的学生账号打开对方的商品，点击「举报商品」，填写原因并附上证据。</p>
      </template>
      <template v-else-if="topic === '联系管理员'">
        <p v-if="supportEmail">管理员邮箱　<a :href="'mailto:' + supportEmail">{{ supportEmail }}</a></p>
        <p v-else>当前站点尚未公布管理员邮箱。</p>
        <p>如需查询举报进度、补交证据或对账号处置提出申诉，可进入个人中心的「我的处置与申诉」。</p>
        <el-button type="primary" @click="openProfile">前往个人中心</el-button>
      </template>
    </section>
  </el-dialog>
</template>

<style scoped>
.footer-links { flex-wrap: wrap; gap: 4px 18px; }
.footer-links button { padding: 7px 0; font-size: inherit; color: inherit; }
.footer-links button:hover, .footer-links button:focus-visible { color: white; text-decoration: underline; text-underline-offset: 4px; }
.help-copy { line-height: 1.8; color: var(--ink); overflow-wrap: anywhere; }
.help-copy p, .help-copy ol { margin: 0 0 12px; }
.help-copy ol { padding-inline-start: 1.5em; }
.help-copy li + li { margin-top: 8px; }
.help-copy a { color: var(--green-2); }
</style>
