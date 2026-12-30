<template>
  <div class="vx-page vx-games-page">
    <VxTopBar mode="tab" :edge-fade="edgeFade">
      <template #actions>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" :disabled="!joinableGames.some(g => enabledSet.has(g.code))" aria-label="输入房间号加入" @click="joinSheetOpen = true">
          <VxIcon name="hash" :size="20" />
        </VxGlass>
        <VxNotifyBell />
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" :disabled="!enabledSet.size" aria-label="我的战绩" @click="router.push(`/game/${lbGame}/history`)">
          <VxIcon name="history" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <h1 class="vx-title vx-tab-title">游戏</h1>

    <!-- 主角牌桌（按实际房间/游戏类型匹配对应桌景与座位文案） -->
    <p v-if="typesError" role="alert">游戏列表加载失败 <button class="vx-btn-soft sm" @click="loadGameOverview">重试</button></p>
    <p v-else-if="typesLoading" role="status">正在加载可用游戏…</p>
    <section v-else-if="enabledSet.size" class="vx-game-hero" :data-hero-game="heroGameType" :style="{ '--scene': 'url(/images/games/' + heroGameType + '-scene.webp)' }">
      <div class="vx-table-stage" :class="`is-${heroGameType}`">
        <div class="vx-table-board" :class="`is-${heroGameType}`">
          <!-- 红中麻将：中 / 發 / 白 牌面 -->
          <div v-if="heroGameType === 'mahjong'" class="vx-tile-trio" aria-hidden="true">
            <span class="vx-mj-tile is-red">中</span>
            <span class="vx-mj-tile is-green">發</span>
            <span class="vx-mj-tile is-blue"><span></span></span>
          </div>

          <!-- 狼人杀：月夜星辉 + 狼 / 预 / 巫 身份牌 -->
          <div v-else-if="heroGameType === 'werewolf'" class="vx-wolf-board" aria-hidden="true">
            <span class="vx-wolf-moon"></span>
            <span class="vx-wolf-star is-s1"></span>
            <span class="vx-wolf-star is-s2"></span>
            <span class="vx-wolf-star is-s3"></span>
            <div class="vx-role-trio">
              <span class="vx-role-card is-wolf">狼</span>
              <span class="vx-role-card is-seer">预</span>
              <span class="vx-role-card is-witch">巫</span>
            </div>
            <span v-if="heroRoom?.maxPlayers" class="vx-board-badge">{{ heroRoom.maxPlayers }} 人夜局</span>
          </div>

          <!-- 斗地主：扇形扑克牌 -->
          <div v-else-if="heroGameType === 'ddz'" class="vx-poker-trio" aria-hidden="true">
            <span class="vx-poker-card is-left"><b>A</b><i>♠</i></span>
            <span class="vx-poker-card is-mid is-red"><b>2</b><i>♥</i></span>
            <span class="vx-poker-card is-right is-joker"><b>王</b><i>★</i></span>
          </div>

          <!-- 五子棋：精致棋盘网格与黑白子 -->
          <div v-else-if="heroGameType === 'gomoku'" class="vx-gomoku-board" aria-hidden="true">
            <svg viewBox="0 0 120 96" class="vx-gomoku-svg">
              <g stroke="rgba(255,255,255,0.42)" stroke-width="1">
                <line v-for="i in 5" :key="`h${i}`" x1="16" :y1="12 + (i - 1) * 18" x2="104" :y2="12 + (i - 1) * 18" />
                <line v-for="i in 6" :key="`v${i}`" :x1="16 + (i - 1) * 17.6" y1="12" :x2="16 + (i - 1) * 17.6" y2="84" />
              </g>
              <circle cx="51.2" cy="48" r="7.2" fill="#181c26" />
              <circle cx="68.8" cy="48" r="7.2" fill="#ffffff" />
              <circle cx="51.2" cy="30" r="7.2" fill="#ffffff" />
              <circle cx="68.8" cy="30" r="7.2" fill="#181c26" />
              <circle cx="86.4" cy="48" r="7.2" fill="#181c26" />
              <circle cx="86.4" cy="48" r="2.2" fill="#f59e0b" />
            </svg>
          </div>

          <!-- 牛马杀：职场身份卡牌 -->
          <div v-else class="vx-nms-trio" aria-hidden="true">
            <span class="vx-nms-mini is-left">摸鱼</span>
            <span class="vx-nms-mini is-mid">甩锅</span>
            <span class="vx-nms-mini is-right">加班</span>
          </div>
        </div>

        <template v-if="heroGameType === 'gomoku'">
          <div class="vx-seat is-left">
            <VxAvatar :src="heroSeats[0]?.avatar || ''" :name="heroSeats[0]?.name || heroSeatFallbacks[0]" :size="48" floating />
            <span class="vx-caption vx-seat-cap">{{ heroSeats[0]?.name || '执黑等待' }}</span>
          </div>
          <div class="vx-seat is-right">
            <VxAvatar :src="heroSeats[1]?.avatar || ''" :name="heroSeats[1]?.name || heroSeatFallbacks[1]" :size="48" floating />
            <span class="vx-caption vx-seat-cap">{{ heroSeats[1]?.name || '执白等待' }}</span>
          </div>
        </template>
        <template v-else>
          <div class="vx-seat is-top">
            <VxAvatar :src="heroSeats[0]?.avatar || ''" :name="heroSeats[0]?.name || heroSeatFallbacks[0]" :size="48" floating />
          </div>
          <div class="vx-seat is-left">
            <VxAvatar :src="heroSeats[1]?.avatar || ''" :name="heroSeats[1]?.name || heroSeatFallbacks[1]" :size="48" floating />
            <span class="vx-caption vx-seat-cap">{{ heroSeats[1]?.name || '等待入座' }}</span>
          </div>
          <div class="vx-seat is-right">
            <VxAvatar :src="heroSeats[2]?.avatar || ''" :name="heroSeats[2]?.name || heroSeatFallbacks[2]" :size="48" floating />
            <span class="vx-caption vx-seat-cap">{{ heroSeats[2]?.name || '等待入座' }}</span>
          </div>
        </template>

        <button type="button" class="vx-seat-plus vx-tap" :aria-label="heroCta" @click="enterHeroTable">
          <VxIcon :name="heroInRoom ? 'arrow-right' : 'plus'" :size="24" />
        </button>
      </div>

      <h2 class="vx-headline vx-game-hero-title">{{ heroTitle }}</h2>
      <p class="vx-callout vx-game-hero-sub">{{ heroSub }}</p>

      <button type="button" class="vx-btn-solid vx-game-cta" :disabled="joiningHero" @click="enterHeroTable">
        {{ joiningHero ? '正在入座…' : heroCta }}
      </button>
    </section>

    <!-- 换个玩法：5 款游戏目录 + 真实对局数 + 规则简介 -->
    <section>
      <div class="vx-sec-head">
        <h2>换个玩法</h2>
        <button type="button" @click="demoSheetOpen = true">新手演示 <VxIcon name="chevron-right" :size="16" /></button>
      </div>
      <div class="vx-game-grid">
        <button
          v-for="g in playableGames"
          :key="g.code"
          type="button"
          class="vx-card vx-game-card vx-tap"
          :data-game="g.code"
          :class="{ 'is-disabled': !g.enabled }"
          :aria-disabled="!g.enabled ? 'true' : undefined"
          @click="openLobby(g)"
        >
          <div class="vx-gc-title">{{ g.name }}</div>
          <div class="vx-caption">{{ g.players }}</div>
          <div v-if="g.enabled && statsByGame[g.code]?.totalGames" class="vx-caption vx-gc-played">
            已打 {{ statsByGame[g.code].totalGames }} 局
          </div>
          <div v-else-if="!g.enabled" class="vx-caption vx-gc-played">暂未开放</div>
          <GameEmblem class="vx-gc-icon" :game="g.code" :size="82" />
        </button>
      </div>
    </section>

    <!-- 等人的房间 -->
    <section v-if="openRooms.length">
      <div class="vx-sec-head">
        <h2>等人的房间</h2>
        <button type="button" @click="router.push(`/game/${lbGame}`)">开房间 <VxIcon name="chevron-right" :size="16" /></button>
      </div>
      <div class="vx-room-list">
        <div v-for="room in openRooms" :key="`${room.game}-${room.roomId}`" class="vx-card vx-open-room vx-contain-item">
          <GameEmblem :game="room.game" :size="40" />
          <div class="vx-or-copy">
            <div class="vx-row-title">{{ room.gameName }} · {{ seatedCountOf(room) }}/{{ room.maxPlayers }} 人</div>
            <div class="vx-caption">{{ hostNameOf(room) }}开房 · 房号 {{ room.roomNo || room.roomId }}</div>
          </div>
          <button type="button" class="vx-btn-soft sm" @click="joinOpenRoom(room)">
            {{ isUserInRoom(room) ? '进入' : '加入' }}
          </button>
        </div>
      </div>
    </section>

    <!-- 排行榜（按所选游戏 + 总榜/本周 + 三种排序 + 我的战绩 + 战绩入口跟随所选游戏） -->
    <section v-if="enabledSet.size" class="vx-lb-section">
      <div class="vx-sec-head">
        <div class="vx-lb-head-left">
          <h2>排行榜</h2>
          <div class="vx-lb-period" role="tablist" aria-label="排行榜统计周期">
            <button
              v-for="p in RANK_PERIODS"
              :key="p.value"
              type="button"
              role="tab"
              class="vx-lb-period-btn"
              :aria-selected="lbPeriod === p.value"
              :class="{ 'is-active': lbPeriod === p.value }"
              @click="lbPeriod = p.value"
            >
              {{ p.label }}
            </button>
          </div>
        </div>
        <button type="button" class="vx-history-link" @click="router.push(`/game/${lbGame}/history`)">
          {{ activeLbGameName }}战绩 <VxIcon name="chevron-right" :size="16" />
        </button>
      </div>
      <div class="vx-chips vx-lb-chips">
        <button
          v-for="g in allGames" :disabled="!g.enabled"
          :key="g.code"
          type="button"
          class="vx-chip is-card"
          :class="{ 'is-active': lbGame === g.code }"
          @click="lbGame = g.code"
        >
          {{ g.name }}
        </button>
      </div>

      <div class="vx-rank-sorts" role="tablist" aria-label="排行榜排序方式">
        <button
          v-for="s in RANK_SORTS"
          :key="s.value"
          type="button"
          role="tab"
          class="vx-rank-sort-btn"
          :aria-selected="lbSort === s.value"
          :class="{ 'is-active': lbSort === s.value }"
          @click="lbSort = s.value"
        >
          {{ s.label }}
        </button>
      </div>

      <div class="vx-group-card vx-lb-card">
        <div v-if="!auth.isLoggedIn" class="vx-lb-empty">
          <p class="vx-caption" style="margin: 0 0 10px;">登录后查看战绩排行榜</p>
          <button type="button" class="vx-btn-soft sm" @click="router.push({ name: 'UserLogin', query: { redirect: '/game' } })">去登录</button>
        </div>
        <div v-else-if="lbLoading" style="padding: 16px; display: flex; flex-direction: column; gap: 10px;">
          <div v-for="i in 3" :key="i" class="vx-skel" style="height: 44px;"></div>
        </div>
        <div v-else-if="lbError" class="vx-lb-empty">
          <p class="vx-caption" style="margin: 0 0 10px;">{{ lbError }}</p>
          <button type="button" class="vx-btn-soft sm" @click="loadLeaderboard">重新加载</button>
        </div>
        <div v-else-if="!leaderboard.length" class="vx-lb-empty">
          <p class="vx-caption" style="margin: 0;">
            {{ lbPeriod === 'week' ? '本周还没有上榜战绩，可切换到总榜查看' : '还没有上榜战绩，开一局占个头名' }}
          </p>
          <button v-if="lbPeriod === 'week'" type="button" class="vx-btn-soft sm" style="margin-top: 10px;" @click="lbPeriod = 'all'">查看总榜</button>
        </div>
        <div v-else class="vx-lb-list">
          <div v-for="(row, idx) in leaderboard.slice(0, 10)" :key="row.userId || idx" class="vx-lb-row">
            <span class="vx-lb-rank" :class="{ 'is-top': idx < 3 }">{{ idx + 1 }}</span>
            <button type="button" class="vx-tap" aria-label="查看资料" @click="row.userId && openProfileCard(row.userId, $event)">
              <VxAvatar :src="row.avatar" :name="displayName(row)" :size="36" />
            </button>
            <div class="vx-lb-copy">
              <div class="vx-row-title">{{ displayName(row) }}</div>
              <div class="vx-caption">{{ row.totalGames || 0 }} 局 · {{ row.winGames || 0 }} 胜</div>
            </div>
            <span class="vx-lb-rate">{{ formatRankVal(row) }}</span>
          </div>
        </div>
        <div v-if="currentMyStats" class="vx-lb-mine">
          <span class="vx-caption">我的{{ activeLbGameName }}战绩</span>
          <strong class="vx-callout">
            {{ currentMyStats.totalGames || 0 }} 局 · {{ currentMyStats.winGames || 0 }} 胜 · {{ formatRate(currentMyStats.winRate) }}
          </strong>
        </div>
      </div>
    </section>

    <!-- 输房号加入底部面板 -->
    <VxSheet :open="joinSheetOpen" title="输入房间号加入" @close="!joiningByNo && (joinSheetOpen = false)">
      <div class="vx-join-sheet">
        <div class="vx-chips">
          <button
            v-for="g in joinableGames"
            :key="g.code"
            type="button"
            class="vx-chip is-card"
            :class="{ 'is-active': joinGame === g.code }"
            :disabled="joiningByNo || !enabledSet.has(g.code)" @click="joinGame = g.code"
          >
            {{ g.name }}
          </button>
        </div>
        <div class="vx-field" style="margin-top: 12px;">
          <VxIcon name="hash" :size="20" style="color: var(--sub);" />
          <input v-model.trim="roomNoInput" :disabled="joiningByNo" type="text" maxlength="24" placeholder="输入房间号（字母或数字）" aria-label="房间号" />
        </div>
        <button type="button" class="vx-btn-solid" style="width: 100%; margin-top: 16px;" :disabled="!roomNoInput || joiningByNo || !enabledSet.has(joinGame)" @click="submitJoinByNo">
          {{ joiningByNo ? '正在进房…' : '加入房间' }}
        </button>
      </div>
    </VxSheet>

    <!-- 新手演示与玩法说明面板 -->
    <VxSheet :open="demoSheetOpen" title="玩法简介与五子棋演示" @close="demoSheetOpen = false">
      <div class="vx-demo-sheet">
        <VxLegacy>
          <GomokuDemo />
        </VxLegacy>
        <div class="vx-demo-rules">
          <div v-for="g in playableGames" :key="g.code" class="vx-demo-item">
            <div class="vx-row-title">{{ g.name }} · {{ g.players }}</div>
            <p class="vx-caption" style="margin: 2px 0 0;">{{ gameRegistry[g.code]?.description || g.tagline }}</p>
          </div>
        </div>
      </div>
    </VxSheet>
  </div>
