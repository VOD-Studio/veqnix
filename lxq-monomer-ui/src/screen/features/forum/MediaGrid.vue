<template>
  <div v-if="images.length || videos.length" class="media-grid" :class="{ 'is-compact': compact }">
    <div v-if="images.length" class="media-grid__gallery" :class="{ 'is-stacked': stackActive }">
      <div
        v-if="stackActive"
        :id="gridId"
        class="media-grid__tile media-grid__stage"
        :class="{ 'is-dragging': dragging }"
        :style="{ '--photo-drag-offset': `${dragOffset}px` }"
        role="group"
        tabindex="0"
        :aria-label="`第 ${activeIndex + 1} / ${images.length} 张图片`"
        aria-keyshortcuts="ArrowLeft ArrowRight Home End Enter"
        @keydown="handleStackKey"
      >
        <span class="media-grid__stack" aria-hidden="true"><i></i><i></i></span>
        <div class="media-grid__frame">
          <ImageReveal
            class="media-grid__image"
            :src="imageVariant(activeImage.url, 'l')"
            :alt="activeImage.name || '帖子图片'"
            :shared="activeIndex === coverIndex ? sharedCover : null"
          />
        </div>
        <button
          type="button"
          tabindex="-1"
          class="media-grid__cell"
          :aria-label="`预览${activeImage.name || '帖子图片'}`"
          title="查看大图"
          @pointerdown="startDrag"
          @pointermove="moveDrag"
          @pointerup="finishDrag"
          @pointercancel="cancelDrag"
          @lostpointercapture="cancelDrag"
          @click="previewStack"
        >
          <span class="media-grid__view" aria-hidden="true"><AppIcon name="eye" :size="15" /></span>
        </button>
      </div>
      <div v-else :id="gridId" class="media-grid__images" :class="`is-${imageLayout}`">
        <div
          v-for="(image, index) in shownImages"
          :key="image.url + index"
          class="media-grid__tile"
        >
          <span v-if="!expanded && isCompactStackTile(index)" class="media-grid__stack" aria-hidden="true">
            <i></i><i></i>
          </span>
          <ImageReveal
            class="media-grid__image"
            :src="imageVariant(image.url, compact ? 'm' : 'l')"
            :alt="image.name || '帖子图片'"
            :ratio="imageLayout === 'single' ? '4 / 3' : 1"
            :shared="index === coverIndex ? sharedCover : null"
          />
          <button type="button" class="media-grid__cell" :aria-label="`预览${image.name || '帖子图片'}`"
                  title="查看大图" @click="emit('preview', index)">
            <span class="media-grid__view" aria-hidden="true"><AppIcon name="eye" :size="15" /></span>
          </button>
          <button v-if="isCompactStackTile(index)" type="button" class="media-grid__more"
                  :aria-expanded="expanded" :aria-controls="gridId"
                  :aria-label="expanded ? '收起多图' : `展开另外 ${overflowCount} 张图片`"
                  @click="expanded = !expanded">
            {{ expanded ? '收起' : `+${overflowCount}` }}
          </button>
        </div>
      </div>
      <button
        v-if="overflowCount && !compact"
        type="button"
        class="media-grid__more"
        :aria-expanded="expanded"
        :aria-controls="gridId"
        :aria-label="expanded ? '收起多图' : `展开全部 ${images.length} 张图片`"
        @click="expanded = !expanded"
      >
        {{ expanded ? '收起' : `+${images.length - 1}` }}
      </button>
    </div>
    <div v-for="video in videos" :key="video.url" class="media-grid__videos">
      <VideoPlayer v-if="!compact" :src="resolveMediaUrl(video.url)" />
      <p v-else class="media-grid__video-badge">
        <AppIcon name="play" :size="12" />
        <span>视频</span>
      </p>
    </div>
  </div>
</template>

<script setup>
import VideoPlayer from '@/screen/shared/ui/VideoPlayer.vue'
import { imageVariant } from '@/utils/imageVariant'
import { computed, ref, useId, watch } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import ImageReveal from '@/screen/shared/ui/ImageReveal.vue'
import { resolveMediaUrl } from '@/screen/entities/forum/media'

const props = defineProps({
  attachments: { type: Array, default: () => [] },
  compact: { type: Boolean, default: false },
  limit: { type: Number, default: null },
  sharedCover: { type: Object, default: null }
})

const emit = defineEmits(['preview'])

