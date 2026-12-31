<template>
  <!-- 斗地主大厅：创建房间（3/4人）/ 我的对局 / 开放房间直接加入 / 待处理邀请 / 战绩排行榜 -->
  <section class="screen-scope ddz-hall lobby" data-game="ddz">
    <GameHallHeader game="ddz" :stats="myStats" :win-rate="myStats?.winRate != null ? rateText(myStats.winRate) : ''">
      <button type="button" class="is-primary" :disabled="creating" @click="createRoom(3)"><AppIcon name="play" :size="17" />开三人桌</button>
      <button type="button" :disabled="creating" @click="createRoom(4)"><AppIcon name="users" :size="17" />开四人桌</button>
    </GameHallHeader>

    <GameInviteLink :invite-id="route.query.invite" :load-invites="fetchInvites"
                    @resolved="focusedInviteId = $event?.id ?? null" />
    <div class="lobby__layout">
      <div class="lobby__main">
        <section v-content-arrival class="lobby__panel" :aria-busy="loadingRooms"
                 v-sliding-highlight="{ items: '.lobby__room' }">
          <header class="lobby__panel-head">
            <h2>我的牌局</h2>
            <span v-if="activeRooms.length" class="lobby__count">{{ activeRooms.length }} 局</span>
          </header>

          <GameRoomListFeedback v-if="roomsIssue" :issue="roomsIssue" label="我的牌局"
                                :cached="!!activeRooms.length" @retry="loadRooms" />
          <div v-if="loadingRooms && !activeRooms.length" class="lobby__loading" role="status">牌局列表同步中…</div>
          <template v-else-if="activeRooms.length">
            <article v-for="room in activeRooms" :key="room.roomId" class="ddz-hall__room lobby__room" :class="`is-${String(room.status || '').toLowerCase()}`">
              <span class="lobby__room-mark" aria-hidden="true">{{ room.playerMode || 3 }}</span>
              <div class="lobby__room-info">
                <GamePortraits :room="room" />
                <div><strong>{{ statusText(room.status) }}</strong><em>{{ modeText(room.playerMode) }} · 房间 {{ room.roomNo }}</em></div>
                <span>{{ roomText(room) }}</span>
              </div>
              <div class="lobby__room-acts">
                <button type="button" class="is-primary" @click="enterRoom(room.roomId)">
                  {{ room.status === 'PLAYING' || room.status === 'BIDDING' ? '继续对局' : '进入房间' }}
                </button>
                <button v-if="room.status === 'WAITING' && room.mySeat === 0" type="button"
                        @click="cancelRoom(room)">取消</button>
              </div>
            </article>
          </template>
          <div v-else-if="!roomsIssue" class="lobby__empty">
            <GameEmblem game="ddz" />
            <strong>还没有进行中的牌局</strong>
            <p>三人一副牌，四人两副牌。人齐自动开局。</p>
            <button type="button" @click="createVisible = true">选择玩法</button>
          </div>
        </section>

        <section v-content-arrival class="lobby__panel" :aria-busy="loadingOpen"
                 v-sliding-highlight="{ items: '.lobby__room' }">
          <header class="lobby__panel-head">
            <h2>开放房间</h2>
            <button type="button" class="lobby__refresh" :disabled="loadingOpen" @click="loadOpen">
              <AppIcon name="refresh" :size="13" />{{ loadingOpen ? '同步中' : '刷新' }}
            </button>
          </header>

          <GameRoomListFeedback v-if="openIssue" :issue="openIssue" label="开放房间"
                                :cached="!!openRooms.length" @retry="loadOpen" />
          <div v-if="loadingOpen && !openRooms.length" class="lobby__loading" role="status">开放牌局同步中…</div>
          <template v-else-if="openRooms.length">
            <article v-for="room in openRooms" :key="room.roomId" class="ddz-hall__room lobby__room is-open">
              <span class="lobby__room-mark" aria-hidden="true">{{ room.playerMode || 3 }}</span>
              <div class="lobby__room-info">
                <GamePortraits :room="room" />
                <div><strong>{{ modeText(room.playerMode) }}</strong><em>房间 {{ room.roomNo }}</em></div>
                <span>{{ seatsText(room) }}<template v-if="room.createTime"> · {{ String(room.createTime).replace('T', ' ').slice(5, 16) }}</template></span>
              </div>
              <div class="lobby__room-acts">
                <button v-if="room.mySeat >= 0" type="button" class="is-primary" @click="enterRoom(room.roomId)">我的房间</button>
                <button v-else type="button" class="is-primary" :disabled="joining" @click="join(room)">加入牌局</button>
              </div>
            </article>
          </template>
          <div v-else-if="!openIssue" class="lobby__empty is-compact"><strong>暂无等待中的房间</strong><p>创建一个房间，等牌友来齐。</p></div>
        </section>
      </div>

      <aside class="lobby__side">
        <section v-content-arrival class="lobby__panel lobby__invites"
                 v-sliding-highlight="{ items: '.lobby__invite' }">
          <header class="lobby__panel-head is-small">
            <h2>对局邀请</h2>
            <span v-if="invites.length" class="lobby__count is-cinnabar">{{ invites.length }}</span>
          </header>
          <div v-if="!invites.length" class="lobby__empty is-compact"><AppIcon name="mail" :size="24" /><strong>暂无对战邀请</strong></div>
          <article v-for="invite in invites" :key="invite.id" class="lobby__invite">
            <AppAvatar class="is-clickable" :name="nameOf(invite.inviterId, invite.inviterNickName || invite.inviterUserName)"
                       :src="invite.inviterAvatar" :size="40"
                       @click="openProfileCard(invite.inviterId, $event)" />
            <div class="lobby__invite-copy">
              <strong>{{ nameOf(invite.inviterId, invite.inviterNickName || invite.inviterUserName) }}</strong>
              <small>{{ modeText(invite.playerMode) }} · {{ invite.seatedCount || 0 }}/{{ invite.playerMode }} 人 · {{ expireText(invite) }}</small>
            </div>
            <div class="lobby__invite-acts">
              <button type="button" :disabled="handling" @click="reject(invite)">婉拒</button>
              <button type="button" class="is-primary" :disabled="handling" @click="accept(invite)">入座</button>
            </div>
          </article>
        </section>

        <section v-content-arrival class="lobby__panel lobby__ranking">
          <header class="lobby__panel-head is-small">
            <h2>牌友榜</h2>
          </header>
          <GameRankSort class="lobby__rank-tabs" :options="RANK_SORTS" :model-value="rankSort"
                        @update:model-value="switchRank" />
          <p class="lobby__rank-note">{{ rankDescription }}</p>
          <div v-if="loadingRank" class="lobby__loading is-compact"><span></span>排行榜同步中…</div>
          <template v-else-if="leaderboard.length">
            <article v-for="row in leaderboard" :key="row.userId" class="lobby__rank-row"
                     :class="{ 'is-podium': row.rank <= 3 }">
              <em class="lobby__rank-no" :class="{ 'is-top': row.rank <= 3 }">{{ row.rank }}</em>
              <AppAvatar class="is-clickable" :name="nameOf(row.userId, row.nickName || row.userName)"
                         :src="row.avatar" :size="30"
                         @click="openProfileCard(row.userId, $event)" />
              <div class="lobby__rank-copy"><strong>{{ nameOf(row.userId, row.nickName || row.userName) }}</strong><small>{{ rankValue(row) }}</small></div>
              <span class="lobby__rank-extra"><i v-if="row.springGames" title="春天胜局">春 {{ row.springGames }}</i>{{ row.totalGames }} 场</span>
            </article>
          </template>
          <div v-else class="lobby__empty is-compact"><strong>榜上尚无战绩</strong><p>完成牌局后即可参与排行。</p></div>
          <div class="lobby__mine">
            <GamePortraits mine :size="25" />
            <span>我的战绩</span>
            <strong>{{ myStats?.totalGames || 0 }} 场 · {{ myStats?.winGames || 0 }} 胜 · {{ rateText(myStats?.winRate) }}</strong>
          </div>
        </section>
      </aside>
    </div>

    <!-- 创建房间：选人数模式 -->
    <Teleport to="body">
      <div v-if="createVisible" class="screen-scope lobby__focus-mask" data-game="ddz" @mousedown.self="createVisible = false" @keydown.esc.stop="createVisible = false">
        <div class="lobby__create" role="dialog" v-game-dialog aria-modal="true" tabindex="-1" aria-label="选择人数模式">
          <strong>选择玩法</strong>
          <div class="ddz-hall__create-modes lobby__create-modes" v-sliding-highlight="{ items: 'button' }">
            <button type="button" :disabled="creating" @click="createRoom(3)">
              <strong>3 人局</strong><small>一副牌 · 每人 17 张 + 3 张底牌</small>
            </button>
            <button type="button" :disabled="creating" @click="createRoom(4)">
              <strong>4 人局</strong><small>两副牌 · 每人 25 张 + 8 张底牌</small>
            </button>
          </div>
          <small class="lobby__create-tip">房间在大厅公开，人齐自动开局。</small>
          <div class="lobby__create-acts"><button type="button" @click="createVisible = false">取消</button></div>
        </div>
      </div>
    </Teleport>

    <!-- 通知/卡片直达：?invite= 定位待处理邀请并弹确认 -->
    <Teleport to="body">
      <div v-if="focusInvite" class="screen-scope lobby__focus-mask" data-game="ddz" @mousedown.self="closeFocusInvite" @keydown.esc.stop="closeFocusInvite">
        <div class="lobby__focus" role="dialog" v-game-dialog aria-modal="true" tabindex="-1" aria-label="斗地主邀请">
          <AppAvatar class="is-clickable" :name="nameOf(focusInvite.inviterId, focusInvite.inviterNickName || focusInvite.inviterUserName)"
                     :src="focusInvite.inviterAvatar" :size="44"
                     @click="openProfileCard(focusInvite.inviterId, $event)" />
          <div class="lobby__focus-copy">
            <strong>{{ nameOf(focusInvite.inviterId, focusInvite.inviterNickName || focusInvite.inviterUserName) }}</strong>
            <small>邀请你加入斗地主{{ modeText(focusInvite.playerMode) }}（房间 {{ focusInvite.roomNo }}）</small>
          </div>
          <div class="lobby__focus-acts">
            <button type="button" :disabled="handling" @click="reject(focusInvite); closeFocusInvite()">拒绝</button>
            <button type="button" class="is-primary" :disabled="handling" @click="accept(focusInvite)">接受入座</button>
          </div>
        </div>
      </div>
    </Teleport>

  </section>
