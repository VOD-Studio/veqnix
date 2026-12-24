<template>
  <AuthFrame title="绑定微信" description="绑定后，下次可扫码进入云门户。">
      <!-- 微信身份卡（bindTicket 预览，只读不消费） -->
      <div class="wechat-bind__identity">
        <img v-if="profile.avatar" v-resource-image class="wechat-bind__avatar" :src="imageVariant(profile.avatar, 's')" alt="微信头像" loading="lazy" referrerpolicy="no-referrer" />
        <span v-else class="wechat-bind__avatar wechat-bind__avatar--fallback"><i class="fa-brands fa-weixin"></i></span>
        <div class="wechat-bind__identity-text">
          <b>{{ profile.nickname || '微信用户' }}</b>
          <span>{{ profile.loaded ? '已扫码授权' : '正在获取微信身份…' }}</span>
        </div>
      </div>

      <!-- 双 Tab：绑定已有账号 / 注册新账号 -->
      <div class="wechat-bind__tabs" role="tablist" aria-label="绑定方式"
           v-sliding-highlight="{ items: '[role=tab]', selected: '[aria-selected=true]' }">
        <button type="button" role="tab" :aria-selected="tab === 'NEW'" :class="{ 'is-active': tab === 'NEW' }" @click="tab = 'NEW'">注册新账号</button>
        <button type="button" role="tab" :aria-selected="tab === 'EXISTING'" :class="{ 'is-active': tab === 'EXISTING' }" @click="tab = 'EXISTING'">绑定已有账号</button>
      </div>

      <!-- NEW：新邮箱 + 验证码（可选密码） -->
      <form v-if="tab === 'NEW'" class="auth-form" novalidate @submit.prevent="submitNew">
        <label>
          <span>邮箱 <b>*</b></span>
          <input
            v-model.trim="newForm.email" type="email" autocomplete="email" maxlength="128"
            :class="{ 'is-error': fieldErrors.email }" placeholder="用于登录与找回，需验证"
            @input="fieldErrors.email = ''"
          />
          <small v-if="fieldErrors.email" class="auth-form__field-error">{{ fieldErrors.email }}</small>
        </label>
        <label>
          <span>邮箱验证码 <b>*</b></span>
          <div class="auth-form__code">
            <input
              v-model.trim="newForm.code" inputmode="numeric" autocomplete="one-time-code" maxlength="6"
              :class="{ 'is-error': fieldErrors.code }" placeholder="6 位数字验证码"
              @input="fieldErrors.code = ''"
            />
            <EmailCodeButton :email="newForm.email" scene="BIND_EMAIL" @sent="error = ''" @error="feedback.error" />
          </div>
          <small v-if="fieldErrors.code" class="auth-form__field-error">{{ fieldErrors.code }}</small>
        </label>
        <label>
          <span>登录密码（可选，稍后也可在个人空间设置）</span>
          <input
            v-model="newForm.password" type="password" autocomplete="new-password" maxlength="20"
            :class="{ 'is-error': fieldErrors.password }" placeholder="8-20 位，需包含字母和数字"
            @input="fieldErrors.password = ''"
          />
          <small v-if="fieldErrors.password" class="auth-form__field-error">{{ fieldErrors.password }}</small>
        </label>
        <p v-if="error" class="auth-form__error" role="alert"><i class="fa-solid fa-circle-exclamation"></i>{{ error }}</p>
        <AppButton native-type="submit" block :loading="submitting">{{ submitting ? '正在创建账号…' : '创建账号并绑定微信' }}</AppButton>
      </form>

      <!-- EXISTING：老账号 + 密码 -->
      <form v-else class="auth-form" novalidate @submit.prevent="submitExisting">
        <label>
          <span>平台账号 <b>*</b></span>
          <input
            v-model.trim="existForm.username" autocomplete="username" maxlength="50"
            :class="{ 'is-error': fieldErrors.username }" placeholder="用户名或邮箱"
            @input="fieldErrors.username = ''"
          />
          <small v-if="fieldErrors.username" class="auth-form__field-error">{{ fieldErrors.username }}</small>
        </label>
        <label>
          <span>密码 <b>*</b></span>
          <input
            v-model="existForm.password" type="password" autocomplete="current-password" maxlength="20"
            :class="{ 'is-error': fieldErrors.password }" placeholder="账号密码"
            @input="fieldErrors.password = ''"
          />
          <small v-if="fieldErrors.password" class="auth-form__field-error">{{ fieldErrors.password }}</small>
        </label>
        <p v-if="error" class="auth-form__error" role="alert"><i class="fa-solid fa-circle-exclamation"></i>{{ error }}</p>
        <AppButton native-type="submit" block :loading="submitting">{{ submitting ? '正在验证并绑定…' : '验证并绑定微信' }}</AppButton>
      </form>

      <p class="auth-frame__switch">暂不绑定？<router-link :to="{ name: 'UserLogin' }">使用账号密码登录</router-link></p>
  </AuthFrame>
</template>

