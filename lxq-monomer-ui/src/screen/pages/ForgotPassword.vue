<template>
  <AuthFrame title="找回密码" :description="needsEmail ? '' : '验证码将发往绑定邮箱，5 分钟内有效。'">
      <div v-if="needsEmail" class="reset-password__email-help">
        <p>找回密码需要使用已验证的邮箱。你的账号还没有绑定邮箱。</p>
        <router-link :to="emailSettings">前往账户安全绑定邮箱</router-link>
      </div>
      <form v-else class="auth-form" novalidate @submit.prevent="submit">
        <label><span>绑定邮箱 <b>*</b></span><input v-model.trim="form.email" type="email" autocomplete="email" enterkeyhint="next" placeholder="name@example.com" /></label>
        <label>
          <span>邮箱验证码 <b>*</b></span>
          <div class="auth-form__code">
            <input v-model.trim="form.code" inputmode="numeric" autocomplete="one-time-code" enterkeyhint="next" maxlength="6" placeholder="6 位验证码" />
            <EmailCodeButton :email="form.email" scene="RESET_PASSWORD" @sent="error = ''" @error="feedback.error" />
          </div>
        </label>
        <label><span>新密码 <b>*</b></span><input v-model="form.password" type="password" autocomplete="new-password" enterkeyhint="next" maxlength="20" placeholder="8-20 位，需包含字母和数字" /></label>
        <label><span>确认新密码 <b>*</b></span><input v-model="form.confirmPassword" type="password" autocomplete="new-password" enterkeyhint="done" maxlength="20" placeholder="再次输入新密码" /></label>

        <p v-if="error" class="auth-form__error" role="alert"><i class="fa-solid fa-circle-exclamation"></i>{{ error }}</p>
        <AppButton native-type="submit" block :loading="submitting">{{ submitting ? '正在重置密码' : '重置密码' }}</AppButton>
      </form>
      <p v-if="!auth.isLoggedIn" class="auth-frame__switch reset-password__login-help">
        还没绑定邮箱？<router-link :to="{ name: 'UserLogin', query: { redirect: '/me?tab=security&method=email' } }">
          使用第三方账号登录后绑定
        </router-link>
      </p>
      <p class="auth-frame__switch">
        <router-link v-if="auth.isLoggedIn" :to="accountSecurity"><i class="fa-solid fa-arrow-left" aria-hidden="true"></i> 返回账户安全</router-link>
        <router-link v-else :to="{ path: '/login', query: { redirect: route.query.redirect } }"><i class="fa-solid fa-arrow-left" aria-hidden="true"></i> 返回登录</router-link>
      </p>
  </AuthFrame>
</template>

<script setup>
import feedback from '@/utils/feedback'
import { computed, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { resetPassword } from '@/screen/entities/auth/api'
import EmailCodeButton from '@/screen/features/user-auth/EmailCodeButton.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AuthFrame from '@/screen/features/user-auth/AuthFrame.vue'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const needsEmail = computed(() => Boolean(auth.userInfo) && !auth.hasVerifiedEmail)
const accountSecurity = { name: 'UserCenter', query: { tab: 'security' } }
const emailSettings = { name: accountSecurity.name, query: { ...accountSecurity.query, method: 'email' } }
const form = reactive({ email: auth.hasVerifiedEmail ? auth.userInfo.email : '', code: '', password: '', confirmPassword: '' })
const submitting = ref(false)
const error = ref('')
function validate() {
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email)) return '邮箱格式不正确'
  if (!/^\d{6}$/.test(form.code)) return '请输入 6 位邮箱验证码'
  if (!/^(?=.*[A-Za-z])(?=.*\d)\S{8,20}$/.test(form.password)) return '密码需为 8-20 位，且同时包含字母和数字，不能含有空格'
  if (form.password !== form.confirmPassword) return '两次输入的密码不一致'
  return ''
}
async function submit() {
  error.value = validate()
  if (error.value) return
  submitting.value = true
  const token = auth.token
  const resettingCurrentAccount = auth.hasVerifiedEmail
    && auth.userInfo.email.toLowerCase() === form.email.toLowerCase()
  try {
    await resetPassword(form)
    if (resettingCurrentAccount && token === auth.token) auth.logout()
    if (auth.isLoggedIn) {
      Object.assign(form, { code: '', password: '', confirmPassword: '' })
      feedback.success('密码已重置。')
      return
    }
    await router.replace({ name: 'UserLogin', query: { reset: '1', redirect: route.query.redirect } })
  } catch (exception) { feedback.error(exception.message || '密码重置失败') }
  finally { submitting.value = false }
}
</script>

<style scoped src="../app/styles/auth-page.css"></style>

<style scoped>
.reset-password__email-help {
  display: grid;
  justify-items: start;
  gap: 10px;
  font-size: 14px;
}
.reset-password__email-help p { margin: 0; }
.reset-password__email-help a {
  color: var(--portal-accent, var(--screen-color-primary));
  text-decoration: underline;
  text-underline-offset: 3px;
}
.reset-password__login-help + .auth-frame__switch { margin-top: 10px; }
</style>
