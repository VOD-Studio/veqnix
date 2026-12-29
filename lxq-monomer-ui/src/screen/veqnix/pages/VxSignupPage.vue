<template>
  <div class="vx-page is-form vx-signup auth-frame__body">
    <div class="vx-signup-top">
      <VxGlass tag="button" type="button" class="vx-back-circle vx-tap" :radius="23" aria-label="返回" @click="handleBack">
        <VxIcon name="chevron-left" :size="24" />
      </VxGlass>
      <router-link to="/" class="vx-auth-home site-header__brand vx-tap" aria-label="返回首页">
        <VxIcon name="home" :size="18" />
        <span>首页</span>
      </router-link>
    </div>

    <!-- 3 段顶部步骤条 -->
    <div class="vx-steps" aria-label="注册进度">
      <span v-for="n in 3" :key="n" class="vx-steps__bar" :class="{ 'is-on': n <= step }"></span>
    </div>

    <!-- 第 1 步：账号、真实姓名、手机号与邮箱 -->
    <div v-if="step === 1" class="vx-step-body">
      <h1 class="vx-display">创建账号</h1>
      <p class="vx-callout vx-step-sub">一个账号使用 veqnix 的各项服务，先填写基础信息验证邮箱</p>

      <div class="vx-step-fields">
        <div class="vx-field">
          <VxIcon name="at-sign" :size="20" class="vx-ic" />
          <input
            v-model.trim="form.username"
            type="text"
            autocomplete="username"
            maxlength="20"
            placeholder="用户名（2-20 个字符）"
            aria-label="用户名"
          />
        </div>
        <div class="vx-field">
          <VxIcon name="user" :size="20" class="vx-ic" />
          <input
            v-model.trim="form.realName"
            type="text"
            autocomplete="name"
            maxlength="30"
            placeholder="真实姓名（1-30 个字符）"
            aria-label="真实姓名"
          />
        </div>
        <div class="vx-field">
          <VxIcon name="smartphone" :size="20" class="vx-ic" />
          <input
            v-model.trim="form.phone"
            type="tel"
            autocomplete="tel"
            inputmode="numeric"
            maxlength="11"
            placeholder="手机号码（中国大陆 11 位）"
            aria-label="手机号码"
          />
        </div>
        <div class="vx-field">
          <VxIcon name="mail" :size="20" class="vx-ic" />
          <input
            v-model.trim="form.email"
            type="email"
            autocomplete="email"
            maxlength="128"
            placeholder="常用邮箱"
            aria-label="邮箱"
          />
        </div>
      </div>

      <p v-if="errorMsg" class="vx-field-err" role="alert">{{ errorMsg }}</p>

      <button type="button" class="vx-btn-solid vx-step-btn" :disabled="busy" @click="nextFromStep1">
        {{ busy ? '正在发验证码…' : '下一步' }}
      </button>

      <!-- 第三方快捷注册/登录（保留第三方官方专属 logo） -->
      <nav v-if="visibleProviders.length || oauthWaiting || socialNotice" class="vx-signup-social social-sign-in" aria-label="其他登录方式">
        <p v-if="visibleProviders.length" class="vx-social-label" aria-hidden="true">其他登录方式</p>
        <div v-if="visibleProviders.length" class="vx-social-row">
          <button
            v-for="p in visibleProviders"
            :key="p.id"
            type="button"
            class="vx-social-btn vx-tap"
            :disabled="oauthWaiting"
            @click="loginWithProvider(p)"
          >
            <span v-if="p.id === 'qq' || p.id === 'qqandroid' || p.id === 'google'" class="vx-brand-logo-wrap" :class="`is-${p.id === 'google' ? 'google' : 'qq'}`" aria-hidden="true">
              <img v-if="p.id === 'qq' || p.id === 'qqandroid'" :src="qqLogo" width="18" height="18" alt="" class="vx-brand-logo" />
              <img v-else-if="p.id === 'google'" :src="googleLogo" width="18" height="18" alt="" class="vx-brand-logo" />
            </span>
            <span>{{ p.demo ? `${p.name} 登录演示` : p.id === 'qq' ? 'QQ 网页登录' : `${p.name} 登录` }}</span>
          </button>
        </div>
        <div v-if="oauthWaiting" role="status" class="vx-oauth-wait">
          <span class="vx-callout">
            {{ currentProvider === 'qqandroid' ? '请在手机 QQ 中确认授权' : '请在系统浏览器完成授权' }}
          </span>
          <button type="button" class="vx-btn-soft sm" @click="cancelOauth">取消授权</button>
        </div>
        <p v-else-if="socialNotice" class="vx-field-err" role="alert">{{ socialNotice }}</p>
      </nav>

      <div class="vx-signup-foot">
        <router-link class="vx-btn-text vx-foot-link" :to="{ path: '/login', query: { redirect: route.query.redirect } }">已有账号？直接登录</router-link>
        <div class="vx-legal-links">
          <a href="/privacy" @click.prevent="openPolicy('privacy')">隐私政策</a>
          <span aria-hidden="true">·</span>
          <a href="/terms" @click.prevent="openPolicy('terms')">用户服务协议</a>
        </div>
      </div>
    </div>

    <!-- 第 2 步：6 位邮箱验证码 -->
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
          class="vx-otp-box" @focus="$event.target.select()"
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
        :disabled="!/^\d{6}$/.test(form.code)"
        @click="step = 3"
      >
        下一步
      </button>

      <div class="vx-step-art" aria-hidden="true">
        <VxGlassIcon name="mail" :size="112" />
      </div>
    </div>

    <!-- 第 3 步：设置密码与确认密码 -->
    <div v-else class="vx-step-body">
      <h1 class="vx-display">设个密码</h1>
      <p class="vx-callout vx-step-sub">以后用账号、邮箱或手机号都能登录</p>

      <div class="vx-step-fields">
        <div class="vx-field">
          <VxIcon name="lock" :size="20" class="vx-ic" />
          <input
            v-model="form.password"
            :type="showPwd ? 'text' : 'password'"
            autocomplete="new-password"
            maxlength="20"
            placeholder="新密码（8-20 位，含字母和数字）"
            aria-label="密码"
          />
          <button type="button" class="vx-eye-btn" :aria-label="showPwd ? '隐藏密码' : '显示密码'" @click="showPwd = !showPwd">
            <VxIcon name="eye" :size="20" />
          </button>
        </div>

        <div class="vx-field">
          <VxIcon name="lock" :size="20" class="vx-ic" />
          <input
            v-model="form.confirmPassword"
            :type="showPwd ? 'text' : 'password'"
            autocomplete="new-password"
            maxlength="20"
            placeholder="再次输入密码"
            aria-label="确认密码"
          />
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
        <VxGlassIcon name="lock" :size="110" />
      </div>
    </div>
  </div>
