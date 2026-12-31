<template>
  <AppButton
    ref="trigger"
    type="plain"
    class="yun-note-trigger"
    aria-label="搜索，打开云笺指令台"
    aria-haspopup="dialog"
    aria-controls="yun-note"
    aria-keyshortcuts="Control+K Meta+K"
    :aria-expanded="isOpen"
    @click="openPalette($event.currentTarget)"
  >
    <AppIcon name="search" :size="17" />
    <span>{{ theme.isCloud ? '全站搜索' : '搜索' }}</span>
    <kbd aria-hidden="true">{{ shortcut }}</kbd>
  </AppButton>

  <dialog
    id="yun-note"
    ref="dialog"
    class="yun-note"
    :style="{ '--note-viewport': `${viewportHeight}px` }"
    aria-labelledby="yun-note-title"
    aria-describedby="yun-note-scope"
    @keydown="handleKeydown"
    @cancel.prevent="!composing && closePalette()"
    @pointerdown="handlePointerdown"
  >
    <div ref="sheet" class="yun-note__sheet">
      <header class="yun-note__heading">
        <InkSeal text="笺" :size="35" variant="relief" aria-hidden="true" />
        <div>
          <h2 id="yun-note-title">云笺指令台</h2>
          <p id="yun-note-scope">{{ inkHome ? '查找页面、服务、命令和公开帖子' : '查找页面、服务、命令、职位和公开帖子' }}</p>
        </div>
        <AppButton type="plain" class="yun-note__close" aria-label="关闭指令台" @click="closePalette">
          <AppIcon name="close" :size="19" />
        </AppButton>
      </header>

      <label class="yun-note__field" data-search-field>
        <AppIcon name="search" :size="20" />
        <input
          ref="input"
          class="yun-note__input"
          v-model="query"
          type="text"
          role="combobox"
          :aria-label="inkHome ? '查找服务或帖子' : '查找服务或职位'"
          aria-describedby="yun-note-instructions"
          :placeholder="inkHome ? '例如 群聊、音乐、切换主题' : '例如 群聊、设计师、切换主题'"
          autocomplete="off"
          spellcheck="false"
          autofocus
          aria-autocomplete="list"
          aria-controls="yun-note-options"
          :aria-expanded="isOpen"
          :aria-activedescendant="selectedId ? optionId(selectedId) : undefined"
          @compositionstart="composing = true"
          @compositionend="composing = false"
        />
      </label>

      <div class="yun-note__body">
        <p id="yun-note-instructions" class="yun-note__sr-only">按上下方向键选择，按回车打开选项。</p>
        <p v-if="status" class="yun-note__notice" role="status">{{ status }}</p>
        <p class="yun-note__sr-only" role="status" aria-atomic="true">{{ resultAnnouncement }}</p>
        <p v-if="navigationError" class="yun-note__notice" role="alert">{{ navigationError }}</p>
        <p v-if="postSearchError" class="yun-note__notice" role="status">帖子暂时无法搜索。{{ inkHome ? '可以继续查找页面和服务。' : '可以继续查找页面、服务和职位。' }}</p>
        <p v-if="noMatches" class="yun-note__notice" role="status">
          没有匹配结果。{{ inkHome ? '试试更短的关键词。' : '试试更短的关键词，或在机会刊继续查找职位。' }}
        </p>
        <div
          id="yun-note-options"
          ref="options"
          v-sliding-highlight="optionHighlight"
          role="listbox"
          aria-label="指令选项"
          :aria-busy="navigating || searchingPosts"
        >
          <div
            v-for="group in groups"
            :key="group.id"
            role="group"
            :aria-labelledby="`yun-note-group-${group.id}`"
            class="yun-note__group"
          >
            <h3 :id="`yun-note-group-${group.id}`">{{ group.label }}</h3>
            <div
              v-for="item in group.items"
              :id="optionId(item.id)"
              :key="item.id"
              role="option"
              :aria-selected="item.id === selectedId"
              :aria-disabled="navigating || undefined"
              class="yun-note__option"
              @click="run(item)"
            >
              <AppIcon :name="item.icon" :size="18" class="yun-note__option-icon" />
              <span class="yun-note__option-copy">
                <strong>{{ item.title }}</strong>
                <small v-if="item.description">{{ item.description }}</small>
              </span>
              <span v-if="item.accessHint" class="yun-note__access">{{ item.accessHint }}</span>
              <AppIcon name="arrow-right" :size="15" class="yun-note__arrow" />
            </div>
          </div>
        </div>
      </div>

      <footer class="yun-note__keys" aria-hidden="true">
        <span><kbd>↑</kbd> <kbd>↓</kbd> 选择</span>
        <span><kbd>Enter</kbd> 打开</span>
        <span><kbd>Esc</kbd> 关闭</span>
      </footer>
    </div>
  </dialog>
