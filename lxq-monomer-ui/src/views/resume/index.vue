<template>
  <div class="app-container resume-board">
    <div class="hero">
      <div>
        <h1>简历智能筛选</h1>
        <div class="sub">AI 招聘管理系统 · Spring AI Alibaba Graph 多 Agent 协作</div>
      </div>
      <div class="hero-right">
        <el-button v-if="recordsOrigin" link type="primary" icon="ArrowLeft" @click="returnToRecords">返回提交记录</el-button>
        <el-button v-if="viewMode && isDecided" link type="primary" @click="resultDialogVisible = true">查看结果</el-button>
        <div class="agent-badge">
          <div class="dots"><span class="dot r"></span><span class="dot y"></span><span class="dot g"></span></div>
          多 Agent 协作中
        </div>
        <div class="hero-tag">
          <transition name="fade-slide">
            <el-tag v-if="flow" size="large" effect="light" :type="flowTagType" round>
              {{ flowStatusText }}
              <template v-if="flow.finalGrade"> · {{ flow.finalGrade }} 级 · {{ flow.finalScore }} 分</template>
            </el-tag>
          </transition>
        </div>
      </div>
    </div>

    <!-- 总进度条 -->
    <transition name="fade-slide">
      <div class="progress-wrap" v-if="flowId">
        <div class="progress-track"><div class="progress-fill" :style="{ width: progress + '%' }"></div></div>
        <div class="progress-meta"><span>筛选进度</span><span>{{ doneCount }} / {{ nodes.length }} 节点 · {{ progress }}%</span></div>
      </div>
    </transition>

    <!-- 01 候选人录入 -->
    <div class="panel">
      <div class="panel-title">
        <span class="step-no">01</span>{{ viewMode ? '候选人信息（历史详情）' : '候选人信息录入' }}
        <span class="title-tip" v-if="!viewMode">（全部必填，含简历附件）</span>
        <a v-if="viewMode || flowId" href="javascript:void(0)" class="new-link" @click="resetFlow()">＋ 新建筛选</a>
      </div>
      <el-form ref="formRef" :model="form" :rules="rules" label-position="top" v-if="!viewMode">
        <div class="form-grid">
          <el-form-item label="姓名" prop="name"><el-input v-model="form.name" placeholder="张三" :disabled="formLocked"/></el-form-item>
          <el-form-item label="手机号" prop="phone"><el-input v-model="form.phone" placeholder="13800000000" :disabled="formLocked"/></el-form-item>
          <el-form-item label="邮箱" prop="email"><el-input v-model="form.email" placeholder="you@example.com" :disabled="formLocked"/></el-form-item>
          <el-form-item label="意向岗位" prop="targetPosition">
            <el-select v-model="form.targetPosition" placeholder="请选择岗位" class="full-width" :disabled="formLocked">
              <el-option v-for="p in positions" :key="p.id" :label="p.name" :value="p.name">
                <span>{{ p.name }}</span>
                <span class="option-salary">{{ p.salaryRange || '' }}</span>
              </el-option>
            </el-select>
          </el-form-item>
          <el-form-item label="简历附件（PDF / DOC / DOCX）" required class="span-all">
            <div class="upload-zone" :class="{ 'has-file': fileName, 'locked': formLocked }" @click="!formLocked && fileInput.click()">
              <div class="upload-hint">
                <span v-if="!fileName">📎 点击选择简历文件</span>
                <span v-else>✅ 已选择 <span class="upload-name">{{ fileName }}</span>{{ formLocked ? '' : '，点击可更换' }}</span>
              </div>
              <input type="file" ref="fileInput" accept=".pdf,.doc,.docx" :disabled="formLocked" @change="onFileChange"/>
            </div>
          </el-form-item>
        </div>
        <div class="form-footer">
          <span class="form-tip" v-if="flowId">流程已启动，点击右上角「新建筛选」可发起新的筛选</span>
          <span class="form-tip" v-else-if="!canSubmit">填写全部信息并上传简历后可启动</span>
          <button class="launch-btn" :disabled="!canSubmit || submitting || !!flowId" @click="handleSubmit">
            {{ flowId ? '流程已启动' : (submitting ? '启动中…' : '启动智能筛选') }}
          </button>
        </div>
      </el-form>
      <transition name="fade-slide">
        <div v-if="candidate" class="cand-info">
          <span class="chip chip-strong">#{{ candidate.id }} {{ candidate.name }}</span>
          <span class="chip">提取 {{ candidate.extractStatus }}</span>
          <span class="chip" v-if="candidate.age != null">{{ candidate.age }} 岁</span>
          <span class="chip" v-if="candidate.education">{{ candidate.education }}{{ candidate.fullTime === false ? '（非全日制）' : '' }}</span>
          <span class="chip" v-if="candidate.workYears != null">{{ candidate.workYears }} 年经验</span>
          <span class="chip" v-if="candidate.techStack">{{ candidate.techStack }}</span>
          <span class="chip" v-if="candidate.school">{{ candidate.school }}{{ candidate.doubleFirstClass ? '（双一流）' : '' }}</span>
          <span class="chip chip-accent" v-if="candidate.positionCategory">岗位类别 {{ candidate.positionCategory }}</span>
          <button type="button" class="chip chip-accent link-chip" v-if="hasResume" @click="openAttachment(candidate.id)">查看简历附件</button>
        </div>
      </transition>
    </div>

    <template v-if="flowId">
      <!-- 结果横幅 -->
      <transition name="pop">
        <div v-if="flow && flow.status === 'FINISHED_PASSED'" class="banner banner-pass">
          <span class="grade-badge">{{ flow.finalGrade }}</span>
          <div>
            <b>🎉 面试通过，Offer 已生成并发送</b>
            <div v-if="offer">岗位 {{ offer.position }} · 薪资 {{ offer.salary }} · 入职 {{ offer.entryDate }}
                · 邮件{{ offer.emailSent ? '已送达' : '发送失败（见服务端日志）' }}</div>
          </div>
        </div>
        <div v-else-if="flow && flow.status === 'FINISHED_REJECTED'" class="banner banner-fail">
          <div>
            <b>❌ 很遗憾，本次未通过</b>
            <div class="banner-reason">{{ rejectReason }}</div>
          </div>
        </div>
      </transition>

      <!-- 02 流程看板 -->
      <div class="panel">
        <div class="panel-title"><span class="step-no">02</span>流程节点 · 实时状态<span class="title-tip">（SSE 推送，点击卡片查看详情）</span></div>
        <div class="board">
          <div v-for="(n, i) in nodes" :key="n.nodeKey" class="node-card" :class="'st-' + n.status"
               :style="{ animationDelay: `calc(${i} * var(--motion-duration-40ms))` }" @click="showNodeDetail(n, $event)">
            <div class="node-dot"></div>
            <div class="node-name">{{ n.nodeName }}</div>
            <div class="node-status">{{ statusText(n.status) }}</div>
            <div class="node-duration" v-if="n.durationMs != null">⏱ {{ n.durationMs }} ms</div>
            <div class="node-reason" v-if="n.status === 'FAILED' && n.detail">{{ n.detail }}</div>
          </div>
        </div>
      </div>

      <!-- 信息确认（内联区） -->
      <transition name="fade-slide">
        <div class="panel" v-if="waitingNode === 'confirmExtract' && conflicts.length">
          <div class="panel-title"><span class="step-no">!</span>简历提取信息与表单填写不一致，请逐项确认</div>
          <div v-for="c in conflicts" :key="c.field" v-sliding-highlight="conflictHighlight" class="conflict-row"
               role="group" :aria-label="c.label">
            <div class="conflict-label">{{ c.label }}</div>
            <button type="button" class="choice" :aria-pressed="choices[c.field] === 'form'" @click="choices[c.field] = 'form'">
              <span class="src">我填写的</span><b>{{ c.formValue }}</b>
            </button>
            <button type="button" class="choice" :aria-pressed="choices[c.field] === 'extracted'" @click="choices[c.field] = 'extracted'">
              <span class="src">简历提取的</span><b>{{ c.extractedValue }}</b>
            </button>
          </div>
          <button class="action-btn btn-purple" :disabled="confirmingExtract" @click="handleConfirmExtract">
            ✅ {{ confirmingExtract ? '提交中…' : '确认信息，继续流程' }}
          </button>
        </div>
      </transition>

      <!-- 03 AI 评估结果 -->
      <transition name="fade-slide">
        <div class="panel" v-if="scores.length || evaluateDetail">
          <div class="panel-title"><span class="step-no">03</span>AI 评估结果<span class="title-tip">（评判依据全量展示）</span></div>
          <div class="metric-row" v-if="evaluateDetail">
            <div class="metric"><div class="v">{{ matchScoreAnim }}</div><div class="k">岗位匹配度 / 100</div></div>
            <div class="metric warn" v-if="weakPoints">
              <div class="warn-text">⚠ {{ weakPoints }}</div>
              <div class="k">AI 识别的薄弱点</div>
            </div>
          </div>
          <div class="eval-grid" v-if="scores.length">
            <div ref="radarRef" class="chart-box"></div>
            <div>
              <div v-for="s in scores" :key="s.dimension" class="dim-item">
                <div class="dim-head">
                  <span>{{ dimName(s.dimension) }} <span class="dim-weight">（权重 {{ s.weight }}）</span></span>
                  <span class="dim-score">{{ s.score }} / 10</span>
                </div>
                <div class="dim-comment">{{ s.comment }}</div>
              </div>
            </div>
          </div>
        </div>
      </transition>

      <!-- 04 笔试区 -->
      <transition name="fade-slide">
        <div class="panel" v-if="questions.length">
          <div class="panel-title">
            <span class="step-no">04</span>笔试作答与 AI 评分
            <el-tag v-if="waitingNode === 'writtenExam'" size="small" effect="light" type="warning">等待候选人作答</el-tag>
            <button v-if="canAnswer" class="action-btn btn-purple btn-exam-open" @click="examDialogVisible = true">✏️ 打开作答窗口</button>
          </div>
          <div v-for="(q, i) in questions" :key="q.id" class="q-card" :style="{ animationDelay: `calc(${i} * var(--motion-duration-60ms))` }">
            <div class="q-content"><span class="q-tag" :class="q.type">{{ q.type === 'CODING' ? '编程题' : '案例题' }}</span>{{ q.content }}</div>
            <transition name="fade-slide">
              <div v-if="!canAnswer && answers[q.id]" class="q-answer">
                <div class="q-comment q-answer-line"><b class="answer-label">作答：</b>{{ answers[q.id] }}</div>
              </div>
            </transition>
            <transition name="fade-slide">
              <div v-if="q.score != null" class="q-score-line">
                <span class="muted">AI 评分：</span>
                <span class="q-score-num">{{ q.score }}</span><span class="muted">/ 100</span>
              </div>
            </transition>
            <div v-if="q.aiComment" class="q-comment">AI 评语：{{ q.aiComment }}</div>
          </div>
        </div>
      </transition>

      <!-- 05 耗时统计 -->
      <transition name="fade-slide">
        <div class="panel" v-if="hasDuration">
          <div class="panel-title"><span class="step-no">05</span>节点耗时统计</div>
          <div ref="barRef" class="chart-box"></div>
        </div>
      </transition>

      <!-- 06 日志终端 -->
      <div class="panel" v-if="logs.length">
        <div class="panel-title"><span class="step-no">06</span>执行日志</div>
        <div class="terminal">
          <div v-for="(l, i) in logs" :key="i" class="log-line" :class="{ fail: l.status === 'FAILED' }">
            <span class="lk">[{{ l.nodeName }}]</span> {{ statusText(l.status) }}<template v-if="l.detail">
{{ l.detail }}</template>
          </div>
        </div>
      </div>
    </template>

    <!-- 笔试作答弹窗（挂起时自动弹出，交卷后关闭并固定到页面） -->
    <el-dialog v-model="examDialogVisible" width="720px" top="4vh">
      <template #header>
        <div class="dialog-title">✏️ 笔试作答 <span class="dialog-sub">（2 道编程题 + 3 道案例题，全部答完后交卷自动进入 AI 批改）</span></div>
      </template>
      <div v-for="(q, i) in questions" :key="q.id" class="q-card">
        <div class="q-content"><span class="q-tag" :class="q.type">{{ q.type === 'CODING' ? '编程题' : '案例题' }}</span>{{ q.content }}</div>
        <el-input v-model="answers[q.id]" type="textarea" :rows="3" placeholder="在此作答…" class="answer-input"/>
      </div>
      <template #footer>
        <button class="action-btn btn-green" :disabled="submittingAnswers" @click="handleSubmitAnswers">
          📤 {{ submittingAnswers ? '提交中…' : '提交全部作答' }}
        </button>
      </template>
    </el-dialog>

    <!-- 节点详情弹窗（跟随点击位置弹出，不用回滚页面） -->
    <el-dialog v-model="detailVisible" width="600px" :top="dialogTop">
      <template #header>
        <div class="detail-header">
          <span class="detail-name">{{ detailNode.nodeName }}</span>
          <el-tag v-if="detailNode.status" size="small" effect="light" round
                  :type="{ PASSED: 'success', FAILED: 'danger', RUNNING: 'primary', WAITING_HUMAN: 'warning' }[detailNode.status] || 'info'">
            {{ statusText(detailNode.status) }}
          </el-tag>
        </div>
      </template>
      <div class="detail-meta">
        <span class="detail-chip">节点 KEY · {{ detailNode.nodeKey }}</span>
        <span class="detail-chip" v-if="detailNode.durationMs != null">⏱ 耗时 {{ detailNode.durationMs }} ms</span>
      </div>
      <div v-if="detailLines.length">
        <div v-for="(line, i) in detailLines" :key="i" class="d-line"
             :style="{ animationDelay: `calc(${i} * var(--motion-duration-40ms))` }" v-html="line"></div>
      </div>
      <div v-else class="d-empty">该节点暂无详细输出</div>
    </el-dialog>

    <!-- 信息确认弹窗（提取与表单不一致时自动弹出；可见性由服务端状态派生，确认成功后不再回弹） -->
    <el-dialog :model-value="extractDialogVisible" width="640px" :close-on-click-modal="false" :close-on-press-escape="false" :show-close="false">
      <template #header>
        <div class="dialog-title">⚠️ 需要你确认候选人信息</div>
      </template>
      <p class="dialog-desc">简历提取的信息与你填写的不一致，请逐项选择以哪个为准，确认后流程继续：</p>
      <div v-for="c in conflicts" :key="c.field" v-sliding-highlight="conflictHighlight" class="conflict-row"
           role="group" :aria-label="c.label">
        <div class="conflict-label">{{ c.label }}</div>
        <button type="button" class="choice" :aria-pressed="choices[c.field] === 'form'" @click="choices[c.field] = 'form'">
          <span class="src">我填写的</span><b>{{ c.formValue }}</b>
        </button>
        <button type="button" class="choice" :aria-pressed="choices[c.field] === 'extracted'" @click="choices[c.field] = 'extracted'">
          <span class="src">简历提取的</span><b>{{ c.extractedValue }}</b>
        </button>
      </div>
      <template #footer>
        <button class="action-btn btn-purple" :disabled="confirmingExtract" @click="handleConfirmExtract">
          ✅ {{ confirmingExtract ? '提交中…' : '确认信息，继续流程' }}
        </button>
      </template>
    </el-dialog>

    <!-- 最终结果弹窗（流程结束时自动弹出，关闭后结果仍固定在页面） -->
    <el-dialog v-model="resultDialogVisible" width="520px">
      <template #header>
        <div class="dialog-title">{{ flow && flow.status === 'FINISHED_PASSED' ? '🎉 面试通过' : '❌ 筛选未通过' }}</div>
      </template>
      <div v-if="flow" class="result-body">
        <template v-if="flow.status === 'FINISHED_PASSED'">
          <div><span class="grade-badge grade-center">{{ flow.finalGrade }}</span></div>
          <div>最终得分 <b class="score-big">{{ flow.finalScore }}</b></div>
          <div v-if="offer">岗位 {{ offer.position }} · 薪资 {{ offer.salary }} · 入职 {{ offer.entryDate }}</div>
          <div v-if="offer" class="result-sub">Offer 邮件{{ offer.emailSent ? '已送达候选人邮箱并抄送 HR' : '发送失败（见服务端日志）' }}</div>
        </template>
        <template v-else>
          <div class="banner-reason result-reject">{{ rejectReason }}</div>
        </template>
      </div>
      <template #footer>
        <button class="action-btn btn-purple" @click="resultDialogVisible = false">知道了</button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="ResumeBoard">
