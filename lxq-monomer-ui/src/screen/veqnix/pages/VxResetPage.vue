<template>
  <div class="vx-page is-form vx-reset">
    <div class="vx-reset-top">
      <VxGlass tag="button" type="button" class="vx-back-circle vx-tap" :radius="23" aria-label="返回登录" @click="router.push('/login')">
        <VxIcon name="chevron-left" :size="24" />
      </VxGlass>
    </div>

    <div class="vx-reset-icon">
      <VxGlassIcon name="lock" :size="72" />
    </div>

    <h1 class="vx-display">换个新密码</h1>
    <p class="vx-callout vx-reset-sub">用绑定的邮箱验证一下是你</p>

    <form class="vx-reset-form" @submit.prevent="submit">
      <div class="vx-field">
        <VxIcon name="mail" :size="20" class="vx-ic" />
        <input v-model.trim="form.email" type="email" autocomplete="email" placeholder="绑定的邮箱" aria-label="绑定的邮箱" />
        <button type="button" class="vx-btn-text vx-send-btn" :disabled="sending || countdown > 0" @click="sendCode">
          {{ countdown > 0 ? `${countdown}s` : '发验证码' }}
        </button>
      </div>

      <div class="vx-field">
        <VxIcon name="hash" :size="20" class="vx-ic" />
        <input v-model.trim="form.code" type="text" inputmode="numeric" maxlength="6" placeholder="6 位验证码" aria-label="6 位验证码" />
      </div>

      <div class="vx-field">
        <VxIcon name="lock" :size="20" class="vx-ic" />
        <input
          v-model="form.password"
          :type="showPwd ? 'text' : 'password'"
          autocomplete="new-password"
          placeholder="新密码"
          aria-label="新密码"
        />
        <button type="button" class="vx-eye-btn" :aria-label="showPwd ? '隐藏密码' : '显示密码'" @click="showPwd = !showPwd">
          <VxIcon name="eye" :size="20" />
        </button>
      </div>

      <ul class="vx-pwd-rules">
        <li v-for="r in rules" :key="r.label" :class="{ 'is-ok': r.ok }">
          <span class="vx-rule-dot">
            <VxIcon v-if="r.ok" name="check" :size="14" />
          </span>
          <span>{{ r.label }}</span>
        </li>
      </ul>

      <p v-if="errorMsg" class="vx-field-err" role="alert">{{ errorMsg }}</p>

      <button type="submit" class="vx-btn-solid vx-reset-submit" :disabled="submitting || !allRulesOk">
        {{ submitting ? '正在重置…' : '重置密码' }}
      </button>
    </form>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { resetPassword, sendEmailCode } from '@/screen/entities/auth/api'
import feedback from '@/utils/feedback'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'

const router = useRouter()
const form = reactive({ email: '', code: '', password: '' })
const showPwd = ref(false)
const sending = ref(false)
const submitting = ref(false)
const countdown = ref(0)
const errorMsg = ref('')
let timer = 0

const rules = computed(() => [
  { label: '8 到 20 位', ok: form.password.length >= 8 && form.password.length <= 20 },
  { label: '有字母，也有数字', ok: /[A-Za-z]/.test(form.password) && /\d/.test(form.password) },
  { label: '没有空格', ok: form.password.length > 0 && !/\s/.test(form.password) }
])
const allRulesOk = computed(() => rules.value.every((r) => r.ok))

async function sendCode() {
  errorMsg.value = ''
  if (!/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(form.email)) {
    errorMsg.value = '先填正确的邮箱'
    return
  }
  sending.value = true
  try {
    await sendEmailCode(form.email, 'RESET_PASSWORD')
    feedback.success('验证码发过去了')
    countdown.value = 60
    clearInterval(timer)
    timer = window.setInterval(() => {
      if (countdown.value <= 1) { countdown.value = 0; clearInterval(timer) }
      else countdown.value -= 1
    }, 1000)
  } catch (err) {
    errorMsg.value = err?.message || '验证码没发出去，稍后再试'
  } finally {
    sending.value = false
  }
}

async function submit() {
  errorMsg.value = ''
  if (!form.email || form.code.length < 6) {
    errorMsg.value = '填好邮箱和 6 位验证码'
    return
  }
  if (!allRulesOk.value) return
  submitting.value = true
  try {
    await resetPassword({ email: form.email, code: form.code, emailCode: form.code, newPassword: form.password, password: form.password })
    await router.replace({ name: 'UserLogin', query: { passwordChanged: '1' } })
  } catch (err) {
    errorMsg.value = err?.message || '重置没成功，检查一下验证码'
  } finally {
    submitting.value = false
  }
}

onBeforeUnmount(() => clearInterval(timer))
</script>

<style scoped>
.vx-reset-top {
  margin-bottom: 22px;
}

.vx-back-circle {
  width: 46px;
  height: 46px;
  color: var(--ink);
}

.vx-reset-icon {
  margin-bottom: 14px;
}

.vx-reset-sub {
  margin: 6px 0 22px;
  color: var(--sub);
}

.vx-reset-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-ic {
  color: var(--sub);
}

.vx-send-btn {
  flex: none;
  padding-right: 0;
}

.vx-eye-btn {
  width: 44px;
  height: 44px;
  margin-right: -8px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--sub);
}

.vx-pwd-rules {
  list-style: none;
  margin: 6px 0 4px;
  padding: 0;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-pwd-rules li {
  display: flex;
  align-items: center;
  gap: 10px;
  font-size: 14px;
  color: var(--sub);
}

.vx-pwd-rules li.is-ok {
  color: var(--ink);
}

.vx-rule-dot {
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: var(--fill);
  color: var(--btnT);
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-pwd-rules li.is-ok .vx-rule-dot {
  background: var(--btn);
}

.vx-reset-submit {
  width: 100%;
  margin-top: 10px;
}
</style>
