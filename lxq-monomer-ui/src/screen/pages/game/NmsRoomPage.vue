<template>
  <!-- 牛马杀房间页：等待入座 → 常驻卡选择 → 六阶段回合 → 交互询问 → 终局结算；
       按人脱敏全量快照帧（nms.state）驱动，断线经 REST 详情恢复，3.5s 无帧自动轮询兜底 -->
  <section data-game="nms" class="screen-scope match-stage nms-room">
    <header class="nms-room__head match-bar">
      <button type="button" class="nms-room__back" @click="backHall">
        <AppIcon name="arrow-left" :size="14" /> 大厅
      </button>
      <div class="nms-room__head-info">
        <h1>牛马杀</h1>
        <span v-if="room?.playerMode" class="nms-room__head-meta">
          <span>房间 {{ room.roomNo }}</span>
          <span>{{ room.playerMode }} 人局</span>
          <span v-if="isPlaying && room.round != null">第 {{ room.round }} 轮</span>
          <span v-if="isPlaying && phaseText">{{ phaseText }}</span>
        </span>
      </div>
      <div class="nms-room__head-acts match-tools">
        <template v-if="isWaiting">
          <button v-if="isOwner" type="button" :disabled="busy || !inviteQuota" @click="addBot">加机器人</button>
          <button v-if="isOwner" type="button" :disabled="busy || !inviteQuota" @click="inviteVisible = true">邀请</button>
          <button v-if="isOwner" type="button" class="is-primary" :disabled="busy" @click="startGame">开始游戏</button>
          <button v-if="isOwner" type="button" :disabled="busy" @click="cancel">解散房间</button>
          <button v-else type="button" :disabled="busy" @click="leave">退出房间</button>
        </template>
        <button v-if="room?.over" type="button" @click="overVisible = true">查看结算</button>
        <button v-if="isPlaying" type="button" :disabled="busy" @click="leaveGame">退出（流局）</button>
        <button v-if="room" type="button" :aria-pressed="chatOpen" :class="{ 'is-active': chatOpen }"
                @click="chatOpen = !chatOpen">{{ mySeatNo >= 0 ? '聊天' : '战报' }}</button>
      </div>
    </header>

    <GameRoomStatus v-if="room" :action="roundStatus" :connection="game.socketState" :seconds="countDown"
                    :my-turn="isPlaying && room.myTurn" :identity="mySeatNo < 0 ? '查看结果' : ''"
                    class="nms-room__status" />
    <div v-if="loading" class="nms-room__hint tech-loading">牛马杀房间同步中…</div>
    <div v-else-if="roomError && !room" class="nms-room__hint" role="alert">
      <p>{{ roomError }}</p>
      <button class="nms-room__back" type="button" @click="loadRoom()">重试</button>
    </div>
    <template v-else-if="room">
      <div class="nms-room__body" :class="{ 'has-chat': chatOpen && !compact }">
        <div class="nms-room__table">
          <WaitingScene v-if="isWaiting" v-model:busy="busy" :room="room" :owner="isOwner && mySeatNo >= 0"
                        :capacity="room.playerMode" :add-bot="addNmsBot" :start="startNmsGame" @state="applyState" />
          <!-- 顶栏：公账 / 公司事件 / 牌堆 -->
          <div v-if="!isWaiting" class="nms-room__topbar">
            <span class="nms-room__company"><i>公司公账</i><b>¥{{ room.companyMoney ?? '-' }}</b></span>
            <span v-if="room.companyEventName" class="nms-room__event">
              <i>公司事件</i><b>{{ room.companyEventName }}</b><small>{{ room.companyEventDescription }}</small>
            </span>
            <span class="nms-room__piles">牌堆 {{ room.drawPileCount ?? '-' }} / 弃牌 {{ room.discardCount ?? '-' }}</span>
          </div>

          <!-- 玩家席位，使用描边和文字标记行动者。 -->
          <div class="nms-room__seats" :class="{ 'is-picking': !!collectPrompt }">
            <div v-for="seat in room.seats" :key="seat.seatNo" class="nms-room__seat"
                 :class="[seatClass(seat), { 'is-targetable': targetableSeats.has(seat.seatNo) }]"
                 @click="clickTarget(seat)">
              <div class="nms-room__seat-user">
                <AppAvatar class="is-clickable" :name="nameOf(seat.userId, seat.nickName) || String(seat.userId)"
                           :src="seat.avatar" :size="40"
                           @click="onSeatAvatarClick(seat, $event)" />
                <div class="nms-room__seat-copy">
                  <strong>{{ nameOf(seat.userId, seat.nickName) || seat.nickName }}<i v-if="seat.owner" class="nms-room__crown">房主</i>
                    <i v-if="seat.isBot" class="nms-room__bot">AI</i></strong>
                  <span v-if="!isWaiting" class="nms-room__seat-line">
                    <em class="nms-room__role" :class="`is-${(seat.role || '').toLowerCase()}`">{{ roleText(seat) }}</em>
                    <em class="nms-room__hp">❤ {{ seat.hp }}/{{ seat.maxHp }}</em>
                    <em v-if="seat.inDebt" class="nms-room__debt">负债</em>
                    <em v-if="!seat.alive" class="nms-room__dead">出局</em>
                  </span>
                  <small v-if="!isWaiting && seatMoney(seat) !== null" class="nms-room__money">存款 ¥{{ seatMoney(seat) }}</small>
                </div>
              </div>
              <button v-if="isWaiting && isOwner && seat.isBot" type="button" class="nms-room__remove"
                      :disabled="busy" @click.stop="removeBot(seat.seatNo)">移除 AI</button>
              <div v-if="!isWaiting" class="nms-room__seat-zones">
                <span class="nms-room__handcount">手牌 {{ seat.handCount }}</span>
                <NmsCards v-if="seat.armor || seat.weapon || seat.horseDef || seat.horseAtk"
                          :cards="equipCards(seat)" size="tiny" :show-title="true" />
                <NmsCards v-if="seat.judgeArea?.length" :cards="seat.judgeArea" size="tiny" />
              </div>
              <span class="nms-room__seat-badges">
                <em v-if="isTurnOf(seat)" class="nms-room__turn-pill">行动中…</em>
                <em v-if="voteSubmitted?.includes(seat.seatNo)" class="nms-room__voted">已投票</em>
              </span>
            </div>
            <template v-if="isWaiting">
              <button v-for="slot in emptySlots" :key="slot" class="nms-room__slot" type="button"
                      :disabled="busy || !isOwner" @click="inviteVisible = true">
                <AppIcon name="plus" :size="18" />{{ isOwner ? '邀请好友' : '等待入座' }}
              </button>
            </template>
          </div>

          <!-- 中央：本圈出牌动态（只留当前轮次打出的牌，最新在右；全员公开） -->
          <div v-if="isPlaying" class="nms-room__plays">
            <div class="nms-room__plays-head">
              <strong>本圈出牌</strong>
              <small>第 {{ room.round }} 轮 · 最新出牌在右侧</small>
            </div>
            <div ref="playsBoxRef" class="nms-room__plays-list">
              <p v-if="!recentPlays.length" class="nms-hint-line">等待本轮首张牌</p>
              <div v-for="play in recentPlays" :key="play.no" class="nms-room__play"
                   :class="{ 'is-latest': play.no === latestPlayNo, 'is-mine': play.seatNo === mySeatNo }">
                <span class="nms-room__play-who" :title="seatName(play.seatNo)">{{ seatName(play.seatNo) }}</span>
                <NmsCards class="nms-room__play-cards" :cards="play.cards" size="mini" :show-title="true" />
                <small class="nms-room__play-verb">{{ play.text }}</small>
              </div>
            </div>
          </div>

          <!-- 等待期开局说明 -->
          <div v-if="isWaiting" class="nms-room__waiting">
            <p class="nms-hint-line">
              {{ isOwner ? '满 4 人即可开始，也可以继续邀请好友。' : '等待房主开局（至少 4 人）' }}
            </p>
          </div>

          <!-- 我的区域 -->
          <div v-if="!isWaiting && mySeatNo >= 0" class="nms-room__mine" :class="{ 'is-turn': room.myTurn }">
            <div class="nms-room__mine-bar">
              <strong>我 <em class="nms-room__role" :class="`is-${(room.myRole || '').toLowerCase()}`">{{ myRoleText }}</em></strong>
              <span>❤ {{ room.myHp }} <template v-if="room.myMoney != null">· 存款 ¥{{ room.myMoney }}</template>
                <template v-if="room.myInDebt"> · <b class="nms-room__debt">严重负债</b></template></span>
              <span v-if="room.mySkills?.length" class="nms-room__myskills">
                <i v-for="skill in room.mySkills" :key="skill.code"
                   @pointerenter="skillPop.onEnter($event, skillInfo(skill))"
                   @pointerleave="skillPop.onLeave($event)"
                   @pointerdown="skillPop.onPress($event, skillInfo(skill))"
                   @pointermove="skillPop.onPressMove($event)"
                   @pointerup="skillPop.onRelease()"
                   @pointercancel="skillPop.onRelease()">{{ skill.name }}</i>
              </span>
            </div>

            <!-- 待办提示横幅（非出牌类询问） -->
            <div v-if="prompt && prompt.kind !== 'PLAY'" class="nms-room__prompt">
              <span>{{ prompt.message }}</span>
              <div class="nms-room__prompt-acts">
                <template v-if="prompt.kind === 'DISCARD'">
                  <span class="nms-room__prompt-tip">已选 {{ promptSelected.length }}/{{ prompt.need }} 张（点下方手牌选择）</span>
                  <button type="button" class="is-danger" :disabled="promptSelected.length !== prompt.need" @click="replyDiscard">确认弃牌</button>
                </template>
                <template v-else-if="prompt.kind === 'VOTE'">
                  <span class="nms-room__prompt-tip">点击上方玩家头像投出你的一票</span>
                  <button type="button" @click="replyVote(null)">弃权</button>
                </template>
                <template v-else-if="prompt.kind === 'SKILL_PICK'">
                  <button v-for="offer in prompt.offers" :key="offer.code" type="button" class="is-primary"
                          @click="pickSkill(offer.code)"
                          @pointerenter="skillPop.onEnter($event, skillInfo(offer))"
                          @pointerleave="skillPop.onLeave($event)"
                          @pointerdown="skillPop.onPress($event, skillInfo(offer))"
                          @pointermove="skillPop.onPressMove($event)"
                          @pointerup="skillPop.onRelease()"
                          @pointercancel="skillPop.onRelease()">{{ offer.name }}</button>
                </template>
                <template v-else-if="yesNoPrompt">
                  <button type="button" class="is-danger" :disabled="!canConfirmYes" @click="replyYes">是</button>
                  <button type="button" @click="replyNo">否</button>
                </template>
                <template v-else-if="prompt.kind === 'BOSS_TIE'">
                  <button v-for="seatNo in prompt.tied" :key="seatNo" type="button" class="is-primary"
                          @click="replyBossTie(seatNo)">{{ seatName(seatNo) }}</button>
                </template>
                <template v-else-if="prompt.kind === 'BOSS_FINE'">
                  <span class="nms-room__prompt-tip">点击上方玩家罚款 ¥{{ prompt.fine }}</span>
                  <button type="button" @click="replyNo">不罚</button>
                </template>
                <template v-else-if="prompt.kind === 'ALIGN_PICK'">
                  <span class="nms-room__prompt-tip">点下方手牌选 1 张拼点</span>
                </template>
                <template v-else-if="prompt.kind === 'TRADE_ANSWER'">
                  <span class="nms-room__prompt-tip">{{ seatName(prompt.fromSeat) }} 想用 ¥{{ prompt.money }} + {{ prompt.tradeCards?.length || 0 }} 张牌交易</span>
                  <button type="button" class="is-primary" @click="replyYes">接受</button>
                  <button type="button" @click="replyNo">拒绝</button>
                </template>
                <template v-else-if="prompt.kind === 'BORROW_ANSWER'">
                  <span class="nms-room__prompt-tip">{{ seatName(prompt.debtorSeat) }} 借 ¥{{ prompt.borrowAmount }}</span>
                  <button type="button" class="is-primary" @click="replyYes">借</button>
                  <button type="button" @click="replyNo">不借</button>
                </template>
              </div>
            </div>

            <!-- 出牌阶段操作条 -->
            <div v-if="prompt?.kind === 'PLAY'" class="nms-room__acts">
              <!-- 技能待选目标（点上方玩家发动） -->
              <template v-if="armedSkill">
                <span class="nms-room__acts-tip">
                  【{{ armedSkill.skill.name }}】{{
                    armedSkill.skill.code === 'KONG_JIANG'
                      ? `已选 ${skillCards.length}/2 张，点击目标玩家发动`
                      : '点击目标玩家发动'
                  }}
                </span>
                <button type="button" :disabled="acting" @click="cancelArmedSkill">取消</button>
              </template>
              <!-- 借刀杀人第二步：选被攻击者 -->
              <template v-else-if="borrowVictim">
                <span class="nms-room__acts-tip">
                  【借刀杀人】目标：{{ seatName(borrowVictim.toolSeat) }}，请点击被攻击的对象
                </span>
                <button type="button" :disabled="acting" @click="cancelSelect">取消</button>
              </template>
              <template v-else-if="selectedCard">
                <span class="nms-room__acts-tip">
                  {{ selectedCard.name }}：
                  {{ playTargetsFor(selectedCard.uid).length ? '点击上方目标玩家使用' : '点击「使用」直接生效' }}
                </span>
                <button type="button" class="is-play" :disabled="acting" @click="playSelected">
                  {{ playTargetsFor(selectedCard.uid).length ? '对已选目标使用' : '使 用' }}
                </button>
                <button type="button" :disabled="acting" @click="cancelSelect">取消</button>
              </template>
              <template v-else>
                <button type="button" class="is-play" :disabled="acting" @click="buyDraw">花 ¥1000 摸 1 张</button>
                <button v-if="room.myInDebt" type="button" :disabled="acting" @click="sellEquip">变卖装备 ¥1000</button>
                <button v-for="skill in activeSkills" :key="skill.code" type="button" class="is-skill"
                        :disabled="acting" @click="useSkill(skill)">{{ skill.name }}</button>
                <button type="button" :disabled="acting" @click="openTrade">交易</button>
                <button type="button" class="is-end" :disabled="acting" @click="endPlay">结束出牌</button>
              </template>
            </div>

            <!-- 手牌 -->
            <NmsCards class="nms-room__hand" :cards="room.myHand || []" :selected="promptSelectedCards"
                      :selectable="canSelectHand" @toggle="toggleHand" />
          </div>
        </div>

        <!-- 右侧：聊天（上） + 战报（下）——2026-09-17 按要求互换位置 -->
        <div v-if="chatOpen && compact" class="table-room__shade" @click="chatOpen = false"></div>
        <aside v-if="chatOpen" class="nms-room__side" :class="{ 'table-room__drawer': compact }" aria-label="房间交流" @keydown.esc="chatOpen = false">
          <header v-if="compact" class="match-chat-head">
            <button v-if="mySeatNo >= 0" type="button" :aria-pressed="!logsOpen" @click="logsOpen = false">聊天</button>
            <button type="button" :aria-pressed="logsOpen || mySeatNo < 0" @click="logsOpen = true">战报</button>
            <QuickMessagePicker v-if="!logsOpen && mySeatNo >= 0" :messages="quickMessages" :loading="quickMessagesLoading"
                                :disabled="sendingChat" @open="loadQuickMessages" @select="sendQuickMessage" />
            <button type="button" aria-label="关闭侧栏" @click="chatOpen = false">关闭</button>
          </header>
          <div v-if="mySeatNo >= 0 && (!compact || !logsOpen)" class="nms-room__chat">
            <header v-if="!compact" class="match-chat-head">
              <strong>聊天</strong>
              <QuickMessagePicker :messages="quickMessages" :loading="quickMessagesLoading"
                                  :disabled="sendingChat" @open="loadQuickMessages" @select="sendQuickMessage" />
            </header>
            <div ref="chatBoxRef" class="nms-room__chat-list">
              <p v-if="!chatMessages.length" class="nms-hint-line">还没有人发言</p>
              <div v-for="message in chatMessages" :key="message.id" class="nms-room__chat-item"
                   :class="{ 'is-mine': isMyMessage(message) }">
                <div class="nms-room__chat-body">
                  <span class="nms-room__chat-meta">
                    <b>{{ chatName(message) }}</b>
                    <i v-if="chatTime(message.createTime)">{{ chatTime(message.createTime) }}</i>
                  </span>
                  <!-- 头像与气泡同一行（微信式：昵称独占上一行，头像顶端对齐气泡） -->
                  <div class="nms-room__chat-row">
                    <AppAvatar class="is-clickable" :name="chatName(message)" :src="message.senderAvatar" :size="28"
                               @click="openProfileCard(message.senderId, $event)" />
                    <p class="chat-bubble" :data-chat-side="isMyMessage(message) ? 'self' : undefined">{{ message.content }}</p>
                  </div>
                </div>
              </div>
            </div>
            <div class="nms-room__chat-form match-composer">
              <input v-model="chatInput" maxlength="200" placeholder="说点什么…"
                     @keydown.enter.prevent="sendChat" />
              <button type="button" :disabled="!chatInput.trim() || sendingChat" @click="sendChat">发送</button>
            </div>
          </div>
          <div v-if="!compact || logsOpen || mySeatNo < 0" class="nms-room__logs">
            <header v-if="!compact"><strong>战报</strong></header>
            <div ref="logBoxRef" class="nms-room__log-list">
              <p v-for="log in room.logs || []" :key="log.no" :class="`is-${log.tag}`">{{ log.text }}</p>
            </div>
          </div>
        </aside>
      </div>
    </template>

    <!-- 技能详情弹层（桌面悬浮 / 触屏长按；与卡牌弹层同款纸质风）。
         ⚠️ 切勿加 .screen-scope：它带 min-height:100vh，会把弹层撑成整屏高 -->
    <Teleport to="body">
      <div v-if="skillPop.detail.value" ref="skillPanelRef" class="nms-room__skill-pop"
           :class="{ 'is-below': !skillPop.detail.value.above }" role="tooltip" aria-live="polite">
        <header>
          <strong>{{ skillPop.detail.value.data.title }}</strong>
          <em>{{ skillPop.detail.value.data.badge }}</em>
        </header>
        <p>{{ skillPop.detail.value.data.text }}</p>
      </div>
    </Teleport>

    <!-- 邀请选人 -->
    <OpponentPicker :visible="inviteVisible" game-name="牛马杀" submit-text="发送邀请"
                    :multiple="true" :max-count="inviteQuota"
                    @close="inviteVisible = false" @picked="onInvited" />

    <!-- 交易弹窗 -->
    <Teleport to="body">
      <div v-if="tradeVisible" class="screen-scope nms-room__mask" @mousedown.self="tradeVisible = false">
        <div class="nms-room__trade" role="dialog" aria-label="发起交易">
          <strong>发起交易</strong>
          <select v-model.number="tradeSeat">
            <option v-for="seat in tradeCandidates" :key="seat" :value="seat">{{ seatName(seat) }}</option>
          </select>
          <label>金额 ¥<input v-model.number="tradeMoney" type="number" min="0" max="10000" step="500" /></label>
          <p class="nms-hint-line">点下方手牌选择附赠的牌（可不出钱不出牌取消）</p>
          <NmsCards :cards="room?.myHand || []" :selected="tradeCards" :selectable="true" @toggle="toggleTradeCard" />
          <div class="nms-room__trade-acts">
            <button type="button" @click="tradeVisible = false">取消</button>
            <button type="button" class="is-primary" :disabled="acting" @click="sendTrade">发起交易</button>
          </div>
        </div>
      </div>
    </Teleport>

    <!-- 终局弹层 -->
    <Teleport to="body">
      <div v-if="overVisible && room?.over" class="screen-scope nms-room__mask" @mousedown.self="overVisible = false">
        <div class="nms-room__over match-result" data-game="nms" role="dialog" aria-label="对局结果">
          <strong class="nms-room__over-title match-result-title" :class="{ 'is-win': myWin }">{{ room.over.resultLabel }}</strong>
          <p class="nms-room__over-sub">{{ room.over.endReason }}</p>
          <div class="nms-room__over-seats">
            <div v-for="seat in room.over.seats" :key="seat.seatNo" class="nms-room__over-seat"
                 :class="{ 'is-win': seat.isWinner === 1, 'is-dead': !isWaiting.value && !seat.alive }">
              <AppAvatar class="is-clickable" :name="nameOf(seat.userId, seat.nickName) || '玩家'"
                         :src="seat.avatar" :size="34"
                         @click="openProfileCard(seat.userId, $event)" />
              <div class="nms-room__over-user">
                <strong>{{ nameOf(seat.userId, seat.nickName) || seat.nickName }}<i v-if="seat.isBot"> AI</i></strong>
                <small>{{ roleText(seat) }} · {{ seat.alive ? `存活 ❤${seat.hp}` : `出局（${seat.deathReason || '出局'}）` }}</small>
              </div>
              <em class="nms-room__over-win">{{ seat.isWinner === 1 ? '胜' : '负' }}</em>
            </div>
          </div>
          <div class="nms-room__over-acts match-result-acts">
            <button type="button" @click="backHall">返回大厅</button>
            <button v-if="mySeatNo >= 0" type="button" class="is-primary" :disabled="rematchSent || busy" @click="rematch">
              {{ rematchSent ? '等待其他玩家确认…' : '再来一局' }}
            </button>
          </div>
        </div>
      </div>
    </Teleport>

  </section>
