<template>
  <div class="vx-page vx-resume-page">
    <VxTopBar mode="detail" title="我的简历" :edge-fade="edgeFade">
      <template #actions>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="新建简历" @click="openCreateSheet">
          <VxIcon name="plus" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <div v-if="loading" class="vx-skel-col">
      <div class="vx-skel" style="height: 296px; border-radius: 28px; margin: 12px 16px;"></div>
      <div class="vx-skel" style="height: 150px; border-radius: 24px; margin-top: 24px;"></div>
    </div>

    <VxStateView
      v-else-if="!resumes.length"
      icon="resume"
      :icon-size="152"
      title="还没有存简历"
      desc="传一份 PDF / Word，或者手填一份，投职位时直接选"
      primary-label="新建第一份简历"
      @primary="openCreateSheet"
    />

    <template v-else-if="active">
      <!-- 倾斜实体纸张简历卡片（AppResume 1:1 复刻） -->
      <div class="vx-paper-stage" @click="nextResume">
        <div class="vx-paper-back" aria-hidden="true"></div>
        <div class="vx-paper-front">
          <div class="vx-paper-head">
            <div>
              <strong class="vx-paper-name">{{ active.name || auth.userInfo?.nickName || '未命名' }}</strong>
              <div class="vx-caption">{{ paperSubtitle }}</div>
            </div>
            <VxAvatar :src="auth.userInfo?.avatar" :name="active.name || auth.userInfo?.nickName" :size="48" />
          </div>

          <div class="vx-paper-block">
            <span class="vx-paper-label">工作经历</span>
            <span class="vx-paper-line is-long"></span>
            <span class="vx-paper-line is-mid"></span>
            <span class="vx-paper-line is-short"></span>
          </div>

          <div class="vx-paper-block">
            <span class="vx-paper-label">项目经历</span>
            <span class="vx-paper-line is-long"></span>
            <span class="vx-paper-line is-mid"></span>
          </div>

          <div class="vx-paper-block">
            <span class="vx-paper-label">会的东西</span>
            <div class="vx-paper-tags">
              <span v-for="tag in activeSkills.slice(0, 3)" :key="tag" class="vx-paper-tag">{{ tag }}</span>
            </div>
          </div>
        </div>
      </div>

      <!-- 标题与多份切换指示 -->
      <div class="vx-resume-meta">
        <h1 class="vx-headline">{{ active.targetPosition || active.name || '我的简历' }}</h1>
        <p class="vx-caption">
          {{ formatDate(active.updatedAt || active.createdAt) }}更新<template v-if="resumes.length > 1">，轻点卡片切换（{{ activeIndex + 1 }}/{{ resumes.length }}）</template>
        </p>
        <div v-if="resumes.length > 1" class="vx-resume-dots">
          <button
            v-for="(r, i) in resumes"
            :key="r.id"
            type="button"
            class="vx-dot"
            :class="{ 'is-active': i === activeIndex }"
            :aria-label="`切换到第 ${i + 1} 份简历`"
            @click="activeIndex = i"
          ></button>
        </div>
      </div>

      <!-- 4 个圆形玻璃操作按钮（编辑 / 帮我润色 / 原附件 / 预览） -->
      <div class="vx-resume-actions">
        <button type="button" class="vx-ra-item vx-tap" @click="openEditSheet">
          <VxGlass kind="thin" :radius="26" class="vx-ra-circle">
            <VxIcon name="pencil" :size="20" />
          </VxGlass>
          <span class="vx-caption">编辑</span>
        </button>

        <button type="button" class="vx-ra-item vx-tap" @click="router.push('/assistant')">
          <VxGlass kind="thin" :radius="26" class="vx-ra-circle">
            <VxIcon name="sparkles" :size="20" />
          </VxGlass>
          <span class="vx-caption">帮我润色</span>
        </button>

        <button type="button" class="vx-ra-item vx-tap" @click="handleAttachment">
          <VxGlass kind="thin" :radius="26" class="vx-ra-circle">
            <VxIcon name="paperclip" :size="20" />
          </VxGlass>
          <span class="vx-caption">原附件</span>
        </button>

        <button type="button" class="vx-ra-item vx-tap" @click="previewOpen = true">
          <VxGlass kind="thin" :radius="26" class="vx-ra-circle">
            <VxIcon name="eye" :size="20" />
          </VxGlass>
          <span class="vx-caption">预览</span>
        </button>
      </div>

      <!-- 分享链接与访问密码控制卡 -->
      <div class="vx-card vx-share-card">
        <div class="vx-share-row">
          <div>
            <strong class="vx-row-title">分享链接</strong>
            <div class="vx-caption">
              {{ share.enabled ? `有链接的人能看${share.viewCount != null ? `，看过 ${share.viewCount} 次` : ''}` : '打开后生成公开链接' }}
            </div>
          </div>
          <VxSwitch :model-value="share.enabled" @update:model-value="toggleShare" />
        </div>

        <div class="vx-share-row">
          <div>
            <strong class="vx-row-title">访问密码</strong>
            <div class="vx-caption">{{ share.requirePassword ? '打开时要输密码' : '无需密码直接打开' }}</div>
          </div>
          <VxSwitch :model-value="share.requirePassword" :disabled="!share.enabled" @update:model-value="togglePassword" />
        </div>

        <div v-if="share.enabled && share.requirePassword" class="vx-pwd-row">
          <input v-model.trim="share.password" type="text" maxlength="16" placeholder="设置 4–16 位访问密码" class="vx-field" />
          <button type="button" class="vx-btn-soft sm" @click="saveShareSettings">保存</button>
        </div>

        <button
          v-if="share.enabled && share.token"
          type="button"
          class="vx-btn-soft lg vx-tap"
          style="width: 100%;"
          @click="copyShareLink"
        >
          {{ shareCopied ? '复制好了' : '复制链接' }}
        </button>
      </div>
    </template>

    <input ref="attachInputRef" type="file" accept=".pdf,.doc,.docx" hidden @change="onUploadAttachment" />

    <!-- 新建 / 编辑简历抽屉 -->
    <VxSheet fullscreen :open="editorOpen" :title="editingId ? '编辑简历' : '新建简历'" @close="editorOpen = false">
      <div v-if="!editingId" class="vx-editor-mode">
        <button type="button" class="vx-btn-soft lg vx-tap" style="width: 100%;" @click="uploadNewInputRef?.click()">
          直接上传 PDF / Word 解析
        </button>
        <input ref="uploadNewInputRef" type="file" accept=".pdf,.doc,.docx" hidden @change="onUploadNewResume" />
      </div>

      <form class="vx-resume-form" @submit.prevent="saveResume">
        <label class="vx-f-col">
          <span class="vx-caption">姓名</span>
          <input v-model.trim="form.name" type="text" placeholder="真实姓名" class="vx-field" />
        </label>
        <label class="vx-f-col">
          <span class="vx-caption">意向职位</span>
          <input v-model.trim="form.targetPosition" type="text" placeholder="例如 产品设计师" class="vx-field" />
        </label>
        <div class="vx-pair-row">
          <label class="vx-f-col">
            <span class="vx-caption">手机号</span>
            <input v-model.trim="form.phone" type="tel" maxlength="11" class="vx-field" />
          </label>
          <label class="vx-f-col">
            <span class="vx-caption">工作年限</span>
            <input v-model.number="form.workYears" type="number" min="0" max="50" class="vx-field" />
          </label>
        </div>
        <label class="vx-f-col">
          <span class="vx-caption">邮箱</span>
          <input v-model.trim="form.email" type="email" class="vx-field" />
        </label>
        <label class="vx-f-col">
          <span class="vx-caption">擅长技能（逗号分隔）</span>
          <input v-model.trim="form.skills" type="text" placeholder="Figma, 交互原型, 用户访谈" class="vx-field" />
        </label>
        <label class="vx-f-col">
          <span class="vx-caption">个人经历与简介</span>
          <textarea v-model="form.summary" rows="4" placeholder="写点核心项目和成果" class="vx-field vx-textarea" />
        </label>
        <button type="submit" class="vx-btn-solid" style="width: 100%;" :disabled="saving">
          {{ saving ? '保存中…' : '保存简历' }}
        </button>
      </form>
    </VxSheet>

    <!-- 预览与管理抽屉 -->
    <VxSheet fullscreen :open="previewOpen" :title="active?.targetPosition || '简历详情'" @close="previewOpen = false">
      <div v-if="active" class="vx-preview-body">
        <div class="vx-pv-row"><span class="vx-caption">姓名</span><strong>{{ active.name || '—' }}</strong></div>
        <div class="vx-pv-row"><span class="vx-caption">手机</span><strong>{{ active.phone || '—' }}</strong></div>
        <div class="vx-pv-row"><span class="vx-caption">邮箱</span><strong>{{ active.email || '—' }}</strong></div>
        <div v-if="active.education" class="vx-pv-row"><span class="vx-caption">学历</span><strong>{{ active.education }}</strong></div>
        <div v-if="active.resumeText || active.summary" class="vx-pv-text">
          <p class="vx-body">{{ active.summary || active.resumeText }}</p>
        </div>
        <div class="vx-pv-btns">
          <button type="button" class="vx-btn-soft lg" style="width: 100%;" @click="attachInputRef?.click()">替换原附件</button>
          <button type="button" class="vx-btn-soft lg" style="width: 100%; color: var(--err);" @click="removeActiveResume">删除这份简历</button>
        </div>
      </div>
    </VxSheet>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import {
  createMyResume,
  deleteMyResume,
  fetchMyResumes,
  fetchResumeAttachment,
  fetchResumeShare,
  revokeResumeShare,
  saveResumeShare,
  updateMyResume,
  uploadMyResume,
  uploadResumeAttachment
} from '@/screen/entities/candidate/api'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxSwitch from '../components/VxSwitch.vue'
import VxStateView from '../components/VxStateView.vue'
import VxSheet from '../components/VxSheet.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const router = useRouter()
const auth = useAuthStore()

