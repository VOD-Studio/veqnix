<template>
  <div class="vx-page is-form vx-signup">
    <div class="vx-signup-top">
      <VxGlass tag="button" type="button" class="vx-back-circle vx-tap" :radius="23" aria-label="返回" @click="handleBack">
        <VxIcon name="chevron-left" :size="24" />
      </VxGlass>
    </div>

    <!-- 3 段顶部步骤条（严格复刻 AppSignup） -->
    <div class="vx-steps" aria-label="注册进度">
      <span v-for="n in 3" :key="n" class="vx-steps__bar" :class="{ 'is-on': n <= step }"></span>
    </div>

    <!-- 第 1 步：用户名与邮箱 -->
    <div v-if="step === 1" class="vx-step-body">
      <h1 class="vx-display">怎么称呼你</h1>
      <p class="vx-callout vx-step-sub">填一个名字和常用邮箱，用来收验证码</p>

      <div class="vx-step-fields">
        <div class="vx-field">
          <VxIcon name="at-sign" :size="20" class="vx-ic" />
          <input v-model.trim="form.username" type="text" maxlength="30" placeholder="登录用户名（2-20 位）" aria-label="登录用户名" />
        </div>
        <div class="vx-field">
          <VxIcon name="user" :size="20" class="vx-ic" />
          <input v-model.trim="form.nickName" type="text" maxlength="30" placeholder="大家怎么叫你（昵称，选填）" aria-label="昵称" />
        </div>
        <div class="vx-field">
          <VxIcon name="mail" :size="20" class="vx-ic" />
          <input v-model.trim="form.email" type="email" autocomplete="email" placeholder="常用邮箱" aria-label="常用邮箱" />
        </div>
      </div>

      <p v-if="errorMsg" class="vx-field-err" role="alert">{{ errorMsg }}</p>

      <button type="button" class="vx-btn-solid vx-step-btn" :disabled="busy" @click="nextFromStep1">
        {{ busy ? '正在发验证码…' : '下一步' }}
      </button>

      <div class="vx-step-art" aria-hidden="true">
        <VxGlassIcon name="me" :size="120" />
      </div>
    </div>

    <!-- 第 2 步：6 位邮箱验证码（满 6 位自动下一步） -->
    <div v-else-if="step === 2" class="vx-step-body">
      <h1 class="vx-display">看一眼你的邮箱</h1>
      <p class="vx-callout vx-step-sub">
        验证码寄到了 {{ form.email }}<br />5 分钟内有效
      </p>

      <div class="vx-otp-row" @paste.prevent="onPasteOtp">
        <input
          v-for="(_, idx) in 6"
          :key="idx"
          :ref="(el) => { otpRefs[idx] = el }"
          :value="otpDigits[idx]"
          type="text"
          inputmode="numeric"
          maxlength="1"
          class="vx-otp-box"
          :aria-label="`第 ${idx + 1} 位验证码`"
          @input="onOtpInput(idx, $event)"
          @keydown="onOtpKeydown(idx, $event)"
        />
      </div>

      <button
        type="button"
        class="vx-btn-text vx-resend"
        :disabled="countdown > 0 || busy"
        @click="resendCode"
      >
        {{ countdown > 0 ? `${countdown} 秒后可以重发` : '重新发送验证码' }}
      </button>

      <p v-if="errorMsg" class="vx-field-err" role="alert">{{ errorMsg }}</p>

      <button
        type="button"
        class="vx-btn-solid vx-step-btn"
        :disabled="form.code.length < 6"
        @click="step = 3"
      >
        下一步
      </button>

      <div class="vx-step-art" aria-hidden="true">
        <VxGlassIcon name="mail" :size="124" />
      </div>
    </div>

    <!-- 第 3 步：设置密码 -->
    <div v-else class="vx-step-body">
      <h1 class="vx-display">设个密码</h1>
      <p class="vx-callout vx-step-sub">以后用账号、邮箱和密码都能登</p>

      <div class="vx-step-fields">
        <div class="vx-field">
          <VxIcon name="lock" :size="20" class="vx-ic" />
          <input
            v-model="form.password"
            :type="showPwd ? 'text' : 'password'"
            autocomplete="new-password"
            placeholder="新密码"
            aria-label="新密码"
          />
          <button type="button" class="vx-eye-btn" :aria-label="showPwd ? '隐藏密码' : '显示密码'" @click="showPwd = !showPwd">
            <VxIcon name="eye" :size="20" />
          </button>
        </div>
      </div>

      <ul class="vx-pwd-rules">
        <li v-for="r in rules" :key="r.label" :class="{ 'is-ok': r.ok }">
          <span class="vx-rule-dot">
            <VxIcon v-if="r.ok" name="check" :size="14" />
          </span>
          <span>{{ r.label }}</span>
        </li>
      </ul>

      <p v-if="errorMsg" class="vx-field-err" role="alert">{{ errorMsg }}</p>

      <button type="button" class="vx-btn-solid vx-step-btn" :disabled="busy || !allRulesOk" @click="submitSignup">
        {{ busy ? '正在创建账号…' : '完成注册' }}
      </button>

      <div class="vx-step-art" aria-hidden="true">
        <VxGlassIcon name="lock" :size="120" />
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { checkRegisterAvailability, register, sendEmailCode } from '@/screen/entities/auth/api'
import feedback from '@/utils/feedback'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'

