<template>
  <!-- 发起群聊弹窗：群名 + 成员搜索多选（复用 /api/im/users 数据源） -->
  <AppModal :fullscreen="inApp" :model-value="visible" title="发起群聊" placement="center" width="430px"
            :dismissible="!submitting" @update:model-value="close">
    <div class="group-create">
      <label class="group-create__field">
        <span>群名称</span>
        <input v-model="name" type="text" maxlength="30" placeholder="给群聊起个名字（1~30 字）" />
      </label>

      <!-- 建群即可选群头像：选中即上传，入库 /statics/...；不选则建群后首字彩色兜底 -->
      <div class="group-create__field">
        <span>群头像<em>可选；建群后群主可随时更换</em></span>
        <div class="group-create__avatar-row">
          <button type="button" class="group-create__avatar" :disabled="avatarUploading"
                  :title="avatarUrl ? '更换群头像' : '上传群头像'" @click="pickAvatar">
            <AppAvatar :name="name.trim().slice(0, 1) || '?'" :src="avatarUrl" :size="52" />
            <span class="group-create__avatar-mask">
              <AppIcon name="image" :size="14" />
            </span>
          </button>
          <button v-if="avatarUrl" type="button" class="group-create__avatar-clear" @click="avatarUrl = ''">
            移除头像
          </button>
        </div>
        <input ref="avatarInputEl" type="file" accept="image/png,image/jpeg,image/gif,image/webp" hidden
               @click.stop @change="onAvatarPicked" />
      </div>

      <div class="group-create__field">
        <span>选择成员（{{ selected.length }}）<em>至少 1 人，你自己自动入群</em></span>
        <label class="group-create__search" data-search-field>
          <AppIcon name="search" :size="15" />
          <input v-model="keyword" type="search" maxlength="30" placeholder="搜索昵称或账号" />
        </label>
      </div>

      <div v-if="selected.length" class="group-create__selected">
        <span v-for="user in displayedSelection" :key="user.userId" class="group-create__chip">
          {{ remarks.contactNameOf(user) }}
          <button type="button" :aria-label="`移除 ${remarks.contactNameOf(user)}`" @click="toggle(user)">
            <AppIcon name="close" :size="11" />
          </button>
        </span>
      </div>

      <div v-sliding-highlight="{ items: '.group-create__user' }" class="group-create__list">
        <div v-if="loading && !users.length" class="group-create__hint tech-loading tech-loading--inline">联系人同步中…</div>
        <button v-for="user in displayedUsers" :key="user.userId" type="button" class="group-create__user"
                :class="{ 'is-checked': isChecked(user) }" :aria-pressed="isChecked(user)" @click="toggle(user)">
          <AvatarPendant :name="remarks.contactNameOf(user)" :src="user.avatar" :size="36"
                         :frame="imAppearance.appearanceFor(user.userId)?.avatarFrameId" />
          <span class="group-create__user-copy">
            <strong>{{ remarks.contactNameOf(user) }}</strong>
            <small>@{{ user.userName }}</small>
          </span>
          <i class="group-create__check"><AppIcon v-if="isChecked(user)" name="check" :size="13" /></i>
        </button>
        <p v-if="!loading && !users.length" class="group-create__hint">
          {{ keyword ? '没有找到匹配用户' : '暂无可邀请的用户' }}
        </p>
        <button v-if="hasMore" type="button" class="group-create__more" :disabled="loading" @click="loadMore">
          {{ loading ? '联系人同步中…' : '加载更多用户' }}
        </button>
      </div>

    </div>
    <template #footer>
      <button type="button" class="group-create__cancel" @click="close">取消</button>
      <button type="button" class="group-create__submit" :disabled="!canSubmit" @click="submit">
        {{ submitting ? '创建中…' : `创建群聊（${selected.length + 1} 人）` }}
      </button>
    </template>
  </AppModal>
</template>

<script setup>
import { inApp } from '@/screen/shared/native'
import feedback from '@/utils/feedback'
import { computed, ref, watch } from 'vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AvatarPendant from '@/screen/features/im/AvatarPendant.vue'
import { useLiveImProfiles } from '@/screen/features/im/useLiveImProfiles'
import { fetchImUsers, uploadImFile } from '@/screen/entities/im/api'
import { normalizeGroupAvatarUrl } from '@/screen/entities/im/media'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useImStore } from '@/screen/app/store/im'
import { useImAppearanceStore } from '@/screen/app/store/imAppearance'

