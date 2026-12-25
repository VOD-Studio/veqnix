<template>
  <div class="vx-page vx-security-page">
    <VxTopBar mode="detail" title="账户安全" :edge-fade="edgeFade" />

    <div v-if="loading" class="vx-skel-col">
      <div class="vx-skel" style="height: 196px; border-radius: 28px;"></div>
      <div class="vx-skel" style="height: 240px; border-radius: 26px; margin-top: 18px;"></div>
    </div>

    <template v-else>
      <!-- 登录方式数量大卡（AppSecurity 1:1 复刻） -->
      <div class="vx-sec-hero">
        <div class="vx-sh-copy">
          <div class="vx-sh-num">{{ boundCount }}</div>
          <strong class="vx-row-title">种方式能登录你的账号</strong>
          <p class="vx-callout vx-sh-sub">
            {{ boundCount >= 2 ? `丢了一种，还有 ${boundCount - 1} 种能找回来` : '再多绑一种方式，忘密码也能找回来' }}
          </p>
        </div>
        <VxGlassIcon name="shield" :size="108" />
      </div>

      <!-- 4 项认证方式：邮箱 / 密码 / QQ / Google（不含微信） -->
      <div class="vx-card vx-methods-card">
        <div class="vx-method-row">
          <span class="vx-m-ic" :class="{ 'is-on': methods?.emailVerified }"><VxIcon name="mail" :size="20" /></span>
          <div class="vx-m-copy">
            <strong class="vx-row-title">邮箱</strong>
            <span class="vx-caption">{{ emailSummary }}</span>
          </div>
          <button type="button" class="vx-m-act vx-tap" @click="openSheet('email')">
            {{ methods?.emailVerified ? '修改' : '绑定' }}
          </button>
        </div>

        <div class="vx-method-row">
          <span class="vx-m-ic" :class="{ 'is-on': methods?.hasPassword }"><VxIcon name="key-round" :size="20" /></span>
          <div class="vx-m-copy">
            <strong class="vx-row-title">密码</strong>
            <span class="vx-caption">{{ methods?.hasPassword ? '已设置，可用密码登录' : '未设置登录密码' }}</span>
          </div>
          <button type="button" class="vx-m-act vx-tap" @click="openSheet('password')">
            {{ methods?.hasPassword ? '修改' : '设置' }}
          </button>
        </div>

        <div class="vx-method-row">
          <span class="vx-m-ic" :class="{ 'is-on': methods?.qqBound }"><VxIcon name="message-circle" :size="20" /></span>
          <div class="vx-m-copy">
            <strong class="vx-row-title">QQ</strong>
            <span class="vx-caption">{{ socialSummary('qq', 'QQ') }}</span>
          </div>
          <button
            type="button"
            class="vx-m-act vx-tap"
            :class="{ 'is-pill': !methods?.qqBound }"
            :disabled="!methods?.qqAvailable || (methods?.qqBound && !methods?.canUnbindQq)"
            @click="openSocial('qq', 'QQ', Boolean(methods?.qqBound))"
          >
            {{ methods?.qqBound ? '解绑' : '绑定' }}
          </button>
        </div>

        <div class="vx-method-row">
          <span class="vx-m-ic" :class="{ 'is-on': methods?.googleBound }"><VxIcon name="messages-square" :size="20" /></span>
          <div class="vx-m-copy">
            <strong class="vx-row-title">Google</strong>
            <span class="vx-caption">{{ socialSummary('google', 'Google') }}</span>
          </div>
          <button
            type="button"
            class="vx-m-act vx-tap"
            :class="{ 'is-pill': !methods?.googleBound }"
            :disabled="!methods?.googleAvailable || (methods?.googleBound && !methods?.canUnbindGoogle)"
            @click="openSocial('google', 'Google', Boolean(methods?.googleBound))"
          >
            {{ methods?.googleBound ? '解绑' : '绑定' }}
          </button>
        </div>
      </div>

      <!-- 登录账号（只读） -->
      <div class="vx-card vx-acct-row">
        <div>
          <strong class="vx-row-title">登录账号</strong>
          <div class="vx-caption">不能改</div>
        </div>
        <span class="vx-callout" style="color: var(--sub); font-variant-numeric: tabular-nums;">
          {{ auth.userInfo?.userName || '—' }}
        </span>
      </div>
      <p class="vx-caption vx-pwd-note">改密码后，其他设备要重新登录</p>

      <!-- 登录设备管理（feat/app-long-session） -->
      <section class="vx-dev-sec">
        <div class="vx-dev-head">
          <h2 class="vx-section-title" style="margin: 0;">登录设备</h2>
          <button v-if="otherDevices.length" type="button" class="vx-m-act vx-tap" :disabled="devBusy" @click="signOutAllOthers">
            退出其他设备
          </button>
        </div>
        <div class="vx-card vx-dev-card">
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
        </div>
      </section>
    </template>

    <!-- 邮箱绑定 / 更换抽屉 -->
    <VxSheet :open="sheet === 'email'" :title="methods?.emailVerified ? '更换邮箱' : '绑定邮箱'" @close="sheet = ''">
      <form class="vx-sec-form" @submit.prevent="submitEmail">
        <input v-model.trim="form.email" type="email" placeholder="name@example.com" class="vx-field" />
        <div class="vx-code-row">
          <input v-model.trim="form.emailCode" type="text" inputmode="numeric" maxlength="6" placeholder="6 位验证码" class="vx-field" />
          <button type="button" class="vx-btn-soft sm" :disabled="codeSec > 0" @click="sendChangeEmailCode">
            {{ codeSec > 0 ? `${codeSec}s` : '发验证码' }}
          </button>
        </div>
        <button type="submit" class="vx-btn-solid" style="width: 100%;" :disabled="busy">
          {{ busy ? '验证中…' : '验证并保存' }}
        </button>
      </form>
    </VxSheet>

    <!-- 修改 / 设置密码抽屉 -->
    <VxSheet :open="sheet === 'password'" :title="methods?.hasPassword ? '修改密码' : '设置密码'" @close="sheet = ''">
      <form class="vx-sec-form" @submit.prevent="submitPassword">
        <input v-if="methods?.hasPassword" v-model="form.oldPassword" type="password" placeholder="当前旧密码" class="vx-field" />
        <input v-model="form.newPassword" type="password" placeholder="新密码（8–20 位含字母和数字）" class="vx-field" />
        <input v-model="form.confirmPassword" type="password" placeholder="再输一次新密码" class="vx-field" />
        <button type="submit" class="vx-btn-solid" style="width: 100%;" :disabled="busy">
          {{ busy ? '提交中…' : '保存密码' }}
        </button>
      </form>
    </VxSheet>

    <!-- QQ / Google 绑定或解绑抽屉 -->
    <VxSheet :open="sheet === 'social'" :title="`${socialTarget.configured ? '解绑' : '绑定'} ${socialTarget.label}`" @close="sheet = ''">
      <form class="vx-sec-form" @submit.prevent="submitSocial">
        <p class="vx-callout" style="color: var(--sub); margin: 0;">
          {{ socialTarget.configured ? `解绑后仍可使用密码或其他已绑方式登录。` : `授权后，下次可直接用 ${socialTarget.label} 登录 veqnix。` }}
        </p>
        <input
          v-if="methods?.hasPassword || socialTarget.configured"
          v-model="form.oldPassword"
          type="password"
          placeholder="输入当前账号密码确认"
          class="vx-field"
        />
        <button
          type="submit"
          class="vx-btn-solid"
          :style="socialTarget.configured ? 'width: 100%; background: var(--err);' : 'width: 100%;'"
          :disabled="busy"
        >
          {{ busy ? '处理中…' : (socialTarget.configured ? `确认解绑 ${socialTarget.label}` : `前往 ${socialTarget.label} 授权`) }}
        </button>
      </form>
    </VxSheet>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { sendEmailCode, setPassword } from '@/screen/entities/auth/api'
