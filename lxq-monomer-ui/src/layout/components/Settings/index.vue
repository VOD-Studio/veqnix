<template>
  <el-drawer v-model="showSettings" title="布局设置" :withHeader="false" :lock-scroll="false"
             :direction="isMobile ? 'btt' : 'rtl'" :size="isMobile ? 'min(84dvh, 660px)' : '300px'"
             append-to-body class="admin-settings-drawer" @closed="restoreTrigger">
    <div class="setting-drawer-title">
      <h3 class="drawer-title">菜单导航设置</h3>
      <button type="button" class="setting-drawer-close" aria-label="关闭布局设置" @click="showSettings = false">
        <el-icon aria-hidden="true"><Close /></el-icon>
      </button>
    </div>
    <div class="nav-wrap" v-sliding-highlight="{ items: '.item', active: '.item[aria-pressed=true]', pointer: false }">
      <el-tooltip content="左侧菜单" placement="bottom" :teleported="false">
        <button type="button" class="item left" aria-label="左侧菜单" :aria-pressed="navType === 1" @click="handleNavType(1)">
          <b></b><b></b>
        </button>
      </el-tooltip>

      <el-tooltip content="混合菜单" placement="bottom" :teleported="false">
        <button type="button" class="item mix" aria-label="混合菜单" :aria-pressed="navType === 2" @click="handleNavType(2)">
          <b></b><b></b>
        </button>
      </el-tooltip>
      <el-tooltip content="顶部菜单" placement="bottom" :teleported="false">
        <button type="button" class="item top" aria-label="顶部菜单" :aria-pressed="navType === 3" @click="handleNavType(3)">
          <b></b><b></b>
        </button>
      </el-tooltip>
    </div>
    <ThemePreferences />
    <el-divider />

    <h3 class="drawer-title">系统布局配置</h3>

    <div class="drawer-item">
      <span>开启页签</span>
      <span class="comp-style">
        <el-switch v-model="settingsStore.tagsView" class="drawer-switch" />
      </span>
    </div>

    <div class="drawer-item">
      <span>持久化标签页</span>
      <span class="comp-style">
        <el-switch v-model="settingsStore.tagsViewPersist" :disabled="!settingsStore.tagsView" @change="tagsViewPersistChange" class="drawer-switch" />
      </span>
    </div>

    <div class="drawer-item">
      <span>显示页签图标</span>
      <span class="comp-style">
        <el-switch v-model="settingsStore.tagsIcon" :disabled="!settingsStore.tagsView" class="drawer-switch" />
      </span>
    </div>

    <div class="drawer-item">
      <span>标签页样式</span>
      <span class="comp-style">
        <el-radio-group v-model="settingsStore.tagsViewStyle" v-admin-radio-highlight :disabled="!settingsStore.tagsView" size="small">
          <el-radio-button label="card">卡片</el-radio-button>
          <el-radio-button label="chrome">谷歌</el-radio-button>
        </el-radio-group>
      </span>
    </div>

    <div class="drawer-item">
      <span>固定顶部栏</span>
      <span class="comp-style">
        <el-switch v-model="settingsStore.fixedHeader" class="drawer-switch" />
      </span>
    </div>

    <div v-if="navType !== 1" class="drawer-item">
      <span>显示 Logo</span>
      <span class="comp-style">
        <el-switch v-model="settingsStore.sidebarLogo" class="drawer-switch" />
      </span>
    </div>

    <div class="drawer-item">
      <span>动态标题</span>
      <span class="comp-style">
        <el-switch v-model="settingsStore.dynamicTitle" @change="dynamicTitleChange" class="drawer-switch" />
      </span>
    </div>

    <div class="drawer-item">
      <span>底部版权</span>
      <span class="comp-style">
        <el-switch v-model="settingsStore.footerVisible" class="drawer-switch" />
      </span>
    </div>

    <el-divider />

    <el-button type="primary" plain icon="DocumentAdd" @click="saveSetting">保存配置</el-button>
    <el-button plain icon="Refresh" @click="resetSetting">重置配置</el-button>
  </el-drawer>

</template>

<script setup>
import useAppStore from '@/store/modules/app'
import useSettingsStore from '@/store/modules/settings'
import usePermissionStore from '@/store/modules/permission'
import ThemePreferences from '@/screen/shared/ui/ThemePreferences.vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { vAdminRadioHighlight } from '../adminRadioHighlight'

const { proxy } = getCurrentInstance()
const appStore = useAppStore()
const settingsStore = useSettingsStore()
const permissionStore = usePermissionStore()
const showSettings = ref(false)
const isMobile = computed(() => appStore.device === 'mobile')
let settingsTrigger
const navType = ref(Number(settingsStore.navType))
const tagsViewPersist = ref(settingsStore.tagsViewPersist)
const storeSettings = computed(() => settingsStore)