const expanded = ref(false)
const activeIndex = ref(0)
const dragOffset = ref(0)
const dragging = ref(false)
const gridId = `media-grid-${useId()}`
const images = computed(() => (props.attachments || []).filter((item) => item?.kind === 'image'))
const videos = computed(() => (props.attachments || []).filter((item) => item?.kind === 'video'))
const previewLimit = computed(() => Math.max(1, Math.floor(props.limit ?? (props.compact ? 3 : 6))))
const overflowCount = computed(() => Math.max(0, images.value.length - previewLimit.value))
const stackActive = computed(() => overflowCount.value > 0 && !props.compact && !expanded.value)
const shownImages = computed(() => expanded.value ? images.value : images.value.slice(0, previewLimit.value))
const coverIndex = computed(() => images.value.findIndex((image) => image.url))
const activeImage = computed(() => images.value[activeIndex.value])

const swipeThreshold = 40
const dragSlop = 6
let gesture
let suppressClick = false

const imageLayout = computed(() => {
  const count = shownImages.value.length
  return count <= 1 ? 'single' : count === 2 ? 'double' : 'triple'
})

function isCompactStackTile(index) {
  return props.compact && overflowCount.value > 0 && index === previewLimit.value - 1
}

function goTo(index) {
  activeIndex.value = Math.max(0, Math.min(index, images.value.length - 1))
}

function handleStackKey(event) {
  let index
  switch (event.key) {
    case 'ArrowLeft': index = activeIndex.value - 1; break
    case 'ArrowRight': index = activeIndex.value + 1; break
    case 'Home': index = 0; break
    case 'End': index = images.value.length - 1; break
    case 'Enter':
      event.preventDefault()
      emit('preview', activeIndex.value)
      return
    default: return
  }
  event.preventDefault()
  goTo(index)
}

function startDrag(event) {
  if (gesture || !event.isPrimary || event.button !== 0) return
  suppressClick = false
  gesture = { pointerId: event.pointerId, x: event.clientX, y: event.clientY, moved: false, vertical: false }
  event.currentTarget.setPointerCapture(event.pointerId)
}

function moveDrag(event) {
  if (event.pointerId !== gesture?.pointerId || gesture.vertical) return
  const dx = event.clientX - gesture.x
  const dy = Math.abs(event.clientY - gesture.y)
  if (dy > dragSlop && dy > Math.abs(dx)) {
    gesture.vertical = true
    dragging.value = false
    dragOffset.value = 0
    return
  }
  if (Math.abs(dx) <= dragSlop && !gesture.moved) return
  gesture.moved = true
  dragging.value = true
  dragOffset.value = dx
}

function resetDrag() {
  gesture = undefined
  dragging.value = false
  dragOffset.value = 0
}

function finishDrag(event) {
  if (event.pointerId !== gesture?.pointerId) return
  moveDrag(event)
  const dx = event.clientX - gesture.x
  suppressClick = gesture.vertical || gesture.moved
  if (!gesture.vertical && Math.abs(dx) >= swipeThreshold) goTo(activeIndex.value - Math.sign(dx))
  resetDrag()
}

function cancelDrag(event) {
  if (event.pointerId !== gesture?.pointerId) return
  suppressClick = true
  resetDrag()
}

function previewStack(event) {
  if (!suppressClick || event.detail === 0) emit('preview', activeIndex.value)
}

watch([() => props.attachments, () => images.value.length], () => {
  expanded.value = false
  activeIndex.value = 0
  resetDrag()
})
</script>

<style scoped>
.media-grid {
  display: grid;
  gap: 7px;
}

.media-grid__images {
  display: grid;
  gap: 7px;
}

.media-grid__gallery { position: relative; min-width: 0; }
.media-grid__gallery.is-stacked {
  width: min(320px, calc(100% - var(--motion-photo-stack-gutter)));
  margin-bottom: var(--motion-photo-stack-gutter);
}

.media-grid__images.is-single { grid-template-columns: minmax(0, min(320px, 100%)); }
.media-grid__images.is-double { grid-template-columns: repeat(2, minmax(0, 1fr)); }
.media-grid__images.is-triple { grid-template-columns: repeat(3, minmax(0, 1fr)); }

.media-grid__tile {
  position: relative;
  min-width: 0;
  isolation: isolate;
}

