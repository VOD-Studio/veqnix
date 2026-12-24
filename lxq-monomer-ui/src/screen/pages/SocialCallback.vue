<template>
  <AuthFrame :title="message ? '登录未完成' : '正在登录'">
    <div class="social-callback__state">
      <p v-if="!message" role="status">正在确认授权，请稍候…</p>
      <template v-else>
        <p role="alert">{{ message }}</p>
        <AppButton v-if="retryable" @click="finish">重试</AppButton>
        <router-link :to="{ name: 'UserLogin' }">返回登录</router-link>
      </template>
    </div>
  </AuthFrame>
</template>

<script setup>
import { onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { exchangeSocialSession, getSocialSession } from '@/screen/entities/auth/api'
import { useAuthStore } from '@/screen/app/store/auth'
import { completeSocialLogin } from '@/screen/features/user-auth/appAuth'
import { inApp } from '@/screen/shared/native'
import AuthFrame from '@/screen/features/user-auth/AuthFrame.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'

const callbackErrors = new Map([
  ['cancelled', '你已取消授权，可以返回登录页重新尝试。'],
  ['expired', '授权已过期，请返回登录页重新发起。'],
  ['conflict', 'QQ 绑定信息不一致，请用原登录方式进入账户安全核对。'],
  ['failed', '授权未完成，请返回登录页重试。']
])

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const message = ref('')
const retryable = ref(false)

async function finish() {
  message.value = ''
  retryable.value = false
  if (inApp) {
    message.value = '请从客户端登录页重新发起系统授权。'
    return
  }
  if (route.query.error) {
    message.value = callbackErrors.get(route.query.error) || callbackErrors.get('failed')
    return
  }

  try {
    const session = await getSocialSession()
    if (session?.status !== 'complete') {
      message.value = callbackErrors.get('expired')
      return
    }
    const data = await exchangeSocialSession()
    if (!data?.access_token) {
      message.value = callbackErrors.get('failed')
      return
    }
    await completeSocialLogin(auth, router, data, session)
  } catch (error) {
    message.value = error.message || callbackErrors.get('failed')
    retryable.value = !error.response && typeof error.code !== 'number'
  }
}

onMounted(finish)
</script>

<style scoped>
.social-callback__state {
  display: grid;
  justify-items: start;
  gap: 12px;
  color: var(--portal-text, var(--screen-text-primary));
}
.social-callback__state p { margin: 0; }
.social-callback__state a {
  color: var(--portal-muted, var(--screen-text-secondary));
  text-underline-offset: 3px;
  text-decoration: underline;
}
</style>
