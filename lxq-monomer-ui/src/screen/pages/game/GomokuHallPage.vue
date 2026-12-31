<template>
  <!-- 五子棋大厅：战绩总览 / 我的对局 / 观战 / 邀请 / 多维排行榜 -->
  <section class="screen-scope game-hall lobby" data-game="gomoku">
    <GameHallHeader game="gomoku" :stats="myStats" :win-rate="myStats?.winRate != null ? rateText(myStats.winRate) : ''">
      <button type="button" class="is-primary" @click="pickerVisible = true">
        <AppIcon name="gamepad" :size="17" />邀好友开局
      </button>
    </GameHallHeader>

    <GameInviteLink :invite-id="route.query.invite" :load-invites="game.loadPendingInvites"
                    @resolved="focusedInviteId = $event?.id ?? null" />
    <div class="lobby__layout">
      <div class="lobby__main">
        <section v-content-arrival class="lobby__panel lobby__matches" :aria-busy="loadingRooms"
                 v-sliding-highlight="{ items: '.lobby__room' }">
          <header class="lobby__panel-head">
            <h2>我的棋局</h2>
            <span v-if="activeRooms.length" class="lobby__count">{{ activeRooms.length }} 局</span>
          </header>

          <GameRoomListFeedback v-if="roomsIssue" :issue="roomsIssue" label="我的棋局"
                                :cached="!!activeRooms.length" @retry="loadRooms" />
          <div v-if="loadingRooms && !activeRooms.length" class="lobby__loading" role="status">棋局列表同步中…</div>
          <template v-else-if="activeRooms.length">
            <article v-for="room in activeRooms" :key="room.roomId" class="game-hall__room lobby__room"
                     :class="`is-${String(room.status || '').toLowerCase()}`">
              <span class="lobby__room-mark" aria-hidden="true"></span>
              <div class="lobby__room-info">
                <GamePortraits :room="room" />
                <div><strong>{{ statusText(room.status) }}</strong><em>房间 {{ room.roomNo }}</em></div>
                <span>{{ roomText(room) }}</span>
              </div>
              <div class="lobby__room-acts">
                <button type="button" class="is-primary" @click="enterRoom(room.roomId)">
                  {{ room.status === 'PLAYING' ? '继续对局' : room.status === 'FINISHED' ? '查看结果' : '进入房间' }}
                </button>
                <button v-if="room.status === 'WAITING' || room.status === 'INVITING'" type="button"
                        @click="cancelRoom(room)">取消</button>
              </div>
            </article>
          </template>
          <div v-else-if="!roomsIssue" class="lobby__empty">
            <GameEmblem game="gomoku" />
            <strong>还没有进行中的棋局</strong>
            <p>邀好友对战，你执黑先行。</p>
            <button type="button" @click="pickerVisible = true">发起对局</button>
          </div>
        </section>

        <section v-content-arrival class="lobby__panel lobby__watch" :aria-busy="loadingLive">
          <header class="lobby__panel-head">
            <h2>临枰观战</h2>
            <button type="button" class="lobby__refresh" :disabled="loadingLive" @click="loadLive">
              <AppIcon name="refresh" :size="13" />{{ loadingLive ? '同步中' : '刷新' }}
            </button>
          </header>

          <GameRoomListFeedback v-if="liveIssue" :issue="liveIssue" label="观战棋局"
                                :cached="!!liveRooms.length" @retry="loadLive" />
          <div v-if="loadingLive && !liveRooms.length" class="lobby__loading" role="status">观战棋局同步中…</div>
          <div v-else-if="liveRooms.length" class="lobby__live-list" v-sliding-highlight="{ items: '.lobby__live' }">
            <article v-for="room in liveRooms" :key="room.roomId" class="lobby__live">
              <span class="lobby__live-stones" aria-hidden="true"><i></i><i></i></span>
              <div class="lobby__live-copy">
                <GamePortraits :room="room" :size="31" />
                <strong>{{ nameOf(room.blackPlayerId, room.blackNickName) || '黑方' }} <i>对弈</i> {{ nameOf(room.whitePlayerId, room.whiteNickName) || '白方' }}</strong>
                <small v-if="room.moveCount != null">已落 {{ room.moveCount }} 手<template v-if="room.watcherCount > 0">
                  · {{ room.watcherCount }} 个观战连接
                </template></small>
              </div>
              <button type="button" @click="enterRoom(room.roomId)">入席观战</button>
            </article>
          </div>
          <div v-else-if="!liveIssue" class="lobby__empty is-compact">
            <strong>此刻暂无公开棋局</strong><p>稍后刷新，或先邀好友开一局。</p>
          </div>
        </section>
      </div>

      <aside class="lobby__side">
        <section v-content-arrival class="lobby__panel lobby__invites"
                 v-sliding-highlight="{ items: '.lobby__invite' }">
          <header class="lobby__panel-head is-small">
            <h2>对战邀请</h2>
            <span v-if="game.pendingInvites.length" class="lobby__count is-cinnabar">{{ game.pendingInvites.length }}</span>
          </header>
          <div v-if="!game.pendingInvites.length" class="lobby__empty is-compact"><AppIcon name="mail" :size="24" /><strong>暂无对战邀请</strong>
          </div>
          <article v-for="invite in game.pendingInvites" :key="invite.id" class="lobby__invite">
            <AppAvatar class="is-clickable" :name="nameOf(invite.inviterId, invite.inviterNickName || invite.inviterUserName)"
                       :src="invite.inviterAvatar" :size="40"
                       @click="openProfileCard(invite.inviterId, $event)" />
            <div class="lobby__invite-copy">
              <strong>{{ nameOf(invite.inviterId, invite.inviterNickName || invite.inviterUserName) }}</strong>
              <small>邀你手谈一局 · {{ expireText(invite) }}</small>
            </div>
            <div class="lobby__invite-acts">
              <button type="button" :disabled="handling" @click="reject(invite)">婉拒</button>
              <button type="button" class="is-primary" :disabled="handling" @click="accept(invite)">应战</button>
            </div>
          </article>
        </section>

        <section v-content-arrival class="lobby__panel lobby__ranking">
          <header class="lobby__panel-head is-small">
            <h2>弈者榜</h2>
          </header>

          <GameRankSort class="lobby__rank-tabs" :options="RANK_SORTS" :model-value="rankSort"
                        @update:model-value="switchRank" />
          <p class="lobby__rank-note">{{ rankDescription }}</p>

          <div v-if="loadingRank" class="lobby__loading is-compact"><span></span>排行榜同步中…</div>
          <div v-else-if="rankError" class="lobby__rank-error">
            榜单暂未送达<button type="button" @click="loadRank">重新加载</button>
          </div>
          <template v-else-if="leaderboard.length">
            <div class="lobby__rank-head" aria-hidden="true">
              <span>棋手</span><span>胜场</span><span>总场</span><span>胜率</span>
            </div>
            <div class="lobby__rank-list">
              <article v-for="row in leaderboard" :key="row.userId" class="lobby__rank-row"
                       :class="{ 'is-podium': row.rank <= 3 }">
                <div class="lobby__rank-user">
                  <em :class="{ 'is-top': row.rank <= 3 }">{{ rankLabel(row.rank) }}</em>
                  <AppAvatar class="is-clickable" :name="nameOf(row.userId, row.nickName || row.userName)"
                             :src="row.avatar" :size="30"
                             @click="openProfileCard(row.userId, $event)" />
                  <strong>{{ nameOf(row.userId, row.nickName || row.userName) }}</strong>
                </div>
                <b :class="{ 'is-active': rankSort === 'winGames' }">{{ row.winGames || 0 }}</b>
                <b :class="{ 'is-active': rankSort === 'totalGames' }">{{ row.totalGames || 0 }}</b>
                <b :class="{ 'is-active': rankSort === 'winRate' }">{{ rateText(row.winRate) }}</b>
              </article>
            </div>
          </template>
          <div v-else class="lobby__empty is-compact">
            <strong>榜上尚待题名</strong><p>完成第一局后即可参与排行。</p>
          </div>

          <div class="lobby__rank-mine">
            <GamePortraits mine :size="25" />
            <span>我的胜率榜名次</span>
            <strong>{{ myStats?.winRateRank ? `第 ${myStats.winRateRank} 名` : '尚未上榜' }}</strong>
          </div>
        </section>
      </aside>
    </div>

    <OpponentPicker :visible="pickerVisible" game-name="五子棋" @close="pickerVisible = false" @picked="onOpponentPicked" />

    <!-- 通知/卡片直达：?invite= 定位待处理邀请并弹确认（处理完清 query 防刷新重复弹） -->
    <Teleport to="body">
      <div v-if="focusInvite" class="screen-scope lobby__focus-mask" data-game="gomoku" @mousedown.self="closeFocusInvite" @keydown.esc.stop="closeFocusInvite">
        <div class="lobby__focus" role="dialog" v-game-dialog aria-modal="true" tabindex="-1" aria-label="对战邀请">
          <AppAvatar class="is-clickable" :name="nameOf(focusInvite.inviterId, focusInvite.inviterNickName || focusInvite.inviterUserName)"
                     :src="focusInvite.inviterAvatar" :size="44"
                     @click="openProfileCard(focusInvite.inviterId, $event)" />
          <div class="lobby__focus-copy">
            <strong>{{ nameOf(focusInvite.inviterId, focusInvite.inviterNickName || focusInvite.inviterUserName) }}</strong>
            <small>邀请你进行一局五子棋对战（房间 {{ focusInvite.roomNo }}）</small>
          </div>
          <div class="lobby__focus-acts">
            <button type="button" :disabled="handling" @click="reject(focusInvite); closeFocusInvite()">拒绝</button>
            <button type="button" class="is-primary" :disabled="handling" @click="accept(focusInvite)">接受并开局</button>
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
import OpponentPicker from '@/screen/features/game/OpponentPicker.vue'
import { useGameStore } from '@/screen/app/store/game'
import { useRemarkStore } from '@/screen/app/store/remark'
import { openProfileCard } from '@/screen/features/im/profileCard'
import {
  acceptGameInvite,
  cancelGameRoom,
  createGameRoom,
  fetchActiveGameRooms,
  fetchGomokuLeaderboard,
  fetchGomokuMyStats,
  fetchLiveGameRooms,
  inviteGame,
  rejectGameInvite
} from '@/screen/entities/game/api'

