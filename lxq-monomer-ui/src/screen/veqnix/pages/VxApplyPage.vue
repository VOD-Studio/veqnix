<template>
  <div class="vx-page vx-apply-page">
    <!-- ==================== 1. AppDone：投出去了 ==================== -->
    <template v-if="mode === 'done'">
      <VxTopBar mode="detail">
        <template #left>
          <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="关闭" @click="router.replace('/jobs')">
            <VxIcon name="x" :size="20" />
          </VxGlass>
        </template>
      </VxTopBar>

      <div class="vx-done-stage">
        <div class="vx-done-art">
          <VxGlassIcon name="job" :size="144" />
          <span class="vx-done-badge"><VxIcon name="check" :size="24" /></span>
        </div>

        <h1 class="vx-headline vx-done-title">投出去了</h1>
        <p class="vx-callout vx-done-sub">正在读你的简历，几分钟就有第一步结果</p>

        <div class="vx-card vx-done-card">
          <div class="vx-done-card-head">
            <VxGlassIcon name="progress" :size="40" />
            <div>
              <strong class="vx-row-title">{{ doneHeadline }}</strong>
              <div class="vx-caption">结果也会寄到你的邮箱</div>
            </div>
          </div>
          <button type="button" class="vx-btn-soft lg vx-tap" style="width: 100%;" @click="copyFlowLink">
            {{ copied ? '复制好了' : '复制进度链接' }}
          </button>
        </div>

        <button type="button" class="vx-btn-solid vx-done-cta vx-tap" @click="router.replace(`/flow/${flowId}`)">
          看进度
        </button>
      </div>
    </template>

    <!-- ==================== 2. 我的投递列表 + 手动编号查询 ==================== -->
    <template v-else-if="mode === 'list'">
      <VxTopBar mode="detail" title="投递进度" :edge-fade="edgeFade" />

      <div v-if="listLoading" class="vx-skel-col">
        <div v-for="i in 3" :key="i" class="vx-skel" style="height: 82px; border-radius: 22px;"></div>
      </div>

      <template v-else>
        <section v-if="myFlows.length" class="vx-flows-sec">
          <h2 class="vx-section-title">我的投递</h2>
          <div class="vx-flow-list">
            <button
              v-for="item in myFlows"
              :key="item.flowId"
              type="button"
              class="vx-card vx-flow-item vx-tap"
              @click="router.push(`/flow/${item.flowId}`)"
            >
              <VxGlassIcon name="progress" :size="40" />
              <div class="vx-fi-copy">
                <strong class="vx-row-title">{{ item.targetPosition || '投递记录' }}</strong>
                <span class="vx-caption">
                  {{ statusLabel(item.status) }}<template v-if="item.currentNode"> · {{ nodeLabel(item.currentNode) }}</template>
                </span>
              </div>
              <VxIcon name="chevron-right" :size="18" class="vx-sub-ic" />
            </button>
          </div>
        </section>

        <VxStateView
          v-else-if="!auth.isLoggedIn"
          icon="progress"
          :icon-size="136"
          title="登录后自动同步你的投递"
          desc="也可以在下面直接粘贴进度链接或编号查询"
        />

        <!-- 粘贴编号/链接查询 -->
        <section class="vx-lookup-sec">
          <h2 class="vx-section-title">按编号查进度</h2>
          <form class="vx-card vx-lookup-card" @submit.prevent="lookupFlow">
            <input
              v-model.trim="lookupInput"
              type="text"
              placeholder="粘贴进度链接或流程编号"
              class="vx-field"
            />
            <button type="submit" class="vx-btn-solid" style="width: 100%;" :disabled="!lookupInput">
              查一下
            </button>
          </form>
        </section>
      </template>
    </template>

    <!-- ==================== 3. AppCheck：信息核对 ==================== -->
    <template v-else-if="subView === 'check'">
      <VxTopBar mode="detail" :on-back="() => (subView = 'progress')" />

      <div class="vx-check-wrap">
        <h1 class="vx-check-title">
          有 {{ extractConflicts.length || 1 }} 处对不上，<br />以哪个为准？
        </h1>

        <div v-for="c in extractConflicts" :key="c.field" class="vx-conflict-group">
          <h2 class="vx-row-title vx-conflict-label">{{ c.label }}</h2>
          <div class="vx-conflict-grid">
            <button
              type="button"
              class="vx-choice-card vx-tap"
              :class="{ 'is-picked': choices[c.field] === 'form' }"
              @click="choices[c.field] = 'form'"
            >
              <div class="vx-choice-top">
                <span class="vx-caption">我填的</span>
                <VxIcon v-if="choices[c.field] === 'form'" name="circle-check" :size="20" class="vx-choice-ck" />
              </div>
              <strong class="vx-choice-val">{{ c.formValue || '—' }}</strong>
            </button>

            <button
              type="button"
              class="vx-choice-card vx-tap"
              :class="{ 'is-picked': choices[c.field] === 'extracted' }"
              @click="choices[c.field] = 'extracted'"
            >
              <div class="vx-choice-top">
                <span class="vx-caption">简历上写的</span>
                <VxIcon v-if="choices[c.field] === 'extracted'" name="circle-check" :size="20" class="vx-choice-ck" />
              </div>
              <strong class="vx-choice-val">{{ c.extractedValue || '—' }}</strong>
            </button>
          </div>
        </div>

        <div v-if="agreedFields.length" class="vx-card vx-agreed-card">
          <span class="vx-agreed-dot"><VxIcon name="check" :size="16" /></span>
          <div>
            <strong class="vx-row-title">另外 {{ agreedFields.length }} 项都一样</strong>
            <div class="vx-caption">{{ agreedFields.map((f) => f.label).join('、') }}</div>
          </div>
        </div>

        <button
          type="button"
          class="vx-btn-solid vx-check-submit vx-tap"
          :disabled="submittingCheck"
          @click="submitCheck"
        >
          {{ submittingCheck ? '正在确认…' : '确认，继续筛选' }}
        </button>
      </div>
    </template>

    <!-- ==================== 4. AppExam：在线笔试（自动存草稿） ==================== -->
    <template v-else-if="subView === 'exam'">
      <VxTopBar mode="detail" title="在线笔试" :on-back="() => (subView = 'progress')">
        <template #actions>
          <VxGlass tag="span" kind="thin" class="vx-top-icon-btn" :radius="22">
            <VxIcon name="clock" :size="20" />
          </VxGlass>
        </template>
      </VxTopBar>

      <div v-if="currentQuestion" class="vx-exam-wrap">
        <!-- 分段进度条 -->
        <div class="vx-exam-bars">
          <span
            v-for="(q, idx) in questions"
            :key="q.id || idx"
            class="vx-exam-seg"
            :class="{
              'is-cur': idx === examIndex,
              'is-done': idx !== examIndex && Boolean((examAnswers[q.id] || '').trim())
            }"
            @click="examIndex = idx"
          ></span>
        </div>

        <div class="vx-exam-kicker">
          第 {{ examIndex + 1 }} 题<template v-if="currentQuestion.category">，{{ currentQuestion.category }}</template>
        </div>
        <h1 class="vx-exam-prompt">{{ currentQuestion.question || currentQuestion.content || currentQuestion.title }}</h1>
        <p v-if="currentQuestion.hint" class="vx-callout vx-exam-hint">{{ currentQuestion.hint }}</p>

        <div class="vx-card vx-exam-card">
          <textarea
            v-model="examAnswers[currentQuestion.id]"
            rows="7"
            placeholder="写下你的想法，随时会自动保存"
            class="vx-exam-area"
            @input="scheduleDraftSave(currentQuestion.id)"
          />
          <div class="vx-exam-foot">
            <span class="vx-caption">写了 {{ (examAnswers[currentQuestion.id] || '').length }} 字</span>
            <span class="vx-caption">{{ draftStateText }}</span>
          </div>
        </div>

        <p class="vx-caption vx-exam-tip">可以来回改，{{ questions.length }} 题都答完再一起交</p>

        <div class="vx-exam-actions">
          <button
            type="button"
            class="vx-btn-soft lg vx-tap"
            :disabled="examIndex === 0"
            @click="examIndex -= 1"
          >
            上一题
          </button>
          <button
            v-if="examIndex < questions.length - 1"
            type="button"
            class="vx-btn-solid vx-tap"
            @click="examIndex += 1"
          >
            下一题
          </button>
          <button
            v-else
            type="button"
            class="vx-btn-solid vx-tap"
            :disabled="submittingExam"
            @click="submitExam"
          >
            {{ submittingExam ? '交卷中…' : '交卷' }}
          </button>
        </div>
      </div>
    </template>

    <!-- ==================== 5. AppApply：投递进度弧形仪 + 时间线 ==================== -->
    <template v-else>
      <VxTopBar mode="detail" title="投递进度" :edge-fade="edgeFade">
        <template #actions>
          <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="复制进度链接" @click="copyFlowLink">
            <VxIcon name="link" :size="20" />
          </VxGlass>
        </template>
      </VxTopBar>

      <div v-if="loading" class="vx-skel-col">
        <div class="vx-skel" style="height: 220px; border-radius: 30px;"></div>
        <div class="vx-skel" style="height: 140px; border-radius: 26px; margin-top: 18px;"></div>
      </div>

      <VxStateView
        v-else-if="loadError || !flow"
        icon="progress"
        :icon-size="140"
        title="没找到这份进度"
        :desc="loadError || '请检查链接是否完整'"
        primary-label="回投递列表"
        @primary="router.replace('/progress')"
      />

      <template v-else>
        <!-- 14 段马蹄弧形进度仪（AppApply 1:1 复刻） -->
        <div class="vx-gauge-box">
          <svg viewBox="0 0 260 210" class="vx-gauge-svg" aria-hidden="true">
            <path
              v-for="(seg, idx) in gaugeSegments"
              :key="idx"
              :d="seg.d"
              fill="none"
              stroke-width="11"
              stroke-linecap="round"
              :stroke="seg.color"
            />
          </svg>
          <div class="vx-gauge-center">
            <div class="vx-gauge-num">
              <strong>{{ passedCount }}</strong>
              <span>/ {{ FLOW_NODES.length }}</span>
            </div>
            <p class="vx-callout vx-gauge-sub">{{ gaugeSubtitle }}</p>
          </div>
        </div>

        <div class="vx-flow-title-block">
          <h1 class="vx-headline">{{ candidate?.targetPosition || '投递进度' }}</h1>
          <p class="vx-caption">{{ candidate?.name ? `${candidate.name}，` : '' }}{{ formatDate(flow.createdAt) }} 投递</p>
        </div>

        <!-- 主角任务卡（等待信息核对 / 在线笔试 / 终态） -->
        <div v-if="waitingFor === 'confirmExtract'" class="vx-card-hero vx-hitl-card">
          <div class="vx-hitl-head">
            <VxGlassIcon name="progress" :size="44" />
            <div>
              <strong class="vx-row-title">有 {{ extractConflicts.length || '' }} 处信息要核对</strong>
              <div class="vx-caption">确认后筛选会马上继续</div>
            </div>
          </div>
          <button type="button" class="vx-btn-solid" style="width: 100%;" @click="openCheck">去核对</button>
        </div>

        <div v-else-if="waitingFor === 'writtenExam' && questions.length" class="vx-card-hero vx-hitl-card">
          <div class="vx-hitl-head">
            <VxGlassIcon name="resume" :size="44" />
            <div>
              <strong class="vx-row-title">在线笔试，{{ questions.length }} 个话题</strong>
              <div class="vx-caption">题目按你的经历出，自动保存草稿</div>
            </div>
          </div>
          <button type="button" class="vx-btn-solid" style="width: 100%;" @click="openExam">开始作答</button>
        </div>

        <div v-else-if="isFinished" class="vx-card-hero vx-hitl-card">
          <div class="vx-hitl-head">
            <VxGlassIcon :name="flow.status === 'FINISHED_PASSED' ? 'star' : 'mail'" :size="44" />
            <div>
              <strong class="vx-row-title">{{ statusLabel(flow.status) }}</strong>
              <div class="vx-caption">{{ offer?.content || offer?.salary || '完整反馈已发到你的邮箱' }}</div>
            </div>
          </div>
        </div>

        <!-- 折叠节点时间线（AppApply 1:1 复刻） -->
        <div class="vx-tl-list">
          <div v-for="n in visibleNodes" :key="n.key" class="vx-tl-row">
            <span class="vx-tl-dot" :class="`is-${n.status.toLowerCase()}`">
              <VxIcon v-if="n.status === 'PASSED'" name="check" :size="14" />
              <VxIcon v-else-if="n.status === 'FAILED'" name="x" :size="14" />
            </span>
            <span class="vx-row-title vx-tl-name">{{ n.name }}</span>
            <span class="vx-caption">{{ nodeStatusLabel(n.status) }}</span>
          </div>

          <button
            v-if="hiddenCount > 0 && !timelineExpanded"
            type="button"
            class="vx-tl-expand vx-tap"
            @click="timelineExpanded = true"
          >
            中间 {{ hiddenCount }} 步，展开看
          </button>
        </div>
      </template>
    </template>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { confirmExtract, fetchFlowSnapshot, submitExamAnswers } from '@/screen/entities/flow/api'
