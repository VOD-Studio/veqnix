<template>
  <div class="position-list">
    <header class="position-list__intro">
      <div class="page-container position-list__intro-inner">
        <YunduArt v-if="yundu" class="yd-page-art" scene="mountain" />
        <InkPageTitle seal="职">机会刊</InkPageTitle>
        <p>查找开放职位，按岗位、技能或职位描述筛选。</p>
        <form class="position-list__search" data-search-field role="search" @submit.prevent="browseJobs">
          <AppIcon name="search" :size="16" />
          <input
            v-model.trim="keyword"
            ref="searchInput"
            type="search"
            placeholder="搜索职位或技能关键词"
            aria-label="搜索职位或技能关键词"
          />
          <button v-if="keyword" type="button" aria-label="清除搜索" @click="clearKeyword">
            <AppIcon name="close" :size="17" />
          </button>
        </form>
        <a class="position-list__browse-link" href="#position-results">
          浏览职位 <AppIcon name="chevron-down" :size="14" />
        </a>
      </div>
    </header>

    <aside class="position-list__services">
      <h2>求职服务</h2>
      <router-link to="/my-resumes">
        <CloudGlyph v-if="theme.isCloud" name="book" :size="30" />
        <AppIcon v-else name="file" :size="21" />我的简历 <AppIcon name="chevron-right" :size="16" />
      </router-link>
      <router-link to="/progress">
        <CloudGlyph v-if="theme.isCloud" name="compass" :size="30" />
        <AppIcon v-else name="chart" :size="21" />投递进度 <AppIcon name="chevron-right" :size="16" />
      </router-link>
    </aside>
    <div v-if="!appPhone" id="position-popularity" class="page-container position-list__ranking">
      <PopularPositions :compact="theme.isCloud || (wide && theme.isPorcelain)" />
    </div>

    <details v-else class="page-container android-ranking">
      <summary><ServiceIcon name="briefcase" />热门投递<AppIcon name="chevron-down" /></summary>
      <PopularPositions />
    </details>
    <section id="position-results" class="page-container position-list__content" aria-label="职位列表" tabindex="-1">
      <div class="position-list__tools">


        <nav class="position-list__categories" aria-label="职位类别"
             v-sliding-highlight="{ items: 'button', selected: 'button[aria-pressed=true]' }">
          <button
            v-for="item in categories"
            :key="item"
            type="button"
            :class="{ 'is-active': category === item }"
            :aria-pressed="category === item"
            @click="category = item"
          >
            {{ item }}
          </button>
        </nav>
      </div>

      <div v-if="!loading && !error" class="position-list__results-summary" role="status">
        <p :key="appPhone ? filtered.length : category">{{ filtered.length }} 个{{ keyword || category !== ALL ? '匹配的' : '' }}开放职位</p>
      </div>

      <div v-if="loading" class="position-list__grid" aria-busy="true" aria-label="职位加载中">
        <SkeletonBlock v-for="n in 6" :key="n" height="108px" />
      </div>

      <EmptyState v-else-if="error" title="机会刊暂时无法打开" :description="error">
        <template #action>
          <AppButton @click="load">重新加载</AppButton>
        </template>
      </EmptyState>

      <EmptyState
        v-else-if="!filtered.length"
        :title="positions.length ? '没有找到符合条件的职位' : '暂无开放职位'"
        :description="positions.length ? '试试更短的关键词，或调整职位类别。' : ''"
      >
        <template v-if="positions.length" #action>
          <AppButton type="plain" @click="resetFilter">清除筛选</AppButton>
        </template>
      </EmptyState>

      <div v-else class="position-list__grid">
        <PositionCard v-for="(item, index) in filtered" :key="item.id" v-content-arrival="restoringVisit ? false : index"
                      class="position-list__entry" :position="item"
                      :shared-instance="`position-results:${item.id}`" />
      </div>

      <aside class="position-list__progress-note">
        <AppIcon name="file" :size="18" />
        <div>
          <h2>已经投递？</h2>
          <p>用投递后的进度链接或流程编号查询。</p>
        </div>
        <router-link to="/progress">查询进度 <AppIcon name="arrow-right" :size="14" /></router-link>
      </aside>
    </section>
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'