const route = useRoute()
const router = useRouter()
const game = useGameStore()
const remarks = useRemarkStore()

/** 他人展示名：好友备注优先，回退昵称（排行榜/邀请/观战等门户公共区域统一口径） */
function nameOf(userId, fallback) {
  return remarks.displayNameOf(userId, fallback) || fallback
}

const RANK_SORTS = [
  { value: 'winRate', label: '胜率榜', description: '胜率相同时，累计胜场更多者在前' },
  { value: 'winGames', label: '胜场榜', description: '按累计胜场排序，同胜场时总场数更多者在前' },
  { value: 'totalGames', label: '勤弈榜', description: '按累计对局数排序，同场数时胜场更多者在前' }
]

const pickerVisible = ref(false)
const handling = ref(false)
const { rows: activeRooms, loading: loadingRooms, issue: roomsIssue, load: loadRooms } = useGameRoomList(fetchActiveGameRooms)
const { rows: liveRooms, loading: loadingLive, issue: liveIssue, load: loadLive } = useGameRoomList(async () => {
  const result = await fetchLiveGameRooms({ pageNum: 1, pageSize: 8 })
  return result?.records
})
const leaderboard = ref([])
const rankSort = ref('winRate')
const loadingRank = ref(false)
const rankError = ref(false)
const myStats = ref(null)
let removeFrameListener = () => {}

