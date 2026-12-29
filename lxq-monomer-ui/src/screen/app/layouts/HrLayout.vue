<template>
  <div class="screen-scope hr-theme hr-layout" data-quiet-motion>
    <header class="hr-layout__topbar">
      <div ref="topbar" class="hr-layout__topbar-inner">
        <div class="hr-layout__workspace" ref="switcherRef">
          <router-link to="/hr" class="hr-layout__brand" aria-label="返回工作台">
            <img v-if="cloudWeb" src="/images/cloud/mark.svg" width="34" height="34" alt="" />
            <AppLogo v-else :size="34" alt="" />
          </router-link>
          <button
            ref="switcherButton"
            type="button"
            class="hr-layout__switcher-btn"
            aria-label="切换工作空间"
            :aria-expanded="switcherOpen"
            aria-controls="hr-workspaces"
            @click="toggleSwitcher"
          >
            <span class="hr-layout__workspace-name">招聘工作台</span>
            <AppIcon name="arrow-right" :size="10" class="hr-layout__switcher-arrow" />
          </button>

          <div v-if="switcherOpen" id="hr-workspaces" class="hr-layout__switcher-menu"
               v-sliding-highlight="{ items: '.hr-layout__switcher-item' }">
            <div class="hr-layout__switcher-label">工作空间</div>
            <router-link to="/" class="hr-layout__switcher-item" @click="switcherOpen = false">
              <AppIcon name="home" :size="14" />
              <span>云门户</span>
            </router-link>
            <router-link to="/hr" class="hr-layout__switcher-item is-active" @click="switcherOpen = false">
              <AppIcon name="users" :size="14" />
              <span>招聘工作台</span>
              <span class="hr-layout__current-tag">当前</span>
            </router-link>
            <a href="/admin" class="hr-layout__switcher-item" @click.prevent="goAdmin('switcher')">
              <AppIcon name="chart" :size="14" />
              <span>平台管理后台</span>
            </a>
          </div>
        </div>

        <nav class="hr-layout__nav" aria-label="工作台导航">
          <router-link v-if="cloudWeb" to="/" class="hr-cloud-brand">
            <img src="/images/cloud/mark.svg" width="42" height="42" alt="" />云门户
          </router-link>
          <div class="hr-layout__segmented"
               v-sliding-highlight="{ items: '.hr-layout__nav-item', selected: '[aria-current=page]' }">
            <router-link
              v-for="item in menus"
              :key="item.path"
              :to="item.path"
              class="hr-layout__nav-item"
              :class="{ 'is-active': isActive(item) }"
              :aria-current="isActive(item) ? 'page' : undefined"
            >
              <AppIcon v-if="cloudWeb" :name="item.icon" :size="20" />
              {{ item.title }}
            </router-link>
          </div>
          <div v-if="cloudWeb" class="hr-cloud-links">
            <router-link to="/"><AppIcon name="arrow-left" :size="19" />返回门户</router-link>
            <a href="/admin" @click.prevent="goAdmin('user')"><AppIcon name="dashboard" :size="19" />管理后台</a>
          </div>
        </nav>

        <div class="hr-layout__actions">
          <button ref="searchToggle" type="button" class="hr-layout__search-toggle" aria-label="候选人搜索"
                  :aria-expanded="searchOpen" aria-controls="hr-candidate-search" @click="toggleSearch">
            <AppIcon :name="searchOpen ? 'close' : 'search'" :size="18" />
          </button>
          <form id="hr-candidate-search" class="hr-layout__search" :class="{ 'is-open': searchOpen }"
                data-search-field role="search" @submit.prevent="onSearch">
            <input
              ref="searchInput"
              v-model.trim="keyword"
              class="hr-layout__search-input"
              type="search"
              placeholder="搜索候选人"
              aria-label="搜索候选人"
            />
            <kbd class="hr-layout__search-kbd" aria-hidden="true">Ctrl K</kbd>
            <button type="submit" aria-label="提交搜索">
              <AppIcon name="search" :size="17" />
            </button>
          </form>

          <button type="button" class="hr-layout__theme" :aria-label="themeLabel" :title="themeLabel"
                  @click="theme.toggleAnimated">
            <AppIcon :name="cloudWeb ? 'palette' : theme.isInk ? 'moon' : 'sun'" :size="17" />
          </button>

          <div class="hr-layout__user" ref="userMenuRef">
            <button ref="userMenuButton" type="button" class="hr-layout__user-btn" aria-label="用户菜单"
                    :aria-expanded="userMenuOpen" aria-controls="hr-user-menu" @click="toggleUserMenu">
              <AppAvatar :name="auth.displayName" :src="auth.userInfo?.avatar || ''" :size="30" />
            </button>
            <div v-if="userMenuOpen" id="hr-user-menu" class="hr-layout__user-menu"
                 v-sliding-highlight="{ items: '.hr-layout__user-item' }">
              <p class="hr-layout__user-name">{{ auth.displayName || '面试官' }}</p>
              <div class="hr-layout__menu-divider"></div>
              <router-link to="/" class="hr-layout__user-item" @click="userMenuOpen = false">
                <AppIcon name="home" :size="14" /> 返回门户首页
              </router-link>
              <a href="/admin" class="hr-layout__user-item" @click.prevent="goAdmin('user')">
                <AppIcon name="chart" :size="14" /> 平台管理后台
              </a>
              <div class="hr-layout__menu-divider"></div>
              <button class="hr-layout__user-item is-danger" @click="requestLogout">
                <AppIcon name="logout" :size="14" /> 退出登录
              </button>
            </div>
          </div>
        </div>
      </div>

      <!-- 无 HR 人事角色通知横条 (紧凑 32px) -->
      <div v-if="!auth.isHrOperable" class="hr-readonly-bar" role="status">
        <AppIcon name="info" :size="14" />
        <span>当前账号为只读权限。编辑需要人事权限。</span>
      </div>
    </header>

    <main class="hr-layout__main">
      <router-view />
    </main>

    <AppConfirm :state="confirmState" @settle="settle" />
  </div>
