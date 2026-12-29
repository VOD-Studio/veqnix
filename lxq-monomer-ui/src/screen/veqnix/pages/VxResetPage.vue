<template>
  <div class="vx-page is-form vx-reset auth-frame__body">
    <div class="vx-reset-top">
      <VxGlass tag="button" type="button" class="vx-back-circle vx-tap" :radius="23" aria-label="返回" @click="handleBack">
        <VxIcon name="chevron-left" :size="24" />
      </VxGlass>
      <router-link to="/" class="vx-auth-home site-header__brand vx-tap" aria-label="返回首页">
        <VxIcon name="home" :size="18" />
        <span>首页</span>
      </router-link>
    </div>

    <div class="vx-reset-icon">
      <VxGlassIcon name="lock" :size="68" />
    </div>

    <h1 class="vx-display">换个新密码</h1>
    <p v-if="!needsEmail" class="vx-callout vx-reset-sub">验证码将发往绑定邮箱，5 分钟内有效</p>

    <div v-if="needsEmail" class="vx-card vx-need-email">
      <p class="vx-body" style="margin: 0 0 14px; color: var(--sub);">
        找回密码需要使用已验证的邮箱。你的账号还没有绑定邮箱。
      </p>
      <router-link class="vx-btn-solid vx-need-link" :to="{ name: 'UserCenter', query: { tab: 'security', method: 'email' } }">
        前往账户安全绑定邮箱
      </router-link>
    </div>

    <form v-else class="vx-reset-form" novalidate @submit.prevent="submit">
      <div class="vx-field">
        <VxIcon name="mail" :size="20" class="vx-ic" />
        <input v-model.trim="form.email" type="email" autocomplete="email" placeholder="绑定的邮箱" aria-label="绑定邮箱" />
        <button type="button" class="vx-btn-text vx-send-btn" :disabled="sending || countdown > 0" @click="sendCode">
          {{ countdown > 0 ? `${countdown}s` : '发验证码' }}
        </button>
      </div>

      <div class="vx-field">
        <VxIcon name="hash" :size="20" class="vx-ic" />
        <input v-model.trim="form.code" type="text" inputmode="numeric" autocomplete="one-time-code" maxlength="6" placeholder="6 位验证码" aria-label="邮箱验证码" />
      </div>

      <div class="vx-field">
        <VxIcon name="lock" :size="20" class="vx-ic" />
        <input
          v-model="form.password"
          :type="showPwd ? 'text' : 'password'"
          autocomplete="new-password"
          maxlength="20"
          placeholder="新密码（8-20 位，含字母和数字）"
          aria-label="新密码"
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
          placeholder="再次输入新密码"
          aria-label="确认新密码"
        />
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

      <button type="submit" class="vx-btn-solid vx-reset-submit" :disabled="submitting || !allRulesOk">
        {{ submitting ? '正在重置密码…' : '重置密码' }}
      </button>
    </form>

    <div class="vx-reset-links">
      <p v-if="!auth.isLoggedIn" class="vx-caption vx-reset-help">
        还没绑定邮箱？
        <router-link :to="{ name: 'UserLogin', query: { redirect: '/me?tab=security&method=email' } }">
          使用第三方账号登录后绑定
        </router-link>
      </p>
      <router-link v-if="auth.isLoggedIn" class="vx-btn-text vx-back-link" :to="{ name: 'UserCenter', query: { tab: 'security' } }">
        返回账户安全
      </router-link>
      <router-link v-else class="vx-btn-text vx-back-link" :to="{ path: '/login', query: { redirect: route.query.redirect } }">
        返回登录
      </router-link>
    </div>
  </div>
</template>

