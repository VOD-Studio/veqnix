<template>
  <div class="comment-input" :class="{ 'is-inline': inline }" :id="inputId">
    <!-- 回复条：目标为楼层时带楼层号，层内回复只带昵称 -->
    <div v-if="replyTo" class="comment-input__quote">
      <p>
        回复 <strong>{{ replyToLabel }}</strong>
      </p>
      <button type="button" aria-label="取消回复" @click="$emit('cancel-reply')">
        <AppIcon name="close" :size="12" />
      </button>
    </div>

    <div v-if="media.staged.value.length" class="comment-input__staging">
      <div v-for="item in media.staged.value" :key="item.id" class="comment-input__stage-item" role="button"
           tabindex="0" title="点击预览大图" @click="previewUrl = item.preview"
           @keydown.enter.prevent="previewUrl = item.preview">
        <img v-resource-image="{ lazy: false }" :src="imageVariant(item.preview, 's')" alt="待发送图片" />
        <UploadProgress v-if="submitting && item.file" :value="item.progress" label="图片上传进度" />
        <button type="button" class="comment-input__stage-remove" aria-label="移除这张图片"
                @click.stop="media.removeItem(item.id)">
          <AppIcon name="close" :size="9" />
        </button>
      </div>
      <span class="comment-input__stage-count">{{ media.staged.value.length }}/{{ MAX_IMAGES }}</span>
    </div>

    <div class="comment-input__row">
      <AppAvatar v-if="yundu && auth.isLoggedIn && !inline" :name="auth.displayName" :src="auth.userInfo?.avatar" :size="36" />
      <textarea
        ref="textareaEl"
        v-model="content"
        rows="2"
        :placeholder="replyTo ? `回复 @${replyTargetName}…` : '写评论…（可发图）'"
        aria-label="评论内容"
        :aria-describedby="contentCountId"
        :aria-invalid="isContentTooLong || undefined"
      ></textarea>
      <div class="comment-input__actions">
        <button type="button" title="添加图片" aria-label="添加图片" @click="imageInputEl?.click()">
          <AppIcon name="image" :size="16" />
        </button>
        <div class="comment-input__submission">
          <p :id="contentCountId" class="comment-input__content-count" :class="{ 'is-over-limit': isContentTooLong }">
            {{ forumContentCountLabel(contentCount) }}<span v-if="isContentTooLong">，已超出上限</span>
          </p>
          <button type="button" class="comment-input__send" :disabled="submitting || isContentTooLong" @click="submit">
            {{ submitting ? '发送中…' : '评论' }}
          </button>
        </div>
      </div>
    </div>

    <p v-if="error" class="comment-input__error" role="alert">{{ error }}</p>

    <input ref="imageInputEl" type="file" accept="image/png,image/jpeg,image/gif,image/webp" multiple hidden
           @change="onPick" />

    <ImageLightbox preview-size="s" :visible="Boolean(previewUrl)" :urls="previewUrl ? [previewUrl] : []"
                   @close="previewUrl = ''" />
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import { useAuthStore } from '@/screen/app/store/auth'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import { imageVariant } from '@/utils/imageVariant'
import feedback from '@/utils/feedback'
// 评论输入框：文字 + 图片(≤3) 暂存缓冲（与 IM 输入框同款：objectURL 预览、提交时才上传）
// 评论区图片做法与帖子输入框一致：原文件暂存、可预览可移除。
import { computed, onMounted, ref, useId } from 'vue'
import { createForumComment, uploadForumFile } from '@/screen/entities/forum/api'
import { countForumCharacters, FORUM_CONTENT_LIMIT, forumContentCountLabel } from '@/screen/entities/forum/text'
import { useStagedMedia } from '@/screen/features/forum/useStagedMedia'
import { useRemarkStore } from '@/screen/app/store/remark'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import ImageLightbox from '@/screen/shared/ui/ImageLightbox.vue'
import UploadProgress from '@/screen/shared/ui/UploadProgress.vue'

const MAX_IMAGES = 3

const yundu = useYundu()
const auth = useAuthStore()
const props = defineProps({
  postId: { type: [String, Number], required: true },
  /** 回复目标（{ commentId, floor?, userId?, nickName, userName }，层内回复无 floor），为空即普通评论 */
  replyTo: { type: Object, default: null },
  /** 内联形态：B站式"跟手"回复框，展开即聚焦，样式更紧凑 */
  inline: { type: Boolean, default: false },
  /** 锚点 id：点"回复"时页面滚动定位用 */
  inputId: { type: String, default: 'forum-comment-input' }
})
const emit = defineEmits(['created', 'cancel-reply'])

const remarks = useRemarkStore()
// 回复目标展示名：好友备注优先，回退昵称/账号
const replyTargetName = computed(() => {
  const fallback = props.replyTo?.nickName || props.replyTo?.userName || ''
  return remarks.displayNameOf(props.replyTo?.userId, fallback) || fallback
})
const replyToLabel = computed(() =>
  props.replyTo?.floor != null ? `${props.replyTo.floor}楼 · ${replyTargetName.value}` : replyTargetName.value)

