<template>
  <div class="vx-page vx-job-detail-page">
    <VxTopBar mode="detail" title="职位详情" :edge-fade="edgeFade">
      <template #actions>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="分享职位" @click="shareJob">
          <VxIcon name="share" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <div v-if="loading" class="vx-skel-col">
      <div class="vx-skel" style="height: 52px; width: 65%;"></div>
      <div class="vx-skel" style="height: 92px; border-radius: 24px; margin-top: 18px;"></div>
      <div class="vx-skel" style="height: 160px; border-radius: 22px; margin-top: 18px;"></div>
    </div>

    <VxStateView
      v-else-if="loadError"
      icon="job"
      :icon-size="140"
      title="职位详情暂时无法加载"
      :desc="loadError"
      primary-label="重试"
      secondary-label="回机会刊"
      @primary="loadJob"
      @secondary="router.replace('/jobs')"
    />

    <VxStateView
      v-else-if="!job"
      icon="job"
      :icon-size="148"
      title="职位不存在或已下线"
      desc="回机会刊看看其他在招的岗位"
      primary-label="回机会刊"
      @primary="router.replace('/jobs')"
    />

    <template v-else>
      <!-- 公司抬头 -->
      <div class="vx-jd-co">
        <span class="vx-co-mark">{{ companyChar }}</span>
        <div class="vx-jd-co-copy">
          <strong class="vx-row-title">{{ job.company || job.category || '正在招聘' }}</strong>
          <span class="vx-caption">{{ companySubline }}</span>
        </div>
      </div>

      <!-- 职位名 + 薪资 -->
      <h1 class="vx-jd-title job-detail__name">{{ job.name }}</h1>
      <div class="vx-jd-salary">{{ job.salaryRange || '薪资面议' }}</div>

      <!-- 三栏概览卡 -->
      <div class="vx-card vx-jd-metrics">
        <div class="vx-jd-metric">
          <strong>{{ expText }}</strong>
          <span class="vx-caption">工作经验</span>
        </div>
        <div class="vx-jd-metric">
          <strong>{{ job.headcount ? `${job.headcount} 人` : '若干' }}</strong>
          <span class="vx-caption">还在招</span>
        </div>
        <div class="vx-jd-metric">
          <strong>{{ job.city || '不限' }}</strong>
          <span class="vx-caption">{{ workModeLabel }}</span>
        </div>
      </div>

      <!-- 你会做什么 -->
      <section v-if="requirementLines.length" class="vx-jd-sec">
        <h2 class="vx-section-title">你会做什么</h2>
        <div class="vx-jd-prose">
          <p v-for="(line, i) in requirementLines" :key="i" class="vx-body">{{ line }}</p>
        </div>
      </section>

      <!-- 希望你会 -->
      <section v-if="skills.length" class="vx-jd-sec">
        <h2 class="vx-section-title">希望你会</h2>
        <div class="vx-skill-pills">
          <span v-for="s in skills" :key="s" class="vx-skill-pill">{{ s }}</span>
        </div>
      </section>

      <!-- 投了之后 -->
      <section class="vx-jd-sec">
        <h2 class="vx-section-title">投了之后</h2>
        <div class="vx-card vx-flow-preview">
          <div class="vx-fp-step"><strong>1. 看简历</strong><span class="vx-caption">AI 辅助初筛与信息核对</span></div>
          <div class="vx-fp-step"><strong>2. 在线笔试</strong><span class="vx-caption">按你的经历出个性化话题</span></div>
          <div class="vx-fp-step"><strong>3. 聊一聊</strong><span class="vx-caption">进度实时同步到邮箱和站内</span></div>
        </div>
      </section>

      <!-- 底部固定条 -->
      <div class="vx-jd-dock">
        <VxGlass
          tag="button"
          type="button"
          kind="thick"
          :radius="26"
          class="vx-fav-btn vx-tap"
          :class="{ 'is-fav': favorited }"
          :aria-label="favorited ? '取消收藏职位' : '收藏职位'"
          @click="toggleFavorite"
        >
          <VxIcon name="bookmark" :size="22" />
        </VxGlass>
        <button type="button" class="vx-btn-solid vx-apply-cta vx-tap" @click="openApplySheet">
          立即投递
        </button>
      </div>
    </template>

    <!-- 投递抽屉（复用 ApplyForm 校验规则 + 脏检查防误关 + 提交前二次确认） -->
    <VxSheet fullscreen :open="applyOpen" :title="`投递 · ${job?.name || ''}`" :before-close="beforeCloseApply" @close="applyOpen = false">
      <form class="vx-apply-form" novalidate @submit.prevent="requestSubmitApply">
        <div v-if="myResumes.length" class="vx-quick-resumes">
          <span class="vx-caption">用我的简历自动填写</span>
          <div class="vx-qr-chips">
            <button
              v-for="r in myResumes"
              :key="r.id"
              type="button"
              class="vx-chip is-card"
              :class="{ 'is-active': selectedResumeId === r.id }"
              @click="pickResume(r)"
            >
              {{ r.targetPosition || r.name || '我的简历' }}
            </button>
          </div>
        </div>

        <label class="vx-f-col">
          <span class="vx-caption">姓名 *</span>
          <input
            v-model.trim="form.name"
            type="text"
            autocomplete="name"
            placeholder="请输入真实姓名"
            class="vx-field"
            :aria-invalid="Boolean(errors.name)"
            @input="errors.name = ''"
            @blur="validateField('name')"
          />
          <span v-if="errors.name" class="vx-field-err" role="alert">{{ errors.name }}</span>
        </label>

        <label class="vx-f-col">
          <span class="vx-caption">手机号 *</span>
          <input
            v-model.trim="form.phone"
            type="tel"
            inputmode="numeric"
            autocomplete="tel"
            maxlength="11"
            placeholder="11 位手机号，用于接收面试通知"
            class="vx-field"
            :aria-invalid="Boolean(errors.phone)"
            @input="errors.phone = ''"
            @blur="validateField('phone')"
          />
          <span v-if="errors.phone" class="vx-field-err" role="alert">{{ errors.phone }}</span>
        </label>

        <label class="vx-f-col">
          <span class="vx-caption">邮箱 *</span>
          <input
            v-model.trim="form.email"
            type="email"
            autocomplete="email"
            placeholder="用于接收筛选结果"
            class="vx-field"
            :aria-invalid="Boolean(errors.email)"
            @input="errors.email = ''"
            @blur="validateField('email')"
          />
          <span v-if="errors.email" class="vx-field-err" role="alert">{{ errors.email }}</span>
        </label>

        <div class="vx-f-col">
          <span class="vx-caption">简历附件（PDF / Word，不超过 10MB）*</span>
          <button type="button" class="vx-upload-box vx-tap" @click="fileInputRef?.click()">
            <VxIcon name="paperclip" :size="18" />
            <span>{{ file ? `${file.name}（${fileSizeText}）` : '选择简历文件' }}</span>
          </button>
          <input ref="fileInputRef" type="file" accept=".pdf,.doc,.docx" hidden @change="onFilePicked" />
          <span v-if="errors.file" class="vx-field-err" role="alert">{{ errors.file }}</span>
        </div>

        <button type="submit" class="vx-btn-solid" style="width: 100%; margin-top: 4px;" :disabled="submitting">
          {{ submitting ? '正在投递…' : '确认投递' }}
        </button>
        <p class="vx-caption" style="margin: 2px 0 0; text-align: center;">
          投递即代表同意我们依据简历信息进行 AI 筛选评估
        </p>
      </form>
    </VxSheet>

    <!-- 投递前二次确认 -->
    <VxSheet :open="confirmSubmitOpen" title="确认投递简历？" @close="confirmSubmitOpen = false">
      <p class="vx-body" style="margin: 0 0 18px; color: var(--sub);">
        将使用「{{ file?.name }}」向「{{ job?.name }}」投递，筛选进度会发送至 {{ form.email }}。
      </p>
      <div style="display: flex; flex-direction: column; gap: 10px;">
        <button type="button" class="vx-btn-solid" style="width: 100%;" :disabled="submitting" @click="submitApply">
          {{ submitting ? '正在投递…' : '确认提交' }}
        </button>
        <button type="button" class="vx-btn-soft lg" style="width: 100%;" @click="confirmSubmitOpen = false">再检查一下</button>
      </div>
    </VxSheet>

    <!-- 放弃未提交投递草稿确认 -->
    <VxSheet :open="discardOpen" title="放弃当前填写？" @close="resolveDiscard(false)">
      <p class="vx-body" style="margin: 0 0 18px; color: var(--sub);">已选择的文件与表单信息将不会保留。</p>
      <div style="display: flex; flex-direction: column; gap: 10px;">
        <button type="button" class="vx-btn-danger" style="width: 100%;" @click="resolveDiscard(true)">放弃填写</button>
        <button type="button" class="vx-btn-soft lg" style="width: 100%;" @click="resolveDiscard(false)">继续填写</button>
      </div>
    </VxSheet>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { fetchEnabledPosition } from '@/screen/entities/position/api'
