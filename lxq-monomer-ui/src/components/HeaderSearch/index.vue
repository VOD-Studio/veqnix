<template>
  <div class="header-search">
    <button
      ref="trigger"
      class="header-search-trigger"
      type="button"
      aria-label="后台指令台"
      aria-haspopup="dialog"
      :aria-expanded="show"
      aria-keyshortcuts="Control+k Meta+k"
      @click="openPalette(trigger)"
    >
      <el-icon aria-hidden="true"><Search /></el-icon>
      <span class="header-search-label">搜索与跳转</span>
      <kbd class="header-search-shortcut" aria-hidden="true">{{ shortcutLabel }}</kbd>
    </button>

    <el-dialog
      v-model="show"
      class="admin-command-dialog"
      title="后台指令台"
      width="min(36rem, calc(100% - 2rem))"
      top="min(16vh, 8rem)"
      append-to-body
      @open-auto-focus="focusSearch"
      @close="resetSearch"
      @closed="restoreFocus"
    >
      <el-input
        ref="searchInput"
        v-model="search"
        container-role="combobox"
        aria-label="搜索后台菜单或命令"
        aria-autocomplete="list"
        :aria-expanded="show"
        :aria-controls="listId"
        :aria-activedescendant="activeRowId"
        :aria-describedby="shortcutId"
        autocomplete="off"
        placeholder="搜索菜单、路径或命令"
        prefix-icon="Search"
        clearable
        @keydown="handleSearchKeys"
      />

      <div
        :id="listId"
        ref="resultList"
        class="admin-command-list"
        v-sliding-highlight="{ items: '.admin-command-option', active: '.admin-command-option[aria-selected=true]', pointer: false }"
        role="listbox"
        aria-label="后台指令选项"
        :aria-busy="searchPending"
      >
        <div v-for="group in groups" :key="group.id" role="group" :aria-label="group.label">
          <div class="admin-command-label" aria-hidden="true">{{ group.label }}</div>
          <div
            v-for="row in group.rows"
            :id="row.domId"
            :key="row.key"
            class="admin-command-option"
            role="option"
            :aria-label="row.label"
            :aria-description="row.description"
            :aria-selected="row.domId === activeRowId"
            @pointermove="activeRowId = row.domId"
            @mousedown.prevent
            @click="run(row)"
          >
            <el-icon v-if="row.commandIcon" class="admin-command-icon" aria-hidden="true">
              <component :is="row.commandIcon" />
            </el-icon>
            <svg-icon v-else-if="row.icon" class-name="admin-command-icon" :icon-class="row.icon" aria-hidden="true" />
            <div class="admin-command-copy">
              <div class="admin-command-title">
                <template v-for="(part, index) in highlightParts(row.label)" :key="index">
                  <mark v-if="index % 2">{{ part }}</mark>
                  <template v-else>{{ part }}</template>
                </template>
              </div>
              <div v-if="row.path || row.description" class="admin-command-path" aria-hidden="true">
                <template v-for="(part, index) in highlightParts(row.description || row.path)" :key="index">
                  <mark v-if="index % 2">{{ part }}</mark>
                  <template v-else>{{ part }}</template>
                </template>
              </div>
            </div>
            <el-icon v-if="row.domId === activeRowId" class="admin-command-enter" aria-hidden="true"><ArrowRight /></el-icon>
          </div>
        </div>
      </div>

      <p v-if="error" class="admin-command-error" role="alert">{{ error }}</p>
      <p v-else-if="!rows.length" class="admin-command-empty" role="status">
        {{ searchPending ? '正在搜索…' : '未找到匹配的菜单或命令' }}
      </p>
      <template #footer>
        <div :id="shortcutId" class="admin-command-shortcuts">
          <span><kbd>↑</kbd><kbd>↓</kbd> 选择</span>
          <span><kbd>Enter</kbd> 执行</span>
          <span><kbd>Esc</kbd> 关闭</span>
        </div>
      </template>
    </el-dialog>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, useId, watch } from 'vue'
import { isNavigationFailure, NavigationFailureType, useRoute, useRouter } from 'vue-router'
import { ArrowRight, Brush, Cloudy, Cpu, House, RefreshRight, Search, Sunny } from '@element-plus/icons-vue'
import Fuse from 'fuse.js'
import { isHttp } from '@/utils/validate'
import cache from '@/plugins/cache'
import tab from '@/plugins/tab'
import usePermissionStore from '@/store/modules/permission'
import { useThemeStore } from '@/screen/app/store/theme'
import { inApp } from '@/screen/shared/native'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { collectMenuItems } from './menuItems'

