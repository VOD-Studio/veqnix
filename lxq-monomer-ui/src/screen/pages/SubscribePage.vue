<template>
  <div class="page-container subscribe">
    <header class="subscribe__header">
      <YunduArt v-if="yundu" scene="pagoda" class="yd-subscribe-pagoda" />
      <ServiceIcon v-if="appPhone" name="mail" />
      <InkPageTitle class="subscribe__title" seal="报">邮件订阅</InkPageTitle>
      <p class="subscribe__subtitle">每天早上接收所选城市的天气邮件。</p>
    </header>

    <div class="subscribe__columns">
      <section class="subscribe__form-card" aria-labelledby="subscribe-add-heading">
        <h2 id="subscribe-add-heading">新增订阅</h2>
        <form class="subscribe__form" novalidate @submit.prevent="onSubmit">
          <div class="subscribe__field">
            <label class="subscribe__label" for="sub-name">称呼</label>
            <AppAvatar v-if="yundu && auth.isLoggedIn" :name="auth.displayName" :src="auth.userInfo?.avatar" :size="38" />
            <input id="sub-name" v-model.trim="form.name" class="subscribe__input" type="text" autocomplete="nickname" enterkeyhint="next" placeholder="怎么称呼你" />
          </div>
          <div class="subscribe__field">
            <label class="subscribe__label" for="sub-email">邮箱 <i class="subscribe__required">*</i></label>
            <input
              id="sub-email"
              v-model.trim="form.email"
              class="subscribe__input"
              :class="{ 'is-error': errors.email }"
              type="email" autocomplete="email" enterkeyhint="next"
              placeholder="接收邮件的邮箱"
              @blur="validateEmail"
            />
            <p v-if="errors.email" class="subscribe__error" role="alert">{{ errors.email }}</p>
          </div>
          <div v-if="!verifiedRecipient" class="subscribe__field">
            <label class="subscribe__label" for="sub-code">邮箱验证码 <i class="subscribe__required">*</i></label>
            <div class="subscribe__code">
              <input
                id="sub-code"
                v-model.trim="form.code"
                class="subscribe__input"
                :class="{ 'is-error': errors.code }"
                inputmode="numeric" autocomplete="one-time-code" enterkeyhint="done"
                maxlength="6"
                placeholder="6 位数字验证码"
                @blur="validateCode"
              />
              <EmailCodeButton :email="form.email" scene="SUBSCRIBE" @sent="onCodeSent" @error="feedback.error" />
            </div>
            <p v-if="errors.code" class="subscribe__error" role="alert">{{ errors.code }}</p>
          </div>
          <div class="subscribe__field-row">
            <div class="subscribe__field">
              <label class="subscribe__label" for="sub-province">省份 <i class="subscribe__required">*</i></label>
              <select
                id="sub-province"
                v-model="form.province"
                class="subscribe__input"
                :class="{ 'is-error': errors.province }"
                @change="onProvinceChange"
              >
                <option value="" disabled>请选择省份</option>
                <option v-for="region in CHINA_REGIONS" :key="region.province" :value="region.province">{{ region.province }}</option>
              </select>
              <p v-if="errors.province" class="subscribe__error" role="alert">{{ errors.province }}</p>
            </div>
            <div class="subscribe__field">
              <label class="subscribe__label" for="sub-city">城市 <i class="subscribe__required">*</i></label>
              <select
                id="sub-city"
                v-model="form.city"
                class="subscribe__input"
                :class="{ 'is-error': errors.city }"
                :disabled="!form.province"
                @change="validateCity"
              >
                <option value="" disabled>{{ form.province ? '请选择城市' : '请先选择省份' }}</option>
                <option v-for="city in cityOptions" :key="city" :value="city">{{ city }}</option>
              </select>
              <p v-if="errors.city" class="subscribe__error" role="alert">{{ errors.city }}</p>
            </div>
          </div>
          <AppButton native-type="submit" block :loading="submitting">订阅天气邮件</AppButton>
        </form>
      </section>

      <section class="subscribe__list-card" aria-labelledby="subscribe-list-heading">
        <h2 id="subscribe-list-heading">{{ isAdmin ? '全部订阅' : '我的订阅' }}</h2>
        <div v-if="loading"><SkeletonBlock v-for="n in 2" :key="n" height="64px" /></div>

        <EmptyState v-else-if="loadError" title="订阅列表暂不可用" :description="loadError">
          <template #action><AppButton type="plain" @click="load">重新加载</AppButton></template>
        </EmptyState>

        <EmptyState
        v-else-if="!mySubscriptions.length"
        :title="isAdmin ? '平台暂无订阅' : '还没有订阅'"
        :description="userEmail ? `用 ${userEmail} 提交上方表单即可订阅` : '提交上方表单即可订阅'"
      >
          <template #icon><AppIcon name="weather" :size="44" :stroke-width="1.5" /></template>
        </EmptyState>

        <ul v-else class="subscribe__list" v-sliding-highlight="{ items: '.subscribe__item' }">
          <li v-for="item in mySubscriptions" :key="item.id" class="subscribe__item">
            <AppAvatar v-if="yundu && item.userId" :name="isOwner(item) ? auth.displayName : item.ownerName || item.name"
                       :src="isOwner(item) ? auth.userInfo?.avatar : item.avatar" :size="36" />
            <div class="subscribe__item-main">
              <p class="subscribe__item-title">
                {{ item.city || item.province || '未设置城市' }} 天气邮件
                <span :key="item.enabled" class="subscribe__item-status" :class="item.enabled ? 'is-on' : 'is-off'">
                  {{ item.enabled ? '订阅中' : '已暂停' }}
                </span>
                <span v-if="isAdmin" class="subscribe__item-owner">
                  <AppIcon v-if="appPhone" name="user" /><i v-else class="fa-solid fa-user" aria-hidden="true"></i>
                  {{ item.ownerName || '未关联账号' }}
                </span>
              </p>
              <p class="subscribe__item-sub">{{ item.email }}</p>
            </div>
            <div class="subscribe__item-actions">
              <button type="button" class="subscribe__action" :disabled="updating" @click="onToggle(item)">
                {{ item.enabled ? '暂停' : '恢复' }}
              </button>
              <button type="button" class="subscribe__action subscribe__action--danger" :disabled="updating" @click="onDelete(item)">删除</button>
            </div>
          </li>
        </ul>
        <YunduArt v-if="yundu && mySubscriptions.length" scene="crane" class="yd-subscribe-cranes" />
      </section>
    </div>

    <AppConfirm :state="confirmState" @settle="settle" />
  </div>