</template>

<script setup>
import { inApp } from '@/screen/shared/native'
import { useOnline, useWindowSize } from '@vueuse/core'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { isNavigationFailure, NavigationFailureType, useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useVeqnixThemeStore } from '@/screen/veqnix/store/veqnixTheme'
import { useThemeStore } from '@/screen/app/store/theme'
import { fetchForumPosts } from '@/screen/entities/forum/api'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import InkSeal from '@/screen/widgets/ink/InkSeal.vue'

const router = useRouter()
const route = useRoute()
const auth = useAuthStore()
const theme = useThemeStore()
const inkHome = computed(() => !inApp && theme.isInk && route.name === 'Home')
const appearance = inApp ? useVeqnixThemeStore() : theme
const online = useOnline()
const { height: viewportHeight } = useWindowSize({ type: 'visual' })

const pages = [
  { id: 'Home', title: '门户大厅', description: '返回云门户首页', icon: 'home', aliases: '首页 大厅 云门户' },
  { id: 'PositionList', title: '机会刊', description: '浏览开放职位', icon: 'briefcase', aliases: '职位 工作 招聘 岗位 机会' },
  { id: 'UserCenter', title: '个人空间', description: '查看账号与个人资料', icon: 'user', aliases: '我的 账号 资料 个人' },
]
const services = [
  { id: 'PortalForum', title: '门户论坛', description: '浏览帖子与讨论', icon: 'message', aliases: '论坛 帖子 评论 社区' },
  { id: 'PortalChat', title: '即时协作', description: '查看私聊和群聊', icon: 'message', aliases: '群聊 聊天 消息 私聊 沟通 联系人 im' },
  { id: 'AiAssistant', title: '智能问数', description: '用自然语言查询业务数据', icon: 'sparkles', aliases: 'ai 数据 问数 分析 助手' },
  { id: 'ProgressQuery', title: '流程查询', description: '按进度链接或流程编号查询', icon: 'file', aliases: '进度 流程 筛选 简历' },
  { id: 'Subscribe', title: '生活早报', description: '查看天气与每日提醒订阅', icon: 'mail', aliases: '天气 邮件 城市 订阅' },
  { id: 'PortalMusic', title: '云音乐', description: '找歌曲、歌单和歌词', icon: 'music', aliases: '歌曲 音乐 歌单 网易云 听歌 歌词' },
  { id: 'PortalGame', title: '游戏中心', description: '进入五子棋、斗地主或牛马杀', icon: 'gamepad', aliases: '游戏 五子棋 斗地主 牛马杀 对战 房间 邀请' },
]
const SEARCH_DEBOUNCE_MS = 250
const POST_SEARCH_MIN_LENGTH = 2
const RECENT_LIMIT = 4
const storageKey = 'lxq-command-recent-services'
const recentRouteIds = new Set(['PortalForum', 'PositionList'])
// 存储公开入口及外观命令的固定 ID，查询、深链及账号入口不写入本机历史。
const recentIds = new Set([...recentRouteIds, 'toggle-theme', 'toggle-ambient'])

