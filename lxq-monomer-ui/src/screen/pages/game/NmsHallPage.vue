<template>
  <!-- 牛马杀大厅：创建房间（4~8人/机器人单开）/ 我的对局 / 开放房间 / 待处理邀请 / 战绩排行 -->
  <section class="screen-scope nms-hall lobby" data-game="nms">
    <GameHallHeader game="nms" :stats="myStats" :win-rate="myStats?.winRate != null ? rateText(myStats.winRate) : ''">
      <button type="button" class="is-primary" :disabled="creating" @click="createRoom(true)">
        <AppIcon name="play" :size="17" />{{ creating ? '开局中…' : '单人快玩' }}
      </button>
      <button type="button" :disabled="creating" @click="createVisible = true">
        <AppIcon name="gamepad" :size="17" />创建房间
      </button>
    </GameHallHeader>

    <GameInviteLink :invite-id="route.query.invite" :load-invites="fetchInvites" @resolved="acceptDeepLink" />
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
          <div v-if="loadingRooms && !activeRooms.length" class="lobby__loading" role="status">身份牌局同步中…</div>
          <template v-else-if="activeRooms.length">
            <article v-for="room in activeRooms" :key="room.roomId" class="nms-hall__room lobby__room" :class="`is-${String(room.status || '').toLowerCase()}`">
              <span class="lobby__room-mark" aria-hidden="true">{{ room.playerMode || 4 }}</span>
              <div class="lobby__room-info">
                <GamePortraits :room="room" />
                <div><strong>{{ statusText(room.status) }}</strong><em>{{ room.playerMode }} 人局 · 房间 {{ room.roomNo }}</em></div>
                <span>
                  第 {{ room.roundNo || '-' }} 轮
                  <template v-if="room.resultLabel"> · {{ room.resultLabel }}</template>
                  <template v-if="room.myRole"> · 我是{{ roleText(room.myRole) }}<template v-if="room.myWinner">（胜）</template></template>
                </span>
              </div>
              <div class="lobby__room-acts">
                <button type="button" class="is-primary" @click="enterRoom(room.roomId)">{{ room.status === 'PLAYING' ? '继续对局' : '进入房间' }}</button>
                <button v-if="room.status === 'WAITING' && room.mySeat === 0" type="button" @click="cancelRoom(room)">取消</button>
              </div>
            </article>
          </template>
          <div v-else-if="!roomsIssue" class="lobby__empty">
            <GameEmblem game="nms" />
            <strong>还没有进行中的牌局</strong>
            <p>单人快玩由机器人补齐四人桌。</p>
            <button type="button" @click="createVisible = true">创建房间</button>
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
          <div v-if="loadingOpen && !openRooms.length" class="lobby__loading" role="status">开放房间同步中…</div>
          <template v-else-if="openRooms.length">
            <article v-for="room in openRooms" :key="room.roomId" class="nms-hall__room lobby__room is-open">
              <span class="lobby__room-mark" aria-hidden="true">{{ room.playerMode || 4 }}</span>
              <div class="lobby__room-info">
                <GamePortraits :room="room" />
                <div><strong>{{ room.playerMode }} 人局</strong><em>房间 {{ room.roomNo }}</em></div>
                <span>{{ seatsText(room) }}<template v-if="room.createTime"> · {{ String(room.createTime).replace('T', ' ').slice(5, 16) }}</template></span>
              </div>
              <div class="lobby__room-acts">
                <button v-if="room.mySeat >= 0" type="button" class="is-primary" @click="enterRoom(room.roomId)">我的房间</button>
                <button v-else type="button" class="is-primary" :disabled="joining" @click="join(room)">加入牌局</button>
              </div>
            </article>
          </template>
          <div v-else-if="!openIssue" class="lobby__empty is-compact"><strong>暂无等待中的房间</strong><p>创建一桌，邀请同伴或添加机器人。</p></div>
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
            <AppAvatar class="is-clickable" :name="nameOf(invite.inviterId, invite.inviterNickName)"
                       :src="invite.inviterAvatar" :size="40"
                       @click="openProfileCard(invite.inviterId, $event)" />
            <div class="lobby__invite-copy">
              <strong>{{ nameOf(invite.inviterId, invite.inviterNickName) }}</strong>
              <small>{{ invite.playerMode }} 人局 · {{ invite.seatedCount || 0 }}/{{ invite.playerMode }} 人 · {{ expireText(invite) }}</small>
            </div>
            <div class="lobby__invite-acts">
              <button type="button" :disabled="handling" @click="reject(invite)">婉拒</button>
              <button type="button" class="is-primary" :disabled="handling" @click="accept(invite)">入席</button>
            </div>
          </article>
        </section>

        <section v-content-arrival class="lobby__panel lobby__ranking">
          <header class="lobby__panel-head is-small">
            <h2>谋士榜</h2>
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
              <span class="lobby__rank-extra">{{ row.totalGames }} 场</span>
            </article>
          </template>
          <div v-else class="lobby__empty is-compact"><strong>榜上尚无战绩</strong><p>完成身份局后即可参与排行。</p></div>
          <div class="lobby__mine">
            <GamePortraits mine :size="25" />
            <span>我的战绩</span>
            <strong>{{ myStats?.totalGames || 0 }} 场 · {{ myStats?.winGames || 0 }} 胜 · {{ rateText(myStats?.winRate) }}</strong>
          </div>
        </section>
      </aside>
    </div>

    <!-- 创建房间：人数 + 机器人 -->
    <Teleport to="body">
      <div v-if="createVisible" class="screen-scope lobby__focus-mask" data-game="nms" @mousedown.self="createVisible = false" @keydown.esc.stop="createVisible = false">
        <div class="lobby__create" role="dialog" v-game-dialog aria-modal="true" tabindex="-1" aria-label="创建牛马杀房间">
          <strong>创建牛马杀房间</strong>
          <div class="lobby__create-row">
            <span>人数模式</span>
            <div class="nms-hall__create-modes lobby__create-modes" v-sliding-highlight="modeHighlight">
              <button v-for="mode in [4, 5, 6, 7, 8]" :key="mode" type="button"
                      :aria-pressed="createMode === mode" @click="createMode = mode">{{ mode }} 人</button>
            </div>
          </div>
          <div class="lobby__create-row">
            <span>机器人难度</span>
            <div class="nms-hall__create-modes lobby__create-modes" v-sliding-highlight="modeHighlight">
              <button v-for="item in BOT_LEVELS" :key="item.value" type="button"
                      :aria-pressed="botLevel === item.value" @click="botLevel = item.value">{{ item.label }}</button>
            </div>
          </div>
          <div class="lobby__create-row">
            <span>立即开局</span>
            <label class="lobby__create-check">
              <input v-model="withBots" type="checkbox" />
              用机器人补满空位，立即开局
            </label>
          </div>
          <div class="lobby__create-acts">
            <button type="button" @click="createVisible = false">取消</button>
            <button type="button" class="is-primary" :disabled="creating" @click="createRoom()">创建房间</button>
          </div>
          <small class="lobby__create-tip">至少 4 人由房主开始对局，勾选机器人可立即开局。</small>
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
  acceptNmsInvite,
  cancelNmsRoom,
  createNmsRoom,
  fetchNmsActiveRooms,
  fetchNmsLeaderboard,
  fetchNmsMyStats,
  fetchNmsOpenRooms,
  fetchNmsPendingInvites,
  joinNmsRoom,
  rejectNmsInvite
} from '@/screen/entities/game/nms'