import feedback from '@/utils/feedback'
import { fetchResumeAttachment } from '@/screen/entities/candidate/api'

async function openAttachment(id) {
  try {
    const blob = await fetchResumeAttachment(id)
    const url = URL.createObjectURL(blob)
    window.open(url, '_blank', 'noopener,noreferrer')
    window.setTimeout(() => URL.revokeObjectURL(url), 60000)
  } catch (error) { feedback.error(error.message || '附件加载失败') }
}
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import * as echarts from 'echarts'
import {
  submitCandidate,
  getFlowSnapshot,
  listEnabledPositions,
  confirmExtract as confirmExtractApi,
  submitExamAnswers as submitExamAnswersApi,
  flowEventsUrl
} from '@/api/resume'
import { useThemeStore } from '@/screen/app/store/theme'
import { observeChartSizes, readAdminChartPalette, themeAdminChart } from '@/utils/adminChartTheme'

const conflictHighlight = { items: '.choice', selected: '.choice[aria-pressed="true"]' }

const route = useRoute()
const router = useRouter()
const theme = useThemeStore()
const boardPath = route.path
const recordsOrigin = computed(() => {
  if (route.path !== boardPath || !route.query.flowId) return ''
  const origin = history.state?.resumeRecordsFrom
  return typeof origin === 'string' && origin.startsWith('/admin/') ? origin : ''
})