const shortcut = /Mac|iPad|iPhone/.test(navigator.platform) ? '⌘ K' : 'Ctrl K'
const trigger = ref(null)
const dialog = ref(null)
const sheet = ref(null)
const input = ref(null)
const options = ref(null)
const isOpen = ref(false)
const query = ref('')
const keyword = computed(() => query.value.trim())
const selectedId = ref('')
const composing = ref(false)
const navigating = ref(false)
const navigationError = ref('')
const posts = ref([])
const searchingPosts = ref(false)
const postSearchError = ref(false)
const recent = ref(readRecent())
let previousFocus = null
let lastSelectedId = ''
let opening = 0

const status = computed(() => {
  if (navigating.value) return '正在打开所选入口…'
  if (searchingPosts.value) return '正在搜索帖子…'
  if (!online.value) return '当前离线。仍可查找页面、服务和命令。'
  return ''
})

function accessHint(target) {
  if (!auth.isLoggedIn && router.resolve(target).meta.requiresAuth) return '需登录'
  return ''
}

function routeOption(item, target = { name: item.id }) {
  return { ...item, target, accessHint: accessHint(target) }
}

const pageOptions = computed(() => pages.filter(item => !inkHome.value || item.id !== 'PositionList').map((item) => routeOption(item)))
const serviceOptions = computed(() => services.map((item) => routeOption(item)))
const commands = computed(() => {
  const items = [
    {
      id: 'toggle-theme', title: '切换主题', description: inApp ? (appearance.isDark ? '切换为浅色模式' : '切换为深色模式') : `切换为${theme.nextThemeLabel}主题`,
      icon: (inApp ? !appearance.isDark : theme.isInk) ? 'moon' : 'sun', aliases: inApp ? 'theme 深色 浅色 外观' : 'theme 轻白 白瓷 水墨 科技 云朵物语 porcelain violet ink tech cloud 外观',
      action: (origin) => inApp ? appearance.setMode(appearance.isDark ? 'light' : 'dark') : theme.toggleAnimated({ currentTarget: origin }),
    },
    {
      id: 'toggle-ambient', title: appearance.ambientPaused ? '恢复背景动效' : '暂停背景动效',
      icon: appearance.ambientPaused ? 'play' : 'pause', aliases: '动效 动画 背景 暂停 恢复 motion',
      action: () => inApp ? appearance.setAmbientPaused(!appearance.ambientPaused) : theme.toggleAmbient(),
    },
    routeOption({ id: 'open-chat', title: '打开聊天', icon: 'message', aliases: '打开群聊 私聊 chat' }, { name: 'PortalChat' }),
    routeOption({ id: 'open-music', title: '打开音乐', icon: 'music', aliases: '云音乐 music 歌单' }, { name: 'PortalMusic' }),
  ]
  if (!inApp && auth.isLoggedIn && auth.isSuperAdmin) {
    items.push(routeOption({ id: 'open-admin', title: '平台管理后台', icon: 'chart', aliases: '打开后台 后台入口 admin' }, { path: '/admin' }))
  }
  return items
})

const localGroups = computed(() => [
  { id: 'pages', label: '页面', items: pageOptions.value },
  { id: 'services', label: '服务', items: serviceOptions.value },
  { id: 'commands', label: '命令', items: commands.value },
])

function filterLocal(item) {
  return `${item.title} ${item.aliases}`.toLowerCase().includes(keyword.value.toLowerCase())
}

const groups = computed(() => {
  const value = keyword.value
  const positionSearch = routeOption({
    id: 'position-search',
    title: value ? `在机会刊搜索“${value}”` : '在机会刊搜索',
    description: '按职位名称、技能或描述筛选公开职位',
    icon: 'search',
  }, { name: 'PositionList', query: value ? { kw: value } : {} })
  const localItems = localGroups.value.flatMap((group) => group.items)
  const recentItems = value ? [] : recent.value.map((id) => localItems.find((item) => item.id === id)).filter(Boolean)

  return [
    { id: 'recent', label: '最近使用', items: recentItems },
    ...localGroups.value.map((group) => ({
      ...group,
      items: group.items.filter(value ? filterLocal : (item) => !recent.value.includes(item.id)),
    })),
    { id: 'positions', label: '职位', items: inkHome.value ? [] : [positionSearch] },
    { id: 'posts', label: '帖子', items: posts.value },
  ].filter((group) => group.items.length)
})

