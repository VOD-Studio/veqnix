<template>
  <div class="hr-page flow-result">
    <div class="flow-result__toolbar">
      <button type="button" @click="goBack">
        <AppIcon name="arrow-left" :size="14" /> {{ previousPage === 'Workbench' ? '返回工作台' : '返回候选人' }}
      </button>
      <div v-if="snapshot.flow" class="flow-result__toolbar-actions">
        <button v-if="snapshot.hasResume && candidate?.id" type="button" :disabled="openingAttachment" @click="openResumeAttachment">
          <AppIcon name="file" :size="13" />
          {{ openingAttachment ? '读取中…' : '查看原始简历' }}
        </button>
        <button v-if="contactText" type="button" @click="copyContact">
          <AppIcon :name="copied ? 'check' : 'copy'" :size="13" />
          {{ copied ? '已复制' : '复制联系方式' }}
        </button>
        <button type="button" @click="printProfile">
          <AppIcon name="printer" :size="13" /> 打印档案
        </button>
      </div>
    </div>

    <section v-if="!loading && flow.status === 'WAITING_HUMAN' && flow.currentNode === 'backgroundCheck'" class="flow-result__chapter">
      <h2>待人工核验</h2>
      <p>请核对背景材料和评估记录。确认通过将继续生成并发送录用通知，未通过将进入拒绝流程。</p>
      <template v-if="String(reviewAuth.userInfo?.userId) === '1'">
        <AppButton :disabled="reviewing" @click="review(true)">核验通过</AppButton>
        <AppButton :disabled="reviewing" type="plain" @click="review(false)">未通过</AppButton>
      </template>
      <p v-else>需由站点管理员确认。</p>
    </section>
    <div v-if="loading" class="flow-result__skeleton" aria-busy="true" aria-label="候选人档案加载中">
      <SkeletonBlock height="130px" />
      <div class="flow-result__skeleton-grid">
        <SkeletonBlock height="220px" />
        <SkeletonBlock height="300px" />
      </div>
      <SkeletonBlock height="260px" />
    </div>

    <EmptyState v-else-if="error" title="档案暂时无法打开" :description="error">
      <template #action>
        <AppButton @click="load">重新加载</AppButton>
      </template>
    </EmptyState>

    <article v-else-if="snapshot.flow" class="flow-result__article">
      <header class="flow-result__cover">
      <YunduArt v-if="yundu" class="yd-page-art" scene="willow" />
        <AppAvatar :name="candidate?.name" :src="candidate?.avatarUrl || candidate?.avatar" :size="56" aria-hidden="true" />
        <div class="flow-result__cover-copy">
          <h1>{{ candidate?.name || '未命名候选人' }}</h1>
          <p class="flow-result__byline">
            {{ candidate?.targetPosition || '尚未注明职业方向' }}
            <template v-if="candidate?.workYears != null"> · {{ candidate.workYears }} 年经验</template>
          </p>
          <div class="flow-result__cover-meta">
            <span class="hr-status" :class="statusClass">{{ statusText }}</span>
            <span v-if="candidate?.createdAt">投递于 {{ formatDate(candidate.createdAt) }}</span>
            <span v-if="flow.finalGrade || flow.finalScore != null" class="flow-result__grade">
              <strong v-if="flow.finalGrade">{{ flow.finalGrade }} 级</strong>
              <span v-if="flow.finalScore != null"> {{ flow.finalScore }} 分</span>
            </span>
          </div>
        </div>
      </header>

      <div class="flow-result__reading-layout">
        <aside class="flow-result__rail">
          <nav aria-label="档案目录" v-sliding-highlight="{ items: 'a' }">
            <p>档案目录</p>
            <a href="#profile">候选人概况</a>
            <a v-if="careerEntries.length" href="#career">工作与项目经历</a>
            <a v-if="skillChips.length" href="#skills">技能</a>
            <a v-if="scores.length" href="#assessment">评估结果</a>
            <a href="#journey">筛选进度</a>
            <a v-if="questions.length" href="#interview">面试记录</a>
            <a href="#notes">面试备注</a>
            <a v-if="offer" href="#offer">录用信息</a>
          </nav>
          <div v-if="contactText" class="flow-result__contact-card">
            <p>联系候选人</p>
            <a v-if="candidate?.email" :href="`mailto:${candidate.email}`">{{ candidate.email }}</a>
            <a v-if="candidate?.phone" :href="`tel:${candidate.phone}`">{{ candidate.phone }}</a>
          </div>
        </aside>

        <div class="flow-result__story">
          <section id="profile" class="flow-result__chapter">
            <header class="flow-result__chapter-head">
              <h2>候选人概况</h2>
            </header>
            <p class="flow-result__opening">{{ profileSummary }}</p>

            <dl class="flow-result__metrics">
              <div>
                <dt>职业方向</dt>
                <dd>{{ candidate?.targetPosition || '待补充' }}</dd>
              </div>
              <div>
                <dt>实践年限</dt>
                <dd>{{ candidate?.workYears != null ? `${candidate.workYears} 年` : '待补充' }}</dd>
              </div>
              <div>
                <dt>教育背景</dt>
                <dd>{{ candidate?.education || '待补充' }}</dd>
              </div>
              <div><dt>筛选状态</dt><dd>{{ statusText }}</dd></div>
            </dl>

            <div v-if="candidate?.school || candidate?.fullTime != null" class="flow-result__fact-line">
              <span v-if="candidate?.school">{{ candidate.school }}</span>
              <span v-if="candidate?.fullTime != null">{{ candidate.fullTime ? '全日制教育' : '非全日制教育' }}</span>
              <span v-if="candidate?.doubleFirstClass">双一流院校</span>
            </div>
          </section>

          <section v-if="careerEntries.length" id="career" class="flow-result__chapter">
            <header class="flow-result__chapter-head">
              <h2>工作与项目经历</h2>
            </header>
            <ol class="flow-result__career">
              <li v-for="entry in careerEntries" :key="entry.id">
                <span class="flow-result__career-dot" aria-hidden="true"></span>
                <span class="flow-result__career-kind">{{ entry.kind }}</span>
                <div class="flow-result__career-copy">
                  <h3 v-if="entry.title">{{ entry.title }}</h3>
                  <p v-if="entry.body">{{ entry.body }}</p>
                </div>
              </li>
            </ol>
          </section>

          <section v-if="skillChips.length" id="skills" class="flow-result__chapter">
            <header class="flow-result__chapter-head">
              <h2>技能</h2>
            </header>
            <ul class="flow-result__skill-list" aria-label="候选人技能">
              <li v-for="skill in skillChips" :key="skill">{{ skill }}</li>
            </ul>
          </section>

          <section v-if="scores.length" id="assessment" class="flow-result__chapter">
            <header class="flow-result__chapter-head">
              <h2>评估结果</h2>
            </header>
            <div class="flow-result__scores">
              <article v-for="score in scores" :key="score.id || score.dimension" class="flow-result__score">
                <div class="flow-result__score-head">
                  <h3>{{ scoreDimensions[score.dimension] || score.name || score.dimension || '评估项' }}</h3>
                  <strong v-if="score.score != null">{{ score.score }} / 10</strong>
                  <span v-else>待评估</span>
                </div>
                <p v-if="score.comment">{{ score.comment }}</p>
              </article>
            </div>
          </section>

          <section id="journey" class="flow-result__chapter">
            <header class="flow-result__chapter-head">
              <h2>筛选进度</h2>
            </header>
            <ol class="flow-result__timeline">
              <li
                v-for="node in timelineNodes"
                :key="node.key"
                :class="`is-${node.status.toLowerCase().replace('_', '-')}`"
              >
                <span class="flow-result__timeline-dot" aria-hidden="true"></span>
                <div>
                  <p class="flow-result__timeline-title">
                    {{ node.name }}
                    <span v-if="node.durationMs != null">{{ (node.durationMs / 1000).toFixed(1) }}s</span>
                  </p>
                  <p class="flow-result__timeline-status">{{ node.statusText }}</p>
                  <p v-if="node.detail" class="flow-result__timeline-detail">{{ node.detail }}</p>
                </div>
              </li>
            </ol>
          </section>

          <section v-if="questions.length" id="interview" class="flow-result__chapter">
            <header class="flow-result__chapter-head">
              <h2>面试记录</h2>
            </header>
            <p class="flow-result__chapter-intro">标记和星标保存在当前浏览器。</p>

            <article
              v-for="(question, index) in questions"
              :key="question.id || index"
              class="flow-result__thread"
              :class="{ 'is-key': hasReviewFlag('keyPoints', question, index) }"
            >
              <header class="flow-result__thread-head">
                <AppAvatar :name="`Q${index + 1}`" :size="36" />
                <div>
                  <p>第 {{ index + 1 }} 题 · {{ question.type === 'CODING' ? '编程题' : '案例题' }}</p>
                </div>
                <StarRating v-if="question.score != null" :score="question.score * 2" />
              </header>

              <h3>{{ question.content }}</h3>

              <div v-if="question.answer" class="flow-result__answer">
                <AppAvatar :name="candidate?.name" :src="candidate?.avatarUrl || candidate?.avatar" :size="32" />
                <div>
                  <p class="flow-result__answer-author">{{ candidate?.name || '候选人' }} 的回答</p>
                  <p class="flow-result__answer-text">{{ question.answer }}</p>
                </div>
              </div>

              <div v-if="question.aiComment" class="flow-result__ai-note">
                <span>AI</span>
                <p>{{ question.aiComment }}</p>
              </div>

              <footer class="flow-result__thread-actions">
                <button
                  :class="{ 'is-active': hasReviewFlag('keyPoints', question, index) }"
                  @click="toggleReviewFlag('keyPoints', question, index)"
                >
                  <AppIcon name="bookmark" :size="14" />
                  {{ hasReviewFlag('keyPoints', question, index) ? '已标记为关键点' : '标记为关键点' }}
                </button>
                <button
                  :class="{ 'is-active': hasReviewFlag('starred', question, index) }"
                  @click="toggleReviewFlag('starred', question, index)"
                >
                  <AppIcon name="star" :size="14" />
                  {{ hasReviewFlag('starred', question, index) ? '已加星' : '添加星标' }}
                </button>
              </footer>
            </article>
          </section>

          <section id="notes" class="flow-result__chapter flow-result__notes">
            <header class="flow-result__chapter-head">
              <h2>面试备注</h2>
            </header>
            <div class="flow-result__note-editor">
              <AppAvatar name="面试官" :size="42" />
              <div>
                <label for="interviewer-note">备注保存在当前浏览器</label>
                <textarea
                  id="interviewer-note"
                  v-model="interviewerNote"
                  rows="5"
                  placeholder="记录值得继续追问的经历、回答中的亮点，或下一轮面试建议…"
                  @input="noteSaved = false; noteError = ''"
                ></textarea>
                <div class="flow-result__note-actions">
                  <span role="status">{{ noteError || (noteSaved ? '已保存至本机' : '尚未保存') }}</span>
                  <button @click="saveReview(true)">
                    <AppIcon name="bookmark" :size="13" /> 保存备注
                  </button>
                </div>
              </div>
            </div>
          </section>

          <section v-if="offer" id="offer" class="flow-result__chapter">
            <header class="flow-result__chapter-head">
              <h2>录用信息</h2>
            </header>
            <dl class="flow-result__metrics">
              <div><dt>录用职位</dt><dd>{{ offer.position || '未填写' }}</dd></div>
              <div><dt>薪资</dt><dd>{{ offer.salary || '未填写' }}</dd></div>
              <div><dt>入职日期</dt><dd>{{ offer.entryDate || '未填写' }}</dd></div>
              <div v-if="offer.emailSent != null"><dt>录用邮件</dt><dd>{{ offer.emailSent ? '已发送' : '未发送' }}</dd></div>
            </dl>
          </section>
        </div>
      </div>
    </article>
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'