<script setup>
import { computed, inject, onBeforeUnmount, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { resetPassword, sendEmailCode } from '@/screen/entities/auth/api'
import feedback from '@/utils/feedback'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const goBack = inject('vx-go-back', null)

const needsEmail = computed(() => Boolean(auth.userInfo) && !auth.hasVerifiedEmail)
const initialEmail = typeof route.query.email === 'string' && route.query.email
  ? route.query.email
  : (auth.hasVerifiedEmail ? auth.userInfo.email : '')

const form = reactive({ email: initialEmail, code: '', password: '', confirmPassword: '' })
const showPwd = ref(false)
const sending = ref(false)
const submitting = ref(false)
const countdown = ref(0)
const errorMsg = ref('')
let timer = 0

const rules = computed(() => [
  { label: '8 到 20 位', ok: form.password.length >= 8 && form.password.length <= 20 },
  { label: '有字母，也有数字', ok: /[A-Za-z]/.test(form.password) && /\d/.test(form.password) },
  { label: '没有空格', ok: form.password.length > 0 && !/\s/.test(form.password) },
  { label: '两次输入一致', ok: Boolean(form.confirmPassword) && form.password === form.confirmPassword }
])
const allRulesOk = computed(() => rules.value.every((r) => r.ok))

function handleBack() {
  const fallback = auth.isLoggedIn ? '/me?tab=security' : '/login'
  if (goBack) goBack(fallback)
  else if (window.history.length > 1) router.back()
  else router.replace(fallback)
}

async function sendCode() {
  errorMsg.value = ''
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email)) {
    errorMsg.value = '邮箱格式不正确'
    return
  }
  sending.value = true
  try {
    await sendEmailCode(form.email, 'RESET_PASSWORD')
    feedback.success('验证码已发出')
    countdown.value = 60
    clearInterval(timer)
    timer = window.setInterval(() => {
      if (countdown.value <= 1) { countdown.value = 0; clearInterval(timer); timer = 0 }
      else countdown.value -= 1
    }, 1000)
  } catch (err) {
    errorMsg.value = err?.message || '验证码没发出去，稍后再试'
  } finally {
    sending.value = false
  }
}

async function submit() {
  errorMsg.value = ''
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email)) {
    errorMsg.value = '邮箱格式不正确'
    return
  }
  if (!/^\d{6}$/.test(form.code)) {
    errorMsg.value = '请输入 6 位邮箱验证码'
    return
  }
  if (!/^(?=.*[A-Za-z])(?=.*\d)\S{8,20}$/.test(form.password)) {
    errorMsg.value = '密码需为 8-20 位，且同时包含字母和数字，不能含有空格'
    return
  }
  if (form.password !== form.confirmPassword) {
    errorMsg.value = '两次输入的密码不一致'
    return
  }
  submitting.value = true
  const token = auth.token
  const resettingCurrentAccount = auth.hasVerifiedEmail
    && auth.userInfo.email?.toLowerCase() === form.email.toLowerCase()
  try {
    await resetPassword({
      email: form.email,
      code: form.code,
      password: form.password,
      confirmPassword: form.confirmPassword
    })
    if (resettingCurrentAccount && token === auth.token) auth.logout()
    if (auth.isLoggedIn) {
      Object.assign(form, { code: '', password: '', confirmPassword: '' })
      feedback.success('密码已重置。')
      return
    }
    await router.replace({ name: 'UserLogin', query: { reset: '1', redirect: route.query.redirect } })
  } catch (err) {
    errorMsg.value = err?.message || '密码重置失败'
  } finally {
    submitting.value = false
  }
}

onBeforeUnmount(() => clearInterval(timer))
</script>

<style scoped>
.vx-reset-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 18px;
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

.vx-reset-icon {
  margin-bottom: 12px;
}

.vx-reset-sub {
  margin: 6px 0 20px;
  color: var(--sub);
}

.vx-need-email {
  padding: 20px;
  margin-top: 14px;
}

.vx-need-link {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 100%;
  text-decoration: none;
}

.vx-reset-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-ic {
  color: var(--sub);
  flex: none;
}

.vx-send-btn {
  flex: none;
  min-height: 44px;
  padding-right: 0;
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

.vx-pwd-rules {
  list-style: none;
  margin: 6px 0 4px;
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

.vx-reset-submit {
  width: 100%;
  margin-top: 8px;
}

.vx-reset-links {
  margin-top: 14px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
}

.vx-reset-help {
  margin: 0;
  text-align: center;
}

.vx-reset-help a {
  color: var(--on);
  text-decoration: underline;
  text-underline-offset: 3px;
}

.vx-back-link {
  display: inline-flex;
  align-items: center;
  min-height: 44px;
  text-decoration: none;
}
</style>