</template>

<script setup>
import AppLogo from '@/screen/shared/ui/AppLogo.vue'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useThemeStore } from '@/screen/app/store/theme'
import { inApp } from '@/screen/shared/native'
import { logout } from '@/screen/entities/auth/api'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import '@/screen/app/styles/hr-theme.css'

const menus = [
  { path: '/hr', title: '工作台', icon: 'grid' },
  { path: '/hr/candidates', title: '候选人', icon: 'users' },
  { path: '/hr/positions', title: '职位管理', icon: 'briefcase' },
  { path: '/hr/rules', title: '筛选规则', icon: 'clipboard' }
]

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const theme = useThemeStore()
const cloudWeb = computed(() => !inApp && theme.isCloud)
const themeLabel = computed(() => `切换为${theme.nextThemeLabel}主题`)

const keyword = ref('')
const topbar = ref(null)
const searchInput = ref(null)
const searchToggle = ref(null)
const searchOpen = ref(false)
const switcherRef = ref(null)
const switcherButton = ref(null)
const userMenuRef = ref(null)
const userMenuButton = ref(null)
const switcherOpen = ref(false)
const userMenuOpen = ref(false)

watch([() => route.name, () => route.query.kw], ([name, value]) => {
  if (name === 'CandidateManage') keyword.value = typeof value === 'string' ? value : ''
}, { immediate: true })

function isActive(item) {
  if (item.path === '/hr') return route.path === '/hr'
  if (item.path === '/hr/candidates') return route.path.startsWith('/hr/candidates') || route.path.startsWith('/hr/flow/')
  return route.path === item.path || route.path.startsWith(item.path + '/')
}

function onSearch() {
  if (searchOpen.value) searchToggle.value?.focus()
  searchOpen.value = false
  const { status, position, grade } = route.name === 'CandidateManage' ? route.query : {}
  router.push({ name: 'CandidateManage', query: { kw: keyword.value || undefined, status, position, grade } })
}

