<template>
  <div class="vx-page vx-profile-page profile-page">
    <VxTopBar mode="detail" title="个人资料" back-label="返回我的" :edge-fade="edgeFade">
      <template #actions>
        <button
          type="button"
          class="vx-save-pill vx-tap"
          :class="{ 'is-saved': savedFlash }"
          :disabled="saving || loading"
          :aria-label="saving ? '保存中' : savedFlash ? '已保存' : '保存'"
          @click="saveAll"
        >
          <VxIcon name="check" :size="21" />
        </button>
      </template>
    </VxTopBar>

    <div v-if="loading" class="vx-skel-col">
      <div class="vx-skel" style="height: 224px; border-radius: 28px;"></div>
      <div class="vx-skel" style="height: 210px; border-radius: 26px; margin-top: 18px;"></div>
    </div>

    <template v-else>
      <VxLegacy v-if="profileGuide && guideStage !== 'security'">
        <WelcomeGuideBubble
          title="修改个人资料"
          hint-id="profile-guide-edit-hint"
          hint="这里可以修改昵称、性别和个性签名。需要添加邮箱、密码或管理第三方登录时，可以前往账户安全。"
          @dismiss="dismissProfileGuide"
        >
          <button type="button" class="profile-guide__next" @click="editGuidedProfile">开始编辑</button>
          <button v-if="guideStage === 'profile'" type="button" class="profile-guide__next" @click="router.push({ path: '/me', query: { tab: 'security' } })">去账户安全</button>
        </WelcomeGuideBubble>
      </VxLegacy>

      <!-- 实时名片预览卡 -->
      <div class="vx-card-hero vx-namecard">
        <div class="vx-nc-cover"></div>
        <div class="vx-nc-body">
          <div class="vx-nc-av-row">
            <button type="button" class="vx-tap" aria-label="查看头像" @click="openAvatarViewer">
              <VxAvatar :src="form.avatar" :name="form.nickName || '你'" :size="78" class="vx-nc-av" />
            </button>
            <button type="button" class="vx-btn-soft sm vx-tap" :disabled="uploadingAvatar" @click="avatarInputRef?.click()">
              {{ uploadingAvatar ? '上传中…' : '换头像' }}
            </button>
          </div>
          <h2 class="vx-headline vx-nc-name">{{ form.nickName || '还没有昵称' }}</h2>
          <p class="vx-callout vx-nc-sig">{{ form.signature || '写一句近况，大家在名片上能看到' }}</p>
        </div>
      </div>

      <!-- 基础资料编辑卡 -->
      <form class="profile-form" @submit.prevent="saveAll">
        <div class="vx-card vx-form-card">
          <label class="vx-inline-row">
            <span class="vx-callout vx-ir-label">昵称</span>
            <input ref="nickNameInput" v-model.trim="form.nickName" type="text" maxlength="30" autocomplete="name" placeholder="输入昵称" class="vx-ir-input" />
          </label>

          <label class="vx-inline-row">
            <span class="vx-callout vx-ir-label">签名</span>
            <input v-model.trim="form.signature" type="text" maxlength="200" placeholder="写点最近的心情" class="vx-ir-input" />
          </label>

          <div class="vx-inline-row">
            <span class="vx-callout vx-ir-label">性别</span>
            <div class="vx-sex-pills" role="group" aria-label="性别">
              <button
                v-for="opt in sexOptions"
                :key="opt.value"
                type="button"
                class="vx-sex-pill vx-tap"
                :aria-pressed="form.sex === opt.value"
                :class="{ 'is-active': form.sex === opt.value }"
                @click="form.sex = opt.value"
              >
                {{ opt.label }}
              </button>
            </div>
          </div>

          <label class="vx-inline-row">
            <span class="vx-callout vx-ir-label">手机</span>
            <input v-model.trim="form.phonenumber" type="tel" inputmode="numeric" maxlength="11" autocomplete="tel" placeholder="选填，11 位手机号" class="vx-ir-input" />
          </label>
        </div>

        <!-- 实时拍一拍预览气泡 + 输入 -->
        <div class="vx-pat-preview">
          <span class="vx-pat-pill">{{ patPreviewText }}</span>
        </div>

        <div class="vx-card vx-form-card">
          <label class="vx-inline-row">
            <span class="vx-callout vx-ir-label">拍一拍</span>
            <input v-model.trim="form.patSuffix" type="text" maxlength="50" placeholder="例如 的登山包" class="vx-ir-input" />
          </label>
        </div>

        <p v-if="profileError" class="vx-field-err" role="alert" style="margin-top: 10px;">{{ profileError }}</p>
        <button type="submit" :disabled="saving || loading" class="vx-btn-solid vx-tap vx-profile-submit">
          {{ saving ? '保存中…' : savedFlash ? '已保存' : '保存修改' }}
        </button>
      </form>
    </template>

    <input ref="avatarInputRef" type="file" accept="image/jpeg,image/png,image/webp" hidden @change="onPickAvatar" />

    <VxLegacy>
      <ImageLightbox
        preview-size="s"
        :visible="avatarPreview"
        :urls="currentAvatarUrl ? [currentAvatarUrl] : []"
        alt="我的头像"
        @close="avatarPreview = false"
      >
        <template #actions>
          <button type="button" class="vx-btn-soft sm" :disabled="uploadingAvatar" @click="avatarInputRef?.click()">
            {{ uploadingAvatar ? '上传中…' : '更换头像' }}
          </button>
        </template>
      </ImageLightbox>
    </VxLegacy>
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { fetchProfile, updateProfile, uploadAvatar } from '@/screen/entities/user/api'
import { fetchImUserProfile, updateImUserProfile } from '@/screen/entities/im/api'
import { useProfileGuide } from '@/screen/features/user-auth/profileGuide'
import WelcomeGuideBubble from '@/screen/features/user-auth/WelcomeGuideBubble.vue'
import { squareCropAvatar } from '@/screen/shared/media/avatarCrop'
import { resolveAvatarUrl } from '@/screen/shared/media/avatarUrl'
import ImageLightbox from '@/screen/shared/ui/ImageLightbox.vue'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxLegacy from '../components/VxLegacy.vue'
import { useLeaveGuard } from '../composables/useBackLayer'

