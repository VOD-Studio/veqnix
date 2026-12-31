<template>
  <div class="lock-container" data-quiet-motion>

    <YunduArt v-if="yundu" class="yd-lock-art" scene="moon" />
    <!-- 时钟 -->
    <div class="lock-time">{{ currentTime }}</div>
    <div class="lock-date">{{ currentDate }}</div>

    <!-- 锁屏卡片 -->
    <div class="lock-card">
      <div class="avatar-wrap">
        <YunduAvatar v-if="yundu" :src="userStore.avatar || portal.userInfo?.avatar" :name="lockedName" :size="80" />
        <img v-else :src="adminAvatar(userStore.avatar)" class="lock-avatar" @error="onAvatarError" />
        <div class="lock-icon"><el-icon v-if="yundu"><Lock /></el-icon><template v-else>🔒</template></div>
      </div>
      <div class="lock-username">{{ yundu ? lockedName : userStore.nickName }}</div>
      <div class="lock-hint">系统已锁定，请输入密码解锁</div>

      <div class="input-wrap" :class="{ shake: isShaking }">
        <input ref="passwordInput" v-model="password" type="password" placeholder="请输入登录密码" class="lock-input" @keydown.enter="handleUnlock" autocomplete="off" />
        <button class="unlock-btn" aria-label="解锁屏幕" @click="handleUnlock" :disabled="loading">
          <span v-if="!loading">→</span>
          <span v-else class="loading-dot">···</span>
        </button>
      </div>

      <div v-if="errorMsg" class="error-msg">{{ errorMsg }}</div>

      <div class="lock-footer">
        <a href="javascript:;" @click="goLogin">退出重新登录</a>
      </div>
    </div>
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import { Lock } from '@element-plus/icons-vue'
import { adminAvatar } from '@/utils/adminImage'
import { useRouter } from 'vue-router'
import useUserStore from '@/store/modules/user'
import { useAuthStore } from '@/screen/app/store/auth'
import useLockStore from '@/store/modules/lock'
import { unlockScreen } from '@/api/login'
import defAva from '@/assets/images/profile.jpg'

const yundu = useYundu()
const router = useRouter()
const userStore = useUserStore()
const portal = useAuthStore()
// 直接刷新锁屏页时，后台路由守卫尚未载入用户，沿用当前登录人的门户资料。
const lockedName = computed(() => userStore.nickName || userStore.name || portal.displayName)
const lockStore = useLockStore()

const password = ref('')
const loading = ref(false)
const errorMsg = ref('')
const isShaking = ref(false)
const currentTime = ref('')
const currentDate = ref('')
const passwordInput = ref(null)

let timer = null

const onAvatarError = (e) => {
  e.target.src = defAva
}

const startClock = () => {
  const update = () => {
    const now = new Date()
    const pad = n => String(n).padStart(2, '0')
    currentTime.value = `${pad(now.getHours())}:${pad(now.getMinutes())}:${pad(now.getSeconds())}`
    const days = ['星期日', '星期一', '星期二', '星期三', '星期四', '星期五', '星期六']
    currentDate.value = `${now.getFullYear()}年${now.getMonth() + 1}月${now.getDate()}日 ${days[now.getDay()]}`
  }
  update()
  timer = setInterval(update, 1000)
}

const handleUnlock = async () => {
  if (!password.value) {
    showError('请输入密码')
    return
  }
  loading.value = true
  errorMsg.value = ''
  try {
    await unlockScreen(password.value)
    const lockPath = lockStore.lockPath
    lockStore.unlockScreen()
    router.replace(lockPath)
  } catch (err) {
    const msg = err.message || err.toString()
    showError(msg)
    password.value = ''
    nextTick(() => passwordInput.value?.focus())
  } finally {
    loading.value = false
  }
}

const showError = (msg) => {
  errorMsg.value = msg
  isShaking.value = true
  setTimeout(() => { isShaking.value = false }, 600)
}

const goLogin = () => {
  lockStore.unlockScreen()
  userStore.logOut().then(() => {
    router.push('/login')
  })
}

onBeforeMount(() => document.documentElement.classList.add('admin-editorial-shell'))

onMounted(() => {
  startClock()
  nextTick(() => passwordInput.value?.focus())
})