import { FLOW_NODES, FLOW_STATUS_TEXT, HITL_CONFIRM_EXTRACT, HITL_WRITTEN_EXAM, NODE_STATUS_TEXT } from '@/screen/entities/flow/nodes'
import { useFlowStream } from '@/screen/features/flow-interact/useFlowStream'
import { fetchMyApplicationFlows, saveExamDraft } from '../api'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxStateView from '../components/VxStateView.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const mode = computed(() => {
  if (route.name === 'ApplySuccess') return 'done'
  if (route.name === 'ProgressQuery') return 'list'
  return 'flow'
})

const flowId = computed(() => String(route.params.flowId || ''))
const copied = ref(false)
const listLoading = ref(false)
const myFlows = ref([])
const lookupInput = ref('')

const loading = ref(false)
const loadError = ref('')
const flow = ref(null)
const candidate = ref(null)
const questions = ref([])
const offer = ref(null)
const extractConflicts = ref([])
const nodeStates = ref({})
const timelineExpanded = ref(false)

const subView = ref('progress') // progress | check | exam
const choices = reactive({ name: 'form', phone: 'form', email: 'form' })
const submittingCheck = ref(false)

const examIndex = ref(0)
const examAnswers = reactive({})
const draftStatus = ref('idle') // idle | saving | saved
const submittingExam = ref(false)
let draftTimer = null