</template>

<script setup>
import './match-stage.css'
import { chatTime } from './chatTime'
import feedback from '@/utils/feedback'
import WaitingScene from './WaitingScene.vue'
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useMediaQuery } from '@vueuse/core'
import { useRoute, useRouter } from 'vue-router'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import '@/screen/features/im/chat-appearance.css'
import GameRoomStatus from '@/screen/features/game/GameRoomStatus.vue'
import NmsCards from '@/components/NmsCards/index.vue'
import { useDetailPop } from '@/components/NmsCards/useDetailPop'
import OpponentPicker from '@/screen/features/game/OpponentPicker.vue'
import QuickMessagePicker from '@/screen/features/game/QuickMessagePicker.vue'
import { useGameStore } from '@/screen/app/store/game'
import { useAuthStore } from '@/screen/app/store/auth'
import { useRemarkStore } from '@/screen/app/store/remark'
import { openProfileCard } from '@/screen/features/im/profileCard'
import { fetchGameQuickMessages } from '@/screen/entities/game/quickMessage'
import {
  acceptNmsInvite,
  addNmsBot,
  cancelNmsRoom,
  fetchNmsPendingInvites,
  fetchNmsRoom,
  fetchNmsRoomMessages,
  inviteNms,
  leaveNmsRoom,
  rematchNms,
  removeNmsBot,
  sendNmsActionRest,
  sendNmsReplyRest,
  sendNmsRoomMessage,
  startNmsGame
} from '@/screen/entities/game/nms'