function returnToRecords() {
  if (history.state?.back === recordsOrigin.value) router.back()
  else if (recordsOrigin.value) router.push(recordsOrigin.value)
}

const formRef = ref(null)
const fileInput = ref(null)
const radarRef = ref(null)
const barRef = ref(null)

const form = reactive({ name: '', phone: '', email: '', targetPosition: '' })
const rules = {
  name: [
    { required: true, message: '姓名必填', trigger: 'blur' },
    { pattern: /^[一-龥A-Za-z·]{2,20}$/, message: '2-20位中文/英文', trigger: 'blur' }
  ],
  phone: [
    { required: true, message: '手机号必填', trigger: 'blur' },
    { pattern: /^1[3-9]\d{9}$/, message: '请输入11位大陆手机号', trigger: 'blur' }
  ],
  email: [
    { required: true, message: '邮箱必填', trigger: 'blur' },
    { pattern: /^[\w.+-]+@[\w-]+(\.[\w-]+)+$/, message: '邮箱格式不正确', trigger: 'blur' }
  ],
  targetPosition: [
    { required: true, message: '意向岗位必填', trigger: 'blur' },
    { max: 30, message: '30字以内', trigger: 'blur' }
  ]
}
const fileName = ref('')
const submitting = ref(false)
const submittingAnswers = ref(false)
const confirmingExtract = ref(false)
const flowId = ref('')
const viewMode = ref(false)
const positions = ref([])
const hasResume = ref(false)
const flow = ref(null)
const candidate = ref(null)
const nodes = ref([])
const scores = ref([])
const questions = ref([])
const offer = ref(null)
const answers = reactive({})
const choices = reactive({})
const logs = ref([])
const detailVisible = ref(false)
const detailNode = ref({})
const dialogTop = ref('15vh')
const resultDialogVisible = ref(false)
const examDialogVisible = ref(false)
// 本地完成标记：确认/交卷成功后置位，防止 SSE 与快照刷新竞态导致弹窗"关了又弹"
const extractConfirmed = ref(false)
const examSubmitted = ref(false)
const matchScoreAnim = ref(0)
let eventSource = null, radarChart = null, barChart = null, countUpTimer = null
let chartSizes

function onFileChange() {
  fileName.value = fileInput.value.files[0]?.name || ''
}
// 流程启动后（或详情模式）锁定全部录入项
const formLocked = computed(() => !!flowId.value)
// 全部信息 + 附件齐备才允许启动
const canSubmit = computed(() =>
  /^[一-龥A-Za-z·]{2,20}$/.test(form.name.trim()) &&
  /^1[3-9]\d{9}$/.test(form.phone.trim()) &&
  /^[\w.+-]+@[\w-]+(\.[\w-]+)+$/.test(form.email.trim()) &&
  form.targetPosition.trim().length > 0 && form.targetPosition.length <= 30 &&
  !!fileName.value)

