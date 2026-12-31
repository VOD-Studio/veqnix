<template>
  <AppModal :model-value="modelValue" :fullscreen="phone" :placement="phone ? 'center' : 'dialog'"
            :dismissible="!submitting" :title="editPost ? '编辑帖子' : '发布新帖'" width="min(640px, 94vw)"
            @update:model-value="onVisibleChange">
    <form class="composer" @submit.prevent="submit">
      <div v-if="yundu && auth.isLoggedIn" class="yd-forum-writer">
        <AppAvatar :name="auth.displayName" :src="auth.userInfo?.avatar" :size="38" />
        <strong>{{ auth.displayName }}</strong>
        <YunduArt scene="books" />
      </div>
      <input
        v-model.trim="title"
        class="composer__title"
        type="text"
        maxlength="150"
        placeholder="帖子标题（必填）"
        aria-label="帖子标题"
      />

      <textarea
        v-model="content"
        class="composer__content"
        rows="5"
        placeholder="正文（可只发图/视频）"
        aria-label="帖子正文"
        :aria-describedby="contentCountId"
        :aria-invalid="isContentTooLong || undefined"
      ></textarea>
      <p :id="contentCountId" class="composer__content-count" :class="{ 'is-over-limit': isContentTooLong }">
        {{ forumContentCountLabel(contentCount) }}<span v-if="isContentTooLong">，已超出上限</span>
      </p>

      <!-- 暂存缓冲条：图片缩略（点击大图预览）+ 视频条目（提交时上传，含进度） -->
      <div v-if="media.staged.value.length" class="composer__staging">
        <template v-for="item in media.staged.value" :key="item.id">
          <div v-if="item.kind === 'image'" class="composer__stage-item" role="button" tabindex="0"
               title="点击预览大图" @click="previewUrl = item.preview" @keydown.enter.prevent="previewUrl = item.preview">
            <img v-resource-image="{ lazy: false }" :src="imageVariant(item.preview, 's')" alt="待发送图片" />
            <UploadProgress v-if="submitting && item.file" :value="item.progress" label="图片上传进度" />
            <button type="button" class="composer__stage-remove" aria-label="移除这张图片"
                    @click.stop="media.removeItem(item.id)">
              <AppIcon name="close" :size="9" />
            </button>
          </div>
          <div v-else class="composer__stage-video" :class="{ 'is-uploading': submitting && item.progress > 0 }">
            <span class="composer__stage-video-icon"><AppIcon name="play" :size="13" /></span>
            <div class="composer__stage-video-meta">
              <strong :title="item.file?.name || item.name">{{ item.file?.name || item.name || '视频' }}</strong>
              <small>{{ formatMediaSize(item.file?.size ?? item.size) }}<template v-if="submitting && item.file"> · {{ item.progress }}%</template></small>
            </div>
            <button type="button" class="composer__stage-remove" aria-label="移除视频"
                    @click="media.removeItem(item.id)">
              <AppIcon name="close" :size="9" />
            </button>
            <UploadProgress v-if="submitting && item.file" :value="item.progress" label="视频上传进度" />
          </div>
        </template>
        <span class="composer__stage-count">{{ media.imageCount.value }}/{{ MAX_IMAGES }} 图<template v-if="media.videoItem.value"> · 1 视频</template></span>
      </div>

      <div class="composer__toolbar">
        <div class="composer__tools" v-sliding-highlight="{ items: 'button' }">
          <button type="button" title="添加图片" aria-label="添加图片" @click="imageInputEl?.click()">
            <AppIcon name="image" :size="17" />
          </button>
          <button type="button" title="添加视频（mp4/webm，≤50MB）" aria-label="添加视频" @click="videoInputEl?.click()">
            <AppIcon name="play" :size="17" />
          </button>
        </div>
        <p class="composer__error" role="alert">{{ error }}</p>
        <button type="submit" class="composer__submit" :disabled="submitting || isContentTooLong">
          {{ submitting ? '保存中…' : editPost ? '保存' : '发布' }}
        </button>
      </div>

      <input ref="imageInputEl" type="file" accept="image/png,image/jpeg,image/gif,image/webp" multiple hidden
             @change="onPick" />
      <input ref="videoInputEl" type="file" accept="video/mp4,video/webm" hidden @change="onPick" />
    </form>

    <ImageLightbox preview-size="s" :visible="Boolean(previewUrl)" :urls="previewUrl ? [previewUrl] : []"
                   @close="previewUrl = ''" />
  </AppModal>
  <AppConfirm :state="confirmState" @settle="settle" />
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import { useAuthStore } from '@/screen/app/store/auth'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import { imageVariant } from '@/utils/imageVariant'
import feedback from '@/utils/feedback'
// 发帖框：标题 + 正文 + 图片(≤9)/视频(≤1) 暂存缓冲（暂存原文件，提交时才上传）。
// 传入 editPost（帖子 VO）即为编辑模式：打开时预填标题/正文/已有附件，保存走全量替换。
import { onBeforeRouteLeave } from 'vue-router'
import { useEventListener, useMediaQuery } from '@vueuse/core'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import { computed, ref, useId, watch, onBeforeUnmount } from 'vue'
import { createForumPost, updateForumPost, uploadForumFile } from '@/screen/entities/forum/api'
import { formatMediaSize } from '@/screen/entities/forum/media'
import { countForumCharacters, FORUM_CONTENT_LIMIT, forumContentCountLabel } from '@/screen/entities/forum/text'
import { useStagedMedia } from '@/screen/features/forum/useStagedMedia'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import ImageLightbox from '@/screen/shared/ui/ImageLightbox.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import UploadProgress from '@/screen/shared/ui/UploadProgress.vue'