const route = useRoute()
const router = useRouter()
const game = useGameStore()
const auth = useAuthStore()

/** 技能详情弹层（桌面悬浮 / 触屏长按） */
const skillPop = useDetailPop()
const skillPanelRef = skillPop.panelRef

/** 技能弹层内容（技能徽标与选卡按钮共用） */
function skillInfo(skill) {
  return {
    title: skill.name,
    badge: skill.passive ? '锁定技' : (skill.budgetLabel || '主动技'),
    text: skill.description || ''
  }
}

const roomId = computed(() => Number(route.params.roomId))
const myUserId = computed(() => auth.userInfo?.userId)
const remarks = useRemarkStore()

/** 他人展示名：好友备注优先，回退昵称（座位/聊天/终局等房间页统一口径；机器人无备注自然回退） */
function nameOf(userId, fallback) {
  return remarks.displayNameOf(userId, fallback) || fallback
}

/** 座位头像点击：目标选择/交易等拾取态优先交给座位卡的选目标逻辑，平时弹资料卡 */
function onSeatAvatarClick(seat, event) {
  if (targetableSeats.value.has(seat.seatNo)) return
  event.stopPropagation()
  openProfileCard(seat.userId, event)
}

const loading = ref(true)
const room = ref(null)
const acting = ref(false)
const busy = ref(false)
const inviteVisible = ref(false)
const compact = useMediaQuery('(max-width: 900px), (orientation: landscape) and (max-height: 550px)')
const chatOpen = ref(!compact.value)
const logsOpen = ref(false)
watch(compact, narrow => { chatOpen.value = !narrow })
watch([chatOpen, logsOpen], ([open]) => {
  if (open) { scrollChat(); scrollLogs() }
}, { flush: 'post' })
const chatMessages = ref([])
const chatInput = ref('')
const chatBoxRef = ref(null)
const logBoxRef = ref(null)
const playsBoxRef = ref(null)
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

// ---- 出牌阶段选择态 ----
const selectedCard = ref(null)
// ---- 技能目标选择（替代 window.prompt；KONG_JIANG 需先选 2 张弃牌） ----
const armedSkill = ref(null)
const skillCards = ref([])
// ---- 借刀杀人：第一阶段已选持械者，等待点击被攻击者 ----
const borrowVictim = ref(null)
// ---- 询问选择态 ----
const promptSelected = ref([])
// ---- 交易弹窗 ----
const tradeVisible = ref(false)
const tradeSeat = ref(null)
const tradeMoney = ref(0)
const tradeCards = ref([])
// ---- 甩锅/抢功槽位偏好（随机手牌 / 判定区） ----
const dismantleJudge = ref(false)

// ==================== 派生状态 ====================

const isWaiting = computed(() => room.value?.status === 'WAITING')
const isPlaying = computed(() => room.value?.status === 'PLAYING')
const isOwner = computed(() => room.value?.ownerId === myUserId.value
  || room.value?.seats?.some((seat) => seat.seatNo === 0 && seat.userId === myUserId.value))
const mySeatNo = computed(() => room.value?.mySeat ?? -1)
const prompt = computed(() => room.value?.prompt || null)
const collectPrompt = computed(() => prompt.value && ['VOTE', 'SKILL_PICK'].includes(prompt.value.kind)
  ? prompt.value : null)
