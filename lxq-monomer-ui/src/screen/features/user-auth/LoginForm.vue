<template>
  <form
    class="login-form"
    :class="{ 'login-form--editorial': editorial, 'login-form--prominent': prominent }"
    novalidate
    :aria-busy="submitting"
    @submit.prevent="onSubmit"
  >
    <div class="login-form__field">
      <label class="login-form__label" for="login-username">{{ cloud ? '账号' : '登录账号、邮箱或手机号' }}</label>
      <AppIcon v-if="cloud" name="user" class="login-form__lead-icon" :size="21" />
      <input
        id="login-username"
        ref="usernameInput"
        v-model.trim="form.username"
        class="login-form__input"
        :class="{ 'is-error': errors.username }"
        type="text"
        autocomplete="username"
        :aria-label="cloud ? '登录账号、邮箱或手机号' : undefined"
        :enterkeyhint="prominent ? 'next' : undefined"
        @keydown.enter="prominent && !$event.isComposing && ($event.preventDefault(), passwordInput?.focus())"
        autocapitalize="none"
        spellcheck="false"
        :placeholder="cloud ? '账号、邮箱或手机号' : '登录账号 / 邮箱 / 手机号'"
        :aria-invalid="Boolean(errors.username)"
        :aria-describedby="errors.username ? 'login-username-error' : undefined"
        @blur="validate('username')"
      />
      <p v-if="editorial || errors.username" id="login-username-error" class="login-form__error"
         :class="{ 'is-empty': !errors.username }">{{ errors.username }}</p>
    </div>

    <div class="login-form__field">
      <div class="login-form__field-header">
        <label class="login-form__label" for="login-password">密码</label>
        <router-link v-if="editorial" :to="{ path: '/forgot-password', query: { redirect: route.query.redirect } }">忘记密码？</router-link>
      </div>
      <div class="login-form__password">
        <AppIcon v-if="cloud" name="lock" class="login-form__lead-icon" :size="21" />
        <input
          id="login-password"
          ref="passwordInput"
          v-model="form.password"
          class="login-form__input"
          :class="{ 'is-error': errors.password }"
          :type="passwordVisible ? 'text' : 'password'"
          autocomplete="current-password"
          :enterkeyhint="prominent ? (captcha.enabled ? 'next' : 'done') : undefined"
          @keydown.enter="prominent && captcha.enabled && !$event.isComposing && ($event.preventDefault(), codeInputRef?.focus())"
          :placeholder="editorial && !cloud ? undefined : '请输入密码'"
          :aria-invalid="Boolean(errors.password)"
          :aria-describedby="errors.password ? 'login-password-error' : undefined"
          @blur="validate('password')"
        />
        <button type="button" class="login-form__password-toggle" aria-label="显示密码" aria-controls="login-password"
                :aria-pressed="passwordVisible" @click="passwordVisible = !passwordVisible">
          <AppIcon :key="passwordVisible" :name="passwordVisible ? 'eye-off' : 'eye'" :size="18" />
        </button>
      </div>
      <p v-if="editorial || errors.password" id="login-password-error" class="login-form__error"
         :class="{ 'is-empty': !errors.password }">{{ errors.password }}</p>
    </div>

    <!-- math 型验证码结果恒为非负整数，用数字键盘；若后端改 char 型需去掉 inputmode/maxlength -->
    <div v-if="captcha.enabled" class="login-form__field">
      <label class="login-form__label" for="login-code">验证码</label>
      <div class="login-form__captcha">
        <input
          id="login-code"
          ref="codeInputRef"
          v-model.trim="form.code"
          class="login-form__input"
          :class="{ 'is-error': errors.code }"
          type="text"
          inputmode="numeric"
          autocomplete="off" :enterkeyhint="prominent ? 'done' : undefined"
          maxlength="4"
          placeholder="计算结果"
          :aria-invalid="Boolean(errors.code)"
          :aria-describedby="errors.code ? 'login-code-error' : undefined"
          @blur="validate('code')"
        />
        <button
          type="button"
          class="login-form__captcha-btn"
          :disabled="captcha.loading"
          title="看不清？点击刷新"
          aria-label="点击刷新验证码"
          @click="loadCaptcha()"
        >
          <span class="login-form__captcha-frame">
            <img v-if="captcha.img && !captcha.loading" :key="captcha.uuid" :src="captcha.img" alt="算式验证码" />
            <span v-else class="login-form__captcha-tip">{{ captcha.loading ? '加载中…' : '刷新验证码' }}</span>
          </span>
        </button>
      </div>
      <p v-if="editorial || errors.code" id="login-code-error" class="login-form__error"
         :class="{ 'is-empty': !errors.code }">{{ errors.code }}</p>
    </div>
    <p v-if="captcha.error" class="login-form__captcha-status" role="status">
      {{ captcha.error }} <button type="button" :disabled="captcha.loading" @click="loadCaptcha()">重试</button>
    </p>
    <p v-else-if="!captcha.enabled && captcha.loading" class="login-form__captcha-status" role="status">正在加载登录验证…</p>

    <AppButton class="login-form__submit" native-type="submit" block :loading="submitting" :disabled="!captcha.ready || captcha.loading">
      {{ submitting ? '正在登录…' : '登录' }}
      <AppIcon v-if="cloud && !submitting" name="arrow-right" :size="20" />
    </AppButton>

    <p v-if="editorial && !cloud" class="login-form__switch">还没有账号？ <router-link :to="{ path: '/register', query: { redirect: route.query.redirect } }">注册</router-link></p>
    <div v-else-if="!editorial" class="login-form__links">
      <router-link :to="{ path: '/forgot-password', query: { redirect: route.query.redirect } }">忘记密码？</router-link>
      <router-link :to="{ path: '/register', query: { redirect: route.query.redirect } }">创建账号</router-link>
    </div>

    <SocialSignIn v-if="social" :redirect="loginDestination()" />
  </form>
