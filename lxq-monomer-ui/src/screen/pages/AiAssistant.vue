<template>
  <div class="assistant-page" :class="{ 'is-sidebar-collapsed': !compact && sidebarCollapsed }"
       data-quiet-motion :style="{ '--assistant-visual-height': `${visualHeight}px` }"
       @pointerdown="dismissSessionActions">
    <dialog id="assistant-session-drawer" ref="sessionDrawer" class="assistant-page__drawer"
            aria-label="会话列表" @close="onDrawerClosed" @cancel.prevent="onDrawerCancel"
            @pointerdown="drawerBackdrop = $event.target === sessionDrawer"
            @click.self="drawerBackdrop && closeDrawer()" @keydown.esc="closeSessionActions">
    </dialog>
    <Teleport defer to="#assistant-session-drawer" :disabled="!compact">
      <aside v-show="compact || !sidebarCollapsed" id="assistant-session-sidebar"
             class="assistant-page__sidebar" aria-label="AI 会话列表" @keydown.esc="closeSessionActions">
        <div class="assistant-page__sidebar-head">
          <h2>
            <ServiceIcon v-if="appPhone" name="sparkles" />
            <CloudGlyph v-else-if="!inApp && theme.isCloud" name="ai" :size="32" />
            <AiAvatar v-else :size="25" />
            <span>智能问数</span>
          </h2>
          <button ref="searchToggle" class="icon-button" type="button" aria-label="搜索会话" title="搜索会话"
                  :aria-expanded="searchOpen" aria-controls="assistant-session-search" @click="toggleSearch">
            <AppIcon v-if="appPhone" name="search" /><i v-else class="fa-solid fa-magnifying-glass" aria-hidden="true"></i>
          </button>
          <button v-if="compact" ref="drawerClose" class="icon-button" type="button" aria-label="关闭会话列表" @click="closeDrawer">
            <AppIcon v-if="appPhone" name="close" /><i v-else class="fa-solid fa-xmark" aria-hidden="true"></i>
          </button>
          <button v-else ref="sidebarClose" class="icon-button" type="button" aria-label="收起会话列表" title="收起会话列表"
                  @click="setSidebarCollapsed(true)">
            <AppIcon v-if="appPhone" name="sidebar" /><i v-else class="fa-solid fa-table-columns" aria-hidden="true"></i>
          </button>
        </div>

        <button ref="newSessionButton" class="assistant-page__new" type="button" :disabled="submitting" @click="newChat">
          <AppIcon v-if="appPhone" name="plus" /><i v-else class="fa-solid fa-plus" aria-hidden="true"></i>
          新会话
        </button>

        <label v-show="searchOpen" id="assistant-session-search" class="assistant-page__session-search" data-search-field>
          <AppIcon v-if="appPhone" name="search" /><i v-else class="fa-solid fa-magnifying-glass" aria-hidden="true"></i>
          <input ref="sessionSearchInput" v-model="sessionSearch" type="search" autocomplete="off"
                 placeholder="搜索会话标题" aria-label="搜索会话标题" @keydown.esc.prevent.stop="toggleSearch" />
        </label>
        <div v-if="sessionsLoading" class="assistant-page__skeletons" aria-label="正在加载会话">
          <SkeletonBlock v-for="i in 5" :key="i" height="38px" />
        </div>
        <div v-else-if="sessionsError" class="assistant-page__empty">
          <span>{{ sessionsError }}</span>
          <AppButton type="plain" @click="loadSessions">重新加载</AppButton>
        </div>
        <div v-else-if="!sessions.length" class="assistant-page__empty">
          <AppIcon v-if="appPhone" name="message" /><i v-else class="fa-regular fa-comments" aria-hidden="true"></i><span>还没有历史会话</span>
        </div>
        <p v-else-if="!sessionGroups.length" class="assistant-page__empty" role="status">没有匹配的会话</p>
        <div v-else class="assistant-page__sessions"
             v-sliding-highlight="sessionHighlight">
          <section v-for="group in sessionGroups" :key="group.label" :aria-label="group.label">
            <h3 class="assistant-page__history-title">{{ group.label }}</h3>
            <ul>
              <li v-for="session in group.sessions" :key="session.id">
                <div class="assistant-page__session" :class="{ 'is-active': currentSessionId === session.id }">
                  <button v-if="editingId !== session.id" class="assistant-page__session-main" type="button"
                          :aria-current="currentSessionId === session.id ? 'page' : undefined"
                          :title="session.sessionName || '未命名会话'" :disabled="submitting" @click="openSession(session)">
                    <span>{{ session.sessionName || '未命名会话' }}</span>
                  </button>
                  <div v-else class="assistant-page__session-rename">
                    <input
                      ref="renameInput" v-model.trim="editingName" maxlength="20" aria-label="会话名称"
                      @click.stop @keydown.enter.prevent.stop="commitRename(session)"
                      @keydown.esc.prevent.stop="cancelRename" @blur="commitRename(session)"
                    />
                  </div>
                  <template v-if="currentSessionId === session.id && editingId !== session.id">
                    <button class="session-op" type="button" :aria-label="`${session.sessionName || '未命名会话'}的会话操作`"
                            title="会话操作"
                            :aria-expanded="sessionActionsId === session.id" :aria-controls="`assistant-session-actions-${session.id}`"
                            @click="toggleSessionActions(session, $event.currentTarget)">
                      <AppIcon v-if="appPhone" name="more" /><i v-else class="fa-solid fa-ellipsis" aria-hidden="true"></i>
                    </button>
                    <div v-show="sessionActionsId === session.id" :id="`assistant-session-actions-${session.id}`" class="assistant-page__session-ops"
                         v-sliding-highlight="{ items: 'button' }">
                      <button type="button" @click="beginRename(session)"><AppIcon v-if="appPhone" name="edit" /><i v-else class="fa-solid fa-pen" aria-hidden="true"></i> 重命名会话</button>
                      <button type="button" class="is-danger" :disabled="sending" @click="requestDelete(session, $event.currentTarget)">
                        <AppIcon v-if="appPhone" name="trash" /><i v-else class="fa-regular fa-trash-can" aria-hidden="true"></i> 删除会话
                      </button>
                    </div>
                  </template>
                </div>
              </li>
            </ul>
          </section>
        </div>

        <YunduArt v-if="yundu" scene="mountain" class="yd-assistant-mountain" />
      </aside>
    </Teleport>

    <section class="assistant-page__workspace" :class="{ 'is-start': showWelcome }" aria-label="智能问数工作区">
      <header class="assistant-page__topbar">
        <button v-if="phone" type="button" class="icon-button" aria-label="返回上一页" @click="requestLeave">
          <AppIcon v-if="appPhone" name="arrow-left" /><i v-else class="fa-solid fa-arrow-left" aria-hidden="true"></i>
        </button>
        <button v-if="compact || sidebarCollapsed" ref="drawerTrigger" class="icon-button" type="button"
                aria-label="打开会话列表" title="打开会话列表" :aria-haspopup="compact ? 'dialog' : undefined"
                :aria-controls="compact ? 'assistant-session-drawer' : 'assistant-session-sidebar'"
                :aria-expanded="compact ? drawerOpen : !sidebarCollapsed" @click="compact ? openDrawer() : setSidebarCollapsed(false)">
          <AppIcon v-if="appPhone" name="sidebar" /><i v-else class="fa-solid fa-table-columns" aria-hidden="true"></i>
        </button>
        <div class="assistant-page__title">
          <strong>{{ sessionName || '智能问数' }}</strong>
        </div>
        <button v-if="compact || sidebarCollapsed" class="icon-button" type="button"
                aria-label="新会话" title="新会话" :disabled="submitting" @click="newChat">
          <AppIcon v-if="appPhone" name="plus" /><i v-else class="fa-solid fa-plus" aria-hidden="true"></i>
        </button>
      </header>

      <section v-if="showWelcome" class="assistant-page__welcome">
        <div v-if="yundu && auth.isLoggedIn" class="yd-assistant-greeting">
          <AppAvatar :name="auth.displayName" :src="auth.userInfo?.avatar" :size="36" />
          <span>{{ auth.displayName }}，你好</span>
        </div>
        <YunduArt v-if="yundu" scene="books" class="yd-assistant-desk" />
        <div v-if="appPhone || (!inApp && theme.isCloud)" class="assistant-mascot">
          <ServiceIcon v-if="reducedMotion" name="sparkles" />
          <button v-else type="button" data-no-scene-pulse aria-label="重播智能问数标题动效" @click="welcomeReplay += 1">
            <ServiceIcon name="sparkles" />
          </button>
        </div>
        <div v-else class="assistant-page__seal">
          <button v-if="!reducedMotion" type="button" data-no-scene-pulse aria-label="重播智能问数标题动效" title="重播标题动效"
                  @click="welcomeReplay += 1"><span>问</span></button>
          <span v-else aria-hidden="true">问</span>
          <span v-if="welcomeReplay" :key="welcomeReplay" class="assistant-page__seal-wake" aria-hidden="true"></span>
        </div>
        <h1 :key="welcomeReplay">今天想查些什么？</h1>
        <p>查询有权访问的数据，或生成待确认的操作预览。</p>
      </section>

      <div v-show="!showWelcome" class="assistant-page__history">
        <div ref="messageList" class="assistant-page__messages" tabindex="0" role="region" aria-label="会话消息" @scroll.passive="onMessageScroll">
          <div v-if="historyLoading" class="assistant-page__history-state" aria-busy="true" aria-label="正在载入消息">
            <SkeletonBlock v-for="i in 3" :key="i" height="52px" />
          </div>
          <div v-else-if="historyError" class="assistant-page__history-state">
            <p role="alert">{{ historyError }}</p>
            <div class="assistant-page__history-actions">
              <AppButton v-if="requestedSessionId" type="plain" @click="loadRequestedSession(route.query.sessionId)">重新加载</AppButton>
              <AppButton type="plain" @click="newChat">新会话</AppButton>
            </div>
          </div>
          <div ref="messageStack">
            <template v-for="(message, index) in messages" :key="message.localId || index">
              <article v-if="message.role === 'user'" class="assistant-message is-user">
                <div class="assistant-message__bubble chat-bubble" data-chat-side="self">
                  <ChatAttachmentStrip v-if="message.attachments?.length" :attachments="message.attachments" />
                  <div class="assistant-message__text">{{ message.content }}</div>
                </div>
                <AppAvatar v-if="yundu && auth.isLoggedIn" :name="auth.displayName" :src="auth.userInfo?.avatar" :size="36" />
              </article>
              <article v-else class="assistant-message is-assistant">
                <div v-if="yundu" class="yd-assistant-sign"><InkSeal text="问" :size="27" />智能问数</div>
                <div class="assistant-message__body chat-bubble chat-bubble--prose">
                  <div v-if="message.generation && (message.generation !== 'completed' || index === messages.length - 1)"
                       class="assistant-message__status chat-feedback" :class="`is-${message.generation}`"
                       :data-tone="message.generation === 'failed' ? 'error' : undefined" role="status">
                    <AppIcon v-if="appPhone" :name="streamStates[message.generation].glyph" :size="16" />
                    <i v-else :class="streamStates[message.generation].icon" aria-hidden="true"></i>
                    <span>{{ streamStates[message.generation].label }}</span>
                    <span v-if="message.streamError">{{ message.streamError }}</span>
                  </div>
                  <div v-if="message.steps?.length || message.reasoning" class="think" :class="{ 'is-done': message.done }">
                    <button class="think__head" type="button" :aria-expanded="message.thinkOpen" @click="message.thinkOpen = !message.thinkOpen">
                      <AppIcon v-if="appPhone" name="sparkles" /><i v-else class="fa-solid fa-brain" aria-hidden="true"></i>
                      <span class="think__title">
                        {{ message.done ? '执行过程' : '生成过程' }}
                      </span>
                      <span v-if="message.startedAt" class="think__timer">{{ thinkSeconds(message) }}s</span>
                      <AppIcon v-if="appPhone" name="chevron-down" class="think__caret" /><i v-else class="fa-solid fa-chevron-down think__caret" aria-hidden="true"></i>
                    </button>
                    <div v-show="message.thinkOpen" class="think__body">
                      <!-- 深度思考正文（reasoning_content / <think> 块剥离结果）：与正式回答气泡分离 -->
                      <div v-if="message.reasoning" class="think__reasoning">{{ message.reasoning }}</div>
                      <p
                        v-for="(step, stepIndex) in message.steps" :key="stepIndex"
                        class="think__line" :class="{ 'is-current': !message.done && stepIndex === message.steps.length - 1 }"
                      >
                        <AppIcon v-if="appPhone" :name="!message.done && stepIndex === message.steps.length - 1 ? 'clock' : 'check'" :size="14" />
                        <i v-else
                          :class="(!message.done && stepIndex === message.steps.length - 1) ? 'fa-solid fa-spinner fa-spin' : 'fa-solid fa-circle'"
                          aria-hidden="true"
                        ></i>
                        <span>{{ step.text }}</span>
                        <span v-if="stepDurText(message, stepIndex)" class="think__dur">{{ stepDurText(message, stepIndex) }}</span>
                      </p>
                    </div>
                  </div>
                  <AiMessageContent v-if="message.content" :content="message.content" :streaming="!message.done" />
                  <AnswerFeedback v-if="appPhone && message.done && message.content && message.id" :key="message.id" :message-id="message.id" />
                  <AgentConfirmationCard
                    v-if="message.action" :action="message.action" :busy="message.actionBusy" :error="message.actionError"
                    :uncertain="message.actionUncertain" :current-user-id="auth.userInfo?.userId"
                    @confirm="confirmAction(message, $event)" @cancel="cancelAction(message)" @refresh="refreshAction(message)"
                  />
                  <button v-if="message.generation === 'failed'" class="assistant-message__retry" type="button"
                          :disabled="sending" @click="retry(message.jobId, message.version)">
                    <AppIcon v-if="appPhone" name="refresh" /><i v-else class="fa-solid fa-rotate-right" aria-hidden="true"></i> 重试
                  </button>
                </div>
              </article>
            </template>
          </div>
        </div>
        <button v-if="!followingLatest && messages.length" type="button" class="assistant-page__latest icon-button"
                aria-label="回到最新" title="回到最新" @click="returnToLatest">
          <AppIcon v-if="appPhone" name="arrow-down" /><i v-else class="fa-solid fa-arrow-down" aria-hidden="true"></i>
        </button>
      </div>

      <footer class="assistant-page__composer">
        <!-- 编排区：附件 chips 独立一行放在输入框上方；拖拽/粘贴挂在整个编排区 -->
        <div class="assistant-page__composer-box" :class="{ 'is-dragging': dragOver }"
             @dragover.prevent="dragOver = true" @dragleave="dragOver = false" @drop.prevent="onDrop" @paste="onPaste">
          <div class="assistant-page__input" :class="{ 'is-sending': sending }">
            <ChatAttachmentTray v-if="attachments.length" :items="attachments" @remove="removeAttachment" @retry="retryUpload" />
            <span v-if="promptFillRevision" :key="promptFillRevision" class="assistant-page__prompt-stroke" aria-hidden="true"></span>
            <textarea
              ref="inputEl" v-model="input" rows="1" maxlength="4000"
              aria-label="输入你的问题或操作指令" placeholder="输入你的问题或操作指令…"
              enterkeyhint="enter"
              :disabled="historyLoading || !!historyError"
              @input="resizeInput" @keydown.enter.exact="onEnterKey"
            ></textarea>
            <div class="assistant-page__input-tools">
              <span v-if="!touchInput" class="assistant-page__input-hint">Shift + Enter 换行</span>
              <div class="assistant-page__input-actions">
                <button v-if="inApp" type="button" class="is-attach" aria-label="选择图片"
                        :disabled="historyLoading || !!historyError" @click="openAlbum(photoInput, 6 - attachments.length)">
                  <AppIcon name="image" />
                </button>
                <input v-if="inApp" ref="photoInput" type="file" multiple accept="image/*" hidden @change="onFileChange" />
                <button type="button" class="is-attach" :aria-label="inApp ? '上传文件' : '上传图片或文件'" title="上传文件"
                        :disabled="historyLoading || !!historyError"
                        @click="fileInputEl && fileInputEl.click()">
                  <AppIcon v-if="appPhone" name="paperclip" /><i v-else class="fa-solid fa-paperclip" aria-hidden="true"></i>
                </button>
                <input ref="fileInputEl" type="file" multiple :accept="inApp ? ATTACH_ACCEPT.replace('image/*,', '') : ATTACH_ACCEPT" hidden @change="onFileChange" />
                <button v-if="currentJob" type="button" class="is-stop" aria-label="停止生成" @click="stop(currentJob.jobId)">
                  <AppIcon v-if="appPhone" name="square" /><i v-else class="fa-solid fa-stop" aria-hidden="true"></i>
                </button>
                <button v-else type="button" :disabled="submitting || historyLoading || !!historyError || (!input.trim() && !attachments.length)" aria-label="发送消息" @click="ask(input)">
                  <AppIcon v-if="appPhone" name="arrow-up" /><i v-else class="fa-solid fa-arrow-up" aria-hidden="true"></i>
                </button>
              </div>
            </div>
          </div>
        </div>
        <p>请核对重要信息。写操作需要你确认。</p>
      </footer>
      <section v-if="showWelcome" class="assistant-page__suggestions" aria-label="示例问题">
        <div class="assistant-page__examples" v-sliding-highlight="{ items: 'button' }">
          <button v-for="(example, index) in examples" :key="example" type="button" @click="prefillQuestion(example)">
            <ListBadgeIcon v-if="appPhone" :name="['profile', 'updates', 'assistant'][index]" />
            <AppIcon v-else-if="yundu" :name="['user', 'message', 'calendar'][index] || 'sparkles'" :size="19" />
            <CloudGlyph v-else-if="!inApp && theme.isCloud" :name="['user', 'forum', 'calendar'][index] || 'star'" :size="23" />
            <span>{{ example }}</span>
            <AppIcon v-if="appPhone" name="arrow-right" /><i v-else class="fa-solid fa-arrow-right" aria-hidden="true"></i>
          </button>
        </div>
      </section>
    </section>

    <AppModal placement="center" v-model="deleteModal" title="删除会话" width="min(420px, 94vw)"
              :close-on-mask="!deleting" :dismissible="!deleting">
      <p>“{{ deletingSession?.sessionName || '未命名会话' }}”将从你的会话列表移除。管理员仍可在后台查看记录。</p>
      <template #footer>
        <AppButton type="plain" :disabled="deleting" @click="deleteModal = false">取消</AppButton>
        <AppButton type="danger" :loading="deleting" @click="confirmDelete">确认删除</AppButton>
      </template>
    </AppModal>

    <AppConfirm :state="confirmState" @settle="settleConfirmation" />
  </div>
