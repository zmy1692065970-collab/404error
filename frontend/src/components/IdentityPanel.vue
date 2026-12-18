<script setup>
import { computed, ref, watch } from 'vue'
import { api } from '../api/client'

const props = defineProps({ user: Object })
const emit = defineEmits(['updated'])
const application = ref(null)
const queue = ref([])
const ticket = ref('')
const campusEmail = ref('')
const emailField = ref(null)
const emailCode = ref('')
const profile = ref({})
const busy = ref(false)
const feedback = ref('')
const reviewer = computed(() => ['AUDITOR', 'ADMIN'].includes(props.user?.role))
const stages = {
  NONE: '尚未申请',
  CHECKING: '正在核验票据',
  INVALID: '材料未通过，请重新提交',
  UNAVAILABLE: '校园认证服务不可用，申请仍在审核中',
  MANUAL: '等待人工核对',
  APPROVED: '已通过',
  REJECTED: '连续三次未通过，可重新申请',
  EXPIRED: '服务连续不可用，申请已退回'
}
const sources = {
  IF01: '校园统一身份认证',
  SIMULATED: '教学模拟认证',
  DEMO_SEED: '教学演示账号',
  MANUAL_FALLBACK: '降级认证（信任强度较低）'
}
const accounts = {
  ACTIVE: '正常',
  UNVERIFIED: '未认证',
  VERIFYING: '认证审核中',
  RESTRICTED: '受限',
  BANNED: '已封禁'
}
const post = (path, data) => api.request(path, { method: 'POST', body: JSON.stringify(data) })
async function refresh(id) {
  const [user, status, pending] = await Promise.all([
    api.me(),
    api.request('/auth/applications'),
    reviewer.value ? api.request('/auth/applications/pending') : []
  ])
  if (props.user?.id !== id) return
  // 账号切换时忽略旧请求，避免显示上一人的资料或队列。
  application.value = status
  queue.value = pending
  profile.value = {
    nickname: user.nickname,
    email: user.email || '',
    phone: user.phone || '',
    usualDeliveryPlace: user.usualDeliveryPlace || ''
  }
  emit('updated', user)
}
// 后端返回材料不符或暂不可用时仍保存了申请，所以出错后也刷新状态。
async function act(action, success = '') {
  const id = props.user?.id
  if (!id || busy.value) return
  busy.value = true
  feedback.value = ''
  try {
    if (action) await action()
    if (props.user?.id !== id) return
    feedback.value = success
  } catch (err) {
    if (props.user?.id === id) feedback.value = err.message
  } finally {
    if (props.user?.id === id) {
      try {
        await refresh(id)
      } catch (err) {
        if (props.user?.id === id) feedback.value = err.message
      }
      if (props.user?.id === id) busy.value = false
    }
  }
}
watch(
  () => props.user?.id,
  async (id) => {
    application.value = null
    queue.value = []
    profile.value = {}
    ticket.value = ''
    campusEmail.value = ''
    feedback.value = ''
    busy.value = false
    if (id) await act()
  },
  { immediate: true }
)
// 换邮箱、切换申请或离开降级流程时，清除上一轮输入的验证码。
watch([campusEmail, () => application.value?.id, () => application.value?.fallbackAvailable], () => {
  emailCode.value = ''
})
function sendEmailCode() {
  if (!emailField.value?.reportValidity()) return
  const path = '/auth/applications/' + application.value.id + '/fallback/code'
  const email = campusEmail.value
  act(() => post(path, { email }), '验证码已发送，请查收校园邮箱。')
}
function requestFallback() {
  const path = '/auth/applications/' + application.value.id + '/fallback'
  act(() => post(path, { email: campusEmail.value, code: emailCode.value }), '邮箱已验证，申请已提交人工核对。')
}
function review(id, approved) {
  const path = '/auth/applications/' + id + '/review'
  act(() => post(path, { approved }), approved ? '已核对通过' : '已退回材料')
}
function verify() {
  const submitted = ticket.value
  ticket.value = ''
  act(() => post('/auth/applications', { ticket: submitted }), '校园认证已通过')
}
function save() {
  act(
    () => api.request('/auth/me', { method: 'PATCH', body: JSON.stringify(profile.value) }),
    '个人资料已保存'
  )
}
</script>
<template>
  <section v-if="user" class="identity-panel" aria-label="个人资料与校园认证">
    <header>
      <h2>个人资料与校园认证</h2>
      <button type="button" :disabled="busy" @click="act()">刷新</button>
    </header>
    <div class="identity-summary">
      <span class="identity-avatar" aria-hidden="true">{{ user.nickname?.slice(-1) }}</span>
      <div><strong>{{ user.nickname }}</strong><p>{{ user.college }}<span v-if="user.verificationSource"> · {{ sources[user.verificationSource] || user.verificationSource }}</span></p></div>
      <span class="account-status">{{ accounts[user.accountStatus] || user.accountStatus }}</span>
    </div>
    <form
      v-if="user.verificationStatus === 'VERIFIED' && user.accountStatus === 'ACTIVE'"
      class="profile-fields" @submit.prevent="save"
    >
      <label
        >昵称<input v-model.trim="profile.nickname" required minlength="2" maxlength="16"
      /></label>
      <label>联系邮箱<input v-model.trim="profile.email" type="email" maxlength="180" /></label>
      <label>联系电话<input v-model.trim="profile.phone" type="tel" maxlength="24" /></label>
      <label
        >常用校内交付地点<input v-model.trim="profile.usualDeliveryPlace" maxlength="100"
      /></label>
      <button :disabled="busy">保存资料</button>
    </form>
    <template
      v-if="
        application &&
        user.role === 'STUDENT' &&
        ['UNVERIFIED', 'VERIFYING'].includes(user.accountStatus)
      "
    >
      <p>
        {{ stages[application.stage]
        }}<span v-if="application.failures"> · 材料未通过 {{ application.failures }} 次</span>
      </p>
      <p v-if="application.adapterSource === 'SIMULATED'">
        教学模拟认证 · 演示身份为学号 20260001、陈同学、计算机学院，票据为 S1-DEMO-20260001。
      </p>
      <form v-if="!['MANUAL', 'CHECKING'].includes(application.stage)" @submit.prevent="verify">
        <label
          >校园身份票据<input
            v-model.trim="ticket"
            required
            type="password"
            maxlength="4096"
            autocomplete="off"
        /></label>
        <button :disabled="busy">提交核验</button>
      </form>
      <form v-if="application.fallbackAvailable" class="email-verification" @submit.prevent="requestFallback">
        <h3>使用校园邮箱认证</h3>
        <label>
          校园邮箱（{{ application.emailDomain }}）
          <input ref="emailField" v-model.trim="campusEmail" type="email" autocomplete="email"
                 required :disabled="busy" maxlength="180" />
        </label>
        <button type="button" :disabled="busy || !campusEmail" @click="sendEmailCode">发送验证码</button>
        <label>
          邮箱验证码
          <input v-model.trim="emailCode" type="text" inputmode="numeric" autocomplete="one-time-code"
                 pattern="[0-9]{6}" maxlength="6" placeholder="6 位数字" required :disabled="busy" />
        </label>
        <button :disabled="busy || !campusEmail || !/^[0-9]{6}$/.test(emailCode)">验证并提交人工核对</button>
      </form>
    </template>
    <template v-if="reviewer"
      ><h3>校园身份人工核对</h3>
      <p v-if="!queue.length">暂无待核对的申请</p>
      <article v-for="row in queue" :key="row.id">
        <p>{{ row.realName }} · {{ row.studentId }} · {{ row.college }} · {{ row.email }}</p>
        <button type="button" :disabled="busy" @click="review(row.id, true)">
          已核对身份，通过
        </button>
        <button type="button" :disabled="busy" @click="review(row.id, false)">材料不符</button>
      </article>
    </template>
    <p v-if="feedback" role="status">{{ feedback }}</p>
  </section>
