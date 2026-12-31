<template>
  <!-- 麻将房间页：等待入座（准备仅展示）→ 四方牌桌（我在下，下家在右）→ 弃牌响应 → 胡牌/流局结算；
       按人脱敏全量快照帧（mahjong.state）驱动，断线经 REST 详情恢复，3.5s 无帧自动轮询兜底。
       规则判定全部在服务端：前端只按 myOptions 渲染按钮，点击只发意图 -->
  <section data-game="mahjong" class="screen-scope match-stage mahjong-room" :class="{ 'is-playing': isPlaying }">
    <header class="mahjong-room__head match-bar">
      <button type="button" class="mahjong-room__back" @click="backHall">
        <AppIcon name="arrow-left" :size="14" /> 大厅
      </button>
      <div class="mahjong-room__head-info">
        <h1>红中麻将</h1>
        <span v-if="room" class="mahjong-room__head-meta">
          <span>房间 {{ room.roomNo }}</span>
          <span v-if="room.match">{{ matchText(room.match) }}</span>
          <span>{{ room.poolSize }} 张{{ room.rule?.includeHonors ? '（含字牌）' : '（数牌 + 红中）' }}</span>
          <span v-if="isPlaying && room.turnNo">第 {{ room.turnNo }} 巡</span>
        </span>
      </div>
      <GameRoomStatus v-if="room" :action="roundStatus" :connection="game.socketState" :seconds="null"
                    :my-turn="isPlaying && room.myTurn" :identity="mySeatNo < 0 ? '观战' : ''"
                    class="mahjong-room__status" />
      <div class="mahjong-room__head-acts match-tools">
        <template v-if="isWaiting && mySeatNo >= 0">
          <button v-if="isOwner" type="button" :disabled="busy || canStart" @click="addBot">加机器人</button>
          <button v-if="isOwner" type="button" :disabled="busy || canStart" @click="inviteVisible = true">邀请</button>
          <button v-if="!isOwner" type="button" :class="{ 'is-primary': !myReady }" :disabled="busy" @click="toggleReady">{{ myReady ? '取消准备' : '准备' }}</button>
          <button v-if="isOwner" type="button" class="is-primary" :disabled="busy || !canStart" @click="startGame">开始游戏</button>
          <button v-if="isOwner" type="button" :disabled="busy" @click="cancel">解散房间</button>
          <button v-else type="button" :disabled="busy" @click="leave">退出房间</button>
        </template>
        <button v-if="isPlaying && mySeatNo >= 0" type="button" :disabled="busy" @click="leaveGame">退出（流局）</button>
        <button v-if="room" type="button" :aria-pressed="chatOpen" :class="{ 'is-active': chatOpen }"
                @click="chatOpen = !chatOpen">{{ mySeatNo >= 0 ? '聊天' : '战报' }}<span v-if="!chatOpen && unread"> ({{ unread }})</span></button>
      </div>
    </header>

    <div v-if="loading" class="mahjong-room__hint">麻将房间同步中…</div>
    <div v-else-if="roomError && !room" class="mahjong-room__hint" role="alert">
      <p>{{ roomError }}</p>
      <button class="mahjong-room__back" type="button" @click="loadRoom()">重试</button>
    </div>
    <template v-else-if="room">
      <div class="mahjong-room__body" :class="{ 'has-chat': chatOpen && !compact }">
        <div :class="isWaiting ? 'mahjong-room__waiting-table' : 'mahjong-room__table'">
          <YunduArt v-if="yundu" class="game-table-art" scene="bamboo" />
          <WaitingScene v-if="isWaiting" v-model:busy="busy" :room="room" :owner="isOwner && mySeatNo >= 0"
                        :capacity="4" :add-bot="addMahjongBot" :start="startMahjongGame" @state="applyState" />

          <!-- 等待期：座位 + 规则卡 -->
          <div v-if="isWaiting" class="mahjong-room__waiting">
            <div class="mahjong-room__seats-grid">
              <div v-for="seat in room.seats" :key="seat.seatNo" class="mahjong-room__seatcard" :class="{ 'is-me': seat.seatNo === mySeatNo, 'is-bot': seat.isBot }">
                <AppAvatar class="is-clickable" :name="yundu && seat.isBot ? botPortrait(seat) : nameOf(seat.userId, seat.nickName) || String(seat.userId)"
                           :src="seat.avatar" :size="44" @click="openProfileCard(seat.userId, $event)" />
                <div class="mahjong-room__seatcard-copy">
                  <strong>{{ nameOf(seat.userId, seat.nickName) || seat.nickName }}<i v-if="seat.seatNo === 0" class="mahjong-room__crown">房主·庄家</i><i v-if="seat.isBot && (!yundu || !seat.nickName?.includes('AI'))" class="mahjong-room__bot">AI</i></strong>
                  <small>
                    <template v-if="seat.seatNo === 0">开局先摸牌</template>
                    <template v-else>{{ seat.ready === 1 ? '已准备' : '未准备' }}</template>
                  </small>
                </div>
                <button v-if="isOwner && seat.isBot" type="button" class="mahjong-room__seatcard-act" :disabled="busy" @click="removeBot(seat.seatNo)">移除</button>
              </div>
              <button v-for="slot in emptySlots" :key="`e${slot}`" type="button" class="mahjong-room__seatcard is-empty"
                      :disabled="busy || !isOwner" @click="inviteVisible = true">
                <span class="mahjong-room__slot-plus">+</span>
                <span class="mahjong-room__seatcard-copy"><strong>{{ isOwner ? '邀请好友' : '等待入座' }}</strong></span>
              </button>
            </div>
            <details class="mahjong-room__rulecard">
              <summary>本桌规则 · {{ shortRule }}</summary>
              <ul>
                <li>牌池：{{ room.rule?.includeHonors ? '含东南西北发白，' : '仅数牌 + 红中，' }}共 {{ room.poolSize }} 张；红中恒 4 张</li>
                <li>红中：赖子，不可打出、不可碰杠</li>
                <li>{{ room.rule?.enableChi ? '可吃牌' : '无吃牌' }} · {{ winRule }} · 碰/明杠/暗杠/补杠，杠后牌墙尾部补牌</li>
                <li>计分：底分 {{ room.rule?.baseScore }} × 总番数，自摸三家各付<template v-if="!room.rule?.onlySelfDraw">，点炮者单付一份</template>；{{ room.rule?.enableKongScore ? `每副杠另向三家各收 ${room.rule?.kongScore} 分` : '不计杠分' }}</li>
                <li>番数表：<template v-for="fan in fanRows" :key="fan.code">{{ fan.label }} {{ fan.fan }}番 </template></li>
              </ul>
              <p class="mahjong-room__hint-line">
                {{ isOwner ? (canStart ? '已满 4 人，点「开始游戏」' : `还差 ${4 - seatCount} 人：邀请好友或加机器人（准备状态仅作提示）`) : '等待房主开局（满 4 人）' }}
              </p>
            </details>
          </div>

          <div v-else class="felt">
            <div class="felt__field" @click="clearSelection">
              <div class="mahjong-room__wall">
                <i>牌墙</i><b>{{ room.wallCount ?? '–' }}</b><small>/ {{ room.poolSize }}</small>
              </div>
              <div v-if="room.lastDiscard" class="mahjong-room__last">
                <GamePortraits :seats="tableSeats" :seat-no="room.lastDiscardSeat" :size="24" />
                <span>{{ seatName(room.lastDiscardSeat) }}<small>{{ room.lastDiscard.claimed ? '已被取走' : '刚打出' }}</small></span>
                <MahjongTiles :highlight="matchingTiles" :tiles="[room.lastDiscard.tile]" size="mini" />
              </div>

              <div class="compass" :class="{ 'is-urgent': countDown !== null && countDown <= 5 }">
                <div v-for="(wind, no) in winds" :key="wind" class="compass__wind"
                     :class="[position(no), { 'is-lit': isTurnOf(no) }]"><span>{{ wind }}</span></div>
                <b role="timer" :aria-label="countDown === null ? statusText : '剩余 ' + countDown + ' 秒'">
                  {{ countDown ?? (isPlaying ? '待' : '终') }}
                </b>
              </div>

              <div v-for="seat in tableSeats" :key="seat.seatNo" class="player"
                   :class="[position(seat.seatNo), { 'mahjong-room__other': !seat.mine, 'is-turn': isTurnOf(seat.seatNo) }]">
                <div class="player__badge">
                  <span v-if="seat.isBot && !yundu" class="player__seal" aria-hidden="true">{{ winds[seat.seatNo] }}</span>
                  <AppAvatar v-else-if="seat.isBot" class="player__bot-avatar" :name="botPortrait(seat)" :src="seat.avatar" :size="42" />
                  <AppAvatar v-else class="is-clickable" :name="seat.name" :src="seat.avatar" :size="42"
                             :action-label="'查看' + seat.name + '的资料'" @click="openProfileCard(seat.userId, $event)" />
                  <div>
                    <strong :title="seat.name">{{ seat.mine && !yundu ? '我' : seat.name }}<template v-if="yundu && seat.isBot && !seat.name.includes('AI')"> · AI</template></strong>
                    <small>{{ seat.mine ? winds[seat.seatNo] + '风' : relativeLabel(seat.seatNo) }} · {{ seat.handCount }}张</small>
                  </div>
                  <i v-if="seat.seatNo === 0" class="player__dealer">庄</i>
                </div>
                <div v-if="!seat.mine" class="player__rack">
                  <MahjongTiles v-if="seat.handCount" class="mahjong-room__backs" size="back" :count="seat.handCount" />
                  <MahjongTiles v-for="(meld, idx) in seat.melds" :key="idx" class="player__meld"
                                :highlight="matchingTiles" :tiles="meldTiles(meld)" size="tiny" :title="meld.kindLabel" />
                </div>
                <div class="player__discards">
                  <MahjongTiles v-if="seat.river.length" class="mahjong-room__river" :tiles="seat.river" size="mini"
                                :aria-label="seat.name + '的弃牌'" :style="{ '--rows': riverRows }"
                                :highlight="matchingTiles" :latest="isLastDiscardFrom(seat)" />
                </div>
              </div>
            </div>

            <div class="mahjong-room__mine">
              <div class="mahjong-room__controls">
                <div v-if="isPlaying && room.myTurn && options.ting?.length" class="mahjong-room__ting">
                  <span v-for="item in options.ting" :key="item.discard" class="mahjong-room__ting-chip"
                        :class="{ 'is-on': selectedTile === item.discard }">
                    打 <MahjongTiles :tiles="[item.discard]" size="tiny" /> 听 <MahjongTiles :tiles="item.waits" size="tiny" />
                  </span>
                </div>
                <p v-else-if="isPlaying && options.mustDiscard" class="mahjong-room__phase-line">
                  {{ selectedTile ? '再点出牌，点桌面取消' : '双击或上滑出牌' }}
                </p>
                <button v-else-if="room.over" type="button" @click="overVisible = true">{{ overTitle }} · 查看结算</button>
                <div v-if="isPlaying && room.myTurn" class="mahjong-room__acts">
                  <template v-if="room.phase === 'CLAIM'">
                    <button v-if="options.canHu" type="button" class="is-hu" :disabled="acting" @click="act('HU')">点炮胡</button>
                    <button v-for="start in options.chiStarts" :key="start" type="button" class="is-skill"
                            :disabled="acting" @click="act('CHI', start)">吃 <MahjongTiles :tiles="sequence(start)" size="tiny" /></button>
                    <button v-if="options.canMingGang" type="button" class="is-skill" :disabled="acting" @click="act('GANG', room.lastDiscard?.tile, 'MING_GANG')">杠</button>
                    <button v-if="options.canPeng" type="button" class="is-skill" :disabled="acting" @click="act('PENG', room.lastDiscard?.tile)">碰</button>
                    <button type="button" :disabled="acting" @click="act('PASS')">过</button>
                  </template>
                  <template v-else>
                    <button v-if="options.canHu" type="button" class="is-hu" :disabled="acting" @click="act('HU')">自摸胡</button>
                    <button v-for="tile in options.anGang" :key="`a${tile}`" type="button" class="is-skill" :disabled="acting" @click="act('GANG', tile, 'AN_GANG')">暗杠 {{ tileLabel(tile) }}</button>
                    <button v-for="tile in options.buGang" :key="`b${tile}`" type="button" class="is-skill" :disabled="acting" @click="act('GANG', tile, 'BU_GANG')">补杠 {{ tileLabel(tile) }}</button>
                    <button v-if="options.mustDiscard" type="button" class="is-play" :disabled="acting || selectedTile === null" @click="discardSelected">
                      出牌<template v-if="selectedTile"> {{ tileLabel(selectedTile) }}</template>
                    </button>
                  </template>
                </div>
              </div>
              <div v-if="mySeatNo >= 0" class="player__hand">
                <MahjongTiles v-for="(meld, idx) in room.myMelds" :key="idx" class="player__meld" size="mini"
                              :highlight="matchingTiles" :tiles="meldTiles(meld)" :title="meld.kindLabel" />
                <MahjongTiles class="mahjong-room__hand" :tiles="room.myHand || []" size="hand"
                              :selectable="isPlaying && room.myTurn && room.phase === 'DRAWN' && options.mustDiscard && !acting"
                              :highlight="matchingTiles" :selected="selectedTile === null ? [] : [selectedIndex]"
                              :disabled-tiles="disabledTiles" @toggle="toggleHand" @discard="discardTile" />
              </div>
              <p class="mahjong-room__rule">{{ shortRule }}</p>
            </div>
          </div>
        </div>

        <div v-if="compact && chatOpen" class="table-room__shade" @click="chatOpen = false"></div>
        <aside v-if="chatOpen" class="mahjong-room__chat" :class="{ 'table-room__drawer': compact }" aria-label="房间交流" @keydown.esc="chatOpen = false">
          <header class="mahjong-room__chat-head match-chat-head">
            <button v-if="mySeatNo >= 0" type="button" :aria-pressed="!showLogs" @click="logsOpen = false">
              房间聊天<span v-if="unread"> ({{ unread }})</span>
            </button>
            <button type="button" :aria-pressed="showLogs" @click="logsOpen = true">战报</button>
            <QuickMessagePicker v-if="!showLogs" :messages="quickMessages" :loading="quickMessagesLoading"
                                :disabled="sendingChat" @open="loadQuickMessages" @select="sendQuickMessage" />
            <button v-if="compact" type="button" aria-label="关闭侧栏" @click="chatOpen = false">关闭</button>
          </header>
          <div v-if="showLogs" ref="logBoxRef" class="mahjong-room__log-list">
            <p v-if="!room.logs?.length">暂无战报</p>
            <p v-for="log in room.logs" :key="log.no">
              <GamePortraits v-if="(log.seatNo ?? log.seat) >= 0" :seats="room.seats" :seat-no="log.seatNo ?? log.seat" :size="22" />
              {{ log.text }}
            </p>
          </div>
          <template v-else>
            <div ref="chatBoxRef" class="mahjong-room__chat-list">
              <p v-if="!chatMessages.length" class="mahjong-room__chat-empty">还没有人发言，来聊聊这局</p>
              <div v-for="message in chatMessages" :key="message.id" class="mahjong-room__chat-item"
                   :class="{ 'is-mine': isMyMessage(message) }">
                <AppAvatar class="mahjong-room__chat-avatar is-clickable" :name="nameOf(message.senderId, message.senderNickName) || String(message.senderId)"
                            :src="message.senderAvatar" :size="32"
                            @click="openProfileCard(message.senderId, $event)" />
                <div class="mahjong-room__chat-main">
                  <small>{{ chatName(message) }} {{ chatTime(message.createTime) }}</small>
                  <p class="chat-bubble" :data-chat-side="isMyMessage(message) ? 'self' : undefined">{{ message.content }}</p>
                </div>
              </div>
            </div>
            <div class="mahjong-room__chat-form match-composer">
              <GamePortraits mine :size="25" />
              <textarea v-model="chatInput" rows="1" maxlength="200" placeholder="发送消息（Enter 发送）"
                        aria-label="发送消息" @keydown.enter.exact="onChatEnter"></textarea>
              <button type="button" class="is-primary" :disabled="!chatInput.trim() || sendingChat" @click="sendChat">发送</button>
            </div>
          </template>
        </aside>
      </div>
    </template>

    <!-- 邀请选人 -->
    <OpponentPicker :visible="inviteVisible" game-name="红中麻将" submit-text="发送邀请"
                    :multiple="true" :max-count="inviteQuota"
                    @close="inviteVisible = false" @picked="onInvited" />

    <!-- 终局弹层：番型拆解 + 四家亮牌 + 分值 -->
    <Teleport to="body">
      <div v-if="overVisible && room?.over" class="screen-scope mahjong-room__mask" @mousedown.self="overVisible = false">
        <div class="mahjong-room__over match-result" data-game="mahjong" role="dialog" aria-label="对局结果">
          <button type="button" class="mahjong-room__over-close" aria-label="关闭结算" @click="overVisible = false">×</button>
          <strong class="mahjong-room__over-title match-result-title" :class="{ 'is-win': myWin }">{{ overTitle }}</strong>
          <p class="mahjong-room__over-sub">{{ room.over.endReason }}</p>
          <div v-if="room.over.fans?.length" class="mahjong-room__over-fans">
            <span v-for="fan in room.over.fans" :key="fan.code">{{ fan.name }} <b>{{ fan.fan }}</b>番</span>
            <span>合计 <b>{{ room.over.totalFan }}</b>番 · {{ payerLabel }} <b>{{ room.over.perLoser }}</b>分</span>
          </div>
          <div class="mahjong-room__over-seats">
            <div v-for="(seat, idx) in room.over.seats" :key="seat.seatNo" class="mahjong-room__over-seat"
                 :class="{ 'is-win': seat.isWinner === 1 }">
              <div class="mahjong-room__over-user">
                <AppAvatar class="is-clickable" :name="yundu && seat.isBot ? botPortrait(seat) : nameOf(seat.userId, seat.nickName) || '玩家'"
                           :src="seat.avatar" :size="30" @click="openProfileCard(seat.userId, $event)" />
                <strong>{{ nameOf(seat.userId, seat.nickName) || seat.nickName }}<i v-if="seat.isBot && !seat.nickName?.includes('AI')"> AI</i><i v-if="seat.seatNo === 0"> 庄</i></strong>
              </div>
              <MahjongTiles :tiles="seat.hand || []" size="mini" />
              <div v-if="seat.melds?.length" class="mahjong-room__over-melds">
                <span v-for="(meld, mi) in seat.melds" :key="mi"><MahjongTiles :tiles="meldTiles(meld)" size="tiny" />{{ meld.kindLabel }}</span>
              </div>
              <em class="mahjong-room__over-delta" :class="{ 'is-plus': (room.over.deltas?.[idx] || 0) > 0, 'is-minus': (room.over.deltas?.[idx] || 0) < 0 }">
                {{ (room.over.deltas?.[idx] || 0) > 0 ? '+' : '' }}{{ room.over.deltas?.[idx] ?? 0 }}
                <small v-if="room.match">{{ totalText(room.match, seat.seatNo) }}</small>
              </em>
            </div>
          </div>
          <div class="mahjong-room__over-acts match-result-acts">
            <button type="button" @click="backHall">返回大厅</button>
            <button v-if="mySeatNo >= 0" type="button" class="is-primary" :disabled="rematchSent || busy" @click="rematch">
              {{ rematchSent ? '等待其他玩家确认…' : rematchText(room.match) }}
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
import WaitingScene from './WaitingScene.vue'
import { useTurnAction } from './useTurnAction'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useMediaQuery } from '@vueuse/core'
import { useRoute, useRouter } from 'vue-router'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import '@/screen/features/im/chat-appearance.css'
import GameRoomStatus from '@/screen/features/game/GameRoomStatus.vue'
import MahjongTiles from '@/components/MahjongTiles/index.vue'
import OpponentPicker from '@/screen/features/game/OpponentPicker.vue'
import QuickMessagePicker from '@/screen/features/game/QuickMessagePicker.vue'
import { useGameStore } from '@/screen/app/store/game'
import { useAuthStore } from '@/screen/app/store/auth'
import { useRemarkStore } from '@/screen/app/store/remark'
import { openProfileCard } from '@/screen/features/im/profileCard'
import { fetchGameQuickMessages } from '@/screen/entities/game/quickMessage'
import {
  acceptMahjongInvite,
  addMahjongBot,
  cancelMahjongRoom,
  fetchMahjongPendingInvites,
  fetchMahjongRoom,
  fetchMahjongRoomMessages,
  inviteMahjong,
  leaveMahjongRoom,
  readyMahjongRoom,
  rematchMahjong,
  removeMahjongBot,
  sendMahjongActionRest,
  sendMahjongRoomMessage,
  startMahjongGame
} from '@/screen/entities/game/mahjong'

