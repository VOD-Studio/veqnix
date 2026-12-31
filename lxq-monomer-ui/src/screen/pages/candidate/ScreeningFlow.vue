<template>
  <div class="page-container screening-flow">
    <SkeletonBlock v-if="loading" height="400px" />

    <EmptyState
      v-else-if="loadError"
      title="未找到该筛选流程"
      :description="loadError"
    >
      <template #action>
        <AppButton @click="router.push('/progress')">重新查询</AppButton>
      </template>
    </EmptyState>

    <template v-else-if="flow">
      <!-- 旅程刊头 -->
      <div class="screening-flow__overview">
      <YunduArt v-if="yundu" class="yd-page-art" scene="river" />
        <div class="screening-flow__overview-top">
          <div>
            <router-link to="/progress" class="screening-flow__back">
              <AppIcon name="arrow-left" :size="15" /> 查询投递进度
            </router-link>
            <h1 class="screening-flow__title"><AppAvatar v-if="yundu && candidate" :name="candidate.name" :src="candidate.avatarUrl || candidate.avatar || ''" :size="38" />{{ candidate?.name ? `${candidate.name}的投递进度` : '投递进度' }}</h1>
            <p v-if="candidate?.targetPosition" class="screening-flow__meta">{{ candidate.targetPosition }}</p>
          </div>
          <span class="screening-flow__status" :class="statusClass" aria-live="polite">
            <i aria-hidden="true"></i>
            {{ flowStatusText }}
          </span>
        </div>
        <div class="screening-flow__progress">
          <div class="screening-flow__progress-track">
            <div
              class="screening-flow__progress-bar"
              :class="{ 'is-done': isFinished && flow.status === 'FINISHED_PASSED', 'is-running': flow.status === 'RUNNING' }"
              :style="{ width: progressPercent + '%' }"
            ></div>
          </div>
          <p class="screening-flow__progress-text">已走过 {{ passedCount }} 个阶段，共 {{ FLOW_NODES.length }} 个流程节点</p>
        </div>
      </div>

      <!-- HITL 交互区：信息确认 / 在线笔试（均为弹框自动弹出，卡片提供重新打开入口） -->
      <div v-if="waitingFor === 'backgroundCheck'" class="screening-flow__hitl screening-flow__waiting">
        <h3>等待人工复核</h3><p>资料已进入招聘方核验环节，无需重复提交。</p>
      </div>
      <div v-else-if="waitingFor === 'confirmExtract' && candidate?.extractStatus === 'FAILED'" class="screening-flow__hitl screening-flow__waiting">
        <h3>简历信息不完整</h3><p>请核对年龄、学历、学习形式、工作年限和技能栈。保存后返回并刷新进度。无法编辑时请联系招聘方补录。</p>
        <div class="screening-flow__waiting-actions">
          <router-link to="/my-resumes">完善我的简历</router-link>
          <AppButton :loading="refreshing" @click="onRefreshClick">刷新状态</AppButton>
        </div>
      </div>
      <div v-else-if="waitingFor === 'confirmExtract'" class="screening-flow__hitl screening-flow__waiting">
        <h3><i class="fa-solid fa-hand-pointer" aria-hidden="true"></i> 请确认你的信息</h3>
        <p>AI 识别的联系方式与你填写的不完全一致，需要在弹窗中逐项确认后流程才能继续。</p>
        <div class="screening-flow__waiting-actions">
          <AppButton @click="confirmOpen = true">去确认信息</AppButton>
        </div>
      </div>
      <div v-else-if="waitingFor === 'writtenExam' && questions.length" class="screening-flow__hitl screening-flow__waiting">
        <h3><i class="fa-solid fa-pen-to-square" aria-hidden="true"></i> 个性化题目已就绪</h3>
        <p>共 {{ questions.length }} 个话题，由 AI 结合你的经历生成。在弹窗中一次性作答提交后，流程将继续。</p>
        <div class="screening-flow__waiting-actions">
          <AppButton @click="examOpen = true">开始作答</AppButton>
        </div>
      </div>

      <!-- 等待你操作但暂无在线组件（未知 HITL 节点 / 笔试题未就绪）：给出明确入口而不是空白 -->
      <div v-else-if="waitingFor" class="screening-flow__hitl screening-flow__waiting">
        <h3><i class="fa-solid fa-hand-pointer" aria-hidden="true"></i> 这一步需要你来操作</h3>
        <p v-if="waitingFor === 'writtenExam'">
          笔试题目正在准备中，稍候点击「刷新状态」开始作答；长时间未出现请联系招聘人员确认流程。
        </p>
        <p v-else>
          当前流程停在「{{ currentNodeTitle }}」，需要你配合完成后才能继续。
          若下方没有出现操作卡片，请点击「刷新状态」获取；仍无入口时用「复制本页链接」联系招聘人员协助处理。
        </p>
        <div class="screening-flow__waiting-actions">
          <AppButton :loading="refreshing" @click="onRefreshClick">{{ refreshing ? '正在刷新…' : '刷新状态' }}</AppButton>
          <AppButton type="plain" @click="copyPageLink">{{ linkCopied ? '已复制' : '复制本页链接' }}</AppButton>
        </div>
      </div>

      <!-- 终态结果 -->
      <div v-else-if="isFinished" class="screening-flow__result" :class="resultClass">
        <span class="screening-flow__result-icon" :class="resultClass" aria-hidden="true">
          <AppIcon :name="resultIcon" :size="28" :stroke-width="2.2" />
        </span>
        <h2 class="screening-flow__result-title">{{ resultTitle }}</h2>
        <p class="screening-flow__result-desc">{{ resultDesc }}</p>
        <div v-if="offer" class="screening-flow__offer">
          <p class="screening-flow__offer-title">Offer 信息</p>
          <p class="screening-flow__offer-text">{{ offerText }}</p>
        </div>
      </div>

      <!-- 节点时间线 -->
      <section class="screening-flow__timeline" aria-labelledby="flow-timeline-title">
        <h2 id="flow-timeline-title">筛选时间线</h2>
        <FlowTimeline :nodes="timelineNodes" />
      </section>

      <!-- HITL 弹框（Teleport 到 body，不参与上方 v-if 链；进入等待态自动弹出） -->
      <ExtractConfirm
        v-model:open="confirmOpen"
        :flow-id="flowId"
        :candidate="candidate"
        :conflicts="extractConflicts"
        @confirmed="onHitlDone"
      />
      <WrittenExam
        v-model:open="examOpen"
        :flow-id="flowId"
        :questions="questions"
        @submitted="onHitlDone"
      />
    </template>
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'

