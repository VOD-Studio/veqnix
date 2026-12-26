<template>
  <div class="vx-page vx-jobs-page">
    <VxTopBar mode="detail" title="机会刊" :edge-fade="edgeFade">
      <template #actions>
        <VxGlass
          tag="button"
          type="button"
          kind="thin"
          class="vx-top-icon-btn vx-tap"
          :radius="22"
          :aria-label="searchOpen ? '收起搜索' : '搜索职位'"
          @click="toggleSearch"
        >
          <VxIcon :name="searchOpen ? 'x' : 'search'" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <!-- 内联职位检索（16px 防止缩放，支持职位/公司/城市/技能/职位要求） -->
    <div v-if="searchOpen" class="vx-job-search" role="search">
      <VxIcon name="search" :size="18" class="vx-js-ic" />
      <input
        ref="searchRef"
        v-model.trim="kw"
        type="search"
        enterkeyhint="search"
        placeholder="搜职位、公司、城市或职位要求"
        aria-label="搜索职位或技能关键词"
        class="vx-js-input"
      />
      <button v-if="kw" type="button" class="vx-js-clear" aria-label="清除关键词" @click="kw = ''">
        <VxIcon name="x" :size="16" />
      </button>
    </div>

    <!-- 已经投递？查询进度入口（K1） -->
    <router-link to="/progress" class="vx-card vx-progress-banner vx-tap">
      <VxGlassIcon name="progress" :size="36" />
      <div class="vx-pb-copy">
        <strong class="vx-row-title">已经投递？查询进度</strong>
        <span class="vx-caption">查看筛选进度、核对信息或参加在线笔试</span>
      </div>
      <VxIcon name="chevron-right" :size="18" class="vx-js-ic" />
    </router-link>

    <!-- 热门投递榜单（最多 10 个，含投递数与独立失败重试） -->
    <section id="popular-positions" class="vx-pop-sec">
      <div class="vx-sec-head" style="margin-top: 0;">
        <h2>热门投递</h2>
        <span class="vx-caption">按累计投递数排名</span>
      </div>
      <div v-if="popularLoading && !popularJobs.length" class="vx-skel" style="height: 112px; border-radius: 22px;"></div>
      <div v-else-if="popularError" class="vx-card vx-pop-err" role="status">
        <span class="vx-callout" style="color: var(--sub);">榜单暂时无法加载。</span>
        <button type="button" class="vx-btn-soft sm" @click="loadPopular">重试</button>
      </div>
      <div v-else-if="popularJobs.length" class="vx-pop-strip">
        <button
          v-for="(item, idx) in popularJobs.slice(0, 10)"
          :key="item.id"
          type="button"
          class="vx-card vx-pop-card vx-tap"
          @click="openJob(item)"
        >
          <div class="vx-pop-top">
            <span class="vx-pop-rank" :class="{ 'is-top': idx < 3 }">#{{ idx + 1 }}</span>
            <span class="vx-caption">{{ formatCount(item.applicationCount) }} 次投递</span>
          </div>
          <strong class="vx-row-title vx-ellipsis">{{ item.name }}</strong>
          <span class="vx-caption vx-ellipsis">{{ item.salaryRange || item.category || '正在招聘' }}</span>
        </button>
      </div>
    </section>

    <div v-if="loading" class="vx-skel-col">
      <div class="vx-skel" style="height: 210px; border-radius: 30px;"></div>
      <div class="vx-skel" style="height: 40px; border-radius: 20px; margin-top: 16px;"></div>
      <div v-for="i in 4" :key="i" class="vx-skel" style="height: 68px; border-radius: 20px; margin-top: 10px;"></div>
    </div>

    <VxStateView
      v-else-if="loadError"
      icon="job"
      :icon-size="140"
      title="职位列表暂时无法加载"
      :desc="loadError"
      primary-label="重新加载"
      @primary="loadPositions"
    />

    <VxStateView
      v-else-if="!jobs.length"
      icon="job"
      :icon-size="148"
      title="暂时没有在招职位"
      desc="稍后再来逛逛，或者先完善一份简历"
      primary-label="去整理简历"
      @primary="router.push('/my-resumes')"
    />

    <template v-else>
      <!-- 本周头条大卡 -->
      <article
        v-if="heroJob && !kw && activeCategory === 'all'"
        class="vx-jobs-hero vx-tap"
        :data-job-id="heroJob.id"
        @click="openJob(heroJob)"
      >
        <div class="vx-jh-top">
          <span class="vx-caption vx-jh-kicker">本周头条</span>
          <span v-if="heroJob.headcount" class="vx-caption vx-jh-kicker">招 {{ heroJob.headcount }} 人</span>
        </div>

        <div class="vx-jh-mid">
          <div class="vx-jh-copy">
            <h1 class="vx-jh-title">{{ heroJob.name }}</h1>
            <p class="vx-callout vx-jh-sub">{{ jobMetaLine(heroJob) }}</p>
            <p v-if="heroBrief" class="vx-callout vx-jh-brief">{{ heroBrief }}</p>
          </div>
          <div class="vx-jh-art" aria-hidden="true">
            <VxGlassIcon name="job" :size="104" />
          </div>
        </div>

        <div class="vx-jh-foot">
          <span class="vx-jh-salary">{{ heroJob.salaryRange || '面议' }}</span>
          <span class="vx-jh-go" aria-hidden="true">
            <VxIcon name="arrow-right" :size="22" />
          </span>
        </div>
      </article>

      <!-- 分类与已收藏筛选胶囊 -->
      <div class="vx-chips vx-jobs-chips" role="tablist" aria-label="职位分类">
        <button
          v-for="cat in categoryTabs"
          :key="cat.key"
          type="button"
          class="vx-chip is-card"
          :class="{ 'is-active': activeCategory === cat.key }"
          @click="activeCategory = cat.key"
        >
          {{ cat.label }}
        </button>
      </div>

      <!-- 职位列表 -->
      <div v-if="filteredJobs.length" class="vx-job-list" role="region" aria-label="职位列表">
        <button
          v-for="job in filteredJobs"
          :key="job.id"
          type="button"
          class="vx-job-row vx-tap"
          :data-job-id="job.id"
          @click="openJob(job)"
        >
          <span class="vx-co-mark" aria-hidden="true">{{ companyChar(job) }}</span>
          <div class="vx-job-copy">
            <div class="vx-job-name-line">
              <strong class="vx-row-title vx-ellipsis">{{ job.name }}</strong>
              <VxIcon v-if="favoriteIds.has(String(job.id))" name="bookmark" :size="14" class="vx-fav-ic" />
            </div>
            <span class="vx-caption vx-ellipsis">{{ jobMetaLine(job) }}</span>
          </div>
          <span class="vx-job-salary">{{ job.salaryRange || '面议' }}</span>
        </button>
      </div>

      <p v-else class="vx-callout vx-empty-hint">
        {{ activeCategory === 'favorites' ? '还没有收藏过职位' : '没有找到匹配的职位' }}
      </p>
    </template>
  </div>
