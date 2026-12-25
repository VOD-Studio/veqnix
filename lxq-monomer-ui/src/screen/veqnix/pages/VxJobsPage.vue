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

    <!-- 内联职位检索 -->
    <div v-if="searchOpen" class="vx-job-search">
      <VxIcon name="search" :size="18" class="vx-js-ic" />
      <input
        ref="searchRef"
        v-model.trim="kw"
        type="search"
        placeholder="搜职位、公司或城市"
        class="vx-js-input"
      />
      <button v-if="kw" type="button" class="vx-js-ic" @click="kw = ''">
        <VxIcon name="x" :size="16" />
      </button>
    </div>

    <div v-if="loading" class="vx-skel-col">
      <div class="vx-skel" style="height: 232px; border-radius: 30px;"></div>
      <div class="vx-skel" style="height: 40px; border-radius: 20px; margin-top: 16px;"></div>
      <div v-for="i in 4" :key="i" class="vx-skel" style="height: 68px; border-radius: 20px; margin-top: 10px;"></div>
    </div>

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
      <!-- 本周头条大卡（AppJobs 1:1 复刻） -->
      <article
        v-if="heroJob && !kw && activeCategory === 'all'"
        class="vx-jobs-hero vx-tap"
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
            <VxGlassIcon name="job" :size="108" />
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
          class="vx-chip"
          :class="{ 'is-active': activeCategory === cat.key }"
          @click="activeCategory = cat.key"
        >
          {{ cat.label }}
        </button>
      </div>

      <!-- 职位列表（无分割线） -->
      <div v-if="filteredJobs.length" class="vx-job-list">
        <button
          v-for="job in filteredJobs"
          :key="job.id"
          type="button"
          class="vx-job-row vx-tap"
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

<script setup>
import { computed, nextTick, onMounted, ref } from 'vue'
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

defineProps({ edgeFade: { type: Number, default: 0 } })

const router = useRouter()
const auth = useAuthStore()

const loading = ref(true)
const jobs = ref([])
const popularId = ref(null)
const favoriteIds = ref(new Set())
const activeCategory = ref('all')
const searchOpen = ref(false)
const kw = ref('')
const searchRef = ref(null)

const heroJob = computed(() => {
  if (!jobs.value.length) return null
  if (popularId.value != null) {
    const found = jobs.value.find((j) => String(j.id) === String(popularId.value))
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
    const hay = [j.name, j.company, j.city, j.category, j.requiredSkills].filter(Boolean).join(' ').toLowerCase()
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
  return parts.join('，') || job.category || '正在招聘'
}

function toggleSearch() {
  searchOpen.value = !searchOpen.value
  if (searchOpen.value) nextTick(() => searchRef.value?.focus())
  else kw.value = ''
}

function openJob(job) {
  router.push(`/jobs/${job.id}`)
}

onMounted(async () => {
  loading.value = true
  try {
    const tasks = [fetchEnabledPositions(100), fetchPopularPositions()]
    if (auth.isLoggedIn) tasks.push(fetchFavoritePositions())
    const [allRes, popRes, favRes] = await Promise.allSettled(tasks)
    jobs.value = allRes.status === 'fulfilled' && Array.isArray(allRes.value) ? allRes.value : []
    if (popRes.status === 'fulfilled' && Array.isArray(popRes.value) && popRes.value[0]?.id) {
      popularId.value = popRes.value[0].id
    }
    if (favRes?.status === 'fulfilled' && Array.isArray(favRes.value)) {
      favoriteIds.value = new Set(favRes.value.map((x) => String(typeof x === 'object' ? x.id : x)))
    }
  } finally {
    loading.value = false
  }
})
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
  height: 46px;
  padding: 0 14px;
  border-radius: 23px;
  background: var(--fill);
  margin-bottom: 16px;
}

.vx-js-ic { color: var(--sub); }
.vx-js-input { flex: 1; min-width: 0; font-size: 15px; color: var(--ink); }

.vx-skel-col {
  display: flex;
  flex-direction: column;
}

/* 本周头条大卡 */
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
  margin-bottom: 14px;
}

.vx-jh-kicker {
  font-weight: 600;
  color: var(--ink);
}

.vx-jh-mid {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 104px;
  gap: 8px;
  align-items: center;
}

.vx-jh-title {
  margin: 0 0 10px;
  font-size: 34px;
  line-height: 40px;
  font-weight: 800;
  letter-spacing: -0.03em;
  color: var(--ink);
  word-break: break-word;
}

.vx-jh-sub {
  margin: 0 0 4px;
  color: var(--ink);
}

.vx-jh-brief {
  margin: 0;
  color: var(--sub);
}

.vx-jh-art {
  display: flex;
  justify-content: flex-end;
  opacity: 0.94;
}

.vx-jh-foot {
  margin-top: 22px;
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.vx-jh-salary {
  font-size: 26px;
  line-height: 30px;
  font-weight: 800;
  letter-spacing: -0.02em;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.vx-jh-go {
  width: 52px;
  height: 52px;
  border-radius: 50%;
  background: var(--brand);
  color: var(--onbrand);
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-jobs-chips {
  margin-bottom: 14px;
}

.vx-job-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.vx-job-row {
  width: 100%;
  padding: 10px 0;
  display: flex;
  align-items: center;
  gap: 14px;
  text-align: left;
}

.vx-co-mark {
  width: 48px;
  height: 48px;
  border-radius: 16px;
  background: var(--own);
  color: var(--on);
  font-size: 19px;
  font-weight: 700;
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
}

.vx-fav-ic {
  color: var(--on);
  flex: none;
}

.vx-job-salary {
  flex: none;
  font-size: 15px;
  font-weight: 700;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.vx-ellipsis {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-empty-hint {
  text-align: center;
  color: var(--sub);
  padding: 36px 0;
}
</style>