defineProps({ edgeFade: { type: Number, default: 0 } })

const router = useRouter()
const auth = useAuthStore()
const { active: profileGuide, stage: guideStage, beginProfile, dismiss: dismissProfileGuide } = useProfileGuide()

const loading = ref(true)
const saving = ref(false)
const savedFlash = ref(false)
const uploadingAvatar = ref(false)
const avatarPreview = ref(false)
const profileError = ref('')
const avatarInputRef = ref(null)
const nickNameInput = ref(null)

const form = reactive({
  avatar: '',
  nickName: '',
  phonenumber: '',
  sex: '2',
  signature: '',
  patSuffix: ''
})
const initialSnapshot = ref('')

function profileSnapshot() {
  return JSON.stringify({
    avatar: form.avatar,
    nickName: form.nickName,
    phonenumber: form.phonenumber,
    sex: form.sex,
    signature: form.signature,
    patSuffix: form.patSuffix
  })
}

const isDirty = computed(() => !loading.value && initialSnapshot.value !== profileSnapshot())

useLeaveGuard(() => isDirty.value, {
  title: '放弃未保存的资料？',
  desc: '离开后，刚才修改的个人资料不会保存。',
  confirmLabel: '放弃并离开',
  cancelLabel: '继续编辑'
})

const sexOptions = [
  { value: '0', label: '男' },
  { value: '1', label: '女' },
  { value: '2', label: '不说' }
]

const currentAvatarUrl = computed(() => resolveAvatarUrl(form.avatar || auth.userInfo?.avatar || ''))

const patPreviewText = computed(() => {
  const name = form.nickName || auth.userInfo?.nickName || '你'
  return `朋友拍了拍${name}${form.patSuffix ? form.patSuffix : ''}`
})

function editGuidedProfile() {
  beginProfile()
  nickNameInput.value?.focus()
}

function openAvatarViewer() {
  if (currentAvatarUrl.value) avatarPreview.value = true
  else avatarInputRef.value?.click()
}

async function onPickAvatar(e) {
  const file = e.target.files?.[0]
  e.target.value = ''
  if (!file) return
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) {
    feedback.warning('请上传 jpg、png 或 webp 图片')
    return
  }
  if (file.size > 10 * 1024 * 1024) {
    feedback.warning('头像大小不能超过 10MB')
    return
  }
  uploadingAvatar.value = true
  profileError.value = ''
  try {
    const cropped = await squareCropAvatar(file)
    const res = await uploadAvatar(cropped)
    form.avatar = res?.imgUrl || form.avatar
    await auth.fetchUser()
    initialSnapshot.value = profileSnapshot()
    feedback.success('头像已更新')
    avatarPreview.value = false
  } catch (err) {
    feedback.error(err?.message || '上传头像失败')
  } finally {
    uploadingAvatar.value = false
  }
}