const statusText = s => ({ PENDING: '待执行', RUNNING: '进行中', PASSED: '通过', FAILED: '不通过', WAITING_HUMAN: '等待人工处理' }[s] || s)
const dimName = d => ({ SKILL: '专业技能深度', COMMUNICATION: '沟通表达能力', STABILITY: '职业稳定性', EDUCATION: '学历背景', PROJECT: '项目复杂度' }[d] || d)
const flowTagType = computed(() => ({
  RUNNING: 'primary', WAITING_HUMAN: 'warning', FINISHED_PASSED: 'success', FINISHED_REJECTED: 'danger', FAILED: 'danger'
}[flow.value?.status] || 'info'))
const flowStatusText = computed(() => ({
  RUNNING: '流程进行中', WAITING_HUMAN: '等待人工处理', FINISHED_PASSED: '已通过', FINISHED_REJECTED: '未通过', FAILED: '流程异常'
}[flow.value?.status] || flow.value?.status))
const isDecided = computed(() => ['FINISHED_PASSED', 'FINISHED_REJECTED'].includes(flow.value?.status))
const hasDuration = computed(() => nodes.value.some(n => n.durationMs != null))
const waitingNode = computed(() => (nodes.value.find(n => n.status === 'WAITING_HUMAN') || {}).nodeKey || '')
const canAnswer = computed(() => waitingNode.value === 'writtenExam')
const doneCount = computed(() => nodes.value.filter(n => n.status === 'PASSED' || n.status === 'FAILED').length)
const progress = computed(() => nodes.value.length ? Math.round(doneCount.value / nodes.value.length * 100) : 0)
const evaluateDetail = computed(() => (nodes.value.find(n => n.nodeKey === 'evaluate' && n.detail) || {}).detail || '')
const matchScore = computed(() => { const m = evaluateDetail.value.match(/匹配度\s*(\d+)/); return m ? +m[1] : null })
const weakPoints = computed(() => { const m = evaluateDetail.value.match(/薄弱点：(.+)/); return m ? m[1] : '' })
const rejectReason = computed(() => {
  const failed = nodes.value.find(n => n.status === 'FAILED' && n.detail)
  const rejectNode = nodes.value.find(n => n.nodeKey === 'reject' && n.detail)
  return (failed && failed.detail) || (rejectNode && rejectNode.detail) || '综合评估未通过'
})
const conflicts = computed(() => {
  const detail = (nodes.value.find(n => n.nodeKey === 'extract' && n.detail) || {}).detail || ''
  const m = detail.match(/CONFLICTS:(\[\{[\s\S]*\}\])/)
  if (!m) return []
  try {
    const list = JSON.parse(m[1])
    list.forEach(c => { if (!(c.field in choices)) choices[c.field] = 'extracted' })
    return list
  } catch (e) { return [] }
})
const displayDetail = computed(() => (detailNode.value.detail || '暂无详情').replace(/\nCONFLICTS:[\s\S]*$/, ''))
// 信息确认弹窗可见性：纯派生状态（单一事实来源）。
// 确认成功前只要服务端仍处于待确认就一直开着；确认成功后即使快照短暂回退也不会再弹出
const extractDialogVisible = computed(() =>
  !extractConfirmed.value && waitingNode.value === 'confirmExtract' && conflicts.value.length > 0)
// 详情按行结构化 + 关键字高亮
const detailLines = computed(() => {
  const raw = displayDetail.value
  if (!raw || raw === '暂无详情') return []
  return raw.split('\n').filter(l => l.trim()).map(line => {
    let h = line.replace(/&/g, '&amp;').replace(/</g, '&lt;').replace(/>/g, '&gt;')
    // 键名（xxx= / xxx：）置灰
    h = h.replace(/([一-龥A-Za-z]+)(?=[=:：])/g, '<span class="hl-key">$1</span>')
    // 数字（含单位）高亮
    h = h.replace(/(\d+(?:\.\d+)?\s*(?:ms|分|岁|年|%|\/100|\/10|字)?)/g, '<span class="hl-num">$1</span>')
    // 等级
    h = h.replace(/等级\s*([SABCD])/g, '等级 <span class="hl-num">$1</span>')
    // 负面词红、正面词绿
    h = h.replace(/(淘汰|不通过|缺失|失败|过低|未确认|不完整)/g, '<span class="hl-bad">$1</span>')
    h = h.replace(/(通过|成功|有效|已确认|已发送|命中)/g, '<span class="hl-good">$1</span>')
    return h
  })
})

// 笔试弹窗：进入笔试节点自动弹出；交卷后关闭，流程离开笔试节点后兜底关闭且不再自动弹出
watch(waitingNode, v => {
  if (v === 'writtenExam') { if (!viewMode.value && !examSubmitted.value) examDialogVisible.value = true }
  else if (examSubmitted.value) examDialogVisible.value = false
})
// 流程结束时自动弹出结果
watch(isDecided, (decided) => {
  if (decided && !viewMode.value) resultDialogVisible.value = true
})

// 匹配度数字滚动动画
watch(matchScore, v => {
  if (v == null) return
  if (countUpTimer) cancelAnimationFrame(countUpTimer)
  const from = matchScoreAnim.value, start = performance.now(), dur = 900
  const step = t => {
    const p = Math.min(1, (t - start) / dur)
    matchScoreAnim.value = Math.round(from + (v - from) * (1 - Math.pow(1 - p, 3)))
    if (p < 1) countUpTimer = requestAnimationFrame(step)
  }
  countUpTimer = requestAnimationFrame(step)
})

/** 提交表单与简历附件，启动筛选流程 */
async function handleSubmit() {
  const valid = await formRef.value.validate().catch(() => false)
  if (!valid) { feedback.warning('请按提示修正表单'); return }
  if (!fileInput.value.files[0]) { feedback.warning('请上传简历附件'); return }
  submitting.value = true
  extractConfirmed.value = false
  examSubmitted.value = false
  resultDialogVisible.value = false
  examDialogVisible.value = false
  try {
    const fd = new FormData()
    Object.entries(form).forEach(([k, v]) => fd.append(k, v))
    fd.append('file', fileInput.value.files[0])
    const res = await submitCandidate(fd)
    flowId.value = res.flowId
    feedback.success('流程已启动')
    await refresh()
    subscribe()
  } catch (e) {
    // 错误提示由 request.js 拦截器统一弹出
  } finally { submitting.value = false }
}

/** 拉取流程快照并渲染 */
async function refresh() {
  const id = flowId.value
  const snap = await getFlowSnapshot(id)
  if (id !== flowId.value || route.path !== boardPath) return
  flow.value = snap.flow; candidate.value = snap.candidate; nodes.value = snap.nodes
  scores.value = snap.scores || []; offer.value = snap.offer
  hasResume.value = !!snap.hasResume
  if (snap.questions) {
    snap.questions.forEach(q => { if (!(q.id in answers)) answers[q.id] = q.answer || '' })
    questions.value = snap.questions
  }
  // 回填日志（详情模式下从快照还原历史节点输出）
  snap.nodes.filter(n => n.status !== 'PENDING').forEach(n => {
    if (!logs.value.some(l => l.nodeKey === n.nodeKey && l.status === n.status && l.detail === n.detail)) {
      logs.value.push({ nodeKey: n.nodeKey, nodeName: n.nodeName, status: n.status, detail: n.detail })
    }
  })
  await nextTick()
  renderCharts()
}

