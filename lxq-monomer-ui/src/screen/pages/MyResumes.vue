<template>
  <div class="page-container resumes-page">
    <header class="resumes-page__header">
      <YunduArt v-if="yundu" class="yd-page-art" scene="books" />
      <ServiceIcon v-if="appPhone && resumes.length" name="file" />
      <div>
        <InkPageTitle seal="履">我的简历</InkPageTitle>
        <span>支持上传附件直接解析生成、在线维护，并生成带密码的专属分享链接。</span>
      </div>
      <div v-if="!appPhone || loading || loadError || resumes.length" class="resumes-page__actions">
        <button type="button" class="resumes-page__action is-primary" @click="openUploadModal">
          <AppIcon name="upload" :size="15" /> 上传附件生成
        </button>
        <button type="button" class="resumes-page__action" @click="openCreateModal">
          <AppIcon name="plus" :size="15" /> 新建简历
        </button>
        <router-link :to="{ name: 'AiAssistant' }" class="resumes-page__ai">
          <AppIcon v-if="appPhone" name="sparkles" /><i v-else class="fa-solid fa-wand-magic-sparkles" aria-hidden="true"></i> 让 AI 帮我整理
        </router-link>
      </div>
    </header>

    <div class="resumes-page__tips">
      <AppIcon v-if="appPhone" name="shield" /><i v-else class="fa-solid fa-shield-halved" aria-hidden="true"></i>
      <span>仅显示当前账号的简历；公开分享链接仅在你主动开启后才可被他人访问。</span>
    </div>

    <div v-if="loading" class="resumes-page__skeletons">
      <SkeletonBlock v-for="i in 3" :key="i" height="230px" />
    </div>
    <EmptyState v-else-if="loadError" title="简历暂时无法加载" :description="loadError">
      <template #action><AppButton type="plain" @click="load">重新加载</AppButton></template>
    </EmptyState>
    <EmptyState v-else-if="!resumes.length" title="还没有个人简历" description="上传 PDF / Word 简历附件即可自动解析生成，也可以手动新建。">
      <template #icon><ServiceIcon v-if="appPhone" name="file" /><i v-else class="fa-regular fa-address-card resumes-page__empty-icon" aria-hidden="true"></i></template>
      <template #action>
        <div class="resumes-page__empty-actions">
          <AppButton @click="openUploadModal"><AppIcon name="upload" :size="15" /> 上传附件生成</AppButton>
          <AppButton type="plain" @click="openCreateModal"><AppIcon name="plus" :size="15" /> 手动新建</AppButton>
        </div>
        <router-link v-if="appPhone" :to="{ name: 'AiAssistant' }" class="resumes-page__ai">
          <AppIcon name="sparkles" /> 让 AI 帮我整理
        </router-link>
        <p v-if="auth.userInfo && !auth.hasVerifiedEmail" class="resumes-page__email-help">
          以前用邮箱提交过简历？
          <router-link :to="{ name: 'UserCenter', query: { tab: 'security', method: 'email' } }">绑定当时使用的邮箱</router-link>
          后可查看历史简历。
        </p>
      </template>
    </EmptyState>
    <section v-else class="resumes-page__grid" v-sliding-highlight="{ items: '.resume-card' }">
      <article v-for="resume in resumes" :key="resume.id" class="resume-card">
        <header>
          <AppAvatar class="resume-card__portrait" :name="resume.name" :src="yundu ? resume.avatarUrl || resume.avatar || auth.userInfo?.avatar || '' : ''" :size="54" data-fx-art />
          <div class="resume-card__heading">
            <h2>{{ resume.name }}</h2>
            <p>
              {{ resume.targetPosition || '未设置目标岗位' }}
              <template v-if="resume.workYears != null"> · {{ resume.workYears }} 年经验</template>
              <template v-if="resume.education"> · {{ resume.education }}</template>
              <template v-if="resume.school"> · {{ resume.school }}</template>
            </p>
          </div>
          <div class="resume-card__badges">
            <span v-if="resume.share?.enabled" class="resume-card__share-badge" :class="{ 'is-locked': resume.share?.hasPassword }">
              <AppIcon :name="resume.share?.hasPassword ? 'lock' : 'share'" :size="12" />
              {{ resume.share?.hasPassword ? '加密分享中' : '公开分享中' }}
            </span>
            <span v-if="resume.share?.cooldownActive" class="resume-card__cooldown-badge">
              <AppIcon name="clock" :size="12" /> 密码冷却中
            </span>
            <span class="resume-card__status">{{ statusLabel(resume.extractStatus) }}</span>
          </div>
        </header>

        <div v-if="resume.email || resume.phone || resume.fileName" class="resume-card__meta">
          <span v-if="resume.email"><AppIcon v-if="appPhone" name="mail" /><i v-else class="fa-regular fa-envelope" aria-hidden="true"></i>{{ resume.email }}</span>
          <span v-if="resume.phone"><AppIcon v-if="appPhone" name="phone" /><i v-else class="fa-solid fa-mobile-screen-button" aria-hidden="true"></i>{{ resume.phone }}</span>
          <span v-if="resume.fileName" class="resume-card__file-pill">
            <AppIcon name="paperclip" :size="13" />{{ resume.fileName }}
          </span>
        </div>

        <div v-if="skills(resume).length" class="resume-card__skills">
          <span v-for="skill in skills(resume)" :key="skill">{{ skill }}</span>
        </div>
        <p class="resume-card__excerpt">{{ excerpt(resume) }}</p>

        <footer>
          <span>更新于 {{ formatDate(resume.updatedAt || resume.createdAt) }}</span>
          <div class="resume-card__btns">
            <button v-if="resume.hasResume" type="button" @click="previewAttachment(resume)">
              <AppIcon name="file" :size="14" /> 附件
            </button>
            <button v-else type="button" @click="triggerQuickAttach(resume)">
              <AppIcon name="upload" :size="14" /> 传附件
            </button>
            <button type="button" @click="openShareModal(resume)">
              <AppIcon name="share" :size="14" /> 分享
            </button>
            <button type="button" class="is-danger" @click="openDeleteModal(resume)">
              <AppIcon name="trash" :size="14" /> 删除
            </button>
            <button type="button" class="is-primary" @click="editResume(resume)">
              <AppIcon name="edit" :size="14" /> 编辑
            </button>
          </div>
        </footer>
      </article>
    </section>

    <input ref="quickAttachInput" type="file" accept=".pdf,.doc,.docx" class="sr-only" @change="handleQuickAttachChange" />


    <!-- 上传附件直接生成简历弹窗 -->
    <AppModal v-model="uploadOpen" title="上传简历附件自动生成" :placement="isMobile ? 'sheet' : 'dialog'" width="min(560px, 94vw)" :dismissible="!uploading">
      <form id="resume-upload-form" class="resume-upload" @submit.prevent="submitUpload">
        <div
          class="resume-upload__dropzone"
          :class="{ 'is-dragging': draggingFile, 'has-file': Boolean(uploadFile) }"
          tabindex="0"
          role="button"
          aria-label="选择或拖拽 PDF、DOC、DOCX 简历附件"
          @click="uploadFileInput?.click()"
          @keydown.enter.prevent="uploadFileInput?.click()"
          @keydown.space.prevent="uploadFileInput?.click()"
          @dragover.prevent="draggingFile = true"
          @dragleave.prevent="draggingFile = false"
          @drop.prevent="onDropFile"
        >
          <input ref="uploadFileInput" type="file" accept=".pdf,.doc,.docx" class="sr-only" @change="onPickUploadFile" />
          <AppIcon :name="uploadFile ? 'file' : 'upload'" :size="28" />
          <strong v-if="uploadFile">{{ uploadFile.name }}</strong>
          <strong v-else>点击选择或拖拽简历文件到此处</strong>
          <p v-if="uploadFile">{{ formatBytes(uploadFile.size) }} · 将按附件原文高保真提取姓名、学历、技能、工作与项目经历</p>
          <p v-else>支持 PDF / DOC / DOCX，大小不超过 10 MB</p>
        </div>

        <label class="resume-upload__field">
          <span>目标岗位（可选）</span>
          <input v-model.trim="uploadTargetPosition" maxlength="30" placeholder="留空将自动从附件求职意向提取" />
        </label>

        <p v-if="uploadError" class="resumes-page__error" role="alert">{{ uploadError }}</p>
      </form>
      <template #footer>
        <AppButton type="plain" :disabled="uploading" @click="uploadOpen = false">取消</AppButton>
        <AppButton native-type="submit" form="resume-upload-form" :loading="uploading">
          {{ uploading ? '解析生成中…' : '解析并生成简历' }}
        </AppButton>
      </template>
    </AppModal>

    <!-- 新建 / 编辑简历弹窗 -->
    <AppModal v-model="editOpen" :title="draft.id ? '编辑简历档案' : '新建个人简历'" :placement="isMobile ? 'sheet' : 'dialog'" width="min(760px, 94vw)" :dismissible="!saving && !reparsing" :before-close="beforeEditClose">
      <form id="resume-edit-form" class="resume-form" @submit.prevent="saveResume">
        <div v-if="draft.id" class="resume-form__attach-bar">
          <div class="resume-form__attach-info">
            <AppIcon name="paperclip" :size="15" />
            <span>{{ draft.fileName ? `已绑定附件：${draft.fileName}` : '暂未绑定原始附件' }}</span>
          </div>
          <div class="resume-form__attach-actions">
            <button v-if="draft.hasResume" type="button" @click="previewAttachment(draft)">{{ inApp ? '保存原附件' : '预览原附件' }}</button>
            <button type="button" :disabled="reparsing" @click="reparseInput?.click()">
              {{ reparsing ? '重新解析中…' : (draft.hasResume ? '替换附件并重新解析' : '上传附件并解析') }}
            </button>
            <input ref="reparseInput" type="file" accept=".pdf,.doc,.docx" class="sr-only" @change="handleReparseFile" />
          </div>
        </div>

        <div class="resume-form__row">
          <label><span>姓名 *</span><input v-model.trim="draft.name" maxlength="20" placeholder="2-20位中文或英文" required /></label>
          <label><span>目标岗位 *</span><input v-model.trim="draft.targetPosition" maxlength="30" placeholder="如：Java 高级开发工程师" required /></label>
        </div>
        <div class="resume-form__row">
          <label><span>联系电话</span><input v-model.trim="draft.phone" maxlength="11" inputmode="numeric" placeholder="11位手机号（选填）" /></label>
          <label><span>联系邮箱</span><input v-model.trim="draft.email" type="email" maxlength="128" placeholder="name@example.com（选填）" /></label>
        </div>
        <div class="resume-form__row resume-form__row--triple">
          <label>
            <span>性别</span>
            <select v-model="draft.gender">
              <option value="">未填写</option>
              <option value="男">男</option>
              <option value="女">女</option>
            </select>
          </label>
          <label><span>年龄</span><input v-model.number="draft.age" type="number" min="16" max="80" placeholder="如 26" /></label>
          <label><span>工作年限</span><input v-model.number="draft.workYears" type="number" min="0" max="60" placeholder="如 4" /></label>
        </div>
        <div class="resume-form__row">
          <label><span>毕业院校</span><input v-model.trim="draft.school" maxlength="128" placeholder="如：浙江大学" /></label>
          <label>
            <span>学历</span>
            <select v-model="draft.education">
              <option value="">请选择</option>
              <option value="博士">博士</option>
              <option value="硕士">硕士</option>
              <option value="本科">本科</option>
              <option value="大专">大专</option>
              <option value="其他">其他</option>
            </select>
          </label>
        </div>
        <label><span>学习形式</span>
          <select v-model="draft.fullTime">
            <option :value="null">请选择</option>
            <option :value="true">全日制</option>
            <option :value="false">非全日制</option>
          </select>
        </label>
        <label><span>技能栈</span><textarea v-model.trim="draft.techStack" rows="3" maxlength="2048" placeholder="用逗号分隔，例如：Java, Spring Cloud, MySQL, Vue"></textarea></label>
        <label><span>工作经历</span><textarea v-model.trim="draft.workExperience" rows="6" maxlength="20000" placeholder="按时间描述公司、岗位、职责与成果"></textarea></label>
        <label><span>项目经历</span><textarea v-model.trim="draft.projectExperience" rows="6" maxlength="20000" placeholder="描述项目背景、你的职责、技术方案与结果"></textarea></label>

        <details v-if="draft.rawText" class="resume-form__raw">
          <summary>查看原始附件解析全文（共 {{ draft.rawText.length }} 字，便于逐项核对）</summary>
          <pre>{{ draft.rawText }}</pre>
        </details>

        <p v-if="editError" class="resumes-page__error" role="alert">{{ editError }}</p>
      </form>
      <template #footer>
        <AppButton type="plain" :disabled="saving || reparsing" @click="editOpen = false">取消</AppButton>
        <AppButton native-type="submit" form="resume-edit-form" :loading="saving">{{ draft.id ? '保存修改' : '创建简历' }}</AppButton>
      </template>
    </AppModal>

    <AppConfirm :state="confirmState" @settle="settle" />

    <!-- 分享设置弹窗 -->
    <AppModal v-model="shareOpen" title="简历分享链接与密码设置" :placement="isMobile ? 'sheet' : 'dialog'" width="min(560px, 94vw)" :dismissible="!shareSaving">
      <div v-if="shareLoading" class="resumes-page__skeletons">
        <SkeletonBlock height="120px" />
      </div>
      <div v-else-if="!shareReady" role="alert">
        <p>{{ shareError }}</p>
        <AppButton @click="openShareModal(shareTarget)">重新加载</AppButton>
      </div>
      <form v-else id="resume-share-form" class="share-form" @submit.prevent="submitShare">
        <div class="share-form__summary">
          <div>
            <strong>{{ shareTarget?.name }}</strong>
            <span>{{ shareTarget?.targetPosition || '个人简历' }}</span>
          </div>
          <span v-if="shareState.shareToken" class="share-form__views">累计访问 {{ shareState.viewCount || 0 }} 次</span>
        </div>

        <label class="share-form__switch">
          <div>
            <strong>开启公开分享链接</strong>
            <span>关闭后原有链接立即失效，他人无法访问</span>
          </div>
          <input v-model="shareForm.enabled" type="checkbox" />
        </label>

        <div v-if="shareUrl" class="share-form__link-box">
          <span class="share-form__link-label">专属分享链接</span>
          <div class="share-form__link-row">
            <input :value="shareUrl" readonly aria-label="简历分享链接" @focus="$event.target.select()" />
            <button type="button" @click="copyShareUrl">
              <AppIcon :name="shareCopied ? 'check' : 'copy'" :size="14" />
              {{ shareCopied ? '已复制' : '复制' }}
            </button>
            <a :href="shareUrl" target="_blank" rel="noopener noreferrer" class="share-form__preview">预览</a>
          </div>
        </div>

        <div class="share-form__password">
          <div class="share-form__password-head">
            <span>访问密码（可选）</span>
            <span class="share-form__pill" :class="{ 'is-locked': shareState.hasPassword && !shareForm.clearPassword }">
              {{ shareState.hasPassword && !shareForm.clearPassword ? '已启用密码保护' : '当前免密访问' }}
            </span>
          </div>
          <div class="share-form__password-row">
            <input
              v-model.trim="shareForm.password"
              :type="showSharePassword ? 'text' : 'password'"
              maxlength="32"
              autocomplete="new-password"
              :placeholder="shareState.hasPassword ? '输入新密码（4-32位），留空保持原密码' : '设置 4-32 位访问密码，留空则免密'"
              @input="shareForm.clearPassword = false"
            />
            <button type="button" class="share-form__icon-btn" :aria-label="showSharePassword ? '隐藏密码' : '显示密码'" @click="showSharePassword = !showSharePassword">
              <AppIcon :name="showSharePassword ? 'eye-off' : 'eye'" :size="15" />
            </button>
            <button v-if="shareState.hasPassword && !shareForm.clearPassword" type="button" class="share-form__clear-btn" @click="markClearPassword">
              清除密码
            </button>
          </div>
        </div>

        <div v-if="shareState.cooldownActive || shareState.failedAttempts > 0" class="share-form__cooldown" :class="{ 'is-locked': shareState.cooldownActive }">
          <div class="share-form__cooldown-copy">
            <strong>
              <AppIcon :name="shareState.cooldownActive ? 'clock' : 'info'" :size="14" />
              <template v-if="shareState.cooldownActive">
                链接密码冷却中（剩余 {{ shareCooldownDisplay }} · 第 {{ shareState.cooldownLevel || 1 }} 档）
              </template>
              <template v-else>
                当前累计输错密码 {{ shareState.failedAttempts }} 次（本轮剩余 {{ shareState.remainingAttempts }} 次）
              </template>
            </strong>
            <span>每连续输错 5 次冷却递增 5 / 10 / 15 分钟；你作为分享者可随时手动解除限制并清零计数。</span>
          </div>
          <button type="button" class="share-form__unlock-btn" :disabled="shareUnlocking || shareSaving" @click="handleUnlockShareCooldown">
            {{ shareUnlocking ? '解除中…' : '解除冷却限制' }}
          </button>
        </div>

        <label class="share-form__switch">
          <div>
            <strong>允许访客查看原附件</strong>
            <span>关闭后访客仅能阅读在线结构化简历，无法下载原文件</span>
          </div>
          <input v-model="shareForm.allowAttachment" type="checkbox" />
        </label>

        <div v-if="shareState.shareToken" class="share-form__danger-row">
          <button type="button" :disabled="shareSaving" @click="regenerateShareToken">
            <AppIcon name="refresh" :size="14" /> 重置链接（旧链接作废）
          </button>
          <button type="button" class="is-danger" :disabled="shareSaving" @click="handleRevokeShare">
            <AppIcon name="trash" :size="14" /> 彻底撤销分享
          </button>
        </div>

        <p v-if="shareError" class="resumes-page__error" role="alert">{{ shareError }}</p>
      </form>
      <template #footer>
        <AppButton type="plain" :disabled="shareSaving" @click="shareOpen = false">关闭</AppButton>
        <AppButton v-if="shareReady" native-type="submit" form="resume-share-form" :loading="shareSaving">保存分享设置</AppButton>
      </template>
    </AppModal>

    <!-- 删除确认弹窗 -->
    <AppModal v-model="deleteOpen" title="确认删除这份简历？" :placement="isMobile ? 'sheet' : 'dialog'" width="min(440px, 92vw)" :dismissible="!deleting">
      <div class="delete-confirm">
        <p>删除 <strong>{{ deleteTarget?.name }}</strong>（{{ deleteTarget?.targetPosition || '未设置目标岗位' }}）后，关联的原始附件与分享链接也将同步移除，且无法恢复。</p>
      </div>
      <template #footer>
        <AppButton type="plain" :disabled="deleting" @click="deleteOpen = false">取消</AppButton>
        <AppButton type="danger" :loading="deleting" @click="confirmDelete">确认删除</AppButton>
      </template>
    </AppModal>

  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'