</template>

<script setup>
import feedback from '@/utils/feedback'
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getCaptcha, login, revokeSession } from '@/screen/entities/auth/api'
import { getToken } from '@/screen/shared/api/token'
import { useAuthStore } from '@/screen/app/store/auth'
import { useThemeStore } from '@/screen/app/store/theme'
import { inApp } from '@/screen/shared/native'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import SocialSignIn from './SocialSignIn.vue'

// 统一登录表单：用户门户 /login 与 HR /hr/login 共用，仅默认跳转不同
const props = defineProps({
  defaultRedirect: { type: String, default: '/me' },
  social: { type: Boolean, default: false },
  editorial: { type: Boolean, default: false },
  prominent: { type: Boolean, default: false }
})

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const theme = useThemeStore()
const cloud = computed(() => !inApp && theme.isCloud)

const form = reactive({ username: '', password: '', code: '' })
const errors = reactive({ username: '', password: '', code: '' })
const submitting = ref(false)
const passwordVisible = ref(false)
const usernameInput = ref(null)
const passwordInput = ref(null)
const codeInputRef = ref(null)
// 验证码图片随 /code 下发，uuid 对应 Redis 键 2 分钟内一次性有效（读后即删，失败必须刷新）
const captcha = reactive({ enabled: false, uuid: '', img: '', loading: false, ready: false, error: '' })

function validate(key) {
  if (key === 'code') {
    errors.code = form.code ? '' : '请输入验证码'
    return
  }
  errors[key] = form[key] ? '' : key === 'username' ? '请输入登录账号、邮箱或手机号' : '请输入密码'
}

