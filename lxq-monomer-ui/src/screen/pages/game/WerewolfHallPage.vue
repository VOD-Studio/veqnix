<template>
  <!-- 狼人杀大厅：创建房间/ 按房间号加入 / 我的对局 / 开放房间 / 待处理邀请 / 战绩排行 -->
  <section class="screen-scope werewolf-hall lobby" data-game="werewolf">
    <GameHallHeader game="werewolf" :stats="myStats" :win-rate="myStats?.winRate != null ? rateText(myStats.winRate) : ''">
      <button type="button" class="is-primary" :disabled="creating" @click="createRoom(true)">
        <AppIcon name="play" :size="17" />{{ creating ? '开局中…' : '单人快玩' }}
      </button>
      <button type="button" :disabled="creating" @click="openCreate">
        <AppIcon name="gamepad" :size="17" />创建房间
      </button>
    </GameHallHeader>

    <GameInviteLink :invite-id="route.query.invite" :load-invites="fetchInvites" @resolved="acceptDeepLink" />
    <div class="lobby__layout">
      <div class="lobby__main">
        <section v-content-arrival class="lobby__panel" :aria-busy="loadingRooms"
                 v-sliding-highlight="{ items: '.lobby__room' }">
          <header class="lobby__panel-head">
            <h2>我的对局</h2>
            <span v-if="activeRooms.length" class="lobby__count">{{ activeRooms.length }} 桌</span>
          </header>

          <GameRoomListFeedback v-if="roomsIssue" :issue="roomsIssue" label="我的对局"
                                :cached="!!activeRooms.length" @retry="loadRooms" />
          <div v-if="loadingRooms && !activeRooms.length" class="lobby__loading" role="status">对局同步中…</div>
          <template v-else-if="activeRooms.length">
            <article v-for="room in activeRooms" :key="room.roomId" class="werewolf-hall__room lobby__room" :class="`is-${String(room.status || '').toLowerCase()}`">
              <span class="lobby__room-mark" aria-hidden="true">{{ room.playerCount || 9 }}人</span>
              <div class="lobby__room-info">
                <GamePortraits :room="room" />
                <div><strong>{{ statusText(room.status) }}</strong><em>房间 {{ room.roomNo }}</em></div>
                <span>{{ room.ruleSummary || '' }}<template v-if="isPlaying(room)"> · 第 {{ room.dayNo || 1 }} 天</template></span>
              </div>
              <div class="lobby__room-acts">
                <button type="button" class="is-primary" @click="enterRoom(room.roomId)">{{ room.status === 'PLAYING' ? '继续对局' : '进入房间' }}</button>
                <button v-if="room.status === 'WAITING' && room.mySeat === 0" type="button" @click="cancelRoom(room)">取消</button>
              </div>
            </article>
          </template>
          <div v-else-if="!roomsIssue" class="lobby__empty">
            <GameEmblem game="werewolf" />
            <strong>还没有进行中的对局</strong>
            <p>凭房间号入座，或与机器人练习推理。</p>
            <button type="button" @click="openCreate">创建房间</button>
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

          <form class="lobby__join" @submit.prevent="joinByNo">
            <input v-model="roomNoInput" @focus="centerJoinForm" maxlength="20" placeholder="输入房间号加入" aria-label="房间号" />
            <button type="submit" class="is-primary" :disabled="joining || !roomNoInput.trim()">按号加入</button>
          </form>

          <GameRoomListFeedback v-if="openIssue" :issue="openIssue" label="开放房间"
                                :cached="!!openRooms.length" @retry="loadOpen" />
          <div v-if="loadingOpen && !openRooms.length" class="lobby__loading" role="status">开放房间同步中…</div>
          <template v-else-if="openRooms.length">
            <article v-for="room in openRooms" :key="room.roomId" class="werewolf-hall__room lobby__room is-open">
              <span class="lobby__room-mark" aria-hidden="true">{{ room.playerCount || 9 }}人</span>
              <div class="lobby__room-info">
                <GamePortraits :room="room" />
                <div><strong>{{ room.ruleSummary || '狼人杀' }}</strong><em>房间 {{ room.roomNo }}</em></div>
                <span>{{ seatsText(room) }} · {{ room.ruleSummary || '' }}</span>
              </div>
              <div class="lobby__room-acts">
                <button v-if="room.mySeat >= 0" type="button" class="is-primary" @click="enterRoom(room.roomId)">我的房间</button>
                <button v-else type="button" class="is-primary" :disabled="joining" @click="join(room)">加入对局</button>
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
              <small>{{ invite.playerCount || 9 }} 人局 · {{ invite.seatedCount || 0 }}/{{ invite.playerCount || 9 }} 人 · {{ expireText(invite) }}</small>
            </div>
            <div class="lobby__invite-acts">
              <button type="button" :disabled="handling" @click="reject(invite)">婉拒</button>
              <button type="button" class="is-primary" :disabled="handling" @click="accept(invite)">入席</button>
            </div>
          </article>
        </section>

        <section v-content-arrival class="lobby__panel lobby__ranking">
          <header class="lobby__panel-head is-small">
            <h2>雀神榜</h2>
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
          <div v-else class="lobby__empty is-compact"><strong>榜上尚无战绩</strong><p>完成一局后即可参与排行。</p></div>
          <div class="lobby__mine">
            <GamePortraits mine :size="25" />
            <span>我的战绩</span>
            <strong>{{ myStats?.totalGames || 0 }} 场 · {{ myStats?.winGames || 0 }} 胜 · {{ rateText(myStats?.winRate) }}</strong>
          </div>
        </section>
      </aside>
    </div>

    <!-- 创建房间：选择人数、角色、时限与机器人补位 -->
    <Teleport to="body">
      <div v-if="createVisible" class="screen-scope lobby__focus-mask" data-game="werewolf" @mousedown.self="createVisible = false" @keydown.esc.stop="createVisible = false">
        <div class="lobby__create" role="dialog" v-game-dialog aria-modal="true" tabindex="-1" aria-label="创建狼人杀房间">
          <strong>创建狼人杀房间</strong>

          <div class="lobby__create-row">
            <span>人数</span>
            <div class="werewolf-hall__create-modes lobby__create-modes" v-sliding-highlight="modeHighlight">
              <button v-for="count in [6, 7, 8, 9, 10, 11, 12]" :key="count" type="button"
                :aria-pressed="draft.playerCount === count" @click="applyPreset(count)">
                {{ count }}人
              </button>
            </div>
            <p class="lobby__wall-line">
              板子构成 <b>{{ draft.playerCount }}</b> 人 = 狼人 {{ draft.wolfCount }} + 神职 {{ godCount }} + 平民 {{ villagerCount }}
            </p>
          </div>

          <details class="lobby__details">
            <summary>角色、时限和规则</summary>
            <fieldset class="lobby__choices">
              <legend>神职（夜晚行动顺序：守卫 → 预言家 → 女巫）</legend>
              <label>
                <input v-model="draft.guard" type="checkbox" />
                <span>守卫<small>守护一人免受袭击,不可连守</small></span>
              </label>
              <label>
                <input v-model="draft.seer" type="checkbox" />
                <span>预言家<small>查验一名玩家阵营</small></span>
              </label>
              <label>
                <input v-model="draft.witch" type="checkbox" />
                <span>女巫<small>解药+毒药,一晚一瓶</small></span>
              </label>
              <label>
                <input v-model="draft.hunter" type="checkbox" />
                <span>猎人<small>出局时开枪带走一人</small></span>
              </label>
            </fieldset>

            <div class="lobby__create-row lobby__create-pair">
              <label>狼人数
                <input v-model.number="draft.wolfCount" type="number" min="1" :max="maxWolves" />
              </label>
              <label class="lobby__create-check">
                <input v-model="draft.witchSelfSave" type="checkbox" />
                女巫可以自救
              </label>
            </div>

            <div class="lobby__create-row">
              <span>行动时限（秒,10~180）</span>
              <div class="lobby__create-pair">
                <label>夜晚 <input v-model.number="draft.nightSeconds" class="is-mini" type="number" min="10" max="180" /></label>
                <label>发言 <input v-model.number="draft.speechSeconds" class="is-mini" type="number" min="10" max="180" /></label>
                <label>投票 <input v-model.number="draft.voteSeconds" class="is-mini" type="number" min="10" max="180" /></label>
              </div>
            </div>

            <div class="lobby__create-row">
              <span>固定规则</span>
              <ul class="lobby__fixed">
                <li>身份开局随机保密分配；狼人夜间袭击,好人靠发言投票放逐狼人</li>
                <li>狼人全部出局好人胜；存活狼数追平好人狼人胜</li>
                <li>猎人被袭击/放逐可开枪,被毒杀不能开枪；平票无人放逐</li>
                <li>守卫与解药同时生效目标存活（不设同守同救反杀）</li>
              </ul>
            </div>
          </details>

          <div class="lobby__create-row">
            <label class="lobby__create-check">
              <input v-model="draft.withBots" type="checkbox" />
              用机器人补满空位，立即开局
            </label>
          </div>

          <div class="lobby__create-acts">
            <button type="button" @click="createVisible = false">取消</button>
            <button type="button" class="is-primary" :disabled="creating" @click="createRoom()">创建房间</button>
          </div>
          <small class="lobby__create-tip">满员后由房主开始对局，勾选机器人可立即开局。</small>
        </div>
      </div>
    </Teleport>

  </section>
