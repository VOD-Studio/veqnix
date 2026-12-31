<template>
  <VxSheet fullscreen :open="open" title="全部服务" @close="emit('close')">
    <div class="vx-as-search">
      <VxIcon name="search" :size="18" class="vx-as-ic" />
      <input
        v-model="query"
        type="search"
        enterkeyhint="search"
        autocomplete="off"
        placeholder="搜索服务与功能…"
        aria-label="搜索服务与功能"
      />
      <button v-if="query" type="button" class="vx-as-clear" aria-label="清除关键词" @click="query = ''">
        <VxIcon name="x" :size="16" />
      </button>
    </div>

    <div class="vx-chips vx-as-cats" role="group" aria-label="服务分类">
      <button
        v-for="c in CATEGORIES"
        :key="c.id"
        type="button"
        class="vx-chip is-card"
        :aria-pressed="category === c.id"
        :class="{ 'is-active': category === c.id }"
        @click="category = c.id"
      >
        {{ c.label }}
      </button>
    </div>

    <section v-if="filteredCore.length" class="vx-as-sec">
      <h3 class="vx-as-heading">核心服务</h3>
      <div class="vx-as-grid">
        <button
          v-for="item in filteredCore"
          :key="item.name"
          type="button"
          class="vx-as-cell vx-tap"
          @click="go(item.path)"
        >
          <VxGlassIcon :name="ICON_MAP[item.name] || 'grid'" :size="52" />
          <span class="vx-callout vx-as-label">{{ item.title }}</span>
        </button>
      </div>
    </section>

    <section v-if="filteredPrefs.length" class="vx-as-sec">
      <h3 class="vx-as-heading">偏好与隐私</h3>
      <div class="vx-as-rows">
        <button
          v-for="row in filteredPrefs"
          :key="row.id"
          type="button"
          class="vx-as-row vx-tap"
          @click="runPref(row)"
        >
          <VxGlassIcon :name="row.icon" :size="36" />
          <span class="vx-row-title vx-as-row-label">{{ row.label }}</span>
          <span v-if="row.hint" class="vx-caption">{{ row.hint }}</span>
          <VxIcon name="chevron-right" :size="18" class="vx-as-arrow" />
        </button>
      </div>
    </section>

    <div v-if="!filteredCore.length && !filteredPrefs.length" class="vx-as-empty" role="status">
      <p class="vx-callout" style="margin: 0 0 10px; color: var(--sub);">没有找到匹配的服务</p>
      <button type="button" class="vx-btn-soft sm" @click="resetFilter">清除搜索</button>
    </div>
  </VxSheet>
</template>

<script setup>
import { computed, inject, ref, watch } from 'vue'
import { useEventBus } from '@vueuse/core'
import { useAuthStore } from '@/screen/app/store/auth'
import { useRouter } from 'vue-router'
import { phoneServices } from '@/screen/shared/data/mobileNav'
import { appVersion, checkUpdate } from '@/screen/shared/native'
import { useVeqnixThemeStore } from '../store/veqnixTheme'
import VxSheet from './VxSheet.vue'
import VxGlassIcon from './VxGlassIcon.vue'
import VxIcon from './VxIcon.vue'

const props = defineProps({
  open: { type: Boolean, default: false }
})
const emit = defineEmits(['close'])

const openPolicy = inject('open-policy', () => {})
const legacy = inject('vx-legacy-menu', ref(false))
const auth = useAuthStore()
const assistant = useEventBus('portal:assistant-toggle')
const router = useRouter()
const vxTheme = useVeqnixThemeStore()
const query = ref('')
const category = ref('all')

const CATEGORIES = [
  { id: 'all', label: '全部' },
  { id: 'core', label: '核心服务' },
  { id: 'prefs', label: '偏好与隐私' }
]

import { SERVICE_ICON_MAP as ICON_MAP } from '../design/serviceIcons'