async function loadCaptcha({ focus = false } = {}) {
  if (captcha.loading) return
  captcha.loading = true
  captcha.ready = false
  captcha.error = ''
  captcha.img = ''
  captcha.uuid = ''
  form.code = ''
  errors.code = ''
  try {
    const data = await getCaptcha()
    if (typeof data?.captchaEnabled !== 'boolean') throw new Error('无法确认登录验证状态')
    captcha.enabled = data.captchaEnabled
    if (captcha.enabled && (!data.uuid || !data.img)) throw new Error('未获取到验证码')
    captcha.uuid = data?.uuid || ''
    captcha.img = data?.img ? `data:image/jpeg;base64,${data.img}` : ''
    captcha.ready = true
    if (focus) {
      await nextTick()
      codeInputRef.value?.focus()
    }
  } catch {
    captcha.error = navigator.onLine ? '登录验证暂时无法加载。' : '当前离线，联网后可重新加载验证。'
  } finally {
    captcha.loading = false
  }
}

onMounted(() => loadCaptcha())
let left = false
onBeforeUnmount(() => { left = true })

async function onSubmit() {
  if (submitting.value || !captcha.ready || captcha.loading) return
  validate('username')
  validate('password')
  if (captcha.enabled) validate('code')
  const invalid = errors.username ? usernameInput : errors.password ? passwordInput : errors.code ? codeInputRef : null
  if (invalid) {
    await nextTick()
    invalid.value?.focus()
    return
  }

  submitting.value = true
  const original = getToken()
  try {
    const data = await login(form.username, form.password, form.code, captcha.uuid)
    // 登录页可能已关闭，或用户已经通过另一种方式登录。迟到的会话不能顶替新账号。
    if (left || getToken() !== original) {
      if (data?.access_token && data.access_token !== getToken()) revokeSession(data.access_token).catch(() => {})
      return
    }
    if (!data?.access_token) {
      throw new Error('登录响应异常，请稍后重试')
    }
    auth.setToken(data.access_token, data.expires_in)
    // 登录后拉用户信息/权限，失败不阻塞跳转（页面内会再兜底）
    try { await auth.fetchUser() } catch { /* 权限信息稍后由各页面重试 */ }
    if (auth.token === data.access_token) await router.replace(loginDestination())
  } catch (e) {
    if (left || getToken() !== original) return
    feedback.error(e.message || '登录失败，请检查账号密码')
    // 验证码一次性消费：登录失败后强制换一张，避免用户握着旧 uuid 撞"已失效"
    if (captcha.enabled) loadCaptcha({ focus: true })
  } finally {
    submitting.value = false
  }
}

function loginDestination() {
  const target = route.query.redirect
  return typeof target === 'string' && target.startsWith('/') && !target.startsWith('//')
    ? target : props.defaultRedirect
}
</script>

<style scoped>
.login-form__field {
  margin-bottom: var(--screen-space-md);
}

.login-form__label {
  display: block;
  margin-bottom: var(--screen-space-xs);
  font-size: var(--screen-font-sm);
  font-weight: 600;
}

.login-form__input {
  width: 100%;
  min-height: 46px;
  padding: 0 var(--screen-space-md);
  border: 1px solid var(--screen-border-color);
  border-radius: var(--screen-radius-md);
  color: var(--screen-text-primary);
  background: var(--screen-bg-page);
  font-size: var(--screen-font-md);
}

.login-form__input:focus {
  outline: 2px solid var(--screen-border-focus);
  outline-offset: 1px;
}

.login-form__input.is-error {
  border-color: var(--screen-color-danger);
}

.login-form__error {
  margin-top: var(--screen-space-xs);
  color: var(--screen-color-danger);
  font-size: var(--screen-font-xs);
}

.login-form__password {
  position: relative;
}

.login-form__password .login-form__input {
  padding-right: 49px;
}

.login-form__password-toggle {
  position: absolute;
  inset: 1px 1px 1px auto;
  display: grid;
  width: 44px;
  place-items: center;
  color: var(--screen-text-secondary);
  border-radius: 7px;
}

.login-form__password-toggle:hover {
  background: var(--screen-bg-soft);
}

