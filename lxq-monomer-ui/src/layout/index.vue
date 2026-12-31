<template>
  <div :class="classObj" class="app-wrapper admin-editorial">
    <AdminWorkspaceNav v-if="workspaceMode" @set-layout="setLayout" />
    <div v-if="!workspaceMode && device === 'mobile' && sidebar.opened" class="drawer-bg" @click="handleClickOutside"/>
    <sidebar v-if="!workspaceMode && !sidebar.hide" ref="sidebarRef" id="admin-sidebar" class="sidebar-container"
             :inert="device === 'mobile' && !sidebar.opened" @keydown.esc="handleClickOutside" @navigate="handleClickOutside" />
    <div :class="{ hasTagsView: needTagsView, sidebarHide: sidebar.hide }" class="main-container" v-admin-table-highlight
         :inert="mobileDirectory || !workspaceMode && device === 'mobile' && sidebar.opened && !sidebar.hide">
      <div :class="{ 'fixed-header': fixedHeader && !workspaceMode, 'workspace-header': workspaceMode }">
        <navbar @setLayout="setLayout" />
        <tags-view v-if="needTagsView" />
      </div>
      <app-main />
      <settings ref="settingRef" />
      <YunduRowPreview v-if="yundu" ref="rowPreview" />
    </div>
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduRowPreview from './components/YunduRowPreview.vue'
import { useWindowSize } from '@vueuse/core'
import AdminWorkspaceNav from './components/AdminWorkspaceNav.vue'
import { useAdminSelectHighlights } from './components/adminSelectHighlight'
import { vAdminTableHighlight } from './components/adminTableHighlight'
import Sidebar from './components/Sidebar/index.vue'
import { AppMain, Navbar, Settings, TagsView } from './components'
import useAppStore from '@/store/modules/app'
import useSettingsStore from '@/store/modules/settings'
import modal from '@/plugins/modal'

const yundu = useYundu()
const rowPreview = ref(null)
provide('yundu-row-preview', rowPreview)
const settingsStore = useSettingsStore()
const mobileDirectory = ref(false)
provide('yundu-mobile-directory', mobileDirectory)
watch(() => settingsStore.navType, () => { mobileDirectory.value = false })
const sidebarRef = ref(null)
const route = useRoute()
const sidebar = computed(() => useAppStore().sidebar)
const device = computed(() => useAppStore().device)
const needTagsView = computed(() => settingsStore.tagsView)
const fixedHeader = computed(() => settingsStore.fixedHeader)
const workspaceMode = computed(() => Number(settingsStore.navType) === 1)
const editorPage = computed(() => route.name === 'GenEdit' || route.path === '/admin/tool/build')
const editorDirectoryOpen = ref(false)
const directoryOpen = computed(() => editorPage.value ? editorDirectoryOpen.value : sidebar.value.opened)
useAdminSelectHighlights()

watch(() => route.path, () => { editorDirectoryOpen.value = false })
provide('admin-workspace-directory', {
  open: directoryOpen,
  toggle() {
    if (editorPage.value) editorDirectoryOpen.value = !editorDirectoryOpen.value
    else useAppStore().toggleSideBar()
  },
})

onBeforeMount(() => {
  document.documentElement.classList.add('admin-editorial-shell')
})
onBeforeUnmount(() => {
  modal.closeAll()
  document.documentElement.classList.remove('admin-editorial-shell', 'admin-workbench-shell')
})

watch(workspaceMode, enabled => document.documentElement.classList.toggle('admin-workbench-shell', enabled), { immediate: true })

const classObj = computed(() => ({
  'admin-workbench': workspaceMode.value,
  'admin-workbench-fixed': workspaceMode.value && fixedHeader.value,
  'admin-workbench-page': workspaceMode.value && route.name !== 'Index',
  hideSidebar: !(workspaceMode.value ? directoryOpen.value : sidebar.value.opened),
  openSidebar: workspaceMode.value ? directoryOpen.value : sidebar.value.opened,
  withoutAnimation: sidebar.value.withoutAnimation,
  mobile: device.value === 'mobile'
}))

const { width } = useWindowSize()
watchEffect(() => {
  if (width.value < (workspaceMode.value ? 768 : 992)) {
    useAppStore().toggleDevice('mobile')
    if (!workspaceMode.value) useAppStore().closeSideBar({ withoutAnimation: true })
  } else {
    useAppStore().toggleDevice('desktop')
  }
})

function handleClickOutside() {
  if (workspaceMode.value || device.value !== 'mobile' || !sidebar.value.opened) return
  useAppStore().closeSideBar({ withoutAnimation: false })
  nextTick(() => document.getElementById('hamburger-container')?.focus({ preventScroll: true }))
}

watch(() => route.fullPath, handleClickOutside)
watch(() => !workspaceMode.value && device.value === 'mobile' && sidebar.value.opened && !sidebar.value.hide, async (opened) => {
  if (!opened) return
  await nextTick()
  sidebarRef.value?.$el.querySelector('.el-menu a, .el-menu .el-sub-menu[tabindex="0"]')?.focus({ preventScroll: true })
})

const settingRef = ref(null)
function setLayout(trigger) {
  settingRef.value.openSetting(trigger)
}
</script>

<style lang="scss" scoped>
@use "@/assets/styles/mixin.scss" as mix;
@use "@/assets/styles/variables.module.scss" as vars;

.app-wrapper {
  @include mix.clearfix;
  position: relative;
  height: 100%;
  width: 100%;

  &.mobile.openSidebar:not(.admin-workbench) {
    position: fixed;
    top: 0;
  }
}

.main-container:has(.fixed-header) {
  height: 100vh;
  overflow: hidden;
}

.drawer-bg {
  background: #000;
  opacity: 0.3;
  width: 100%;
  top: 0;
  height: 100%;
  position: absolute;
  z-index: 999;
}

.fixed-header {
  position: fixed;
  top: 0;
  right: 0;
  z-index: 9;
  width: calc(100% - #{vars.$base-sidebar-width});
  transition: width 0.28s;
}

.hideSidebar .fixed-header {
  width: calc(100% - 54px);
}

.sidebarHide .fixed-header {
  width: 100%;
}

.mobile .fixed-header {
  width: 100%;
}
</style>
