<template>
  <!-- 五子棋对战房间：全屏工作区布局。服务端权威——本地只在收到 move.made 确认后画子 -->
  <section data-game="gomoku" class="screen-scope match-stage table-room game-room" :class="{ 'is-expanded': expanded, 'is-running': room?.status === 'PLAYING', 'is-loading': loading }">
    <header class="table-room__head match-bar">
      <button type="button" class="game-room__back" @click="$router.replace('/game/gomoku')">
        <AppIcon name="arrow-left" :size="16" /> 大厅
      </button>
      <div class="table-room__title game-room__title">
        <h1>五子棋</h1>
        <span v-if="room?.roomNo">房间 {{ room.roomNo }}</span>
      </div>
      <div v-if="pending" class="game-room__confirm" @keydown.esc="pending = null">
        <span aria-live="polite">第 {{ pending.x + 1 }} 列 · 第 {{ pending.y + 1 }} 行</span>
        <button type="button" aria-label="取消落子" @touchend.prevent="finishTouch($event, false)" @click="pending = null">取消</button>
        <button type="button" @touchend.prevent="finishTouch($event, true)" @click="place(pending)">确认落子</button>
      </div>
      <GameRoomStatus v-else-if="room" :action="roundStatus" :connection="game.socketState"
                    :identity="roundIdentity" :my-turn="isMyTurn" :syncing="syncing" />
      <div class="table-room__tools match-tools">
        <button v-if="canInvite" type="button" class="is-primary" :disabled="handlingInvite" @click="inviteVisible = true">邀请好友</button>
        <!-- 被邀人从通知/聊天卡片直进房间：房间仍在等待响应时可直接接受开局 -->
        <template v-if="isInvitee && room?.status === 'INVITING'">
          <button type="button" :disabled="handlingInvite" @click="onAcceptInvite(false)">拒绝</button>
          <button type="button" class="is-primary" :disabled="handlingInvite" @click="onAcceptInvite(true)">接受并开局</button>
        </template>
        <button v-if="room?.status === 'PLAYING' && myColor" type="button" class="game-room__mode"
                aria-label="落子确认" :aria-pressed="confirmMode" title="开启后可改点，再按确认落子"
                @click="confirmMode = !confirmMode">落子确认</button>
        <button v-if="room?.status === 'PLAYING' && myColor" type="button" class="is-danger" @click="onResign">认输</button>
        <button v-if="room?.status === 'FINISHED' && myColor" type="button" class="is-primary" :disabled="rematchSent"
                @click="onRematch">{{ rematchSent ? '等待对方…' : '再来一局' }}</button>
        <button v-if="room" type="button" class="expand-button" :aria-pressed="expanded" @click="expanded = !expanded">
          {{ expanded ? '还原' : '放大棋盘' }}
        </button>
        <button v-if="hasChannel" type="button" :aria-pressed="chatOpen" @click="chatOpen = !chatOpen">
          聊天<span v-if="unread"> ({{ unread }})</span>
        </button>
      </div>
    </header>

    <p v-if="error" class="game-room__notice is-error" role="alert">
      {{ error }}
      <button v-if="validRoomId" type="button" @click="loadRoom()">重试</button>
    </p>
    <p v-if="opponentOffline && room?.status === 'PLAYING'" class="game-room__notice is-warn">
      对方似乎已断线{{ offlineSeconds >= 0 ? `（${offlineSeconds}s）` : '' }}，断线超过 120 秒可申请判胜
      <button v-if="offlineSeconds >= 120" type="button" @click="onClaimTimeout">申请判胜</button>
    </p>

    <div v-if="loading" class="game-room__hint tech-loading">五子棋房间同步中…</div>

    <div v-else-if="room" class="table-room__body game-room__body" :class="{ 'has-chat': hasChannel && chatOpen && !compact && !expanded }">
      <div class="game-room__arena">
        <YunduArt v-if="yundu" class="game-table-art" scene="pine" />
        <div v-for="(player, index) in [blackPlayer, whitePlayer]" :key="index" class="game-room__player"
             :class="{ 'is-white': index === 1, 'is-turn': room.status === 'PLAYING' && room.currentTurn === index + 1 }">
          <div class="game-room__portrait">
            <AppAvatar :name="nameOf(player?.userId, player?.nickName || player?.userName) || '等待中'"
                       :src="player?.avatar" :size="62" :action-label="player?.userId ? '查看玩家资料' : ''"
                       @click="player && openProfileCard(player.userId, $event)" />
            <i aria-hidden="true"></i>
          </div>
          <div class="game-room__player-info">
            <strong>{{ nameOf(player?.userId, player?.nickName || player?.userName) || (index ? '等待对手' : '房主') }}</strong>
            <small>{{ index ? '白方' : '黑方' }}{{ myColor === index + 1 ? ' · 我' : '' }}</small>
          </div>
          <div class="stone-bowl" aria-hidden="true"><i v-for="n in 14" :key="n"></i></div>
        </div>

        <div class="game-room__meta">
          <span v-if="room.status === 'INVITING'">等待接受邀请</span>
          <span v-else-if="room.status === 'WAITING'">等待好友入座</span>
          <template v-else>第 <b>{{ room.moveCount ?? 0 }}</b> 手</template>
        </div>
        <div class="game-room__board-wrap">
          <GomokuBoard :board="board" :last-move="lastMove" :preview-color="myColor" fit-room
                       :pending="pending" :interactive="boardInteractive" @place="onPlace" />
        </div>
      </div>

      <div v-if="hasChannel && chatOpen && (compact || expanded)" class="table-room__shade" @click="chatOpen = false"></div>
      <section v-if="hasChannel && chatOpen" class="game-room__chat" :class="{ 'table-room__drawer': compact || expanded }">
        <header class="game-room__chat-head match-chat-head">
          <button type="button" :aria-pressed="!watchOpen" @click="watchOpen = false">对局频道</button>
          <button type="button" :aria-pressed="watchOpen" @click="watchOpen = true">观战 {{ watchers.length || watcherCount }}</button>
          <button type="button" :disabled="watchOpen ? watchersLoading : loadingMessages"
                  @click="watchOpen ? loadWatchers() : loadMessages()">刷新</button>
          <button v-if="compact || expanded" type="button" class="table-room__close" @click="chatOpen = false">关闭</button>
        </header>
        <div v-show="watchOpen" class="game-room__watch">
          <div class="game-room__watch-list">
            <p v-if="!watchers.length" class="game-room__watch-empty">
              {{ watchersLoading ? '观战名单同步中…' : watchersError ? '暂时无法读取观战名单'
                : watcherCount ? '观战名单尚未同步' : '暂无人观战' }}
            </p>
            <div v-for="watcher in watchers" :key="watcher.userId" class="game-room__watch-item">
              <AppAvatar class="is-clickable" :name="nameOf(watcher.userId, watcher.nickName || watcher.userName) || '?'"
                         :src="watcher.avatar" :size="30"
                         @click="openProfileCard(watcher.userId, $event)" />
              <span>{{ nameOf(watcher.userId, watcher.nickName || watcher.userName) }}</span>
            </div>
          </div>
        </div>
        <div v-show="!watchOpen" ref="chatBodyRef" class="game-room__chat-list">
          <p v-if="!messages.length && !loadingMessages" class="game-room__chat-empty">还没有人发言，来聊聊这盘棋</p>
          <div v-for="item in messages" :key="item.id" class="game-room__chat-item"
               :class="{ 'is-mine': isMineSender(item.senderId) }">
            <span class="game-room__chat-avatar">
              <AppAvatar
                class="is-clickable"
                :name="nameOf(item.senderId, item.senderNickName || item.senderUserName) || '?'"
                :src="item.senderAvatar || ''"
                :size="30"
                @click="openProfileCard(item.senderId, $event)"
              />
            </span>
            <div class="game-room__chat-main">
              <small>{{ nameOf(item.senderId, item.senderNickName || item.senderUserName) }}<template v-if="isRoomPlayer(item.senderId)"> · 对局中</template> {{ chatTime(item.createTime) }}</small>
              <p class="chat-bubble" :data-chat-side="isMineSender(item.senderId) ? 'self' : undefined">{{ item.content }}</p>
            </div>
          </div>
        </div>
        <footer v-show="!watchOpen" class="game-room__chat-input match-composer">
          <GamePortraits mine :size="25" />
          <textarea v-model="chatDraft" rows="1" maxlength="500" placeholder="发送消息"
                    @keydown.enter.exact="onSendKey"></textarea>
          <button type="button" :disabled="sending || !chatDraft.trim()" @click="onSendMessage">
            {{ sending ? '…' : '发送' }}
          </button>
        </footer>
      </section>
    </div>

    <!-- 结果弹窗 -->
    <Teleport to="body">
      <div v-if="overVisible" class="screen-scope game-room__over-mask" @mousedown.self="overVisible = false">
        <div class="game-room__over match-result" data-game="gomoku" role="dialog" aria-label="对局结果">
          <strong class="game-room__over-title match-result-title" :class="overToneClass">{{ overTitle }}</strong>
          <GamePortraits :room="room" :size="39" />
          <p class="game-room__over-sub">{{ over?.resultLabel }} · 共 {{ over?.moveCount || 0 }} 手</p>
          <div class="game-room__over-acts match-result-acts">
            <button v-if="myColor" type="button" class="is-primary" :disabled="rematchSent" @click="onRematch">
              {{ rematchSent ? '等待对方…' : '再来一局' }}
            </button>
            <button type="button" @click="overVisible = false">查看棋盘</button>
            <button type="button" @click="$router.replace('/game/gomoku')">返回大厅</button>
          </div>
        </div>
      </div>
    </Teleport>

    <OpponentPicker :visible="inviteVisible && canInvite" game-name="五子棋" submit-text="发送邀请"
                    @close="inviteVisible = false" @picked="inviteOpponent" />
  </section>
