<template>
  <!-- 狼人杀房间页：等待入座 → 阶段横幅 + 座位圈 + 我的身份 + 行动面板 → 终局亮牌结算；
       状态以服务端脱敏快照为唯一事实（werewolf.state 帧 / REST 详情同构），规则判定全在服务端。 -->
  <section data-game="werewolf" class="screen-scope match-stage werewolf-room" :class="{ 'is-playing': isPlaying }">
    <header class="werewolf-room__head match-bar">
      <button type="button" class="werewolf-room__back" @click="backHall">
        <AppIcon name="arrow-left" :size="13" /> 大厅
      </button>
      <div class="werewolf-room__head-info">
        <h1>狼人杀 · {{ room?.roomNo }}</h1>
        <span v-if="room" class="werewolf-room__head-meta">
          <span>{{ room.ruleSummary }}</span>
          <GameRoomStatus v-if="statusText" :action="statusText"
            :connection="game.socketState" class="werewolf-room__status" />
        </span>
      </div>
      <div class="werewolf-room__head-acts match-tools">
        <template v-if="isWaiting && mySeatNo >= 0">
          <button v-if="isOwner" type="button" :disabled="busy || canStart" @click="addBot">加机器人</button>
          <button v-if="isOwner" type="button" :disabled="busy || canStart" @click="inviteVisible = true">邀请</button>
          <button v-if="isOwner" type="button" :disabled="busy" @click="cancel">解散</button>
          <button v-if="isOwner" type="button" class="is-primary" :disabled="busy || !canStart" @click="startGame">开始游戏</button>
          <button v-if="!isOwner" type="button" :class="{ 'is-primary': !myReady }" :disabled="busy" @click="toggleReady">{{ myReady ? '取消准备' : '准备' }}</button>
          <button v-if="!isOwner" type="button" :disabled="busy" @click="leave">退出</button>
        </template>
        <button v-if="room?.over" type="button" @click="overVisible = true">查看结算</button>
        <button v-if="isPlaying && mySeatNo >= 0" type="button" :disabled="busy" @click="leaveGame">认输退出</button>
        <button v-if="room" type="button" :aria-pressed="chatOpen" :class="{ 'is-active': chatOpen }"
          @click="chatOpen = !chatOpen">{{ mySeatNo >= 0 ? '聊天' : '战报' }}{{ unread ? `(${unread})` : '' }}</button>
      </div>
    </header>
    <div v-if="loading" class="werewolf-room__hint">狼人杀房间同步中…</div>
    <div v-else-if="roomError && !room" class="werewolf-room__hint" role="alert">
      {{ roomError }}
      <button class="werewolf-room__back" type="button" @click="loadRoom()">重试</button>
    </div>
    <template v-else-if="room">
      <div class="werewolf-room__body" :class="{ 'has-chat': chatOpen && !compact }">
        <div class="werewolf-room__table">
          <WaitingScene v-if="isWaiting" v-model:busy="busy" :room="room" :owner="isOwner && mySeatNo >= 0"
                        :capacity="rulePlayerCount" :add-bot="addWerewolfBot" :start="startWerewolfGame" @state="applyState" />
          <!-- 对局中：阶段横幅 -->
          <div v-if="isPlaying" :key="room.phase" class="wf-banner" :class="{ 'is-night': isNightPhase }">
            <YunduArt v-if="yundu" class="game-table-art" :scene="isNightPhase ? 'moon' : 'pavilion'" />
            <span class="wf-banner__day">{{ dayLabel }}</span>
            <span class="wf-banner__phase">{{ room.phaseName }}</span>
            <span v-if="countDown !== null" class="wf-banner__clock" :class="{ 'is-urgent': countDown <= 5 }">{{ countDown }}s</span>
            <span class="wf-banner__alive">存活 {{ room.aliveCount }} 人</span>
            <span v-if="room.phase === 'VOTE'" class="wf-banner__votes">已表态 {{ room.voteCommitted }}/{{ room.aliveCount }}</span>
          </div>

          <!-- 座位区：6~12 人网格 -->
          <div class="wf-seats" :class="{ 'is-picking': picking }">
            <button v-for="seat in seatViews" :key="seat.seatNo" type="button"
              class="wf-seat" :class="seatClass(seat)"
              :disabled="isWaiting && isOwner && seat.isBot ? busy : !canPick(seat.seatNo)"
              @click="isWaiting ? removeBot(seat.seatNo) : pickTarget(seat.seatNo)">
              <span class="wf-seat__no">{{ seat.seatNo + 1 }}号</span>
              <AppAvatar class="wf-seat__avatar" :name="seat.name" :src="seat.avatar" :size="40"
                @click.stop="openProfile(seat)" />
              <span class="wf-seat__name">{{ seat.name }}</span>
              <span class="wf-seat__tags">
                <i v-if="seat.seatNo === 0" class="wf-tag is-owner">房主</i>
                <i v-if="seat.isBot" class="wf-tag is-bot">{{ isWaiting && isOwner ? '移除 AI' : 'AI' }}</i>
                <i v-if="isWolfMate(seat)" class="wf-tag is-wolf">狼同伴</i>
                <i v-if="isSpeaking(seat.seatNo)" class="wf-tag is-speaking">发言中</i>
                <i v-if="seat.role" class="wf-tag is-role">{{ seat.roleLabel }}</i>
              </span>
              <span v-if="!seat.alive && isPlaying" class="wf-seat__dead">第{{ seat.deathDay }}天出局</span>
              <span v-else-if="!isWaiting && !seat.alive" class="wf-seat__dead">已出局</span>
            </button>
            <template v-if="isWaiting">
              <button v-for="slot in emptySlots" :key="`e${slot}`" type="button" class="wf-seat is-empty"
                      :disabled="busy || !isOwner" @click="inviteVisible = true">
                <span class="wf-seat__no" aria-hidden="true">{{ slot + 1 }}号</span>
                <span class="wf-slot-plus" aria-hidden="true">+</span>
                <span class="wf-seat__name">{{ isOwner ? '邀请好友' : '等待入座' }}</span>
              </button>
            </template>
          </div>

          <!-- 我的身份 + 行动面板 -->
          <div v-if="isPlaying && mySeatNo >= 0" class="wf-me">
            <div class="wf-role">
              <GamePortraits mine :size="35" />
              <span class="wf-role__badge" :class="`is-${(room.myRole || '').toLowerCase()}`">{{ myRoleLabel }}</span>
              <span class="wf-role__camp">{{ campLabel }}</span>
              <span v-if="myRoleText" class="wf-role__desc">{{ myRoleText }}</span>
            </div>
            <div class="wf-spec">
              <template v-if="isMyRole('WEREWOLF') && options.wolfMates?.length">
                <span>同伴：<b v-for="mate in options.wolfMates" :key="mate"><GamePortraits :seats="seatViews" :seat-no="mate" :size="22" /> {{ mate + 1 }}号</b></span>
              </template>
              <template v-if="isMyRole('SEER')">
                <span>查验：<template v-if="seerEntries.length"><b v-for="item in seerEntries" :key="item.seat"><GamePortraits :seats="seatViews" :seat-no="item.seat" :size="22" /> {{ item.seat + 1 }}号{{ item.wolf ? '狼' : '好' }}</b></template><i v-else>暂无</i></span>
              </template>
              <template v-if="isMyRole('WITCH')">
                <span>解药 <b :class="{ 'is-used': options.witchSaveUsed }">{{ options.witchSaveUsed ? '已用' : '可用' }}</b></span>
                <span>毒药 <b :class="{ 'is-used': options.witchPoisonUsed }">{{ options.witchPoisonUsed ? '已用' : '可用' }}</b></span>
              </template>
              <template v-if="isMyRole('GUARD') && options.guardBlockedSeat != null && options.guardBlockedSeat >= 0">
                <span>昨晚守了 <GamePortraits :seats="seatViews" :seat-no="options.guardBlockedSeat" :size="22" /> {{ options.guardBlockedSeat + 1 }}号,今晚不可重复</span>
              </template>
            </div>
            <div class="wf-acts">
              <p v-if="options.canAct" class="wf-acts__tip">{{ actionTip }}</p>
              <p v-else class="wf-acts__tip is-dim">{{ idleTip }}</p>
              <!-- 守卫 -->
              <template v-if="hasAction('GUARD')">
                <button type="button" class="is-primary" :disabled="acting || selectedTarget === null" @click="doAct('GUARD', selectedTarget)">守护<GamePortraits v-if="selectedTarget !== null" :seats="seatViews" :seat-no="selectedTarget" :size="22" />{{ targetLabel }}</button>
                <button type="button" :disabled="acting" @click="doAct('GUARD', null)">今晚空守</button>
              </template>
              <!-- 狼人 -->
              <template v-if="hasAction('WOLF_KILL')">
                <button type="button" class="is-danger" :disabled="acting || selectedTarget === null" @click="doAct('WOLF_KILL', selectedTarget)">袭击<GamePortraits v-if="selectedTarget !== null" :seats="seatViews" :seat-no="selectedTarget" :size="22" />{{ targetLabel }}</button>
                <button type="button" :disabled="acting" @click="doAct('WOLF_KILL', null)">今晚空刀</button>
              </template>
              <!-- 预言家 -->
              <template v-if="hasAction('SEER_CHECK')">
                <button type="button" class="is-primary" :disabled="acting || selectedTarget === null" @click="doAct('SEER_CHECK', selectedTarget)">查验<GamePortraits v-if="selectedTarget !== null" :seats="seatViews" :seat-no="selectedTarget" :size="22" />{{ targetLabel }}</button>
                <button type="button" :disabled="acting" @click="doAct('SEER_SKIP', null)">跳过</button>
              </template>
              <!-- 女巫 -->
              <template v-if="hasAction('WITCH_SAVE') || hasAction('WITCH_POISON') || hasAction('WITCH_SKIP')">
                <p v-if="options.witchKnownVictim != null" class="wf-acts__hint">今晚 {{ options.witchKnownVictim + 1 }}号 被袭击</p>
                <p v-else-if="room.phase === 'WITCH'" class="wf-acts__hint">今晚是空刀(无人被袭击)</p>
                <button v-if="hasAction('WITCH_SAVE')" type="button" class="is-primary" :disabled="acting" @click="doAct('WITCH_SAVE', null)">使用解药</button>
                <button v-if="hasAction('WITCH_POISON')" type="button" class="is-danger" :disabled="acting || selectedTarget === null" @click="doAct('WITCH_POISON', selectedTarget)">毒杀<GamePortraits v-if="selectedTarget !== null" :seats="seatViews" :seat-no="selectedTarget" :size="22" />{{ targetLabel }}</button>
                <button type="button" :disabled="acting" @click="doAct('WITCH_SKIP', null)">不用药</button>
              </template>
              <!-- 发言 -->
              <template v-if="hasAction('SPEECH_DONE')">
                <textarea v-model="speakText" class="wf-acts__text" rows="2" maxlength="200"
                  placeholder="公开发言（可留空直接过），Enter 提交" @keydown.enter="onSpeakEnter" />
                <div class="wf-acts__row">
                  <QuickMessagePicker :messages="quickMessages" :loading="quickMessagesLoading" @select="pickSpeech" />
                  <button type="button" class="is-primary" :disabled="acting" @click="doSpeech">发言完毕</button>
                </div>
              </template>
              <!-- 投票 -->
              <template v-if="hasAction('VOTE')">
                <button type="button" class="is-danger" :disabled="acting || selectedTarget === null" @click="doAct('VOTE', selectedTarget)">放逐<GamePortraits v-if="selectedTarget !== null" :seats="seatViews" :seat-no="selectedTarget" :size="22" />{{ targetLabel }}</button>
                <button type="button" :disabled="acting" @click="doAct('VOTE_ABSTAIN', null)">弃票</button>
              </template>
              <!-- 猎人 -->
              <template v-if="hasAction('HUNTER_SHOT')">
                <button type="button" class="is-danger" :disabled="acting || selectedTarget === null" @click="doAct('HUNTER_SHOT', selectedTarget)">开枪带走<GamePortraits v-if="selectedTarget !== null" :seats="seatViews" :seat-no="selectedTarget" :size="22" />{{ targetLabel }}</button>
                <button type="button" :disabled="acting" @click="doAct('HUNTER_SKIP', null)">放弃开枪</button>
              </template>
            </div>
            <!-- 狼频道（夜晚狼人私聊，瞬态不入公共聊天） -->
            <div v-if="hasAction('WOLF_CHAT')" class="wf-wolfchat">
              <div ref="wolfBoxRef" class="wf-wolfchat__list">
                <p v-for="chat in wolfChats" :key="chat.no" class="wf-wolfchat__item">
                  <GamePortraits :seats="seatViews" :seat-no="chat.seat" :size="23" /> <b>{{ wolfChatName(chat.seat) }}：</b>{{ chat.text }}
                </p>
                <p v-if="!wolfChats.length" class="wf-wolfchat__empty">与同伴密谋的发言只有狼人可见</p>
              </div>
              <div class="wf-wolfchat__row match-composer">
            <GamePortraits mine :size="25" />
                <input v-model="wolfChatText" maxlength="200" placeholder="狼频道发言（仅同伴可见）"
                  @keydown.enter="onWolfChatEnter" />
                <button type="button" :disabled="acting || !wolfChatText.trim()" @click="sendWolfChat">发送</button>
              </div>
            </div>
          </div>
          <div v-else-if="isPlaying && mySeatNo < 0" class="wf-me is-watch">
            <p class="wf-acts__tip is-dim">观战模式：身份保密，发言与投票结果公开可见</p>
          </div>
          <p class="werewolf-room__rule">{{ shortRule }}</p>
        </div>

        <!-- 聊天/战报侧栏（结构沿用牌桌页通用布局） -->
        <div v-if="compact && chatOpen" class="table-room__shade" @click="chatOpen = false"></div>
        <aside class="werewolf-room__side" aria-label="房间交流" :class="{ 'is-open': chatOpen, 'table-room__drawer': compact && chatOpen }" @keydown.esc="chatOpen = false">
          <div class="werewolf-room__side-tabs match-chat-head">
            <button v-if="mySeatNo >= 0" type="button" :class="{ 'is-on': !showLogs }" @click="logsOpen = false">聊天</button>
            <button type="button" :class="{ 'is-on': showLogs }" @click="logsOpen = true; unread = 0">战报</button>
            <button type="button" class="werewolf-room__side-close" aria-label="关闭侧栏" @click="chatOpen = false">×</button>
          </div>
          <div v-if="!showLogs" class="werewolf-room__chat" ref="chatBoxRef">
            <p v-if="!chatMessages.length" class="werewolf-room__chat-empty">还没有消息，说点什么吧</p>
            <div v-for="message in chatMessages" :key="message.id" class="werewolf-room__msg"
              :class="{ 'is-mine': isMyMessage(message) }">
              <AppAvatar class="werewolf-room__msg-avatar" :name="chatName(message)"
                :src="message.senderAvatar" :size="26" />
              <div class="werewolf-room__msg-body">
                <span class="werewolf-room__msg-name">{{ chatName(message) }}<i>{{ chatTime(message.createTime) }}</i></span>
                <p class="chat-bubble" :data-chat-side="isMyMessage(message) ? 'self' : undefined">{{ message.content }}</p>
              </div>
            </div>
          </div>
          <div v-else class="werewolf-room__chat" ref="logBoxRef">
            <p v-if="!room.logs?.length" class="werewolf-room__chat-empty">暂无战报</p>
            <p v-for="log in room.logs" :key="log.no" class="werewolf-room__log" :class="{ 'is-system': log.seat < 0 }">
              <GamePortraits v-if="log.seat >= 0" :seats="seatViews" :seat-no="log.seat" :size="23" />
              <i v-if="log.seat >= 0">{{ log.seat + 1 }}号</i>{{ log.text }}
            </p>
          </div>
          <div v-if="!showLogs && mySeatNo >= 0" class="werewolf-room__chat-input match-composer">
            <GamePortraits mine :size="25" />
            <QuickMessagePicker :messages="quickMessages" :loading="quickMessagesLoading" :disabled="sendingChat" @select="sendQuickMessage" />
            <input v-model="chatInput" maxlength="500" placeholder="说点什么…" @keydown.enter="onChatEnter" />
            <button type="button" :disabled="sendingChat || !chatInput.trim()" @click="sendChat">发送</button>
          </div>
        </aside>
      </div>

      <!-- 终局弹层 -->
      <Teleport to="body">
        <div v-if="overVisible && room.over" class="wf-over screen-scope" @click.self="overVisible = false">
          <div class="wf-over__card match-result" data-game="werewolf" role="dialog" aria-label="对局结果">
            <h2 class="match-result-title" :class="`is-${(room.over.winnerCamp || '').toLowerCase()}`">{{ room.over.winnerCampLabel }}获胜</h2>
            <p class="wf-over__reason">{{ room.over.reason }} · 共 {{ room.over.dayNo }} 天</p>
            <div class="wf-over__seats">
              <div v-for="entry in room.over.entries" :key="entry.seatNo" class="wf-over__seat"
                :class="{ 'is-winner': entry.winner, 'is-me': mySeatNo === entry.seatNo }">
                <span class="wf-over__no">{{ entry.seatNo + 1 }}号</span>
                <GamePortraits :player="seatViews.find(s => s.seatNo === entry.seatNo) || entry" :size="30" />
                <b>{{ entry.nickName }}<i v-if="entry.bot"> AI</i></b>
                <em>{{ ROLE_LABELS[entry.role] || entry.role }}</em>
                <span class="wf-over__state">{{ entry.alive ? '存活' : '出局' }} · {{ entry.winner ? '胜' : '负' }}</span>
              </div>
            </div>
            <div class="wf-over__acts match-result-acts">
              <button type="button" class="is-primary" :disabled="busy || rematchSent" @click="rematch">
                {{ rematchSent ? '已确认,等待其他玩家…' : '再来一局' }}
              </button>
              <button type="button" @click="backHall">回到大厅</button>
            </div>
          </div>
        </div>
      </Teleport>

      <OpponentPicker :visible="inviteVisible" game-name="狼人杀" multiple :max-count="emptySlots.length" submit-text="发送邀请"
        @close="inviteVisible = false" @picked="onInvited" />
    </template>
  </section>