</template>

<script setup>
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import CloudGlyph from '@/screen/widgets/CloudGlyph.vue'
import ListBadgeIcon from '@/screen/shared/ui/ListBadgeIcon.vue'
import ServiceIcon from '@/screen/shared/ui/ServiceIcon.vue'
import { inApp } from '@/screen/shared/native'
import { openAlbum } from '@/screen/shared/openAlbum'
import { useThemeStore } from '@/screen/app/store/theme'
import { useAppPhone } from '@/screen/shared/composables/useAppPhone'
import feedback from '@/utils/feedback'
import { computed, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useEventListener, useMediaQuery, useResizeObserver, useWindowSize } from '@vueuse/core'
import { useRoute, useRouter } from 'vue-router'
import AnswerFeedback from '../features/ai/AnswerFeedback.vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import InkSeal from '@/screen/widgets/ink/InkSeal.vue'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import {
  cancelAgentAction, chatGenerationApi, confirmAgentAction, deleteChatSession,
  fetchAgentAction, fetchChatSessions, renameChatSession,
  uploadAiAttachment
} from '@/screen/entities/ai/api'
import AiMessageContent from '@/screen/features/ai-assistant/AiMessageContent.vue'
import AgentConfirmationCard from '@/screen/features/ai-assistant/AgentConfirmationCard.vue'
import ChatAttachmentTray from '@/screen/features/ai-assistant/ChatAttachmentTray.vue'
import ChatAttachmentStrip from '@/screen/features/ai-assistant/ChatAttachmentStrip.vue'
import '@/screen/features/im/chat-appearance.css'
import {
  ATTACH_ACCEPT, kindOf, validateFile, parseAttachments
} from '@/screen/features/ai-assistant/attachment'
import { attachActionsToMessages, parseStepsJson } from '@/shared/ai/agentHistory'
import { useAiGeneration } from '@/shared/ai/generation'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { focusIfDesktop } from '@/screen/shared/utils/focus'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import AiAvatar from '@/screen/shared/ui/AiAvatar.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'