/** 订阅 SSE 节点/流程事件（EventSource 无法带 Authorization 头，端点已配网关白名单） */
function subscribe() {
  if (eventSource) eventSource.close()
  const source = new EventSource(flowEventsUrl(flowId.value))
  eventSource = source
  source.addEventListener('node', async e => {
    if (eventSource !== source) return
    const ev = JSON.parse(e.data)
    const idx = nodes.value.findIndex(n => n.nodeKey === ev.nodeKey)
    if (idx >= 0) nodes.value.splice(idx, 1, Object.assign({}, nodes.value[idx], ev))
    if (!logs.value.some(l => l.nodeKey === ev.nodeKey && l.status === ev.status && l.detail === ev.detail)) logs.value.push(ev)
    await refresh()
  })
  source.addEventListener('flow', async () => {
    if (eventSource === source) await refresh()
  })
}

/** HITL：确认提取信息（失败不关弹窗，可直接重试，避免"关了又弹"的闪烁） */
async function handleConfirmExtract() {
  confirmingExtract.value = true
  try {
    const fields = {}
    conflicts.value.forEach(c => { fields[c.field] = choices[c.field] === 'extracted' ? c.extractedValue : c.formValue })
    await confirmExtractApi(flowId.value, fields)
    // 成功后才置确认标记：弹窗永久关闭，快照回退 / SSE 乱序都不会再弹出
    extractConfirmed.value = true
    feedback.success('信息已确认，流程继续')
    await refresh()
  } catch (e) {
    // 错误提示由 request.js 拦截器统一弹出，保持弹窗打开供重试
  } finally { confirmingExtract.value = false }
}

/** 提交笔试作答（全部答完自动恢复流程） */
async function handleSubmitAnswers() {
  submittingAnswers.value = true
  try {
    const payload = { answers: questions.value.map(q => ({ questionId: q.id, answer: answers[q.id] })) }
    const res = await submitExamAnswersApi(flowId.value, payload)
    // 已交卷（流程恢复）才置标记：弹窗关闭且不再自动弹出；未答完仅保存时下次仍可自动弹出
    if (res.resumed) examSubmitted.value = true
    feedback.success(res.resumed ? '交卷成功，AI 批改中…' : '作答已保存（未答完所有题目）')
    examDialogVisible.value = false
    await refresh()
  } catch (e) {
    // 错误提示由 request.js 拦截器统一弹出，保持弹窗打开供重试
  } finally { submittingAnswers.value = false }
}

/** 详情弹窗跟随点击位置：在点击处附近弹出（视口坐标，含边界钳制） */
function showNodeDetail(n, ev) {
  detailNode.value = n
  if (ev && ev.clientY) {
    const y = Math.min(Math.max(ev.clientY - 130, 12), Math.max(window.innerHeight - 320, 60))
    dialogTop.value = y + 'px'
  } else {
    dialogTop.value = '15vh'
  }
  detailVisible.value = true
}

watch([() => theme.theme, () => theme.theme === 'porcelain' && theme.resolvedAppearance], () => {
  if (radarChart || barChart) renderCharts()
}, { flush: 'post' })

/** 渲染雷达图（五维评分）与耗时柱状图 */
function renderCharts() {
  if (scores.value.length && radarRef.value) {
    const palette = readAdminChartPalette(radarRef.value)
    if (!radarChart) {
      radarChart = echarts.init(radarRef.value)
      chartSizes?.observe(radarRef.value)
    }
    radarChart.setOption(themeAdminChart({
      radar: {
        indicator: scores.value.map(s => ({ name: dimName(s.dimension), max: 10 })),
        axisName: { color: palette.muted, fontSize: 12 },
        splitArea: { areaStyle: { color: [palette.surface, palette.soft] } },
        splitLine: { lineStyle: { color: palette.divider } },
        axisLine: { lineStyle: { color: palette.border } }
      },
      series: [{ type: 'radar', data: [{ value: scores.value.map(s => s.score), name: '五维评分' }],
        areaStyle: { color: palette.accent, opacity: .18 },
        lineStyle: { color: palette.accent, width: 2 },
        itemStyle: { color: palette.accent } }]
    }, palette))
  }
  const data = nodes.value.filter(n => n.durationMs != null)
  if (data.length && barRef.value) {
    const palette = readAdminChartPalette(barRef.value)
    if (!barChart) {
      barChart = echarts.init(barRef.value)
      chartSizes?.observe(barRef.value)
    }
    barChart.setOption(themeAdminChart({
      tooltip: {},
      grid: { left: 40, right: 20, top: 20, bottom: 60 },
      xAxis: { type: 'category', data: data.map(n => n.nodeName), axisLabel: { rotate: 32, fontSize: 11 } },
      yAxis: { type: 'value' },
      series: [{ type: 'bar', data: data.map(n => n.durationMs), barWidth: 16,
        itemStyle: { borderRadius: [4, 4, 0, 0], color: palette.accent } }]
    }, palette))
  }
}

/** 新建筛选：清空当前流程状态回到录入表单 */
function resetFlow(updateRoute = true) {
  if (eventSource) { eventSource.close(); eventSource = null }
  for (const chart of [radarChart, barChart]) {
    if (!chart) continue
    chartSizes?.unobserve(chart.getDom())
    chart.dispose()
  }
  radarChart = barChart = null
  flowId.value = ''
  viewMode.value = false
  flow.value = null; candidate.value = null; nodes.value = []; scores.value = []
  questions.value = []; offer.value = null; logs.value = []; hasResume.value = false
  Object.keys(answers).forEach(k => delete answers[k])
  Object.keys(choices).forEach(k => delete choices[k])
  extractConfirmed.value = false; examSubmitted.value = false
  resultDialogVisible.value = false; examDialogVisible.value = false; detailVisible.value = false
  fileName.value = ''
  if (fileInput.value) fileInput.value.value = ''
  if (updateRoute && route.query.flowId) router.replace({ query: {} })
}

// 屏幕尺寸变化 / 横竖屏切换时图表自适应
const onResize = () => {
  radarChart && radarChart.resize()
  barChart && barChart.resize()
}

onMounted(() => {
  chartSizes = observeChartSizes(echarts.getInstanceByDom)
  window.addEventListener('resize', onResize)
  // 加载启用岗位（求职者下拉框）
  listEnabledPositions().then(list => positions.value = list).catch(() => {})
})

let detailRequest = 0
watch([() => route.path, () => route.query.flowId], async ([path, value]) => {
  const request = ++detailRequest
  if (path !== boardPath) {
    if (viewMode.value) resetFlow(false)
    return
  }
  if (typeof value !== 'string' || !value) {
    if (viewMode.value) resetFlow(false)
    return
  }
  resetFlow(false)
  viewMode.value = true
  flowId.value = value
  try {
    await refresh()
    if (request === detailRequest) subscribe()
  } catch {
    if (request === detailRequest) feedback.error('流程不存在或已失效')
  }
}, { immediate: true })

onUnmounted(() => {
  detailRequest += 1
  window.removeEventListener('resize', onResize)
  chartSizes?.disconnect()
  if (eventSource) eventSource.close()
  if (countUpTimer) cancelAnimationFrame(countUpTimer)
  radarChart && radarChart.dispose()
  barChart && barChart.dispose()
})
</script>