async function focusSearch() {
  if (getComputedStyle(searchToggle.value).display !== 'none') searchOpen.value = true
  switcherOpen.value = false
  userMenuOpen.value = false
  await nextTick()
  searchInput.value?.focus()
}

function toggleSearch() {
  if (searchOpen.value) searchOpen.value = false
  else focusSearch()
}

function toggleSwitcher() {
  switcherOpen.value = !switcherOpen.value
  userMenuOpen.value = false
  searchOpen.value = false
}

function toggleUserMenu() {
  userMenuOpen.value = !userMenuOpen.value
  switcherOpen.value = false
  searchOpen.value = false
}

function onGlobalKeydown(event) {
  if (event.defaultPrevented || event.isComposing) return
  if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === 'k') {
    event.preventDefault()
    focusSearch()
  } else if (event.key === 'Escape' && topbar.value?.contains(document.activeElement)) {
    if (switcherOpen.value) switcherButton.value?.focus()
    if (userMenuOpen.value) userMenuButton.value?.focus()
    if (searchOpen.value) searchToggle.value?.focus()
    switcherOpen.value = false
    userMenuOpen.value = false
    searchOpen.value = false
  }
}

function onClickOutside(e) {
  if (userMenuRef.value && !userMenuRef.value.contains(e.target)) {
    userMenuOpen.value = false
  }
  if (switcherRef.value && !switcherRef.value.contains(e.target)) {
    switcherOpen.value = false
  }
  if (!topbar.value?.contains(e.target)) searchOpen.value = false
}

watch(() => route.fullPath, () => {
  searchOpen.value = false
  switcherOpen.value = false
  userMenuOpen.value = false
})

function goAdmin(from) {
  if (from === 'switcher') switcherOpen.value = false
  if (from === 'user') userMenuOpen.value = false
  router.push('/admin')
}

async function onLogout() {
  userMenuOpen.value = false
  try { await logout() } catch { /* 服务端失败不阻塞本地退出 */ }
  auth.logout()
  await router.push({ name: 'HrLogin' })
}

const { confirmState, confirm, settle } = useConfirm()

async function requestLogout() {
  userMenuOpen.value = false
  if (await confirm({ title: '退出登录', message: '确定退出招聘工作台吗？', danger: true, confirmText: '退出' })) {
    onLogout()
  }
}

onMounted(() => {
  document.documentElement.classList.add('hr-editorial')
  document.addEventListener('keydown', onGlobalKeydown)
  document.addEventListener('click', onClickOutside)
})

onBeforeUnmount(() => {
  document.documentElement.classList.remove('hr-editorial')
  document.removeEventListener('keydown', onGlobalKeydown)
  document.removeEventListener('click', onClickOutside)
})
</script>

<style scoped>
.hr-layout {
  min-height: 100vh;
  display: flex;
  flex-direction: column;
  background: var(--screen-bg-page);
}

.hr-layout__topbar {
  font-family: var(--screen-font-sans);
  position: sticky;
  top: 0;
  z-index: 100;
  background: var(--screen-bg-header);
}

.hr-layout__topbar-inner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  width: min(100% - 24px, 1160px);
  height: var(--screen-nav-height);
  margin: 0 auto;
}

/* ================= 空间切换器 ================= */
.hr-layout__workspace {
  position: relative;
  display: flex;
  align-items: center;
  gap: 3px;
  width: max-content;
  max-width: 100%;
  padding: 3px 4px;
  background: var(--screen-bg-card);
  border: 1px solid var(--screen-border-color);
  border-radius: 999px;
  flex-shrink: 0;
}

.hr-layout__brand {
  display: grid;
  width: 34px;
  height: 34px;
  flex: 0 0 auto;
  place-items: center;
}

.hr-layout__switcher-btn {
  display: inline-flex;
  min-height: 38px;
  align-items: center;
  gap: 5px;
  padding: 2px 9px;
  color: var(--screen-text-primary);
  background: transparent;
  border: 1px solid transparent;
  border-radius: 999px;
  cursor: pointer;
  transition: background var(--screen-transition-fast), border-color var(--screen-transition-fast);
}

