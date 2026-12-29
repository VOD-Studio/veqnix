<template>
  <div class="vx-chatroom" @click="closePopups">
    <!-- 顶部液态玻璃栏（1:1 复刻 AppGroup / AppDirect） -->
    <header class="vx-cr-top">
      <VxGlass tag="button" type="button" class="vx-top-circle vx-tap" :radius="23" aria-label="返回消息" @click="goBack('/chat')">
        <VxIcon name="chevron-left" :size="24" />
      </VxGlass>

      <VxGlass tag="button" type="button" class="vx-cr-title-pill vx-tap" :radius="23" @click="openHeaderTarget">
        <div class="vx-cr-pill-inner">
          <VxAvatar v-if="!isGroup" :src="peerAvatar" :name="roomTitle" :size="30" />
          <div class="vx-cr-pill-copy">
            <div class="vx-cr-pill-name">{{ roomTitle }}<span v-if="!isGroup && currentConv?.peerBot" class="vx-cr-bot-tag">AI</span></div>
            <div v-if="roomSubtitle" class="vx-cr-pill-sub">{{ roomSubtitle }}</div>
          </div>
        </div>
      </VxGlass>

      <VxGlass tag="button" type="button" class="vx-top-circle vx-tap" :radius="23" :aria-label="isGroup ? '群资料' : '朋友主页'" @click="openHeaderTarget">
        <VxIcon name="ellipsis" :size="20" />
      </VxGlass>
    </header>

    <!-- 顶部浮条：断网条（AppOffline）或群公告/置顶条（AppGroup） -->
    <div v-if="!online || !im.connected" class="vx-cr-banner-wrap">
      <VxGlass class="vx-cr-banner" :radius="22">
        <div class="vx-cr-banner-inner">
          <VxIcon name="wifi-off" :size="18" />
          <span>{{ !online ? '断网了，先看已经收到的' : '正在重连聊天服务…' }}</span>
        </div>
      </VxGlass>
    </div>
    <div v-else-if="isGroup && bannerText" class="vx-cr-banner-wrap">
      <VxGlass tag="button" type="button" class="vx-cr-banner vx-tap" :radius="22" @click="openHeaderTarget">
        <div class="vx-cr-banner-inner">
          <VxIcon name="pin" :size="16" style="color: var(--on);" />
          <span class="vx-ellipsis" style="flex: 1; text-align: left;">{{ bannerText }}</span>
          <VxIcon name="chevron-right" :size="16" style="color: var(--sub);" />
        </div>
      </VxGlass>
    </div>

    <!-- 消息滚动区 -->
    <div ref="listRef" class="vx-cr-messages" @scroll.passive="onListScroll">
      <div v-if="im.currentHasMore" class="vx-cr-more">
        <button type="button" class="vx-btn-soft sm" :disabled="im.loadingOlder" @click="loadMoreOlder">
          {{ im.loadingOlder ? '加载中…' : '看更早的消息' }}
        </button>
      </div>

      <div v-if="im.loadingMessages && !messages.length" class="vx-cr-skel">
        <div class="vx-skel" style="height: 46px; width: 62%; border-radius: 20px;"></div>
        <div class="vx-skel" style="height: 46px; width: 54%; border-radius: 20px; align-self: flex-end;"></div>
        <div class="vx-skel" style="height: 140px; width: 70%; border-radius: 20px;"></div>
      </div>

      <template v-for="(msg, idx) in messages" :key="msg.msgId || msg.clientMsgId || idx">
        <!-- 时间分隔 -->
        <div v-if="showTimestamp(msg, idx)" class="vx-cr-time">
          {{ formatMsgTime(msg.createTime) }}
        </div>

        <!-- 系统提示 / 撤回 / 拍一拍 -->
        <div v-if="isSystemMessage(msg)" class="vx-cr-sys">
          {{ formatSystemText(msg) }}
        </div>

        <!-- 常规气泡行 -->
        <div v-else class="vx-msg-row" :class="{ 'is-mine': isMine(msg), 'is-failed': msg.failed }">
          <button
            v-if="!isMine(msg) && isGroup"
            type="button"
            class="vx-msg-av vx-tap"
            @click.stop="openSender(msg)"
            @dblclick.stop="patSender(msg)"
          >
            <VxAvatar :src="senderAvatar(msg)" :name="senderName(msg)" :size="34" :online="senderOnline(msg)" />
          </button>

          <div class="vx-msg-col">
            <!-- 群聊他人昵称 + 跨站站点名 -->
            <div v-if="!isMine(msg) && isGroup" class="vx-msg-sender">
              <span>{{ senderName(msg) }}</span>
              <span v-if="msg.remoteDomain || msg.federationDomain" class="vx-msg-fed"> · {{ msg.remoteDomain || msg.federationDomain }}</span>
            </div>

            <!-- 气泡主体（点按弹出快捷操作：回应/引用/撤回/收藏/删除） -->
            <div class="vx-msg-wrap" @click.stop="toggleMsgMenu(msg)">
              <!-- 游戏对局邀请卡片（msgType=7，支持私聊与群聊机器人代开房间） -->
              <GameInviteCard
                v-if="gameInviteOf(msg)"
                :invite="gameInviteOf(msg)"
                @click.stop
                @open="openGameInvite(gameInviteOf(msg))"
              />

              <!-- 外站跨站机器人卡片 -->
              <FederationCard
                v-else-if="msg.federationCard && !msg.revoked"
                :message="msg"
                :read-only="Boolean(currentConv?.federation?.archived)"
                @click.stop
              />

              <!-- 群机器人高风险操作确认卡片（msgType=13） -->
              <div v-else-if="botConfirmOf(msg)" class="vx-bot-confirm" @click.stop>
                <div class="vx-bot-confirm__head">
                  <strong>{{ botConfirmOf(msg).title || '操作确认' }}</strong>
                  <span>待确认</span>
                </div>
                <p v-if="botConfirmOf(msg).preview" class="vx-bot-confirm__desc">{{ botConfirmOf(msg).preview }}</p>
                <div class="vx-bot-confirm__foot">
                  <button v-if="botConfirmOf(msg).allowed" type="button" class="vx-btn-solid sm vx-tap" @click="confirmBotActionMsg(botConfirmOf(msg))">
                    确认执行
                  </button>
                  <span class="vx-caption">3 分钟内有效 · 忽略即取消</span>
                </div>
              </div>

              <!-- 歌曲分享卡片（AppDirect 1:1 复刻：可直接播放和暂停） -->
              <div v-else-if="musicCard(msg)" class="vx-music-card" :class="{ 'is-own': isMine(msg) }">
                <div class="vx-mc-cover">
                  <img v-if="musicCard(msg).cover" :src="musicCard(msg).cover" alt="" />
                  <div v-else class="vx-mc-art"><VxGlassIcon name="music" :size="48" /></div>
                  <button
                    type="button"
                    class="vx-mc-play vx-tap"
                    aria-label="播放或暂停歌曲"
                    @click.stop="toggleSharedMusic(musicCard(msg))"
                  >
                    <VxIcon :name="isMusicPlaying(musicCard(msg)) ? 'pause' : 'play'" :size="20" />
                  </button>
                </div>
                <div class="vx-mc-info">
                  <div class="vx-section vx-ellipsis">{{ musicCard(msg).title }}</div>
                  <div class="vx-caption vx-ellipsis">{{ musicCard(msg).artist || '分享了一首歌' }}</div>
                  <div class="vx-mc-prog">
                    <span class="vx-mc-track">
                      <span class="vx-mc-bar" :style="{ width: musicProgress(musicCard(msg)) }"></span>
                    </span>
                    <span class="vx-caption">{{ musicCard(msg).duration || '0:00' }}</span>
                  </div>
                </div>
              </div>

              <!-- 图片 / 多图叠放（SPEC §6.6） -->
              <div v-else-if="msgImages(msg).length" class="vx-img-msg" :class="{ 'is-stack': msgImages(msg).length > 1 }">
                <img
                  v-for="(imUrl, i) in msgImages(msg).slice(0, 3)"
                  :key="i"
                  :src="imUrl"
                  alt=""
                  class="vx-chat-photo"
                  :class="msgImages(msg).length > 1 ? `is-st-${i}` : ''"
                  @click.stop="lightboxUrl = imUrl"
                />
                <span v-if="msgImages(msg).length > 3" class="vx-stack-more">+{{ msgImages(msg).length - 3 }}</span>
              </div>

              <!-- 语音气泡（含波形 + 未听小点 + 语音转文字） -->
              <div v-else-if="Number(msg.msgType) === 3" class="vx-bubble vx-voice-bubble" :class="isMine(msg) ? 'is-own' : 'is-other'" @click.stop="playVoice(msg)">
                <VxIcon :name="playingVoiceId === msg.msgId ? 'pause' : 'play'" :size="16" />
                <div class="vx-waveform" aria-hidden="true">
                  <span v-for="(h, bi) in voiceBars" :key="bi" :style="{ height: `${h}px` }" :class="{ 'is-on': playingVoiceId === msg.msgId }"></span>
                </div>
                <span class="vx-caption" style="color: inherit;">{{ voiceDuration(msg) }}</span>
                <span v-if="!isMine(msg) && !playedVoiceSet.has(String(msg.msgId))" class="vx-voice-unread"></span>
                <div v-if="transcriptions[msg.msgId]" class="vx-voice-text">{{ transcriptions[msg.msgId] }}</div>
              </div>

              <!-- 文件卡片 -->
              <div v-else-if="Number(msg.msgType) === 9" class="vx-bubble vx-file-bubble" :class="isMine(msg) ? 'is-own' : 'is-other'" @click.stop="downloadFile(msg)">
                <VxGlassIcon name="file" :size="36" />
                <div style="min-width: 0; flex: 1;">
                  <div class="vx-row-title vx-ellipsis">{{ fileMeta(msg).name }}</div>
                  <div class="vx-caption">{{ fileMeta(msg).sizeText }}</div>
                </div>
              </div>

              <!-- 视频消息 -->
              <div v-else-if="Number(msg.msgType) === 6" class="vx-video-msg">
                <video :src="videoUrl(msg)" controls playsinline preload="metadata"></video>
              </div>

              <!-- 文字 / 引用气泡（自动识别 Markdown 富文本） -->
              <div v-else class="vx-bubble" :class="[isMine(msg) ? 'is-own' : 'is-other', { 'is-markdown': hasChatMarkdown(displayText(msg)) }]">
                <div v-if="quoteOf(msg)" class="vx-quote-box">
                  <span class="vx-caption vx-quote-who">{{ quoteOf(msg).sender }}</span>
                  <span class="vx-caption vx-quote-txt">{{ quoteOf(msg).text }}</span>
                </div>
                <ChatMarkdown v-if="hasChatMarkdown(displayText(msg))" :text="displayText(msg)" />
                <div v-else class="vx-msg-text">{{ displayText(msg) }}</div>
              </div>
            </div>

            <!-- 表情回应（单聊 + 普通群 + 跨站群，对接新合入的 feat/im-message-reactions） -->
            <div v-if="reactionsOf(msg).length" class="vx-reactions">
              <button
                v-for="r in reactionsOf(msg)"
                :key="r.emoji"
                type="button"
                class="vx-react-chip vx-tap"
                :class="{ 'is-me': r.mine }"
                @click.stop="toggleReaction(msg, r.emoji, !r.mine)"
              >
                <span>{{ r.emoji }}</span>
                <span class="vx-react-cnt">{{ r.count }}</span>
              </button>
            </div>

            <!-- 已读状态（私聊自己最后一条） -->
            <div v-if="!isGroup && isMine(msg) && idx === messages.length - 1 && !msg.failed && !msg.pending && msg.readStatus === 1" class="vx-read-tag">
              已读
            </div>

            <!-- 发送失败 / 排队重发（AppOffline 1:1 文案） -->
            <button
              v-if="msg.failed"
              type="button"
              class="vx-resend-row"
              @click.stop="resendMessage(msg)"
            >
              <VxIcon name="rotate-cw" :size="14" />
              <span>{{ queuedIds.has(msg.clientMsgId) ? '连上网就自动发' : '没发出去，点这里重发' }}</span>
            </button>
          </div>
        </div>
      </template>

      <!-- 正在输入（单聊气泡点 / 群聊人名提示） -->
      <div v-if="typingNames.length" class="vx-typing-row">
        <div v-if="!isGroup" class="vx-bubble is-other vx-typing-dots" aria-label="对方正在输入">
          <span></span><span></span><span></span>
        </div>
        <div v-else class="vx-caption">{{ typingNames.join('、') }}正在输入</div>
      </div>
    </div>

    <!-- 引用预览条 -->
    <div v-if="replyTarget" class="vx-reply-bar">
      <VxGlass class="vx-reply-glass" kind="thick" :radius="18">
        <div class="vx-reply-inner">
          <div style="min-width: 0; flex: 1;">
            <div class="vx-caption">回复 {{ senderName(replyTarget) }}</div>
            <div class="vx-callout vx-ellipsis">{{ displayText(replyTarget) }}</div>
          </div>
          <button type="button" class="vx-reply-close" aria-label="取消引用" @click="replyTarget = null">
            <VxIcon name="x" :size="18" />
          </button>
        </div>
      </VxGlass>
    </div>

    <!-- 2×4 液态玻璃附件面板（从 tint 加号长出，SPEC §6.6 & §7） -->
    <Transition name="vx-attach-pop">
      <div v-if="attachOpen" class="vx-attach-wrap" @click.stop>
        <VxGlass class="vx-attach-panel" kind="thick" :radius="34">
          <div class="vx-attach-grid">
            <button v-for="item in attachItems" :key="item.key" type="button" class="vx-attach-cell vx-tap" @click="handleAttach(item.key)">
              <VxGlassIcon :name="item.icon" :size="50" />
              <span class="vx-caption" style="color: var(--ink);">{{ item.label }}</span>
            </button>
          </div>
        </VxGlass>
      </div>
    </Transition>

    <!-- 表情/贴纸面板 -->
    <Transition name="vx-attach-pop">
      <div v-if="emojiOpen" class="vx-attach-wrap" @click.stop>
        <VxGlass class="vx-emoji-panel" kind="thick" :radius="30">
          <div class="vx-emoji-inner">
            <div class="vx-emoji-quick">
              <button v-for="em in quickEmojis" :key="em" type="button" class="vx-em-btn vx-tap" @click="insertEmoji(em)">{{ em }}</button>
            </div>
            <div v-if="stickers.length" class="vx-sticker-grid">
              <button v-for="st in stickers.slice(0, 12)" :key="st.url || st" type="button" class="vx-st-btn vx-tap" @click="sendSticker(st.url || st)">
                <img :src="resolveMediaUrl(st.url || st)" alt="" />
              </button>
            </div>
          </div>
        </VxGlass>
      </div>
    </Transition>

    <!-- 录音待发试听条（支持试听 / 取消 / 发送，不直接发送） -->
    <footer v-if="voicePreview" class="vx-cr-composer" @click.stop>
      <VxGlass class="vx-input-pill vx-voice-preview-pill" :radius="24">
        <div class="vx-voice-preview-inner">
          <button type="button" class="vx-vp-play vx-tap" :aria-label="previewPlaying ? '暂停试听' : '试听录音'" @click="toggleVoicePreview">
            <VxIcon :name="previewPlaying ? 'pause' : 'play'" :size="16" />
            <span>{{ voicePreview.duration }}"</span>
          </button>
          <span class="vx-caption vx-ellipsis" style="flex: 1;">试听无误后发送</span>
          <button type="button" class="vx-vp-cancel vx-tap" @click="discardVoicePreview">取消</button>
          <button type="button" class="vx-send-pill vx-tap" @click="sendVoicePreview">发送</button>
        </div>
      </VxGlass>
    </footer>

    <!-- 底部液态玻璃输入栏（统一克制玻璃风格） -->
    <footer v-else class="vx-cr-composer" @click.stop>
      <VxGlass
        tag="button"
        type="button"
        :kind="attachOpen ? 'thick' : 'regular'"
        class="vx-plus-btn vx-tap"
        :class="{ 'is-open': attachOpen }"
        :radius="23"
        :aria-label="attachOpen ? '收起附件' : '打开附件'"
        @click="toggleAttach"
      >
        <VxIcon :name="attachOpen ? 'x' : 'plus'" :size="20" />
      </VxGlass>

      <VxGlass class="vx-input-pill" :radius="24">
        <div class="vx-input-inner">
          <input
            ref="composerInput"
            v-model="draft"
            type="text"
            :placeholder="!online ? '先写着，连上再发' : '发消息'"
            aria-label="发消息"
            @input="onDraftInput"
            @keydown.enter.prevent="sendTextMsg"
          />
          <button type="button" class="vx-comp-ic" aria-label="表情" @click="toggleEmoji">
            <VxIcon name="smile" :size="22" />
          </button>
          <button
            v-if="draft.trim()"
            type="button"
            class="vx-send-pill vx-tap"
            aria-label="发送"
            @click="sendTextMsg"
          >
            发送
          </button>
          <button
            v-else
            type="button"
            class="vx-comp-ic"
            :class="{ 'is-rec': recording }"
            :aria-label="recording ? '结束录音并试听' : '按一下开始录音'"
            @click="toggleRecordVoice"
          >
            <VxIcon name="mic" :size="22" />
          </button>
        </div>
      </VxGlass>
    </footer>

    <!-- 隐藏文件选择器 -->
    <input ref="photoInput" type="file" accept="image/*" multiple hidden @change="onPickPhotos" />
    <input ref="fileInput" type="file" hidden @change="onPickFile" />

    <!-- 消息快捷操作面板（表情回应 / 引用 / 转文字 / 收藏 / 撤回 / 删除） -->
    <VxSheet :open="Boolean(selectedMsg)" title="消息操作" @close="selectedMsg = null">
      <div v-if="selectedMsg" class="vx-msg-sheet">
        <div class="vx-quick-react-bar">
          <button v-for="em in reactionChoices" :key="em" type="button" class="vx-qr-btn vx-tap" @click="pickReactionFromMenu(em)">
            {{ em }}
          </button>
        </div>
        <button type="button" class="vx-ms-row vx-tap" @click="startReply(selectedMsg)">
          <VxIcon name="message-circle" :size="18" /><span>引用回复</span>
        </button>
        <button v-if="Number(selectedMsg.msgType) === 3 && selectedMsg.msgId" type="button" class="vx-ms-row vx-tap" @click="transcribeMsg(selectedMsg)">
          <VxIcon name="file-text" :size="18" /><span>语音转文字</span>
        </button>
        <button v-if="selectedMsg.msgId" type="button" class="vx-ms-row vx-tap" @click="favoriteMsg(selectedMsg)">
          <VxIcon name="bookmark" :size="18" /><span>收藏</span>
        </button>
        <button v-if="isMine(selectedMsg) && selectedMsg.msgId" type="button" class="vx-ms-row vx-tap" @click="revokeMsg(selectedMsg)">
          <VxIcon name="undo-2" :size="18" /><span>撤回消息</span>
        </button>
        <button v-if="selectedMsg.msgId" type="button" class="vx-ms-row is-danger vx-tap" @click="deleteMsg(selectedMsg)">
          <VxIcon name="x" :size="18" /><span>删除这条消息</span>
        </button>
      </div>
    </VxSheet>

    <!-- 全屏图片预览 -->
    <div v-if="lightboxUrl" class="vx-lightbox" @click="lightboxUrl = ''">
      <img :src="lightboxUrl" alt="" />
    </div>
  </div>
  <BotApproval />
