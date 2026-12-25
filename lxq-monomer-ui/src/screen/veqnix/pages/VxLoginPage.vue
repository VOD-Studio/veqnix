<template>
  <div class="vx-page is-form vx-login">
    <!-- 顶部照片拼图 + 居中玻璃气泡图标（严格复刻 AppLogin） -->
    <div class="vx-login-collage" aria-hidden="true">
      <div class="vx-tile t-main"></div>
      <div class="vx-tile t-tl"></div>
      <div class="vx-tile t-tr"></div>
      <div class="vx-tile t-bl"></div>
      <div class="vx-tile t-br"></div>
      <div class="vx-login-icon">
        <VxGlassIcon name="chat" :size="58" />
      </div>
    </div>

    <div class="vx-login-head">
      <span class="vx-login-brand">veqnix</span>
      <h1 class="vx-display">朋友都在这儿了</h1>
    </div>

    <form class="vx-login-form" @submit.prevent="submit">
      <div class="vx-field">
        <VxIcon name="user" :size="20" class="vx-field-ic" />
        <input
          v-model.trim="form.username"
          type="text"
          autocomplete="username"
          placeholder="账号、邮箱或手机号"
          aria-label="账号、邮箱或手机号"
        />
      </div>

      <div class="vx-field">
        <VxIcon name="lock" :size="20" class="vx-field-ic" />
        <input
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
          @click="showPwd = !showPwd"
        >
          <VxIcon name="eye" :size="20" />
        </button>
      </div>

      <div v-if="captchaEnabled" class="vx-field vx-captcha-field">
        <input
          v-model.trim="form.code"
          type="text"
          inputmode="numeric"
          autocomplete="off"
          placeholder="算一下右边的得数"
          aria-label="算式验证码"
        />
        <button
          type="button"
          class="vx-captcha-box"
          aria-label="刷新验证码"
          @click="loadCaptcha"
        >
          <img v-if="captchaImg" :src="captchaImg" alt="验证码" />
          <span v-else class="vx-caption">加载中</span>
        </button>
      </div>

      <p v-if="errorMsg" class="vx-field-err" role="alert">{{ errorMsg }}</p>

      <button type="submit" class="vx-btn-solid vx-login-submit" :disabled="submitting">
        {{ submitting ? '正在登录…' : '登录' }}
      </button>
    </form>

    <div class="vx-login-links">
      <button type="button" class="vx-btn-text" @click="router.push('/register')">创建账号</button>
      <button type="button" class="vx-btn-text" @click="router.push('/forgot-password')">忘记密码</button>
    </div>

    <!-- 第三方登录：QQ 登录 + Google 登录（按确认要求不做微信登录与 AppBind） -->
    <div v-if="showQq || showGoogle" class="vx-login-social">
      <button
        v-if="showQq"
        type="button"
        class="vx-btn-soft lg vx-social-btn"
        :disabled="oauthWaiting"
        @click="loginWithQq"
      >
        QQ 登录
      </button>
      <button
        v-if="showGoogle"
        type="button"
        class="vx-btn-soft lg vx-social-btn"
        :disabled="oauthWaiting"
        @click="loginWithGoogle"
      >
        Google 登录
      </button>
    </div>
    <div v-if="oauthWaiting" class="vx-oauth-wait">
      <button type="button" class="vx-btn-text" @click="cancelOauth">取消授权</button>
    </div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { getCaptcha, getSocialProviders, login, revokeSession } from '@/screen/entities/auth/api'
import { completeSocialLogin, useAppAuthorization } from '@/screen/features/user-auth/appAuth'
import { supports } from '@/screen/shared/native'
import feedback from '@/utils/feedback'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const { authorize, waiting: oauthWaiting, cancel: cancelOauth } = useAppAuthorization()

const form = reactive({ username: '', password: '', code: '', uuid: '' })
const showPwd = ref(false)
const submitting = ref(false)
const errorMsg = ref('')
const captchaEnabled = ref(true)
const captchaImg = ref('')
const providers = ref([])
const nativeQqSupported = ref(false)
let disposed = false
let attemptSeq = 0

function providerId(p) {
  return typeof p === 'string' ? p : (p?.id || p?.provider || p?.code || '')
}

const showQq = computed(() => !providers.value.length || providers.value.some((p) => ['qq', 'qqandroid'].includes(providerId(p)) && p?.available !== false))
const showGoogle = computed(() => !providers.value.length || providers.value.some((p) => providerId(p) === 'google' && p?.available !== false))
const hasQqAndroid = computed(() => nativeQqSupported.value && providers.value.some((p) => providerId(p) === 'qqandroid' && p?.available !== false))

async function loadCaptcha() {
  try {
    const res = await getCaptcha()
    captchaEnabled.value = res?.captchaEnabled !== false
    form.uuid = res?.uuid || ''
    captchaImg.value = res?.img ? (res.img.startsWith('data:') ? res.img : `data:image/jpeg;base64,${res.img}`) : ''
  } catch {
    captchaImg.value = ''
  }
}