</template>

<script>
// 返回机会刊时保留上次筛选关键词、分类与滚动位置
let savedView = { kw: '', category: 'all', scrollTop: 0 }
</script>

<script setup>
import { computed, inject, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { fetchEnabledPositions, fetchPopularPositions } from '@/screen/entities/position/api'
import { WORK_MODE_TEXT } from '@/screen/entities/position/workMode'
import { fetchFavoritePositions } from '../api'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxStateView from '../components/VxStateView.vue'
import { useBackLayer } from '../composables/useBackLayer'

defineProps({ edgeFade: { type: Number, default: 0 } })

const router = useRouter()
const auth = useAuthStore()
const scrollerRef = inject('vx-scroller-ref', null)

const loading = ref(true)
const loadError = ref('')
const jobs = ref([])
const popularJobs = ref([])
const popularLoading = ref(true)
const popularError = ref(false)
const favoriteIds = ref(new Set())
const activeCategory = ref(savedView.category || 'all')
const kw = ref(savedView.kw || '')
const searchOpen = ref(Boolean(savedView.kw))
const searchRef = ref(null)
const numFmt = new Intl.NumberFormat('zh-CN')

function formatCount(n) {
  return numFmt.format(Number(n || 0))
}

const heroJob = computed(() => {
  if (!jobs.value.length) return null
  const topId = popularJobs.value[0]?.id
  if (topId != null) {
    const found = jobs.value.find((j) => String(j.id) === String(topId))
    if (found) return found
  }
  return jobs.value[0]
})

const heroBrief = computed(() => {
  const text = String(heroJob.value?.requirements || '').trim()
  if (!text) return ''
  const first = text.split(/\r?\n|。/)[0]?.trim() || ''
  return first.slice(0, 26)
})

const categoryTabs = computed(() => {
  const base = [{ key: 'all', label: '全部' }]
  if (auth.isLoggedIn) base.push({ key: 'favorites', label: '已收藏' })
  const seen = new Set()
  for (const j of jobs.value) {
    const c = (j.category || '').trim()
    if (c && !seen.has(c)) {
      seen.add(c)
      base.push({ key: c, label: c })
    }
  }
  return base
})

const filteredJobs = computed(() => {
  const q = kw.value.toLowerCase()
  const hideHeroId = (!q && activeCategory.value === 'all') ? heroJob.value?.id : null
  return jobs.value.filter((j) => {
    if (hideHeroId != null && String(j.id) === String(hideHeroId)) return false
    if (activeCategory.value === 'favorites' && !favoriteIds.value.has(String(j.id))) return false
    if (activeCategory.value !== 'all' && activeCategory.value !== 'favorites' && j.category !== activeCategory.value) return false
    if (!q) return true
    const hay = [j.name, j.company, j.city, j.category, j.requiredSkills, j.requirements].filter(Boolean).join(' ').toLowerCase()
    return hay.includes(q)
  })
})

function companyChar(job) {
  const src = (job.company || job.name || '职').trim()
  return src.charAt(0)
}

function jobMetaLine(job) {
  const parts = []
  if (job.company) parts.push(job.company)
  if (job.city) parts.push(job.city)
  else if (job.workMode && WORK_MODE_TEXT[job.workMode]) parts.push(WORK_MODE_TEXT[job.workMode])
  if (job.minWorkYears != null) {
    parts.push(Number(job.minWorkYears) > 0 ? `${job.minWorkYears} 年以上` : '经验不限')
  }
  return parts.join(' · ') || job.category || '正在招聘'
}

function toggleSearch() {
  searchOpen.value = !searchOpen.value
  if (searchOpen.value) nextTick(() => searchRef.value?.focus())
  else kw.value = ''
}

useBackLayer(searchOpen, () => {
  searchOpen.value = false
  kw.value = ''
})

function saveViewState() {
  savedView = {
    kw: kw.value,
    category: activeCategory.value,
    scrollTop: scrollerRef?.value?.scrollTop || 0
  }
}

function openJob(job) {
  saveViewState()
  // J1：对齐路由 job/:id（原 /jobs/:id 会进 404 并被原生白名单拦截）
  router.push(`/job/${job.id}`)
}

async function loadPopular() {
  popularLoading.value = true
  popularError.value = false
  try {
    const list = await fetchPopularPositions()
    popularJobs.value = Array.isArray(list) ? list : []
  } catch {
    popularError.value = true
  } finally {
    popularLoading.value = false
  }
}

async function loadPositions() {
  loading.value = true
  loadError.value = ''
  try {
    const tasks = [fetchEnabledPositions(100)]
    if (auth.isLoggedIn) tasks.push(fetchFavoritePositions())
    const [allRes, favRes] = await Promise.allSettled(tasks)
    if (allRes.status === 'fulfilled') {
      jobs.value = Array.isArray(allRes.value) ? allRes.value : []
    } else {
      jobs.value = []
      loadError.value = allRes.reason?.message || '请检查网络连接后重试'
    }
    if (favRes?.status === 'fulfilled' && Array.isArray(favRes.value)) {
      favoriteIds.value = new Set(favRes.value.map((x) => String(typeof x === 'object' ? x.id : x)))
    }
  } finally {
    loading.value = false
    if (savedView.scrollTop > 0) {
      nextTick(() => {
        if (scrollerRef?.value) scrollerRef.value.scrollTop = savedView.scrollTop
      })
    }
  }
}

onMounted(() => {
  loadPositions()
  loadPopular()
})

onBeforeUnmount(saveViewState)
</script>

<style scoped>
.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-job-search {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 46px;
  padding: 0 10px 0 14px;
  border-radius: 23px;
  background: var(--fill);
  margin-bottom: 14px;
}

.vx-js-ic { color: var(--sub); flex: none; }
.vx-js-input { flex: 1; min-width: 0; font-size: 16px; color: var(--ink); }
.vx-js-clear {
  width: 44px;
  height: 44px;
  margin-right: -6px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--sub);
}

