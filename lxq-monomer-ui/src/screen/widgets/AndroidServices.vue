<template>
  <div id="site-more-services" ref="directory" class="service-page" :class="{ 'is-under': appearance }"
       :inert="appearance" @scroll.passive="scrolled = $event.target.scrollTop > 8">
    <div class="app-page-bar" :class="{ 'is-scrolled': scrolled }">
      <button type="button" aria-label="返回" @click="back"><AppIcon name="arrow-left" :size="23" /></button>
      <div class="service-title"><h1>全部服务</h1><p>核心功能与服务 · ALL SERVICES</p></div>
    </div>
    <div class="service-content">
      <form class="service-search" role="search" @submit.prevent="input.blur()">
        <AppIcon name="search" :size="20" />
        <input ref="input" v-model="query" type="search" enterkeyhint="search" autocomplete="off"
               placeholder="搜索服务与功能..." aria-label="搜索服务与功能" />
        <button v-if="query" class="service-clear" type="button" aria-label="清除关键词" @click="clearQuery">
          <AppIcon name="close" :size="17" />
        </button>
        <button ref="filterButton" type="button" class="service-filter" aria-label="筛选服务"
                :aria-expanded="expanded" aria-controls="service-filter-options" :class="{ 'has-filter': category !== 'all' }"
                @click="expanded = !expanded">
          <AppIcon name="sliders" :size="21" />
        </button>
      </form>
      <TransitionGroup name="service-list" :css="!reduced" tag="div" class="service-results" appear
                       appear-active-class="service-arrival" appear-from-class="service-start" @before-leave="freezePosition">
        <div v-if="expanded" id="service-filter-options" key="filters" class="service-chips" role="group" aria-label="服务分类">
          <button v-for="item in categories" :key="item.id" type="button" :aria-pressed="category === item.id"
                  @click="category = item.id">{{ item.label }}</button>
        </div>
        <div v-if="filtered || expanded" key="summary" class="service-summary" role="status">
          <span>{{ currentCategory }} · <Transition name="service-number"><b :key="count">{{ count }}</b></Transition> 项</span>
          <button v-if="category !== 'all' && !expanded" type="button" @click="category = 'all'">显示全部</button>
        </div>
        <section v-if="core.length" key="core" class="service-core">
          <h2 class="service-heading">核心服务</h2>
          <TransitionGroup name="service-list" :css="!reduced" tag="nav" class="site-header__mobile-nav service-grid"
                           aria-label="移动端导航" :appear="!interacted" appear-active-class="service-pop"
                           appear-from-class="service-start" @before-leave="freezePosition">
            <router-link v-for="(item, index) in core" :key="item.name" :to="item.path" :aria-label="item.label"
                         :aria-current="isActive(item) ? 'page' : undefined" :class="{ 'is-active': isActive(item) }"
                         :style="{ '--service-order': index }" @click="emit('close')">
              <span class="site-header__mobile-title">
                <ServiceIcon :name="item.icon" />
                <span class="service-label">{{ item.title }}</span>
              </span>
            </router-link>
          </TransitionGroup>
        </section>
        <section v-if="tabs.length" key="tabs" class="service-tabs">
          <h2 class="service-heading">快捷导航</h2>
          <TransitionGroup name="service-list" :css="!reduced" tag="nav" class="service-tab-links service-glass"
                           aria-label="手机快捷导航" @before-leave="freezePosition">
            <router-link v-for="item in tabs" :key="item.name" :to="item.path" :aria-label="item.label"
                         :aria-current="isActive(item) ? 'page' : undefined" @click="emit('close')">
              <DockIcon :tab="item.name" :active="isActive(item)" />{{ item.title }}
              <Transition name="service-number">
                <b v-if="item.name === 'PortalChat' && unread" :key="unread" class="site-header__unread-dot">{{ unread }}</b>
              </Transition>
            </router-link>
          </TransitionGroup>
        </section>
        <section v-for="group in groups" :key="group.id" :class="'service-' + group.id">
          <h2 class="service-heading">{{ group.label }}</h2>
          <TransitionGroup name="service-list" :css="!reduced" tag="nav" :aria-label="group.navLabel || group.label"
                           class="service-group-card service-glass"
                           :class="{ 'site-header__mobile-nav site-header__mobile-workspaces': group.id === 'legal' }"
                           @before-leave="freezePosition">
            <component :is="row.href ? 'a' : 'button'" v-for="row in group.rows" :key="row.icon"
                       :href="row.href" :type="row.href ? undefined : 'button'"
                       :class="['service-row', { 'site-header__mobile-theme': !row.href, 'site-header__mobile-assistant': row.icon === 'assistant' }]"
                       :aria-haspopup="row.icon === 'assistant' ? 'dialog' : undefined"
                       :aria-controls="row.icon === 'appearance' ? 'site-appearance' : undefined"
                       @click="row.action?.()">
              <ListBadgeIcon :name="row.icon" />
              <span class="service-row-label">{{ row.label }}</span>
              <span v-if="row.hint" aria-hidden="true" :class="['service-hint', 'hint-' + row.icon]">{{ row.hint }}</span>
              <AppIcon name="chevron-right" :size="17" />
            </component>
          </TransitionGroup>
        </section>
        <div v-if="!count" key="empty" class="service-empty" role="status">
          <ServiceIcon name="sparkles" />
          <h2>没有找到匹配的服务</h2>
          <p>试试其他关键词，或查看全部服务</p>
          <button type="button" @click="reset">清除搜索</button>
        </div>
      </TransitionGroup>
    </div>
  </div>
  <Transition name="appearance-page" :css="!reduced" @before-leave="deactivate" @after-leave="restoreAppearanceFocus">
    <div v-if="appearance" id="site-appearance" class="service-page" role="region" aria-label="外观设置"
         @scroll.passive="appearanceScrolled = $event.target.scrollTop > 8">
      <div class="app-page-bar" :class="{ 'is-scrolled': appearanceScrolled }">
        <button ref="appearanceBack" type="button" aria-label="返回" @click="emit('back')"><AppIcon name="arrow-left" :size="23" /></button>
        <div class="service-title"><h1>外观设置</h1><p>配色与明暗 · APPEARANCE</p></div>
      </div>
      <div class="service-content">
        <div class="appearance-preview" :class="{ 'is-night': theme.isDark }">
          <span>当前外观</span>
          <strong>{{ scheme }} · {{ theme.isDark ? '深色' : '浅色' }}</strong>
        </div>
        <ThemePreferences />
        <section v-if="!reduced || seasonal" class="appearance-effects">
          <h2 class="service-heading">动效与装饰</h2>
          <div class="service-group-card service-glass">
            <button v-if="!reduced" type="button" class="service-row site-header__mobile-theme" role="switch"
                    :aria-checked="!theme.ambientPaused" :aria-label="theme.ambientPaused ? '恢复背景动效' : '暂停背景动效'"
                    @click="theme.toggleAmbient()">
              <ListBadgeIcon name="assistant" />
              <span class="service-row-label">背景动效</span>
              <span class="appearance-switch" aria-hidden="true"></span>
            </button>
            <label v-if="seasonal" class="service-row site-header__decoration">
              <ListBadgeIcon name="appearance" />
              <span class="service-row-label">季节装饰</span>
              <select aria-label="季节装饰" :value="theme.decoration" @change="theme.setDecoration($event.target.value)">
                <option value="auto">自动</option><option value="on">开启</option><option value="off">关闭</option>
              </select>
            </label>
          </div>
        </section>
      </div>
    </div>
  </Transition>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { usePreferredReducedMotion } from '@vueuse/core'
