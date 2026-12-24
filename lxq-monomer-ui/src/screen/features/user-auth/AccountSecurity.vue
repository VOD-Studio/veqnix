<template>
  <div ref="panel" class="account-security" :data-editor="open || undefined" :aria-busy="loading || Boolean(busy)">
    <div v-if="loading" class="security-placeholder" role="status">
      <SkeletonBlock v-for="index in 4" :key="index" height="78px" />
      <span class="security-visually-hidden">正在加载登录方式</span>
    </div>
    <div v-else-if="loadError" class="security-feedback" role="alert">
      <span>{{ loadError }}</span>
      <button type="button" class="security-action" @click="initialize">重试</button>
    </div>
    <template v-else-if="methods">
      <ul class="security-methods" aria-label="管理登录方式和邮箱">
        <li v-for="row in rows" :key="row.id" class="security-method">
          <div class="security-method__row">
            <div class="security-method__icon">
              <img v-if="row.logo" :src="row.logo" width="24" height="24" alt="" />
              <AppIcon v-else :name="row.icon" :size="24" :stroke-width="1.65" />
            </div>
            <div class="security-method__copy">
              <h3>{{ row.title }}</h3>
              <p :id="'security-status-' + row.id">
                <span v-if="row.configured" class="security-method__marker" aria-hidden="true"></span>
                {{ row.status }}
              </p>
            </div>
            <button
              type="button"
              class="security-action"
              :data-security-action="row.id"
              :disabled="row.disabled || Boolean(busy)"
              :aria-expanded="open === row.id"
              :aria-controls="open === row.id ? 'security-editor-' + row.id : undefined"
              :aria-describedby="'security-status-' + row.id"
              @click="toggle(row.id)"
            >
              {{ open === row.id ? '收起' : row.action }}
            </button>
          </div>

          <form v-if="open === 'email' && row.id === 'email'" id="security-editor-email"
                class="security-editor" @submit.prevent="saveEmail">
            <p>邮箱可用于验证码和找回密码。设置平台密码后，也可以用它登录。</p>
            <label>
              <span>{{ methods.emailVerified ? '新邮箱' : '常用邮箱' }}</span>
              <input v-model.trim="form.email" type="email" maxlength="50" autocomplete="email"
                     placeholder="name@example.com" required />
            </label>
            <div class="security-code">
              <label>
                <span>邮箱验证码</span>
                <input v-model.trim="form.emailCode" type="text" inputmode="numeric" maxlength="6"
                       autocomplete="one-time-code" placeholder="输入 6 位验证码" required />
              </label>
              <EmailCodeButton :email="form.email" scene="CHANGE_EMAIL" :disabled="!emailCanVerify || Boolean(busy)"
                               @sent="codeSent" @error="feedback.error" />
            </div>
            <p v-if="notice" class="security-feedback" data-tone="error" role="alert">{{ notice }}</p>
            <footer class="security-editor__actions">
              <button type="button" class="security-action" :disabled="Boolean(busy)" @click="close">取消</button>
              <AppButton native-type="submit" :disabled="!emailCanVerify" :loading="busy === 'email'">
                {{ methods.emailVerified ? '验证并换绑' : '验证并绑定' }}
              </AppButton>
            </footer>
          </form>

          <div v-if="open === 'password' && row.id === 'password'" id="security-editor-password" class="security-editor">
            <div class="security-login-account">
              <p v-if="auth.userInfo?.userName">登录账号 <strong>{{ auth.userInfo.userName }}</strong></p>
              <p>登录账号不可修改。设置密码后，可用登录账号、已验证邮箱或已登记手机号登录。</p>
            </div>
            <template v-if="needsEmailForPassword">
              <p>请先绑定并验证邮箱，再设置账号密码。</p>
              <footer class="security-editor__actions">
                <button type="button" class="security-action" @click="close">取消</button>
                <AppButton @click="bindEmailForPassword">去绑定邮箱</AppButton>
              </footer>
            </template>

            <form v-else-if="removingPassword" class="security-editor__fields" @submit.prevent="deletePassword">
              <p>移除后可继续使用已绑定的第三方登录。操作完成后需要重新登录。</p>
              <label>
                <span>当前密码</span>
                <input v-model="form.oldPassword" type="password" autocomplete="current-password" required />
              </label>
              <p v-if="notice" class="security-feedback" data-tone="error" role="alert">{{ notice }}</p>
              <footer class="security-editor__actions">
                <button type="button" class="security-action" :disabled="Boolean(busy)" @click="togglePasswordRemoval">返回</button>
                <AppButton native-type="submit" type="danger" :loading="busy === 'remove-password'">确认移除密码</AppButton>
              </footer>
            </form>

            <form v-else class="security-editor__fields" @submit.prevent="savePassword">
              <p v-if="methods.hasPassword">修改密码后，需要在各设备重新登录。</p>
              <div v-if="methods.hasPassword" class="security-password-current">
                <label>
                  <span>旧密码</span>
                  <input v-model="form.oldPassword" type="password" autocomplete="current-password" required />
                </label>
                <router-link :to="{ name: 'ForgotPassword' }" class="security-forgot-link">忘记密码？</router-link>
              </div>
              <label>
                <span>{{ methods.hasPassword ? '新密码' : '账号密码' }}</span>
                <input v-model="form.newPassword" type="password" autocomplete="new-password"
                       minlength="8" maxlength="20" aria-describedby="security-password-hint" required />
              </label>
              <label>
                <span>{{ methods.hasPassword ? '确认新密码' : '确认密码' }}</span>
                <input v-model="form.confirmPassword" type="password" autocomplete="new-password"
                       minlength="8" maxlength="20" required />
              </label>
              <p id="security-password-hint">使用 8–20 个字符，包含字母和数字，且不能有空格。</p>
              <p v-if="notice" class="security-feedback" data-tone="error" role="alert">{{ notice }}</p>
              <footer class="security-editor__actions">
                <button v-if="methods.canRemovePassword" type="button" class="security-action security-action--quiet"
                        :disabled="Boolean(busy)" @click="togglePasswordRemoval">移除密码登录</button>
                <button type="button" class="security-action" :disabled="Boolean(busy)" @click="close">取消</button>
                <AppButton native-type="submit" :loading="busy === 'password'">
                  {{ methods.hasPassword ? '保存新密码' : '设置密码' }}
                </AppButton>
              </footer>
            </form>
          </div>

          <form v-if="row.provider && open === row.id" :id="'security-editor-' + row.id" class="security-editor"
                @submit.prevent="saveSocial(row)">
            <p v-if="row.id === 'qq' && row.configured">解绑会同时移除网页和手机上的 QQ 登录方式。之后仍可用密码登录。</p>
            <p v-else-if="!row.configured">授权后，下次可以使用 {{ row.provider }} 登录当前账号。</p>
            <p v-else>解绑后仍可使用密码登录。需要恢复 {{ row.provider }} 登录时，可以重新绑定。</p>
            <p v-if="inApp && !row.configured">当前账号为 {{ auth.userInfo?.userName || auth.displayName }}，请确认后再绑定。</p>
            <label v-if="methods.hasPassword || row.configured">
              <span>当前密码</span>
              <input v-model="form.oldPassword" type="password" autocomplete="current-password" required />
            </label>
            <p v-if="notice" class="security-feedback" data-tone="error" role="alert">{{ notice }}</p>
            <footer class="security-editor__actions">
              <button v-if="waiting" type="button" class="security-action" @click="cancel">取消授权</button>
              <button v-else type="button" class="security-action" :disabled="Boolean(busy)" @click="close">取消</button>
              <AppButton native-type="submit" :type="row.configured ? 'danger' : 'primary'" :loading="busy === row.id">
                {{ row.configured ? '确认解绑 ' + row.provider : '前往 ' + row.provider + ' 授权' }}
              </AppButton>
            </footer>
          </form>
        </li>
      </ul>
    </template>
  </div>
