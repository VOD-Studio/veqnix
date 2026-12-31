<template>
  <div v-if="verifiedAddress" class="vx-page vx-email-confirmed">
    <VxTopBar mode="detail" title="邮箱验证" back-label="返回账户安全" @back="verifiedAddress = ''" />
    <div class="vx-email-receipt" role="status">
      <span class="vx-receipt-icon"><VxIcon name="mail" :size="38" /></span>
      <h1 class="vx-headline">邮箱已验证</h1>
      <p class="vx-callout">你的登录邮箱已更新为 {{ verifiedAddress }}，下次登录时请使用新邮箱。</p>
      <button type="button" class="vx-card vx-tap" @click="verifiedAddress = ''">
        <VxIcon name="shield" :size="21" />账户安全
        <span class="vx-caption">已验证</span><VxIcon name="chevron-right" :size="18" />
      </button>
    </div>
    <button type="button" class="vx-btn-solid vx-tap" @click="router.replace('/')">返回云门户</button>
  </div>
  <div v-else class="vx-page vx-security-page">
    <VxTopBar mode="detail" title="账户安全" back-label="返回我的" :edge-fade="edgeFade" />

    <div v-if="loading" class="vx-skel-col" role="status" aria-label="正在加载登录方式">
      <div class="vx-skel" style="height: 196px; border-radius: 28px;"></div>
      <div class="vx-skel" style="height: 240px; border-radius: 26px; margin-top: 18px;"></div>
    </div>

    <VxStateView
      v-else-if="methodsError"
      icon="shield"
      :icon-size="128"
      title="暂时无法读取登录方式"
      :desc="methodsError"
      primary-label="重试"
      @primary="loadAll"
    />

    <template v-else-if="methods">
      <VxLegacy v-if="profileGuide && guideStage === 'security'">
        <WelcomeGuideBubble
          title="补充登录方式"
          hint-id="profile-guide-security-hint"
          hint="可以在这里验证常用邮箱、自愿设置密码，或管理已绑定的第三方账号。"
          @dismiss="dismissProfileGuide"
        >
          <button type="button" class="profile-guide__next" @click="dismissProfileGuide">我知道了</button>
        </WelcomeGuideBubble>
      </VxLegacy>

      <div class="vx-sec-hero">
        <VxAvatar :src="auth.userInfo?.avatar" :name="auth.displayName || auth.userInfo?.userName || '我'" :size="52" />
        <div class="vx-sh-copy">
          <strong class="vx-row-title">{{ auth.displayName || auth.userInfo?.userName }}</strong>
          <p class="vx-caption">{{ boundCount }} 种登录方式{{ boundCount < 2 ? ' · 建议再绑定一种' : '' }}</p>
        </div>
        <VxGlassIcon name="shield" :size="48" />
      </div>

      <h2 class="vx-section-title">登录方式</h2>
      <!-- 4 项认证方式：邮箱 / 密码 / QQ / Google -->
      <div class="vx-card vx-methods-card" aria-label="管理登录方式和邮箱">
        <div class="vx-method-row">
          <span class="vx-m-ic" :class="{ 'is-on': methods.emailVerified }"><VxIcon name="mail" :size="20" /></span>
          <div class="vx-m-copy">
            <h3 class="vx-row-title vx-m-title">邮箱绑定</h3>
            <span class="vx-caption">{{ emailSummary }}</span>
          </div>
          <button type="button" class="vx-m-act vx-tap" :disabled="Boolean(busy)" @click="openSheet('email')">
            {{ methods.emailVerified ? '更换邮箱' : '绑定邮箱' }}
          </button>
        </div>

        <div class="vx-method-row">
          <span class="vx-m-ic" :class="{ 'is-on': methods.hasPassword }"><VxIcon name="key-round" :size="20" /></span>
          <div class="vx-m-copy">
            <h3 class="vx-row-title vx-m-title">密码登录</h3>
            <span class="vx-caption">{{ methods.hasPassword ? '已设置，可用密码登录' : '未设置，可自愿添加平台密码' }}</span>
          </div>
          <button type="button" class="vx-m-act vx-tap" :disabled="Boolean(busy)" @click="openSheet('password')">
            {{ methods.hasPassword ? '修改密码' : '设置密码' }}
          </button>
        </div>

        <div class="vx-method-row">
          <span class="vx-m-ic is-brand" :class="{ 'is-on': methods.qqBound }">
            <img :src="qqLogo" width="22" height="22" alt="" class="vx-brand-logo" />
          </span>
          <div class="vx-m-copy">
            <h3 class="vx-row-title vx-m-title">QQ 绑定</h3>
            <span class="vx-caption">{{ qqSummary }}</span>
          </div>
          <button
            type="button"
            class="vx-m-act vx-tap"
            :class="{ 'is-pill': !methods.qqBound }"
            :disabled="Boolean(busy) || !methods.qqAvailable || (methods.qqBound && !methods.canUnbindQq)"
            @click="openSocial('qq', 'QQ', Boolean(methods.qqBound))"
          >
            {{ methods.qqBound ? '解绑 QQ' : '绑定 QQ' }}
          </button>
        </div>

        <div class="vx-method-row">
          <span class="vx-m-ic is-brand" :class="{ 'is-on': methods.googleBound }">
            <img :src="googleLogo" width="22" height="22" alt="" class="vx-brand-logo" />
          </span>
          <div class="vx-m-copy">
            <h3 class="vx-row-title vx-m-title">Google 绑定</h3>
            <span class="vx-caption">{{ socialSummary('google', 'Google') }}</span>
          </div>
          <button
            type="button"
            class="vx-m-act vx-tap"
            :class="{ 'is-pill': !methods.googleBound }"
            :disabled="Boolean(busy) || !methods.googleAvailable || (methods.googleBound && !methods.canUnbindGoogle)"
            @click="openSocial('google', 'Google', Boolean(methods.googleBound))"
          >
            {{ methods.googleBound ? '解绑 Google' : '绑定 Google' }}
          </button>
        </div>
      </div>

      <!-- 登录账号（只读） -->
      <div class="vx-card vx-acct-row">
        <div>
          <strong class="vx-row-title">登录账号</strong>
          <div class="vx-caption">不可修改，设密码后可用于登录</div>
        </div>
        <span class="vx-callout" style="color: var(--sub); font-variant-numeric: tabular-nums;">
          {{ auth.userInfo?.userName || '—' }}
        </span>
      </div>
      <p class="vx-caption vx-pwd-note">修改密码后，需要在各设备重新登录</p>

      <p v-if="deviceSession(auth.token)" class="vx-caption vx-pwd-note">本机已开启长期登录，连续 180 天未使用需重新登录。</p>

      <!-- 登录设备管理 -->
      <section class="vx-dev-sec">
        <div class="vx-dev-head">
          <h2 id="account-security-title" class="vx-section-title" style="margin: 0;">登录设备</h2>
          <button v-if="otherDevices.length" type="button" class="vx-m-act vx-tap" :disabled="devBusy" @click="signOutAllOthers">
            退出其他设备
          </button>
        </div>
        <div class="vx-card vx-dev-card">
          <div v-if="devicesError" class="vx-dev-err" role="alert">
            <span class="vx-caption">{{ devicesError }}</span>
            <button type="button" class="vx-btn-soft sm" :disabled="devBusy" @click="loadDevices">重试</button>
          </div>
          <template v-else>
            <div v-for="d in devices" :key="d.id" class="vx-dev-row">
              <span class="vx-m-ic" :class="{ 'is-on': d.current }"><VxIcon name="smartphone" :size="19" /></span>
              <div class="vx-m-copy">
                <strong class="vx-row-title">
                  {{ d.deviceName || (d.app ? '手机 App' : '网页浏览器') }}
                  <span v-if="d.current" class="vx-cur-tag">本机</span>
                </strong>
                <span class="vx-caption">{{ formatDevTime(d.signInTime) }}<template v-if="d.ip"> · {{ d.ip }}</template></span>
              </div>
              <button v-if="!d.current" type="button" class="vx-m-act is-danger vx-tap" :disabled="devBusy" @click="signOutOne(d)">
                退出
              </button>
            </div>
            <p v-if="!devices.length" class="vx-caption" style="text-align: center; padding: 10px 0;">暂无设备记录</p>
          </template>
        </div>
      </section>
    </template>

    <AppConfirm placement="sheet" :state="confirmState" @settle="settle" />

    <!-- 邮箱绑定 / 更换抽屉 -->
    <VxSheet fullscreen :open="sheet === 'email'" :title="methods?.emailVerified ? '更换邮箱' : '绑定邮箱'" @close="closeSheet">
      <form class="vx-sec-form" @submit.prevent="submitEmail">
        <p class="vx-callout" style="color: var(--sub); margin: 0;">
          邮箱可用于验证码和找回密码。设置平台密码后，也可以用它登录。
        </p>
        <input v-model.trim="form.email" type="email" maxlength="50" autocomplete="email" placeholder="name@example.com" class="vx-field" aria-label="邮箱地址" />
        <div class="vx-code-row">
          <input v-model.trim="form.emailCode" type="text" inputmode="numeric" maxlength="6" autocomplete="one-time-code" placeholder="输入 6 位验证码" class="vx-field" aria-label="邮箱验证码" />
          <button type="button" class="vx-btn-soft sm vx-code-btn" :disabled="!emailCanVerify || codeSec > 0 || sendingCode" @click="sendChangeEmailCode">
            {{ codeSec > 0 ? `${codeSec}s` : '发验证码' }}
          </button>
        </div>
        <p v-if="sheetNotice" class="vx-field-err" role="alert">{{ sheetNotice }}</p>
        <button type="submit" class="vx-btn-solid" style="width: 100%;" :disabled="!emailCanVerify || busy === 'email'">
          {{ busy === 'email' ? '验证中…' : (methods?.emailVerified ? '验证并换绑' : '验证并绑定') }}
        </button>
      </form>
    </VxSheet>

    <!-- 修改 / 设置 / 移除密码抽屉 -->
    <VxSheet fullscreen :open="sheet === 'password'" :title="removingPassword ? '移除密码登录' : (methods?.hasPassword ? '修改密码' : '设置密码')" :before-close="beforeClosePassword" @close="closeSheet">
      <div v-if="needsEmailForPassword" class="vx-sec-form">
        <p class="vx-body" style="margin: 0; color: var(--sub);">请先绑定并验证邮箱，再设置账号密码。</p>
        <button type="button" class="vx-btn-solid" style="width: 100%;" @click="bindEmailForPassword">去绑定邮箱</button>
      </div>

      <form v-else-if="removingPassword" class="vx-sec-form" @submit.prevent="submitRemovePassword">
        <p class="vx-callout" style="color: var(--sub); margin: 0;">
          移除后可继续使用已绑定的第三方登录。操作完成后需要重新登录。
        </p>
        <input v-model="form.oldPassword" type="password" autocomplete="current-password" placeholder="输入当前密码" class="vx-field" aria-label="当前密码" />
        <p v-if="sheetNotice" class="vx-field-err" role="alert">{{ sheetNotice }}</p>
        <button type="submit" class="vx-btn-danger" style="width: 100%;" :disabled="busy === 'remove-password'">
          {{ busy === 'remove-password' ? '处理中…' : '确认移除密码' }}
        </button>
        <button type="button" class="vx-btn-soft lg" style="width: 100%;" :disabled="Boolean(busy)" @click="toggleRemovePassword">返回</button>
      </form>

      <form v-else class="vx-sec-form" @submit.prevent="submitPassword">
        <template v-if="methods?.hasPassword">
          <input v-model="form.oldPassword" type="password" autocomplete="current-password" placeholder="当前旧密码" class="vx-field" aria-label="旧密码" />
          <div class="vx-forgot-row">
            <router-link to="/forgot-password" class="vx-btn-text vx-inline-link" @click="closeSheet">忘记密码？</router-link>
          </div>
        </template>
        <input v-model="form.newPassword" type="password" autocomplete="new-password" minlength="8" maxlength="20" placeholder="新密码（8–20 位含字母和数字）" class="vx-field" aria-label="新密码" />
        <input v-model="form.confirmPassword" type="password" autocomplete="new-password" minlength="8" maxlength="20" placeholder="再次输入新密码" class="vx-field" aria-label="确认新密码" />
        <p v-if="sheetNotice" class="vx-field-err" role="alert">{{ sheetNotice }}</p>
        <button type="submit" class="vx-btn-solid" style="width: 100%;" :disabled="busy === 'password'">
          {{ busy === 'password' ? '提交中…' : (methods?.hasPassword ? '保存新密码' : '设置密码') }}
        </button>
        <button
          v-if="methods?.canRemovePassword"
          type="button"
          class="vx-btn-text vx-remove-pwd-btn"
          :disabled="Boolean(busy)"
          @click="toggleRemovePassword"
        >
          移除密码登录
        </button>
      </form>
    </VxSheet>

    <!-- QQ / Google 绑定或解绑抽屉 -->
    <VxSheet :open="sheet === 'social'" :title="`${socialTarget.configured ? '解绑' : '绑定'} ${socialTarget.label}`" @close="closeSheet">
      <form class="vx-sec-form" @submit.prevent="submitSocial">
        <p class="vx-callout" style="color: var(--sub); margin: 0;">
          <template v-if="socialTarget.id === 'qq' && socialTarget.configured">
            解绑会同时移除网页和手机上的 QQ 登录方式。之后仍可用密码登录。
          </template>
          <template v-else-if="socialTarget.configured">
            解绑后仍可使用密码登录。需要恢复 {{ socialTarget.label }} 登录时，可以重新绑定。
          </template>
          <template v-else>
            授权后，下次可以使用 {{ socialTarget.label }} 登录当前账号（{{ auth.userInfo?.userName || auth.displayName }}）。
          </template>
        </p>
        <input
          v-if="methods?.hasPassword || socialTarget.configured"
          v-model="form.oldPassword"
          type="password"
          autocomplete="current-password"
          placeholder="输入当前账号密码确认"
          class="vx-field"
          aria-label="当前密码"
        />
        <p v-if="sheetNotice" class="vx-field-err" role="alert">{{ sheetNotice }}</p>
        <button
          v-if="oauthWaiting"
          type="button"
          class="vx-btn-soft lg"
          style="width: 100%;"
          @click="cancelOauth"
        >
          取消授权
        </button>
        <button
          v-else
          type="submit"
          :class="socialTarget.configured ? 'vx-btn-danger' : 'vx-btn-solid'"
          style="width: 100%;"
          :disabled="busy === socialTarget.id"
        >
          {{ busy === socialTarget.id
            ? '处理中…'
            : (socialTarget.configured ? `确认解绑 ${socialTarget.label}` : `前往 ${socialTarget.label} 授权`) }}
        </button>
      </form>
    </VxSheet>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { sendEmailCode, setPassword } from '@/screen/entities/auth/api'
