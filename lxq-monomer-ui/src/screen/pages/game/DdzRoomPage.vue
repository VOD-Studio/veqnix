<template>
  <!-- 斗地主房间页：等待入座 → 叫分 → 出牌 → 结算四阶段；全量快照帧（ddz.state）驱动，断线经 REST 详情恢复 -->
  <section data-game="ddz" class="screen-scope match-stage table-room ddz-room" :class="{ 'is-expanded': expanded, 'is-running': isRunning, 'is-loading': loading }">
    <header class="table-room__head match-bar">
      <button type="button" class="ddz-room__back" @click="backHall">
        <AppIcon name="arrow-left" :size="14" /> 大厅
      </button>
      <div class="table-room__title ddz-room__head-info">
        <h1>斗地主</h1>
        <span v-if="room">
          房间 {{ room.roomNo }} · {{ modeText }}<template v-if="room.match"> · {{ matchText(room.match) }}</template><template v-if="room.multiplier"> · {{ room.multiplier }} 倍</template>
        </span>
      </div>
      <GameRoomStatus v-if="room" :action="roundStatus" :connection="game.socketState" :seconds="null"
                    :my-turn="isRunning && myTurn" class="ddz-room__status" />
      <div class="table-room__tools match-tools">
        <button v-if="isWaiting && isOwner" type="button" :disabled="busy" @click="inviteVisible = true">邀请</button>
        <button v-if="isWaiting && !isOwner" type="button" :disabled="busy" @click="leave">退出房间</button>
        <button v-if="isWaiting && isOwner" type="button" :disabled="busy" @click="cancel">解散房间</button>
        <button v-if="isBidding && !myTurn" type="button" :disabled="busy" @click="leave">退出（流局）</button>
        <button v-if="isPlaying" type="button" class="is-danger" :disabled="busy" @click="resign">认输</button>
        <button v-if="isSettled" type="button" @click="overVisible = true">结算详情</button>
        <button v-if="room" type="button" class="expand-button" :aria-pressed="expanded" @click="expanded = !expanded">
          {{ expanded ? '还原' : '放大牌桌' }}
        </button>
        <button type="button" :aria-pressed="chatOpen" @click="chatOpen = !chatOpen">
          聊天<span v-if="unread"> ({{ unread }})</span>
        </button>
      </div>
    </header>

    <div v-if="loading" class="ddz-room__hint tech-loading">斗地主房间同步中…</div>
    <div v-else-if="roomError && !room" class="ddz-room__hint" role="alert">
      <p>{{ roomError }}</p>
      <button class="ddz-room__back" type="button" @click="loadRoom()">重试</button>
    </div>
    <template v-else-if="room">
      <div class="table-room__body ddz-room__body" :class="{ 'has-chat': chatOpen && !compact && !expanded }">
        <div class="ddz-room__table" @click="clearOnTable" :class="{ 'four-seats': room.playerMode === 4 }">
          <YunduArt v-if="yundu" class="game-table-art" scene="pavilion" />
          <div class="ddz-room__felt" aria-hidden="true">
            <svg viewBox="0 0 160 100">
              <path d="M46 57 25 12 62 32 80 4 98 32 135 12 114 57ZM48 66H112L108 75H52Z"/>
              <path d="M5 62H39L43 69H15ZM155 62H121L117 69H145Z"/>
            </svg>
          </div>

          <div class="ddz-room__info">
            <div v-if="isPlaying || isSettled" class="ddz-room__landlord" :title="'地主 · ' + landlordName">
              <span>底分 <b>{{ room.bidScore }}</b></span>
              <div v-if="room.bottomCards?.length" class="ddz-room__bottom">
                <DdzCards table :cards="room.bottomCards" size="mini" aria-label="底牌" />
              </div>
              <span>倍数 <b>{{ room.multiplier }}</b></span>
            </div>
            <div v-else-if="isBidding" class="ddz-room__bids">
              <strong>叫分</strong>
              <span v-for="(bid, index) in room.bids" :key="index">
                <GamePortraits :seats="room.seats" :seat-no="bid.seatNo" :size="21" />
                {{ seatName(bid.seatNo) }} · {{ bidText(bid.score) }}{{ bidMark(bid) }}
              </span>
            </div>
            <strong v-else>{{ statusText }}</strong>
          </div>

          <div v-for="seat in otherSeats" :key="seat.seatNo" class="ddz-room__seat"
               :class="[seatClass(seat), 'pos-' + seatPositions[seat.seatNo]]">
            <div class="ddz-room__portrait">
              <AppAvatar :name="seatName(seat.seatNo)" :src="seat.avatar" :size="64"
                         :action-label="'查看' + seatName(seat.seatNo) + '的资料'" @click="openProfileCard(seat.userId, $event)" />
              <i v-if="seat.role === 1" class="ddz-room__crown" aria-hidden="true"></i>
              <span v-if="!isWaiting" class="ddz-room__count" :aria-label="'剩余' + seat.cardCount + '张'">{{ seat.cardCount }}</span>
            </div>
            <div class="ddz-room__seat-copy">
              <strong :title="seatName(seat.seatNo)">{{ seatName(seat.seatNo) }}</strong>
              <span>{{ isWaiting && seat.owner ? '房主' : roleText(seat) }}</span>
            </div>
            <em v-if="isTurnOf(seat)" class="ddz-room__turn-pill">{{ isBidding ? '叫分中' : '出牌中' }}</em>
          </div>

          <div v-if="isPlaying || isSettled" class="ddz-room__plays">
            <div v-for="seat in otherSeats" :key="seat.seatNo" class="ddz-room__play"
                 :class="'is-' + seatPositions[seat.seatNo]">
              <template v-if="lastActionOf(seat.seatNo)">
                <DdzCards v-if="!lastActionOf(seat.seatNo).pass" :key="lastActionOf(seat.seatNo).cards?.join(',')" table :cards="lastActionOf(seat.seatNo).cards" size="mini" />
                <span v-else class="ddz-room__pass"><GamePortraits :player="seat" :size="22" />不出</span>
              </template>
            </div>
          </div>

          <!-- 等待期：空位提示（房主可邀请） -->
          <div v-if="isWaiting" class="ddz-room__waiting">
            <button v-for="slot in emptySlots" :key="slot" type="button" class="ddz-room__slot" :disabled="!isOwner || busy" @click="inviteVisible = true">
              <template v-if="isOwner"><AppIcon name="plus" :size="16" /><span>邀请好友</span></template>
              <template v-else><AppIcon name="clock" :size="16" /><span>等待加入…</span></template>
            </button>
            <p class="ddz-room__waiting-tip">
              <GamePortraits mine :size="30" />
              {{ isOwner ? '可邀请好友，房间也在大厅展示，人齐自动开局' : '等待房主邀请或更多玩家入座，人齐自动开局' }}
            </p>
          </div>

          <!-- 要不起"盖章"提示：屏幕正中短驻浮层（宣纸衬底+朱砂印章边栏+落章冲击），替代通用 toast -->
          <Transition name="ddz-stamp">
            <div v-if="mustPassVisible" class="ddz-room__stamp" aria-live="polite">
              <i class="ddz-room__stamp-ring" aria-hidden="true"></i>
              <strong>要不起</strong>
              <small>这轮压不过，只能过啦</small>
            </div>
          </Transition>

          <!-- 我的区域：座位信息 + 我出的牌回显 + 手牌 + 动作条 -->
          <div v-if="!isWaiting" class="ddz-room__mine" :class="{ 'is-turn': myTurn }">
            <div class="ddz-room__mine-bar">
              <div v-if="mySeat" class="ddz-room__portrait">
                <AppAvatar :name="seatName(mySeatNo)" :src="mySeat.avatar" :size="52" />
                <i v-if="myRole === 1" class="ddz-room__crown" aria-hidden="true"></i>
              </div>
              <strong>我<em class="ddz-room__role" :class="{ 'is-landlord': myRole === 1, 'is-farmer': myRole === 2 }">{{ myRoleText }}</em></strong>
              <button v-if="isPlaying" type="button" class="ddz-room__smart" :aria-pressed="smart"
                      title="自动补齐顺子、连对和飞机" @click="smart = !smart">智能选牌</button>
              <span class="ddz-room__mine-count">{{ room.myHand?.length || 0 }} 张</span>
              <span v-if="room.canPlay === false && myTurn" class="ddz-room__must-pass">要不起</span>
            </div>

            <!-- 我最近一次出牌/过牌回显（欢乐斗地主式：出的牌显示在自己手牌上方） -->
            <div class="ddz-room__my-play" :key="myLastAction?.cards?.join(',')">
              <DdzCards table v-if="myLastAction && !myLastAction.pass" :cards="myLastAction.cards" size="mini" />
              <span v-else-if="myLastAction && myLastAction.pass" class="ddz-room__pass">你不出</span>
            </div>

            <div class="ddz-room__acts">
              <b v-if="countDown !== null" class="ddz-room__timer" role="timer"
                 :aria-label="'还剩' + countDown + '秒'" :class="{ 'is-urgent': countDown <= 5 }">{{ countDown }}</b>
              <template v-if="isBidding && myTurn">
                <button type="button" class="is-pass" :disabled="acting" @click="bid(0)">不 叫</button>
                <button v-for="score in bidOptions" :key="score" type="button" class="is-play"
                        :disabled="acting" @click="bid(score)">{{ score }} 分</button>
              </template>
              <template v-else-if="isPlaying && myTurn">
                <button type="button" class="is-play" :disabled="acting || !selected.length || !!selectionError" @click="playCards">出 牌</button>
                <button type="button" class="is-pass" :class="{ 'is-forced': room.canPlay === false }"
                        :disabled="acting || mustLead" @click="passCards">
                  {{ mustLead ? '轮你先出' : '不 出' }}
                </button>
                <button type="button" class="is-hint" :disabled="acting" @click="hint">提 示</button>
              </template>
              <span v-else-if="isRunning" class="ddz-room__wait-tip">等待 {{ currentSeatName }} 行动…</span>
              <!-- 结算后留在牌桌：保留终局牌面（各家最后出牌/手牌），可确认再来一局或离开 -->
              <template v-else-if="isSettled">
                <span class="ddz-room__wait-tip">
                  {{ rematchSent ? `已确认，等待其他玩家（${rematchCount}/${seatedCount}）…` : `对局已结束 · ${rematchText(room.match)} ${rematchCount}/${seatedCount}` }}
                </span>
                <button type="button" class="is-pass" @click="backHall">返回大厅</button>
                <button type="button" class="is-play" :disabled="rematchSent || busy" @click="rematch">
                  {{ rematchSent ? '等待其他玩家…' : rematchText(room?.match) }}
                </button>
              </template>
            </div>
            <DdzCards v-if="room.myHand?.length" table class="ddz-room__hand" :cards="room.myHand" :selected="selected"
                      :selectable="isPlaying && !acting" :turn="turn" :can-play="myTurn" :evaluate-pick="evaluatePick"
                      @pick="pickCards" @drag-play="playCards" />
          </div>
        </div>

        <!-- 聊天面板（默认展开；头像左右气泡，同五子棋对局频道样式） -->
        <div v-if="chatOpen && (compact || expanded)" class="table-room__shade" @click="chatOpen = false"></div>
        <aside v-if="chatOpen" class="ddz-room__chat" :class="{ 'table-room__drawer': compact || expanded }">
          <header class="ddz-room__chat-head match-chat-head">
            <strong>房间聊天</strong>
            <QuickMessagePicker :messages="quickMessages" :loading="quickMessagesLoading"
                                :disabled="sendingChat" @open="loadQuickMessages" @select="sendQuickMessage" />
            <button v-if="compact || expanded" type="button" class="table-room__close" @click="chatOpen = false">关闭</button>
          </header>
          <div ref="chatBoxRef" class="ddz-room__chat-list">
            <p v-if="!chatMessages.length" class="ddz-room__chat-empty">还没有人发言，来聊聊这局</p>
            <div v-for="message in chatMessages" :key="message.id" class="ddz-room__chat-item"
                 :class="{ 'is-mine': isMineSender(message.senderId) }">
              <AppAvatar class="ddz-room__chat-avatar is-clickable" :name="nameOf(message.senderId, message.senderNickName) || String(message.senderId)"
                          :src="message.senderAvatar" :size="32"
                          @click="openProfileCard(message.senderId, $event)" />
              <div class="ddz-room__chat-main">
                <small>{{ nameOf(message.senderId, message.senderNickName) || message.senderId }} {{ chatTime(message.createTime) }}</small>
                <p class="chat-bubble" :data-chat-side="isMineSender(message.senderId) ? 'self' : undefined">{{ message.content }}</p>
              </div>
            </div>
          </div>
          <div class="ddz-room__chat-form match-composer">
            <GamePortraits mine :size="25" />
            <textarea v-model="chatInput" rows="1" maxlength="200" placeholder="发送消息（Enter 发送）"
                      @keydown.enter.exact="onSendKey"></textarea>
            <button type="button" class="is-primary" :disabled="!chatInput.trim() || sendingChat" @click="sendChat">发送</button>
          </div>
        </aside>
      </div>
    </template>

    <!-- 邀请选人（多选：一次勾选多位好友批量邀请，上限=剩余空位） -->
    <OpponentPicker :visible="inviteVisible" game-name="斗地主" submit-text="发送邀请"
                    :multiple="true" :max-count="inviteQuota"
                    @close="inviteVisible = false" @picked="onInvited" />

    <!-- 结算弹层：胜负 + 倍数拆解 + 全员亮牌 + 再来一局 -->
    <Teleport to="body">
      <div v-if="overVisible" class="screen-scope ddz-room__over-mask" @mousedown.self="overVisible = false">
        <div class="ddz-room__over match-result" data-game="ddz" role="dialog" aria-label="对局结果">
          <strong class="ddz-room__over-title match-result-title" :class="myWin ? 'is-win' : 'is-lose'">
            {{ myWin ? '胜利！' : '惜败' }}{{ over?.springLabel ? ` · ${over.springLabel}` : '' }}
          </strong>
          <p class="ddz-room__over-sub">
            {{ over?.resultLabel }} · 叫分 {{ over?.bidScore || room?.bidScore }} × 炸弹 ×2×{{ over?.bombTimes || 0 }} = <b>{{ over?.multiplier || room?.multiplier }} 倍</b>
          </p>
          <div class="ddz-room__over-seats">
            <div v-for="seat in over?.seats || []" :key="seat.seatNo" class="ddz-room__over-seat"
                 :class="{ 'is-win': seat.isWinner === 1, 'is-landlord': seat.role === 1, 'is-farmer': seat.role === 2 }">
              <div class="ddz-room__over-user">
                <AppAvatar class="is-clickable" :name="nameOf(seat.userId, seat.nickName || seat.userName) || `座位${seat.seatNo}`"
                           :src="seat.avatar" :size="34"
                           @click="openProfileCard(seat.userId, $event)" />
                <div>
                  <strong>{{ nameOf(seat.userId, seat.nickName || seat.userName) || `座位${seat.seatNo}` }}</strong>
                  <small><em class="ddz-room__over-role" :class="seat.role === 1 ? 'is-landlord' : 'is-farmer'">{{ seat.role === 1 ? '地主' : '农民' }}</em> · <i>{{ scoreDeltaText(seat) }}</i><template v-if="room?.match"> · {{ totalText(room.match, seat.seatNo) }}</template></small>
                </div>
              </div>
              <DdzCards :cards="seat.hand || []" size="mini" empty-text="已出完" />
            </div>
          </div>
          <div class="ddz-room__over-acts match-result-acts">
            <button type="button" @click="backHall">返回大厅</button>
            <button type="button" title="回到牌桌查看上局最后的出牌，稍后再决定" @click="overVisible = false">待准备</button>
            <button type="button" class="is-primary" :disabled="rematchSent || busy" @click="rematch">
              {{ rematchSent ? '等待其他玩家确认…' : rematchText(room?.match) }}
            </button>
          </div>
        </div>
      </div>
    </Teleport>

  </section>
