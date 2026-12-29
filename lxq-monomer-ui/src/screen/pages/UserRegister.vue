<template>
  <AuthFrame show-policies title="创建账号" description="一个账号使用云门户的各项服务。" wide>
      <form class="auth-form" novalidate @submit.prevent="submit">
        <div class="auth-form__row">
          <label>
            <span>用户名 <b>*</b></span>
            <input
              v-model.trim="form.username" autocomplete="username" enterkeyhint="next" maxlength="20"
              :class="{ 'is-error': fieldErrors.username }" placeholder="用于登录，2-20 个字符"
              @input="fieldErrors.username = ''" @blur="onBlur('username')"
            />
            <small v-if="fieldErrors.username" class="auth-form__field-error">{{ fieldErrors.username }}</small>
          </label>
          <label>
            <span>真实姓名 <b>*</b></span>
            <input
              v-model.trim="form.realName" autocomplete="name" enterkeyhint="next" maxlength="30"
              :class="{ 'is-error': fieldErrors.realName }" placeholder="请输入真实姓名"
              @input="fieldErrors.realName = ''" @blur="onBlur('realName')"
            />
            <small v-if="fieldErrors.realName" class="auth-form__field-error">{{ fieldErrors.realName }}</small>
          </label>
        </div>
        <label>
          <span>邮箱 <b>*</b></span>
          <input
            v-model.trim="form.email" type="email" autocomplete="email" enterkeyhint="next" maxlength="128"
            :class="{ 'is-error': fieldErrors.email }" placeholder="name@example.com"
            @input="fieldErrors.email = ''" @blur="onBlur('email')"
          />
          <small v-if="fieldErrors.email" class="auth-form__field-error">{{ fieldErrors.email }}</small>
        </label>
        <label>
          <span>手机号码 <b>*</b></span>
          <input
            v-model.trim="form.phone" type="tel" autocomplete="tel" enterkeyhint="next" maxlength="11" inputmode="numeric"
            :class="{ 'is-error': fieldErrors.phone }" placeholder="中国大陆手机号"
            @input="fieldErrors.phone = ''" @blur="onBlur('phone')"
          />
          <small v-if="fieldErrors.phone" class="auth-form__field-error">{{ fieldErrors.phone }}</small>
        </label>
        <div class="auth-form__row">
          <label>
            <span>密码 <b>*</b></span>
            <input
              v-model="form.password" type="password" autocomplete="new-password" enterkeyhint="next" maxlength="20"
              :class="{ 'is-error': fieldErrors.password }" placeholder="8-20 位，需包含字母和数字"
              @input="fieldErrors.password = ''" @blur="onBlur('password')"
            />
            <small v-if="fieldErrors.password" class="auth-form__field-error">{{ fieldErrors.password }}</small>
          </label>
          <label>
            <span>确认密码 <b>*</b></span>
            <input
              v-model="form.confirmPassword" type="password" autocomplete="new-password" enterkeyhint="next" maxlength="20"
              :class="{ 'is-error': fieldErrors.confirmPassword }" placeholder="再次输入密码"
              @input="fieldErrors.confirmPassword = ''" @blur="onBlur('confirmPassword')"
            />
            <small v-if="fieldErrors.confirmPassword" class="auth-form__field-error">{{ fieldErrors.confirmPassword }}</small>
          </label>
        </div>
        <label>
          <span>邮箱验证码 <b>*</b></span>
          <div class="auth-form__code">
            <input
              v-model.trim="form.code" inputmode="numeric" autocomplete="one-time-code" enterkeyhint="done" maxlength="6"
              :class="{ 'is-error': fieldErrors.code }" placeholder="6 位数字验证码"
              @input="fieldErrors.code = ''" @blur="onBlur('code')"
            />
            <EmailCodeButton :email="form.email" scene="REGISTER" @sent="error = ''" @error="feedback.error" />
          </div>
          <small v-if="fieldErrors.code" class="auth-form__field-error">{{ fieldErrors.code }}</small>
        </label>

        <p v-if="error" class="auth-form__error" role="alert"><i class="fa-solid fa-circle-exclamation"></i>{{ error }}</p>
        <AppButton native-type="submit" block :loading="submitting">{{ submitting ? '正在创建账号' : '注册账号' }}</AppButton>
      </form>

      <p class="auth-frame__switch">已有账号？<router-link :to="{ path: '/login', query: { redirect: route.query.redirect } }">直接登录</router-link></p>
      <SocialSignIn />
  </AuthFrame>