<style scoped>
.resume-board {
  --ink: var(--admin-text);
  --muted: var(--admin-muted);
  --line: var(--admin-divider);
  --accent: var(--admin-accent);
  --info: var(--el-color-info);
  --success: var(--el-color-success);
  --danger: var(--el-color-danger);
  --warning: var(--el-color-warning);
  --surface: var(--admin-surface);
  --surface-soft: var(--el-fill-color-extra-light);
  --track: var(--admin-header);
  --dot-idle: var(--el-text-color-placeholder);
  --scroll: var(--el-border-color);
  --pass-bg: var(--el-color-success-light-9);
  --pass-line: var(--el-color-success-light-5);
  --fail-bg: var(--el-color-danger-light-9);
  --fail-line: var(--el-color-danger-light-5);
  --fail-text: var(--el-color-danger);
  --wait-bg: var(--el-color-warning-light-9);
  --wait-line: var(--el-color-warning-light-5);
  --run-bg: var(--el-color-info-light-9);
  --active-bg: var(--admin-selected);
  --chip-bg: var(--admin-hover);
  --accent-chip-bg: var(--admin-selected);
  --accent-chip-line: var(--el-color-primary-light-5);
  --metric-bg: var(--el-fill-color-extra-light);
  --metric-line: var(--admin-divider);
  --warn-bg: var(--el-color-warning-light-9);
  --warn-line: var(--el-color-warning-light-5);
  --log-text: var(--el-text-color-regular);
  --log-line: var(--admin-divider);
  --upload-bg: var(--el-fill-color-extra-light);
  --upload-line: var(--el-border-color);
  --upload-hover: var(--admin-hover);
  --upload-ok-bg: var(--el-color-success-light-9);
  --tag-code-bg: var(--el-color-info-light-9);
  --tag-case-bg: var(--el-color-warning-light-9);
  --d-line-bg: var(--admin-hover);
  --d-line-border: var(--el-border-color);
  overflow-wrap: anywhere;
}

/* ===== 标题区 ===== */
.hero { display: flex; align-items: flex-end; justify-content: space-between; flex-wrap: wrap; gap: 12px; padding: 4px 2px 18px; }
.hero h1 { margin: 0; font-size: 26px; font-weight: 700; color: var(--ink); }
.hero .sub { margin-top: 5px; font-size: 12px; letter-spacing: 2px; color: var(--muted); }
.hero-right { display: flex; flex-direction: column; align-items: flex-end; gap: 8px; }
.agent-badge { display: flex; align-items: center; gap: 9px; font-size: 12px; color: var(--muted); letter-spacing: 1px; }
.dots { display: flex; gap: 5px; }
.dot { width: 7px; height: 7px; border-radius: 50%; }
.dot.r { background: var(--danger); } .dot.y { background: var(--warning); } .dot.g { background: var(--success); }

/* 总进度条 */
.progress-wrap { margin-bottom: 20px; }
.progress-track { height: 6px; border-radius: 3px; background: var(--track); overflow: hidden; position: relative; }
.progress-fill { height: 100%; border-radius: 3px; width: 0;
                 background: var(--accent);
                 transition: width var(--motion-duration-800ms) var(--motion-ease-admin-resume-reveal); position: relative; }
.progress-meta { display: flex; justify-content: space-between; font-size: 11px; color: var(--muted); margin-top: 6px; letter-spacing: 1px; }

/* ===== 卡片 ===== */
.panel { background: var(--surface); border: 1px solid var(--line); border-radius: 16px;
         padding: 22px 24px; margin-bottom: 18px; }
.panel-title { font-size: 14px; font-weight: 700; letter-spacing: 1px; margin-bottom: 16px;
               display: flex; align-items: center; gap: 10px; color: var(--ink); flex-wrap: wrap; }
.step-no { font-family: var(--admin-mono); font-size: 12px; font-weight: 700; color: var(--portal-on-primary);
           background: var(--portal-primary);
           border-radius: 6px; padding: 2px 8px; letter-spacing: 1px; }
.title-tip { font-size: 11px; color: var(--muted); font-weight: 400; }
.new-link { margin-left: auto; font-size: 12.5px; color: var(--accent); text-decoration: none; }
.new-link:hover { text-decoration: underline; }

/* ===== 表单：2 列网格 ===== */
.form-grid { display: grid; grid-template-columns: repeat(2, 1fr); gap: 4px 28px; }
.form-grid :deep(.el-form-item) { display: block; margin-bottom: 14px; }
.span-all { grid-column: 1 / -1; }
.full-width { width: 100%; }
.option-salary { float: right; font-size: 11px; color: var(--muted); }
.answer-input { margin-top: 8px; }

/* 上传区 */
.upload-zone { position: relative; overflow: hidden; border: 1.5px dashed var(--upload-line);
               border-radius: 10px; width: 100%; min-height: 96px; padding: 22px 16px;
               display: flex; align-items: center; justify-content: center; text-align: center;
               background: var(--upload-bg); font-size: 14px; color: var(--muted);
               transition-property: border-color, background-color, color, opacity;
               transition-duration: var(--motion-duration-300ms);
               transition-timing-function: var(--motion-ease-standard); cursor: pointer; }
.upload-zone:hover { border-color: var(--accent); background: var(--upload-hover); }
.upload-zone.has-file { border-style: solid; border-color: var(--success); background: var(--upload-ok-bg); color: var(--ink); }
.upload-zone input[type=file] { display: none; }
.upload-zone.locked { pointer-events: none; opacity: .6; }
.upload-hint { display: flex; align-items: center; justify-content: center; flex-wrap: wrap; gap: 8px; }
.upload-name { color: var(--accent); font-weight: 600; word-break: break-all; }

/* 主按钮 */
.form-footer { display: flex; justify-content: flex-end; align-items: center; gap: 14px; margin-top: 4px; }
.form-tip { font-size: 12px; color: var(--muted); }
.launch-btn { position: relative; overflow: hidden; border: none; cursor: pointer; border-radius: 10px;
              padding: 13px 38px; font-weight: 700; font-size: 14px; letter-spacing: 2px; color: var(--portal-on-primary);
              background: var(--portal-primary);
              transition: background-color var(--motion-duration-180ms) var(--motion-ease-standard),
                          opacity var(--motion-duration-180ms) var(--motion-ease-standard); }
.launch-btn:hover:not(:disabled) { background: var(--portal-primary-hover); }
.launch-btn:disabled { opacity: .45; cursor: not-allowed; }

/* 动效 */
.fade-slide-enter-active {
  transition: opacity var(--motion-duration-500ms) var(--motion-ease-admin-resume-reveal),
              transform var(--motion-duration-500ms) var(--motion-ease-admin-resume-reveal);
}
.fade-slide-leave-active {
  transition: opacity var(--motion-duration-250ms) var(--motion-ease-standard),
              transform var(--motion-duration-250ms) var(--motion-ease-standard);
}
.fade-slide-enter-from { opacity: 0; transform: translateY(20px); }
.fade-slide-leave-to { opacity: 0; transform: translateY(-8px); }
.pop-enter-active {
  transition: opacity var(--motion-duration-450ms) var(--motion-ease),
              transform var(--motion-duration-450ms) var(--motion-ease);
}
.pop-enter-from { opacity: 0; transform: scale(.9); }