const route = useRoute()
const router = useRouter()
const game = useGameStore()
const remarks = useRemarkStore()

/** 他人展示名：好友备注优先，回退昵称（排行榜/邀请等门户公共区域统一口径） */
function nameOf(userId, fallback) {
  return remarks.displayNameOf(userId, fallback) || fallback
}

const RANK_SORTS = [
  { value: 'winRate', label: '胜率榜', description: '胜率相同时，累计胜场更多者在前' },
  { value: 'winGames', label: '胜场榜', description: '同胜场时，总场数更多者在前' },
  { value: 'totalGames', label: '勤局榜', description: '同场数时，胜场更多者在前' }
]
const BOT_LEVELS = [
  { value: 'SIMPLE', label: '简单' },
  { value: 'NORMAL', label: '普通' },
  { value: 'HARD', label: '困难' }
]
const modeHighlight = { items: 'button', selected: 'button[aria-pressed=true]' }

const loadingRank = ref(false)
const { rows: activeRooms, loading: loadingRooms, issue: roomsIssue, load: loadRooms } = useGameRoomList(fetchNmsActiveRooms)
const { rows: openRooms, loading: loadingOpen, issue: openIssue, load: loadOpen } = useGameRoomList(fetchNmsOpenRooms)
const invites = ref([])
const leaderboard = ref([])
const myStats = ref(null)
const rankSort = ref('winRate')
const createVisible = ref(false)
const createMode = ref(4)
const botLevel = ref('NORMAL')
const withBots = ref(false)
const creating = ref(false)
const joining = ref(false)
const handling = ref(false)
let removeFrameListener = () => {}