import {
  fetchLoginDevices, fetchSignInMethods, removePassword, revokeLoginDevice, revokeOtherLoginDevices,
  startSocialBinding, unlinkSocial
} from '@/screen/entities/auth/security'
import { updatePassword, updateProfileEmail } from '@/screen/entities/user/api'
import { useAppAuthorization } from '@/screen/features/user-auth/appAuth'
import { useProfileGuide } from '@/screen/features/user-auth/profileGuide'
import WelcomeGuideBubble from '@/screen/features/user-auth/WelcomeGuideBubble.vue'
import { deviceSession } from '@/screen/shared/api/token'
import { handleUnauthorized } from '@/screen/shared/api/request'
import { inApp, supports } from '@/screen/shared/native'
import feedback from '@/utils/feedback'
import googleLogo from '@/assets/logo/google-connect.svg'
import qqLogo from '@/assets/logo/qq-login-small.png'
import { useBackLayer } from '../composables/useBackLayer'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import VxTopBar from '../components/VxTopBar.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxSheet from '../components/VxSheet.vue'
import VxStateView from '../components/VxStateView.vue'
import VxLegacy from '../components/VxLegacy.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const { authorize, waiting: oauthWaiting, cancel: cancelOauth } = useAppAuthorization()
const { active: profileGuide, stage: guideStage, openSecurity, dismiss: dismissProfileGuide } = useProfileGuide()

