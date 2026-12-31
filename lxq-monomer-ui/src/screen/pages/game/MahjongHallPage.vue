<template>
  <!-- 麻将大厅：创建房间（含字牌开关实时显示牌墙 112/136）/ 按房间号加入 / 我的牌局 / 开放房间 / 待处理邀请 / 战绩排行 -->
  <section class="screen-scope mahjong-hall lobby" data-game="mahjong">
    <GameHallHeader game="mahjong" :stats="myStats" :win-rate="myStats?.winRate != null ? rateText(myStats.winRate) : ''">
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
            <h2>我的牌局</h2>
            <span v-if="activeRooms.length" class="lobby__count">{{ activeRooms.length }} 桌</span>
          </header>

          <GameRoomListFeedback v-if="roomsIssue" :issue="roomsIssue" label="我的牌局"
                                :cached="!!activeRooms.length" @retry="loadRooms" />
          <div v-if="loadingRooms && !activeRooms.length" class="lobby__loading" role="status">牌局同步中…</div>
          <template v-else-if="activeRooms.length">
            <article v-for="room in activeRooms" :key="room.roomId" class="mahjong-hall__room lobby__room" :class="`is-${String(room.status || '').toLowerCase()}`">
              <span class="lobby__room-mark" aria-hidden="true">{{ room.poolSize || 112 }}</span>
              <div class="lobby__room-info">
                <GamePortraits :room="room" />
                <div><strong>{{ statusText(room.status) }}</strong><em>房间 {{ room.roomNo }}</em></div>
                <span>{{ room.ruleSummary || '' }}<template v-if="isPlaying(room)"> · 第 {{ room.turnNo || 0 }} 巡</template><template v-if="room.myWinner"> · 我胡了</template></span>
              </div>
              <div class="lobby__room-acts">
                <button type="button" class="is-primary" @click="enterRoom(room.roomId)">{{ room.status === 'PLAYING' ? '继续对局' : '进入房间' }}</button>
                <button v-if="room.status === 'WAITING' && room.mySeat === 0" type="button" @click="cancelRoom(room)">取消</button>
              </div>
            </article>
          </template>
          <div v-else-if="!roomsIssue" class="lobby__empty">
            <GameEmblem game="mahjong" />
            <strong>还没有进行中的牌局</strong>
            <p>输入房间号加入好友，或单人练习。</p>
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
            <article v-for="room in openRooms" :key="room.roomId" class="mahjong-hall__room lobby__room is-open">
              <span class="lobby__room-mark" aria-hidden="true">{{ room.poolSize || 112 }}</span>
              <div class="lobby__room-info">
                <GamePortraits :room="room" />
                <div><strong>{{ room.poolSize === 136 ? '含字牌 136 张' : '仅数牌 112 张' }}</strong><em>房间 {{ room.roomNo }}</em></div>
                <span>{{ seatsText(room) }} · {{ room.ruleSummary || '' }}</span>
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
              <small>{{ invite.includeHonors === 1 ? '含字牌 136 张' : '仅数牌 112 张' }} · {{ invite.seatedCount || 0 }}/4 人 · {{ expireText(invite) }}</small>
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

    <!-- 创建房间：含字牌开关（实时牌墙 112/136）+ 底分 + 杠分 + 番数表（如实展示）+ 机器人 -->
    <Teleport to="body">
      <div v-if="createVisible" class="screen-scope lobby__focus-mask" data-game="mahjong" @mousedown.self="createVisible = false" @keydown.esc.stop="createVisible = false">
        <div class="lobby__create" role="dialog" v-game-dialog aria-modal="true" tabindex="-1" aria-label="创建麻将房间">
          <strong>创建麻将房间</strong>

          <div class="lobby__create-row">
            <span>牌池</span>
            <div class="mahjong-hall__create-modes lobby__create-modes" v-sliding-highlight="modeHighlight">
              <button type="button" :aria-pressed="!draft.includeHonors" @click="draft.includeHonors = false">
                仅数牌 + 红中<small>112 张</small>
              </button>
              <button type="button" :aria-pressed="draft.includeHonors" @click="draft.includeHonors = true">
                含东南西北发白<small>136 张</small>
              </button>
            </div>
            <p class="lobby__wall-line">
              牌墙总数 <b>{{ wallTotal }}</b> 张 · 万/筒/条各 36 + 红中 4<template v-if="draft.includeHonors"> + 字牌 24</template>
            </p>
          </div>

          <details class="lobby__details">
            <summary>吃胡规则、计分与番数表</summary>
            <fieldset class="lobby__choices">
              <legend>吃牌与胡牌</legend>
              <label>
                <input v-model="draft.enableChi" type="checkbox" />
                <span>允许吃牌<small>只能吃上家的数牌</small></span>
              </label>
              <label>
                <input v-model="draft.allowDiscardHu" type="checkbox" @change="draft.allowDiscardHuWithZhong = false" />
                <span>允许点炮胡<small>{{ draft.allowDiscardHu ? '点炮者单付一份' : '关闭时只能自摸' }}</small></span>
              </label>
              <label :class="{ 'is-disabled': !draft.allowDiscardHu }">
                <input v-model="draft.allowDiscardHuWithZhong" type="checkbox" :disabled="!draft.allowDiscardHu" />
                <span>手里有红中也能点炮胡<small>以胡牌者的手牌为准</small></span>
              </label>
            </fieldset>

            <div class="lobby__create-row lobby__create-pair">
              <label>底分
                <input v-model.number="draft.baseScore" type="number" min="1" max="100" />
              </label>
              <label>杠分
                <span class="lobby__create-check">
                  <input v-model="draft.enableKongScore" type="checkbox" />
                  每副杠向三家各收 <input v-model.number="draft.kongScore" class="is-mini" type="number" min="0" max="100" :disabled="!draft.enableKongScore" /> 分
                </span>
              </label>
            </div>

            <div class="lobby__create-row">
              <span>固定规则</span>
              <ul class="lobby__fixed">
                <li>红中恒为赖子，参与胡牌，不可打出、不可碰杠</li>
                <li>可碰、可杠（明杠/暗杠/补杠），杠后牌墙尾部补牌；牌墙摸完流局</li>
                <li>四人局，庄家（房主）先摸牌</li>
              </ul>
            </div>

            <div class="lobby__create-row">
              <span>番数表（底分 × 总番数，番型叠加；自摸三家各付）</span>
              <table class="lobby__fan-table">
                <thead><tr><th>番型</th><th>说明</th><th>番</th></tr></thead>
                <tbody>
                  <tr v-for="fan in FAN_ROWS" :key="fan.code"><td>{{ fan.label }}</td><td>{{ fan.desc }}</td><td>{{ draft.fanTable[fan.code] }}</td></tr>
                </tbody>
              </table>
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
  acceptMahjongInvite,
  cancelMahjongRoom,
  createMahjongRoom,
  fetchMahjongActiveRooms,
  fetchMahjongDefaultRule,
  fetchMahjongLeaderboard,
  fetchMahjongMyStats,
  fetchMahjongOpenRooms,
  fetchMahjongPendingInvites,
  joinMahjongByNo,
  joinMahjongRoom,
  rejectMahjongInvite
} from '@/screen/entities/game/mahjong'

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
const FAN_ROWS = [
  { code: 'PING_HU', label: '平胡', desc: '普通 4 面子 + 1 将' },
  { code: 'PENG_PENG', label: '碰碰胡', desc: '全刻子 + 将（与平胡取其一）' },
  { code: 'QI_DUI', label: '七对', desc: '7 对子，4 张相同算 2 对' },
  { code: 'QING_YI_SE', label: '清一色', desc: '手牌与副露同花色，红中不破色（叠加）' },
  { code: 'GANG_SHANG_KAI', label: '杠上开花', desc: '杠后补牌即胡（叠加）' },
  { code: 'HAI_DI_LAO_YUE', label: '海底捞月', desc: '摸走牌墙最后一张即胡（叠加）' }
]
const modeHighlight = { items: 'button', selected: 'button[aria-pressed=true]' }

