<template>
  <AuthFrame>
      <!-- 处理中 -->
      <div v-if="state === 'loading'" class="wechat-callback__body">
        <i class="fa-solid fa-circle-notch fa-spin wechat-callback__icon wechat-callback__icon--loading"></i>
        <h1>正在完成微信登录…</h1>
        <span>请稍候，正在为你建立会话</span>
      </div>

      <!-- 失败（state 过期/code 重用/微信已被他人绑定等） -->
      <div v-else-if="state === 'error'" class="wechat-callback__body">
        <i class="fa-solid fa-circle-exclamation wechat-callback__icon wechat-callback__icon--error"></i>
        <h1>微信登录未完成</h1>
        <span class="wechat-callback__reason">{{ reason }}</span>
        <div class="wechat-callback__actions">
          <AppButton @click="restart"><i class="fa-brands fa-weixin" aria-hidden="true"></i> 重新扫码</AppButton>
          <router-link :to="{ name: 'UserLogin' }" class="wechat-callback__alt">使用账号密码登录</router-link>
        </div>
      </div>

      <!-- 成功由脚本直接跳转，此分支仅为兜底 -->
      <div v-else class="wechat-callback__body">
        <i class="fa-solid fa-circle-check wechat-callback__icon wechat-callback__icon--ok"></i>
        <h1>登录成功</h1>
        <span>正在进入云门户…</span>
      </div>
  </AuthFrame>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { exchangeWechatTicket, getWechatLoginUrl } from '@/screen/entities/auth/api'
import { useAuthStore } from '@/screen/app/store/auth'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AuthFrame from '@/screen/features/user-auth/AuthFrame.vue'

// 微信登录统一回调入口：后端 /auth/wechat/callback 处理完 302 到本页，query 四态——
//   ticket=     已绑定微信 → 换 token 登录
//   bindTicket= 未绑定微信 → 转绑定页（EXISTING 老账号 / NEW 新邮箱）
//   bind=       已登录绑定场景结果（success/already；失败走 error）
//   error=      失败原因（state_expired / code_used / bound_by_other / 文本消息）
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const state = ref('loading')
const reason = ref('')

const ERROR_REASONS = {
  state_expired: '授权已过期（防重放校验未通过），请重新发起扫码',
  code_used: '微信授权码已使用或失效，请重新扫码',
  bound_by_other: '该微信已绑定其他账号，请使用原账号登录或解绑后再试'
}

onMounted(async () => {
  const redirect = typeof route.query.redirect === 'string' ? route.query.redirect : '/'
  try {
    if (typeof route.query.bindTicket === 'string' && route.query.bindTicket) {
      await router.replace({ name: 'WechatBind', query: { ticket: route.query.bindTicket, redirect } })
      return
    }
    if (typeof route.query.bind === 'string') {
      // 已登录绑定场景回跳：success/already 均视为完成，回个人空间
      await router.replace({ path: '/me', query: { wechatBound: route.query.bind } })
      return
    }
    if (typeof route.query.error === 'string' && route.query.error) {
      reason.value = ERROR_REASONS[route.query.error] || route.query.error
      state.value = 'error'
      return
    }
    if (typeof route.query.ticket === 'string' && route.query.ticket) {
      const data = await exchangeWechatTicket(route.query.ticket)
      if (!data?.access_token) throw new Error('登录凭证交换失败，请重新发起')
      auth.setToken(data.access_token)
      try { await auth.fetchUser() } catch { /* 页面内兜底 */ }
      await router.replace(redirect)
      return
    }
    reason.value = '回调参数缺失，请重新发起微信登录'
    state.value = 'error'
  } catch (e) {
    reason.value = e.message || '微信登录失败，请重新发起'
    state.value = 'error'
  }
})

/** 重新发起：取授权地址整页跳转（失败则提示去账号登录） */
async function restart() {
  try {
    const data = await getWechatLoginUrl()
    if (data?.url) window.location.href = data.url
  } catch (e) {
    reason.value = e.message || '暂时无法发起微信登录'
  }
}
</script>

<style scoped src="../app/styles/auth-page.css"></style>

<style scoped>
.wechat-callback__body {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--screen-space-sm);
  padding: var(--screen-space-xl) 0 var(--screen-space-md);
  text-align: center;
}

.wechat-callback__body h1 {
  margin: 0;
  font-family: var(--screen-font-serif);
  font-size: var(--screen-font-lg);
  color: var(--screen-text-primary);
}

.wechat-callback__body span {
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-sm);
  line-height: 1.6;
}

.wechat-callback__reason {
  max-width: 320px;
}

.wechat-callback__icon {
  font-size: 40px;
}

.wechat-callback__icon--loading { color: var(--screen-color-primary); }
.wechat-callback__icon--ok { color: var(--screen-color-success); }
.wechat-callback__icon--error { color: var(--screen-color-danger); }

.wechat-callback__actions {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: var(--screen-space-sm);
  margin-top: var(--screen-space-sm);
}

.wechat-callback__alt {
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-xs);
  transition: color var(--screen-transition-fast);
}

.wechat-callback__alt:hover { color: var(--screen-color-primary); }
</style>
