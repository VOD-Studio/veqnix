<template>
  <template v-if="mobileInk">
    <nav ref="dock" class="yd-admin-dock" aria-label="移动工作台" :inert="mobileOpen">
      <RouterLink to="/"><el-icon><House /></el-icon>首页</RouterLink>
      <button ref="sectionButton" type="button" aria-controls="admin-workspace-directory" :aria-expanded="mobileOpen" @click="openMobile">
        <el-icon><Menu /></el-icon>分区
      </button>
      <RouterLink to="/admin/index"><YunduArt mark="hall" class="yd-admin-symbol" />概览</RouterLink>
      <button type="button" @click="openCommand"><el-icon><Search /></el-icon>查找</button>
      <button type="button" @click="openAccount"><YunduAvatar :src="user.avatar" :size="24" :name="user.nickName || user.name" />我的</button>
    </nav>
    <button v-if="mobileOpen" type="button" class="yd-admin-scrim" aria-label="关闭分区" @click="closeMobile" />
  </template>
  <div ref="workspace" class="workspace-nav" :class="{ 'yd-admin-open': mobileInk && mobileOpen }"
       :inert="mobileInk && !mobileOpen" @pointerenter="cancelClose" @pointerleave="scheduleClose"
       @keydown.esc="dismiss($event)">
    <nav class="workspace-rail" aria-label="后台分区">
      <RouterLink v-if="yundu" class="yd-admin-brand" to="/" aria-label="云门户首页"><YunduArt mark="cat" /></RouterLink>
      <AdminAccount v-else rail @set-layout="emit('setLayout', $event)" />
      <div class="workspace-rail__links"
           v-sliding-highlight="{
             items: '.workspace-rail__item',
             active: '.workspace-rail__item.is-highlighted:not(.is-current)',
             selected: '.workspace-rail__item.is-current',
           }">
        <span class="workspace-rail__divider" aria-hidden="true"></span>
        <RouterLink class="workspace-rail__item" to="/admin/index" title="概览" aria-label="概览"
                    :class="{ 'is-current': route.name === 'Index', 'is-highlighted': route.name === 'Index' && !highlightedGroup }"
                    @click="navigateToOverview">
          <template v-if="yundu"><YunduArt mark="hall" /><span>概览</span></template>
          <el-icon v-else aria-hidden="true"><Grid /></el-icon>
        </RouterLink>
        <button v-for="group in groups" :key="group.id" :ref="element => setRailButton(group.id, element)"
                type="button" class="workspace-rail__item"
                :class="{ 'is-current': currentGroup === group, 'is-highlighted': highlightedGroup === group }"
                :title="group.title" :aria-label="group.title" :aria-expanded="panelVisible && visibleGroup === group"
                aria-controls="admin-workspace-directory" @pointerenter="preview(group, $event)" @click="select(group, $event)">
          <template v-if="yundu"><YunduArt :mark="area(group).mark" /><span>{{ area(group).text }}</span></template>
          <el-icon v-else-if="group.icon" aria-hidden="true"><component :is="group.icon" /></el-icon>
          <svg-icon v-else :icon-class="group.routeIcon || 'menu'" aria-hidden="true" />
        </button>
      </div>
      <RouterLink v-if="yundu" to="/admin/user/profile" class="yd-admin-profile" aria-label="后台个人中心" @click="dismiss()">
        <YunduAvatar :src="user.avatar" :name="user.nickName || user.name" :size="36" />
      </RouterLink>
    </nav>

    <div id="admin-workspace-directory" v-show="panelVisible" class="workspace-directory"
         :class="{ 'is-floating': !docked }">
      <section v-for="group in groups" v-show="visibleGroup === group" :key="group.id" class="workspace-directory__section"
               :data-active="visibleGroup === group">
        <RouterLink v-if="yundu" class="yd-admin-title" to="/">云门户</RouterLink>
        <YunduArt v-if="yundu && group === visibleGroup" class="yd-admin-directory-art" :scene="area(group).scene" />
        <RouterLink v-else-if="theme.isCloud && !inApp" class="cloud-admin-brand" to="/">
          <img src="/images/cloud/mark.svg" alt="" width="38" height="38" />云门户
        </RouterLink>
        <header class="workspace-directory__heading">
          <div>
            <h2>{{ group.title }}</h2>
            <p>{{ group.items.length }} 个栏目</p>
          </div>
          <button class="workspace-directory__close" type="button" aria-label="收起侧边导航" title="收起侧边导航"
                  @click="closeDirectory(group)">
            <el-icon aria-hidden="true"><DArrowLeft /></el-icon>
          </button>
        </header>

        <nav class="workspace-directory__list" :aria-label="`${group.title}栏目`"
             v-sliding-highlight="{ items: '.workspace-directory__link', selected: '.workspace-directory__link[aria-current=page]' }">
          <template v-for="item in group.entries" :key="item.path">
            <p v-if="item.heading" class="workspace-directory__label">{{ item.title }}</p>
            <AppLink v-else :to="item.to" class="workspace-directory__link" :class="{ 'is-current': item.path === currentPath }"
                     :aria-current="item.path === currentPath ? 'page' : undefined" @click="rememberItem(item, $event)">
              <svg-icon :icon-class="item.icon || 'list'" aria-hidden="true" />
              <span>{{ item.title }}</span>
              <el-icon v-if="item.external" class="workspace-directory__external" aria-hidden="true"><TopRight /></el-icon>
            </AppLink>
          </template>
        </nav>

        <div class="workspace-directory__quick">
          <small>{{ recentItem ? '最近访问' : '快捷操作' }}</small>
          <AppLink :to="recentItem?.to || '/'" @click="recentItem ? rememberItem(recentItem, $event) : dismiss()">
            <span>{{ recentItem?.title || '打开云门户' }}</span>
            <el-icon aria-hidden="true"><ArrowRight /></el-icon>
          </AppLink>
        </div>
      </section>
    </div>
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import useUserStore from '@/store/modules/user'
import { Search, Menu, House } from '@element-plus/icons-vue'
import { ArrowRight, ChatDotRound, DArrowLeft, FolderOpened, Grid, Monitor, Operation, Setting, TopRight, Tools } from '@element-plus/icons-vue'
import { onClickOutside, useEventListener } from '@vueuse/core'
import useAppStore from '@/store/modules/app'
import usePermissionStore from '@/store/modules/permission'
import { useThemeStore } from '@/screen/app/store/theme'
import { inApp } from '@/screen/shared/native'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { isExternal } from '@/utils/validate'
import AdminAccount from './AdminAccount.vue'
import AppLink from './Sidebar/Link.vue'