</template>

<script setup>
import GamePortraits from '@/screen/features/game/GamePortraits.vue'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import { useYundu } from '@/screen/shared/theme/yundu'
import './match-stage.css'
import { chatTime } from './chatTime'
import { matchText, rematchText, totalText } from './matchRounds'
import feedback from '@/utils/feedback'
import { combo, completeRun, playError, targetFor } from './ddzPlay'
import { useTurnAction } from './useTurnAction'
import { useTableRoom } from './useTableRoom'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import '@/screen/features/im/chat-appearance.css'
import GameRoomStatus from '@/screen/features/game/GameRoomStatus.vue'
import DdzCards from '@/components/DdzCards/index.vue'
import OpponentPicker from '@/screen/features/game/OpponentPicker.vue'
import QuickMessagePicker from '@/screen/features/game/QuickMessagePicker.vue'
import { useGameStore } from '@/screen/app/store/game'
import { useAuthStore } from '@/screen/app/store/auth'
import { useRemarkStore } from '@/screen/app/store/remark'
import { openProfileCard } from '@/screen/features/im/profileCard'
import { fetchGameQuickMessages } from '@/screen/entities/game/quickMessage'
import {
  acceptDdzInvite,
  cancelDdzRoom,
  fetchDdzHint,
  fetchDdzPendingInvites,
  fetchDdzRoom,
  fetchDdzRoomMessages,
  inviteDdz,
  leaveDdzRoom,
  rematchDdz,
  resignDdz,
  sendDdzActionRest,
  sendDdzRoomMessage
} from '@/screen/entities/game/ddz'

