<template>
  <div class="vx-page vx-profile-page">
    <VxTopBar mode="detail" title="个人资料" :edge-fade="edgeFade">
      <template #actions>
        <button
          type="button"
          class="vx-save-pill vx-tap"
          :class="{ 'is-saved': savedFlash }"
          :disabled="saving || loading"
          @click="saveAll"
        >
          {{ saving ? '保存中…' : (savedFlash ? '已保存' : '保存') }}
        </button>
      </template>
    </VxTopBar>

    <div v-if="loading" class="vx-skel-col">
      <div class="vx-skel" style="height: 224px; border-radius: 28px;"></div>
      <div class="vx-skel" style="height: 210px; border-radius: 26px; margin-top: 18px;"></div>
    </div>

    <template v-else>
      <!-- 实时名片预览卡（AppProfile 1:1 复刻） -->
      <div class="vx-card-hero vx-namecard">
        <div class="vx-nc-cover"></div>
        <div class="vx-nc-body">
          <div class="vx-nc-av-row">
            <VxAvatar :src="form.avatar" :name="form.nickName || '你'" :size="78" class="vx-nc-av" />
            <button type="button" class="vx-btn-soft sm vx-tap" :disabled="uploadingAvatar" @click="avatarInputRef?.click()">
              {{ uploadingAvatar ? '上传中…' : '换头像' }}
            </button>
          </div>
          <h2 class="vx-headline vx-nc-name">{{ form.nickName || '还没有昵称' }}</h2>
          <p class="vx-callout vx-nc-sig">{{ form.signature || '写一句近况，大家在名片上能看到' }}</p>
        </div>
      </div>

      <!-- 基础资料编辑卡 -->
      <div class="vx-card vx-form-card">
        <label class="vx-inline-row">
          <span class="vx-callout vx-ir-label">昵称</span>
          <input v-model.trim="form.nickName" type="text" maxlength="30" placeholder="输入昵称" class="vx-ir-input" />
        </label>

        <label class="vx-inline-row">
          <span class="vx-callout vx-ir-label">签名</span>
          <input v-model.trim="form.signature" type="text" maxlength="80" placeholder="写点最近的心情" class="vx-ir-input" />
        </label>

        <div class="vx-inline-row">
          <span class="vx-callout vx-ir-label">性别</span>
          <div class="vx-sex-pills">
            <button
              v-for="opt in sexOptions"
              :key="opt.value"
              type="button"
              class="vx-sex-pill vx-tap"
              :class="{ 'is-active': form.sex === opt.value }"
              @click="form.sex = opt.value"
            >
              {{ opt.label }}
            </button>
          </div>
        </div>

        <label class="vx-inline-row">
          <span class="vx-callout vx-ir-label">手机</span>
          <input v-model.trim="form.phonenumber" type="tel" maxlength="11" placeholder="选填，11 位手机号" class="vx-ir-input" />
        </label>
      </div>

      <!-- 实时拍一拍预览气泡 + 输入 -->
      <div class="vx-pat-preview">
        <span class="vx-pat-pill">{{ patPreviewText }}</span>
      </div>

      <div class="vx-card vx-form-card">
        <label class="vx-inline-row">
          <span class="vx-callout vx-ir-label">拍一拍</span>
          <input v-model.trim="form.patSuffix" type="text" maxlength="20" placeholder="例如 的登山包" class="vx-ir-input" />
        </label>
      </div>
    </template>

    <input ref="avatarInputRef" type="file" accept="image/*" hidden @change="onPickAvatar" />
  </div>
</template>

<script setup>
import { computed, onMounted, reactive, ref } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { fetchProfile, updateProfile, uploadAvatar } from '@/screen/entities/user/api'
import { fetchImUserProfile, updateImUserProfile } from '@/screen/entities/im/api'
import { squareCropAvatar } from '@/screen/shared/media/avatarCrop'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxAvatar from '../components/VxAvatar.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const auth = useAuthStore()
const loading = ref(true)
const saving = ref(false)
const savedFlash = ref(false)
const uploadingAvatar = ref(false)
const avatarInputRef = ref(null)

const form = reactive({
  avatar: '',
  nickName: '',
  phonenumber: '',
  sex: '2',
  signature: '',
  patSuffix: ''
})

const sexOptions = [
  { value: '0', label: '男' },
  { value: '1', label: '女' },
  { value: '2', label: '不说' }
]

const patPreviewText = computed(() => {
  const name = form.nickName || auth.userInfo?.nickName || '你'
  return `朋友拍了拍${name}${form.patSuffix ? form.patSuffix : ''}`
})

async function onPickAvatar(e) {
  const file = e.target.files?.[0]
  e.target.value = ''
  if (!file) return
  uploadingAvatar.value = true
  try {
    const cropped = await squareCropAvatar(file)
    const res = await uploadAvatar(cropped)
    form.avatar = res?.imgUrl || form.avatar
    await auth.fetchUser()
    feedback.success('头像已更新')
  } catch (err) {
    feedback.error(err?.message || '上传头像失败')
  } finally {
    uploadingAvatar.value = false
  }
}

async function saveAll() {
  if (saving.value) return
  if (!form.nickName) return feedback.error('昵称不能为空')
  saving.value = true
  try {
    await Promise.all([
      updateProfile({ nickName: form.nickName, phonenumber: form.phonenumber, sex: form.sex }),
      updateImUserProfile({ signature: form.signature, patSuffix: form.patSuffix })
    ])
    await auth.fetchUser()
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
  } finally {
    loading.value = false
  }
})
</script>

<style scoped>
.vx-save-pill {
  height: 44px;
  padding: 0 22px;
  border-radius: 22px;
  background: var(--brand);
  color: var(--onbrand);
  font-size: 15px;
  font-weight: 600;
  transition: background 0.2s ease;
}

.vx-save-pill.is-saved {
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
  height: 112px;
  background:
    radial-gradient(circle at 22% 28%, color-mix(in srgb, var(--brand) 38%, transparent), transparent 62%),
    linear-gradient(135deg, var(--own), var(--btn));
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
}

.vx-sex-pill {
  height: 36px;
  padding: 0 18px;
  border-radius: 18px;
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