</template>

<script setup>
import { computed, defineAsyncComponent, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useRemarkStore } from '@/screen/app/store/remark'
import { fetchActiveGameRooms, fetchGameTypes, fetchGomokuMyStats } from '@/screen/entities/game/api'
import { fetchMahjongActiveRooms, fetchMahjongMyStats, fetchMahjongOpenRooms, joinMahjongByNo, joinMahjongRoom } from '@/screen/entities/game/mahjong'
import { fetchDdzActiveRooms, fetchDdzMyStats, fetchDdzOpenRooms, joinDdzRoom } from '@/screen/entities/game/ddz'
import { fetchWerewolfActiveRooms, fetchWerewolfMyStats, fetchWerewolfOpenRooms, joinWerewolfByNo, joinWerewolfRoom } from '@/screen/entities/game/werewolf'
import { fetchNmsActiveRooms, fetchNmsMyStats, fetchNmsOpenRooms, joinNmsRoom } from '@/screen/entities/game/nms'
import { gameRegistry, pelicanGame } from '@/screen/features/game/gameRegistry'
import { openProfileCard } from '@/screen/features/im/profileCard'
import { fetchGameLeaderboardPeriod, joinDdzByNo, joinNmsByNo } from '../api'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import GameEmblem from '@/screen/features/game/GameEmblem.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxSheet from '../components/VxSheet.vue'
import VxLegacy from '../components/VxLegacy.vue'
import VxNotifyBell from '../components/VxNotifyBell.vue'