const doneHeadline = computed(() => [route.query.position, route.query.company].filter(Boolean).join('，') || '简历投递已收到')

const FIELD_DEFS = [
  { key: 'name', label: '姓名' },
  { key: 'phone', label: '手机号' },
  { key: 'email', label: '邮箱' }
]
const agreedFields = computed(() => {
  const keys = new Set(extractConflicts.value.map((c) => c.field))
  return FIELD_DEFS.filter((f) => !keys.has(f.key))
})

const timelineNodes = computed(() =>
  FLOW_NODES.map((def) => ({
    ...def,
    status: nodeStates.value[def.key]?.status || 'PENDING'
  }))
)

const passedCount = computed(() => timelineNodes.value.filter((n) => n.status === 'PASSED').length)
const isFinished = computed(() => ['FINISHED_PASSED', 'FINISHED_REJECTED', 'FAILED'].includes(flow.value?.status))

const waitingFor = computed(() => {
  if (flow.value?.status !== 'WAITING_HUMAN') return ''
  if ([HITL_CONFIRM_EXTRACT, HITL_WRITTEN_EXAM].includes(flow.value?.currentNode)) return flow.value.currentNode
  const found = FLOW_NODES.find((d) => d.hitl && nodeStates.value[d.key]?.status === 'WAITING_HUMAN')
  return found?.key || ''
})