const route = useRoute()
const yundu = useYundu()
const router = useRouter()
const game = useGameStore()
const auth = useAuthStore()
const remarks = useRemarkStore()

const roomId = computed(() => Number(route.params.roomId))
const myUserId = computed(() => auth.userInfo?.userId)

/** 他人展示名：好友备注优先，回退昵称 */
function nameOf(userId, fallback) {
  return remarks.displayNameOf(userId, fallback) || fallback
}

const NUMERALS = ['一', '二', '三', '四', '五', '六', '七', '八', '九']
const HONOR_LABELS = { east: '东风', south: '南风', west: '西风', north: '北风', zhong: '红中', fa: '发财', bai: '白板' }
const SUIT_LABELS = { m: '万', p: '筒', s: '条' }
const FAN_LABELS = { PING_HU: '平胡', PENG_PENG: '碰碰胡', QING_YI_SE: '清一色', QI_DUI: '七对', GANG_SHANG_KAI: '杠上开花', HAI_DI_LAO_YUE: '海底捞月' }

function tileLabel(tile) {
  if (!tile) return ''
  if (HONOR_LABELS[tile]) return HONOR_LABELS[tile]
  return `${NUMERALS[Number(tile.charAt(0)) - 1] || tile.charAt(0)}${SUIT_LABELS[tile.charAt(1)] || ''}`
}