const GomokuDemo = defineAsyncComponent(() => import('@/screen/features/game/GomokuDemo.vue'))

defineProps({ edgeFade: { type: Number, default: 0 } })

const router = useRouter()
const auth = useAuthStore()
const remarks = useRemarkStore()

const CATALOG = [
  { code: 'mahjong', name: '红中麻将', players: '4 人' },
  { code: 'ddz', name: '斗地主', players: '3 或 4 人' },
  { code: 'gomoku', name: '五子棋', players: '2 人' },
  { code: 'werewolf', name: '狼人杀', players: '6 到 12 人' },
  { code: 'nms', name: '牛马杀', players: '4 到 8 人' }
]

const RANK_SORTS = [
  { value: 'winRate', label: '胜率榜' },
  { value: 'winGames', label: '胜场榜' },
  { value: 'totalGames', label: '勤局榜' }
]

const RANK_PERIODS = [
  { value: 'all', label: '总榜' },
  { value: 'week', label: '本周' }
]

const enabledSet = ref(new Set())
const activeRooms = ref([])
const openRooms = ref([])
const statsByGame = reactive({})
const joiningHero = ref(false)

const lbGame = ref('mahjong')
const lbSort = ref('winRate')
const lbPeriod = ref('all')
const lbLoading = ref(false)
const lbError = ref('')
const leaderboard = ref([])
let lbSeq = 0

