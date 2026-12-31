<template>
  <header class="navbar" :class="[`nav${settings.navType}`, { 'workspace-toolbar': workspaceMode }]">
    <div class="navbar__context">
      <template v-if="workspaceMode && yundu">
        <RouterLink v-if="app.device === 'mobile'" to="/" aria-label="云门户首页">
          <YunduArt mark="cat" class="yd-admin-cat" />
        </RouterLink>
        <el-dropdown trigger="click" placement="bottom-start" @command="$router.push($event)">
          <button type="button" class="yd-admin-spaces" aria-label="切换工作台">
            管理后台 <el-icon><ArrowDown /></el-icon>
          </button>
          <template #dropdown>
            <el-dropdown-menu>
              <el-dropdown-item command="/"><YunduArt mark="cat" class="yd-admin-symbol" />云门户</el-dropdown-item>
              <el-dropdown-item command="/hr"><YunduArt mark="case" class="yd-admin-symbol" />招聘工作台</el-dropdown-item>
              <el-dropdown-item command="/admin/index"><YunduArt mark="hall" class="yd-admin-symbol" />后台概览</el-dropdown-item>
            </el-dropdown-menu>
          </template>
        </el-dropdown>
      </template>
      <RouterLink v-if="workspaceMode && theme.isCloud && !inApp && app.device === 'mobile'" to="/" aria-label="云门户首页">
        <img src="/images/cloud/mark.svg" alt="" width="35" height="35" />
      </RouterLink>
      <button v-if="workspaceMode && !directoryOpen && app.device !== 'mobile'" id="admin-show-directory"
              class="navbar__button navbar__expand" type="button" title="展开侧边导航" aria-label="展开侧边导航"
              aria-controls="admin-workspace-directory" @click="expandDirectory">
        <el-icon aria-hidden="true"><DArrowRight /></el-icon>
      </button>
      <Hamburger v-if="!workspaceMode && !app.sidebar.hide" id="hamburger-container" aria-controls="admin-sidebar"
                 :is-active="app.sidebar.opened" @toggle-click="app.toggleSideBar()" />
      <Logo v-if="settings.navType == 3 && settings.sidebarLogo" :collapse="false" />
      <TopNav v-if="settings.navType == 2" id="topmenu-container" />
      <TopBar v-if="settings.navType == 3" id="topbar-container" />
      <div v-show="route.name === 'Index'" id="admin-overview-heading" class="navbar__overview" />
      <Breadcrumb v-if="workspaceMode && route.name !== 'Index'" id="breadcrumb-container" class="navbar__breadcrumb" />
    </div>

    <div class="right-menu">
      <HeaderSearch id="header-search" />
      <div class="navbar__appearance" role="group" aria-label="外观">
        <div v-if="!theme.isTech" class="navbar__appearance-options"
             v-sliding-highlight="{ items: 'button', selected: 'button[aria-pressed=true]' }">
          <button v-for="mode in appearanceModes" :key="mode.id" class="navbar__button" type="button"
                  :aria-pressed="theme.appearance === mode.id" :aria-label="mode.label" :title="mode.label"
                  @click="theme.setAppearanceAnimated(mode.id, $event)">
            <el-icon aria-hidden="true"><component :is="mode.icon" /></el-icon>
          </button>
        </div>
        <button class="navbar__button navbar__theme" type="button" :aria-label="themeLabel" :title="themeLabel"
                @click="theme.toggleAnimated($event)">
          <el-icon aria-hidden="true"><component :is="themeButtonIcon" /></el-icon>
          <span v-if="theme.isTech">科技</span>
        </button>
      </div>
      <HeaderNotice id="header-notice" />
      <AdminQuickCreate />
      <AdminAccount v-if="!workspaceMode || yundu" @set-layout="emit('setLayout', $event)" />
    </div>
  </header>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import { ArrowDown, Brush, Cloudy, Cpu, DArrowRight, Monitor, Moon, Sunny } from '@element-plus/icons-vue'
import Breadcrumb from '@/components/Breadcrumb'
import Hamburger from '@/components/Hamburger'
import HeaderSearch from '@/components/HeaderSearch'
import useAppStore from '@/store/modules/app'
import useSettingsStore from '@/store/modules/settings'
import { useThemeStore } from '@/screen/app/store/theme'
import { inApp } from '@/screen/shared/native'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import AdminAccount from './AdminAccount.vue'
import AdminQuickCreate from './AdminQuickCreate.vue'
import HeaderNotice from './HeaderNotice'
import Logo from './Sidebar/Logo'
import TopBar from './TopBar'
import TopNav from './TopNav'