import {
  fetchLoginDevices, fetchSignInMethods, revokeLoginDevice, revokeOtherLoginDevices, startSocialBinding, unlinkSocial
} from '@/screen/entities/auth/security'
import { updatePassword, updateProfileEmail } from '@/screen/entities/user/api'
import { useAppAuthorization } from '@/screen/features/user-auth/appAuth'
import { handleUnauthorized } from '@/screen/shared/api/request'
import { inApp, supports } from '@/screen/shared/native'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxSheet from '../components/VxSheet.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const auth = useAuthStore()
const { authorize } = useAppAuthorization()

const loading = ref(true)
const methods = ref(null)
const nativeQq = ref(false)
const devices = ref([])
const devBusy = ref(false)

const sheet = ref('')
const busy = ref(false)
const codeSec = ref(0)
let codeTimer = null
const socialTarget = reactive({ id: 'qq', label: 'QQ', configured: false })
const form = reactive({ email: '', emailCode: '', oldPassword: '', newPassword: '', confirmPassword: '' })

const boundCount = computed(() => {
  const m = methods.value
  if (!m) return 0
  return [m.emailVerified, m.hasPassword, m.qqBound, m.googleBound].filter(Boolean).length
})

const emailSummary = computed(() => {
  const m = methods.value
  if (!m?.email) return '还没绑定'
  const [local = '', domain = ''] = m.email.split('@')
  const masked = domain ? `${local.slice(0, 2)}***@${domain}` : m.email
  return m.emailVerified ? `${masked}，已验证` : `${masked}，待验证`
})