const loading = ref(true)
const methods = ref(null)
const methodsError = ref('')
const nativeQq = ref(false)
const devices = ref([])
const devicesError = ref('')
const devBusy = ref(false)

const { confirmState, confirm, settle } = useConfirm()
const verifiedAddress = ref('')
useBackLayer(verifiedAddress, () => { verifiedAddress.value = '' })
const sheet = ref('')
const busy = ref('')
const sheetNotice = ref('')
const removingPassword = ref(false)
const resumePasswordSetup = ref(false)
const sendingCode = ref(false)
const codeSec = ref(0)
let codeTimer = null
const socialTarget = reactive({ id: 'qq', label: 'QQ', configured: false })
const form = reactive({ email: '', emailCode: '', oldPassword: '', newPassword: '', confirmPassword: '' })

const emailCanVerify = computed(() => /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email)
  && (!methods.value?.emailVerified || form.email.toLowerCase() !== methods.value?.email?.toLowerCase()))
const needsEmailForPassword = computed(() => Boolean(methods.value && !methods.value.hasPassword && !methods.value.emailVerified))

const boundCount = computed(() => {
  const m = methods.value
  if (!m) return 0
  return [m.emailVerified, m.hasPassword, m.qqBound, m.googleBound].filter(Boolean).length
})

