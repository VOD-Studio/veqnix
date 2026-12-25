<template>
  <div class="vx-page vx-games-page">
    <VxTopBar mode="tab" :edge-fade="edgeFade">
      <template #actions>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="输入房间号加入" @click="joinSheetOpen = true">
          <VxIcon name="hash" :size="20" />
        </VxGlass>
        <VxNotifyBell />
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="我的战绩" @click="router.push(`/game/${lbGame}/history`)">
          <VxIcon name="history" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <h1 class="vx-title vx-tab-title">游戏</h1>

    <!-- 主角牌桌 -->
    <section class="vx-game-hero">
      <div class="vx-table-stage">
        <div class="vx-table-board">
          <div class="vx-tile-trio" aria-hidden="true">
            <span class="vx-mj-tile is-red">中</span>
            <span class="vx-mj-tile is-green">發</span>
            <span class="vx-mj-tile is-blue"><span></span></span>
          </div>
        </div>
        <div class="vx-seat is-top">
          <VxAvatar :src="heroSeats[0]?.avatar || ''" :name="heroSeats[0]?.name || '东'" :size="48" floating />
        </div>
        <div class="vx-seat is-left">
          <VxAvatar :src="heroSeats[1]?.avatar || ''" :name="heroSeats[1]?.name || '西'" :size="48" floating />
          <span class="vx-caption">{{ heroSeats[1]?.name || '等待入座' }}</span>
        </div>
        <div class="vx-seat is-right">
          <VxAvatar :src="heroSeats[2]?.avatar || ''" :name="heroSeats[2]?.name || '南'" :size="48" floating />
          <span class="vx-caption">{{ heroSeats[2]?.name || '等待入座' }}</span>
        </div>
        <button type="button" class="vx-seat-plus vx-tap" aria-label="坐下开打" @click="enterHeroTable">
          <VxIcon name="plus" :size="24" />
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
          v-for="g in allGames"
          :key="g.code"
          type="button"
          class="vx-card vx-game-card vx-tap"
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
          <div class="vx-gc-icon">
            <VxGlassIcon :name="g.icon" :size="56" />
          </div>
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
          <VxGlassIcon :name="room.icon" :size="40" />
          <div class="vx-or-copy">
            <div class="vx-row-title">{{ room.gameName }} · {{ seatedCountOf(room) }}/{{ room.maxPlayers }} 人</div>
            <div class="vx-caption">{{ hostNameOf(room) }}开房 · 房号 {{ room.roomNo || room.roomId }}</div>
          </div>
          <button type="button" class="vx-btn-soft sm" @click="joinOpenRoom(room)">加入</button>
        </div>
      </div>
    </section>

    <!-- 排行榜（按所选游戏 + 三种排序 + 我的战绩 + 战绩入口跟随所选游戏） -->
    <section>
      <div class="vx-sec-head">
        <h2>排行榜</h2>
        <button type="button" class="vx-history-link" @click="router.push(`/game/${lbGame}/history`)">
          {{ activeLbGameName }}战绩 <VxIcon name="chevron-right" :size="16" />
        </button>
      </div>
      <div class="vx-chips vx-lb-chips">
        <button
          v-for="g in allGames"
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
        <div v-if="lbLoading" style="padding: 16px; display: flex; flex-direction: column; gap: 10px;">
          <div v-for="i in 3" :key="i" class="vx-skel" style="height: 44px;"></div>
        </div>
        <div v-else-if="!leaderboard.length" class="vx-lb-empty vx-caption">还没有上榜战绩，开一局占个头名</div>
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
    <VxSheet :open="joinSheetOpen" title="输入房间号加入" @close="joinSheetOpen = false">
      <div class="vx-join-sheet">
        <div class="vx-chips">
          <button
            v-for="g in joinableGames"
            :key="g.code"
            type="button"
            class="vx-chip is-card"
            :class="{ 'is-active': joinGame === g.code }"
            @click="joinGame = g.code"
          >
            {{ g.name }}
          </button>
        </div>
        <div class="vx-field" style="margin-top: 12px;">
          <VxIcon name="hash" :size="20" style="color: var(--sub);" />
          <input v-model.trim="roomNoInput" type="text" maxlength="24" placeholder="输入房间号（字母或数字）" aria-label="房间号" />
        </div>
        <button type="button" class="vx-btn-solid" style="width: 100%; margin-top: 16px;" :disabled="!roomNoInput || joiningByNo" @click="submitJoinByNo">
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
          <div v-for="g in CATALOG" :key="g.code" class="vx-demo-item">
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
import { fetchGameTypes, fetchGomokuMyStats } from '@/screen/entities/game/api'
import { fetchMahjongMyStats, fetchMahjongOpenRooms, joinMahjongByNo, joinMahjongRoom } from '@/screen/entities/game/mahjong'
import { fetchDdzMyStats, fetchDdzOpenRooms, joinDdzRoom } from '@/screen/entities/game/ddz'
import { fetchWerewolfMyStats, fetchWerewolfOpenRooms, joinWerewolfByNo, joinWerewolfRoom } from '@/screen/entities/game/werewolf'
import { fetchNmsMyStats, fetchNmsOpenRooms, joinNmsRoom } from '@/screen/entities/game/nms'
import { gameRegistry } from '@/screen/features/game/gameRegistry'
import { openProfileCard } from '@/screen/features/im/profileCard'
import { fetchGameLeaderboardPeriod, joinDdzByNo, joinNmsByNo } from '../api'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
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
  { code: 'mahjong', name: '红中麻将', players: '4 人', icon: 'tile' },
  { code: 'ddz', name: '斗地主', players: '3 或 4 人', icon: 'cards' },
  { code: 'gomoku', name: '五子棋', players: '2 人', icon: 'gomoku' },
  { code: 'werewolf', name: '狼人杀', players: '6 到 12 人', icon: 'wolf' },
  { code: 'nms', name: '牛马杀', players: '4 到 8 人', icon: 'ox' }
]

