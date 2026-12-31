<template>
  <!-- 全站悬浮卡通 AI 助手（类百度云 AI 悬浮助手：靠边悬浮、可自由拖动到任意位置、与智能问数共用持久化会话与历史记录） -->
  <div ref="rootEl" class="floating-ai-root" role="region" aria-label="全站悬浮智能助手">
    <!-- 悬浮对话窗 -->
    <Transition name="floating-ai-pop">
      <section
        v-if="panelOpen"
        ref="panelEl"
        class="floating-ai-panel"
        :class="{ 'is-dragging': isDragging || isPanelDragging }"
        :style="panelStyle"
        role="dialog"
        aria-label="小云悬浮助手"
      >
        <header
          class="floating-ai-panel__head"
          title="按住标题栏可与小云图标一起拖动"
          @pointerdown="onPanelHeadPointerDown"
          @pointermove="onPanelHeadPointerMove"
          @pointerup="onPanelHeadPointerUp"
          @pointercancel="onPanelHeadPointerUp"
        >
          <div class="floating-ai-panel__brand">
            <YunduArt v-if="yundu" mark="cat" style="width:36px" />
                <AiCartoonMascot v-else :size="36" :mood="sending ? 'thinking' : 'happy'" />
            <div class="floating-ai-panel__titles">
              <strong>小云助手</strong>
              <small :title="currentSessionName">{{ currentSessionName || '当前会话' }}</small>
            </div>
          </div>
          <div class="floating-ai-panel__head-actions">
            <button
              ref="historyButton"
              type="button"
              class="floating-ai-icon-btn"
              :class="{ 'is-active': historyOpen }"
              title="历史对话"
              aria-label="历史对话"
              @click="toggleHistory"
            >
              <i class="fa-solid fa-clock-rotate-left" aria-hidden="true"></i>
            </button>
            <button
              type="button"
              class="floating-ai-icon-btn"
              title="新建对话"
              aria-label="新建对话"
              :disabled="sending"
              @click="startNewConversation"
            >
              <i class="fa-solid fa-plus" aria-hidden="true"></i>
            </button>
            <button
              type="button"
              class="floating-ai-icon-btn"
              title="在智能问数中全屏打开"
              aria-label="在智能问数中全屏打开"
              @click="openInFullAssistant"
            >
              <i class="fa-solid fa-up-right-from-square" aria-hidden="true"></i>
            </button>
            <button
              type="button"
              class="floating-ai-icon-btn"
              title="收起"
              aria-label="收起悬浮对话窗"
              @click="closePanel"
            >
              <i class="fa-solid fa-xmark" aria-hidden="true"></i>
            </button>
          </div>
        </header>

        <!-- 历史会话抽屉（同步智能问数全部历史会话） -->
        <div v-if="historyOpen" class="floating-ai-history" role="region" aria-label="历史对话列表">
          <div class="floating-ai-history__bar">
            <span>历史会话（同步智能问数）</span>
            <button type="button" class="floating-ai-history__new" :disabled="sending" @click="startNewConversation">
              + 新对话
            </button>
          </div>
          <div v-if="sessionsLoading" class="floating-ai-history__empty">加载历史会话中…</div>
          <div v-else-if="!sessions.length" class="floating-ai-history__empty">还没有历史对话</div>
          <ul v-else class="floating-ai-history__list">
            <li v-for="s in sessions" :key="s.id">
              <button
                type="button"
                class="floating-ai-history__item"
                :class="{ 'is-active': String(s.id) === String(currentSessionId) }"
                @click="selectSession(s)"
              >
                <span class="floating-ai-history__name">{{ s.sessionName || '未命名会话' }}</span>
                <small>{{ formatShortTime(s.updateTime || s.createTime) }}</small>
              </button>
            </li>
          </ul>
        </div>

        <!-- 消息流区域 -->
        <div ref="messagesEl" class="floating-ai-messages" role="log" aria-live="polite">
          <div v-if="messagesLoading" class="floating-ai-empty">正在读取本轮历史消息…</div>

          <div v-else-if="!messages.length" class="floating-ai-welcome">
            <YunduArt v-if="yundu" mark="cat" style="width:68px" />
                <AiCartoonMascot v-else :size="68" mood="happy" />
            <h3>嗨，我是小云～</h3>
            <p>你在本系统有权限看和做的事，我都可以帮你查、帮你办，对话记录会自动同步到「智能问数」。</p>
            <div class="floating-ai-chips">
              <button v-for="chip in QUICK_PROMPTS" :key="chip" type="button" @click="sendQuickPrompt(chip)">
                {{ chip }}
              </button>
            </div>
          </div>

          <template v-else>
            <article
              v-for="msg in messages"
              :key="msg.localId"
              class="floating-ai-msg"
              :class="msg.role === 'user' ? 'is-user' : 'is-assistant'"
            >
              <AppAvatar v-if="yundu && msg.role === 'user'" :name="auth.displayName" :src="auth.userInfo?.avatar || ''" :size="28" />
              <div v-if="msg.role !== 'user'" class="floating-ai-msg__avatar">
                <YunduArt v-if="yundu" mark="cat" style="width:28px" />
                <AiCartoonMascot v-else :size="28" :mood="msg.streaming ? 'thinking' : 'idle'" />
              </div>
              <div class="floating-ai-msg__body">
                <!-- 工具调用 / 执行进度胶囊 -->
                <div v-if="msg.steps && msg.steps.length" class="floating-ai-steps">
                  <span class="floating-ai-steps__dot" :class="{ 'is-busy': msg.streaming }"></span>
                  <span>{{ msg.steps[msg.steps.length - 1] }}</span>
                </div>
                <div v-if="msg.role === 'user'" class="floating-ai-bubble floating-ai-bubble--user">{{ msg.content }}</div>
                <div v-else class="floating-ai-bubble floating-ai-bubble--assistant">
                  <AiMessageContent v-if="msg.content && AiMessageContent" :content="msg.content" :streaming="Boolean(msg.streaming)" />
                  <span v-else-if="msg.content" class="floating-ai-plain">{{ msg.content }}</span>
                  <span v-else-if="msg.streaming" class="floating-ai-thinking">正在思考中…</span>
                </div>

                <!-- 兼容旧域两阶段确认操作卡 -->
                <div v-if="msg.actions && msg.actions.length" class="floating-ai-actions">
                  <div v-for="act in msg.actions" :key="act.actionToken || act.token" class="floating-ai-action-card">
                    <div class="floating-ai-action-card__title">
                      <strong>{{ act.summary || act.domain || '待确认操作' }}</strong>
                      <em>{{ actionStatusText(act.status) }}</em>
                    </div>
                    <div v-if="act.status === 'PENDING'" class="floating-ai-action-card__btns">
                      <button type="button" class="is-confirm" :disabled="act.busy" @click="handleConfirmAction(act)">
                        {{ act.busy ? '执行中…' : '确认执行' }}
                      </button>
                      <button type="button" :disabled="act.busy" @click="handleCancelAction(act)">取消</button>
                    </div>
                  </div>
                </div>
              </div>
            </article>
          </template>
        </div>

        <p v-if="errorMsg" class="floating-ai-error" role="alert">{{ errorMsg }}</p>

        <!-- 底部输入区 -->
        <form class="floating-ai-composer" @submit.prevent="submitMessage">
          <textarea
            ref="inputEl"
            v-model="draft"
            rows="1"
            maxlength="2000"
            :placeholder="viewport.w <= 540 ? '输入问题或操作指令…' : '告诉我你想查什么，或让我帮你执行什么操作…'"
            :disabled="sending"
            @keydown.enter.exact.prevent="submitMessage"
          />
          <button
            v-if="sending"
            type="button"
            class="floating-ai-send is-stop"
            title="停止生成"
            aria-label="停止生成"
            @click="stopStreaming"
          >
            <i class="fa-solid fa-stop" aria-hidden="true"></i>
          </button>
          <button
            v-else
            type="submit"
            class="floating-ai-send"
            :disabled="!draft.trim()"
            title="发送"
            aria-label="发送消息"
          >
            <i class="fa-solid fa-paper-plane" aria-hidden="true"></i>
          </button>
        </form>
      </section>
    </Transition>

    <!-- 悬浮可拖动 2D 卡通按钮 -->
    <button
      v-show="!hideChatOrb && !inlineUserAssistant"
      ref="orbEl"
      type="button"
      data-no-scene-pulse
      class="floating-ai-orb"
      :class="{ 'is-open': panelOpen, 'is-dragging': isDragging || isPanelDragging, 'is-dock-left': dockSide === 'left' }"
      :style="orbStyle"
      :aria-expanded="panelOpen"
      aria-label="打开小云悬浮助手（可拖动位置）"
      @pointerdown="onOrbPointerDown"
      @pointermove="onOrbPointerMove"
      @pointerup="onOrbPointerUp"
      @pointercancel="onOrbPointerUp"
      @click="onOrbClick"
      @mouseenter="orbHovered = true"
      @mouseleave="orbHovered = false"
    >
      <span v-if="!panelOpen && orbHovered && !isDragging" class="floating-ai-orb__tip">
        点我问小云 · 可拖动
      </span>
      <AppIcon v-if="theme.isPorcelain" name="sparkles" :size="22" />
      <YunduArt v-else-if="yundu" mark="cat" style="width:38px" />
      <template v-else>
        <span class="floating-ai-orb__ring" aria-hidden="true"></span>
        <AiCartoonMascot :size="orbSize - 6" orb :mood="sending ? 'thinking' : (orbHovered || panelOpen ? 'happy' : 'idle')" />
        <span class="floating-ai-orb__badge">AI</span>
      </template>
    </button>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, shallowRef, watch } from 'vue'