.hr-layout__switcher-btn:hover {
  background: var(--screen-bg-soft);
  border-color: var(--screen-border-color);
}

.hr-layout__workspace-name {
  font-size: 14px;
  font-weight: 650;
  white-space: nowrap;
}

.hr-layout__switcher-arrow {
  color: var(--screen-text-muted);
  transform: rotate(90deg);
}

.hr-layout__switcher-menu {
  position: absolute;
  top: calc(100% + 8px);
  left: 0;
  width: 200px;
  padding: 6px;
  background: var(--screen-bg-card);
  border: 1px solid var(--screen-border-color);
  border-radius: var(--screen-radius-md);
  box-shadow: var(--screen-shadow-elevated);
  z-index: 110;
}

.hr-layout__switcher-label {
  padding: 6px 8px 4px;
  color: var(--screen-text-muted);
  font-size: 11px;
  font-weight: 600;
}

.hr-layout__switcher-item {
  display: flex;
  min-height: 44px;
  align-items: center;
  gap: 8px;
  padding: 8px 10px;
  color: var(--screen-text-regular);
  border-radius: var(--screen-radius-xs);
  font-size: 13px;
  transition: background var(--screen-transition-fast), color var(--screen-transition-fast);
}

.hr-layout__switcher-menu,
.hr-layout__user-menu {
  --sliding-highlight-background: var(--screen-bg-soft);
  --sliding-highlight-radius: var(--screen-radius-xs);
}

.hr-layout__switcher-item:hover {
  color: var(--screen-text-primary);
}

.hr-layout__switcher-item.is-active {
  color: var(--screen-color-primary);
  background: var(--screen-color-primary-soft);
  font-weight: 600;
}

.hr-layout__current-tag {
  margin-left: auto;
  font-size: 10px;
  color: var(--screen-color-primary);
}

.hr-layout__nav {
  display: flex;
  align-items: center;
}

.hr-layout__segmented {
  --sliding-highlight-background: var(--screen-bg-hover);
  --sliding-highlight-radius: 999px;
  --sliding-selected-background: var(--screen-bg-card);
  --sliding-selected-radius: var(--sliding-highlight-radius);
  --sliding-selected-shadow: inset 0 -1px color-mix(in srgb, var(--screen-color-accent) 65%, transparent), var(--screen-shadow-subtle);
  display: inline-flex;
  align-items: center;
  padding: 3px;
  background: var(--screen-bg-soft);
  border: 1px solid var(--screen-border-color);
  border-radius: 999px;
}

.hr-layout__nav-item {
  position: relative;
  display: inline-flex;
  min-height: 38px;
  align-items: center;
  justify-content: center;
  padding: 5px clamp(8px, 1.3vw, 14px);
  color: var(--screen-text-secondary);
  border-radius: 999px;
  font-size: 13px;
  font-weight: 500;
  white-space: nowrap;
  transition: color var(--screen-transition-fast), background var(--screen-transition-fast);
}

.hr-layout__nav-item:hover {
  color: var(--screen-text-primary);
}

.hr-layout__nav-item.is-active {
  color: var(--screen-text-primary);
  font-weight: 600;
}

.hr-layout__segmented:not([data-sliding-highlight]) .hr-layout__nav-item.is-active {
  background: var(--sliding-selected-background);
  box-shadow: var(--sliding-selected-shadow);
}

/* ================= 右侧动作栏 ================= */
.hr-layout__actions {
  display: flex;
  align-items: center;
  gap: 2px;
  padding: 2px;
  background: var(--screen-bg-card);
  border: 1px solid var(--screen-border-color);
  border-radius: 999px;
}

.hr-layout__search {
  position: relative;
  display: flex;
  align-items: center;
  gap: 8px;
  width: clamp(126px, 16vw, 184px);
  min-height: 39px;
  padding: 0 7px 0 11px;
  background: var(--screen-bg-soft);
  border: 1px solid var(--screen-border-color);
  border-radius: 999px;
  transition: border-color var(--screen-transition-fast), background var(--screen-transition-fast);
}

