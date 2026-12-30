<template>
  <main class="invite-landing" :class="{ 'in-qq': qq }">
    <img src="/apple-touch-icon.png" width="78" height="78" alt="云门户" />
    <h1>好友邀请你来云门户聊天</h1>
    <p>登录后会打开与邀请人的对话。</p>
    <button v-if="qq && qqReady" type="button" class="open-app" :disabled="opening" @click="openBrowser">
      {{ opening ? '正在打开浏览器…' : '通过浏览器打开 App' }}
    </button>
    <a v-else-if="!qq" class="open-app" :href="intent" :aria-busy="opening" @click="launch">
      {{ opening ? '正在打开云门户…' : '打开云门户 App' }}
    </a>
    <section v-if="qq || failed" id="manual" class="help" role="status">
      <template v-if="qq">
        <strong v-if="failed">浏览器没有打开？</strong>
        <p>点 QQ 右上角「…」，选择「在浏览器中打开」。如果仍看到邀请页，再点「打开云门户 App」。</p>
      </template>
      <template v-else>
        <strong>还没打开云门户？</strong>
        <p>{{ embedded ? '请从右上角菜单选择在浏览器中打开，或复制链接到系统浏览器。' : '已安装请检查系统的应用链接设置，未安装可下载客户端或继续使用网页版。' }}</p>
        <a class="retry" :href="scheme" @click="launch">换一种方式打开 App</a>
      </template>
      <button type="button" @click="copyInvite">{{ copied ? '已复制邀请链接' : '复制邀请链接' }}</button>
      <input v-if="manual" readonly aria-label="长按复制邀请链接" :value="inviteUrl" @focus="$event.target.select()" />
    </section>
    <RouterLink :to="chat" replace>继续使用网页版</RouterLink>
    <RouterLink to="/download">下载安卓客户端</RouterLink>
    <details v-if="qq" class="diagnostics" @toggle="toggleDiagnostics">
      <summary>查看跳转诊断</summary>
      <div v-if="diagnosing" aria-live="polite">
        <p>仅本页显示，收起即清除。</p>
        <dl>
          <dt>SDK 模式</dt><dd>{{ sdkMode }}</dd>
          <dt>页面位置</dt><dd>{{ topLevel ? '顶层页面' : '内嵌页面' }}</dd>
          <dt>调用状态</dt><dd>{{ callState || (qqReady ? '等待点击' : '接口不可用') }}</dd>
          <dt>原生请求</dt><dd>{{ requestState || '尚未检测' }}</dd>
          <dt>页面状态</dt><dd>{{ pageState || '尚未检测' }}</dd>
        </dl>
        <p v-if="qqReady && !callState">请点上方「通过浏览器打开 App」，等待 2 秒。</p>
        <p v-else-if="requestState">此处只能观察网页请求，无法确认 QQ 是否执行。</p>
        <p v-else>请使用 QQ 右上角菜单在浏览器中打开。</p>
      </div>
    </details>
    <p v-if="embedded && !qq && !failed" class="guide">如果无法打开 App，请从右上角菜单选择在浏览器中打开。</p>
  </main>
</template>

<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { appDownload } from '@/screen/shared/config/appDownload'
import { copyText } from '@/utils/clipboard'
import { inviteUser } from './qqInvite'