const router = useRouter()
const auth = useAuthStore()

const step = ref(1)
const busy = ref(false)
const showPwd = ref(false)
const errorMsg = ref('')
const countdown = ref(0)
let timer = 0

const form = reactive({
  username: '',
  nickName: '',
  email: '',
  code: '',
  password: ''
})

const otpRefs = []
const otpDigits = computed(() => Array.from({ length: 6 }, (_, i) => form.code[i] || ''))

const rules = computed(() => [
  { label: '8 到 20 位', ok: form.password.length >= 8 && form.password.length <= 20 },
  { label: '有字母，也有数字', ok: /[A-Za-z]/.test(form.password) && /\d/.test(form.password) },
  { label: '没有空格', ok: form.password.length > 0 && !/\s/.test(form.password) }
])
const allRulesOk = computed(() => rules.value.every((r) => r.ok))

function startCountdown() {
  countdown.value = 60
  clearInterval(timer)
  timer = window.setInterval(() => {
    if (countdown.value <= 1) {
      countdown.value = 0
      clearInterval(timer)
    } else {
      countdown.value -= 1
    }
  }, 1000)
}

function handleBack() {
  errorMsg.value = ''
  if (step.value > 1) step.value -= 1
  else router.push('/login')
}

async function nextFromStep1() {
  errorMsg.value = ''
  if (!/^[A-Za-z0-9_]{2,20}$/.test(form.username)) {
    errorMsg.value = '用户名填 2 到 20 位字母、数字或下划线'
    return
  }
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email)) {
    errorMsg.value = '邮箱格式好像不太对'
    return
  }
  busy.value = true
  try {
    const avail = await checkRegisterAvailability({ username: form.username, email: form.email })
    if (avail && avail.username === false) { errorMsg.value = '这个用户名已经有人用了'; return }
    if (avail && avail.email === false) { errorMsg.value = '这个邮箱已经注册过'; return }
    await sendEmailCode(form.email, 'REGISTER')
    startCountdown()
    step.value = 2
    await nextTick()
    otpRefs[0]?.focus()
  } catch (err) {
    errorMsg.value = err?.message || '验证码没发出去，稍后再试'
  } finally {
    busy.value = false
  }
}

async function resendCode() {
  if (countdown.value > 0 || busy.value) return
  errorMsg.value = ''
  busy.value = true
  try {
    await sendEmailCode(form.email, 'REGISTER')
    startCountdown()
    feedback.success('验证码重新发过去了')
  } catch (err) {
    errorMsg.value = err?.message || '发送失败，稍后再试'
  } finally {
    busy.value = false
  }
}

function setOtpAt(idx, ch) {
  const arr = otpDigits.value.slice()
  arr[idx] = ch
  form.code = arr.join('').slice(0, 6)
}

