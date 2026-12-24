<template>
  <div class="screen-scope hr-login" data-quiet-motion>
    <header class="hr-login__bar">
      <router-link to="/" class="hr-login__home" aria-label="返回云门户">
        <AppLogo :size="34" alt="" />
        云门户
      </router-link>
      <button type="button" class="hr-login__theme" :aria-label="themeLabel" :title="themeLabel"
              @click="theme.toggleAnimated">
        <AppIcon :name="theme.isInk ? 'moon' : 'sun'" :size="17" />
      </button>
    </header>
    <main>
      <AuthFrame title="登录招聘工作台" description="使用云门户账号管理职位与筛选流程。">
        <LoginForm default-redirect="/hr" editorial />
      </AuthFrame>
    </main>
  </div>
</template>

<script setup>
import AppLogo from '@/screen/shared/ui/AppLogo.vue'
import { computed, onBeforeUnmount, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useThemeStore } from '@/screen/app/store/theme'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AuthFrame from '@/screen/features/user-auth/AuthFrame.vue'
import LoginForm from '@/screen/features/user-auth/LoginForm.vue'

const router = useRouter()
const auth = useAuthStore()
const theme = useThemeStore()
const themeLabel = computed(() => `切换为${theme.nextThemeLabel}主题`)

onMounted(() => {
  document.documentElement.classList.add('hr-editorial')
  if (auth.isLoggedIn) router.replace({ name: 'Workbench' })
})
onBeforeUnmount(() => document.documentElement.classList.remove('hr-editorial'))
</script>

<style scoped>
.hr-login {
  min-height: 100vh;
  background: var(--screen-bg-page);
}

.hr-login__bar {
  display: flex;
  width: min(1160px, calc(100% - 24px));
  height: var(--screen-nav-height);
  margin: 0 auto;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.hr-login__home,
.hr-login__theme {
  min-height: 44px;
  color: var(--screen-text-primary);
  background: var(--screen-bg-card);
  border: 1px solid var(--screen-border-color);
  border-radius: 999px;
}

.hr-login__home {
  display: inline-flex;
  padding: 4px 12px 4px 4px;
  align-items: center;
  gap: 8px;
  font-family: var(--screen-font-numeric);
  font-size: 13px;
  letter-spacing: .11em;
}

.hr-login__theme {
  display: grid;
  place-items: center;
  color: var(--screen-color-accent);
}

.hr-login__theme { width: 44px; }

.hr-login__home:hover,
.hr-login__theme:hover { background: var(--screen-bg-soft); }

@media (prefers-reduced-motion: no-preference) {
  .hr-login__home,
  .hr-login__theme {
    transition: background-color var(--portal-motion-fast, 150ms) ease,
      transform var(--portal-motion-fast, 155ms) var(--portal-motion-ease, var(--screen-ease));
  }

  .hr-login__theme:active { transform: scale(.94); }
}
</style>