const yundu = useYundu()
function browseJobs() {
  document.getElementById('position-results')?.focus()
}

import { useThemeStore } from '@/screen/app/store/theme'
import { inApp } from '@/screen/shared/native'
import { useMediaQuery } from '@vueuse/core'
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { onBeforeRouteLeave, useRoute } from 'vue-router'
import { fetchEnabledPositions } from '@/screen/entities/position/api'
import { vContentArrival } from '@/screen/features/content-motion/arrival'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import PopularPositions from '@/screen/features/position/PopularPositions.vue'
import CloudGlyph from '@/screen/widgets/CloudGlyph.vue'
import PositionCard from '@/screen/widgets/PositionCard.vue'
import InkPageTitle from '@/screen/widgets/ink/InkPageTitle.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import ServiceIcon from '@/screen/shared/ui/ServiceIcon.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import EmptyState from '@/screen/shared/ui/EmptyState.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'

const theme = useThemeStore()
const wide = useMediaQuery('(min-width: 960px)')
const appPhone = inApp && useMediaQuery('(max-width: 767px)')
const ALL = '全部'
const route = useRoute()
const visit = history.state?.positionListVisit?.path === route.fullPath ? history.state.positionListVisit : null
const restoringVisit = ref(Boolean(visit))
const positions = ref([])
const loading = ref(true)
const error = ref('')
const keyword = ref(visit?.keyword ?? (typeof route.query.kw === 'string' ? route.query.kw : ''))
const category = ref(visit?.category ?? ALL)
const searchInput = ref(null)

const categories = computed(() => {
  const values = new Set(positions.value.map((position) => position.category).filter(Boolean))
  return [ALL, ...values]
})

const filtered = computed(() => {
  const value = keyword.value.toLowerCase()
  return positions.value.filter((position) => {
    const matchesCategory = category.value === ALL || position.category === category.value
    const matchesKeyword = !value || [position.name, position.company, position.city, position.requiredSkills, position.requirements]
      .some((field) => String(field || '').toLowerCase().includes(value))
    return matchesCategory && matchesKeyword
  })
})

function resetFilter() {
  category.value = ALL
  clearKeyword()
}

function clearKeyword() {
  keyword.value = ''
  searchInput.value?.focus()
}

async function load() {
  loading.value = true
  error.value = ''
  try {
    positions.value = (await fetchEnabledPositions()) || []
    if (!categories.value.includes(category.value)) category.value = ALL
  } catch (exception) {
    error.value = navigator.onLine
      ? exception.message || '网络异常，请稍后重试'
      : '当前离线。联网后重新加载机会刊。'
  } finally {
    loading.value = false
  }
}

watch(
  [() => route.query, () => route.fullPath],
  ([query, path], [previousQuery, previousPath]) => {
    if (route.name !== 'PositionList') return
    // 指令台可原地发起同一 URL 的搜索。与关键词无关的地址变化保留当前筛选。
    if (query.kw === previousQuery.kw && path !== previousPath) return
    keyword.value = typeof query.kw === 'string' ? query.kw : ''
    category.value = ALL
  }
)

function positionLink(id) {
  return document.querySelector(`[data-job-id="${CSS.escape(String(id))}"]`)
}

onBeforeRouteLeave((to) => {
  if (to.name !== 'JobDetail') return
  const id = to.params.id
  history.replaceState({
    ...history.state,
    positionListVisit: {
      path: route.fullPath,
      id,
      keyword: keyword.value,
      category: category.value,
      top: positionLink(id)?.getBoundingClientRect().top ?? 80,
      scroll: window.scrollY
    }
  }, '')
})