/** 通知/聊天卡片直达的邀请确认弹窗（?invite=） */
const focusedInviteId = ref(null)
const focusInvite = computed(() => game.pendingInvites.find(item => String(item.id) === String(focusedInviteId.value)) || null)

const rankDescription = computed(() =>
  RANK_SORTS.find((item) => item.value === rankSort.value)?.description || ''
)

function closeFocusInvite() {
  if (route.query.invite) router.replace({ query: { ...route.query, invite: undefined } })
}

async function loadRank() {
  loadingRank.value = true
  rankError.value = false
  try {
    leaderboard.value = await fetchGomokuLeaderboard({ sortBy: rankSort.value, limit: 10 }) || []
  } catch {
    rankError.value = true
  } finally {
    loadingRank.value = false
  }
}

async function loadMine() {
  try {
    myStats.value = await fetchGomokuMyStats()
  } catch { /* 战绩概览不阻塞大厅主体 */ }
}

function switchRank(sort) {
  if (rankSort.value === sort) return
  rankSort.value = sort
  loadRank()
}

/** 创建房间 → 邀请 → 停在大厅等 invite.accepted 帧（对方接受即跳房间） */
async function onOpponentPicked(user) {
  pickerVisible.value = false
  try {
    const room = await createGameRoom('gomoku')
    if (!room?.roomId) throw new Error('未收到房间号，请刷新大厅')
    await inviteGame(room.roomId, user.userId)
    feedback.success(`已邀请 ${remarks.contactNameOf(user)}，等待对方响应…`)
    loadRooms()
  } catch (error) {
    feedback.error(error?.message || '发起对战失败，请稍后重试')
  }
}