import { useRouter } from 'vue-router'
import { inApp } from '@/screen/shared/native'
import { useAuthStore } from '@/screen/app/store/auth'
import { useEventBus, useMediaQuery, useResizeObserver } from '@vueuse/core'
import { useThemeStore } from '@/screen/app/store/theme'
import { getToken } from '@/screen/shared/api/token'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import {
  cancelAgentAction,
  chatCompletionsUrl,
  confirmAgentAction,
  fetchChatActions,
  fetchChatMessages,
  fetchChatSessions
} from '@/screen/entities/ai/api'
import { useYundu } from '@/screen/shared/theme/yundu'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import AiCartoonMascot from '@/screen/widgets/AiCartoonMascot.vue'

const ORB_SIZES = { cloud: 50, ink: 50, tech: 74, porcelain: 46 }
const PANEL_WIDTH = 428
const PANEL_HEIGHT = 580
const ORB_PANEL_GAP = 10
const EDGE_MARGIN = 12
const POS_STORAGE_KEY = 'lxq_floating_ai_pos_v1'

const QUICK_PROMPTS = [
  '查看我加入的群聊列表',
  '查一下我的简历和分享状态',
  '平台现在在招什么开发岗？',
  '看看我的未读站内通知'
]

const router = useRouter()
const smallAdmin = useMediaQuery('(max-width: 700px)')
const inlineUserAssistant = computed(() => smallAdmin.value && router.currentRoute.value.path.endsWith('/system/user'))
useEventBus('portal:assistant-toggle').on(togglePanel)
const yundu = useYundu()
const auth = useAuthStore()
const theme = useThemeStore()

const rootEl = ref(null)
const orbEl = ref(null)
const panelEl = ref(null)
const messagesEl = ref(null)
const inputEl = ref(null)

const panelOpen = ref(false)
const AiMessageContent = shallowRef(null)
const historyOpen = ref(false)
const historyButton = ref(null)
const orbHovered = ref(false)

// 悬浮图标与对话窗黏合联动位置（拖动图标或对话窗标题栏均整体同步移动并持久化）
const pos = reactive({ x: 0, y: 0 })
const panelSide = ref('left') // 'left' = 弹窗紧贴图标左侧；'right' = 弹窗紧贴图标右侧
const viewport = reactive({ w: window.innerWidth, h: window.innerHeight, top: 0 })
const compact = useMediaQuery('(max-width: 767px)')
const shortTouchScreen = useMediaQuery('(pointer: coarse) and (max-height: 767px)')
const hideChatOrb = computed(() => router.currentRoute.value.name === 'PortalChat'
  && (inApp || compact.value || shortTouchScreen.value))
const isDragging = ref(false)
const isPanelDragging = ref(false)
let dragState = null
let panelDragState = null

// 会话与消息（与智能问数共用 /ai/assistant/v1，持久化当前会话）
const sessions = ref([])
const sessionsLoading = ref(false)
const currentSessionId = ref(null)
const currentSessionName = ref('')
const messages = ref([])
const messagesLoading = ref(false)
const draft = ref('')
const sending = ref(false)
const errorMsg = ref('')
let activeAbortController = null
let localSeq = 0

const sessionStorageKey = computed(() => {
  const uid = auth.userInfo?.userId || 'default'
  return `lxq_floating_ai_session_${uid}`
})

const orbSize = computed(() => ORB_SIZES[theme.theme])
const dockSide = computed(() => (pos.x + orbSize.value / 2 < viewport.w / 2 ? 'left' : 'right'))

const orbStyle = computed(() => ({
  '--floating-ai-orb-size': `${orbSize.value}px`,
  left: `${Math.round(pos.x)}px`,
  top: `${Math.round(pos.y)}px`
}))

function getPanelDimensions() {
  return {
    width: Math.min(PANEL_WIDTH, viewport.w - 24),
    height: Math.min(PANEL_HEIGHT, viewport.h - 88)
  }
}

function choosePanelSideForOrb(orbX) {
  const { width } = getPanelDimensions()
  const vw = viewport.w
  const fitsLeft = orbX - width - ORB_PANEL_GAP >= EDGE_MARGIN
  const fitsRight = orbX + orbSize.value + ORB_PANEL_GAP + width <= vw - EDGE_MARGIN
  if (orbX + orbSize.value / 2 >= vw / 2) {
    return fitsLeft ? 'left' : 'right'
  }
  return fitsRight ? 'right' : 'left'
}

function computeAnchoredPanelRect() {
  const vw = viewport.w
  const vh = viewport.h
  const { width, height } = getPanelDimensions()
  let left = panelSide.value === 'left'
    ? pos.x - width - ORB_PANEL_GAP
    : pos.x + orbSize.value + ORB_PANEL_GAP
  left = Math.max(EDGE_MARGIN, Math.min(vw - width - EDGE_MARGIN, left))
  let top = pos.y + orbSize.value / 2 - height / 2
  top = Math.max(12, Math.min(vh - height - 12, top))
  return { left, top, width, height }
}