</template>

<script setup>
import GamePortraits from '@/screen/features/game/GamePortraits.vue'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import { useYundu } from '@/screen/shared/theme/yundu'
import './match-stage.css'
import '@/screen/features/im/chat-appearance.css'
import { chatTime } from './chatTime'
import feedback from '@/utils/feedback'
import WaitingScene from './WaitingScene.vue'
import { useTurnAction } from './useTurnAction'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useMediaQuery } from '@vueuse/core'
import { useRoute, useRouter } from 'vue-router'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import GameRoomStatus from '@/screen/features/game/GameRoomStatus.vue'
import OpponentPicker from '@/screen/features/game/OpponentPicker.vue'
import QuickMessagePicker from '@/screen/features/game/QuickMessagePicker.vue'
import { useGameStore } from '@/screen/app/store/game'
import { useAuthStore } from '@/screen/app/store/auth'
import { useRemarkStore } from '@/screen/app/store/remark'
import { openProfileCard } from '@/screen/features/im/profileCard'
import { fetchGameQuickMessages } from '@/screen/entities/game/quickMessage'
import {
  acceptWerewolfInvite,
  addWerewolfBot,
  cancelWerewolfRoom,
  fetchWerewolfPendingInvites,
  fetchWerewolfRoom,
  fetchWerewolfRoomMessages,
  inviteWerewolf,
  leaveWerewolfRoom,
  readyWerewolfRoom,
  rematchWerewolf,
  removeWerewolfBot,
  sendWerewolfActionRest,
  sendWerewolfRoomMessage,
  startWerewolfGame
} from '@/screen/entities/game/werewolf'