const emailSummary = computed(() => {
  const m = methods.value
  if (!m?.email) return '未绑定 · 用于账号找回和邮件服务'
  const [local = '', domain = ''] = m.email.split('@')
  const masked = domain ? `${local.slice(0, 2)}••••@${domain}` : m.email
  return m.emailVerified ? `已验证 · ${masked}` : `待验证 · ${masked}`
})

const qqSummary = computed(() => {
  const m = methods.value
  if (!m) return ''
  if (!m.qqAvailable) return (m.qqBound ? '已绑定 · ' : '') + 'QQ 登录暂未开放'
  if (!m.qqBound) return m.qqUnionEnabled ? '未绑定 · 绑定一次，网页和 App 通用' : '未绑定 · 可用 QQ 快捷登录'
  let status = m.canUnbindQq === false ? '已绑定 · 设置密码后可解绑' : '已绑定 · 可使用 QQ 登录'
  if (m.qqUnionEnabled && m.qqLinked) status = '已绑定 · 网页和手机可用同一 QQ 登录'
  else if (m.qqLegacyChannel === 'both') status = '已绑定 · 保留原有登录方式'
  else if (m.qqUnionEnabled) {
    status = m.qqLegacyChannel === 'android'
      ? '已绑定 · 用手机 QQ 登录一次即可在网页使用'
      : '已绑定 · 用 QQ 网页登录一次即可在手机使用'
  }
  if (!m.hasPassword && !status.includes('解绑')) status += '，设密码后可解绑'
  return status
})