</template>

<script setup>
import ServiceIcon from '@/screen/shared/ui/ServiceIcon.vue'
import { useAppPhone } from '@/screen/shared/composables/useAppPhone'
import feedback from '@/utils/feedback'
import { computed, onMounted, reactive, ref } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import { addRecipient, deleteRecipient, fetchRecipients, toggleRecipient } from '@/screen/entities/subscription/api'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import EmailCodeButton from '@/screen/features/user-auth/EmailCodeButton.vue'
import EmptyState from '@/screen/shared/ui/EmptyState.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'
import InkPageTitle from '@/screen/widgets/ink/InkPageTitle.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { CHINA_REGIONS, citiesOf } from '@/screen/shared/data/chinaRegions'

const appPhone = useAppPhone()
const auth = useAuthStore()
const yundu = useYundu()
const isOwner = item => String(item.userId) === String(auth.userInfo?.userId)

const recipients = ref([])
const loading = ref(true)
const loadError = ref('')
const submitting = ref(false)
const updating = ref(false)
const form = reactive({ name: '', email: '', province: '', city: '', code: '' })
const errors = reactive({ email: '', province: '', city: '', code: '' })

const userEmail = computed(() => auth.userInfo?.email || auth.userInfo?.phonelikeEmail || '')
const mySubscriptions = computed(() => recipients.value)
/** 超级管理员视角：后端返回全平台订阅并附订阅人昵称 */
const verifiedRecipient = computed(() => auth.hasVerifiedEmail && !!userEmail.value &&
  userEmail.value.trim().toLowerCase() === form.email.trim().toLowerCase())