const yundu = useYundu()
const user = useUserStore()
const dock = ref(null)
const sectionButton = ref(null)
const mobileOpen = inject('yundu-mobile-directory', ref(false))
const mobileInk = computed(() => yundu.value && app.device === 'mobile')
const areas = {
  system: ['系统', 'scroll', 'bamboo'], monitor: ['监控', 'form', 'waterfall'], tool: ['工具', 'brush', 'books'],
  forum: ['社区', 'book', 'pavilion'], im: ['聊天', 'talk', 'willow'], ai: ['智能', 'fan', 'moon'],
  game: ['游戏', 'game', 'chess'], music: ['音乐', 'music', 'guqin'], email: ['邮件', 'letter', 'crane'],
  resume: ['简历', 'case', 'bridge'], config: ['配置', 'tea', 'river']
}
function area(group) {
  const [text, mark, scene] = areas[group.path.split('/').at(-1)] || [group.title.slice(0, 2), 'hall', 'mountain']
  return { text, mark, scene }
}
function openCommand() { document.querySelector('.workspace-toolbar .header-search-trigger')?.click() }
function openAccount() { document.querySelector('.workspace-toolbar .admin-account__button')?.click() }

async function openMobile() {
  mobileOpen.value = true
  pinned.value = true
  selected.value = currentGroup.value?.id || groups.value[0]?.id || ''
  await nextTick()
  const target = railButtons.get(selected.value) || workspace.value?.querySelector('.workspace-rail__item')
  if (mobileOpen.value) target?.focus({ preventScroll: true })
}
function closeMobile() {
  dismiss()
  nextTick(() => sectionButton.value?.focus())
}

const emit = defineEmits(['setLayout'])
const permission = usePermissionStore()
const theme = useThemeStore()
const app = useAppStore()
const route = useRoute()
const directory = inject('admin-workspace-directory')
const workspace = ref(null)
const selected = ref('')
const previewed = ref('')
const pinned = ref(false)
const recentPaths = ref([])
const railButtons = new Map()
let closeTimer
let focusNextPath