const yundu = useYundu()

import feedback from '@/utils/feedback'
import { copyText } from '@/utils/clipboard'
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { fetchResumeAttachment } from '@/screen/entities/candidate/api'
import { fetchFlowSnapshot } from '@/screen/entities/flow/api'
import { FLOW_NODES, FLOW_REVIEW_STATUS_TEXT, NODE_STATUS_TEXT } from '@/screen/entities/flow/nodes'
import { formatDate } from '@/screen/shared/utils/formatDate'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import EmptyState from '@/screen/shared/ui/EmptyState.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'
import StarRating from '@/screen/shared/ui/StarRating.vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

const route = useRoute()
const router = useRouter()
const previousPage = computed(() => {
  const back = route.name === 'FlowResult' ? history.state?.back : null
  return typeof back === 'string' ? router.resolve(back).name : null
})

function goBack() {
  if (previousPage.value === 'CandidateManage' || previousPage.value === 'Workbench') router.back()
  else router.push({ name: 'CandidateManage' })
}
const loading = ref(true)
const error = ref('')
const snapshot = ref({})
const copied = ref(false)
const openingAttachment = ref(false)
const interviewerNote = ref('')
const noteSaved = ref(false)
const noteError = ref('')
import { authApi } from '@/screen/shared/api/request'
import { useAuthStore } from '@/screen/app/store/auth'
const reviewAuth = useAuthStore()
const reviewing = ref(false)
async function review(passed) {
  if (reviewing.value || !window.confirm(passed ? '确认核验通过并继续发送录用通知？' : '确认核验未通过并进入拒绝流程？')) return
  reviewing.value = true
  try {
    await authApi.post('/resume/api/candidates/review/' + encodeURIComponent(route.params.id) + '?passed=' + passed)
    feedback.success('核验已提交')
    await load()
  } catch (e) { feedback.error(e.message || '未能提交核验') }
  finally { reviewing.value = false }
}
const reviewState = reactive({ keyPoints: [], starred: [] })
let loadRequest = 0