const panelStyle = computed(() => {
  const vh = viewport.h
  if (compact.value) {
    const height = Math.min(600, Math.max(0, vh - 20))
    return {
      left: '10px',
      right: '10px',
      top: `${viewport.top + Math.round((vh - height) / 2)}px`,
      width: 'auto',
      height: `${height}px`
    }
  }
  const { left, top, width, height } = computeAnchoredPanelRect()
  return {
    left: `${Math.round(left)}px`,
    top: `${Math.round(top)}px`,
    width: `${Math.round(width)}px`,
    height: `${Math.round(height)}px`
  }
})

function clampPosition(x, y) {
  const maxX = Math.max(EDGE_MARGIN, viewport.w - orbSize.value - EDGE_MARGIN)
  const maxY = Math.max(64, viewport.h - orbSize.value - EDGE_MARGIN)
  return {
    x: Math.max(EDGE_MARGIN, Math.min(maxX, x)),
    y: Math.max(64, Math.min(maxY, y))
  }
}

function initPosition() {
  viewport.w = rootEl.value?.clientWidth || window.innerWidth
  updateViewport()
  let orbLoaded = false
  try {
    const saved = JSON.parse(localStorage.getItem(POS_STORAGE_KEY) || 'null')
    if (saved && typeof saved.x === 'number' && typeof saved.y === 'number') {
      const clamped = clampPosition(saved.x, saved.y)
      pos.x = clamped.x
      pos.y = clamped.y
      orbLoaded = true
      if (saved.side === 'left' || saved.side === 'right') {
        panelSide.value = saved.side
      } else {
        panelSide.value = choosePanelSideForOrb(pos.x)
      }
    }
  } catch { /* 忽略无效缓存 */ }
  if (!orbLoaded) {
    // 默认靠右侧偏中下位置，与右下角漂流瓶/聊天发送区错开
    const defaultY = viewport.w <= 540 ? viewport.h - orbSize.value - 80 : Math.round(viewport.h * .56)
    const defaultPos = clampPosition(viewport.w - orbSize.value - 14, defaultY)
    pos.x = defaultPos.x
    pos.y = defaultPos.y
    panelSide.value = choosePanelSideForOrb(pos.x)
  }
}

function savePosition() {
  try {
    localStorage.setItem(
      POS_STORAGE_KEY,
      JSON.stringify({ x: Math.round(pos.x), y: Math.round(pos.y), side: panelSide.value })
    )
  } catch { /* ignore */ }
}

function onPanelHeadPointerDown(event) {
  if (event.button !== 0 || compact.value) return
  if (event.target?.closest?.('button, a, input, textarea')) return
  const rect = computeAnchoredPanelRect()
  panelDragState = {
    pointerId: event.pointerId,
    startX: event.clientX,
    startY: event.clientY,
    originPanelLeft: rect.left,
    originPanelTop: rect.top,
    side: panelSide.value,
    moved: false
  }
  event.currentTarget.setPointerCapture?.(event.pointerId)
}

function onPanelHeadPointerMove(event) {
  if (!panelDragState || panelDragState.pointerId !== event.pointerId) return
  const dx = event.clientX - panelDragState.startX
  const dy = event.clientY - panelDragState.startY
  if (!panelDragState.moved && Math.hypot(dx, dy) >= 3) {
    panelDragState.moved = true
    isPanelDragging.value = true
  }
  if (!panelDragState.moved) return

  const vw = viewport.w
  const vh = viewport.h
  const { width, height } = getPanelDimensions()
  const side = panelDragState.side

  // 弹窗与 2D 图标黏合为一体移动，且双方都不超出视口边界
  let nextPanelLeft
  if (side === 'left') {
    const minLeft = EDGE_MARGIN
    const maxLeft = Math.max(minLeft, vw - EDGE_MARGIN - orbSize.value - ORB_PANEL_GAP - width)
    nextPanelLeft = Math.max(minLeft, Math.min(maxLeft, panelDragState.originPanelLeft + dx))
    pos.x = nextPanelLeft + width + ORB_PANEL_GAP
  } else {
    const minLeft = EDGE_MARGIN + orbSize.value + ORB_PANEL_GAP
    const maxLeft = Math.max(minLeft, vw - EDGE_MARGIN - width)
    nextPanelLeft = Math.max(minLeft, Math.min(maxLeft, panelDragState.originPanelLeft + dx))
    pos.x = nextPanelLeft - ORB_PANEL_GAP - orbSize.value
  }

  const nextPanelTop = Math.max(12, Math.min(vh - height - 12, panelDragState.originPanelTop + dy))
  pos.y = Math.max(12, Math.min(vh - orbSize.value - 12, nextPanelTop + height / 2 - orbSize.value / 2))
}

function onPanelHeadPointerUp(event) {
  if (!panelDragState || panelDragState.pointerId !== event.pointerId) return
  const wasDrag = panelDragState.moved
  panelDragState = null
  isPanelDragging.value = false
  event.currentTarget.releasePointerCapture?.(event.pointerId)
  if (event.type === 'pointercancel') return
  if (wasDrag) {
    savePosition()
  }
}

function onOrbPointerDown(event) {
  if (event.button !== 0) return
  dragState = {
    pointerId: event.pointerId,
    startX: event.clientX,
    startY: event.clientY,
    originX: pos.x,
    originY: pos.y,
    moved: false
  }
  event.currentTarget.setPointerCapture?.(event.pointerId)
}

function onOrbPointerMove(event) {
  if (!dragState || dragState.pointerId !== event.pointerId) return
  const dx = event.clientX - dragState.startX
  const dy = event.clientY - dragState.startY
  if (!dragState.moved && Math.hypot(dx, dy) >= 6) {
    dragState.moved = true
    isDragging.value = true
  }
  if (!dragState.moved) return
  const next = clampPosition(dragState.originX + dx, dragState.originY + dy)
  pos.x = next.x
  pos.y = next.y
  // 拖动 2D 图标时弹窗紧跟黏合；靠近屏幕边放不下时自动切到另一侧紧贴
  const { width } = getPanelDimensions()
  if (panelSide.value === 'left' && pos.x - width - ORB_PANEL_GAP < EDGE_MARGIN) {
    panelSide.value = 'right'
  } else if (panelSide.value === 'right' && pos.x + orbSize.value + ORB_PANEL_GAP + width > viewport.w - EDGE_MARGIN) {
    panelSide.value = 'left'
  }
}

function onOrbPointerUp(event) {
  if (!dragState || dragState.pointerId !== event.pointerId) return
  const wasDrag = dragState.moved
  dragState = null
  isDragging.value = false
  event.currentTarget.releasePointerCapture?.(event.pointerId)
  if (wasDrag) {
    savePosition()
    return
  }
  togglePanel()
}

function onOrbClick(event) {
  if (event.detail === 0) togglePanel()
}

function updateViewport() {
  viewport.h = Math.min(window.innerHeight, window.visualViewport?.height ?? window.innerHeight)
  viewport.top = window.visualViewport?.offsetTop ?? 0
}