const icons = { system: Operation, monitor: Monitor, forum: FolderOpened, im: ChatDotRound,
  tool: Tools, config: Setting }
// 只展开有多个独立子目录的门户菜单，继承后端可见性、完整路径与查询参数。
const roots = computed(() => permission.defaultRoutes.flatMap(root => {
  if (!yundu.value || root.hidden || !root.path.endsWith('/forum')) return [root]
  const children = root.children || []
  const nested = children.filter(child => !child.hidden && child.children?.length && !isExternal(child.path))
  if (nested.length < 2) return [root]
  return [{ ...root, children: children.filter(child => !nested.includes(child)) },
    ...nested.map(child => ({ ...child, path: [root.path, child.path].join('/').replace(/\/{2,}/g, '/') }))]
}))
const groups = computed(() => roots.value.flatMap((root) => {
  if (root.hidden || root.path === '/admin') return []
  const entries = buildEntries([root], '', false)
  const items = entries.filter(item => !item.heading)
  if (!items.length) return []
  return [{ id: `${root.path}:${root.name ?? items[0].path}`, path: root.path, title: root.meta?.title || items[0].title,
    icon: icons[root.path.split('/').at(-1)], routeIcon: root.meta?.icon || items[0].icon, entries, items }]
}))

const currentPath = computed(() => route.meta.activeMenu || route.path)
const currentGroup = computed(() => groups.value.find(group => group.items.some(item =>
  currentPath.value === item.path)) || groups.value.find(group => currentPath.value.startsWith(`${group.path}/`)))
const docked = computed(() => directory.open.value && app.device !== 'mobile')
const visibleGroup = computed(() => groups.value.find(group => group.id === (previewed.value || selected.value))
  || currentGroup.value || groups.value[0])
const panelVisible = computed(() => !!visibleGroup.value && (docked.value || pinned.value || !!previewed.value))
const highlightedGroup = computed(() => panelVisible.value ? visibleGroup.value : currentGroup.value)
const recentItem = computed(() => {
  const byPath = new Map(groups.value.flatMap(group => group.items).map(item => [item.path, item]))
  return recentPaths.value.map(path => byPath.get(path)).find(item => item && item.path !== currentPath.value)
})

watch(currentGroup, (group) => { if (group) selected.value = group.id }, { immediate: true })
watch(() => route.fullPath, () => {
  if (currentGroup.value) selected.value = currentGroup.value.id
  record(currentPath.value)
  dismiss()
}, { immediate: true })
watch(() => route.path, async (path) => {
  const shouldFocus = focusNextPath === path
  focusNextPath = undefined
  if (!shouldFocus) return
  await nextTick()
  const target = document.querySelector('#admin-overview-heading h1, .app-main .page-shell__title, .app-main h1')
    || document.querySelector('.app-main')
  target?.setAttribute('tabindex', '-1')
  target?.focus({ preventScroll: true })
})
watch(docked, () => dismiss())
watch(mobileInk, () => dismiss())
useEventListener(document, 'keydown', event => {
  if (mobileOpen.value && event.key === 'Escape' && !event.defaultPrevented) closeMobile()
})
onClickOutside(workspace, () => dismiss(), { ignore: [dock] })
onBeforeUnmount(cancelClose)

function buildEntries(routes, basePath, displayHeading = true) {
  return routes.flatMap((item) => {
    if (item.hidden) return []
    const external = isExternal(item.path)
    const path = external ? item.path : `${basePath}/${item.path}`.replace(/\/{2,}/g, '/').replace(/\/$/, '')
    const title = item.meta?.title
    if (item.children?.length) {
      const children = buildEntries(item.children, path)
      if (!children.length) return []
      return displayHeading && title ? [{ path, title, heading: true }, ...children] : children
    }
    if (!title) return []
    return [{ path, title, icon: item.meta.icon, to: resolveTarget(path, item.query, external), external }]
  })
}

function resolveTarget(path, query, external) {
  if (external || !query) return path
  try { return { path, query: typeof query === 'string' ? JSON.parse(query) : query } }
  catch { return path }
}

function setRailButton(path, element) {
  if (element) railButtons.set(path, element)
  else railButtons.delete(path)
}

function cancelClose() { clearTimeout(closeTimer) }

function scheduleClose() {
  if (!docked.value && !pinned.value) closeTimer = setTimeout(() => { previewed.value = '' }, 150)
}