</template>

<script setup>
import BotApproval from '@/screen/features/im/BotApproval.vue'
import { computed, inject, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useOnline } from '@vueuse/core'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useVeqnixPlayerStore } from '../store/veqnixPlayer'
import {
  addImFavorite,
  downloadImAttachment,
  fetchImStickers,
  reactToImFederatedMessage,
  reactToImMessage
} from '@/screen/entities/im/api'
import { parseAttachmentContent, resolveMediaUrl } from '@/screen/entities/im/media'
import { isChatForeground, watchChatVisibility } from '@/screen/features/im/chatForeground'
import { readCatalogMusicShare } from '@/screen/entities/im/musicShare'
import { appMicrophonePermission } from '@/screen/shared/native'
import { transcribeImVoice } from '../api'
import feedback from '@/utils/feedback'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxSheet from '../components/VxSheet.vue'
import ChatMarkdown, { hasChatMarkdown } from '@/screen/features/im/ChatMarkdown.vue'
import GameInviteCard from '@/screen/features/im/GameInviteCard.vue'
import FederationCard from '@/screen/features/im/FederationCard.vue'
import { gameOf } from '@/screen/features/game/gameRegistry'

const goBack = inject('vx-go-back', () => {})
const route = useRoute()
const router = useRouter()
const online = useOnline()
const auth = useAuthStore()
const im = useImStore()
const remarks = useRemarkStore()
const vxPlayer = useVeqnixPlayerStore()