const RANK_SORTS = [
  { value: 'winRate', label: '胜率榜' },
  { value: 'winGames', label: '胜场榜' },
  { value: 'totalGames', label: '勤局榜' }
]

const enabledSet = ref(new Set(CATALOG.map((g) => g.code)))
const openRooms = ref([])
const statsByGame = reactive({})
const joiningHero = ref(false)

const lbGame = ref('mahjong')
const lbSort = ref('winRate')
const lbLoading = ref(false)
const leaderboard = ref([])
let lbSeq = 0

const joinSheetOpen = ref(false)
const demoSheetOpen = ref(false)
const joinGame = ref('mahjong')
const roomNoInput = ref('')
const joiningByNo = ref(false)

const joinableGames = CATALOG.filter((g) => g.code !== 'gomoku')
const allGames = computed(() => CATALOG.map((g) => ({ ...g, enabled: enabledSet.value.has(g.code) })))
const activeLbGameName = computed(() => CATALOG.find((g) => g.code === lbGame.value)?.name || '红中麻将')
const currentMyStats = computed(() => statsByGame[lbGame.value] || null)

function seatedListOf(room) {
  return (room?.seats || []).filter((s) => s && (s.userId || s.nickName || s.bot))
}

function seatedCountOf(room) {
  const list = seatedListOf(room)
  if (list.length) return list.length
  return Number(room?.seatedCount || room?.playerCount || 1)
}

function hostNameOf(room) {
  const seats = seatedListOf(room)
  const owner = seats.find((s) => s.owner) || seats[0]
  if (owner) return remarks.displayNameOf(owner.userId, owner.nickName || owner.username) || owner.nickName || '朋友'
  return room?.ownerNickName || '朋友'
}

function displayName(row) {
  const base = row?.nickName || row?.username || '玩家'
  return row?.userId ? remarks.displayNameOf(row.userId, base) : base
}

const heroRoom = computed(() => openRooms.value.find((r) => r.game === 'mahjong') || openRooms.value[0] || null)
const heroSeats = computed(() => seatedListOf(heroRoom.value).map((x) => ({
  name: remarks.displayNameOf(x.userId, x.nickName || x.username) || '牌友',
  avatar: x.avatar || ''
})))
const heroTitle = computed(() => {
  if (!heroRoom.value) return '红中麻将，来开一桌'
  const seated = seatedCountOf(heroRoom.value)
  const maxP = heroRoom.value.maxPlayers || 4
  const need = Math.max(1, maxP - seated)
  return `${heroRoom.value.gameName}，${maxP === 4 && need === 1 ? '三缺一' : `差 ${need} 人`}`
})
const heroSub = computed(() => {
  if (!heroRoom.value) return '叫上朋友一起打，也可以加机器人开局'
  return `${hostNameOf(heroRoom.value)}开的房间，房号 ${heroRoom.value.roomNo || heroRoom.value.roomId}`
})
const heroCta = computed(() => (heroRoom.value ? '坐下开打' : '开一桌'))

function formatRate(v) {
  const n = Number(v || 0)
  return `${n > 1 ? Math.round(n) : Math.round(n * 100)}%`
}

function formatRankVal(row) {
  if (lbSort.value === 'winGames') return `${row.winGames || 0} 胜`
  if (lbSort.value === 'totalGames') return `${row.totalGames || 0} 局`
  return formatRate(row.winRate)
}

