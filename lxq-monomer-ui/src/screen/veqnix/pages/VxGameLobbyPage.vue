<template>
  <div class="vx-page vx-lobby-page">
    <VxTopBar mode="detail" title="开房间" :edge-fade="edgeFade">
      <template #actions>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="按房号加入" @click="joinNoOpen = true">
          <VxIcon name="hash" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <!-- 当前选中的游戏主图标与标题（AppLobby 1:1 复刻） -->
    <div class="vx-lobby-hero">
      <VxGlassIcon :name="activeGame.icon" :size="112" />
      <h1 class="vx-lobby-name">{{ activeGame.name }}</h1>
      <p class="vx-caption">{{ activeGame.players }}</p>
    </div>

    <!-- 5 款游戏横排切换器 -->
    <div class="vx-game-switcher" role="tablist" aria-label="选择游戏">
      <button
        v-for="g in GAMES"
        :key="g.type"
        type="button"
        role="tab"
        :aria-selected="selectedType === g.type"
        class="vx-gs-btn vx-tap"
        :class="{ 'is-active': selectedType === g.type }"
        @click="selectGame(g.type)"
      >
        <VxGlassIcon :name="g.icon" :size="40" />
      </button>
    </div>

    <!-- 规则设置卡（打几局 / 谁能进 / 局内选项） -->
    <div class="vx-card vx-rule-card">
      <!-- 麻将 & 斗地主：打几局（feat/game-match-rounds） -->
      <div v-if="selectedType === 'mahjong' || selectedType === 'ddz'" class="vx-rule-row">
        <span class="vx-row-title">打几局</span>
        <div class="vx-seg-pills">
          <button
            v-for="r in [4, 8, 16]"
            :key="r"
            type="button"
            class="vx-seg-pill"
            :class="{ 'is-active': rounds === r }"
            @click="rounds = r"
          >
            {{ r }} 局
          </button>
        </div>
      </div>

      <!-- 斗地主人数 -->
      <div v-if="selectedType === 'ddz'" class="vx-rule-row">
        <span class="vx-row-title">几个人玩</span>
        <div class="vx-seg-pills">
          <button type="button" class="vx-seg-pill" :class="{ 'is-active': ddzPlayers === 3 }" @click="ddzPlayers = 3">3 人</button>
          <button type="button" class="vx-seg-pill" :class="{ 'is-active': ddzPlayers === 4 }" @click="ddzPlayers = 4">4 人</button>
        </div>
      </div>

      <!-- 麻将字牌开关 -->
      <div v-if="selectedType === 'mahjong'" class="vx-rule-row">
        <span class="vx-row-title">牌库</span>
        <div class="vx-seg-pills">
          <button type="button" class="vx-seg-pill" :class="{ 'is-active': !includeHonors }" @click="includeHonors = false">112 张</button>
          <button type="button" class="vx-seg-pill" :class="{ 'is-active': includeHonors }" @click="includeHonors = true">136 张</button>
        </div>
      </div>

      <!-- 牛马杀人数 -->
      <div v-if="selectedType === 'nms'" class="vx-rule-row">
        <span class="vx-row-title">几个人玩</span>
        <div class="vx-seg-pills">
          <button v-for="n in [4, 6, 8]" :key="n" type="button" class="vx-seg-pill" :class="{ 'is-active': nmsPlayers === n }" @click="nmsPlayers = n">{{ n }} 人</button>
        </div>
      </div>

      <!-- 谁能进（feat/game-room-access） -->
      <div v-if="selectedType !== 'gomoku'" class="vx-rule-row">
        <span class="vx-row-title">谁能进</span>
        <div class="vx-seg-pills">
          <button type="button" class="vx-seg-pill" :class="{ 'is-active': accessMode === 'FRIEND' }" @click="accessMode = 'FRIEND'">好友</button>
          <button type="button" class="vx-seg-pill" :class="{ 'is-active': accessMode === 'CODE' }" @click="accessMode = 'CODE'">有房号</button>
          <button type="button" class="vx-seg-pill" :class="{ 'is-active': accessMode === 'PUBLIC' }" @click="accessMode = 'PUBLIC'">所有人</button>
        </div>
      </div>

      <!-- 单人快玩（机器人补满） -->
      <div v-if="['mahjong', 'werewolf', 'nms'].includes(selectedType)" class="vx-rule-row">
        <span class="vx-row-title">机器人补位立即开</span>
        <VxSwitch v-model="withBots" />
      </div>
    </div>

    <!-- 叫上谁（好友横滑点选） -->
    <section v-if="friends.length" class="vx-invite-sec">
      <h2 class="vx-section-title">叫上谁</h2>
      <div class="vx-friends-strip">
        <button
          v-for="u in friends"
          :key="u.userId"
          type="button"
          class="vx-friend-pick vx-tap"
          @click="toggleFriend(u.userId)"
        >
          <div class="vx-fp-av">
            <VxAvatar :src="u.avatar" :name="u.displayName" :size="54" />
            <span v-if="pickedFriends.includes(u.userId)" class="vx-fp-ck">
              <VxIcon name="check" :size="13" />
            </span>
          </div>
          <span class="vx-caption vx-ellipsis">{{ u.displayName }}</span>
        </button>
      </div>
    </section>

    <!-- 主按钮：开房 -->
    <button type="button" class="vx-btn-solid vx-create-btn vx-tap" :disabled="creating" @click="createRoom">
      {{ createBtnLabel }}
    </button>

    <!-- 收到的对战邀请 -->
    <section v-if="invites.length" class="vx-rooms-sec">
      <h2 class="vx-section-title">有人叫你打牌</h2>
      <div class="vx-room-list">
        <div v-for="inv in invites" :key="inv.id" class="vx-card vx-room-card">
          <VxAvatar :src="inv.inviterAvatar" :name="inv.inviterNickName || '好友'" :size="40" />
          <div class="vx-rc-copy">
            <strong class="vx-row-title">{{ inv.inviterNickName || '好友' }}</strong>
            <span class="vx-caption">邀请你玩{{ activeGame.name }}</span>
          </div>
          <button type="button" class="vx-btn-soft sm" @click="rejectInvite(inv)">婉拒</button>
          <button type="button" class="vx-btn-solid sm-cta" @click="acceptInvite(inv)">入座</button>
        </div>
      </div>
    </section>

    <!-- 正在进行 / 开放房间 -->
    <section v-if="activeRooms.length || openRooms.length" class="vx-rooms-sec">
      <h2 class="vx-section-title">这会儿开着的桌</h2>
      <div class="vx-room-list">
        <button
          v-for="r in mergedRooms"
          :key="r.roomId || r.id"
          type="button"
          class="vx-card vx-room-card vx-tap"
          @click="enterOrJoin(r)"
        >
          <VxGlassIcon :name="activeGame.icon" :size="36" />
          <div class="vx-rc-copy">
            <strong class="vx-row-title">房号 {{ r.roomNo || r.roomId || r.id }}</strong>
            <span class="vx-caption">
              {{ r._mine ? '你的对局，点此继续' : (r.ruleSummary || `${r.seatedCount || 1} 人在等`) }}
            </span>
          </div>
          <span class="vx-btn-soft sm">{{ r._mine ? '回到桌边' : '加入' }}</span>
        </button>
      </div>
    </section>

    <!-- 按房号加入抽屉 -->
    <VxSheet :open="joinNoOpen" title="输入房间号加入" @close="joinNoOpen = false">
      <form class="vx-join-form" @submit.prevent="submitJoinByNo">
        <input
          v-model.trim="roomNoInput"
          type="text"
          maxlength="20"
          placeholder="输入 6 位房间号"
          class="vx-field"
        />
        <button type="submit" class="vx-btn-solid" style="width: 100%;" :disabled="!roomNoInput || joiningNo">
          {{ joiningNo ? '正在加入…' : `加入${activeGame.name}房间` }}
        </button>
      </form>
    </VxSheet>
  </div>