const { compact, expanded, chatOpen, unread } = useTableRoom(scrollChat)
const route = useRoute()
const yundu = useYundu()
const router = useRouter()
const game = useGameStore()
const auth = useAuthStore()
const remarks = useRemarkStore()

/** 他人展示名：好友备注优先，回退昵称（座位/聊天/结算等房间页统一口径） */
function nameOf(userId, fallback) {
  return remarks.displayNameOf(userId, fallback) || fallback
}

const roomId = computed(() => Number(route.params.roomId))

const loading = ref(true)
const room = ref(null)
const selected = ref([])
const smart = ref(true)
const target = computed(() => targetFor(room.value))
const selectionError = computed(() => evaluatePick(selected.value, false).error)
const { acting, submit, reset: resetAction, turn } = useTurnAction(room, () => loadRoom(true), feedback.error)
const busy = ref(false)
const inviteVisible = ref(false)
const chatMessages = ref([])
const chatInput = ref('')
const chatBoxRef = ref(null)
const sendingChat = ref(false)
const quickMessages = ref([])
const quickMessagesLoading = ref(false)
const overVisible = ref(false)
const nowTick = ref(Date.now())
const roomError = ref('')
let removeFrameListener = () => {}
let pollTimer = null
let syncTimer = null
let lastPollAt = 0

// ==================== 派生状态 ====================

const mySeatNo = computed(() => room.value?.mySeat ?? -1)
const mySeat = computed(() => room.value?.seats?.find((seat) => seat.seatNo === mySeatNo.value) || null)
const myRole = computed(() => mySeat.value?.role || 0)
const isOwner = computed(() => !!mySeat.value?.owner || room.value?.ownerId === auth.userInfo?.userId)
const otherSeats = computed(() => (room.value?.seats || []).filter((seat) => seat.seatNo !== mySeatNo.value))

// ==================== 桌面空间布局（欢乐斗地主式） ====================

/** 座位方位：我之后按出手顺序 → 右/上/左（3 人=右+左，4 人=右+上+左） */
const seatPositions = computed(() => {
  const mode = room.value?.playerMode
  const map = {}
  if (!mode || mySeatNo.value < 0) return map
  const order = mode === 4 ? ['right', 'top', 'left'] : ['right', 'left']
  for (let i = 1; i < mode; i++) {
    map[(mySeatNo.value + i) % mode] = order[i - 1] || 'top'
  }
  return map
})
const landlordName = computed(() => {
  const seat = room.value?.seats?.find((item) => item.seatNo === room.value?.landlordSeat)
  return nameOf(seat?.userId, seat?.nickName || seat?.userName) || '待定'
})

function isTurnOf(seat) {
  return isRunning.value && seat.seatNo === room.value?.currentSeat
}

function seatClass(seat) {
  return {
    'is-turn': isTurnOf(seat),
    'is-landlord': seat.role === 1,
    'is-farmer': seat.role === 2
  }
}
const isWaiting = computed(() => room.value?.status === 'WAITING')
const isBidding = computed(() => room.value?.status === 'BIDDING')
const isPlaying = computed(() => room.value?.status === 'PLAYING')
const isSettled = computed(() => room.value?.status === 'SETTLED')
const isRunning = computed(() => isBidding.value || isPlaying.value)
const myTurn = computed(() => !!room.value?.myTurn)
const mustLead = computed(() => !!room.value?.mustLead)
const modeText = computed(() => (room.value?.playerMode === 4 ? '4 人两副牌' : '3 人一副牌'))
const statusText = computed(() => ({
  WAITING: '等待入座', BIDDING: '叫分中', PLAYING: '出牌中', SETTLED: '已结算',
  CANCELED: '已取消', ABORTED: '已流局', EXPIRED: '已过期'
}[room.value?.status] || room.value?.status || ''))
const roundStatus = computed(() => {
  if (acting.value) return '等待服务器确认…'
  if (selected.value.length && isPlaying.value) {
    const label = selectionError.value || combo(selected.value).type
    return (myTurn.value ? '已选 ' : '预选 ') + selected.value.length + ' 张 · ' + label
  }
  if (!isRunning.value || room.value?.currentSeat == null) return statusText.value
  const action = isBidding.value ? '叫分' : '出牌'
  return myTurn.value ? `轮到你${action}` : `等待 ${seatName(room.value.currentSeat)} ${action}`
})
const over = computed(() => room.value?.over || null)
const myWin = computed(() => {
  if (!over.value) return false
  const mine = over.value.seats?.find((seat) => seat.seatNo === mySeatNo.value)
  return mine?.isWinner === 1
})
// 下一局已经开始时（例如断线期间）仍可点按钮进入
const rematchSent = computed(() => mySeat.value?.rematch === 1 && !room.value?.match?.nextRoomId)
/** 再来一局确认进度（结算后留在牌桌等待全员确认时展示） */
const seatedCount = computed(() => (room.value?.seats || []).length)
const rematchCount = computed(() => (room.value?.seats || []).filter((seat) => seat.rematch === 1).length)
const emptySlots = computed(() => {
  if (!room.value || room.value.playerMode == null) return []
  const taken = new Set((room.value.seats || []).map((seat) => seat.seatNo))
  const slots = []
  for (let i = 0; i < room.value.playerMode; i++) {
    if (!taken.has(i)) slots.push(i)
  }
  return slots
})
/** 当前最高叫分（低于等于它的选项禁用） */
const highestBid = computed(() => Math.max(0, ...(room.value?.bids || []).map((bid) => bid.score || 0)))
const bidOptions = computed(() => [1, 2, 3].filter((score) => score > highestBid.value))

/** 服务端时钟偏移（serverTime - 本地时刻，每次收快照校准一次；之后倒计时纯靠本地 tick 递减） */
const clockOffset = ref(0)

/** 倒计时（秒）：500ms tick 实时递减；deadline 为服务端 epoch，用 clockOffset 抹平两端时钟差 */
const countDown = computed(() => {
  const deadline = room.value?.deadline
  if (!Number.isFinite(deadline) || deadline <= 0 || !isRunning.value) return null
  const left = Math.ceil((deadline - nowTick.value - clockOffset.value) / 1000)
  return Math.max(0, left)
})

function lastActionOf(seatNo) {
  return room.value?.lastActions?.find((item) => item.seatNo === seatNo) || null
}

/** 我最近一次出牌/过牌（回显在自己的手牌上方） */
const myLastAction = computed(() => (mySeatNo.value >= 0 ? lastActionOf(mySeatNo.value) : null))

/** 最近一次收到快照的时刻（帧驱动为主；超过 3.5s 无帧自动轮询 REST 对齐——WS 异常时界面不自卡） */
const lastFrameAt = ref(0)

function seatName(seatNo) {
  const seat = room.value?.seats?.find((item) => item.seatNo === seatNo)
  return nameOf(seat?.userId, seat?.nickName || seat?.userName) || `${seatNo} 号`
}