const isAdmin = computed(() => auth.roles.includes('admin'))
const cityOptions = computed(() => citiesOf(form.province))

function validateEmail() {
  errors.email = /^[\w.%+-]+@[\w-]+(\.[\w-]+)+$/.test(form.email) ? '' : '请输入正确的邮箱'
}

function validateProvince() {
  errors.province = form.province ? '' : '请选择省份'
}

function validateCity() {
  errors.city = form.city ? '' : '请选择城市'
}

function validateCode() {
  errors.code = verifiedRecipient.value ? '' : /^\d{6}$/.test(form.code) ? '' : '请输入 6 位邮箱验证码'
}

function onCodeSent() {
  errors.code = ''
}

// 切换省份后城市联动重置，避免出现"省份与城市不匹配"的组合
function onProvinceChange() {
  form.city = ''
  errors.province = ''
}

async function load() {
  loading.value = true
  loadError.value = ''
  try {
    recipients.value = (await fetchRecipients()) || []
  } catch (error) {
    const code = error.code || error.response?.status
    loadError.value = code === 403
      ? '当前账号没有查看订阅的权限。'
      : navigator.onLine ? '请稍后重新加载。' : '网络已断开，请恢复连接后重试。'
  } finally {
    loading.value = false
  }
}

async function onSubmit() {
  if (submitting.value) return
  validateEmail()
  validateProvince()
  validateCity()
  validateCode()
  if (errors.email || errors.province || errors.city || errors.code) return

  // 二次确认：订阅前明确告知邮箱与城市，验证码校验通过才会真正创建
  const ok = await confirm({
    title: '确认订阅',
    message: `将向 ${form.email} 订阅「${form.province} ${form.city}」的每日天气邮件。确定订阅吗？`,
    confirmText: '订阅'
  })
  if (!ok) return

  submitting.value = true
  try {
    await addRecipient({
      name: form.name || auth.displayName || '订阅用户',
      email: form.email,
      province: form.province,
      city: form.city,
      verifyCode: verifiedRecipient.value ? '' : form.code,
      enabled: true,
      remark: '门户自助订阅'
    })
    feedback.success('天气邮件已订阅')
    form.name = form.province = form.city = form.code = ''
    await load()
  } catch (e) {
    feedback.error(e.message || '订阅失败，请稍后重试')
  } finally {
    submitting.value = false
  }
}

const { confirmState, confirm, settle } = useConfirm()

async function onToggle(item) {
  const action = item.enabled ? '暂停' : '恢复'
  if (!(await confirm({
    title: `${action}订阅`,
    message: `确定${action}「${item.city || item.province || item.email}」的天气邮件订阅吗？${item.enabled ? '暂停后将不再发送，可随时恢复。' : '恢复后将按计划继续发送。'}`,
    confirmText: action
  }))) return
  updating.value = true
  try {
    await toggleRecipient(item.id)
    feedback.success('订阅已' + action)
    await load()
  } catch (e) {
    feedback.error(e.message || '操作失败')
  } finally {
    updating.value = false
  }
}

async function onDelete(item) {
  if (!(await confirm({
    title: '删除订阅',
    message: `确定删除「${item.city || item.province || item.email}」的订阅吗？该操作不可恢复。`,
    danger: true,
    confirmText: '删除'
  }))) return
  updating.value = true
  try {
    await deleteRecipient(item.id)
    feedback.success('订阅已删除')
    await load()
  } catch (e) {
    feedback.error(e.message || '删除失败')
  } finally {
    updating.value = false
  }
}

onMounted(() => {
  // 预填登录邮箱，减少输入
  if (userEmail.value) form.email = userEmail.value
  load()
})
</script>

<style scoped>
.subscribe.page-container {
  max-width: 1080px;
  padding-block: clamp(34px, 7vw, 75px) 70px;
}

