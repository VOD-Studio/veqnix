<template>
  <div class="vx-page is-form vx-login auth-frame__body">
    <div class="vx-auth-top">
      <router-link to="/" class="vx-auth-home site-header__brand vx-tap" aria-label="返回首页">
        <VxIcon name="home" :size="18" />
        <span>回到此刻</span>
      </router-link>
      <span class="login-mark"><img src="/images/app-cloud-mark.svg" width="26" height="26" alt="">veqnix</span>
    </div>

    <VxStateView v-if="route.query.reset === '1'" icon="lock" title="新密码已生效"
      desc="密码已重置，请使用新密码登录。" primary-label="返回登录" @primary="returnToLogin" />
    <template v-else>
    <div class="vx-login-collage" aria-hidden="true"></div>
    <div class="vx-login-head">
      <h1 class="vx-display">欢迎回来</h1>
    </div>

    <form class="vx-login-form" novalidate :aria-busy="submitting" @submit.prevent="submit">
      <div class="vx-field">
        <VxIcon name="user" :size="20" class="vx-field-ic" />
        <input
          id="login-username"
          v-model.trim="form.username"
          type="text"
          autocomplete="username"
          autocapitalize="none"
          spellcheck="false"
          placeholder="账号、邮箱或手机号"
          aria-label="登录账号、邮箱或手机号"
        />
      </div>

      <div class="vx-field">
        <VxIcon name="lock" :size="20" class="vx-field-ic" />
        <input
          id="login-password"
          v-model="form.password"
          :type="showPwd ? 'text' : 'password'"
          autocomplete="current-password"
          placeholder="密码"
          aria-label="密码"
        />
        <button
          type="button"
          class="vx-eye-btn"
          :aria-label="showPwd ? '隐藏密码' : '显示密码'"
          :aria-pressed="showPwd"
          @click="showPwd = !showPwd"
        >
          <VxIcon name="eye" :size="20" />
        </button>
      </div>

      <div v-if="captcha.enabled" class="vx-field vx-captcha-field">
        <input
          id="login-code"
          v-model.trim="form.code"
          type="text"
          inputmode="numeric"
          autocomplete="off"
          maxlength="4"
          placeholder="算一下右边的得数"
          aria-label="验证码"
        />
        <button
          type="button"
          class="vx-captcha-box"
          :disabled="captcha.loading"
          aria-label="点击刷新验证码"
          @click="loadCaptcha"
        >
          <img v-if="captcha.img && !captcha.loading" :key="captcha.uuid" :src="captcha.img" alt="算式验证码" />
          <span v-else class="vx-caption">{{ captcha.loading ? '加载中…' : '刷新验证码' }}</span>
        </button>
      </div>

      <p v-if="captcha.error" class="vx-captcha-status" role="status">
        <span>{{ captcha.error }}</span>
        <button type="button" class="vx-btn-text vx-retry-inline" :disabled="captcha.loading" @click="loadCaptcha">重试</button>
      </p>
      <p v-else-if="!captcha.enabled && captcha.loading" class="vx-captcha-status" role="status">正在加载登录验证…</p>

      <p v-if="errorMsg" class="vx-field-err" role="alert">{{ errorMsg }}</p>

      <button
        type="submit"
        class="vx-btn-solid vx-login-submit login-form__submit"
        :disabled="submitting || !captcha.ready || captcha.loading"
      >
        {{ submitting ? '正在登录…' : '登录' }}
      </button>
    </form>

    <div class="vx-login-links">
      <router-link class="vx-btn-text vx-link-btn" :to="{ path: '/register', query: { redirect: route.query.redirect } }">创建账号</router-link>
      <router-link class="vx-btn-text vx-link-btn" :to="{ path: '/forgot-password', query: { redirect: route.query.redirect } }">忘记密码？</router-link>
    </div>

    <!-- 第三方登录（保留第三方官方专属 logo，沿用 SocialSignIn / appAuth 逻辑） -->
    <nav v-if="visibleProviders.length || oauthWaiting || socialNotice" class="vx-login-social social-sign-in" aria-label="其他登录方式">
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

      <button
        v-if="!showWebQq && hasWebQqFallback && !oauthWaiting"
        type="button"
        class="vx-webqq-switch"
        @click="showWebQq = true"
      >
        曾在网页绑定过旧 QQ 账号？展开「QQ 网页登录」
      </button>

      <div v-if="oauthWaiting" role="status" class="vx-oauth-wait">
        <h2 class="vx-headline">{{ currentProvider.startsWith('qq') ? '等待 QQ 授权' : '等待授权' }}</h2>
        <span class="vx-callout">
          {{ currentProvider === 'qqandroid'
            ? '请在手机 QQ 中确认授权'
            : currentProvider === 'qq'
              ? '在浏览器完成 QQ 授权后，点「返回云门户」'
              : '请在系统浏览器完成授权' }}
        </span>
        <span class="vx-caption">完成授权后将自动返回云门户。</span>
        <button type="button" class="vx-btn-soft lg" @click="cancelOauth">取消授权</button>
      </div>

      <section v-else-if="socialNotice" class="vx-card vx-social-retry">
        <strong>授权没有完成</strong>
        <p class="vx-field-err" role="alert">{{ socialNotice }}</p>
        <button v-if="lastProvider" type="button" class="vx-btn-solid" @click="loginWithProvider(lastProvider)">重新授权</button>
        <button type="button" class="vx-btn-soft" @click="socialNotice = ''">返回登录</button>
      </section>
    </nav>

    <footer class="vx-legal-links" aria-label="法律条款">
      <a href="/privacy" @click.prevent="openPolicy('privacy')">隐私政策</a>
      <span aria-hidden="true">·</span>
      <a href="/terms" @click.prevent="openPolicy('terms')">用户服务协议</a>
    </footer>
    </template>
  </div>