function roleText(seat) {
  if (isBidding.value) return seat.bidScore == null ? '未叫分' : (seat.bidScore === 0 ? '不叫' : `${seat.bidScore} 分`)
  if (seat.role === 1) return '地主'
  if (seat.role === 2) return '农民'
  return '待定'
}

const myRoleText = computed(() => {
  if (isBidding.value) return mySeat.value?.bidScore == null ? '' : (mySeat.value.bidScore === 0 ? '不叫' : `${mySeat.value.bidScore} 分`)
  if (myRole.value === 1) return '地主'
  if (myRole.value === 2) return '农民'
  return ''
})

function bidText(score) {
  return score === 0 ? '不叫' : `${score} 分`
}

/** 自动叫分标注：不叫=超时代跑；3 分=第 3 轮无人叫系统随机指定地主 */
function bidMark(bid) {
  if (!bid.auto) return ''
  return bid.score === 3 ? '（系统指定地主）' : '（超时）'
}

function scoreDeltaText(seat) {
  if (seat.scoreDelta == null) return ''
  return seat.scoreDelta > 0 ? `+${seat.scoreDelta}` : String(seat.scoreDelta)
}

/** 聊天气泡左右判定：自己的消息靠右 */
function isMineSender(senderId) {
  return senderId != null && String(senderId) === String(auth.userInfo?.userId || game.socketUserId)
}

// ==================== 数据加载 ====================

async function loadRoom(silent = false) {
  const id = roomId.value
  if (!silent && !room.value) loading.value = true
  try {
    const state = await fetchDdzRoom(id)
    if (String(id) !== String(roomId.value)) return
    applyState(state)
    roomError.value = ''
  } catch (error) {
    if (String(id) !== String(roomId.value)) return
    // 非成员直达（聊天卡片/通知点击）：有待响应邀请则自动接受入座——点卡片=接受，微信式一步到位
    if (!silent && !room.value && String(error?.message || '').includes('不在该房间') && await tryAcceptPendingInvite()) return
    if (silent || String(id) !== String(roomId.value)) return
    roomError.value = navigator.onLine ? error?.message || '房间加载失败' : '网络已断开，恢复连接后可重试'
    if (room.value) feedback.error(roomError.value)
  } finally {
    if (!silent && String(id) === String(roomId.value)) loading.value = false
  }
}

/** 找到本人对该房间的待响应邀请并自动接受（五子棋房间页同款流程） */
async function tryAcceptPendingInvite() {
  try {
    const invites = await fetchDdzPendingInvites()
    const invite = (invites || []).find((item) => String(item.roomId) === String(roomId.value))
    if (!invite) return false
    await acceptDdzInvite(invite.id)
    const state = await fetchDdzRoom(roomId.value)
    applyState(state)
    feedback.success('已接受邀请入座，祝你好运！')
    return true
  } catch {
    return false
  }
}

function applyState(state) {
  if (!state || String(state.roomId) !== String(roomId.value)) return
  // 快照单调对齐：serverTime 更旧的响应（轮询与帧竞态）直接丢弃，防止回退闪烁
  if (state.serverTime && room.value?.serverTime && state.serverTime < room.value.serverTime) return
  const wasMyTurn = myTurn.value
  const previousStatus = room.value?.status
  room.value = state
  if (state.serverTime) {
    nowTick.value = Date.now()
    clockOffset.value = state.serverTime - nowTick.value
  }
  // 提前选好的牌保留到本人回合，过牌和超时则清空。
  if (state.status !== 'PLAYING' || (wasMyTurn && !state.myTurn)) selected.value = []
  if (selected.value.length) {
    const hand = new Set(state.myHand || [])
    selected.value = selected.value.filter((card) => hand.has(card))
  }
  // 结算 → 弹结果层（仅第一次进入 SETTLED）
  if (state.status === 'SETTLED' && previousStatus !== 'SETTLED') {
    overVisible.value = true
  }
  if (['CANCELED', 'ABORTED', 'EXPIRED'].includes(state.status) && previousStatus && previousStatus !== state.status) {
    feedback.info(state.status === 'CANCELED' ? '房间已解散' : '对局已流局')
    setTimeout(backHall, 1200)
  }
}

async function loadChat() {
  try {
    const result = await fetchDdzRoomMessages(roomId.value, { pageNum: 1, pageSize: 50 })
    chatMessages.value = result?.records || []
    scrollChat()
  } catch { /* 静默 */ }
}

async function loadQuickMessages() {
  if (quickMessagesLoading.value) return
  quickMessagesLoading.value = true
  try {
    quickMessages.value = await fetchGameQuickMessages('ddz') || []
  } catch { /* 刷新失败时保留上一次可用配置 */ } finally {
    quickMessagesLoading.value = false
  }
}

function scrollChat() {
  nextTick(() => {
    if (chatBoxRef.value) chatBoxRef.value.scrollTop = chatBoxRef.value.scrollHeight
  })
}

// ==================== 动作 ====================

function clearOnTable(event) {
  if (event.target.closest('button,.ddz-cards,.ddz-room__seat,.ddz-room__mine-bar')) return
  hintRequest++
  selected.value = []
}

function evaluatePick(cards, complete) {
  if (!cards.length) return { cards, error: '' }
  if (myTurn.value && room.value?.canPlay === false) return { cards, error: '要不起' }
  const error = playError(cards, target.value)
  if (!smart.value || !complete || !error) return { cards, error }
  const run = completeRun(room.value.myHand, cards, target.value)
  return { cards: run, error: playError(run, target.value) }
}

function pickCards(cards, complete) {
  if (!isPlaying.value || acting.value) return
  hintRequest++
  selected.value = evaluatePick(cards, complete).cards
}

function dispatchAction(action, payload = {}) {
  if (!myTurn.value || !isRunning.value) return
  return submit(
    () => game.sendDdzAction(roomId.value, action, payload),
    () => sendDdzActionRest(roomId.value, { action, ...payload }), applyState
  )
}

function bid(score) {
  dispatchAction('bid', { bidScore: score })
}

function playCards() {
  if (!selected.value.length || !myTurn.value || !isPlaying.value || acting.value) return
  if (selectionError.value) return feedback.warning(selectionError.value)
  hintRequest++
  const cards = [...selected.value]
  // 即时清选：服务端确认后手牌自会移除，避免出牌期间牌仍处选中态
  selected.value = []
  dispatchAction('play', { cards })
}

function passCards() {
  if (acting.value || !myTurn.value || mustLead.value) return
  hintRequest++
  selected.value = []
  dispatchAction('pass')
}

let hintRequest = 0
async function hint() {
  const request = ++hintRequest
  const start = turn.value
  try {
    const result = await fetchDdzHint(roomId.value)
    if (request !== hintRequest || start !== turn.value || acting.value) return
    if (result?.mustPass) {
      showMustPass()
      return
    }
    if (result?.cards?.length) selected.value = [...result.cards]
  } catch (error) {
    feedback.error(error?.message || '提示失败')
  }
}

/** 要不起盖章提示（牌桌中央短驻 1.8s，与牌桌同主题） */
const mustPassVisible = ref(false)
let stampTimer = null
function showMustPass() {
  mustPassVisible.value = true
  window.clearTimeout(stampTimer)
  stampTimer = window.setTimeout(() => { mustPassVisible.value = false }, 1800)
}

async function resign() {
  if (!window.confirm('确定认输吗？认输方立即判负并按当前倍数结算')) return
  busy.value = true
  try {
    await resignDdz(roomId.value)
  } catch (error) {
    feedback.error(error?.message || '认输失败')
  } finally {
    busy.value = false
  }
}

async function leave() {
  busy.value = true
  try {
    await leaveDdzRoom(roomId.value)
    backHall()
  } catch (error) {
    feedback.error(error?.message || '退出失败')
  } finally {
    busy.value = false
  }
}

async function cancel() {
  busy.value = true
  try {
    await cancelDdzRoom(roomId.value)
    backHall()
  } catch (error) {
    feedback.error(error?.message || '解散失败')
  } finally {
    busy.value = false
  }
}