function preview(group, event) {
  if (app.device === 'mobile' || docked.value || pinned.value || event.pointerType === 'touch') return
  cancelClose()
  previewed.value = group.id
}

async function select(group, event) {
  if (!mobileInk.value && !docked.value && pinned.value && selected.value === group.id) {
    dismiss()
    return
  }
  selected.value = group.id
  previewed.value = ''
  pinned.value = !docked.value
  if (event.detail === 0) {
    await nextTick()
    workspace.value?.querySelector('.workspace-directory__section[data-active="true"] .workspace-directory__link')?.focus()
  }
}

function dismiss(event) {
  if (mobileOpen.value) {
    mobileOpen.value = false
    if (event) {
      event.preventDefault()
      nextTick(() => sectionButton.value?.focus())
    }
    event = undefined
  }
  if (event && (docked.value || !panelVisible.value)) return
  if (event) {
    event.preventDefault()
    railButtons.get(visibleGroup.value?.id)?.focus()
  }
  cancelClose()
  previewed.value = ''
  pinned.value = false
}

async function closeDirectory(group) {
  if (docked.value) directory.toggle()
  dismiss()
  await nextTick()
  if (mobileInk.value) sectionButton.value?.focus()
  else if (app.device === 'mobile') railButtons.get(group.id)?.focus()
  else document.getElementById('admin-show-directory')?.focus()
}

function record(path) {
  if (path && path !== '/admin/index' && groups.value.some(group => group.items.some(item => item.path === path))) {
    recentPaths.value = [path, ...recentPaths.value.filter(visited => visited !== path)].slice(0, 8)
  }
}

function rememberItem(item, event) {
  if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
  if (!item.external && item.path !== route.path) focusNextPath = item.path
  record(item.path)
  dismiss()
}

function navigateToOverview(event) {
  if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
  if (route.name !== 'Index') focusNextPath = '/admin/index'
  dismiss()
}
</script>

<style scoped>
.workspace-nav {
  position: fixed;
  /* 须高于 PageShell 的吸顶标题 (10)，以便收起后的浮动目录可以点击。 */
  z-index: 11;
  inset: var(--admin-nav-inset) auto var(--admin-nav-inset) var(--admin-nav-inset);
  display: flex;
  gap: var(--admin-nav-gap);
}

.workspace-rail {
  display: flex;
  flex: 0 0 var(--admin-rail-width);
  flex-direction: column;
  align-items: center;
  width: var(--admin-rail-width);
  padding: 10px 0;
  border-radius: 16px;
  background: var(--admin-rail);
  color: var(--admin-rail-text);
}

.workspace-rail__links {
  --workspace-rail-item-radius: 13px;
  --sliding-highlight-background: color-mix(in srgb, var(--admin-rail-active) 65%, var(--admin-rail));
  --sliding-highlight-radius: var(--workspace-rail-item-radius);
  --sliding-selected-background: var(--admin-rail-active);
  --sliding-selected-radius: var(--workspace-rail-item-radius);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  width: 100%;
  margin-top: 13px;
  padding: 12px 4px 4px;
  overflow: auto;
  scrollbar-width: thin;
}

.workspace-rail__divider {
  flex: none;
  width: 24px;
  margin: -10px 0 8px;
  border-top: 1px solid var(--admin-rail-active);
}

.workspace-rail__item {
  position: relative;
  display: grid;
  place-items: center;
  flex: none;
  width: 44px;
  height: 44px;
  padding: 0;
  border: 0;
  border-radius: var(--workspace-rail-item-radius);
  background: transparent;
  color: var(--admin-rail-text);
  font-size: 18px;
  cursor: pointer;
}