</template>

<script setup>
import { inject as injectPolicy } from 'vue'
const openPolicy = injectPolicy('open-policy', () => {})
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { getCaptcha, getSocialProviders, login, revokeSession } from '@/screen/entities/auth/api'
import { completeSocialLogin, useAppAuthorization } from '@/screen/features/user-auth/appAuth'
import { getToken } from '@/screen/shared/api/token'
import { supports } from '@/screen/shared/native'
import feedback from '@/utils/feedback'
import googleLogo from '@/assets/logo/google-connect.svg'
import qqLogo from '@/assets/logo/qq-login-small.png'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxStateView from '../components/VxStateView.vue'
import VxIcon from '../components/VxIcon.vue'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const { authorize, waiting: oauthWaiting, cancel: cancelOauth } = useAppAuthorization()

const form = reactive({ username: '', password: '', code: '' })
const captcha = reactive({ enabled: false, uuid: '', img: '', loading: false, ready: false, error: '' })
const showPwd = ref(false)
const submitting = ref(false)
const errorMsg = ref('')
const socialNotice = ref('')
const lastProvider = computed(() => providers.value.find(p => p.id === currentProvider.value))
function returnToLogin() {
  const query = { ...route.query }
  delete query.reset
  router.replace({ path: route.path, query })
}
const currentProvider = ref('')
const providers = ref([])
const showWebQq = ref(false)
let disposed = false
let attemptSeq = 0

const visibleProviders = computed(() => (
  showWebQq.value || !providers.value.some((p) => p.id === 'qqandroid')
    ? providers.value
    : providers.value.filter((p) => p.id !== 'qq')
))
const hasWebQqFallback = computed(() =>
  providers.value.some((p) => p.id === 'qqandroid') && providers.value.some((p) => p.id === 'qq')
)

function safeDestination() {
  const target = route.query.redirect
  return typeof target === 'string' && target.startsWith('/') && !target.startsWith('//') && !target.includes('\\')
    ? target
    : '/'
}

