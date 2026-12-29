<template>
  <section v-if="compact" id="popular-positions" class="popular-list" aria-labelledby="popular-title">
    <h2 id="popular-title">{{ title }}</h2>
    <p v-if="loading" role="status">正在加载榜单…</p>
    <AppButton v-else-if="error && !items.length" type="plain" @click="load">加载失败，重试</AppButton>
    <p v-else-if="!items.length">开放职位暂时没有投递记录。</p>
    <router-link v-for="(item, index) in items" :key="item.id" :to="item.to">
      <b>{{ index+1 }}</b><strong>{{ item.title }}</strong><small>{{ item.eyebrow }}</small>
    </router-link>
  </section>
  <FeaturedCarousel v-else
    id="popular-positions"
    :title="title"
    :description="description"
    :items="items"
    action-label="查看职位"
    ranked
  >
    <template #status>
      <div class="popular-positions__status">
        <p v-if="loading" role="status">正在加载榜单…</p>
        <template v-else-if="error">
          <p role="status">榜单暂时无法加载。</p>
          <AppButton type="plain" @click="load">重试</AppButton>
        </template>
        <p v-else>开放职位暂时没有投递记录。</p>
      </div>
    </template>
    <template #details="{ item }">
      <span class="popular-positions__a11y">{{ item.eyebrow }}</span>
    </template>
  </FeaturedCarousel>

  <div v-if="items.length && error" class="popular-positions__notice" role="status">
    <span>暂时无法刷新榜单，当前显示上次加载的结果。</span>
    <AppButton type="plain" @click="load">重试</AppButton>
  </div>
</template>

<script>
// 榜单位于列表上方，返回时先沿用已加载的榜单，避免列表滚动恢复后跳动。
let cachedItems = []
</script>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { fetchPopularPositions } from '@/screen/entities/position/api'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import FeaturedCarousel from '@/screen/shared/ui/FeaturedCarousel.vue'

defineProps({ compact: Boolean })
const title = '热门投递'
const description = '按在招职位的累计投递数排名，最多展示 10 个。'
const palettes = ['jade', 'amber', 'indigo', 'cinnabar']
const formatCount = new Intl.NumberFormat('zh-CN')
const items = ref(cachedItems)
const loading = ref(!cachedItems.length)
const error = ref(false)
let disposed = false

async function load() {
  loading.value = true
  error.value = false
  try {
    const positions = await fetchPopularPositions()
    if (disposed) return
    items.value = positions.map((position, index) => {
      const skills = (position.requiredSkills || '').split(/[,，、]/).map((skill) => skill.trim()).filter(Boolean).slice(0, 4)
      return {
        id: position.id,
        title: position.name,
        eyebrow: `${formatCount.format(position.applicationCount)} 次投递`,
        description: [position.category, position.salaryRange, ...skills].filter(Boolean).join(' · '),
        to: { name: 'JobDetail', params: { id: position.id } },
        art: 'jobs',
        palette: palettes[index % palettes.length]
      }
    })
    cachedItems = items.value
  } catch {
    error.value = true
  } finally {
    loading.value = false
  }
}

onMounted(load)
onBeforeUnmount(() => { disposed = true })
</script>

<style scoped>
.popular-positions__status,
.popular-positions__notice {
  display: grid;
  justify-items: start;
  align-content: center;
  gap: 10px;
}

.popular-positions__status p,
.popular-positions__notice {
  margin: 0;
  color: var(--portal-muted, var(--screen-text-secondary));
}
.popular-positions__notice { padding-block: 12px 0; }

.popular-positions__a11y {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip-path: inset(50%);
  white-space: nowrap;
}

.popular-list h2 { font-size:18px; margin:0 0 12px; }
.popular-list a { display:flex; align-items:center; gap:10px; min-height:56px; font-size:14px; }
.popular-list a + a { border-top:1px solid var(--portal-border); }
.popular-list b { color:var(--position-accent); }
.popular-list strong { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; }
.popular-list small { margin-left:auto; flex:none; color:var(--portal-muted); font-size:12px; }
</style>