function onWindowResize() {
  updateViewport()
  const clamped = clampPosition(pos.x, pos.y)
  pos.x = clamped.x
  pos.y = clamped.y
  const { width } = getPanelDimensions()
  if (panelSide.value === 'left' && pos.x - width - ORB_PANEL_GAP < EDGE_MARGIN) {
    panelSide.value = 'right'
  } else if (panelSide.value === 'right' && pos.x + orbSize.value + ORB_PANEL_GAP + width > viewport.w - EDGE_MARGIN) {
    panelSide.value = 'left'
  }
}

// 仅在首次打开面板时并行加载 Markdown 和代码高亮。慢网或加载失败仍可直接阅读纯文本。
async function loadMessageRenderer() {
  if (AiMessageContent.value) return
  const renderer = await import('@/screen/features/ai-assistant/AiMessageContent.vue').catch(() => null)
  if (!renderer) return
  const area = messagesEl.value
  const atBottom = area && area.scrollHeight - area.scrollTop - area.clientHeight <= 2
  AiMessageContent.value = renderer.default
  if (atBottom) await nextTick(scrollToBottom)
}

function closePanel() {
  historyOpen.value = false
  panelOpen.value = false
  nextTick(() => {
    const trigger = document.querySelector('.site-header__assistant')
    const target = trigger?.getClientRects().length ? trigger
      : document.querySelector('.site-header__more, .site-header__menu-button') || orbEl.value
    target?.focus({ preventScroll: true })
  })
}

function onPanelEscape(event) {
  if (event.key !== 'Escape' || !panelOpen.value || event.defaultPrevented || event.isComposing ||
      !document.documentElement.classList.contains('portal-shell') || document.querySelector('dialog[open]')) return
  event.preventDefault()
  if (historyOpen.value) {
    historyOpen.value = false
    historyButton.value?.focus({ preventScroll: true })
  } else closePanel()
}

async function togglePanel() {
  panelOpen.value = !panelOpen.value
  if (panelOpen.value) {
    // 展开时确保弹窗与图标紧贴且不超出边界
    const { width } = getPanelDimensions()
    const fitsCurrent = panelSide.value === 'left'
      ? pos.x - width - ORB_PANEL_GAP >= EDGE_MARGIN
      : pos.x + orbSize.value + ORB_PANEL_GAP + width <= viewport.w - EDGE_MARGIN
    if (!fitsCurrent) {
      panelSide.value = choosePanelSideForOrb(pos.x)
    }
    loadMessageRenderer()
    await ensureSessionLoaded()
    await nextTick()
    scrollToBottom()
    if (!compact.value) inputEl.value?.focus()
  }
}

function saveActiveSessionId(id) {
  try {
    if (id != null) localStorage.setItem(sessionStorageKey.value, String(id))
    else localStorage.removeItem(sessionStorageKey.value)
  } catch { /* ignore */ }
}

function readSavedSessionId() {
  try {
    const raw = localStorage.getItem(sessionStorageKey.value)
    return raw && /^\d+$/.test(raw) ? Number(raw) : null
  } catch {
    return null
  }
}

async function loadSessionsList() {
  sessionsLoading.value = true
  try {
    const list = await fetchChatSessions()
    sessions.value = Array.isArray(list) ? list : []
  } catch {
    sessions.value = []
  } finally {
    sessionsLoading.value = false
  }
}

async function loadSessionMessages(sessionId) {
  if (!sessionId) {
    messages.value = []
    return
  }
  messagesLoading.value = true
  errorMsg.value = ''
  try {
    const [msgList, actionList] = await Promise.all([
      fetchChatMessages(sessionId).catch(() => []),
      fetchChatActions(sessionId).catch(() => [])
    ])
    const actionsByMsg = Array.isArray(actionList) ? actionList : []
    const mapped = (Array.isArray(msgList) ? msgList : []).map((m) => ({
      localId: `m-${m.id || ++localSeq}`,
      role: m.role,
      content: m.content || '',
      steps: parseSteps(m.stepsJson),
      actions: [],
      streaming: false
    }))
    // 将未关联到特定消息的最近操作卡附到最后一条 assistant 消息上
    if (actionsByMsg.length && mapped.length) {
      const lastAssistant = [...mapped].reverse().find((m) => m.role === 'assistant')
      if (lastAssistant) {
        lastAssistant.actions = actionsByMsg.slice(-3).map((a) => ({ ...a, busy: false }))
      }
    }
    messages.value = mapped
    await nextTick()
    scrollToBottom()
  } catch (err) {
    errorMsg.value = err?.message || '历史消息读取失败'
  } finally {
    messagesLoading.value = false
  }
}

function parseSteps(stepsJson) {
  if (!stepsJson) return []
  try {
    const arr = typeof stepsJson === 'string' ? JSON.parse(stepsJson) : stepsJson
    if (!Array.isArray(arr)) return []
    return arr.map((item) => (typeof item === 'string' ? item : item?.text || '')).filter(Boolean).slice(-3)
  } catch {
    return []
  }
}

/** 打开悬浮窗时恢复同一会话（除非用户点击了“新建对话”） */
async function ensureSessionLoaded() {
  await loadSessionsList()
  if (currentSessionId.value) {
    const existing = sessions.value.find((s) => String(s.id) === String(currentSessionId.value))
    if (existing) {
      currentSessionName.value = existing.sessionName || '当前会话'
      if (!messages.value.length) await loadSessionMessages(existing.id)
      return
    }
  }
  const savedId = readSavedSessionId()
  const matched = savedId
    ? sessions.value.find((s) => String(s.id) === String(savedId))
    : sessions.value[0]
  if (matched) {
    currentSessionId.value = matched.id
    currentSessionName.value = matched.sessionName || '历史会话'
    saveActiveSessionId(matched.id)
    await loadSessionMessages(matched.id)
  } else {
    currentSessionId.value = null
    currentSessionName.value = '新对话'
    messages.value = []
  }
}

async function toggleHistory() {
  historyOpen.value = !historyOpen.value
  if (historyOpen.value) {
    await loadSessionsList()
  }
}

async function selectSession(session) {
  if (sending.value) stopStreaming()
  historyOpen.value = false
  currentSessionId.value = session.id
  currentSessionName.value = session.sessionName || '历史会话'
  saveActiveSessionId(session.id)
  await loadSessionMessages(session.id)
}

function startNewConversation() {
  if (sending.value) stopStreaming()
  historyOpen.value = false
  currentSessionId.value = null
  currentSessionName.value = '新对话'
  messages.value = []
  errorMsg.value = ''
  saveActiveSessionId(null)
  nextTick(() => inputEl.value?.focus())
}

function openInFullAssistant() {
  panelOpen.value = false
  const query = currentSessionId.value ? { sessionId: String(currentSessionId.value) } : {}
  router.push({ name: 'AiAssistant', query })
}

function sendQuickPrompt(text) {
  draft.value = text
  submitMessage()
}

function stopStreaming() {
  if (activeAbortController) {
    activeAbortController.abort()
    activeAbortController = null
  }
  sending.value = false
  const last = messages.value[messages.value.length - 1]
  if (last?.streaming) last.streaming = false
}