</template>

<script setup>
import GamePortraits from '@/screen/features/game/GamePortraits.vue'
import { vGameDialog } from '@/screen/features/game/gameDialog'
import feedback from '@/utils/feedback'
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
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
  acceptWerewolfInvite,
  cancelWerewolfRoom,
  createWerewolfRoom,
  fetchWerewolfActiveRooms,
  fetchWerewolfDefaultRule,
  fetchWerewolfLeaderboard,
  fetchWerewolfMyStats,
  fetchWerewolfOpenRooms,
  fetchWerewolfPendingInvites,
  joinWerewolfByNo,
  joinWerewolfRoom,
  rejectWerewolfInvite
} from '@/screen/entities/game/werewolf'

const route = useRoute()
const router = useRouter()
const game = useGameStore()
const remarks = useRemarkStore()

/** 他人展示名：好友备注优先，回退昵称 */
function nameOf(userId, fallback) {
  return remarks.displayNameOf(userId, fallback) || fallback
}

const RANK_SORTS = [
  { value: 'winRate', label: '胜率榜', description: '胜率相同时，累计胜场更多者在前' },
  { value: 'winGames', label: '胜场榜', description: '同胜场时，总场数更多者在前' },
  { value: 'totalGames', label: '勤局榜', description: '同场数时，胜场更多者在前' }
]
const modeHighlight = { items: 'button', selected: 'button[aria-pressed=true]' }