const MAX_IMAGES = 9

const yundu = useYundu()
const auth = useAuthStore()
const props = defineProps({
  modelValue: { type: Boolean, default: false },
  /** 编辑目标（ForumPostVO），为 null 即发布新模式 */
  editPost: { type: Object, default: null }
})
const emit = defineEmits(['update:modelValue', 'created', 'updated'])

const title = ref('')
const content = ref('')
const contentCountId = useId()
const contentCount = computed(() => countForumCharacters(content.value))
const isContentTooLong = computed(() => contentCount.value > FORUM_CONTENT_LIMIT)
const error = ref('')
const submitting = ref(false)
const previewUrl = ref('')
const imageInputEl = ref(null)
const videoInputEl = ref(null)

const media = useStagedMedia({ maxImages: MAX_IMAGES, allowVideo: true, onError: (e) => (error.value = e.message) })

const phone = useMediaQuery('(max-width: 767px)')
const { confirmState, confirm, settle } = useConfirm()
const dirty = computed(() => {
  if (!props.modelValue) return false
  const original = props.editPost
  const files = original?.attachments?.filter(file => file.url) || []
  return title.value !== (original?.title || '') || content.value !== (original?.content || '') ||
    files.length !== media.staged.value.length ||
    media.staged.value.some((item, index) => item.file || item.url !== files[index]?.url)
})

function canDiscard() {
  if (submitting.value) return false
  return !dirty.value || confirm({
    title: '放弃编辑？', message: '未提交的文字和附件将丢失。', confirmText: '放弃编辑', danger: true
  })
}

onBeforeRouteLeave(canDiscard)
useEventListener(window, 'beforeunload', event => {
  if (!dirty.value) return
  event.preventDefault()
  event.returnValue = true
})
onBeforeUnmount(() => media.clear())

async function onVisibleChange(visible) {
  if (!visible && (phone.value || props.editPost) && !await canDiscard()) return
  if (!visible) reset()
  emit('update:modelValue', visible)
}

// 打开时按模式预填：编辑带出原标题/正文/已有附件（已上传项进缓冲区可删改、不重传）
watch(() => props.modelValue, (visible) => {
  if (!visible) return
  reset()
  if (props.editPost) {
    title.value = props.editPost.title || ''
    content.value = props.editPost.content || ''
    media.seedExisting(props.editPost.attachments)
  }
}, { immediate: true })

function reset() {
  title.value = ''
  content.value = ''
  error.value = ''
  previewUrl.value = ''
  media.clear()
}

function onPick(event) {
  error.value = ''
  media.addFiles(event.target.files)
  event.target.value = ''
}