const appPhone = useAppPhone()
const theme = useThemeStore()
const yundu = useYundu()
const sessionHighlight = {
  items: '.assistant-page__session:has(.assistant-page__session-main:not(:disabled))',
  selected: '.assistant-page__session.is-active'
}

const auth = useAuthStore()
const route = useRoute()
const router = useRouter()
const sessions = ref([])
const sessionsLoading = ref(true)
const sessionsError = ref('')
const currentSessionId = ref(null)
const requestedSessionId = computed(() => parseSessionId(route.query.sessionId))
const sessionName = ref('')
const historyLoading = ref(false)
const historyError = ref('')
const messages = ref([])
const input = ref('')
const { currentJob, submitting, select, submit, stop, retry, restore } = useAiGeneration({
  api: chatGenerationApi,
  userId: () => auth.userInfo?.userId,
  onState: applyHistory,
  onAccepted: openAcceptedSession,
  onError: onGenerationError
})
const sending = computed(() => submitting.value || Boolean(currentJob.value))
const phone = useMediaQuery('(max-width: 767px)')
const { confirmState, confirm, settle: settleConfirmation } = useConfirm()

function discardAssistantDraft() {
  input.value = ''
  attachments.value.forEach(removeAttachment)
  attachments.value = []
  resizeInput()
}

async function requestLeave() {
  if (input.value.trim() || attachments.value.length) {
    const ok = await confirm({
      title: '放弃未发送内容？',
      message: '离开后，尚未发送的问题和附件会丢失。',
      danger: true,
      confirmText: '放弃并离开'
    })
    if (!ok) return
    discardAssistantDraft()
  }
  leaveAssistant()
}

function leaveAssistant() {
  if (window.history.state?.back) router.back()
  else router.replace('/')
}
const compact = useMediaQuery('(max-width: 959px)')
const touchInput = useMediaQuery('(pointer: coarse)')
const reducedMotion = useMediaQuery('(prefers-reduced-motion: reduce)')
const { height: visualHeight } = useWindowSize({ type: 'visual' })
const drawerOpen = ref(false)
const sessionDrawer = ref(null)
const drawerClose = ref(null)
const drawerTrigger = ref(null)
const sidebarClose = ref(null)
const sidebarCollapsed = ref(false)
const searchToggle = ref(null)
const sessionSearchInput = ref(null)
const searchOpen = ref(false)
const sessionSearch = ref('')
const newSessionButton = ref(null)
const sessionActionsId = ref(null)
let drawerBackdrop = false
let sessionActionsTrigger
const messageList = ref(null)
const messageStack = ref(null)
const followingLatest = ref(true)
const inputEl = ref(null)
const promptFillRevision = ref(0)
const welcomeReplay = ref(0)
const editingId = ref(null)
const editingName = ref('')
const renameInput = ref(null)
const deleteModal = ref(false)
const deletingSession = ref(null)
const deleting = ref(false)
let deleteTrigger
let historyRequest = 0
let sessionsRequest = 0
let submittedDraft
const showWelcome = computed(() => !messages.value.length && !historyLoading.value && !historyError.value)
const sessionGroups = computed(() => {
  const term = sessionSearch.value.trim().toLocaleLowerCase()
  const today = new Date()
  today.setHours(0, 0, 0, 0)
  const week = new Date(today)
  week.setDate(week.getDate() - 6)
  const groups = [
    { label: '今天', sessions: [] },
    { label: '过去 7 天', sessions: [] },
    { label: '更早', sessions: [] }
  ]
  for (const session of sessions.value) {
    const name = session.sessionName || '未命名会话'
    if (term && !name.toLocaleLowerCase().includes(term) && editingId.value !== session.id) continue
    const timestamp = Date.parse(session.updateTime || session.createTime)
    const index = timestamp >= today.getTime() ? 0 : timestamp >= week.getTime() ? 1 : 2
    groups[index].sessions.push(session)
  }
  return groups.filter((group) => group.sessions.length)
})