function onOtpInput(idx, e) {
  const raw = String(e.target.value || '').replace(/\D/g, '')
  if (!raw) {
    setOtpAt(idx, '')
    return
  }
  if (raw.length > 1) {
    form.code = raw.slice(0, 6)
    const nextIdx = Math.min(5, form.code.length)
    otpRefs[nextIdx]?.focus()
  } else {
    setOtpAt(idx, raw)
    if (idx < 5) otpRefs[idx + 1]?.focus()
  }
  if (form.code.length === 6) {
    errorMsg.value = ''
    setTimeout(() => { if (step.value === 2 && form.code.length === 6) step.value = 3 }, 180)
  }
}

function onOtpKeydown(idx, e) {
  if (e.key === 'Backspace' && !otpDigits.value[idx] && idx > 0) {
    otpRefs[idx - 1]?.focus()
    setOtpAt(idx - 1, '')
  }
}

function onPasteOtp(e) {
  const digits = (e.clipboardData?.getData('text') || '').replace(/\D/g, '').slice(0, 6)
  if (!digits) return
  form.code = digits
  if (digits.length === 6) step.value = 3
  else otpRefs[digits.length]?.focus()
}

async function submitSignup() {
  if (!allRulesOk.value || busy.value) return
  errorMsg.value = ''
  busy.value = true
  try {
    const res = await register({
      username: form.username,
      nickName: form.nickName || form.username,
      email: form.email,
      emailCode: form.code,
      code: form.code,
      password: form.password
    })
    if (res?.access_token) {
      auth.setToken(res.access_token, res.expires_in)
      await auth.fetchUser().catch(() => {})
      await router.replace('/')
    } else {
      feedback.success('账号建好了，现在登录吧')
      await router.replace('/login')
    }
  } catch (err) {
    errorMsg.value = err?.message || '注册没成功，检查一下信息再试'
  } finally {
    busy.value = false
  }
}

onBeforeUnmount(() => clearInterval(timer))
</script>

<style scoped>
.vx-signup {
  min-height: 100%;
  display: flex;
  flex-direction: column;
}

.vx-signup-top {
  margin-bottom: 18px;
}

.vx-back-circle {
  width: 46px;
  height: 46px;
  color: var(--ink);
}

.vx-steps {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
  margin-bottom: 34px;
}

.vx-steps__bar {
  height: 5px;
  border-radius: 3px;
  background: var(--fill);
  transition: background .25s ease;
}

.vx-steps__bar.is-on {
  background: var(--seed);
}

.vx-step-body {
  position: relative;
  flex: 1;
  display: flex;
  flex-direction: column;
}

.vx-step-sub {
  margin: 10px 0 24px;
  color: var(--sub);
}

.vx-step-fields {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-ic {
  color: var(--sub);
}

.vx-eye-btn {
  width: 44px;
  height: 44px;
  margin-right: -8px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--sub);
}

.vx-otp-row {
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 8px;
  margin-bottom: 12px;
}

.vx-otp-box {
  height: 58px;
  width: 100%;
  border: 0;
  outline: 0;
  border-radius: 18px;
  background: var(--card);
  box-shadow: var(--vx-sh-card);
  text-align: center;
  font-size: 24px;
  font-weight: 600;
  color: var(--ink);
  caret-color: var(--seed);
}

.vx-resend {
  align-self: flex-start;
  padding-left: 0;
  margin-bottom: 12px;
}

.vx-pwd-rules {
  list-style: none;
  margin: 16px 0 4px;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-pwd-rules li {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 14px;
  color: var(--sub);
}

.vx-pwd-rules li.is-ok {
  color: var(--ink);
}

.vx-rule-dot {
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: var(--fill);
  color: var(--btnT);
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-pwd-rules li.is-ok .vx-rule-dot {
  background: var(--btn);
}

.vx-step-btn {
  width: 100%;
  margin-top: 18px;
}

.vx-step-art {
  margin-top: auto;
  padding-top: 32px;
  align-self: flex-end;
  opacity: .92;
  pointer-events: none;
}
</style>