async function loadCaptcha() {
  if (captcha.loading) return
  captcha.loading = true
  captcha.ready = false
  captcha.error = ''
  captcha.img = ''
  captcha.uuid = ''
  form.code = ''
  try {
    const data = await getCaptcha()
    if (typeof data?.captchaEnabled !== 'boolean') throw new Error('无法确认登录验证状态')
    captcha.enabled = data.captchaEnabled
    if (captcha.enabled && (!data.uuid || !data.img)) throw new Error('未获取到验证码')
    captcha.uuid = data?.uuid || ''
    captcha.img = data?.img ? (data.img.startsWith('data:') ? data.img : `data:image/jpeg;base64,${data.img}`) : ''
    captcha.ready = true
  } catch {
    captcha.error = navigator.onLine ? '登录验证暂时无法加载。' : '当前离线，联网后可重新加载验证。'
  } finally {
    captcha.loading = false
  }
}

async function submit() {
  if (submitting.value || !captcha.ready || captcha.loading) return
  errorMsg.value = ''
  if (!form.username) { errorMsg.value = '请输入登录账号、邮箱或手机号'; return }
  if (!form.password) { errorMsg.value = '请输入密码'; return }
  if (captcha.enabled && !form.code) { errorMsg.value = '请输入验证码'; return }

  const seq = ++attemptSeq
  const original = getToken()
  submitting.value = true
  try {
    const res = await login(form.username, form.password, form.code, captcha.uuid)
    // 页面已离开、被更新尝试取代或用户已通过第三方登录：吊销迟到的密码会话，避免覆盖新账号
    if (disposed || seq !== attemptSeq || getToken() !== original) {
      if (res?.access_token && res.access_token !== getToken()) {
        revokeSession(res.access_token).catch(() => {})
      }
      return
    }
    if (!res?.access_token) {
      throw new Error('登录响应异常，请稍后重试')
    }
    auth.setToken(res.access_token, res.expires_in)
    try { await auth.fetchUser() } catch { /* 权限信息稍后由各页面重试 */ }
    if (!disposed && auth.token === res.access_token) {
      await router.replace(safeDestination())
    }
  } catch (err) {
    if (disposed || seq !== attemptSeq || getToken() !== original) return
    errorMsg.value = err?.message || '登录失败，请检查账号密码'
    if (captcha.enabled) loadCaptcha()
  } finally {
    if (seq === attemptSeq) submitting.value = false
  }
}

async function loginWithProvider(provider) {
  if (oauthWaiting.value) return
  socialNotice.value = ''
  errorMsg.value = ''
  currentProvider.value = provider.id
  const redirect = safeDestination()
  try {
    const data = await authorize(provider.id, 'login', { redirect })
    await completeSocialLogin(auth, router, data, { provider: provider.id, providerName: provider.name, redirect })
  } catch (err) {
    if (provider.id === 'qqandroid') showWebQq.value = true
    socialNotice.value = err?.message || '授权失败，请重新尝试。'
  }
}

const queryNotice = computed(() => {
  if (route.query.registered === '1') return '账号已创建，请登录。'
  if (route.query.passwordChanged === '1') return '密码已更新，请重新登录。'
  if (route.query.passwordRemoved === '1') return '密码登录已移除，请使用已绑定的第三方账号登录。'
  return ''
})

watch(queryNotice, (msg) => {
  if (msg) feedback.success(msg)
}, { immediate: true })

onBeforeUnmount(() => { disposed = true })

onMounted(async () => {
  loadCaptcha()
  try {
    const data = await getSocialProviders()
    if (Array.isArray(data)) {
      const mobile = data.find((item) => item?.id === 'qqandroid' && item.available)
      const native = mobile && await supports('qqandroid').catch(() => false)
      const options = data.filter((p) => (
        p?.available && p.name
        && ['qq', 'google'].includes(p.id)
        && typeof p.id === 'string' && /^[a-z0-9-]+$/.test(p.id)
      ))
      providers.value = native ? [{ ...mobile, name: 'QQ' }, ...options] : options
    }
  } catch { /* 提供方暂不可用时常规账号登录仍可用 */ }
})
</script>