const listRef = ref(null)
const composerInput = ref(null)
const photoInput = ref(null)
const fileInput = ref(null)

const draft = ref('')
const attachOpen = ref(false)
const emojiOpen = ref(false)
const replyTarget = ref(null)
const selectedMsg = ref(null)
const lightboxUrl = ref('')
const stickers = ref([])
const queuedIds = ref(new Set())
const transcriptions = reactive({})
const playingVoiceId = ref(null)
const playedVoiceSet = ref(new Set())
const recording = ref(false)
const voicePreview = ref(null)
const previewPlaying = ref(false)

let voiceAudio = null
let previewAudio = null
let mediaRecorder = null
let voiceChunks = []
let recordStartAt = 0

const voiceBars = [6, 12, 18, 10, 22, 14, 8, 20, 16, 11, 19, 9, 15, 7]
const reactionChoices = ['😍', '🔥', '👍', '😂', '🎉', '😮']
const quickEmojis = ['😀', '😂', '😍', '🥳', '👍', '🔥', '🎉', '☕', '❤️', '🙏', '😎', '🤔', '😅', '👏', '✨', '🚀']

const isGroup = computed(() => Boolean(route.query.groupId))
const groupId = computed(() => (route.query.groupId ? Number(route.query.groupId) : 0))
const conversationKey = computed(() => {
  if (groupId.value) return `g${groupId.value}`
  if (route.query.conversationId) return Number(route.query.conversationId)
  return im.currentConversationId
})