const visibleOptions = computed(() => groups.value.flatMap((group) => group.items))
const matchCount = computed(() => visibleOptions.value.filter((item) => item.id !== 'position-search').length)
const noMatches = computed(() => keyword.value && !searchingPosts.value && !postSearchError.value && matchCount.value === 0)
const resultAnnouncement = computed(() => keyword.value && !searchingPosts.value && matchCount.value > 0
  ? `找到 ${matchCount.value} 项匹配结果${inkHome.value ? '。' : '，另有机会刊搜索选项。'}`
  : '')
const optionId = (id) => `yun-note-option-${id}`
const optionHighlight = {
  items: '.yun-note__option',
  active: '.yun-note__option[aria-selected="true"]',
  prioritizeActive: true,
}

function readRecent() {
  try {
    const result = JSON.parse(localStorage.getItem(storageKey))
    if (Array.isArray(result)) return [...new Set(result.filter((id) => recentIds.has(id)))].slice(0, RECENT_LIMIT)
  } catch { /* 存储不可用时仍可在当前页面使用。 */ }
  return []
}

function rememberRecent(id) {
  if (!recentIds.has(id)) return
  recent.value = [id, ...recent.value.filter((entry) => entry !== id)].slice(0, RECENT_LIMIT)
  try {
    localStorage.setItem(storageKey, JSON.stringify(recent.value))
  } catch { /* 保留本次会话的公开近访。 */ }
}

function rememberVisit() {
  if (recentRouteIds.has(route.name) && !Object.keys(route.query).length && !route.hash) rememberRecent(route.name)
}

function openPalette(origin) {
  if (dialog.value?.open) return
  opening++
  previousFocus = origin
  dialog.value.showModal()
  isOpen.value = true
  selectedId.value = visibleOptions.value.some((item) => item.id === lastSelectedId) ? lastSelectedId : ''
  input.value.focus({ preventScroll: true })
  scrollToSelection()
}

async function closePalette() {
  if (!dialog.value?.open) return
  if (selectedId.value) lastSelectedId = selectedId.value
  dialog.value.close()
  isOpen.value = false
  query.value = ''
  selectedId.value = ''
  composing.value = false
  navigationError.value = ''
  const origin = previousFocus
  previousFocus = null
  await nextTick()
  if (!isOpen.value) {
    const focusTarget = origin?.isConnected && origin !== document.body ? origin : trigger.value?.$el
    focusTarget?.focus({ preventScroll: true })
  }
}

function handlePointerdown(event) {
  if (event.button !== 0 || event.composedPath().includes(sheet.value)) return
  event.preventDefault()
  closePalette()
}

async function run(item) {
  if (navigating.value) return
  selectedId.value = item.id
  if (item.action) {
    const origin = trigger.value?.$el
    rememberRecent(item.id)
    closePalette()
    item.action(origin)
    return
  }
  const fromOpening = opening
  navigating.value = true
  navigationError.value = ''
  try {
    const target = { ...item.target }
    if (item.id === 'position-search' && router.resolve(target).fullPath === route.fullPath) {
      target.force = true
      target.replace = true
    }
    const failure = await router.push(target)
    if (failure && !isNavigationFailure(failure, NavigationFailureType.duplicated)) {
      throw failure
    }
    if (fromOpening === opening) closePalette()
  } catch {
    if (!isOpen.value || fromOpening !== opening) return
    navigationError.value = online.value
      ? '页面暂时无法打开。请重试，或刷新页面。'
      : '当前离线。联网并刷新页面后可再次打开此入口。'
  } finally {
    navigating.value = false
  }
}

async function scrollToSelection() {
  await nextTick()
  if (selectedId.value) options.value?.querySelector('[aria-selected="true"]')?.scrollIntoView({ block: 'nearest' })
}

function moveSelection(direction) {
  const items = visibleOptions.value
  if (!items.length) return
  const current = items.findIndex((item) => item.id === selectedId.value)
  const next = current === -1
    ? (direction > 0 ? 0 : items.length - 1)
    : (current + direction + items.length) % items.length
  selectedId.value = items[next].id
  scrollToSelection()
}

