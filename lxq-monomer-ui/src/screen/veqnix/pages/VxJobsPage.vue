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
          aria-label="已收藏职位"
          :aria-pressed="activeCategory === 'favorites'"
          @click="auth.isLoggedIn ? activeCategory = activeCategory === 'favorites' ? 'all' : 'favorites' : router.push('/login?redirect=/jobs')"
        >
          <VxIcon name="bookmark" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <!-- 内联职位检索（16px 防止缩放，支持职位/公司/城市/技能/职位要求） -->
    <div class="vx-job-search" role="search">
      <VxIcon name="search" :size="18" class="vx-js-ic" />
      <input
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
      <!-- 分类与已收藏筛选胶囊 -->
      <div class="vx-chips vx-jobs-chips" role="group" aria-label="职位分类">
        <button
          v-for="cat in categoryTabs"
          :key="cat.key"
          type="button"
          class="vx-chip is-card"
          :class="{ 'is-active': activeCategory === cat.key }"
          :aria-pressed="activeCategory === cat.key" @click="activeCategory = cat.key"
        >
          {{ cat.label }}
        </button>
      </div>

      <!-- 职位列表 -->
      <div v-if="filteredJobs.length" class="vx-job-list" role="region" aria-label="职位列表">
        <div class="vx-sec-head"><h2>在招职位</h2><span class="vx-caption">共 {{ filteredJobs.length }} 个</span></div>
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

    <nav class="vx-job-actions" aria-label="求职服务">
      <router-link to="/my-resumes" class="vx-btn-soft"><VxIcon name="file" :size="17" /> 我的简历</router-link>
      <router-link to="/progress" class="vx-btn-solid">投递进度 <VxIcon name="arrow-right" :size="17" /></router-link>
    </nav>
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
import VxIcon from '../components/VxIcon.vue'
import VxStateView from '../components/VxStateView.vue'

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
const numFmt = new Intl.NumberFormat('zh-CN')

function formatCount(n) {
  return numFmt.format(Number(n || 0))
}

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
  return jobs.value.filter((j) => {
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
    const tasks = [fetchEnabledPositions()]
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

.vx-jobs-chips { margin-bottom: 14px; }

.vx-job-list {
  display: flex;
  flex-direction: column;
  gap: 0;
  background: var(--card);
  border-radius: 20px;
  box-shadow: var(--vx-sh-card);
  padding: 8px 16px;
}
.vx-job-list .vx-sec-head { margin: 10px 0; }
.vx-job-actions { display: grid; grid-template-columns: 2fr 3fr; gap: 10px; margin: 18px 0; }
.vx-job-actions a { min-height: 46px; display: flex; align-items: center; justify-content: center; gap: 6px; }
.vx-job-row + .vx-job-row { border-top: 1px solid var(--fill); }
.vx-job-list .vx-job-row { background: transparent; border-radius: 0; box-shadow: none; padding: 14px 0; min-height: 80px; }
.vx-job-row:nth-child(3n) .vx-co-mark { background: #dcf8ef; color: #126f63; }
.vx-job-row:nth-child(3n+1) .vx-co-mark { background: #e5efff; color: #265aca; }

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

.vx-job-actions { position:sticky; bottom:0; z-index:3; background:var(--card); padding:10px 12px max(12px, var(--vx-safe-bottom)); border-radius:16px; box-shadow:0 -3px 20px rgb(25 29 83 / .06); }
.vx-job-list .vx-job-row { scroll-margin-bottom:90px; }
</style>