const currentConv = computed(() => im.currentConversation)
const messages = computed(() => im.currentMessages || [])
// 切换会话时 store 里短暂还是上一个会话，对上了才算正在看
const viewing = computed(() => Boolean(currentConv.value) && String(im.currentConversationId) === String(conversationKey.value))

const roomTitle = computed(() => {
  const c = currentConv.value
  if (!c) return isGroup.value ? '群聊' : '私聊'
  if (isGroup.value) return c.groupName || c.name || '群聊'
  return remarks.displayNameOf(c.peerUserId, c.peerNickName || c.peerUsername) || '好友'
})

const peerAvatar = computed(() => currentConv.value?.peerAvatar || '')

const roomSubtitle = computed(() => {
  const c = currentConv.value
  if (!c) return ''
  if (isGroup.value) {
    const mems = im.groupMembers?.[groupId.value] || []
    const total = mems.length || c.memberCount || 0
    const onCount = mems.filter((m) => m.online).length
    return onCount ? `${total} 人，${onCount} 人在线` : (total ? `${total} 人` : '')
  }
  if (!isGroup.value && c.peerBot) {
    return c.online ? '在线 · 全站 AI 伙伴' : '全局机器人已暂停'
  }
  return c.online ? '在线' : ''
})

const bannerText = computed(() => {
  if (!isGroup.value) return ''
  const ann = im.groupAnnouncements?.[String(groupId.value)]?.content || currentConv.value?.announcementPreview
  if (ann) return ann
  const pins = im.groupPins?.[String(groupId.value)] || []
  return pins[0]?.preview || pins[0]?.content || ''
})

const typingNames = computed(() => {
  const key = String(conversationKey.value || '')
  const bucket = im.typingByConversation?.[key]
  if (!bucket) return []
  const ids = Object.keys(bucket).filter((id) => bucket[id])
  if (!ids.length) return []
  const mems = im.groupMembers?.[groupId.value] || []
  return ids.map((id) => {
    const m = mems.find((x) => String(x.userId) === String(id))
    return m ? (m.groupNickname || m.nickName || m.userName) : roomTitle.value
  })
})

const attachItems = computed(() => [
  { key: 'photo', icon: 'photo', label: '相册' },
  { key: 'file', icon: 'file', label: '文件' },
  { key: 'voice', icon: 'voice', label: '语音' },
  { key: 'music', icon: 'music', label: '分享歌' },
  ...(isGroup.value ? [
    { key: 'poll', icon: 'poll', label: '投票' },
    { key: 'task', icon: 'task', label: '群任务' },
    { key: 'horn', icon: 'horn', label: '群公告' }
  ] : [
    { key: 'pat', icon: 'star', label: '拍一拍' }
  ]),
  { key: 'sticker', icon: 'sticker', label: '贴纸' }
])

function isMine(msg) {
  return String(msg.senderId) === String(auth.userInfo?.userId || '')
}

function isSystemMessage(msg) {
  const t = Number(msg.msgType)
  return t === 4 || t === 10 || t === 11 || msg.revoked || msg.system
}

function formatSystemText(msg) {
  if (msg.revoked || Number(msg.msgType) === 4) return isMine(msg) ? '你撤回了一条消息' : `${senderName(msg)}撤回了一条消息`
  return msg.content || '系统消息'
}

function senderName(msg) {
  if (isMine(msg)) return auth.displayName || '我'
  const mem = (im.groupMembers?.[groupId.value] || []).find((m) => String(m.userId) === String(msg.senderId))
  return mem?.groupNickname || remarks.displayNameOf(msg.senderId, msg.senderNickName || mem?.nickName || msg.senderName) || '成员'
}

function senderAvatar(msg) {
  const mem = (im.groupMembers?.[groupId.value] || []).find((m) => String(m.userId) === String(msg.senderId))
  return msg.senderAvatar || mem?.avatar || ''
}

function senderOnline(msg) {
  const mem = (im.groupMembers?.[groupId.value] || []).find((m) => String(m.userId) === String(msg.senderId))
  return Boolean(mem?.online)
}

function showTimestamp(msg, idx) {
  if (idx === 0) return Boolean(msg.createTime)
  const prev = messages.value[idx - 1]
  if (!prev?.createTime || !msg.createTime) return false
  return Math.abs(new Date(msg.createTime) - new Date(prev.createTime)) > 5 * 60000
}