</template>

<script setup>
import { inject as injectPolicy } from 'vue'
const openPolicy = injectPolicy('open-policy', () => {})
import { computed, inject, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { checkRegisterAvailability, getSocialProviders, register, sendEmailCode } from '@/screen/entities/auth/api'
import { completeSocialLogin, useAppAuthorization } from '@/screen/features/user-auth/appAuth'
import { supports } from '@/screen/shared/native'
import feedback from '@/utils/feedback'
import googleLogo from '@/assets/logo/google-connect.svg'
import qqLogo from '@/assets/logo/qq-login-small.png'
import { useBackLayer } from '../composables/useBackLayer'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const goBack = inject('vx-go-back', null)
const { authorize, waiting: oauthWaiting, cancel: cancelOauth } = useAppAuthorization()

const step = ref(1)
const busy = ref(false)
const showPwd = ref(false)
const errorMsg = ref('')
const socialNotice = ref('')
const currentProvider = ref('')
const providers = ref([])
const showWebQq = ref(false)
const countdown = ref(0)
let timer = 0

const form = reactive({
  username: '',
  realName: '',
  phone: '',
  email: '',
  code: '',
  password: '',
  confirmPassword: ''
})

const otpRefs = []
const otpDigits = computed(() => Array.from({ length: 6 }, (_, i) => form.code[i]?.trim() || ''))

const visibleProviders = computed(() => (
  showWebQq.value || !providers.value.some((p) => p.id === 'qqandroid')
    ? providers.value
    : providers.value.filter((p) => p.id !== 'qq')
))

const rules = computed(() => [
  { label: '8 到 20 位', ok: form.password.length >= 8 && form.password.length <= 20 },
  { label: '有字母，也有数字', ok: /[A-Za-z]/.test(form.password) && /\d/.test(form.password) },
  { label: '没有空格', ok: form.password.length > 0 && !/\s/.test(form.password) },
  { label: '两次输入一致', ok: Boolean(form.confirmPassword) && form.password === form.confirmPassword }
])
const allRulesOk = computed(() => rules.value.every((r) => r.ok))

// 第 2、3 步按系统返回键先回上一步，不直接退回登录页
useBackLayer(
  computed(() => step.value > 1),
  () => {
    errorMsg.value = ''
    step.value = Math.max(1, step.value - 1)
  }
)

function startCountdown() {
  countdown.value = 60
  clearInterval(timer)
  timer = window.setInterval(() => {
    if (countdown.value <= 1) {
      countdown.value = 0
      clearInterval(timer)
      timer = 0
    } else {
      countdown.value -= 1
    }
  }, 1000)
}

function handleBack() {
  errorMsg.value = ''
  if (step.value > 1) {
    step.value -= 1
    return
  }
  if (goBack) goBack('/login')
  else if (window.history.length > 1) router.back()
  else router.replace('/login')
}

async function nextFromStep1() {
  errorMsg.value = ''
  if (!/^.{2,20}$/.test(form.username)) {
    errorMsg.value = '用户名应为 2-20 个字符'
    return
  }
  if (!form.realName || form.realName.length > 30) {
    errorMsg.value = '请输入 1-30 个字符的真实姓名'
    return
  }
  if (!/^1[3-9]\d{9}$/.test(form.phone)) {
    errorMsg.value = '请输入正确的中国大陆手机号'
    return
  }
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email)) {
    errorMsg.value = '邮箱格式不正确'
    return
  }
  busy.value = true
  try {
    try {
      const avail = await checkRegisterAvailability({ username: form.username })
      if (avail && avail.username === false) {
        errorMsg.value = '该用户名已被注册'
        return
      }
    } catch { /* 预检失败静默，提交时后端唯一性校验兜底 */ }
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

function destination() {
  const target = route.query.redirect
  return typeof target === 'string' && /^\/(?!\/)/.test(target) && !target.includes('\\') ? target : '/'
}

function setOtpAt(idx, ch) {
  const arr = otpDigits.value.slice()
  arr[idx] = ch
  form.code = arr.map(digit => digit || ' ').join('').trimEnd()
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
  if (/^\d{6}$/.test(form.code)) {
    errorMsg.value = ''
    setTimeout(() => { if (step.value === 2 && /^\d{6}$/.test(form.code)) step.value = 3 }, 180)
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
  if (busy.value) return
  if (!/^\d{6}$/.test(form.code)) { errorMsg.value = '请输入 6 位邮箱验证码'; return }
  if (!/^(?=.*[A-Za-z])(?=.*\d)\S{8,20}$/.test(form.password)) {
    errorMsg.value = '密码需为 8-20 位，且同时包含字母和数字'
    return
  }
  if (form.password !== form.confirmPassword) {
    errorMsg.value = '两次输入的密码不一致'
    return
  }
  errorMsg.value = ''
  busy.value = true
  try {
    const res = await register({
      username: form.username,
      realName: form.realName,
      phone: form.phone,
      email: form.email,
      code: form.code,
      password: form.password,
      confirmPassword: form.confirmPassword
    })
    if (res?.access_token) {
      auth.setToken(res.access_token, res.expires_in)
      await auth.fetchUser().catch(() => {})
      await router.replace(destination())
    } else {
      await router.replace({ name: 'UserLogin', query: { registered: '1', redirect: route.query.redirect } })
    }
  } catch (err) {
    errorMsg.value = err?.message || '注册失败，请稍后重试'
  } finally {
    busy.value = false
  }
}

async function loginWithProvider(provider) {
  if (oauthWaiting.value) return
  socialNotice.value = ''
  currentProvider.value = provider.id
  try {
    const data = await authorize(provider.id, 'login', { redirect: destination() })
    await completeSocialLogin(auth, router, data, { provider: provider.id, providerName: provider.name, redirect: destination() })
  } catch (err) {
    if (provider.id === 'qqandroid') showWebQq.value = true
    socialNotice.value = err?.message || '授权失败，请重新尝试。'
  }
}

onMounted(async () => {
  try {
    const data = await getSocialProviders()
    if (Array.isArray(data)) {
      const mobile = data.find((item) => item?.id === 'qqandroid' && item.available)
      const native = mobile && await supports('qqandroid').catch(() => false)
      const options = data.filter((p) => p?.available && p.name && ['qq', 'google'].includes(p.id))
      providers.value = native ? [{ ...mobile, name: 'QQ' }, ...options] : options
    }
  } catch { /* ignore */ }
})

onBeforeUnmount(() => clearInterval(timer))
</script>

<style scoped>
.vx-signup {
  min-height: 100%;
  display: flex;
  flex-direction: column;
}

.vx-signup-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 16px;
}

.vx-back-circle {
  width: 46px;
  height: 46px;
  color: var(--ink);
}

.vx-auth-home {
  height: 44px;
  padding: 0 14px;
  border-radius: 22px;
  background: var(--fill);
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--ink);
  font-size: 14px;
  font-weight: 600;
  text-decoration: none;
}

