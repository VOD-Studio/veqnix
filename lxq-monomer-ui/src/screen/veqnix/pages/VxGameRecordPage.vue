<template>
  <div class="vx-page vx-record-page">
    <VxTopBar mode="detail" title="我的战绩" :edge-fade="edgeFade" />

    <!-- 游戏筛选胶囊 -->
    <div class="vx-chips vx-rec-chips" role="tablist" aria-label="战绩筛选">
      <button
        v-for="tab in tabs"
        :key="tab.key"
        type="button"
        class="vx-chip"
        :class="{ 'is-active': filter === tab.key }"
        @click="filter = tab.key"
      >
        {{ tab.label }}
      </button>
    </div>

    <div v-if="loading" class="vx-skel-col">
      <div class="vx-skel" style="height: 204px; border-radius: 28px;"></div>
      <div v-for="i in 4" :key="i" class="vx-skel" style="height: 62px; border-radius: 18px; margin-top: 10px;"></div>
    </div>

    <VxStateView
      v-else-if="!filteredEntries.length"
      icon="game"
      :icon-size="148"
      title="还没有打完的局"
      desc="去游戏大厅开一桌，打完就会记在这里"
      primary-label="去开一局"
      @primary="router.push('/game')"
    />

    <template v-else>
      <!-- 最近 20 局胜场大卡（AppRecord 1:1 复刻） -->
      <div class="vx-card-hero vx-win-hero">
        <div class="vx-wh-top">
          <div>
            <span class="vx-callout" style="color: var(--sub);">最近 {{ recent20.length }} 局，赢了</span>
            <div class="vx-wh-num">{{ recentWins }}</div>
          </div>
          <VxGlassIcon name="game" :size="86" />
        </div>

        <!-- 柱状胜负条（高蓝柱=胜，矮灰柱=负） -->
        <div class="vx-win-bars" aria-label="最近对局胜负走势">
          <span
            v-for="(item, idx) in recent20OldestFirst"
            :key="`${item.uid}-${idx}`"
            class="vx-wb-pill"
            :class="{ 'is-win': item.win }"
          ></span>
        </div>
        <div class="vx-wh-axis">
          <span class="vx-caption">更早</span>
          <span class="vx-caption">刚才</span>
        </div>
      </div>

      <!-- 一局一局看 -->
      <section class="vx-rec-sec">
        <h2 class="vx-section-title">一局一局看</h2>
        <div class="vx-rec-list">
          <button
            v-for="item in filteredEntries"
            :key="item.uid"
            type="button"
            class="vx-rec-row vx-tap"
            @click="router.push(`/game/${item.gameType}/room/${item.roomId}`)"
          >
            <GameEmblem :game="item.gameType" :size="40" />
            <div class="vx-rec-copy">
              <strong class="vx-row-title vx-ellipsis">{{ item.headline }}</strong>
              <span class="vx-caption vx-ellipsis">{{ item.subline }}</span>
            </div>
            <span class="vx-rec-score" :class="{ 'is-win': item.win }">{{ item.scoreLabel }}</span>
          </button>
        </div>
      </section>
    </template>
  </div>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { fetchGameHistory } from '@/screen/entities/game/api'
import { fetchMahjongHistory } from '@/screen/entities/game/mahjong'
import { fetchDdzHistory } from '@/screen/entities/game/ddz'
import { fetchWerewolfHistory } from '@/screen/entities/game/werewolf'
import { fetchNmsHistory } from '@/screen/entities/game/nms'
import VxTopBar from '../components/VxTopBar.vue'
import GameEmblem from '@/screen/features/game/GameEmblem.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxStateView from '../components/VxStateView.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const tabs = [
  { key: 'all', label: '全部' },
  { key: 'mahjong', label: '红中麻将' },
  { key: 'ddz', label: '斗地主' },
  { key: 'gomoku', label: '五子棋' },
  { key: 'werewolf', label: '狼人杀' },
  { key: 'nms', label: '牛马杀' }
]

function initialFilter() {
  const n = String(route.name || '')
  if (n === 'PortalMahjongHistory') return 'mahjong'
  if (n === 'PortalDdzHistory') return 'ddz'
  if (n === 'PortalGameHistory') return 'gomoku'
  if (n === 'PortalWerewolfHistory') return 'werewolf'
  if (n === 'PortalNmsHistory') return 'nms'
  return 'all'
}

const filter = ref(initialFilter())
const loading = ref(true)
const entries = ref([])

const filteredEntries = computed(() => {
  if (filter.value === 'all') return entries.value
  return entries.value.filter((e) => e.gameType === filter.value)
})