const route = useRoute()
const user = computed(() => inviteUser(route.query.user))
const chat = computed(() => '/chat?user=' + user.value)
const qq = /\bQQ\/|\bV1_AND_SQI?_/i.test(navigator.userAgent)
const embedded = qq || /MicroMessenger/i.test(navigator.userAgent)
// Use the same HTTPS origin as the release manifest, even on a site alias.
const debug = import.meta.env.DEV && location.origin !== appDownload.site
const origin = debug || appDownload.site === 'https://example.com' ? location.origin : appDownload.site
const inviteUrl = computed(() => origin + '/app/qq-invite?user=' + user.value)
const pkg = debug ? 'com.lxq.yunmenhu.debug' : 'com.lxq.yunmenhu'
const scheme = computed(() => pkg + '://invite/chat?user=' + user.value)
const intent = computed(() => {
  return 'intent://' + new URL(inviteUrl.value).host + '/app/qq-invite?user=' + user.value +
    '#Intent;scheme=https;package=' + pkg + ';S.browser_fallback_url=' +
    encodeURIComponent(origin + chat.value) + ';end'
})
const opening = ref(false)
const failed = ref(!qq && route.hash === '#manual')
const copied = ref(false)
const manual = ref(false)
const qqReady = ref(false)
const diagnosing = ref(false)
const topLevel = window === window.top
const sdkMode = ref('加载中')
const callState = ref('')
const requestState = ref('')
const pageState = ref('')
function clearDiagnostics() {
  callState.value = requestState.value = pageState.value = ''
}
function toggleDiagnostics(event) {
  diagnosing.value = event.currentTarget.open
  clearDiagnostics()
}
let qqScript
let timer
function reset() {
  clearTimeout(autoTimer)
  clearTimeout(timer)
  opening.value = failed.value = copied.value = manual.value = false
}
let autoTimer
function checkQqBrowser() {
  const sdk = window.mqq
  // SDK 在普通网页模式也提供 openUrl，但只会在新窗口重复打开邀请页。
  sdkMode.value = sdk?.platform === 'AndroidQQ' ? 'AndroidQQ'
    : sdk?.platform === 'browser' ? '普通网页' : '未识别'
  qqReady.value = topLevel && sdk?.platform === 'AndroidQQ' && typeof sdk.ui?.openUrl === 'function'
}
function prepareQqBrowser() {
  if (typeof window.mqq?.ui?.openUrl === 'function') return checkQqBrowser()
  // https://open.mobile.qq.com/sdk/qqapi.js 固定版本，仅在手机 QQ 邀请页加载。
  qqScript = document.createElement('script')
  qqScript.src = '/static/qqapi-5ed54a5423.js'
  qqScript.integrity = 'sha384-EC0BCcNXUHGNEOkaaH+cGsJdJrMcgwPo5F5CjTfEjfrPVqWDyf5Zi3i1HAheug+j'
  qqScript.onload = checkQqBrowser
  qqScript.onerror = () => { sdkMode.value = '加载失败' }
  document.head.append(qqScript)
}
onMounted(() => {
  if (qq && user.value) return prepareQqBrowser()
  // 仅在外部浏览器尝试自动唤起，始终保留可点击链接。
  if (!user.value || document.hidden || embedded || failed.value) return
  autoTimer = setTimeout(() => {
    if (document.hidden || opening.value || !user.value) return
    try { window.location.assign(scheme.value) } catch { failed.value = true }
    timer = setTimeout(() => { if (!document.hidden) failed.value = true }, 1600)
  }, 250)
})
function beginOpening() {
  reset()
  opening.value = true
  timer = setTimeout(() => {
    opening.value = false
    failed.value = !document.hidden
    if (diagnosing.value && callState.value) pageState.value = document.hidden ? '已切到后台' : '仍在前台'
  }, 1600)
}
function openBrowser() {
  if (!qqReady.value || opening.value || !user.value) return
  beginOpening()
  // 仅在用户展开诊断时观察本次新增的 SDK iframe，不读取参数或替换 QQ 接口。
  const selector = 'iframe[src^="jsbridge://publicAccount/openInExternalBrowser?"]'
  const before = diagnosing.value ? new Set(document.querySelectorAll(selector)) : null
  if (before) pageState.value = '等待切换'
  // 在点击回调中同步交给 QQ。只转交规范的邀请链接，不转发页面附加参数。
  try {
    window.mqq.ui.openUrl({ target: 2, url: inviteUrl.value })
    if (before) callState.value = '已调用 openUrl'
  } catch {
    if (before) {
      callState.value = '调用异常'
      pageState.value = '未切换'
    }
    reset()
    failed.value = true
    qqReady.value = false
  }
  if (before) {
    requestState.value = Array.from(document.querySelectorAll(selector)).some(frame => !before.has(frame))
      ? '已生成' : '未观察到'
  }
}
function launch(event) {
  if (opening.value) return event.preventDefault()
  beginOpening()
}
async function copyInvite() {
  copied.value = await copyText(inviteUrl.value)
  manual.value = !copied.value
}
function backgrounded() {
  if (diagnosing.value && callState.value) pageState.value = '已切到后台'
  reset()
}
function visibilityChanged() {
  if (document.hidden) backgrounded()
}
watch(user, () => { reset(); clearDiagnostics() })
window.addEventListener('pagehide', backgrounded)
document.addEventListener('visibilitychange', visibilityChanged)
onUnmounted(() => {
  reset()
  qqScript?.remove()
  window.removeEventListener('pagehide', backgrounded)
  document.removeEventListener('visibilitychange', visibilityChanged)
})
</script>

<style scoped>
.invite-landing {
  min-height: 100vh; min-height: 100svh; box-sizing: border-box; padding: 14vh 24px 40px;
  text-align: center; background: #f7fbff; color: #162437; font-family: system-ui, sans-serif;
}
img { border-radius: 20px; }
h1 { margin: 25px 0 10px; font-size: clamp(20px, 5.8vw, 26px); font-weight: 650; }
p { color: #53657b; font-size: 15px; line-height: 1.65; margin: 0 0 36px; }
a { display: grid; place-items: center; min-height: 48px; color: #0867af; text-decoration: none; font-size: 15px; }
.help { max-width: 300px; margin: 14px auto; }
.help p { margin: 6px 0; }
.help .retry { font-weight: 650; margin: 0 0 8px; }
.help button { border: 0; border-radius: 12px; background: #dceeff; color: #074b80; padding: 12px 24px; font-size: 15px; }
.help input { width: 100%; margin-top: 8px; font-size: 16px; }
.invite-landing:has(.help) { padding-top: 6vh; }
.in-qq .help p { margin-bottom: 16px; }
.diagnostics { max-width: 300px; margin: 8px auto; font-size: 14px; }
.diagnostics summary { cursor: pointer; line-height: 44px; }
.diagnostics div { padding: 12px 16px; border: 1px solid #829ab866; border-radius: 12px; text-align: left; }
.diagnostics p { margin: 0; font-size: 13px; }
.diagnostics dl { display: grid; grid-template-columns: 1fr auto; gap: 6px; margin: 10px 0; }
.diagnostics dd { margin: 0; font-weight: 600; text-align: right; }
.open-app { display: grid; place-items: center; min-height: 48px; margin: 0 auto 8px; width: 100%; max-width: 300px; border: 0; border-radius: 14px; font-size: 15px; font-weight: 600; background: #0073c8; color: white; }
a:active { opacity: .78; }
:is(a, button):focus-visible { outline: 3px solid #0c97de; outline-offset: 3px; }
.guide { max-width: 260px; margin: 24px auto 0; font-size: 13px; }
@media (prefers-color-scheme: dark) {
  .invite-landing { background: #101924; color: #ecf6ff; }
  p { color: #a7bad1; }
  a:not(.open-app) { color: #74caff; }
}
</style>