import { WORK_MODE_TEXT } from '@/screen/entities/position/workMode'
import { fetchMyResumes, submitCandidate } from '@/screen/entities/candidate/api'
import { copyText } from '@/utils/clipboard'
import { addFavoritePosition, fetchFavoritePositions, removeFavoritePosition } from '../api'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxIcon from '../components/VxIcon.vue'
import VxStateView from '../components/VxStateView.vue'
import VxSheet from '../components/VxSheet.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()

const ALLOWED_EXT = ['pdf', 'doc', 'docx']
const MAX_FILE_SIZE = 10 * 1024 * 1024

const loading = ref(true)
const loadError = ref('')
const job = ref(null)
const favorited = ref(false)
const applyOpen = ref(false)
const confirmSubmitOpen = ref(false)
const discardOpen = ref(false)
let discardResolver = null

const myResumes = ref([])
const selectedResumeId = ref(null)
const file = ref(null)
const fileInputRef = ref(null)
const submitting = ref(false)
let initialSnap = ''

const form = reactive({ name: '', phone: '', email: '' })
const errors = reactive({ name: '', phone: '', email: '', file: '' })

const companyChar = computed(() => (job.value?.company || job.value?.name || '职').trim().charAt(0))
const companySubline = computed(() => [job.value?.city, job.value?.companySize].filter(Boolean).join(' · ') || job.value?.category || '在招岗位')
const expText = computed(() => {
  const y = Number(job.value?.minWorkYears || 0)
  return y > 0 ? `${y} 年以上` : '经验不限'
})
const workModeLabel = computed(() => WORK_MODE_TEXT[job.value?.workMode] || '工作地点')
const skills = computed(() => (job.value?.requiredSkills || '').split(/[,，、]/).map((s) => s.trim()).filter(Boolean))
const requirementLines = computed(() => String(job.value?.requirements || '').split(/\r?\n+/).map((s) => s.trim()).filter(Boolean))
const fileSizeText = computed(() => {
  if (!file.value) return ''
  const kb = file.value.size / 1024
  return kb >= 1024 ? `${(kb / 1024).toFixed(1)}MB` : `${Math.ceil(kb)}KB`
})