.login-form__captcha-status {
  margin-block: 0 12px;
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-sm);
}

.login-form__captcha-status button {
  min-height: 40px;
  color: var(--screen-color-accent);
  text-decoration: underline;
}

.login-form__links {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 6px;
  font-size: var(--screen-font-sm);
}

.login-form__links a {
  display: inline-flex;
  align-items: center;
  min-height: 42px;
}

/* ===== 图形验证码行：输入框 + 可点击刷新的图片 ===== */
.login-form__captcha {
  --captcha-height: var(--login-control-height, 46px);
  display: flex;
  gap: var(--screen-space-xs);
}

.login-form__captcha .login-form__input {
  flex: 1;
  min-width: 0;
}

.login-form__captcha-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
  /* 扣除两侧边框后，图片区域与后端 130 × 44 的比例一致。 */
  width: calc((var(--captcha-height) - 2px) * 130 / 44 + 2px);
  height: var(--captcha-height);
  padding: 0;
  border: 1px solid var(--screen-border-color);
  border-radius: var(--screen-radius-md);
  background: var(--screen-bg-page);
  overflow: hidden;
  cursor: pointer;
  transition: border-color 0.2s, box-shadow 0.2s, transform 0.2s;
}

.login-form__captcha-btn:hover:not(:disabled) {
  border-color: var(--screen-color-primary);
  box-shadow: 0 2px 8px rgba(26, 26, 26, 0.16);
}

.login-form__captcha-btn:active:not(:disabled) {
  transform: scale(0.97);
}

.login-form__captcha-btn:disabled {
  cursor: default;
  opacity: 0.75;
}

.login-form__captcha-btn img {
  display: block;
  width: 100%;
  height: 100%;
  object-fit: contain;
}

.login-form__captcha-frame {
  display: flex;
  width: 100%;
  height: 100%;
  align-items: center;
  justify-content: center;
}

.login-form__captcha-tip {
  font-size: var(--screen-font-xs);
  color: var(--screen-text-secondary);
}

/* 窄屏同时收紧验证码行的输入框和图片，给输入留出空间。 */
@media (max-width: 380px) {
  .login-form__captcha {
    --login-control-height: 46px;
  }
}

.login-form--editorial {
  --login-field: var(--portal-soft, var(--screen-bg-soft));
  --login-text: var(--portal-text, var(--screen-text-primary));
  --login-muted: var(--portal-muted, var(--screen-text-secondary));
  --login-border: var(--portal-border, var(--screen-border-color));
  --login-focus: var(--portal-accent, var(--screen-border-focus));
}

.login-form--editorial .login-form__field { margin-bottom: 0; }
.login-form--editorial .login-form__label { color: var(--login-text); font-size: 14px; font-weight: 500; }
/* Keep the submit target stable while blur validation adds or removes a note. */
.login-form--editorial .login-form__field > .login-form__error {
  min-height: 26px;
  margin: 0;
  padding-top: 4px;
}
.login-form--editorial .login-form__error.is-empty { visibility: hidden; }
.login-form--editorial .login-form__field-header { display: flex; align-items: baseline; justify-content: space-between; gap: 8px; }
.login-form--editorial .login-form__field-header a { min-height: 24px; color: var(--login-muted); font-size: 13px; }
.login-form--editorial a:hover { color: var(--login-text); text-decoration: underline; text-underline-offset: 4px; }
.login-form--editorial a:focus-visible,
.login-form--editorial button:focus-visible { outline: 2px solid var(--login-focus); outline-offset: 3px; }

.login-form--editorial .login-form__input,
.login-form--editorial .login-form__captcha-btn {
  min-height: 44px;
  color: var(--login-text);
  background: var(--login-field);
  border: 1px solid transparent;
  border-radius: 8px;
  box-shadow: none;
  transition: border-color 160ms ease, box-shadow 160ms ease, background-color 160ms ease;
}