const HISTORY_KEY = 'admin-command-history'
const HISTORY_LIMIT = 6
const SEARCH_DELAY = 250
const paletteId = useId()
const listId = paletteId + '-options'
const shortcutId = paletteId + '-shortcuts'
const route = useRoute()
const router = useRouter()
const permissions = usePermissionStore()
const theme = useThemeStore()
const shortcutLabel = /Mac|iPhone|iPad/i.test(navigator.platform) ? '⌘ K' : 'Ctrl K'

const trigger = ref(null)
const searchInput = ref(null)
const resultList = ref(null)
const show = ref(false)
const search = ref('')
const searched = ref('')
const activeRowId = ref()
const recentIds = ref([])
const error = ref('')
let returnFocusTo
let executing = false

const themeCommand = computed(() => {
  const toCloud = !inApp && /云朵|cloud/i.test(searched.value)
  return {
    key: 'command:theme', historyId: 'command:theme', label: '切换主题',
    commandIcon: toCloud ? Cloudy : ({ cloud: Cloudy, porcelain: Sunny, ink: Brush, tech: Cpu })[theme.theme],
    description: `切换为${toCloud ? '云朵' : theme.nextThemeLabel}主题`,
    keywords: '配色 外观 轻白 白瓷 水墨 科技 porcelain violet ink tech theme' + (inApp ? '' : ' 云朵物语 cloud'),
    run: () => toCloud
      ? theme.setThemeAnimated('cloud', { currentTarget: trigger.value })
      : theme.toggleAnimated({ currentTarget: trigger.value })
  }
})
const commands = computed(() => [
  themeCommand.value,
  {
    key: 'command:portal', historyId: 'command:portal', label: '打开门户', commandIcon: House,
    keywords: '返回首页 portal',
    run: () => router.push('/')
  },
  {
    key: 'command:refresh', historyId: 'command:refresh', label: '刷新当前页', commandIcon: RefreshRight,
    keywords: '重新加载 refresh reload',
    run: () => tab.refreshPage(route)
  }
])

const menuItems = computed(() => [...collectMenuItems(permissions.defaultRoutes).values()].map(item => (
  item.path === '/admin/index' ? { ...item, label: '概览', title: ['概览', '首页'] } : item
)))
const allowedItems = computed(() => new Map([...menuItems.value, ...commands.value].map(item => [item.key, item])))
const itemsByHistoryId = computed(() => new Map(
  [...allowedItems.value.values()].filter(item => item.historyId).map(item => [item.historyId, item])
))
const fuse = computed(() => new Fuse(menuItems.value, {
  shouldSort: true,
  threshold: 0.2,
  distance: 100,
  minMatchCharLength: 1,
  keys: [
    { name: 'title', weight: 0.7 },
    { name: 'path', weight: 0.3 }
  ]
}))
const query = computed(() => search.value.trim())
const searchPending = computed(() => query.value !== searched.value)
const highlightPattern = computed(() => searched.value
  ? new RegExp('(' + searched.value.replace(/[.*+?^\${}()|[\]\\]/g, '\\$&') + ')', 'gi')
  : undefined
)

const groups = computed(() => {
  if (searchPending.value) return []
  const value = searched.value
  const lower = value.toLowerCase()
  const menus = value ? searchMenus(value, lower) : menuItems.value
  const matchingCommands = value
    ? commands.value.filter(item => (item.label + ' ' + item.keywords).includes(lower))
    : commands.value
  const recent = value ? [] : recentIds.value.map(id => itemsByHistoryId.value.get(id)).filter(Boolean)
  return [
    { id: 'recent', label: '最近', items: recent },
    { id: 'menus', label: '菜单', items: menus },
    { id: 'commands', label: '命令', items: matchingCommands }
  ].filter(group => group.items.length).map(({ id, label, items }) => ({
    id,
    label,
    rows: items.map((item, index) => ({ ...item, domId: listId + '-' + id + '-' + index }))
  }))
})
const rows = computed(() => groups.value.flatMap(group => group.rows))

