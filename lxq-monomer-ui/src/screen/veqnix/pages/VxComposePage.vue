<template>
  <div class="vx-page vx-compose-page">
    <VxTopBar mode="detail" :edge-fade="edgeFade">
      <template #left>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="关闭" @click="goBack('/forum')">
          <VxIcon name="x" :size="20" />
        </VxGlass>
      </template>
      <template #actions>
        <button
          type="button"
          class="vx-publish-btn vx-tap"
          :class="{ 'is-dim': !canSubmit }"
          :disabled="!canSubmit || submitting"
          @click="submit"
        >
          {{ submitting ? '发布中…' : (editId ? '保存' : '发布') }}
        </button>
      </template>
    </VxTopBar>

    <div v-if="loadingEdit" class="vx-compose-skel">
      <div class="vx-skel" style="height: 36px; width: 70%;"></div>
      <div class="vx-skel" style="height: 160px; border-radius: 20px; margin-top: 18px;"></div>
    </div>

    <div v-else class="vx-compose-body">
      <input
        v-model="title"
        type="text"
        maxlength="120"
        placeholder="起个标题"
        class="vx-compose-title"
      />

      <textarea
        ref="bodyRef"
        v-model="content"
        rows="6"
        placeholder="写点想聊的..."
        class="vx-compose-text"
      />

      <!-- 已选媒体横滑卡片（带上传圆环进度 1:1 复刻 AppCompose） -->
      <div v-if="mediaItems.length" class="vx-media-strip">
        <div
          v-for="(item, idx) in mediaItems"
          :key="item.localId"
          class="vx-media-card"
          @click="promoteCover(idx)"
        >
          <video v-if="item.kind === 'video' && item.preview" :src="item.preview" muted playsinline class="vx-media-el" />
          <img v-else-if="item.preview" :src="item.preview" alt="" class="vx-media-el" />

          <!-- 上传进度圆环 -->
          <div v-if="item.uploading" class="vx-upload-mask">
            <svg viewBox="0 0 64 64" class="vx-ring">
              <circle cx="32" cy="32" r="26" class="vx-ring-track" />
              <circle
                cx="32"
                cy="32"
                r="26"
                class="vx-ring-fill"
                :stroke-dasharray="163.36"
                :stroke-dashoffset="163.36 * (1 - item.progress / 100)"
              />
            </svg>
            <span class="vx-ring-pct">{{ item.progress }}%</span>
          </div>

          <button
            type="button"
            class="vx-media-rm vx-tap"
            aria-label="移除"
            @click.stop="removeMedia(idx)"
          >
            <VxIcon name="x" :size="15" />
          </button>
        </div>
      </div>

      <p v-if="mediaItems.length > 1" class="vx-caption vx-media-tip">
        点一下任意图片可换到第一张当封面
      </p>

      <div v-if="emojiOpen" class="vx-compose-emojis">
        <button v-for="e in emojis" :key="e" type="button" class="vx-emoji-chip vx-tap" @click="insertText(e)">{{ e }}</button>
      </div>
    </div>

    <!-- 底部悬浮液态玻璃工具条（图片 / 视频 / 表情 / 提到） -->
    <div class="vx-compose-dock">
      <VxGlass kind="thick" :radius="28" class="vx-compose-toolbar">
        <button type="button" class="vx-tool-item vx-tap" @click="imageInputRef?.click()">
          <VxIcon name="image" :size="20" />
          <span>图片</span>
        </button>
        <button type="button" class="vx-tool-item vx-tap" @click="videoInputRef?.click()">
          <VxIcon name="video" :size="20" />
          <span>视频</span>
        </button>
        <button type="button" class="vx-tool-item vx-tap" @click="emojiOpen = !emojiOpen">
          <VxIcon name="smile" :size="20" />
          <span>表情</span>
        </button>
        <button type="button" class="vx-tool-item vx-tap" @click="insertText('@')">
          <VxIcon name="at-sign" :size="20" />
          <span>提到</span>
        </button>
      </VxGlass>
    </div>

    <input ref="imageInputRef" type="file" accept="image/*" multiple hidden @change="onFilesPicked($event, 'image')" />
    <input ref="videoInputRef" type="file" accept="video/*" hidden @change="onFilesPicked($event, 'video')" />
  </div>