.login-form--editorial .login-form__input::placeholder { color: var(--login-muted); }
.login-form--editorial .login-form__input:focus {
  outline: 0;
  border-color: var(--login-focus);
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--login-focus) 14%, transparent);
}
.login-form--editorial .login-form__input.is-error { border-color: var(--screen-color-danger); }
.login-form--editorial .login-form__password-toggle { color: var(--login-muted); }
.login-form--editorial .login-form__password-toggle:hover { background: transparent; color: var(--login-text); }
.login-form--editorial .login-form__password-toggle[aria-pressed='true'] { color: var(--login-focus); }
.login-form--editorial .login-form__submit {
  position: relative;
  min-height: 44px;
  color: var(--portal-bg, var(--screen-bg-page));
  background: var(--login-text);
  border-radius: 999px;
  box-shadow: none;
  overflow: hidden;
  font-size: 16px;
  transition: background-color 160ms ease, filter 160ms ease;
}
.login-form--editorial .login-form__submit:hover:not(:disabled) {
  color: var(--portal-bg, var(--screen-bg-page));
  background: color-mix(in srgb, var(--login-text), var(--portal-bg, var(--screen-bg-page)) 13%);
  transform: none;
}
.login-form--editorial .login-form__submit:active:not(:disabled) { filter: brightness(.88); transform: none; }
.login-form--editorial .login-form__switch {
  margin-top: 17px;
  color: var(--login-muted);
  font-size: 14px;
  text-align: center;
}
.login-form--editorial .login-form__switch a { display: inline-flex; min-height: 32px; align-items: center; color: var(--login-text); font-weight: 600; }

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'], [data-portal-theme='cloud'])) .login-form--editorial .login-form__input {
  background-image: var(--portal-paper-texture, none);
  border-radius: 4px;
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'], [data-portal-theme='cloud'])) .login-form--editorial .login-form__input:not(.is-error, :focus) {
  border-color: var(--login-border);
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'], [data-portal-theme='cloud'])) .login-form--editorial .login-form__submit {
  border-radius: 4px;
  background: var(--portal-primary, var(--login-text));
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'], [data-portal-theme='cloud'])) .login-form--editorial .login-form__submit:hover:not(:disabled) {
  background: var(--portal-primary-hover);
}
html:not([data-portal-theme='tech']) .login-form--editorial .login-form__switch a {
  color: var(--login-focus);
}

html[data-portal-theme='tech'] .login-form--editorial {
  --login-field: var(--portal-surface);
}

html[data-portal-theme='tech'] .login-form--editorial .login-form__input:not(.is-error, :focus),
html[data-portal-theme='tech'] .login-form--editorial .login-form__captcha-btn {
  border-color: var(--login-border);
}

html[data-portal-theme='tech'] .login-form--editorial .login-form__submit {
  color: var(--portal-bg);
  background: var(--login-focus);
  border-radius: 7px;
  font-weight: 650;
}

html[data-portal-theme='tech'] .login-form--editorial .login-form__submit:hover:not(:disabled),
html[data-portal-theme='tech'] .login-form--editorial .login-form__submit:active:not(:disabled) {
  color: var(--portal-bg);
  background: color-mix(in srgb, var(--login-focus) 88%, white);
}

.login-form--prominent {
  --login-control-height: 56px;
}
.login-form--prominent .login-form__input {
  min-height: var(--login-control-height);
  padding-inline-start: 17px;
  font-size: 17px;
}
.login-form--prominent .login-form__label { margin-bottom: 7px; font-size: 15px; font-weight: 600; }
.login-form--prominent .login-form__field-header a { font-size: 14px; }
.login-form--prominent .login-form__error { font-size: 13px; }
.login-form--prominent .login-form__password-toggle { width: 50px; }
.login-form--prominent .login-form__submit { min-height: 58px; font-size: 18px; font-weight: 650; }
.login-form--prominent .login-form__switch { margin-top: 14px; font-size: 15px; }
.login-form--prominent .login-form__switch a { min-height: 44px; }