</template>

<script setup>
import GamePortraits from '@/screen/features/game/GamePortraits.vue'
import { vGameDialog } from '@/screen/features/game/gameDialog'
import feedback from '@/utils/feedback'
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import GameInviteLink from '@/screen/features/game/GameInviteLink.vue'
import GameRoomListFeedback from '@/screen/features/game/GameRoomListFeedback.vue'
import { useGameRoomList } from '@/screen/features/game/useGameRoomList'
import { useRoute, useRouter } from 'vue-router'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { vContentArrival } from '@/screen/features/content-motion/arrival'
import GameHallHeader from '@/screen/features/game/GameHallHeader.vue'
import GameRankSort from '@/screen/features/game/GameRankSort.vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import GameEmblem from '@/screen/features/game/GameEmblem.vue'
import '@/screen/features/game/lobby.css'
import { useGameStore } from '@/screen/app/store/game'
import { useRemarkStore } from '@/screen/app/store/remark'
import { openProfileCard } from '@/screen/features/im/profileCard'
import {
  acceptDdzInvite,
  cancelDdzRoom,
  createDdzRoom,
  fetchDdzActiveRooms,
  fetchDdzLeaderboard,
  fetchDdzMyStats,
  fetchDdzOpenRooms,
  fetchDdzPendingInvites,
  joinDdzRoom,
  rejectDdzInvite
} from '@/screen/entities/game/ddz'