const voteSubmitted = computed(() => room.value?.voteSubmitted || null)
const rematchSent = computed(() => {
  const mine = room.value?.seats?.find((seat) => seat.seatNo === mySeatNo.value)
  return mine?.rematch === 1
})
const myWin = computed(() => {
  if (!room.value?.over || mySeatNo.value < 0) return false
  return room.value.over.seats?.some((seat) => seat.seatNo === mySeatNo.value && seat.isWinner === 1)
})
const emptySlots = computed(() => {
  if (!room.value?.playerMode) return []
  const taken = new Set((room.value.seats || []).map((seat) => seat.seatNo))
  const slots = []
  for (let i = 0; i < room.value.playerMode; i++) {
    if (!taken.has(i)) slots.push(i)
  }
  return slots
})
const inviteQuota = computed(() => Math.max(0, (room.value?.playerMode || 0) - (room.value?.seats || []).length))
const statusText = computed(() => ({
  WAITING: '等待开局', PLAYING: '对局中', SETTLED: '已结算',
  CANCELED: '已取消', ABORTED: '已流局', EXPIRED: '已过期'
}[room.value?.status] || room.value?.status || ''))
const phaseText = computed(() => ({
  PICK: '常驻卡选择', PREPARE: '准备', JUDGE: '判定', DRAW: '摸牌', PLAY: '出牌',
  DISCARD: '弃牌', END: '结束', VOTE: '绩效投票', SETTLE: '轮次结算'
}[room.value?.phase] || ''))
const myRoleText = computed(() => {
  const map = { BOSS: '老板', LOYAL_STAFF: '忠实员工', SLAVE_WORKER: '牛马员工', SPY: '商业间谍' }
  return map[room.value?.myRole] || '待分配'
})
const roundStatus = computed(() => {
  if (!isPlaying.value) return statusText.value
  if (collectPrompt.value?.kind === 'VOTE') return '请提交绩效投票'
  if (collectPrompt.value?.kind === 'SKILL_PICK') return '请选择常驻卡'
  if (room.value.myTurn) return prompt.value?.kind === 'PLAY' ? '轮到你出牌' : '轮到你选择'
  if (room.value.phase === 'VOTE') return '绩效投票进行中'
  if (room.value.currentSeat == null) return '等待本桌行动'
  return `等待 ${seatName(room.value.currentSeat)} 行动`
})
const countDown = computed(() => {
  const deadline = room.value?.deadline || prompt.value?.deadline
  if (!Number.isFinite(deadline) || deadline <= 0 || !isPlaying.value) return null
  const left = Math.ceil((deadline - nowTick.value - clockOffset.value) / 1000)
  return Math.max(0, left)
})

/** 本圈出牌记录（后端已按当前轮次过滤；按时间正序展示，最新一张在最右） */
const recentPlays = computed(() => room.value?.recentPlays || [])
const latestPlayNo = computed(() => recentPlays.value[recentPlays.value.length - 1]?.no ?? null)

/** 可主动发动的技能（简单策略：有编码即给按钮，服务端校验次数/条件） */
const activeSkills = computed(() => {
  const codes = ['GU_QUAN', 'KONG_JIANG', 'JIA_XIN', 'LI_ZHI_WEI_XIE']
  return (room.value?.mySkills || []).filter((skill) => codes.includes(skill.code))
})

/** 出牌阶段：是否可以点选牌 */
const canSelectHand = computed(() => {
  if (!room.value?.myTurn) return false
  const kind = prompt.value?.kind
  return kind === 'PLAY' || kind === 'DISCARD' || kind === 'ALIGN_PICK'
    || kind === 'DODGE' || kind === 'RESCUE' || kind === 'SHIELD'
    || kind === 'RETALIATE' || kind === 'PIERCE' || kind === 'COUNTER' || kind === 'OKR_CHAIN'
})
const promptSelectedCards = computed(() => (room.value?.myHand || [])
  .filter((card) => promptSelected.value.includes(card.uid) || skillCards.value.includes(card.uid)))

/** 是/否 询问：需要选牌的类型在确认前先点牌 */
const yesNoPrompt = computed(() => prompt.value && ['DODGE', 'RESCUE', 'SHIELD', 'RETALIATE',
  'PIERCE', 'COUNTER', 'OKR_CHAIN', 'DUEL', 'BORROW_BLADE'].includes(prompt.value.kind))
const canConfirmYes = computed(() => {
  const needCard = ['DODGE', 'RESCUE', 'SHIELD', 'RETALIATE', 'PIERCE', 'COUNTER', 'OKR_CHAIN', 'DUEL', 'BORROW_BLADE']
  if (!needCard.includes(prompt.value?.kind)) return true
  if (prompt.value.kind === 'RESCUE' && prompt.value.playableCards?.length) {
    return promptSelected.value.some((uid) => prompt.value.playableCards.includes(uid))
  }
  if (prompt.value.playableCards?.length) {
    return promptSelected.value.some((uid) => prompt.value.playableCards.includes(uid))
  }
  return false
})

/** 当前可选目标（三态：技能待选目标 → 借刀第二阶段选受害者 → 选牌后的合法目标） */
const targetableSeats = computed(() => {
  if (!room.value?.myTurn || prompt.value?.kind !== 'PLAY') return new Set()
  const seats = room.value?.seats || []
  if (armedSkill.value) {
    return new Set(seats.filter((seat) => seat.alive && seat.seatNo !== mySeatNo.value)
      .map((seat) => seat.seatNo))
  }
  if (borrowVictim.value) {
    return new Set(seats.filter((seat) => seat.alive && seat.seatNo !== mySeatNo.value
      && seat.seatNo !== borrowVictim.value.toolSeat).map((seat) => seat.seatNo))
  }
  if (!selectedCard.value) return new Set()
  return new Set(playTargetsFor(selectedCard.value.uid))
})

/** 只能在被指定时打出的响应牌（出牌阶段给出提示而不是白跑一趟服务端） */
const RESPONSE_ONLY = ['WU_SUO', 'YI_DU_BU_HUI']
const tradeCandidates = computed(() => (room.value?.seats || [])
  .filter((seat) => seat.alive && seat.seatNo !== mySeatNo.value).map((seat) => seat.seatNo))

function playTargetsFor(uid) {
  return room.value?.playTargets?.[uid] || []
}

function isTurnOf(seat) {
  return isPlaying.value && seat.seatNo === room.value?.currentSeat
}

/** 座位展示名（本人备注优先回退昵称——真人与机器人统一；兜底"玩家N"，全局禁止 P 编号展示） */
function seatName(seatNo) {
  if (seatNo == null || seatNo < 0) return '其他玩家'
  const seat = (room.value?.seats || []).find((item) => item.seatNo === seatNo)
  return nameOf(seat?.userId, seat?.nickName) || `玩家${seatNo}`
}

// ---- 聊天显示（谁发的：头像 + 昵称 + 时间，自己显示"我"） ----

function isMyMessage(message) {
  return String(message?.senderId) === String(myUserId.value)
}

function chatName(message) {
  if (isMyMessage(message)) return '我'
  return nameOf(message?.senderId, message?.senderNickName) || `玩家${message?.senderId ?? ''}`
}

function seatClass(seat) {
  return {
    'is-turn': isTurnOf(seat),
    'is-boss': seat.role === 'BOSS',
    'is-dead': !seat.alive,
    'is-me': seat.seatNo === mySeatNo.value
  }
}

function roleText(seat) {
  if (isWaiting.value) return seat.owner ? '房主' : '玩家'
  const map = { BOSS: '老板', LOYAL_STAFF: '忠臣', SLAVE_WORKER: '牛马', SPY: '间谍' }
  return seat.role ? map[seat.role] : '身份未知'
}

/** 存款只对本人可见（老板恒空，公账在顶栏） */
function seatMoney(seat) {
  if (seat.seatNo !== mySeatNo.value) return null
  return seat.money ?? room.value?.myMoney ?? null
}

function equipCards(seat) {
  return [seat.weapon, seat.armor, seat.horseDef, seat.horseAtk].filter(Boolean)
}

// ==================== 数据加载 ====================