/* ===== 流程看板 ===== */
.board { display: grid; grid-template-columns: repeat(4, 1fr); gap: 13px; }
.node-card { position: relative; border-radius: 12px; padding: 13px 14px; min-height: 96px; cursor: pointer;
             border: 1px solid var(--line); background: var(--surface-soft); overflow: hidden; color: var(--ink);
             transition: background-color var(--motion-duration-500ms) var(--motion-ease-standard),
                         border-color var(--motion-duration-500ms) var(--motion-ease-standard),
                         box-shadow var(--motion-duration-500ms) var(--motion-ease-standard),
                         transform var(--motion-duration-250ms) var(--motion-ease-standard);
             opacity: 0; transform: translateY(16px);
             animation: cardIn var(--motion-duration-500ms) var(--motion-ease-admin-resume-reveal) forwards; }
@keyframes cardIn { to { opacity: 1; transform: translateY(0); } }
.node-card:hover { transform: translateY(-3px); box-shadow: 0 8px 20px rgba(31, 45, 61, .12); }
.node-name { font-weight: 700; font-size: 13px; }
.node-status { font-size: 12px; margin-top: 6px; color: var(--muted); transition: color var(--motion-duration-400ms) var(--motion-ease-standard); }
.node-duration { font-size: 11px; margin-top: 4px; color: var(--muted); }
.node-reason { font-size: 12px; margin-top: 6px; line-height: 1.5; color: var(--fail-text);
               background: var(--fail-bg); border-radius: 6px; padding: 4px 8px;
               animation: cardIn var(--motion-duration-500ms) var(--motion-ease-standard); }
.node-dot { position: absolute; top: 12px; right: 12px; width: 8px; height: 8px; border-radius: 50%;
            background: var(--dot-idle);
            transition: background-color var(--motion-duration-500ms) var(--motion-ease-standard),
                        box-shadow var(--motion-duration-500ms) var(--motion-ease-standard); }
/* 进行中 */
.st-RUNNING { border-color: var(--info); background: var(--run-bg); }
.st-RUNNING .node-dot { background: var(--info); }
.st-RUNNING .node-status { color: var(--info); }
/* 待执行（灰） */
.st-PENDING { border-style: dashed; }
/* 通过（绿） */
.st-PASSED { border-color: var(--pass-line); background: var(--pass-bg); }
.st-PASSED .node-dot { background: var(--success); }
.st-PASSED .node-status { color: var(--success); }
/* 不通过（红） */
.st-FAILED { border-color: var(--fail-line); background: var(--fail-bg); }
.st-FAILED .node-dot { background: var(--danger); }
.st-FAILED .node-status { color: var(--danger); }
/* 等待人工处理 */
.st-WAITING_HUMAN { border-color: var(--wait-line); background: var(--wait-bg); }
.st-WAITING_HUMAN .node-dot { background: var(--warning); }
.st-WAITING_HUMAN .node-status { color: var(--warning); }

/* 信息确认比对 */
.conflict-row { display: grid; grid-template-columns: 90px 1fr 1fr; gap: 10px; align-items: center;
                padding: 10px 12px; border: 1px solid var(--line); border-radius: 10px; margin-bottom: 10px;
                --sliding-highlight-background: color-mix(in srgb, var(--accent) 8%, transparent);
                --sliding-highlight-radius: 8px;
                --sliding-selected-background: var(--active-bg);
                --sliding-selected-shadow: inset 0 0 0 1px var(--accent);
                background: var(--surface-soft); animation: cardIn var(--motion-duration-450ms) var(--motion-ease-standard); }
.conflict-label { font-size: 13px; font-weight: 700; }
.choice { border: 1px solid var(--line); border-radius: 8px; padding: 8px 10px; cursor: pointer;
          color: inherit; background: transparent; font: inherit; font-size: 13px; text-align: start;
          display: flex; align-items: center; gap: 6px; }
.choice .src { font-size: 11px; color: var(--muted); }

/* 评估 */
.metric-row { margin-bottom: 12px; }
.eval-grid { display: grid; grid-template-columns: 1fr 1fr; gap: 18px; }
.chart-box { width: 100%; height: 280px; }
.dim-item { padding: 9px 12px; border: 1px solid var(--line); border-radius: 8px; margin-bottom: 8px;
            background: var(--surface-soft); animation: cardIn var(--motion-duration-500ms) var(--motion-ease-standard);
            transition: transform var(--motion-duration-200ms) var(--motion-ease-standard); }
.dim-item:hover { transform: translateX(4px); }
.dim-head { display: flex; justify-content: space-between; font-size: 13px; }
.dim-weight { color: var(--muted); }
.dim-score { color: var(--accent); font-weight: 700; }
.dim-comment { font-size: 12px; color: var(--muted); margin-top: 4px; }
.metric { display: inline-block; margin: 4px 14px 4px 0; padding: 10px 16px;
          border: 1px solid var(--metric-line); border-radius: 10px; background: var(--metric-bg); }
.metric .v { font-size: 24px; font-weight: 800; color: var(--accent); font-variant-numeric: tabular-nums; }
.metric .k { font-size: 11px; color: var(--muted); }
.metric.warn { border-color: var(--warn-line); background: var(--warn-bg); }
.warn-text { font-size: 13px; color: var(--danger); line-height: 1.6; }

/* 笔试题 */
.q-card { border: 1px solid var(--line); border-radius: 10px; padding: 14px 16px; margin-bottom: 12px;
          background: var(--surface-soft); animation: cardIn var(--motion-duration-500ms) var(--motion-ease-standard);
          transition: box-shadow var(--motion-duration-250ms) var(--motion-ease-standard); }
.q-card:hover { box-shadow: 0 4px 14px rgba(31, 45, 61, .08); }
.q-tag { font-size: 11px; padding: 2px 9px; border-radius: 10px; margin-right: 8px; }
.q-tag.CODING { background: var(--tag-code-bg); color: var(--info); }
.q-tag.CASE { background: var(--tag-case-bg); color: var(--warning); }
.q-content { font-size: 13.5px; line-height: 1.8; }
.q-answer { margin-top: 8px; }
.q-answer-line { border-left-color: var(--pass-line); }
.answer-label { color: var(--muted); }
.q-score-line { display: flex; align-items: center; gap: 10px; margin-top: 8px; font-size: 13px; }
.muted { color: var(--muted); }
.q-score-num { font-weight: 800; color: var(--accent); font-size: 16px; }
.q-comment { font-size: 12px; color: var(--muted); margin-top: 6px; line-height: 1.7;
             border-left: 3px solid var(--metric-line); padding-left: 10px; }

/* 操作按钮 */
.action-btn { border: none; cursor: pointer; border-radius: 9px; padding: 10px 24px;
              font-size: 13px; letter-spacing: 1px; font-weight: 700; color: var(--portal-on-primary);
              transition: transform var(--motion-duration-200ms) var(--motion-ease-standard),
                          box-shadow var(--motion-duration-300ms) var(--motion-ease-standard); }
