<template>
  <div class="sidebar-logo-container" :class="{ 'collapse': collapse }">
    <transition name="sidebarLogoFade">
      <!-- 点击回门户首页（粉末散去/回流过渡，与门户⇄后台切换一致） -->
      <a v-if="collapse" key="collapse" class="sidebar-logo-link" href="/" @click.prevent="goPortal">
        <AppLogo class="sidebar-logo" />
      </a>
      <a v-else key="expand" class="sidebar-logo-link" href="/" @click.prevent="goPortal">
        <AppLogo class="sidebar-logo" />
        <h1 class="sidebar-title">{{ title }}</h1>
      </a>
    </transition>
  </div>
</template>

<script setup>
import AppLogo from '@/screen/shared/ui/AppLogo.vue'
import { powderRedirect } from '@/screen/shared/utils/logoutPowder'

defineProps({
  collapse: {
    type: Boolean,
    required: true
  }
})

const title = import.meta.env.VITE_APP_TITLE
const router = useRouter()

function goPortal() {
  powderRedirect(() => router.push('/'))
}

</script>

<style lang="scss" scoped>
.sidebarLogoFade-enter-active {
  transition: opacity var(--portal-motion-fast) ease;
}

.sidebarLogoFade-enter,
.sidebarLogoFade-leave-to {
  opacity: 0;
}

.sidebar-logo-container {
  position: relative;
  height: 50px;
  line-height: 50px;
  text-align: center;
  overflow: hidden;

  & .sidebar-logo-link {
    height: 100%;
    width: 100%;

    & .sidebar-logo {
      width: 32px;
      height: 32px;
      vertical-align: middle;
      margin-right: 12px;
    }

    & .sidebar-title {
      display: inline-block;
      margin: 0;
      color: var(--admin-text);
      font-weight: 600;
      line-height: 50px;
      font-size: 14px;
      vertical-align: middle;
    }
  }

  &.collapse {
    .sidebar-logo {
      margin-right: 0px;
    }
  }
}
</style>