const loading = ref(true)
const room = ref(null)
const { acting, submit, reset: resetAction } = useTurnAction(room, () => loadRoom(true), feedback.error)
const busy = ref(false)
const inviteVisible = ref(false)
const compact = useMediaQuery('(max-width: 1080px), (orientation: landscape) and (max-height: 550px)')
const chatOpen = ref(!compact.value)
watch(compact, narrow => { chatOpen.value = !narrow })
const unread = ref(0)
const logsOpen = ref(false)
const showLogs = computed(() => mySeatNo.value < 0 || logsOpen.value)
const chatMessages = ref([])
const chatInput = ref('')
const chatBoxRef = ref(null)
const logBoxRef = ref(null)
const sendingChat = ref(false)
const quickMessages = ref([])
const quickMessagesLoading = ref(false)
const overVisible = ref(false)
const nowTick = ref(Date.now())
const roomError = ref('')
const clockOffset = ref(0)
const lastFrameAt = ref(0)
let removeFrameListener = () => {}
let tickTimer = null
let syncTimer = null
let lastPollAt = 0

/** 手牌选中下标（手里可能有相同的两张，按下标选） */
const selectedTile = ref(null)
const selectedIndex = ref(null)
const matchingTiles = computed(() => selectedTile.value ? [selectedTile.value] : [])

// ==================== 派生状态 ====================

const isWaiting = computed(() => room.value?.status === 'WAITING')
const isPlaying = computed(() => room.value?.status === 'PLAYING')
const isOwner = computed(() => room.value?.ownerId === myUserId.value
  || room.value?.seats?.some((seat) => seat.seatNo === 0 && seat.userId === myUserId.value))
const mySeatNo = computed(() => room.value?.mySeat ?? -1)
const mySeat = computed(() => room.value?.seats?.find((seat) => seat.seatNo === mySeatNo.value) || null)
const myReady = computed(() => mySeat.value?.ready === 1)
const seatCount = computed(() => room.value?.seats?.length || 0)
const canStart = computed(() => seatCount.value === 4)
const emptySlots = computed(() => {
  const taken = new Set((room.value?.seats || []).map((seat) => seat.seatNo))
  const slots = []
  for (let i = 0; i < 4; i++) if (!taken.has(i)) slots.push(i)
  return slots
})
const inviteQuota = computed(() => Math.max(0, 4 - seatCount.value))
const options = computed(() => room.value?.myOptions || {})
// 下一局已经开始时（例如断线期间）仍可点按钮进入
const rematchSent = computed(() => mySeat.value?.rematch === 1 && !room.value?.match?.nextRoomId)
const myWin = computed(() => mySeat.value?.isWinner === 1)
const fanRows = computed(() => {
  const table = room.value?.rule?.fanTable || {}
  return Object.keys(FAN_LABELS).map((code) => ({ code, label: FAN_LABELS[code], fan: table[code] }))
})
const winRule = computed(() => {
  const rule = room.value?.rule
  if (rule?.onlySelfDraw !== false) return '仅自摸'
  return rule.allowDiscardHuWithZhong ? '可点炮胡（手里可有红中）' : '手中无红中才可点炮胡'
})
const overTitle = computed(() => {
  const over = room.value?.over
  if (!over || over.draw) return '流局'
  return over.winnerName + (over.discarderSeat == null ? ' 自摸胡' : ' 点炮胡')
})
const payerLabel = computed(() => room.value?.over?.discarderSeat == null ? '每家付' : '点炮者付')
const shortRule = computed(() => {
  const rule = room.value?.rule
  if (!rule) return ''
  return `${rule.includeHonors ? '含字牌' : '仅数牌'} · 红中不可打 · ${winRule.value} · ${rule.enableChi ? '可吃' : '无吃'} · 底分 ${rule.baseScore}${rule.enableKongScore ? ` · 杠分 ${rule.kongScore}` : ''}`
})
const disabledTiles = computed(() => {
  const legal = options.value.legalDiscards
  return legal?.length ? (room.value.myHand || []).filter(tile => !legal.includes(tile)) : ['zhong']
})

const winds = ['東', '南', '西', '北']
function botPortrait(seat) {
  return (seat.name || seat.nickName || '').replace(/^AI\s*·?\s*/i, '') || winds[seat.seatNo]
}
const baseSeat = computed(() => Math.max(0, mySeatNo.value))
const tableSeats = computed(() => (room.value?.seats || []).map(seat => {
  const mine = seat.seatNo === mySeatNo.value
  const discards = mine ? room.value.myDiscards ?? seat.discards : seat.discards
  return {
    ...seat, mine, name: seatName(seat.seatNo),
    river: (discards || []).filter(d => !d.claimed).map(d => d.tile)
  }
}))
const riverRows = computed(() => Math.max(3, ...tableSeats.value.map(seat => Math.ceil(seat.river.length / 6))))