const validators = {
  name: () => (form.name ? '' : '请输入姓名'),
  phone: () => {
    if (!form.phone) return '请输入手机号'
    return /^1[3-9]\d{9}$/.test(form.phone) ? '' : '手机号格式不正确'
  },
  email: () => {
    if (!form.email) return '请输入邮箱'
    return /^[\w.%+-]+@[\w-]+(\.[\w-]+)+$/.test(form.email) ? '' : '邮箱格式不正确'
  },
  file: () => {
    if (!file.value) return '请上传简历附件'
    const ext = file.value.name.split('.').pop().toLowerCase()
    if (!ALLOWED_EXT.includes(ext)) return '仅支持 PDF / Word 格式'
    if (file.value.size > MAX_FILE_SIZE) return '文件不能超过 10MB'
    return ''
  }
}

function validateField(key) {
  errors[key] = validators[key]()
}

function currentSnap() {
  return JSON.stringify({ ...form, file: file.value?.name || '' })
}

function beforeCloseApply() {
  if (submitting.value) return false
  if (currentSnap() === initialSnap) return true
  discardOpen.value = true
  return new Promise((resolve) => { discardResolver = resolve })
}

function resolveDiscard(ok) {
  discardOpen.value = false
  const fn = discardResolver
  discardResolver = null
  if (ok) {
    Object.assign(form, { name: '', phone: '', email: '' })
    file.value = null
    selectedResumeId.value = null
    if (fileInputRef.value) fileInputRef.value.value = ''
    initialSnap = currentSnap()
  }
  fn?.(ok)
}