async function enterHeroTable() {
  if (!auth.isLoggedIn) { router.push({ name: 'UserLogin', query: { redirect: '/game' } }); return }
  if (!heroRoom.value) { router.push(`/game/${lbGame.value}`); return }
  joiningHero.value = true
  try {
    await joinOpenRoom(heroRoom.value)
  } finally {
    joiningHero.value = false
  }
}

async function joinOpenRoom(room) {
  if (!auth.isLoggedIn) { router.push({ name: 'UserLogin', query: { redirect: '/game' } }); return }
  try {
    if (room.game === 'mahjong') await joinMahjongRoom(room.roomId)
    else if (room.game === 'ddz') await joinDdzRoom(room.roomId)
    else if (room.game === 'werewolf') await joinWerewolfRoom(room.roomId)
    else if (room.game === 'nms') await joinNmsRoom(room.roomId)
    router.push(`/game/${room.game}/room/${room.roomId}`)
  } catch (err) {
    feedback.error(err?.message || '加入房间失败')
  }
}

function openLobby(g) {
  if (!g.enabled) { feedback.info(`${g.name}暂未开放`); return }
  router.push(`/game/${g.code}`)
}

async function submitJoinByNo() {
  if (!auth.isLoggedIn) { router.push({ name: 'UserLogin', query: { redirect: '/game' } }); return }
  joiningByNo.value = true
  try {
    let state
    if (joinGame.value === 'mahjong') state = await joinMahjongByNo(roomNoInput.value)
    else if (joinGame.value === 'werewolf') state = await joinWerewolfByNo(roomNoInput.value)
    else if (joinGame.value === 'ddz') state = await joinDdzByNo(roomNoInput.value)
    else if (joinGame.value === 'nms') state = await joinNmsByNo(roomNoInput.value)
    joinSheetOpen.value = false
    roomNoInput.value = ''
    if (state?.roomId) router.push(`/game/${joinGame.value}/room/${state.roomId}`)
  } catch (err) {
    feedback.error(err?.message || '没找到这个房间')
  } finally {
    joiningByNo.value = false
  }
}

async function loadLeaderboard() {
  if (!auth.isLoggedIn) { leaderboard.value = []; return }
  const seq = ++lbSeq
  lbLoading.value = true
  try {
    const res = await fetchGameLeaderboardPeriod(lbGame.value, { sortBy: lbSort.value, period: 'week', limit: 10 })
    if (seq !== lbSeq) return
    leaderboard.value = Array.isArray(res) ? res : []
  } catch {
    if (seq !== lbSeq) return
    leaderboard.value = []
  } finally {
    if (seq === lbSeq) lbLoading.value = false
  }
}

onMounted(async () => {
  if (!auth.isLoggedIn) return
  const [types, mj, ddz, wf, nms, sMj, sDdz, sGo, sWf, sNms] = await Promise.all([
    fetchGameTypes().catch(() => null),
    fetchMahjongOpenRooms().catch(() => []),
    fetchDdzOpenRooms().catch(() => []),
    fetchWerewolfOpenRooms().catch(() => []),
    fetchNmsOpenRooms().catch(() => []),
    fetchMahjongMyStats().catch(() => null),
    fetchDdzMyStats().catch(() => null),
    fetchGomokuMyStats().catch(() => null),
    fetchWerewolfMyStats().catch(() => null),
    fetchNmsMyStats().catch(() => null)
  ])
  if (Array.isArray(types) && types.length) {
    enabledSet.value = new Set(types.map((t) => t.typeCode || t.code))
  }
  if (sMj) statsByGame.mahjong = sMj
  if (sDdz) statsByGame.ddz = sDdz
  if (sGo) statsByGame.gomoku = sGo
  if (sWf) statsByGame.werewolf = sWf
  if (sNms) statsByGame.nms = sNms
  openRooms.value = [
    ...(mj || []).map((r) => ({ ...r, game: 'mahjong', gameName: '红中麻将', icon: 'tile', maxPlayers: 4 })),
    ...(ddz || []).map((r) => ({ ...r, game: 'ddz', gameName: '斗地主', icon: 'cards', maxPlayers: r.playerMode || 3 })),
    ...(wf || []).map((r) => ({ ...r, game: 'werewolf', gameName: '狼人杀', icon: 'wolf', maxPlayers: r.rule?.playerCount || r.maxPlayers || 9 })),
    ...(nms || []).map((r) => ({ ...r, game: 'nms', gameName: '牛马杀', icon: 'ox', maxPlayers: r.playerMode || 4 }))
  ]
  loadLeaderboard()
})

watch([lbGame, lbSort], loadLeaderboard)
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

.vx-gc-icon {
  position: absolute;
  right: 12px;
  bottom: 10px;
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
</style>