.subscribe__header {
  padding-bottom: 25px;
  border-bottom: 1px solid var(--portal-border);
}
.subscribe__title {
  font-family: var(--portal-serif);
  font-size: clamp(35px, 5vw, 55px);
  font-weight: 600;
  line-height: 1.25;
}
.subscribe__subtitle {
  margin-top: 11px;
  color: var(--portal-muted);
  font-size: 15px;
}
.subscribe__columns {
  display: grid;
  min-width: 0;
  gap: 34px;
  padding-top: 28px;
}

.subscribe__form-card,
.subscribe__list-card { min-width: 0; }

.subscribe__columns h2 {
  margin-bottom: 16px;
  color: var(--portal-text);
  font-family: var(--portal-serif);
  font-size: 23px;
  font-weight: 600;
}

.subscribe__list-card {
  padding-top: 25px;
  border-top: 1px solid var(--portal-border);
}
.subscribe__form { display: grid; gap: 15px; }
.subscribe__field-row { display: grid; grid-template-columns: minmax(0, 1fr) minmax(0, 1fr); gap: 12px; }

.subscribe__code { display: flex; gap: 8px; }
.subscribe__code .subscribe__input { flex: 1; min-width: 0; }

.subscribe__label {
  display: block;
  margin-bottom: 6px;
  font-size: 14px;
  font-weight: 500;
}

.subscribe__required {
  color: var(--screen-color-danger);
  font-style: normal;
}
.subscribe__input {
  width: 100%;
  min-height: 44px;
  padding: 0 12px;
  color: var(--portal-text);
  background-color: var(--portal-soft);
  border: 1px solid transparent;
  border-radius: 8px;
  font-size: 16px;
}
.subscribe__input::placeholder { color: var(--portal-muted); }
.subscribe__input:focus { outline: 0; border-color: var(--portal-accent); }
.subscribe__input.is-error { border-color: var(--screen-color-danger); }
.subscribe__input:disabled { opacity: .7; cursor: not-allowed; }

.subscribe__error {
  margin-top: 6px;
  color: var(--screen-color-danger);
  font-size: 13px;
}

.subscribe__form .app-button { min-height: 44px; font-size: 15px; }
.subscribe__code .email-code-button { border-radius: 999px; }

