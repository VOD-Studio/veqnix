<template>
  <div class="vx-post-dock">
    <div v-if="replyTarget" class="vx-reply-banner">
      <span class="vx-caption">回复 {{ replyTarget.label }}</span>
      <button type="button" class="vx-reply-cancel vx-tap" aria-label="取消回复" @click="emit('clear-reply')">
        <VxIcon name="x" :size="16" />
      </button>
    </div>

    <div v-if="media.staged.value.length" class="vx-comment-pending">
      <div v-for="(item, idx) in media.staged.value" :key="item.id" class="vx-cp-thumb">
        <button type="button" class="vx-cp-preview" aria-label="预览图片" @click="previewStaged(idx)">
          <img :src="item.preview" alt="" />
        </button>
        <span v-if="uploading && item.progress < 100" class="vx-cp-pct">{{ item.progress }}%</span>
        <button type="button" class="vx-cp-rm" aria-label="移除图片" :disabled="uploading" @click="media.removeItem(item.id)">
          <VxIcon name="x" :size="12" />
        </button>
      </div>
    </div>

    <VxGlass kind="thick" :radius="26" class="vx-comment-bar">
      <textarea
        id="forum-comment-input"
        ref="inputRef"
        v-model="text"
        rows="1"
        maxlength="2000"
        :placeholder="isLoggedIn ? (replyTarget ? `回复 ${replyTarget.label}` : '写评论') : '登录后写评论'"
        class="vx-comment-input"
        @focus="!isLoggedIn && emit('require-login')"
        @input="autoGrow"
        @keydown.enter.exact.prevent="handleSubmit"
      />
      <button type="button" class="vx-bar-btn vx-tap" aria-label="添加图片" :disabled="uploading" @click="pickImage">
        <VxIcon name="image" :size="20" />
      </button>
      <button
        type="button"
        class="vx-bar-btn vx-tap"
        :class="{ 'is-active': emojiOpen }"
        aria-label="插入表情"
        @click="emojiOpen = !emojiOpen"
      >
        <VxIcon name="smile" :size="20" />
      </button>
      <button
        v-if="hasContent"
        type="button"
        class="vx-bar-send vx-tap"
        :disabled="submitting"
        @click="handleSubmit"
      >
        {{ submitting ? '…' : '发送' }}
      </button>
    </VxGlass>

    <div v-if="emojiOpen" class="vx-emoji-tray">
      <button
        v-for="e in quickEmojis"
        :key="e"
        type="button"
        class="vx-emoji-item vx-tap"
        @click="insertEmoji(e)"
      >
        {{ e }}
      </button>
    </div>

    <input ref="fileInputRef" type="file" accept="image/png,image/jpeg,image/gif,image/webp" multiple hidden @change="onFilesPicked" />

    <VxLegacy>
      <ImageLightbox
        :visible="previewState.open"
        :urls="previewState.urls"
        :current="previewState.index"
        @close="previewState.open = false"
        @update:current="previewState.index = $event"
      />
    </VxLegacy>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { createForumComment, uploadForumFile } from '@/screen/entities/forum/api'
import { useStagedMedia } from '@/screen/features/forum/useStagedMedia'
import ImageLightbox from '@/screen/shared/ui/ImageLightbox.vue'
import feedback from '@/utils/feedback'
import { useBackLayer } from '../composables/useBackLayer'
import VxGlass from './VxGlass.vue'
import VxIcon from './VxIcon.vue'
import VxLegacy from './VxLegacy.vue'

const props = defineProps({
  postId: { type: String, required: true },
  isLoggedIn: { type: Boolean, default: false },
  replyTarget: { type: Object, default: null }
})

const emit = defineEmits(['created', 'clear-reply', 'require-login'])

const text = ref('')
const submitting = ref(false)
const uploading = ref(false)
const emojiOpen = ref(false)
const inputRef = ref(null)
const fileInputRef = ref(null)
const previewState = reactive({ open: false, urls: [], index: 0 })

const quickEmojis = ['😀', '😂', '🥹', '👍', '🔥', '❤️', '🎉', '👏', '🤔', '🙏', '✨', '💯']

const media = useStagedMedia({
  maxImages: 3,
  allowVideo: false,
  onError: (err) => feedback.warning(err?.message || '不支持该文件')
})

const hasContent = computed(() => Boolean(text.value.trim() || media.staged.value.length))

useBackLayer(emojiOpen, () => { emojiOpen.value = false })

watch(() => props.replyTarget, (t) => {
  if (t) nextTick(() => inputRef.value?.focus())
})

function focusInput() {
  nextTick(() => inputRef.value?.focus())
}

function discardDraft() {
  text.value = ''
  media.clear()
  emojiOpen.value = false
  if (inputRef.value) inputRef.value.style.height = 'auto'
}

defineExpose({
  focusInput,
  isDirty: () => hasContent.value,
  discardDraft
})

function autoGrow() {
  const el = inputRef.value
  if (!el) return
  el.style.height = 'auto'
  el.style.height = `${Math.min(112, Math.max(36, el.scrollHeight))}px`
}