// ---- 多模态附件（上传状态机：uploading → done / failed，可重试） ----
const attachments = ref([])
const photoInput = ref(null)
const fileInputEl = ref(null)
const dragOver = ref(false)
let attachUid = 0

// 旧门户布局的原生返回先经过 usePortalViewport，再由这里决定是否需要确认。
useEventListener(window, 'veqnix:assistant-back-confirm', (event) => {
  if (!input.value.trim() && !attachments.value.length) return
  event.preventDefault()
  requestLeave()
})

// 深度思考计时：生成期间每秒刷新一次，用于状态行的“当前步骤 + 已耗时”展示
const nowTick = ref(Date.now())
let thinkTimer = null
watch(sending, (active) => {
  window.clearInterval(thinkTimer)
  if (active) {
    nowTick.value = Date.now()
    thinkTimer = window.setInterval(() => { nowTick.value = Date.now() }, 1000)
  }
})
function thinkSeconds(message) {
  if (!message.startedAt) return 0
  const end = message.finishedAt || nowTick.value
  return Math.max(0, Math.round((end - message.startedAt) / 1000))
}
/** 单步耗时：下一步出现（或整轮结束）才能确定，≥0.5s 才展示；历史回放用落库时间戳同样可算 */
function stepDurText(message, index) {
  const steps = message.steps || []
  const cur = steps[index]
  if (!cur || !cur.ts) return ''
  const end = steps[index + 1]?.ts || message.finishedAt || 0
  if (!end) return ''
  const d = (end - cur.ts) / 1000
  return d >= 0.5 ? `${d.toFixed(1)}s` : ''
}

const examples = [
  '概括我的个人资料、订阅与简历情况',
  '论坛最近有哪些新帖？',
  '生成我的 AI 对话七日详情',
]

const streamStates = {
  pending: { glyph: 'clock', icon: 'fa-solid fa-circle-notch fa-spin', label: '等待生成' },
  streaming: { glyph: 'clock', icon: 'fa-solid fa-circle-notch fa-spin', label: '正在生成' },
  completed: { glyph: 'check-circle', icon: 'fa-solid fa-circle-check', label: '生成完成' },
  canceled: { glyph: 'square', icon: 'fa-solid fa-circle-stop', label: '已停止生成' },
  failed: { glyph: 'warning', icon: 'fa-solid fa-circle-exclamation', label: '生成失败' },
}

function parseSessionId(value) {
  if (typeof value !== 'number' && typeof value !== 'string') return null
  const id = Number(value)
  return /^[1-9]\d*$/.test(String(value)) && Number.isSafeInteger(id) ? id : null
}

function normalizeSession(session) {
  return { ...session, id: parseSessionId(session.id ?? session.sessionId) }
}

function onMessageScroll() {
  const element = messageList.value
  if (element?.clientHeight) {
    followingLatest.value = element.scrollHeight - element.scrollTop - element.clientHeight <= 48
  }
}

function followMessageTail() {
  const element = messageList.value
  if (followingLatest.value && element?.clientHeight) element.scrollTop = element.scrollHeight
}

function jumpToLatest() {
  followingLatest.value = true
  nextTick(followMessageTail)
}

function returnToLatest() {
  messageList.value?.focus({ preventScroll: true })
  jumpToLatest()
}

useResizeObserver(messageStack, followMessageTail)
useResizeObserver(messageList, followMessageTail)

const nativeInputSizing = globalThis.CSS?.supports?.('field-sizing', 'content')
function resizeInput() {
  if (nativeInputSizing) return
  nextTick(() => {
    const element = inputEl.value
    if (!element) return
    element.style.height = 'auto'
    element.style.height = `${Math.min(element.scrollHeight, 150)}px`
  })
}

function prefillQuestion(text) {
  input.value = text
  promptFillRevision.value += 1
  focusIfDesktop(inputEl.value)
  resizeInput()
  nextTick(() => inputEl.value?.setSelectionRange(text.length, text.length))
}

async function loadSessions({ quiet = false } = {}) {
  const request = ++sessionsRequest
  sessionsLoading.value = !quiet && !sessions.value.length
  sessionsError.value = ''
  try {
    const result = await fetchChatSessions()
    if (request !== sessionsRequest) return
    sessions.value = (result || []).map(normalizeSession).filter((session) => session.id)
    const active = sessions.value.find((session) => session.id === currentSessionId.value)
    if (active?.sessionName) sessionName.value = active.sessionName
  } catch (error) {
    if (request !== sessionsRequest) return
    const message = error.message || '会话列表加载失败'
    if (sessions.value.length) feedback.error(message)
    else sessionsError.value = message
  } finally {
    if (request === sessionsRequest) sessionsLoading.value = false
  }
}

// 新会话不再预创建空会话：首个问题发出后由后端按问题内容自动命名，
// 避免侧栏堆积一堆"新会话"
function newChat() {
  if (submitting.value) return
  sessionActionsId.value = null
  closeDrawer()
  if (route.query.sessionId !== undefined) router.push({ name: 'AiAssistant' })
  else loadRequestedSession()
  nextTick(() => focusIfDesktop(inputEl.value))
}

function openSession(session) {
  if (submitting.value) return
  sessionActionsId.value = null
  closeDrawer()
  if (requestedSessionId.value === session.id) {
    if (historyError.value) loadRequestedSession(route.query.sessionId)
    return
  }
  router.push({ name: 'AiAssistant', query: { sessionId: String(session.id) } })
}

function openDrawer() {
  if (!sessionDrawer.value || sessionDrawer.value.open) return
  sessionDrawer.value.showModal()
  drawerOpen.value = true
  drawerClose.value?.focus({ preventScroll: true })
}

function closeDrawer() {
  if (sessionDrawer.value?.open) sessionDrawer.value.close()
}

function onDrawerCancel() {
  if (sessionActionsId.value) {
    sessionActionsId.value = null
    sessionActionsTrigger?.focus({ preventScroll: true })
  } else closeDrawer()
}

function onDrawerClosed() {
  drawerOpen.value = false
  sessionActionsId.value = null
  const target = compact.value || sidebarCollapsed.value ? drawerTrigger.value : newSessionButton.value
  target?.focus({ preventScroll: true })
}

watch(compact, (mobile) => {
  if (!mobile) closeDrawer()
})

function setSidebarCollapsed(collapsed) {
  sidebarCollapsed.value = collapsed
  sessionActionsId.value = null
  nextTick(() => (collapsed ? drawerTrigger.value : sidebarClose.value)?.focus({ preventScroll: true }))
}

function toggleSearch() {
  searchOpen.value = !searchOpen.value
  sessionActionsId.value = null
  if (!searchOpen.value) sessionSearch.value = ''
  nextTick(() => (searchOpen.value ? sessionSearchInput.value : searchToggle.value)?.focus({ preventScroll: true }))
}

function toggleSessionActions(session, trigger) {
  sessionActionsId.value = sessionActionsId.value === session.id ? null : session.id
  sessionActionsTrigger = trigger
}

function dismissSessionActions(event) {
  if (sessionActionsId.value && !event.target.closest('.session-op, .assistant-page__session-ops')) {
    sessionActionsId.value = null
  }
}

function closeSessionActions(event) {
  if (!sessionActionsId.value || editingId.value || deleteModal.value || event.defaultPrevented) return
  event.preventDefault()
  event.stopPropagation()
  sessionActionsId.value = null
  sessionActionsTrigger?.focus({ preventScroll: true })
}

function onGenerationError(error) {
  const message = error.message || '请求失败，请稍后重试。'
  if (historyLoading.value) historyError.value = message
  else feedback.error(message)
}

function showSession(id, name) {
  currentSessionId.value = id
  sessionName.value = name || sessions.value.find((session) => session.id === id)?.sessionName || '未命名会话'
}