async function submit() {
  if (submitting.value || isContentTooLong.value) return
  error.value = ''
  if (!title.value) {
    error.value = '请先填写标题'
    return
  }
  if (!content.value && !media.staged.value.length) {
    error.value = '正文与图片/视频至少填写一项'
    return
  }
  submitting.value = true
  try {
    // 暂存媒体此刻才真正上传（新图片上传原文件，已有附件原样保留），组装 attachments
    const attachments = await media.uploadAll(uploadForumFile)
    const payload = { title: title.value, content: content.value, attachments }
    const post = props.editPost
      ? await updateForumPost(props.editPost.postId, payload)
      : await createForumPost(payload)
    feedback.success(props.editPost ? '帖子已更新' : '帖子已发布')
    emit(props.editPost ? 'updated' : 'created', post)
    reset()
    emit('update:modelValue', false)
  } catch (exception) {
    feedback.error(exception.message || (props.editPost ? '更新失败，请稍后重试' : '发布失败，请稍后重试'))
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.composer {
  display: grid;
  gap: 12px;
}

.composer__title,
.composer__content {
  width: 100%;
  color: var(--screen-text-primary);
  background: var(--screen-bg-card);
  border: 1px solid var(--screen-border-color-light);
  border-radius: 10px;
  outline: 0;
  font-size: 13px;
  font-family: inherit;
}

.composer__title:focus,
.composer__content:focus {
  border-color: var(--screen-color-primary);
}

.composer__title {
  min-height: 42px;
  padding: 0 13px;
  font-weight: 600;
}

.composer__content {
  min-height: 120px;
  padding: 11px 13px;
  line-height: 1.7;
  resize: vertical;
}

.composer__content-count {
  margin: -5px 0 0;
  color: var(--screen-text-secondary);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
  text-align: end;
}

.composer__content-count.is-over-limit {
  color: var(--screen-color-danger);
}

.composer__staging {
  display: flex;
  flex-wrap: wrap;
  align-items: flex-start;
  gap: 8px;
}

.composer__stage-item {
  position: relative;
  width: 64px;
  height: 64px;
  overflow: hidden;
  background: var(--screen-bg-wash);
  border: 1px solid var(--screen-border-hairline);
  border-radius: 8px;
  cursor: zoom-in;
}

.composer__stage-item img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.composer__stage-remove {
  position: absolute;
  top: 3px;
  right: 3px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 17px;
  height: 17px;
  color: #fafafa;
  background: rgba(0, 0, 0, 0.6);
  border: 0;
  border-radius: 50%;
  cursor: pointer;
}

.composer__stage-video {
  position: relative;
  display: flex;
  align-items: center;
  gap: 10px;
  min-width: 210px;
  max-width: 100%;
  padding: 9px 30px 9px 10px;
  background: var(--screen-bg-wash);
  border: 1px solid var(--screen-border-hairline);
  border-radius: 8px;
  overflow: hidden;
}

.composer__stage-video-icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  color: var(--screen-color-primary);
  background: var(--screen-bg-card);
  border-radius: 8px;
}

.composer__stage-video-meta {
  position: relative;
  display: grid;
  gap: 2px;
  min-width: 0;
  overflow: hidden;
}

.composer__stage-video-meta strong {
  overflow: hidden;
  color: var(--screen-text-primary);
  font-size: 11px;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.composer__stage-video-meta small {
  color: var(--screen-text-secondary);
  font-size: 10px;
}

.composer__stage-video .composer__stage-remove {
  position: absolute;
  top: 4px;
  right: 4px;
}

.composer__stage-count {
  align-self: center;
  color: var(--screen-text-secondary);
  font-size: 10px;
}

.composer__toolbar {
  display: flex;
  align-items: center;
  gap: 12px;
}

.composer__tools {
  --sliding-highlight-background: var(--screen-bg-wash);
  --sliding-highlight-radius: 8px;
  display: flex;
  gap: 4px;
}

.composer__tools button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  color: var(--screen-text-secondary);
  background: transparent;
  border: 1px solid var(--screen-border-color-light);
  border-radius: 8px;
  cursor: pointer;
}

.composer__tools button:hover {
  color: var(--screen-color-primary);
}

.composer__error {
  flex: 1;
  margin: 0;
  color: var(--screen-color-danger);
  font-size: 11px;
}

.composer__submit {
  min-height: 36px;
  padding: 0 22px;
  color: var(--screen-text-on-primary, #fff);
  background: var(--screen-color-primary);
  border: 0;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

.composer__submit:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

/* 手机端：视频暂存条独占一行，避免窄屏溢出 */
@media (max-width: 679px) {
  .composer__stage-video {
    flex: 1 1 100%;
  }

  .composer__toolbar {
    flex-wrap: wrap;
  }
}
@media (max-width: 767px) {
  .composer { grid-template-columns: minmax(0,1fr); min-height: 100%; grid-template-rows: auto 1fr auto; }
  .composer__content { min-height: 90px; resize: none; }
  .composer__toolbar { position: sticky; bottom: 0; background: var(--screen-bg-card); flex-wrap: wrap; }
  .composer__title, .composer__submit, .composer__tools button { min-height: 44px; }
  .composer__tools button { min-width: 44px; }
}
</style>