const flow = computed(() => snapshot.value.flow || {})
const candidate = computed(() => snapshot.value.candidate || {})
const scores = computed(() => snapshot.value.scores || [])
const questions = computed(() => snapshot.value.questions || [])
const offer = computed(() => snapshot.value.offer)
const storageKey = computed(() => `lxq-interview-review:${route.params.id}`)

const statusText = computed(() => FLOW_REVIEW_STATUS_TEXT[flow.value.status] || flow.value.status || '待处理')
const statusClass = computed(() => ({
  RUNNING: 'is-running',
  WAITING_HUMAN: 'is-waiting',
  FINISHED_PASSED: 'is-passed',
  FINISHED_REJECTED: 'is-rejected',
  FAILED: 'is-failed'
}[flow.value.status] || ''))

const contactText = computed(() => [candidate.value.email, candidate.value.phone].filter(Boolean).join(' · '))

const skillChips = computed(() =>
  [...new Set(String(candidate.value.techStack || '')
    .split(/[,，、;；]/)
    .map((skill) => skill.trim())
    .filter(Boolean))]
)

const scoreDimensions = {
  SKILL: '专业技能深度',
  COMMUNICATION: '沟通表达能力',
  STABILITY: '职业稳定性',
  EDUCATION: '学历背景',
  PROJECT: '项目复杂度'
}