const loadingRank = ref(false)
const { rows: activeRooms, loading: loadingRooms, issue: roomsIssue, load: loadRooms } = useGameRoomList(fetchMahjongActiveRooms)
const { rows: openRooms, loading: loadingOpen, issue: openIssue, load: loadOpen } = useGameRoomList(fetchMahjongOpenRooms)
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
  includeHonors: false,
  enableChi: false,
  allowDiscardHu: false,
  allowDiscardHuWithZhong: false,
  baseScore: 1,
  enableKongScore: false,
  kongScore: 1,
  withBots: false,
  fanTable: { PING_HU: 1, PENG_PENG: 2, QING_YI_SE: 4, QI_DUI: 4, GANG_SHANG_KAI: 2, HAI_DI_LAO_YUE: 2 }
})
const wallTotal = computed(() => (draft.includeHonors ? 136 : 112))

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
  return `${room.seats?.length || 0}/4 人`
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
  invites.value = await fetchMahjongPendingInvites() || []
  return invites.value
}

function loadInvites() {
  return fetchInvites().catch(() => {})
}

async function loadRank() {
  loadingRank.value = true
  try {
    leaderboard.value = await fetchMahjongLeaderboard({ sortBy: rankSort.value, limit: 10 }) || []
  } catch { /* 静默 */ } finally {
    loadingRank.value = false
  }
}