const textareaEl = ref(null)
onMounted(() => {
  if (props.inline) textareaEl.value?.focus()
})

const content = ref('')
const contentCountId = useId()
const contentCount = computed(() => countForumCharacters(content.value))
const isContentTooLong = computed(() => contentCount.value > FORUM_CONTENT_LIMIT)
const error = ref('')
const submitting = ref(false)
const previewUrl = ref('')
const imageInputEl = ref(null)

const media = useStagedMedia({ maxImages: MAX_IMAGES, allowVideo: false, onError: (e) => (error.value = e.message) })

function onPick(event) {
  error.value = ''
  media.addFiles(event.target.files)
  event.target.value = ''
}

async function submit() {
  if (submitting.value || isContentTooLong.value) return
  error.value = ''
  if (!content.value && !media.staged.value.length) {
    error.value = '评论内容与图片至少填写一项'
    return
  }
  submitting.value = true
  try {
    const attachments = await media.uploadAll(uploadForumFile)
    const comment = await createForumComment(props.postId, {
      content: content.value,
      attachments,
      replyToCommentId: props.replyTo?.commentId || null
    })
    content.value = ''
    media.clear()
    feedback.success(props.replyTo ? '回复已发送' : '评论已发布')
    emit('created', comment)
    emit('cancel-reply')
  } catch (exception) {
    feedback.error(exception.message || '评论发送失败，请稍后重试')
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.comment-input {
  display: grid;
  gap: 9px;
  padding: 14px;
  background: var(--screen-bg-card);
  border: 1px solid var(--screen-border-color-light);
  border-radius: 12px;
}

/* 内联"跟手"回复框：随所在楼层出现，更紧凑 */
.comment-input.is-inline {
  padding: 10px;
  border-radius: 9px;
}

.comment-input.is-inline textarea {
  min-height: 44px;
}

.comment-input__quote {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  padding: 8px 11px;
  background: var(--screen-bg-wash);
  border-left: 3px solid var(--screen-color-primary);
  border-radius: 6px;
}

.comment-input__quote p {
  margin: 0;
  color: var(--screen-text-secondary);
  font-size: 11px;
}

.comment-input__quote strong {
  color: var(--screen-color-primary);
}

.comment-input__quote button {
  display: inline-flex;
  color: var(--screen-text-secondary);
  background: transparent;
  border: 0;
  cursor: pointer;
}

.comment-input__staging {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px;
}

.comment-input__stage-item {
  position: relative;
  width: 58px;
  height: 58px;
  overflow: hidden;
  background: var(--screen-bg-wash);
  border: 1px solid var(--screen-border-hairline);
  border-radius: 8px;
  cursor: zoom-in;
}

.comment-input__stage-item img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.comment-input__stage-remove {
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

.comment-input__stage-count {
  color: var(--screen-text-secondary);
  font-size: 10px;
}

.comment-input__row {
  display: grid;
  gap: 9px;
}

.comment-input__row textarea {
  width: 100%;
  min-height: 56px;
  padding: 10px 12px;
  color: var(--screen-text-primary);
  background: var(--screen-bg-wash);
  border: 1px solid var(--screen-border-color-light);
  border-radius: 9px;
  outline: 0;
  font-size: 12px;
  font-family: inherit;
  line-height: 1.7;
  resize: vertical;
}

.comment-input__row textarea:focus {
  border-color: var(--screen-color-primary);
}

.comment-input__actions {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
}

.comment-input__actions > button:first-child {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 32px;
  height: 32px;
  color: var(--screen-text-secondary);
  background: var(--screen-bg-wash);
  border: 0;
  border-radius: 8px;
  cursor: pointer;
}

.comment-input__actions > button:first-child:hover {
  color: var(--screen-color-primary);
}

.comment-input__submission {
  display: flex;
  align-items: center;
  justify-content: flex-end;
  flex-wrap: wrap;
  gap: 4px 10px;
}

.comment-input__content-count {
  margin: 0;
  color: var(--screen-text-secondary);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

.comment-input__content-count.is-over-limit {
  color: var(--screen-color-danger);
}

.comment-input__send {
  min-height: 34px;
  padding: 0 20px;
  color: var(--screen-text-on-primary, #fff);
  background: var(--screen-color-primary);
  border: 0;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}

@media (max-width: 767px) {
  .comment-input__actions > button:first-child,
  .comment-input__quote button,
  .comment-input__send { min-width: 44px; min-height: 44px; }
}

.comment-input__send:disabled {
  opacity: 0.55;
  cursor: not-allowed;
}

.comment-input__error {
  margin: 0;
  color: var(--screen-color-danger);
  font-size: 11px;
}

</style>
