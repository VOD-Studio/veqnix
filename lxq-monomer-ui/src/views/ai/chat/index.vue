<template>
  <div class="ai-chat">
    <!-- 移动端侧栏遮罩 -->
    <div v-if="sidebarOpen" class="aside-overlay" @click="sidebarOpen = false"></div>
    <!-- 会话侧栏 -->
    <aside class="session-aside" :class="{ open: sidebarOpen }">
      <div class="aside-header">
        <div class="brand">
          <div class="brand-icon">
            <svg viewBox="0 0 24 24" width="22" height="22" fill="none">
              <rect x="4" y="8" width="16" height="11" rx="3.5" fill="var(--portal-on-primary)" opacity=".95"/>
              <path d="M12 8V4.5" stroke="var(--portal-on-primary)" stroke-width="2" stroke-linecap="round"/>
              <circle cx="12" cy="3.2" r="1.7" fill="var(--portal-on-primary)"/>
              <circle cx="9" cy="12.5" r="1.5" fill="var(--portal-primary)"/>
              <circle cx="15" cy="12.5" r="1.5" fill="var(--portal-primary)"/>
              <path d="M9.2 16h5.6" stroke="var(--portal-primary)" stroke-width="1.6" stroke-linecap="round"/>
              <path d="M2 11.5v4M22 11.5v4" stroke="var(--portal-on-primary)" stroke-width="2" stroke-linecap="round"/>
            </svg>
          </div>
          <div>
            <div class="brand-name">AI 智能助手</div>
            <div class="brand-sub">数据 · 问答 · 代操作</div>
          </div>
        </div>
        <button class="new-btn" @click="newSession">
          <span class="plus">＋</span> 新建会话
        </button>
      </div>
      <div class="session-list" v-sliding-highlight="{ items: '.session-item', selected: '.session-item.active' }">
        <transition-group name="sess">
          <div v-for="s in sessions" :key="s.id" class="session-item"
               :class="{ active: s.id === currentSessionId }" @click="selectSession(s)">
            <div class="name">{{ s.sessionName }}</div>
            <div class="time">{{ parseTime(s.updateTime, '{m}-{d} {h}:{i}') }}</div>
            <!-- 悬停显示的操作按钮（移动端常显） -->
            <div class="actions" @click.stop>
              <button class="act-btn" title="修改名称" @click="handleRename(s)">
                <svg viewBox="0 0 24 24" width="13" height="13" fill="none">
                  <path d="M14.5 5.5l4 4L8 20H4v-4L14.5 5.5z" stroke="currentColor" stroke-width="1.8" stroke-linejoin="round"/>
                  <path d="M12.5 7.5l4 4" stroke="currentColor" stroke-width="1.8"/>
                </svg>
              </button>
              <button class="act-btn danger" title="删除会话" @click="handleRemove(s)">
                <svg viewBox="0 0 24 24" width="13" height="13" fill="none">
                  <path d="M4 7h16M9 7V5a1 1 0 0 1 1-1h4a1 1 0 0 1 1 1v2m-9 0 1 13h8l1-13" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/>
                </svg>
              </button>
            </div>
          </div>
        </transition-group>
        <div v-if="!sessions.length" class="empty-sessions">暂无历史会话</div>
      </div>
    </aside>

    <!-- 聊天主区 -->
    <main class="chat-main">
      <header class="chat-header">
        <button class="menu-btn" @click="sidebarOpen = true" aria-label="会话列表">
          <svg viewBox="0 0 24 24" width="20" height="20" fill="none">
            <path d="M4 7h16M4 12h16M4 17h16" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>
          </svg>
        </button>
        <div class="chat-title">{{ currentSessionName || '新会话' }}</div>
        <transition name="fade">
          <div v-if="lastTokenUsage" class="token-badge">本轮消耗 {{ lastTokenUsage }} 个词元</div>
        </transition>
      </header>

      <div ref="msgListRef" class="msg-list" @scroll="onScroll">
        <!-- 欢迎空状态 -->
        <div v-if="!messages.length" class="welcome">
          <div class="welcome-robot">
            <svg viewBox="0 0 24 24" width="44" height="44" fill="none">
              <rect x="4" y="8" width="16" height="11" rx="3.5" fill="var(--portal-on-primary)" opacity=".95"/>
              <path d="M12 8V4.5" stroke="var(--portal-on-primary)" stroke-width="2" stroke-linecap="round"/>
              <circle cx="12" cy="3.2" r="1.7" fill="var(--portal-on-primary)"/>
              <circle cx="9" cy="12.5" r="1.5" fill="var(--portal-primary)"/>
              <circle cx="15" cy="12.5" r="1.5" fill="var(--portal-primary)"/>
              <path d="M9.2 16h5.6" stroke="var(--portal-primary)" stroke-width="1.6" stroke-linecap="round"/>
              <path d="M2 11.5v4M22 11.5v4" stroke="var(--portal-on-primary)" stroke-width="2" stroke-linecap="round"/>
            </svg>
          </div>
          <h2>你好，我是智能助手</h2>
          <p>可查业务库统计、论坛/公告/岗位等公共数据与你的个人数据；也能代你发帖、发消息（生成预览，确认后才执行）</p>
          <div class="examples">
            <div v-for="(e, i) in examples" :key="i" class="example-chip" @click="askExample(e)">{{ e }}</div>
          </div>
        </div>

        <transition-group name="msg">
          <div v-for="m in messages" :key="m.localId" class="msg" :class="m.role">
            <!-- AI 头像 -->
            <div v-if="m.role !== 'user'" class="avatar ai-avatar">
              <svg viewBox="0 0 24 24" width="20" height="20" fill="none">
                <rect x="4" y="8" width="16" height="11" rx="3.5" fill="var(--portal-on-primary)" opacity=".95"/>
                <path d="M12 8V4.5" stroke="var(--portal-on-primary)" stroke-width="2" stroke-linecap="round"/>
                <circle cx="12" cy="3.2" r="1.7" fill="var(--portal-on-primary)"/>
                <circle cx="9" cy="12.5" r="1.5" fill="var(--portal-primary)"/>
                <circle cx="15" cy="12.5" r="1.5" fill="var(--portal-primary)"/>
                <path d="M9.2 16h5.6" stroke="var(--portal-primary)" stroke-width="1.6" stroke-linecap="round"/>
                <path d="M2 11.5v4M22 11.5v4" stroke="var(--portal-on-primary)" stroke-width="2" stroke-linecap="round"/>
              </svg>
            </div>
            <!-- 用户头像 -->
            <img v-else :src="adminAvatar(userAvatar)" class="avatar user-avatar-img" alt="我的头像" @error="onAvatarError" />

            <div class="bubble-wrap">
              <div v-if="m.generation && m.generation !== 'completed'" class="generation-status" role="status">
                <span>{{ generationLabels[m.generation] }}</span>
                <span v-if="m.error">{{ m.error }}</span>
                <button v-if="m.generation === 'failed'" type="button" class="generation-retry"
                        :disabled="sending" @click="retry(m.jobId, m.version)">重试</button>
              </div>
              <!-- 思考/执行过程面板（DeepSeek 式可折叠流程记录；深度思考正文与步骤流分开展示） -->
              <div v-if="m.role !== 'user' && ((m.steps && m.steps.length) || m.reasoning)"
                   class="process" :class="{ running: !m.done }">
                <div class="process-head" @click="m.processOpen = !m.processOpen">
                  <span class="brain">
                    <svg viewBox="0 0 24 24" width="14" height="14" fill="none">
                      <path d="M12 3a5 5 0 0 1 5 5c0 .6-.1 1.1-.3 1.6A5.5 5.5 0 0 1 18 20h-1v1a1 1 0 0 1-1 1h-1v-2h-2v2h-1a1 1 0 0 1-1-1v-1h-.5A5.5 5.5 0 0 1 5 8.5V8a5 5 0 0 1 7-5Z" stroke="currentColor" stroke-width="1.6" stroke-linejoin="round"/>
                    </svg>
                  </span>
                  <span class="process-title">{{ m.done ? (m.steps && m.steps.length ? `思考与执行过程（${m.steps.length} 步）` : '深度思考过程') : '正在思考与执行…' }}</span>
                  <svg class="chev" :class="{ open: m.processOpen }" viewBox="0 0 24 24" width="14" height="14" fill="none">
                    <path d="m6 9 6 6 6-6" stroke="currentColor" stroke-width="2" stroke-linecap="round"/>
                  </svg>
                </div>
                <div v-show="m.processOpen" class="process-body">
                  <!-- 深度思考正文（reasoning_content / <think> 块剥离结果）：与正式回答气泡分离 -->
                  <div v-if="m.reasoning" class="reasoning">
                    <div class="reasoning-label">深度思考</div>
                    <div class="reasoning-text">{{ m.reasoning }}</div>
                  </div>
                  <div v-for="(s, k) in m.steps" :key="k" class="step"
                       :class="{ active: !m.done && k === m.steps.length - 1 }">
                    <span class="step-icon">
                      <i v-if="!m.done && k === m.steps.length - 1" class="mini-spinner"></i>
                      <svg v-else viewBox="0 0 24 24" width="11" height="11" fill="none">
                        <path d="m5 13 4 4L19 7" stroke="var(--el-color-success)" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"/>
                      </svg>
                    </span>
                    <span class="step-text">{{ s.text }}</span>
                    <span v-if="stepDur(m, k)" class="step-dur">{{ stepDur(m, k) }}</span>
                  </div>
                </div>
              </div>
              <!-- 打字指示器 -->
              <div v-if="m.role !== 'user' && !m.done && !m.content && !m.reasoning && !(m.steps && m.steps.length)" class="bubble ai-bubble typing">
                <span class="dot"></span><span class="dot"></span><span class="dot"></span>
              </div>
              <div v-else-if="m.content || m.role === 'user'" class="bubble" :class="m.role === 'user' ? 'user-bubble' : 'ai-bubble'">
                <template v-if="m.role === 'user'">
                  <AttachmentStrip v-if="m.attachments && m.attachments.length" :attachments="m.attachments" />
                  <div class="plain-text">{{ m.content }}</div>
                </template>
                <template v-else>
                  <!-- 流式与完成态统一分段渲染：闭合的 echarts 块立即挂载图表，
                       流式末尾未闭合的块显示占位，其余文本继续逐字流式输出 -->
                  <template v-for="(seg, j) in parseContent(m.content, !m.done)" :key="j">
                    <EchartsBlock v-if="seg.type === 'chart'" :option="seg.option" />
                    <div v-else-if="seg.type === 'chartPending'" class="chart-pending">
                      <span class="mini-spinner"></span>图表生成中，配置接收完成即渲染…
                    </div>
                    <div v-else class="markdown-body" v-html="renderMd(seg.value)" @click="openImage"></div>
                  </template>
                </template>
              </div>
              <!-- Agent 两阶段操作卡片（实时 action 事件 / 历史回放都会挂到 m.action）；
                   本页均为本人会话，PENDING 状态可就地确认/取消（跨用户操作需管理员二次密码） -->
              <AgentActionCard v-if="m.action" :action="m.action" interactive @update="onActionUpdate(m, $event)" />
            </div>
          </div>
        </transition-group>
      </div>

      <!-- 输入区（附件 chips 独立一行放在输入卡上方；拖拽/粘贴挂在整个编排区） -->
      <div class="input-area">
        <div class="composer" :class="{ dragging: dragOver }"
             @dragover.prevent="dragOver = true" @dragleave="dragOver = false" @drop.prevent="onDrop" @paste="onPaste">
          <!-- 待发送附件（DeepSeek 式 chips：图片缩略图 / 文档卡片 + 上传状态） -->
          <AttachmentTray v-if="attachments.length" :items="attachments" @remove="removeAttachment" @retry="retryUpload" />
          <div class="input-card" :class="{ focused: inputFocused }">
            <el-input ref="inputRef" v-model="input" type="textarea" :rows="2" resize="none"
                      placeholder="输入你的问题，Enter 发送，Shift + Enter 换行；可粘贴/拖入图片或附件"
                      @focus="inputFocused = true" @blur="inputFocused = false"
                      @keydown.enter.exact.prevent="send" />
            <!-- 附件按钮（回形针）：选择图片 / 文档 -->
            <button class="attach-btn" title="上传图片或文件" @click="fileInputRef && fileInputRef.click()">
              <svg viewBox="0 0 24 24" width="17" height="17" fill="none">
                <path d="M20 11.5 12.3 19.2a4.5 4.5 0 0 1-6.4-6.4l7.8-7.7a3 3 0 0 1 4.2 4.2l-7.7 7.8a1.5 1.5 0 0 1-2.2-2.2l7.1-7" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round"/>
              </svg>
            </button>
            <input ref="fileInputRef" type="file" multiple :accept="ATTACH_ACCEPT" class="hidden-file-input" @change="onFileChange" />
            <button v-if="currentJob" class="send-btn is-stop" aria-label="停止生成" @click="stop(currentJob.jobId)">
              <span class="stop-square"></span>
              停止
            </button>
            <button v-else class="send-btn" :disabled="submitting || historyLoading || (!input.trim() && !attachments.length)" @click="send">
              <svg viewBox="0 0 24 24" width="18" height="18" fill="none">
                <path d="M3.4 20.4 21.8 12 3.4 3.6l2.6 7.2 8 .1v2.2l-8 .1-2.6 7.2Z" fill="var(--portal-on-primary)"/>
              </svg>
              发送
            </button>
          </div>
        </div>
        <div class="input-tip">AI 回答仅供参考，业务数据以系统记录为准</div>
      </div>
    </main>
  </div>