function openAcceptedSession(job, payload) {
  const id = parseSessionId(job.conversationId)
  if (!id) return
  showSession(id, job.sessionName)
  const draft = submittedDraft
  if (draft && payload?.question === draft.question && JSON.stringify(payload.attachments) === draft.attachmentsJson) {
    submittedDraft = null
    if (input.value.trim() === draft.input) input.value = ''
    draft.attachments.forEach(removeAttachment)
    resizeInput()
    jumpToLatest()
  }
  if (requestedSessionId.value !== id) {
    router.replace({ name: 'AiAssistant', query: { sessionId: String(id) } })
  }
  loadSessions({ quiet: true })
}

async function loadRequestedSession(value) {
  const request = ++historyRequest
  sessionActionsId.value = null
  currentSessionId.value = null
  sessionName.value = ''
  messages.value = []
  historyLoading.value = false
  historyError.value = ''
  followingLatest.value = true
  const id = parseSessionId(value)
  if (!id) {
    if (value !== undefined) historyError.value = '会话地址无效，请从会话列表选择，或开始新会话。'
    await select(null)
    return
  }
  showSession(id)
  historyLoading.value = true
  await select(id)
  if (request === historyRequest) historyLoading.value = false
}

watch(() => route.query.sessionId, (value) => {
  const id = parseSessionId(value)
  if (id && id === currentSessionId.value) return
  loadRequestedSession(value)
})

function applyHistory({ messages: history = [], generations = [], actions = [] }) {
  const previous = new Map(messages.value.map((message) => [message.localId, message]))
  const wasGenerating = messages.value.some((message) => !message.done)
  const jobs = new Map(generations.map((job) => [String(job.messageId), job]))
  const list = history.map((message) => {
    const job = jobs.get(String(message.id))
    const steps = parseStepsJson(message.stepsJson)
    const active = job?.status === 'pending' || job?.status === 'streaming'
    return {
      id: message.id, localId: `history-${message.id}`, role: message.role === 'user' ? 'user' : 'assistant',
      content: message.content || '', createTime: message.createTime,
      reasoning: message.reasoningContent || '', steps,
      startedAt: steps[0]?.ts || (job && Date.parse(message.createTime)) || 0,
      finishedAt: active ? 0 : (steps.at(-1)?.ts || 0),
      attachments: message.role === 'user' ? parseAttachments(message.attachments) : [],
      generation: job?.status, jobId: job?.jobId, version: job?.version,
      actionToken: job?.actionToken, streamError: job?.error, action: null, done: !active
    }
  })
  attachActionsToMessages(list, actions)
  messages.value = list.map((message) => {
    const existing = previous.get(message.localId)
    if (!existing) return { ...message, thinkOpen: !message.done }
    if (existing.action?.status && existing.action.status !== 'PENDING' &&
        message.action?.status === 'PENDING' && existing.action.actionToken === message.action.actionToken) {
      message.action = existing.action
    }
    return Object.assign(existing, message)
  })
  historyLoading.value = false
  historyError.value = ''
  if (wasGenerating && list.every((message) => message.done)) loadSessions({ quiet: true })
  nextTick(followMessageTail)
}

async function restoreSession() {
  const value = route.query.sessionId
  if (value !== undefined && !requestedSessionId.value) return loadRequestedSession(value)
  const request = ++historyRequest
  historyLoading.value = true
  const preferred = requestedSessionId.value
  if (preferred) showSession(preferred)
  const id = parseSessionId(await restore(preferred || undefined))
  if (request !== historyRequest) return
  historyLoading.value = false
  if (id && !preferred) {
    showSession(id, currentSessionId.value === id ? sessionName.value : '')
    if (requestedSessionId.value !== id) router.replace({ name: 'AiAssistant', query: { sessionId: String(id) } })
  }
}

function beginRename(session) {
  sessionActionsId.value = null
  editingId.value = session.id
  editingName.value = (session.sessionName || '新会话').slice(0, 20)
  nextTick(() => {
    const element = Array.isArray(renameInput.value) ? renameInput.value[0] : renameInput.value
    element?.focus(); element?.select()
  })
}
function cancelRename() { editingId.value = null; editingName.value = '' }
async function commitRename(session) {
  if (editingId.value !== session.id) return
  const name = editingName.value.trim().slice(0, 20)
  cancelRename()
  if (!name || name === session.sessionName) return
  try {
    await renameChatSession(session.id, name)
    session.sessionName = name
    if (currentSessionId.value === session.id) sessionName.value = name
    feedback.success('会话名称已更新')
  } catch (error) { feedback.error(error.message || '重命名失败') }
}

function requestDelete(session, trigger) {
  deleteTrigger = trigger
  deletingSession.value = session
  deleteModal.value = true
}

watch(deleteModal, (open) => {
  if (open) return
  deletingSession.value = null
  nextTick(() => {
    if (deleteTrigger?.isConnected) return
    const fallback = drawerOpen.value ? drawerClose.value : newSessionButton.value
    fallback?.focus({ preventScroll: true })
  })
})

async function confirmDelete() {
  if (!deletingSession.value || deleting.value) return
  deleting.value = true
  const id = deletingSession.value.id
  try {
    await deleteChatSession(id)
    sessionsRequest += 1
    sessionsLoading.value = false
    sessions.value = sessions.value.filter((item) => item.id !== id)
    if (requestedSessionId.value === id || currentSessionId.value === id) {
      await router.replace({ name: 'AiAssistant' })
    }
    deleteModal.value = false
    sessionActionsId.value = null
    feedback.success('会话已删除')
  } catch (error) { feedback.error(error?.message || '删除未完成，请重试。') }
  finally { deleting.value = false }
}

async function ask(question) {
  const value = String(question || '').trim()
  if (sending.value || historyLoading.value || historyError.value) return
  // 附件就绪检查：上传中阻断，失败时保留草稿与附件
  if (attachments.value.some((a) => a.status === 'uploading')) {
    feedback.warning('附件还在上传中，请稍候')
    return
  }
  const failedCount = attachments.value.filter((a) => a.status === 'failed').length
  if (failedCount) {
    feedback.error('附件上传失败，请重试或移除失败的附件后再发送')
    return
  }
  const ready = attachments.value.filter((a) => a.status === 'done')
  if (!value && !ready.length) return
  const text = value || '请结合附件内容回答'
  const sentAttachments = ready.map(({ kind, name, url, size }) => ({ kind, name, url, size }))
  submittedDraft = { question: text, input: value, attachments: ready, attachmentsJson: JSON.stringify(sentAttachments) }
  await submit({
    sessionId: currentSessionId.value, question: text, datasource: 'all', attachments: sentAttachments
  })
}

function onEnterKey(event) {
  if (touchInput.value || event.isComposing || event.keyCode === 229) return
  event.preventDefault()
  ask(input.value)
}

// ---- 附件上传状态机 ----

/** 附件选择入口（文件选择框变化后焦点回输入框——隐藏 input 会截走键盘输入） */
function onFileChange(e) {
  addFiles(Array.from(e.target.files || []))
  e.target.value = ''   // 允许重复选择同一文件
  nextTick(() => focusIfDesktop(inputEl.value))
}

/** 拖拽放入 */
function onDrop(e) {
  dragOver.value = false
  addFiles(Array.from(e.dataTransfer?.files || []))
}

/** 粘贴截图/文件 */
function onPaste(e) {
  const files = Array.from(e.clipboardData?.files || [])
  if (files.length) {
    e.preventDefault()
    addFiles(files)
  }
}

/** 校验并入列：本地 objectURL 乐观预览，随即异步上传。
 *  item 必须 reactive：异步回调里改 status 若走 raw 对象不触发重渲染（转圈永远不消失） */
function addFiles(files) {
  files.forEach((file) => {
    const error = validateFile(file, attachments.value.length)
    if (error) {
      feedback.error(error)
      return
    }
    const kind = kindOf(file)
    const item = reactive({
      uid: ++attachUid,
      kind,
      name: file.name,
      size: file.size,
      status: 'uploading',
      localUrl: kind === 'image' ? URL.createObjectURL(file) : '',
      url: '',
      file
    })
    attachments.value.push(item)
    startUpload(item)
  })
}

async function startUpload(item) {
  try {
    const uploaded = await uploadAiAttachment(item.file)
    item.url = uploaded?.url || ''
    if (!item.url) throw new Error('上传响应缺少地址')
    item.status = 'done'
  } catch (error) {
    item.status = 'failed'
    feedback.error(error.message || `「${item.name}」上传失败`)
  }
}