</template>

<script setup>
import feedback from '@/utils/feedback'
import { reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { checkRegisterAvailability, register } from '@/screen/entities/auth/api'
import EmailCodeButton from '@/screen/features/user-auth/EmailCodeButton.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AuthFrame from '@/screen/features/user-auth/AuthFrame.vue'
import SocialSignIn from '@/screen/features/user-auth/SocialSignIn.vue'

const route = useRoute()
const router = useRouter()
const form = reactive({ username: '', realName: '', email: '', phone: '', password: '', confirmPassword: '', code: '' })
const fieldErrors = reactive({ username: '', realName: '', email: '', phone: '', password: '', confirmPassword: '', code: '' })
const submitting = ref(false)
const error = ref('')

const USERNAME_RULE = /^.{2,20}$/
const EMAIL_RULE = /^[^\s@]+@[^\s@]+\.[^\s@]+$/
const PHONE_RULE = /^1[3-9]\d{9}$/
// 主流密码规则：8-20 位、必须同时包含字母和数字、不含空格（不要求大小写混合）
const PASSWORD_RULE = /^(?=.*[A-Za-z])(?=.*\d)\S{8,20}$/

// 只预检用户名：后端不再回答邮箱/手机号是否已注册（防匿名枚举），二者的重复由提交注册时后端校验提示
const TAKEN_MESSAGES = {
  username: '该用户名已被注册'
}


// 规则校验：每个字段失焦即执行，红色边框 + 字段下方红字提示
function validateField(key) {
  const value = String(form[key] || '').trim()
  switch (key) {
    case 'username':
      fieldErrors.username = USERNAME_RULE.test(value) ? '' : '用户名应为 2-20 个字符'
      break
    case 'realName':
      fieldErrors.realName = (value && value.length <= 30) ? '' : '请输入 1-30 个字符的真实姓名'
      break
    case 'email':
      fieldErrors.email = EMAIL_RULE.test(value) ? '' : '邮箱格式不正确'
      break
    case 'phone':
      fieldErrors.phone = PHONE_RULE.test(value) ? '' : '请输入正确的中国大陆手机号'
      break
    case 'password':
      fieldErrors.password = PASSWORD_RULE.test(form.password) ? '' : '密码需为 8-20 位，且同时包含字母和数字'
      break
    case 'confirmPassword':
      fieldErrors.confirmPassword = !form.confirmPassword
        ? '请再次输入密码'
        : (form.confirmPassword !== form.password ? '两次输入的密码不一致' : '')
      break
    case 'code':
      fieldErrors.code = /^\d{6}$/.test(value) ? '' : '请输入 6 位邮箱验证码'
      break
  }
}

// 防重复预检：用户名规则通过后失焦触发；响应回来时值已变则丢弃，预检失败不阻塞（提交时后端兜底）
async function checkAvailability(key) {
  const value = String(form[key] || '').trim()
  if (!value || fieldErrors[key]) return
  try {
    const result = await checkRegisterAvailability({ [key]: value })
    if (String(form[key] || '').trim() !== value) return
    if (result?.[key] === false && !fieldErrors[key]) fieldErrors[key] = TAKEN_MESSAGES[key]
  } catch { /* 预检失败静默，提交时后端唯一性校验兜底 */ }
}

function onBlur(key) {
  validateField(key)
  if (key in TAKEN_MESSAGES) checkAvailability(key)
}

function validate() {
  Object.keys(fieldErrors).forEach(validateField)
  return Object.values(fieldErrors).find((text) => text) || ''
}

async function submit() {
  const first = validate()
  error.value = first
  if (first) return
  submitting.value = true
  try {
    await register(form)
    router.push({ name: 'UserLogin', query: { registered: '1', redirect: route.query.redirect } })
  } catch (exception) { feedback.error(exception.message || '注册失败，请稍后重试') }
  finally { submitting.value = false }
}
</script>

<style scoped src="../app/styles/auth-page.css"></style>