function formatMsgTime(val) {
  if (!val) return ''
  const d = new Date(val)
  if (Number.isNaN(d.getTime())) return ''
  const hm = `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
  const now = new Date()
  if (d.toDateString() === now.toDateString()) return `今天 ${hm}`
  return `${d.getMonth() + 1}月${d.getDate()}日 ${hm}`
}

function displayText(msg) {
  const raw = String(msg.content || '')
  if (Number(msg.msgType) === 5) {
    try {
      const obj = JSON.parse(raw)
      return obj.text || obj.content || raw
    } catch { return raw }
  }
  return raw
}

function quoteOf(msg) {
  if (Number(msg.msgType) !== 5 && !msg.quoteContent) return null
  if (msg.quoteContent) return { sender: msg.quoteSenderName || '引用', text: msg.quoteContent }
  try {
    const obj = JSON.parse(String(msg.content || ''))
    if (obj.quote || obj.replyTo) {
      const q = obj.quote || obj.replyTo
      return { sender: q.senderNickName || q.senderName || '引用', text: q.preview || q.content || '' }
    }
  } catch { /* ignore */ }
  return null
}

function msgImages(msg) {
  const t = Number(msg.msgType)
  if (t !== 2 && t !== 8) return []
  const raw = String(msg.content || '')
  try {
    const parsed = JSON.parse(raw)
    if (Array.isArray(parsed.images)) return parsed.images.map((x) => resolveMediaUrl(x.url || x)).filter(Boolean)
    if (parsed.url) return [resolveMediaUrl(parsed.url)]
  } catch {
    if (raw.startsWith('/file/statics/') || raw.startsWith('/statics/') || raw.startsWith('http')) {
      return [resolveMediaUrl(raw)]
    }
  }
  return []
}

function videoUrl(msg) {
  const raw = String(msg.content || '')
  try {
    const obj = JSON.parse(raw)
    return resolveMediaUrl(obj.url || '')
  } catch { return resolveMediaUrl(raw) }
}

function voiceMeta(msg) {
  const raw = String(msg.content || '')
  try {
    const obj = JSON.parse(raw)
    return { url: resolveMediaUrl(obj.url || ''), duration: Number(obj.duration || 0) }
  } catch { return { url: resolveMediaUrl(raw), duration: 0 } }
}

function voiceDuration(msg) {
  const s = Math.max(1, Math.round(voiceMeta(msg).duration || 1))
  return `0:${String(s).padStart(2, '0')}`
}

function fileMeta(msg) {
  const att = parseAttachmentContent(msg.content) || {}
  const kb = att.size ? `${Math.max(1, Math.round(att.size / 1024))} KB` : '文件'
  return { id: att.attachmentId || att.id, name: att.name || '文件附件', sizeText: kb }
}

function musicCard(msg) {
  if (Number(msg.msgType) !== 1 || msg.federationCard) return null
  const parsed = readCatalogMusicShare(msg.content)
  if (!parsed) return null
  const idMatch = parsed.url.match(/[?&]id=(\d+)/)
  return { ...parsed, id: idMatch?.[1] || '', cover: '' }
}

function gameInviteOf(msg) {
  if (Number(msg.msgType) !== 7) return null
  try {
    const data = JSON.parse(String(msg.content || ''))
    if (!data || !data.roomId) return null
    return {
      roomId: Number(data.roomId),
      roomNo: String(data.roomNo || ''),
      gameName: String(data.gameName || ''),
      gameType: String(data.gameType || 'gomoku'),
      status: String(data.status || 'OPEN')
    }
  } catch {
    return null
  }
}

async function openGameInvite(invite) {
  if (!invite?.roomId) return
  const gameType = invite.gameType || 'gomoku'
  const game = gameOf(gameType)
  const path = game ? game.roomPath(invite.roomId) : `/game/gomoku/room/${invite.roomId}`
  if (invite.status === 'OPEN') {
    try {
      if (gameType === 'gomoku') {
        const { joinGameRoom } = await import('@/screen/entities/game/api')
        await joinGameRoom(invite.roomId)
      } else if (gameType === 'ddz') {
        const { joinDdzRoom } = await import('@/screen/entities/game/ddz')
        await joinDdzRoom(invite.roomId, true)
      } else if (gameType === 'mahjong') {
        const { joinMahjongRoom } = await import('@/screen/entities/game/mahjong')
        await joinMahjongRoom(invite.roomId, true)
      } else if (gameType === 'werewolf') {
        const { joinWerewolfRoom } = await import('@/screen/entities/game/werewolf')
        await joinWerewolfRoom(invite.roomId, true)
      } else if (gameType === 'nms') {
        const { joinNmsRoom } = await import('@/screen/entities/game/nms')
        await joinNmsRoom(invite.roomId, true)
      }
    } catch (error) {
      if (!/已在房间|已在该房间|房间已满/.test(String(error?.message || ''))) {
        feedback.error(error?.message || '加入房间失败')
        return
      }
    }
  }
  router.push(path)
}

function botConfirmOf(msg) {
  if (Number(msg.msgType) !== 13) return null
  try {
    const data = JSON.parse(String(msg.content || ''))
    if (!data || !data.token) return null
    return {
      allowed: (!data.initiatorId || String(data.initiatorId) === String(auth.userInfo?.userId))
        && (!data.expiresAtMs || data.expiresAtMs > Date.now()),
      token: String(data.token),
      title: String(data.title || '操作确认'),
      preview: String(data.preview || ''),
      botName: String(data.botName || '')
    }
  } catch {
    return null
  }
}

async function confirmBotActionMsg(item) {
  if (!item?.token) return
  try {
    const text = item.botName ? `@${item.botName} 确认 ${item.token}` : `确认 ${item.token}`
    await im.sendText(text)
    scrollToBottom()
  } catch (err) {
    feedback.error(err?.message || '发送确认指令失败')
  }
}

function isMusicPlaying(card) {
  return Boolean(card?.id && String(vxPlayer.currentTrack?.id) === String(card.id) && vxPlayer.playing)
}

function musicProgress(card) {
  if (!card?.id || String(vxPlayer.currentTrack?.id) !== String(card.id) || !vxPlayer.duration) return '0%'
  return `${Math.min(100, Math.round((vxPlayer.currentTime / vxPlayer.duration) * 100))}%`
}

function toggleSharedMusic(card) {
  if (!card?.id) return
  if (String(vxPlayer.currentTrack?.id) === String(card.id)) vxPlayer.togglePlay()
  else vxPlayer.playTrack({ id: card.id, name: card.title, artist: card.artist })
}

function reactionsOf(msg) {
  const list = msg.reactions || []
  const myId = String(auth.userInfo?.userId || '')
  return list.filter((r) => Number(r.count || (r.userIds?.length || 0)) > 0).map((r) => ({
    emoji: r.emoji || r.key,
    count: Number(r.count ?? r.userIds?.length ?? 1),
    mine: Boolean(r.mine ?? r.reactedByMe ?? (r.userIds || []).some((u) => String(u) === myId))
  }))
}

async function toggleReaction(msg, emoji, active) {
  if (!msg?.msgId) return
  try {
    if (currentConv.value?.federated && isGroup.value) {
      await reactToImFederatedMessage(groupId.value, msg.msgId, emoji, active)
    } else {
      const updated = await reactToImMessage({ ...msg, groupId: isGroup.value ? groupId.value : null }, emoji, active)
      if (updated) im.applyMessageUpdate?.(updated)
    }
  } catch (err) {
    feedback.error(err?.message || '表情回应失败')
  }
}

function playVoice(msg) {
  const meta = voiceMeta(msg)
  if (!meta.url) return
  if (playingVoiceId.value === msg.msgId) {
    voiceAudio?.pause()
    playingVoiceId.value = null
    return
  }
  if (!voiceAudio) {
    voiceAudio = new Audio()
    voiceAudio.addEventListener('ended', () => { playingVoiceId.value = null })
  }
  playedVoiceSet.value = new Set([...playedVoiceSet.value, String(msg.msgId)])
  voiceAudio.src = meta.url
  playingVoiceId.value = msg.msgId
  voiceAudio.play().catch(() => { playingVoiceId.value = null })
}

async function downloadFile(msg) {
  const meta = fileMeta(msg)
  if (!meta.id) return
  try {
    const blob = await downloadImAttachment(meta.id)
    const url = URL.createObjectURL(blob)
    const a = document.createElement('a')
    a.href = url
    a.download = meta.name
    a.click()
    setTimeout(() => URL.revokeObjectURL(url), 10000)
  } catch (err) {
    feedback.error(err?.message || '文件下载失败')
  }
}

function closePopups() {
  attachOpen.value = false
  emojiOpen.value = false
}

function toggleAttach() {
  emojiOpen.value = false
  attachOpen.value = !attachOpen.value
}

async function toggleEmoji() {
  attachOpen.value = false
  emojiOpen.value = !emojiOpen.value
  if (emojiOpen.value && !stickers.value.length) {
    const list = await fetchImStickers().catch(() => [])
    if (Array.isArray(list)) stickers.value = list
  }
}

function insertEmoji(em) {
  draft.value += em
  composerInput.value?.focus()
}

async function sendSticker(url) {
  emojiOpen.value = false
  try {
    await im.sendStickerMessage(url)
    scrollToBottom()
  } catch (err) {
    feedback.error(err?.message || '贴纸发送失败')
  }
}

function onDraftInput() {
  im.reportTyping?.()
}

async function sendTextMsg() {
  const text = draft.value.trim()
  if (!text) return
  const quote = replyTarget.value
  draft.value = ''
  replyTarget.value = null
  try {
    if (quote) await im.sendQuotedText(text, quote)
    else await im.sendText(text)
    scrollToBottom()
  } catch (err) {
    feedback.error(err?.message || '没发出去')
  }
}

async function resendMessage(msg) {
  if (!msg.clientMsgId) return
  if (!online.value) {
    queuedIds.value = new Set([...queuedIds.value, msg.clientMsgId])
    return
  }
  try {
    await im.retryOutgoingMessage(msg.clientMsgId)
  } catch {
    feedback.error('重发没成功，稍后再试')
  }
}

watch(online, (isUp) => {
  if (!isUp || !queuedIds.value.size) return
  for (const id of [...queuedIds.value]) {
    im.retryOutgoingMessage(id).catch(() => {})
  }
  queuedIds.value = new Set()
})

async function handleAttach(key) {
  attachOpen.value = false
  if (key === 'photo') photoInput.value?.click()
  else if (key === 'file') fileInput.value?.click()
  else if (key === 'voice') toggleRecordVoice()
  else if (key === 'music') router.push('/music')
  else if (key === 'sticker') toggleEmoji()
  else if (key === 'pat' && currentConv.value?.peerUserId) {
    await im.patUser(currentConv.value.peerUserId, currentConv.value).catch(() => {})
  } else if (['poll', 'task', 'horn'].includes(key) && groupId.value) {
    router.push({ path: '/chat', query: { groupId: String(groupId.value), panel: 'info' } })
  }
}

async function onPickPhotos(e) {
  const files = Array.from(e.target.files || [])
  e.target.value = ''
  if (!files.length) return
  try {
    if (files.length > 1) await im.sendImageGallery(files, currentConv.value)
    else await im.sendImageMessage(files[0])
    scrollToBottom()
  } catch (err) {
    feedback.error(err?.message || '图片没发出去')
  }
}

async function onPickFile(e) {
  const file = e.target.files?.[0]
  e.target.value = ''
  if (!file) return
  try {
    await im.sendAttachmentMessage(file)
    scrollToBottom()
  } catch (err) {
    feedback.error(err?.message || '文件没发出去')
  }
}

function toggleVoicePreview() {
  if (!voicePreview.value?.url) return
  if (!previewAudio) {
    previewAudio = new Audio(voicePreview.value.url)
    previewAudio.addEventListener('ended', () => { previewPlaying.value = false })
    previewAudio.addEventListener('error', () => { previewPlaying.value = false })
  }
  if (previewPlaying.value) {
    previewAudio.pause()
    previewPlaying.value = false
    return
  }
  previewAudio.play().then(() => { previewPlaying.value = true }).catch(() => { previewPlaying.value = false })
}

function discardVoicePreview() {
  previewAudio?.pause()
  previewAudio = null
  previewPlaying.value = false
  if (voicePreview.value?.url) URL.revokeObjectURL(voicePreview.value.url)
  voicePreview.value = null
}

async function sendVoicePreview() {
  const item = voicePreview.value
  if (!item) return
  const file = new File([item.blob], `voice-${Date.now()}.webm`, { type: item.blob.type || 'audio/webm' })
  const duration = item.duration
  discardVoicePreview()
  try {
    await im.sendVoiceMessage(file, duration)
    scrollToBottom()
  } catch (err) {
    feedback.error(err?.message || '语音没发出去')
  }
}

async function toggleRecordVoice() {
  if (recording.value) {
    mediaRecorder?.stop()
    recording.value = false
    return
  }
  try {
    const perm = await appMicrophonePermission(true)
    if (perm === 'denied') { feedback.warning('请先在系统设置里允许录音'); return }
    const stream = await navigator.mediaDevices.getUserMedia({ audio: true })
    voiceChunks = []
    recordStartAt = Date.now()
    mediaRecorder = new MediaRecorder(stream)
    mediaRecorder.ondataavailable = (ev) => { if (ev.data.size > 0) voiceChunks.push(ev.data) }
    mediaRecorder.onstop = () => {
      stream.getTracks().forEach((t) => t.stop())
      const duration = Math.max(1, Math.round((Date.now() - recordStartAt) / 1000))
      const blob = new Blob(voiceChunks, { type: mediaRecorder.mimeType || 'audio/webm' })
      if (!blob.size) return
      discardVoicePreview()
      voicePreview.value = { url: URL.createObjectURL(blob), blob, duration }
    }
    mediaRecorder.start()
    recording.value = true
    feedback.info('正在录音，再点一下麦克风结束并试听')
  } catch {
    feedback.error('麦克风暂时用不了')
  }
}

function toggleMsgMenu(msg) {
  selectedMsg.value = msg
}

function pickReactionFromMenu(emoji) {
  const msg = selectedMsg.value
  selectedMsg.value = null
  if (!msg) return
  const existing = reactionsOf(msg).find((r) => r.emoji === emoji)
  toggleReaction(msg, emoji, !existing?.mine)
}

function startReply(msg) {
  replyTarget.value = msg
  selectedMsg.value = null
  composerInput.value?.focus()
}

async function transcribeMsg(msg) {
  selectedMsg.value = null
  try {
    const res = await transcribeImVoice(msg.msgId)
    transcriptions[msg.msgId] = res?.text || res?.transcript || (typeof res === 'string' ? res : '没有听出文字')
  } catch (err) {
    feedback.error(err?.message || '语音转文字失败')
  }
}

async function favoriteMsg(msg) {
  selectedMsg.value = null
  try {
    await addImFavorite({ messageId: msg.msgId, groupId: isGroup.value ? groupId.value : undefined })
    feedback.success('已收藏')
  } catch (err) {
    feedback.error(err?.message || '收藏失败')
  }
}

async function revokeMsg(msg) {
  selectedMsg.value = null
  try {
    await im.revokeMessage(msg.msgId)
  } catch (err) {
    feedback.error(err?.message || '超过 2 分钟就不能撤回了')
  }
}

async function deleteMsg(msg) {
  selectedMsg.value = null
  try {
    await im.deleteMessage(msg.msgId)
  } catch (err) {
    feedback.error(err?.message || '删除失败')
  }
}

function openHeaderTarget() {
  if (isGroup.value) {
    router.push({ path: '/chat', query: { groupId: String(groupId.value), panel: 'info' } })
  } else if (currentConv.value?.peerUserId) {
    router.push(`/moments/${currentConv.value.peerUserId}`)
  }
}

function openSender(msg) {
  if (msg.senderId) router.push(`/moments/${msg.senderId}`)
}

function patSender(msg) {
  if (msg.senderId) im.patUser(msg.senderId, currentConv.value).catch(() => {})
}

function scrollToBottom(instant = false) {
  nextTick(() => {
    const el = listRef.value
    if (!el) return
    el.scrollTo({ top: el.scrollHeight, behavior: instant ? 'instant' : 'smooth' })
  })
}

function onListScroll() {
  const el = listRef.value
  if (el && el.scrollTop < 48 && im.currentHasMore && !im.loadingOlder) {
    loadMoreOlder()
  }
}

async function loadMoreOlder() {
  const el = listRef.value
  const beforeH = el?.scrollHeight || 0
  await im.loadOlder()
  await nextTick()
  if (el) el.scrollTop = el.scrollHeight - beforeH
}

async function openRoomFromQuery() {
  if (!im.conversations?.length) await im.loadConversations?.().catch(() => {})
  if (route.query.groupId) {
    const gid = Number(route.query.groupId)
    if (!im.conversations.some((c) => String(c.groupId) === String(gid))) {
      await im.openGroup(gid).catch(() => {})
    }
    await im.selectConversation(`g${gid}`)
  } else if (route.query.conversationId) {
    await im.selectConversation(Number(route.query.conversationId))
  } else if (route.query.userId || route.query.user) {
    const uid = Number(route.query.userId || route.query.user)
    const conv = await im.startConversation(uid)
    if (conv?.conversationId) await im.selectConversation(conv.conversationId)
  }
  scrollToBottom(true)
}

watch(() => [route.query.groupId, route.query.conversationId, route.query.userId, route.query.user], openRoomFromQuery)
watch(() => messages.value.length, (n, prev) => {
  if (n > prev) scrollToBottom()
})

// store 只在页面声明正在看时才上报已读、不为新消息累加未读
watch(viewing, (visible) => { im.chatVisible = visible }, { immediate: true, flush: 'sync' })
const stopChatVisibility = watchChatVisibility(() => {
  if (viewing.value && isChatForeground()) im.markRead().catch(() => {})
})

onMounted(openRoomFromQuery)
onBeforeUnmount(() => {
  im.chatVisible = false
  stopChatVisibility()
  voiceAudio?.pause()
  discardVoicePreview()
  if (recording.value) mediaRecorder?.stop()
})
</script>

<style scoped>
.vx-chatroom {
  position: relative;
  width: 100%;
  height: 100%;
  display: flex;
  flex-direction: column;
}

.vx-cr-top {
  position: fixed;
  top: calc(10px + var(--vx-safe-top));
  left: 0;
  right: 0;
  z-index: 30;
  display: grid;
  grid-template-columns: 46px minmax(0, 1fr) 46px;
  gap: 10px;
  align-items: center;
  padding: 0 16px;
}

.vx-top-circle {
  width: 46px;
  height: 46px;
  color: var(--ink);
}

.vx-cr-title-pill {
  justify-self: center;
  height: 46px;
  max-width: 100%;
  min-width: 132px;
}

.vx-cr-pill-inner {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 0 18px;
  min-width: 0;
}

.vx-cr-pill-copy {
  display: flex;
  flex-direction: column;
  align-items: center;
  min-width: 0;
}

.vx-cr-pill-name {
  font-size: 16px;
  line-height: 20px;
  font-weight: 600;
  color: var(--ink);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 175px;
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.vx-cr-bot-tag {
  flex: none;
  padding: 1px 6px;
  border-radius: 999px;
  background: var(--btn);
  color: var(--btnT);
  font-size: 10px;
  font-weight: 700;
  line-height: 1.4;
}

.vx-cr-pill-sub {
  font-size: 11px;
  line-height: 14px;
  color: var(--sub);
}

.vx-cr-banner-wrap {
  position: fixed;
  top: calc(64px + var(--vx-safe-top));
  left: 16px;
  right: 16px;
  z-index: 25;
  display: flex;
  justify-content: center;
  pointer-events: none;
}

.vx-cr-banner {
  width: 100%;
  max-width: 520px;
  height: 44px;
  pointer-events: auto;
}

.vx-cr-banner-inner {
  width: 100%;
  height: 100%;
  padding: 0 14px;
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: 14px;
  font-weight: 500;
  color: var(--ink);
}

.vx-cr-messages {
  flex: 1;
  overflow-y: auto;
  padding: calc(118px + var(--vx-safe-top)) 16px calc(92px + var(--vx-safe-bottom));
  display: flex;
  flex-direction: column;
  gap: 12px;
  scrollbar-width: none;
}
.vx-cr-messages::-webkit-scrollbar { display: none; }

.vx-cr-more {
  display: flex;
  justify-content: center;
  margin-bottom: 4px;
}

.vx-cr-skel {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.vx-cr-time,
.vx-cr-sys {
  text-align: center;
  font-size: 13px;
  line-height: 18px;
  color: var(--sub);
  padding: 4px 0;
}

.vx-msg-row {
  display: flex;
  align-items: flex-start;
  gap: 8px;
}

.vx-msg-row.is-mine {
  justify-content: flex-end;
}

.vx-msg-row.is-failed .vx-msg-wrap {
  opacity: .6;
}

.vx-msg-av {
  flex: none;
  margin-top: 2px;
}

.vx-msg-col {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  max-width: 78%;
  min-width: 0;
}

.vx-msg-row.is-mine .vx-msg-col {
  align-items: flex-end;
}

.vx-msg-sender {
  font-size: 12px;
  line-height: 16px;
  color: var(--sub);
  margin: 0 0 4px 4px;
}

.vx-msg-fed {
  opacity: .85;
}

.vx-bubble {
  border-radius: 20px;
  padding: 9px 15px;
  font-size: 16px;
  line-height: 24px;
  color: var(--ink);
  word-break: break-word;
  white-space: pre-wrap;
}

.vx-bubble.is-other {
  background: var(--card);
  box-shadow: var(--vx-sh-card);
}

.vx-bubble.is-own {
  background: var(--own);
}

.vx-bubble.is-markdown {
  white-space: normal;
  max-width: 100%;
}

.vx-bot-confirm {
  width: min(286px, 100%);
  padding: 12px 14px;
  border-radius: 18px;
  background: var(--card);
  box-shadow: var(--vx-sh-card);
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.vx-bot-confirm__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.vx-bot-confirm__head strong {
  font-size: 14px;
  font-weight: 700;
  color: var(--ink);
}

.vx-bot-confirm__head span {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--btn);
  color: var(--btnT);
}

.vx-bot-confirm__desc {
  margin: 0;
  font-size: 13px;
  line-height: 1.5;
  color: var(--sub);
  white-space: pre-wrap;
}

.vx-bot-confirm__foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.vx-quote-box {
  display: flex;
  flex-direction: column;
  padding: 6px 10px;
  border-radius: 12px;
  background: var(--fill);
  margin-bottom: 6px;
}

.vx-quote-who {
  font-weight: 600;
  color: var(--ink);
}

.vx-quote-txt {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-img-msg {
  position: relative;
  display: flex;
}

.vx-chat-photo {
  max-width: 240px;
  max-height: 240px;
  border-radius: 20px;
  object-fit: cover;
  display: block;
  box-shadow: var(--vx-sh-card);
}

.vx-img-msg.is-stack {
  width: 224px;
  height: 170px;
}

.vx-img-msg.is-stack .vx-chat-photo {
  position: absolute;
  width: 146px;
  height: 152px;
}

.vx-chat-photo.is-st-0 { left: 0; top: 4px; transform: rotate(-3deg); z-index: 3; }
.vx-chat-photo.is-st-1 { left: 66px; top: 10px; transform: rotate(4deg); z-index: 2; }
.vx-chat-photo.is-st-2 { left: 96px; top: 14px; transform: rotate(9deg); z-index: 1; }

.vx-stack-more {
  position: absolute;
  right: 8px;
  bottom: 8px;
  z-index: 4;
  padding: 2px 8px;
  border-radius: 10px;
  background: rgba(0, 0, 0, .55);
  color: #FFF;
  font-size: 12px;
  font-weight: 600;
}

.vx-voice-bubble {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
  min-width: 140px;
}

.vx-waveform {
  display: flex;
  align-items: center;
  gap: 3px;
  height: 22px;
}

.vx-waveform span {
  width: 2.5px;
  border-radius: 2px;
  background: currentColor;
  opacity: .55;
}

.vx-waveform span.is-on {
  opacity: 1;
}

.vx-voice-unread {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--seed);
}

.vx-voice-text {
  width: 100%;
  margin-top: 6px;
  padding-top: 6px;
  font-size: 14px;
  line-height: 20px;
  color: var(--ink);
}

.vx-file-bubble {
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 210px;
}

.vx-video-msg video {
  max-width: 240px;
  max-height: 260px;
  border-radius: 20px;
  display: block;
}

.vx-music-card {
  width: 256px;
  border-radius: 24px;
  overflow: hidden;
  background: var(--card);
  box-shadow: var(--vx-sh-card);
}

.vx-music-card.is-own {
  background: var(--own);
}

.vx-mc-cover {
  position: relative;
  height: 112px;
  background: linear-gradient(145deg, var(--a1), var(--a2));
}

.vx-mc-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-mc-art {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-mc-play {
  position: absolute;
  right: 12px;
  bottom: -20px;
  width: 44px;
  height: 44px;
  border-radius: 50%;
  background: var(--solid);
  color: var(--solidT);
  box-shadow: var(--vx-sh-avatar);
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-mc-info {
  padding: 12px 14px 14px;
}

.vx-mc-prog {
  margin-top: 10px;
  display: flex;
  align-items: center;
  gap: 8px;
}

.vx-mc-track {
  flex: 1;
  height: 4px;
  border-radius: 2px;
  background: var(--fill);
  overflow: hidden;
}

.vx-mc-bar {
  display: block;
  height: 100%;
  background: var(--seed);
  border-radius: 2px;
}

.vx-reactions {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-top: 6px;
}

.vx-react-chip {
  height: 28px;
  padding: 0 10px;
  border-radius: 14px;
  background: var(--card);
  box-shadow: var(--vx-sh-card);
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 13px;
}

.vx-react-chip.is-me {
  background: var(--btn);
  color: var(--btnT);
}

.vx-react-cnt {
  font-weight: 600;
  font-variant-numeric: tabular-nums;
}

.vx-read-tag {
  margin-top: 4px;
  font-size: 12px;
  color: var(--sub);
}

.vx-resend-row {
  margin-top: 6px;
  display: inline-flex;
  align-items: center;
  gap: 5px;
  font-size: 13px;
  font-weight: 500;
  color: var(--err);
}

.vx-typing-row {
  padding: 2px 0;
}

.vx-typing-dots {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 12px 16px;
}

.vx-typing-dots span {
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--sub);
  opacity: .6;
}

.vx-reply-bar {
  position: fixed;
  left: 16px;
  right: 16px;
  bottom: calc(74px + var(--vx-safe-bottom));
  z-index: 32;
}

.vx-reply-glass {
  width: 100%;
}

.vx-reply-inner {
  width: 100%;
  padding: 10px 14px;
  display: flex;
  align-items: center;
  gap: 10px;
}

.vx-reply-close {
  width: 34px;
  height: 34px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--sub);
}

.vx-attach-wrap {
  position: fixed;
  left: 16px;
  right: 16px;
  bottom: calc(76px + var(--vx-safe-bottom));
  z-index: 35;
  display: flex;
  justify-content: center;
  transform-origin: 24px bottom;
}

.vx-attach-panel {
  width: min(100%, 368px);
}

.vx-attach-grid {
  width: 100%;
  padding: 18px 14px;
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  row-gap: 16px;
}

.vx-attach-cell {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
}

.vx-emoji-panel {
  width: min(100%, 368px);
}

.vx-emoji-inner {
  width: 100%;
  padding: 14px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-emoji-quick {
  display: grid;
  grid-template-columns: repeat(8, 1fr);
  gap: 4px;
}

.vx-em-btn {
  height: 38px;
  font-size: 22px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-sticker-grid {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 8px;
}

.vx-st-btn img {
  width: 100%;
  aspect-ratio: 1;
  object-fit: contain;
  border-radius: 12px;
}

.vx-attach-pop-enter-active,
.vx-attach-pop-leave-active {
  transition: transform .42s var(--vx-ease-panel), opacity .2s ease;
}

.vx-attach-pop-enter-from,
.vx-attach-pop-leave-to {
  transform: scale(.3);
  opacity: 0;
}

.vx-cr-composer {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  z-index: 36;
  padding: 8px 16px calc(16px + var(--vx-safe-bottom));
  display: flex;
  align-items: center;
  gap: 10px;
}

.vx-plus-btn {
  flex: none;
  width: 46px;
  height: 46px;
  color: var(--ink);
}

.vx-plus-btn.is-open {
  color: var(--on);
}

.vx-input-pill {
  flex: 1;
  min-width: 0;
  height: 46px;
}

.vx-input-inner {
  width: 100%;
  height: 100%;
  padding: 0 8px 0 16px;
  display: flex;
  align-items: center;
  gap: 4px;
}

.vx-input-inner input {
  flex: 1;
  min-width: 0;
  border: 0;
  outline: 0;
  background: transparent;
  font-size: 16px;
  color: var(--ink);
}

.vx-comp-ic {
  flex: none;
  width: 38px;
  height: 38px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--ink);
}

.vx-comp-ic.is-rec {
  color: var(--err);
}

.vx-send-pill {
  flex: none;
  height: 36px;
  padding: 0 14px;
  border-radius: 18px;
  background: var(--btn);
  color: var(--btnT);
  border: 1px solid color-mix(in srgb, var(--on) 15%, transparent);
  font-size: 14px;
  font-weight: 600;
}

.vx-voice-preview-pill {
  width: 100%;
  min-height: 48px;
}

.vx-voice-preview-inner {
  width: 100%;
  height: 100%;
  padding: 4px 8px;
  display: flex;
  align-items: center;
  gap: 8px;
}

.vx-vp-play {
  flex: none;
  height: 38px;
  padding: 0 12px;
  border-radius: 19px;
  background: var(--btn);
  color: var(--btnT);
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 14px;
  font-weight: 600;
}

.vx-vp-cancel {
  flex: none;
  height: 36px;
  padding: 0 12px;
  border-radius: 18px;
  background: var(--fill);
  color: var(--sub);
  font-size: 14px;
  font-weight: 600;
}

.vx-msg-sheet {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.vx-quick-react-bar {
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 6px;
  padding: 4px 0 8px;
}

.vx-qr-btn {
  height: 46px;
  border-radius: 16px;
  background: var(--card);
  font-size: 22px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-ms-row {
  width: 100%;
  height: 50px;
  padding: 0 16px;
  border-radius: 18px;
  background: var(--card);
  color: var(--ink);
  font-size: 16px;
  font-weight: 500;
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-ms-row.is-danger {
  color: var(--err);
}

.vx-ellipsis {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-lightbox {
  position: fixed;
  inset: 0;
  z-index: 120;
  background: rgba(0, 0, 0, .9);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
}

.vx-lightbox img {
  max-width: 100%;
  max-height: 100%;
  border-radius: 16px;
}
</style>