const joinSheetOpen = ref(false)
const demoSheetOpen = ref(false)
const joinGame = ref('mahjong')
const roomNoInput = ref('')
const joiningByNo = ref(false)

const joinableGames = CATALOG.filter((g) => g.code !== 'gomoku')
const allGames = computed(() => CATALOG.map((g) => ({ ...g, enabled: enabledSet.value.has(g.code) })))
const playableGames = computed(() => [
  ...allGames.value,
  { ...pelicanGame, code: pelicanGame.typeCode, enabled: true }
])
const activeLbGameName = computed(() => CATALOG.find((g) => g.code === lbGame.value)?.name || '红中麻将')
const currentMyStats = computed(() => statsByGame[lbGame.value] || null)

function seatedListOf(room) {
  return (room?.seats || []).filter((s) => s && (s.userId || s.nickName || s.bot))
}

function seatedCountOf(room) {
  const list = seatedListOf(room)
  if (list.length) return list.length
  if (room?.game === 'werewolf') return Number(room?.seatedCount || 0)
  return Number(room?.seatedCount || room?.playerCount || 1)
}

function hostNameOf(room) {
  const seats = seatedListOf(room)
  const owner = seats.find((s) => s.owner) || seats[0]
  if (owner) return remarks.displayNameOf(owner.userId, owner.nickName || owner.username) || owner.nickName || '朋友'
  return remarks.displayNameOf(room?.ownerUserId, room?.ownerNickName || room?.ownerName || '朋友')
}

function displayName(row) {
  const base = row?.nickName || row?.userName || row?.username || '玩家'
  return row?.userId ? remarks.displayNameOf(row.userId, base) : base
}

const activeRoomKeySet = computed(() => new Set(activeRooms.value.map((r) => `${r.game}-${r.roomId}`)))

function isUserInRoom(room) {
  if (!room) return false
  if (room._mine) return true
  if (room.mySeat != null && Number(room.mySeat) >= 0) return true
  if (activeRoomKeySet.value.has(`${room.game}-${room.roomId}`)) return true
  const myUid = String(auth.userInfo?.userId || '')
  if (!myUid) return false
  if (room.ownerId != null && String(room.ownerId) === myUid) return true
  return (room.seats || []).some((s) => s && s.userId != null && String(s.userId) === myUid)
}

const heroRoom = computed(() => (
  openRooms.value.find((r) => isUserInRoom(r))
  || activeRooms.value[0]
  || openRooms.value.find((r) => r.game === 'mahjong')
  || openRooms.value[0]
  || null
))
const heroGameType = computed(() => heroRoom.value?.game || lbGame.value || 'mahjong')
const heroGameMeta = computed(() => CATALOG.find((g) => g.code === heroGameType.value) || CATALOG[0])
const heroInRoom = computed(() => isUserInRoom(heroRoom.value))

const SEAT_FALLBACKS = {
  mahjong: ['东', '西', '南'],
  werewolf: ['1号', '2号', '3号'],
  ddz: ['地主', '牌友', '牌友'],
  gomoku: ['黑', '白'],
  nms: ['1号', '2号', '3号']
}
const heroSeatFallbacks = computed(() => SEAT_FALLBACKS[heroGameType.value] || ['1号', '2号', '3号'])

const heroSeats = computed(() => seatedListOf(heroRoom.value).map((x) => ({
  name: remarks.displayNameOf(x.userId, x.nickName || x.username) || '玩家',
  avatar: x.avatar || ''
})))
const heroTitle = computed(() => {
  if (!heroRoom.value) return `${heroGameMeta.value.name}，来开一桌`
  const seated = seatedCountOf(heroRoom.value)
  const maxP = heroRoom.value.maxPlayers || 4
  const need = Math.max(0, maxP - seated)
  if (need === 0) return `${heroRoom.value.gameName}，对局进行中`
  return `${heroRoom.value.gameName}，${maxP === 4 && need === 1 ? '三缺一' : `差 ${need} 人`}`
})
const heroSub = computed(() => {
  if (!heroRoom.value) return '叫上朋友一起玩，也可以加机器人开局'
  const prefix = heroInRoom.value ? '你已在该房间内，' : `${hostNameOf(heroRoom.value)}开的房间，`
  return `${prefix}房号 ${heroRoom.value.roomNo || heroRoom.value.roomId}`
})
const heroCta = computed(() => {
  if (!heroRoom.value) return '开一桌'
  return heroInRoom.value ? '回到房间' : '坐下开打'
})