async function submitMessage() {
  const question = draft.value.trim()
  if (!question || sending.value) return
  draft.value = ''
  errorMsg.value = ''
  historyOpen.value = false

  messages.value.push({
    localId: `u-${++localSeq}`,
    role: 'user',
    content: question,
    steps: [],
    actions: [],
    streaming: false
  })
  const assistantMsg = reactive({
    localId: `a-${++localSeq}`,
    role: 'assistant',
    content: '',
    steps: ['正在连接小云助手…'],
    actions: [],
    streaming: true
  })
  messages.value.push(assistantMsg)
  sending.value = true
  await nextTick()
  scrollToBottom()

  const controller = new AbortController()
  activeAbortController = controller

  try {
    const token = getToken() || auth.token
    const payload = { question }
    if (currentSessionId.value) payload.sessionId = currentSessionId.value

    const resp = await fetch(chatCompletionsUrl(), {
      method: 'POST',
      headers: {
        'Content-Type': 'application/json',
        Accept: 'text/event-stream',
        ...(token ? { Authorization: `Bearer ${token}` } : {})
      },
      body: JSON.stringify(payload),
      signal: controller.signal
    })
    if (!resp.ok || !resp.body) {
      throw new Error(`请求失败（HTTP ${resp.status}）`)
    }

    const reader = resp.body.getReader()
    const decoder = new TextDecoder('utf-8')
    let buffer = ''
    let eventName = 'message'
    let dataLines = []

    const flushEvent = () => {
      if (!dataLines.length) {
        eventName = 'message'
        return
      }
      const rawData = dataLines.join('\n')
      dataLines = []
      const ev = eventName || 'message'
      eventName = 'message'
      handleSseEvent(ev, rawData, assistantMsg)
    }

    while (true) {
      const { value, done } = await reader.read()
      if (done) break
      buffer += decoder.decode(value, { stream: true })
      const lines = buffer.split(/\r?\n/)
      buffer = lines.pop() || ''
      for (const line of lines) {
        if (line === '') {
          flushEvent()
        } else if (line.startsWith('event:')) {
          eventName = line.slice(6).trim()
        } else if (line.startsWith('data:')) {
          dataLines.push(line.slice(5).replace(/^ /, ''))
        }
      }
    }
    flushEvent()
  } catch (err) {
    if (err?.name !== 'AbortError') {
      errorMsg.value = err?.message || '发送失败，请稍后重试'
      if (!assistantMsg.content) {
        assistantMsg.content = '刚才网络抖了一下，你可以再发一次试试～'
      }
    }
  } finally {
    assistantMsg.streaming = false
    sending.value = false
    if (activeAbortController === controller) activeAbortController = null
    loadSessionsList().catch(() => {})
    await nextTick()
    scrollToBottom()
  }
}

function handleSseEvent(eventName, rawData, assistantMsg) {
  if (eventName === 'session') {
    try {
      const parsed = JSON.parse(rawData)
      if (parsed?.sessionId) {
        currentSessionId.value = parsed.sessionId
        currentSessionName.value = parsed.sessionName || currentSessionName.value || '当前会话'
        saveActiveSessionId(parsed.sessionId)
      }
    } catch { /* ignore */ }
    return
  }
  if (eventName === 'status') {
    const text = unwrapJsonString(rawData).trim()
    if (text) assistantMsg.steps.push(text)
    scrollToBottom()
    return
  }
  if (eventName === 'message') {
    assistantMsg.content += unwrapJsonString(rawData)
    scrollToBottom()
    return
  }
  if (eventName === 'action') {
    try {
      const view = JSON.parse(rawData)
      if (view?.actionToken || view?.token) assistantMsg.actions.push({ ...view, busy: false })
      scrollToBottom()
    } catch { /* ignore */ }
    return
  }
  if (eventName === 'error') {
    errorMsg.value = unwrapJsonString(rawData) || '服务暂时不可用'
    return
  }
  if (eventName === 'done') {
    assistantMsg.streaming = false
  }
}

function unwrapJsonString(raw) {
  if (!raw) return ''
  try {
    const parsed = JSON.parse(raw)
    if (typeof parsed === 'string') return parsed
    if (parsed && typeof parsed.content === 'string') return parsed.content
    if (parsed && typeof parsed.message === 'string') return parsed.message
    if (parsed && typeof parsed.text === 'string') return parsed.text
    return raw
  } catch {
    return raw
  }
}

async function handleConfirmAction(act) {
  const token = act?.actionToken || act?.token
  if (!token || act.busy) return
  act.busy = true
  try {
    const res = await confirmAgentAction(token)
    act.status = res?.status || 'EXECUTED'
  } catch (err) {
    errorMsg.value = err?.message || '确认执行失败'
  } finally {
    act.busy = false
  }
}

async function handleCancelAction(act) {
  const token = act?.actionToken || act?.token
  if (!token || act.busy) return
  act.busy = true
  try {
    const res = await cancelAgentAction(token)
    act.status = res?.status || 'CANCELED'
  } catch (err) {
    errorMsg.value = err?.message || '取消操作失败'
  } finally {
    act.busy = false
  }
}

function actionStatusText(status) {
  return ({ PENDING: '待确认', EXECUTED: '已执行', CANCELED: '已取消', EXPIRED: '已过期', FAILED: '失败' })[status] || status || ''
}

function scrollToBottom() {
  const el = messagesEl.value
  if (el) el.scrollTop = el.scrollHeight
}