.vx-progress-banner {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 16px;
  margin-bottom: 16px;
  text-decoration: none;
  color: var(--ink);
}

.vx-pb-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.vx-pop-sec {
  margin-bottom: 18px;
}

.vx-pop-err {
  padding: 14px 16px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.vx-pop-strip {
  display: flex;
  gap: 10px;
  overflow-x: auto;
  scrollbar-width: none;
  padding-bottom: 4px;
}
.vx-pop-strip::-webkit-scrollbar { display: none; }

.vx-pop-card {
  width: 176px;
  flex: none;
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  text-align: left;
}

.vx-pop-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}

.vx-pop-rank {
  font-size: 13px;
  font-weight: 800;
  color: var(--sub);
}
.vx-pop-rank.is-top { color: var(--on); }

.vx-skel-col { display: flex; flex-direction: column; }

.vx-jobs-hero {
  position: relative;
  overflow: hidden;
  border-radius: 30px;
  padding: 20px 22px 22px;
  background: linear-gradient(145deg, var(--own), var(--btn));
  margin-bottom: 18px;
  cursor: pointer;
}

.vx-jh-top {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 12px;
}

.vx-jh-kicker { font-weight: 600; color: var(--ink); }

.vx-jh-mid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 100px;
  gap: 8px;
  align-items: center;
}