import { useRoute } from 'vue-router'
import { useThemeStore } from '@/screen/app/store/theme'
import { useAuthStore } from '@/screen/app/store/auth'
import { PORTAL_THEMES } from '@/screen/shared/theme/appearance'
import { appVersion, checkUpdate } from '@/screen/shared/native'
import { phoneServices, phoneTabs } from '@/screen/shared/data/mobileNav'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import ServiceIcon from '@/screen/shared/ui/ServiceIcon.vue'
import ListBadgeIcon from '@/screen/shared/ui/ListBadgeIcon.vue'
import ThemePreferences from '@/screen/shared/ui/ThemePreferences.vue'
import DockIcon from './DockIcon.vue'

const props = defineProps({ appearance: Boolean, withTabs: Boolean, isActive: Function, unread: [Number, String] })
const emit = defineEmits(['appearance', 'back', 'close', 'settings', 'assistant'])
const theme = useThemeStore()
const auth = useAuthStore()
const route = useRoute()
const motion = usePreferredReducedMotion()
const reduced = computed(() => motion.value === 'reduce')
const seasonal = computed(() => route.name === 'Home' && theme.isInk)
const scheme = computed(() => PORTAL_THEMES.find(item => item.value === theme.theme)?.label)
const appearanceLabel = computed(() => theme.isTech ? '深色' : { light: '浅色', dark: '深色', system: '跟随系统' }[theme.appearance])
const directory = ref(null)
const input = ref(null)
const filterButton = ref(null)
const appearanceBack = ref(null)
const scrolled = ref(false)
const appearanceScrolled = ref(false)
const expanded = ref(false)
const query = ref('')
const category = ref('all')
const interacted = ref(false)
watch([query, category, expanded], () => { interacted.value = true }, { once: true })
const categories = [
  { id: 'all', label: '全部' }, { id: 'core', label: '核心服务' }, { id: 'prefs', label: '偏好与隐私' }
]
const currentCategory = computed(() => categories.find(item => item.id === category.value).label)
const aliases = {
  PositionList: '职位 找工作 求职 招聘 岗位 工作机会',
  ProgressQuery: '流程查询 投递进度 应聘 面试',
  MyResumes: '个人简历 履历 CV',
  Subscribe: '生活早报 天气 邮件 邮箱 订阅',
  PortalMusic: '听歌 歌曲 音乐 播放 歌单',
  AiAssistant: 'AI 问数 小云 智能问答 人工智能'
}
const keyword = computed(() => query.value.normalize('NFKC').trim().toLowerCase())
const filtered = computed(() => Boolean(keyword.value) || category.value !== 'all')
function matches(...terms) {
  return !keyword.value || terms.join(' ').toLowerCase().includes(keyword.value)
}
const core = computed(() => category.value === 'prefs' ? [] : phoneServices.filter(
  item => matches(item.title, item.label, aliases[item.name])
))
// 从无 Dock 的工作区打开时保留五个导航入口。输入法显隐不改变入口集合。
const includeTabs = props.withTabs
const tabs = computed(() => includeTabs && category.value === 'all'
  ? phoneTabs.filter(item => matches(item.title, item.label)) : [])