function formatRate(v) {
  const n = Number(v || 0)
  const pct = n > 1 ? n : n * 100
  return `${Math.round(pct * 10) / 10}%`
}

function formatRankVal(row) {
  if (lbSort.value === 'winGames') return `${row.winGames || 0} 胜`
  if (lbSort.value === 'totalGames') return `${row.totalGames || 0} 局`
  return formatRate(row.winRate)
}

async function enterHeroTable() {
  if (!auth.isLoggedIn) { router.push({ name: 'UserLogin', query: { redirect: '/game' } }); return }
  if (!heroRoom.value) { router.push(`/game/${heroGameType.value}`); return }
  joiningHero.value = true
  try {
    await joinOpenRoom(heroRoom.value)
  } finally {
    joiningHero.value = false
  }
}

async function joinOpenRoom(room) {
  if (!auth.isLoggedIn) { router.push({ name: 'UserLogin', query: { redirect: '/game' } }); return }
  if (isUserInRoom(room)) {
    router.push(`/game/${room.game}/room/${room.roomId}`)
    return
  }
  try {
    if (room.game === 'mahjong') await joinMahjongRoom(room.roomId)
    else if (room.game === 'ddz') await joinDdzRoom(room.roomId)
    else if (room.game === 'werewolf') await joinWerewolfRoom(room.roomId)
    else if (room.game === 'nms') await joinNmsRoom(room.roomId)
    router.push(`/game/${room.game}/room/${room.roomId}`)
  } catch (err) {
    if (/已在该房间|已在房间/.test(err?.message || '')) {
      router.push(`/game/${room.game}/room/${room.roomId}`)
      return
    }
    feedback.error(err?.message || '加入房间失败')
  }
}

function openLobby(g) {
  if (!g.enabled) { feedback.info(`${g.name}暂未开放`); return }
  router.push(`/game/${g.code}`)
}

async function submitJoinByNo() {
  if (joiningByNo.value) return
  const game = joinGame.value
  if (!enabledSet.value.has(game)) return feedback.info('此游戏暂未开放')
  if (!auth.isLoggedIn) { router.push({ name: 'UserLogin', query: { redirect: '/game' } }); return }
  const code = roomNoInput.value
  const existing = [...activeRooms.value, ...openRooms.value].find(
    (r) => r.game === game && String(r.roomNo || r.roomId) === String(code) && isUserInRoom(r)
  )
  if (existing) {
    joinSheetOpen.value = false
    roomNoInput.value = ''
    router.push(`/game/${game}/room/${existing.roomId}`)
    return
  }
  joiningByNo.value = true
  try {
    let state
    if (game === 'mahjong') state = await joinMahjongByNo(code)
    else if (game === 'werewolf') state = await joinWerewolfByNo(code)
    else if (game === 'ddz') state = await joinDdzByNo(code)
    else if (game === 'nms') state = await joinNmsByNo(code)
    joinSheetOpen.value = false
    roomNoInput.value = ''
    if (state?.roomId) router.push(`/game/${game}/room/${state.roomId}`)
  } catch (err) {
    if (/已在该房间|已在房间/.test(err?.message || '')) {
      const matched = [...activeRooms.value, ...openRooms.value].find(
        (r) => r.game === game && String(r.roomNo || r.roomId) === String(code)
      )
      if (matched?.roomId) {
        joinSheetOpen.value = false
        roomNoInput.value = ''
        router.push(`/game/${game}/room/${matched.roomId}`)
        return
      }
    }
    feedback.error(err?.message || '没找到这个房间')
  } finally {
    joiningByNo.value = false
  }
}

async function loadLeaderboard() {
  if (!auth.isLoggedIn) {
    leaderboard.value = []
    lbError.value = ''
    lbLoading.value = false
    return
  }
  const seq = ++lbSeq
  lbLoading.value = true
  lbError.value = ''
  try {
    const res = await fetchGameLeaderboardPeriod(lbGame.value, {
      sortBy: lbSort.value,
      period: lbPeriod.value,
      limit: 10
    })
    if (seq !== lbSeq) return
    leaderboard.value = Array.isArray(res) ? res : (Array.isArray(res?.records) ? res.records : [])
  } catch (err) {
    if (seq !== lbSeq) return
    leaderboard.value = []
    lbError.value = err?.message || '排行榜加载失败，请重试'
  } finally {
    if (seq === lbSeq) lbLoading.value = false
  }
}