const route = useRoute()
const router = useRouter()
const game = useGameStore()
const remarks = useRemarkStore()

/** 他人展示名：好友备注优先，回退昵称（排行榜/邀请/座位等门户公共区域统一口径） */
function nameOf(userId, fallback) {
  return remarks.displayNameOf(userId, fallback) || fallback
}

/** 座位展示名（房间列表摘要用） */
function seatName(seat) {
  return nameOf(seat.userId, seat.nickName || seat.userName) || '?'
}

const RANK_SORTS = [
  { value: 'winRate', label: '胜率榜', description: '胜率相同时，累计胜场更多者在前' },
  { value: 'winGames', label: '胜场榜', description: '同胜场时，总场数更多者在前' },
  { value: 'totalGames', label: '勤局榜', description: '同场数时，胜场更多者在前' }
]

const loadingRank = ref(false)
const handling = ref(false)
const joining = ref(false)
const creating = ref(false)
const createVisible = ref(false)
const { rows: activeRooms, loading: loadingRooms, issue: roomsIssue, load: loadRooms } = useGameRoomList(fetchDdzActiveRooms)
const { rows: openRooms, loading: loadingOpen, issue: openIssue, load: loadOpen } = useGameRoomList(fetchDdzOpenRooms)
const invites = ref([])
const leaderboard = ref([])
const rankSort = ref('winRate')
const myStats = ref(null)
let removeFrameListener = () => {}

const rankDescription = computed(() =>
  RANK_SORTS.find((item) => item.value === rankSort.value)?.description || ''
)

/** 通知/聊天卡片直达的邀请确认弹窗（?invite=） */
const focusedInviteId = ref(null)
const focusInvite = computed(() => invites.value.find(item => String(item.id) === String(focusedInviteId.value)) || null)

