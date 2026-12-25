<template>
  <div class="vx-page vx-games-page">
    <VxTopBar mode="tab" :edge-fade="edgeFade">
      <template #actions>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="输入房间号加入" @click="joinSheetOpen = true">
          <VxIcon name="hash" :size="20" />
        </VxGlass>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="我的战绩" @click="router.push('/game/mahjong/history')">
          <VxIcon name="history" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <h1 class="vx-title vx-tab-title">游戏</h1>

    <!-- 主角牌桌（1:1 复刻 AppGames 三缺一牌桌视觉） -->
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

    <!-- 换个玩法：2×2 卡片网格 -->
    <section>
      <div class="vx-sec-head">
        <h2>换个玩法</h2>
      </div>
      <div class="vx-game-grid">
        <button
          v-for="g in allGames"
          :key="g.code"
          type="button"
          class="vx-card vx-game-card vx-tap"
          :class="{ 'is-disabled': !g.enabled }"
          @click="openLobby(g)"
        >
          <div class="vx-gc-title">{{ g.name }}</div>
          <div class="vx-caption">{{ g.players }}</div>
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
        <button type="button" @click="router.push('/game/mahjong')">开房间 <VxIcon name="chevron-right" :size="16" /></button>
      </div>
      <div class="vx-room-list">
        <div v-for="room in openRooms" :key="`${room.game}-${room.roomId}`" class="vx-card vx-open-room">
          <VxGlassIcon :name="room.icon" :size="40" />
          <div class="vx-or-copy">
            <div class="vx-row-title">{{ room.gameName }} · {{ room.playerCount }}/{{ room.maxPlayers }} 人</div>
            <div class="vx-caption">{{ room.ownerNickName || '朋友' }}开房 · 房号 {{ room.roomNo }}</div>
          </div>
          <button type="button" class="vx-btn-soft sm" @click="joinOpenRoom(room)">加入</button>
        </div>
      </div>
    </section>

    <!-- 本周榜（对接新合入的 period=week 接口） -->
    <section>
      <div class="vx-sec-head">
        <h2>本周榜</h2>
        <button type="button" @click="router.push('/game/mahjong/history')">我的战绩 <VxIcon name="chevron-right" :size="16" /></button>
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
      <div class="vx-group-card vx-lb-card">
        <div v-if="lbLoading" style="padding: 16px; display: flex; flex-direction: column; gap: 10px;">
          <div v-for="i in 3" :key="i" class="vx-skel" style="height: 44px;"></div>
        </div>
        <div v-else-if="!leaderboard.length" class="vx-lb-empty vx-caption">本周还没有上榜战绩，开一局占个头名</div>
        <div v-else class="vx-lb-list">
          <div v-for="(row, idx) in leaderboard.slice(0, 6)" :key="row.userId || idx" class="vx-lb-row">
            <span class="vx-lb-rank" :class="{ 'is-top': idx < 3 }">{{ idx + 1 }}</span>
            <VxAvatar :src="row.avatar" :name="row.nickName || row.username" :size="36" />
            <div class="vx-lb-copy">
              <div class="vx-row-title">{{ row.nickName || row.username }}</div>
              <div class="vx-caption">{{ row.totalGames || 0 }} 局 · {{ row.winGames || 0 }} 胜</div>
            </div>
            <span class="vx-lb-rate">{{ formatRate(row.winRate) }}</span>
          </div>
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
          <input v-model.trim="roomNoInput" type="text" placeholder="输入 6 位房间号" aria-label="房间号" />
        </div>
        <button type="button" class="vx-btn-solid" style="width: 100%; margin-top: 16px;" :disabled="!roomNoInput || joiningByNo" @click="submitJoinByNo">
          {{ joiningByNo ? '正在进房…' : '加入房间' }}
        </button>
      </div>
    </VxSheet>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { fetchGameTypes } from '@/screen/entities/game/api'
import { fetchMahjongOpenRooms, joinMahjongByNo, joinMahjongRoom } from '@/screen/entities/game/mahjong'
import { fetchDdzOpenRooms, joinDdzRoom } from '@/screen/entities/game/ddz'
import { fetchWerewolfOpenRooms, joinWerewolfByNo, joinWerewolfRoom } from '@/screen/entities/game/werewolf'
import { fetchNmsOpenRooms, joinNmsRoom } from '@/screen/entities/game/nms'
import { fetchGameLeaderboardPeriod, joinDdzByNo, joinNmsByNo } from '../api'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxSheet from '../components/VxSheet.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const router = useRouter()
const auth = useAuthStore()