/** 失败重试 */
function retryUpload(item) {
  item.status = 'uploading'
  startUpload(item)
}

/** 移除单个附件（释放本地预览句柄） */
function removeAttachment(item) {
  if (item.localUrl) URL.revokeObjectURL(item.localUrl)
  attachments.value = attachments.value.filter((x) => x.uid !== item.uid)
}

function updateAction(message, action) {
  if (!action?.status) throw new Error('服务端未返回操作状态')
  const executedNow = action.status === 'EXECUTED' && message.action?.status !== 'EXECUTED'
  message.action = action
  message.actionUncertain = false
  if (executedNow && action.domain === 'PROFILE' && action.targetUserId != null &&
      String(action.targetUserId) === String(auth.userInfo?.userId)) {
    auth.fetchUser().catch(() => {})
  }
}

async function readAction(message, pendingError = '') {
  try {
    updateAction(message, await fetchAgentAction(message.action.actionToken))
    message.actionError = message.action.status === 'PENDING' ? pendingError : ''
  } catch {
    message.actionUncertain = true
    message.actionError = '暂时无法查询最新结果，请先查询状态。'
  }
}

async function refreshAction(message) {
  if (message.actionBusy) return
  message.actionBusy = true
  message.actionError = ''
  await readAction(message)
  message.actionBusy = false
}

async function submitAction(message, request, fallback) {
  if (message.actionBusy || message.actionUncertain || message.action.status !== 'PENDING') return
  message.actionBusy = true
  message.actionError = ''
  try {
    updateAction(message, await request(message.action.actionToken))
    if (message.action.status === 'PENDING') message.actionError = '服务端仍在等待确认，请核对后继续。'
  } catch (error) {
    await readAction(message, error.message || fallback)
  } finally {
    message.actionBusy = false
  }
}

function confirmAction(message, adminPassword) {
  return submitAction(message, (token) => confirmAgentAction(token, adminPassword), '确认未完成，请核对后重试。')
}

function cancelAction(message) {
  return submitAction(message, cancelAgentAction, '取消未完成，请重试。')
}

onMounted(() => {
  loadSessions()
  restoreSession()
  if (!requestedSessionId.value && !historyError.value) focusIfDesktop(inputEl.value)
})
onBeforeUnmount(() => {
  historyRequest += 1
  sessionsRequest += 1
  window.clearInterval(thinkTimer)
  attachments.value.forEach((item) => { if (item.localUrl) URL.revokeObjectURL(item.localUrl) })
})
</script>