function handleKeydown(event) {
  if (composing.value || event.isComposing || event.keyCode === 229) return
  if (event.key === 'Escape') {
    event.preventDefault()
    event.stopPropagation()
    closePalette()
  } else if (event.key === 'Tab') {
    event.preventDefault()
    const closeButton = dialog.value.querySelector('.yun-note__close')
    const next = event.target === input.value ? closeButton : input.value
    next.focus()
  } else if (event.target === input.value && (event.key === 'ArrowDown' || event.key === 'ArrowUp')) {
    event.preventDefault()
    moveSelection(event.key === 'ArrowDown' ? 1 : -1)
  } else if (event.target === input.value && event.key === 'Enter') {
    event.preventDefault()
    const selected = visibleOptions.value.find((item) => item.id === selectedId.value)
    if (selected && !event.repeat) run(selected)
  }
}

function handleShortcut(event) {
  if (event.defaultPrevented || event.repeat || event.isComposing || event.keyCode === 229) return
  if ((event.ctrlKey || event.metaKey) && !event.altKey && event.key.toLowerCase() === 'k') {
    event.preventDefault()
    openPalette(document.activeElement)
  }
}

watch(keyword, () => {
  selectedId.value = ''
  navigationError.value = ''
})

watch([isOpen, keyword, composing, online], ([open, value, editing, connected], _, onCleanup) => {
  posts.value = []
  postSearchError.value = false
  searchingPosts.value = open && !editing && connected && Array.from(value).length >= POST_SEARCH_MIN_LENGTH
  if (!searchingPosts.value) return

  const request = new AbortController()
  const { signal } = request
  const timer = window.setTimeout(async () => {
    try {
      const result = await fetchForumPosts({ kw: value, pageNum: 1, pageSize: 6 }, signal)
      if (signal.aborted) return
      const needle = value.toLowerCase()
      posts.value = (result?.records || []).map((post) => routeOption({
        id: `post-${post.postId}`,
        title: post.title,
        description: post.title.toLowerCase().includes(needle) ? '标题匹配' : '正文匹配',
        icon: 'file',
      }, { name: 'PortalForumDetail', params: { id: post.postId } }))
    } catch {
      if (!signal.aborted) postSearchError.value = true
    } finally {
      if (!signal.aborted) searchingPosts.value = false
    }
  }, SEARCH_DEBOUNCE_MS)
  onCleanup(() => {
    window.clearTimeout(timer)
    request.abort()
  })
})

watch(visibleOptions, (items) => {
  if (selectedId.value && !items.some((item) => item.id === selectedId.value)) selectedId.value = ''
})

watch(() => route.fullPath, () => {
  closePalette()
  rememberVisit()
})

onMounted(() => {
  rememberVisit()
  document.addEventListener('keydown', handleShortcut)
})
onBeforeUnmount(() => document.removeEventListener('keydown', handleShortcut))
</script>

<style scoped>
button.yun-note-trigger {
  flex: 0 0 auto;
  min-width: 44px;
  min-height: 44px;
  padding: 0 10px;
  border-radius: 999px;
  color: var(--screen-text-primary);
  background: transparent;
  font-family: var(--screen-font-sans);
  white-space: nowrap;
}

button.yun-note-trigger:hover {
  background: var(--screen-bg-card);
}

.yun-note-trigger span,
.yun-note-trigger kbd {
  display: none;
}

.yun-note-trigger kbd,
.yun-note__keys kbd {
  padding: 2px 5px;
  border: 1px solid var(--screen-border-color);
  border-radius: 4px;
  color: var(--screen-text-secondary);
  font: 11px/1.3 system-ui, sans-serif;
}

@media (min-width: 640px) and (max-width: 979px), (min-width: 1080px) {
  .yun-note-trigger span { display: inline; }
}

@media (min-width: 800px) and (max-width: 979px), (min-width: 1200px) {
  .yun-note-trigger kbd { display: inline-block; }
}

:global(html.portal-shell:has(.yun-note[open])) {
  overflow: hidden;
}