.workspace-rail__item:is(.is-highlighted, .is-current, :focus-visible) { color: #fff; }
.workspace-rail__links:not([data-sliding-highlight]) .workspace-rail__item.is-highlighted { background: var(--admin-rail-active); }
.workspace-rail__item.is-current::before {
  content: '';
  position: absolute;
  inset: 12px auto 12px -9px;
  width: 3px;
  border-radius: 0 3px 3px 0;
  background: var(--admin-rail-marker);
}

.workspace-directory {
  width: var(--admin-directory-width);
  border-radius: 16px;
  background: var(--admin-surface);
  box-shadow: var(--admin-panel-shadow);
}

.workspace-directory.is-floating {
  position: absolute;
  inset: 0 auto 0 calc(var(--admin-rail-width) + var(--admin-nav-gap));
  box-shadow: var(--admin-shadow);
}

.workspace-directory__section { display: flex; flex-direction: column; height: 100%; min-height: 0; padding: 16px 12px 12px; }
.workspace-directory__heading { display: flex; gap: 8px; justify-content: space-between; align-items: flex-start; padding: 0 4px; margin-bottom: 15px; }
.workspace-directory__heading h2 { margin: 0; color: var(--admin-text); font-size: 19px; line-height: 1.4; font-weight: 700; }
.workspace-directory__heading p { margin: 2px 0 0; color: var(--admin-muted); font-size: 12px; }
.workspace-directory__close {
  display: grid;
  flex: none;
  place-items: center;
  width: 32px;
  height: 32px;
  padding: 0;
  border: 0;
  border-radius: 50%;
  color: var(--admin-text);
  background: var(--admin-header);
  cursor: pointer;
}

.workspace-directory__close:hover { background: var(--admin-selected); }
.workspace-directory__list {
  --sliding-highlight-background: var(--admin-hover);
  --sliding-highlight-radius: 8px;
  --sliding-selected-background: var(--admin-selected);
  --sliding-selected-radius: 8px;
  flex: 1;
  min-height: 0;
  overflow: auto;
  scrollbar-width: thin;
}
.workspace-directory__link, .workspace-directory__quick a {
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 40px;
  padding: 0 8px;
  border-radius: 8px;
  color: var(--admin-text);
  font-size: 14px;
}

.workspace-directory__link + .workspace-directory__link { margin-top: 2px; }
.workspace-directory__link span, .workspace-directory__quick span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.workspace-directory__link svg, .workspace-directory__quick i { flex: none; }
.workspace-directory__quick a:hover { background: var(--admin-hover); }
.workspace-directory__link.is-current { color: var(--admin-accent); font-weight: 650; }
.workspace-directory__list:not([data-sliding-selected]) .workspace-directory__link.is-current { background: var(--admin-selected); }
.workspace-directory__external { margin-left: auto; font-size: 12px; }
.workspace-directory__label { margin: 13px 8px 3px; color: var(--admin-muted); font-size: 11px; }
.workspace-directory__quick { flex: none; margin-top: 12px; padding: 9px 7px 4px; border-radius: 10px; background: var(--admin-striped); }
.workspace-directory__quick small { margin-left: 5px; color: var(--admin-muted); font-size: 11px; }
.workspace-directory__quick a { justify-content: space-between; min-height: 34px; padding: 0 5px; color: var(--admin-accent); font-size: 13px; }
.workspace-nav :is(a, button):focus-visible { outline: 2px solid var(--admin-accent); outline-offset: -2px; }
.workspace-rail :is(a, button):focus-visible { outline-color: var(--admin-rail-marker); }

@media (hover: hover) {
  .workspace-rail__item:hover { color: #fff; }
  .workspace-rail__links:not([data-sliding-highlight]) .workspace-rail__item:hover { background: var(--admin-rail-active); }
  .workspace-directory__list:not([data-sliding-highlight]) .workspace-directory__link:not(.is-current):hover {
    background: var(--admin-hover);
  }
}

@media (max-width: 767px) {
  .workspace-nav { position: relative; inset: auto; padding: 8px 10px 0; }
  .workspace-rail { flex: 1; flex-direction: row; width: auto; min-width: 0; padding: 5px 8px; border-radius: 12px; }
  .workspace-rail__links {
    --workspace-rail-item-radius: 9px;
    flex-direction: row;
    gap: 3px;
    min-width: 0;
    margin: 0 0 0 7px;
    padding: 1px 1px 1px 6px;
    scrollbar-width: none;
  }
  .workspace-rail__divider { display: none; }
  .workspace-rail__item { width: 40px; height: 40px; }
  .workspace-rail__item.is-current::before { inset: auto 12px -2px; width: auto; height: 3px; border-radius: 3px 3px 0 0; }
  .workspace-directory.is-floating { inset: 100% 10px auto; width: auto; max-height: min(68vh, 32rem); }
  .workspace-directory__section { max-height: inherit; }
  .workspace-directory__close svg { transform: rotate(90deg); }
}
</style>