<script setup>
import { imageVariant } from '@/utils/imageVariant'
import feedback from '@/utils/feedback'
import { onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { getWechatTicketInfo, wechatBind } from '@/screen/entities/auth/api'
import { useAuthStore } from '@/screen/app/store/auth'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import EmailCodeButton from '@/screen/features/user-auth/EmailCodeButton.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AuthFrame from '@/screen/features/user-auth/AuthFrame.vue'

// 未绑定微信的首登绑定页：bindTicket 预览微信身份；NEW=新邮箱建号（即验证即登录凭证），
// EXISTING=老账号+密码绑定（复用完整登录校验）。成功即登录并跳 redirect。
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const tab = ref('NEW')
const profile = reactive({ nickname: '', avatar: '', loaded: false })
const newForm = reactive({ email: '', code: '', password: '' })
const existForm = reactive({ username: '', password: '' })
const fieldErrors = reactive({ email: '', code: '', password: '', username: '' })
const submitting = ref(false)
const error = ref('')

const EMAIL_RULE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/
const PASSWORD_RULE = /^(?=.*[A-Za-z])(?=.*\d)\S{8,20}$/


const ticket = () => (typeof route.query.ticket === 'string' ? route.query.ticket : '')

onMounted(async () => {
  if (!ticket()) {
    error.value = '缺少微信授权凭证，请重新发起微信登录'
    return
  }
  try {
    const data = await getWechatTicketInfo(ticket())
    profile.nickname = data?.nickname || ''
    profile.avatar = data?.avatar || ''
    profile.loaded = true
  } catch (e) {
    error.value = e.message || '微信授权已过期，请重新发起'
  }
})

async function finishLogin(data, redirect) {
  if (!data?.access_token) throw new Error('登录响应异常，请重试')
  auth.setToken(data.access_token)
  try { await auth.fetchUser() } catch { /* 页面内兜底 */ }
  await router.replace(redirect)
}

async function submitNew() {
  fieldErrors.email = ''
  fieldErrors.code = ''
  fieldErrors.password = ''
  if (!EMAIL_RULE.test(newForm.email)) { fieldErrors.email = '请输入有效的邮箱地址'; return }
  if (!/^\d{6}$/.test(newForm.code)) { fieldErrors.code = '请输入 6 位邮箱验证码'; return }
  if (newForm.password && !PASSWORD_RULE.test(newForm.password)) {
    fieldErrors.password = '密码需 8-20 位且同时包含字母和数字'
    return
  }
  submitting.value = true
  error.value = ''
  try {
    const data = await wechatBind({
      ticket: ticket(),
      mode: 'NEW',
      email: newForm.email,
      code: newForm.code
    })
    // 可选密码：账号建好并登录后再设置（后端仅允许无密码账号设置）
    if (newForm.password) {
      const { setPassword } = await import('@/screen/entities/auth/api')
      try {
        await setPassword({ password: newForm.password, confirmPassword: newForm.password })
      } catch { /* 密码设置失败不阻断登录，用户可稍后在个人空间设置 */ }
    }
    await finishLogin(data, typeof route.query.redirect === 'string' ? route.query.redirect : '/')
  } catch (e) {
    feedback.error(e.message || '绑定失败，请稍后重试')
  } finally {
    submitting.value = false
  }
}

async function submitExisting() {
  fieldErrors.username = ''
  fieldErrors.password = ''
  if (!existForm.username) { fieldErrors.username = '请输入平台账号'; return }
  if (!existForm.password) { fieldErrors.password = '请输入密码'; return }
  submitting.value = true
  error.value = ''
  try {
    const data = await wechatBind({
      ticket: ticket(),
      mode: 'EXISTING',
      username: existForm.username,
      password: existForm.password
    })
    await finishLogin(data, typeof route.query.redirect === 'string' ? route.query.redirect : '/')
  } catch (e) {
    feedback.error(e.message || '绑定失败，请稍后重试')
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped src="../app/styles/auth-page.css"></style>

<style scoped>
.wechat-bind__identity {
  display: flex;
  align-items: center;
  gap: var(--screen-space-md);
  padding: var(--screen-space-md);
  margin-bottom: var(--screen-space-md);
  border: 1px solid var(--screen-border-color);
  border-radius: var(--screen-radius-md);
  background: var(--screen-bg-page);
}

.wechat-bind__avatar {
  width: 48px;
  height: 48px;
  border-radius: 50%;
  object-fit: cover;
  flex-shrink: 0;
}

.wechat-bind__avatar--fallback {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: #fff;
  background: var(--screen-color-indigo);
  font-size: 24px;
}

.wechat-bind__identity-text {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.wechat-bind__identity-text b {
  font-size: var(--screen-font-sm);
  color: var(--screen-text-primary);
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.wechat-bind__identity-text span {
  font-size: var(--screen-font-xs);
  color: var(--screen-text-secondary);
}

.wechat-bind__tabs {
  --sliding-highlight-background: var(--portal-soft);
  --sliding-selected-background: var(--screen-color-primary-soft);
  --sliding-selected-shadow: inset 0 -2px var(--screen-color-primary);
  display: flex;
  margin-bottom: var(--screen-space-md);
  border: 1px solid var(--screen-border-color);
  border-radius: var(--screen-radius-md);
  overflow: hidden;
}

.wechat-bind__tabs button {
  flex: 1;
  min-height: 40px;
  border: none;
  background: transparent;
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-xs);
  cursor: pointer;
  transition: color var(--screen-transition-fast);
}

.wechat-bind__tabs button.is-active {
  color: var(--screen-color-primary);
  font-weight: 600;
}

.auth-form input.is-error {
  border-color: var(--screen-color-danger);
  box-shadow: 0 0 0 3px var(--screen-color-danger-soft);
}

.auth-form small.auth-form__field-error {
  color: var(--screen-color-danger) !important;
  font-size: 11px;
  font-weight: 500;
}
</style>