const profileSummary = computed(() =>
  candidate.value.selfEvaluation || candidate.value.summary || candidate.value.bio || '候选人未填写个人简介。'
)

function experienceParts(value) {
  const text = String(value || '').trim()
  if (!text) return []
  const lines = text.split(/\r?\n+/).map((line) => line.trim()).filter(Boolean)
  if (lines.length > 1) return lines
  if (text.length < 180) return [text]
  return (text.match(/[^。；;]+[。；;]?/g) || [text]).map((line) => line.trim()).filter(Boolean).slice(0, 6)
}

function narrativeEntry(text, kind, index) {
  const match = text.match(/^(.{2,32}?)[：:]\s*(.+)$/)
  return {
    id: `${kind}-${index}-${text.slice(0, 12)}`,
    kind,
    title: match ? match[1] : '',
    body: match ? match[2] : text
  }
}

const careerEntries = computed(() => [
  ...experienceParts(candidate.value.workExperience).map((text, index) => narrativeEntry(text, '工作经历', index)),
  ...experienceParts(candidate.value.projectExperience).map((text, index) => narrativeEntry(text, '项目经历', index))
])

const timelineNodes = computed(() => {
  const states = {}
  ;(snapshot.value.nodes || []).forEach((node) => { states[node.nodeKey] = node })
  return FLOW_NODES.map((definition) => {
    const record = states[definition.key]
    return {
      ...definition,
      status: record?.status || 'PENDING',
      statusText: record?.status === 'WAITING_HUMAN' ? '待人工处理' : NODE_STATUS_TEXT[record?.status || 'PENDING'],
      durationMs: record?.durationMs,
      detail: record?.detail || ''
    }
  })
})

function questionKey(question, index) {
  return String(question.id ?? `index-${index}`)
}

function hasReviewFlag(type, question, index) {
  return reviewState[type].includes(questionKey(question, index))
}

function toggleReviewFlag(type, question, index) {
  const key = questionKey(question, index)
  const target = reviewState[type]
  const position = target.indexOf(key)
  if (position >= 0) target.splice(position, 1)
  else target.push(key)
  saveReview()
}

function restoreReview() {
  noteSaved.value = false
  noteError.value = ''
  try {
    const saved = JSON.parse(localStorage.getItem(storageKey.value) || '{}')
    reviewState.keyPoints = Array.isArray(saved.keyPoints) ? saved.keyPoints : []
    reviewState.starred = Array.isArray(saved.starred) ? saved.starred : []
    interviewerNote.value = saved.note || ''
    noteSaved.value = Object.hasOwn(saved, 'note')
  } catch {
    reviewState.keyPoints = []
    reviewState.starred = []
    interviewerNote.value = ''
  }
}