</template>

<script setup>
import GamePortraits from '@/screen/features/game/GamePortraits.vue'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import { useYundu } from '@/screen/shared/theme/yundu'
import './match-stage.css'
import { chatTime } from './chatTime'
import feedback from '@/utils/feedback'
import { useTurnAction } from './useTurnAction'
import { useTableRoom } from './useTableRoom'
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import '@/screen/features/im/chat-appearance.css'
import GameRoomStatus from '@/screen/features/game/GameRoomStatus.vue'
import OpponentPicker from '@/screen/features/game/OpponentPicker.vue'
import GomokuBoard from '@/components/GomokuBoard/index.vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { useGameStore } from '@/screen/app/store/game'
import { useRemarkStore } from '@/screen/app/store/remark'
import { openProfileCard } from '@/screen/features/im/profileCard'
import { cloneBoard, emptyBoard } from '@/screen/features/game/replay'
import {
  acceptGameInvite,
  claimGameTimeout,
  fetchGameMoves,
  fetchGameRoom,
  fetchGameRoomMessages,
  fetchGameRoomWatchers,
  inviteGame,
  placeGameMove,
  rematchGame,
  resignGame,
  sendGameRoomMessage
} from '@/screen/entities/game/api'

const { compact, expanded, chatOpen, unread } = useTableRoom(scrollChatToBottom)
const route = useRoute()
const yundu = useYundu()
const router = useRouter()
const auth = useAuthStore()
const game = useGameStore()
const remarks = useRemarkStore()