</template>

<script setup>
import feedback from '@/utils/feedback'
import { computed, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { setPassword } from '@/screen/entities/auth/api'
import { fetchSignInMethods, removePassword, startSocialBinding, unlinkSocial } from '@/screen/entities/auth/security'
import { updatePassword, updateProfileEmail } from '@/screen/entities/user/api'
import { handleUnauthorized } from '@/screen/shared/api/request'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'
import googleIcon from '@/assets/logo/google-connect.svg'
import qqIcon from '@/assets/logo/qq-connect.png'
import EmailCodeButton from './EmailCodeButton.vue'
import { inApp, supports } from '@/screen/shared/native'
import { useAppAuthorization } from './appAuth'

const { authorize, waiting, cancel } = useAppAuthorization()

const emit = defineEmits(['profile-changed'])
const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const panel = ref(null)
const methods = ref(null)
const nativeQq = ref(false)
const loading = ref(true)
const loadError = ref('')
const open = ref('')
const busy = ref('')
const notice = ref(null)
const removingPassword = ref(false)
const resumePasswordSetup = ref(false)
const form = reactive({ email: '', emailCode: '', oldPassword: '', newPassword: '', confirmPassword: '' })

const emailCanVerify = computed(() => /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email)
  && (!methods.value?.emailVerified || form.email.toLowerCase() !== methods.value.email?.toLowerCase()))
