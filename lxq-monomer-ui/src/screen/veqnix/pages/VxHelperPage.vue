<template>
  <div class="vx-helper-page">
    <VxTopBar mode="detail" title="智能助手">
      <template #actions>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="历史会话" @click="openSessions">
          <VxIcon name="history" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <!-- 对话流 -->
    <div ref="scrollRef" class="vx-helper-stream">
      <!-- 欢迎空态 -->
      <div v-if="!messages.length && !historyLoading" class="vx-helper-welcome">
        <VxGlassIcon name="bot" :size="96" />
        <h2 class="vx-headline" style="margin: 18px 0 8px;">今天想查些什么</h2>
        <p class="vx-callout" style="color: var(--sub); margin: 0 0 22px;">查资料、总结近况，或者让它帮你办点事</p>
        <div class="vx-prompt-chips">
          <button v-for="p in starterPrompts" :key="p" type="button" class="vx-prompt-chip vx-tap" @click="sendPrompt(p)">
            {{ p }}
          </button>
        </div>
      </div>

      <!-- 历史加载中 -->
      <div v-else-if="historyLoading" class="vx-helper-skel">
        <div v-for="i in 3" :key="i" class="vx-skel" style="height: 68px; border-radius: 22px;"></div>
      </div>

      <!-- 消息气泡列表 -->
      <template v-else>
        <div v-for="msg in messages" :key="msg.localId" class="vx-ai-row" :class="`is-${msg.role}`">
          <!-- 用户消息 -->
          <div v-if="msg.role === 'user'" class="vx-user-bubble">
            <div v-if="msg.attachments?.length" class="vx-att-pills">
              <span v-for="a in msg.attachments" :key="a.url" class="vx-att-pill">{{ a.name }}</span>
            </div>
            <div class="vx-body">{{ msg.content }}</div>
          </div>

          <!-- 助手消息 -->
          <div v-else class="vx-bot-wrap">
            <!-- 思考与步骤折叠条 -->
            <button
              v-if="msg.reasoning || msg.steps?.length"
              type="button"
              class="vx-think-toggle vx-tap"
              @click="msg.thinkOpen = !msg.thinkOpen"
            >
              <VxIcon name="sparkles" :size="14" />
              <span>{{ msg.done ? '思考过程' : (msg.steps?.[msg.steps.length - 1] || '正在想…') }}</span>
            </button>
            <div v-if="msg.thinkOpen && (msg.reasoning || msg.steps?.length)" class="vx-think-box">
              <p v-if="msg.reasoning" class="vx-caption">{{ msg.reasoning }}</p>
              <p v-for="(st, si) in msg.steps" :key="si" class="vx-caption">· {{ st }}</p>
            </div>

            <!-- 正文卡片 -->
            <div v-if="msg.content || !msg.done || msg.error" class="vx-card vx-bot-card">
              <div class="vx-body vx-bot-prose">{{ msg.content || (msg.error ? '' : '正在整理…') }}</div>
              <p v-if="msg.error" class="vx-callout vx-bot-err">{{ msg.error }}</p>
            </div>

            <p v-if="msg.unlinked" class="vx-caption">历史操作，未关联到具体回复</p>
            <AgentConfirmationCard
              v-if="msg.action"
              :key="msg.action.actionToken"
              class="vx-card-hero vx-action-card"
              :action="msg.action"
              :busy="msg.actionBusy"
              :error="msg.actionError"
              :uncertain="msg.actionUncertain"
              :current-user-id="auth.userInfo?.userId"
              @confirm="confirmAction(msg, $event)"
              @cancel="syncHelperAction(msg, fetchAgentAction, cancelAgentAction)"
              @refresh="syncHelperAction(msg, fetchAgentAction)"
            />
          </div>
        </div>
      </template>
    </div>

    <!-- 底部悬浮液态玻璃输入框（AppHelper 1:1 复刻） -->
    <div class="vx-helper-dock">
      <div v-if="pendingFiles.length" class="vx-pending-files">
        <span v-for="(f, i) in pendingFiles" :key="f.url" class="vx-pf-chip">
          {{ f.name }}
          <button type="button" @click="pendingFiles.splice(i, 1)"><VxIcon name="x" :size="12" /></button>
        </span>
      </div>

      <VxGlass kind="thick" :radius="26" class="vx-helper-bar">
        <button type="button" class="vx-hbar-btn vx-tap" aria-label="添加附件" @click="fileRef?.click()">
          <VxIcon name="paperclip" :size="20" />
        </button>
        <input
          v-model="draft"
          type="text"
          placeholder="问点什么，或者让它去办"
          class="vx-hbar-input"
          @keydown.enter.prevent="submit"
        />
        <button
          v-if="streaming"
          type="button"
          class="vx-hbar-stop vx-tap"
          @click="stopStream"
        >
          停一下
        </button>
        <button
          v-else-if="draft.trim() || pendingFiles.length"
          type="button"
          class="vx-hbar-send vx-tap"
          @click="submit"
        >
          发送
        </button>
        <button v-else type="button" class="vx-hbar-btn vx-tap" aria-label="语音输入" @click="feedback.info('请直接输入问题或添加附件')">
          <VxIcon name="mic" :size="20" />
        </button>
      </VxGlass>
    </div>

    <input ref="fileRef" type="file" hidden @change="onPickFile" />

    <!-- 历史会话抽屉 -->
    <VxSheet fullscreen :open="sessionsOpen" title="历史会话" @close="sessionsOpen = false">
      <button type="button" class="vx-btn-solid" style="width: 100%; margin-bottom: 14px;" @click="startNewChat">
        开一个新会话
      </button>
      <div v-if="!sessions.length" class="vx-callout" style="color: var(--sub); text-align: center; padding: 20px 0;">
        还没有历史会话
      </div>
      <div v-else class="vx-session-list">
        <div
          v-for="s in sessions"
          :key="s.id"
          class="vx-session-row"
          :class="{ 'is-active': String(s.id) === String(sessionId) }"
        >
          <button type="button" class="vx-session-main vx-tap" @click="selectSession(s)">
            <span class="vx-row-title vx-ellipsis">{{ s.sessionName || '未命名会话' }}</span>
          </button>
          <button type="button" class="vx-session-del vx-tap" aria-label="删除会话" @click="removeSession(s)">
            <VxIcon name="x" :size="16" />
          </button>
        </div>
      </div>
    </VxSheet>
  </div>
