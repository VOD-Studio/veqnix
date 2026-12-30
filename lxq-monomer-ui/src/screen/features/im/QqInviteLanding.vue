<template>
  <main class="invite-landing">
    <img src="/apple-touch-icon.png" width="78" height="78" alt="云门户" />
    <h1>好友邀请你来云门户聊天</h1>
    <p>登录后会打开与邀请人的对话。</p>
    <a class="open-app" :href="intent" :aria-busy="opening" @click="launch">
      {{ opening ? '正在打开云门户…' : '打开云门户 App' }}
    </a>
    <section v-if="failed" id="manual" class="help" role="status">
      <strong>还没打开云门户？</strong>
      <p v-if="qq">若 QQ 没有弹出打开提示，请点右上角「…」选择「在浏览器中打开」，再点「打开云门户 App」。</p>
      <p v-else>{{ embedded ? '请从右上角菜单选择在浏览器中打开，或复制链接到系统浏览器。' : '已安装请检查系统的应用链接设置，未安装可下载客户端或继续使用网页版。' }}</p>
      <a class="retry" :href="scheme" @click="launch">换一种方式打开 App</a>
      <button type="button" @click="copyInvite">{{ copied ? '已复制邀请链接' : '复制邀请链接' }}</button>
      <input v-if="manual" readonly aria-label="长按复制邀请链接" :value="inviteUrl" @focus="$event.target.select()" />
    </section>
    <RouterLink :to="chat" replace>继续使用网页版</RouterLink>
    <RouterLink to="/download">下载安卓客户端</RouterLink>
    <p v-if="embedded && !failed" class="guide">如果无法打开 App，请从右上角菜单选择在浏览器中打开。</p>
  </main>
</template>

<script setup>
import { computed, onMounted, onUnmounted, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { appDownload } from '@/screen/shared/config/appDownload'
import { inviteUser } from './qqInvite'

const route = useRoute()
const user = computed(() => inviteUser(route.query.user))
const chat = computed(() => '/chat?user=' + user.value)
const qq = /\bQQ\/|\bV1_AND_SQ_/i.test(navigator.userAgent)
const embedded = qq || /MicroMessenger/i.test(navigator.userAgent)
// Use the same HTTPS origin as the release manifest, even on a site alias.
const debug = import.meta.env.DEV && location.origin !== appDownload.site
const origin = debug || appDownload.site === 'https://example.com' ? location.origin : appDownload.site
const inviteUrl = computed(() => origin + '/app/qq-invite?user=' + user.value)
const pkg = debug ? 'com.lxq.yunmenhu.debug' : 'com.lxq.yunmenhu'
const invitePath = computed(() => 'invite/chat?user=' + user.value)
const scheme = computed(() => pkg + '://' + invitePath.value)
const intent = computed(() => {
  // QQ 内直接指定已注册的邀请协议和包名，失败时保留邀请页供重试。
  if (qq) return 'intent://' + invitePath.value + '#Intent;scheme=' + pkg + ';package=' + pkg +
    ';S.browser_fallback_url=' + encodeURIComponent(inviteUrl.value + '#manual') + ';end'
  return 'intent://' + new URL(inviteUrl.value).host + '/app/qq-invite?user=' + user.value +
    '#Intent;scheme=https;package=' + pkg + ';S.browser_fallback_url=' +
    encodeURIComponent(origin + chat.value) + ';end'
})
const opening = ref(false)
const failed = ref(route.hash === '#manual')
const copied = ref(false)
const manual = ref(false)
let timer
function reset() {
  clearTimeout(autoTimer)
  clearTimeout(timer)
  opening.value = failed.value = copied.value = manual.value = false
}
// 无手势唤起可能被拦截，始终保留可点击链接。
let autoTimer
onMounted(() => {
  if (!user.value || document.hidden || embedded || failed.value) return
  autoTimer = setTimeout(() => {
    if (document.hidden || opening.value || !user.value) return
    try { window.location.assign(scheme.value) } catch { failed.value = true }
    timer = setTimeout(() => { if (!document.hidden) failed.value = true }, 1600)
  }, 250)
})
function launch(event) {
  clearTimeout(autoTimer)
  if (opening.value) return event.preventDefault()
  reset()
  opening.value = true
  // Keep the original anchor click synchronous so the intent retains the user gesture.
  timer = setTimeout(() => {
    opening.value = false
    failed.value = !document.hidden
  }, 1600)
}
async function copyInvite() {
  try {
    await navigator.clipboard.writeText(inviteUrl.value)
    copied.value = true
  } catch {
    manual.value = true
  }
}
function visibilityChanged() {
  if (document.hidden) reset()
}
watch(user, reset)
window.addEventListener('pagehide', reset)
document.addEventListener('visibilitychange', visibilityChanged)
onUnmounted(() => {
  reset()
  window.removeEventListener('pagehide', reset)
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
.open-app { margin: 0 auto 8px; max-width: 300px; border-radius: 14px; font-weight: 600; background: #0073c8; color: white; }
a:active { opacity: .78; }
a:focus-visible { outline: 3px solid #0c97de; outline-offset: 3px; }
.guide { max-width: 260px; margin: 24px auto 0; font-size: 13px; }
@media (prefers-color-scheme: dark) {
  .invite-landing { background: #101924; color: #ecf6ff; }
  p { color: #a7bad1; }
  a:not(.open-app) { color: #74caff; }
}
</style>