const emit = defineEmits(['setLayout'])
const route = useRoute()
const app = useAppStore()
const settings = useSettingsStore()
const theme = useThemeStore()
const yundu = useYundu()
const directory = inject('admin-workspace-directory')
const directoryOpen = directory.open
const workspaceMode = computed(() => Number(settings.navType) === 1)
const themeLabel = computed(() => `切换为${theme.nextThemeLabel}主题`)
const themeButtonIcon = computed(() => ({ cloud: Cloudy, porcelain: Sunny, ink: Cpu, tech: Brush })[theme.theme])
const appearanceModes = [
  { id: 'light', label: '浅色外观', icon: Sunny },
  { id: 'dark', label: '深色外观', icon: Moon },
  { id: 'system', label: '跟随系统外观', icon: Monitor },
]

async function expandDirectory() {
  directory.toggle()
  await nextTick()
  document.querySelector('.workspace-directory__section[data-active="true"] .workspace-directory__close')?.focus()
}
</script>

<style scoped>
.navbar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  height: 50px;
  min-width: 0;
  padding: 0 10px;
  background: var(--navbar-bg);
  border-bottom: 1px solid var(--admin-divider);
}

.navbar.workspace-toolbar {
  height: 76px;
  padding-inline: var(--admin-workspace-gutter);
  background: transparent;
  border: 0;
}

.navbar__context { display: flex; align-items: center; gap: 9px; min-width: 0; flex: 1; }
.navbar__overview { display: flex; align-items: baseline; gap: 9px; min-width: 0; }
.navbar__breadcrumb { min-width: 0; overflow: hidden; white-space: nowrap; }
.navbar__context > #topmenu-container, .navbar__context > #topbar-container { min-width: 0; flex: 1; }
.right-menu { display: flex; align-items: center; gap: 10px; margin-left: auto; flex: none; }
.right-menu :deep(.notice-trigger) { height: 36px; border-radius: 50%; }
.right-menu :deep(.notice-trigger:hover) { background: var(--admin-hover); }

.navbar__appearance {
  display: flex;
  align-items: center;
  gap: 2px;
  padding: 2px;
  border: 1px solid var(--admin-divider);
  border-radius: 999px;
  background: var(--admin-header);
}

.navbar__appearance-options {
  --sliding-highlight-background: var(--admin-hover);
  --sliding-highlight-radius: 999px;
  --sliding-selected-background: var(--admin-surface);
  --sliding-selected-radius: 999px;
  --sliding-selected-shadow: var(--admin-panel-shadow);
  display: flex;
}
.navbar__button {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  gap: 4px;
  min-width: 28px;
  height: 28px;
  padding: 0 5px;
  border: 0;
  border-radius: 999px;
  background: transparent;
  color: var(--admin-muted);
  font-size: 14px;
  cursor: pointer;
}

.navbar__button:hover, .navbar__button[aria-pressed='true'] { background: var(--admin-surface); color: var(--admin-text); }
.navbar__button[aria-pressed='true'] { box-shadow: var(--admin-panel-shadow); }
.navbar__appearance-options[data-sliding-selected] .navbar__button:is(:hover, [aria-pressed='true']) {
  background: transparent;
  box-shadow: none;
}
.navbar__button:focus-visible { outline: 2px solid var(--admin-accent); outline-offset: 1px; }
.navbar__expand { width: 32px; height: 32px; background: var(--admin-header); }
.navbar__theme span { font-size: 12px; padding-right: 3px; }

@media (max-width: 1080px) {
  .workspace-toolbar .right-menu { gap: 6px; }
  .workspace-toolbar :deep(.header-search-shortcut) { display: none; }
  .workspace-toolbar :deep(.overview-time) { display: none; }
}

@media (max-width: 767px) {
  .navbar.workspace-toolbar { height: 58px; }
  .right-menu { gap: 4px; }
  .navbar:not(.workspace-toolbar) .navbar__appearance-options { display: none; }
  .navbar__theme span { display: none; }
  .navbar:not(.workspace-toolbar) :deep(.sidebar-title) { display: none; }
}

@media (max-width: 350px) {
  .navbar__appearance-options { display: none; }
}
</style>
