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
          {{ submitting ? (uploading ? '上传中…' : '发布中…') : (editId ? '保存' : '发布') }}
        </button>
      </template>
    </VxTopBar>

    <div v-if="loadingEdit" class="vx-compose-skel">
      <div class="vx-skel" style="height: 36px; width: 70%;"></div>
      <div class="vx-skel" style="height: 160px; border-radius: 20px; margin-top: 18px;"></div>
    </div>

    <!-- F18：编辑帖子加载失败时禁用提交并给重试/返回 -->
    <VxStateView
      v-else-if="editLoadError"
      icon="file"
      :icon-size="140"
      title="加载帖子失败"
      :desc="editLoadError"
      primary-label="重新加载"
      secondary-label="返回论坛"
      @primary="loadEditPost"
      @secondary="router.replace('/forum')"
    />

    <div v-else class="vx-compose-body">
      <div class="vx-title-wrap">
        <input
          v-model="title"
          type="text"
          maxlength="150"
          placeholder="起个标题"
          aria-label="帖子标题"
          class="vx-compose-title"
        />
        <span class="vx-caption vx-char-count">{{ title.length }}/150</span>
      </div>

      <textarea
        ref="bodyRef"
        v-model="content"
        rows="6"
        maxlength="10000"
        placeholder="写点想聊的…（支持 ## 标题分段）"
        aria-label="帖子正文"
        class="vx-compose-text"
      />
      <div class="vx-compose-meta-row">
        <span class="vx-caption">正文与图片/视频至少填写一项</span>
        <span class="vx-caption">{{ content.length }}/10000</span>
      </div>

      <!-- 已选媒体（F8/G7：提交时串行上传、失败保留重试、图片可预览、视频显示文件名和大小） -->
      <div v-if="media.staged.value.length" class="vx-media-strip">
        <div
          v-for="(item, idx) in media.staged.value"
          :key="item.id"
          class="vx-media-card"
          :class="{ 'is-video': item.kind === 'video', dragging: dragIndex === idx, destination: dragOver === idx }"
          :data-media-index="idx"
          @pointerdown="startMove($event, idx)"
          @pointermove="moveOver"
          @pointerup="finishMove"
          @pointercancel="cancelMove"
          @contextmenu.prevent
          @click="!moved && item.kind === 'image' && openImagePreview(idx)"
        >
          <div v-if="item.kind === 'video'" class="vx-video-tile">
            <VxIcon name="video" :size="28" />
            <span class="vx-video-name">{{ item.file?.name || item.name || '视频附件' }}</span>
            <span class="vx-caption">{{ formatBytes(item.file?.size || item.size || 0) }}</span>
          </div>
          <img v-else-if="item.preview" :src="item.preview" alt="" class="vx-media-el" />

          <button
            v-if="item.kind === 'image' && idx > 0"
            type="button"
            class="vx-cover-badge"
            :disabled="submitting"
            @click.stop="coverChoice = item"
          >
            设为封面
          </button>
          <span v-else-if="item.kind === 'image' && idx === 0" class="vx-cover-badge is-first">封面</span>

          <div v-if="uploading && !item.url && item.progress < 100" class="vx-upload-mask">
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

          <button v-if="idx" type="button" class="move-media" :disabled="submitting" @click.stop="moveMedia(idx)">← 前移</button>
          <button
            type="button"
            class="vx-media-rm vx-tap"
            aria-label="移除"
            :disabled="submitting"
            @click.stop="media.removeItem(item.id)"
          >
            <VxIcon name="x" :size="15" />
          </button>
        </div>
      </div>
    </div>

    <VxSheet fullscreen :open="!!coverChoice" title="调整封面" @close="coverChoice = null">
      <div v-if="coverChoice" class="vx-cover-picker">
        <strong>封面预览</strong>
        <article class="vx-card">
          <img :src="coverChoice.preview || coverChoice.url" alt="封面预览" />
          <h2>{{ title.trim() || '未命名帖子' }}</h2>
        </article>
        <strong>选择一张照片 <small>{{ coverImages.indexOf(coverChoice) + 1 }} / {{ coverImages.length }}</small></strong>
        <div class="vx-cover-strip">
          <button v-for="(image, i) in coverImages" :key="image.id" type="button"
                  :aria-pressed="image === coverChoice" @click="coverChoice = image">
            <img :src="image.preview || image.url" :alt="'第 ' + (i + 1) + ' 张照片'" />
          </button>
        </div>
        <p>选中的照片会移到首位，作为帖子封面。</p>
        <button type="button" class="vx-btn-solid" :disabled="submitting" @click="applyCover">设为封面</button>
        <button type="button" class="vx-btn-soft" @click="coverChoice = null">取消</button>
      </div>
    </VxSheet>
    <VxSheet fullscreen :open="mentionOpen" title="提到好友" @close="mentionOpen=false">
      <button type="button" class="vx-btn-text" @click="mentionOpen=false;insertAtCursor('@')">只插入 @</button>
      <VxPeople @select="mention" />
    </VxSheet>
    <!-- 底部悬浮工具条 -->
    <div class="vx-compose-dock">
      <div v-if="emojiOpen" class="vx-compose-emojis">
        <button v-for="e in emojis" :key="e" type="button" class="vx-emoji-chip vx-tap" @click="insertAtCursor(e)">{{ e }}</button>
      </div>
      <VxGlass kind="thick" :radius="26" class="vx-compose-toolbar">
        <div class="vx-compose-toolbar-inner">
          <button type="button" class="vx-tool-item vx-tap" :class="{ 'is-active': imageCount > 0 }" :disabled="submitting" @click="imageInputRef?.click()">
            <VxIcon name="image" :size="19" class="vx-tool-ic" />
            <span>图片{{ imageCount ? ` ${imageCount}` : '' }}</span>
          </button>
          <button type="button" class="vx-tool-item vx-tap" :class="{ 'is-active': videoCount > 0 }" :disabled="submitting" @click="videoInputRef?.click()">
            <VxIcon name="video" :size="19" class="vx-tool-ic" />
            <span>视频{{ videoCount ? ` ${videoCount}` : '' }}</span>
          </button>
          <button type="button" class="vx-tool-item vx-tap" :class="{ 'is-active': emojiOpen }" :aria-expanded="emojiOpen" @click="emojiOpen = !emojiOpen">
            <VxIcon name="smile" :size="19" class="vx-tool-ic" />
            <span>表情</span>
          </button>
          <button type="button" class="vx-tool-item vx-tap" @click="mentionOpen=true">
            <VxIcon name="at-sign" :size="19" class="vx-tool-ic" />
            <span>提到</span>
          </button>
        </div>
      </VxGlass>
    </div>

    <input ref="imageInputRef" type="file" accept="image/png,image/jpeg,image/gif,image/webp" multiple hidden @change="onFilesPicked" />
    <input ref="videoInputRef" type="file" accept="video/mp4,video/webm" hidden @change="onFilesPicked" />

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
import { computed, inject, nextTick, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { createForumPost, fetchForumPost, updateForumPost, uploadForumFile } from '@/screen/entities/forum/api'
import { useStagedMedia } from '@/screen/features/forum/useStagedMedia'
import ImageLightbox from '@/screen/shared/ui/ImageLightbox.vue'
import feedback from '@/utils/feedback'
import { useBackLayer, useLeaveGuard } from '../composables/useBackLayer'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxIcon from '../components/VxIcon.vue'
import VxStateView from '../components/VxStateView.vue'
import VxLegacy from '../components/VxLegacy.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const route = useRoute()
const router = useRouter()
const goBack = inject('vx-go-back', () => router.replace('/forum'))

const editId = computed(() => route.query.edit ? String(route.query.edit) : '')
const loadingEdit = ref(false)
const editLoadError = ref('')
const title = ref('')
const content = ref('')
const initialSnapshot = ref({ title: '', content: '', urls: '' })
const submitting = ref(false)
const uploading = ref(false)
const savedSuccessfully = ref(false)
import VxSheet from '../components/VxSheet.vue'
import VxPeople from '../components/VxPeople.vue'
const emojiOpen = ref(false)
const mentionOpen=ref(false)
function mention(user){
  mentionOpen.value=false
  insertAtCursor('@'+(user.nickName||user.userName)+' ')
}
const dragIndex = ref(-1)
const dragOver = ref(-1)
let moveTimer, activePointer, moved = false
function startMove(event, index) {
  moved = false
  if (!event.isPrimary || event.target.closest('button') || submitting.value || media.staged.value.length < 2) return
  const card = event.currentTarget
  activePointer = event.pointerId
  card.setPointerCapture(activePointer)
  moveTimer = setTimeout(() => {
    if (!card.isConnected || !card.hasPointerCapture(activePointer)) return
    dragIndex.value = index
    moved = true
  }, 320)
}
function moveOver(event) {
  if (event.pointerId !== activePointer || dragIndex.value < 0) return
  const dest = document.elementFromPoint(event.clientX, event.clientY)?.closest('[data-media-index]')
  dragOver.value = dest ? Number(dest.dataset.mediaIndex) : -1
}
function finishMove(event) {
  if (event.pointerId !== activePointer) return
  const source = dragIndex.value
  const target = dragOver.value
  if (!submitting.value && source >= 0 && target >= 0 && source !== target) {
    const list = media.staged.value
    list.splice(target, 0, ...list.splice(source, 1))
  }
  cancelMove()
}
function cancelMove() {
  clearTimeout(moveTimer)
  dragIndex.value = dragOver.value = -1
}
onBeforeUnmount(cancelMove)
function moveMedia(i){
  const list=media.staged.value
  list.splice(i-1,0,...list.splice(i,1))
}
const bodyRef = ref(null)
const imageInputRef = ref(null)
const videoInputRef = ref(null)
const previewState = reactive({ open: false, urls: [], index: 0 })

const emojis = ['😀', '😂', '🥹', '🌿', '☕️', '🌃', '✨', '🔥', '👍', '🎉', '🐱', '🎵']

const media = useStagedMedia({
  maxImages: 9,
  allowVideo: true,
  onError: (err) => feedback.warning(err?.message || '文件不符合要求')
})

const hasBodyOrMedia = computed(() => Boolean(content.value.trim() || media.staged.value.length))
const coverChoice = ref(null)
const coverImages = computed(() => media.staged.value.filter(m => m.kind === 'image'))
const imageCount = computed(() => coverImages.value.length)
function applyCover() {
  const idx = media.staged.value.indexOf(coverChoice.value)
  coverChoice.value = null
  promoteCover(idx)
}
const videoCount = computed(() => media.staged.value.filter((m) => m.kind === 'video').length)
const canSubmit = computed(() => Boolean(!editLoadError.value && title.value.trim() && hasBodyOrMedia.value))

const isDirty = computed(() => {
  if (savedSuccessfully.value || editLoadError.value) return false
  const curUrls = media.staged.value.map((m) => m.url || m.id).join(',')
  return (
    title.value.trim() !== initialSnapshot.value.title ||
    content.value.trim() !== initialSnapshot.value.content ||
    curUrls !== initialSnapshot.value.urls
  )
})

// F10: 表情盘打开时按返回键只关表情盘
useBackLayer(emojiOpen, () => { emojiOpen.value = false })

// F2 P0: 有未提交内容时，按返回键或左上角关闭均先弹确认
useLeaveGuard(() => isDirty.value, {
  title: '放弃编辑？',
  desc: '离开后未发布的内容与已选媒体将会丢失。',
  confirmLabel: '放弃并离开',
  cancelLabel: '继续编辑',
  onConfirm: () => {
    media.clear()
  }
})

function formatBytes(bytes) {
  const n = Number(bytes || 0)
  if (n >= 1024 * 1024) return `${(n / (1024 * 1024)).toFixed(1)} MB`
  if (n >= 1024) return `${Math.round(n / 1024)} KB`
  return `${n} B`
}

// F16: 在光标位置插入文本
function insertAtCursor(str) {
  const el = bodyRef.value
  if (el && typeof el.selectionStart === 'number') {
    const start = el.selectionStart
    const end = el.selectionEnd ?? start
    content.value = content.value.slice(0, start) + str + content.value.slice(end)
    nextTick(() => {
      const pos = start + str.length
      el.focus()
      el.setSelectionRange(pos, pos)
    })
  } else {
    content.value = `${content.value}${str}`
    bodyRef.value?.focus()
  }
}

function promoteCover(idx) {
  if (idx <= 0 || submitting.value) return
  const [picked] = media.staged.value.splice(idx, 1)
  media.staged.value.unshift(picked)
  feedback.info('已设为封面图')
}

function openImagePreview(idx) {
  const imgs = media.staged.value.filter((m) => m.kind === 'image' && m.preview)
  const target = media.staged.value[idx]
  const imgIdx = imgs.findIndex((m) => m.id === target?.id)
  if (!imgs.length) return
  previewState.urls = imgs.map((m) => m.preview)
  previewState.index = Math.max(0, imgIdx)
  previewState.open = true
}

function onFilesPicked(e) {
  const files = e.target.files
  if (files?.length) media.addFiles(files)
  e.target.value = ''
}

async function submit() {
  if (submitting.value || editLoadError.value) return
  if (!title.value.trim()) {
    feedback.warning('请先填写标题')
    return
  }
  if (!hasBodyOrMedia.value) {
    feedback.warning('正文与图片/视频至少填写一项')
    return
  }
  submitting.value = true
  try {
    let attachments = []
    if (media.staged.value.length) {
      uploading.value = true
      attachments = await media.uploadAll((file, onProgress) => uploadForumFile(file, onProgress))
      uploading.value = false
    }
    const payload = {
      title: title.value.trim(),
      content: content.value.trim(),
      attachments
    }
    const saved = editId.value
      ? await updateForumPost(editId.value, payload)
      : await createForumPost(payload)
    savedSuccessfully.value = true
    media.clear()
    feedback.success(editId.value ? '已保存修改' : '发布成功')
    const targetId = saved?.postId || editId.value
    const previous = history.state?.back
    const previousRoute = targetId && previous ? router.resolve(previous) : null
    // 从帖子详情进入编辑时，回到原详情即可让下一次侧滑直接回论坛列表，
    // 避免保存后留下一个重复的详情历史记录。
    if (targetId && previousRoute?.name === 'PortalForumDetail' &&
      String(previousRoute.params.id || '') === String(targetId)) {
      await router.back()
    } else if (targetId) {
      await router.replace(`/forum/${targetId}`)
    } else {
      await router.replace('/forum')
    }
  } catch (err) {
    // 上传失败时保留 media.staged 中的全部项目，用户可直接重试
    feedback.error(err?.message || '发布失败，请重试')
  } finally {
    uploading.value = false
    submitting.value = false
  }
}

async function loadEditPost() {
  if (!editId.value) return
  loadingEdit.value = true
  editLoadError.value = ''
  try {
    const post = await fetchForumPost(editId.value)
    if (!post) throw new Error('未找到该帖子')
    title.value = post.title || ''
    content.value = post.content || ''
    media.clear()
    media.seedExisting(post.attachments || [])
    initialSnapshot.value = {
      title: title.value.trim(),
      content: content.value.trim(),
      urls: media.staged.value.map((m) => m.url || m.id).join(',')
    }
  } catch (err) {
    editLoadError.value = err?.message || '加载帖子失败，请重试'
  } finally {
    loadingEdit.value = false
  }
}

onMounted(() => {
  if (editId.value) loadEditPost()
})

onBeforeUnmount(() => {
  media.clear()
})
</script>

<style scoped>
.move-media {position:absolute;right:3px;bottom:3px;z-index:2;min-height:28px;border-radius:14px;padding:4px 7px;background:#112345ba;color:white;font-size:12px}

.vx-compose-page {
  padding-bottom: calc(var(--vx-safe-bottom) + 110px);
}

.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-publish-btn {
  min-width: 64px;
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

.vx-cover-picker { display: grid; gap: 14px; min-width: 0; color: var(--ink) }
.vx-cover-picker article { padding: 10px; min-width: 0 }
.vx-cover-picker article img { display: block; width: 100%; height: clamp(130px, 30dvh, 330px); border-radius: 18px; object-fit: cover }
.vx-cover-picker h2 { margin: 12px 6px 6px; font-size: 18px; overflow-wrap: anywhere }
.vx-cover-picker p, .vx-cover-picker small { margin: 0; color: var(--sub); font-size: 14px }
.vx-cover-picker small { float: right }
.vx-cover-strip { display: flex; gap: 8px; overflow-x: auto; min-width: 0 }
.vx-cover-strip button { width: 80px; flex-shrink: 0; padding: 3px; border: 2px solid transparent; border-radius: 18px; background: transparent }
.vx-cover-strip button[aria-pressed=true] { border-color: var(--on) }
.vx-cover-strip img { display: block; width: 100%; aspect-ratio: 1; border-radius: 14px; object-fit: cover }
.vx-title-wrap {
  display: flex;
  align-items: baseline;
  gap: 8px;
  margin-bottom: 12px;
}

.vx-compose-title {
  flex: 1;
  min-width: 0;
  font-size: 24px;
  line-height: 34px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: var(--ink);
  caret-color: var(--on);
}

.vx-char-count {
  flex: none;
  font-variant-numeric: tabular-nums;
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
  caret-color: var(--on);
  resize: none;
  margin-bottom: 8px;
}

.vx-compose-text::placeholder {
  color: var(--sub);
  opacity: 0.7;
}

.vx-compose-meta-row {
  display: flex;
  justify-content: space-between;
  align-items: center;
  margin-bottom: 16px;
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

.vx-media-card.dragging { opacity:.55 }
.vx-media-card.destination { outline:3px solid var(--on);outline-offset:2px }
.vx-media-card img { -webkit-user-drag:none }
.vx-media-card {
  touch-action:none;user-select:none;
  position: relative;
  flex: none;
  width: 156px;
  height: 188px;
  border-radius: 20px;
  overflow: hidden;
  background: var(--fill);
}

.vx-video-tile {
  width: 100%;
  height: 100%;
  padding: 16px 12px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 8px;
  text-align: center;
  color: var(--ink);
}

.vx-video-name {
  font-size: 13px;
  font-weight: 600;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  overflow-wrap: anywhere;
}

.vx-media-el {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-cover-badge {
  position: absolute;
  left: 8px;
  bottom: 8px;
  min-height: 28px;
  padding: 0 10px;
  border-radius: 999px;
  background: rgba(0, 0, 0, .62);
  color: #fff;
  font-size: 11px;
  font-weight: 600;
}

.vx-cover-badge.is-first {
  background: var(--solid);
  color: var(--solidT);
  display: inline-flex;
  align-items: center;
}

.vx-upload-mask {
  position: absolute;
  inset: 0;
  background: rgba(15, 22, 34, 0.45);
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
  top: 6px;
  right: 6px;
  width: 32px;
  height: 32px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.9);
  color: #11161f;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-compose-emojis {
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 6px;
  margin-bottom: 10px;
  padding: 10px;
  border-radius: 24px;
  background: var(--gthick);
  box-shadow: var(--gsh), inset 0 0 0 1px color-mix(in srgb, var(--ink) 6%, transparent);
  -webkit-backdrop-filter: blur(16px) saturate(1.7);
  backdrop-filter: blur(16px) saturate(1.7);
}

.vx-emoji-chip {
  height: 44px;
  border-radius: 14px;
  font-size: 22px;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: background .16s ease, transform .16s ease;
}

.vx-emoji-chip:active {
  background: var(--fill);
}

.vx-compose-dock {
  position: fixed;
  left: 16px;
  right: 16px;
  max-width: 528px;
  margin: 0 auto;
  bottom: calc(var(--vx-safe-bottom) + 12px);
  z-index: 40;
}

.vx-compose-toolbar {
  width: 100%;
  height: 54px;
}

.vx-compose-toolbar-inner {
  width: 100%;
  height: 100%;
  padding: 5px;
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  align-items: center;
  gap: 4px;
}

.vx-tool-item {
  width: 100%;
  height: 44px;
  padding: 0 6px;
  border-radius: 21px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  color: var(--ink);
  font-size: 13.5px;
  line-height: 1;
  font-weight: 500;
  white-space: nowrap;
  transition: background .18s ease, color .18s ease, transform .16s ease;
}

.vx-tool-item .vx-tool-ic {
  flex: none;
  color: var(--on);
}

.vx-tool-item:active {
  background: var(--fill);
}

.vx-tool-item.is-active {
  background: var(--btn);
  color: var(--btnT);
}

.vx-tool-item.is-active .vx-tool-ic {
  color: var(--btnT);
}

.vx-tool-item:disabled {
  opacity: 0.45;
  pointer-events: none;
}

@media (max-width: 359px) {
  .vx-compose-dock {
    left: 10px;
    right: 10px;
  }

  .vx-tool-item {
    gap: 4px;
    padding: 0 4px;
    font-size: 12.5px;
  }
}
</style>