.action-btn:hover:not(:disabled) { transform: translateY(-2px); }
.action-btn:disabled { opacity: .5; cursor: not-allowed; }
.btn-green { background: var(--pass-bg); color: var(--success); border: 1px solid var(--pass-line); }
.btn-purple { background: var(--portal-primary); }
.btn-exam-open { margin-left: auto; padding: 7px 16px; font-size: 12px; }

/* 结果横幅 */
.banner { border-radius: 14px; padding: 18px 22px; margin-bottom: 18px; font-size: 14px; line-height: 1.9;
          border: 1px solid; display: flex; align-items: center; gap: 6px; }
.banner-pass { border-color: var(--pass-line); background: var(--pass-bg); }
.banner-fail { border-color: var(--fail-line); background: var(--fail-bg); }
.banner-reason { margin-top: 4px; color: var(--fail-text); }
.grade-badge { display: inline-flex; align-items: center; justify-content: center; width: 56px; height: 56px;
               border-radius: 50%; font-size: 27px; font-weight: 800; margin-right: 12px; color: var(--portal-on-primary); flex: none;
               background: var(--portal-primary);
               animation: gradeIn var(--motion-duration-700ms) var(--motion-ease); }
@keyframes gradeIn { from { opacity: 0; } to { opacity: 1; } }

/* 日志终端 */
.terminal { background: var(--surface-soft); border: 1px solid var(--line); border-radius: 10px; padding: 12px 14px;
            max-height: 280px; overflow-y: auto; font-family: var(--admin-mono); font-size: 12px; }
.log-line { padding: 4px 0; border-bottom: 1px dashed var(--log-line); white-space: pre-wrap; word-break: break-all;
            color: var(--log-text); animation: logIn var(--motion-duration-350ms) var(--motion-ease-standard); }
.log-line .lk { color: var(--accent); font-weight: 700; }
.log-line.fail { color: var(--fail-text); }
@keyframes logIn { from { opacity: 0; transform: translateX(-8px); } to { opacity: 1; transform: none; } }

/* 详情弹窗结构化排版 */
.detail-header { display: flex; align-items: center; gap: 10px; }
.detail-name { font-weight: 700; font-size: 15px; }
.detail-meta { display: flex; align-items: center; gap: 10px; margin-bottom: 14px; flex-wrap: wrap; }
.detail-chip { font-size: 12px; padding: 3px 12px; border-radius: 12px; background: var(--chip-bg);
               color: var(--muted); border: 1px solid var(--line); }
.d-line { padding: 9px 13px; margin-bottom: 7px; border-radius: 8px; font-size: 13px; line-height: 1.8;
          background: var(--d-line-bg); border-left: 3px solid var(--d-line-border); word-break: break-all;
          animation: logIn var(--motion-duration-350ms) var(--motion-ease-standard); }
.d-line :deep(.hl-key) { color: var(--muted); }
.d-line :deep(.hl-num) { color: var(--accent); font-weight: 700; }
.d-line :deep(.hl-good) { color: var(--success); font-weight: 700; }
.d-line :deep(.hl-bad) { color: var(--danger); font-weight: 700; }
.d-empty { color: var(--muted); font-size: 13px; padding: 16px; text-align: center; }

/* 弹窗标题/内容通用 */
.dialog-title { font-weight: 700; }
.dialog-sub { font-size: 12px; color: var(--muted); font-weight: 400; }
.dialog-desc { color: var(--muted); font-size: 13px; margin: 0 0 14px; }
.result-body { text-align: center; line-height: 2; }
.grade-center { margin: 0; }
.score-big { color: var(--accent); font-size: 18px; }
.result-sub { color: var(--muted); font-size: 13px; }
.result-reject { white-space: pre-wrap; text-align: left; }

/* 候选人信息 chips：自动换行 + 容器动态扩容，不溢出 */
.cand-info { display: flex; flex-wrap: wrap; gap: 7px; margin-top: 10px; }
.chip { background: var(--chip-bg); border: 1px solid var(--line); border-radius: 8px;
        padding: 4px 11px; font-size: 12px; color: var(--muted); line-height: 1.6;
        max-width: 100%; word-break: break-all; }
.chip-strong { color: var(--ink); font-weight: 600; }
.chip-accent { color: var(--accent); font-weight: 600; border-color: var(--accent-chip-line); background: var(--accent-chip-bg); }
.link-chip { text-decoration: none; cursor: pointer; }
.link-chip:hover { text-decoration: underline; }

::-webkit-scrollbar { width: 8px; height: 8px; }
::-webkit-scrollbar-thumb { background: var(--scroll); border-radius: 4px; }

/* ===== 移动端适配 ===== */
@media (max-width: 760px) {
  .form-grid { grid-template-columns: 1fr; }
}
@media (max-width: 900px) {
  .board { grid-template-columns: repeat(2, 1fr); }
  .eval-grid { grid-template-columns: 1fr; }
}
@media (max-width: 640px) {
  .hero { padding-bottom: 14px; }
  .hero h1 { font-size: 21px; letter-spacing: 1px; }
  .hero .sub { font-size: 10px; letter-spacing: 1px; }
  .agent-badge { font-size: 11px; }
  .panel { padding: 14px 13px; border-radius: 12px; margin-bottom: 13px; }
  .panel-title { font-size: 13px; margin-bottom: 12px; }
  /* 看板单列，卡片更紧凑 */
  .board { grid-template-columns: 1fr; gap: 9px; }
  .node-card { min-height: 0; padding: 11px 13px; }
  /* 表单单列、主按钮全宽 */
  .form-grid { grid-template-columns: 1fr; gap: 0; }
  .form-footer { flex-direction: column; align-items: stretch; gap: 8px; }
  .form-footer .form-tip { text-align: center; }
  .launch-btn { width: 100%; padding: 14px; }
  /* 信息确认改纵向堆叠 */
  .conflict-row { grid-template-columns: 1fr; gap: 7px; }
  .choice { padding: 10px; }
  /* 评估区图表压低 */
  .chart-box { height: 230px; }
  .metric { padding: 8px 12px; margin-right: 8px; }
  .metric .v { font-size: 19px; }
  /* 弹窗自适应（top 由点击位置动态计算，此处只限宽） */
  .resume-board :deep(.el-dialog) { width: 94% !important; max-width: none; }
  /* 结果横幅与徽章缩小 */
  .banner { padding: 14px; font-size: 13px; }
  .grade-badge { width: 46px; height: 46px; font-size: 22px; margin-right: 10px; }
  /* 日志终端 */
  .terminal { max-height: 220px; font-size: 11px; }
  /* 操作按钮全宽易点 */
  .action-btn { width: 100%; padding: 12px; }
  .btn-exam-open { width: auto; }
}
/* 平板 */
@media (min-width: 641px) and (max-width: 900px) {
  .board { grid-template-columns: repeat(2, 1fr); }
  .resume-board :deep(.el-dialog) { max-width: 560px; }
}
</style>