const yundu = useYundu()

import ServiceIcon from '@/screen/shared/ui/ServiceIcon.vue'
import { useAppPhone } from '@/screen/shared/composables/useAppPhone'
import feedback from '@/utils/feedback'
import { copyText } from '@/utils/clipboard'
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useMediaQuery } from '@vueuse/core'
import { useAuthStore } from '@/screen/app/store/auth'
import {
  clearResumeShareCooldown,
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
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import { inApp } from '@/screen/shared/native'
import { saveResume as saveResumeFile } from '@/screen/shared/nativeFiles'
import { getToken } from '@/screen/shared/api/token'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import EmptyState from '@/screen/shared/ui/EmptyState.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'
import InkPageTitle from '@/screen/widgets/ink/InkPageTitle.vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

const appPhone = useAppPhone()
const isMobile = useMediaQuery('(max-width: 640px)')
const auth = useAuthStore()
const resumes = ref([])
const loading = ref(true)
const saving = ref(false)
const reparsing = ref(false)
const editOpen = ref(false)
const loadError = ref('')
const editError = ref('')
const draft = reactive({
  id: null,
  name: '',
  phone: '',
  email: '',
  targetPosition: '',
  gender: '',
  age: null,
  workYears: null,
  school: '',
  education: '', fullTime: null,
  techStack: '',
  workExperience: '',
  projectExperience: '',
  rawText: '',
  hasResume: false,
  fileName: ''
})
const editInitialSnapshot = ref('')
const { confirmState, confirm, settle } = useConfirm()

function draftSnapshot() {
  return JSON.stringify({
    id: draft.id,
    name: draft.name,
    phone: draft.phone,
    email: draft.email,
    targetPosition: draft.targetPosition,
    gender: draft.gender,
    age: draft.age,
    workYears: draft.workYears,
    school: draft.school,
    education: draft.education, fullTime: draft.fullTime,
    techStack: draft.techStack,
    workExperience: draft.workExperience,
    projectExperience: draft.projectExperience,
    rawText: draft.rawText,
    hasResume: draft.hasResume,
    fileName: draft.fileName
  })
}

const editDirty = computed(() => editOpen.value && editInitialSnapshot.value !== draftSnapshot())

async function beforeEditClose() {
  if (!editDirty.value) return true
  const ok = await confirm({
    title: '放弃未保存的简历？',
    message: '关闭后，刚才填写的简历内容会丢失。',
    danger: true,
    confirmText: '放弃并关闭'
  })
  if (ok) editInitialSnapshot.value = ''
  return ok
}

// 上传附件生成
const uploadOpen = ref(false)
const uploading = ref(false)
const draggingFile = ref(false)
const uploadFile = ref(null)
const uploadTargetPosition = ref('')
const uploadError = ref('')
const uploadFileInput = ref(null)
const reparseInput = ref(null)
const quickAttachInput = ref(null)
const quickAttachResume = ref(null)

// 分享弹窗
const shareOpen = ref(false)
const shareLoading = ref(false)
const shareReady = ref(false)
let shareSequence = 0
const shareSaving = ref(false)
const shareUnlocking = ref(false)
const shareTarget = ref(null)
const shareError = ref('')
const shareCopied = ref(false)
const showSharePassword = ref(false)
const shareState = reactive({
  enabled: false,
  shareToken: '',
  hasPassword: false,
  allowAttachment: true,
  viewCount: 0,
  failedAttempts: 0,
  cooldownLevel: 0,
  cooldownSeconds: 0,
  cooldownActive: false,
  remainingAttempts: 5
})
const shareForm = reactive({ enabled: true, password: '', clearPassword: false, allowAttachment: true })

let shareCooldownTimer = null
const shareCooldownDisplay = computed(() => {
  const secs = Math.max(0, Math.floor(shareState.cooldownSeconds || 0))
  const m = String(Math.floor(secs / 60)).padStart(2, '0')
  const s = String(secs % 60).padStart(2, '0')
  return `${m}:${s}`
})

function stopShareCooldownTimer() {
  if (shareCooldownTimer != null) {
    window.clearInterval(shareCooldownTimer)
    shareCooldownTimer = null
  }
}

// 删除弹窗
const deleteOpen = ref(false)
const deleting = ref(false)
const deleteTarget = ref(null)

let copyTimer

const shareUrl = computed(() => {
  if (!shareState.shareToken) return ''
  return `${window.location.origin}/resume/share/${shareState.shareToken}`
})

function skills(resume) {
  return String(resume.techStack || '').split(/[,，、|/]/).map((item) => item.trim()).filter(Boolean).slice(0, 6)
}
function excerpt(resume) {
  return resume.projectExperience || resume.workExperience || resume.rawText || '这份简历还没有经历摘要，点击编辑继续完善。'
}
function statusLabel(status) {
  return ({ SUCCESS: '资料已提取', FAILED: '待补充', PENDING: '正在解析' }[status] || '个人档案')
}
function formatDate(value) {
  if (!value) return '刚刚'
  const date = new Date(value)
  return Number.isNaN(date.getTime()) ? '' : new Intl.DateTimeFormat('zh-CN', { year: 'numeric', month: 'short', day: 'numeric' }).format(date)
}
function formatBytes(bytes) {
  if (!bytes) return ''
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 * 1024) return `${(bytes / 1024).toFixed(1)} KB`
  return `${(bytes / (1024 * 1024)).toFixed(2)} MB`
}
async function load() {
  loading.value = true
  loadError.value = ''
  try {
    resumes.value = (await fetchMyResumes()) || []
  } catch (error) {
    loadError.value = error.message || '请稍后重试。'
  } finally {
    loading.value = false
  }
}