/** 他人展示名：好友备注优先，回退昵称（房间页对战双方/观战/对局聊天统一口径） */
function nameOf(userId, fallback) {
  return remarks.displayNameOf(userId, fallback) || fallback
}

const roomId = computed(() => Number(route.params.roomId))
const validRoomId = computed(() => isValidRoomId(roomId.value))
const myUserId = computed(() => auth.userInfo?.userId)

function isValidRoomId(id) {
  return Number.isInteger(id) && id > 0
}

const loading = ref(true)
const syncing = ref(false)
const error = ref('')
const room = ref(null)
const { acting, submit, reset: resetAction, turn } = useTurnAction(room, () => loadRoom({ silent: true }), feedback.error)
const board = ref(emptyBoard(15))
const lastMove = ref(null)
const over = ref(null)
const overVisible = ref(false)
const rematchSent = ref(false)
const opponentOffline = ref(false)
const offlineSinceAt = ref(0)
const offlineSeconds = ref(-1)
let removeFrameListener = () => {}
let offlineTicker = null
let roomLoad = 0

const blackPlayer = computed(() => room.value?.blackPlayerId
  ? { userId: room.value.blackPlayerId, nickName: room.value.blackNickName, userName: room.value.blackUserName, avatar: room.value.blackAvatar }
  : null)
const whitePlayer = computed(() => room.value?.whitePlayerId
  ? { userId: room.value.whitePlayerId, nickName: room.value.whiteNickName, userName: room.value.whiteUserName, avatar: room.value.whiteAvatar }
  : null)
const ownerId = computed(() => room.value?.ownerId)
const myColor = computed(() => room.value?.myColor || 0)
const isMyTurn = computed(() => myColor.value > 0 && room.value?.status === 'PLAYING' && room.value.currentTurn === myColor.value)
const boardInteractive = computed(() => isMyTurn.value && !over.value && !acting.value)

/** 观战者：非房主非对局方（进入 PLAYING/FINISHED 房间自动订阅实时帧） */
const isSpectator = computed(() => Boolean(room.value) && myColor.value === 0
  && String(ownerId.value) !== String(myUserId.value))
/** 被邀人：房间等待响应且我不是房主（从通知/聊天卡片直进房间时可就地接受/拒绝） */
const isInvitee = computed(() => room.value?.status === 'INVITING'
  && String(ownerId.value) !== String(myUserId.value))

/** 对局内聊天状态 */
const messages = ref([])
const loadingMessages = ref(false)
const sending = ref(false)
const chatDraft = ref('')
const chatBodyRef = ref(null)
const handlingInvite = ref(false)
const inviteVisible = ref(false)
const canInvite = computed(() => room.value?.status === 'WAITING' && ownerId.value != null
  && String(ownerId.value) === String(myUserId.value))

async function inviteOpponent(user) {
  inviteVisible.value = false
  if (!canInvite.value || handlingInvite.value) return
  const id = roomId.value
  handlingInvite.value = true
  try {
    await inviteGame(id, user.userId)
    if (id === roomId.value) await loadRoom({ silent: true })
  } catch (error) {
    feedback.error(error?.message || '邀请失败，请重试')
  } finally {
    handlingInvite.value = false
  }
}
const watcherCount = ref(0)

/** 观战名单（左栏左下；watch.ack 帧驱动节流刷新） */
const watchers = ref([])
const watchersLoading = ref(false)
const watchersError = ref(false)
let watchersTimer = null
let watchersRequest = 0

async function loadWatchers() {
  const id = roomId.value
  const sequence = ++watchersRequest
  watchersLoading.value = true
  try {
    const list = await fetchGameRoomWatchers(id)
    if (sequence !== watchersRequest || id !== roomId.value) return
    watchers.value = list || []
    watchersError.value = false
  } catch {
    if (sequence === watchersRequest && id === roomId.value) watchersError.value = true
  } finally {
    if (sequence === watchersRequest && id === roomId.value) watchersLoading.value = false
  }
}

function scheduleLoadWatchers() {
  if (watchersTimer) return
  watchersTimer = window.setTimeout(() => {
    watchersTimer = null
    loadWatchers()
  }, 800)
}

/** 观战订阅（幂等，重复 watch 服务端 Set 去重）：
 *  WS 未连接时发送会静默失败——ready 帧（首次连接/重连成功）到达时补发，杜绝人数恒 0 */
function ensureWatching() {
  if (!room.value) return
  const status = room.value.status
  if (status !== 'PLAYING' && status !== 'FINISHED') return
  if (Number(room.value.myColor) !== 0) return
  if (String(room.value.ownerId) === String(myUserId.value)) return
  game.sendWatch(roomId.value)
}

const roundStatus = computed(() => {
  if (acting.value) return '等待服务器确认…'
  const status = room.value?.status
  if (status === 'PLAYING') {
    if (isMyTurn.value) return '轮到你落子'
    const color = { 1: '黑方', 2: '白方' }[room.value.currentTurn]
    return color ? `轮到${color}落子` : '等待落子信息'
  }
  if (status === 'FINISHED' && resultText.value) return resultText.value
  return { WAITING: '等待邀请', INVITING: '等待对方接受邀请', FINISHED: '对局结束', CANCELED: '房间已取消', EXPIRED: '房间已过期' }[status] || status || ''
})

const roundIdentity = computed(() => {
  if (isSpectator.value && room.value?.status === 'PLAYING') return '观战中'
  if (isSpectator.value && room.value?.status === 'FINISHED') return '观战回顾'
  return { 1: '你执黑', 2: '你执白' }[myColor.value] || ''
})