</template>

<script setup>
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { fetchImUsers } from '@/screen/entities/im/api'
import {
  acceptGameInvite, createGameRoom, fetchActiveGameRooms, fetchPendingInvites, inviteGame, rejectGameInvite
} from '@/screen/entities/game/api'
import {
  acceptMahjongInvite, createMahjongRoom, fetchMahjongActiveRooms, fetchMahjongOpenRooms,
  fetchMahjongPendingInvites, inviteMahjong, joinMahjongByNo, joinMahjongRoom, rejectMahjongInvite
} from '@/screen/entities/game/mahjong'
import {
  acceptDdzInvite, fetchDdzActiveRooms, fetchDdzOpenRooms, fetchDdzPendingInvites,
  inviteDdz, joinDdzRoom, rejectDdzInvite
} from '@/screen/entities/game/ddz'
import {
  acceptWerewolfInvite, createWerewolfRoom, fetchWerewolfActiveRooms, fetchWerewolfOpenRooms,
  fetchWerewolfPendingInvites, inviteWerewolf, joinWerewolfByNo, joinWerewolfRoom, rejectWerewolfInvite
} from '@/screen/entities/game/werewolf'
import {
  acceptNmsInvite, createNmsRoom, fetchNmsActiveRooms, fetchNmsOpenRooms,
  fetchNmsPendingInvites, inviteNms, joinNmsRoom, rejectNmsInvite
} from '@/screen/entities/game/nms'
import { createDdzRoomExt, joinDdzByNo, joinNmsByNo } from '../api'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxSwitch from '../components/VxSwitch.vue'
import VxSheet from '../components/VxSheet.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const im = useImStore()
const remarks = useRemarkStore()