const route = useRoute()
const yundu = useYundu()
const router = useRouter()
const game = useGameStore()
const auth = useAuthStore()
const remarks = useRemarkStore()

const roomId = computed(() => Number(route.params.roomId))
const myUserId = computed(() => auth.userInfo?.userId)

function nameOf(userId, fallback) {
  return remarks.displayNameOf(userId, fallback) || fallback
}

const ROLE_LABELS = { WEREWOLF: '狼人', SEER: '预言家', WITCH: '女巫', HUNTER: '猎人', GUARD: '守卫', VILLAGER: '平民' }
const ROLE_TEXTS = {
  WEREWOLF: '夜晚与同伴袭击一名玩家,白天隐藏身份,放逐好人或存活到人数追平即胜',
  SEER: '每晚可查验一名玩家的阵营,用信息带领好人放逐狼人',
  WITCH: '一瓶解药一瓶毒药,同一晚只能用其中一瓶,信息就是你的武器',
  HUNTER: '被袭击或被放逐时可开枪带走一名玩家,被毒杀无法开枪',
  GUARD: '每晚守护一名玩家免受袭击,不能连续两晚守护同一人',
  VILLAGER: '没有技能,但你的发言与投票就是好人的力量'
}
const NIGHT_PHASES = new Set(['GUARD', 'WOLF', 'SEER', 'WITCH'])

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
const wolfBoxRef = ref(null)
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