async function shareJob() {
  if (await copyText(window.location.href)) feedback.success('职位链接已复制')
  else feedback.info(window.location.href)
}

async function toggleFavorite() {
  if (!auth.isLoggedIn) {
    router.push({ name: 'UserLogin', query: { redirect: route.fullPath } })
    return
  }
  const id = job.value?.id
  if (!id) return
  const next = !favorited.value
  favorited.value = next
  try {
    if (next) await addFavoritePosition(id)
    else await removeFavoritePosition(id)
    feedback.success(next ? '已收藏这个职位' : '已取消收藏')
  } catch (err) {
    favorited.value = !next
    feedback.error(err?.message || '操作失败')
  }
}

async function openApplySheet() {
  Object.assign(errors, { name: '', phone: '', email: '', file: '' })
  form.name = form.name || auth.userInfo?.nickName || ''
  form.phone = form.phone || auth.userInfo?.phonenumber || ''
  form.email = form.email || auth.userInfo?.email || ''
  initialSnap = currentSnap()
  applyOpen.value = true
  if (auth.isLoggedIn && !myResumes.value.length) {
    try {
      const list = await fetchMyResumes()
      myResumes.value = Array.isArray(list) ? list : []
    } catch { /* ignore */ }
  }
}

function pickResume(r) {
  selectedResumeId.value = r.id
  if (r.name) form.name = r.name
  if (r.phone) form.phone = r.phone
  if (r.email) form.email = r.email
  Object.keys(validators).forEach((k) => { if (k !== 'file') validateField(k) })
}

function onFilePicked(e) {
  const picked = e.target.files?.[0] || null
  e.target.value = ''
  file.value = picked
  validateField('file')
  if (errors.file) file.value = null
}

function requestSubmitApply() {
  Object.keys(validators).forEach(validateField)
  if (Object.values(errors).some(Boolean)) return
  confirmSubmitOpen.value = true
}

async function submitApply() {
  if (submitting.value) return
  confirmSubmitOpen.value = false
  submitting.value = true
  try {
    const fd = new FormData()
    fd.append('name', form.name)
    fd.append('phone', form.phone)
    fd.append('email', form.email)
    fd.append('positionId', String(job.value.id))
    fd.append('targetPosition', job.value.name)
    fd.append('file', file.value)
    const res = await submitCandidate(fd)
    if (!res?.flowId) throw new Error('未返回进度编号')
    initialSnap = currentSnap()
    applyOpen.value = false
    router.replace({
      path: `/apply/success/${res.flowId}`,
      query: { position: job.value.name, company: job.value.company || '' }
    })
  } catch (err) {
    feedback.error(err?.message || '投递失败，请稍后重试')
  } finally {
    submitting.value = false
  }
}