</template>

<script setup name="AiChat">
import { adminAvatar } from '@/utils/adminImage'
import feedback from '@/utils/feedback'
import { openImage } from '@/utils/adminRichText'
import { marked } from 'marked'
import { sanitizeMarkdownHtml, safeChartOption } from '@/screen/features/ai-assistant/safeRender'
import { chatGenerationApi, listMySessions, renameSession, delSession } from '@/api/ai/chat'
import { ElMessageBox } from 'element-plus'
import useUserStore from '@/store/modules/user'
import AgentActionCard from '../components/AgentActionCard.vue'
import AttachmentTray from './AttachmentTray.vue'
import AttachmentStrip from './AttachmentStrip.vue'
import {
  ATTACH_ACCEPT, kindOf, validateFile, uploadAttachment, parseAttachments
} from './attachment'
import { attachActionsToMessages, parseStepsJson } from '@/shared/ai/agentHistory'
import { createTypewriter } from '@/shared/ai/typewriter'
import { useAiGeneration } from '@/shared/ai/generation'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import defaultAvatar from '@/assets/images/profile.jpg'

const EchartsBlock = defineAsyncComponent(() => import('./EchartsBlock.vue'))

const { proxy } = getCurrentInstance()
const userStore = useUserStore()

const sessions = ref([])
const currentSessionId = ref(null)
const currentSessionName = ref('')
const messages = ref([])
const input = ref('')
const historyLoading = ref(false)
const { currentJob, submitting, select, submit, stop, retry, restore } = useAiGeneration({
  api: chatGenerationApi,
  userId: () => userStore.id,
  onState: applyHistory,
  onAccepted: openAcceptedSession,
  onError: error => feedback.error(error.message || '对话请求失败')
})
const sending = computed(() => submitting.value || Boolean(currentJob.value))
const inputFocused = ref(false)
const msgListRef = ref(null)
const lastTokenUsage = ref(0)
const sidebarOpen = ref(false)
const userAvatar = ref(userStore.avatar || defaultAvatar)
const generationLabels = { pending: '等待生成', streaming: '正在生成', failed: '生成失败', canceled: '已停止生成' }
let submittedDraft
let sessionsRequest = 0