const typesLoading = ref(true)
const typesError = ref(false)
let overviewGeneration = 0
async function loadGameOverview() {
  const gen = ++overviewGeneration
  typesLoading.value = true
  typesError.value = false
  activeRooms.value = []
  openRooms.value = []
  enabledSet.value = new Set()
  const types = await fetchGameTypes().catch(() => null)
  if (gen !== overviewGeneration) return
  typesLoading.value = false
  if (!Array.isArray(types)) {
    typesError.value = true
    return
  }
  const codes = types.map(t => t.typeCode || t.code)
  const enabled = new Set(CATALOG.filter(g => codes.includes(g.code)).map(g => g.code))
  enabledSet.value = enabled
  if (!enabled.size) return
  if (!enabled.has(joinGame.value)) joinGame.value = joinableGames.find(g => enabled.has(g.code))?.code || ''
  const switchBoard = !enabled.has(lbGame.value)
  if (switchBoard) lbGame.value = [...enabled][0]
  if (!auth.isLoggedIn) return
  // 排行榜独立并发拉取，不再阻塞在 10 个大厅/战绩请求之后
  if (!switchBoard) loadLeaderboard()

  // 活跃房（当前用户已在内的房间）按游戏独立异步加载，避免单个慢接口阻塞等人的房间展示
  const activeFetchers = [
    ['mahjong', '红中麻将', (r) => r.maxPlayers || 4, fetchMahjongActiveRooms],
    ['ddz', '斗地主', (r) => r.playerMode || r.maxPlayers || 3, fetchDdzActiveRooms],
    ['gomoku', '五子棋', () => 2, fetchActiveGameRooms],
    ['werewolf', '狼人杀', (r) => r.rule?.playerCount || r.playerCount || r.maxPlayers || 9, fetchWerewolfActiveRooms],
    ['nms', '牛马杀', (r) => r.playerMode || r.maxPlayers || 4, fetchNmsActiveRooms]
  ]
  for (const [game, gameName, maxOf, fetcher] of activeFetchers) {
    if (!enabled.has(game)) continue
    fetcher().then((list) => {
      if (gen !== overviewGeneration) return
      const normalized = (Array.isArray(list) ? list : []).map((r) => ({
        ...r, game, gameName, maxPlayers: maxOf(r), _mine: true
      }))
      if (!normalized.length) return
      activeRooms.value = [
        ...activeRooms.value.filter((item) => item.game !== game),
        ...normalized
      ]
    }).catch(() => {})
  }

  const [
    mj, ddz, wf, nms,
    sMj, sDdz, sGo, sWf, sNms
  ] = await Promise.all([
    enabled.has('mahjong') ? fetchMahjongOpenRooms().catch(() => []) : [],
    enabled.has('ddz') ? fetchDdzOpenRooms().catch(() => []) : [],
    enabled.has('werewolf') ? fetchWerewolfOpenRooms().catch(() => []) : [],
    enabled.has('nms') ? fetchNmsOpenRooms().catch(() => []) : [],
    enabled.has('mahjong') ? fetchMahjongMyStats().catch(() => null) : null,
    enabled.has('ddz') ? fetchDdzMyStats().catch(() => null) : null,
    enabled.has('gomoku') ? fetchGomokuMyStats().catch(() => null) : null,
    enabled.has('werewolf') ? fetchWerewolfMyStats().catch(() => null) : null,
    enabled.has('nms') ? fetchNmsMyStats().catch(() => null) : null
  ])
  if (gen !== overviewGeneration) return
  if (sMj) statsByGame.mahjong = sMj
  if (sDdz) statsByGame.ddz = sDdz
  if (sGo) statsByGame.gomoku = sGo
  if (sWf) statsByGame.werewolf = sWf
  if (sNms) statsByGame.nms = sNms
  openRooms.value = [
    ...(mj || []).map((r) => ({ ...r, game: 'mahjong', gameName: '红中麻将', maxPlayers: 4 })),
    ...(ddz || []).map((r) => ({ ...r, game: 'ddz', gameName: '斗地主', maxPlayers: r.playerMode || r.maxPlayers || 3 })),
    ...(wf || []).map((r) => ({ ...r, game: 'werewolf', gameName: '狼人杀', maxPlayers: r.rule?.playerCount || r.playerCount || r.maxPlayers || 9 })),
    ...(nms || []).map((r) => ({ ...r, game: 'nms', gameName: '牛马杀', maxPlayers: r.playerMode || r.maxPlayers || 4 }))
  ]
}

onMounted(loadGameOverview)

watch(() => auth.isLoggedIn, (loggedIn) => {
  loadGameOverview()
  if (!loggedIn) {
    lbSeq++
    leaderboard.value = []
    lbError.value = ''
  }
})

watch([lbGame, lbSort, lbPeriod], loadLeaderboard)
</script>

<style scoped>
.vx-tab-title { margin: 0 0 12px; }

.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-game-hero {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  margin-bottom: 12px;
}