function saveReview(manual = false) {
  noteError.value = ''
  try {
    localStorage.setItem(storageKey.value, JSON.stringify({
      keyPoints: reviewState.keyPoints,
      starred: reviewState.starred,
      note: interviewerNote.value
    }))
    noteSaved.value = true
    if (manual) feedback.success('面试备注已保存至本机')
  } catch {
    noteSaved.value = false
    noteError.value = '浏览器存储不可用，未能保存。'
    feedback.error(noteError.value)
  }
}

async function copyContact() {
  if (!contactText.value) return
  const request = loadRequest
  const success = await copyText(contactText.value)
  if (request !== loadRequest) return
  copied.value = success
  if (success) {
    feedback.success('联系方式已复制')
    window.setTimeout(() => { if (request === loadRequest) copied.value = false }, 1800)
  } else {
    feedback.error('未能复制联系方式，请重试。')
  }
}

function printProfile() {
  window.print()
}

async function openResumeAttachment() {
  if (!candidate.value?.id || openingAttachment.value) return
  openingAttachment.value = true
  try {
    const blob = await fetchResumeAttachment(candidate.value.id)
    const url = URL.createObjectURL(blob)
    window.open(url, '_blank', 'noopener,noreferrer')
    window.setTimeout(() => URL.revokeObjectURL(url), 60000)
  } catch (err) {
    feedback.error(err?.message || '原始简历附件读取失败，请稍后重试。')
  } finally {
    openingAttachment.value = false
  }
}

async function load() {
  const request = ++loadRequest
  const flowId = route.params.id
  loading.value = true
  snapshot.value = {}
  error.value = ''
  copied.value = false
  try {
    const result = await fetchFlowSnapshot(flowId)
    if (request !== loadRequest) return
    if (!result?.flow) {
      error.value = '该候选人档案可能已删除或当前不可用。'
      return
    }
    snapshot.value = result
    restoreReview()
  } catch (exception) {
    if (request === loadRequest) error.value = exception.message || '加载失败，请稍后重试'
  } finally {
    if (request === loadRequest) loading.value = false
  }
}

watch(() => route.params.id, (id) => { if (id) load() }, { immediate: true })
onBeforeUnmount(() => { loadRequest += 1 })
</script>

<style scoped>
.flow-result {
  max-width: 1120px;
  padding-top: 22px;
}

.flow-result__toolbar,
.flow-result__toolbar-actions {
  display: flex;
  align-items: center;
}

.flow-result__toolbar {
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 10px 14px;
  margin-bottom: 22px;
}

.flow-result__toolbar-actions {
  flex-wrap: wrap;
  gap: 8px;
}

.flow-result__toolbar button {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 44px;
  padding: 0 10px;
  color: var(--hr-muted);
  border: 1px solid transparent;
  border-radius: 999px;
  font-size: 13px;
}

.flow-result__toolbar button:hover {
  color: var(--hr-ink);
  background: var(--hr-card);
  border-color: var(--hr-line);
}

.flow-result__skeleton {
  display: grid;
  gap: 18px;
}

.flow-result__skeleton-grid {
  display: grid;
  gap: 18px;
}

.flow-result__article {
  background: var(--hr-card);
  border: 1px solid var(--hr-line);
  overflow: clip;
  border-radius: var(--screen-radius-md);
  max-width: 100%;
  box-sizing: border-box;
}

.flow-result__cover {
  display: flex;
  align-items: center;
  gap: 12px 16px;
  padding: clamp(14px, 3vw, 24px);
  border-bottom: 1px solid var(--hr-line);
}

.flow-result__cover-copy { min-width: 0; }

.flow-result__cover-copy h1 {
  margin: 0;
  color: var(--hr-ink);
  font-family: var(--hr-font-serif);
  font-size: clamp(27px, 3.8vw, 38px);
  line-height: 1.2;
  overflow-wrap: anywhere;
}

.flow-result__byline {
  margin-top: 4px;
  color: var(--hr-ink-soft);
  font-size: 13px;
  overflow-wrap: anywhere;
}

.flow-result__cover-meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 12px;
  margin-top: 6px;
  color: var(--hr-muted);
  font-size: 12px;
}

.flow-result__grade {
  display: inline-flex;
  gap: 6px;
}

.flow-result__reading-layout {
  display: grid;
  min-width: 0;
  max-width: 100%;
}
.flow-result__rail {
  display: none;
  padding: 24px 18px;
  border-right: 1px solid var(--hr-line);
}