.vx-jh-title {
  margin: 0 0 8px;
  font-size: 30px;
  line-height: 36px;
  font-weight: 800;
  letter-spacing: -0.03em;
  color: var(--ink);
}

.vx-jh-sub, .vx-jh-brief { margin: 0 0 4px; color: var(--sub); }

.vx-jh-foot {
  margin-top: 14px;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.vx-jh-salary {
  font-size: 20px;
  font-weight: 800;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.vx-jh-go {
  width: 44px;
  height: 44px;
  border-radius: 22px;
  background: var(--solid);
  color: var(--solidT);
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-jobs-chips { margin-bottom: 14px; }

.vx-job-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.vx-job-row {
  width: 100%;
  min-height: 68px;
  padding: 12px 14px;
  border-radius: 20px;
  background: var(--card);
  box-shadow: var(--vx-sh-card);
  display: flex;
  align-items: center;
  gap: 12px;
  text-align: left;
}

.vx-co-mark {
  width: 42px;
  height: 42px;
  border-radius: 14px;
  background: var(--own);
  color: var(--on);
  font-size: 18px;
  font-weight: 800;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
}

.vx-job-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.vx-job-name-line {
  display: flex;
  align-items: center;
  gap: 6px;
  min-width: 0;
}

.vx-fav-ic { color: var(--on); flex: none; }

.vx-job-salary {
  flex: none;
  font-size: 15px;
  font-weight: 700;
  color: var(--on);
  font-variant-numeric: tabular-nums;
}

.vx-empty-hint { text-align: center; padding: 28px 0; color: var(--sub); }
</style>