const GAMES = [
  { type: 'mahjong', name: '红中麻将', players: '4 人', icon: 'tile', routeName: 'PortalMahjongHall', path: '/game/mahjong' },
  { type: 'ddz', name: '斗地主', players: '3–4 人', icon: 'cards', routeName: 'PortalDdzHall', path: '/game/ddz' },
  { type: 'gomoku', name: '五子棋', players: '2 人', icon: 'gomoku', routeName: 'PortalGameHall', path: '/game/gomoku' },
  { type: 'werewolf', name: '狼人杀', players: '6–12 人', icon: 'wolf', routeName: 'PortalWerewolfHall', path: '/game/werewolf' },
  { type: 'nms', name: '牛马杀', players: '4–8 人', icon: 'ox', routeName: 'PortalNmsHall', path: '/game/nms' }
]

function detectTypeFromRoute() {
  const n = String(route.name || '')
  if (n === 'PortalDdzHall') return 'ddz'
  if (n === 'PortalGameHall') return 'gomoku'
  if (n === 'PortalWerewolfHall') return 'werewolf'
  if (n === 'PortalNmsHall') return 'nms'
  return 'mahjong'
}

const selectedType = ref(detectTypeFromRoute())
const activeGame = computed(() => GAMES.find((g) => g.type === selectedType.value) || GAMES[0])

const rounds = ref(8)
const accessMode = ref('FRIEND')
const includeHonors = ref(false)
const ddzPlayers = ref(3)
const nmsPlayers = ref(6)
const withBots = ref(false)

const friends = ref([])
const pickedFriends = ref([])
const invites = ref([])
const activeRooms = ref([])
const openRooms = ref([])
const creating = ref(false)

const joinNoOpen = ref(false)
const roomNoInput = ref('')
const joiningNo = ref(false)

const mergedRooms = computed(() => {
  const seen = new Set()
  const out = []
  for (const r of activeRooms.value) {
    const id = String(r.roomId || r.id)
    seen.add(id)
    out.push({ ...r, _mine: true })
  }
  for (const r of openRooms.value) {
    const id = String(r.roomId || r.id)
    if (!seen.has(id)) out.push({ ...r, _mine: r.mySeat >= 0 })
  }
  return out.slice(0, 8)
})

const createBtnLabel = computed(() => {
  if (creating.value) return '正在开房…'
  if (withBots.value && ['mahjong', 'werewolf', 'nms'].includes(selectedType.value)) return '马上单人开一局'
  if (pickedFriends.value.length > 0) return `开房，叫上 ${pickedFriends.value.length} 人`
  return '开房间'
})

function selectGame(type) {
  selectedType.value = type
  pickedFriends.value = []
}

function toggleFriend(uid) {
  const idx = pickedFriends.value.indexOf(uid)
  if (idx >= 0) pickedFriends.value.splice(idx, 1)
  else pickedFriends.value.push(uid)
}

function goRoom(type, roomId) {
  router.push(`/game/${type}/room/${roomId}`)
}