function position(no) {
  return ['south', 'east', 'north', 'west'][(no - baseSeat.value + 4) % 4]
}

const statusText = computed(() => ({
  WAITING: '等待开局', PLAYING: '对局中', SETTLED: '已结算',
  CANCELED: '已取消', ABORTED: '已流局', EXPIRED: '已过期'
}[room.value?.status] || room.value?.status || ''))
const roundStatus = computed(() => {
  if (acting.value) return '等待服务器确认…'
  if (!isPlaying.value) return statusText.value
  if (room.value.myTurn) return room.value.phase === 'CLAIM' ? '请选择操作或过牌' : '轮到你出牌'
  if (room.value.phase === 'CLAIM') return '等待其他玩家响应…'
  if (room.value.currentSeat == null) return '等待本桌行动'
  return `等待 ${seatName(room.value.currentSeat)} 出牌`
})
const countDown = computed(() => {
  const deadline = room.value?.deadline
  if (!Number.isFinite(deadline) || deadline <= 0 || !isPlaying.value) return null
  const left = Math.ceil((deadline - nowTick.value - clockOffset.value) / 1000)
  return Math.max(0, left)
})

// ==================== 工具 ====================

function seatName(seatNo) {
  if (seatNo == null || seatNo < 0) return '其他玩家'
  const seat = (room.value?.seats || []).find((item) => item.seatNo === seatNo)
  return nameOf(seat?.userId, seat?.nickName) || `玩家${seatNo}`
}

function relativeLabel(seatNo) {
  const diff = (seatNo - baseSeat.value + 4) % 4
  return ['庄家', '下家', '对家', '上家'][diff] || ''
}

function isTurnOf(no) {
  if (!isPlaying.value) return false
  if (room.value.phase === 'CLAIM') return false
  return no === room.value.turnSeat
}

function isLastDiscardFrom(seat) {
  return isPlaying.value && room.value.lastDiscard && !room.value.lastDiscard.claimed
    && room.value.lastDiscardSeat === seat.seatNo
}

function sequence(start) {
  return [0, 1, 2].map(offset => (Number(start[0]) + offset) + start[1])
}

function meldTiles(meld) {
  if (meld.kind === 'CHI') return sequence(meld.tile)
  const count = meld.count || (meld.kind && meld.kind !== 'PENG' ? 4 : 3)
  return Array.from({ length: count }, () => meld.tile)
}

function onChatEnter(event) {
  if (event.isComposing) return
  event.preventDefault()
  sendChat()
}

function isMyMessage(message) {
  return String(message?.senderId) === String(myUserId.value)
}

function chatName(message) {
  if (isMyMessage(message)) return '我'
  return nameOf(message?.senderId, message?.senderNickName) || `玩家${message?.senderId ?? ''}`
}

// ==================== 数据加载 ====================

async function loadRoom(silent = false) {
  const id = roomId.value
  if (!silent && !room.value) loading.value = true
  try {
    const state = await fetchMahjongRoom(id)
    if (String(id) !== String(roomId.value)) return
    applyState(state)
    roomError.value = ''
  } catch (error) {
    if (String(id) !== String(roomId.value)) return
    if (!silent && !room.value && String(error?.message || '').includes('不在该房间') && await tryAcceptPendingInvite()) return
    if (silent || String(id) !== String(roomId.value)) return
    roomError.value = navigator.onLine ? error?.message || '房间加载失败' : '网络已断开，恢复连接后可重试'
    if (room.value) feedback.error(roomError.value)
  } finally {
    if (!silent && String(id) === String(roomId.value)) loading.value = false
  }
}

async function tryAcceptPendingInvite() {
  try {
    const invites = await fetchMahjongPendingInvites()
    const invite = (invites || []).find((item) => String(item.roomId) === String(roomId.value))
    if (!invite) return false
    const state = await acceptMahjongInvite(invite.id)
    applyState(state)
    feedback.success('已接受邀请入座')
    return true
  } catch {
    return false
  }
}

function applyState(state) {
  if (!state || String(state.roomId) !== String(roomId.value)) return
  if (Number.isFinite(state.version) && Number.isFinite(room.value?.version) && state.version < room.value.version) return
  if (state.serverTime && room.value?.serverTime && state.serverTime < room.value.serverTime) return
  const previousStatus = room.value?.status
  const previousHand = room.value?.myHand
  const previousTurn = room.value?.turnNo
  room.value = state
  if (state.serverTime) {
    nowTick.value = Date.now()
    clockOffset.value = state.serverTime - nowTick.value
  }
  // 手牌变化（摸牌/碰杠）后选中态失效
  if (selectedTile.value !== null) {
    const same = previousHand && state.myHand && previousHand.length === state.myHand.length
      && previousHand.every((tile, i) => tile === state.myHand[i])
    if (!same || previousTurn !== state.turnNo || !state.myTurn || state.phase !== 'DRAWN' || disabledTiles.value.includes(selectedTile.value)) {
      selectedTile.value = null
      selectedIndex.value = null
    }
  }
  if (state.status === 'SETTLED' && previousStatus !== 'SETTLED') {
    overVisible.value = true
  }
  if (showLogs.value) nextTick(scrollLogs)
}

async function loadChat() {
  if (mySeatNo.value < 0) return
  const id = roomId.value
  try {
    const result = await fetchMahjongRoomMessages(id, { pageNum: 1, pageSize: 50 })
    if (id !== roomId.value) return
    chatMessages.value = result?.records || []
    nextTick(scrollChat)
  } catch { /* 静默 */ }
}

async function loadQuickMessages() {
  if (quickMessagesLoading.value) return
  quickMessagesLoading.value = true
  try {
    quickMessages.value = await fetchGameQuickMessages('mahjong') || []
  } catch { /* 刷新失败时保留上一次可用配置 */ } finally {
    quickMessagesLoading.value = false
  }
}

function scrollChat() {
  if (chatBoxRef.value) chatBoxRef.value.scrollTop = chatBoxRef.value.scrollHeight
}

function scrollLogs() {
  if (logBoxRef.value) logBoxRef.value.scrollTop = logBoxRef.value.scrollHeight
}

// ==================== 动作分发（WS 主通道 + REST 兜底） ====================

function dispatch(payload) {
  if (!isPlaying.value || !room.value.myTurn) return
  return submit(
    () => game.sendMahjongAction(roomId.value, payload),
    () => sendMahjongActionRest(roomId.value, payload), applyState
  )
}

function act(action, tile, gangKind) {
  const payload = { action }
  if (tile) payload.tile = tile
  if (gangKind) payload.gangKind = gangKind
  clearSelection()
  return dispatch(payload)
}

function clearSelection() {
  selectedTile.value = null
  selectedIndex.value = null
}

function toggleHand(index, tile) {
  if (selectedTile.value === tile && selectedIndex.value === index) return discardTile(index, tile)
  selectedTile.value = tile
  selectedIndex.value = index
}

function discardSelected() {
  return discardTile(selectedIndex.value, selectedTile.value)
}

function discardTile(index, tile) {
  if (!tile || acting.value || room.value?.phase !== 'DRAWN' || !options.value.mustDiscard ||
      room.value.myHand?.[index] !== tile || disabledTiles.value.includes(tile)) return
  return act('DISCARD', tile)
}

// ---- 房间管理 ----

async function toggleReady() {
  busy.value = true
  try {
    const state = await readyMahjongRoom(roomId.value, !myReady.value)
    applyState(state)
  } catch (error) {
    feedback.error(error?.message || '操作失败')
  } finally {
    busy.value = false
  }
}

async function addBot() {
  busy.value = true
  try {
    const state = await addMahjongBot(roomId.value)
    applyState(state)
  } catch (error) {
    feedback.error(error?.message || '添加失败')
  } finally {
    busy.value = false
  }
}

async function removeBot(seatNo) {
  busy.value = true
  try {
    const state = await removeMahjongBot(roomId.value, seatNo)
    applyState(state)
  } catch (error) {
    feedback.error(error?.message || '移除失败')
  } finally {
    busy.value = false
  }
}

async function startGame() {
  busy.value = true
  try {
    const state = await startMahjongGame(roomId.value)
    applyState(state)
  } catch (error) {
    feedback.error(error?.message || '开局失败')
  } finally {
    busy.value = false
  }
}

async function leave() {
  busy.value = true
  try {
    await leaveMahjongRoom(roomId.value)
    backHall()
  } catch (error) {
    feedback.error(error?.message || '退出失败')
  } finally {
    busy.value = false
  }
}

async function leaveGame() {
  if (!window.confirm('对局中退出将导致整桌流局（不计战绩），确定？')) return
  await leave()
}