.hr-layout__search:focus-within {
  background: var(--screen-bg-card);
  border-color: var(--screen-border-focus);
  box-shadow: 0 0 0 2px var(--screen-color-primary-soft);
}

.hr-layout__search-toggle {
  display: none;
}

.hr-layout__search button {
  display: inline-grid;
  place-items: center;
  min-width: 30px;
  min-height: 32px;
  padding: 0;
  color: var(--screen-text-secondary);
}

.hr-layout__search-input {
  flex: 1;
  min-width: 0;
  border: none;
  background: transparent;
  font-size: 12px;
  color: var(--screen-text-primary);
  outline: none;
}

.hr-layout__search-kbd {
  padding: 2px 5px;
  color: var(--screen-text-muted);
  background: var(--screen-bg-card);
  border: 1px solid var(--screen-border-color);
  border-radius: 4px;
  font-size: 10px;
}

.hr-layout__user {
  position: relative;
}

.hr-layout__user-btn {
  display: flex;
  align-items: center;
  justify-content: center;
  min-width: 44px;
  min-height: 44px;
  padding: 2px;
  background: transparent;
  border: 1px solid transparent;
  border-radius: var(--screen-radius-pill);
  cursor: pointer;
}

.hr-layout__theme {
  display: grid;
  width: 44px;
  height: 44px;
  place-items: center;
  color: var(--screen-color-accent);
  border-radius: 50%;
}

.hr-layout__theme:hover,
.hr-layout__user-btn:hover {
  background: var(--screen-bg-soft);
}

.hr-layout__user-menu {
  position: absolute;
  right: 0;
  top: calc(100% + 8px);
  width: 180px;
  padding: 6px;
  background: var(--screen-bg-card);
  border: 1px solid var(--screen-border-color);
  border-radius: var(--screen-radius-md);
  box-shadow: var(--screen-shadow-elevated);
  z-index: 110;
}

.hr-layout__user-name {
  padding: 8px 10px 4px;
  font-size: 13px;
  font-weight: 700;
  color: var(--screen-text-primary);
}

.hr-layout__menu-divider {
  height: 1px;
  margin: 4px 0;
  background: var(--screen-border-color-light);
}

.hr-layout__user-item {
  display: flex;
  min-height: 44px;
  align-items: center;
  gap: 8px;
  width: 100%;
  padding: 7px 10px;
  color: var(--screen-text-regular);
  border: 0;
  border-radius: var(--screen-radius-xs);
  background: transparent;
  font-size: 13px;
  text-align: left;
  cursor: pointer;
  transition: background var(--screen-transition-fast);
}

.hr-layout__user-item:hover {
  color: var(--screen-text-primary);
}

.hr-layout__user-item.is-danger,
.hr-layout__user-item.is-danger:hover {
  color: var(--screen-color-danger);
}

/* 只读警告条 (紧凑 30px) */
.hr-readonly-bar {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  min-height: 30px;
  padding: 5px 16px;
  background: var(--screen-color-warning-soft);
  border-block: 1px solid var(--screen-border-hairline);
  color: var(--screen-color-warning);
  font-size: 12px;
}