const needsEmailForPassword = computed(() => !methods.value?.hasPassword && !methods.value?.emailVerified)

const rows = computed(() => {
  const account = methods.value
  if (!account) return []
  const [local = '', domain = ''] = (account.email || '').split('@')
  const maskedEmail = domain ? local.slice(0, 2) + '••••@' + domain : ''
  const emailStatus = account.emailVerified ? '已验证 · ' + maskedEmail
    : maskedEmail ? '待验证 · ' + maskedEmail : '未绑定 · 用于账号找回和邮件服务'
  const passwordStatus = account.hasPassword ? '已设置 · 可使用密码登录' : '未设置 · 可自愿添加平台密码'

  return [
    {
      id: 'email', icon: 'mail', title: '邮箱绑定', status: emailStatus,
      configured: account.emailVerified, action: account.emailVerified ? '更换邮箱' : '绑定邮箱'
    },
    {
      id: 'password', icon: 'lock', title: '密码登录', status: passwordStatus,
      configured: account.hasPassword, action: account.hasPassword ? '修改密码' : '设置密码'
    },
    qqRow(account),
    socialRow('google', 'Google', googleIcon, account)
  ]
})

function qqRow(account) {
  const row = socialRow('qq', 'QQ', qqIcon, account)
  if (!account.qqAvailable) return row
  if (!row.configured) {
    if (account.qqUnionEnabled) row.status = '未绑定 · 绑定一次，即可在网页和 App 使用同一 QQ 登录'
    return row
  }
  if (account.qqUnionEnabled && account.qqLinked) {
    row.status = '已绑定 · 网页和手机可用同一 QQ 登录'
  } else if (account.qqLegacyChannel === 'both') {
    row.status = '已绑定 · 保留原有登录方式，尚未确认两个 QQ 是否相同'
  } else if (account.qqUnionEnabled) {
    row.status = account.qqLegacyChannel === 'android' ? '已绑定 · 用手机 QQ 登录一次，即可在网页上使用'
      : '已绑定 · 用 QQ 网页登录一次，即可在手机上使用'
  } else if (account.qqLegacyChannel === 'android') {
    row.status = '已绑定 · 可用手机 QQ 登录'
  } else if (account.qqBound && account.qqandroidAvailable) {
    row.status = '已绑定 · 可用 QQ 网页登录'
  } else {
    return row
  }
  if (!account.hasPassword) row.status += '。设置密码后可解绑'
  return row
}

function socialRow(id, provider, logo, account) {
  const configured = account[id + 'Bound']
  const available = account[id + 'Available']
  const canUnbind = account['canUnbind' + id[0].toUpperCase() + id.slice(1)]
  let status = '未绑定 · 可用 ' + provider + ' 快捷登录'
  if (!available) {
    status = (configured ? '已绑定 · ' : '') + provider + ' 登录暂未开放'
  } else if (configured) {
    status = canUnbind ? '已绑定 · 可使用 ' + provider + ' 登录' : '已绑定 · 设置密码后可解绑'
  }
  return {
    id, provider, logo, configured, status, title: provider + ' 绑定',
    action: (configured ? '解绑 ' : '绑定 ') + provider,
    disabled: !available || (configured && !canUnbind)
  }
}