function resetDraft() {
  Object.assign(draft, {
    id: null, name: '', phone: '', email: '', targetPosition: '', gender: '',
    age: null, workYears: null, school: '', education: '', fullTime: null, techStack: '',
    workExperience: '', projectExperience: '', rawText: '', hasResume: false, fileName: ''
  })
}

function fillDraft(resume) {
  Object.assign(draft, {
    id: resume.id,
    name: resume.name || '',
    phone: resume.phone || '',
    email: resume.email || '',
    targetPosition: resume.targetPosition || '',
    gender: resume.gender || '',
    age: resume.age ?? null,
    workYears: resume.workYears ?? null,
    school: resume.school || '',
    education: resume.education || '', fullTime: resume.fullTime ?? null,
    techStack: resume.techStack || '',
    workExperience: resume.workExperience || '',
    projectExperience: resume.projectExperience || '',
    rawText: resume.rawText || '',
    hasResume: Boolean(resume.hasResume),
    fileName: resume.fileName || ''
  })
}

function openCreateModal() {
  resetDraft()
  editInitialSnapshot.value = draftSnapshot()
  editError.value = ''
  editOpen.value = true
}

function editResume(resume) {
  fillDraft(resume)
  editInitialSnapshot.value = draftSnapshot()
  editError.value = ''
  editOpen.value = true
}

