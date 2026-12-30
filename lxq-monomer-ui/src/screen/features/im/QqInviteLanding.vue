<template>
  <main class="invite-landing" :class="{ 'in-qq': qq }">
    <img src="/apple-touch-icon.png" width="78" height="78" alt="云门户" />
    <h1>好友邀请你来云门户聊天</h1>
    <p>登录后会打开与邀请人的对话。</p>
    <button v-if="qq && qqReady" type="button" class="open-app" :disabled="opening || !!activeProbe" @click="openBrowser">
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
          <dt>主按钮调用</dt><dd>{{ callState || (qqReady ? '等待点击' : '接口不可用') }}</dd>
          <dt>主按钮请求</dt><dd>{{ requestState || '尚未检测' }}</dd>
          <dt>主按钮切换</dt><dd>{{ pageState || '尚未检测' }}</dd>
        </dl>
        <p v-if="!qqReady">可用 QQ 右上角菜单在浏览器中打开。</p>
        <template v-if="android">
          <section class="permission">
            <strong>QQ 接口权限检测</strong>
            <p>只查询 QQ 能否识别云门户，不会打开 App。识别成功也不代表允许跳转。</p>
            <button type="button" :disabled="!canCheck || opening || !!activeProbe" @click="checkPermission">
              {{ activeProbe === 'permission' ? '检测中…' : '开始检测' }}
            </button>
            <dl>
              <dt>QQ 版本</dt><dd>{{ qqVersion }}</dd>
              <dt>查询请求</dt><dd>{{ checkRequest || (canCheck ? '待检测' : '当前环境不可用') }}</dd>
              <dt>回调状态</dt><dd>{{ checkStatus || '—' }}</dd>
              <dt>应用识别</dt><dd>{{ checkResult || '—' }}</dd>
            </dl>
            <p v-if="checkResult === '未识别到云门户'">QQ 可能无法查看安装状态，不能据此判断未安装。</p>
            <p v-if="checkStatus === '3 秒内无回调'">未收到结果，无法判断是否有权限。</p>
          </section>
          <strong>四种跳转测试</strong>
          <p>逐项点击，等约 2 秒再试下一项。第 3 项只打开下载介绍页。</p>
          <ol aria-live="polite">
            <li v-for="(probe, i) in probes" :key="probe.id">
              <button type="button" :disabled="!probe.enabled || opening || !!activeProbe"
                @click="runProbe(probe)">{{ i + 1 }}. {{ probe.label }}</button>
              <span>{{ results[probe.id] || (probe.enabled ? '未测试' : '当前环境不可用') }}</span>
            </li>
          </ol>
        </template>
        <p>网页只能观察请求和页面切换，无法确认 QQ 是否执行。切到后台也可能是手动切换。</p>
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
import { inviteUser, qqInstallCallback } from './qqInvite'

const route = useRoute()
const user = computed(() => inviteUser(route.query.user))
const chat = computed(() => '/chat?user=' + user.value)
const qq = /\bQQ\/|\bV1_AND_SQI?_/i.test(navigator.userAgent)
const android = /Android|\bV1_AND_SQI?_/i.test(navigator.userAgent)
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
const qqVersion = navigator.userAgent.match(/\bQQ\/(\d+(?:\.\d+){1,4})/)?.[1]
  || navigator.userAgent.match(/\bV1_AND_SQI?_(\d+(?:\.\d+){1,4})/)?.[1] || '未识别'
const canCheck = computed(() => topLevel && sdkMode.value === 'AndroidQQ'
  && typeof window.mqq?.app?.isAppInstalled === 'function')