async function loadRoom(silent = false) {
  const id = roomId.value
  if (!silent && !room.value) loading.value = true
  try {
    const state = await fetchNmsRoom(id)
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
    const invites = await fetchNmsPendingInvites()
    const invite = (invites || []).find((item) => String(item.roomId) === String(roomId.value))
    if (!invite) return false
    const state = await acceptNmsInvite(invite.id)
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
  room.value = state
  if (state.serverTime) {
    nowTick.value = Date.now()
    clockOffset.value = state.serverTime - nowTick.value
  }
  // 选中卡牌失效清理
  if (selectedCard.value && !(state.myHand || []).some((card) => card.uid === selectedCard.value.uid)) {
    selectedCard.value = null
  }
  if (promptSelected.value.length) {
    const valid = new Set((state.myHand || []).map((card) => card.uid))
    promptSelected.value = promptSelected.value.filter((uid) => valid.has(uid))
  }
  if (state.status === 'SETTLED' && previousStatus !== 'SETTLED') {
    overVisible.value = true
  }
  if (['CANCELED', 'ABORTED', 'EXPIRED'].includes(state.status) && previousStatus && previousStatus !== state.status) {
    feedback.info(state.status === 'CANCELED' ? '房间已解散' : '对局已流局')
    setTimeout(backHall, 1200)
  }
  nextTick(scrollLogs)
  nextTick(scrollPlays)
}

async function loadChat() {
  if (mySeatNo.value < 0) return
  try {
    const result = await fetchNmsRoomMessages(roomId.value, { pageNum: 1, pageSize: 50 })
    chatMessages.value = result?.records || []
    nextTick(scrollChat)
  } catch { /* 静默 */ }
}

async function loadQuickMessages() {
  if (quickMessagesLoading.value) return
  quickMessagesLoading.value = true
  try {
    quickMessages.value = await fetchGameQuickMessages('nms') || []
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

/** 桌面出牌区：新牌在右，跟随滚到最右（横向） */
function scrollPlays() {
  if (playsBoxRef.value) playsBoxRef.value.scrollLeft = playsBoxRef.value.scrollWidth
}

// ==================== 动作分发（WS 主通道 + REST 兜底 + 主动确认） ====================

async function dispatch(payload, isReply = false) {
  acting.value = true
  try {
    const sent = isReply ? game.sendNmsReply(roomId.value, payload) : game.sendNmsAct(roomId.value, payload)
    if (sent) {
      window.setTimeout(() => loadRoom(true), 400)
      return
    }
    const state = isReply
      ? await sendNmsReplyRest(roomId.value, payload)
      : await sendNmsActionRest(roomId.value, payload)
    applyState(state)
  } catch (error) {
    feedback.error(error?.message || '操作失败')
  } finally {
    acting.value = false
  }
}

// ---- 出牌阶段 ----

function toggleHand(card) {
  const kind = prompt.value?.kind
  if (kind === 'PLAY') {
    // 空降高管：先点选 2 张要弃的牌
    if (armedSkill.value?.skill.code === 'KONG_JIANG') {
      const index = skillCards.value.indexOf(card.uid)
      if (index >= 0) skillCards.value.splice(index, 1)
      else if (skillCards.value.length < 2) skillCards.value.push(card.uid)
      else feedback.warning('最多选 2 张')
      return
    }
    if (armedSkill.value || borrowVictim.value) return // 目标选择中不参与选牌
    selectedCard.value = selectedCard.value?.uid === card.uid ? null : card
    return
  }
  if (kind === 'DISCARD') {
    toggleIn(promptSelected, card.uid)
    return
  }
  if (kind === 'ALIGN_PICK') {
    dispatch({ choice: 'yes', cardUids: [card.uid] }, true)
    return
  }
  // 响应类询问：点牌即选中（是/否按钮确认）
  if (yesNoPrompt.value) toggleIn(promptSelected, card.uid)
}

function toggleIn(list, uid) {
  const index = list.value.indexOf(uid)
  if (index >= 0) list.value.splice(index, 1)
  else list.value.push(uid)
}

function clickTarget(seat) {
  if (!room.value?.myTurn || !seat.alive) return
  const kind = prompt.value?.kind
  // 技能目标（点选式中枢：替代原 window.prompt 输入座位号）
  if (kind === 'PLAY' && armedSkill.value) {
    if (!targetableSeats.value.has(seat.seatNo)) return
    if (armedSkill.value.skill.code === 'KONG_JIANG' && skillCards.value.length !== 2) {
      feedback.warning('请先在下方点选 2 张要弃置的牌')
      return
    }
    dispatch({
      action: 'use_skill',
      skillCode: armedSkill.value.skill.code,
      targetSeat: seat.seatNo,
      cardUids: armedSkill.value.skill.code === 'KONG_JIANG' ? skillCards.value.slice() : undefined
    })
    cancelArmedSkill()
    return
  }
  // 借刀杀人第二步：选被攻击的对象
  if (kind === 'PLAY' && borrowVictim.value) {
    if (!targetableSeats.value.has(seat.seatNo)) return
    dispatch({
      action: 'play_card',
      cardUids: [borrowVictim.value.card.uid],
      targetSeat: borrowVictim.value.toolSeat,
      targetSeatB: seat.seatNo
    })
    cancelSelect()
    return
  }
  if (kind === 'PLAY' && selectedCard.value) {
    if (!targetableSeats.value.has(seat.seatNo)) return
    if (selectedCard.value.code === 'JIE_DAO_SHA_REN') {
      // 借刀杀人需要两个目标：先点持械者，再点被攻击者
      borrowVictim.value = { card: selectedCard.value, toolSeat: seat.seatNo }
      feedback.info(`目标已选：${seatName(seat.seatNo)}，请点击被攻击的对象`)
      return
    }
    dispatch({
      action: 'play_card',
      cardUids: [selectedCard.value.uid],
      targetSeat: seat.seatNo,
      slot: dismantleJudgePrefer() ? 'JUDGE' : undefined
    })
    cancelSelect()
    return
  }
  if (kind === 'VOTE') {
    if (seat.seatNo === mySeatNo.value || !prompt.value.candidates.includes(seat.seatNo)) return
    replyVote(seat.seatNo)
    return
  }
  if (kind === 'BOSS_FINE') {
    dispatch({ choice: 'yes', payloadSeat: seat.seatNo }, true)
  }
}

function dismantleJudgePrefer() {
  // 甩锅选中时若勾选了"拆判定区"则带上槽位
  return selectedCard.value?.code === 'SHUAI_GUO' && dismantleJudge.value
}

function playSelected() {
  if (!selectedCard.value) return
  if (RESPONSE_ONLY.includes(selectedCard.value.code)) {
    feedback.warning(`【${selectedCard.value.name}】只能在被指定时打出（别人攻击/锦囊指向你时）`)
    return
  }
  const targets = playTargetsFor(selectedCard.value.uid)
  if (targets.length) return // 必须点目标
  dispatch({ action: 'play_card', cardUids: [selectedCard.value.uid] })
  cancelSelect()
}

function cancelSelect() {
  selectedCard.value = null
  dismantleJudge.value = false
  borrowVictim.value = null
}

/** 取消技能待选状态（取消按钮与发动成功后调用） */
function cancelArmedSkill() {
  armedSkill.value = null
  skillCards.value = []
}

function endPlay() {
  dispatch({ action: 'end' })
}

function buyDraw() {
  dispatch({ action: 'buy_draw' })
}

function sellEquip() {
  const mine = room.value?.seats?.find((seat) => seat.seatNo === mySeatNo.value)
  const slot = mine?.horseAtk ? 'HORSE_ATK' : mine?.horseDef ? 'HORSE_DEF'
    : mine?.weapon ? 'WEAPON' : mine?.armor ? 'ARMOR' : null
  if (!slot) {
    feedback.warning('没有可变卖的装备')
    return
  }
  dispatch({ action: 'sell_equip', slot })
}

function useSkill(skill) {
  // 需要目标的技能走"点选玩家"模式（原先用 window.prompt 输座位号，玩家根本不知道谁几号）
  if (skill.code === 'KONG_JIANG') {
    if ((room.value.myHand || []).length < 2) {
      feedback.warning('空降高管需弃 2 张手牌')
      return
    }
    armedSkill.value = { skill }
    skillCards.value = []
    feedback.info('先点选 2 张要弃置的牌，再点击目标玩家')
    return
  }
  if (skill.code === 'GU_QUAN') {
    if (room.value.companyMoney < 1000) {
      feedback.warning('公账余额不足 1000 元')
      return
    }
    armedSkill.value = { skill }
    feedback.info('点击要发牌的目标玩家（公账支付 1000 元，其摸 2 张）')
    return
  }
  // 加薪谈判 / 离职威胁无需选目标（拼点对象由引擎处理）
  dispatch({ action: 'use_skill', skillCode: skill.code })
}

function openTrade() {
  tradeSeat.value = tradeCandidates.value[0] ?? null
  tradeMoney.value = 0
  tradeCards.value = []
  tradeVisible.value = true
}

function toggleTradeCard(card) {
  toggleIn(tradeCards, card.uid)
}

function sendTrade() {
  tradeVisible.value = false
  dispatch({
    action: 'trade',
    targetSeat: tradeSeat.value,
    money: tradeMoney.value || 0,
    cardUids: tradeCards.value
  })
}

// ---- 询问应答 ----

function replyYes() {
  const kind = prompt.value?.kind
  const payload = { choice: 'yes', cardUids: promptSelected.value.slice() }
  if (kind === 'OKR_CHAIN') {
    payload.payloadSeat = prompt.value.suggestTarget
  }
  if (kind === 'RESCUE') {
    // 未点请假牌且可用技能（团队协作）→ 走技能标记
    const pickedQingJia = promptSelected.value.some((uid) => prompt.value.playableCards?.includes(uid))
    if (!pickedQingJia && prompt.value.playableCards?.length) {
      feedback.info('请先点选一张【请假】牌')
      return
    }
    if (!prompt.value.playableCards?.length && promptSelected.value.length === 2) {
      payload.skillCode = 'TUAN_DUI'
    }
  }
  dispatch(payload, true)
  promptSelected.value = []
}

function replyNo() {
  dispatch({ choice: 'no' }, true)
  promptSelected.value = []
}

function replyDiscard() {
  dispatch({ choice: 'yes', cardUids: promptSelected.value.slice() }, true)
  promptSelected.value = []
}

function replyVote(seatNo) {
  dispatch({ choice: 'yes', payloadSeat: seatNo }, true)
}

function pickSkill(code) {
  dispatch({ choice: 'yes', skillCode: code }, true)
}

function replyBossTie(seatNo) {
  dispatch({ choice: 'yes', payloadSeat: seatNo }, true)
}

// ---- 房间管理 ----

async function addBot() {
  busy.value = true
  try {
    const state = await addNmsBot(roomId.value)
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
    applyState(await removeNmsBot(roomId.value, seatNo))
  } catch (error) {
    feedback.error(error?.message || '移除失败')
  } finally {
    busy.value = false
  }
}

async function startGame() {
  busy.value = true
  try {
    const state = await startNmsGame(roomId.value)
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
    await leaveNmsRoom(roomId.value)
    backHall()
  } catch (error) {
    feedback.error(error?.message || '退出失败')
  } finally {
    busy.value = false
  }
}

async function leaveGame() {
  if (!window.confirm('对局中退出将导致整房流局（不计战绩），确定？')) return
  await leave()
}

async function cancel() {
  busy.value = true
  try {
    await cancelNmsRoom(roomId.value)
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
      await inviteNms(roomId.value, user.userId)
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
    const result = await rematchNms(roomId.value)
    if (result?.newRoomId) {
      overVisible.value = false
      router.replace(`/game/nms/room/${result.newRoomId}`)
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
    const message = await sendNmsRoomMessage(roomId.value, normalized)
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

function sendChat() {
  return submitChat(chatInput.value, true)
}

function sendQuickMessage(content) {
  return submitChat(content, false)
}

function backHall() {
  router.replace('/game/nms')
}

// ==================== 帧监听与生命周期 ====================

function onFrame(type, data) {
  if (type === 'ready') {
    if (room.value) loadRoom(true)
    return
  }
  if (!data || String(data.roomId) !== String(roomId.value)) return
  if (type === 'nms.state') {
    lastFrameAt.value = Date.now()
    applyState(data)
    return
  }
  if (type === 'nms.over' && String(data.roomId) === String(roomId.value)) {
    overVisible.value = true
    loadRoom()
    return
  }
  if (type === 'nms.room.event' && String(data.roomId) === String(roomId.value)) {
    loadRoom(true)
    return
  }
  if (type === 'nms.rematch.offered' && String(data.roomId) === String(roomId.value)) {
    loadRoom(true)
    return
  }
  if (type === 'nms.rematch.started' && data.newRoomId) {
    overVisible.value = false
    router.replace(`/game/nms/room/${data.newRoomId}`)
    return
  }
  if (type === 'room.message' && String(data.roomId) === String(roomId.value)) {
    if (!chatMessages.value.some((item) => item.id === data.id)) {
      chatMessages.value.push(data)
      scrollChat()
    }
  }
}

watch(() => game.lastMoveError, (error) => {
  if (error && String(error.roomId) === String(roomId.value)) {
    feedback.error(error.message || '操作失败')
    loadRoom()
  }
})

// 再来一局经 router.replace 跳到新房间：同一路由组件被复用、onMounted 不会再跑，
// 而兜底轮询只在对局进行中拉取——旧房间已结算时不会主动刷新，新房间首个快照帧若先于跳转到达
// 还会因房间号不符被丢弃，页面停在上一局结算界面、聊天也仍是上一局。房间号变化即重新加载。
watch(roomId, (next, prev) => {
  if (!next || next === prev) return
  room.value = null
  roomError.value = ''
  chatMessages.value = []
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
  // 自愈兜底：快照帧 3.5s 未到自动轮询（对局界面绝不因实时链路问题卡死）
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
.nms-room { display:flex;width:min(100%,1440px);min-width:0;flex:1;flex-direction:column;height:calc(100dvh - var(--screen-nav-height));margin-inline:auto;overflow:hidden;padding:13px clamp(12px,2vw,24px) 16px; }
.nms-room__head { display:flex;align-items:center;gap:12px; }
.nms-room__back { display:inline-flex;min-height:36px;padding:0 14px;align-items:center;gap:5px;color:var(--screen-text-secondary);background:var(--screen-bg-card);border:1px solid var(--screen-border-hairline);border-radius:9px;font-size:13px;cursor:pointer; }
.nms-room__head-info { display:flex;min-width:0;flex:1;flex-direction:column; }
.nms-room__head-info h1 { color:var(--screen-text-primary);font-family:var(--portal-serif,var(--screen-font-serif));font-size:clamp(20px,2.5vw,30px);line-height:1.2; }
.nms-room__head-info span { color:var(--screen-text-secondary);font-size:12.5px; }
.nms-room__head-meta { display:flex;flex-wrap:wrap;gap:0 6px; }
.nms-room__head-meta span { white-space:nowrap; }
.nms-room__status { margin-top:8px; }
.nms-room__head-acts { display:flex;flex:0 0 auto;gap:7px; }
.nms-room__head-acts button { min-height:44px;padding:0 12px;color:var(--screen-text-secondary);background:var(--screen-bg-card);border:1px solid var(--screen-border-color);border-radius:999px;font-size:13px;cursor:pointer; }
.nms-room__head-acts button.is-primary { color:var(--screen-text-on-primary);background:var(--screen-color-primary);border-color:transparent;font-weight:700; }
html[data-portal-theme='porcelain'] .nms-room__head-acts button.is-primary {
  color:var(--portal-on-primary);background:var(--portal-primary);
}
html[data-portal-theme='porcelain'] .nms-room__head-acts button.is-primary:is(:hover,:active):not(:disabled) {
  background:var(--portal-primary-hover);
}
html[data-portal-theme='porcelain'] .nms-room__head-acts button.is-primary:disabled { opacity:.55;cursor:not-allowed; }
.nms-room__head-acts button.is-active { color:var(--screen-color-cinnabar);border-color:var(--screen-color-cinnabar); }
.nms-room__hint { padding:40px 0;color:var(--screen-text-secondary);font-size:14px;text-align:center; }
.nms-hint-line { margin:0;color:var(--screen-text-secondary);font-size:12px; }
.nms-room__body { display:grid;flex:1;min-height:0;grid-template-columns:minmax(0,1fr);gap:12px;margin-top:10px; }
.nms-room__body.has-chat { grid-template-columns:minmax(0,1fr) 300px; }
.nms-room__table { display:flex;min-width:0;min-height:0;flex:1;flex-direction:column;gap:10px;padding:14px 16px;background:var(--screen-bg-card);border:1px solid var(--screen-border-hairline);border-radius:14px;overflow:auto; }
/* 顶栏 */
.nms-room__topbar { display:flex;flex-wrap:wrap;align-items:center;gap:14px;padding:8px 12px;background:var(--screen-bg-soft,#f4efe4);border-radius:10px;font-size:12px; }
.nms-room__company i,.nms-room__event i { margin-right:5px;color:var(--screen-text-secondary);font-style:normal;font-size:12px; }
.nms-room__company b { color:var(--screen-color-gold,#c49e62);font-size:15px; }
.nms-room__event b { color:var(--screen-text-primary); }
.nms-room__event small { margin-left:7px;color:var(--screen-text-secondary); }
.nms-room__piles { margin-left:auto;color:var(--screen-text-secondary); }
/* 席位 */
.nms-room__seats { display:grid;grid-template-columns:repeat(auto-fit,minmax(230px,1fr));gap:9px; }
.nms-room__seat { position:relative;display:flex;flex-direction:column;gap:6px;padding:9px 10px;background:var(--screen-bg-soft,#f4efe4);border:1.5px solid var(--screen-border-hairline);border-radius:11px;transition:border-color .15s ease,box-shadow .15s ease,opacity .2s ease;cursor:default; }
.nms-room__seat.is-turn { outline:2px solid var(--portal-accent,var(--screen-color-cinnabar));outline-offset:-2px; }
.nms-room__seat.is-boss { border-color:var(--screen-color-gold,#c49e62); }
.nms-room__seat.is-dead { filter:grayscale(.7); }
.nms-room__seat.is-me { background:var(--screen-bg-card); }
.nms-room__seat.is-targetable { border-color:var(--screen-color-indigo);cursor:pointer;box-shadow:0 0 0 3px var(--screen-color-indigo-soft); }
.nms-room__seat.is-targetable:hover { border-color:var(--portal-accent,var(--screen-border-focus)); }
.nms-room__seat-user { display:flex;align-items:center;gap:8px; }
.nms-room__remove { min-height:48px;border-radius:8px;background:transparent;border:1px solid var(--screen-border-color);font-size:13px;color:var(--screen-text-secondary);cursor:pointer; }
/* 公共区域头像可点（弹资料卡，与聊天同款）；选目标态仍按座位卡拾取 */
.nms-room__seat-user .app-avatar.is-clickable,
.nms-room__chat-row .app-avatar.is-clickable,
.nms-room__over-seat .app-avatar.is-clickable { cursor:pointer; }
.nms-room__seat-copy { display:flex;min-width:0;flex:1;flex-direction:column;gap:1px; }
.nms-room__seat-copy strong { overflow:hidden;color:var(--screen-text-primary);font-size:13px;text-overflow:ellipsis;white-space:nowrap; }
.nms-room__crown { margin-left:4px;padding:1px 5px;color:var(--screen-color-warning);background:var(--screen-color-warning-soft);border-radius:999px;font-size:9.5px;font-style:normal; }
.nms-room__bot { margin-left:4px;padding:1px 5px;color:var(--screen-color-indigo);background:var(--screen-color-indigo-soft);border-radius:999px;font-size:9.5px;font-style:normal; }
.nms-room__seat-line { display:flex;flex-wrap:wrap;gap:5px;font-size:11px; }
.nms-room__role { font-style:normal;font-weight:700;color:var(--screen-text-secondary); }
.nms-room__role.is-boss { color:var(--screen-color-warning); }
.nms-room__role.is-loyal_staff { color:var(--screen-color-success); }
.nms-room__role.is-slave_worker { color:var(--screen-color-cinnabar); }
.nms-room__role.is-spy { color:var(--screen-color-indigo); }
.nms-room__hp { color:var(--screen-color-danger);font-style:normal;font-weight:700; }
.nms-room__debt { color:#141824;background:var(--screen-color-danger);border-radius:999px;font-size:9.5px;font-style:normal;padding:1px 6px; }
.nms-room__dead { color:var(--screen-text-placeholder);font-style:normal; }
.nms-room__money { color:var(--screen-color-warning);font-size:10.5px; }
.nms-room__seat-zones { display:flex;flex-wrap:wrap;align-items:center;gap:6px; }
.nms-room__handcount { color:var(--screen-text-secondary);font-size:11px; }
.nms-room__seat-badges { position:absolute;top:-9px;right:10px;display:flex;gap:4px; }
.nms-room__turn-pill { padding:2px 9px;color:#141824;background:var(--screen-color-cinnabar);border-radius:999px;font-size:10.5px;font-style:normal;font-weight:700; }
.nms-room__voted { padding:2px 9px;color:#141824;background:var(--screen-color-success);border-radius:999px;font-size:10.5px;font-style:normal;font-weight:700; }
/* 中央桌面出牌区 */
.nms-room__plays { display:flex;flex-direction:column;gap:5px;padding:8px 10px 4px;background-color:var(--screen-bg-wash);background-image:var(--screen-paper-noise);border:1px solid var(--screen-border-hairline);border-radius:12px; }
.nms-room__plays-head { display:flex;align-items:baseline;gap:8px;padding:0 2px; }
.nms-room__plays-head strong { color:var(--screen-text-primary);font-size:12.5px; }
.nms-room__plays-head small { color:var(--screen-text-secondary);font-size:12px; }
.nms-room__plays-list { display:flex;align-items:stretch;gap:9px;min-height:128px;overflow-x:auto;padding:2px 2px 6px;scrollbar-width:thin; }
.nms-room__play { display:flex;flex:0 0 auto;flex-direction:column;gap:4px;padding:6px 8px 5px;background:var(--screen-bg-card);border:1px solid var(--screen-border-hairline);border-radius:10px; }
.nms-room__play.is-latest { border-color:var(--screen-color-cinnabar-border,rgba(179,52,42,.6));box-shadow:0 3px 12px var(--screen-color-cinnabar-shadow,rgba(179,52,42,.2)); }
.nms-room__play-who { overflow:hidden;max-width:132px;color:var(--screen-text-secondary);font-size:10.5px;font-weight:700;text-overflow:ellipsis;white-space:nowrap; }
.nms-room__play.is-mine .nms-room__play-who { color:var(--screen-color-cinnabar); }
.nms-room__play-cards { min-height:88px;align-items:center;justify-content:center; }
.nms-room__play-verb { color:var(--screen-text-placeholder);font-size:10px;text-align:center; }
/* 等待区 */
.nms-room__waiting { display:flex;flex-direction:column;gap:8px; }
.nms-room__slot { display:grid;min-height:64px;place-items:center;color:var(--screen-text-placeholder);background:var(--screen-bg-soft,#f4efe4);border:1px dashed var(--screen-border-hairline);border-radius:11px;font-size:12px;cursor:pointer; }
/* 我的区域 */
.nms-room__mine { display:flex;flex-direction:column;gap:9px;padding:12px;background:var(--screen-bg-soft,#f4efe4);border:1.5px solid var(--screen-border-hairline);border-radius:12px; }
.nms-room__mine.is-turn { border-color:var(--screen-color-cinnabar); }
.nms-room__mine-bar { display:flex;flex-wrap:wrap;align-items:center;gap:10px; }
.nms-room__mine-bar strong { color:var(--screen-text-primary);font-size:14.5px; }
.nms-room__mine-bar > span { color:var(--screen-text-secondary);font-size:12.5px; }
.nms-room__myskills { display:flex;gap:5px; }
.nms-room__myskills i { padding:2px 8px;color:var(--screen-color-indigo);background:#152342;border:1px solid #bbcdff66;border-radius:999px;font-size:12px;font-style:normal;cursor:help;-webkit-touch-callout:none;user-select:none; }
/* 技能详情弹层（与卡牌弹层同款纸质风；宽度上限 240px，高度随内容自适应） */
.nms-room__skill-pop {
  position:fixed;z-index:9100;width:min(240px,calc(100vw - 20px));padding:9px 11px 10px;
  color:var(--screen-text-regular);background-color:var(--screen-bg-card);background-image:var(--screen-paper-noise);
  border:1px solid var(--screen-border-color);border-radius:11px;box-shadow:var(--screen-shadow-elevated);
  pointer-events:none;
}
.nms-room__skill-pop::after {
  content:'';position:absolute;left:var(--pop-caret,50%);bottom:-5px;width:9px;height:9px;
  background:var(--screen-bg-card);border-right:1px solid var(--screen-border-color);border-bottom:1px solid var(--screen-border-color);
  transform:translateX(-50%) rotate(45deg);
}
.nms-room__skill-pop.is-below::after {
  bottom:auto;top:-5px;border:0;border-left:1px solid var(--screen-border-color);border-top:1px solid var(--screen-border-color);
}
.nms-room__skill-pop header { display:flex;align-items:center;gap:7px; }
.nms-room__skill-pop strong { color:var(--screen-text-primary);font-size:13.5px; }
.nms-room__skill-pop em {
  margin-left:auto;padding:1px 6px;color:var(--screen-text-on-primary);background:var(--screen-color-indigo);border-radius:999px;
  font-size:10px;font-style:normal;font-weight:700;white-space:nowrap;
}
.nms-room__skill-pop p {
  margin:5px 0 0;padding-top:6px;border-top:1px dashed var(--screen-border-color);
  color:var(--screen-text-regular);font-size:12px;line-height:1.6;word-break:break-word;
}
html[data-portal-theme='porcelain'] .nms-room__skill-pop {
  --screen-bg-card:var(--porcelain-overlay);
  font-family:var(--screen-font-sans);
  border-radius:var(--porcelain-control-radius);
}
html[data-portal-theme='porcelain'] .nms-room__skill-pop em {
  color:var(--portal-ember);background:var(--portal-accent-soft);
}
/* 询问提示 */
.nms-room__prompt { display:flex;flex-wrap:wrap;align-items:center;gap:10px;padding:9px 12px;color:var(--screen-color-warning);background:var(--screen-color-warning-soft);border:1px solid var(--screen-color-gold);border-radius:10px;font-size:13px;font-weight:600; }
.nms-room__prompt-acts { display:flex;flex-wrap:wrap;align-items:center;gap:8px;margin-left:auto; }
.nms-room__prompt-tip { color:var(--screen-text-secondary);font-size:11.5px;font-weight:400; }
.nms-room__prompt-acts button { min-height:32px;padding:0 14px;color:var(--screen-text-primary);background:var(--screen-bg-card);border:1.5px solid var(--screen-border-color);border-radius:8px;font-size:12.5px;font-weight:700;cursor:pointer; }
.nms-room__prompt-acts button.is-danger { color:var(--screen-text-on-primary);background:var(--screen-color-danger);border-color:transparent; }
.nms-room__prompt-acts button.is-primary { color:var(--screen-text-on-primary);background:var(--screen-color-indigo);border-color:transparent; }
.nms-room__prompt-acts button:disabled { opacity:.45;cursor:not-allowed; }
/* 出牌操作条 */
.nms-room__acts { display:flex;flex-wrap:wrap;align-items:center;gap:9px;min-height:42px; }
.nms-room__acts-tip { color:var(--screen-text-secondary);font-size:12.5px; }
.nms-room__acts button { min-height:38px;padding:0 15px;color:var(--screen-text-primary);background:var(--screen-bg-card);border:1.5px solid var(--screen-border-color);border-radius:10px;font-size:13px;font-weight:700;cursor:pointer;transition:transform .13s ease,box-shadow .13s ease; }
.nms-room__acts button.is-play { color:var(--screen-text-on-primary);background:var(--screen-color-cinnabar);border-color:transparent;box-shadow:0 5px 14px var(--screen-color-cinnabar-shadow,rgba(179,52,42,.24)); }
.nms-room__acts button.is-end { color:var(--screen-text-secondary);background:var(--screen-bg-card); }
.nms-room__acts button.is-skill { color:var(--screen-color-indigo);border-color:var(--screen-color-indigo); }
.nms-room__acts button:disabled { opacity:.42;cursor:not-allowed; }
.nms-room__acts button:not(:disabled):hover { transform:translateY(-1px); }
/* 手牌 */
.nms-room__hand { min-height:100px; }
/* 右栏 */
.nms-room__side { display:flex;min-height:0;flex-direction:column;gap:10px;margin:0;padding:0;background:transparent;color:inherit;font:inherit; }
.nms-room__logs,.nms-room__chat { display:flex;flex-direction:column;min-height:0;background:var(--screen-bg-card);border:1px solid var(--screen-border-hairline);border-radius:12px;overflow:hidden; }
/* 互换后：聊天在上（带输入框，多分一点高度），战报在下 */
.nms-room__chat { flex:1.2; }
.nms-room__logs { flex:1; }
.nms-room__logs header,.nms-room__chat header { display:flex;padding:9px 13px;align-items:center;justify-content:space-between;gap:8px;border-bottom:1px solid var(--screen-border-hairline); }
.nms-room__logs strong,.nms-room__chat strong { color:var(--screen-text-primary);font-size:13px; }
.nms-room__log-list { flex:1;min-height:0;padding:9px 12px;overflow-y:auto; }
.nms-room__log-list p { margin:0 0 6px;color:var(--screen-text-secondary);font-size:11.5px;line-height:1.5; }
.nms-room__log-list p.is-damage { color:var(--screen-color-danger); }
.nms-room__log-list p.is-heal { color:var(--screen-color-success); }
.nms-room__log-list p.is-money { color:var(--screen-color-warning); }
.nms-room__log-list p.is-death { color:#fff;background:rgba(26,26,26,.82);border-radius:7px;padding:4px 8px;font-weight:700; }
.nms-room__log-list p.is-system { color:var(--screen-text-placeholder); }
.nms-room__chat-list { flex:1;min-height:0;padding:10px 12px;overflow-y:auto; }
.nms-room__chat-item { display:flex;margin-bottom:12px; }
.nms-room__chat-item.is-mine { justify-content:flex-end; }
.nms-room__chat-body { display:flex;min-width:0;max-width:100%;flex-direction:column;gap:3px;align-items:flex-start; }
.nms-room__chat-item.is-mine .nms-room__chat-body { align-items:flex-end; }
/* 头像与气泡同一行（昵称独占上一行）；我的消息整行镜像 */
.nms-room__chat-row { display:flex;min-width:0;max-width:100%;align-items:flex-start;gap:8px; }
.nms-room__chat-item.is-mine .nms-room__chat-row { flex-direction:row-reverse; }
.nms-room__chat-meta { display:flex;align-items:baseline;gap:6px;padding:0 2px; }
.nms-room__chat-meta b { color:var(--screen-text-secondary);font-size:11px; }
.nms-room__chat-item.is-mine .nms-room__chat-meta b { color:var(--screen-color-cinnabar); }
.nms-room__chat-meta i { color:var(--screen-text-placeholder);font-size:10px;font-style:normal; }
.nms-room__chat-item p { display:inline-block;margin:0;padding:6px 10px;font-size:12.5px;max-width:100%; }
.nms-room__chat-form { display:flex;gap:7px;padding:9px 11px;border-top:1px solid var(--screen-border-hairline); }
/* 弹层 */
.nms-room__mask { position:fixed;inset:0;z-index:9060;display:grid;place-items:center;padding:18px;background:rgba(26,26,26,.5); }
.nms-room__trade { display:flex;width:min(560px,100%);max-height:86vh;flex-direction:column;gap:10px;padding:20px;background:var(--screen-bg-card);border-radius:16px;box-shadow:0 18px 48px rgba(26,26,26,.25);overflow-y:auto; }
.nms-room__trade strong { color:var(--screen-text-primary);font-size:16px; }
.nms-room__trade select,.nms-room__trade label { color:var(--screen-text-primary);font-size:13px; }
.nms-room__trade :is(input, select) { color:var(--screen-text-primary);background:var(--screen-bg-soft); }
.nms-room__trade label input { margin-left:6px;width:110px;min-height:32px;padding:0 9px;border:1px solid var(--screen-border-hairline);border-radius:8px; }
.nms-room__trade-acts { display:flex;justify-content:flex-end;gap:9px; }
.nms-room__trade-acts button { min-height:36px;padding:0 17px;border:1px solid var(--screen-border-hairline);border-radius:9px;background:transparent;font-size:12.5px;cursor:pointer;color:var(--screen-text-secondary); }
.nms-room__trade-acts button.is-primary { color:var(--screen-text-on-primary);background:var(--screen-color-cinnabar);border-color:transparent;font-weight:700; }
.nms-room__over { display:flex;width:min(560px,100%);max-height:86vh;padding:22px;flex-direction:column;gap:13px;overflow-y:auto;background:var(--screen-bg-card);border-radius:16px;box-shadow:0 18px 48px rgba(26,26,26,.25); }
.nms-room__over-title { color:var(--screen-text-secondary);font-size:22px;font-weight:800;text-align:center; }
.nms-room__over-title.is-win { color:var(--screen-color-cinnabar); }
.nms-room__over-sub { margin:0;color:var(--screen-text-secondary);font-size:12px;text-align:center; }
.nms-room__over-seats { display:flex;flex-direction:column;gap:7px; }
.nms-room__over-seat { display:flex;align-items:center;gap:11px;padding:9px 11px;background:var(--screen-bg-soft,#f4efe4);border:1px solid var(--screen-border-hairline);border-radius:11px; }
.nms-room__over-seat.is-win { border-color:var(--screen-color-cinnabar-border,rgba(179,52,42,.45)); }
.nms-room__over-seat.is-dead { filter:grayscale(.8); }
.nms-room__over-user { display:flex;flex:1;flex-direction:column; }
.nms-room__over-user strong { color:var(--screen-text-primary);font-size:12.5px; }
.nms-room__over-user small { color:var(--screen-text-secondary);font-size:10.5px; }
.nms-room__over-win { color:var(--screen-color-gold,#c49e62);font-size:14px;font-style:normal;font-weight:800; }
.nms-room__over-acts { display:flex;justify-content:center;gap:10px; }
.nms-room__over-acts button { min-height:36px;padding:0 20px;color:var(--screen-text-secondary);background:transparent;border:1px solid var(--screen-border-hairline);border-radius:10px;font-size:12.5px;cursor:pointer; }
.nms-room__over-acts button.is-primary { color:var(--screen-text-on-primary);background:var(--screen-color-cinnabar);border-color:transparent;font-weight:700; }

html[data-portal-theme='tech'] .nms-room__head-info h1 { font-family:var(--portal-sans); }
html[data-portal-theme='tech'] .nms-room :is(.nms-room__head-meta,.nms-room__company b,.nms-room__piles) { font-family:var(--portal-mono); }
html[data-portal-theme='tech'] .nms-room :is(.nms-room__back,.nms-room__head-acts button,.nms-room__table,.nms-room__seat,.nms-room__mine,.nms-room__topbar,.nms-room__chat) { border-radius:8px; }
html[data-portal-theme='tech'] .nms-room__topbar { box-shadow:inset 2px 0 var(--portal-accent); }
html[data-portal-theme='tech'] .nms-room__seat.is-turn { background:var(--portal-accent-soft); }

@media (prefers-reduced-motion: no-preference) {
  .nms-room__play.is-latest { animation:nms-latest-play 470ms var(--portal-motion-ease,ease-out); }
  .nms-room__seat.is-turn::after {
    position:absolute;inset:0;content:'';pointer-events:none;
    border:1px solid var(--portal-accent,var(--screen-color-accent));border-radius:inherit;
    animation:nms-turn-in 310ms ease-out forwards;
  }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .nms-room__seat.is-turn::after {
    border-color:transparent;
    background:radial-gradient(ellipse at left,color-mix(in srgb,var(--portal-accent) 30%,transparent),transparent 75%);
    transform-origin:left center;
    animation:nms-ink-turn-in 480ms var(--portal-motion-ease,ease-out) forwards;
  }
  @keyframes nms-latest-play { from { opacity:.4; translate:9px 0; } to { opacity:1; translate:0 0; } }
  @keyframes nms-turn-in {
    from { opacity:.65; }
    to { opacity:0; transform:scale(1.025); }
  }
  @keyframes nms-ink-turn-in { from { opacity:.8;transform:scaleX(.35); } to { opacity:0;transform:scaleX(1); } }
}

@media (prefers-reduced-motion: reduce) {
  .nms-room__seat,.nms-room__acts button { transition:none; }
  .nms-room__acts button:not(:disabled):hover { transform:none; }
}

@media (max-width: 900px) {
  .nms-room { height:auto;min-height:0;overflow:visible;padding:12px 12px 16px; }
  .nms-room__mine :deep(.nms-room__hand) { padding-top:20px; }
  .nms-room__mine :deep(.nms-room__hand .nms-cards__name) { white-space:normal;letter-spacing:0;line-height:1.2; }
  .nms-room__table { overflow:visible;padding:12px; }
}

@media (max-width: 767px) {
  .nms-room__head { flex-wrap:wrap;gap:8px; }
  .nms-room__head-info { flex:1 0 108px; }
  .nms-room__head-acts { max-width:100%;flex-wrap:wrap;margin-inline-start:auto; }
  .nms-room__head-acts button,.nms-room__acts button,.nms-room__prompt-acts button { min-height:44px; }
}
html[data-portal-theme='tech'] .nms-room__over { border-radius:8px; }
</style>