function validate() {
  if (!/^[\u4e00-\u9fa5A-Za-z·]{2,20}$/.test(draft.name)) return '姓名应为 2-20 位中文或英文'
  if (draft.phone && !/^1[3-9]\d{9}$/.test(draft.phone)) return '手机号码格式不正确'
  if (draft.email && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(draft.email)) return '邮箱格式不正确'
  if (!draft.targetPosition || draft.targetPosition.length > 30) return '请填写 30 字以内的目标岗位'
  return ''
}

async function saveResume() {
  if (saving.value) return
  editError.value = validate()
  if (editError.value) return
  saving.value = true
  try {
    const payload = {
      name: draft.name,
      phone: draft.phone,
      email: draft.email,
      targetPosition: draft.targetPosition,
      gender: draft.gender || null,
      age: draft.age === '' || draft.age == null ? null : Number(draft.age),
      workYears: draft.workYears === '' || draft.workYears == null ? null : Number(draft.workYears),
      school: draft.school,
      education: draft.education, fullTime: draft.fullTime,
      techStack: draft.techStack,
      workExperience: draft.workExperience,
      projectExperience: draft.projectExperience
    }
    if (draft.id) {
      await updateMyResume(draft.id, payload)
      feedback.success('简历资料已保存')
    } else {
      await createMyResume(payload)
      feedback.success('新简历已创建')
    }
    editOpen.value = false
    await load()
  } catch (error) {
    feedback.error(error.message || '简历保存失败')
  } finally {
    saving.value = false
  }
}

// ===== 上传附件直接生成 =====
function openUploadModal() {
  uploadFile.value = null
  uploadTargetPosition.value = ''
  uploadError.value = ''
  draggingFile.value = false
  uploadOpen.value = true
}

function acceptPickedFile(file) {
  uploadError.value = ''
  if (!file) return
  const ext = (file.name.split('.').pop() || '').toLowerCase()
  if (!['pdf', 'doc', 'docx'].includes(ext)) {
    uploadError.value = '仅支持 PDF、DOC、DOCX 格式的简历附件'
    return
  }
  if (file.size > 10 * 1024 * 1024) {
    uploadError.value = '简历附件大小不能超过 10 MB'
    return
  }
  uploadFile.value = file
}