const wsConnected = computed(() => game.socketState === 'connected')
const rankDescription = computed(() =>
  RANK_SORTS.find((item) => item.value === rankSort.value)?.description || ''
)

function statusText(status) {
  return {
    WAITING: '等待开局', PLAYING: '对局中', SETTLED: '已结算',
    CANCELED: '已取消', ABORTED: '已流局', EXPIRED: '已过期'
  }[status] || status || ''
}

function roleText(role) {
  return { BOSS: '老板', LOYAL_STAFF: '忠实员工', SLAVE_WORKER: '牛马员工', SPY: '商业间谍' }[role] || role
}

function seatsText(room) {
  const count = room.seats?.length || 0
  return `${count}/${room.playerMode} 人`
}

function rateText(rate) {
  return `${Math.round((rate || 0) * 1000) / 10}%`
}

function rankValue(row) {
  if (rankSort.value === 'winRate') return `胜率 ${rateText(row.winRate)}`
  if (rankSort.value === 'winGames') return `胜场 ${row.winGames}`
  return `场次 ${row.totalGames}`
}

function expireText(invite) {
  if (!invite.expireTime) return ''
  const seconds = Math.max(0, Math.floor((new Date(invite.expireTime).getTime() - Date.now()) / 1000))
  return `${Math.ceil(seconds / 60)} 分钟内有效`
}

async function fetchInvites() {
  invites.value = await fetchNmsPendingInvites() || []
  return invites.value
}

function loadInvites() {
  return fetchInvites().catch(() => {})
}

async function loadRank() {
  loadingRank.value = true
  try {
    leaderboard.value = await fetchNmsLeaderboard({ sortBy: rankSort.value, limit: 10 }) || []
  } catch { /* 静默 */ } finally {
    loadingRank.value = false
  }
}

async function loadMyStats() {
  try {
    myStats.value = await fetchNmsMyStats()
  } catch { /* 静默 */ }
}

function switchRank(sort) {
  rankSort.value = sort
  loadRank()
}

async function createRoom(quick = false) {
  if (creating.value) return
  creating.value = true
  try {
    const state = await createNmsRoom(quick ? { playerMode: 4, botLevel: 'NORMAL', withBots: true } : {
      playerMode: createMode.value,
      botLevel: botLevel.value,
      withBots: withBots.value
    })
    if (!state?.roomId) throw new Error('未收到房间号，请刷新大厅')
    createVisible.value = false
    enterRoom(state.roomId)
  } catch (error) {
    feedback.error(error?.message || '创建失败')
  } finally {
    creating.value = false
  }
}

async function join(room) {
  joining.value = true
  try {
    await joinNmsRoom(room.roomId)
    enterRoom(room.roomId)
  } catch (error) {
    feedback.error(error?.message || '加入失败')
  } finally {
    joining.value = false
  }
}

function enterRoom(roomId) {
  router.push(`/game/nms/room/${roomId}`)
}

async function cancelRoom(room) {
  try {
    await cancelNmsRoom(room.roomId)
    feedback.info('房间已取消')
    loadRooms()
  } catch (error) {
    feedback.error(error?.message || '取消失败')
  }
}

async function accept(invite) {
  handling.value = true
  try {
    const state = await acceptNmsInvite(invite.id)
    invites.value = invites.value.filter((item) => item.id !== invite.id)
    router.push(`/game/nms/room/${state.roomId}`)
  } catch (error) {
    feedback.error(error?.message || '接受失败')
    loadInvites()
  } finally {
    handling.value = false
  }
}

async function reject(invite) {
  handling.value = true
  try {
    await rejectNmsInvite(invite.id)
    invites.value = invites.value.filter((item) => item.id !== invite.id)
  } catch (error) {
    feedback.error(error?.message || '操作失败')
  } finally {
    handling.value = false
  }
}

// ?invite= 铃铛/卡片跳转直达确认
function acceptDeepLink(invite) {
  if (invite) accept(invite)
}

function onFrame(type, data) {
  if (type === 'nms.invite' && data?.id && !invites.value.some((item) => item.id === data.id)) {
    invites.value.unshift(data)
  }
  if (type === 'nms.room.event') {
    loadRooms()
    loadOpen()
  }
}

onMounted(() => {
  loadRooms()
  loadOpen()
  if (!route.query.invite) loadInvites()
  loadRank()
  loadMyStats()
  removeFrameListener = game.addFrameListener(onFrame)
})

onBeforeUnmount(() => {
  removeFrameListener()
})
</script>