.vx-table-stage {
  position: relative;
  width: 280px;
  height: 230px;
  margin: 4px auto 14px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-table-board {
  position: relative;
  width: 196px;
  height: 164px;
  border-radius: 36px;
  background: linear-gradient(155deg, var(--a1), var(--a2));
  box-shadow:
    inset 0 0 0 12px rgba(255, 255, 255, .28),
    0 18px 38px rgba(var(--sh), .16);
  display: flex;
  align-items: center;
  justify-content: center;
  overflow: hidden;
}

.vx-table-board.is-werewolf {
  border-radius: 82px;
  background: radial-gradient(circle at 30% 24%, #453a86 0%, #241d4b 54%, #15122b 100%);
  box-shadow:
    inset 0 0 0 10px rgba(255, 255, 255, .14),
    0 18px 38px rgba(21, 18, 43, .30);
}

.vx-table-board.is-ddz {
  background: linear-gradient(150deg, #e26d5c, #b43c44);
  box-shadow:
    inset 0 0 0 11px rgba(255, 255, 255, .22),
    0 18px 38px rgba(180, 60, 68, .22);
}

.vx-table-board.is-gomoku {
  background: linear-gradient(155deg, #4b8273, #2f6155);
  box-shadow:
    inset 0 0 0 11px rgba(255, 255, 255, .22),
    0 18px 38px rgba(47, 97, 85, .22);
}

.vx-table-board.is-nms {
  background: linear-gradient(150deg, #5c6bc0, #3949ab);
  box-shadow:
    inset 0 0 0 11px rgba(255, 255, 255, .22),
    0 18px 38px rgba(57, 73, 171, .24);
}

.vx-tile-trio {
  display: flex;
  gap: 8px;
}

.vx-mj-tile {
  width: 40px;
  height: 54px;
  border-radius: 10px;
  background: #FFFFFF;
  box-shadow: 0 6px 14px rgba(0, 0, 0, .14);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 22px;
  font-weight: 700;
}
.vx-mj-tile.is-red { color: #D9383A; transform: rotate(-6deg); }
.vx-mj-tile.is-green { color: #198754; }
.vx-mj-tile.is-blue { transform: rotate(6deg); }
.vx-mj-tile.is-blue span {
  width: 20px;
  height: 30px;
  border-radius: 4px;
  border: 3px solid #1E6FE8;
}

/* 狼人杀桌景：弯月、星光与三张暗夜身份牌 */
.vx-wolf-board {
  position: relative;
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
}

.vx-wolf-moon {
  position: absolute;
  top: 20px;
  left: 34px;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  box-shadow: -5px 3px 0 0 #fde68a;
  transform: rotate(-18deg);
  opacity: .92;
}

.vx-wolf-star {
  position: absolute;
  width: 4px;
  height: 4px;
  border-radius: 50%;
  background: rgba(255, 248, 220, .82);
}
.vx-wolf-star.is-s1 { top: 24px; right: 44px; }
.vx-wolf-star.is-s2 { top: 44px; right: 28px; width: 3px; height: 3px; opacity: .6; }
.vx-wolf-star.is-s3 { bottom: 26px; left: 38px; width: 3px; height: 3px; opacity: .55; }

.vx-role-trio {
  display: flex;
  gap: 6px;
  margin-top: 8px;
}

.vx-role-card {
  width: 38px;
  height: 52px;
  border-radius: 10px;
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 18px;
  font-weight: 700;
  color: #f8fafc;
  border: 1px solid rgba(255, 255, 255, .24);
  box-shadow: 0 6px 14px rgba(0, 0, 0, .28);
}
.vx-role-card.is-wolf { background: linear-gradient(155deg, #b91c1c, #7f1d1d); transform: rotate(-7deg); }
.vx-role-card.is-seer { background: linear-gradient(155deg, #6366f1, #4338ca); transform: translateY(-4px); }
.vx-role-card.is-witch { background: linear-gradient(155deg, #9333ea, #6b21a8); transform: rotate(7deg); }

.vx-board-badge {
  padding: 2px 10px;
  border-radius: 999px;
  background: rgba(255, 255, 255, .14);
  color: rgba(255, 255, 255, .92);
  font-size: 11px;
  font-weight: 600;
  letter-spacing: .02em;
}

/* 斗地主桌景：扇形三张扑克 */
.vx-poker-trio {
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-poker-card {
  width: 42px;
  height: 58px;
  border-radius: 10px;
  background: #ffffff;
  color: #1f2937;
  box-shadow: 0 6px 14px rgba(0, 0, 0, .18);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 1px;
  line-height: 1;
}
.vx-poker-card b { font-size: 18px; font-weight: 800; }
.vx-poker-card i { font-style: normal; font-size: 14px; }
.vx-poker-card.is-left { transform: translateX(8px) rotate(-11deg); }
.vx-poker-card.is-mid { z-index: 1; transform: translateY(-4px); }
.vx-poker-card.is-right { transform: translateX(-8px) rotate(11deg); }
.vx-poker-card.is-red { color: #d9383a; }
.vx-poker-card.is-joker { background: linear-gradient(155deg, #fffbeb, #fde68a); color: #b45309; }

/* 五子棋桌景 */
.vx-gomoku-board {
  width: 124px;
  height: 98px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-gomoku-svg {
  width: 100%;
  height: 100%;
  display: block;
}

/* 牛马杀桌景：三张职场行动卡 */
.vx-nms-trio {
  display: flex;
  gap: 6px;
}

.vx-nms-mini {
  width: 42px;
  height: 56px;
  border-radius: 10px;
  background: #ffffff;
  color: #1e293b;
  box-shadow: 0 6px 14px rgba(0, 0, 0, .18);
  display: flex;
  align-items: center;
  justify-content: center;
  font-size: 13px;
  font-weight: 700;
  writing-mode: vertical-rl;
  letter-spacing: 2px;
}
.vx-nms-mini.is-left { color: #0f766e; transform: rotate(-7deg); }
.vx-nms-mini.is-mid { color: #4338ca; transform: translateY(-4px); }
.vx-nms-mini.is-right { color: #c2410c; transform: rotate(7deg); }

.vx-seat-cap {
  max-width: 72px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.vx-seat {
  position: absolute;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}
.vx-seat.is-top { top: 0; left: 50%; transform: translateX(-50%); }
.vx-seat.is-left { left: 4px; top: 50%; transform: translateY(-50%); }
.vx-seat.is-right { right: 4px; top: 50%; transform: translateY(-50%); }

.vx-seat-plus {
  position: absolute;
  bottom: 0;
  left: 50%;
  transform: translateX(-50%);
  width: 52px;
  height: 52px;
  border-radius: 50%;
  background: var(--solid);
  color: var(--solidT);
  box-shadow: var(--vx-sh-avatar);
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-game-hero-title { margin: 0 0 6px; }
.vx-open-room .vx-caption, .vx-game-hero-sub { overflow-wrap: anywhere; white-space: normal; }
.vx-game-hero-sub { margin: 0 0 18px; color: var(--sub); }
.vx-game-cta { width: 100%; }

.vx-game-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.vx-game-card {
  position: relative;
  height: 128px;
  padding: 16px;
  text-align: left;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  overflow: hidden;
}

.vx-game-card.is-disabled {
  opacity: .5;
}

.vx-gc-title {
  font-size: 17px;
  line-height: 24px;
  font-weight: 600;
  color: var(--ink);
  margin-bottom: 2px;
}

.vx-gc-played {
  margin-top: auto;
  font-weight: 500;
}

.vx-game-card[data-game="pelican"] {
  background: color-mix(in srgb, #47ddd9 23%, var(--card, #fff));
}

.vx-gc-icon {
  position: absolute;
  right: 6px;
  bottom: 5px;
  max-width: 48%;
  object-position: right bottom;
  filter: drop-shadow(0 4px 5px #10294220);
}

.vx-room-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-open-room {
  padding: 14px 16px;
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-or-copy {
  flex: 1;
  min-width: 0;
}

.vx-lb-head-left {
  display: inline-flex;
  align-items: center;
  gap: 10px;
}

.vx-lb-period {
  display: inline-flex;
  padding: 2px;
  border-radius: 14px;
  background: var(--fill);
  gap: 2px;
}

.vx-lb-period-btn {
  min-height: 28px;
  padding: 0 10px;
  border-radius: 12px;
  font-size: 12px;
  font-weight: 600;
  color: var(--sub);
  transition: background .18s ease, color .18s ease;
}

.vx-lb-period-btn.is-active {
  background: var(--card);
  color: var(--on);
  box-shadow: 0 1px 4px rgba(var(--sh), .10);
}

.vx-lb-chips {
  margin-bottom: 10px;
}

.vx-rank-sorts {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 6px;
  margin-bottom: 10px;
}

.vx-rank-sort-btn {
  min-height: 44px;
  border-radius: 16px;
  background: var(--fill);
  color: var(--sub);
  font-size: 13px;
  font-weight: 600;
}

.vx-rank-sort-btn.is-active {
  background: var(--btn);
  color: var(--btnT);
}

.vx-lb-card {
  padding: 6px 14px;
}

.vx-lb-empty {
  padding: 24px 8px;
  text-align: center;
}

.vx-lb-row {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 10px 0;
}

.vx-lb-rank {
  width: 24px;
  text-align: center;
  font-size: 15px;
  font-weight: 700;
  color: var(--sub);
  font-variant-numeric: tabular-nums;
}

.vx-lb-rank.is-top {
  color: var(--on);
}

.vx-lb-copy {
  flex: 1;
  min-width: 0;
}

.vx-lb-rate {
  font-size: 15px;
  font-weight: 600;
  color: var(--on);
  font-variant-numeric: tabular-nums;
}

.vx-lb-mine {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 12px 0 8px;
  border-top: 1px solid color-mix(in srgb, var(--ink) 8%, transparent);
}

.vx-demo-sheet {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.vx-demo-rules {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-demo-item {
  padding: 12px;
  border-radius: 16px;
  background: var(--fill);
}

.vx-games-page .vx-game-hero {position:relative;padding:15px 17px;text-align:left;color:white;background:linear-gradient(180deg,#06173620,#071737cc),var(--scene) center/cover;overflow:hidden;min-height:210px;display:flex;align-items:flex-start;flex-direction:column;justify-content:flex-end}
.vx-game-hero .vx-table-board {display:none}
.vx-game-hero .vx-table-board.is-werewolf {
  display:flex;position:absolute;top:5px;left:50%;margin-left:-98px;
  transform:scale(.58);transform-origin:top center;pointer-events:none;
  background:#17134363;backdrop-filter:blur(8px);box-shadow:inset 0 1px 3px #fff8;
}
.vx-game-hero .vx-table-stage .vx-seat-plus {position:static;transform:none;width:44px;height:44px;margin-left:auto;flex-shrink:0;background:#17245080;backdrop-filter:blur(12px);border:1px solid #ffffff80}
.vx-game-hero .vx-table-stage .vx-seat-cap {display:none}
.vx-game-hero .vx-game-hero-title {max-width:calc(100% - 98px);overflow-wrap:anywhere}
.vx-game-hero .vx-table-stage .vx-seat {margin-right:-9px}
.vx-game-hero .vx-table-stage .vx-seat :deep(.vx-avatar) {box-shadow:0 0 0 2px #fffa}
.vx-game-hero .vx-table-stage {position:static;height:auto;width:100%;display:flex;justify-content:flex-start;gap:6px;margin:0 auto auto;transform:none}
.vx-game-hero .vx-table-stage .vx-seat {position:static;transform:none;inset:auto;color:white;font-size:11px;flex-direction:row;width:auto;min-width:0}
.vx-game-hero .vx-table-stage .vx-seat :deep(.vx-avatar) {width:30px!important;height:30px!important}
.vx-game-hero .vx-game-hero-sub,.vx-game-hero .vx-game-hero-title {color:white;margin:0 0 4px;text-shadow:0 1px 3px #11213f6b}
.vx-game-hero .vx-game-hero-sub {font-size:13px;max-width:calc(100% - 98px)}
.vx-game-hero .vx-game-cta {position:absolute;right:14px;bottom:14px;width:auto;max-width:96px;padding:0 12px;font-size:14px}
</style>