function onPickUploadFile(event) {
  const file = event.target?.files?.[0]
  acceptPickedFile(file)
  if (event.target) event.target.value = ''
}

function onDropFile(event) {
  draggingFile.value = false
  const file = event.dataTransfer?.files?.[0]
  acceptPickedFile(file)
}

async function submitUpload() {
  if (uploading.value) return
  if (!uploadFile.value) {
    uploadError.value = '请先选择一份 PDF / DOC / DOCX 简历附件'
    return
  }
  uploading.value = true
  uploadError.value = ''
  try {
    const fd = new FormData()
    fd.append('file', uploadFile.value)
    if (uploadTargetPosition.value) {
      fd.append('targetPosition', uploadTargetPosition.value)
    }
    const created = await uploadMyResume(fd)
    uploadOpen.value = false
    await load()
    feedback.success('已按附件原文生成简历，你可以核对或继续微调')
    if (created?.id) {
      fillDraft(created)
      editError.value = ''
      editOpen.value = true
    }
  } catch (error) {
    feedback.error(error.message || '附件解析生成失败，请检查文件格式后重试')
  } finally {
    uploading.value = false
  }
}

function triggerQuickAttach(resume) {
  quickAttachResume.value = resume
  quickAttachInput.value?.click()
}

async function handleQuickAttachChange(event) {
  const file = event.target?.files?.[0]
  if (event.target) event.target.value = ''
  if (!file || !quickAttachResume.value) return
  try {
    const fd = new FormData()
    fd.append('file', file)
    fd.append('reparse', 'true')
    await uploadResumeAttachment(quickAttachResume.value.id, fd)
    await load()
    feedback.success('附件已上传并同步更新简历字段')
  } catch (error) {
    feedback.error(error.message || '附件上传失败')
  } finally {
    quickAttachResume.value = null
  }
}

async function handleReparseFile(event) {
  const file = event.target?.files?.[0]
  if (event.target) event.target.value = ''
  if (!file || !draft.id || reparsing.value) return
  reparsing.value = true
  editError.value = ''
  try {
    const fd = new FormData()
    fd.append('file', file)
    fd.append('reparse', 'true')
    const updated = await uploadResumeAttachment(draft.id, fd)
    fillDraft(updated)
    await load()
    feedback.success('已替换附件并按最新原文重新提取')
  } catch (error) {
    feedback.error(error.message || '附件替换失败')
  } finally {
    reparsing.value = false
  }
}

async function previewAttachment(resume) {
  try {
    const account = getToken()
    const blob = await fetchResumeAttachment(resume.id)
    if (inApp) {
      await saveResumeFile(blob, resume.fileName, account)
      feedback.success('简历已保存，可在系统文件中打开')
      return
    }
    const url = URL.createObjectURL(blob)
    window.open(url, '_blank', 'noopener,noreferrer')
    window.setTimeout(() => URL.revokeObjectURL(url), 60000)
  } catch (error) {
    feedback.error(error.message || '附件读取失败')
  }
}

// ===== 分享链接与密码设置 =====
async function openShareModal(resume) {
  if (!resume || shareSaving.value || shareUnlocking.value) return
  const requestId = ++shareSequence
  shareReady.value = false
  applyShareState(null)
  shareForm.enabled = false
  shareForm.allowAttachment = false
  shareTarget.value = resume
  shareError.value = ''
  shareCopied.value = false
  showSharePassword.value = false
  shareForm.password = ''
  shareForm.clearPassword = false
  shareOpen.value = true
  shareLoading.value = true
  try {
    const info = await fetchResumeShare(resume.id)
    if (requestId !== shareSequence || shareTarget.value?.id !== resume.id) return
    if (!info || typeof info !== 'object') throw new Error('分享设置不可用')
    applyShareState(info)
    shareReady.value = true
    // 初次打开且尚未开启时，默认勾选开启便于一步生成
    shareForm.enabled = info.shareToken ? Boolean(info.enabled) : true
    shareForm.allowAttachment = info.allowAttachment !== false
  } catch (error) {
    if (requestId === shareSequence) shareError.value = error.message || '加载分享设置失败'
  } finally {
    if (requestId === shareSequence) shareLoading.value = false
  }
}

function applyShareState(info) {
  shareState.enabled = Boolean(info?.enabled)
  shareState.shareToken = info?.shareToken || ''
  shareState.hasPassword = Boolean(info?.hasPassword)
  shareState.allowAttachment = info?.allowAttachment !== false
  shareState.viewCount = Number(info?.viewCount || 0)
  shareState.failedAttempts = Number(info?.failedAttempts || 0)
  shareState.cooldownLevel = Number(info?.cooldownLevel || 0)
  shareState.cooldownSeconds = Math.max(0, Number(info?.cooldownSeconds || 0))
  shareState.cooldownActive = Boolean(info?.cooldownActive) && shareState.cooldownSeconds > 0
  shareState.remainingAttempts = info?.remainingAttempts != null ? Number(info.remainingAttempts) : 5
  stopShareCooldownTimer()
  if (shareState.cooldownActive) {
    shareCooldownTimer = window.setInterval(() => {
      if (shareState.cooldownSeconds <= 1) {
        shareState.cooldownSeconds = 0
        shareState.cooldownActive = false
        stopShareCooldownTimer()
      } else {
        shareState.cooldownSeconds -= 1
      }
    }, 1000)
  }
}

async function handleUnlockShareCooldown() {
  if (!shareTarget.value || shareUnlocking.value) return
  shareUnlocking.value = true
  shareError.value = ''
  try {
    const updated = await clearResumeShareCooldown(shareTarget.value.id)
    applyShareState(updated)
    await load()
    feedback.success('已解除该分享链接的密码冷却限制')
  } catch (error) {
    feedback.error(error.message || '解除冷却限制失败')
  } finally {
    shareUnlocking.value = false
  }
}

function markClearPassword() {
  shareForm.password = ''
  shareForm.clearPassword = true
}

async function submitShare() {
  if (!shareReady.value || !shareTarget.value || shareSaving.value) return
  if (shareForm.password && (shareForm.password.length < 4 || shareForm.password.length > 32)) {
    shareError.value = '访问密码长度需在 4 到 32 位之间'
    return
  }
  shareSaving.value = true
  shareError.value = ''
  try {
    const saved = await saveResumeShare(shareTarget.value.id, {
      enabled: shareForm.enabled,
      allowAttachment: shareForm.allowAttachment,
      password: shareForm.password || undefined,
      clearPassword: shareForm.clearPassword
    })
    applyShareState(saved)
    shareForm.password = ''
    shareForm.clearPassword = false
    await load()
    feedback.success(saved.enabled ? '分享链接设置已保存' : '已关闭简历分享')
  } catch (error) {
    feedback.error(error.message || '保存分享设置失败')
  } finally {
    shareSaving.value = false
  }
}

async function regenerateShareToken() {
  if (!shareReady.value || !shareTarget.value || shareSaving.value) return
  shareSaving.value = true
  shareError.value = ''
  try {
    const saved = await saveResumeShare(shareTarget.value.id, {
      enabled: true,
      allowAttachment: shareForm.allowAttachment,
      regenerateToken: true
    })
    applyShareState(saved)
    shareForm.enabled = true
    await load()
    feedback.success('已生成全新分享链接，旧链接已失效')
  } catch (error) {
    feedback.error(error.message || '重置链接失败')
  } finally {
    shareSaving.value = false
  }
}