const loading = ref(true)
const resumes = ref([])
const activeIndex = ref(0)
const active = computed(() => resumes.value[activeIndex.value] || null)

const share = reactive({ enabled: false, token: '', requirePassword: false, password: '', viewCount: null })
const shareCopied = ref(false)

const editorOpen = ref(false)
const editingId = ref(null)
const saving = ref(false)
const previewOpen = ref(false)
const attachInputRef = ref(null)
const uploadNewInputRef = ref(null)

const form = reactive({ name: '', targetPosition: '', phone: '', email: '', workYears: '', skills: '', summary: '' })

const paperSubtitle = computed(() => {
  const parts = [active.value?.targetPosition]
  if (active.value?.workYears != null && active.value?.workYears !== '') parts.push(`${active.value.workYears} 年`)
  return parts.filter(Boolean).join('，') || '个人简历'
})

const activeSkills = computed(() => {
  const raw = active.value?.skills || active.value?.tags || ''
  const arr = Array.isArray(raw) ? raw : String(raw).split(/[,，、]/)
  const clean = arr.map((s) => String(s).trim()).filter(Boolean)
  return clean.length ? clean : ['项目经验', '沟通协作', '持续学习']
})

function formatDate(val) {
  if (!val) return '最近'
  const d = new Date(val)
  if (Number.isNaN(d.getTime())) return '最近'
  return `${d.getMonth() + 1}月${d.getDate()}日`
}