const resultText = computed(() => {
  if (!room.value?.result) return ''
  const labels = {
    BLACK_WIN: '黑方获胜', WHITE_WIN: '白方获胜', DRAW: '平局',
    BLACK_RESIGN: '黑方认输', WHITE_RESIGN: '白方认输',
    BLACK_TIMEOUT: '黑方断线判负', WHITE_TIMEOUT: '白方断线判负', ABORTED: '流局'
  }
  return labels[room.value.result] || room.value.result
})

const overTitle = computed(() => {
  if (!over.value) return ''
  if (over.value.result === 'DRAW') return '平局'
  if (!myColor.value) return over.value.resultLabel || '对局结束'
  // 服务端判定的本人棋色最可靠（不依赖前端用户信息加载时序）：胜者是我执的颜色即获胜
  const mySideId = myColor.value === 1 ? over.value.blackPlayerId : over.value.whitePlayerId
  return String(over.value.winnerId) === String(mySideId) ? '你赢了' : '你输了'
})

const overToneClass = computed(() => (overTitle.value === '你赢了' ? 'is-win' : overTitle.value === '你输了' ? 'is-lose' : ''))

const hasChannel = computed(() => ['PLAYING', 'FINISHED'].includes(room.value?.status))
const watchOpen = ref(false)
watch(watchOpen, open => {
  if (!open) {
    unread.value = 0
    scrollChatToBottom()
  }
})

/** 进入/重连恢复：详情 + 棋盘（服务端重放），FINISHED 补落子记录取最后一手 */
async function loadRoom({ silent = false } = {}) {
  const id = roomId.value
  const sequence = ++roomLoad
  if (!validRoomId.value) {
    error.value = '房间链接无效，请返回大厅。'
    loading.value = false
    syncing.value = false
    return
  }
  const isCurrent = () => sequence === roomLoad && id === roomId.value
  if (!silent || !room.value) loading.value = true
  syncing.value = silent
  error.value = ''
  try {
    const detail = await fetchGameRoom(id)
    if (!isCurrent()) return
    // 详情在途也可能收到更新的落子或终局帧。
    if (room.value?.moveCount > detail.moveCount || (room.value?.status === 'FINISHED' && detail.status !== 'FINISHED')) return
    const previousCount = room.value?.moveCount
    room.value = detail
    board.value = cloneBoard(detail.board?.length ? detail.board : emptyBoard(detail.boardSize || 15))
    rematchSent.value = detail.myColor === 1 ? detail.rematchBlack === 1 : detail.myColor === 2 && detail.rematchWhite === 1
    if (detail.moveCount !== previousCount) {
      lastMove.value = null
      if (detail.moveCount > 0) {
        // 刷新后补回最后一手标记，不覆盖请求期间收到的新落子。
        fetchGameMoves(id).then(moves => {
          if (isCurrent() && room.value?.moveCount === moves?.length) lastMove.value = moves.at(-1)
        }).catch(() => {})
      }
    }
    if (!isCurrent()) return
    // 观战者（非房主非对局方）订阅房间实时帧；对局内聊天与观战名单对所有人开放
    if (detail.status === 'PLAYING' || detail.status === 'FINISHED') {
      ensureWatching()
      loadMessages()
      loadWatchers()
    }
    // 聊天卡片/通知点击直达：本人是待响应邀请的受邀人时自动接受并开局（点击卡片=接受，微信式交互）
    if (detail.status === 'INVITING' && String(detail.ownerId) !== String(myUserId.value)) {
      autoAcceptInvite()
    }
  } catch (e) {
    if (isCurrent()) error.value = e?.message || '房间加载失败'
  } finally {
    if (isCurrent()) {
      loading.value = false
      syncing.value = false
    }
  }
}

/** 自动接受邀请（只尝试一次；失败留给房间页的手动按钮/提示兜底，绝不循环） */
let autoAcceptAttempted = false

async function autoAcceptInvite() {
  if (autoAcceptAttempted) return
  autoAcceptAttempted = true
  try {
    await game.loadPendingInvites()
    const invite = (game.pendingInvites || []).find((item) => String(item.roomId) === String(roomId.value))
    if (!invite) {
      // 邀请已被处理/过期：房间是别人在等待的房间，静默留在房间页查看状态
      return
    }
    await acceptGameInvite(invite.id)
    game.pendingInvites = game.pendingInvites.filter((item) => String(item.id) !== String(invite.id))
    feedback.success('已接受邀请，对局开始（你执白后行）')
    await loadRoom()
  } catch (error) {
    feedback.error(error?.message || '自动接受邀请失败')
  }
}

/** 落子：WS 主通道，未连接走 REST 备用（确认模式——收到 move.made 才画子） */
const confirmMode = ref(false)
const pending = ref(null)
watch([turn, confirmMode], () => { pending.value = null })

function onPlace(point) {
  if (!boardInteractive.value) return
  if (confirmMode.value) pending.value = point
  else place(point)
}

// 刚结束拖动时，部分触屏浏览器会吞掉紧接着的合成 click。
function finishTouch(event, confirm) {
  const touch = event.changedTouches[0]
  if (!pending.value || !touch || event.touches.length) return
  const target = document.elementFromPoint(touch.clientX, touch.clientY)
  if (!event.currentTarget.contains(target)) return
  if (confirm) place(pending.value)
  else pending.value = null
}

function place({ x, y }) {
  pending.value = null
  if (!boardInteractive.value || board.value[y]?.[x] !== 0) return
  submit(
    () => game.sendMove(roomId.value, x, y),
    () => placeGameMove(roomId.value, x, y),
    outcome => {
      if (outcome?.made) applyMove(outcome.made)
      if (outcome?.over) applyOver(outcome.over)
    }
  )
}