/** 可邀请人数上限 = 人数模式 - 已入座（等待期专用） */
const inviteQuota = computed(() => {
  if (!room.value?.playerMode) return 0
  return Math.max(0, room.value.playerMode - (room.value.seats || []).length)
})

async function onInvited(picked) {
  inviteVisible.value = false
  const list = Array.isArray(picked) ? picked : [picked]
  let success = 0
  for (const user of list) {
    try {
      await inviteDdz(roomId.value, user.userId)
      success++
    } catch (error) {
      feedback.error(error?.message || '邀请失败')
      break
    }
  }
  if (success) {
    feedback.success(`已邀请 ${success} 位玩家，等待对方响应…`)
    loadRoom(true)
  }
}

async function rematch() {
  busy.value = true
  try {
    await rematchDdz(roomId.value)
    // 确认后回到牌桌：保留终局牌面（各家最后出牌/亮牌），等待其他玩家确认期间可继续看牌
    overVisible.value = false
    feedback.success('已确认，等待其他玩家…')
  } catch (error) {
    feedback.error(error?.message || '操作失败')
  } finally {
    busy.value = false
  }
}

async function submitChat(content, clearDraft) {
  const normalized = String(content || '').trim()
  if (!normalized || sendingChat.value) return
  sendingChat.value = true
  try {
    const message = await sendDdzRoomMessage(roomId.value, normalized)
    if (message && !chatMessages.value.some((item) => item.id === message.id)) {
      chatMessages.value.push(message)
      scrollChat()
    }
    if (clearDraft && chatInput.value.trim() === normalized) chatInput.value = ''
  } catch (error) {
    feedback.error(error?.message || '发送失败')
  } finally {
    sendingChat.value = false
  }
}