function closeFocusInvite() {
  if (route.query.invite) router.replace({ query: { ...route.query, invite: undefined } })
}

async function fetchInvites() {
  invites.value = await fetchDdzPendingInvites() || []
  return invites.value
}

function loadInvites() {
  return fetchInvites().catch(() => {})
}

async function loadRank() {
  loadingRank.value = true
  try {
    leaderboard.value = await fetchDdzLeaderboard({ sortBy: rankSort.value, limit: 10 }) || []
  } catch { /* 保持旧列表 */ }
  finally { loadingRank.value = false }
}

async function loadMine() {
  try {
    myStats.value = await fetchDdzMyStats()
  } catch { /* 静默 */ }
}

function switchRank(sort) {
  if (rankSort.value === sort) return
  rankSort.value = sort
  loadRank()
}

async function createRoom(playerMode) {
  if (creating.value) return
  creating.value = true
  try {
    const state = await createDdzRoom(playerMode)
    if (!state?.roomId) throw new Error('未收到房间号，请刷新大厅')
    createVisible.value = false
    enterRoom(state.roomId)
  } catch (error) {
    feedback.error(error?.message || '创建房间失败，请稍后重试')
  } finally {
    creating.value = false
  }
}

async function join(room) {
  joining.value = true
  try {
    const state = await joinDdzRoom(room.roomId)
    if (state?.roomId) enterRoom(state.roomId)
    else enterRoom(room.roomId)
  } catch (error) {
    feedback.error(error?.message || '加入失败')
    loadOpen()
  } finally {
    joining.value = false
  }
}

async function accept(invite) {
  handling.value = true
  try {
    const state = await acceptDdzInvite(invite.id)
    invites.value = invites.value.filter((item) => String(item.id) !== String(invite.id))
    closeFocusInvite()
    enterRoom(state?.roomId || invite.roomId)
  } catch (error) {
    feedback.error(error?.message || '接受邀请失败')
    loadInvites()
  } finally {
    handling.value = false
  }
}

async function reject(invite) {
  handling.value = true
  try {
    await rejectDdzInvite(invite.id)
    invites.value = invites.value.filter((item) => String(item.id) !== String(invite.id))
  } catch (error) {
    feedback.error(error?.message || '操作失败')
  } finally {
    handling.value = false
  }
}

async function cancelRoom(room) {
  try {
    await cancelDdzRoom(room.roomId)
    feedback.info('房间已取消')
    loadRooms()
    loadOpen()
  } catch (error) {
    feedback.error(error?.message || '取消失败')
  }
}

function enterRoom(roomId) {
  router.push(`/game/ddz/room/${roomId}`)
}

function statusText(status) {
  return {
    WAITING: '等待中', BIDDING: '叫分中', PLAYING: '出牌中', SETTLED: '已结算',
    CANCELED: '已取消', ABORTED: '已流局', EXPIRED: '已过期'
  }[status] || status
}

function modeText(mode) {
  return mode === 4 ? '4 人两副牌' : '3 人一副牌'
}

function seatsText(room) {
  const seated = room.seats?.length || 0
  return [`${seated}/${room.playerMode} 人`, (room.seats || []).map(seatName).join('、')].filter(Boolean).join(' · ')
}

function roomText(room) {
  const names = (room.seats || []).map(seatName).join('、')
  const extra = room.multiplier ? ` · ${room.multiplier} 倍` : ''
  return `${names || '等待入座'}${extra}`
}

function expireText(invite) {
  return invite.expireTime ? `${String(invite.expireTime).replace('T', ' ').slice(11, 16)} 前有效` : ''
}

function rateText(rate) {
  if (rate == null) return '-'
  return `${Math.round(rate * 100)}%`
}

function rankValue(row) {
  if (rankSort.value === 'winGames') return `${row.winGames} 胜 / ${row.totalGames} 场`
  if (rankSort.value === 'totalGames') return `${row.totalGames} 场 · ${row.winGames} 胜`
  return `胜率 ${rateText(row.winRate)} · ${row.winGames} 胜`
}

onMounted(() => {
  loadRooms()
  loadOpen()
  if (!route.query.invite) loadInvites()
  loadRank()
  loadMine()
  removeFrameListener = game.addFrameListener((type, data) => {
    if (type === 'ddz.invite') {
      loadInvites()
      return
    }
    // 我的房间开局（别人接受邀请补满员）→ 直达房间
    if (type === 'ddz.state' && data?.roomId && data.mySeat != null && data.mySeat >= 0
        && (data.status === 'BIDDING' || data.status === 'PLAYING')) {
      enterRoom(data.roomId)
    }
  })
})

onBeforeUnmount(() => {
  removeFrameListener()
})
</script>
