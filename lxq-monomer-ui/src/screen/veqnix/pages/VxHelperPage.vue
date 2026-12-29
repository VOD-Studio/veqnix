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
        <div v-for="msg in messages" :key="msg.id" class="vx-ai-row" :class="`is-${msg.role}`">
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
            <div v-if="msg.content || !msg.done" class="vx-card vx-bot-card">
              <div class="vx-body vx-bot-prose">{{ msg.content || (msg.error ? '' : '正在整理…') }}</div>
              <p v-if="msg.error" class="vx-callout vx-bot-err">{{ msg.error }}</p>
            </div>

            <!-- 待确认操作卡（AppHelper 1:1 复刻：三态 等你点/已同意/先不） -->
            <div v-if="msg.action" class="vx-card-hero vx-action-card">
              <div class="vx-ac-head">
                <VxGlassIcon name="bot" :size="44" />
                <div>
                  <strong class="vx-row-title">{{ actionHeadline(msg.action) }}</strong>
                  <div class="vx-caption">{{ actionSubline(msg.action) }}</div>
                </div>
              </div>

              <div class="vx-ac-rows">
                <div v-for="row in actionRows(msg.action)" :key="row.k" class="vx-ac-row">
                  <span class="vx-callout vx-ac-k">{{ row.k }}</span>
                  <span class="vx-callout vx-ac-v">{{ row.v }}</span>
                </div>
              </div>

              <div v-if="msg.action.state === 'pending'" class="vx-ac-btns">
                <button
                  type="button"
                  class="vx-btn-soft lg vx-tap"
                  :disabled="msg.action.busy"
                  @click="declineAction(msg.action)"
                >
                  先不用
                </button>
                <button
                  type="button"
                  class="vx-btn-solid vx-tap"
                  :disabled="msg.action.busy"
                  @click="approveAction(msg.action)"
                >
                  {{ msg.action.busy ? '执行中…' : '确认执行' }}
                </button>
              </div>
              <div v-else class="vx-ac-result">
                <span class="vx-ac-pill" :class="`is-${msg.action.state}`">
                  {{ msg.action.state === 'confirmed' ? '已同意并执行' : '已取消' }}
                </span>
                <p v-if="msg.action.resultText" class="vx-caption" style="margin: 6px 0 0;">{{ msg.action.resultText }}</p>
              </div>
            </div>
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
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRoute } from 'vue-router'
import {
  cancelAgentAction,
  confirmAgentAction,
  deleteChatSession,
  fetchChatActions,
  fetchChatMessages,
  fetchChatSessions,
  uploadAiAttachment
} from '@/screen/entities/ai/api'
import { streamChat } from '@/screen/features/ai-assistant/chatStream'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxSheet from '../components/VxSheet.vue'

const route = useRoute()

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

const starterPrompts = ['总结一下本周热帖', '看看我的求职投递进度', '查一下我订阅的城市天气']

function scrollToBottom() {
  nextTick(() => {
    if (scrollRef.value) scrollRef.value.scrollTop = scrollRef.value.scrollHeight
  })
}

function normalizeAction(raw) {
  const status = String(raw?.status || 'PENDING').toUpperCase()
  const state = status === 'EXECUTED' || status === 'CONFIRMED'
    ? 'confirmed'
    : (status === 'CANCELLED' || status === 'CANCELED' || status === 'EXPIRED' ? 'cancelled' : 'pending')
  return {
    actionToken: raw.actionToken,
    summary: raw.summary || raw.title || raw.actionName || '执行一项操作',
    target: raw.target || raw.recipient || '',
    detail: raw.detail || raw.description || '',
    params: raw.params || raw.preview || null,
    state,
    busy: false,
    resultText: raw.resultMessage || ''
  }
}

function actionHeadline(a) {
  if (a.state === 'confirmed') return '这件事办好了'
  if (a.state === 'cancelled') return '这件事先不做了'
  return '这件事要你点头'
}

function actionSubline(a) {
  if (a.state === 'pending') return '确认之前不会发出去'
  return a.state === 'confirmed' ? '已按你的确认执行' : '操作已取消'
}

