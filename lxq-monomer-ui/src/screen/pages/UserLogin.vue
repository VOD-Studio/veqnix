<template>
  <AuthFrame show-policies title="登录" :description="loginHint" featured>
    <LoginForm default-redirect="/" social editorial prominent />
  </AuthFrame>
</template>

<script setup>
import feedback from '@/utils/feedback'
import { computed, watch } from 'vue'
import { useRoute } from 'vue-router'
import AuthFrame from '@/screen/features/user-auth/AuthFrame.vue'
import LoginForm from '@/screen/features/user-auth/LoginForm.vue'

const route = useRoute()
const loginHint = computed(() => route.query.redirect
  ? '使用已有账号登录后，将返回刚才访问的页面。'
  : '使用你的账号进入云门户。')
const successMessage = computed(() => {
  if (route.query.registered === '1') return '账号已创建，请登录。'
  if (route.query.reset === '1') return '密码已重置，请使用新密码登录。'
  if (route.query.passwordChanged === '1') return '密码已更新，请重新登录。'
  if (route.query.passwordRemoved === '1') return '密码登录已移除，请使用已绑定的第三方账号登录。'
  return ''
})
watch(successMessage, message => {
  if (message) feedback.success(message)
}, { immediate: true })
</script>