const remarks = useRemarkStore()
const props = defineProps({
  visible: { type: Boolean, default: false }
})
const emit = defineEmits(['close', 'created'])

const im = useImStore()
const imAppearance = useImAppearanceStore()
const name = ref('')
const keyword = ref('')
const users = ref([])
const selected = ref([])
const liveProfile = useLiveImProfiles(() => props.visible
  ? [...users.value, ...selected.value].map(({ userId }) => userId)
  : [])
const displayedUsers = computed(() => users.value.filter((u) => !u.bot).map(liveProfile))
const displayedSelection = computed(() => selected.value.map(liveProfile))
watch(() => props.visible ? users.value : [], (results) => {
  if (results.length) imAppearance.loadPeers(results.map(({ userId }) => userId))
})
const loading = ref(false)
const submitting = ref(false)
const hasMore = ref(false)
const pageNum = ref(1)
const avatarUrl = ref('')
const avatarUploading = ref(false)
const avatarInputEl = ref(null)
let searchTimer

const canSubmit = computed(() =>
  name.value.trim().length > 0 && selected.value.length > 0 && !submitting.value)

// ---- 建群头像：选中即上传（与群管理抽屉同一归一约定，入库 /statics/...） ----
function pickAvatar() {
  if (!avatarUploading.value) avatarInputEl.value?.click()
}

async function onAvatarPicked(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  if (!/^image\/(png|jpe?g|gif|webp)$/i.test(file.type)) {
    feedback.warning('仅支持 png / jpg / gif / webp 图片')
    return
  }
  if (file.size > 10 * 1024 * 1024) {
    feedback.warning('图片不能超过 10MB')
    return
  }
  avatarUploading.value = true
  try {
    const uploaded = await uploadImFile(file)
    const url = normalizeGroupAvatarUrl(uploaded?.url)
    if (!url) throw new Error('上传返回的文件地址不合法')
    avatarUrl.value = url
  } catch (error) {
    feedback.error(error)
  } finally {
    avatarUploading.value = false
  }
}

const isChecked = (user) => selected.value.some((item) => item.userId === user.userId)

function toggle(user) {
  const index = selected.value.findIndex((item) => item.userId === user.userId)
  if (index >= 0) selected.value.splice(index, 1)
  else if (selected.value.length >= 199) feedback.warning('最多选择 199 名成员')
  else selected.value.push(user)
}

async function search(page = 1) {
  loading.value = true
  try {
    const result = await fetchImUsers({ keyword: keyword.value.trim() || undefined, pageNum: page, pageSize: 30 })
    pageNum.value = Number(result?.pageNum || page)
    hasMore.value = Boolean(result?.hasMore)
    users.value = page === 1 ? (result?.records || []) : [...users.value, ...(result?.records || [])]
  } catch (error) {
    feedback.error(error)
  } finally {
    loading.value = false
  }
}

function loadMore() {
  search(pageNum.value + 1)
}

watch(keyword, () => {
  window.clearTimeout(searchTimer)
  searchTimer = window.setTimeout(() => search(1), 260)
})

watch(() => props.visible, (value) => {
  if (!value) return
  name.value = ''
  keyword.value = ''
  selected.value = []
  users.value = []
  avatarUrl.value = ''
  search(1)
})

function close() {
  if (submitting.value) return
  emit('close')
}