function searchMenus(value, lower) {
  const matches = new Map()
  for (const item of menuItems.value) {
    if (item.path.toLowerCase().includes(lower)) matches.set(item.key, item)
  }
  for (const { item } of fuse.value.search(value)) matches.set(item.key, item)
  return [...matches.values()]
}

function highlightParts(value) {
  return highlightPattern.value ? value.split(highlightPattern.value) : [value]
}

function readRecent() {
  try {
    const stored = cache.local.getJSON(HISTORY_KEY)
    return Array.isArray(stored)
      ? [...new Set(stored.filter(id => itemsByHistoryId.value.has(id)))].slice(0, HISTORY_LIMIT)
      : []
  } catch {
    return []
  }
}

function remember(item) {
  const id = item.historyId
  if (!id || !itemsByHistoryId.value.has(id)) return
  recentIds.value = [id, ...readRecent().filter(entry => entry !== id)].slice(0, HISTORY_LIMIT)
  try {
    cache.local.setJSON(HISTORY_KEY, recentIds.value)
  } catch {
    // The palette remains usable when storage is unavailable.
  }
}

function openPalette(origin) {
  if (show.value) return
  returnFocusTo = origin instanceof HTMLElement && origin !== document.body ? origin : trigger.value
  recentIds.value = readRecent()
  show.value = true
}

async function focusSearch() {
  // Element Plus starts its focus trap on the dialog container in the next tick.
  await nextTick()
  await nextTick()
  if (show.value) searchInput.value?.focus()
}

function resetSearch() {
  search.value = ''
  searched.value = ''
  error.value = ''
}

async function restoreFocus() {
  await nextTick()
  if (show.value || !trigger.value?.isConnected) return
  const target = returnFocusTo?.isConnected ? returnFocusTo : trigger.value
  target.focus({ preventScroll: true })
  returnFocusTo = undefined
}

function moveSelection(step) {
  if (!rows.value.length) return
  const current = rows.value.findIndex(row => row.domId === activeRowId.value)
  const index = (current + step + rows.value.length) % rows.value.length
  activeRowId.value = rows.value[index].domId
  document.getElementById(activeRowId.value)?.scrollIntoView({ block: 'nearest' })
}

function handleSearchKeys(event) {
  if (event.key === 'Escape') {
    event.stopPropagation()
    if (!event.isComposing && event.keyCode !== 229) {
      event.preventDefault()
      show.value = false
    }
    return
  }
  if (event.isComposing || event.keyCode === 229) return
  if (event.key === 'ArrowUp' || event.key === 'ArrowDown') {
    event.preventDefault()
    moveSelection(event.key === 'ArrowUp' ? -1 : 1)
  } else if (event.key === 'Enter') {
    event.preventDefault()
    const active = rows.value.find(row => row.domId === activeRowId.value)
    if (active) run(active)
  }
}

function handleShortcut(event) {
  if (event.defaultPrevented || event.isComposing || event.altKey || event.shiftKey) return
  if (!(event.metaKey || event.ctrlKey) || event.key.toLowerCase() !== 'k') return
  event.preventDefault()
  if (event.repeat) return
  if (show.value) show.value = false
  else openPalette(document.activeElement)
}