</template>

<script setup>
import { nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute } from 'vue-router'
import {
  cancelAgentAction,
  confirmAgentAction,
  deleteChatSession,
  chatGenerationApi,
  fetchAgentAction,
  fetchChatSessions,
  uploadAiAttachment
} from '@/screen/entities/ai/api'
import { useAuthStore } from '@/screen/app/store/auth'
import AgentConfirmationCard from '@/screen/features/ai-assistant/AgentConfirmationCard.vue'
import { parseAttachments } from '@/screen/features/ai-assistant/attachment'
import { attachActionsToMessages, parseStepsJson } from '@/shared/ai/agentHistory'
import { applyHelperAction, syncHelperAction } from './helperActions'
import { streamChat } from '@/screen/features/ai-assistant/chatStream'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxSheet from '../components/VxSheet.vue'

const route = useRoute()
const auth = useAuthStore()

const sessionId = ref(route.query.sessionId ? String(route.query.sessionId) : null)
const sessions = ref([])
const sessionsOpen = ref(false)
const historyLoading = ref(false)
const messages = ref([])
const draft = ref('')
const pendingFiles = ref([])
const streaming = ref(false)
const scrollRef = ref(null)
const fileRef = ref(null)
let controller = null
let seq = 0
let historyRequest = 0

const starterPrompts = ['总结一下本周热帖', '看看我的求职投递进度', '查一下我订阅的城市天气']

function scrollToBottom() {
  nextTick(() => {
    if (scrollRef.value) scrollRef.value.scrollTop = scrollRef.value.scrollHeight
  })
}

async function openSessions() {
  sessionsOpen.value = true
  try {
    const res = await fetchChatSessions()
    sessions.value = Array.isArray(res) ? res : (res?.records || [])
  } catch { /* ignore */ }
}

function startNewChat() {
  stopStream()
  historyRequest++
  historyLoading.value = false
  sessionId.value = null
  messages.value = []
  sessionsOpen.value = false
}

async function selectSession(s) {
  stopStream()
  sessionId.value = String(s.id)
  sessionsOpen.value = false
  await loadHistory(s.id)
}

async function removeSession(s) {
  try {
    await deleteChatSession(s.id)
    sessions.value = sessions.value.filter((x) => x.id !== s.id)
    if (String(sessionId.value) === String(s.id)) startNewChat()
  } catch (err) {
    feedback.error(err?.message || '删除失败')
  }
}