.yun-note {
  --note-gutter: clamp(14px, 4vw, 28px);
  --note-top: clamp(12px, calc(var(--note-viewport, 100dvh) * 0.09), 98px);
  --note-in: var(--motion-float-in, 220ms);
  --note-out: var(--motion-float-out, 160ms);
  --note-rise: -6px;
  --note-return: -4px;
  --note-ease: var(--motion-ease, var(--screen-ease));
  --note-time: var(--note-out);
  --note-curve: ease-in;
  position: fixed;
  inset: var(--note-top) 0 auto;
  width: min(580px, 100% - 24px);
  max-width: none;
  max-height: min(630px, calc(var(--note-viewport, 100dvh) - var(--note-top) - 12px));
  margin: 0 auto;
  padding: 0;
  overflow: hidden;
  color: var(--screen-text-primary);
  background-color: var(--screen-bg-card);
  background-image: var(--screen-paper-noise);
  border: 1px solid var(--screen-border-color);
  border-radius: 18px;
  box-shadow: var(--screen-shadow-elevated);
  font-family: var(--screen-font-sans);
  line-height: 1.45;
  opacity: 0;
  transform: translateY(var(--note-return));
  transition: opacity var(--note-time) var(--note-curve), transform var(--note-time) var(--note-curve),
    display var(--note-time) allow-discrete, overlay var(--note-time) allow-discrete;
}

html[data-portal-theme='tech'] .yun-note {
  --note-rise: -4px;
  --note-return: -2px;
  border-radius: 10px;
  background-image: none;
}

.yun-note:not([open]) {
  pointer-events: none;
}

.yun-note[open] {
  --note-time: var(--note-in);
  --note-curve: var(--note-ease);
  display: flex;
  opacity: 1;
  transform: none;
  pointer-events: auto;
}

.yun-note::backdrop {
  background: var(--screen-bg-mask);
  opacity: 0;
  transition: opacity var(--note-out) ease-in, display var(--note-out) allow-discrete, overlay var(--note-out) allow-discrete;
}

.yun-note[open]::backdrop {
  opacity: 1;
  transition-duration: var(--note-in);
  transition-timing-function: ease-out;
}

@starting-style {
  .yun-note[open] {
    opacity: 0;
    transform: translateY(var(--note-rise));
  }

  .yun-note[open]::backdrop { opacity: 0; }
}

.yun-note__sheet {
  display: flex;
  flex: 1;
  flex-direction: column;
  min-width: 0;
}

.yun-note__heading {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 10px;
  padding: 16px var(--note-gutter) 12px;
  background-image: var(--portal-ink-wash);
}

html[data-portal-theme='tech'] .yun-note__heading {
  background-image: none;
}

.yun-note__heading h2 {
  font: 600 24px/1.2 var(--screen-font-calligraphy);
  letter-spacing: 0.06em;
}

.yun-note__heading p {
  margin-top: 4px;
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-xs);
}

button.yun-note__close {
  width: 44px;
  min-height: 44px;
  padding: 0;
  border: 0;
  border-radius: 4px;
  color: var(--screen-text-primary);
  background: transparent;
}

.yun-note__field {
  position: relative;
  display: flex;
  align-items: center;
  flex-shrink: 0;
  gap: 10px;
  margin: 0 var(--note-gutter) 8px;
  padding: 0 12px;
  border: 0;
  border-radius: 8px;
  background: var(--screen-bg-soft);
  color: var(--screen-color-accent);
  transition: background-color var(--portal-motion-fast) var(--portal-motion-ease);
}

.yun-note__field:focus-within {
  background: color-mix(in srgb, var(--screen-bg-soft) 78%, var(--screen-bg-card));
  outline: 1px solid var(--screen-border-focus);
  outline-offset: 1px;
}

.yun-note__field::after {
  position: absolute;
  inset: auto 12px 0;
  height: 1px;
  background: var(--screen-border-focus);
  opacity: 0;
  transform: scaleX(.6);
  transform-origin: left;
  pointer-events: none;
  content: '';
  transition: opacity var(--portal-motion-fast) ease, transform var(--portal-motion-normal) var(--portal-motion-ease);
}