const gaugeSubtitle = computed(() => {
  if (waitingFor.value) return '过了大半，轮到你了'
  if (flow.value?.status === 'FINISHED_PASSED') return '已通过全部筛选'
  if (flow.value?.status === 'FINISHED_REJECTED') return '本次流程已结束'
  return '正在推进下一步'
})

// 14 段圆弧计算（从 150° 到 390°）
const gaugeSegments = computed(() => {
  const total = FLOW_NODES.length
  const cx = 130
  const cy = 132
  const r = 104
  const startDeg = 148
  const sweepDeg = 244
  const gapDeg = 5.5
  const segDeg = (sweepDeg - gapDeg * (total - 1)) / total
  const rad = (d) => (d * Math.PI) / 180

  return timelineNodes.value.map((n, i) => {
    const a1 = startDeg + i * (segDeg + gapDeg)
    const a2 = a1 + segDeg
    const x1 = cx + r * Math.cos(rad(a1))
    const y1 = cy + r * Math.sin(rad(a1))
    const x2 = cx + r * Math.cos(rad(a2))
    const y2 = cy + r * Math.sin(rad(a2))
    let color = 'var(--fill)'
    if (n.status === 'PASSED') color = 'var(--brand)'
    else if (n.status === 'WAITING_HUMAN' || n.status === 'RUNNING') color = 'var(--warm)'
    else if (n.status === 'FAILED') color = 'var(--err)'
    return { d: `M ${x1.toFixed(1)} ${y1.toFixed(1)} A ${r} ${r} 0 0 1 ${x2.toFixed(1)} ${y2.toFixed(1)}`, color }
  })
})