async function cancel() {
  busy.value = true
  try {
    await cancelMahjongRoom(roomId.value)
    backHall()
  } catch (error) {
    feedback.error(error?.message || '解散失败')
  } finally {
    busy.value = false
  }
}

async function onInvited(picked) {
  inviteVisible.value = false
  const list = Array.isArray(picked) ? picked : [picked]
  for (const user of list) {
    try {
      await inviteMahjong(roomId.value, user.userId)
    } catch (error) {
      feedback.error(error?.message || '邀请失败')
      break
    }
  }
  loadRoom(true)
}

async function rematch() {
  busy.value = true
  try {
    const result = await rematchMahjong(roomId.value)
    if (result?.newRoomId) {
      overVisible.value = false
      router.replace(`/game/mahjong/room/${result.newRoomId}`)
    } else {
      feedback.success('已确认，等待其他玩家…')
      loadRoom(true)
    }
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
    const id = roomId.value
    const message = await sendMahjongRoomMessage(id, normalized)
    if (id !== roomId.value) return
    if (message && !chatMessages.value.some((item) => item.id === message.id)) {
      chatMessages.value.push(message)
      nextTick(scrollChat)
    }
    if (clearDraft && chatInput.value.trim() === normalized) chatInput.value = ''
  } catch (error) {
    feedback.error(error?.message || '发送失败')
  } finally {
    sendingChat.value = false
  }
}

function sendChat() {
  return submitChat(chatInput.value, true)
}

function sendQuickMessage(content) {
  return submitChat(content, false)
}

function backHall() {
  router.replace('/game/mahjong')
}

// ==================== 帧监听与生命周期 ====================

function onFrame(type, data) {
  if (type === 'ready') {
    if (room.value) loadRoom(true)
    return
  }
  if (!data || String(data.roomId) !== String(roomId.value)) return
  if (type === 'mahjong.state') {
    lastFrameAt.value = Date.now()
    applyState(data)
    return
  }
  if (type === 'mahjong.over') {
    overVisible.value = true
    loadRoom()
    return
  }
  if (type === 'mahjong.room.event') {
    loadRoom(true)
    return
  }
  if (type === 'mahjong.rematch.offered') {
    loadRoom(true)
    return
  }
  if (type === 'mahjong.rematch.started' && data.newRoomId) {
    overVisible.value = false
    router.replace(`/game/mahjong/room/${data.newRoomId}`)
    return
  }
  if (type === 'room.message') {
    if (!chatMessages.value.some((item) => item.id === data.id)) {
      chatMessages.value.push(data)
      if ((!chatOpen.value || showLogs.value) && !isMyMessage(data)) unread.value++
      nextTick(scrollChat)
    }
  }
}

watch([chatOpen, showLogs], ([open, logs]) => {
  if (!open) return
  if (!logs) unread.value = 0
  nextTick(logs ? scrollLogs : scrollChat)
})

watch(() => game.lastMoveError, (error) => {
  if (error && String(error.roomId) === String(roomId.value)) {
    resetAction()
    feedback.error(error.message || '操作失败')
    loadRoom()
  }
})

// 再来一局经 router.replace 跳到新房间：同一路由组件被复用、onMounted 不会再跑
watch(roomId, (next, prev) => {
  if (!next || next === prev) return
  room.value = null
  roomError.value = ''
  chatMessages.value = []
  chatInput.value = ''
  unread.value = 0
  logsOpen.value = false
  selectedTile.value = null
  selectedIndex.value = null
  loadRoom().then(loadChat)
})