function nextResume() {
  if (resumes.value.length <= 1) return
  activeIndex.value = (activeIndex.value + 1) % resumes.value.length
}

async function loadShare() {
  if (!active.value?.id) return
  share.enabled = false
  share.token = ''
  share.requirePassword = false
  share.password = ''
  share.viewCount = null
  try {
    const res = await fetchResumeShare(active.value.id)
    if (res?.token || res?.enabled) {
      share.enabled = Boolean(res.enabled ?? res.token)
      share.token = res.token || ''
      share.requirePassword = Boolean(res.passwordProtected || res.hasPassword)
      share.viewCount = res.viewCount ?? null
    }
  } catch { /* not shared yet */ }
}

async function toggleShare(next) {
  if (!active.value?.id) return
  try {
    if (next) {
      const res = await saveResumeShare(active.value.id, { passwordProtected: false })
      share.enabled = true
      share.token = res?.token || ''
      share.requirePassword = Boolean(res?.passwordProtected)
      feedback.success('分享链接已打开')
    } else {
      await revokeResumeShare(active.value.id)
      share.enabled = false
      share.token = ''
      share.requirePassword = false
      feedback.success('分享已关闭')
    }
  } catch (err) {
    feedback.error(err?.message || '操作失败')
  }
}

async function togglePassword(next) {
  share.requirePassword = next
  if (!next) await saveShareSettings()
}