const visibleNodes = computed(() => {
  if (timelineExpanded.value || timelineNodes.value.length <= 5) return timelineNodes.value
  const activeIdx = timelineNodes.value.findIndex((n) => n.status === 'WAITING_HUMAN' || n.status === 'RUNNING')
  const tail = activeIdx >= 2 ? timelineNodes.value[activeIdx] : timelineNodes.value[passedCount.value] || timelineNodes.value[2]
  return [timelineNodes.value[0], timelineNodes.value[1], tail].filter(Boolean)
})
const hiddenCount = computed(() => Math.max(0, timelineNodes.value.length - visibleNodes.value.length))

const currentQuestion = computed(() => questions.value[examIndex.value] || null)
const draftStateText = computed(() => {
  if (draftStatus.value === 'saving') return '正在保存…'
  if (draftStatus.value === 'saved') return '已自动保存'
  return '自动保存草稿'
})

function statusLabel(s) { return FLOW_STATUS_TEXT[s] || s || '进行中' }
function nodeLabel(k) { return FLOW_NODES.find((n) => n.key === k)?.name || k }
function nodeStatusLabel(s) { return NODE_STATUS_TEXT[s] || s }
function formatDate(val) {
  if (!val) return ''
  const d = new Date(val)
  if (Number.isNaN(d.getTime())) return ''
  return `${d.getMonth() + 1} 月 ${d.getDate()} 日`
}

async function copyFlowLink() {
  const url = `${window.location.origin}/flow/${flowId.value}`
  try {
    await navigator.clipboard.writeText(url)
    copied.value = true
    setTimeout(() => { copied.value = false }, 2000)
  } catch {
    feedback.info(url)
  }
}

function lookupFlow() {
  const raw = lookupInput.value.trim()
  if (!raw) return
  const m = raw.match(/\/flow\/([a-zA-Z0-9_-]+)/)
  const id = m ? m[1] : raw
  router.push(`/flow/${encodeURIComponent(id)}`)
}

function openCheck() {
  Object.keys(choices).forEach((k) => { choices[k] = 'form' })
  subView.value = 'check'
}

function openExam() {
  questions.value.forEach((q) => {
    if (examAnswers[q.id] == null) examAnswers[q.id] = q.answer || ''
  })
  examIndex.value = 0
  subView.value = 'exam'
}

function scheduleDraftSave(qid) {
  draftStatus.value = 'saving'
  if (draftTimer) clearTimeout(draftTimer)
  draftTimer = setTimeout(async () => {
    try {
      await saveExamDraft(flowId.value, [{ questionId: qid, answer: examAnswers[qid] || '' }])
      draftStatus.value = 'saved'
    } catch {
      draftStatus.value = 'idle'
    }
  }, 800)
}

async function submitCheck() {
  submittingCheck.value = true
  try {
    const pick = (key) => {
      const c = extractConflicts.value.find((x) => x.field === key)
      if (!c) return candidate.value?.[key] || ''
      return choices[key] === 'extracted' ? c.extractedValue : c.formValue
    }
    await confirmExtract(flowId.value, { name: pick('name'), phone: pick('phone'), email: pick('email') })
    feedback.success('已确认，继续筛选')
    subView.value = 'progress'
    await refreshFlow()
  } catch (err) {
    feedback.error(err?.message || '确认失败')
  } finally {
    submittingCheck.value = false
  }
}