function insertEmoji(emoji) {
  const el = inputRef.value
  if (el && typeof el.selectionStart === 'number') {
    const start = el.selectionStart
    const end = el.selectionEnd ?? start
    text.value = text.value.slice(0, start) + emoji + text.value.slice(end)
    nextTick(() => {
      const pos = start + emoji.length
      el.focus()
      el.setSelectionRange(pos, pos)
      autoGrow()
    })
  } else {
    text.value += emoji
    nextTick(autoGrow)
  }
}

function pickImage() {
  if (!props.isLoggedIn) return emit('require-login')
  fileInputRef.value?.click()
}

function onFilesPicked(e) {
  const files = e.target.files
  if (files?.length) media.addFiles(files)
  e.target.value = ''
}

function previewStaged(idx) {
  const urls = media.staged.value.map((s) => s.preview).filter(Boolean)
  if (!urls.length) return
  previewState.urls = urls
  previewState.index = idx
  previewState.open = true
}

async function handleSubmit() {
  if (!props.isLoggedIn) return emit('require-login')
  const trimmed = text.value.trim()
  if (!trimmed && !media.staged.value.length) return
  if (submitting.value) return

  // F15: await 之前先固定 replyTarget 和提交目标，避免异步期间切换目标导致串楼
  const lockedTarget = props.replyTarget ? { ...props.replyTarget } : null
  const lockedPostId = props.postId

  submitting.value = true
  try {
    let attachments = []
    if (media.staged.value.length) {
      uploading.value = true
      attachments = await media.uploadAll((file, onProgress) => uploadForumFile(file, onProgress))
      uploading.value = false
    }
    const payload = {
      content: trimmed,
      attachments,
      replyToCommentId: lockedTarget?.replyToCommentId || undefined
    }
    const created = await createForumComment(lockedPostId, payload)
    text.value = ''
    media.clear()
    emojiOpen.value = false
    if (inputRef.value) inputRef.value.style.height = 'auto'
    emit('created', { comment: created, replyTarget: lockedTarget })
  } catch (err) {
    // 上传或提交失败保留已选图片和草稿供重试
    feedback.error(err?.message || '发送评论失败，请重试')
  } finally {
    uploading.value = false
    submitting.value = false
  }
}

onBeforeUnmount(() => {
  media.clear()
})
</script>

<style scoped>
.vx-post-dock {
  position: fixed;
  left: 14px;
  right: 14px;
  bottom: calc(12px + var(--vx-safe-bottom));
  z-index: 40;
  max-width: 532px;
  margin: 0 auto;
}

.vx-reply-banner {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 4px 12px;
  margin-bottom: 6px;
  border-radius: 16px;
  background: var(--card);
  box-shadow: var(--vx-sh-card);
}

.vx-reply-cancel {
  width: 36px;
  height: 36px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--sub);
}

.vx-comment-pending {
  display: flex;
  gap: 8px;
  margin-bottom: 8px;
  padding: 8px;
  border-radius: 18px;
  background: var(--card);
  box-shadow: var(--vx-sh-card);
}

.vx-cp-thumb {
  position: relative;
  width: 56px;
  height: 56px;
  border-radius: 12px;
  overflow: hidden;
  background: var(--fill);
}

.vx-cp-preview {
  width: 100%;
  height: 100%;
  display: block;
}

.vx-cp-preview img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-cp-pct {
  position: absolute;
  inset: 0;
  background: rgba(0, 0, 0, .45);
  color: #fff;
  font-size: 11px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-cp-rm {
  position: absolute;
  top: 2px;
  right: 2px;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: rgba(0, 0, 0, .6);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-comment-bar {
  width: 100%;
  min-height: 52px;
}

.vx-comment-bar :deep(.vx-glass-body) {
  padding: 6px 8px 6px 14px;
  gap: 4px;
  align-items: flex-end;
}

.vx-comment-input {
  flex: 1;
  min-width: 0;
  min-height: 36px;
  max-height: 112px;
  padding: 6px 0;
  font-size: 16px;
  line-height: 22px;
  color: var(--ink);
  resize: none;
  overflow-y: auto;
}

.vx-bar-btn {
  flex: none;
  width: 44px;
  height: 44px;
  border-radius: 22px;
  color: var(--sub);
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.vx-bar-btn.is-active {
  color: var(--on);
}

.vx-bar-send {
  flex: none;
  min-width: 56px;
  height: 44px;
  padding: 0 14px;
  border-radius: 22px;
  background: var(--solid);
  color: var(--solidT);
  font-size: 15px;
  font-weight: 600;
}

.vx-bar-send:disabled {
  opacity: .5;
}

.vx-emoji-tray {
  margin-top: 8px;
  padding: 10px;
  border-radius: 22px;
  background: var(--card);
  box-shadow: var(--vx-sh-raised);
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 6px;
}

.vx-emoji-item {
  height: 44px;
  font-size: 22px;
  display: flex;
  align-items: center;
  justify-content: center;
}
</style>