async function createRoom() {
  if (creating.value) return
  creating.value = true
  try {
    const t = selectedType.value
    let res
    if (t === 'mahjong') {
      res = await createMahjongRoom({
        rule: { includeHonors: includeHonors.value ? 1 : 0 },
        withBots: withBots.value,
        accessMode: accessMode.value,
        rounds: rounds.value
      })
    } else if (t === 'ddz') {
      res = await createDdzRoomExt({
        playerMode: ddzPlayers.value,
        accessMode: accessMode.value,
        rounds: rounds.value
      })
    } else if (t === 'gomoku') {
      res = await createGameRoom('gomoku')
    } else if (t === 'werewolf') {
      res = await createWerewolfRoom({
        withBots: withBots.value,
        accessMode: accessMode.value
      })
    } else if (t === 'nms') {
      res = await createNmsRoom({
        playerMode: nmsPlayers.value,
        withBots: withBots.value,
        accessMode: accessMode.value
      })
    }
    const roomId = res?.roomId || res?.id
    if (!roomId) throw new Error('未能创建房间')

    // 顺手邀请勾选的好友
    if (pickedFriends.value.length && !withBots.value) {
      const inviteFn = {
        mahjong: inviteMahjong,
        ddz: inviteDdz,
        gomoku: inviteGame,
        werewolf: inviteWerewolf,
        nms: inviteNms
      }[t]
      const list = t === 'gomoku' ? pickedFriends.value.slice(0, 1) : pickedFriends.value
      await Promise.allSettled(list.map((uid) => inviteFn(roomId, uid)))
    }
    goRoom(t, roomId)
  } catch (err) {
    feedback.error(err?.message || '开房失败')
  } finally {
    creating.value = false
  }
}

async function enterOrJoin(r) {
  const roomId = r.roomId || r.id
  if (r._mine) return goRoom(selectedType.value, roomId)
  try {
    const joinFn = {
      mahjong: joinMahjongRoom,
      ddz: joinDdzRoom,
      werewolf: joinWerewolfRoom,
      nms: joinNmsRoom
    }[selectedType.value]
    if (joinFn) await joinFn(roomId)
    goRoom(selectedType.value, roomId)
  } catch (err) {
    feedback.error(err?.message || '加入失败')
  }
}

async function submitJoinByNo() {
  if (!roomNoInput.value || joiningNo.value) return
  joiningNo.value = true
  try {
    const t = selectedType.value
    let res
    if (t === 'mahjong') res = await joinMahjongByNo(roomNoInput.value)
    else if (t === 'ddz') res = await joinDdzByNo(roomNoInput.value)
    else if (t === 'werewolf') res = await joinWerewolfByNo(roomNoInput.value)
    else if (t === 'nms') res = await joinNmsByNo(roomNoInput.value)
    else {
      feedback.info('五子棋请从邀请或房间列表进入')
      return
    }
    const roomId = res?.roomId || res?.id
    joinNoOpen.value = false
    roomNoInput.value = ''
    if (roomId) goRoom(t, roomId)
  } catch (err) {
    feedback.error(err?.message || '找不到这个房间号')
  } finally {
    joiningNo.value = false
  }
}

async function acceptInvite(inv) {
  try {
    const fn = {
      mahjong: acceptMahjongInvite,
      ddz: acceptDdzInvite,
      gomoku: acceptGameInvite,
      werewolf: acceptWerewolfInvite,
      nms: acceptNmsInvite
    }[selectedType.value]
    const state = await fn(inv.id)
    goRoom(selectedType.value, state?.roomId || inv.roomId)
  } catch (err) {
    feedback.error(err?.message || '加入失败')
  }
}

async function rejectInvite(inv) {
  try {
    const fn = {
      mahjong: rejectMahjongInvite,
      ddz: rejectDdzInvite,
      gomoku: rejectGameInvite,
      werewolf: rejectWerewolfInvite,
      nms: rejectNmsInvite
    }[selectedType.value]
    await fn(inv.id)
    invites.value = invites.value.filter((x) => x.id !== inv.id)
  } catch (err) {
    feedback.error(err?.message || '操作失败')
  }
}