function actionRows(a) {
  const rows = [{ k: '做什么', v: a.summary }]
  if (a.target) rows.push({ k: '对象', v: a.target })
  if (a.detail) rows.push({ k: '说明', v: a.detail })
  if (a.params && typeof a.params === 'object') {
    for (const [k, v] of Object.entries(a.params).slice(0, 3)) {
      if (v != null && String(v).trim()) rows.push({ k, v: String(v) })
    }
  }
  return rows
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
  historyLoading.value = true
  try {
    const [msgRes, actRes] = await Promise.allSettled([fetchChatMessages(id), fetchChatActions(id)])
    const list = msgRes.status === 'fulfilled' ? (msgRes.value || []) : []
    const actions = actRes.status === 'fulfilled' ? (actRes.value || []) : []
    const mapped = list.map((m) => ({
      id: `m-${++seq}`,
      role: m.role === 'user' ? 'user' : 'assistant',
      content: m.content || '',
      reasoning: m.reasoning || '',
      steps: [],
      thinkOpen: false,
      done: true,
      error: '',
      action: null
    }))
    if (actions.length && mapped.length) {
      const lastBot = [...mapped].reverse().find((m) => m.role === 'assistant')
      if (lastBot) lastBot.action = normalizeAction(actions[actions.length - 1])
    }
    messages.value = mapped
    scrollToBottom()
  } finally {
    historyLoading.value = false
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
  if ((!q && !pendingFiles.value.length) || streaming.value) return
  const attachments = [...pendingFiles.value]
  draft.value = ''
  pendingFiles.value = []

  messages.value.push({
    id: `m-${++seq}`,
    role: 'user',
    content: q || '请查看附件',
    attachments
  })

  const bot = {
    id: `m-${++seq}`,
    role: 'assistant',
    content: '',
    reasoning: '',
    steps: [],
    thinkOpen: false,
    done: false,
    error: '',
    action: null
  }
  messages.value.push(bot)
  scrollToBottom()

  controller = new AbortController()
  streaming.value = true
  try {
    await streamChat(
      { sessionId: sessionId.value, question: q || '请查看附件', scope: 'all', attachments, signal: controller.signal },
      {
        onSession(info) {
          if (info?.sessionId) sessionId.value = String(info.sessionId)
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
          bot.action = normalizeAction(act)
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
    streaming.value = false
    controller = null
    scrollToBottom()
  }
}

async function approveAction(act) {
  if (act.busy) return
  act.busy = true
  try {
    const res = await confirmAgentAction(act.actionToken)
    act.state = 'confirmed'
    act.resultText = res?.message || res?.summary || '已执行完成'
  } catch (err) {
    feedback.error(err?.message || '执行失败')
  } finally {
    act.busy = false
  }
}

async function declineAction(act) {
  if (act.busy) return
  act.busy = true
  try {
    await cancelAgentAction(act.actionToken)
    act.state = 'cancelled'
  } catch (err) {
    feedback.error(err?.message || '取消失败')
  } finally {
    act.busy = false
  }
}

onMounted(() => {
  if (sessionId.value) loadHistory(sessionId.value)
})

onBeforeUnmount(stopStream)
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

/* 三态操作确认卡 */
.vx-action-card {
  padding: 20px;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.vx-ac-head {
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-ac-rows {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-ac-row {
  display: grid;
  grid-template-columns: 60px minmax(0, 1fr);
  gap: 10px;
}

.vx-ac-k {
  color: var(--sub);
}

.vx-ac-v {
  color: var(--ink);
  font-weight: 500;
  word-break: break-word;
}

.vx-ac-btns {
  display: grid;
  grid-template-columns: 1fr 1.6fr;
  gap: 10px;
}

.vx-ac-pill {
  display: inline-flex;
  padding: 6px 14px;
  border-radius: 14px;
  font-size: 13px;
  font-weight: 600;
}

.vx-ac-pill.is-confirmed {
  background: color-mix(in srgb, var(--ok) 14%, transparent);
  color: var(--ok);
}

.vx-ac-pill.is-cancelled {
  background: var(--fill);
  color: var(--sub);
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