async function submit() {
  if (!canSubmit.value) return
  submitting.value = true
  try {
    const conversation = await im.startGroup({
      name: name.value.trim(),
      memberIds: selected.value.map((user) => user.userId),
      ...(avatarUrl.value ? { avatar: avatarUrl.value } : {})
    })
    emit('created', conversation)
    emit('close')
  } catch (error) {
    feedback.error(error)
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.group-create__field { display:flex;padding:8px 0 4px;flex-direction:column;gap:7px; }
.group-create__field > span { display:flex;align-items:baseline;gap:8px;color:var(--screen-text-secondary);font-size:11px;font-weight:700;letter-spacing:.4px; }
.group-create__field > span em { color:var(--screen-text-placeholder);font-size:10px;font-style:normal;font-weight:400; }
.group-create__field > input { min-height:38px;padding:0 12px;color:var(--screen-text-primary);background:var(--screen-bg-wash);border:1px solid var(--screen-border-hairline);border-radius:8px;outline:0;font-size:13px; }
.group-create__field > input:focus { border-color:var(--screen-ink-charcoal); }
.group-create__avatar-row { display:flex;align-items:center;gap:10px; }
.group-create__avatar { position:relative;padding:0;border:0;background:transparent;border-radius:12px;cursor:pointer;overflow:hidden; }
.group-create__avatar:disabled { cursor:wait;opacity:.7; }
.group-create__avatar-mask { position:absolute;inset:0;display:grid;place-items:center;color:#fff;background:rgba(26,26,26,.38);opacity:0;transition:opacity .15s ease; }
.group-create__avatar:hover .group-create__avatar-mask { opacity:1; }
.group-create__avatar-clear { min-height:28px;padding:0 10px;color:var(--screen-text-secondary);background:transparent;border:1px solid var(--screen-border-hairline);border-radius:999px;font-size:11px;cursor:pointer; }
.group-create__avatar-clear:hover { color:var(--screen-text-primary); }
.group-create__search { display:flex;min-height:34px;padding:0 10px;align-items:center;gap:7px;color:var(--screen-text-secondary);background:var(--screen-bg-wash);border:1px solid var(--screen-border-hairline);border-radius:8px; }
.group-create .group-create__search:focus-within { border-color:var(--screen-border-focus); }
.group-create__search input { min-width:0;flex:1;color:var(--screen-text-primary);background:transparent;border:0;outline:0;font-size:12px; }
.group-create__selected { display:flex;padding:8px 0 2px;flex-wrap:wrap;gap:6px; }
.group-create__chip { display:inline-flex;min-height:24px;padding:0 6px 0 10px;align-items:center;gap:5px;color:var(--screen-text-primary);background:var(--screen-bg-hover,rgba(26,26,26,.06));border-radius:999px;font-size:11px; }
.group-create__chip button { display:grid;width:16px;height:16px;place-items:center;color:var(--screen-text-muted);background:transparent;border:0;border-radius:50%;cursor:pointer; }
.group-create__chip button:hover { color:var(--screen-text-on-primary);background:var(--screen-color-cinnabar); }
.group-create__list { --sliding-highlight-background:var(--screen-bg-hover,rgba(26,26,26,.04));--sliding-highlight-radius:8px;min-height:0;flex:1;margin-top:6px;padding:2px 0 10px; }
.group-create__user { display:flex;width:100%;min-height:52px;padding:7px 8px;align-items:center;gap:10px;background:transparent;border:0;border-radius:8px;cursor:pointer;text-align:left; }
.group-create__user-copy { display:flex;min-width:0;flex:1;flex-direction:column; }
.group-create__user-copy strong { overflow:hidden;color:var(--screen-text-primary);font-size:12px;text-overflow:ellipsis;white-space:nowrap; }
.group-create__user-copy small { color:var(--screen-text-placeholder);font-size:10px; }
.group-create__check { display:grid;width:20px;height:20px;flex:0 0 auto;place-items:center;color:#fff;border:1.5px solid var(--screen-text-placeholder);border-radius:50%; }
.group-create__user.is-checked .group-create__check { background:var(--screen-color-cinnabar);border-color:var(--screen-color-cinnabar); }
.group-create__hint { padding:22px 12px;color:var(--screen-text-secondary);font-size:12px;text-align:center; }
.group-create__more { width:100%;min-height:36px;color:var(--screen-color-primary);background:transparent;border:0;font-size:12px;cursor:pointer; }
.group-create__cancel { min-height:36px;padding:0 16px;color:var(--screen-text-secondary);background:transparent;border:1px solid var(--screen-border-hairline);border-radius:8px;font-size:12px;cursor:pointer; }
.group-create__submit { min-height:36px;padding:0 18px;color:var(--screen-text-on-primary);background:var(--screen-color-cinnabar);border:0;border-radius:8px;font-size:12px;font-weight:700;cursor:pointer; }
.group-create__submit:disabled { cursor:not-allowed;opacity:.5; }
.group-create__submit:not(:disabled):hover { background:var(--screen-color-cinnabar-hover); }

@media (max-width:767px) {
  .group-create__field > input,.group-create__search,.group-create__search input,
  .group-create__cancel,.group-create__submit,.group-create__more,.group-create__avatar-clear { min-height:44px; }
  .group-create__chip button { width:44px;height:44px; }
  .group-create__submit,.group-create__cancel { padding-inline:10px; }
}
</style>