const loadingRank = ref(false)
const { rows: activeRooms, loading: loadingRooms, issue: roomsIssue, load: loadRooms } = useGameRoomList(fetchWerewolfActiveRooms)
const { rows: openRooms, loading: loadingOpen, issue: openIssue, load: loadOpen } = useGameRoomList(fetchWerewolfOpenRooms)
const invites = ref([])
const leaderboard = ref([])
const myStats = ref(null)
const rankSort = ref('winRate')
const createVisible = ref(false)
const creating = ref(false)
const joining = ref(false)
const handling = ref(false)
const roomNoInput = ref('')
let removeFrameListener = () => {}

/** 创建表单草稿：默认值来自后端 /rules（与引擎默认一致，不在前端散落魔数） */
const draft = reactive({
  playerCount: 9,
  wolfCount: 3,
  seer: true,
  witch: true,
  hunter: true,
  guard: false,
  witchSelfSave: true,
  nightSeconds: 25,
  speechSeconds: 30,
  voteSeconds: 20,
  withBots: false
})

const PRESETS = {
  6: { wolfCount: 2, seer: true, witch: true, hunter: false, guard: false },
  7: { wolfCount: 2, seer: true, witch: true, hunter: true, guard: false },
  8: { wolfCount: 3, seer: true, witch: true, hunter: true, guard: false },
  9: { wolfCount: 3, seer: true, witch: true, hunter: true, guard: false },
  10: { wolfCount: 3, seer: true, witch: true, hunter: true, guard: true },
  11: { wolfCount: 4, seer: true, witch: true, hunter: true, guard: true },
  12: { wolfCount: 4, seer: true, witch: true, hunter: true, guard: true }
}

function applyPreset(count) {
  draft.playerCount = count
  Object.assign(draft, PRESETS[count])
}

const godCount = computed(() => [draft.seer, draft.witch, draft.hunter, draft.guard].filter(Boolean).length)
const villagerCount = computed(() => Math.max(0, draft.playerCount - draft.wolfCount - godCount.value))
const maxWolves = computed(() => Math.floor((draft.playerCount - 1) / 2))

const rankDescription = computed(() =>
  RANK_SORTS.find((item) => item.value === rankSort.value)?.description || ''
)