function applyMove(made) {
  const move = made?.move
  if (!move || String(made.roomId) !== String(roomId.value) || room.value?.status !== 'PLAYING') return
  const moveCount = room.value.moveCount ?? 0
  if (!Number.isInteger(made.moveCount) || made.moveCount <= moveCount) return
  if (made.moveCount > moveCount + 1) {
    loadRoom({ silent: true })
    return
  }
  if (board.value[move.y]) board.value[move.y][move.x] = move.color
  lastMove.value = { x: move.x, y: move.y }
  room.value.currentTurn = made.currentTurn ?? null
  room.value.moveCount = made.moveCount
}

function applyOver(payload) {
  if (String(payload?.roomId) !== String(roomId.value) || over.value) return
  over.value = payload
  overVisible.value = true
  if (room.value) {
    room.value.status = 'FINISHED'
    room.value.result = payload.result
    room.value.winnerId = payload.winnerId
    room.value.currentTurn = null
    room.value.moveCount = payload.moveCount ?? room.value.moveCount
  }
  if (payload.finalBoard?.length) board.value = cloneBoard(payload.finalBoard)
  rematchSent.value = false
}

function onResign() {
  if (!window.confirm('确定认输吗？本局将判对方获胜。')) return
  resignGame(roomId.value)
    .then((payload) => applyOver(payload))
    .catch((e) => feedback.error(e?.message || '操作失败'))
}

function onClaimTimeout() {
  claimGameTimeout(roomId.value)
    .then((payload) => applyOver(payload))
    .catch((e) => feedback.error(e?.message || '操作失败'))
}

function onRematch() {
  rematchGame(roomId.value)
    .then((payload) => {
      rematchSent.value = true
      if (payload?.newRoomId) {
        router.replace(`/game/gomoku/room/${payload.newRoomId}`)
      } else {
        feedback.success('已确认再来一局，等待对方…')
      }
    })
    .catch((e) => feedback.error(e?.message || '操作失败'))
}

// ---- 被邀人就地接受/拒绝（通知/聊天卡片直进房间场景） ----
async function onAcceptInvite(accept = false) {
  handlingInvite.value = true
  try {
    await game.loadPendingInvites()
    const invite = (game.pendingInvites || []).find((item) => String(item.roomId) === String(roomId.value))
    if (!invite) {
      feedback.warning('邀请已被处理或已过期')
      loadRoom()
      return
    }
    if (accept) {
      const fresh = await acceptGameInvite(invite.id)
      game.pendingInvites = game.pendingInvites.filter((item) => String(item.id) !== String(invite.id))
      await loadRoom()
      feedback.success('已开局，你执白后行')
    } else {
      const { rejectGameInvite } = await import('@/screen/entities/game/api')
      await rejectGameInvite(invite.id)
      game.pendingInvites = game.pendingInvites.filter((item) => String(item.id) !== String(invite.id))
      feedback.success('已拒绝邀请')
      router.replace('/game/gomoku')
    }
  } catch (error) {
    feedback.error(error?.message || '操作失败')
  } finally {
    handlingInvite.value = false
  }
}

// ---- 对局内聊天 ----
function isRoomPlayer(senderId) {
  return String(senderId) === String(room.value?.blackPlayerId)
    || String(senderId) === String(room.value?.whitePlayerId)
}

/** 是否本人发言（右栏判定）：优先用服务端按当前用户算好的 myColor 对应棋方，
 *  观战者（myColor=0）退回前端用户信息——避免 userInfo 未加载时自己消息不靠右 */
function isMineSender(senderId) {
  if (senderId == null) return false
  let mySideId = myUserId.value
  if (myColor.value === 1) mySideId = room.value?.blackPlayerId
  else if (myColor.value === 2) mySideId = room.value?.whitePlayerId
  return mySideId != null && String(senderId) === String(mySideId)
}

async function loadMessages() {
  loadingMessages.value = true
  try {
    const result = await fetchGameRoomMessages(roomId.value, { pageNum: 1, pageSize: 30 })
    messages.value = result?.records || []
    scrollChatToBottom()
  } catch { /* 聊天失败不阻断对局 */ }
  finally { loadingMessages.value = false }
}

function appendMessage(message) {
  if (!message || String(message.roomId) !== String(roomId.value)) return
  if (messages.value.some((item) => String(item.id) === String(message.id))) return
  if ((!chatOpen.value || watchOpen.value) && !isMineSender(message.senderId)) unread.value++
  messages.value.push(message)
  scrollChatToBottom()
}

function scrollChatToBottom() {
  requestAnimationFrame(() => {
    if (chatBodyRef.value) chatBodyRef.value.scrollTop = chatBodyRef.value.scrollHeight
  })
}