// ---- 多模态附件（上传状态机：uploading → done / failed，可重试） ----
const attachments = ref([])
const fileInputRef = ref(null)
const inputRef = ref(null)
const dragOver = ref(false)
let attachUid = 0

const examples = [
  '查一下论坛最近有什么新帖',
  '我最近七天的 AI 使用情况',
  '帮我发一个论坛帖子：AI 助手使用技巧',
  '查一下我的 IM 联系人列表',
  '查一下我的个人资料'
]

onMounted(async () => {
  historyLoading.value = true
  loadSessions()
  const id = await restore()
  if (id && !currentSessionId.value) showSession(id)
  historyLoading.value = false
})

async function loadSessions() {
  const request = ++sessionsRequest
  try {
    const res = await listMySessions()
    if (request !== sessionsRequest) return
    sessions.value = res.data || []
    const active = sessions.value.find(s => String(s.id) === String(currentSessionId.value))
    if (active) showSession(active.id, active.sessionName)
  } catch { /* 会话列表请求由公共请求层提示错误 */ }
}

function newSession() {
  if (submitting.value) return
  sidebarOpen.value = false
  currentSessionId.value = null
  currentSessionName.value = ''
  clearMessages()
  lastTokenUsage.value = 0
  historyLoading.value = false
  select(null)
}

async function selectSession(s) {
  if (submitting.value) return
  sidebarOpen.value = false
  showSession(s.id, s.sessionName)
  clearMessages()
  lastTokenUsage.value = 0
  historyLoading.value = true
  await select(s.id)
  if (currentSessionId.value === s.id) historyLoading.value = false
}

function showSession(id, name) {
  const session = sessions.value.find(s => String(s.id) === String(id))
  currentSessionId.value = session?.id ?? id
  currentSessionName.value = name || session?.sessionName || '未命名会话'
}