const otherDevices = computed(() => devices.value.filter((d) => !d.current))

function socialSummary(id, label) {
  const m = methods.value
  if (!m) return ''
  if (!m[`${id}Available`]) return `${m[`${id}Bound`] ? '已绑定 · ' : ''}${label} 登录暂未开放`
  if (m[`${id}Bound`]) {
    const canUnbind = m[`canUnbind${id[0].toUpperCase()}${id.slice(1)}`]
    return canUnbind === false ? '已绑定 · 设置密码后可解绑' : `已绑定 · 可使用 ${label} 登录`
  }
  return `未绑定 · 可用 ${label} 快捷登录`
}

function formatDevTime(val) {
  if (!val) return ''
  const d = new Date(val)
  if (Number.isNaN(d.getTime())) return ''
  return `${d.getMonth() + 1}/${d.getDate()} ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
}

function resetForm() {
  sheetNotice.value = ''
  removingPassword.value = false
  resumePasswordSetup.value = false
  Object.assign(form, { email: '', emailCode: '', oldPassword: '', newPassword: '', confirmPassword: '' })
}

function openSheet(kind) {
  resetForm()
  if (kind === 'email' && !methods.value?.emailVerified) {
    form.email = methods.value?.email || ''
  }
  sheet.value = kind
}

function openSocial(id, label, configured) {
  resetForm()
  Object.assign(socialTarget, { id, label, configured })
  sheet.value = 'social'
}

function closeSheet() {
  if (oauthWaiting.value) cancelOauth()
  const was = sheet.value
  sheet.value = ''
  resetForm()
  if (was && route.query.method) {
    const next = { ...route.query }
    delete next.method
    router.replace({ query: next })
  }
}

function bindEmailForPassword() {
  openSheet('email')
  resumePasswordSetup.value = true
}

function toggleRemovePassword() {
  removingPassword.value = !removingPassword.value
  sheetNotice.value = ''
  Object.assign(form, { oldPassword: '', newPassword: '', confirmPassword: '' })
}

function beforeClosePassword(reason) {
  if (reason === 'back' && removingPassword.value) {
    toggleRemovePassword()
    return false
  }
  return true
}

function stopCodeTimer() {
  if (codeTimer) {
    clearInterval(codeTimer)
    codeTimer = null
  }
}

async function sendChangeEmailCode() {
  if (sendingCode.value || codeSec.value > 0 || !emailCanVerify.value) return
  sheetNotice.value = ''
  sendingCode.value = true
  try {
    await sendEmailCode(form.email, 'CHANGE_EMAIL')
    feedback.success('验证码已发出')
    stopCodeTimer()
    codeSec.value = 60
    codeTimer = window.setInterval(() => {
      if (codeSec.value <= 1) {
        codeSec.value = 0
        stopCodeTimer()
      } else {
        codeSec.value -= 1
      }
    }, 1000)
  } catch (err) {
    sheetNotice.value = err?.message || '验证码发送失败'
  } finally {
    sendingCode.value = false
  }
}

async function submitEmail() {
  if (busy.value || !emailCanVerify.value) return
  if (!/^\d{6}$/.test(form.emailCode)) {
    sheetNotice.value = '请输入 6 位邮箱验证码'
    return
  }
  busy.value = 'email'
  sheetNotice.value = ''
  const resume = resumePasswordSetup.value
  try {
    const email = form.email
    await updateProfileEmail({ email, emailCode: form.emailCode })
    auth.fetchUser().catch(() => {})
    await loadMethodsOnly()
    if (sheet.value !== 'email' || form.email !== email) return
    if (resume && methods.value?.emailVerified) {
      feedback.success('邮箱已验证并绑定')
      openSheet('password')
    } else {
      closeSheet()
      const [local, domain] = email.split('@')
      verifiedAddress.value = local.slice(0, 2) + '••••@' + domain
    }
  } catch (err) {
    sheetNotice.value = err?.message || '邮箱验证失败'
  } finally {
    busy.value = ''
  }
}

async function submitPassword() {
  if (busy.value) return
  if (needsEmailForPassword.value) { sheetNotice.value = '请先绑定并验证邮箱'; return }
  if (!/^(?=.*[A-Za-z])(?=.*\d)\S{8,20}$/.test(form.newPassword)) {
    sheetNotice.value = '新密码须为 8–20 位，包含字母和数字，且不能含空格'
    return
  }
  if (form.newPassword !== form.confirmPassword) {
    sheetNotice.value = '两次输入的密码不一致'
    return
  }
  busy.value = 'password'
  sheetNotice.value = ''
  const token = auth.token
  try {
    if (methods.value?.hasPassword) {
      await updatePassword({
        oldPassword: form.oldPassword,
        newPassword: form.newPassword,
        confirmPassword: form.confirmPassword
      })
      await handleUnauthorized(token, { passwordChanged: true })
      return
    }
    await setPassword({ password: form.newPassword, confirmPassword: form.confirmPassword })
    feedback.success('密码登录已设置')
    await loadMethodsOnly()
    closeSheet()
  } catch (err) {
    sheetNotice.value = err?.message || '密码设置失败'
  } finally {
    busy.value = ''
  }
}

async function submitRemovePassword() {
  if (busy.value || !methods.value?.canRemovePassword) return
  if (!form.oldPassword) { sheetNotice.value = '请输入当前密码'; return }
  busy.value = 'remove-password'
  sheetNotice.value = ''
  const token = auth.token
  try {
    await removePassword(form.oldPassword)
    await handleUnauthorized(token)
    if (route.name === 'UserLogin' && !auth.token) {
      await router.replace({ name: 'UserLogin', query: { passwordRemoved: '1' } })
    }
  } catch (err) {
    sheetNotice.value = err?.message || '无法移除密码登录'
  } finally {
    busy.value = ''
  }
}

async function submitSocial() {
  if (busy.value) return
  const { id, label, configured } = socialTarget
  busy.value = id
  sheetNotice.value = ''
  try {
    if (!configured && inApp) {
      const channel = id === 'qq' && nativeQq.value ? 'qqandroid' : id
      const password = form.oldPassword
      form.oldPassword = ''
      const res = await authorize(channel, 'bind', { password })
      if (res?.status !== 'bound') {
        throw new Error(res?.status === 'conflict' ? '此账户已与其他账号绑定，请更换账户重新授权。' : '绑定未完成，请重试。')
      }
      await loadMethodsOnly()
      closeSheet()
      feedback.success(`${label} 已绑定`)
    } else if (!configured) {
      const res = await startSocialBinding(id, form.oldPassword)
      if (!res?.url) throw new Error(`未获取到 ${label} 授权地址`)
      window.location.assign(res.url)
      return
    } else {
      const ok = await unlinkSocial(id, form.oldPassword)
      if (ok !== true) {
        await loadMethodsOnly()
        closeSheet()
        feedback.error(`${label} 绑定状态已变更，请核对当前登录方式。`)
      } else {
        await loadMethodsOnly()
        closeSheet()
        feedback.success(`${label} 已解绑`)
      }
    }
  } catch (err) {
    sheetNotice.value = err?.message || `${label} ${configured ? '解绑' : '授权'}失败`
  } finally {
    busy.value = ''
  }
}

async function signOutOne(d) {
  if (devBusy.value || d.current) return
  if (!await confirm({
    title: '退出该设备？',
    message: (d.deviceName || '这台设备') + ' 需要重新登录后才能继续使用。',
    danger: true,
    confirmText: '确认退出'
  })) return
  devBusy.value = true
  try {
    await revokeLoginDevice(d.id)
    feedback.success('该设备已退出')
    await loadDevices()
  } catch (err) {
    feedback.error(err?.message || '退出失败')
  } finally {
    devBusy.value = false
  }
}

async function signOutAllOthers() {
  const count = otherDevices.value.length
  if (devBusy.value || !count) return
  if (!await confirm({
    title: '退出其他设备？',
    message: '当前设备将保持登录，其他 ' + count + ' 台设备需要重新登录。',
    danger: true,
    confirmText: '确认退出'
  })) return
  devBusy.value = true
  try {
    await revokeOtherLoginDevices()
    feedback.success('其他设备均已退出')
    await loadDevices()
  } catch (err) {
    feedback.error(err?.message || '退出失败')
  } finally {
    devBusy.value = false
  }
}

async function loadMethodsOnly() {
  try {
    const data = await fetchSignInMethods()
    methods.value = data
    methodsError.value = ''
    nativeQq.value = Boolean(data?.qqUnionEnabled && data?.qqandroidAvailable && inApp && await supports('qqandroid').catch(() => false))
  } catch (err) {
    methodsError.value = err?.message || '暂时无法读取登录方式'
  }
}

async function loadDevices() {
  devBusy.value = true
  devicesError.value = ''
  try {
    const list = await fetchLoginDevices()
    devices.value = Array.isArray(list) ? list : []
  } catch (err) {
    devicesError.value = err?.message || '暂时无法读取登录设备'
  } finally {
    devBusy.value = false
  }
}

function applyRouteQuery() {
  if (!methods.value) return
  const query = { ...route.query }
  if (query.method === 'qqandroid') query.method = 'qq'
  if (Object.hasOwn(query, 'qqandroid')) {
    query.qq = query.qqandroid
    delete query.qqandroid
  }
  const providers = [
    { id: 'qq', label: 'QQ', configured: Boolean(methods.value.qqBound), disabled: !methods.value.qqAvailable || (methods.value.qqBound && !methods.value.canUnbindQq) },
    { id: 'google', label: 'Google', configured: Boolean(methods.value.googleBound), disabled: !methods.value.googleAvailable || (methods.value.googleBound && !methods.value.canUnbindGoogle) }
  ]
  let handled = false
  for (const p of providers) {
    if (!Object.hasOwn(query, p.id)) continue
    const result = query[p.id]
    const errMap = {
      conflict: `这个 ${p.label} 账户已绑定到其他账号，请更换账户重新授权。`,
      cancelled: `你已取消 ${p.label} 授权。`,
      expired: `${p.label} 授权已过期，请重试。`,
      failed: `未完成 ${p.label} 授权，请稍后重试。`
    }
    if (result === 'bound' && p.configured) {
      feedback.success(`${p.label} 已绑定，下次可以使用 ${p.label} 登录。`)
    } else if (typeof result === 'string' && Object.hasOwn(errMap, result)) {
      feedback.error(errMap[result])
    }
    delete query[p.id]
    if (query.method === p.id) delete query.method
    handled = true
  }
  if (handled) router.replace({ query })
  if (query.method === 'email' && sheet.value !== 'email') openSheet('email')
  else if (query.method === 'password') openSheet('password')
  else if (query.method === 'qq' && !providers[0].disabled) openSocial('qq', 'QQ', providers[0].configured)
  else if (query.method === 'google' && !providers[1].disabled) openSocial('google', 'Google', providers[1].configured)
}

async function loadAll() {
  loading.value = true
  methodsError.value = ''
  devicesError.value = ''
  try {
    const [mRes, dRes] = await Promise.allSettled([fetchSignInMethods(), fetchLoginDevices()])
    if (mRes.status === 'fulfilled') {
      methods.value = mRes.value
      nativeQq.value = Boolean(mRes.value?.qqUnionEnabled && mRes.value?.qqandroidAvailable && inApp && await supports('qqandroid').catch(() => false))
    } else {
      methods.value = null
      methodsError.value = mRes.reason?.message || '请检查网络后重试'
    }
    if (dRes.status === 'fulfilled') {
      devices.value = Array.isArray(dRes.value) ? dRes.value : []
    } else {
      devices.value = []
      devicesError.value = dRes.reason?.message || '暂时无法读取登录设备'
    }
  } finally {
    loading.value = false
  }
  if (methods.value) applyRouteQuery()
}

watch(() => [route.query.method, route.query.qq, route.query.qqandroid, route.query.google], () => {
  if (!loading.value && methods.value) applyRouteQuery()
})

onMounted(() => {
  if (profileGuide.value) openSecurity()
  loadAll()
})

onBeforeUnmount(stopCodeTimer)
</script>

<style scoped>
.vx-email-confirmed {
  display: flex;
  flex-direction: column;
  min-height: calc(100dvh - var(--vx-safe-top) - var(--vx-safe-bottom) - 48px);
}
.vx-email-receipt {
  margin: auto 0;
  text-align: center;
  padding: 32px 0;
  overflow-wrap: anywhere;
}
.vx-receipt-icon {
  width: 96px;
  height: 96px;
  border-radius: 50%;
  display: grid;
  place-items: center;
  margin: auto;
  background: var(--lg-surface);
  box-shadow: var(--lg-depth);
  backdrop-filter: var(--lg-blur);
}
.vx-email-receipt h1 { margin: 16px 0 8px; }
.vx-email-receipt p { margin: 0 12px 32px; color: var(--sub); }
.vx-email-receipt button {
  width: 100%;
  display: flex;
  align-items: center;
  padding: 20px;
  gap: 10px;
  font-weight: 600;
}
.vx-email-receipt button .vx-caption { margin-left: auto; }
.vx-skel-col { display: flex; flex-direction: column; }

.vx-sec-hero {
  border-radius: 30px;
  padding: 16px;
  background: linear-gradient(145deg, var(--own), var(--btn));
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 18px;
}

.vx-sh-copy {
  flex: 1;
  min-width: 0;
  overflow-wrap: anywhere;
}
.vx-sh-copy p { margin: 4px 0 0; }
.vx-security-page > .vx-section-title { margin: 0 2px 10px; }
.vx-methods-card {
  padding: 8px 16px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-bottom: 16px;
}

.vx-method-row, .vx-dev-row {
  min-height: 54px;
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-m-ic {
  width: 42px;
  height: 42px;
  border-radius: 14px;
  background: var(--fill);
  color: var(--sub);
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
}

.vx-m-ic.is-on {
  background: var(--own);
  color: var(--on);
}

.vx-m-ic.is-brand {
  background: #ffffff;
  box-shadow: inset 0 0 0 1px rgba(15, 23, 42, .08);
}

.vx-m-ic.is-brand.is-on {
  background: #ffffff;
  box-shadow: inset 0 0 0 1.5px color-mix(in srgb, var(--seed) 52%, transparent);
}

.vx-brand-logo {
  display: block;
  width: 22px;
  height: 22px;
  object-fit: contain;
}

.vx-m-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.vx-m-title {
  margin: 0;
}

.vx-m-act {
  min-height: 44px;
  min-width: 44px;
  padding: 0 12px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  font-size: 14px;
  font-weight: 600;
  color: var(--on);
  flex: none;
}

.vx-m-act.is-pill {
  padding: 0 16px;
  border-radius: 22px;
  background: var(--btn);
}

.vx-m-act.is-danger { color: var(--err); }
.vx-m-act:disabled { opacity: 0.4; }

.vx-acct-row {
  padding: 16px 18px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.vx-pwd-note {
  margin: 8px 4px 18px;
}

.vx-dev-sec { margin-top: 8px; }

.vx-dev-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 10px;
}

.vx-dev-card {
  padding: 8px 16px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.vx-dev-err {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 10px 0;
}

.vx-cur-tag {
  display: inline-block;
  margin-left: 6px;
  padding: 1px 7px;
  border-radius: 999px;
  background: var(--own);
  color: var(--on);
  font-size: 11px;
  font-weight: 600;
}

.vx-sec-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-code-row {
  display: flex;
  gap: 8px;
  align-items: center;
}

.vx-code-row .vx-field {
  flex: 1;
  min-width: 0;
}

.vx-code-btn {
  flex: none;
}

.vx-forgot-row {
  display: flex;
  justify-content: flex-end;
  margin: -6px 0 -4px;
}

.vx-inline-link {
  display: inline-flex;
  align-items: center;
  min-height: 44px;
  font-size: 14px;
  text-decoration: none;
}

.vx-remove-pwd-btn {
  width: 100%;
  min-height: 44px;
  color: var(--err);
}
</style>