/** 是否需要dynamicTitle */
function dynamicTitleChange() {
  useSettingsStore().setTitle(useSettingsStore().title)
}

function tagsViewPersistChange(val) {
  settingsStore.tagsViewPersist = val
  tagsViewPersist.value = val
}

function handleNavType(val) {
  settingsStore.navType = val
  navType.value = val
}

/** 菜单导航设置 */
watch(() => navType.value, (val, previous) => {
  if (val === 1) {
    if (previous !== undefined) appStore.sidebar.opened = true
    appStore.toggleSideBarHide(false)
  }
  if (val === 2) {
    appStore.sidebar.opened = !isMobile.value
    appStore.toggleSideBarHide(false)
  }
  if (val === 3) {
    appStore.sidebar.opened = false
    appStore.toggleSideBarHide(true)
  }
  if ([1, 3].includes(val)) {
      permissionStore.setSidebarRouters(permissionStore.defaultRoutes)
  }
  }, { immediate: true }
)

function saveSetting() {
  const closeLoading = proxy.$modal.loading("正在保存到本地，请稍候...")
  if (!tagsViewPersist.value) {
    proxy.$cache.local.remove('tags-view-visited')
  }
  let layoutSetting = {
    "navType": storeSettings.value.navType,
    "tagsView": storeSettings.value.tagsView,
    "tagsIcon": storeSettings.value.tagsIcon,
    "tagsViewStyle": storeSettings.value.tagsViewStyle,
    "tagsViewPersist": storeSettings.value.tagsViewPersist,
    "fixedHeader": storeSettings.value.fixedHeader,
    "sidebarLogo": storeSettings.value.sidebarLogo,
    "dynamicTitle": storeSettings.value.dynamicTitle,
    "footerVisible": storeSettings.value.footerVisible
  }
  localStorage.setItem("layout-setting", JSON.stringify(layoutSetting))
  setTimeout(closeLoading, 1000)
}

function resetSetting() {
  proxy.$cache.local.remove('tags-view-visited')
  proxy.$modal.loading("正在清除设置缓存并刷新，请稍候...")
  localStorage.removeItem("layout-setting")
  setTimeout("window.location.reload()", 1000)
}

function openSetting(trigger) {
  settingsTrigger = trigger
  showSettings.value = true
}

function restoreTrigger() {
  const trigger = settingsTrigger?.isConnected ? settingsTrigger : document.querySelector('.admin-account__button')
  trigger?.focus({ preventScroll: true })
  settingsTrigger = null
}

defineExpose({
  openSetting
})
</script>

<style lang='scss' scoped>
.setting-drawer-title {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 12px;
  color: var(--el-text-color-primary, rgba(0, 0, 0, 0.85));
  line-height: 22px;
  font-weight: bold;

  .drawer-title {
    font-size: 14px;
  }
}

.setting-drawer-close {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  border: 0;
  border-radius: 4px;
  color: var(--admin-text);
  background: transparent;
  cursor: pointer;

  &:hover { background: var(--admin-hover); }
}

.drawer-item {
  color: var(--el-text-color-regular, rgba(0, 0, 0, 0.65));
  padding: 12px 0;
  font-size: 14px;

  .comp-style {
    float: right;
    margin: -3px 8px 0px 0px;
  }
}

// 导航模式
.nav-wrap {
  --sliding-highlight-background: transparent;
  --sliding-highlight-radius: 4px;
  --sliding-highlight-shadow: 0 0 0 2px var(--admin-accent);
  display: flex;
  justify-content: flex-start;
  align-items: center;
  margin-top: 10px;
  margin-bottom: 20px;

  .item {
    position: relative;
    margin-right: 16px;
    cursor: pointer;
    width: 56px;
    height: 48px;
    border-radius: 4px;
    padding: 0;
    text-align: start;
    background: var(--admin-bg);
    border: 2px solid transparent;

    &:focus-visible { outline: 2px solid var(--admin-accent); outline-offset: 2px; }
  }

  &:not([data-sliding-highlight]) .item[aria-pressed='true'] { border-color: var(--admin-accent); }

  .left {
    b:first-child {
      display: block;
      height: 30%;
      background: var(--admin-surface);
    }
    b:last-child {
      width: 30%;
      background: var(--admin-selected);
      position: absolute;
      height: 100%;
      top: 0;
      border-radius: 4px 0 0 4px;
    }
  }
  .mix {
    b:first-child {
      border-radius: 4px 4px 0 0;
      display: block;
      height: 30%;
      background: var(--admin-selected);
    }
    b:last-child {
      width: 30%;
      background: var(--admin-selected);
      position: absolute;
      height: 70%;
      border-radius: 0 0 0 4px;
    }
  }
  .top {
    b:first-child {
      display: block;
      height: 30%;
      background: var(--admin-selected);
      border-radius: 4px 4px 0 0;
    }
  }
}
</style>