const checkRequest = ref('')
const checkStatus = ref('')
const checkResult = ref('')
let pendingCheck
const callState = ref('')
const requestState = ref('')
const pageState = ref('')
const results = ref({})
const activeProbe = ref('')
let probeTimer
let trackMainButton = false
function clearDiagnostics() {
  pendingCheck?.cancel()
  pendingCheck = null
  checkRequest.value = checkStatus.value = checkResult.value = ''
  trackMainButton = false
  clearTimeout(probeTimer)
  activeProbe.value = ''
  results.value = {}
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
// 只观察本次新增的桥接 iframe，不读取参数，不把请求生成当作启动成功。
function observeBridge(method, invoke) {
  const selector = 'iframe[src^="jsbridge://' + method + '?"]'
  const before = new Set(document.querySelectorAll(selector))
  invoke()
  return Array.from(document.querySelectorAll(selector)).some(frame => !before.has(frame))
    ? '已生成' : '未观察到'
}
const externalBrowser = 'publicAccount/openInExternalBrowser'
const openExternal = url => window.mqq.ui.openUrl({ target: 2, url })
function openBrowser() {
  if (!qqReady.value || opening.value || activeProbe.value || !user.value) return
  beginOpening()
  if (diagnosing.value) pageState.value = '等待切换'
  try {
    if (diagnosing.value) {
      requestState.value = observeBridge(externalBrowser, () => openExternal(inviteUrl.value))
      callState.value = '已调用 openUrl'
      trackMainButton = true
    } else openExternal(inviteUrl.value)
  } catch {
    if (diagnosing.value) {
      trackMainButton = false
      callState.value = '调用异常'
      pageState.value = '未切换'
    }
    reset()
    failed.value = true
    qqReady.value = false
  }
}
// 对应正式 APK 的公开 QQ 应用 ID，测试目标固定，页面参数不能指定其他包名或网址。
const releasePackage = 'com.lxq.yunmenhu'
function finishCheck(status, result = '') {
  pendingCheck?.cancel()
  pendingCheck = null
  clearTimeout(probeTimer)
  checkStatus.value = status
  checkResult.value = result
  activeProbe.value = ''
}
function checkPermission() {
  if (!diagnosing.value || !android || !canCheck.value || !user.value || opening.value || activeProbe.value) return
  trackMainButton = false
  activeProbe.value = 'permission'
  checkStatus.value = '等待回调'
  checkResult.value = ''
  pendingCheck = qqInstallCallback(result => finishCheck('已收到回调', result))
  probeTimer = setTimeout(() => finishCheck('3 秒内无回调'), 3000)
  try {
    checkRequest.value = observeBridge('QQApi/isAppInstalled', () =>
      window.mqq.app.isAppInstalled(releasePackage, pendingCheck.receive))
  } catch {
    checkRequest.value = '调用异常'
    finishCheck('未完成')
  }
}
const probes = computed(() => {
  const sdk = topLevel && sdkMode.value === 'AndroidQQ' ? window.mqq : null
  const link = releasePackage + '://invite/chat?user=' + user.value
  return [
    {
      id: 'package', label: '按包名打开云门户', enabled: typeof sdk?.app?.launchApp === 'function',
      bridge: 'QQApi/startAppWithPkgName', invoke: () => sdk.app.launchApp(releasePackage)
    },
    {
      id: 'params', label: '带邀请参数打开云门户', enabled: typeof sdk?.app?.launchAppWithTokens === 'function',
      bridge: 'QQApi/launchAppWithTokens', invoke: () => sdk.app.launchAppWithTokens({
        appID: '1906753675', packageName: releasePackage, paramsStr: link, flags: 0
      })
    },
    {
      id: 'web', label: '用浏览器打开普通网页', enabled: qqReady.value,
      bridge: externalBrowser, invoke: () => openExternal(origin + '/download')
    },
    {
      id: 'scheme', label: '顶层 Scheme 跳转', enabled: topLevel,
      invoke: () => { window.top.location.href = link }
    }
  ]
})
function finishProbe(hidden) {
  const id = activeProbe.value
  if (!id) return
  clearTimeout(probeTimer)
  results.value[id] += hidden ? ' · 已切到后台' : ' · 仍在前台'
  activeProbe.value = ''
}
function runProbe(probe) {
  if (!diagnosing.value || !probe.enabled || !user.value || opening.value || activeProbe.value) return
  const { id, bridge, invoke } = probe
  trackMainButton = false
  activeProbe.value = id
  results.value[id] = '等待切换'
  try {
    // 在点击回调内同步发起，保留用户手势。每次只执行所选的一项。
    if (bridge) results.value[id] = '请求' + observeBridge(bridge, invoke)
    else {
      invoke()
      results.value[id] = '已尝试跳转'
    }
    probeTimer = setTimeout(() => finishProbe(document.hidden), 1600)
  } catch {
    results.value[id] = '调用异常'
    activeProbe.value = ''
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
  if (pendingCheck) finishCheck('切到后台，已取消')
  else if (activeProbe.value) finishProbe(true)
  else if (trackMainButton) pageState.value = '已切到后台'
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
  clearDiagnostics()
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
.diagnostics dl { display: grid; grid-template-columns: max-content minmax(0, 1fr); gap: 6px; margin: 10px 0; overflow-wrap: anywhere; }
.permission { border-block: 1px solid #829ab866; padding-bottom: 4px; margin-top: 14px; }
.diagnostics .permission button { background: #0073c8; color: white; margin-top: 10px; }
.diagnostics dd { margin: 0; font-weight: 600; text-align: right; }
.diagnostics strong { display: block; margin: 16px 0 4px; }
.diagnostics ol { list-style: none; margin: 10px 0; padding: 0; }
.diagnostics li { text-align: center; margin-bottom: 10px; }
.diagnostics button { width: 100%; min-height: 44px; border: 0; border-radius: 10px; background: #dceeff; color: #074b80; font: inherit; font-weight: 600; }
.diagnostics button:disabled { opacity: .6; }
.diagnostics span { display: block; margin-top: 4px; font-size: 13px; }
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