.hr-layout__main {
  flex: 1;
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .hr-layout__topbar {
  background-image: var(--portal-paper-texture, none);
}

html:not([data-portal-theme='tech']) .hr-layout__nav-item.is-active {
  color: var(--screen-color-accent);
}

html[data-portal-theme='tech'] .hr-layout__topbar::after {
  position: absolute;
  inset: auto 0 0;
  height: 1px;
  background: linear-gradient(90deg, transparent, var(--screen-border-hairline) 22%, color-mix(in srgb, var(--screen-color-accent) 55%, transparent) 50%, var(--screen-border-hairline) 78%, transparent);
  content: '';
  pointer-events: none;
}

.hr-layout__topbar::before {
  position: absolute;
  inset: auto 0 0;
  z-index: 1;
  height: 2px;
  background: linear-gradient(90deg, transparent 12%, var(--screen-color-accent) 48%, transparent 87%);
  opacity: 0;
  pointer-events: none;
  content: '';
}

html[data-portal-theme='tech'] .hr-layout__segmented {
  --sliding-highlight-radius: 8px;
  --sliding-selected-background: var(--screen-color-accent-soft);
  --sliding-selected-shadow: inset 0 -2px var(--screen-color-accent);
  border-radius: 12px;
}

html[data-portal-theme='tech'] .hr-layout__nav-item {
  border-radius: 8px;
}

html[data-portal-theme='tech'] .hr-layout__search:focus-within {
  box-shadow: inset 0 0 0 1px var(--screen-color-accent-soft), 0 0 0 2px var(--screen-focus-ring);
}

@media (prefers-reduced-motion: no-preference) {
  html:not([data-ambient-paused], [data-ambient-inactive]) .hr-layout__topbar::before {
    animation: hr-toolbar-wake 1.65s var(--screen-ease) 180ms;
  }

  .hr-layout__switcher-menu,
  .hr-layout__user-menu {
    animation: hr-menu-in var(--portal-motion-fast, 185ms) var(--portal-motion-ease, var(--screen-ease)) both;
  }

  .hr-layout__theme,
  .hr-layout__user-btn,
  .hr-layout__search-toggle {
    transition: background-color var(--portal-motion-fast, 150ms) ease,
      border-color var(--portal-motion-fast, 150ms) ease,
      transform var(--portal-motion-fast, 155ms) var(--portal-motion-ease, var(--screen-ease));
  }

  .hr-layout__theme:active,
  .hr-layout__user-btn:active,
  .hr-layout__search-toggle:active { transform: scale(.94); }

}

@keyframes hr-menu-in {
  from { opacity: 0; transform: translateY(-5px); }
  to { opacity: 1; transform: translateY(0); }
}

@keyframes hr-toolbar-wake {
  0% { opacity: 0; clip-path: inset(0 68% 0 0); }
  38% { opacity: .63; }
  100% { opacity: 0; clip-path: inset(0 0 0 64%); }
}

@media (max-width: 900px) {
  .hr-layout__search-kbd {
    display: none;
  }
}

@media (max-width: 760px) {
  .hr-layout__topbar-inner {
    display: grid;
    grid-template-columns: minmax(0, 1fr) auto auto auto;
    grid-template-areas: 'workspace toggle theme user' 'nav nav nav nav' 'search search search search';
    align-content: start;
    width: calc(100% - 24px);
    height: auto;
    padding-top: 6px;
    padding-bottom: 6px;
    column-gap: 4px;
    row-gap: 5px;
  }

  .hr-layout__workspace { grid-area: workspace; }
  .hr-layout__actions { display: contents; }
  .hr-layout__user { grid-area: user; }
  .hr-layout__theme { grid-area: theme; }

  .hr-layout__search-toggle,
  .hr-layout__theme,
  .hr-layout__user-btn {
    background: var(--screen-bg-card);
    border: 1px solid var(--screen-border-color);
    border-radius: 50%;
  }

  .hr-layout__switcher-btn {
    min-height: 36px;
  }

  .hr-layout__nav {
    grid-area: nav;
  }

  .hr-layout__segmented {
    display: flex;
    width: 100%;
  }

  .hr-layout__nav-item {
    flex: 1;
    min-height: 40px;
    padding-inline: 3px;
  }

  .hr-layout__search-toggle {
    grid-area: toggle;
    display: grid;
    place-items: center;
    width: 44px;
    height: 44px;
    color: var(--screen-text-primary);
  }

  .hr-layout__search-toggle[aria-expanded='true'] {
    background: var(--screen-bg-soft);
  }

  .hr-layout__search {
    grid-area: search;
    display: none;
    width: 100%;
    min-height: 44px;
  }

  .hr-layout__search.is-open {
    display: flex;
  }

  .hr-layout__search button {
    min-width: 44px;
    min-height: 44px;
  }

  .hr-layout__search-input {
    font-size: 16px;
  }
}

@media (max-width: 760px) and (prefers-reduced-motion: no-preference) {
  .hr-layout__search.is-open { animation: hr-menu-in 150ms var(--screen-ease) both; }
}
</style>