function openAcceptedSession(job, payload) {
  showSession(job.conversationId, job.sessionName)
  const draft = submittedDraft
  if (draft && payload?.question === draft.question && JSON.stringify(payload.attachments) === draft.attachmentsJson) {
    submittedDraft = null
    if (input.value.trim() === draft.input) input.value = ''
    draft.attachments.forEach(removeAttachment)
    scrollToBottom()
  }
  loadSessions()
}

function applyHistory({ messages: history = [], generations = [], actions = [] }) {
  const previous = new Map(messages.value.map(m => [m.localId, m]))
  const wasGenerating = messages.value.some(m => !m.done)
  const jobs = new Map(generations.map(job => [String(job.messageId), job]))
  const list = history.map(m => {
    const job = jobs.get(String(m.id))
    const done = job?.status !== 'pending' && job?.status !== 'streaming'
    const steps = parseStepsJson(m.stepsJson)
    if (done && steps.length && job?.updateTime) steps.at(-1).endTs = Date.parse(job.updateTime)
    return {
      id: m.id, localId: `history-${m.id}`, role: m.role, content: m.content || '',
      reasoning: m.reasoningContent || '', steps, attachments: parseAttachments(m.attachments),
      createTime: m.createTime, done, generation: job?.status, jobId: job?.jobId,
      actionToken: job?.actionToken, action: null, version: job?.version, error: job?.error
    }
  })
  attachActionsToMessages(list, actions)
  messages.value = list.map(({ content, ...m }) => {
    const existing = previous.get(m.localId)
    if (!existing) return { ...m, content, persistedContent: content, processOpen: !m.done }
    if (m.done && !existing.done) existing.processOpen = false
    if (existing.action?.status && existing.action.status !== 'PENDING' &&
        m.action?.status === 'PENDING' && existing.action.actionToken === m.action.actionToken) {
      m.action = existing.action
    }
    renderPersistedContent(existing, content, m.done)
    return Object.assign(existing, m)
  })
  lastTokenUsage.value = generations.at(-1)?.tokenUsage || 0
  if (previous.size !== list.length) scrollToBottom()
  if (wasGenerating && list.every(m => m.done)) loadSessions()
}

function renderPersistedContent(message, content, done) {
  if (done || !content.startsWith(message.persistedContent)) {
    message.typewriter?.flush()
    message.typewriter = null
    message.content = content
  } else if (content !== message.persistedContent) {
    message.typewriter ||= createTypewriter({
      initialContent: message.content,
      onRender: next => {
        message.content = next
        scrollToBottom()
      }
    })
    message.typewriter.push(content.slice(message.persistedContent.length))
  }
  message.persistedContent = content
}

function flushTypewriters() {
  for (const message of messages.value) {
    message.typewriter?.flush()
    message.typewriter = null
  }
}

function clearMessages() {
  flushTypewriters()
  messages.value = []
}

// 修改会话名称（侧栏悬停按钮）
async function handleRename(s) {
  let value
  try {
    const res = await ElMessageBox.prompt('请输入新的会话名称', '修改会话名称', {
      inputValue: s.sessionName,
      inputPlaceholder: '最多 20 个字',
      inputValidator: v => (v && v.trim()) ? true : '会话名称不能为空',
      confirmButtonText: '确 定',
      cancelButtonText: '取 消'
    })
    value = res.value.trim()
  } catch (e) {
    return // 用户取消
  }
  if (value === s.sessionName) return
  await renameSession(s.id, value)
  s.sessionName = value.length > 20 ? value.substring(0, 20) : value
  if (currentSessionId.value === s.id) currentSessionName.value = s.sessionName
  feedback.success('已修改')
}

// 确认后将会话从当前用户的列表移除。
async function handleRemove(s) {
  if (sending.value && s.id === currentSessionId.value) return
  try {
    await ElMessageBox.confirm(`「${s.sessionName}」将从你的会话列表移除。管理员仍可在后台查看记录。`, '删除会话', {
      type: 'warning',
      confirmButtonText: '删 除',
      cancelButtonText: '取 消'
    })
  } catch (e) {
    return // 用户取消
  }
  await delSession(s.id)
  sessionsRequest += 1
  sessions.value = sessions.value.filter(x => x.id !== s.id)
  if (currentSessionId.value === s.id) newSession()
  feedback.success('已删除')
}

function askExample(text) {
  if (sending.value || historyLoading.value) return
  input.value = text
  send()
}

function onAvatarError(e) {
  e.target.src = defaultAvatar
}

// ---- 附件上传状态机 ----

/** 附件选择入口（文件选择框变化后焦点回输入框——隐藏 input 会截走键盘输入） */
function onFileChange(e) {
  addFiles(Array.from(e.target.files || []))
  e.target.value = ''   // 允许重复选择同一文件
  nextTick(() => inputRef.value?.focus())
}

/** 拖拽放入 */
function onDrop(e) {
  dragOver.value = false
  addFiles(Array.from(e.dataTransfer?.files || []))
}