async function loadHistory(id) {
  const request = ++historyRequest
  historyLoading.value = true
  messages.value = []
  try {
    const { messages: history = [], generations = [], actions = [] } = await chatGenerationApi.state(id)
    if (request !== historyRequest) return
    const jobs = new Map(generations.map(job => [String(job.messageId), job]))
    const mapped = history.map(m => ({
      id: m.id,
      localId: `history-${m.id}`,
      role: m.role,
      content: m.content || '',
      createTime: m.createTime,
      attachments: m.role === 'user' ? parseAttachments(m.attachments) : [],
      reasoning: m.reasoningContent || m.reasoning || '',
      steps: parseStepsJson(m.stepsJson).map(step => step.text),
      thinkOpen: false,
      done: true,
      error: jobs.get(String(m.id))?.error || '',
      actionToken: jobs.get(String(m.id))?.actionToken || m.actionToken,
      action: null
    }))
    // 旧流式记录没有任务绑定时，单独展示卡片，避免根据相近时间猜测所属回复。
    attachActionsToMessages(mapped, actions.filter(a => a?.actionToken &&
      (a.sessionId == null || String(a.sessionId) === String(id))), { allowTimeMatch: false })
    for (const message of mapped) {
      if (!message.action) continue
      message.unlinked = message.id == null
      applyHelperAction(message, message.action)
    }
    messages.value = mapped
    scrollToBottom()
  } catch (error) {
    if (request === historyRequest) feedback.error(error?.message || '历史会话加载失败')
  } finally {
    if (request === historyRequest) historyLoading.value = false
  }
}

async function onPickFile(e) {
  const file = e.target.files?.[0]
  e.target.value = ''
  if (!file) return
  try {
    const res = await uploadAiAttachment(file)
    if (res?.url) {
      const kind = file.type.startsWith('image/') ? 'image' : 'file'
      pendingFiles.value.push({ kind, name: res.name || file.name, url: res.url, size: file.size })
    }
  } catch (err) {
    feedback.error(err?.message || '附件上传失败')
  }
}

function sendPrompt(text) {
  draft.value = text
  submit()
}

function stopStream() {
  controller?.abort()
  controller = null
  streaming.value = false
}

async function submit() {
  const q = draft.value.trim()
  if ((!q && !pendingFiles.value.length) || streaming.value || historyLoading.value) return
  const attachments = [...pendingFiles.value]
  draft.value = ''
  pendingFiles.value = []

  messages.value.push({
    localId: `m-${++seq}`,
    role: 'user',
    content: q || '请查看附件',
    attachments
  })

  const bot = reactive({
    localId: `m-${++seq}`,
    role: 'assistant',
    content: '',
    reasoning: '',
    steps: [],
    thinkOpen: false,
    done: false,
    error: '',
    action: null
  })
  messages.value.push(bot)
  scrollToBottom()

  const request = new AbortController()
  controller = request
  streaming.value = true
  try {
    await streamChat(
      { sessionId: sessionId.value, question: q || '请查看附件', scope: 'all', attachments, signal: request.signal },
      {
        onSession(info) {
          if (controller === request && info?.sessionId) sessionId.value = String(info.sessionId)
        },
        onStatus(text) {
          if (text) bot.steps.push(text)
          scrollToBottom()
        },
        onReasoning(delta) {
          bot.reasoning += delta
        },
        onMessage(delta) {
          bot.content += delta
          scrollToBottom()
        },
        onAction(act) {
          if (controller !== request || (act.sessionId != null && String(act.sessionId) !== sessionId.value)) return
          // 文字确认会再次发出同一操作，更新原卡片，避免保留第二个可点击的预览。
          const owner = messages.value.find(m => m.action?.actionToken === act.actionToken)
          applyHelperAction(owner || bot, act)
          scrollToBottom()
        }
      }
    )
  } catch (err) {
    if (err?.name !== 'AbortError') {
      bot.error = err?.message || '回复中断了，稍后再试'
    }
  } finally {
    bot.done = true
    if (controller === request) {
      streaming.value = false
      controller = null
      scrollToBottom()
    }
  }
}

async function confirmAction(message, adminPassword) {
  await syncHelperAction(message, fetchAgentAction, token => confirmAgentAction(token, adminPassword))
  const action = message.action
  if (!message.actionUncertain && action.status === 'EXECUTED' && action.domain === 'PROFILE' && action.targetUserId != null &&
      String(action.targetUserId) === String(auth.userInfo?.userId)) {
    auth.fetchUser().catch(() => {})
  }
}

onMounted(() => {
  if (sessionId.value) loadHistory(sessionId.value)
})

onBeforeUnmount(() => {
  historyRequest++
  stopStream()
})
</script>

<style scoped>
.vx-helper-page {
  height: 100%;
  display: flex;
  flex-direction: column;
}