/** 目标选择（守卫/狼刀/查验/毒杀/投票/开枪共用；null=未选） */
const selectedTarget = ref(null)
const speakText = ref('')
const wolfChatText = ref('')

// ==================== 派生状态 ====================

const isWaiting = computed(() => room.value?.status === 'WAITING')
const isPlaying = computed(() => room.value?.status === 'PLAYING')
const isOwner = computed(() => room.value?.ownerId === myUserId.value
  || room.value?.seats?.some((seat) => seat.seatNo === 0 && seat.userId === myUserId.value))
const mySeatNo = computed(() => room.value?.mySeat ?? -1)
const mySeat = computed(() => room.value?.seats?.find((seat) => seat.seatNo === mySeatNo.value) || null)
const myReady = computed(() => mySeat.value?.ready === 1)
const seatCount = computed(() => room.value?.seats?.length || 0)
const rulePlayerCount = computed(() => room.value?.rule?.playerCount || room.value?.rule?.playerCount === 0 ? room.value.rule.playerCount : (room.value?.playerCount || 9))
const canStart = computed(() => seatCount.value === rulePlayerCount.value)
const emptySlots = computed(() => {
  const taken = new Set((room.value?.seats || []).map((seat) => seat.seatNo))
  const slots = []
  for (let i = 0; i < rulePlayerCount.value; i++) if (!taken.has(i)) slots.push(i)
  return slots
})
const options = computed(() => room.value?.myOptions || {})
const rematchSent = computed(() => mySeat.value?.rematch === 1)
const isNightPhase = computed(() => NIGHT_PHASES.has(room.value?.phase))
const dayLabel = computed(() => {
  const day = room.value?.dayNo || 1
  const numeral = ['一', '二', '三', '四', '五', '六', '七', '八', '九', '十', '十一', '十二'][day - 1] || day
  return `第${numeral}天`
})
const seatViews = computed(() => (room.value?.seats || []).map(seat => ({
  ...seat,
  name: nameOf(seat.userId, seat.nickName) || `玩家${seat.seatNo + 1}号`
})))
const myRoleLabel = computed(() => ROLE_LABELS[room.value?.myRole] || '未分配')
const campLabel = computed(() => {
  if (room.value?.myCamp === 'WOLF') return '狼人阵营'
  if (room.value?.myCamp === 'GOOD') return '好人阵营'
  return ''
})
const myRoleText = computed(() => ROLE_TEXTS[room.value?.myRole] || '')
const seerEntries = computed(() => Object.entries(options.value.seerChecks || {})
  .map(([seat, wolf]) => ({ seat: Number(seat), wolf })))