async function accept(invite) {
  handling.value = true
  try {
    const room = await acceptGameInvite(invite.id)
    game.pendingInvites = game.pendingInvites.filter((item) => String(item.id) !== String(invite.id))
    enterRoom(room.roomId)
  } catch (error) {
    feedback.error(error?.message || '接受邀请失败')
    game.loadPendingInvites().catch(() => {})
  } finally {
    handling.value = false
  }
}

async function reject(invite) {
  handling.value = true
  try {
    await rejectGameInvite(invite.id)
    game.pendingInvites = game.pendingInvites.filter((item) => String(item.id) !== String(invite.id))
  } catch (error) {
    feedback.error(error?.message || '操作失败')
  } finally {
    handling.value = false
  }
}

async function cancelRoom(room) {
  try {
    await cancelGameRoom(room.roomId)
    feedback.info('房间已取消')
    loadRooms()
  } catch (error) {
    feedback.error(error?.message || '取消失败')
  }
}

function enterRoom(roomId) {
  router.push(`/game/gomoku/room/${roomId}`)
}

function statusText(status) {
  return { WAITING: '等待邀请', INVITING: '等待对方响应', PLAYING: '对局进行中', FINISHED: '已结束' }[status] || status
}

function roomText(room) {
  if (room.status === 'PLAYING' || room.status === 'FINISHED') {
    const black = nameOf(room.blackPlayerId, room.blackNickName || room.blackUserName) || '黑方'
    const white = nameOf(room.whitePlayerId, room.whiteNickName || room.whiteUserName) || '白方'
    return `${black}(黑) vs ${white}(白) · ${room.moveCount || 0} 手`
  }
  return room.createTime ? `创建于 ${String(room.createTime).replace('T', ' ').slice(0, 16)}` : ''
}

function expireText(invite) {
  return invite.expireTime ? `${String(invite.expireTime).replace('T', ' ').slice(11, 16)} 前有效` : ''
}

function rateText(rate) {
  if (rate == null) return '-'
  return `${Math.round(rate * 100)}%`
}

function rankLabel(rank) {
  return ['壹', '贰', '叁'][Number(rank) - 1] || rank
}

onMounted(() => {
  loadRooms()
  loadLive()
  loadRank()
  loadMine()
  if (!route.query.invite) game.loadPendingInvites().catch(() => {})
  // 对方接受邀请 → 双方都跳进房间（发起者在本页时由此帧触发）
  removeFrameListener = game.addFrameListener((type, data) => {
    if (type === 'invite.accepted' && data?.roomId) {
      enterRoom(data.roomId)
    }
  })
})

onBeforeUnmount(() => {
  removeFrameListener()
})
</script>