.flow-result__rail nav {
  --sliding-highlight-background: var(--hr-accent-soft);
  --sliding-highlight-radius: 6px;
  display: flex;
  flex-direction: column;
}

.flow-result__rail nav p,
.flow-result__contact-card p {
  margin-bottom: 10px;
  color: var(--hr-muted);
  font-size: 12px;
  font-weight: 650;
}

.flow-result__rail nav a {
  padding: 7px 8px;
  border-radius: 6px;
  color: var(--hr-muted);
  font-size: 13px;
}

.flow-result__rail nav a:hover {
  color: var(--hr-accent);
}

.flow-result__contact-card {
  margin-top: 32px;
  padding-top: 20px;
  border-top: 1px solid var(--hr-line);
}

.flow-result__contact-card a {
  display: block;
  overflow: hidden;
  margin-top: 5px;
  color: var(--hr-ink-soft);
  font-size: 12px;
  overflow-wrap: anywhere;
}

.flow-result__story {
  min-width: 0;
  max-width: 100%;
  padding: 22px 16px 36px;
  box-sizing: border-box;
}

.flow-result__chapter {
  margin-bottom: 34px;
  scroll-margin-top: 130px;
  min-width: 0;
  max-width: 100%;
}
.flow-result__chapter:last-child {
  margin-bottom: 0;
}

.flow-result__chapter-head {
  margin-bottom: 12px;
  padding-bottom: 8px;
  border-bottom: 1px solid var(--hr-line);
}

.flow-result__chapter-head h2 {
  color: var(--hr-ink);
  font-family: var(--screen-font-numeric);
  font-size: 18px;
}

.flow-result__opening {
  color: var(--hr-ink);
  font-size: 14px;
  line-height: 1.7;
  overflow-wrap: anywhere;
  word-break: break-word;
}

.flow-result__metrics {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  margin-top: 14px;
  border-top: 1px solid var(--hr-line);
  border-left: 1px solid var(--hr-line);
  max-width: 100%;
}

.flow-result__metrics div {
  min-width: 0;
  padding: 12px;
  border-right: 1px solid var(--hr-line);
  border-bottom: 1px solid var(--hr-line);
}

.flow-result__metrics dt {
  color: var(--hr-muted);
  font-size: 12px;
}

.flow-result__metrics dd {
  overflow: hidden;
  text-overflow: ellipsis;
  overflow-wrap: anywhere;
  word-break: break-word;
  margin: 5px 0 0;
  color: var(--hr-ink);
  font-size: 14px;
}

.flow-result__fact-line {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 16px;
}

.flow-result__fact-line span {
  padding: 4px 10px;
  color: var(--hr-ink-soft);
  background: var(--hr-bg);
  border: 1px solid var(--hr-line);
  border-radius: 999px;
  font-size: 10px;
}

.flow-result__chapter-intro {
  margin: 0 0 14px;
  color: var(--hr-muted);
  font-size: 13px;
  line-height: 1.8;
}

.flow-result__career {
  position: relative;
}

.flow-result__career::before {
  content: '';
  position: absolute;
  top: 8px;
  bottom: 8px;
  left: 5px;
  width: 1px;
  background: var(--hr-line-strong);
}

.flow-result__career li {
  position: relative;
  display: grid;
  grid-template-columns: 14px 76px minmax(0, 1fr);
  gap: 12px;
  padding-bottom: 30px;
  min-width: 0;
  max-width: 100%;
}

.flow-result__career li:last-child {
  padding-bottom: 0;
}

.flow-result__career-dot {
  position: relative;
  z-index: 1;
  width: 11px;
  height: 11px;
  margin-top: 6px;
  background: var(--hr-card);
  border: 2px solid var(--hr-accent);
  border-radius: 50%;
}

.flow-result__career-kind {
  color: var(--hr-accent);
  font-size: 12px;
}

.flow-result__career-copy {
  min-width: 0;
  max-width: 100%;
}

.flow-result__career-copy h3 {
  font-family: var(--hr-font-serif);
  font-size: 15px;
  overflow-wrap: anywhere;
  word-break: break-word;
}

.flow-result__career-copy p {
  margin-top: 7px;
  color: var(--hr-ink-soft);
  font-size: 14px;
  line-height: 1.9;
  white-space: pre-line;
  overflow-wrap: anywhere;
  word-break: break-word;
}

.flow-result__skill-list {
  display: flex;
  flex-wrap: wrap;
  gap: 7px;
}