</template>
<style scoped>
.identity-panel { padding:clamp(18px,3vw,32px); border:1px solid var(--line); border-radius:16px; background:white; }
header,.identity-summary { display:flex; align-items:center; gap:14px; }
header { justify-content:space-between; } h2,h3,p { margin:0; } h2 { font-size:20px; }
.identity-summary { margin:18px 0; padding:16px; border-radius:10px; background:#eef4ef; }
.identity-avatar { display:grid; place-items:center; width:44px; height:44px; flex:none; background:var(--green); color:white; border-radius:50%; font-size:20px; }
.identity-summary p { margin-top:4px; font-size:13px; color:#52645b; }.account-status { margin-left:auto; font-size:13px; color:var(--green); }
form { display:flex; flex-wrap:wrap; align-items:end; gap:14px; margin-top:16px; } .profile-fields { display:grid; grid-template-columns:repeat(2,minmax(0,1fr)); }
label { display:grid; min-width:0; gap:6px; color:#40584e; font-size:14px; } input { width:100%; box-sizing:border-box; padding:9px 12px; border:1px solid #bacabe; border-radius:7px; color:var(--ink); font:inherit; }
input:focus-visible { outline:2px solid var(--green); outline-offset:1px; }
button { padding:8px 15px; border:1px solid var(--line); border-radius:7px; background:white; color:var(--green); font:inherit; font-size:14px; cursor:pointer; }
form button:last-child { background:var(--green); color:white; } .profile-fields button { grid-column:1/-1; justify-self:end; } button:disabled { opacity:.55; cursor:default; } [role=status] { margin-top:10px; } .email-verification h3 { flex-basis:100%; }
@media(max-width:600px){ .profile-fields { grid-template-columns:1fr; } }
</style>