onMounted(async () => {
  await load()
  if (!visit || route.fullPath !== visit.path || error.value) {
    restoringVisit.value = false
    return
  }
  await nextTick()
  const row = positionLink(visit.id)
  window.scrollTo({ top: row ? window.scrollY + row.getBoundingClientRect().top - visit.top : visit.scroll, behavior: 'instant' })
  row?.focus({ preventScroll: true })
  restoringVisit.value = false
})
</script>

<style scoped>
.position-list {
  --position-width: 920px;
  --position-muted: var(--portal-muted, var(--screen-text-secondary));
  --position-text: var(--portal-text, var(--screen-text-primary));
  --position-border: var(--portal-border, var(--screen-border-color));
  --position-soft: var(--portal-soft, var(--screen-bg-soft));
  --position-accent: var(--portal-accent, var(--screen-color-accent));
}

.position-list .position-list__intro-inner,
.position-list .position-list__ranking,
.position-list .position-list__content {
  max-width: var(--position-width);
  margin-inline: auto;
}

.position-list__intro-inner { padding-block: clamp(28px, 5vw, 64px) 12px; }
.position-list .position-list__ranking { padding-block: 0 clamp(14px, 2vw, 28px); }

.position-list__intro h1 {
  color: var(--position-text);
  font-family: var(--portal-serif, var(--screen-font-serif));
  font-size: clamp(36px, 5vw, 60px);
  font-weight: 600;
  line-height: 1.25;
}

.position-list__intro p {
  margin-top: 12px;
  color: var(--position-muted);
  font-size: 15px;
  line-height: 1.7;
}

.position-list__browse-link {
  display: inline-flex;
  min-height: 44px;
  align-items: center;
  gap: 6px;
  color: var(--position-accent);
  font-size: 14px;
  font-weight: 620;
}
.position-list__browse-link:hover { text-decoration: underline; text-underline-offset: 4px; }
:is(.position-list__ranking, .position-list__content) { scroll-margin-top: calc(var(--screen-nav-height, 64px) + 16px); }

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .position-list__intro {
  background-image: var(--portal-ink-wash, none);
}

.position-list__content { padding-bottom: 70px; }

.position-list__tools {
  display: grid;
  justify-items: start;
  gap: 14px;
  padding-block: 10px 21px;
  border-bottom: 1px solid var(--position-border);
}

.position-list__search {
  display: flex;
  width: min(100%, 390px);
  min-height: 44px;
  align-items: center;
  gap: 10px;
  padding-inline: 14px 7px;
  color: var(--position-muted);
  background: var(--position-soft);
  border: 1px solid transparent;
  border-radius: 999px;
}

.position-list__search:focus-within { border-color: var(--position-accent); }

.position-list__search input {
  min-width: 0;
  min-height: 44px;
  flex: 1;
  color: var(--position-text);
  background: transparent;
  border: 0;
  outline: 0;
  font-size: 16px;
}

.position-list__search input::placeholder { color: var(--position-muted); }
.position-list__search input::-webkit-search-cancel-button { display: none; }

.position-list__search button {
  display: grid;
  width: 40px;
  height: 40px;
  place-items: center;
  color: var(--position-muted);
  border-radius: 50%;
}