.media-grid__image,
.media-grid__stack i,
.media-grid__cell {
  border: 1px solid var(--screen-border-hairline);
  border-radius: 8px;
}

.media-grid__stack i {
  position: absolute;
  z-index: -1;
  inset: 3px 2px 1px 4px;
  background: var(--screen-bg-card);
  pointer-events: none;
  transform: translate(var(--motion-photo-stack-near-x), var(--motion-photo-stack-near-y)) rotate(var(--motion-photo-stack-tilt));
}

.media-grid__stack i:first-child {
  transform: translate(var(--motion-photo-stack-far-x), var(--motion-photo-stack-far-y)) rotate(calc(-1 * var(--motion-photo-stack-tilt)));
}

.media-grid__stage .media-grid__cell {
  touch-action: pan-y;
  cursor: grab;
}
.media-grid__stage.is-dragging .media-grid__cell { cursor: grabbing; }
.media-grid__frame { overflow: clip; border-radius: 8px; }
.media-grid__stage:focus-visible {
  outline: 2px solid var(--portal-accent);
  outline-offset: 3px;
  border-radius: 8px;
}

.media-grid__cell {
  position: absolute;
  inset: 0;
  padding: 0;
  border-color: transparent;
  background: transparent;
  cursor: zoom-in;
}

.media-grid__view {
  position: absolute;
  inset: auto 6px 6px auto;
  z-index: 1;
  display: grid;
  width: 29px;
  height: 29px;
  place-items: center;
  color: var(--portal-on-primary);
  background: var(--portal-accent);
  border-radius: 50%;
  opacity: 0;
  pointer-events: none;
}

.media-grid__cell:active .media-grid__view,
:where(html:not([data-app-input='touch'])) .media-grid__cell:focus-visible .media-grid__view { opacity: 1; }

.media-grid__cell:active,
:where(html:not([data-app-input='touch'])) .media-grid__cell:focus-visible { box-shadow: inset 0 0 0 1px var(--portal-accent); }
.media-grid__cell:focus-visible { outline: 2px solid var(--portal-accent); outline-offset: 3px; }

html[data-portal-theme='tech'] :is(.media-grid__cell, .media-grid__image, .media-grid__stack i, .media-grid__view, .media-grid__more, .media-grid__stage, .media-grid__frame) {
  border-radius: 5px;
}
html[data-portal-theme='tech'] .media-grid__stage .media-grid__stack i {
  border-color: color-mix(in srgb, var(--portal-accent) 40%, var(--screen-border-hairline));
}

@media (hover: hover) {
  .media-grid__cell:hover { box-shadow: inset 0 0 0 1px var(--portal-accent); }
  .media-grid__cell:hover .media-grid__view { opacity: 1; }
}

@media (hover: none) {
  .media-grid__view { opacity: 1; }
}

@media (prefers-reduced-motion: no-preference) {
  .media-grid__cell { transition: box-shadow var(--motion-duration-150ms) var(--motion-ease-paper); }
  .media-grid__view { transition: opacity var(--motion-duration-150ms) var(--motion-ease-standard); }
  .media-grid__frame .media-grid__image {
    translate: clamp(calc(-1 * var(--motion-photo-drag-max)), var(--photo-drag-offset), var(--motion-photo-drag-max));
    transition: translate var(--motion-float-in) var(--motion-ease);
  }
  .media-grid__stage.is-dragging :is(.media-grid__cell, .media-grid__view, .media-grid__frame .media-grid__image) {
    transition: none;
  }
}

.media-grid__more {
  position: absolute;
  z-index: 2;
  top: 5px;
  right: 5px;
  min-width: 44px;
  min-height: 44px;
  padding: 4px 9px;
  color: var(--screen-text-on-primary);
  background: var(--screen-color-primary);
  border: 1px solid var(--screen-border-hairline);
  border-radius: 6px;
  font-size: var(--screen-font-xs);
  font-weight: 600;
}

.media-grid__more:focus-visible { outline: 2px solid var(--portal-accent); outline-offset: 2px; }

.media-grid__videos {
  display: grid;
  gap: 7px;
}

.media-grid__videos .chat-video {
  width: 100%;
  max-height: 420px;
  background: #000;
  border-radius: 8px;
}

.media-grid__video-badge {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  width: fit-content;
  padding: 5px 10px;
  color: var(--screen-text-secondary);
  background: var(--screen-bg-wash);
  border-radius: 999px;
  font-size: 10px;
}
</style>