onBeforeUnmount(() => {
  clearInterval(timer)
  document.documentElement.classList.remove('admin-editorial-shell')
})
</script>

<style scoped>
.lock-container {
  position: fixed;
  inset: 0;
  background: var(--admin-bg) var(--portal-paper-texture);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  z-index: 9999;
  font-family: var(--admin-sans);
  overflow: hidden;
}

.lock-time {
  position: relative;
  z-index: 1;
  font-family: var(--admin-mono);
  font-size: clamp(34px, 9vw, 68px);
  font-weight: 200;
  color: var(--admin-text);
  letter-spacing: 4px;
  margin-bottom: 8px;
  font-variant-numeric: tabular-nums;
}

.lock-date {
  position: relative;
  z-index: 1;
  font-size: 15px;
  color: var(--admin-muted);
  margin-bottom: 48px;
  letter-spacing: 2px;
}

.lock-card {
  position: relative;
  z-index: 1;
  background: var(--admin-surface);
  border: 1px solid var(--admin-divider);
  border-radius: 14px;
  padding: clamp(24px, 7vw, 40px);
  width: 360px;
  max-width: calc(100vw - 32px);
  display: flex;
  flex-direction: column;
  align-items: center;
}

.avatar-wrap {
  position: relative;
  margin-bottom: 16px;
}

.lock-avatar {
  width: 80px;
  height: 80px;
  border-radius: 50%;
  border: 2px solid var(--admin-divider);
  object-fit: cover;
  display: block;
}

.lock-icon {
  position: absolute;
  bottom: -4px;
  right: -4px;
  background: var(--admin-header);
  border-radius: 50%;
  width: 26px;
  height: 26px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
}

.lock-username {
  color: var(--admin-text);
  font-size: 18px;
  font-weight: 600;
  margin-bottom: 6px;
  letter-spacing: 1px;
}

.lock-hint {
  color: var(--admin-muted);
  font-size: 13px;
  margin-bottom: 28px;
}

.input-wrap {
  width: 100%;
  display: flex;
  align-items: center;
  background: var(--admin-hover);
  border: 1px solid var(--admin-border);
  border-radius: 50px;
  padding: 4px 4px 4px 20px;
  transition: border-color 0.3s;
}

.input-wrap:focus-within {
  border-color: var(--admin-accent);
}

.input-wrap.shake {
  animation: shake 0.5s ease;
}

@keyframes shake {
  0%, 100% { transform: translateX(0); }
  20% { transform: translateX(-8px); }
  40% { transform: translateX(8px); }
  60% { transform: translateX(-6px); }
  80% { transform: translateX(6px); }
}

.lock-input {
  flex: 1;
  min-width: 0;
  background: transparent;
  border: none;
  outline: none;
  color: var(--admin-text);
  font-size: 15px;
  padding: 10px 0;
}

.lock-input::placeholder {
  color: var(--el-text-color-placeholder);
}

.unlock-btn {
  width: 42px;
  height: 42px;
  border-radius: 50%;
  background: var(--admin-action);
  border: none;
  color: var(--admin-on-color);
  font-size: 18px;
  cursor: pointer;
  transition: transform 0.2s, opacity 0.2s;
  display: flex;
  align-items: center;
  justify-content: center;
  flex-shrink: 0;
}

.unlock-btn:hover:not(:disabled) {
  background: var(--admin-action-hover);
}

.unlock-btn:disabled {
  opacity: 0.6;
  cursor: not-allowed;
}

.unlock-btn:focus-visible, .lock-footer a:focus-visible {
  outline: 2px solid var(--admin-accent);
  outline-offset: 3px;
}

.loading-dot {
  font-size: 13px;
  letter-spacing: 1px;
}

.error-msg {
  margin-top: 14px;
  color: var(--el-color-danger);
  font-size: 13px;
  text-align: center;
  animation: fadeIn 0.3s ease;
}

@keyframes fadeIn {
  from { opacity: 0; transform: translateY(-4px); }
  to   { opacity: 1; transform: translateY(0); }
}

.lock-footer {
  margin-top: 24px;
}

.lock-footer a {
  color: var(--admin-muted);
  font-size: 13px;
  text-decoration: none;
  transition: color 0.2s;
}

.lock-footer a:hover {
  color: var(--admin-accent);
}
</style>