function openMenu(item) {
  if (isHttp(item.path)) {
    const url = new URL(item.path.slice(item.path.search(/https?:\/\//)))
    window.open(url.href, '_blank', 'noopener,noreferrer')
    return
  }
  const query = typeof item.query === 'string' ? JSON.parse(item.query) : item.query
  return router.push({ path: item.path, query })
}

async function run(row) {
  if (!show.value || executing || searchPending.value) return
  const item = allowedItems.value.get(row.key)
  if (!item) return
  executing = true
  error.value = ''
  try {
    const result = await (item.run ? item.run() : openMenu(item))
    if (isNavigationFailure(result, NavigationFailureType.aborted | NavigationFailureType.cancelled)) {
      error.value = '页面暂时无法打开，请重试'
      return
    }
    remember(item)
    show.value = false
  } catch {
    error.value = '操作失败，请重试'
  } finally {
    executing = false
  }
}

watch(query, (value, _, onCleanup) => {
  error.value = ''
  if (!value) {
    searched.value = ''
    return
  }
  const timer = window.setTimeout(() => { searched.value = value }, SEARCH_DELAY)
  onCleanup(() => window.clearTimeout(timer))
})
watch(rows, options => {
  activeRowId.value = options[0]?.domId
  if (resultList.value) resultList.value.scrollTop = 0
}, { immediate: true, flush: 'post' })
onMounted(() => document.addEventListener('keydown', handleShortcut))
onBeforeUnmount(() => document.removeEventListener('keydown', handleShortcut))
</script>

<style scoped>
.header-search {
  display: inline-flex;
  align-items: center;
  flex: none;
}

.header-search-trigger {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  height: var(--admin-toolbar-control-size, 36px);
  min-width: 36px;
  padding-inline: 11px 8px;
  border: 1px solid var(--admin-control-border);
  border-radius: 999px;
  background: var(--admin-surface);
  color: var(--admin-text);
  font-size: 14px;
  font-weight: 500;
  line-height: 1;
  white-space: nowrap;
  cursor: pointer;
}

.header-search-trigger .el-icon { font-size: 17px; }

.header-search-shortcut {
  padding: 3px 5px;
  border-radius: 5px;
  background: var(--admin-header);
  color: var(--admin-muted);
  font: 10px/1 var(--admin-mono);
}

.header-search-trigger:hover,
.header-search-trigger[aria-expanded='true'] {
  background: var(--admin-hover);
  color: var(--admin-accent);
}

.header-search-trigger:focus-visible {
  outline: 2px solid var(--admin-accent);
  outline-offset: 2px;
}

.admin-command-list {
  --sliding-highlight-background: var(--admin-selected);
  --sliding-highlight-radius: 8px;
  --sliding-highlight-shadow: inset 0 0 0 1px var(--admin-control-border);
  max-height: min(19rem, 46vh);
  max-height: min(19rem, 46dvh);
  overflow: auto;
  overscroll-behavior: contain;
  margin-block-start: 8px;
  scrollbar-gutter: stable;
}

.admin-command-label {
  margin: 10px 8px 3px;
  color: var(--admin-muted);
  font-size: 12px;
  font-weight: 600;
}

.admin-command-option {
  display: flex;
  align-items: center;
  gap: 9px;
  min-height: 42px;
  padding: 5px 9px;
  border: 1px solid transparent;
  border-radius: 8px;
  color: var(--admin-text);
  cursor: pointer;
}

.admin-command-list:not([data-sliding-highlight]) .admin-command-option[aria-selected='true'] {
  border-color: var(--admin-control-border);
  background: var(--admin-selected);
}

.admin-command-icon {
  flex: 0 0 16px;
  color: var(--admin-muted);
}

.admin-command-copy {
  min-width: 0;
  flex: 1;
}

.admin-command-enter {
  color: var(--admin-muted);
}

.admin-command-title,
.admin-command-path {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.admin-command-path {
  color: var(--admin-muted);
  font-family: var(--admin-mono);
  font-size: 11px;
}

.admin-command-option mark {
  background: none;
  color: var(--admin-accent);
  font-weight: 700;
}

.admin-command-empty,
.admin-command-error {
  margin: 6px 0 0;
  color: var(--admin-muted);
  text-align: center;
}

.admin-command-error {
  color: var(--el-color-danger);
}

.admin-command-shortcuts {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 14px;
  color: var(--admin-muted);
  font-size: 12px;
}

.admin-command-shortcuts kbd {
  margin-inline-end: 3px;
  padding: 1px 4px;
  border: 1px solid var(--admin-control-border);
  border-radius: 3px;
  font-family: var(--admin-mono);
}

@media (max-width: 760px) {
  .header-search-shortcut { display: none; }
}

@media (max-width: 540px) {
  .header-search-trigger { padding-inline: 0; }
  .header-search-label { display: none; }
}
</style>

<style>
html.admin-editorial-shell .admin-command-dialog {
  --el-dialog-padding-primary: 15px;
  --el-dialog-border-radius: 16px;
  background: var(--admin-surface);
  box-shadow: var(--admin-shadow);
}

.admin-command-dialog .el-dialog__header { padding-inline-end: 36px; }
.admin-command-dialog .el-dialog__title { font-size: 15px; font-weight: 650; }
.admin-command-dialog .el-dialog__headerbtn { width: 45px; height: 46px; }
.admin-command-dialog .el-dialog__body { padding-block: 12px 8px; }
.admin-command-dialog .el-dialog__footer { padding-block: 11px 0; }
.admin-command-dialog .el-input__wrapper { min-height: 42px; border-radius: 9px; }
</style>