.flow-result__skill-list li {
  max-width: 100%;
  padding: 4px 10px;
  color: var(--hr-ink-soft);
  background: var(--screen-bg-soft);
  border: 1px solid var(--hr-line);
  border-radius: 999px;
  font-size: 13px;
  overflow-wrap: anywhere;
}

.flow-result__scores {
  display: grid;
}

.flow-result__score {
  padding: 10px 0;
  border-bottom: 1px solid var(--hr-line);
}

.flow-result__score-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.flow-result__score-head h3 {
  font-size: 14px;
}

.flow-result__score-head span {
  color: var(--hr-muted);
  font-size: 13px;
}

.flow-result__score-head strong {
  white-space: nowrap;
  font-variant-numeric: tabular-nums;
}

.flow-result__score > p {
  margin-top: 4px;
  color: var(--hr-ink-soft);
  font-size: 13px;
  line-height: 1.8;
}

.flow-result__timeline li {
  position: relative;
  display: grid;
  grid-template-columns: 15px minmax(0, 1fr);
  gap: 13px;
  padding-bottom: 23px;
  min-width: 0;
  max-width: 100%;
}

.flow-result__timeline li > div {
  min-width: 0;
  max-width: 100%;
}

.flow-result__timeline li:not(:last-child)::before {
  content: '';
  position: absolute;
  top: 13px;
  bottom: 0;
  left: 5px;
  width: 1px;
  background: var(--hr-line-strong);
}

.flow-result__timeline-dot {
  position: relative;
  z-index: 1;
  width: 11px;
  height: 11px;
  margin-top: 6px;
  background: var(--hr-line-strong);
  border: 2px solid var(--hr-card);
  border-radius: 50%;
  box-shadow: 0 0 0 1px var(--hr-line-strong);
}

.is-passed .flow-result__timeline-dot { background: var(--hr-sage); }
.is-failed .flow-result__timeline-dot { background: var(--hr-clay); }
.is-running .flow-result__timeline-dot { background: var(--hr-slate); }
.is-waiting-human .flow-result__timeline-dot { background: var(--hr-sand); }

.flow-result__timeline-title {
  display: flex;
  align-items: baseline;
  flex-wrap: wrap;
  gap: 9px;
  font-family: var(--hr-font-serif);
  font-size: 13px;
  font-weight: 700;
  overflow-wrap: anywhere;
  word-break: break-word;
}

.is-pending .flow-result__timeline-title {
  color: var(--hr-muted);
  font-weight: 400;
}

.flow-result__timeline-title span {
  color: var(--hr-muted);
  font-family: var(--hr-font-sans);
  font-size: 9px;
  font-weight: 400;
}

.flow-result__timeline-status {
  margin-top: 1px;
  color: var(--hr-muted);
  font-size: 9px;
}

.flow-result__timeline-detail {
  margin-top: 8px;
  padding: 11px 13px;
  color: var(--hr-ink-soft);
  background: var(--hr-bg);
  border-left: 2px solid var(--hr-line-strong);
  font-size: 10px;
  line-height: 1.8;
  white-space: pre-line;
  overflow-wrap: anywhere;
  word-break: break-word;
  max-width: 100%;
  box-sizing: border-box;
}

.flow-result__thread {
  margin-bottom: 16px;
  padding: 20px;
  background: var(--hr-card);
  border: 1px solid var(--hr-line);
  border-radius: 8px;
  min-width: 0;
  max-width: 100%;
  box-sizing: border-box;
  overflow-wrap: anywhere;
  word-break: break-word;
  transition: border-color 180ms ease, box-shadow 180ms ease;
}

.flow-result__thread.is-key {
  border-color: var(--hr-violet);
  box-shadow: inset 3px 0 var(--hr-violet);
}

.flow-result__thread-head {
  display: grid;
  grid-template-columns: 36px 1fr;
  align-items: center;
  gap: 10px;
}

.flow-result__thread-head > .star-rating {
  grid-column: 2;
}

.flow-result__thread-head p {
  color: var(--hr-ink-soft);
  font-size: 10px;
  font-weight: 650;
}

.flow-result__thread-head div span {
  display: block;
  margin-top: 1px;
  color: var(--hr-muted);
  font-size: 9px;
}

.flow-result__thread > h3 {
  margin-top: 18px;
  font-family: var(--hr-font-serif);
  font-size: 16px;
  font-weight: 700;
  line-height: 1.8;
  white-space: pre-line;
}

.flow-result__answer {
  display: flex;
  gap: 11px;
  margin-top: 18px;
  padding: 17px;
  background: var(--hr-bg);
  border-radius: 6px;
}

.flow-result__answer > div {
  min-width: 0;
}