function validateProfile() {
  if (!form.nickName || form.nickName.length > 30) return '姓名或昵称长度应为 1-30 个字符'
  if (form.phonenumber && !/^1[3-9]\d{9}$/.test(form.phonenumber)) return '手机号码格式不正确'
  return ''
}

async function saveAll() {
  if (saving.value) return
  profileError.value = validateProfile()
  if (profileError.value) {
    feedback.error(profileError.value)
    return
  }
  saving.value = true
  try {
    await Promise.all([
      updateProfile({ nickName: form.nickName, phonenumber: form.phonenumber, sex: form.sex }),
      updateImUserProfile({ signature: form.signature, patSuffix: form.patSuffix })
    ])
    await auth.fetchUser()
    initialSnapshot.value = profileSnapshot()
    savedFlash.value = true
    setTimeout(() => { savedFlash.value = false }, 1800)
  } catch (err) {
    feedback.error(err?.message || '保存失败')
  } finally {
    saving.value = false
  }
}

onMounted(async () => {
  loading.value = true
  try {
    const uid = auth.userInfo?.userId
    const [profRes, imRes] = await Promise.allSettled([
      fetchProfile(),
      uid ? fetchImUserProfile(uid) : Promise.resolve(null)
    ])
    const u = (profRes.status === 'fulfilled' ? (profRes.value?.data || profRes.value?.user || profRes.value) : null) || auth.userInfo || {}
    form.avatar = u.avatar || auth.userInfo?.avatar || ''
    form.nickName = u.nickName || auth.userInfo?.nickName || ''
    form.phonenumber = u.phonenumber || ''
    form.sex = ['0', '1', '2'].includes(String(u.sex)) ? String(u.sex) : '2'
    if (imRes.status === 'fulfilled' && imRes.value) {
      form.signature = imRes.value.signature || ''
      form.patSuffix = imRes.value.patSuffix || ''
    }
    initialSnapshot.value = profileSnapshot()
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.vx-profile-submit {
  width: 100%;
  margin: 20px 0 4px;
}
.vx-save-pill {
  display: grid;
  place-items: center;
  width: 44px;
  height: 44px;
  padding: 0;
  border-radius: 22px;
  background: var(--btn);
  color: var(--ink);
  font-size: 15px;
  font-weight: 600;
  transition: background 0.2s ease;
}

.vx-save-pill.is-saved {
  color: var(--solidT);
  background: var(--ok);
}

.vx-skel-col {
  display: flex;
  flex-direction: column;
}

/* 实时名片预览卡 */
.vx-namecard {
  overflow: hidden;
  padding: 0;
  margin-bottom: 18px;
}

.vx-nc-cover {
  height:112px;
  background:linear-gradient(#19224112,#0a163f5c),url("/images/liquid/A1.jpg") center 48%/cover;
  filter:var(--lg-filter);
  opacity:var(--lg-texture);
}

.vx-nc-body {
  padding: 0 20px 20px;
}

.vx-nc-av-row {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  margin-top: -40px;
  margin-bottom: 12px;
}

.vx-nc-av {
  box-shadow: 0 0 0 4px var(--card);
}

.vx-nc-name {
  margin: 0 0 4px;
}

.vx-nc-sig {
  margin: 0;
  color: var(--sub);
}

/* 表单分组卡 */
.vx-form-card {
  padding: 6px 18px;
  display: flex;
  flex-direction: column;
}

.vx-inline-row {
  min-height: 54px;
  display: grid;
  grid-template-columns: 68px minmax(0, 1fr);
  align-items: center;
  gap: 12px;
}

.vx-ir-label {
  color: var(--sub);
}

.vx-ir-input {
  width: 100%;
  font-size: 16px;
  font-weight: 500;
  color: var(--ink);
}

.vx-ir-input::placeholder {
  color: var(--sub);
  opacity: 0.65;
}

.vx-sex-pills {
  display: flex;
  gap: 8px;
  flex-wrap: wrap;
}

.vx-sex-pill {
  min-height: 44px;
  padding: 0 18px;
  border-radius: 22px;
  background: var(--fill);
  color: var(--ink);
  font-size: 14px;
  font-weight: 600;
  transition: background 0.16s ease, color 0.16s ease;
}

.vx-sex-pill.is-active {
  background: var(--own);
  color: var(--on);
}

.vx-pat-preview {
  display: flex;
  justify-content: center;
  margin: 20px 0 12px;
}

.vx-pat-pill {
  padding: 8px 18px;
  border-radius: 18px;
  background: var(--fill);
  color: var(--sub);
  font-size: 13px;
}
</style>