const CATALOG = [
  { code: 'mahjong', name: '红中麻将', players: '4 人', icon: 'tile' },
  { code: 'ddz', name: '斗地主', players: '3 或 4 人', icon: 'cards' },
  { code: 'gomoku', name: '五子棋', players: '2 人', icon: 'gomoku' },
  { code: 'werewolf', name: '狼人杀', players: '6 到 12 人', icon: 'wolf' },
  { code: 'nms', name: '牛马杀', players: '4 到 8 人', icon: 'ox' }
]

const enabledSet = ref(new Set(CATALOG.map((g) => g.code)))
const openRooms = ref([])
const joiningHero = ref(false)

const lbGame = ref('mahjong')
const lbLoading = ref(false)
const leaderboard = ref([])

const joinSheetOpen = ref(false)
const joinGame = ref('mahjong')
const roomNoInput = ref('')
const joiningByNo = ref(false)

const joinableGames = CATALOG.filter((g) => g.code !== 'gomoku')
const allGames = computed(() => CATALOG.map((g) => ({ ...g, enabled: enabledSet.value.has(g.code) })))

const heroRoom = computed(() => openRooms.value.find((r) => r.game === 'mahjong') || openRooms.value[0] || null)
const heroSeats = computed(() => {
  const s = heroRoom.value?.seats || []
  return s.filter((x) => x.userId || x.nickName).map((x) => ({ name: x.nickName || '牌友', avatar: x.avatar || '' }))
})
const heroTitle = computed(() => {
  if (!heroRoom.value) return '红中麻将，来开一桌'
  const need = Math.max(1, (heroRoom.value.maxPlayers || 4) - (heroRoom.value.playerCount || 1))
  return `${heroRoom.value.gameName}，${need === 1 ? '三缺一' : `差 ${need} 人`}`
})
const heroSub = computed(() => {
  if (!heroRoom.value) return '叫上朋友一起打，也可以加机器人开局'
  return `${heroRoom.value.ownerNickName || '朋友'}开的房间，房号 ${heroRoom.value.roomNo}`
})
const heroCta = computed(() => (heroRoom.value ? '坐下开打' : '开一桌'))

function formatRate(v) {
  const n = Number(v || 0)
  return `${n > 1 ? Math.round(n) : Math.round(n * 100)}%`
}

async function enterHeroTable() {
  if (!auth.isLoggedIn) { router.push({ name: 'UserLogin', query: { redirect: '/game' } }); return }
  if (!heroRoom.value) { router.push('/game/mahjong'); return }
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
  lbLoading.value = true
  try {
    const res = await fetchGameLeaderboardPeriod(lbGame.value, { period: 'week', limit: 6 })
    leaderboard.value = Array.isArray(res) ? res : []
  } catch {
    leaderboard.value = []
  } finally {
    lbLoading.value = false
  }
}

onMounted(async () => {
  if (!auth.isLoggedIn) return
  const [types, mj, ddz, wf, nms] = await Promise.all([
    fetchGameTypes().catch(() => null),
    fetchMahjongOpenRooms().catch(() => []),
    fetchDdzOpenRooms().catch(() => []),
    fetchWerewolfOpenRooms().catch(() => []),
    fetchNmsOpenRooms().catch(() => [])
  ])
  if (Array.isArray(types) && types.length) {
    enabledSet.value = new Set(types.map((t) => t.typeCode || t.code))
  }
  openRooms.value = [
    ...(mj || []).map((r) => ({ ...r, game: 'mahjong', gameName: '红中麻将', icon: 'tile', maxPlayers: 4 })),
    ...(ddz || []).map((r) => ({ ...r, game: 'ddz', gameName: '斗地主', icon: 'cards', maxPlayers: r.playerMode || 3 })),
    ...(wf || []).map((r) => ({ ...r, game: 'werewolf', gameName: '狼人杀', icon: 'wolf', maxPlayers: r.maxPlayers || 9 })),
    ...(nms || []).map((r) => ({ ...r, game: 'nms', gameName: '牛马杀', icon: 'ox', maxPlayers: r.playerMode || 4 }))
  ]
  loadLeaderboard()
})

watch(lbGame, loadLeaderboard)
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
  font-size: 16px;
  font-weight: 600;
  color: var(--on);
  font-variant-numeric: tabular-nums;
}
</style>