async function handleRevokeShare() {
  if (!shareReady.value || !shareTarget.value || shareSaving.value) return
  shareSaving.value = true
  shareError.value = ''
  try {
    const reset = await revokeResumeShare(shareTarget.value.id)
    applyShareState(reset)
    shareForm.enabled = false
    shareForm.password = ''
    shareForm.clearPassword = false
    await load()
    feedback.success('已撤销分享链接')
  } catch (error) {
    feedback.error(error.message || '撤销分享失败')
  } finally {
    shareSaving.value = false
  }
}

async function copyShareUrl() {
  if (!shareUrl.value) return
  if (await copyText(shareUrl.value)) {
    shareCopied.value = true
    window.clearTimeout(copyTimer)
    copyTimer = window.setTimeout(() => { shareCopied.value = false }, 2200)
    feedback.success('分享链接已复制')
  } else {
    feedback.error('自动复制失败，请手动选中链接复制')
  }
}

// ===== 删除简历 =====
function openDeleteModal(resume) {
  deleteTarget.value = resume
  deleteOpen.value = true
}

async function confirmDelete() {
  if (!deleteTarget.value || deleting.value) return
  deleting.value = true
  try {
    await deleteMyResume(deleteTarget.value.id)
    deleteOpen.value = false
    deleteTarget.value = null
    await load()
    feedback.success('简历已删除')
  } catch (error) {
    feedback.error(error.message || '删除简历失败')
  } finally {
    deleting.value = false
  }
}

onMounted(load)
onBeforeUnmount(() => {
  window.clearTimeout(copyTimer)
  stopShareCooldownTimer()
})
</script>

<style scoped>
.resumes-page.page-container {
  max-width: 940px;
  padding-block: clamp(34px, 7vw, 82px) 70px;
}

.sr-only {
  position: absolute;
  width: 1px;
  height: 1px;
  padding: 0;
  margin: -1px;
  overflow: hidden;
  clip: rect(0, 0, 0, 0);
  white-space: nowrap;
  border: 0;
}

.resumes-page__header {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 16px;
  padding-bottom: 24px;
  border-bottom: 1px solid var(--portal-border);
}

.resumes-page__header h1 {
  font-family: var(--portal-serif);
  font-size: clamp(36px, 5vw, 55px);
  font-weight: 600;
  line-height: 1.25;
}

.resumes-page__header > div > span {
  display: block;
  margin-top: 10px;
  color: var(--portal-muted);
  font-size: 15px;
}

.resumes-page__actions {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.resumes-page__action,
.resumes-page__ai,
.resume-card footer button {
  display: inline-flex;
  min-height: 42px;
  padding-inline: 14px;
  align-items: center;
  justify-content: center;
  gap: 7px;
  color: var(--portal-text);
  background: var(--portal-surface);
  border: 1px solid var(--portal-border);
  border-radius: 999px;
  font-size: 14px;
  cursor: pointer;
}

.resumes-page__action.is-primary,
.resume-card footer button.is-primary {
  color: var(--portal-on-primary);
  background: var(--portal-primary);
  border-color: var(--portal-primary);
}

.resumes-page__action.is-primary:hover,
.resume-card footer button.is-primary:hover {
  background: var(--portal-primary-hover);
}

.resumes-page__action:not(.is-primary):hover,
.resumes-page__ai:hover,
.resume-card footer button:not(.is-primary):not(.is-danger):hover {
  background: var(--portal-soft);
}

.resume-card footer button.is-danger {
  color: var(--screen-color-danger);
  border-color: color-mix(in srgb, var(--screen-color-danger) 28%, var(--portal-border));
}

.resume-card footer button.is-danger:hover {
  background: var(--screen-color-danger-soft);
}

.resumes-page__tips {
  display: flex;
  align-items: center;
  gap: 8px;
  padding-block: 16px 20px;
  color: var(--portal-muted);
  font-size: 13px;
}

.resumes-page__email-help {
  margin: 12px 0 0;
  color: var(--portal-muted, var(--screen-text-secondary));
  font-size: 13px;
  text-wrap: pretty;
}
.resumes-page__email-help a {
  color: var(--portal-accent, var(--screen-color-primary));
  text-decoration: underline;
  text-underline-offset: 3px;
}
.resumes-page__empty-actions {
  display: flex;
  flex-wrap: wrap;
  gap: 10px;
  justify-content: center;
}

.resumes-page__skeletons,
.resumes-page__grid {
  display: grid;
  min-width: 0;
  gap: 12px;
}

.resumes-page__grid { --sliding-highlight-background: var(--portal-accent-soft); }

.resume-card {
  min-width: 0;
  padding-block: 19px 24px;
  border-bottom: 1px solid var(--portal-border);
}

.resume-card header {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 12px;
}

.resume-card__portrait { outline: 1px solid transparent; outline-offset: 4px; }
.resume-card:focus-within .resume-card__portrait { outline-color: var(--portal-accent); }

.resume-card__heading h2 {
  font-family: var(--portal-serif);
  font-size: 22px;
  font-weight: 600;
  overflow-wrap: anywhere;
}

.resume-card__heading p,
.resume-card__meta {
  color: var(--portal-muted);
  font-size: 14px;
  overflow-wrap: anywhere;
}

.resume-card__badges {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
  justify-content: flex-end;
}

.resume-card__status,
.resume-card__share-badge {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px 9px;
  border-radius: 999px;
  font-size: 12px;
  white-space: nowrap;
}

.resume-card__status {
  color: var(--portal-accent);
  background: var(--portal-accent-soft);
}

.resume-card__share-badge {
  color: var(--screen-color-success);
  background: color-mix(in srgb, var(--screen-color-success) 14%, transparent);
}

.resume-card__share-badge.is-locked {
  color: var(--portal-accent);
  background: color-mix(in srgb, var(--portal-accent) 14%, transparent);
}

.resume-card__meta {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 7px 16px;
  margin-top: 14px;
}

.resume-card__meta span { min-width: 0; display: inline-flex; align-items: center; gap: 5px; }
.resume-card__file-pill {
  padding: 2px 9px;
  border-radius: 999px;
  background: var(--portal-soft);
  font-size: 12px;
  color: var(--portal-text);
}

.resume-card__skills { display: flex; margin-top: 12px; gap: 6px; flex-wrap: wrap; }
.resume-card__skills span { padding: 3px 9px; color: var(--portal-muted); background: var(--portal-soft); border-radius: 999px; font-size: 12px; overflow-wrap: anywhere; }

.resume-card__excerpt {
  display: -webkit-box;
  margin-top: 13px;
  overflow: hidden;
  color: var(--portal-text);
  font-size: 14px;
  line-height: 1.75;
  overflow-wrap: anywhere;
  white-space: pre-line;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 3;
}

.resume-card footer {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-top: 17px;
  flex-wrap: wrap;
}

.resume-card footer > span { color: var(--portal-muted); font-size: 13px; }
.resume-card__btns { display: flex; gap: 8px; flex-wrap: wrap; }

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .resumes-page__header {
  border-bottom: 3px double var(--portal-border);
}
html:not([data-portal-theme='tech']) .resume-card:focus-within {
  border-bottom-color: var(--portal-accent);
}

.resumes-page__empty-icon { color: var(--portal-accent); font-size: 42px; }

.resumes-page__error {
  display: flex;
  align-items: baseline;
  gap: 8px;
  margin-top: 12px;
  padding: 10px 12px;
  color: var(--screen-color-danger);
  background: var(--screen-color-danger-soft);
  border-radius: 8px;
  font-size: 13px;
}

/* 上传区 */
.resume-upload { display: grid; gap: 16px; }
.resume-upload__dropzone {
  display: grid;
  justify-items: center;
  gap: 8px;
  padding: 28px 18px;
  text-align: center;
  border: 1.5px dashed var(--portal-border);
  border-radius: 12px;
  background: var(--portal-soft);
  color: var(--portal-text);
  cursor: pointer;
}
.resume-upload__dropzone:hover,
.resume-upload__dropzone.is-dragging,
.resume-upload__dropzone.has-file {
  border-color: var(--portal-accent);
  background: var(--portal-accent-soft);
}
.resume-upload__dropzone strong { font-size: 15px; overflow-wrap: anywhere; }
.resume-upload__dropzone p { margin: 0; font-size: 13px; color: var(--portal-muted); }
.resume-upload__field { display: grid; gap: 6px; }
.resume-upload__field span { font-size: 14px; font-weight: 500; color: var(--portal-text); }
.resume-upload__field input {
  width: 100%;
  min-height: 44px;
  padding: 9px 12px;
  color: var(--portal-text);
  background: var(--portal-soft);
  border: 1px solid var(--portal-border);
  border-radius: 8px;
  font-size: 15px;
}

/* 表单 */
.resume-form,
.resume-form__row { display: grid; gap: 14px; }
.resume-form label { display: grid; gap: 6px; }
.resume-form label > span { color: var(--portal-text); font-size: 14px; font-weight: 500; }
.resume-form input,
.resume-form select,
.resume-form textarea {
  width: 100%;
  min-height: 42px;
  padding: 9px 12px;
  color: var(--portal-text);
  background: var(--portal-soft);
  border: 1px solid transparent;
  border-radius: 8px;
  font-size: 15px;
}
.resume-form textarea { resize: vertical; line-height: 1.65; }
.resume-form :is(input, select, textarea):focus { border-color: var(--portal-accent); outline: 0; }
.resume-form textarea::placeholder { color: var(--portal-muted); }

.resume-form__attach-bar {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  flex-wrap: wrap;
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--portal-soft);
  border: 1px solid var(--portal-border);
  font-size: 13px;
}
.resume-form__attach-info { display: inline-flex; align-items: center; gap: 6px; color: var(--portal-text); min-width: 0; overflow-wrap: anywhere; }
.resume-form__attach-actions { display: flex; gap: 8px; flex-wrap: wrap; }
.resume-form__attach-actions button {
  padding: 5px 11px;
  border-radius: 999px;
  border: 1px solid var(--portal-border);
  background: var(--portal-surface);
  color: var(--portal-accent);
  font-size: 12px;
  cursor: pointer;
}
.resume-form__attach-actions button:hover { background: var(--portal-accent-soft); }