async function saveShareSettings() {
  if (!active.value?.id) return
  try {
    const res = await saveResumeShare(active.value.id, {
      passwordProtected: share.requirePassword,
      password: share.requirePassword ? share.password : ''
    })
    share.token = res?.token || share.token
    feedback.success('分享设置已更新')
  } catch (err) {
    feedback.error(err?.message || '保存失败')
  }
}

async function copyShareLink() {
  const link = `${window.location.origin}/share/${share.token}`
  try {
    await navigator.clipboard.writeText(link)
    shareCopied.value = true
    setTimeout(() => { shareCopied.value = false }, 2000)
  } catch {
    feedback.info(link)
  }
}

function openCreateSheet() {
  editingId.value = null
  Object.assign(form, {
    name: auth.userInfo?.nickName || '',
    targetPosition: '',
    phone: auth.userInfo?.phonenumber || '',
    email: auth.userInfo?.email || '',
    workYears: '',
    skills: '',
    summary: ''
  })
  editorOpen.value = true
}

function openEditSheet() {
  if (!active.value) return
  editingId.value = active.value.id
  Object.assign(form, {
    name: active.value.name || '',
    targetPosition: active.value.targetPosition || '',
    phone: active.value.phone || '',
    email: active.value.email || '',
    workYears: active.value.workYears ?? '',
    skills: Array.isArray(active.value.skills) ? active.value.skills.join(', ') : (active.value.skills || ''),
    summary: active.value.summary || active.value.resumeText || ''
  })
  editorOpen.value = true
}

async function saveResume() {
  if (!form.name) return feedback.error('请填写姓名')
  saving.value = true
  try {
    const payload = {
      name: form.name,
      targetPosition: form.targetPosition,
      phone: form.phone,
      email: form.email,
      workYears: form.workYears === '' ? null : Number(form.workYears),
      skills: form.skills,
      summary: form.summary
    }
    if (editingId.value) await updateMyResume(editingId.value, payload)
    else await createMyResume(payload)
    editorOpen.value = false
    feedback.success('简历已保存')
    await load()
  } catch (err) {
    feedback.error(err?.message || '保存失败')
  } finally {
    saving.value = false
  }
}

async function onUploadNewResume(e) {
  const file = e.target.files?.[0]
  e.target.value = ''
  if (!file) return
  saving.value = true
  try {
    const fd = new FormData()
    fd.append('file', file)
    await uploadMyResume(fd)
    editorOpen.value = false
    feedback.success('已上传并解析简历')
    await load()
  } catch (err) {
    feedback.error(err?.message || '上传失败')
  } finally {
    saving.value = false
  }
}

async function handleAttachment() {
  if (!active.value?.id) return
  if (active.value.hasResume || active.value.resumeFileName) {
    try {
      const blob = await fetchResumeAttachment(active.value.id)
      const url = URL.createObjectURL(blob)
      window.open(url, '_blank')
    } catch {
      attachInputRef.value?.click()
    }
  } else {
    attachInputRef.value?.click()
  }
}