</template>

<script setup>
import { computed, inject, onMounted, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { createForumPost, fetchForumPost, updateForumPost, uploadForumFile } from '@/screen/entities/forum/api'
import { resolveMediaUrl } from '@/screen/entities/forum/media'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxIcon from '../components/VxIcon.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const route = useRoute()
const router = useRouter()
const goBack = inject('vx-go-back', () => router.replace('/forum'))

const editId = computed(() => route.query.edit ? String(route.query.edit) : '')
const loadingEdit = ref(false)
const title = ref('')
const content = ref('')
const mediaItems = ref([])
const submitting = ref(false)
const emojiOpen = ref(false)
const bodyRef = ref(null)
const imageInputRef = ref(null)
const videoInputRef = ref(null)
let seq = 0

const emojis = ['😀', '😂', '🥹', '🌿', '☕️', '🌃', '✨', '🔥', '👍', '🎉', '🐱', '🎵']

const hasUploading = computed(() => mediaItems.value.some((m) => m.uploading))
const canSubmit = computed(() => Boolean(title.value.trim()) && !hasUploading.value)

function insertText(str) {
  content.value = `${content.value}${str}`
  bodyRef.value?.focus()
}

function promoteCover(idx) {
  if (idx <= 0 || mediaItems.value[idx]?.uploading) return
  const [picked] = mediaItems.value.splice(idx, 1)
  mediaItems.value.unshift(picked)
  feedback.info('已设为封面图')
}

function removeMedia(idx) {
  const [removed] = mediaItems.value.splice(idx, 1)
  if (removed?.objectUrl) URL.revokeObjectURL(removed.objectUrl)
}

async function onFilesPicked(e, kind) {
  const files = Array.from(e.target.files || [])
  e.target.value = ''
  if (!files.length) return
  for (const file of files.slice(0, 9 - mediaItems.value.length)) {
    const objectUrl = URL.createObjectURL(file)
    const entry = {
      localId: `m-${++seq}`,
      kind,
      name: file.name,
      size: file.size,
      preview: objectUrl,
      objectUrl,
      url: '',
      uploading: true,
      progress: 8
    }
    mediaItems.value.push(entry)
    uploadOne(entry, file)
  }
}

async function uploadOne(entry, file) {
  try {
    const res = await uploadForumFile(file, (evt) => {
      if (evt.total) {
        entry.progress = Math.min(99, Math.max(8, Math.round((evt.loaded / evt.total) * 100)))
      }
    })
    entry.url = res?.url || ''
    entry.name = res?.name || file.name
    entry.progress = 100
    entry.uploading = false
  } catch (err) {
    mediaItems.value = mediaItems.value.filter((m) => m.localId !== entry.localId)
    if (entry.objectUrl) URL.revokeObjectURL(entry.objectUrl)
    feedback.error(err?.message || '上传失败')
  }
}

async function submit() {
  if (!canSubmit.value || submitting.value) return
  submitting.value = true
  try {
    const attachments = mediaItems.value
      .filter((m) => m.url)
      .map((m) => ({ kind: m.kind, url: m.url, name: m.name, size: m.size || 0 }))
    const payload = {
      title: title.value.trim(),
      content: content.value.trim(),
      attachments
    }
    const saved = editId.value
      ? await updateForumPost(editId.value, payload)
      : await createForumPost(payload)
    feedback.success(editId.value ? '已保存修改' : '发布成功')
    const targetId = saved?.postId || editId.value
    if (targetId) router.replace(`/forum/${targetId}`)
    else router.replace('/forum')
  } catch (err) {
    feedback.error(err?.message || '发布失败')
  } finally {
    submitting.value = false
  }
}

onMounted(async () => {
  if (!editId.value) return
  loadingEdit.value = true
  try {
    const post = await fetchForumPost(editId.value)
    title.value = post?.title || ''
    content.value = post?.content || ''
    mediaItems.value = (post?.attachments || []).map((a) => ({
      localId: `m-${++seq}`,
      kind: a.kind || 'image',
      name: a.name || '',
      size: a.size || 0,
      url: a.url,
      preview: resolveMediaUrl(a.url),
      uploading: false,
      progress: 100
    }))
  } catch (err) {
    feedback.error(err?.message || '加载帖子失败')
  } finally {
    loadingEdit.value = false
  }
})
</script>

<style scoped>
.vx-compose-page {
  padding-bottom: calc(var(--vx-safe-bottom) + 110px);
}

.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-publish-btn {
  height: 44px;
  padding: 0 22px;
  border-radius: 22px;
  background: var(--brand);
  color: var(--onbrand);
  font-size: 15px;
  font-weight: 600;
  transition: opacity 0.2s ease;
}

.vx-publish-btn.is-dim {
  opacity: 0.4;
}

.vx-compose-body {
  padding-top: 10px;
}

.vx-compose-title {
  width: 100%;
  font-size: 26px;
  line-height: 36px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: var(--ink);
  margin-bottom: 14px;
}

.vx-compose-title::placeholder {
  color: var(--sub);
  opacity: 0.6;
}

.vx-compose-text {
  width: 100%;
  min-height: 156px;
  font-size: 16px;
  line-height: 27px;
  color: var(--ink);
  resize: none;
  margin-bottom: 20px;
}

.vx-compose-text::placeholder {
  color: var(--sub);
  opacity: 0.7;
}

.vx-media-strip {
  display: flex;
  gap: 12px;
  overflow-x: auto;
  scrollbar-width: none;
  margin: 0 -20px 10px;
  padding: 0 20px;
}
.vx-media-strip::-webkit-scrollbar { display: none; }

.vx-media-card {
  position: relative;
  flex: none;
  width: 168px;
  height: 204px;
  border-radius: 22px;
  overflow: hidden;
  background: var(--fill);
}

.vx-media-el {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-upload-mask {
  position: absolute;
  inset: 0;
  background: rgba(15, 22, 34, 0.36);
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-ring {
  width: 64px;
  height: 64px;
  transform: rotate(-90deg);
}

.vx-ring-track {
  fill: rgba(255, 255, 255, 0.72);
  stroke: rgba(255, 255, 255, 0.35);
  stroke-width: 5;
}

.vx-ring-fill {
  fill: none;
  stroke: var(--brand);
  stroke-width: 5;
  stroke-linecap: round;
  transition: stroke-dashoffset 0.2s ease;
}

.vx-ring-pct {
  position: absolute;
  font-size: 13px;
  font-weight: 700;
  color: #11161f;
  font-variant-numeric: tabular-nums;
}

.vx-media-rm {
  position: absolute;
  top: 10px;
  right: 10px;
  width: 28px;
  height: 28px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.88);
  color: #11161f;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-media-tip {
  margin: 4px 0 0;
  color: var(--sub);
}

.vx-compose-emojis {
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 8px;
  margin-top: 14px;
  padding: 12px;
  border-radius: 22px;
  background: var(--card);
}

.vx-emoji-chip {
  height: 40px;
  font-size: 22px;
}

.vx-compose-dock {
  position: fixed;
  left: 16px;
  right: 16px;
  bottom: calc(var(--vx-safe-bottom) + 12px);
  z-index: 40;
}

.vx-compose-toolbar {
  height: 56px;
  padding: 0 12px;
  display: grid;
  grid-template-columns: repeat(4, 1fr);
  align-items: center;
}

.vx-tool-item {
  height: 44px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  color: var(--ink);
  font-size: 14px;
  font-weight: 500;
}
</style>
