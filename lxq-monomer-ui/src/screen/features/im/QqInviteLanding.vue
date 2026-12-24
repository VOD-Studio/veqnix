<template>
  <main class="invite-landing">
    <img src="/apple-touch-icon.png" width="78" height="78" alt="云门户" />
    <h1>好友邀请你来云门户聊天</h1>
    <p>登录后会打开与邀请人的对话。</p>
    <a class="open-app" :href="intent">打开云门户 App</a>
    <RouterLink :to="chat" replace>继续使用网页版</RouterLink>
    <RouterLink to="/download">下载安卓客户端</RouterLink>
    <p v-if="embedded" class="guide">如果无法打开 App，请从右上角菜单选择在浏览器中打开。</p>
  </main>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { appDownload } from '@/screen/shared/config/appDownload'
import { inviteUser } from './qqInvite'

const route = useRoute()
const user = computed(() => inviteUser(route.query.user))
const chat = computed(() => '/chat?user=' + user.value)
const embedded = /\bQQ\/|MicroMessenger/i.test(navigator.userAgent)
const intent = computed(() => {
  const pkg = location.origin === appDownload.site ? 'com.lxq.yunmenhu' : 'com.lxq.yunmenhu.debug'
  return 'intent://' + location.host + '/app/qq-invite?user=' + user.value +
    '#Intent;scheme=https;package=' + pkg + ';S.browser_fallback_url=' +
    encodeURIComponent(location.origin + chat.value) + ';end'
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