.subscribe__list {
  --sliding-highlight-background: var(--portal-soft);
  --sliding-highlight-radius: 5px;
  display: grid;
  border-top: 1px solid var(--portal-border);
}
.subscribe__item {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 12px;
  padding-block: 16px;
  border-bottom: 1px solid var(--portal-border);
}
.subscribe__item-main { min-width: 0; }
.subscribe__item-title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px 9px;
  font-weight: 600;
}
.subscribe__item-status {
  padding: 2px 9px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 500;
}
.subscribe__item-status.is-on { background: var(--screen-color-success-soft); color: var(--screen-color-success); }
.subscribe__item-status.is-off { background: var(--portal-soft); color: var(--portal-muted); }
.subscribe__item-owner {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  color: var(--portal-muted);
  font-size: 13px;
  font-weight: 400;
}
.subscribe__item-sub {
  margin-top: 5px;
  color: var(--portal-muted);
  font-size: 14px;
  overflow-wrap: anywhere;
}
.subscribe__item-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}
.subscribe__action {
  position: relative;
  min-height: 44px;
  padding: 0 14px;
  color: var(--portal-text);
  background: var(--portal-surface);
  border: 1px solid var(--portal-border);
  border-radius: 999px;
  font-size: 13px;
}
.subscribe__action:hover:not(:disabled) { background: var(--portal-soft); }
.subscribe__action--danger { color: var(--screen-color-danger); }
.subscribe__action:disabled { opacity: .55; cursor: wait; }

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .subscribe__header {
  border-bottom: 3px double var(--portal-border);
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .subscribe__list {
  border-top-style: dashed;
}

html[data-portal-theme='tech'] .subscribe__title,
html[data-portal-theme='tech'] .subscribe__columns h2 {
  font-family: var(--portal-sans);
  font-weight: 650;
}
html[data-portal-theme='tech'] .subscribe__header {
  border-bottom-color: color-mix(in srgb, var(--portal-accent) 52%, var(--portal-border));
}
html[data-portal-theme='tech'] .subscribe__input {
  background: var(--portal-surface);
}
html[data-portal-theme='tech'] .subscribe__input:not(.is-error, :focus) {
  border-color: var(--portal-border);
}
html[data-portal-theme='tech'] .subscribe__form .app-button {
  color: var(--portal-bg);
  background: var(--portal-accent);
  border-radius: 7px;
  font-weight: 650;
}
html[data-portal-theme='tech'] .subscribe__form .app-button:hover:not(:disabled) {
  background: color-mix(in srgb, var(--portal-accent) 88%, white);
}
html[data-portal-theme='tech'] .subscribe__action,
html[data-portal-theme='tech'] .subscribe__code .email-code-button {
  border-radius: 7px;
}
html[data-portal-theme='tech'] .subscribe__item-sub { font-family: var(--portal-mono); }
html[data-portal-theme='tech'] .subscribe__item-status {
  border: 1px solid var(--portal-border);
  border-radius: 6px;
}

@media (prefers-reduced-motion: no-preference) {
  .subscribe__title,
  .subscribe__list-card h2,
  .subscribe__form-card h2 {
    animation: subscription-sheet-open 560ms var(--portal-motion-ease, ease-out) backwards;
  }
  .subscribe__form-card h2 { animation-delay: 90ms; }
  .subscribe__list-card h2 { animation-delay: 170ms; }
  .subscribe__form {
    animation: subscription-form-ready 490ms var(--portal-motion-ease, ease-out) 125ms backwards;
  }
  .subscribe__input,
  .subscribe__action { transition: border-color 150ms ease, background-color 150ms ease; }
  .subscribe__item-status { animation: subscription-status-mark 430ms var(--portal-motion-ease, ease-out) backwards; }
  .subscribe__action::after {
    position: absolute;
    inset: auto 11px 5px;
    height: 1px;
    background: currentColor;
    content: '';
    opacity: 0;
    scale: .15 1;
    transition: opacity 150ms ease, scale 250ms var(--portal-motion-ease, ease-out);
    pointer-events: none;
  }
  .subscribe__action:focus-visible::after,
  .subscribe__action:active:not(:disabled)::after {
    opacity: .75;
    scale: 1 1;
  }
  @media (hover: hover) and (pointer: fine) {
    .subscribe__action:hover:not(:disabled)::after {
      opacity: .75;
      scale: 1 1;
    }
  }

  @supports (animation-timeline: view()) {
    .subscribe__item {
      view-timeline-name: --subscription-row;
      view-timeline-inset: var(--screen-nav-height) var(--portal-dock-space, 0px);
    }
    .subscribe__item:not(:focus-within) .subscribe__item-main {
      animation: subscription-row-read 1s linear both;
      animation-timeline: --subscription-row;
      animation-range: entry 0% entry 88%;
    }
  }
}

@keyframes subscription-sheet-open {
  from { opacity: .36; translate: 0 17px; }
}

@keyframes subscription-form-ready {
  from { opacity: .42; }
}

@keyframes subscription-status-mark {
  from { opacity: .24; scale: .72; }
  64% { opacity: 1; scale: 1.1; }
}

@keyframes subscription-row-read {
  from { opacity: .38; translate: min(15px, 3.5vw) 0; }
}

@media (min-width: 890px) {
  .subscribe__columns { grid-template-columns: minmax(300px, 410px) minmax(0, 1fr); gap: clamp(35px, 7vw, 100px); }
  .subscribe__list-card { padding-top: 0; border-top: 0; }
}
@media (max-width: 350px) {
  .subscribe__code { display: grid; }
  .subscribe__field-row { grid-template-columns: minmax(0, 1fr); }
}

html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.subscribe__list-card,.subscribe__form-card) {
  border: 1px solid var(--portal-border);
  border-radius: 20px;
  box-shadow: 0 4px 16px rgb(34 38 80 / 3%);
  background-color: var(--portal-surface);
}
@media(min-width: 780px) {
  html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.subscribe__list-card,.subscribe__form-card) { padding: 22px 26px; }
}
</style>
