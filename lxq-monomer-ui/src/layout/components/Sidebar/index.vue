<template>
  <div class="sidebar-container" :class="{ 'has-logo': showLogo }">
    <logo v-if="showLogo" :collapse="isCollapse" />
    <el-scrollbar wrap-class="scrollbar-wrapper">
      <el-menu
        ref="menuRef"
        class="admin-sliding-menu"
        v-sliding-highlight="adminMenuHighlight"
        aria-label="后台侧边导航"
        :default-active="activeMenu"
        :collapse="isCollapse"
        :unique-opened="true"
        :collapse-transition="false"
        mode="vertical"
      >
        <sidebar-item
          v-for="(route, index) in sidebarRouters"
          :key="route.path + index"
          :item="route"
          :base-path="route.path"
        />
      </el-menu>
    </el-scrollbar>
  </div>
</template>

<script setup>
import Logo from './Logo'
import SidebarItem from './SidebarItem'
import useAppStore from '@/store/modules/app'
import useSettingsStore from '@/store/modules/settings'
import usePermissionStore from '@/store/modules/permission'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { adminMenuHighlight } from '../adminMenuHighlight'

const route = useRoute()
const appStore = useAppStore()
const settingsStore = useSettingsStore()
const permissionStore = usePermissionStore()
const emit = defineEmits(['navigate'])

const sidebarRouters = computed(() => permissionStore.sidebarRouters)
const showLogo = computed(() => settingsStore.sidebarLogo)
const isCollapse = computed(() => !appStore.sidebar.opened)
const menuRef = ref(null)
provide('admin-sidebar-menu', { menuRef, isCollapse, navigate: () => emit('navigate') })

const activeMenu = computed(() => {
  const { meta, path } = route
  if (meta.activeMenu) {
    return meta.activeMenu
  }
  return path
})
</script>

<style lang="scss" scoped>
.sidebar-container {
  .el-menu {
    border: none;
    height: 100%;
    width: 100%;
  }

  &#admin-sidebar :deep(a:focus-visible),
  &#admin-sidebar :deep(.el-sub-menu:focus-visible > .el-sub-menu__title) {
    outline: 2px solid var(--admin-accent, var(--portal-accent, currentColor));
    outline-offset: -3px;
    transition-property: none;
  }
}
</style>