const yundu = useYundu()

import feedback from '@/utils/feedback'
import { copyText } from '@/utils/clipboard'
import { computed, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { fetchFlowSnapshot } from '@/screen/entities/flow/api'
import {
  FLOW_NODES,
  FLOW_STATUS_TEXT,
  HITL_CONFIRM_EXTRACT,
  HITL_WRITTEN_EXAM
} from '@/screen/entities/flow/nodes'
import { useFlowStream } from '@/screen/features/flow-interact/useFlowStream'
import ExtractConfirm from '@/screen/features/flow-interact/ExtractConfirm.vue'
import WrittenExam from '@/screen/features/flow-interact/WrittenExam.vue'
import FlowTimeline from '@/screen/widgets/FlowTimeline.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import EmptyState from '@/screen/shared/ui/EmptyState.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'

const route = useRoute()
const router = useRouter()
const flowId = route.params.flowId

const loading = ref(true)
const loadError = ref('')
const flow = ref(null)
const candidate = ref(null)
const questions = ref([])
const offer = ref(null)
// 信息确认冲突项（姓名/手机/邮箱的 填写值 vs 识别值），供确认弹框逐项选择
const extractConflicts = ref([])
// 信息确认弹框开关（等待确认时自动弹出）
const confirmOpen = ref(false)
// 笔试作答弹框开关（题目就绪后自动弹出）
const examOpen = ref(false)
// nodeKey → { status, durationMs }
const nodeStates = ref({})

const TERMINAL_STATUS = ['FINISHED_PASSED', 'FINISHED_REJECTED', 'FAILED']

// 骨架节点合并快照状态（offer/reject 是终态分支，未走到的保持等待态）
const timelineNodes = computed(() =>
  FLOW_NODES.map((def) => ({
    ...def,
    status: nodeStates.value[def.key]?.status || 'PENDING',
    durationMs: nodeStates.value[def.key]?.durationMs
  }))
)

const passedCount = computed(() =>
  Object.values(nodeStates.value).filter((n) => n.status === 'PASSED').length
)
const progressPercent = computed(() =>
  Math.round((passedCount.value / FLOW_NODES.length) * 100)
)

const flowStatusText = computed(() => FLOW_STATUS_TEXT[flow.value?.status] || flow.value?.status || '')

const linkCopied = ref(false)
let linkCopiedTimer = null
const waitingFor = computed(() => {
  if (flow.value?.status !== 'WAITING_HUMAN') return ''
  // 优先后端写入的 currentNode；为空（存量数据未写）时从节点记录里找 WAITING_HUMAN 的 HITL 节点兜底
  if ([HITL_CONFIRM_EXTRACT, HITL_WRITTEN_EXAM, 'backgroundCheck'].includes(flow.value?.currentNode)) {
    return flow.value.currentNode
  }
  const hitlWaiting = FLOW_NODES.find(
    (def) => def.hitl && nodeStates.value[def.key]?.status === 'WAITING_HUMAN'
  )
  return hitlWaiting?.key || 'other'
})
// 兜底卡展示用：优先取 waitingFor 推得的节点，其次后端 currentNode，最后才是「当前步骤」
const currentNodeTitle = computed(() => {
  const key = waitingFor.value && waitingFor.value !== 'other' ? waitingFor.value : flow.value?.currentNode
  return FLOW_NODES.find((n) => n.key === key)?.name || '当前步骤'
})
async function copyPageLink() {
  const link = `${window.location.origin}/flow/${flowId}`
  linkCopied.value = await copyText(link)
  if (!linkCopied.value) return feedback.error('复制失败，请从地址栏复制本页链接')
  feedback.success('进度链接已复制')
  clearTimeout(linkCopiedTimer)
  linkCopiedTimer = setTimeout(() => { linkCopied.value = false }, 2000)
}

const isFinished = computed(() => TERMINAL_STATUS.includes(flow.value?.status))
const isPassed = computed(() => flow.value?.status === 'FINISHED_PASSED')

const statusClass = computed(() => ({
  'is-running': flow.value?.status === 'RUNNING',
  'is-waiting': flow.value?.status === 'WAITING_HUMAN',
  'is-passed': isPassed.value,
  'is-rejected': flow.value?.status === 'FINISHED_REJECTED',
  'is-failed': flow.value?.status === 'FAILED'
}))

const resultClass = computed(() => (isPassed.value ? 'is-passed' : 'is-rejected'))
const resultIcon = computed(() =>
  isPassed.value ? 'check' : flow.value?.status === 'FAILED' ? 'info' : 'close'
)
const resultTitle = computed(() => {
  if (isPassed.value) return '恭喜！你已通过筛选'
  if (flow.value?.status === 'FAILED') return '流程出现异常'
  return '很遗憾，这次未能通过'
})
const resultDesc = computed(() => {
  if (isPassed.value) return offer.value?.emailSent ? '录用通知已发送，请查收邮件。' : '录用通知尚未发出，请联系招聘方确认。'
  if (flow.value?.status === 'FAILED') return '筛选流程出现异常，请联系招聘方人工复核。'
  return '感谢你的投递与参与，每一次尝试都是积累，祝下次顺利！'
})
const offerText = computed(() => {
  const o = offer.value
  if (!o) return ''
  return o.content || o.salary || JSON.stringify(o)
})

async function refresh() {
  const snapshot = await fetchFlowSnapshot(flowId)
  flow.value = snapshot.flow
  candidate.value = snapshot.candidate
  questions.value = snapshot.questions || []
  offer.value = snapshot.offer
  extractConflicts.value = snapshot.extractConflicts || []
  const states = {}
  ;(snapshot.nodes || []).forEach((n) => {
    states[n.nodeKey] = { status: n.status, durationMs: n.durationMs }
  })
  nodeStates.value = states
}

// HITL 提交完成：刷新快照，流程继续，SSE 会接管后续节点更新
async function onHitlDone() {
  confirmOpen.value = false
  examOpen.value = false
  await refresh()
}

// 进入 HITL 等待态时自动弹出对应操作框（首屏加载与 SSE 推送触发都覆盖；
// 笔试需等题目就绪——watch 同时盯 questions，题目晚到也能补弹）
watch([waitingFor, () => questions.value.length], ([w, qLen]) => {
  if (w === 'confirmExtract' && candidate.value?.extractStatus !== 'FAILED') confirmOpen.value = true
  if (w === 'writtenExam' && qLen > 0) examOpen.value = true
})

// 手动刷新：带 loading 反馈；失败静默（首屏错误已有 EmptyState 兜底，这里不改变现状）
const refreshing = ref(false)
async function onRefreshClick() {
  if (refreshing.value) return
  refreshing.value = true
  try {
    await refresh()
  } catch {
    /* 保持现状 */
  } finally {
    refreshing.value = false
  }
}

const stream = useFlowStream({
  onNode: (event) => {
    nodeStates.value = {
      ...nodeStates.value,
      [event.nodeKey]: { status: event.status, durationMs: event.durationMs }
    }
  },
  onFlow: async () => {
    // 流程级状态变化（等待人工/通过/淘汰/异常）时拉全量快照，拿到 questions/offer 等
    await refresh()
  }
})

onMounted(async () => {
  try {
    await refresh()
  } catch (e) {
    loadError.value = '链接无效或流程不存在。请检查进度链接是否完整。'
    return
  } finally {
    loading.value = false
  }

  // 终态无需订阅 SSE
  if (isFinished.value) return
  stream.connect(flowId)
})
</script>

<style scoped>
.screening-flow.page-container {
  max-width: 800px;
  padding-block: clamp(30px, 7vw, 68px) 70px;
}

/* 旅程刊头 */
.screening-flow__overview {
  padding-bottom: 26px;
  border-bottom: 1px solid var(--portal-border);
  margin-bottom: 31px;
}

.screening-flow__overview-top {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: var(--screen-space-md);
}

.screening-flow__back {
  display: inline-flex;
  min-height: 38px;
  align-items: center;
  gap: 7px;
  color: var(--portal-muted);
  font-size: 14px;
}

.screening-flow__title {
  margin-top: 9px;
  color: var(--portal-text);
  font-family: var(--portal-serif);
  font-size: clamp(31px, 6vw, 48px);
  font-weight: 600;
  line-height: 1.25;
  overflow-wrap: anywhere;
}

.screening-flow__meta {
  margin-top: var(--screen-space-xs);
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-sm);
}