async function submitExam() {
  const missing = questions.value.findIndex((q) => !(examAnswers[q.id] || '').trim())
  if (missing >= 0) {
    examIndex.value = missing
    feedback.warning(`第 ${missing + 1} 题还没写`)
    return
  }
  submittingExam.value = true
  try {
    const answers = questions.value.map((q) => ({ questionId: q.id, answer: (examAnswers[q.id] || '').trim() }))
    await submitExamAnswers(flowId.value, { answers })
    feedback.success('已交卷，正在评估')
    subView.value = 'progress'
    await refreshFlow()
  } catch (err) {
    feedback.error(err?.message || '交卷失败')
  } finally {
    submittingExam.value = false
  }
}

async function refreshFlow() {
  const snap = await fetchFlowSnapshot(flowId.value)
  flow.value = snap.flow
  candidate.value = snap.candidate
  questions.value = snap.questions || []
  offer.value = snap.offer
  extractConflicts.value = snap.extractConflicts || []
  const states = {}
  ;(snap.nodes || []).forEach((n) => { states[n.nodeKey] = { status: n.status, durationMs: n.durationMs } })
  nodeStates.value = states
}

const stream = useFlowStream({
  onNode: (ev) => {
    nodeStates.value = { ...nodeStates.value, [ev.nodeKey]: { status: ev.status, durationMs: ev.durationMs } }
  },
  onFlow: () => refreshFlow()
})

async function init() {
  if (mode.value === 'done') return
  if (mode.value === 'list') {
    if (!auth.isLoggedIn) return
    listLoading.value = true
    try {
      const res = await fetchMyApplicationFlows()
      myFlows.value = Array.isArray(res) ? res : []
    } catch {
      myFlows.value = []
    } finally {
      listLoading.value = false
    }
    return
  }
  loading.value = true
  loadError.value = ''
  try {
    await refreshFlow()
    if (route.query.step === 'check' && waitingFor.value === 'confirmExtract') openCheck()
    else if (route.query.step === 'exam' && waitingFor.value === 'writtenExam') openExam()
    if (!isFinished.value) stream.connect(flowId.value)
  } catch {
    loadError.value = '流程编号无效或已过期'
  } finally {
    loading.value = false
  }
}

onMounted(init)
watch(() => [mode.value, flowId.value], () => {
  subView.value = 'progress'
  init()
})
onBeforeUnmount(() => {
  if (draftTimer) clearTimeout(draftTimer)
})
</script>