/** Enter 发送（Shift+Enter 换行交给默认行为）；中文输入法组词确认（isComposing/keyCode 229）不触发 */
function onSendKey(event) {
  if (event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  onSendMessage()
}

async function onSendMessage() {
  const content = chatDraft.value.trim()
  if (!content || sending.value) return
  sending.value = true
  const sent = game.sendRoomMessage(roomId.value, content)
  if (sent) {
    // WS 主通道：清空输入，等 room.message 帧回显（含本人连接）
    chatDraft.value = ''
    sending.value = false
    return
  }
  try {
    const message = await sendGameRoomMessage(roomId.value, content)
    appendMessage(message)
    chatDraft.value = ''
  } catch (error) {
    feedback.error(error?.message || '发送失败')
  } finally {
    sending.value = false
  }
}

function startOfflineTicker() {
  window.clearInterval(offlineTicker)
  offlineTicker = window.setInterval(() => {
    if (opponentOffline.value && offlineSinceAt.value) {
      offlineSeconds.value = Math.floor((Date.now() - offlineSinceAt.value) / 1000)
    }
  }, 1000)
}

watch(() => game.lastMoveError, (payload) => {
  if (!payload || String(payload.roomId) !== String(roomId.value)) return
  resetAction()
  feedback.error(payload.message)
})

/** 同一路由组件切换房间参数时 Vue 不会重新挂载；再来一局跳转后必须主动清空旧局并加载新房。 */
watch(roomId, (_nextRoomId, previousRoomId) => {
  if (isValidRoomId(previousRoomId)) game.sendUnwatch(previousRoomId)
  room.value = null
  board.value = emptyBoard(15)
  lastMove.value = null
  over.value = null
  overVisible.value = false
  rematchSent.value = false
  opponentOffline.value = false
  offlineSinceAt.value = 0
  offlineSeconds.value = -1
  unread.value = 0
  chatDraft.value = ''
  watchOpen.value = false
  messages.value = []
  watchers.value = []
  watchersLoading.value = false
  watchersError.value = false
  watcherCount.value = 0
  inviteVisible.value = false
  autoAcceptAttempted = false
  loadRoom()
})

onMounted(() => {
  loadRoom()
  startOfflineTicker()
  removeFrameListener = game.addFrameListener((type, data) => {
    if (type === 'ready') {
      // ready 为连接事件，不带房间 ID。重连后读取权威局面并补观战订阅。
      loadRoom({ silent: true })
      return
    }
    if (!data || String(data.roomId) !== String(roomId.value)) return
    switch (type) {
      case 'invite.rejected':
      case 'game.started':
        loadRoom()
        break
      case 'move.made':
        applyMove(data)
        break
      case 'game.over':
        applyOver(data)
        break
      case 'opponent.presence': {
        if (!myColor.value) break
        const opponent = [blackPlayer.value, whitePlayer.value].find((player) =>
          player && String(player.userId) === String(data.userId))
        if (!opponent) return
        opponentOffline.value = !data.online
        offlineSinceAt.value = data.online ? 0 : (data.since ? new Date(data.since).getTime() || Date.now() : Date.now())
        offlineSeconds.value = -1
        break
      }
      case 'rematch.offered':
        rematchSent.value = Boolean(data.rematchBlack === 1 && myColor.value === 1)
          || Boolean(data.rematchWhite === 1 && myColor.value === 2)
        break
      case 'rematch.started':
        if (data.newRoomId) router.replace(`/game/gomoku/room/${data.newRoomId}`)
        break
      case 'room.updated':
        if (data.action === 'canceled' || data.action === 'expired') {
          feedback.info('房间已取消')
          window.setTimeout(() => router.replace('/game/gomoku'), 900)
        }
        break
      case 'room.message':
        appendMessage(data)
        break
      case 'watch.ack':
        if (String(data.roomId) === String(roomId.value)) {
          watcherCount.value = data.watcherCount || 0
          scheduleLoadWatchers()
        }
        break
      default:
        break
    }
  })
})

onBeforeUnmount(() => {
  roomLoad++
  watchersRequest++
  removeFrameListener()
  window.clearInterval(offlineTicker)
  window.clearTimeout(watchersTimer)
  if (validRoomId.value) game.sendUnwatch(roomId.value)
})
</script>

<style scoped src="./table-room.css"></style>
<style scoped>
.game-room__notice { margin:10px 18px 0;padding:9px 14px;color:var(--screen-color-warning);background:var(--screen-color-warning-soft);border:1px solid var(--screen-color-gold);border-radius:9px;font-size:12px; }
.game-room__notice.is-error { color:var(--screen-color-danger);background:var(--screen-color-danger-soft);border-color:var(--screen-color-danger); }
.game-room__notice button { margin-left:10px;min-height:26px;padding:0 10px;color:var(--screen-text-on-primary);background:var(--screen-color-cinnabar);border:0;border-radius:7px;font-size:11.5px;cursor:pointer; }
.game-room__hint { padding:40px 0;color:var(--screen-text-secondary);font-size:13px;text-align:center; }
.game-room__watch { display:flex;flex:1;flex-direction:column;min-height:0; }
.game-room__watch-list { flex:1;min-height:0;padding:12px;overflow-y:auto; }
.game-room__watch-empty { margin:0;color:var(--screen-text-placeholder);font-size:12px;text-align:center; }
.game-room__watch-item { display:flex;align-items:center;gap:9px;margin-bottom:9px; }
/* 公共区域头像可点（弹资料卡，与聊天同款） */
.game-room__player .app-avatar.is-clickable,
.game-room__watch-item .app-avatar.is-clickable,
.game-room__chat-avatar .app-avatar.is-clickable { cursor:pointer; }
.game-room__watch-item span { overflow:hidden;color:var(--screen-text-secondary);font-size:12.5px;text-overflow:ellipsis;white-space:nowrap; }

.game-room__chat { display:flex;flex-direction:column;min-height:0;background:var(--screen-bg-card);border:1px solid var(--screen-border-hairline);border-radius:12px;overflow:hidden; }
.game-room__chat-head { display:flex;align-items:center;justify-content:space-between;padding:10px 13px;border-bottom:1px solid var(--screen-border-hairline); }
.game-room__chat-head button { min-height:26px;padding:0 10px;color:var(--screen-text-secondary);background:transparent;border:1px solid var(--screen-border-hairline);border-radius:999px;font-size:11px;cursor:pointer; }
.game-room__chat-list { flex:1;min-height:0;padding:11px 13px;overflow-y:auto; }
.game-room__chat-empty { margin:0;color:var(--screen-text-placeholder);font-size:12px;text-align:center; }
.game-room__chat-item { display:flex;align-items:flex-start;gap:9px;margin-bottom:10px; }
/* 自己的消息：整行镜像（头像在右、内容右对齐），气泡朱红底+左上尖角，与他人灰底左栏区分 */
.game-room__chat-item.is-mine { flex-direction:row-reverse; }
.game-room__chat-item.is-mine .game-room__chat-main { align-items:flex-end; }
.game-room__chat-item.is-mine .game-room__chat-main small { text-align:right; }
.game-room__chat-avatar { display:grid;width:30px;height:30px;margin-top:19px;flex:0 0 30px;place-items:center; }
/* 内容自适应宽：气泡 fit-content（多少字占多少宽），超长在最大宽内换行 */
.game-room__chat-main { display:flex;max-width:calc(100% - 39px);flex:0 1 auto;flex-direction:column;gap:3px;min-width:0; }
/* 输入区：多行 textarea（Enter 发送 / Shift+Enter 换行），与发送按钮底对齐 */
.game-room__chat-input { display:flex;align-items:flex-end;gap:8px;padding:10px 11px;border-top:1px solid var(--screen-border-hairline); }
.game-room__over-mask { position:fixed;inset:0;z-index:9100;display:grid;place-items:center;padding:20px;background:rgba(26,26,26,.5); }
.game-room__over { display:flex;min-width:min(320px,90vw);padding:26px 26px 20px;flex-direction:column;align-items:center;gap:6px;background:var(--screen-bg-card);border:1px solid var(--screen-border-hairline);border-radius:16px;box-shadow:0 24px 60px rgba(26,26,26,.35); }
.game-room__over-title { color:var(--screen-text-primary);font-size:26px;font-weight:800; }
.game-room__over-title.is-win { color:var(--screen-color-success,#2e6b4e); }
.game-room__over-title.is-lose { color:var(--screen-color-danger); }
.game-room__over-sub { margin:0 0 12px;color:var(--screen-text-secondary);font-size:12.5px; }
.game-room__over-acts { display:flex;gap:8px; }
.game-room__over-acts button { min-height:34px;padding:0 14px;color:var(--screen-text-secondary);background:transparent;border:1px solid var(--screen-border-hairline);border-radius:9px;font-size:12px;cursor:pointer; }
.game-room__over-acts button.is-primary { color:var(--screen-text-on-primary);background:var(--screen-color-cinnabar);border-color:transparent;font-weight:700; }

@media (prefers-reduced-motion: no-preference) {
  .game-room__board-wrap :deep(.gomoku-board__stone:has(.gomoku-board__last)) {
    animation: gomoku-stone-land 550ms var(--portal-motion-ease, ease-out);
  }
  html[data-portal-theme='tech'] .game-room__board-wrap {
    --gomoku-move-start: .62;
    --gomoku-move-settle: 1.1;
  }
  @keyframes gomoku-stone-land {
    from { opacity: .4; scale: var(--gomoku-move-start, 1.3); }
    65% { opacity: 1; scale: var(--gomoku-move-settle, .96); }
    to { opacity: 1; scale: 1; }
  }
}

.game-room__confirm {
  display: flex; flex: 1; justify-content: center; align-items: center; gap: 8px;
  min-height: 38px; color: var(--screen-text-primary); font-size: 14px; font-weight: 600;
}
.game-room__confirm button,.game-room__mode { touch-action: manipulation; }
.game-room__confirm button {
  background: #fff5dc; color: #563714; padding: 0 12px; min-height: 36px; cursor: pointer;
  border: 1px solid #cca25a; border-radius: 8px; font: inherit;
}
.game-room__confirm button:last-child { color: #fff8df; background: #146255; border-color: #10483f; }
.game-room__confirm button:enabled:hover { filter: brightness(1.12); color: white; background: #166658; }
@media (max-width: 1050px) {
  .game-room .game-room__mode { padding-inline: 5px; }
  .game-room__confirm { font-size: 12px; gap: 5px; }
  .game-room__confirm button { min-height: 32px; padding: 0 7px; }
}
@media (max-width: 850px) and (min-height: 541px) {
  .game-room__confirm { flex-basis: 100%; order: 3; min-height: 30px; }
  .game-room__confirm button { min-height: 30px; }
}
@media (max-width: 680px) {
  .game-room .table-room__title span { display: none; }
}
@media (max-width: 374px) {
  .game-room .table-room__title { display: none; }
  .game-room .table-room__tools { margin-left: auto; }
}
@media (max-width: 680px) and (max-height: 540px) and (orientation: landscape) {
  .game-room__confirm span,.game-room .table-room__title { display:none; }
  .game-room__confirm { min-height: 32px; }
}
.game-room__arena {
  position: relative; container-type: size; border-radius: 16px; overflow: hidden;
  background: linear-gradient(90deg,#041f21a8, #1227252e 50%, #041f218c), var(--stage-art) 52% center / cover #173531;
  box-shadow: inset 0 0 0 3px #204747,inset 0 0 0 4px #edd69e,inset 0 0 45px #00232766;
}
.game-room__board-wrap {
  transition-property: none;
  position: absolute; top: 50%; left: 50%; transform: translate(-50%,-50%);
  width: min(100cqh - 34px, 100cqw - clamp(210px, 29cqw, 320px)); aspect-ratio: 1;
}
.game-room .game-room__player {
  --stone: radial-gradient(circle at 32% 22%,#65707b,#17181c 42%,#030306 77%,#544f49);
  position: absolute; width: clamp(101px,14cqw,218px); top: 50%; transform: translateY(-50%);
  display: flex; align-items: center; flex-direction: column; gap: 10px; text-align: center;
  color: #fffcf0; background: none; border: none;
}
.game-room .game-room__player.is-white {
  --stone: radial-gradient(circle at 32% 22%,#fff,#f8f6ec 50%,#b6b4aa 83%,#fff);
  right: 0;
}
.game-room__portrait { position: relative; }
.game-room__portrait .app-avatar {
  border: 3px solid #fff3d7; box-shadow: 0 0 0 2px #305750,0 5px 16px #08342f66;
}
.game-room__player.is-turn .app-avatar {
  border-color: #fff5ad; box-shadow: 0 0 0 3px #be7327,0 0 22px 7px #ffda6a;
}
.game-room__portrait i,.stone-bowl i {
  position: absolute; background: var(--stone); border-radius: 50%; aspect-ratio: 1;
  box-shadow: 1px 2px 3px #100c0888;
}
.game-room__portrait i { width: 36%; bottom: 0; right: -3%; }
.game-room__player-info {
  border-radius: 9px; padding: 7px 12px; background: #123c39da;
  max-width: 90%; min-width: 68%; border: 1px solid #fee7af80;
}
.game-room__player-info strong,.game-room__player-info small { display: block; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.game-room__player-info strong { font-size: 16px; }
.game-room__player-info small { color: #c9e5db; font-size: 12px; margin-top: 2px; }
.game-room__player.is-turn .game-room__player-info { border-color: #ffdd84; color: #ffdf84; }
.stone-bowl {
  position: relative; width: 72%; aspect-ratio: 1.16; margin-top: 2cqh;
  background: radial-gradient(ellipse,#462015 58%,#9c5630 60%,#e5a566 65%,#85451c 69%,#492715 70%);
  border-radius: 50%; box-shadow: 0 5px 0 #703a1c,0 11px 0 -2px #4a2217,0 18px 14px #05222277;
}
.stone-bowl i { width: 26%; left: 36%; top: 6%; }
.stone-bowl i:nth-child(2) { left: 17%; top: 16%; }
.stone-bowl i:nth-child(3) { left: 58%; top: 15%; }
.stone-bowl i:nth-child(4) { left: 8%; top: 37%; }
.stone-bowl i:nth-child(5) { left: 67%; top: 35%; }
.stone-bowl i:nth-child(6) { left: 18%; top: 54%; }
.stone-bowl i:nth-child(7) { left: 55%; top: 53%; }
.stone-bowl i:nth-child(8) { left: 36%; top: 64%; }
.stone-bowl i:nth-child(9) { left: 29%; top: 19%; }
.stone-bowl i:nth-child(10) { left: 51%; top: 25%; }
.stone-bowl i:nth-child(11) { left: 20%; top: 37%; }
.stone-bowl i:nth-child(12) { left: 32%; top: 51%; }
.stone-bowl i:nth-child(13) { left: 49%; top: 44%; }
.stone-bowl i:nth-child(14) { left: 35%; top: 32%; }
.game-room__meta {
  position: absolute; top: 6%; left: max(51px,min(7cqw,109px)); transform: translateX(-50%);
  color: #fff1c7; text-shadow: 0 1px 5px #081616; text-align: center; font-weight: 700; width: 120px; font-size: 14px;
}
.game-room__meta b { font: 700 30px Georgia,serif; }
.game-room__chat-head { gap: 8px; justify-content: flex-start; background: var(--screen-bg-soft); }
.game-room__chat-head button[aria-pressed] { border: 0; padding: 3px 0; font-size: 14px; border-radius: 0; }
.game-room__chat-head button[aria-pressed=true] { font-weight: bold; color: var(--screen-text-primary); box-shadow: 0 2px var(--screen-color-cinnabar); }
.game-room__chat-head button:nth-child(3) { margin-left: auto; }
.game-room__over-acts { flex-wrap: wrap; }
@container (aspect-ratio < 1.21) {
  .game-room__board-wrap { width: min(100cqw - 24px,100cqh - 108px); top: calc(50% + 34px); }
  .game-room .game-room__player {
    top: 45px; flex-direction: row; width: 39%; gap: 8px; padding: 0 2cqw;
  }
  .game-room .game-room__player.is-white { flex-direction: row-reverse; }
  .game-room__player-info { min-width: 0; max-width: 75%; padding: 5px 12px; }
  .game-room__meta { top: 44px; left: 50%; transform: translate(-50%,-50%); }
  .stone-bowl { display: none; }
}
@media (max-width: 850px) and (orientation: portrait) {
  .game-room.is-expanded { padding-inline: 0; }
  .game-room.is-expanded .table-room__head { padding-inline: 5px; }
}
@container (width < 600px) and (aspect-ratio < 1.29) {
  .game-room__board-wrap { width: min(100cqw - 12px,100cqh - 108px); top: calc(50% + 32px); }
  .game-room .game-room__player { top: clamp(36px,calc((100cqh - 100cqw) / 4),16cqh); width: 42%; gap: 4px; }
  .game-room__portrait .app-avatar { width: 38px !important; height: 38px !important; font-size: 16px !important; }
  .game-room__player-info { padding: 4px 6px; }
  .game-room__player-info strong { font-size: 13px; }
  .game-room__player-info small { font-size: 10px; }
  .game-room__meta { top: clamp(36px,calc((100cqh - 100cqw) / 4),16cqh); width: 18%; font-size: 10px; }
  .game-room__meta b { font-size: 18px; }
}
@container (height < 410px) and (aspect-ratio >= 1.29) {
  .game-room__board-wrap { width: min(100cqh - 24px,100cqw - 224px); }
  .game-room .game-room__player { width: 110px; }
  .game-room__meta { left: 55px; top: 4%; }
  .game-room__meta b { font-size: 20px; }
  .stone-bowl { display: none; }
}
</style>
