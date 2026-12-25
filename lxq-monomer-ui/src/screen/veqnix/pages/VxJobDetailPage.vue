<template>
  <div class="vx-page vx-job-detail-page">
    <VxTopBar mode="detail" :edge-fade="edgeFade">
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
      v-else-if="!job"
      icon="job"
      :icon-size="148"
      title="这个职位已经下线了"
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
      <h1 class="vx-jd-title">{{ job.name }}</h1>
      <div class="vx-jd-salary">{{ job.salaryRange || '薪资面议' }}</div>

      <!-- 三栏概览卡（AppJob 1:1 复刻） -->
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

      <!-- 底部固定条：收藏玻璃圆钮 + 立即投递实心钮 -->
      <div class="vx-jd-dock">
        <VxGlass
          tag="button"
          type="button"
          kind="thick"
          :radius="26"
          class="vx-fav-btn vx-tap"
          :class="{ 'is-fav': favorited }"
          aria-label="收藏职位"
          @click="toggleFavorite"
        >
          <VxIcon name="bookmark" :size="22" />
        </VxGlass>
        <button type="button" class="vx-btn-solid vx-apply-cta vx-tap" @click="openApplySheet">
          立即投递
        </button>
      </div>
    </template>

    <!-- 投递抽屉 -->
    <VxSheet :open="applyOpen" :title="`投递 · ${job?.name || ''}`" @close="applyOpen = false">
      <form class="vx-apply-form" @submit.prevent="submitApply">
        <!-- 快捷选一份已有简历自动填信息 -->
        <div v-if="myResumes.length" class="vx-quick-resumes">
          <span class="vx-caption">用我的简历自动填写</span>
          <div class="vx-qr-chips">
            <button
              v-for="r in myResumes"
              :key="r.id"
              type="button"
              class="vx-chip"
              :class="{ 'is-active': selectedResumeId === r.id }"
              @click="pickResume(r)"
            >
              {{ r.targetPosition || r.name || '我的简历' }}
            </button>
          </div>
        </div>

        <label class="vx-f-col">
          <span class="vx-caption">姓名</span>
          <input v-model.trim="form.name" type="text" placeholder="真实姓名" class="vx-field" />
        </label>
        <label class="vx-f-col">
          <span class="vx-caption">手机号</span>
          <input v-model.trim="form.phone" type="tel" maxlength="11" placeholder="11 位手机号" class="vx-field" />
        </label>
        <label class="vx-f-col">
          <span class="vx-caption">邮箱</span>
          <input v-model.trim="form.email" type="email" placeholder="接收进度与通知" class="vx-field" />
        </label>

        <div class="vx-f-col">
          <span class="vx-caption">简历附件（PDF / Word，10MB 内）</span>
          <button type="button" class="vx-upload-box vx-tap" @click="fileInputRef?.click()">
            <VxIcon name="paperclip" :size="18" />
            <span>{{ file ? file.name : '选择简历文件' }}</span>
          </button>
          <input ref="fileInputRef" type="file" accept=".pdf,.doc,.docx" hidden @change="onFilePicked" />
        </div>

        <button type="submit" class="vx-btn-solid" style="width: 100%; margin-top: 4px;" :disabled="submitting">
          {{ submitting ? '正在投递…' : '确认投递' }}
        </button>
      </form>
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

const loading = ref(true)
const job = ref(null)
const favorited = ref(false)
const applyOpen = ref(false)
const myResumes = ref([])
const selectedResumeId = ref(null)
const file = ref(null)
const fileInputRef = ref(null)
const submitting = ref(false)

const form = reactive({ name: '', phone: '', email: '' })

const companyChar = computed(() => (job.value?.company || job.value?.name || '职').trim().charAt(0))
const companySubline = computed(() => [job.value?.city, job.value?.companySize].filter(Boolean).join('，') || job.value?.category || '在招岗位')
const expText = computed(() => {
  const y = Number(job.value?.minWorkYears || 0)
  return y > 0 ? `${y} 年以上` : '经验不限'
})
const workModeLabel = computed(() => WORK_MODE_TEXT[job.value?.workMode] || '工作地点')
const skills = computed(() => (job.value?.requiredSkills || '').split(/[,，、]/).map((s) => s.trim()).filter(Boolean))
const requirementLines = computed(() => String(job.value?.requirements || '').split(/\r?\n+/).map((s) => s.trim()).filter(Boolean))