const otherDevices = computed(() => devices.value.filter((d) => !d.current))

function socialSummary(id, label) {
  const m = methods.value
  if (!m) return ''
  if (!m[`${id}Available`]) return `${label} 暂未开放`
  if (m[`${id}Bound`]) return m[`canUnbind${label}`] === false ? '已绑定，设密码后可解绑' : '已绑定'
  return '还没绑定'
}

function formatDevTime(val) {
  if (!val) return ''
  const d = new Date(val)
  if (Number.isNaN(d.getTime())) return ''
  return `${d.getMonth() + 1}/${d.getDate()} ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
}

function openSheet(kind) {
  Object.assign(form, { email: '', emailCode: '', oldPassword: '', newPassword: '', confirmPassword: '' })
  sheet.value = kind
}

function openSocial(id, label, configured) {
  Object.assign(socialTarget, { id, label, configured })
  form.oldPassword = ''
  sheet.value = 'social'
}

async function sendChangeEmailCode() {
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email)) return feedback.error('请填对邮箱')
  try {
    await sendEmailCode(form.email, 'CHANGE_EMAIL')
    feedback.success('验证码已发出')
    codeSec.value = 60
    codeTimer = setInterval(() => {
      codeSec.value -= 1
      if (codeSec.value <= 0) {
        clearInterval(codeTimer)
        codeTimer = null
      }
    }, 1000)
  } catch (err) {
    feedback.error(err?.message || '发送失败')
  }
}

async function submitEmail() {
  if (!/^\d{6}$/.test(form.emailCode)) return feedback.error('请填 6 位验证码')
  busy.value = true
  try {
    await updateProfileEmail({ email: form.email, emailCode: form.emailCode })
    feedback.success('邮箱已绑定')
    sheet.value = ''
    await loadAll()
  } catch (err) {
    feedback.error(err?.message || '验证失败')
  } finally {
    busy.value = false
  }
}

async function submitPassword() {
  if (!/^(?=.*[A-Za-z])(?=.*\d)\S{8,20}$/.test(form.newPassword)) {
    return feedback.error('密码须 8–20 位，包含字母和数字，无空格')
  }
  if (form.newPassword !== form.confirmPassword) return feedback.error('两次输入的密码不一致')
  busy.value = true
  try {
    if (methods.value?.hasPassword) {
      const token = auth.token
      await updatePassword({ oldPassword: form.oldPassword, newPassword: form.newPassword, confirmPassword: form.confirmPassword })
      await handleUnauthorized(token, { passwordChanged: true })
      return
    }
    await setPassword({ password: form.newPassword, confirmPassword: form.confirmPassword })
    feedback.success('密码已设置')
    sheet.value = ''
    await loadAll()
  } catch (err) {
    feedback.error(err?.message || '保存密码失败')
  } finally {
    busy.value = false
  }
}

async function submitSocial() {
  busy.value = true
  try {
    const { id, label, configured } = socialTarget
    if (!configured && inApp) {
      const channel = id === 'qq' && nativeQq.value ? 'qqandroid' : id
      const res = await authorize(channel, 'bind', { password: form.oldPassword })
      if (res?.status !== 'bound') throw new Error(res?.status === 'conflict' ? '此账户已绑定其他账号' : '绑定未完成')
      feedback.success(`${label} 已绑定`)
    } else if (!configured) {
      const res = await startSocialBinding(id, form.oldPassword)
      if (res?.url) window.location.assign(res.url)
      return
    } else {
      await unlinkSocial(id, form.oldPassword)
      feedback.success(`${label} 已解绑`)
    }
    sheet.value = ''
    await loadAll()
  } catch (err) {
    feedback.error(err?.message || '操作失败')
  } finally {
    busy.value = false
  }
}

async function signOutOne(d) {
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

async function loadDevices() {
  try {
    const list = await fetchLoginDevices()
    devices.value = Array.isArray(list) ? list : []
  } catch {
    devices.value = []
  }
}

async function loadAll() {
  loading.value = true
  try {
    const [mRes, dRes] = await Promise.allSettled([fetchSignInMethods(), fetchLoginDevices()])
    if (mRes.status === 'fulfilled') {
      methods.value = mRes.value
      nativeQq.value = Boolean(mRes.value?.qqUnionEnabled && mRes.value?.qqandroidAvailable && inApp && await supports('qqandroid'))
    }
    devices.value = dRes.status === 'fulfilled' && Array.isArray(dRes.value) ? dRes.value : []
  } finally {
    loading.value = false
  }
}

onMounted(loadAll)
onBeforeUnmount(() => { if (codeTimer) clearInterval(codeTimer) })
</script>

<style scoped>
.vx-skel-col { display: flex; flex-direction: column; }

.vx-sec-hero {
  border-radius: 30px;
  padding: 22px;
  background: linear-gradient(145deg, var(--own), var(--btn));
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 18px;
}

.vx-sh-num {
  font-size: 68px;
  line-height: 70px;
  font-weight: 800;
  letter-spacing: -0.04em;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.vx-sh-sub {
  margin: 8px 0 0;
  color: var(--sub);
}

.vx-methods-card {
  padding: 8px 16px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  margin-bottom: 16px;
}

.vx-method-row, .vx-dev-row {
  min-height: 62px;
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

.vx-m-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.vx-m-act {
  padding: 8px 12px;
  font-size: 14px;
  font-weight: 600;
  color: var(--on);
  flex: none;
}

.vx-m-act.is-pill {
  padding: 8px 16px;
  border-radius: 18px;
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
  margin: 10px 6px 24px;
  color: var(--sub);
}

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
  gap: 4px;
}

.vx-cur-tag {
  margin-left: 6px;
  padding: 2px 7px;
  border-radius: 8px;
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
  gap: 10px;
  align-items: center;
}

.vx-code-row .vx-field {
  flex: 1;
  min-width: 0;
}
</style>