const groups = computed(() => {
  if (category.value === 'core') return []
  const preferences = [
    { icon: 'settings', label: '系统设置', keywords: '配置 偏好', action: () => emit('settings') },
    { icon: 'appearance', label: '外观设置', keywords: '主题 深色 浅色 暗黑 夜间 明暗 配色 跟随系统 水墨 科技 轻白 背景动效',
      hint: appearanceLabel.value, action: () => emit('appearance') }
  ]
  if (auth.isLoggedIn) preferences.unshift({
    icon: 'assistant', label: '小云悬浮助手', keywords: 'AI 问数 智能助手 人工智能', hint: '随叫随到', action: () => emit('assistant')
  })
  const legal = [
    { icon: 'privacy', label: '隐私政策', href: '/privacy' },
    { icon: 'terms', label: '用户服务协议', href: '/terms', keywords: '条款' },
    { icon: 'about', label: '关于云门户 · 检查更新', keywords: '版本 升级 客户端', hint: appVersion && 'v' + appVersion,
      action: () => { emit('close'); checkUpdate() } }
  ]
  return [
    { id: 'preferences', label: '偏好设置', rows: preferences },
    { id: 'legal', label: '关于与隐私', navLabel: '服务与隐私', rows: legal }
  ].map(group => ({ ...group, rows: group.rows.filter(row => matches(row.label, row.keywords)) }))
    .filter(group => group.rows.length)
})
const count = computed(() => core.value.length + tabs.value.length + groups.value.reduce((n, g) => n + g.rows.length, 0))

function clearQuery() {
  query.value = ''
  input.value.focus({ preventScroll: true })
}
function reset() {
  category.value = 'all'
  expanded.value = false
  query.value = ''
  directory.value.scrollTop = 0
  filterButton.value.focus({ preventScroll: true })
}
function back() {
  if (query.value) {
    query.value = ''
    input.value.blur()
  } else if (expanded.value || filtered.value) reset()
  else if (document.activeElement === input.value) input.value.blur()
  else emit('close')
}
defineExpose({ back })

watch(() => props.appearance, open => {
  appearanceScrolled.value = false
  if (open) appearanceBack.value?.focus({ preventScroll: true })
}, { flush: 'post' })

function restoreAppearanceFocus() {
  // 等浏览器恢复下层 visibility，避免抢走用户已经移动的焦点。
  requestAnimationFrame(() => {
    if (!props.appearance && document.activeElement === document.body) {
      directory.value?.querySelector('[aria-controls="site-appearance"]')?.focus({ preventScroll: true })
    }
  })
}

function deactivate(el) {
  el.inert = true
}
// Vue 逐项移除元素，需在第一个元素脱离布局之前一起记录旧坐标。
const positions = new WeakMap()
watch([keyword, category, expanded], () => {
  if (reduced.value) return
  const items = directory.value.querySelectorAll('.service-results > *, .service-results nav > *')
  for (const el of items) {
    if (el.inert) continue
    positions.set(el, { left: el.offsetLeft + 'px', top: el.offsetTop + 'px', width: el.offsetWidth + 'px' })
  }
})
function freezePosition(el) {
  deactivate(el)
  if (!reduced.value) Object.assign(el.style, positions.get(el))
}
</script>