const wolfChats = computed(() => options.value.wolfChats || [])
const picking = computed(() => (options.value.targets || []).length > 0 && options.value.canAct)
const targetLabel = computed(() => selectedTarget.value === null ? '' : ` ${selectedTarget.value + 1}号`)
const actionTip = computed(() => {
  const tips = {
    GUARD: '选择今晚要守护的玩家（不可与昨晚相同）',
    WOLF: '与同伴商量后锁定今晚的袭击目标,谁先锁定谁决定',
    SEER: '选择今晚要查验的玩家',
    WITCH: '决定今晚是否用药（同一晚只能用一瓶）',
    SPEECH: '轮到你发言,讲清身份与判断',
    VOTE: '选择要放逐的玩家,平票无人出局',
    SHOT: '你的开枪窗口:带走一名玩家,或放下猎枪'
  }
  return tips[room.value?.phase] || ''
})
const idleTip = computed(() => {
  if (room.value?.phase === 'VOTE' && options.value.voted) return '你已表态,等待其他人投票'
  if (isNightPhase.value) return '夜晚不是你的行动环节,天黑请闭眼'
  if (room.value?.phase === 'SPEECH') return `等待 ${seatName(room.value.currentSeat)} 发言`
  return '等待其他玩家行动'
})
const shortRule = computed(() => room.value?.ruleSummary || '')
const statusText = computed(() => ({
  WAITING: '等待开局', PLAYING: '对局中', SETTLED: '已结算',
  CANCELED: '已取消', ABORTED: '已流局', EXPIRED: '已过期'
}[room.value?.status] || room.value?.status || ''))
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
  return nameOf(seat?.userId, seat?.nickName) || `玩家${seatNo + 1}号`
}

function isMyRole(role) {
  return room.value?.myRole === role
}

function hasAction(action) {
  return (options.value.actions || []).includes(action)
}

function isSpeaking(seatNo) {
  return room.value?.phase === 'SPEECH' && room.value?.currentSeat === seatNo
}

function isWolfMate(seat) {
  return isMyRole('WEREWOLF') && seat.seatNo !== mySeatNo.value
    && (options.value.wolfMates || []).includes(seat.seatNo)
}

function seatClass(seat) {
  return {
    'is-me': seat.seatNo === mySeatNo.value,
    'is-bot': seat.isBot,
    'is-dead': isPlaying.value && !seat.alive,
    'is-speaking': isSpeaking(seat.seatNo),
    'is-pickable': canPick(seat.seatNo),
    'is-picked': selectedTarget.value === seat.seatNo
  }
}

function canPick(seatNo) {
  return isPlaying.value && (options.value.targets || []).includes(seatNo)
}

function pickTarget(seatNo) {
  if (!canPick(seatNo)) return
  selectedTarget.value = selectedTarget.value === seatNo ? null : seatNo
}

function wolfChatName(seatNo) {
  if (seatNo === mySeatNo.value) return '我'
  const seat = (room.value?.seats || []).find((item) => item.seatNo === seatNo)
  return nameOf(seat?.userId, seat?.nickName) || `${seatNo + 1}号`
}

function onChatEnter(event) {
  if (event.isComposing) return
  event.preventDefault()
  sendChat()
}

function onSpeakEnter(event) {
  if (event.isComposing) return
  event.preventDefault()
  doSpeech()
}

function onWolfChatEnter(event) {
  if (event.isComposing) return
  event.preventDefault()
  sendWolfChat()
}

function pickSpeech(content) {
  speakText.value = content
}

function isMyMessage(message) {
  return String(message?.senderId) === String(myUserId.value)
}

function chatName(message) {
  if (isMyMessage(message)) return '我'
  return nameOf(message?.senderId, message?.senderNickName) || `玩家${message?.senderId ?? ''}`
}

function openProfile(seat) {
  if (seat.isBot || seat.userId == null || seat.userId < 0) return
  openProfileCard(seat.userId, { name: seat.name, avatar: seat.avatar })
}

// ==================== 数据加载 ====================