async function loadJob() {
  loading.value = true
  loadError.value = ''
  try {
    const id = route.params.id
    const [posRes, favRes] = await Promise.allSettled([
      fetchEnabledPosition(id),
      auth.isLoggedIn ? fetchFavoritePositions() : Promise.resolve([])
    ])
    if (posRes.status === 'fulfilled') {
      job.value = posRes.value || null
    } else {
      job.value = null
      const status = posRes.reason?.response?.status || posRes.reason?.code
      if (status !== 404) {
        loadError.value = posRes.reason?.message || '请检查网络连接后重试'
      }
    }
    if (favRes.status === 'fulfilled' && Array.isArray(favRes.value)) {
      favorited.value = favRes.value.some((x) => String(typeof x === 'object' ? x.id : x) === String(id))
    }
  } finally {
    loading.value = false
  }
}

onMounted(loadJob)
</script>

<style scoped>
.vx-job-detail-page {
  padding-bottom: calc(var(--vx-safe-bottom) + 104px);
}

.vx-top-icon-btn { width: 44px; height: 44px; color: var(--ink); }
.vx-skel-col { display: flex; flex-direction: column; }

.vx-jd-co { display: flex; align-items: center; gap: 12px; margin-bottom: 14px; }
.vx-co-mark {
  width: 44px; height: 44px; border-radius: 14px; background: var(--own); color: var(--on);
  font-size: 18px; font-weight: 800; display: flex; align-items: center; justify-content: center; flex: none;
}
.vx-jd-co-copy { display: flex; flex-direction: column; gap: 2px; min-width: 0; }
.vx-jd-title { margin: 0 0 8px; font-size: 28px; line-height: 34px; font-weight: 800; color: var(--ink); }
.vx-jd-salary { font-size: 20px; font-weight: 800; color: var(--on); margin-bottom: 18px; }

.vx-jd-metrics {
  display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 8px;
  padding: 16px 12px; text-align: center; margin-bottom: 20px;
}
.vx-jd-metric { display: flex; flex-direction: column; gap: 3px; }
.vx-jd-metric strong { font-size: 16px; color: var(--ink); }

.vx-jd-sec { margin-bottom: 20px; }
.vx-jd-prose p { margin: 0 0 8px; color: var(--ink); }

.vx-skill-pills { display: flex; flex-wrap: wrap; gap: 8px; }
.vx-skill-pill {
  padding: 6px 12px; border-radius: 14px; background: var(--own); color: var(--on);
  font-size: 13px; font-weight: 600;
}

.vx-flow-preview { padding: 14px 16px; display: flex; flex-direction: column; gap: 10px; }
.vx-fp-step { display: flex; align-items: baseline; justify-content: space-between; gap: 8px; }

.vx-jd-dock {
  position: fixed; left: 0; right: 0; bottom: 0; z-index: 35;
  padding: 10px 20px calc(14px + var(--vx-safe-bottom));
  display: flex; align-items: center; gap: 12px;
  background: linear-gradient(180deg, transparent, var(--bg) 32%);
}
.vx-fav-btn { width: 52px; height: 52px; color: var(--ink); flex: none; }
.vx-fav-btn.is-fav { color: var(--on); }
.vx-apply-cta { flex: 1; }

.vx-apply-form { display: flex; flex-direction: column; gap: 12px; }
.vx-quick-resumes { display: flex; flex-direction: column; gap: 8px; }
.vx-qr-chips { display: flex; flex-wrap: wrap; gap: 8px; }
.vx-f-col { display: flex; flex-direction: column; gap: 6px; }
.vx-upload-box {
  min-height: 48px; padding: 0 14px; border-radius: 16px; background: var(--fill); color: var(--ink);
  display: flex; align-items: center; gap: 8px; font-size: 14px; font-weight: 600; text-align: left;
}
</style>