async function submit() {
  errorMsg.value = ''
  if (!form.username) { errorMsg.value = '先填一下账号或邮箱'; return }
  if (!form.password) { errorMsg.value = '还没填密码'; return }
  if (captchaEnabled.value && !form.code) { errorMsg.value = '算一下右边的得数'; return }
  const seq = ++attemptSeq
  submitting.value = true
  try {
    const res = await login(form.username, form.password, form.code, form.uuid)
    if (disposed || seq !== attemptSeq) {
      if (res?.access_token) revokeSession(res.access_token).catch(() => {})
      return
    }
    auth.setToken(res.access_token, res.expires_in)
    await auth.fetchUser().catch(() => {})
    const redirect = typeof route.query.redirect === 'string' && route.query.redirect.startsWith('/') ? route.query.redirect : '/'
    await router.replace(redirect)
  } catch (err) {
    if (disposed || seq !== attemptSeq) return
    errorMsg.value = err?.message || '账号或密码不对，再试一次'
    form.code = ''
    if (captchaEnabled.value) loadCaptcha()
  } finally {
    if (seq === attemptSeq) submitting.value = false
  }
}

async function loginWithQq() {
  errorMsg.value = ''
  try {
    const provider = hasQqAndroid.value ? 'qqandroid' : 'qq'
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    const data = await authorize(provider, 'login', { redirect })
    await completeSocialLogin(auth, router, data, { provider, providerName: 'QQ', redirect })
  } catch (err) {
    if (err?.message) errorMsg.value = err.message
  }
}

async function loginWithGoogle() {
  errorMsg.value = ''
  try {
    const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
    const data = await authorize('google', 'login', { redirect })
    await completeSocialLogin(auth, router, data, { provider: 'google', providerName: 'Google', redirect })
  } catch (err) {
    if (err?.message) errorMsg.value = err.message
  }
}

onBeforeUnmount(() => { disposed = true })

onMounted(async () => {
  if (route.query.passwordChanged === '1') {
    feedback.success('密码改好了，用新密码登录')
  }
  loadCaptcha()
  nativeQqSupported.value = await supports('qqandroid').catch(() => false)
  try {
    const list = await getSocialProviders()
    if (Array.isArray(list)) providers.value = list
  } catch { /* fallback to showing QQ & Google */ }
})
</script>

<style scoped>
.vx-login {
  min-height: 100%;
  display: flex;
  flex-direction: column;
  justify-content: center;
}

.vx-login-collage {
  position: relative;
  height: 210px;
  margin: 4px 0 18px;
}

.vx-tile {
  position: absolute;
  border-radius: 22px;
  box-shadow: var(--vx-sh-float);
}

.vx-tile.t-main {
  left: 50%;
  top: 6px;
  width: 176px;
  height: 180px;
  transform: translateX(-50%);
  border-radius: 26px;
  background: linear-gradient(155deg, var(--a1), var(--a2));
  opacity: .88;
}

.vx-tile.t-tl {
  left: 4px;
  top: 22px;
  width: 102px;
  height: 92px;
  transform: rotate(-7deg);
  background: linear-gradient(140deg, var(--f1), var(--btn));
}

.vx-tile.t-tr {
  right: 6px;
  top: 14px;
  width: 96px;
  height: 90px;
  transform: rotate(7deg);
  background: linear-gradient(145deg, var(--own), var(--f2));
}

.vx-tile.t-bl {
  left: 16px;
  bottom: 6px;
  width: 94px;
  height: 80px;
  transform: rotate(6deg);
  background: linear-gradient(145deg, var(--btn), var(--f1));
}

.vx-tile.t-br {
  right: 12px;
  bottom: 4px;
  width: 100px;
  height: 86px;
  transform: rotate(-5deg);
  background: linear-gradient(145deg, var(--f2), var(--a1));
}

.vx-login-icon {
  position: absolute;
  left: 50%;
  bottom: 12px;
  transform: translateX(-50%);
  filter: drop-shadow(0 12px 24px rgba(var(--sh), .24));
}

.vx-login-head {
  margin-bottom: 18px;
}

.vx-login-brand {
  display: inline-block;
  font-size: 13px;
  line-height: 18px;
  font-weight: 600;
  letter-spacing: .04em;
  color: var(--on);
  margin-bottom: 4px;
}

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
  height: 38px;
  min-width: 102px;
  padding: 0 10px;
  border-radius: 14px;
  background: var(--fill);
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-captcha-box img {
  height: 34px;
  width: auto;
  display: block;
  border-radius: 10px;
}

.vx-login-submit {
  width: 100%;
  margin-top: 8px;
}

.vx-login-links {
  display: flex;
  justify-content: space-between;
  margin-top: 8px;
}

.vx-login-social {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
  margin-top: 14px;
}

.vx-social-btn {
  width: 100%;
}

.vx-oauth-wait {
  display: flex;
  justify-content: center;
  margin-top: 8px;
}
</style>