.yun-note__field:focus-within::after {
  opacity: .88;
  transform: scaleX(1);
}

.yun-note__input {
  width: 100%;
  min-width: 0;
  height: 46px;
  padding: 0;
  border: 0;
  outline: 0;
  box-shadow: none;
  color: var(--screen-text-primary);
  caret-color: var(--screen-color-accent);
  background: transparent;
  font-size: var(--screen-font-md);
}

.yun-note__input::placeholder {
  color: var(--screen-text-secondary);
}

.yun-note__body {
  min-height: 0;
  overflow-y: auto;
  overscroll-behavior: contain;
  padding: 0 var(--note-gutter) 8px;
}

#yun-note-options {
  --sliding-highlight-background: var(--screen-color-accent-soft);
  --sliding-highlight-radius: 4px;
}

.yun-note__group + .yun-note__group {
  margin-top: 6px;
  border-top: 1px solid var(--screen-border-color-light);
}

.yun-note__group h3 {
  padding: 8px 6px 4px;
  color: var(--screen-text-secondary);
  font: 600 var(--screen-font-xs)/1.45 "Microsoft YaHei", "PingFang SC", sans-serif;
}

.yun-note__option {
  display: flex;
  align-items: center;
  gap: 10px;
  min-height: 48px;
  padding: 5px 8px;
  border-inline-start: 2px solid transparent;
  border-radius: 4px;
  cursor: pointer;
}

.yun-note__option[aria-selected='true'] {
  border-inline-start-color: var(--screen-color-accent);
}

.yun-note__option[aria-disabled='true'] {
  cursor: wait;
}

.yun-note__option-icon {
  color: var(--screen-color-accent);
}

.yun-note__option-copy {
  flex: 1;
  min-width: 0;
  overflow-wrap: anywhere;
}

.yun-note__option strong,
.yun-note__option small {
  display: block;
}

.yun-note__option strong {
  font-size: var(--screen-font-sm);
  font-weight: 600;
}

.yun-note__option small,
.yun-note__access {
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-xs);
}

.yun-note__access {
  padding: 1px 5px;
  border: 1px solid var(--screen-border-color);
  border-radius: 4px;
  white-space: nowrap;
}

.yun-note__arrow {
  color: var(--screen-text-secondary);
}

.yun-note__notice {
  margin: 4px 0 2px;
  padding: 8px 6px;
  border-bottom: 1px solid var(--screen-border-color-light);
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-sm);
  overflow-wrap: anywhere;
}

.yun-note__keys {
  display: flex;
  flex-shrink: 0;
  gap: 16px;
  padding: 10px var(--note-gutter);
  border-top: 1px solid var(--screen-border-color-light);
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-xs);
}

.yun-note__sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip-path: inset(50%);
}

@media (pointer: coarse) {
  .yun-note__keys { display: none; }
}

@media (max-height: 480px) {
  .yun-note { --note-top: 12px; }
}

@keyframes yun-note-copy-in {
  from { opacity: 0; }
}

.yun-note[open] :is(.yun-note__heading, .yun-note__field) {
  animation: yun-note-copy-in var(--note-in) var(--note-ease) 90ms backwards;
}

.yun-note[open] :is(.yun-note__body, .yun-note__keys) {
  animation: yun-note-copy-in var(--note-in) var(--note-ease) 130ms backwards;
}

@media (prefers-reduced-motion: no-preference) {
  .yun-note__arrow { transition: transform 230ms var(--portal-motion-ease); }
  .yun-note__option:is(:hover, [aria-selected='true']) .yun-note__arrow { transform: translateX(4px); }
}

@media (prefers-reduced-motion: reduce) {
  .yun-note,
  html[data-portal-theme='tech'] .yun-note {
    --note-rise: 0px;
    --note-return: 0px;
    --note-in: 100ms;
    --note-out: 100ms;
  }
  .yun-note[open] :is(.yun-note__heading, .yun-note__field, .yun-note__body, .yun-note__keys) { animation: none; }
  .yun-note__field, .yun-note__field::after { transition: none; }
  button.yun-note-trigger,
  button.yun-note__close { transition: none; }
}
</style>