async function shareJob() {
  try {
    await navigator.clipboard.writeText(window.location.href)
    feedback.success('职位链接已复制')
  } catch {
    feedback.info(window.location.href)
  }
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
  form.name = form.name || auth.userInfo?.nickName || ''
  form.phone = form.phone || auth.userInfo?.phonenumber || ''
  form.email = form.email || auth.userInfo?.email || ''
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
}

function onFilePicked(e) {
  const picked = e.target.files?.[0]
  e.target.value = ''
  if (!picked) return
  if (picked.size > 10 * 1024 * 1024) {
    feedback.error('文件不能超过 10MB')
    return
  }
  file.value = picked
}

async function submitApply() {
  if (!form.name) return feedback.error('请填写姓名')
  if (!/^1[3-9]\d{9}$/.test(form.phone)) return feedback.error('请填写正确的手机号')
  if (!/^[\w.%+-]+@[\w-]+(\.[\w-]+)+$/.test(form.email)) return feedback.error('请填写正确的邮箱')
  if (!file.value) return feedback.error('请上传 PDF 或 Word 简历附件')

  submitting.value = true
  try {
    const fd = new FormData()
    fd.append('name', form.name)
    fd.append('phone', form.phone)
    fd.append('email', form.email)
    fd.append('targetPosition', job.value.name)
    fd.append('file', file.value)
    const res = await submitCandidate(fd)
    if (!res?.flowId) throw new Error('未返回进度编号')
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

onMounted(async () => {
  loading.value = true
  try {
    const id = route.params.id
    const [posRes, favRes] = await Promise.allSettled([
      fetchEnabledPosition(id),
      auth.isLoggedIn ? fetchFavoritePositions() : Promise.resolve([])
    ])
    job.value = posRes.status === 'fulfilled' ? posRes.value : null
    if (favRes.status === 'fulfilled' && Array.isArray(favRes.value)) {
      favorited.value = favRes.value.some((x) => String(typeof x === 'object' ? x.id : x) === String(id))
    }
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.vx-job-detail-page {
  padding-bottom: calc(var(--vx-safe-bottom) + 104px);
}

.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-skel-col {
  display: flex;
  flex-direction: column;
}

.vx-jd-co {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-bottom: 18px;
}

.vx-co-mark {
  width: 48px;
  height: 48px;
  border-radius: 16px;
  background: var(--own);
  color: var(--on);
  font-size: 20px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
}

.vx-jd-co-copy {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.vx-jd-title {
  margin: 0 0 8px;
  font-size: 32px;
  line-height: 38px;
  font-weight: 800;
  letter-spacing: -0.03em;
  color: var(--ink);
}

.vx-jd-salary {
  font-size: 24px;
  line-height: 30px;
  font-weight: 800;
  color: var(--on);
  font-variant-numeric: tabular-nums;
  margin-bottom: 20px;
}

.vx-jd-metrics {
  padding: 18px 14px;
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 8px;
  text-align: center;
}

.vx-jd-metric {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.vx-jd-metric strong {
  font-size: 16px;
  font-weight: 700;
  color: var(--ink);
}

.vx-jd-sec {
  margin-top: 28px;
}

.vx-jd-prose {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-jd-prose p {
  margin: 0;
  color: var(--ink);
  line-height: 27px;
}

.vx-skill-pills {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
}

.vx-skill-pill {
  padding: 8px 16px;
  border-radius: 18px;
  background: var(--card);
  color: var(--ink);
  font-size: 14px;
  font-weight: 500;
  box-shadow: var(--vx-shadow-card);
}

.vx-flow-preview {
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.vx-fp-step {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
}

.vx-fp-step strong {
  font-size: 15px;
  color: var(--ink);
}

.vx-jd-dock {
  position: fixed;
  left: 16px;
  right: 16px;
  bottom: calc(var(--vx-safe-bottom) + 14px);
  z-index: 40;
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-fav-btn {
  width: 52px;
  height: 52px;
  flex: none;
  color: var(--ink);
}

.vx-fav-btn.is-fav {
  color: var(--on);
}

.vx-apply-cta {
  flex: 1;
}

.vx-apply-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.vx-quick-resumes {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.vx-qr-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.vx-f-col {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.vx-upload-box {
  height: 50px;
  padding: 0 16px;
  border-radius: 18px;
  background: var(--fill);
  color: var(--ink);
  font-size: 14px;
  display: flex;
  align-items: center;
  gap: 10px;
}
</style>