.vx-steps {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 8px;
  margin-bottom: 26px;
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
  margin: 8px 0 20px;
  color: var(--sub);
}

.vx-step-fields {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-ic {
  color: var(--sub);
  flex: none;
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

.vx-step-btn {
  width: 100%;
  margin-top: 18px;
}

.vx-otp-row {
  display: grid;
  grid-template-columns: repeat(6, minmax(0, 1fr));
  gap: 8px;
  margin-bottom: 14px;
}

.vx-otp-box {
  height: 54px;
  width: 100%;
  border-radius: 16px;
  background: var(--card);
  box-shadow: var(--vx-sh-card);
  text-align: center;
  font-size: 22px;
  font-weight: 700;
  color: var(--ink);
}

.vx-resend {
  align-self: flex-start;
  min-height: 44px;
  padding: 0;
}

.vx-pwd-rules {
  list-style: none;
  margin: 14px 0 0;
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

.vx-step-art {
  margin-top: auto;
  padding-top: 24px;
  display: flex;
  justify-content: center;
  opacity: .9;
}

.vx-signup-social {
  margin-top: 18px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-social-label {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 0;
  color: var(--sub);
  font-size: 13px;
  line-height: 18px;
}

.vx-social-label::before,
.vx-social-label::after {
  content: '';
  flex: 1;
  height: 1px;
  background: color-mix(in srgb, var(--ink) 10%, transparent);
}

.vx-social-row {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.vx-social-btn {
  flex: 1 1 130px;
  min-height: 48px;
  padding: 0 16px;
  border-radius: 999px;
  border: 1px solid color-mix(in srgb, var(--ink) 11%, transparent);
  background: var(--card);
  color: var(--ink);
  font-size: 15px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  box-shadow: var(--vx-sh-card);
}

.vx-social-btn:disabled {
  opacity: .55;
}

.vx-brand-logo-wrap {
  width: 22px;
  height: 22px;
  border-radius: 50%;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
}

.vx-brand-logo {
  display: block;
  width: 18px;
  height: 18px;
  object-fit: contain;
}

:global(html[data-veqnix-mode="dark"]) .vx-brand-logo-wrap.is-qq {
  background: rgba(255, 255, 255, .94);
  padding: 2px;
}

.vx-oauth-wait {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 10px 14px;
  border-radius: 18px;
  background: var(--fill);
  color: var(--sub);
}

.vx-signup-foot {
  margin-top: 14px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}

.vx-foot-link {
  display: inline-flex;
  align-items: center;
  min-height: 44px;
  text-decoration: none;
}

.vx-legal-links {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  font-size: 13px;
  color: var(--sub);
}

.vx-legal-links a {
  display: inline-flex;
  align-items: center;
  min-height: 44px;
  color: var(--sub);
  text-decoration: underline;
  text-underline-offset: 3px;
}
</style>