function onSendKey(event) {
  if (event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  sendChat()
}

function sendChat() {
  return submitChat(chatInput.value, true)
}

function sendQuickMessage(content) {
  return submitChat(content, false)
}

function backHall() {
  router.replace('/game/ddz')
}

// ==================== 帧监听与生命周期 ====================

function onFrame(type, data) {
  if (type === 'ready') {
    if (room.value) loadRoom(true)
    return
  }
  if (!data || String(data.roomId) !== String(roomId.value)) return
  if (type === 'ddz.state') {
    // 只认快照帧：心跳/事件帧不刷新该时间戳（否则轮询兜底会被心跳抑制而永不触发）
    lastFrameAt.value = Date.now()
    applyState(data)
    return
  }
  if (type === 'ddz.over' && String(data.roomId) === String(roomId.value)) {
    overVisible.value = true
    loadRoom()
    return
  }
  if (type === 'ddz.invite.handled' && String(data.roomId) === String(roomId.value)) {
    feedback.info(eventText(data.action))
    loadRoom()
    return
  }
  if (type === 'ddz.rematch.offered' && String(data.roomId) === String(roomId.value)) {
    loadRoom()
    return
  }
  if (type === 'ddz.rematch.started' && String(data.roomId) === String(roomId.value) && data.newRoomId) {
    overVisible.value = false
    router.replace(`/game/ddz/room/${data.newRoomId}`)
    return
  }
  if (type === 'room.message' && String(data.roomId) === String(roomId.value)) {
    if (!chatMessages.value.some((item) => item.id === data.id)) {
      if (!chatOpen.value && !isMineSender(data.senderId)) unread.value++
      chatMessages.value.push(data)
      scrollChat()
    }
  }
}

function eventText(action) {
  return {
    joined: '有玩家加入房间', accepted: '邀请已被接受', invite_accepted: '邀请已被接受',
    rejected: '邀请被拒绝', left: '有玩家退出房间', canceled: '房间已解散', aborted: '对局已流局',
    started: '人已满，对局开始'
  }[action] || '房间状态已更新'
}

watch(() => game.lastMoveError, (error) => {
  if (error && String(error.roomId) === String(roomId.value)) {
    resetAction()
    feedback.error(error.message || '操作失败')
    // 状态可能与服务端不一致（超时自动动作竞态），拉一次详情对齐
    loadRoom()
  }
})

// 再来一局经 router.replace 跳到新房间：同一路由组件被复用、onMounted 不会再跑，
// 而兜底轮询只在对局进行中拉取——旧房间已结算时不会主动刷新，新房间首个快照帧若先于跳转到达
// 还会因房间号不符被丢弃，页面停在上一局结算界面、聊天也仍是上一局。房间号变化即重新加载。
watch(roomId, (next, prev) => {
  if (!next || next === prev) return
  selected.value = []
  room.value = null
  roomError.value = ''
  unread.value = 0
  chatInput.value = ''
  chatMessages.value = []
  loadRoom().then(() => { if (room.value) loadChat() })
})

onMounted(async () => {
  loading.value = true
  await loadRoom()
  if (room.value) loadChat()
  loadQuickMessages()
  loading.value = false
  removeFrameListener = game.addFrameListener(onFrame)
  // 倒计时 250ms tick（秒级平滑递减 + 紧急脉冲）
  pollTimer = window.setInterval(() => { nowTick.value = Date.now() }, 250)
  // 自愈兜底（双保险）：快照帧 3.5s 未到 → 每 3s 拉一次；帧正常到达也每 10s 无条件对齐
  // （防"帧到达但页面未消化"的任何情形——对局界面绝不因实时链路问题卡死）
  syncTimer = window.setInterval(() => {
    if (document.visibilityState !== 'visible') return
    if (!room.value || !isRunning.value) return
    if (Date.now() - lastPollAt < 3000) return
    const sinceFrame = Date.now() - lastFrameAt.value
    if (sinceFrame > 3500 || Date.now() - lastPollAt >= 10000) {
      lastPollAt = Date.now()
      loadRoom(true)
    }
  }, 1000)
  document.addEventListener('visibilitychange', onVisibility)
})

function onVisibility() {
  if (document.visibilityState === 'visible') loadRoom(true)
}

onBeforeUnmount(() => {
  removeFrameListener()
  window.clearInterval(pollTimer)
  window.clearInterval(syncTimer)
  window.clearTimeout(stampTimer)
  document.removeEventListener('visibilitychange', onVisibility)
})
</script>

<style scoped src="./table-room.css"></style>
<style scoped>
.ddz-room__chat { display:flex;align-self:stretch;min-height:0;height:100%;max-height:none;flex-direction:column;margin:0;padding:0;color:inherit;font:inherit;background:var(--screen-bg-card);border:1px solid var(--screen-border-base);border-radius:12px;box-shadow:var(--screen-shadow-card);overflow:hidden; }
.ddz-room__chat-head { display:flex;align-items:center;justify-content:space-between;padding:10px 14px;background:var(--screen-bg-soft,#f4efe4);border-bottom:1px solid var(--screen-border-light); }
.ddz-room__chat-head strong { color:var(--screen-text-primary);font-size:14px; }
.ddz-room__chat-list { flex:1;min-height:0;padding:12px 13px;overflow-y:auto; }
.ddz-room__chat-empty { margin:0;color:var(--screen-text-placeholder);font-size:12.5px;text-align:center; }
/* 聊天气泡：头像+昵称+气泡，自己的整行镜像（头像在右、气泡朱红右对齐）——同五子棋对局频道 */
.ddz-room__chat-item { display:flex;align-items:flex-start;gap:9px;margin-bottom:11px; }
.ddz-room__chat-item.is-mine { flex-direction:row-reverse; }
.ddz-room__chat-item.is-mine .ddz-room__chat-main { align-items:flex-end; }
.ddz-room__chat-item.is-mine .ddz-room__chat-main small { text-align:right; }
.ddz-room__chat-avatar { align-self:flex-start;margin-top:19px; }
.ddz-room__chat-main { display:flex;max-width:calc(100% - 42px);flex:0 1 auto;flex-direction:column;gap:3px;min-width:0; }
.ddz-room__chat-form { display:flex;align-items:stretch;gap:8px;padding:10px 11px;background:var(--screen-bg-soft);border-top:1px solid var(--screen-border-hairline); }
.ddz-room__over-mask { position:fixed;inset:0;z-index:9060;display:grid;place-items:center;padding:18px;background:rgba(26,26,26,.5); }
.ddz-room__over { display:flex;width:min(560px,100%);max-height:86vh;padding:22px;flex-direction:column;gap:14px;overflow-y:auto;background:var(--screen-bg-card);border:1px solid var(--screen-border-hairline);border-radius:16px;box-shadow:0 18px 48px rgba(26,26,26,.25); }
.ddz-room__over-title { color:var(--screen-text-secondary);font-size:22px;font-weight:800;text-align:center; }
.ddz-room__over-title.is-win { color:var(--screen-color-cinnabar); }
.ddz-room__over-title.is-lose { color:var(--screen-ink-heavy); }
.ddz-room__over-sub { margin:0;color:var(--screen-text-secondary);font-size:12px;text-align:center; }
.ddz-room__over-sub b { color:var(--screen-color-cinnabar); }
.ddz-room__over-seats { display:flex;flex-direction:column;gap:8px; }
.ddz-room__over-seat { display:flex;align-items:center;gap:12px;padding:10px;background:var(--screen-bg-soft,#f4efe4);border:1px solid var(--screen-border-hairline);border-radius:11px; }
.ddz-room__over-seat.is-win { border-color:var(--screen-color-cinnabar-border,rgba(179,52,42,.4)); }
/* 结算行身份区分与牌桌同语言：地主金框淡金底、农民暖灰描边 */
.ddz-room__over-seat.is-landlord { border-color:var(--screen-color-warning);background:color-mix(in srgb, var(--screen-color-warning) 9%, var(--screen-bg-soft,#f4efe4)); }
.ddz-room__over-seat.is-farmer { border-color:var(--game-border); }
.ddz-room__over-user { display:flex;flex:0 0 auto;align-items:center;gap:9px;width:150px; }
.ddz-room__over-user strong { display:block;color:var(--screen-text-primary);font-size:12px; }
.ddz-room__over-user small { color:var(--screen-text-secondary);font-size:10px; }
.ddz-room__over-user i { font-style:normal;font-weight:800;color:var(--screen-color-cinnabar); }
.ddz-room__over-role { margin-right:1px;padding:1px 7px;color:var(--screen-text-on-primary);border-radius:999px;font-size:10px;font-style:normal;font-weight:700; }
.ddz-room__over-role.is-landlord { background:var(--screen-color-warning); }
.ddz-room__over-role.is-farmer { background:var(--game-text-2); }
.ddz-room__over-acts { display:flex;flex-wrap:wrap;justify-content:center;gap:10px; }
.ddz-room__over-acts button { min-height:36px;padding:0 20px;color:var(--screen-text-secondary);background:transparent;border:1px solid var(--screen-border-hairline);border-radius:10px;font-size:12.5px;cursor:pointer; }
.ddz-room__over-acts button.is-primary { color:var(--screen-text-on-primary);background:var(--screen-color-cinnabar);border-color:transparent;font-weight:700; }
/* 要不起"盖章"提示：屏幕正中大印——宣纸衬底+朱砂双线印章边栏+右下角小方印"过"+落章冲击环，
   纸墨语言与牌桌一致（tech 主题经 token 自动换肤） */
.ddz-room__stamp {
  position:absolute;top:50%;left:50%;z-index:70;
  display:flex;flex-direction:column;align-items:center;gap:6px;
  padding:22px 46px 18px;
  width:max-content;
  max-width:min(86vw,430px);
  text-align:center;
  color:var(--screen-text-primary);
  background-color:var(--screen-bg-card);
  background-image:var(--screen-paper-noise);
  border:2.5px solid var(--screen-color-cinnabar);
  border-radius:14px;
  box-shadow:0 20px 54px rgba(26,26,26,.34),0 0 0 6px var(--screen-color-cinnabar-soft,rgba(179,52,42,.12));
  pointer-events:none;
  transform:translate(-50%,-50%) rotate(-2.5deg);
}
/* 内衬细线：双线印章边栏 */
.ddz-room__stamp::before {
  content:'';
  position:absolute;inset:5px;
  border:1px solid color-mix(in srgb, var(--screen-color-cinnabar) 55%, transparent);
  border-radius:9px;
  pointer-events:none;
}
/* 右下角小方印"过"：斜贴出边，像画上闲章 */
.ddz-room__stamp::after {
  content:'过';
  position:absolute;right:-15px;bottom:-15px;
  display:grid;place-items:center;width:34px;height:34px;
  color:var(--screen-text-on-primary);
  background:var(--screen-color-cinnabar);
  border-radius:7px;
  font-family:var(--screen-font-serif);
  font-size:17px;font-weight:900;
  box-shadow:0 6px 16px rgba(179,52,42,.35);
  transform:rotate(6deg);
}
.ddz-room__stamp strong {
  color:var(--screen-color-cinnabar);
  font-family:var(--screen-font-serif);
  font-size:44px;font-weight:900;letter-spacing:11px;line-height:1.15;
  white-space:nowrap;
  text-shadow:0 3px 0 var(--screen-color-cinnabar-soft,rgba(179,52,42,.18));
  /* letter-spacing 末字后多出的间距，视觉居中补偿 */
  margin-right:-11px;
}
.ddz-room__stamp small { color:var(--screen-text-secondary);font-size:12.5px;letter-spacing:1.5px; }
/* 落章冲击环：章落定瞬间朱砂环向外扩散一次 */
.ddz-room__stamp-ring {
  position:absolute;inset:-2.5px;
  border:2.5px solid var(--screen-color-cinnabar);
  border-radius:14px;
  opacity:0;
  pointer-events:none;
}
.ddz-stamp-enter-active { animation:ddz-stamp-drop .52s cubic-bezier(.2,1.3,.35,1) both; }
.ddz-stamp-enter-active .ddz-room__stamp-ring { animation:ddz-stamp-ring .62s ease-out .14s both; }
@keyframes ddz-stamp-drop {
  0% { opacity:0;transform:translate(-50%,-50%) rotate(4deg) scale(1.22); }
  55% { opacity:1;transform:translate(-50%,-50%) rotate(-3.4deg) scale(.94); }
  78% { transform:translate(-50%,-50%) rotate(-2.1deg) scale(1.05); }
  100% { transform:translate(-50%,-50%) rotate(-2.5deg) scale(1); }
}
@keyframes ddz-stamp-ring {
  0% { opacity:.55;transform:scale(1); }
  100% { opacity:0;transform:scale(1.38); }
}
.ddz-stamp-leave-active { transition:opacity .26s ease,transform .26s ease; }

@media (prefers-reduced-motion: no-preference) {
  html[data-portal-theme='tech'] .ddz-stamp-enter-active { animation:ddz-stamp-register 310ms ease-out backwards; }
  html[data-portal-theme='tech'] .ddz-stamp-enter-active .ddz-room__stamp-ring { animation:none; }
  @keyframes ddz-stamp-register {
    from { opacity:0;transform:translate(-50%,-46%) scale(.96); }
    to { opacity:1;transform:translate(-50%,-50%) scale(1); }
  }
}
.ddz-stamp-leave-to { opacity:0;transform:translate(-50%,-54%) rotate(-2.5deg) scale(.94); }
html[data-portal-theme='tech'] .ddz-stamp-leave-to { transform:translate(-50%,-50%) scale(.985); }
@media (max-width: 768px) {
  .ddz-room__stamp { padding:18px 34px 15px; }
  .ddz-room__stamp strong { font-size:36px;letter-spacing:9px;margin-right:-9px; }
  .ddz-room__stamp::after { width:30px;height:30px;font-size:15px;right:-12px;bottom:-12px; }
}
@media (prefers-reduced-motion: reduce) {
  .ddz-room .ddz-room__acts button { transition:none; }
  .ddz-room .ddz-room__acts button:not(:disabled):hover { transform:none; }
  .ddz-stamp-enter-active { animation:none; }
  .ddz-stamp-enter-active .ddz-room__stamp-ring { animation:none; }
  .ddz-stamp-leave-active { transition:opacity .2s ease; }
  .ddz-stamp-leave-to { transform:translate(-50%,-50%) rotate(-2.5deg); }
  html[data-portal-theme='tech'] .ddz-stamp-leave-to { transform:translate(-50%,-50%); }
}
.ddz-room__hint { text-align: center; padding: 36px; }
.ddz-room .ddz-room__table {
  position: relative; container-type: size; isolation: isolate; overflow: hidden;
  color: white; border-radius: 18px; border: 1px solid #956659;
  background: linear-gradient(#210c0870,#32120f8f), var(--stage-art) 62% 47% / cover #472119;
  box-shadow: inset 0 0 0 3px #5a28294a, 0 7px 18px #260e1429;
}
.ddz-room__felt {
  position: absolute; z-index: -1; inset: 24% -14% -25%; border-radius: 50% 50% 28% 28% / 26% 26% 8% 8%;
  background: repeating-linear-gradient(63deg,#ffffff05 0 1px, transparent 1px 3px),
    radial-gradient(ellipse at 50% 24%,#8f3b30ef,#662829f5 37%,#3c1a23 69%,#22131b);
  box-shadow: inset 0 0 20px #39111299,0 0 0 3px #fff0b2,0 0 0 6px #dc8728,0 0 0 11px #6e3928,0 0 0 14px #ffc35d;
}
.ddz-room__felt::before {
  content: ''; position: absolute; inset: 2.7% 2%; border-radius: inherit;
  border: 2px solid #edc29350; outline: 1px dashed #f1d09c4a; outline-offset: 5px;
}
.ddz-room__felt svg { position: absolute; top: 12%; left: 50%; transform: translateX(-50%); width: min(18cqw,23cqh); fill: #ffe1b41f; }
.ddz-room__info,.ddz-room__mine,.ddz-room__seat,.ddz-room__play { position: absolute; }
.ddz-room__info {
  top: 2.2%; left: 50%; transform: translateX(-50%); max-width: 74%;
  padding: 7px 20px; border: 1px solid #ffebabce; border-radius: 16px;
  background: linear-gradient(#361919f5,#4d201de8); box-shadow: 0 3px 6px #3617194d;
  font-size: 14px; color: #fff6dc;
}
.ddz-room__landlord,.ddz-room__bids { display: flex; align-items: center; justify-content: center; gap: 16px; }
.ddz-room__landlord span { display: flex; align-items: center; gap: 6px; white-space: nowrap; }
.ddz-room__landlord b { font: bold 26px/1 Georgia,serif; color: #ffe28a; }
.ddz-room__bottom :deep(.ddz-cards.on-table) {
  --card: min(4.5cqw,7.2cqh,54px); --step: var(--card); --rank: calc(var(--card) * .41); gap: 3px;
}
.four-seats .ddz-room__bottom :deep(.ddz-cards.on-table) { gap: 0; --card: min(3.6cqw,5.3cqh); --step: calc(var(--card) * .66); }
.ddz-room__bids { flex-wrap: wrap; gap: 8px; }
.ddz-room__bids span { max-width: 15cqw; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.ddz-room .ddz-room__seat,.ddz-room__mine-bar {
  display: flex; gap: 10px; align-items: center;
  border: 1px solid #ffefb587; border-radius: 60px 18px 18px 60px;
  padding: 5px 18px 5px 5px; background: linear-gradient(100deg,#381917,#4d201ded);
  box-shadow: 0 4px 10px #36171947; font-size: clamp(14px,1.6cqw,19px);
}
.ddz-room__seat { top: 18%; }
.ddz-room .pos-right { right: 3%; flex-direction: row-reverse; text-align: right; border-radius: 18px 60px 60px 18px; padding: 5px 5px 5px 18px; }
.ddz-room .pos-left { left: 3%; }
.ddz-room .pos-top { left: 50%; top: 14%; transform: translateX(-50%); }
.ddz-room .ddz-room__seat.is-turn,.ddz-room .is-turn .ddz-room__mine-bar {
  border-color: #ffe887; box-shadow: 0 0 0 2px #e98d2c,0 0 20px #ffcb4f99;
}
.ddz-room__seat-copy strong { display: block; max-width: 14cqw; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.ddz-room__seat-copy span,.ddz-room__role { font-style: normal; font-size: 13px; color: #f3d3ad; font-weight: 700; }
.ddz-room__role { margin-left: 5px; }
.is-landlord .ddz-room__seat-copy span,.ddz-room__role.is-landlord { color: #ffe086; }
.ddz-room__portrait { position: relative; flex: none; display: flex; }
.ddz-room__portrait .app-avatar { border: 2px solid #fff5da; }
.ddz-room__crown {
  position: absolute; top: -22%; left: -7%; width: 58%; height: 43%; transform: rotate(-18deg);
  background: linear-gradient(#fff593,#ffb020 64%,#ce6a03 65%,#ffd63a 80%);
  clip-path: polygon(0 8%,32% 40%,50% 0,68% 40%,100% 8%,84% 100%,16% 100%);
  pointer-events: none;
}
.ddz-room__count {
  position: absolute; right: -6px; bottom: -6px; min-width: 28px; text-align: center;
  padding: 3px; border-radius: 8px; border: 1px solid #fff7c6; background: #b4301f;
  font: bold 18px/1.1 Georgia,serif; box-shadow: 0 2px 4px #48152077; pointer-events: none;
}
.ddz-room__turn-pill { position: absolute; top: 100%; left: 50%; transform: translateX(-50%); color: #ffe98a; font: normal 700 13px/1.8 sans-serif; white-space: nowrap; text-shadow: 0 1px 3px #240d13; }
.ddz-room__play { top: 41%; transform: translateY(-50%); }
.ddz-room__play.is-left { left: 6%; }
.ddz-room__play.is-right { right: 6%; }
.ddz-room__play.is-top { left: 50%; transform: translate(-50%,-50%); top: 36%; }
.four-seats .ddz-room__play { --spread: 28cqw; }
.four-seats .ddz-room__play.is-left,.four-seats .ddz-room__play.is-right { top: 43%; }
.ddz-room__pass { font: bold clamp(20px,3cqw,38px) KaiTi,serif; color:#fff1b2; text-shadow: 0 3px #774422,0 5px 10px #240d13; }
.ddz-room__mine { inset: auto 0 4%; display: flex; flex-direction: column; align-items: center; gap: 1.5cqh; }
.ddz-room__mine-bar { position: absolute; bottom: calc(100% - 5cqh); left: 3%; gap: 6px; }
.ddz-room__mine-count,.ddz-room__must-pass { font-size: 13px; white-space: nowrap; }
.ddz-room__my-play { display: flex; align-items: center; justify-content: center; --spread: 48cqw; }
.ddz-room__my-play:empty { display: none; }
.ddz-room__acts { display: flex; align-items: center; justify-content: center; gap: clamp(7px,1.3cqw,22px); }
.ddz-room__timer {
  display: grid; place-items: center; width: clamp(42px,7cqh,68px); aspect-ratio: 1;
  border: 3px solid #ffe17e; border-radius: 50%; background: radial-gradient(#663421,#271411);
  color: #ffe791; font: bold clamp(20px,3.6cqh,35px)/1 Georgia,serif; box-shadow: 0 3px 0 #b27731,0 6px 12px #240d1366;
}
.ddz-room__timer.is-urgent { color: #ffa58f; border-color: #ffa58f; }
.ddz-room__acts button {
  cursor: pointer; min-height: clamp(42px,7cqh,64px); min-width: clamp(90px,11cqw,150px);
  padding: 0 16px; border: 2px solid #fff5d8; border-radius: 40px; color: #432c20;
  background: linear-gradient(#fff,#e5d3ae); box-shadow: 0 4px #a3845e,0 7px 10px #1a090a55,inset 0 -2px 0 #fff8db99;
  font-weight: 800; font-size: clamp(16px,2cqw,24px); transition: transform .14s ease;
}
.ddz-room__acts button.is-play,.ddz-room__acts button.is-forced {
  color: #743109; background: linear-gradient(#fff1a6,#ffb127 82%); border-color: #fff3b2;
  box-shadow: 0 4px #c6631d,0 7px 10px #1a090a55,inset 0 -2px 0 #ffeeb555;
}
.ddz-room__acts button:disabled { opacity: .68; filter: saturate(.65); }
.ddz-room__acts button:enabled:hover { transform: translateY(-3px); filter: brightness(1.08); }
.ddz-room__acts button:enabled:active { transform: translateY(2px); }
.ddz-room__acts button:focus-visible { outline: 3px solid white; outline-offset: 4px; }
.ddz-room__wait-tip { max-width: 42cqw; overflow-wrap: anywhere; text-align: center; color: #fff5df; font-weight: 600; }
.ddz-room__waiting { position: absolute; inset: 40% 6% auto; display: flex; flex-wrap: wrap; justify-content: center; gap: 16px; }
.ddz-room__slot { cursor: pointer; display: grid; justify-items: center; padding: 20px; border: 1px dashed #f7d190; border-radius: 12px; }
.ddz-room__waiting-tip { width: 100%; text-align: center; }
.ddz-room__bottom :deep(.ddz-cards__center),.ddz-room__bottom :deep(.ddz-cards__joker) { display: none; }
.ddz-room__bottom :deep(.ddz-cards__corner) { top: 16%; }
.ddz-room__over-seat > .ddz-cards { min-width: 0; padding-left: 14px; }
.ddz-room__over-seat > .ddz-cards :deep(.ddz-cards__card:first-child) { margin-left: -14px; }

@container (max-width: 780px) or (max-height: 550px) {
  .ddz-room__portrait .app-avatar { width: 42px !important; height: 42px !important; font-size: 18px !important; }
  .ddz-room__count { min-width: 21px; font-size: 14px; }
  .ddz-room .ddz-room__seat,.ddz-room__mine-bar { font-size: 13px; gap: 7px; }
  .ddz-room__mine-bar { bottom: calc(100% - 2cqh); }
  .ddz-room__info { font-size: 12px; padding: 5px 10px; }
  .ddz-room__landlord { gap: 9px; }
  .ddz-room__landlord b { font-size: 18px; }
  .ddz-room__acts button { min-width: 75px; min-height: 38px; padding: 0 10px; font-size: 15px; }
}
@container (max-width: 560px) {
  .ddz-room__info { max-width: 94%; top: 2%; }
  .ddz-room__bottom :deep(.ddz-cards.on-table) { --card: 7.7cqw; }
  .four-seats .ddz-room__bottom :deep(.ddz-cards.on-table) { --card: 7.5cqw; }
  .ddz-room .ddz-room__seat {
    top: 14%; padding: 0; flex-direction: column; background: transparent; border: 0;
    border-radius: 0; text-align: center; width: 27cqw; box-shadow: none;
  }
  .ddz-room .ddz-room__seat.is-turn { box-shadow: none; }
  .ddz-room .ddz-room__seat.is-turn .app-avatar { box-shadow: 0 0 0 3px #ffad36; }
  .ddz-room__seat-copy { padding: 4px 8px; background: #401821d9; border-radius: 8px; }
  .ddz-room__seat-copy strong { max-width: 22cqw; }
  .ddz-room__seat-copy span { font-size: 11px; }
  .ddz-room__seat.is-turn .ddz-room__turn-pill { top: 43%; right: 62%; left: auto; transform: none; font-size: 10px; background: #401821; padding: 0 3px; border-radius: 5px; }
  .ddz-room__seat.pos-left .ddz-room__turn-pill { right: auto; left: 62%; }
  .ddz-room__mine-bar { left: 4%; bottom: calc(100% + 2cqh); padding: 3px 7px 3px 3px; gap: 4px; }
  .ddz-room__mine-bar .app-avatar { width: 28px !important; height: 28px !important; font-size: 14px !important; }
  .ddz-room__mine-count,.ddz-room__must-pass,.ddz-room__role { font-size: 11px; }
  .ddz-room__mine-bar .ddz-room__must-pass { position: absolute; left: 110%; }
  .ddz-room__my-play { align-self: end; margin-right: 5%; --spread: 45cqw; }
  .ddz-room__mine { bottom: 3%; gap: 1.8cqh; }
  .ddz-room__timer { width: 34px; font-size: 16px; border-width: 2px; }
  .ddz-room__acts { gap: 6px; flex-wrap: wrap; }
  .ddz-room__acts button { min-width: 16cqw; min-height: 40px; padding: 0 7px; font-size: 14px; }
  .ddz-room__wait-tip { max-width: 75cqw; font-size: 13px; }
  .ddz-room__play.is-top { top: 38%; }
  .ddz-room__bids span { max-width: 26cqw; }
  .ddz-room__bids { font-size: 11px; gap: 5px; }
}
@container (max-height: 560px) and (max-width: 560px) {
  .ddz-room .ddz-room__seat { gap: 4px; }
  .ddz-room__seat-copy { padding: 2px 6px; }
  .ddz-room__seat-copy strong { font-size: 11px; }
  .ddz-room__seat .app-avatar { width: 32px !important; height: 32px !important; }
  .ddz-room__mine { gap: 6px; }
  .ddz-room__mine-bar { bottom: calc(100% + 4px); }
  .ddz-room__play.is-top { top: 38%; }
  .ddz-room__play:not(.is-top) { top: 39%; }
}
@container (max-width: 560px) and (max-height: 470px) {
  .ddz-room__play:not(.is-top) { top: 35%; }
  .ddz-room .ddz-room__seat { top: 13%; }
  .ddz-room__seat-copy span { display: none; }
  .four-seats .ddz-room__play.is-left,.four-seats .ddz-room__play.is-right { top: 38%; }
}
@container (max-height: 410px) {
  .ddz-room .ddz-room__seat { top: 12%; }
  .ddz-room .pos-top { top: 13%; }
  .ddz-room__play.is-top { top: 39%; }
  .ddz-room__seat .app-avatar { width: 34px !important; height: 34px !important; }
  .ddz-room__mine-bar { top: 2px; bottom: auto; }
  .ddz-room__turn-pill { display:none; }
  .ddz-room__mine-bar .ddz-room__portrait { display: none; }
  .ddz-room__acts button { min-height: 31px; min-width: 64px; }
  .ddz-room__timer { width: 32px; font-size: 16px; border-width: 2px; }
  .ddz-room__landlord b { font-size: 14px; }
  .ddz-room__info { padding: 2px 9px; top: 1%; }
  .ddz-room__mine { bottom: 3%; }
}
@media (max-width: 620px) {
  .ddz-room__over { min-width: 0; padding: 14px; }
  .ddz-room__over-seat { flex-wrap: wrap; }
}
@container (max-height: 410px) and (max-width: 720px) {
  .ddz-room .ddz-room__seat { top: 15%; width: auto; gap: 4px; flex-direction: row; }
  .ddz-room .ddz-room__seat.pos-right { flex-direction: row-reverse; }
  .ddz-room__seat-copy { padding: 2px 5px; background: #401821d9; border-radius: 6px; }
  .ddz-room__seat-copy strong { max-width: 12cqw; }
  .ddz-room__seat-copy span { display: none; }
  .four-seats .ddz-room__bottom :deep(.ddz-cards.on-table),
  .ddz-room__bottom :deep(.ddz-cards.on-table) { --card: min(5cqw, 8cqh); }
  .ddz-room__play.is-top { top: 41%; }
  .ddz-room__mine-bar { left: 1.5%; padding: 2px 5px; }
  .ddz-room__mine-bar .ddz-room__must-pass { display: none; }
  .ddz-room__mine { gap: 5px; }
}
.ddz-room__smart {
  cursor: pointer; background: #3d1620; border: 1px solid #e2b275; color: #fce1b4;
  border-radius: 7px; padding: 5px; font: 600 12px/1.4 sans-serif; white-space: nowrap;
}
.ddz-room__smart[aria-pressed=true] { background: #ffe39a; color: #622d0b; border-color: #fff5bc; }
@container (max-width: 985px) {
  .ddz-room__mine-bar .ddz-room__mine-count { display: none; }
  .ddz-room__smart { font-size: 11px; padding: 4px; }
}
@media (prefers-reduced-motion: no-preference) {
  .ddz-room__play .ddz-cards,.ddz-room__my-play:not(:empty) { animation: ddz-deal .22s ease-out; }
  .ddz-room__play.is-left { --from: -35px; }
  .ddz-room__play.is-right { --from: 35px; }
  .ddz-room__my-play { --rise: 38px; }
  @keyframes ddz-deal { from { opacity: .12; translate: var(--from, 0) var(--rise, -22px); scale: .86; } }
}
</style>