function formatShortTime(raw) {
  if (!raw) return ''
  const d = new Date(String(raw).replace(' ', 'T'))
  if (Number.isNaN(d.getTime())) return ''
  return `${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')} ${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
}

watch(orbSize, (size, previous) => {
  if (pos.x + previous / 2 >= viewport.w / 2) pos.x += previous - size
  onWindowResize()
})

// 页面样式异步加载后可能多出滚动条槽，按固定层的实际宽度调整贴边位置。
useResizeObserver(rootEl, ([{ contentRect }]) => {
  const width = Math.round(contentRect.width)
  if (!width || width === viewport.w) return
  if (viewport.w - pos.x - orbSize.value <= 14) pos.x += width - viewport.w
  viewport.w = width
  onWindowResize()
})

watch(() => auth.sessionIdentity, () => {
  stopStreaming()
  currentSessionId.value = null
  currentSessionName.value = ''
  messages.value = []
  sessions.value = []
  panelOpen.value = false
})

onMounted(() => {
  initPosition()
  window.addEventListener('keydown', onPanelEscape)
  window.visualViewport?.addEventListener('resize', onWindowResize)
  window.visualViewport?.addEventListener('scroll', onWindowResize)
  window.addEventListener('resize', onWindowResize, { passive: true })
})

onBeforeUnmount(() => {
  stopStreaming()
  window.removeEventListener('keydown', onPanelEscape)
  window.visualViewport?.removeEventListener('resize', onWindowResize)
  window.visualViewport?.removeEventListener('scroll', onWindowResize)
  window.removeEventListener('resize', onWindowResize)
})
</script>

<style scoped>
.floating-ai-root {
  position: fixed;
  inset: 0;
  z-index: 1800;
  pointer-events: none;
  font-family: var(--portal-sans, var(--screen-font-sans, system-ui, sans-serif));
}

/* 悬浮卡通图标按钮 */
.floating-ai-orb {
  position: fixed;
  top: 0;
  left: 0;
  display: grid;
  place-items: center;
  width: var(--floating-ai-orb-size);
  height: var(--floating-ai-orb-size);
  padding: 0;
  border: 0;
  border-radius: 50%;
  background: radial-gradient(circle at 32% 28%, rgba(255, 255, 255, .96), rgba(243, 236, 255, .92) 66%, rgba(224, 212, 252, .9));
  box-shadow:
    0 12px 28px -8px rgba(88, 28, 135, .36),
    0 0 0 2px rgba(255, 255, 255, .85),
    0 0 20px rgba(168, 85, 247, .24);
  cursor: grab;
  pointer-events: auto;
  touch-action: none;
  transition: box-shadow 180ms ease, filter 180ms ease;
}

.floating-ai-orb:hover {
  box-shadow:
    0 16px 34px -8px rgba(88, 28, 135, .48),
    0 0 0 2.5px rgba(233, 213, 255, .95),
    0 0 28px rgba(168, 85, 247, .42);
}

.floating-ai-orb.is-dragging {
  cursor: grabbing;
  box-shadow:
    0 20px 42px -6px rgba(88, 28, 135, .56),
    0 0 0 3px rgba(192, 132, 252, .95);
}

.floating-ai-orb__ring {
  position: absolute;
  inset: -4px;
  border-radius: 50%;
  border: 1.5px solid rgba(168, 85, 247, .42);
  pointer-events: none;
}

.floating-ai-orb__badge {
  position: absolute;
  right: 1px;
  bottom: 1px;
  padding: 1px 6px;
  border-radius: 999px;
  font-size: 10px;
  font-weight: 800;
  letter-spacing: .04em;
  color: #fff;
  background: linear-gradient(135deg, #7c3aed, #a855f7);
  box-shadow: 0 2px 8px rgba(124, 58, 237, .45);
}

/* 水墨的小尺寸入口保留吉祥物，让外圈和角标也按比例收紧。 */
html:not([data-portal-theme]) .floating-ai-orb {
  box-shadow: 0 4px 12px -4px rgba(88, 28, 135, .25), 0 0 9px rgba(168, 85, 247, .13);
}

html:not([data-portal-theme]) .floating-ai-orb:is(:hover, :focus-visible, .is-dragging) {
  box-shadow: 0 6px 14px -4px rgba(88, 28, 135, .32), 0 0 12px rgba(168, 85, 247, .22);
}

html:not([data-portal-theme]) .floating-ai-orb__ring {
  inset: -2px;
  border-width: 1px;
}

html:not([data-portal-theme]) .floating-ai-orb__badge {
  right: -1px;
  bottom: 0;
  padding: 0 4px;
  font-size: 9px;
  line-height: 13px;
  box-shadow: 0 1px 4px rgba(124, 58, 237, .3);
}

.floating-ai-orb__tip {
  position: absolute;
  right: calc(100% + 10px);
  top: 50%;
  transform: translateY(-50%);
  padding: 6px 11px;
  border-radius: 999px;
  background: rgba(24, 24, 38, .88);
  color: #f8fafc;
  font-size: 12px;
  white-space: nowrap;
  box-shadow: 0 8px 20px rgba(0, 0, 0, .22);
  pointer-events: none;
}

.floating-ai-orb.is-dock-left .floating-ai-orb__tip {
  right: auto;
  left: calc(100% + 10px);
}

@keyframes floating-ai-pulse {
  0% { transform: scale(0.96); opacity: 0.72; }
  75% { transform: scale(1.16); opacity: 0; }
  100% { transform: scale(1.16); opacity: 0; }
}

/* 悬浮对话窗（类百度云 AI 助手卡片） */
.floating-ai-panel {
  position: fixed;
  display: flex;
  flex-direction: column;
  border-radius: 18px;
  overflow: hidden;
  color: var(--portal-text, var(--screen-text-primary, #1f2329));
  background: var(--portal-surface, var(--screen-bg-card, #ffffff));
  border: 1px solid color-mix(in srgb, #a855f7 26%, var(--portal-border, rgba(0, 0, 0, .1)));
  box-shadow:
    0 22px 54px -14px rgba(30, 18, 56, .34),
    0 0 0 1px rgba(255, 255, 255, .14) inset;
  pointer-events: auto;
}

.floating-ai-panel.is-dragging {
  transition: none;
  box-shadow:
    0 28px 66px -14px rgba(30, 18, 56, .45),
    0 0 0 1.5px rgba(168, 85, 247, .35) inset;
}

.floating-ai-panel__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 10px 12px;
  background: linear-gradient(120deg,
    color-mix(in srgb, #9333ea 11%, var(--portal-surface, #fff)),
    color-mix(in srgb, #6366f1 7%, var(--portal-surface, #fff)));
  border-bottom: 1px solid var(--portal-border, rgba(0, 0, 0, .08));
  cursor: grab;
  user-select: none;
  touch-action: none;
}

.floating-ai-panel.is-dragging .floating-ai-panel__head {
  cursor: grabbing;
}

.floating-ai-panel__brand {
  display: flex;
  align-items: center;
  gap: 9px;
  min-width: 0;
}

.floating-ai-panel__titles {
  display: grid;
  min-width: 0;
  gap: 1px;
}

.floating-ai-panel__titles strong {
  font-size: 14px;
  font-weight: 700;
  line-height: 1.25;
}

.floating-ai-panel__titles small {
  color: var(--portal-muted, var(--screen-text-secondary, #6b7280));
  font-size: 11px;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.floating-ai-panel__head-actions {
  display: flex;
  align-items: center;
  gap: 4px;
  flex: 0 0 auto;
}

.floating-ai-icon-btn {
  display: grid;
  place-items: center;
  width: 30px;
  height: 30px;
  border: 0;
  border-radius: 8px;
  color: var(--portal-muted, #64748b);
  background: transparent;
  cursor: pointer;
  transition: background-color 140ms ease, color 140ms ease;
}

.floating-ai-icon-btn:hover,
.floating-ai-icon-btn.is-active {
  color: #7c3aed;
  background: color-mix(in srgb, #7c3aed 12%, transparent);
}

.floating-ai-icon-btn:disabled {
  opacity: .45;
  cursor: not-allowed;
}

/* 历史会话列表 */
.floating-ai-history {
  max-height: 210px;
  display: flex;
  flex-direction: column;
  background: var(--portal-soft, rgba(124, 58, 237, .04));
  border-bottom: 1px solid var(--portal-border, rgba(0, 0, 0, .08));
}

.floating-ai-history__bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 7px 12px;
  font-size: 11.5px;
  color: var(--portal-muted, #64748b);
}

.floating-ai-history__new {
  padding: 3px 9px;
  border: 1px solid color-mix(in srgb, #7c3aed 40%, transparent);
  border-radius: 999px;
  background: transparent;
  color: #7c3aed;
  font-size: 11px;
  font-weight: 600;
  cursor: pointer;
}

.floating-ai-history__list {
  margin: 0;
  padding: 0 8px 8px;
  list-style: none;
  overflow-y: auto;
  display: grid;
  gap: 3px;
}

.floating-ai-history__item {
  display: flex;
  width: 100%;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 7px 9px;
  border: 0;
  border-radius: 8px;
  background: transparent;
  color: inherit;
  font-size: 12.5px;
  text-align: left;
  cursor: pointer;
}

.floating-ai-history__item:hover {
  background: color-mix(in srgb, #7c3aed 9%, transparent);
}

.floating-ai-history__item.is-active {
  color: #7c3aed;
  font-weight: 600;
  background: color-mix(in srgb, #7c3aed 13%, transparent);
}

.floating-ai-history__name {
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.floating-ai-history__item small {
  flex: 0 0 auto;
  font-size: 10.5px;
  color: var(--portal-muted, #94a3b8);
}

.floating-ai-history__empty {
  padding: 14px;
  text-align: center;
  font-size: 12px;
  color: var(--portal-muted, #94a3b8);
}

/* 消息区域 */
.floating-ai-messages {
  flex: 1;
  min-height: 0;
  padding: 12px;
  overflow-y: auto;
  display: flex;
  flex-direction: column;
  gap: 12px;
  overscroll-behavior: contain;
}

.floating-ai-empty {
  margin: auto;
  font-size: 12.5px;
  color: var(--portal-muted, #94a3b8);
}

.floating-ai-welcome {
  margin: auto 0;
  padding: 14px 8px;
  text-align: center;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
}

.floating-ai-welcome h3 {
  margin: 2px 0 0;
  font-size: 16px;
}

.floating-ai-welcome p {
  margin: 0;
  font-size: 12.5px;
  line-height: 1.55;
  color: var(--portal-muted, #64748b);
  max-width: 300px;
}

.floating-ai-chips {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 6px;
  margin-top: 6px;
}

.floating-ai-chips button {
  padding: 6px 11px;
  border-radius: 999px;
  border: 1px solid color-mix(in srgb, #8b5cf6 30%, var(--portal-border, #e2e8f0));
  background: color-mix(in srgb, #8b5cf6 7%, transparent);
  color: inherit;
  font-size: 12px;
  cursor: pointer;
  transition: border-color 140ms ease, background-color 140ms ease;
}

.floating-ai-chips button:hover {
  border-color: #8b5cf6;
  background: color-mix(in srgb, #8b5cf6 15%, transparent);
}

.floating-ai-msg {
  display: flex;
  gap: 8px;
  align-items: flex-start;
}

.floating-ai-msg.is-user {
  justify-content: flex-end;
}

.floating-ai-msg__avatar {
  flex: 0 0 auto;
  margin-top: 2px;
}

.floating-ai-msg__body {
  display: flex;
  flex-direction: column;
  gap: 5px;
  max-width: calc(100% - 36px);
  min-width: 0;
}

.floating-ai-msg.is-assistant .floating-ai-msg__body {
  flex: 1 1 auto;
}

.floating-ai-msg.is-user .floating-ai-msg__body {
  max-width: 82%;
}

.floating-ai-steps {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 11px;
  color: var(--portal-muted, #64748b);
  padding: 3px 8px;
  border-radius: 999px;
  background: color-mix(in srgb, #8b5cf6 8%, transparent);
  align-self: flex-start;
}

.floating-ai-steps__dot {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: #8b5cf6;
}

@media (prefers-reduced-motion: no-preference) {
  html:not([data-ambient-paused], [data-ambient-inactive]) .floating-ai-orb:not(.is-dragging):is(:hover, :focus-visible) .floating-ai-orb__ring {
    animation: floating-ai-pulse var(--motion-duration-900ms) ease-out;
  }

  html:not([data-ambient-paused], [data-ambient-inactive]) .floating-ai-steps__dot.is-busy {
    animation: floating-ai-pulse var(--motion-duration-1200ms) ease-in-out 3;
  }
}

.floating-ai-bubble {
  padding: 10px 12px;
  border-radius: 13px;
  font-size: 13px;
  line-height: 1.6;
  word-break: break-word;
  background: var(--portal-soft, #f3f4f6);
  border: 1px solid var(--portal-border, rgba(0, 0, 0, .06));
  min-width: 0;
  overflow: hidden;
}

.floating-ai-plain { white-space: pre-wrap; }

.floating-ai-bubble--user {
  white-space: pre-wrap;
  color: #fff;
  background: linear-gradient(135deg, #7c3aed, #6366f1);
  border-color: transparent;
}

.floating-ai-thinking {
  color: var(--portal-muted, #64748b);
  font-size: 12.5px;
}

/* 适配悬浮小窗内的 AiMessageContent（Markdown / 表格 / 代码块 / ECharts 图表） */
.floating-ai-bubble--assistant :deep(.ai-content) {
  gap: 8px;
  min-width: 0;
  max-width: 100%;
  font-size: 13px;
  line-height: 1.6;
}

.floating-ai-bubble--assistant :deep(.markdown-body) {
  font-size: 13px;
  line-height: 1.6;
  min-width: 0;
  overflow-wrap: anywhere;
}

.floating-ai-bubble--assistant :deep(.markdown-body h1),
.floating-ai-bubble--assistant :deep(.markdown-body h2),
.floating-ai-bubble--assistant :deep(.markdown-body h3),
.floating-ai-bubble--assistant :deep(.markdown-body h4) {
  margin: 10px 0 6px;
  font-size: 13.5px;
  line-height: 1.4;
}

.floating-ai-bubble--assistant :deep(.markdown-body p) {
  margin: 0 0 6px;
}

.floating-ai-bubble--assistant :deep(.markdown-body p:last-child) {
  margin-bottom: 0;
}

.floating-ai-bubble--assistant :deep(.markdown-body ul),
.floating-ai-bubble--assistant :deep(.markdown-body ol) {
  margin: 4px 0 8px;
  padding-left: 18px;
}

.floating-ai-bubble--assistant :deep(.ai-table) {
  margin: 6px 0 8px;
  max-width: 100%;
  overflow-x: auto;
  border-radius: 8px;
  border: 1px solid var(--portal-border, rgba(0, 0, 0, .09));
  background: var(--portal-surface, rgba(255, 255, 255, .72));
}

.floating-ai-bubble--assistant :deep(.ai-table table) {
  width: 100%;
  margin: 0;
  font-size: 12px;
  border-collapse: collapse;
}

.floating-ai-bubble--assistant :deep(.ai-table th),
.floating-ai-bubble--assistant :deep(.ai-table td) {
  padding: 5px 8px;
  white-space: nowrap;
}

.floating-ai-bubble--assistant :deep(.ai-code) {
  margin: 6px 0;
  max-width: 100%;
  border-radius: 9px;
}

.floating-ai-bubble--assistant :deep(.ai-code pre) {
  max-height: 220px;
  font-size: 11.5px;
}

.floating-ai-bubble--assistant :deep(.chart-card) {
  margin: 6px 0;
  border-radius: 10px;
  overflow: hidden;
  border: 1px solid var(--portal-border, rgba(0, 0, 0, .08));
  background: var(--portal-surface, #ffffff);
}

.floating-ai-bubble--assistant :deep(.chart-card__header) {
  padding: 7px 10px;
  font-size: 12px;
}

.floating-ai-bubble--assistant :deep(.chart-card__canvas) {
  width: 100%;
  height: 228px;
  min-height: 220px;
}

.floating-ai-actions {
  display: grid;
  gap: 6px;
}

.floating-ai-action-card {
  padding: 8px 10px;
  border-radius: 10px;
  border: 1px solid color-mix(in srgb, #8b5cf6 35%, transparent);
  background: color-mix(in srgb, #8b5cf6 7%, var(--portal-surface, #fff));
  font-size: 12px;
}

.floating-ai-action-card__title {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  margin-bottom: 6px;
}

.floating-ai-action-card__title em {
  font-style: normal;
  color: #7c3aed;
  font-weight: 600;
}

.floating-ai-action-card__btns {
  display: flex;
  gap: 6px;
}

.floating-ai-action-card__btns button {
  padding: 4px 10px;
  border-radius: 7px;
  border: 1px solid var(--portal-border, #cbd5e1);
  background: var(--portal-surface, #fff);
  color: inherit;
  font-size: 11.5px;
  cursor: pointer;
}

.floating-ai-action-card__btns button.is-confirm {
  color: #fff;
  background: #7c3aed;
  border-color: #7c3aed;
}

.floating-ai-error {
  margin: 0 12px 6px;
  padding: 6px 10px;
  border-radius: 8px;
  font-size: 12px;
  color: #dc2626;
  background: rgba(220, 38, 38, .1);
}

/* 输入框 */
.floating-ai-composer {
  display: flex;
  align-items: flex-end;
  gap: 8px;
  padding: 9px 10px;
  border-top: 1px solid var(--portal-border, rgba(0, 0, 0, .08));
  background: var(--portal-surface, #fff);
}

.floating-ai-composer textarea {
  flex: 1;
  min-width: 0;
  min-height: 36px;
  max-height: 92px;
  padding: 7px 10px;
  border-radius: 10px;
  border: 1px solid var(--portal-border, rgba(0, 0, 0, .14));
  background: var(--portal-soft, #f8fafc);
  color: inherit;
  font: 13px/1.45 inherit;
  resize: none;
  outline: none;
}

.floating-ai-composer textarea:focus {
  border-color: #8b5cf6;
  box-shadow: 0 0 0 2px rgba(139, 92, 246, .16);
}

.floating-ai-send {
  display: grid;
  place-items: center;
  width: 36px;
  height: 36px;
  flex: 0 0 auto;
  border: 0;
  border-radius: 10px;
  color: #fff;
  background: linear-gradient(135deg, #7c3aed, #6366f1);
  cursor: pointer;
}

.floating-ai-send:disabled {
  opacity: .45;
  cursor: not-allowed;
}

.floating-ai-send.is-stop {
  background: #ef4444;
}

/* 科技主题适配 */
html[data-portal-theme='tech'] .floating-ai-orb {
  background: radial-gradient(circle at 35% 28%, rgba(30, 41, 59, .95), rgba(15, 23, 42, .95));
  box-shadow:
    0 12px 30px -6px rgba(0, 0, 0, .6),
    0 0 0 1.5px color-mix(in srgb, var(--screen-color-accent, #2dd4bf) 60%, transparent),
    0 0 24px color-mix(in srgb, #a855f7 38%, transparent);
}

html[data-portal-theme='tech'] .floating-ai-panel {
  border-color: color-mix(in srgb, var(--screen-color-accent, #2dd4bf) 42%, transparent);
  box-shadow:
    0 24px 60px -12px rgba(0, 0, 0, .72),
    0 0 32px -10px color-mix(in srgb, var(--screen-color-accent, #2dd4bf) 38%, transparent);
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-orb {
  color: var(--portal-ember);
  background: var(--portal-surface);
  border: 1px solid var(--portal-control-border);
  box-shadow: var(--portal-shadow);
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-orb:is(:hover, .is-open) {
  background: var(--portal-accent-soft);
  border-color: var(--portal-accent);
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-root :is(.floating-ai-panel, .floating-ai-orb__tip) {
  color: var(--portal-text);
  background: var(--porcelain-overlay, var(--portal-surface));
  border: 1px solid var(--portal-hairline);
  box-shadow: var(--portal-shadow);
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-panel {
  border-radius: var(--porcelain-panel-radius, var(--cloud-radius));
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-panel__head {
  background: var(--portal-surface);
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-bubble--user {
  color: var(--portal-accent-on);
  background: var(--portal-accent);
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-root :is(.floating-ai-send:not(.is-stop), .floating-ai-action-card__btns button.is-confirm) {
  color: var(--portal-on-primary);
  background: var(--portal-primary);
  border-color: transparent;
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-send.is-stop {
  color: var(--portal-surface);
  background: var(--portal-danger);
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-root :is(.floating-ai-icon-btn, .floating-ai-history__item):is(:hover, .is-active) {
  color: var(--portal-ember);
  background: var(--portal-accent-soft);
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-history__new {
  color: var(--portal-ember);
  border-color: var(--portal-control-border);
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-root :is(.floating-ai-action-card, .floating-ai-chips button, .floating-ai-steps) {
  background: var(--portal-accent-soft);
  border-color: var(--portal-border);
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-action-card__title em {
  color: var(--portal-ember);
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-steps__dot {
  background: var(--portal-accent);
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-error {
  color: var(--portal-danger);
  background: color-mix(in srgb, var(--portal-danger) 10%, var(--portal-surface));
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-composer textarea {
  background: var(--portal-surface);
  border-color: var(--portal-control-border);
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-composer textarea:focus {
  border-color: var(--portal-accent);
  box-shadow: 0 0 0 2px var(--portal-halo);
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-root :is(button, a):focus-visible {
  outline: 2px solid var(--portal-accent);
  outline-offset: 2px;
}

/* 弹窗出入动画 */
.floating-ai-pop-enter-active,
.floating-ai-pop-leave-active {
  transition: opacity 180ms ease, transform 200ms cubic-bezier(.22, 1, .36, 1);
}

.floating-ai-pop-enter-from,
.floating-ai-pop-leave-to {
  opacity: 0;
  transform: scale(0.92) translateY(8px);
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-root :is(.floating-ai-pop-enter-active, .floating-ai-pop-leave-active) {
  transition: opacity var(--portal-motion-normal) var(--motion-ease-standard-out),
    transform var(--portal-motion-normal) var(--portal-motion-ease);
}

html:is([data-portal-theme='porcelain'], [data-portal-theme='cloud']) .floating-ai-root :is(.floating-ai-pop-enter-from, .floating-ai-pop-leave-to) {
  transform: translateY(4px);
}

@media (max-width: 767px) {
  :global(body:has(.site-header__assistant) .floating-ai-orb),
  .floating-ai-orb.is-open { display: none; }
  .floating-ai-panel__head { padding: 8px; gap: 4px; }
  .floating-ai-panel__head-actions { gap: 0; }
  .floating-ai-icon-btn { width: 38px; height: 40px; }
  .floating-ai-composer textarea { min-height: 44px; font-size: 16px; line-height: 1.5; }
  .floating-ai-send { width: 44px; height: 44px; }
  .floating-ai-history { max-height: 30%; overflow: auto; }
  .floating-ai-panel__head { touch-action: auto; }
}
</style>