async function loadMethods() {
  loading.value = true
  loadError.value = ''
  try {
    const data = await fetchSignInMethods()
    nativeQq.value = data.qqUnionEnabled && data.qqandroidAvailable && inApp && await supports('qqandroid')
    methods.value = data
  } catch (error) {
    loadError.value = error.message || '暂时无法读取登录方式'
  } finally {
    loading.value = false
  }
}

function applyRoute() {
  if (!methods.value) return
  const query = { ...route.query }
  if (query.method === 'qqandroid') query.method = 'qq'
  if (Object.hasOwn(query, 'qqandroid')) {
    query.qq = query.qqandroid
    delete query.qqandroid
  }
  let handled = false
  for (const { id, provider, configured } of rows.value) {
    if (!provider || !Object.hasOwn(query, id)) continue
    const result = query[id]
    const errors = {
      conflict: '这个 ' + provider + ' 账户已绑定到其他账号，请更换账户重新授权。',
      cancelled: '你已取消 ' + provider + ' 授权。',
      expired: provider + ' 授权已过期，请重试。',
      failed: '未完成 ' + provider + ' 授权，请稍后重试。'
    }
    if (result === 'bound' && configured) {
      feedback.success(provider + ' 已绑定，下次可以使用 ' + provider + ' 登录。')
    } else if (typeof result === 'string' && Object.hasOwn(errors, result)) {
      feedback.error(errors[result])
    }
    delete query[id]
    if (query.method === id) delete query.method
    handled = true
  }
  if (handled) router.replace({ query })
  if (rows.value.some(row => row.id === query.method && !row.disabled)) show(query.method)
}

function resetForm() {
  notice.value = null
  removingPassword.value = false
  resumePasswordSetup.value = false
  Object.assign(form, { email: '', emailCode: '', oldPassword: '', newPassword: '', confirmPassword: '' })
}

function focusEditor(id) {
  nextTick(() => {
    const editor = panel.value?.querySelector('#security-editor-' + id)
    const target = editor?.querySelector('input') || editor?.querySelector('.app-button')
    target?.focus()
  })
}

function show(id) {
  if (open.value !== id) {
    resetForm()
    if (id === 'email' && !methods.value?.emailVerified) form.email = methods.value?.email || ''
    open.value = id
  }
  focusEditor(id)
}

function bindEmailForPassword() {
  show('email')
  resumePasswordSetup.value = true
}

function close() {
  const id = open.value
  open.value = ''
  resetForm()
  if (id && route.query.method === id) {
    const query = { ...route.query }
    delete query.method
    router.replace({ query })
  }
  nextTick(() => panel.value?.querySelector('[data-security-action="' + id + '"]')?.focus())
}

function toggle(id) {
  if (open.value === id) close()
  else show(id)
}

function showError(message) {
  notice.value = message
}

function codeSent() {
  notice.value = null
}

function togglePasswordRemoval() {
  removingPassword.value = !removingPassword.value
  notice.value = null
  Object.assign(form, { oldPassword: '', newPassword: '', confirmPassword: '' })
  focusEditor('password')
}

async function saveEmail() {
  if (busy.value || !emailCanVerify.value) return
  if (!/^\d{6}$/.test(form.emailCode)) return showError('请输入 6 位邮箱验证码')
  busy.value = 'email'
  notice.value = null
  try {
    await updateProfileEmail({ email: form.email, emailCode: form.emailCode })
    feedback.success(methods.value.emailVerified ? '绑定邮箱已更新' : '邮箱已验证并绑定')
    emit('profile-changed')
    if (resumePasswordSetup.value) {
      await loadMethods()
      if (methods.value?.emailVerified) show('password')
    } else {
      await refreshList()
    }
  } catch (error) {
    feedback.error(error.message || '邮箱验证失败')
  } finally {
    busy.value = ''
  }
}

async function refreshList() {
  await loadMethods()
  close()
}