<style scoped>
.vx-login {
  min-height: 100%;
  display: flex;
  flex-direction: column;
  justify-content: center;
}

.vx-auth-top {
  display: flex;
  align-items: center;
  justify-content: flex-start;
  margin-bottom: 6px;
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

.vx-login-collage {
  position: relative;
  height: clamp(110px,20dvh,184px);
  width:clamp(110px,20dvh,184px);
  flex-shrink:0;
  align-self:center;
  background:url('/img/cloud-cat.webp') 50% 54.5% / cover no-repeat;
  mask:url('/img/cloud-cat-mask.svg') center/100% 100% no-repeat;
  border-radius:24px;
  overflow:hidden;
  margin: 2px 0 14px;
}

.vx-login-head {margin:0 0 18px;text-align:center}
.login-mark {display:flex;align-items:center;gap:6px;font-weight:750;margin-left:auto}
.vx-login-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-field-ic {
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

.vx-captcha-field {
  padding-right: 8px;
}

.vx-captcha-box {
  flex: none;
  min-height: 44px;
  min-width: 102px;
  padding: 0 8px;
  border-radius: 14px;
  background: var(--fill);
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-captcha-box img {
  height: 36px;
  width: auto;
  display: block;
  border-radius: 10px;
}

.vx-captcha-status {
  margin: 0;
  font-size: 13px;
  color: var(--sub);
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.vx-retry-inline {
  min-height: 44px;
  padding: 0 8px;
}

.vx-login-submit {
  width: 100%;
  margin-top: 6px;
}

.vx-login-links {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 8px;
}

.vx-link-btn {
  display: inline-flex;
  align-items: center;
  min-height: 44px;
  text-decoration: none;
}

.vx-login-social {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-top: 16px;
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

.vx-webqq-switch {
  align-self: center;
  padding: 4px 10px;
  border: 0;
  background: transparent;
  font-size: 12.5px;
  color: var(--sub);
  text-decoration: underline;
  text-underline-offset: 3px;
  cursor: pointer;
}

.vx-legal-links {
  margin-top: 18px;
  padding-bottom: 8px;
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
.vx-login .vx-login-form {background:var(--lg-surface);box-shadow:var(--lg-depth);backdrop-filter:var(--lg-blur);padding:18px;border-radius:28px}
.vx-login .vx-auth-home {background:var(--lg-surface);box-shadow:var(--lg-depth)}
.vx-login .vx-login-form .vx-field {border-radius:30px}
@media(max-height:690px){.vx-login .vx-login-collage{width:92px;height:92px}.vx-login .vx-login-form {padding:12px;gap:8px}}
.vx-login .vx-field { border-radius:15px }
@media (orientation:landscape) and (max-height:500px) {
 .vx-login {display:grid;grid-template-columns:36% 1fr;gap:6px 24px;justify-content:stretch;align-content:start;padding-block:8px}
 .vx-login>* {grid-column:2}
 .vx-login .vx-auth-top{grid-column:1;grid-row:1}
 .vx-login .vx-login-collage{grid-column:1;grid-row:2 / 6;height:190px;margin:0}
 .vx-login .vx-login-head {grid-row:1;display:flex;align-items:center;gap:8px;margin:0}
 .vx-login h1{font-size:21px;margin:0}
 .vx-login .vx-login-form{gap:9px;margin:0}
 .vx-login .vx-login-submit{min-height:44px;margin:0}
 .vx-login .vx-login-links{margin:0}
}

.vx-login .vx-oauth-wait {position:fixed;z-index:80;inset:0;display:grid;place-content:center;gap:16px;padding:28px;text-align:center;background:color-mix(in srgb,var(--bg) 78%,transparent);backdrop-filter:var(--lg-blur)}
.vx-social-retry {display:grid;gap:10px;padding:18px;text-align:center;margin-top:12px}
.vx-login:has(.vx-oauth-wait) {overflow:hidden}
</style>