.screening-flow__status {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  flex-shrink: 0;
  padding: 5px 12px;
  color: var(--screen-text-regular);
  background: var(--portal-soft);
  border-radius: 999px;
  font-size: 13px;
  font-weight: 500;
}

.screening-flow__status i {
  width: 7px;
  height: 7px;
  background: var(--screen-text-secondary);
  border-radius: 50%;
}

.screening-flow__status.is-running {
  color: var(--screen-color-primary);
}

.screening-flow__status.is-running i { background: var(--screen-color-primary); }

.screening-flow__status.is-waiting {
  color: var(--screen-color-warning);
}

.screening-flow__status.is-waiting i { background: var(--screen-color-warning); }

.screening-flow__status.is-passed {
  color: var(--screen-color-success);
}

.screening-flow__status.is-passed i { background: var(--screen-color-success); }

.screening-flow__status.is-rejected,
.screening-flow__status.is-failed {
  color: var(--screen-color-danger);
}

.screening-flow__status.is-rejected i,
.screening-flow__status.is-failed i { background: var(--screen-color-danger); }

/* 进度条 */
.screening-flow__progress {
  margin-top: var(--screen-space-lg);
}

.screening-flow__progress-track {
  height: 5px;
  border-radius: 3px;
  background: var(--screen-bg-soft);
  overflow: hidden;
}