.resume-form__raw {
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--portal-soft);
  border: 1px solid var(--portal-border);
  font-size: 13px;
}
.resume-form__raw summary { cursor: pointer; color: var(--portal-accent); font-weight: 500; }
.resume-form__raw pre {
  margin: 10px 0 0;
  max-height: 220px;
  overflow: auto;
  white-space: pre-wrap;
  word-break: break-word;
  font-family: inherit;
  font-size: 13px;
  line-height: 1.65;
  color: var(--portal-text);
}

/* 分享弹窗 */
.share-form { display: grid; gap: 16px; }
.share-form__summary {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 10px 14px;
  border-radius: 10px;
  background: var(--portal-soft);
  border: 1px solid var(--portal-border);
}
.share-form__summary strong { display: block; font-size: 15px; color: var(--portal-text); }
.share-form__summary span { font-size: 12px; color: var(--portal-muted); }
.share-form__views { font-weight: 500; color: var(--portal-accent) !important; }

.share-form__switch {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  padding: 10px 12px;
  border-radius: 10px;
  border: 1px solid var(--portal-border);
  background: var(--portal-surface);
  cursor: pointer;
}
.share-form__switch strong { display: block; font-size: 14px; color: var(--portal-text); }
.share-form__switch span { display: block; margin-top: 2px; font-size: 12px; color: var(--portal-muted); }
.share-form__switch input[type='checkbox'] { width: 18px; height: 18px; accent-color: var(--portal-accent); flex: none; }

.share-form__link-box { display: grid; gap: 6px; }
.share-form__link-label { font-size: 13px; font-weight: 500; color: var(--portal-text); }
.share-form__link-row { display: flex; gap: 6px; align-items: stretch; }
.share-form__link-row input {
  flex: 1 1 auto;
  min-width: 0;
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid var(--portal-border);
  background: var(--portal-soft);
  color: var(--portal-text);
  font-size: 13px;
}
.share-form__link-row button,
.share-form__preview {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 0 12px;
  border-radius: 8px;
  border: 1px solid var(--portal-border);
  background: var(--portal-surface);
  color: var(--portal-text);
  font-size: 13px;
  white-space: nowrap;
  cursor: pointer;
}
.share-form__link-row button:hover,
.share-form__preview:hover { background: var(--portal-soft); color: var(--portal-accent); }

.share-form__password { display: grid; gap: 8px; }
.share-form__password-head { display: flex; align-items: center; justify-content: space-between; font-size: 13px; font-weight: 500; }
.share-form__pill {
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 12px;
  color: var(--portal-muted);
  background: var(--portal-soft);
}
.share-form__pill.is-locked {
  color: var(--portal-accent);
  background: var(--portal-accent-soft);
}
.share-form__password-row { display: flex; gap: 6px; align-items: center; }
.share-form__password-row input {
  flex: 1 1 auto;
  min-width: 0;
  min-height: 40px;
  padding: 8px 10px;
  border-radius: 8px;
  border: 1px solid var(--portal-border);
  background: var(--portal-soft);
  color: var(--portal-text);
  font-size: 14px;
}
.share-form__icon-btn,
.share-form__clear-btn {
  min-height: 40px;
  padding: 0 10px;
  border-radius: 8px;
  border: 1px solid var(--portal-border);
  background: var(--portal-surface);
  color: var(--portal-text);
  font-size: 13px;
  cursor: pointer;
  white-space: nowrap;
}
.share-form__clear-btn { color: var(--screen-color-danger); }

.share-form__danger-row {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
  padding-top: 8px;
  border-top: 1px solid var(--portal-border);
}
.share-form__danger-row button {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  padding: 6px 10px;
  border-radius: 8px;
  border: 1px solid transparent;
  background: transparent;
  color: var(--portal-muted);
  font-size: 13px;
  cursor: pointer;
}
.share-form__danger-row button:hover { color: var(--portal-text); background: var(--portal-soft); }
.share-form__danger-row button.is-danger { color: var(--screen-color-danger); }
.share-form__danger-row button.is-danger:hover { background: var(--screen-color-danger-soft); }