async function savePassword() {
  if (busy.value) return
  if (needsEmailForPassword.value) return showError('请先绑定并验证邮箱')
  if (!/^(?=.*[A-Za-z])(?=.*\d)\S{8,20}$/.test(form.newPassword)) return showError('新密码须为 8–20 位，包含字母和数字，且不能含空格')
  if (form.newPassword !== form.confirmPassword) return showError('两次输入的密码不一致')
  busy.value = 'password'
  notice.value = null
  const token = auth.token
  const { oldPassword, newPassword, confirmPassword } = form
  try {
    if (methods.value.hasPassword) {
      await updatePassword({ oldPassword, newPassword, confirmPassword })
      await handleUnauthorized(token, { passwordChanged: true })
      return
    }
    await setPassword({ password: newPassword, confirmPassword })
    feedback.success('密码登录已设置')
    await refreshList()
  } catch (error) {
    feedback.error(error.message || '密码设置失败')
  } finally {
    busy.value = ''
  }
}

async function deletePassword() {
  if (busy.value || !methods.value.canRemovePassword) return
  busy.value = 'remove-password'
  notice.value = null
  const token = auth.token
  try {
    await removePassword(form.oldPassword)
    await handleUnauthorized(token)
    if (route.name === 'UserLogin' && !auth.token) {
      await router.replace({ name: 'UserLogin', query: { passwordRemoved: '1' } })
    }
  } catch (error) {
    feedback.error(error.message || '无法移除密码登录')
  } finally {
    busy.value = ''
  }
}

async function saveSocial({ id, provider, configured, disabled }) {
  if (busy.value || disabled) return
  busy.value = id
  notice.value = null
  try {
    if (!configured && inApp) {
      const channel = id === 'qq' && nativeQq.value ? 'qqandroid' : id
      const resultPromise = authorize(channel, 'bind', { password: form.oldPassword })
      form.oldPassword = ''
      const result = await resultPromise
      if (result?.status !== 'bound') throw new Error(result?.status === 'conflict'
        ? '此账户已与其他账号绑定，请更换账户重新授权。' : '绑定未完成，请重试。')
      await refreshList()
      feedback.success(provider + ' 已绑定')
    } else if (!configured) {
      const result = await startSocialBinding(id, form.oldPassword)
      if (!result?.url) throw new Error('未获取到 ' + provider + ' 授权地址')
      window.location.assign(result.url)
      return
    } else if (await unlinkSocial(id, form.oldPassword) !== true) {
      await refreshList()
      feedback.error(provider + ' 绑定状态已变更，请核对当前登录方式。')
    } else {
      feedback.success(provider + ' 已解绑')
      await refreshList()
    }
  } catch (error) {
    feedback.error(error.message || provider + (configured ? ' 解绑失败' : ' 授权失败'))
  }
  busy.value = ''
}

watch(() => [route.query.method, route.query.qq, route.query.qqandroid, route.query.google], () => {
  if (!loading.value) applyRoute()
})
async function initialize() {
  await loadMethods()
  applyRoute()
}

onMounted(initialize)
</script>

<style scoped>
.account-security {
  --method-line: var(--portal-border, var(--screen-border-color));
  --method-surface: var(--portal-surface, var(--screen-bg-card));
  --method-quiet: var(--portal-soft, var(--screen-bg-soft));
  --method-text: var(--portal-text, var(--screen-text-primary));
  --method-muted: var(--portal-muted, var(--screen-text-secondary));
  --method-focus: var(--portal-accent, var(--screen-color-primary));
  display: grid;
  min-width: 0;
  gap: 12px;
  color: var(--method-text);
}

/* 输入框失焦后底部导航会立即恢复，编辑期间保留提交按钮的触控区域。 */
:global(.site-layout:has(.account-security[data-editor]) .site-header__dock) { visibility: hidden; }