function statusText(status) {
  return {
    WAITING: '等待开局', PLAYING: '对局中', SETTLED: '已结算',
    CANCELED: '已取消', ABORTED: '已流局', EXPIRED: '已过期'
  }[status] || status || ''
}

function isPlaying(room) {
  return room.status === 'PLAYING'
}

function seatsText(room) {
  return `${room.seats?.length || 0}/${room.playerCount || 9} 人`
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
  invites.value = await fetchWerewolfPendingInvites() || []
  return invites.value
}

function loadInvites() {
  return fetchInvites().catch(() => {})
}

async function loadRank() {
  loadingRank.value = true
  try {
    leaderboard.value = await fetchWerewolfLeaderboard({ sortBy: rankSort.value, limit: 10 }) || []
  } catch { /* 静默 */ } finally {
    loadingRank.value = false
  }
}

async function loadMyStats() {
  try {
    myStats.value = await fetchWerewolfMyStats()
  } catch { /* 静默 */ }
}

function switchRank(sort) {
  rankSort.value = sort
  loadRank()
}

async function openCreate() {
  try {
    const rule = await fetchWerewolfDefaultRule()
    if (rule?.playerCount) {
      applyPreset(rule.playerCount)
      draft.wolfCount = rule.wolfCount ?? draft.wolfCount
      draft.seer = !!rule.seer
      draft.witch = !!rule.witch
      draft.hunter = !!rule.hunter
      draft.guard = !!rule.guard
      draft.witchSelfSave = rule.witchSelfSave !== false
      draft.nightSeconds = rule.nightSeconds ?? 25
      draft.speechSeconds = rule.speechSeconds ?? 30
      draft.voteSeconds = rule.voteSeconds ?? 20
    }
  } catch { /* 回退内置默认 */ }
  createVisible.value = true
}

async function createRoom(quick = false) {
  if (creating.value) return
  creating.value = true
  try {
    const state = await createWerewolfRoom(quick ? { withBots: true } : {
      rule: {
        playerCount: draft.playerCount,
        wolfCount: draft.wolfCount,
        seer: draft.seer,
        witch: draft.witch,
        hunter: draft.hunter,
        guard: draft.guard,
        witchSelfSave: draft.witchSelfSave,
        nightSeconds: draft.nightSeconds,
        speechSeconds: draft.speechSeconds,
        voteSeconds: draft.voteSeconds
      },
      withBots: draft.withBots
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
    await joinWerewolfRoom(room.roomId)
    enterRoom(room.roomId)
  } catch (error) {
    feedback.error(error?.message || '加入失败')
  } finally {
    joining.value = false
  }
}

function centerJoinForm(event) {
  if (window.matchMedia('(max-width: 760px)').matches) {
    event.target.form?.scrollIntoView({ block: 'center', behavior: 'instant' })
  }
}

async function joinByNo() {
  const roomNo = roomNoInput.value.trim()
  if (!roomNo) return
  joining.value = true
  try {
    const state = await joinWerewolfByNo(roomNo)
    roomNoInput.value = ''
    enterRoom(state.roomId)
  } catch (error) {
    feedback.error(error?.message || '加入失败')
  } finally {
    joining.value = false
  }
}

function enterRoom(roomId) {
  router.push(`/game/werewolf/room/${roomId}`)
}

async function cancelRoom(room) {
  try {
    await cancelWerewolfRoom(room.roomId)
    feedback.info('房间已取消')
    loadRooms()
  } catch (error) {
    feedback.error(error?.message || '取消失败')
  }
}

async function accept(invite) {
  handling.value = true
  try {
    const state = await acceptWerewolfInvite(invite.id)
    invites.value = invites.value.filter((item) => item.id !== invite.id)
    router.push(`/game/werewolf/room/${state.roomId}`)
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
    await rejectWerewolfInvite(invite.id)
    invites.value = invites.value.filter((item) => item.id !== invite.id)
  } catch (error) {
    feedback.error(error?.message || '操作失败')
  } finally {
    handling.value = false
  }
}

/** ?invite= 铃铛/卡片跳转直达确认 */
function acceptDeepLink(invite) {
  if (invite) accept(invite)
}

function onFrame(type, data) {
  if (type === 'werewolf.invite' && data?.id && !invites.value.some((item) => item.id === data.id)) {
    invites.value.unshift(data)
  }
  if (type === 'werewolf.room.event') {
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