async function onUploadAttachment(e) {
  const file = e.target.files?.[0]
  e.target.value = ''
  if (!file || !active.value?.id) return
  try {
    const fd = new FormData()
    fd.append('file', file)
    await uploadResumeAttachment(active.value.id, fd)
    feedback.success('原附件已更新')
    await load()
  } catch (err) {
    feedback.error(err?.message || '上传失败')
  }
}

async function removeActiveResume() {
  if (!active.value?.id) return
  try {
    await deleteMyResume(active.value.id)
    previewOpen.value = false
    feedback.success('已删除简历')
    await load()
  } catch (err) {
    feedback.error(err?.message || '删除失败')
  }
}

async function load() {
  loading.value = true
  try {
    const res = await fetchMyResumes()
    resumes.value = Array.isArray(res) ? res : []
    if (activeIndex.value >= resumes.value.length) activeIndex.value = 0
  } catch {
    resumes.value = []
  } finally {
    loading.value = false
  }
}

watch(() => active.value?.id, () => loadShare())
onMounted(load)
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
}

/* 倾斜物理纸张简历卡 */
.vx-paper-stage {
  position: relative;
  width: min(292px, 82vw);
  margin: 14px auto 26px;
  cursor: pointer;
}

.vx-paper-back {
  position: absolute;
  inset: 14px -10px -10px 18px;
  border-radius: 26px;
  background: var(--own);
  transform: rotate(3.5deg);
}

.vx-paper-front {
  position: relative;
  z-index: 2;
  padding: 22px 20px 24px;
  border-radius: 26px;
  background: var(--card);
  box-shadow: var(--vx-shadow-hero);
  transform: rotate(-2deg);
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.vx-paper-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.vx-paper-name {
  display: block;
  font-size: 22px;
  line-height: 28px;
  font-weight: 800;
  color: var(--ink);
}

.vx-paper-block {
  display: flex;
  flex-direction: column;
  gap: 7px;
}

.vx-paper-label {
  font-size: 12px;
  font-weight: 700;
  color: var(--ink);
}

.vx-paper-line {
  height: 7px;
  border-radius: 4px;
  background: var(--fill);
}

.vx-paper-line.is-long { width: 100%; }
.vx-paper-line.is-mid { width: 82%; }
.vx-paper-line.is-short { width: 56%; }

.vx-paper-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.vx-paper-tag {
  padding: 4px 10px;
  border-radius: 10px;
  background: var(--own);
  color: var(--on);
  font-size: 12px;
  font-weight: 600;
}

.vx-resume-meta {
  text-align: center;
  margin-bottom: 22px;
}

.vx-resume-meta h1 { margin: 0 0 6px; }
.vx-resume-meta p { margin: 0; }

.vx-resume-dots {
  display: flex;
  justify-content: center;
  gap: 6px;
  margin-top: 10px;
}

.vx-dot {
  width: 7px;
  height: 7px;
  border-radius: 4px;
  background: var(--fill);
  transition: width 0.2s ease, background 0.2s ease;
}

.vx-dot.is-active {
  width: 20px;
  background: var(--brand);
}

.vx-resume-actions {
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  gap: 10px;
  margin-bottom: 24px;
}

.vx-ra-item {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
}

.vx-ra-circle {
  width: 52px;
  height: 52px;
  color: var(--ink);
}

.vx-share-card {
  padding: 20px;
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.vx-share-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
}

.vx-pwd-row {
  display: flex;
  gap: 10px;
  align-items: center;
}

.vx-pwd-row .vx-field {
  flex: 1;
  min-width: 0;
}

.vx-editor-mode {
  margin-bottom: 16px;
}

.vx-resume-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-pair-row {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.vx-f-col {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.vx-textarea {
  height: auto;
  padding: 12px 16px;
  resize: none;
}

.vx-preview-body {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-pv-row {
  display: flex;
  justify-content: space-between;
  gap: 12px;
}

.vx-pv-text {
  padding: 14px;
  border-radius: 18px;
  background: var(--fill);
  white-space: pre-wrap;
}

.vx-pv-btns {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-top: 8px;
}
</style>