.security-placeholder { display: grid; gap: 10px; }
.security-visually-hidden { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
.security-methods { margin: 0; padding: 0; list-style: none; border: 1px solid var(--method-line); border-radius: 10px; background: var(--method-surface); }
.security-method + .security-method { border-block-start: 1px solid var(--method-line); }

.security-method__row {
  display: grid;
  grid-template-columns: 32px minmax(0, 1fr) auto;
  min-block-size: 92px;
  align-items: center;
  gap: clamp(10px, 2.1vw, 20px);
  padding: 15px clamp(12px, 2.6vw, 24px);
}

.security-method__icon { display: grid; place-items: center; }
.security-method__icon img { display: block; }
.security-method__copy { min-width: 0; }
.security-method__copy h3 { margin: 0 0 5px; font: inherit; font-size: 15px; font-weight: 650; }
.security-method__copy p { display: flex; gap: 7px; align-items: baseline; margin: 0; color: var(--method-muted); font-size: 13px; line-height: 1.45; overflow-wrap: anywhere; }
.security-method__marker { flex: none; align-self: center; width: 6px; height: 6px; border-radius: 50%; background: var(--screen-color-success); }

.security-action {
  display: inline-flex;
  min-height: 40px;
  padding: 0 clamp(9px, 1.2vw, 14px);
  align-items: center;
  justify-content: center;
  border: 1px solid var(--method-line);
  border-radius: 7px;
  background: var(--method-quiet);
  color: var(--method-text);
  font-size: 13px;
  font-weight: 600;
  white-space: nowrap;
  cursor: pointer;
  transition: border-color var(--screen-transition-fast), background var(--screen-transition-fast);
}

.security-action:hover:not(:disabled) { border-color: var(--method-focus); background: var(--method-surface); }
.security-action:focus-visible, .security-editor input:focus-visible { outline: 2px solid var(--method-focus); outline-offset: 2px; }
.security-action:disabled { opacity: .56; cursor: not-allowed; }
.security-action--quiet { margin-inline-end: auto; color: var(--screen-color-danger); background: transparent; border-color: transparent; }

.security-editor, .security-editor__fields { display: grid; min-width: 0; gap: 13px; }
.security-editor {
  margin: 0 clamp(12px, 2.6vw, 24px) 16px calc(clamp(12px, 2.6vw, 24px) + 32px + clamp(10px, 2.1vw, 20px));
  padding: clamp(12px, 2vw, 18px);
  border-radius: 8px;
  background: var(--method-quiet);
  border: 1px solid var(--method-line);
}

.security-editor p { margin: 0; color: var(--method-muted); font-size: 13px; line-height: 1.5; }
.security-editor label { display: grid; min-width: 0; gap: 5px; font-size: 13px; font-weight: 600; }
.security-editor input {
  box-sizing: border-box;
  width: 100%;
  min-width: 0;
  min-height: 43px;
  padding: 0 11px;
  border: 1px solid var(--method-line);
  border-radius: 7px;
  color: var(--method-text);
  background: var(--method-surface);
  font: inherit;
  font-weight: 400;
}

.security-login-account { display: grid; min-width: 0; gap: 4px; }
.security-login-account strong { margin-inline-start: 6px; color: var(--method-text); overflow-wrap: anywhere; }
.security-password-current { display: grid; min-width: 0; gap: 3px; }
.security-forgot-link {
  justify-self: end;
  display: inline-flex;
  min-block-size: 34px;
  align-items: center;
  color: var(--method-focus);
  font-size: 13px;
  text-decoration: underline;
  text-underline-offset: 3px;
}
.security-forgot-link:focus-visible { outline: 2px solid var(--method-focus); outline-offset: 2px; border-radius: 2px; }

.security-code { display: grid; grid-template-columns: minmax(0, 1fr) auto; gap: 8px; align-items: end; }
.security-editor__actions { display: flex; align-items: center; justify-content: flex-end; flex-wrap: wrap; gap: 8px; }
.security-editor__actions :deep(.app-button) { min-height: 43px; padding-inline: 14px; border-radius: 7px; }

.security-feedback {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin: 0;
  padding: 10px 13px;
  border: 1px solid var(--method-line);
  border-radius: 8px;
  background: var(--method-quiet);
  font-size: 13px;
}

.security-feedback[data-tone='error'] { color: var(--screen-color-danger); border-color: color-mix(in srgb, currentColor 32%, transparent); }

@media (max-width: 620px) {
  .security-method__row { grid-template-columns: 24px minmax(0, 1fr) auto; min-block-size: 85px; }
  .security-method__copy h3 { font-size: 14px; }
  .security-method__copy p { font-size: 12px; }
  .security-action { min-height: 44px; }
  .security-editor { margin-inline: 12px; padding: 12px; }
  .security-editor input { font-size: 16px; }
}

@media (max-width: 355px) {
  .security-code { grid-template-columns: minmax(0, 1fr); }
  .security-code :deep(.email-code-button) { justify-self: start; }
}
</style>