.position-list__categories {
  --sliding-highlight-background: var(--position-soft);
  --sliding-highlight-radius: 999px;
  --sliding-selected-background: var(--position-soft);
  --sliding-selected-radius: var(--sliding-highlight-radius);
  --sliding-selected-shadow: inset 0 0 0 1px var(--position-border);
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.position-list__categories button {
  position: relative;
  min-height: 38px;
  padding: 0 14px;
  color: var(--position-muted);
  border: 1px solid transparent;
  border-radius: 999px;
  font-size: 14px;
  overflow-wrap: anywhere;
}

.position-list__categories button.is-active {
  color: var(--position-text);
  font-weight: 600;
}

.position-list__results-summary {
  padding-block: 15px 10px;
  color: var(--position-muted);
  font-size: 13px;
}

.position-list__grid {
  display: grid;
  min-width: 0;
  grid-template-columns: minmax(0, 1fr);
}

.position-list .position-list__grid .position-list__entry {
  position: relative;
  min-height: 108px;
  padding-inline: 0 4px;
  background: transparent;
  border: 0;
  border-bottom: 1px solid var(--position-border);
  border-radius: 0;
  box-shadow: none;
  translate: none;
}

.position-list .position-list__grid .position-list__entry:is(:hover, :focus-visible) {
  box-shadow: none;
  background: var(--position-soft);
  border-color: var(--position-border);
}
.position-list__grid .position-list__entry:focus-visible { outline-offset: -3px; }
.position-list__grid[aria-busy='true'] { gap: 10px; padding-top: 20px; }

.position-list__progress-note {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 10px;
  margin-top: clamp(32px, 6vw, 53px);
  padding: 13px 16px;
  color: var(--position-muted);
  background: var(--position-soft);
  border: 1px solid var(--position-border);
  border-radius: 12px;
}

.position-list__progress-note p { font-size: 13px; }

.position-list__progress-note h2 {
  color: var(--position-text);
  font-size: 15px;
  line-height: 1.55;
}

.position-list__progress-note a {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  min-height: 44px;
  margin-left: auto;
  width: fit-content;
  color: var(--position-accent);
  font-size: 14px;
}

html[data-portal-theme='tech'] .position-list__intro h1 {
  font-family: var(--portal-sans);
  font-weight: 650;
}
html[data-portal-theme='tech'] .position-list__intro h1::before {
  display: block;
  width: 48px;
  height: 2px;
  margin-bottom: 15px;
  content: '';
  background: var(--position-accent);
}
html[data-portal-theme='tech'] .position-list__search {
  background: var(--portal-surface);
  border-color: var(--position-border);
  border-radius: 9px;
}
html[data-portal-theme='tech'] .position-list__search:focus-within {
  border-color: var(--position-accent);
}
html[data-portal-theme='tech'] .position-list__categories {
  --sliding-highlight-radius: 7px;
  --sliding-selected-background: var(--portal-accent-soft);
  --sliding-selected-shadow: inset 0 0 0 1px color-mix(in srgb, var(--position-accent) 45%, var(--position-border));
}
html[data-portal-theme='tech'] .position-list__categories button { border-radius: 7px; }
html[data-portal-theme='tech'] .position-list__categories button.is-active {
  color: var(--position-accent);
}
html[data-portal-theme='tech'] .position-list__progress-note {
  border-inline-start: 2px solid var(--position-accent);
  border-radius: 0 8px 8px 0;
}

@media (prefers-reduced-motion: no-preference) {
  .position-list__intro-inner {
    animation: position-heading-open 630ms var(--portal-motion-ease, ease-out) backwards;
  }

  .position-list__tools {
    animation: position-content-ready 410ms var(--portal-motion-ease, ease-out) backwards;
  }
  .position-list__tools { position: relative; animation-delay: 130ms; }

  .position-list__tools::after {
    position: absolute;
    inset: auto 0 -1px;
    height: 2px;
    background: linear-gradient(90deg, var(--position-accent), transparent 82%);
    content: '';
    opacity: .45;
    transform-origin: left;
    animation: position-filter-rule 960ms var(--portal-motion-ease, ease-out) 140ms backwards;
    pointer-events: none;
  }

  html[data-portal-theme='tech'] .position-list__tools::after { transform-origin: right; }

  .position-list__search,
  .position-list__categories button {
    transition: color 150ms ease, border-color 150ms ease, background-color 150ms ease, box-shadow 150ms ease;
  }
  .position-list__results-summary p {
    animation: position-count-register 400ms var(--portal-motion-ease, ease-out) backwards;
  }
  @supports (animation-timeline: view()) {
    .position-list__progress-note:not(:focus-within) {
      animation: position-note-in 1s var(--portal-motion-ease, ease-out) both;
      animation-timeline: view();
      animation-range: entry 0% entry 90%;
    }
  }
}

@keyframes position-heading-open {
  from { opacity: .35; translate: 0 22px; }
}

@keyframes position-count-register {
  from { opacity: .35; translate: 0 7px; }
}

@keyframes position-content-ready {
  from { opacity: .42; }
}

@keyframes position-filter-rule {
  from { opacity: 0; scale: .04 1; }
  50% { opacity: .85; }
  to { opacity: .45; scale: 1 1; }
}

@keyframes position-note-in {
  from { opacity: .45; translate: 0 18px; }
}

@media (min-width: 780px) {
  .position-list__tools {
    grid-template-columns: minmax(250px, 0.85fr) minmax(0, 1fr);
    align-items: center;
  }
  .position-list__categories { justify-self: end; justify-content: flex-end; }
}

@media (max-width: 560px) {
  .position-list__categories button { min-height: 44px; }
  .position-list__progress-note a { margin-left: 28px; }
}


.position-list__services { display: none; }
.position-list__intro-inner .position-list__search { width: min(100%, 415px); margin-top: 16px; }
.position-list .position-list__tools { grid-template-columns: minmax(0,1fr); }
html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .position-list { --position-accent: color-mix(in srgb, var(--portal-accent), var(--portal-text) 22%); }
html[data-portal-theme='porcelain'] .position-list__intro-inner {
  background: linear-gradient(98deg,var(--portal-accent-soft) 34%,transparent 83%),url('/images/carousel/jobs-studio.webp') right center/60% auto no-repeat;
  border-radius: 22px; padding: 30px 38px 18px;
}
.position-list__intro .position-list__browse-link { color: var(--position-accent); }
@media (min-width: 960px) {
  html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .position-list {
    width: min(1200px, 100% - 56px); margin: 28px auto 64px; display:grid;
    grid-template-columns:minmax(0,2.45fr) minmax(260px,1fr);
    grid-template-rows: auto auto 1fr; gap:20px; align-items:start;
  }
  .position-list__intro { grid-column: 1/-1; }
  html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .position-list :is(.position-list__intro-inner,.position-list__content,.position-list__ranking,.position-list__services) { width:100%; max-width:none; min-width:0; }
  html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .position-list :is(.position-list__content,.position-list__services,.position-list__ranking) {
    padding: 20px 26px; background:var(--portal-surface); border:1px solid var(--portal-border); border-radius:20px;
  }
  html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .position-list__content { grid-column:1; grid-row:2/4; }
  html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .position-list__services { grid-column:2; display:grid; gap:8px; }
  .position-list__services h2 { font-size:18px; margin: 2px 0 10px; }
  .position-list__services a { display:flex; gap:12px; align-items:center; min-height:54px; font-weight:600; }
  .position-list__services a svg:first-child { color:var(--position-accent); }
  .position-list__services a svg:last-child { margin-left:auto; }
  html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .position-list__ranking { grid-column:2; overflow:auto; }
}
@media(max-width:959px){
  html[data-portal-theme='porcelain'] .position-list .position-list__intro-inner { width:calc(100% - 32px); margin:16px auto; padding:20px 18px 8px; background:var(--portal-accent-soft); }
}


html[data-portal-theme='porcelain'] .position-list .position-list__intro-inner :deep(h1) { font-size: clamp(28px,3vw,36px); }
html[data-portal-theme='porcelain'] .position-list__categories { justify-self:start; }
html[data-portal-theme='porcelain'] .position-list__intro-inner .position-list__search { border-radius:12px; }
@media(min-width:1120px){
  html[data-portal-theme='porcelain'] .position-list__intro-inner .position-list__search { display:inline-flex; vertical-align: middle; margin-bottom:16px; }
  html[data-portal-theme='porcelain'] .position-list__browse-link { vertical-align: middle; margin-left:12px; border-radius:12px; padding:0 16px; background:#6144e9; color:white; }
}
</style>