async function loadGameData() {
  const t = selectedType.value
  const loaders = {
    mahjong: [fetchMahjongActiveRooms, fetchMahjongOpenRooms, fetchMahjongPendingInvites],
    ddz: [fetchDdzActiveRooms, fetchDdzOpenRooms, fetchDdzPendingInvites],
    gomoku: [fetchActiveGameRooms, () => Promise.resolve([]), fetchPendingInvites],
    werewolf: [fetchWerewolfActiveRooms, fetchWerewolfOpenRooms, fetchWerewolfPendingInvites],
    nms: [fetchNmsActiveRooms, fetchNmsOpenRooms, fetchNmsPendingInvites]
  }[t]
  const [actRes, openRes, invRes] = await Promise.allSettled(loaders.map((fn) => fn()))
  activeRooms.value = actRes.status === 'fulfilled' && Array.isArray(actRes.value) ? actRes.value : []
  openRooms.value = openRes.status === 'fulfilled' && Array.isArray(openRes.value) ? openRes.value : []
  invites.value = invRes.status === 'fulfilled' && Array.isArray(invRes.value) ? invRes.value : []
}

async function loadFriends() {
  const myId = String(auth.userInfo?.userId || '')
  const map = new Map()
  for (const c of im.conversations || []) {
    if (c.chatType !== 'group' && c.peerUserId && String(c.peerUserId) !== myId) {
      map.set(String(c.peerUserId), {
        userId: c.peerUserId,
        displayName: remarks.displayNameOf(c.peerUserId, c.peerNickName || c.peerUsername) || '好友',
        avatar: c.peerAvatar || ''
      })
    }
  }
  try {
    const users = await fetchImUsers({ pageSize: 20 })
    const rows = Array.isArray(users) ? users : (users?.records || users?.rows || [])
    for (const u of rows) {
      if (u.userId && String(u.userId) !== myId && !map.has(String(u.userId))) {
        map.set(String(u.userId), {
          userId: u.userId,
          displayName: remarks.displayNameOf(u.userId, u.nickName || u.userName) || '站友',
          avatar: u.avatar || ''
        })
      }
    }
  } catch { /* fallback to conversations */ }
  friends.value = [...map.values()].slice(0, 12)
}

watch(selectedType, () => loadGameData())
onMounted(() => {
  loadFriends()
  loadGameData()
})
</script>

<style scoped>
.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-lobby-hero {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  margin-top: 6px;
}

.vx-lobby-name {
  margin: 12px 0 4px;
  font-size: 28px;
  line-height: 34px;
  font-weight: 800;
  color: var(--ink);
}

.vx-game-switcher {
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  gap: 8px;
  margin: 20px 0 22px;
}

.vx-gs-btn {
  height: 60px;
  border-radius: 20px;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background 0.18s ease, transform 0.18s ease;
}

.vx-gs-btn.is-active {
  background: var(--own);
}

.vx-rule-card {
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.vx-rule-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.vx-seg-pills {
  display: inline-flex;
  padding: 3px;
  border-radius: 18px;
  background: var(--fill);
  gap: 2px;
}

.vx-seg-pill {
  height: 34px;
  padding: 0 13px;
  border-radius: 15px;
  font-size: 13px;
  font-weight: 600;
  color: var(--sub);
  transition: background 0.16s ease, color 0.16s ease;
}

.vx-seg-pill.is-active {
  background: var(--card);
  color: var(--ink);
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.08);
}

.vx-invite-sec {
  margin-top: 24px;
}

.vx-friends-strip {
  display: flex;
  gap: 14px;
  overflow-x: auto;
  scrollbar-width: none;
  margin: 0 -20px;
  padding: 2px 20px;
}
.vx-friends-strip::-webkit-scrollbar { display: none; }

.vx-friend-pick {
  flex: none;
  width: 60px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
}

.vx-fp-av {
  position: relative;
}

.vx-fp-ck {
  position: absolute;
  right: -2px;
  bottom: -2px;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: var(--brand);
  color: var(--onbrand);
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 0 0 2px var(--bg);
}

.vx-create-btn {
  width: 100%;
  margin-top: 24px;
}

.vx-rooms-sec {
  margin-top: 26px;
}

.vx-room-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-room-card {
  width: 100%;
  padding: 14px 16px;
  display: flex;
  align-items: center;
  gap: 12px;
  text-align: left;
}

.vx-rc-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.sm-cta {
  height: 36px;
  padding: 0 14px;
  border-radius: 18px;
  font-size: 13px;
}

.vx-join-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-ellipsis {
  max-width: 60px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
</style>