<style scoped>
.assistant-page {
  --assistant-workspace-height: calc(min(100dvh, var(--assistant-visual-height, 100dvh)) - var(--screen-nav-height) - var(--app-safe-top, 0px));
  --assistant-content-width: 768px;
  --assistant-sidebar-width: clamp(284px, 21vw, 328px);
  --assistant-sidebar: color-mix(in srgb, var(--portal-soft) 37%, var(--portal-bg));
  --assistant-sheet: color-mix(in srgb, var(--portal-surface) 68%, var(--portal-bg));
  --assistant-edge: var(--portal-hairline);
  --assistant-text: var(--portal-text);
  --assistant-muted: var(--portal-muted);
  --assistant-accent: var(--portal-accent);
  display: grid;
  min-height: var(--assistant-workspace-height);
  background: var(--assistant-sheet);
  color: var(--assistant-text);
  font-family: var(--portal-sans, var(--screen-font-sans));
}
:global(html:has(.assistant-page__drawer[open])) { overflow: hidden; }
.assistant-page__drawer {
  position: fixed;
  inset: var(--app-safe-top, 0px) auto auto 0;
  width: min(360px, 88vw);
  max-width: none;
  height: calc(min(100dvh, var(--assistant-visual-height, 100dvh)) - var(--app-safe-top, 0px));
  max-height: none;
  margin: 0;
  padding: 0;
  background: transparent;
  border: 0;
}
.assistant-page__drawer::backdrop { background: var(--screen-bg-mask); }
.assistant-page__sidebar {
  display: flex;
  min-width: 0;
  min-height: 0;
  height: 100%;
  padding: 10px 12px calc(10px + env(safe-area-inset-bottom, 0px));
  flex-direction: column;
  color: var(--assistant-text);
  background: var(--assistant-sidebar);
  border-inline-end: 1px solid var(--assistant-edge);
}
.assistant-page__sidebar-head {
  display: flex;
  min-height: 52px;
  align-items: center;
  gap: 1px;
  margin-block-end: 8px;
}
.assistant-page__sidebar-head h2 {
  display: flex;
  flex: 1;
  min-width: 0;
  align-items: center;
  gap: 8px;
  padding-inline-start: 5px;
  color: var(--assistant-text);
  font-size: 15px;
  font-weight: 660;
  line-height: 1.3;
  letter-spacing: 0;
}
.icon-button {
  display: inline-grid;
  flex: 0 0 auto;
  width: 40px;
  height: 40px;
  place-items: center;
  border-radius: 10px;
  color: var(--assistant-muted);
}
.icon-button:hover, .icon-button[aria-expanded='true'] {
  color: var(--assistant-text);
  background: var(--portal-soft);
}
.icon-button:disabled { opacity: .55; cursor: not-allowed; }
.assistant-page :is(.icon-button, .assistant-page__new, .assistant-page__session-main, .session-op) {
  -webkit-tap-highlight-color: transparent;
}
.assistant-page :is(.icon-button, .assistant-page__session-main, .session-op):active:not(:disabled) {
  background: var(--portal-soft);
}
.assistant-page__new {
  display: flex;
  min-height: 42px;
  align-items: center;
  justify-content: center;
  gap: 8px;
  background: var(--portal-surface);
  color: var(--assistant-text);
  border: 1px solid var(--assistant-edge);
  border-radius: 999px;
  font-size: 14px;
  font-weight: 600;
}
.assistant-page__new i { color: var(--assistant-accent); }
.assistant-page__new:hover:not(:disabled) { border-color: var(--assistant-accent); }
.assistant-page__new:disabled { opacity: .56; cursor: not-allowed; }
.assistant-page__session-search {
  display: flex;
  min-height: 40px;
  align-items: center;
  gap: 8px;
  margin-block-start: 10px;
  padding-inline: 10px;
  color: var(--assistant-muted);
  background: var(--portal-surface);
  border: 1px solid var(--assistant-edge);
  border-radius: 9px;
}
.assistant-page__session-search:focus-within { border-color: var(--assistant-accent); }
.assistant-page__session-search input {
  flex: 1;
  min-width: 0;
  padding: 6px 0;
  border: 0;
  background: transparent;
  color: var(--assistant-text);
  font-size: 16px;
}
.assistant-page__sidebar .assistant-page__history-title {
  margin: 17px 9px 3px;
  color: var(--assistant-muted);
  font-size: 12px;
  font-weight: 530;
  letter-spacing: 0;
}
.assistant-page__skeletons { display: grid; gap: 6px; margin-top: 16px; }
.assistant-page__sessions {
  --sliding-highlight-background: var(--portal-soft);
  --sliding-highlight-radius: 9px;
  --sliding-selected-background: var(--portal-accent-soft);
  --sliding-selected-radius: 9px;
  flex: 1;
  min-height: 0;
  padding-block-end: 8px;
  overflow: auto;
  overscroll-behavior: contain;
  scrollbar-gutter: stable;
}
.assistant-page__sessions li { min-width: 0; }
.assistant-page__session {
  position: relative;
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  align-items: center;
  padding: 0 3px 0 10px;
  border: 1px solid transparent;
  border-radius: 9px;
}
.assistant-page__session.is-active {
  grid-template-columns: minmax(0, 1fr) auto;
  color: var(--assistant-accent);
}
.assistant-page__session-main {
  display: flex;
  min-width: 0;
  min-height: 44px;
  padding: 0;
  align-items: center;
  color: inherit;
  text-align: left;
  font-size: 14px;
}
.assistant-page__session-main span { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.assistant-page__session.is-active .assistant-page__session-main { font-weight: 600; }
.assistant-page__session-main:disabled { cursor: not-allowed; opacity: .6; }
.assistant-page__session-rename { min-width: 0; grid-column: 1 / -1; }
.assistant-page__session-rename input { width: 100%; min-height: 44px; padding: 0 8px; color: var(--screen-text-primary); background: var(--screen-bg-card); border: 1px solid var(--screen-border-focus); border-radius: 6px; font-size: 16px; }
.session-op { display: grid; width: 44px; height: 44px; place-items: center; color: var(--screen-text-secondary); border-radius: 8px; }
.session-op:hover, .session-op[aria-expanded='true'] { color: var(--screen-text-primary); background: var(--screen-bg-soft); }
.assistant-page__session-ops {
  --sliding-highlight-background: var(--screen-bg-soft);
  --sliding-highlight-radius: 6px;
  display: grid;
  grid-column: 1 / -1;
  padding: 3px 0;
  border-top: 1px solid var(--screen-border-hairline);
}
.assistant-page__session-ops button { display: flex; min-height: 44px; padding: 4px 12px; align-items: center; gap: 8px; color: var(--screen-text-primary); text-align: left; }
.assistant-page__session-ops .is-danger { color: var(--screen-color-danger); }
.assistant-page__session-ops button:disabled { cursor: not-allowed; opacity: .56; }
.assistant-page__empty { display: grid; padding: 32px 8px; place-items: center; gap: 8px; color: var(--screen-text-secondary); font-size: 13px; text-align: center; }
.assistant-page__empty i { font-size: 18px; }
.assistant-page__workspace {
  display: flex;
  min-width: 0;
  height: var(--assistant-workspace-height);
  flex-direction: column;
}
.assistant-page__workspace.is-start { overflow-y: auto; }
.assistant-page__topbar {
  display: flex;
  min-height: 52px;
  padding: 4px clamp(12px, 2vw, 28px);
  align-items: center;
  flex: 0 0 auto;
  gap: 8px;
  border-bottom: 1px solid var(--assistant-edge);
}
.assistant-page__workspace.is-start .assistant-page__topbar { border-bottom-color: transparent; }
.assistant-page__title { display: flex; min-width: 0; flex: 1; align-items: center; }
.assistant-page__title strong {
  overflow: hidden;
  font-size: 14px;
  font-weight: 620;
  text-overflow: ellipsis;
  white-space: nowrap;
}
.assistant-page__history { position: relative; display: flex; flex: 1; min-height: 0; }
.assistant-page__messages {
  flex: 1;
  min-width: 0;
  padding: 24px max(14px, env(safe-area-inset-right, 0px)) 26px max(14px, env(safe-area-inset-left, 0px));
  overflow-y: auto;
  overscroll-behavior: contain;
  scrollbar-gutter: stable both-edges;
  scroll-behavior: auto;
}
.assistant-page__messages:focus-visible { outline-offset: -2px; }
.assistant-page__history-state { display: grid; width: min(var(--assistant-content-width), 100%); gap: 10px; margin: 0 auto; }
.assistant-page__history-actions { display: flex; gap: 8px; flex-wrap: wrap; }
button.assistant-page__latest {
  position: absolute;
  z-index: 2;
  bottom: 8px;
  inset-inline-end: max(16px, calc((100% - var(--assistant-content-width)) / 2));
  color: var(--assistant-text);
  background: var(--portal-surface);
  border: 1px solid var(--portal-border);
  border-radius: 50%;
  box-shadow: 0 2px 8px color-mix(in srgb, var(--assistant-text) 9%, transparent);
}
button.assistant-page__latest:hover { background: var(--portal-soft); }
.assistant-page__welcome,
.assistant-page__suggestions { width: min(var(--assistant-content-width), calc(100% - 32px)); margin-inline: auto; }
.assistant-page__welcome {
  display: flex;
  align-items: center;
  justify-content: center;
  flex-wrap: wrap;
  gap: 10px 12px;
  margin-block: auto 24px;
  padding-top: 18px;
  text-align: center;
}
.assistant-page__seal {
  position: relative;
  display: grid;
  width: 39px;
  height: 39px;
  place-items: center;
  color: var(--assistant-accent);
}
.assistant-page__seal > :is(button, span:not(.assistant-page__seal-wake)) {
  display: grid;
  width: 39px;
  height: 39px;
  place-items: center;
  color: inherit;
  background: var(--portal-accent-soft);
  border: 1px solid color-mix(in srgb, currentColor 44%, transparent);
  border-radius: 7px 5px 7px 5px;
  font-family: var(--portal-serif);
  font-size: 19px;
  line-height: 1;
}
.assistant-page__seal > button:hover { background: var(--portal-surface); }
.assistant-page__seal-wake { display: none; }
.assistant-page__welcome h1 {
  color: var(--assistant-text);
  font-size: clamp(24px, 4vw, 36px);
  font-weight: 650;
  line-height: 1.2;
  letter-spacing: -.025em;
}
.assistant-page__welcome > p { flex-basis: 100%; color: var(--assistant-muted); font-size: 14px; }
.assistant-page__suggestions { margin-block: 5px auto; padding-bottom: clamp(16px, 7vh, 70px); }
.assistant-page__examples {
  --sliding-highlight-background: var(--portal-soft);
  --sliding-highlight-radius: 10px;
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 10px;
}
.assistant-page__examples button {
  display: inline-flex;
  max-width: 100%;
  min-height: 44px;
  padding: 5px 11px;
  align-items: center;
  gap: 8px;
  color: var(--assistant-muted);
  border: 1px solid var(--assistant-edge);
  border-radius: 10px;
  font-size: 13px;
  line-height: 1.4;
  text-align: left;
}
.assistant-page__examples button:hover { color: var(--assistant-text); }
.assistant-page__examples i { flex: 0 0 auto; font-size: 10px; }
.assistant-message { width: min(var(--assistant-content-width), 100%); margin: 0 auto 32px; }
.assistant-message.is-user { display: flex; justify-content: flex-end; }
.assistant-message__bubble {
  min-width: 0;
  max-width: min(82%, 620px);
  padding: 9px 15px;
  font-size: 15px;
  line-height: 1.65;
  overflow-wrap: anywhere;
}
.assistant-message__text { white-space: pre-wrap; }
.assistant-message__body { min-width: 0; }
.assistant-message__status {
  display: flex;
  align-items: baseline;
  gap: 6px;
  margin-bottom: 8px;
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-xs);
  line-height: 1.5;
}
.assistant-message__status > i { flex-shrink: 0; }
.assistant-message__status > span:first-of-type { flex-shrink: 0; font-weight: 600; }
.assistant-message__status.is-completed > i { color: var(--screen-color-success); }
.think { margin-bottom: 12px; color: var(--screen-text-secondary); font-size: 12px; }
.think__head { display: inline-flex; min-height: 30px; max-width: 100%; align-items: center; gap: 7px; color: inherit; cursor: pointer; }
.think__head > i:first-child { color: var(--screen-color-primary); }
.think__title { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.think__timer { flex: 0 0 auto; padding: 1px 8px; color: var(--screen-color-primary); background: var(--screen-color-primary-soft); border-radius: 999px; font-weight: 700; font-variant-numeric: tabular-nums; }
.think__caret { font-size: 10px; transition: transform var(--screen-transition-fast); }
.think__head[aria-expanded="true"] .think__caret { transform: rotate(180deg); }
.think__body { display: flex; margin: 6px 0 0; padding: 4px 0 2px 12px; flex-direction: column; gap: 5px; border-left: 2px solid var(--screen-color-indigo-soft); }
.think__line { display: flex; align-items: baseline; gap: 8px; color: var(--screen-text-secondary); line-height: 1.55; }
.think__line > i { flex: 0 0 auto; font-size: 8px; }
.think__line.is-current { color: var(--screen-color-primary); font-weight: 600; }
.think__line.is-current > i { color: var(--screen-color-primary); }
.think__dur { flex: 0 0 auto; margin-left: auto; padding-left: 10px; color: var(--screen-text-placeholder); font-size: 10px; font-variant-numeric: tabular-nums; }
/* 深度思考正文块：弱化样式与步骤流区分，长思考可滚动 */
.think__reasoning { max-height: 220px; margin: 2px 0 8px; padding: 7px 10px; overflow-y: auto; color: var(--screen-text-secondary); background: var(--screen-bg-soft); border-radius: 8px; font-size: 12px; line-height: 1.7; white-space: pre-wrap; overflow-wrap: anywhere; }
.think__reasoning::-webkit-scrollbar { width: 4px; }
.think__reasoning::-webkit-scrollbar-thumb { background: var(--screen-border-color); border-radius: 4px; }
.think.is-done .think__body { opacity: .8; }
.assistant-message__retry { min-height: 44px; margin-top: 10px; padding: 0 13px; color: var(--screen-color-primary); border: 1px solid var(--screen-border-color); border-radius: 8px; }
.assistant-page__composer {
  flex: 0 0 auto;
  padding: 0 16px calc(9px + env(safe-area-inset-bottom, 0px));
}
.assistant-page__composer-box { width: min(var(--assistant-content-width), 100%); margin-inline: auto; }
.assistant-page__input {
  position: relative;
  display: flex;
  flex-direction: column;
  gap: 3px;
  padding: 8px 9px 7px;
  background: var(--portal-surface);
  border: 1px solid var(--portal-border);
  border-radius: 20px;
  box-shadow: 0 3px 12px color-mix(in srgb, var(--assistant-text) 7%, transparent);
}
.assistant-page__input:focus-within,
.assistant-page__composer-box.is-dragging .assistant-page__input { border-color: var(--assistant-accent); }
.assistant-page__input textarea {
  width: 100%;
  field-sizing: content;
  min-width: 0;
  min-height: 39px;
  max-height: 150px;
  padding: 6px 7px;
  resize: none;
  color: var(--assistant-text);
  background: transparent;
  border: 0;
  outline: 0;
  font-size: 16px;
  line-height: 1.5;
}
.assistant-page__workspace.is-start .assistant-page__input textarea { min-height: 51px; }
.assistant-page .assistant-page__input textarea:focus-visible { outline: 0; }
.assistant-page__input-tools {
  display: flex;
  min-height: 40px;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding-inline-start: 7px;
}
.assistant-page__input-hint { color: var(--assistant-muted); font-size: 11px; }
.assistant-page__input-actions { display: flex; gap: 4px; align-items: center; margin-inline-start: auto; }
.assistant-page__input-actions button {
  display: grid;
  width: 40px;
  height: 40px;
  place-items: center;
  color: var(--portal-on-primary);
  background: var(--portal-primary);
  border-radius: 50%;
}
.assistant-page__input-actions button:hover:not(:disabled) { background: var(--portal-primary-hover); }
.assistant-page__input-actions button:disabled { color: var(--assistant-muted); background: var(--portal-soft); cursor: not-allowed; }
.assistant-page__input-actions button.is-attach { color: var(--assistant-muted); background: transparent; }
.assistant-page__input-actions button.is-attach:hover:not(:disabled) { color: var(--assistant-text); background: var(--portal-soft); }
.assistant-page__composer > p {
  width: min(var(--assistant-content-width), 100%);
  margin: 7px auto 0;
  color: var(--assistant-muted);
  font-size: 11px;
  line-height: 1.45;
  text-align: center;
}
.assistant-page__prompt-stroke {
  position: absolute;
  inset: auto 13px 0;
  display: none;
  height: 2px;
  background: linear-gradient(90deg, transparent, var(--assistant-accent) 30%, transparent 86%);
  border-radius: 999px;
  pointer-events: none;
  transform-origin: left;
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .assistant-page__sidebar {
  background-image: var(--portal-paper-texture);
}
html[data-portal-theme='tech'] .assistant-page {
  --assistant-sheet: var(--portal-bg);
  --assistant-sidebar: var(--portal-surface);
}
html[data-portal-theme='tech'] .assistant-page__input { border-radius: 16px; }
html[data-portal-theme='tech'] .assistant-message__status:is(.is-pending, .is-streaming) { color: var(--assistant-accent); }

@media (prefers-reduced-motion: no-preference) {
  .assistant-page__drawer[open] { animation: assistant-drawer-in 210ms var(--screen-ease) both; }
  .assistant-page__drawer[open]::backdrop { animation: assistant-fade-in 180ms ease-out both; }
  .assistant-page__welcome { animation: assistant-welcome-in 220ms var(--screen-ease) both; }
  .assistant-page__seal-wake {
    position: absolute;
    inset: 0;
    display: block;
    border: 1px solid currentColor;
    border-radius: 9px;
    pointer-events: none;
    animation: assistant-seal-ink 550ms ease-out both;
  }
  .assistant-page__prompt-stroke { display: block; animation: assistant-prompt-filled 560ms var(--screen-ease) both; }
  .assistant-page__input, .assistant-page__new, .assistant-page__session {
    transition: background-color 150ms ease, border-color 150ms ease;
  }
}

@keyframes assistant-drawer-in { from { opacity: .45; transform: translateX(-20px); } }
@keyframes assistant-welcome-in { from { opacity: 0; transform: translateY(5px); } }
@keyframes assistant-fade-in { from { opacity: 0; } }
@keyframes assistant-prompt-filled {
  0% { opacity: 0; scale: .06 1; }
  48% { opacity: 1; scale: 1; }
  100% { opacity: 0; }
}
@keyframes assistant-seal-ink {
  0% { opacity: .78; scale: .9; }
  100% { opacity: 0; scale: 1.6; }
}

@media (min-width: 960px) {
  .assistant-page { grid-template-columns: var(--assistant-sidebar-width) minmax(0, 1fr); }
  .assistant-page.is-sidebar-collapsed { grid-template-columns: minmax(0, 1fr); }
  .assistant-page__sidebar { height: var(--assistant-workspace-height); }
}
@media (max-width: 767px) {
  .assistant-page {
    --assistant-workspace-height: calc(min(100dvh, var(--assistant-visual-height, 100dvh)) - var(--screen-nav-height) - var(--vx-safe-top, env(safe-area-inset-top, 0px)));
  }
  .assistant-page__composer { padding-inline: 12px; }
  .assistant-page__messages :deep(:is(pre, table)) { max-width: 100%; overflow-x: auto; overscroll-behavior-inline: contain; }
  .assistant-page__messages :deep(a) { overflow-wrap: anywhere; }
  .assistant-page__session .session-op { opacity: 1; visibility: visible; min-width: 44px; min-height: 44px; }
  .assistant-page__input-actions button { min-width: 44px; min-height: 44px; }
}
@media (max-width: 480px) {
  .assistant-page__welcome { margin-block-end: 17px; }
  .assistant-page__examples { column-gap: 8px; }
}
@media (pointer: coarse) {
  .icon-button, .assistant-page__input-actions button { width: 44px; height: 44px; }
}
@media (prefers-reduced-motion: reduce) {
  .assistant-page .fa-spin { animation: none; }
}
@media (max-width: 767px) {
  .assistant-page__topbar { padding-inline: 6px; gap: 2px; background: var(--portal-surface); }
  .assistant-page__topbar [aria-label="打开会话列表"] { order: 1; }
  .assistant-page__title strong { font-size: 17px; }
  .assistant-page__workspace.is-start .assistant-page__welcome { margin: auto auto 18px; padding-top: 24px; }
  .assistant-page__suggestions { margin-block: 0 auto; padding-bottom: 18px; }
  .assistant-page__examples { flex-direction: column; align-items: stretch; }
  .assistant-page__examples button { justify-content: space-between; min-height: 46px; }
  .assistant-page .assistant-page__composer { order: 1; margin-top: auto; padding: 8px 10px calc(6px + env(safe-area-inset-bottom,0px)); background: var(--portal-surface); }
  .assistant-page__workspace .assistant-page__input { display: grid; grid-template-columns: minmax(0,1fr) auto; align-items: end; padding: 3px; border-radius: 12px; background: var(--portal-soft); border: 0; box-shadow: none; }
  .assistant-page__input > :not(textarea,.assistant-page__input-tools) { grid-column: 1 / -1; }
  .assistant-page .assistant-page__workspace .assistant-page__input textarea { min-height: 44px; max-height: 25dvh; padding: 10px; }
  .assistant-page__input-tools { padding: 0; }
  .assistant-page__input-hint { display: none; }
}

html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.assistant-page__composer-box) {
  border: 1px solid var(--portal-border);
  border-radius: 20px;
  box-shadow: 0 4px 16px rgb(34 38 80 / 3%);
  background-color: var(--portal-surface);
}

</style>