.flow-result__answer-author {
  color: var(--hr-accent);
  font-size: 9px;
  font-weight: 650;
  letter-spacing: 0.4px;
}

.flow-result__answer-text {
  margin-top: 8px;
  color: var(--hr-ink-soft);
  font-size: 12px;
  line-height: 1.9;
  white-space: pre-wrap;
  word-break: break-word;
}

.flow-result__ai-note {
  display: grid;
  grid-template-columns: 28px minmax(0, 1fr);
  gap: 10px;
  margin-top: 13px;
  padding: 13px 0 0 17px;
  border-left: 1px solid var(--hr-accent);
  min-width: 0;
  max-width: 100%;
}

.flow-result__ai-note span {
  color: var(--hr-accent);
  font-family: var(--hr-font-serif);
  font-size: 12px;
  font-weight: 700;
}

.flow-result__ai-note p {
  color: var(--hr-muted);
  font-size: 10px;
  line-height: 1.8;
  min-width: 0;
  overflow-wrap: anywhere;
  word-break: break-word;
}

.flow-result__thread-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 18px;
  padding-top: 13px;
  border-top: 1px solid var(--hr-line);
}

.flow-result__thread-actions button {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 31px;
  padding: 0 10px;
  color: var(--hr-muted);
  background: var(--hr-bg);
  border: 1px solid var(--hr-line);
  border-radius: 999px;
  font-size: 9px;
}

.flow-result__thread-actions button:hover,
.flow-result__thread-actions button.is-active {
  color: var(--hr-violet);
  background: var(--hr-violet-soft);
  border-color: var(--hr-violet);
}

.flow-result__thread-actions button.is-active :deep(svg) {
  fill: currentColor;
}

.flow-result__note-editor {
  display: grid;
  grid-template-columns: 42px 1fr;
  gap: 13px;
  padding: 20px;
  background: #f5f5f5;
  border: 1px solid var(--hr-line);
  border-radius: 8px;
}

.flow-result__note-editor > div {
  min-width: 0;
}

.flow-result__note-editor label {
  display: block;
  color: var(--hr-ink-soft);
  font-family: var(--hr-font-serif);
  font-size: 12px;
}

.flow-result__note-editor textarea {
  width: 100%;
  margin-top: 10px;
  padding: 13px;
  color: var(--hr-ink);
  background: var(--hr-card);
  border: 1px solid var(--hr-line);
  border-radius: 5px;
  outline: none;
  resize: vertical;
  font-family: var(--hr-font-serif);
  font-size: 12px;
  line-height: 1.85;
}

.flow-result__note-editor textarea:focus {
  border-color: var(--hr-accent);
}

.flow-result__note-actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 9px;
}

.flow-result__note-actions span {
  color: var(--hr-muted);
  font-size: 12px;
}

.flow-result__note-actions button {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 44px;
  padding: 0 13px;
  color: #ffffff;
  background: var(--hr-ink);
  border-radius: 999px;
  font-size: 13px;
}

@media (min-width: 640px) {
  .flow-result__skeleton-grid {
    grid-template-columns: 1fr 1.4fr;
  }

  .flow-result__story {
    padding: 26px 28px 42px;
  }

  .flow-result__thread-head {
    grid-template-columns: 36px 1fr auto;
  }

  .flow-result__thread-head > .star-rating {
    grid-column: auto;
  }
}

@media (max-width: 520px) {
  .flow-result__toolbar {
    align-items: flex-start;
  }

  .flow-result__toolbar-actions {
    align-items: flex-end;
    flex-direction: column;
    gap: 1px;
  }

  .flow-result__toolbar button {
    min-height: 44px;
    padding-right: 5px;
    padding-left: 5px;
    font-size: 12px;
  }
}

@media (min-width: 900px) {
  .flow-result__reading-layout {
    grid-template-columns: 185px minmax(0, 1fr);
  }

  .flow-result__rail {
    display: block;
  }

  .flow-result__story {
    padding: 26px 34px 48px;
  }
}

@media print {
  .flow-result {
    max-width: none;
    padding: 0;
  }

  .flow-result__toolbar,
  .flow-result__rail,
  .flow-result__thread-actions,
  .flow-result__note-actions {
    display: none !important;
  }

  .flow-result__article {
    border: 0;
    box-shadow: none;
  }

  .flow-result__reading-layout {
    display: block;
  }

  .flow-result__story {
    max-width: none;
  }

  .flow-result__chapter,
  .flow-result__thread {
    break-inside: avoid;
  }
}
</style>