.screening-flow__progress-bar {
  height: 100%;
  border-radius: 3px;
  background: var(--portal-accent);
  transition: width var(--screen-transition-normal);
}

.screening-flow__progress-bar.is-done {
  background: var(--screen-color-success);
}

.screening-flow__progress-text {
  margin-top: 8px;
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-xs);
}

.screening-flow__hitl {
  margin-bottom: 28px;
}

/* 终态结果卡 */
.screening-flow__result {
  margin-bottom: var(--screen-space-lg);
  padding: var(--screen-space-xl) var(--screen-space-lg);
  border-radius: var(--screen-radius-lg);
  background: var(--screen-bg-card);
  border: 1px solid var(--screen-border-color-light);
  text-align: center;
}

.screening-flow__result-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 64px;
  height: 64px;
  border-radius: 50%;
}

.screening-flow__result-icon.is-passed {
  background: var(--screen-color-success-soft);
  color: var(--screen-color-success);
}

.screening-flow__result-icon.is-rejected {
  background: var(--screen-bg-soft);
  color: var(--screen-text-secondary);
}

.screening-flow__result-title {
  margin-top: var(--screen-space-md);
  font-size: var(--screen-font-lg);
}

.screening-flow__result-desc {
  margin-top: var(--screen-space-sm);
  color: var(--screen-text-regular);
  line-height: 1.8;
}