.delete-confirm p { margin: 0; line-height: 1.7; font-size: 14px; color: var(--portal-text); }

html[data-portal-theme='tech'] .resumes-page__header h1,
html[data-portal-theme='tech'] .resume-card__heading h2 {
  font-family: var(--portal-sans);
}
html[data-portal-theme='tech'] .resumes-page__header {
  border-bottom-color: color-mix(in srgb, var(--portal-accent) 55%, var(--portal-border));
}
html[data-portal-theme='tech'] .resumes-page__action,
html[data-portal-theme='tech'] .resumes-page__ai,
html[data-portal-theme='tech'] .resume-card footer button { border-radius: 7px; }
html[data-portal-theme='tech'] .resumes-page__action.is-primary,
html[data-portal-theme='tech'] .resume-card footer button.is-primary {
  color: var(--portal-bg);
  background: var(--portal-accent);
  border-color: var(--portal-accent);
}
html[data-portal-theme='tech'] .resumes-page__action.is-primary:hover,
html[data-portal-theme='tech'] .resume-card footer button.is-primary:hover {
  background: color-mix(in srgb, var(--portal-accent) 88%, white);
}
html[data-portal-theme='tech'] .resume-card {
  padding-inline: clamp(12px, 3vw, 19px);
  background: color-mix(in srgb, var(--portal-surface) 55%, transparent);
  border-inline-start: 2px solid var(--portal-border);
  border-radius: 0 8px 8px 0;
}
html[data-portal-theme='tech'] .resume-card:focus-within {
  border-inline-start-color: var(--portal-accent);
}
html[data-portal-theme='tech'] .resume-card footer > span { font-family: var(--portal-mono); }
html[data-portal-theme='tech'] .resume-form :is(input, select, textarea):not(:focus) { border-color: var(--portal-border); }

.resume-card__cooldown-badge {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 8px;
  border-radius: 999px;
  font-size: 11px;
  font-weight: 600;
  color: var(--screen-color-warning, #b45309);
  background: color-mix(in srgb, var(--screen-color-warning, #b45309) 14%, transparent);
  border: 1px solid color-mix(in srgb, var(--screen-color-warning, #b45309) 34%, transparent);
}
.share-form__cooldown {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 12px 14px;
  border-radius: 10px;
  border: 1px solid color-mix(in srgb, var(--screen-color-warning, #b45309) 38%, transparent);
  background: color-mix(in srgb, var(--screen-color-warning, #b45309) 9%, transparent);
}
.share-form__cooldown-copy {
  display: grid;
  gap: 3px;
  min-width: 0;
}
.share-form__cooldown-copy strong {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--screen-color-warning, #b45309);
  font-size: 13px;
  font-variant-numeric: tabular-nums;
}
.share-form__cooldown-copy span {
  color: var(--portal-muted);
  font-size: 12px;
  line-height: 1.45;
}
.share-form__unlock-btn {
  flex: 0 0 auto;
  min-height: 34px;
  padding: 0 12px;
  border-radius: 8px;
  border: 1px solid color-mix(in srgb, var(--screen-color-warning, #b45309) 55%, transparent);
  background: var(--portal-surface);
  color: var(--screen-color-warning, #b45309);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
  white-space: nowrap;
}
.share-form__unlock-btn:hover:not(:disabled) {
  background: color-mix(in srgb, var(--screen-color-warning, #b45309) 14%, var(--portal-surface));
}
.share-form__unlock-btn:disabled {
  opacity: .55;
  cursor: not-allowed;
}

@media (min-width: 700px) {
  .resume-form__row { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .resume-form__row--triple { grid-template-columns: repeat(3, minmax(0, 1fr)); }
}
@media (max-width: 640px) {
  .resumes-page.page-container {
    padding-block: 22px calc(32px + var(--portal-dock-space, 0px));
  }
  .resumes-page__header {
    align-items: stretch;
    gap: 14px;
    padding-bottom: 18px;
  }
  .resumes-page__actions {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    width: 100%;
    gap: 8px;
  }
  .resumes-page__action.is-primary {
    grid-column: 1 / -1;
    min-height: 46px;
    font-weight: 600;
  }
  .resumes-page__action,
  .resumes-page__ai {
    min-height: 44px;
    padding-inline: 12px;
    font-size: 13.5px;
  }
  .resume-card {
    padding: 16px 14px 18px;
    border-radius: 14px;
    border: 1px solid var(--portal-border);
    background: var(--portal-surface);
  }
  .resume-card header {
    grid-template-columns: auto minmax(0, 1fr);
    gap: 10px 12px;
  }
  .resume-card__heading h2 { font-size: 19px; }
  .resume-card__badges {
    grid-column: 1 / -1;
    justify-content: flex-start;
  }
  .resume-card footer {
    align-items: stretch;
    flex-direction: column;
    gap: 12px;
    padding-top: 12px;
    border-top: 1px dashed var(--portal-border);
  }
  .resume-card__btns {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 8px;
    width: 100%;
  }
  .resume-card footer button {
    width: 100%;
    min-height: 42px;
    padding-inline: 10px;
    font-size: 13.5px;
    border-radius: 10px;
  }
  .resume-upload__dropzone { padding: 22px 14px; }
  .resume-upload__field input,
  .resume-form input,
  .resume-form select,
  .resume-form textarea,
  .share-form__password-row input {
    font-size: 16px;
  }
  .resume-form__attach-bar {
    flex-direction: column;
    align-items: stretch;
  }
  .resume-form__attach-actions {
    display: grid;
    grid-template-columns: repeat(auto-fit, minmax(120px, 1fr));
  }
  .resume-form__attach-actions button {
    min-height: 38px;
    justify-content: center;
  }
  .share-form__link-row {
    display: grid;
    grid-template-columns: repeat(2, minmax(0, 1fr));
    gap: 8px;
  }
  .share-form__link-row input {
    grid-column: 1 / -1;
    min-height: 42px;
  }
  .share-form__link-row button,
  .share-form__preview {
    min-height: 42px;
    justify-content: center;
  }
  .share-form__password-row {
    flex-wrap: wrap;
  }
  .share-form__password-row input {
    flex: 1 1 calc(100% - 52px);
    min-height: 44px;
  }
  .share-form__icon-btn {
    min-height: 44px;
    min-width: 44px;
  }
  .share-form__clear-btn {
    flex: 1 0 100%;
    min-height: 40px;
  }
  .share-form__danger-row {
    flex-direction: column;
    align-items: stretch;
  }
  .share-form__danger-row button {
    min-height: 40px;
    justify-content: center;
    border-color: var(--portal-border);
  }
}

html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.resume-card,.resumes-page__tips) {
  border: 1px solid var(--portal-border);
  border-radius: 20px;
  box-shadow: 0 4px 16px rgb(34 38 80 / 3%);
  background-color: var(--portal-surface);
}

</style>