.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-helper-stream {
  flex: 1;
  overflow-y: auto;
  padding: calc(var(--vx-safe-top) + 70px) 18px calc(var(--vx-safe-bottom) + 96px);
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.vx-helper-welcome {
  margin: auto 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  padding: 24px 12px;
}

.vx-prompt-chips {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 10px;
}

.vx-prompt-chip {
  padding: 10px 16px;
  border-radius: 20px;
  background: var(--card);
  color: var(--ink);
  font-size: 14px;
  font-weight: 500;
  box-shadow: var(--vx-shadow-card);
}

.vx-helper-skel {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.vx-ai-row {
  display: flex;
  flex-direction: column;
}

.vx-ai-row.is-user {
  align-items: flex-end;
}

.vx-user-bubble {
  max-width: 82%;
  padding: 14px 18px;
  border-radius: 24px 24px 8px 24px;
  background: var(--own);
  color: var(--ink);
  white-space: pre-wrap;
  word-break: break-word;
}

.vx-att-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 6px;
}

.vx-att-pill {
  font-size: 12px;
  padding: 2px 8px;
  border-radius: 8px;
  background: var(--card);
  color: var(--sub);
}

.vx-bot-wrap {
  display: flex;
  flex-direction: column;
  gap: 10px;
  max-width: 100%;
}

.vx-think-toggle {
  align-self: flex-start;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px;
  border-radius: 14px;
  background: var(--fill);
  color: var(--sub);
  font-size: 12px;
  font-weight: 500;
}

.vx-think-box {
  padding: 12px 14px;
  border-radius: 18px;
  background: var(--fill);
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.vx-think-box p {
  margin: 0;
  white-space: pre-wrap;
}

.vx-bot-card {
  padding: 16px 18px;
}

.vx-bot-prose {
  white-space: pre-wrap;
  word-break: break-word;
  color: var(--ink);
}

.vx-bot-err {
  margin: 8px 0 0;
  color: var(--err);
}

/* 沿用助手确认组件的权限校验、状态和倒计时，外观跟随当前主题。 */
.vx-bot-wrap .vx-action-card {
  --screen-bg-card: var(--card);
  --screen-bg-soft: var(--fill);
  --screen-color-primary: var(--ink);
  --screen-text-primary: var(--ink);
  --screen-text-secondary: var(--sub);
  --screen-color-danger: var(--err);
  --screen-color-success-soft: color-mix(in srgb, var(--ok) 12%, var(--card));
  margin: 0;
  color: var(--ink);
  border: 0;
  border-radius: 28px;
  box-shadow: var(--vx-sh-raised);
}

.vx-action-card :deep(.agent-card__header) {
  grid-template-columns: 38px minmax(0, 1fr) auto;
  padding: 16px 18px;
  overflow-wrap: anywhere;
}

.vx-action-card :deep(.agent-card__diff > span) {
  white-space: pre-wrap;
  border-radius: 14px;
}

.vx-action-card :deep(.agent-card__actions) {
  display: flex;
  gap: 10px;
  padding: 14px 18px 18px;
}

.vx-action-card :deep(.app-button) {
  flex: 1;
  border-radius: 24px;
  background: var(--btn);
  color: var(--btnT);
  font-size: 15px;
  font-weight: 600;
}

.vx-action-card :deep(.app-button--primary) {
  flex: 1.6;
  background: var(--solid);
  color: var(--solidT);
}

/* 底部悬浮玻璃输入框 */
.vx-helper-dock {
  position: fixed;
  left: 16px;
  right: 16px;
  bottom: calc(var(--vx-safe-bottom) + 12px);
  z-index: 40;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.vx-pending-files {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.vx-pf-chip {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 5px 10px;
  border-radius: 12px;
  background: var(--card);
  font-size: 12px;
  color: var(--ink);
  box-shadow: var(--vx-shadow-card);
}

.vx-helper-bar {
  height: 52px;
  padding: 0 8px;
  display: flex;
  align-items: center;
  gap: 4px;
}

.vx-hbar-btn {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  color: var(--ink);
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-hbar-input {
  flex: 1;
  min-width: 0;
  height: 100%;
  font-size: 15px;
  color: var(--ink);
}

.vx-hbar-input::placeholder {
  color: var(--sub);
}

.vx-hbar-send {
  height: 36px;
  padding: 0 16px;
  border-radius: 18px;
  background: var(--brand);
  color: var(--onbrand);
  font-size: 14px;
  font-weight: 600;
}

.vx-hbar-stop {
  height: 36px;
  padding: 0 14px;
  border-radius: 18px;
  background: var(--fill);
  color: var(--ink);
  font-size: 13px;
  font-weight: 600;
}

.vx-session-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.vx-session-row {
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 6px 8px 6px 14px;
  border-radius: 18px;
  background: var(--card);
}

.vx-session-row.is-active {
  background: var(--btn);
}

.vx-session-main {
  flex: 1;
  min-width: 0;
  height: 40px;
  text-align: left;
  display: flex;
  align-items: center;
}

.vx-session-del {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  color: var(--sub);
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-ellipsis {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
</style>