.screening-flow__offer {
  margin-top: var(--screen-space-lg);
  padding: var(--screen-space-md);
  background: var(--screen-bg-soft);
  border-radius: var(--screen-radius-md);
  text-align: left;
}

.screening-flow__offer-title {
  font-weight: 600;
  margin-bottom: var(--screen-space-xs);
}

.screening-flow__offer-text {
  color: var(--screen-text-regular);
  font-size: var(--screen-font-sm);
  white-space: pre-line;
}

.screening-flow__timeline {
  margin-block: 34px;
}

.screening-flow__timeline h2 {
  margin-bottom: 18px;
  font-family: var(--portal-serif);
  font-size: 22px;
  font-weight: 600;
}

@media (max-width: 520px) {
  .screening-flow__overview-top {
    align-items: flex-start;
    flex-direction: column;
  }
}

/* 等待你操作的兜底入口卡：时间线说"等待操作"时永远有可点的入口 */
.screening-flow__waiting {
  display: flex; flex-direction: column; gap: 10px;
  border: 1px solid var(--portal-border); border-radius: 12px; padding: 18px 20px;
  background: var(--portal-surface);
}
.screening-flow__waiting h3 { display: flex; align-items: center; gap: 8px; font-size: 16px; margin: 0; }
.screening-flow__waiting p { margin: 0; color: var(--screen-text-secondary, #737373); font-size: 13px; line-height: 1.7; }
.screening-flow__waiting-actions { display: flex; flex-wrap: wrap; gap: 10px; margin-top: 4px; }

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .screening-flow__overview {
  background-image: var(--portal-ink-wash, none);
  border-bottom: 3px double var(--portal-border);
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .screening-flow__waiting {
  background-image: var(--portal-paper-texture, none);
  border-inline-start: 2px solid var(--portal-accent);
  border-radius: 3px;
}

html[data-portal-theme='tech'] .screening-flow__title,
html[data-portal-theme='tech'] .screening-flow__timeline h2 {
  font-family: var(--portal-sans);
}
html[data-portal-theme='tech'] .screening-flow__progress-track {
  background: var(--portal-surface);
  box-shadow: inset 0 0 0 1px var(--portal-border);
}
html[data-portal-theme='tech'] .screening-flow__waiting {
  border-inline-start-color: var(--portal-accent);
  border-radius: 7px;
}

@media (prefers-reduced-motion: reduce) {
  .screening-flow__progress-bar { transition: none; }
}

@media (prefers-reduced-motion: no-preference) {
  .screening-flow__title,
  .screening-flow__meta {
    animation: flow-summary-arrive 570ms var(--portal-motion-ease, ease-out) backwards;
  }
  .screening-flow__progress-bar {
    position: relative;
    overflow: hidden;
    transform-origin: left;
    animation: flow-progress-fill 720ms var(--portal-motion-ease, ease-out) 130ms backwards;
  }
  .screening-flow__progress-bar.is-running::after {
    position: absolute;
    inset: 0;
    background: linear-gradient(90deg, transparent, var(--portal-on-primary), transparent);
    content: '';
    animation: flow-progress-signal 2.4s linear infinite;
    pointer-events: none;
  }

  @supports (animation-timeline: view()) {
    .screening-flow__timeline :deep(.flow-timeline__content) {
      animation: flow-node-read 1s var(--portal-motion-ease, ease-out) both;
      animation-timeline: view();
      animation-range: entry 0% entry 92%;
    }
  }
}

@keyframes flow-summary-arrive {
  from { opacity: .4; translate: 0 15px; }
}

@keyframes flow-progress-fill {
  from { opacity: .25; scale: .12 1; }
}

@keyframes flow-progress-signal {
  from { opacity: .7; translate: -100% 0; }
  to { opacity: .7; translate: 100% 0; }
}

@keyframes flow-node-read {
  from { opacity: .38; translate: 15px 0; }
}

html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.screening-flow__overview) {
  border: 1px solid var(--portal-border);
  border-radius: 20px;
  box-shadow: 0 4px 16px rgb(34 38 80 / 3%);
  background-color: var(--portal-surface);
}

</style>