async function loadRoom(silent = false) {
  const id = roomId.value
  if (!silent && !room.value) loading.value = true
  try {
    const state = await fetchWerewolfRoom(id)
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
    const invites = await fetchWerewolfPendingInvites()
    const invite = (invites || []).find((item) => String(item.roomId) === String(roomId.value))
    if (!invite) return false
    const state = await acceptWerewolfInvite(invite.id)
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
  // 投票和狼频道发言后阶段可能不变，只在本人动作得到确认时解除等待。
  if (acting.value && state.version > room.value?.version) {
    const lastChat = wolfChats.value.at(-1)?.no ?? 0
    const sent = state.myOptions?.wolfChats?.some(chat => chat.seat === state.mySeat && chat.no > lastChat)
    if (state.myOptions?.voted || sent) resetAction()
  }
  room.value = state
  if (state.serverTime) {
    nowTick.value = Date.now()
    clockOffset.value = state.serverTime - nowTick.value
  }
  // 行动目标在新快照里不再合法时清掉（比如目标刚好出局）
  if (selectedTarget.value !== null && !(state.myOptions?.targets || []).includes(selectedTarget.value)) {
    selectedTarget.value = null
  }
  if (state.status === 'SETTLED' && previousStatus !== 'SETTLED') {
    overVisible.value = true
  }
  if (showLogs.value) nextTick(scrollLogs)
  if (room.value?.phase === 'WOLF') nextTick(scrollWolfChat)
}

async function loadChat() {
  if (mySeatNo.value < 0) return
  const id = roomId.value
  try {
    const result = await fetchWerewolfRoomMessages(id, { pageNum: 1, pageSize: 50 })
    if (id !== roomId.value) return
    chatMessages.value = result?.records || []
    nextTick(scrollChat)
  } catch { /* 静默 */ }
}

async function loadQuickMessages() {
  if (quickMessagesLoading.value) return
  quickMessagesLoading.value = true
  try {
    quickMessages.value = await fetchGameQuickMessages('werewolf') || []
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

function scrollWolfChat() {
  if (wolfBoxRef.value) wolfBoxRef.value.scrollTop = wolfBoxRef.value.scrollHeight
}

// ==================== 动作分发（WS 主通道 + REST 兜底） ====================

function dispatch(payload) {
  if (!isPlaying.value) return
  return submit(
    () => game.sendWerewolfAction(roomId.value, payload),
    () => sendWerewolfActionRest(roomId.value, payload), applyState
  )
}

function doAct(action, target) {
  const payload = { action }
  if (target != null) payload.target = target
  if (target != null || action === 'GUARD' || action === 'WOLF_KILL') selectedTarget.value = null
  return dispatch(payload)
}

function doSpeech() {
  const text = speakText.value.trim()
  speakText.value = ''
  return dispatch({ action: 'SPEECH_DONE', text })
}

function sendWolfChat() {
  const text = wolfChatText.value.trim()
  if (!text) return
  wolfChatText.value = ''
  return dispatch({ action: 'WOLF_CHAT', text })
}

// ---- 房间管理 ----

async function toggleReady() {
  busy.value = true
  try {
    const state = await readyWerewolfRoom(roomId.value, !myReady.value)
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
    const state = await addWerewolfBot(roomId.value)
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
    const state = await removeWerewolfBot(roomId.value, seatNo)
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
    const state = await startWerewolfGame(roomId.value)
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
    await leaveWerewolfRoom(roomId.value)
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
    await cancelWerewolfRoom(roomId.value)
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
      await inviteWerewolf(roomId.value, user.userId)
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
    const result = await rematchWerewolf(roomId.value)
    if (result?.newRoomId) {
      overVisible.value = false
      router.replace(`/game/werewolf/room/${result.newRoomId}`)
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
    const message = await sendWerewolfRoomMessage(id, normalized)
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
  router.replace('/game/werewolf')
}

// ==================== 帧监听与生命周期 ====================

function onFrame(type, data) {
  if (type === 'ready') {
    if (room.value) loadRoom(true)
    return
  }
  if (!data || String(data.roomId) !== String(roomId.value)) return
  if (type === 'werewolf.state') {
    lastFrameAt.value = Date.now()
    applyState(data)
    return
  }
  if (type === 'werewolf.over') {
    overVisible.value = true
    loadRoom()
    return
  }
  if (type === 'werewolf.room.event') {
    loadRoom(true)
    return
  }
  if (type === 'werewolf.rematch.offered') {
    loadRoom(true)
    return
  }
  if (type === 'werewolf.rematch.started' && data.newRoomId) {
    overVisible.value = false
    router.replace(`/game/werewolf/room/${data.newRoomId}`)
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
  selectedTarget.value = null
  speakText.value = ''
  wolfChatText.value = ''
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
.werewolf-room { display:flex;flex:1;flex-direction:column;min-width:0;padding:12px 16px 24px; }
.werewolf-room button:disabled { opacity:.55;cursor:not-allowed; }
.werewolf-room__head { display:flex;align-items:center;justify-content:space-between;gap:12px;margin-bottom:10px; }
.werewolf-room__back { display:inline-flex;min-height:32px;padding:0 10px;align-items:center;gap:5px;color:var(--screen-text-secondary);background:transparent;border:1px solid var(--screen-border-color);border-radius:8px;font-size:11px;cursor:pointer; }
.werewolf-room__head-info { display:flex;min-width:0;flex-direction:column;gap:2px; }
.werewolf-room__head-info h1 { margin:0;color:var(--screen-text-primary);font-family:var(--screen-font-serif);font-size:18px; }
.werewolf-room__head-meta { display:flex;flex-wrap:wrap;align-items:center;gap:8px;color:var(--screen-text-secondary);font-size:10px; }
.werewolf-room__head-acts { display:flex;flex-wrap:wrap;justify-content:flex-end;gap:6px; }
.werewolf-room__head-acts button { min-height:32px;padding:0 11px;color:var(--screen-text-secondary);background:var(--screen-bg-card);border:1px solid var(--screen-border-color);border-radius:8px;font-size:11px;cursor:pointer; }
.werewolf-room__head-acts button.is-primary { color:var(--screen-text-on-primary);background:var(--screen-color-cinnabar);border-color:transparent;font-weight:700; }
.werewolf-room__head-acts button.is-active { color:var(--screen-color-cinnabar);border-color:var(--screen-color-cinnabar); }
.werewolf-room__hint { padding:40px 0;color:var(--screen-text-placeholder);font-size:13px;text-align:center; }
.werewolf-room__rule { margin:10px 0 0;color:var(--screen-text-placeholder);font-size:11px; }

.werewolf-room__body { display:grid;grid-template-columns:minmax(0,1fr);gap:14px;align-items:stretch; }
.werewolf-room__body.has-chat { grid-template-columns:minmax(0,1fr) clamp(300px,22vw,360px); }
.werewolf-room__table { display:flex;min-width:0;flex-direction:column;gap:10px;padding:14px;background:color-mix(in srgb,var(--screen-color-indigo-soft,var(--screen-bg-soft)) 30%,var(--screen-bg-card));border:1px solid var(--screen-border-hairline);border-radius:15px;box-shadow:var(--screen-shadow-card); }
.werewolf-room__side { display:none;flex-direction:column;gap:8px;min-height:0;padding:12px;background:var(--screen-bg-card);border:1px solid var(--screen-border-hairline);border-radius:15px; }
.werewolf-room__side.is-open { display:flex; }
.werewolf-room__side-tabs { display:flex;gap:6px;align-items:center;border-bottom:1px solid var(--screen-border-hairline);padding-bottom:6px; }
.werewolf-room__side-tabs button { min-height:26px;padding:0 9px;color:var(--screen-text-secondary);background:transparent;border:1px solid transparent;border-radius:6px;font-size:11px;cursor:pointer; }
.werewolf-room__side-tabs button.is-on { color:var(--screen-color-cinnabar);background:var(--screen-color-cinnabar-soft); }
.werewolf-room__side-close { margin-left:auto; }
.werewolf-room__chat { display:flex;min-height:220px;flex:1;flex-direction:column;gap:8px;overflow-y:auto; }
.werewolf-room__chat-empty { color:var(--screen-text-placeholder);font-size:11px;text-align:center; }
.werewolf-room__msg { display:flex;gap:8px; }
.werewolf-room__msg.is-mine { flex-direction:row-reverse; }
.werewolf-room__msg-body { max-width:78%; }
.werewolf-room__msg-body span { display:flex;gap:6px;color:var(--screen-text-placeholder);font-size:12px; }
.werewolf-room__msg-body .chat-bubble { margin-top:3px; }
.werewolf-room__msg.is-mine .werewolf-room__msg-body { align-items:flex-end;display:flex;flex-direction:column; }
.werewolf-room__log { margin:0;color:var(--screen-text-secondary);font-size:11px;line-height:1.6; }
.werewolf-room__log.is-system { color:var(--screen-text-primary);font-weight:600; }
.werewolf-room__log i { margin-right:5px;color:var(--screen-color-cinnabar);font-style:normal; }
.werewolf-room__chat-input { display:flex;align-items:center;gap:6px;border-top:1px solid var(--screen-border-hairline);padding-top:8px; }

/* 阶段横幅 */
.wf-banner { display:flex;flex-wrap:wrap;align-items:center;gap:10px;padding:9px 12px;background:var(--screen-bg-card);border:1px solid var(--screen-border-hairline);border-radius:11px; }
.wf-banner.is-night { background:color-mix(in srgb,var(--screen-color-indigo) 14%,var(--screen-bg-card)); }
.wf-banner__day { color:var(--screen-color-cinnabar);font-family:var(--screen-font-serif);font-size:13px;font-weight:700; }
.wf-banner__phase { color:var(--screen-text-primary);font-size:13px;font-weight:600; }
.wf-banner__clock { padding:2px 9px;color:var(--game-accent);background:#101729;border-radius:7px;font-size:12px;font-weight:700; }
.wf-banner__clock.is-urgent { color:#fff;background:#a1283f; }
.wf-banner__alive,.wf-banner__votes { color:var(--screen-text-secondary);font-size:11px; }

/* 座位区 */
.wf-seats { display:grid;grid-template-columns:repeat(auto-fill,minmax(148px,1fr));gap:9px; }
.wf-seat { position:relative;display:flex;flex-direction:column;align-items:center;gap:4px;padding:11px 8px 9px;background:var(--screen-bg-card);border:1.5px solid var(--screen-border-hairline);border-radius:12px;text-align:center;cursor:default; }
.wf-seat.is-me { border-color:var(--screen-color-cinnabar); }
.wf-seat.is-dead { filter:grayscale(.8); }
.wf-seat.is-speaking { border-color:var(--screen-color-jade);box-shadow:0 0 0 3px var(--screen-color-jade-soft); }
.wf-seat.is-pickable { cursor:pointer;border-color:var(--screen-color-indigo); }
.wf-seat.is-pickable:hover { background:var(--screen-color-indigo-soft); }
.wf-seat.is-picked { border-color:var(--screen-color-cinnabar);box-shadow:0 0 0 3px var(--screen-color-cinnabar-soft); }
.wf-seat.is-empty { align-items:center;justify-content:center;min-height:118px;border-style:dashed;color:var(--screen-text-placeholder);cursor:default; }
.wf-seat__no { color:var(--screen-text-secondary);font-size:10px; }
.wf-seat__avatar { cursor:pointer; }
.wf-seat__name { overflow:hidden;max-width:100%;color:var(--screen-text-primary);font-size:11.5px;text-overflow:ellipsis;white-space:nowrap; }
.wf-seat__tags { display:flex;flex-wrap:wrap;justify-content:center;gap:3px;min-height:14px; }
.wf-tag { padding:1px 5px;border-radius:4px;font-size:9px;font-style:normal; }
.wf-tag.is-owner { color:var(--screen-color-cinnabar);background:var(--screen-color-cinnabar-soft); }
.wf-tag.is-bot { color:var(--screen-color-indigo);background:var(--screen-color-indigo-soft); }
.wf-tag.is-wolf { color:var(--game-on-accent);background:var(--game-accent); }
.wf-tag.is-speaking { color:var(--screen-color-jade);background:var(--screen-color-jade-soft); }
.wf-tag.is-role { color:#141824;background:var(--screen-color-indigo); }
.wf-seat__dead { position:absolute;inset:auto 6px 5px;color:var(--screen-text-placeholder);font-size:9.5px; }
.wf-slot-plus { display:grid;width:40px;height:40px;place-items:center;color:var(--screen-color-cinnabar);background:var(--screen-color-cinnabar-soft);border-radius:50%;font-size:20px;font-weight:700; }

/* 我的身份与行动 */
.wf-me { display:flex;flex-direction:column;gap:8px;padding:12px;background:var(--screen-bg-card);border:1px solid var(--screen-border-hairline);border-radius:12px; }
.wf-me.is-watch { padding:10px; }
.wf-role { display:flex;flex-wrap:wrap;align-items:center;gap:8px; }
.wf-role__badge { padding:3px 12px;color:#141824;background:var(--screen-color-indigo);border-radius:8px;font-size:13px;font-weight:700; }
.wf-role__badge.is-werewolf { background:var(--screen-color-cinnabar); }
.wf-role__badge.is-seer { background:var(--screen-color-jade); }
.wf-role__camp { color:var(--screen-text-secondary);font-size:11px; }
.wf-role__desc { flex-basis:100%;color:var(--screen-text-placeholder);font-size:10.5px;line-height:1.5; }
.wf-spec { display:flex;flex-wrap:wrap;gap:10px;color:var(--screen-text-secondary);font-size:11px; }
.wf-spec b { margin-right:4px;color:var(--screen-text-primary); }
.wf-spec b.is-used { color:var(--screen-text-placeholder);text-decoration:line-through; }
.wf-spec i { color:var(--screen-text-placeholder);font-style:normal; }
.wf-acts { display:flex;flex-wrap:wrap;align-items:center;gap:7px; }
.wf-acts__tip { flex-basis:100%;margin:0;color:var(--screen-text-secondary);font-size:11px; }
.wf-acts__tip.is-dim { color:var(--screen-text-placeholder); }
.wf-acts__hint { flex-basis:100%;margin:0;color:var(--screen-color-cinnabar);font-size:11px;font-weight:600; }
.wf-acts button { min-height:32px;padding:0 13px;color:var(--screen-text-secondary);background:var(--screen-bg-soft);border:1px solid var(--screen-border-color);border-radius:8px;font-size:11.5px;cursor:pointer; }
.wf-acts button.is-primary { color:var(--screen-text-on-primary);background:var(--screen-color-jade);border-color:transparent;font-weight:700; }
.wf-acts button.is-danger { color:var(--game-on-accent);background:var(--game-accent);border-color:transparent;font-weight:700; }
.wf-acts__text { flex-basis:100%;padding:7px 10px;color:var(--screen-text-primary);background:var(--screen-bg-soft);border:1px solid var(--screen-border-color);border-radius:9px;font-size:12px;line-height:1.5;resize:none; }
.wf-acts__row { display:flex;gap:7px;margin-left:auto; }
.wf-wolfchat { display:flex;flex-direction:column;gap:6px;padding-top:8px;border-top:1px dashed var(--screen-border-color); }
.wf-wolfchat__list { display:flex;max-height:130px;flex-direction:column;gap:5px;overflow-y:auto; }
.wf-wolfchat__item { margin:0;color:var(--screen-text-secondary);font-size:11px;line-height:1.5; }
.wf-wolfchat__item b { color:var(--screen-color-cinnabar); }
.wf-wolfchat__empty { margin:0;color:var(--screen-text-placeholder);font-size:13px; }
.wf-wolfchat__row { display:flex;gap:6px; }

/* 终局弹层 */
.wf-over { position:fixed;inset:0;z-index:60;display:grid;place-items:center;padding:20px;background:var(--screen-overlay,rgb(0 0 0 / 45%)); }
.wf-over__card { display:flex;max-width:640px;max-height:86vh;overflow-y:auto;flex-direction:column;gap:12px;padding:22px;background:var(--screen-bg-card);border-radius:16px;box-shadow:0 20px 60px rgb(0 0 0 / 35%); }
.wf-over__card h2 { margin:0;font-family:var(--screen-font-serif);font-size:20px;text-align:center; }
.wf-over__card h2.is-good { color:var(--screen-color-jade); }
.wf-over__card h2.is-wolf { color:var(--screen-color-cinnabar); }
.wf-over__reason { margin:0;color:var(--screen-text-secondary);font-size:12px;text-align:center; }
.wf-over__seats { display:grid;grid-template-columns:repeat(auto-fill,minmax(160px,1fr));gap:8px; }
.wf-over__seat { display:flex;flex-direction:column;gap:2px;padding:9px 11px;background:var(--screen-bg-soft);border:1px solid var(--screen-border-hairline);border-radius:10px;font-size:11px; }
.wf-over__seat.is-winner { border-color:var(--screen-color-jade); }
.wf-over__seat.is-me { border-color:var(--screen-color-cinnabar); }
.wf-over__no { color:var(--screen-text-placeholder);font-size:9.5px; }
.wf-over__seat b { color:var(--screen-text-primary);font-size:12px; }
.wf-over__seat b i { color:var(--screen-color-indigo);font-style:normal;font-size:9.5px; }
.wf-over__seat em { color:var(--screen-color-cinnabar);font-style:normal;font-weight:700; }
.wf-over__state { color:var(--screen-text-secondary); }
.wf-over__acts { display:flex;justify-content:center;gap:10px; }
.wf-over__acts button { min-height:44px;padding:0 20px;color:var(--screen-text-primary);background:var(--screen-bg-soft);border:1px solid var(--screen-border-color);border-radius:9px;font-size:12px;cursor:pointer; }
.wf-over__acts button.is-primary { color:var(--game-on-accent);background:var(--game-accent);border-color:transparent;font-weight:700; }
</style>