async function loadMyStats() {
  try {
    myStats.value = await fetchMahjongMyStats()
  } catch { /* 静默 */ }
}

function switchRank(sort) {
  rankSort.value = sort
  loadRank()
}

async function openCreate() {
  draft.enableChi = false
  draft.allowDiscardHu = false
  draft.allowDiscardHuWithZhong = false
  try {
    const rule = await fetchMahjongDefaultRule()
    if (rule) {
      draft.includeHonors = !!rule.includeHonors
      draft.baseScore = rule.baseScore ?? 1
      draft.enableKongScore = !!rule.enableKongScore
      draft.kongScore = rule.kongScore ?? 1
      draft.fanTable = { ...draft.fanTable, ...(rule.fanTable || {}) }
    }
  } catch { /* 回退内置默认 */ }
  createVisible.value = true
}

async function createRoom(quick = false) {
  if (creating.value) return
  creating.value = true
  try {
    const state = await createMahjongRoom(quick ? { withBots: true } : {
      rule: {
        includeHonors: draft.includeHonors,
        enableChi: draft.enableChi,
        onlySelfDraw: !draft.allowDiscardHu,
        allowDiscardHuWithZhong: draft.allowDiscardHu && draft.allowDiscardHuWithZhong,
        baseScore: draft.baseScore,
        enableKongScore: draft.enableKongScore,
        kongScore: draft.kongScore,
        fanTable: draft.fanTable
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
    await joinMahjongRoom(room.roomId)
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
    const state = await joinMahjongByNo(roomNo)
    roomNoInput.value = ''
    enterRoom(state.roomId)
  } catch (error) {
    feedback.error(error?.message || '加入失败')
  } finally {
    joining.value = false
  }
}

function enterRoom(roomId) {
  router.push(`/game/mahjong/room/${roomId}`)
}

async function cancelRoom(room) {
  try {
    await cancelMahjongRoom(room.roomId)
    feedback.info('房间已取消')
    loadRooms()
  } catch (error) {
    feedback.error(error?.message || '取消失败')
  }
}

async function accept(invite) {
  handling.value = true
  try {
    const state = await acceptMahjongInvite(invite.id)
    invites.value = invites.value.filter((item) => item.id !== invite.id)
    router.push(`/game/mahjong/room/${state.roomId}`)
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
    await rejectMahjongInvite(invite.id)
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
  if (type === 'mahjong.invite' && data?.id && !invites.value.some((item) => item.id === data.id)) {
    invites.value.unshift(data)
  }
  if (type === 'mahjong.room.event') {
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