const recent20 = computed(() => filteredEntries.value.slice(0, 20))
const recent20OldestFirst = computed(() => [...recent20.value].reverse())
const recentWins = computed(() => recent20.value.filter((e) => e.win).length)

function formatWhen(val) {
  if (!val) return '最近'
  const d = new Date(val)
  if (Number.isNaN(d.getTime())) return ''
  const now = new Date()
  const hh = String(d.getHours()).padStart(2, '0')
  const mm = String(d.getMinutes()).padStart(2, '0')
  if (d.toDateString() === now.toDateString()) return `今天 ${hh}:${mm}`
  const diff = Math.floor((now - d) / 86400000)
  if (diff === 1) return '昨天'
  if (diff < 7) return ['周日', '周一', '周二', '周三', '周四', '周五', '周六'][d.getDay()]
  return `${d.getMonth() + 1}月${d.getDate()}日`
}

function normalizeRecords(type, label, rows, myUid) {
  return (rows || []).map((r) => {
    const roomId = r.roomId || r.id
    const time = r.settledAt || r.finishTime || r.updateTime || r.createTime || ''
    const ts = time ? new Date(time).getTime() : 0
    let win = Boolean(r.myWinner || r.myWin)
    if (type === 'gomoku' && r.winnerId != null) win = String(r.winnerId) === String(myUid)
    const delta = r.myScoreDelta ?? r.myScore ?? null
    const scoreLabel = delta != null && delta !== 0
      ? (Number(delta) > 0 ? `+${delta}` : String(delta))
      : (win ? '胜' : '负')
    const detail = r.myRoleName || r.ruleSummary || (win ? '获胜' : '完赛')
    return {
      uid: `${type}-${roomId}`,
      gameType: type,
      roomId,
      win,
      ts,
      headline: `${label}，${detail}`,
      subline: [formatWhen(time), r.roomNo ? `房号 ${r.roomNo}` : ''].filter(Boolean).join('，'),
      scoreLabel
    }
  })
}

onMounted(async () => {
  loading.value = true
  try {
    const myUid = auth.userInfo?.userId
    const p = { pageNum: 1, pageSize: 20 }
    const [mj, ddz, gm, wf, nms] = await Promise.allSettled([
      fetchMahjongHistory(p),
      fetchDdzHistory(p),
      fetchGameHistory(p),
      fetchWerewolfHistory(p),
      fetchNmsHistory(p)
    ])
    const pick = (r) => (r.status === 'fulfilled' ? (r.value?.records || r.value?.rows || (Array.isArray(r.value) ? r.value : [])) : [])
    const merged = [
      ...normalizeRecords('mahjong', '红中麻将', pick(mj), myUid),
      ...normalizeRecords('ddz', '斗地主', pick(ddz), myUid),
      ...normalizeRecords('gomoku', '五子棋', pick(gm), myUid),
      ...normalizeRecords('werewolf', '狼人杀', pick(wf), myUid),
      ...normalizeRecords('nms', '牛马杀', pick(nms), myUid)
    ]
    merged.sort((a, b) => b.ts - a.ts)
    entries.value = merged
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.vx-rec-chips {
  margin-bottom: 18px;
}

.vx-skel-col {
  display: flex;
  flex-direction: column;
}

/* 胜场主角卡（AppRecord 1:1 复刻） */
.vx-win-hero {
  padding: 20px 22px 18px;
}

.vx-wh-top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
}

.vx-wh-num {
  font-size: 68px;
  line-height: 74px;
  font-weight: 800;
  letter-spacing: -0.04em;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
  margin-top: 2px;
}

.vx-win-bars {
  display: flex;
  align-items: flex-end;
  gap: 5px;
  height: 46px;
  margin: 14px 0 8px;
}

.vx-wb-pill {
  flex: 1;
  min-width: 8px;
  height: 16px;
  border-radius: 7px;
  background: var(--fill);
  transition: height 0.25s ease, background 0.25s ease;
}

.vx-wb-pill.is-win {
  height: 42px;
  background: var(--brand);
}

.vx-wh-axis {
  display: flex;
  justify-content: space-between;
}

.vx-rec-sec {
  margin-top: 26px;
}

.vx-rec-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.vx-rec-row {
  width: 100%;
  padding: 10px 0;
  display: flex;
  align-items: center;
  gap: 14px;
  text-align: left;
}

.vx-rec-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.vx-rec-score {
  flex: none;
  font-size: 18px;
  font-weight: 800;
  color: var(--sub);
  font-variant-numeric: tabular-nums;
}

.vx-rec-score.is-win {
  color: var(--on);
}

.vx-ellipsis {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
</style>
