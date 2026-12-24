<template>
  <el-form ref="pwdRef" :model="user" :rules="rules" label-width="100px" @submit.prevent="submit">
    <el-form-item label="旧密码" prop="oldPassword">
      <el-input v-model="user.oldPassword" placeholder="请输入旧密码" type="password" show-password />
    </el-form-item>
    <el-form-item label="新密码" prop="newPassword">
      <el-input v-model="user.newPassword" placeholder="请输入新密码" type="password" show-password />
    </el-form-item>
    <el-form-item label="确认密码" prop="confirmPassword">
      <el-input v-model="user.confirmPassword" placeholder="请确认新密码" type="password" show-password />
    </el-form-item>
    <el-form-item label="邮箱验证码" prop="emailCode">
      <div class="profile-password-code">
        <el-input v-model.trim="user.emailCode" placeholder="6 位邮箱验证码" maxlength="6" inputmode="numeric" autocomplete="one-time-code" />
        <EmailCodeButton class="profile-password-code__send" :email="email" scene="CHANGE_PASSWORD" :disabled="!email"
          @error="proxy.$modal.msgError($event)" />
      </div>
      <div v-if="!email" class="el-form-item__error">请先绑定邮箱。</div>
    </el-form-item>
    <el-form-item>
      <el-button type="primary" native-type="submit" :loading="saving" :disabled="!email">保存</el-button>
      <el-button type="danger" @click="close">关闭</el-button>
    </el-form-item>
  </el-form>
</template>

<script setup>
import { updatePassword } from '@/screen/entities/user/api'
import { useAuthStore } from '@/screen/app/store/auth'
import EmailCodeButton from '@/screen/features/user-auth/EmailCodeButton.vue'
import { handleUnauthorized } from '@/screen/shared/api/request'

const { proxy } = getCurrentInstance()
const props = defineProps({ email: { type: String, default: '' } })
const auth = useAuthStore()
const pwdRef = ref()
const saving = ref(false)

const user = reactive({
  oldPassword: '',
  newPassword: '',
  confirmPassword: '',
  emailCode: ''
})

const equalToPassword = (rule, value, callback) => {
  if (user.newPassword !== value) {
    callback(new Error("两次输入的密码不一致"))
  } else {
    callback()
  }
}

const rules = {
  oldPassword: [{ required: true, message: "旧密码不能为空", trigger: "blur" }],
  newPassword: [{ required: true, pattern: /^(?=.*[A-Za-z])(?=.*\d)\S{8,20}$/, message: '密码需为 8-20 位，且同时包含字母和数字，不能含有空格', trigger: 'blur' }],
  confirmPassword: [{ required: true, message: "确认密码不能为空", trigger: "blur" }, { validator: equalToPassword, trigger: "blur" }],
  emailCode: [{ required: true, pattern: /^\d{6}$/, message: '请输入 6 位邮箱验证码', trigger: 'blur' }]
}

async function submit() {
  if (saving.value || !props.email) return
  const sessionToken = auth.token
  saving.value = true
  try {
    const valid = await pwdRef.value.validate().catch(() => false)
    if (!valid) return
    await updatePassword(user)
    await handleUnauthorized(sessionToken, { passwordChanged: true })
  } catch (error) {
    proxy.$modal.msgError(error.message || '密码修改失败')
  } finally {
    saving.value = false
  }
}

/** 关闭按钮 */
function close() {
  proxy.$tab.closePage()
}
</script>

<style scoped>
.profile-password-code {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.profile-password-code .el-input {
  width: 160px;
  max-width: 100%;
}

.profile-password-code__send {
  --screen-text-primary: var(--el-text-color-regular);
  --screen-bg-card: var(--el-bg-color);
  --screen-border-color: var(--el-border-color);
  --screen-color-cinnabar: var(--el-color-primary);
  --screen-color-cinnabar-soft: var(--el-color-primary-light-9);
  min-height: var(--el-component-size, 32px);
  border-radius: var(--el-border-radius-base);
}
</style>