@media (max-width: 850px) {
  .login-form--prominent { --login-control-height: 52px; }
  .login-form--prominent .login-form__field > .login-form__error { min-height: 23px; }
  .login-form--prominent .login-form__submit { min-height: 54px; }
  .login-form--prominent .login-form__switch { margin-top: 9px; }
}

@media (prefers-reduced-motion: no-preference) {
  .login-form--editorial .login-form__field,
  .login-form--editorial .login-form__submit,
  .login-form--editorial .login-form__switch {
    animation: login-field-register 500ms var(--portal-motion-ease, ease-out) backwards;
  }

  .login-form--editorial .login-form__field { animation-delay: 120ms; }
  .login-form--editorial .login-form__field + .login-form__field { animation-delay: 190ms; }
  .login-form--editorial .login-form__submit { animation-delay: 255ms; }
  .login-form--editorial .login-form__switch { animation-delay: 310ms; }

  .login-form--editorial .login-form__label {
    position: relative;
    transition: color 180ms ease;
  }
  .login-form--editorial .login-form__label::after {
    position: absolute;
    inset: auto auto -1px 0;
    width: 25px;
    height: 1px;
    background: var(--login-focus);
    content: '';
    opacity: 0;
    scale: .12 1;
    transform-origin: left;
    transition: opacity 150ms ease, scale 240ms var(--portal-motion-ease, ease-out);
    pointer-events: none;
  }
  .login-form--editorial .login-form__field:focus-within .login-form__label {
    color: var(--login-focus);
  }
  .login-form--editorial .login-form__field:focus-within .login-form__label::after {
    opacity: 1;
    scale: 1 1;
  }
  .login-form--editorial .login-form__password-toggle:focus-within .app-icon {
    animation: login-visibility-register 320ms var(--portal-motion-ease, ease-out) backwards;
  }
  .login-form--editorial .login-form__captcha-frame img {
    animation: login-field-register 380ms var(--portal-motion-ease, ease-out) backwards;
  }

  .login-form--editorial .login-form__error:not(.is-empty) {
    animation: login-feedback-show 370ms var(--portal-motion-ease, ease-out) backwards;
  }

  .login-form--editorial .login-form__submit[aria-busy='true']::after {
    position: absolute;
    inset: auto 0 0;
    height: 3px;
    content: '';
    background: linear-gradient(90deg, transparent 22%, currentColor 50%, transparent 78%);
    animation: login-submit-signal 1.2s linear infinite;
    pointer-events: none;
  }
}

@keyframes login-field-register {
  from { opacity: .42; }
}

@keyframes login-visibility-register {
  from { opacity: .45; scale: .72; }
  66% { opacity: 1; scale: 1.13; }
}

@keyframes login-feedback-show {
  from { opacity: .3; clip-path: inset(0 45% 0 0); }
}

@keyframes login-submit-signal {
  from { transform: translateX(-90%); }
  to { transform: translateX(90%); }
}

@media (prefers-reduced-motion: reduce) {
  .login-form--editorial .login-form__input,
  .login-form--editorial .login-form__submit,
  .login-form--editorial .login-form__captcha-btn { transition: none; }
  .login-form--editorial :deep(.app-button__loading-bars i) { animation: none; }
}

.auth-frame--mobile .login-form--prominent,
.auth-frame--mobile .login-form--prominent .login-form__captcha { --login-control-height:48px; }
.auth-frame--mobile .login-form--prominent .login-form__input { height:48px;min-height:48px; }
.auth-frame--mobile .login-form--prominent .login-form__submit { min-height:50px;border-radius:999px; }
.auth-frame--mobile .login-form--prominent .login-form__field > .login-form__error { min-height:21px; }
.auth-frame--mobile .login-form--prominent > * { animation:none; }
</style>