<style scoped>
.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-skel-col {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

/* AppDone */
.vx-done-stage {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  padding-top: 24px;
}

.vx-done-art {
  position: relative;
  display: inline-flex;
  margin-bottom: 18px;
}

.vx-done-badge {
  position: absolute;
  top: -8px;
  right: -10px;
  width: 52px;
  height: 52px;
  border-radius: 50%;
  background: var(--brand);
  color: var(--onbrand);
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 12px 24px color-mix(in srgb, var(--brand) 36%, transparent);
}

.vx-done-title { margin: 0 0 8px; }
.vx-done-sub { margin: 0 0 28px; color: var(--sub); }

.vx-done-card {
  width: 100%;
  padding: 20px;
  text-align: left;
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.vx-done-card-head {
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-done-cta {
  width: 100%;
  margin-top: 24px;
}

/* List & Lookup */
.vx-flows-sec, .vx-lookup-sec {
  margin-bottom: 24px;
}

.vx-flow-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-flow-item {
  width: 100%;
  padding: 16px;
  display: flex;
  align-items: center;
  gap: 14px;
  text-align: left;
}

.vx-fi-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.vx-sub-ic { color: var(--sub); flex: none; }

.vx-lookup-card {
  padding: 18px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

/* AppApply 14 段弧形进度 */
.vx-gauge-box {
  position: relative;
  width: 260px;
  height: 206px;
  margin: 0 auto 6px;
}

.vx-gauge-svg {
  width: 100%;
  height: 100%;
  display: block;
}

.vx-gauge-center {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  padding-top: 28px;
}

.vx-gauge-num {
  display: flex;
  align-items: baseline;
  gap: 4px;
  font-variant-numeric: tabular-nums;
}

.vx-gauge-num strong {
  font-size: 56px;
  line-height: 58px;
  font-weight: 800;
  letter-spacing: -0.04em;
  color: var(--ink);
}

.vx-gauge-num span {
  font-size: 20px;
  font-weight: 600;
  color: var(--sub);
}

.vx-gauge-sub {
  margin: 6px 0 0;
  color: var(--ink);
}

.vx-flow-title-block {
  text-align: center;
  margin-bottom: 20px;
}

.vx-flow-title-block h1 { margin: 0 0 4px; }
.vx-flow-title-block p { margin: 0; }

.vx-hitl-card {
  padding: 20px;
  display: flex;
  flex-direction: column;
  gap: 16px;
  margin-bottom: 24px;
}

.vx-hitl-head {
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-tl-list {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.vx-tl-row {
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-tl-dot {
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: var(--fill);
  color: var(--sub);
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
}

.vx-tl-dot.is-passed {
  background: var(--own);
  color: var(--on);
}

.vx-tl-dot.is-waiting_human, .vx-tl-dot.is-running {
  background: color-mix(in srgb, var(--warm) 20%, transparent);
  color: var(--warm);
}

.vx-tl-dot.is-failed {
  background: color-mix(in srgb, var(--err) 18%, transparent);
  color: var(--err);
}

.vx-tl-name { flex: 1; }

.vx-tl-expand {
  align-self: flex-start;
  margin-left: 40px;
  font-size: 14px;
  font-weight: 600;
  color: var(--on);
  padding: 4px 0;
}

/* AppCheck 信息核对 */
.vx-check-wrap {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.vx-check-title {
  margin: 4px 0 0;
  font-size: 30px;
  line-height: 38px;
  font-weight: 800;
  letter-spacing: -0.03em;
  color: var(--ink);
}

.vx-conflict-label {
  margin: 0 0 10px;
}

.vx-conflict-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.vx-choice-card {
  padding: 16px;
  border-radius: 24px;
  background: var(--card);
  text-align: left;
  min-height: 108px;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  box-shadow: var(--vx-shadow-card);
  transition: background 0.18s ease;
}

.vx-choice-card.is-picked {
  background: var(--own);
}

.vx-choice-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.vx-choice-ck { color: var(--on); }

.vx-choice-val {
  font-size: 19px;
  line-height: 25px;
  font-weight: 700;
  color: var(--ink);
  word-break: break-all;
}

.vx-agreed-card {
  padding: 16px 18px;
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-agreed-dot {
  width: 30px;
  height: 30px;
  border-radius: 50%;
  background: var(--own);
  color: var(--on);
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-check-submit {
  width: 100%;
  margin-top: 8px;
}

/* AppExam 在线笔试 */
.vx-exam-wrap {
  display: flex;
  flex-direction: column;
}

.vx-exam-bars {
  display: flex;
  gap: 6px;
  margin-bottom: 22px;
}

.vx-exam-seg {
  flex: 1;
  height: 5px;
  border-radius: 3px;
  background: var(--fill);
  cursor: pointer;
}

.vx-exam-seg.is-done { background: var(--brand); }
.vx-exam-seg.is-cur { background: var(--warm); }

.vx-exam-kicker {
  font-size: 14px;
  font-weight: 600;
  color: var(--on);
  margin-bottom: 8px;
}

.vx-exam-prompt {
  margin: 0 0 10px;
  font-size: 25px;
  line-height: 34px;
  font-weight: 800;
  letter-spacing: -0.02em;
  color: var(--ink);
}

.vx-exam-hint {
  margin: 0 0 20px;
  color: var(--sub);
}

.vx-exam-card {
  padding: 18px;
  margin-top: 10px;
}

.vx-exam-area {
  width: 100%;
  min-height: 200px;
  font-size: 16px;
  line-height: 26px;
  color: var(--ink);
  resize: none;
}

.vx-exam-foot {
  display: flex;
  justify-content: space-between;
  margin-top: 12px;
  font-variant-numeric: tabular-nums;
}

.vx-exam-tip {
  text-align: center;
  margin: 16px 0 24px;
}

.vx-exam-actions {
  display: grid;
  grid-template-columns: 1fr 1.6fr;
  gap: 12px;
}
</style>
