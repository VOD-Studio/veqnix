<template>
  <main class="invite-landing" :class="{ 'in-qq': qq }">
    <img :src="yundu ? '/images/yundu/cat.svg' : '/apple-touch-icon.png'" width="78" height="78" alt="云门户" />
    <h1>好友邀请你来云门户聊天</h1>
    <p>登录后会打开与邀请人的对话。</p>
    <a class="open-app" :href="qq ? scheme : intent" :aria-busy="opening" @click="launch">
      {{ opening ? '正在打开云门户…' : qq ? '打开云门户APP' : '打开云门户 App' }}
    </a>
    <section v-if="qq || failed" id="manual" class="help" role="status">
      <template v-if="qq">
        <p v-if="copied">请打开手机浏览器，粘贴链接并访问。</p>
        <p v-else-if="manual">请长按下方链接复制，再到手机浏览器打开。</p>
        <template v-else-if="failed">
          <strong>还没打开云门户？</strong>
          <p>请复制邀请链接，粘贴到手机浏览器打开。</p>
        </template>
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
    <p v-if="embedded && !qq && !failed" class="guide">如果无法打开 App，请从右上角菜单选择在浏览器中打开。</p>
  </main>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
const yundu = useYundu()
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
let autoTimer
let timer
function reset() {
  clearTimeout(autoTimer)
  clearTimeout(timer)
  opening.value = failed.value = copied.value = manual.value = false
}
onMounted(() => {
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
  }, 1600)
}
function launch(event) {
  if (opening.value || !user.value) return event.preventDefault()
  beginOpening()
}
async function copyInvite() {
  copied.value = await copyText(inviteUrl.value)
  manual.value = !copied.value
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
.help input { box-sizing: border-box; width: 100%; margin-top: 8px; font-size: 16px; }
.invite-landing:has(.help) { padding-top: 6vh; }
.in-qq .help p { margin-bottom: 16px; }
.in-qq .help button { width: 100%; min-height: 46px; font-weight: 600; }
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
