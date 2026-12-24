<template>
  <el-menu class="topbar-menu admin-sliding-menu" :ellipsis="false" :default-active="activeMenu" mode="horizontal"
           v-sliding-highlight="adminMenuHighlight">
    <sidebar-item :key="route.path + index" v-for="(route, index) in topMenus" :item="route" :base-path="route.path" />

    <el-sub-menu index="more" class="el-sub-menu__hide-arrow" v-if="moreRoutes.length > 0">
      <template #title>
        <span>更多菜单</span>
      </template>
      <sidebar-item :key="route.path + index" v-for="(route, index) in moreRoutes" :item="route" :base-path="route.path" />
    </el-sub-menu>
  </el-menu>
</template>

<script setup>
import SidebarItem from '../Sidebar/SidebarItem'
import usePermissionStore from '@/store/modules/permission'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { adminMenuHighlight } from '../adminMenuHighlight'

const route = useRoute()
const permissionStore = usePermissionStore()

const activeMenu = computed(() => {
  const { meta, path } = route
  if (meta.activeMenu) {
    return meta.activeMenu
  }
  return path
})

const visibleNumber = ref(5)
const topMenus = computed(() => {
  return permissionStore.sidebarRouters.filter((f) => !f.hidden).slice(0, visibleNumber.value)
})
const moreRoutes = computed(() => {
  return permissionStore.sidebarRouters.filter((f) => !f.hidden).slice(visibleNumber.value)
})
function setVisibleNumber() {
  const width = document.body.getBoundingClientRect().width
  visibleNumber.value = width <= 600 ? 0 : Math.max(1, Math.floor(width / 255))
}

onMounted(() => {
  window.addEventListener('resize', setVisibleNumber)
})
onBeforeUnmount(() => {
  window.removeEventListener('resize', setVisibleNumber)
})

onMounted(() => {
  setVisibleNumber()
})
</script>

<style lang="scss">
.topbar-menu.el-menu--horizontal {
  --el-menu-horizontal-height: 49px;
  border-bottom: 0;
}

.topbar-menu.el-menu--horizontal > .el-menu-item,
.topbar-menu.el-menu--horizontal > .el-sub-menu > .el-sub-menu__title {
  padding-inline: 12px;
}

/* topbar more arrow */
.topbar-menu .el-sub-menu .el-sub-menu__icon-arrow {
  position: static;
  margin-left: 8px;
  margin-top: 0px;
  display: block;
}
</style>