const ALIASES = {
  PositionList: '职位 找工作 求职 招聘 岗位 工作机会 机会刊',
  ProgressQuery: '流程查询 投递进度 应聘 面试 进度',
  MyResumes: '个人简历 履历 CV 简历',
  Subscribe: '生活早报 天气 邮件 邮箱 订阅',
  PortalMusic: '听歌 歌曲 音乐 播放 歌单 云音乐',
  AiAssistant: 'AI 问数 小云 智能问答 人工智能 助手'
}

const keyword = computed(() => query.value.normalize('NFKC').trim().toLowerCase())

function matches(...terms) {
  return !keyword.value || terms.join(' ').toLowerCase().includes(keyword.value)
}

const filteredCore = computed(() => {
  if (category.value === 'prefs') return []
  return phoneServices.filter((item) => matches(item.title, item.label, ALIASES[item.name]))
})

const prefRows = computed(() => [
  ...(legacy.value && auth.isLoggedIn
    ? [{ id: 'assistant', label: '小云悬浮助手', icon: 'bot', terms: 'AI 问数', action: () => assistant.emit() }]
    : []),
  { id: 'appearance', label: '外观设置', icon: 'moon', hint: vxTheme.presetName, terms: '主题 配色 深色 浅色 动效 外观', path: { path: '/me', query: { tab: 'theme' } } },
  { id: 'settings', label: '系统设置', icon: 'gear', terms: '缓存 权限 麦克风 跨站 设置', path: { path: '/me', query: { tab: 'settings' } } },
  { id: 'updates', label: '版本札记', icon: 'update', hint: appVersion ? `v${appVersion}` : '', terms: '更新日志 版本 新功能', path: { path: '/me', query: { tab: 'updates' } } },
  { id: 'check-update', label: '检查更新', icon: 'update', hint: appVersion ? `v${appVersion}` : '', terms: '升级 新版本 更新', action: () => { checkUpdate() } },
  { id: 'privacy', label: '隐私政策', icon: 'shield', terms: '隐私 个人信息 权限 说明', action: () => openPolicy('privacy') },
  { id: 'terms', label: '用户服务协议', icon: 'terms', terms: '协议 条款 服务条款 法律', action: () => openPolicy('terms') }
])

const filteredPrefs = computed(() => {
  if (category.value === 'core') return []
  return prefRows.value.filter((row) => matches(row.label, row.terms))
})

function go(to) {
  emit('close')
  router.push(to)
}

function runPref(row) {
  if (row.action) {
    emit('close')
    row.action()
    return
  }
  go(row.path)
}

function resetFilter() {
  query.value = ''
  category.value = 'all'
}

watch(() => props.open, (v) => {
  if (v) {
    query.value = ''
    category.value = 'all'
  }
})
</script>

<style scoped>
.vx-as-search {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 46px;
  padding: 0 12px 0 14px;
  border-radius: 23px;
  background: var(--fill);
  margin-bottom: 12px;
}

.vx-as-ic {
  color: var(--sub);
  flex: none;
}

.vx-as-search input {
  flex: 1;
  min-width: 0;
  font-size: 16px;
  color: var(--ink);
}

.vx-as-clear {
  width: 44px;
  height: 44px;
  margin-right: -8px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--sub);
}

.vx-as-cats {
  margin-bottom: 14px;
}

.vx-as-sec {
  margin-bottom: 16px;
}

.vx-as-heading {
  margin: 0 0 10px 4px;
  font-size: 13px;
  font-weight: 600;
  color: var(--sub);
}

.vx-as-grid {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 14px 8px;
}

.vx-as-cell {
  min-height: 44px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
  padding: 4px;
}

.vx-as-label {
  color: var(--ink);
  font-weight: 500;
}

.vx-as-rows {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.vx-as-row {
  width: 100%;
  min-height: 52px;
  padding: 6px 8px;
  border-radius: 16px;
  display: flex;
  align-items: center;
  gap: 12px;
  text-align: left;
}

.vx-as-row-label {
  flex: 1;
  min-width: 0;
}

.vx-as-arrow {
  color: var(--sub);
  flex: none;
}

.vx-as-empty {
  text-align: center;
  padding: 28px 12px;
}
</style>