/** 粘贴截图/文件（el-input 透传原生 paste 到内部 input） */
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
  files.forEach(file => {
    const error = validateFile(file, attachments.value.length)
    if (error) {
      feedback.warning(error)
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
    const res = await uploadAttachment(item.file)
    item.url = res?.data?.url || ''
    if (!item.url) throw new Error('上传响应缺少地址')
    item.status = 'done'
  } catch (e) {
    item.status = 'failed'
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
  attachments.value = attachments.value.filter(x => x.uid !== item.uid)
}

onDeactivated(flushTypewriters)
onBeforeUnmount(() => {
  sessionsRequest += 1
  attachments.value.forEach(item => {
    if (item.localUrl) URL.revokeObjectURL(item.localUrl)
  })
  flushTypewriters()
})

/** 中文 Markdown 规范化：模型常省略标记后的空格，CommonMark 规范又强制要求，统一补上 */
function normalizeMd(text) {
  return text
    // 标题：##标题 → ## 标题
    .replace(/^(#{1,6})(?=[^\s#])/gm, '$1 ')
    // 无序列表：-项目 → - 项目（排除 --- 分隔线）
    .replace(/^(\s*)-(?=[^\s-])/gm, '$1- ')
    // 有序列表：1.项目 → 1. 项目（排除 1.5 这类小数）
    .replace(/^(\s*)(\d{1,2})\.(?=[^\s\d])/gm, '$1$2. ')
}

/** Markdown 渲染：经 DOMPurify 净化（原先只剥 <script>，<img onerror> 等事件属性可直接执行） */
function renderMd(text) {
  if (!text) return ''
  return sanitizeMarkdownHtml(marked.parse(normalizeMd(text), { breaks: true, gfm: true }), import.meta.env.VITE_APP_BASE_API)
}

/** 把消息内容拆成文本段和 echarts 图表段；streaming=true 时容忍末尾未闭合的图表块（渲染占位） */
function parseContent(content, streaming = false) {
  if (!content) return []
  const segments = []
  const regex = /```echarts\s*([\s\S]*?)```/g
  let last = 0, match
  while ((match = regex.exec(content)) !== null) {
    if (match.index > last) segments.push({ type: 'text', value: content.slice(last, match.index) })
    try {
      segments.push({ type: 'chart', option: safeChartOption(match[1].trim()) })
    } catch (e) {
      segments.push({ type: 'text', value: match[0] })
    }
    last = regex.lastIndex
  }
  if (last < content.length) {
    const rest = content.slice(last)
    // 流式中末尾是未闭合的 echarts 块：JSON 仍在流入，先渲染占位，闭合瞬间切换为真图表
    if (streaming && rest.startsWith('```echarts')) {
      segments.push({ type: 'chartPending' })
    } else {
      segments.push({ type: 'text', value: rest })
    }
  }
  return segments
}

/** 步骤耗时：下一步出现（或流程结束）才能确定，≥0.5s 才展示 */
function stepDur(m, k) {
  const cur = m.steps[k]
  if (!cur) return ''
  const end = (m.steps[k + 1] && m.steps[k + 1].ts) || cur.endTs || 0
  const d = (end - cur.ts) / 1000
  return d >= 0.5 ? d.toFixed(1) + 's' : ''
}

async function send() {
  const q = input.value.trim()
  if (sending.value || historyLoading.value) return
  // 附件就绪检查：上传中阻断，失败项自动剔除并提示
  if (attachments.value.some(a => a.status === 'uploading')) {
    feedback.warning('附件还在上传中，请稍候')
    return
  }
  const failedCount = attachments.value.filter(a => a.status === 'failed').length
  if (failedCount) {
    attachments.value = attachments.value.filter(a => a.status !== 'failed')
    feedback.warning(`${failedCount} 个附件上传失败已移除，可重新添加后再发送`)
  }
  const ready = attachments.value.filter(a => a.status === 'done')
  if (!q && !ready.length) return
  const question = q || '请结合附件内容回答'
  lastTokenUsage.value = 0
  const sentAttachments = ready.map(({ kind, name, url, size }) => ({ kind, name, url, size }))
  submittedDraft = { question, input: q, attachments: ready, attachmentsJson: JSON.stringify(sentAttachments) }
  await submit({ sessionId: currentSessionId.value, question, datasource: null, attachments: sentAttachments })
}

function onActionUpdate(m, action) {
  m.action = action
  scrollToBottom()
}

function onScroll() { /* 预留：接近底部时自动跟随 */ }

function scrollToBottom() {
  nextTick(() => {
    const el = msgListRef.value
    if (el) el.scrollTop = el.scrollHeight
  })
}
</script>

<style scoped>
.ai-chat {
  --chat-ink: var(--admin-text);
  --chat-heading: var(--admin-text);
  --chat-muted: var(--admin-muted);
  --chat-faint: var(--admin-muted);
  --chat-mid: var(--el-text-color-regular);
  --chat-step: var(--admin-muted);
  --chat-accent: var(--admin-accent);
  --chat-surface: var(--admin-surface);
  --chat-aside-bg: var(--admin-surface);
  --chat-header-bg: var(--admin-surface);
  --chat-act-btn-bg: var(--admin-overlay);
  --chat-line: var(--admin-divider);
  --chat-line-strong: var(--el-border-color);
  --chat-table-line: var(--admin-divider);
  --chat-code-inline-bg: var(--admin-selected);
  --chat-code-inline-text: var(--admin-accent);
  --chat-scrollbar: var(--el-border-color);
  --chat-overlay: var(--el-overlay-color-light);

  display: flex;
  /* dvh 兼容移动端地址栏伸缩，旧浏览器回退 vh */
  height: calc(100vh - 84px);
  height: calc(100dvh - 84px);
  background: var(--admin-bg);
}

/* ---------- 侧栏 ---------- */
.session-aside {
  width: 264px;
  display: flex;
  flex-direction: column;
  background: var(--chat-aside-bg);
  border-right: 1px solid var(--chat-line);
}
.aside-header { padding: 18px 16px 12px; }
.brand { display: flex; align-items: center; gap: 10px; margin-bottom: 14px; }
.brand-icon {
  width: 40px; height: 40px; border-radius: 12px;
  background: var(--portal-primary);
  display: flex; align-items: center; justify-content: center;
}
.brand-name { font-size: 15px; font-weight: 700; color: var(--chat-ink); }
.brand-sub { font-size: 11px; color: var(--chat-muted); margin-top: 2px; }
.new-btn {
  width: 100%; border: none; cursor: pointer;
  padding: 10px 0; border-radius: 10px;
  font-size: 13px; font-weight: 600; color: var(--portal-on-primary);
  background: var(--portal-primary);
  transition: background-color var(--motion-duration-180ms) var(--motion-ease-standard);
}
.new-btn:hover { background: var(--portal-primary-hover); }
.new-btn:active { transform: translateY(0); }
.new-btn .plus { font-size: 15px; margin-right: 2px; }

.session-list {
  --sliding-highlight-background: var(--admin-hover);
  --sliding-highlight-radius: 10px;
  --sliding-selected-background: var(--admin-selected);
  --sliding-selected-radius: 10px;
  --sliding-selected-shadow: inset 0 0 0 1px var(--admin-accent);
  flex: 1;
  overflow-y: auto;
  padding: 4px 12px 12px;
}
.session-list::-webkit-scrollbar { width: 5px; }
.session-list::-webkit-scrollbar-thumb { background: var(--chat-scrollbar); border-radius: 4px; }
.session-item {
  position: relative;
  padding: 10px 12px; margin-bottom: 6px; border-radius: 10px;
  cursor: pointer; border: 1px solid transparent;
  transition-property: background-color, border-color;
  transition-duration: var(--motion-duration-180ms);
  transition-timing-function: var(--motion-ease-standard);
}
.session-list:not([data-sliding-selected]) .session-item.active {
  background: var(--admin-selected);
  border-color: var(--admin-accent);
}
.session-item .name { font-size: 13px; color: var(--chat-ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.session-item .time { font-size: 11px; color: var(--chat-muted); margin-top: 3px; }
/* 悬停操作按钮：桌面 hover 显示，移动端（无 hover）常显 */
.session-item .actions {
  position: absolute; top: 8px; right: 8px;
  display: flex; gap: 4px;
  opacity: 0; transition: opacity var(--motion-duration-150ms) var(--motion-ease-standard);
}
.session-item:is(:hover, :focus-within) .actions { opacity: 1; }
.session-item .act-btn {
  width: 24px; height: 24px; padding: 0; border: none; border-radius: 6px; cursor: pointer;
  display: flex; align-items: center; justify-content: center;
  background: var(--chat-act-btn-bg); color: var(--chat-mid);
  box-shadow: 0 1px 4px rgba(60, 70, 110, .18);
  transition: color var(--motion-duration-150ms) var(--motion-ease-standard),
              transform var(--motion-duration-150ms) var(--motion-ease-standard);
}
.session-item .act-btn:hover { color: var(--chat-accent); transform: scale(1.1); }
.session-item .act-btn.danger:hover { color: var(--el-color-danger); }
.empty-sessions { text-align: center; color: var(--chat-faint); font-size: 12px; margin-top: 40px; }
.sess-enter-active {
  transition: opacity var(--motion-duration-250ms) var(--motion-ease-standard),
              transform var(--motion-duration-250ms) var(--motion-ease-standard);
}
.sess-enter-from { opacity: 0; transform: translateX(-12px); }

/* ---------- 主区 ---------- */
.chat-main { flex: 1; display: flex; flex-direction: column; min-width: 0; }
.chat-header {
  display: flex; align-items: center;
  padding: 12px 28px;
  border-bottom: 1px solid var(--chat-line);
  background: var(--chat-header-bg);
}
.chat-title { font-size: 14px; font-weight: 600; color: var(--chat-ink); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.token-badge {
  margin-left: auto; flex-shrink: 0;
  font-size: 11px; color: var(--chat-accent);
  background: var(--admin-selected);
  border: 1px solid color-mix(in srgb, var(--admin-accent) 25%, transparent);
  padding: 3px 10px; border-radius: 999px;
}
.fade-enter-active { transition: opacity var(--motion-duration-400ms) var(--motion-ease-standard); }
.fade-enter-from { opacity: 0; }

.msg-list { flex: 1; overflow-y: auto; padding: 24px 28px 12px; scroll-behavior: smooth; }
.msg-list::-webkit-scrollbar { width: 6px; }
.msg-list::-webkit-scrollbar-thumb { background: var(--chat-scrollbar); border-radius: 4px; }

/* 欢迎页 */
.welcome { text-align: center; padding-top: 9vh; animation: rise var(--motion-duration-500ms) var(--motion-ease-standard); }
.welcome-robot {
  width: 84px; height: 84px; margin: 0 auto 18px;
  border-radius: 24px;
  background: var(--portal-primary);
  display: flex; align-items: center; justify-content: center;
}
.welcome h2 { color: var(--chat-ink); font-size: 22px; margin: 0 0 8px; }
.welcome p { color: var(--chat-muted); font-size: 13px; margin: 0 0 26px; }
.examples { display: flex; flex-wrap: wrap; gap: 10px; justify-content: center; max-width: 560px; margin: 0 auto; }
.example-chip {
  padding: 9px 16px; font-size: 13px; color: var(--chat-mid);
  background: var(--chat-surface); border: 1px solid color-mix(in srgb, var(--admin-accent) 22%, transparent); border-radius: 999px;
  cursor: pointer;
  transition-property: color, border-color, transform;
  transition-duration: var(--motion-duration-180ms);
  transition-timing-function: var(--motion-ease-standard);
}
.example-chip:hover {
  color: var(--chat-accent); border-color: var(--chat-accent);
  transform: translateY(-2px);
}

/* 消息 */
.msg { display: flex; align-items: flex-start; margin-bottom: 20px; }
.msg.user { flex-direction: row-reverse; }
.msg-enter-active {
  transition: opacity var(--motion-duration-300ms) var(--motion-ease-standard),
              transform var(--motion-duration-300ms) var(--motion-ease-standard);
}
.msg-enter-from { opacity: 0; transform: translateY(14px); }

.avatar { width: 36px; height: 36px; border-radius: 50%; flex-shrink: 0; }
.ai-avatar {
  background: var(--portal-primary);
  display: flex; align-items: center; justify-content: center;
}
.user-avatar-img { object-fit: cover; box-shadow: 0 4px 12px rgba(60, 80, 140, .18); }

.bubble-wrap { max-width: min(76%, 860px); margin: 0 12px; min-width: 0; }
.generation-status { display: flex; flex-wrap: wrap; gap: 6px; margin-bottom: 6px; font-size: 12px; color: var(--chat-muted); }
.generation-retry { padding: 0; border: 0; color: var(--chat-accent); background: transparent; cursor: pointer; }
.generation-retry:disabled { opacity: .6; cursor: default; }
.bubble { padding: 12px 16px; border-radius: 14px; font-size: 14px; line-height: 1.75; word-break: break-word; }
.ai-bubble {
  background: var(--chat-surface); color: var(--chat-ink);
  border: 1px solid var(--chat-line);
  border-top-left-radius: 4px;
  box-shadow: 0 4px 14px rgba(60, 80, 140, .07);
}
.user-bubble {
  background: var(--portal-primary);
  color: var(--portal-on-primary);
  border-top-right-radius: 4px;
}
.plain-text { white-space: pre-wrap; }

/* 思考/执行过程面板 */
.process {
  margin: 0 4px 8px;
  border: 1px solid color-mix(in srgb, var(--admin-accent) 20%, transparent);
  border-radius: 12px;
  background: var(--admin-hover);
  overflow: hidden;
  animation: rise var(--motion-duration-250ms) var(--motion-ease-standard);
}
.process.running { border-color: color-mix(in srgb, var(--admin-accent) 40%, transparent); box-shadow: 0 0 14px color-mix(in srgb, var(--admin-accent) 12%, transparent); }
.process-head {
  display: flex; align-items: center; gap: 7px;
  padding: 8px 12px;
  font-size: 12.5px; font-weight: 600; color: var(--chat-accent);
  cursor: pointer; user-select: none;
}
.process-head .brain { display: inline-flex; }
.process.running .brain { animation: pulse var(--motion-duration-1200ms) var(--motion-ease-standard-in-out) infinite; }
.process-title { flex: 1; }
.process-head .chev { transition: transform var(--motion-duration-200ms) var(--motion-ease-standard); color: var(--chat-step); }
.process-head .chev.open { transform: rotate(180deg); }
.process-body { padding: 2px 12px 10px 14px; }
/* 深度思考正文块：弱化样式与步骤流区分，长思考可滚动 */
.reasoning {
  margin: 2px 0 8px;
  padding: 8px 10px;
  border-left: 3px solid color-mix(in srgb, var(--admin-accent) 30%, transparent);
  border-radius: 0 8px 8px 0;
  background: var(--admin-hover);
}
.reasoning-label {
  font-size: 11px; font-weight: 600; color: var(--chat-accent);
  letter-spacing: .5px; margin-bottom: 4px;
}
.reasoning-text {
  max-height: 240px; overflow-y: auto;
  font-size: 12px; line-height: 1.7; color: var(--chat-step);
  white-space: pre-wrap; word-break: break-word;
}
.reasoning-text::-webkit-scrollbar { width: 4px; }
.reasoning-text::-webkit-scrollbar-thumb { background: var(--chat-scrollbar); border-radius: 4px; }
.step {
  display: flex; align-items: flex-start; gap: 8px;
  font-size: 12px; color: var(--chat-step);
  padding: 3px 0;
  animation: rise var(--motion-duration-300ms) var(--motion-ease-standard);
}
.step.active { color: var(--chat-mid); font-weight: 600; }
.step-dur { margin-left: auto; flex-shrink: 0; font-size: 11px; color: var(--chat-faint); font-weight: 400; padding-left: 8px; }

/* 图表流式占位（echarts 块未闭合时） */
.chart-pending {
  display: flex; align-items: center; gap: 8px;
  margin: 8px 0; padding: 22px 16px;
  border: 1px dashed color-mix(in srgb, var(--admin-accent) 35%, transparent);
  border-radius: 10px;
  background: var(--admin-hover);
  font-size: 13px; color: var(--chat-accent);
}
.step-icon { width: 16px; height: 16px; flex-shrink: 0; display: inline-flex; align-items: center; justify-content: center; margin-top: 1px; }
.mini-spinner {
  width: 10px; height: 10px; border-radius: 50%;
  border: 2px solid color-mix(in srgb, var(--admin-accent) 30%, transparent); border-top-color: var(--chat-accent);
  animation: spin var(--motion-duration-800ms) var(--motion-ease-linear) infinite;
}
@keyframes pulse {
  0%, 100% { opacity: .55; }
  50% { opacity: 1; }
}

/* 打字指示器 */
.typing { display: inline-flex; gap: 5px; align-items: center; padding: 16px 18px; }
.typing .dot {
  width: 7px; height: 7px; border-radius: 50%;
  background: var(--admin-accent); opacity: .4;
  animation: bounce var(--motion-duration-1200ms) var(--motion-ease-standard-in-out) infinite;
}
.typing .dot:nth-child(2) { animation-delay: var(--motion-duration-150ms); }
.typing .dot:nth-child(3) { animation-delay: var(--motion-duration-300ms); }
@keyframes bounce { 0%, 80%, 100% { transform: translateY(0); opacity: .35; } 40% { transform: translateY(-5px); opacity: 1; } }

/* Markdown */
.markdown-body :deep(h1), .markdown-body :deep(h2), .markdown-body :deep(h3), .markdown-body :deep(h4) {
  margin: 14px 0 8px; line-height: 1.4; color: var(--chat-heading);
}
.markdown-body :deep(h1) { font-size: 18px; }
.markdown-body :deep(h2) { font-size: 16px; }
.markdown-body :deep(h3) { font-size: 15px; }
.markdown-body :deep(p) { margin: 6px 0; }
.markdown-body :deep(ul), .markdown-body :deep(ol) { margin: 6px 0; padding-left: 22px; }
.markdown-body :deep(li) { margin: 3px 0; }
.markdown-body :deep(table) {
  border-collapse: collapse; margin: 10px 0; width: 100%;
  font-size: 13px; display: block; overflow-x: auto;
}
.markdown-body :deep(th), .markdown-body :deep(td) {
  border: 1px solid var(--chat-table-line); padding: 7px 10px; text-align: left; white-space: nowrap;
}
.markdown-body :deep(th) { background: var(--admin-header); font-weight: 600; }
.markdown-body :deep(tr:nth-child(even) td) { background: var(--admin-hover); }
.markdown-body :deep(code) {
  background: var(--chat-code-inline-bg); color: var(--chat-code-inline-text);
  padding: 2px 6px; border-radius: 5px; font-size: 12.5px;
}
.markdown-body :deep(pre) {
  background: var(--admin-bg); color: var(--admin-text);
  padding: 12px 14px; border-radius: 10px; overflow-x: auto; margin: 10px 0;
}
.markdown-body :deep(pre code) { background: none; color: inherit; padding: 0; }
.markdown-body :deep(blockquote) {
  margin: 8px 0; padding: 6px 14px;
  border-left: 3px solid var(--chat-accent);
  background: var(--admin-hover);
  border-radius: 0 8px 8px 0; color: var(--chat-mid);
}
.markdown-body :deep(a) { color: var(--admin-accent); }
.markdown-body :deep(img) { max-width: 100%; max-height: 420px; cursor: zoom-in; }
.markdown-body :deep(hr) { border: none; border-top: 1px solid var(--chat-table-line); margin: 12px 0; }

/* ---------- 输入区 ---------- */
.input-area { padding: 10px 28px 14px; }
.input-card {
  display: flex; align-items: flex-end; gap: 12px;
  background: var(--chat-surface); border-radius: 16px; padding: 12px 14px;
  border: 1.5px solid var(--chat-line-strong);
  transition: border-color var(--motion-duration-200ms) var(--motion-ease-standard),
              box-shadow var(--motion-duration-200ms) var(--motion-ease-standard);
}
.input-card.focused {
  border-color: var(--chat-accent);
  box-shadow: 0 0 0 2px var(--admin-selected);
}
/* 编排区：附件 chips 行 + 输入卡纵向堆叠；拖入悬停时高亮输入卡 */
.composer.dragging .input-card {
  border-color: var(--chat-accent);
  box-shadow: 0 0 0 2px var(--admin-selected);
}
.composer :deep(.attach-tray) { margin-bottom: 8px; }
.hidden-file-input { display: none; }
.attach-btn {
  flex-shrink: 0;
  width: 36px; height: 36px;
  border: none; border-radius: 10px; cursor: pointer;
  display: inline-flex; align-items: center; justify-content: center;
  color: var(--chat-mid);
  background: var(--admin-hover);
  transition-property: color, background-color, transform;
  transition-duration: var(--motion-duration-180ms);
  transition-timing-function: var(--motion-ease-standard);
}
.attach-btn:hover { color: var(--chat-accent); background: var(--admin-selected); transform: translateY(-1px); }
.input-card :deep(.el-textarea__inner) {
  border: none; box-shadow: none; background: transparent;
  color: var(--chat-ink); font-size: 14px; padding: 4px 2px;
}
.send-btn {
  display: inline-flex; align-items: center; gap: 7px;
  border: none; cursor: pointer; flex-shrink: 0;
  padding: 9px 20px; border-radius: 11px;
  font-size: 13px; font-weight: 600; color: var(--portal-on-primary);
  background: var(--portal-primary);
  transition-property: color, background-color, opacity, box-shadow;
  transition-duration: var(--motion-duration-180ms);
  transition-timing-function: var(--motion-ease-standard);
}
.send-btn:hover:not(:disabled) { background: var(--portal-primary-hover); }
.send-btn:disabled { opacity: .55; cursor: not-allowed; }
/* 停止生成（生成中替换发送按钮出现） */
.send-btn.is-stop {
  background: var(--el-color-danger-light-9);
  color: var(--el-color-danger);
  box-shadow: inset 0 0 0 1px var(--el-color-danger-light-5);
}
.send-btn.is-stop:hover { background: var(--el-color-danger-light-8); }
.stop-square {
  width: 11px; height: 11px; border-radius: 2.5px;
  background: currentColor; flex-shrink: 0;
}
@keyframes spin { to { transform: rotate(360deg); } }
.input-tip { text-align: center; font-size: 11px; color: var(--chat-faint); margin-top: 8px; }

@keyframes rise { from { opacity: 0; transform: translateY(16px); } to { opacity: 1; transform: translateY(0); } }

/* ---------- 移动端适配 ---------- */
.menu-btn {
  display: none;
  border: none; background: transparent; cursor: pointer;
  padding: 6px; margin-right: 8px; border-radius: 8px;
  color: var(--chat-mid);
}
.menu-btn:active { background: var(--admin-selected); }
.aside-overlay { display: none; }

@media screen and (max-width: 991px) {
  .menu-btn { display: inline-flex; align-items: center; }
  /* 移动端无 hover，会话操作按钮常显 */
  .session-item .actions { opacity: 1; }
  .session-aside {
    position: fixed; left: 0; top: 0; bottom: 0; z-index: 1001;
    width: 250px;
    transform: translateX(-105%);
    transition: transform var(--motion-duration-250ms) var(--motion-ease-standard);
    box-shadow: none;
  }
  .session-aside.open {
    transform: translateX(0);
    box-shadow: 8px 0 30px rgba(40, 50, 90, .18);
  }
  .aside-overlay {
    display: block;
    position: fixed; inset: 0; z-index: 1000;
    background: var(--chat-overlay);
    }
  .chat-header { padding: 10px 14px; }
  .msg-list { padding: 16px 12px 8px; }
  .bubble-wrap { max-width: 86%; margin: 0 8px; }
  .avatar { width: 32px; height: 32px; }
  .input-area { padding: 8px 10px 10px; }
  .input-card { padding: 8px 10px; border-radius: 14px; }
  .send-btn { padding: 8px 14px; }
  .welcome { padding-top: 5vh; }
  .examples { gap: 8px; padding: 0 10px; }
  .example-chip { font-size: 12px; padding: 8px 13px; }
  .token-badge { display: none; }
}
html.admin-editorial-shell[data-ambient-inactive] :is(.process.running .brain, .mini-spinner, .typing .dot) {
  animation-play-state: paused;
}

@media (prefers-reduced-motion: reduce) {
  .msg-list { scroll-behavior: auto; }
  .process.running .brain,
  .mini-spinner,
  .typing .dot { animation: none; }
}
</style>