onMounted(async () => {
  loading.value = true
  await loadRoom()
  loadChat()
  if (mySeatNo.value >= 0) loadQuickMessages()
  loading.value = false
  removeFrameListener = game.addFrameListener(onFrame)
  tickTimer = window.setInterval(() => { nowTick.value = Date.now() }, 250)
  // 自愈兜底：快照帧 3.5s 未到自动轮询
  syncTimer = window.setInterval(() => {
    if (document.visibilityState !== 'visible') return
    if (!room.value || room.value.status !== 'PLAYING') return
    if (Date.now() - lastPollAt < 3000) return
    if (Date.now() - lastFrameAt.value > 3500) {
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
  window.clearInterval(tickTimer)
  window.clearInterval(syncTimer)
  document.removeEventListener('visibilitychange', onVisibility)
})
</script>

<style scoped>
.mahjong-room { display:flex;flex:1;flex-direction:column;min-width:0;padding:12px 16px 24px; }
.mahjong-room button:disabled { opacity:.55;cursor:not-allowed; }
.mahjong-room__head { display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:10px; }
.mahjong-room__back { display:inline-flex;min-height:32px;padding:0 10px;align-items:center;gap:5px;color:var(--screen-text-secondary);background:transparent;border:1px solid var(--screen-border-color);border-radius:8px;font-size:11px;cursor:pointer; }
.mahjong-room__head-info { display:flex;min-width:0;flex-direction:column;gap:2px; }
.mahjong-room__head-info h1 { margin:0;color:var(--screen-text-primary);font-family:var(--screen-font-serif);font-size:18px; }
.mahjong-room__head-meta { display:flex;flex-wrap:wrap;gap:8px;color:var(--screen-text-secondary);font-size:10px; }
.mahjong-room__head-acts { display:flex;flex-wrap:wrap;justify-content:flex-end;gap:6px; }
.mahjong-room__head-acts button { min-height:32px;padding:0 11px;color:var(--screen-text-secondary);background:var(--screen-bg-card);border:1px solid var(--screen-border-color);border-radius:8px;font-size:11px;cursor:pointer; }
.mahjong-room__head-acts button.is-primary { color:var(--screen-text-on-primary);background:var(--screen-color-cinnabar);border-color:transparent;font-weight:700; }
.mahjong-room__head-acts button.is-active { color:var(--screen-color-cinnabar);border-color:var(--screen-color-cinnabar); }
.mahjong-room__hint { padding:40px 0;color:var(--screen-text-placeholder);font-size:13px;text-align:center; }
.mahjong-room__hint-line { margin:6px 0 0;color:var(--screen-text-placeholder);font-size:11px;line-height:1.6; }

.mahjong-room__body { display:grid;grid-template-columns:minmax(0,1fr);gap:14px;align-items:stretch; }
.mahjong-room__body.has-chat { grid-template-columns:minmax(0,1fr) clamp(310px,22vw,370px); }
.mahjong-room__waiting-table { display:flex;min-width:0;flex-direction:column;gap:10px;padding:14px;background:color-mix(in srgb,var(--screen-color-jade-soft,var(--screen-bg-soft)) 35%,var(--screen-bg-card));border:1px solid var(--screen-border-hairline);border-radius:15px;box-shadow:var(--screen-shadow-card); }
.mahjong-room__wall { flex:none;white-space:nowrap;display:inline-flex;align-items:baseline;gap:5px; }
.mahjong-room__wall i { color:var(--screen-text-secondary);font-size:10px;font-style:normal; }
.mahjong-room__wall b { color:var(--screen-color-cinnabar);font-family:var(--screen-font-serif);font-size:20px; }
.mahjong-room__wall small { color:var(--screen-text-placeholder);font-size:10px; }
.mahjong-room__rule { overflow:hidden;color:var(--screen-text-secondary);font-size:10px;text-overflow:ellipsis;white-space:nowrap; }

/* 等待期 */
.mahjong-room__waiting { display:flex;flex-direction:column;gap:12px; }
.mahjong-room__seats-grid { display:grid;grid-template-columns:repeat(2,minmax(0,1fr));gap:10px; }
.mahjong-room__seatcard { display:flex;align-items:center;gap:10px;padding:12px;background:var(--screen-bg-card);border:1px solid var(--screen-border-hairline);border-radius:12px; }
.mahjong-room__seatcard.is-me { border-color:var(--screen-color-cinnabar); }
.mahjong-room__seatcard.is-empty { align-items:center;min-height:70px;border-style:dashed;color:var(--screen-text-placeholder);cursor:pointer; }
.mahjong-room__slot-plus { display:grid;width:44px;height:44px;place-items:center;color:var(--screen-color-cinnabar);background:var(--screen-color-cinnabar-soft);border-radius:50%;font-size:22px;font-weight:700; }
.mahjong-room__seatcard-copy { display:flex;min-width:0;flex:1;flex-direction:column;gap:3px; }
.mahjong-room__seatcard-copy strong { display:flex;align-items:center;gap:5px;color:var(--screen-text-primary);font-size:12.5px; }
.mahjong-room__seatcard-copy small { color:var(--screen-text-secondary);font-size:10.5px; }
.mahjong-room__seatcard-act { min-height:30px;padding:0 10px;color:var(--screen-text-secondary);background:transparent;border:1px solid var(--screen-border-color);border-radius:7px;font-size:10px;cursor:pointer; }
.mahjong-room__crown,.mahjong-room__bot { padding:1px 5px;color:var(--screen-color-cinnabar);background:var(--screen-color-cinnabar-soft);border-radius:4px;font-size:9px;font-style:normal; }
.mahjong-room__bot { color:var(--screen-color-indigo);background:var(--screen-color-indigo-soft); }
.mahjong-room__rulecard { padding:12px 14px;background:var(--screen-bg-card);border:1px solid var(--screen-border-hairline);border-radius:12px; }
.mahjong-room__rulecard summary { color:var(--screen-text-primary);font-size:14px;font-weight:600;line-height:1.75;cursor:pointer; }
.mahjong-room__rulecard ul { margin:6px 0 0;padding-left:18px;color:var(--screen-text-secondary);font-size:13px;line-height:1.75; }

.mahjong-room__chat { display:flex;min-width:0;min-height:0;flex-direction:column;margin:0;padding:0;color:inherit;font:inherit;background:var(--screen-bg-card);border:1px solid var(--screen-border-base);border-radius:12px;box-shadow:var(--screen-shadow-card);overflow:hidden; }
.mahjong-room__chat-head { display:flex;align-items:center;gap:10px;padding:10px 12px;background:var(--screen-bg-soft,#f4efe4);border-bottom:1px solid var(--screen-border-light); }
.mahjong-room__chat-list { flex:1;min-height:0;padding:12px 13px;overflow-y:auto; }
.mahjong-room__chat-empty { margin:0;color:var(--screen-text-placeholder);font-size:12.5px;text-align:center; }
/* 聊天气泡：头像+昵称+气泡，自己的整行镜像（头像在右、气泡朱红右对齐）——同五子棋对局频道 */
.mahjong-room__chat-item { display:flex;align-items:flex-start;gap:9px;margin-bottom:11px; }
.mahjong-room__chat-item.is-mine { flex-direction:row-reverse; }
.mahjong-room__chat-item.is-mine .mahjong-room__chat-main { align-items:flex-end; }
.mahjong-room__chat-item.is-mine .mahjong-room__chat-main small { text-align:right; }
.mahjong-room__chat-avatar { align-self:flex-start;margin-top:19px; }
.mahjong-room__chat-main { display:flex;max-width:calc(100% - 42px);flex:0 1 auto;flex-direction:column;gap:3px;min-width:0; }
.mahjong-room__chat-form { display:flex;align-items:stretch;gap:8px;padding:10px 11px;background:var(--screen-bg-soft);border-top:1px solid var(--screen-border-hairline); }

/* 终局弹层 */
.mahjong-room__mask { grid-template-columns:minmax(0,1fr);position:fixed;inset:0;z-index:9060;display:grid;padding:18px;place-items:center;background:rgba(26,26,26,.5); }
.mahjong-room__over-close {
  position: absolute; top: 8px; right: 8px; cursor: pointer; color: var(--screen-text-secondary);
  border: none; border-radius: 50%; background: var(--screen-bg-soft); width: 32px; height: 32px; font: 22px/1 sans-serif;
}
.mahjong-room__over { position:relative;display:flex;width:min(760px,100%);min-width:0;max-height:calc(100dvh - 36px);padding:22px;overflow:auto;flex-direction:column;gap:12px;background-color:var(--screen-bg-card);background-image:var(--screen-paper-noise);border:1px solid var(--screen-border-hairline);border-radius:16px;box-shadow:var(--screen-shadow-elevated); }
.mahjong-room__over-title { color:var(--screen-text-primary);font-family:var(--screen-font-serif);font-size:20px; }
.mahjong-room__over-title.is-win { color:var(--screen-color-cinnabar); }
.mahjong-room__over-sub { margin:0;color:var(--screen-text-secondary);font-size:12px; }
.mahjong-room__over-fans { display:flex;flex-wrap:wrap;gap:6px;color:var(--screen-text-secondary);font-size:11.5px; }
.mahjong-room__over-fans span { padding:3px 8px;background:var(--screen-bg-soft);border-radius:7px; }
.mahjong-room__over-fans b { color:var(--screen-color-cinnabar); }
.mahjong-room__over-seats { display:flex;flex-direction:column;gap:8px; }
.mahjong-room__over-seat { display:grid;grid-template-columns:135px minmax(0,1fr) 46px;align-items:center;gap:10px;padding:8px 10px;background:var(--screen-bg-soft);border:1px solid var(--screen-border-hairline);border-radius:10px; }
.mahjong-room__over-seat.is-win { border-color:var(--screen-color-cinnabar); }
.mahjong-room__over-user { display:flex;align-items:center;gap:7px;min-width:0; }
.mahjong-room__over-user strong { display:flex;align-items:center;gap:4px;overflow:hidden;color:var(--screen-text-primary);font-size:11.5px;text-overflow:ellipsis;white-space:nowrap; }
.mahjong-room__over-user i { color:var(--screen-text-placeholder);font-size:9px;font-style:normal; }
.mahjong-room__over-seat > .mjt { --mjt-w: min(32px,calc((100vw - 332px)/14)); }
.mahjong-room__over-melds > span { display:flex; align-items:center; gap:4px; }
.mahjong-room__over-delta { grid-row:1; grid-column:3; justify-self:end; }
.mahjong-room__over-melds { display:flex; grid-column:2;flex-wrap:wrap;gap:8px;color:var(--screen-text-placeholder);font-size:9px; }
.mahjong-room__over-delta { color:var(--screen-text-secondary);font-family:var(--screen-font-serif);font-size:18px;font-style:normal;font-weight:800; }
.mahjong-room__over-delta small { display:block;color:var(--screen-text-placeholder);font-family:inherit;font-size:10px;font-weight:400;text-align:right; }
.mahjong-room__over-delta.is-plus { color:var(--screen-color-cinnabar); }
.mahjong-room__over-delta.is-minus { color:var(--screen-text-secondary); }
.mahjong-room__over-acts { display:flex;justify-content:flex-end;gap:8px; }
.mahjong-room__over-acts button { min-height:38px;padding:0 17px;color:var(--screen-text-secondary);background:transparent;border:1px solid var(--screen-border-color);border-radius:9px;font-size:12px;cursor:pointer; }
.mahjong-room__over-acts button.is-primary { color:var(--screen-text-on-primary);background:var(--screen-color-cinnabar);border-color:transparent;font-weight:700; }

@media (max-width:760px) {
  .mahjong-room__over { padding:14px; }
  .mahjong-room__over-melds { grid-column:1/-1; }
  .mahjong-room__over-seat > .mjt { --mjt-w: min(31px,calc((100vw - 118px)/14)); }
  .mahjong-room__over-seat { gap:6px; }
  .mahjong-room__over-title { padding-right: 32px; }
  .mahjong-room.is-playing .mahjong-room__head { display:grid;grid-template-columns:auto minmax(0,1fr) auto;gap:6px; }
  .mahjong-room.is-playing .mahjong-room__head h1 { font-size:15px; }
  .mahjong-room.is-playing .mahjong-room__head-meta span:not(:first-child) { display:none; }
  .mahjong-room.is-playing .mahjong-room__head-meta { overflow-wrap:anywhere; }
  .mahjong-room.is-playing .mahjong-room__head-acts button { padding:0 6px; }
  .mahjong-room__seats-grid { grid-template-columns:1fr; }
  .mahjong-room__head-acts button { min-height:44px;min-width:44px; }
  .mahjong-room__over-seat { grid-template-columns:minmax(0,1fr) auto; }
  .mahjong-room__over-delta { grid-column:2;grid-row:1; }
  .mahjong-room__over-seat :deep(.mjt) { grid-column:1/-1; }
  .mahjong-room__head { flex-wrap:wrap; }
  .mahjong-room__head-acts { justify-content:flex-start; }
}
/* 对局区按容器尺寸缩放。关闭聊天、切换横竖屏时，保持手牌在一行。 */
.mahjong-room__status {
  flex: 1; margin: 0; min-height: 38px; border: none; border-radius: 8px;
}
.mahjong-room__chat { position: relative; height: 0; min-height: 100%; }
.mahjong-room__chat-head > button {
  background: transparent; border: none; padding: 6px 0; font-size: 14px; white-space: nowrap;
  color: var(--screen-text-secondary); cursor: pointer; border-bottom: 2px solid transparent;
}
.mahjong-room__chat-head > button[aria-pressed=true] {
  color: var(--screen-text-primary); font-weight: 700; border-color: var(--screen-color-cinnabar);
}
.mahjong-room__chat-head :deep(.quick-message-picker) { margin-left: auto; }
.mahjong-room__chat-main { overflow-wrap: anywhere; }
.mahjong-room__chat-empty { margin-top: 24px; }
.mahjong-room__log-list { overflow-y: auto; padding: 0 14px; color: var(--screen-text-secondary); font-size: 13px; }
.mahjong-room__log-list p { margin: 0; padding: 10px 0; border-bottom: 1px solid var(--screen-border-light); }
.mahjong-room__table {
  container-type: size;
  position: relative;
  height: max(510px, calc(100dvh - 152px));
  min-width: 0;
  overflow: hidden;
  border: 4px solid #153834;
  border-radius: 20px;
  color: #fffceb;
  background:
    radial-gradient(ellipse at 49% 39%, #157966fa 0%, #0b5e51fa 39%, #07463deb 73%, #032d2be0),
    var(--stage-art) center / cover,
    #075852;
  box-shadow: inset 0 0 0 2px #ccad70, inset 0 0 0 7px #124c44, inset 0 0 40px #001e1dcc, 0 4px 12px #042f3029;
}
.mahjong-room__table::before, .mahjong-room__table::after {
  content: ""; position: absolute; pointer-events: none;
}
.mahjong-room__table::before {
  inset: 7px;
  background: url('./mahjong-bamboo.svg') left top / 33% auto no-repeat,
    url('./mahjong-bamboo.svg') right top / 33% auto no-repeat;
  opacity: .14;
}
.mahjong-room__table::after {
  inset: 11px; border: 1px solid #eece863d; border-radius: 8px;
  background: repeating-linear-gradient(115deg,#fff1 0 .6px, transparent .6px 3px);
  opacity: .45;
}
.felt {
  --gold: #ffdf93;
  --hand: min(6.38cqw,10cqh,98px);
  --edge: max(20px,2.4cqw);
  display: flex; position: relative; z-index: 1; flex-direction: column; height: 100%;
}
.felt__field { flex: 1; position: relative; container-type: size; }
.felt__field::before {
  content: ""; position: absolute; left: 50%; top: 54%; transform: translate(-50%,-50%);
  width: min(62cqw,68cqh); aspect-ratio: 1; border-radius: 50%;
  border: 1px solid #b2e8cb2e;
  box-shadow: 0 0 0 8px #9eeec20b, 0 0 0 9px #b2e8cb21, inset 0 0 0 12px #9eeec20a;
  background: radial-gradient(circle, #0038352b 40%, transparent 41%);
}
.felt .mahjong-room__wall,.mahjong-room__last {
  position:absolute; top: max(20px,5cqh); color: #e2f5df; gap: 8px;
}
.felt .mahjong-room__wall { left: var(--edge); }
.felt .mahjong-room__wall b { font: 800 clamp(24px,3cqw,38px)/1 Georgia,serif; color: var(--gold); }
.felt .mahjong-room__wall :is(i,small) { color: inherit; font-size: clamp(12px,1.2cqw,16px); }
.mahjong-room__last { right: var(--edge); display: flex; align-items: center; text-align: right; font-size: 13px; }
.mahjong-room__last span { max-width: 13cqw; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.mahjong-room__last small { display: block; font-size: 12px; color: var(--gold); }
.mahjong-room__last .mjt { --mjt-w: clamp(25px,7cqh,46px); }

.compass {
  --dial: min(23cqh,18cqw,156px);
  width: var(--dial); height: var(--dial);
  position: absolute; top: 54%; left: 50%; transform: translate(-50%,-50%);
  display: grid; place-items: center; font-size: calc(var(--dial) * .17);
  font-family: KaiTi, STKaiti, serif; font-weight: 900;
  background: linear-gradient(148deg,#205359,#072d31 60%,#123e3d);
  border: 2px solid #e8c177; border-radius: 18%;
  box-shadow: 0 3px 0 2px #153431,0 8px 12px #012e2a8c,inset 0 0 0 3px #001e24,inset 0 0 0 4px #88cbba61;
}
.compass b {
  display: grid; place-items: center; width: 50%; height: 50%; border-radius: 50%;
  font: 800 calc(var(--dial) * .28)/1 Georgia, serif; color: var(--gold);
  background: #082528; box-shadow: inset 0 1px 5px #0009, 0 0 0 1px #c0a164;
}
.compass.is-urgent b { color: #ff896e; }
.compass__wind {
  display: grid; place-items: center; position: absolute; height: 23%; width: 42%;
  color: #b1d9cb; line-height: 1; border-radius: 20%; transform-origin: 50% 210%;
  top: 2%;
}
.compass__wind.south { transform: rotate(180deg); }
.compass__wind.east { transform: rotate(90deg); }
.compass__wind.west { transform: rotate(-90deg); }
.compass__wind.south span { transform: rotate(180deg); }
.compass__wind.east span { transform: rotate(-90deg); }
.compass__wind.west span { transform: rotate(90deg); }
.compass__wind.is-lit {
  color: #613510; background: linear-gradient(#fff9ae,#ffbc43);
  box-shadow: 0 0 10px #ffb93aab;
}
.player__badge {
  position: absolute; display: flex; gap: 7px; align-items: center; font-size: 14px;
  text-shadow: 0 1px 3px #013830; line-height: 1.4;
}
.player__badge strong,.player__badge small { display: block; max-width: 12cqw; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.player__badge small { color: #d0ece3; font-size: 12px; }
.player__badge :is(.player__seal,.player__bot-avatar,.is-clickable) {
  display: grid; place-items: center; border-radius: 50%; border: 2px solid #ebcb89;
  box-shadow: 0 2px 6px #00262288;
}
.player__seal {
  width: clamp(36px,4cqw,54px); aspect-ratio: 1; color: #fff0bd;
  background: radial-gradient(at 40% 0%,#378077,#0b3e38 70%); font: 900 clamp(21px,2.7cqw,34px)/1 KaiTi,serif;
}
.player.is-turn .player__badge :is(.player__seal,.player__bot-avatar,.is-clickable) {
  border-color: #fffab0; box-shadow: 0 0 0 3px #edaa36,0 0 20px #ffbd57;
}
.player.is-turn strong { color: var(--gold); }
.player__dealer {
  position: absolute; top:-5px; left:-8px; padding: 1px 4px; color: #fff5c3;
  background: #b73322; border: 1px solid #ffdc86; border-radius: 6px; font: 700 12px/1.4 serif;
}
.north .player__badge { left: 50%; top: 4cqh; transform: translateX(-50%); }
.south .player__badge { left: var(--edge); bottom: 0; }
:is(.east,.west) .player__badge { top: 54%; transform: translateY(-50%); flex-direction: column; text-align: center; }
.west .player__badge { left: var(--edge); }
.east .player__badge { right: var(--edge); }
.player__rack,.player__discards { position: absolute; display: flex; align-items: center; gap: 6px; }
.player__rack .mjt, .player__hand .mjt { flex-wrap: nowrap; }
.player__rack .mjt {
  --mjt-w: min(3.5cqw,4.9cqh,48px); --mjt-h: calc(var(--mjt-w) * 1.23);
  --mjt-gap: 1px;
}
.player__rack .player__meld { --mjt-w: min(2.9cqw,3.7cqh); }
.player__rack .mjt--back { --depth: calc(var(--mjt-w) * .32); }
.north .player__rack { left: 50%; top: max(10cqh,62px); transform: translateX(-50%); }
:is(.west,.east) .player__rack { top: 54%; }
.west .player__rack { left: 18%; transform: translate(-50%,-50%) rotate(90deg); }
.east .player__rack { left: 82%; transform: translate(-50%,-50%) rotate(-90deg); }
.player__discards { left: 50%; top: 54%; }
.mahjong-room__river.mjt {
  --mjt-w: min(calc(18cqh / var(--rows)),calc(15cqw / var(--rows)),4.9cqh,4.1cqw,43px);
  --mjt-h: calc(var(--mjt-w) * 1.27);
  --mjt-gap: 1px;
  display: grid; grid-template-columns: repeat(6,var(--mjt-w));
}
.south .player__discards { top: calc(54% + min(13.5cqh,11cqw,94px)); transform: translateX(-50%); }
.north .player__discards { top: calc(54% - min(13.5cqh,11cqw,94px)); transform: translate(-50%,-100%) rotate(180deg); }
.west .player__discards { transform: translate(-50%,-50%) rotate(90deg) translateY(50%); left: calc(50% - min(16cqh,13.5cqw,141px)); }
.east .player__discards { transform: translate(-50%,-50%) rotate(-90deg) translateY(50%); left: calc(50% + min(16cqh,13.5cqw,141px)); }

.mahjong-room__mine { padding: 0 10px 19px; display: grid; justify-items: center; gap: 8px; }
.mahjong-room__controls, .mahjong-room__acts, .player__hand, .mahjong-room__ting, .mahjong-room__ting-chip {
  display: flex; justify-content: center; align-items: center; gap: 8px; min-width: 0;
}
.mahjong-room__controls { flex-wrap: wrap; min-height: 46px; margin-bottom: calc(var(--hand) * .19); max-width: 100%; }
.mahjong-room__acts { flex-wrap: wrap; }
.mahjong-room__controls button {
  display: inline-flex; justify-content: center; gap: 6px; align-items: center; font-family: inherit;
  padding: 3px 18px; min-height: 43px; font-size: 18px; font-weight: 800;
  background: linear-gradient(#faf8e7,#d6e5db); border-radius: 22px; border: 1px solid #fff7bf;
  color: #154842; box-shadow: inset 0 -2px 0 #54270933, 0 3px 0 #09252050, 0 4px 8px #032a294d;
  cursor: pointer;
}
.mahjong-room__controls button:is(.is-play,.is-skill) { background: linear-gradient(#ffeb99,#ffaf36); color: #653112; }
.mahjong-room__controls button.is-play { min-width: 128px; }
.mahjong-room__controls button.is-hu { color: white; background: linear-gradient(#b54129,#942418); }
.mahjong-room__controls button:disabled { opacity: .75; filter: saturate(.65); }
.mahjong-room__controls button:enabled:hover { filter: brightness(1.12); }
.mahjong-room__controls button:enabled:active { transform: translateY(2px); }
.mahjong-room__phase-line { margin: 0 10px; font-size: 14px; color: #e0f4e7; }
.mahjong-room__ting { max-width: 55cqw; overflow-x:auto; justify-content:flex-start; }
.mahjong-room__ting-chip { flex:none; padding:4px 6px; background:#00342f99; border-radius:6px; font-size:12px; }
.mahjong-room__ting-chip.is-on { order: -1; background: #975719; }
.mahjong-room__ting .mjt { flex-wrap: nowrap; }
.player__hand { gap: .7cqw; }
.player__hand .mjt { --mjt-gap: min(.22cqw,3px); --mjt-w: var(--hand); }
.player__hand .player__meld { --mjt-w: calc(var(--hand) * .65); }
.felt .mahjong-room__rule {
  white-space: normal; text-align: center; color: #c2e5d8; margin: 0; line-height: 1.45; font-size: 12px;
}
@container (max-width: 740px) {
  .felt { --edge: 16px; }
  .player__badge { font-size: 12px; gap: 4px; }
  .player__badge small { font-size: 10px; }
  .player__badge strong,.player__badge small { max-width: 15cqw; }
  .player__badge :is(.player__seal,.player__bot-avatar,.is-clickable) { width: 32px !important; height: 32px !important; }
  .north .player__badge { top: 18px; }
  .north .player__rack { top: 58px; }
  :is(.west,.east) .player__badge { top: 21%; }
  .west .player__rack { left: 12%; }
  .east .player__rack { left: 88%; }
  .player__rack .mjt { --mjt-w: min(4.3cqw,4.1cqh); }
  .felt .mahjong-room__wall,.mahjong-room__last { gap: 4px; top: 20px; font-size: 11px; }
  .mahjong-room__controls button { font-size: 15px; padding: 2px 12px; min-height: 38px; }
  .mahjong-room__controls button.is-play { min-width: 100px; }
  .mahjong-room__phase-line { font-size: 12px; margin: 0; }
  .mahjong-room__mine { padding-inline: 5px; }
  .felt .mahjong-room__rule { font-size: 10px; padding: 0 8px; }
}
@container (max-width: 540px) {

  .felt .mahjong-room__wall small { display: none; }
  .mahjong-room__last .mjt { --mjt-w: 23px; }
  .felt .mahjong-room__wall, .mahjong-room__last { top: 14px; }
  .mahjong-room__last small { font-size: 10px; }
  .mahjong-room__last span { max-width: 16cqw; }
  .felt .mahjong-room__wall { width: auto; }
  .player__badge strong,.player__badge small { max-width: max(61px,18cqw); }
  .north .player__badge strong,.south .player__badge strong { max-width: 24cqw; }
  :is(.west,.east) .player__badge { top: max(22%,72px); }
  :is(.west,.east) .player__rack { top: 61%; }
  .player__rack .mjt { --mjt-w: min(4cqw,3.2cqh); }
  .player__rack .player__meld { --mjt-w: min(2.9cqw,2.65cqh); }
  .player__rack { gap: 2px; }
  .player__badge { gap: 2px; }
  .player__badge strong,.player__badge small { font-size: 10px; line-height: 1.25; }
  .west .player__rack { left: 10%; }
  .east .player__rack { left: 90%; }
  .north .player__rack { top: max(54px,14%); }
  .north .player__discards { top: 44%; }
  .south .player__discards { top: 66%; }
  .mahjong-room__river.mjt { --mjt-w: min(calc(15cqw / var(--rows)),4.7cqw,calc((26cqh - 30px) / var(--rows) / 1.3)); }
  .west .player__discards { left: 34%; }
  .east .player__discards { left: 66%; }
  .mahjong-room__controls button { padding: 2px 10px; }
  .mahjong-room__acts,.mahjong-room__controls { gap: 5px; }
  .mahjong-room__acts .mjt { --mjt-w: 16px; }
  .mahjong-room__mine { padding-bottom: 15px; }
  .mahjong-room__ting .mjt { --mjt-w: 17px; }
}
@media (max-width: 1080px) {

  .mahjong-room__chat-head { padding: 6px 8px; gap: 7px; flex-wrap: wrap; }
  .mahjong-room__chat-head > button { font-size: 13px; }
}
@media (max-width: 760px) {
  .mahjong-room { padding: 6px 4px 12px; }
  .mahjong-room__head { padding: 0 4px; margin-bottom: 6px; }
  .mahjong-room__waiting-table { padding: 8px; }
  .mahjong-room__status { grid-row: 2; grid-column: 1/-1; flex-basis: 100%; padding: 2px 8px; min-height: 28px; }
  .mahjong-room__status :deep(.room-status__action) { font-size: 13px; }
  .mahjong-room__status :deep(.room-status__connection) { font-size: 11px; }
  .mahjong-room__table { height: clamp(400px,calc(100dvh - 162px),740px); }
}
/* 矮屏将对家头像与手牌并排，余下高度留给四方牌河。 */
@container (min-width: 541px) and (max-height: 820px) {
  .north .player__badge { left: 25%; top: 10%; transform: translate(-50%,-50%); }
  .north .player__rack { top: 10%; transform: translate(-50%,-50%); }
  .north .player__badge strong,.north .player__badge small { max-width: 9cqw; }
  .north .player__rack .mjt { --mjt-w: min(2.5cqw,4.9cqh); }
  .north .player__rack .player__meld { --mjt-w: min(2cqw,3.7cqh); }
}
@container (min-width: 541px) and (max-width: 740px) {
  .north .player__badge { left: 25%; }
  .felt .mahjong-room__wall small { display: none; }
  .player__rack .mjt { --mjt-w: min(3.5cqw,3.5cqh); }
  .player__rack .player__meld { --mjt-w: min(2.6cqw,2.6cqh); }
  :is(.west,.east) .player__rack { top: 60%; }
  .mahjong-room__river.mjt { --mjt-w: min(calc(16cqh / var(--rows)),calc(13.5cqw / var(--rows)),4.6cqh,3.9cqw); }
}
@media (max-width:360px) {
  .mahjong-room.is-playing .mahjong-room__head-meta { white-space: nowrap; overflow: hidden; }
  .mahjong-room.is-playing .mahjong-room__head-meta span { text-overflow: ellipsis; overflow: hidden; }
  .mahjong-room__head-acts { gap: 2px; }
  .mahjong-room__phase-line { font-size: 11px; }
  .mahjong-room__controls button { padding: 2px 7px; }
}
@media (orientation:landscape) and (max-height: 550px) {
  .mahjong-room.is-playing { position: fixed; inset: 0; z-index: 120; padding: 3px; }
  .mahjong-room.is-playing .mahjong-room__head { display: flex; gap: 6px; flex-wrap: nowrap; margin-bottom: 3px; }
  .mahjong-room.is-playing .mahjong-room__head-meta { display: none; }
  .mahjong-room.is-playing .mahjong-room__head-acts button,.mahjong-room__back { min-height: 32px; }
  .mahjong-room__status { flex: 1; padding: 2px 8px; min-height: 32px; }
  .mahjong-room__table { height: calc(100dvh - 42px); }
  .mahjong-room__mine { gap: 2px; padding-bottom: 12px; }
  .mahjong-room__controls { min-height: 32px; }
  .mahjong-room__controls button { min-height: 32px; font-size: 14px; padding: 2px 10px; }
  .mahjong-room__controls .mjt { --mjt-w: 16px; }
  .felt .mahjong-room__rule { font-size: 10px; }
  .felt .mahjong-room__wall,.mahjong-room__last { top: 12px; }
  .player__badge { gap: 3px; }
  .player__badge :is(.player__seal,.player__bot-avatar,.is-clickable) { width: 28px !important; height: 28px !important; font-size: 18px; }
  .player__badge small,.player__badge strong { font-size: 10px; }
  .north .player__badge { top: 14%; }
  .mahjong-room__river.mjt { --mjt-w: min(calc(16cqh / var(--rows)),4.3cqh); }
  .mahjong-room__status :deep(.room-status__action) {
    overflow: hidden; text-overflow: ellipsis; white-space: nowrap; flex: 1;
  }
}
:global(body:has(.mahjong-room.is-playing) .floating-ai-orb) { display: none; }
</style>
