<template>
  <Teleport :to="container || 'body'">
    <dialog
      ref="dialog"
      class="portal-overlay image-lightbox"
      :class="{ 'is-video': video, 'chat-view': chat, 'hide-chrome': chat && hidden, 'is-app': chat && mobileApp }"
      :data-contained="container ? '' : undefined"
      data-quiet-motion
      :aria-label="video ? '视频预览' : '图片预览'"
      @keydown="onKeydown"
      @play.capture="obscured && $event.target.pause()"
      @cancel.prevent="requestClose"
      @click.self.stop="tap(true)"
      @click.capture="guardClick"
      @contextmenu="contextMenu"
      @pointerdown="startGesture"
      @pointermove="moveGesture"
      @pointerup="endGesture"
      @pointercancel="endGesture"
      @lostpointercapture="endGesture"
      @wheel.prevent.stop="onWheel"
    >
      <template v-if="active">
        <div v-if="chat && failed" class="chat-failed" role="status">加载失败，请滑动切换或保存原件</div>
        <div v-if="previewStyle && !chat" class="image-lightbox__preview" :style="previewStyle" role="status">
          <span>{{ failed ? '原图加载失败' : '正在加载原图…' }}</span>
        </div>
        <div v-if="chat" ref="track" class="chat-track" @click.stop="tap(false)" @dblclick.stop="!mobileApp && doubleTap()">
          <div v-for="page in pages" :key="page.key" class="gallery-pane" :data-offset="page.delta"
               :aria-hidden="!!page.delta" :inert="!!page.delta"
               :style="{ transform: 'translate3d(' + (100 * page.delta) + '%,0,0)' }">
            <VideoPlayer v-if="page.kind === 'video'" :src="page.url" :standby="!!page.delta"
                         :autoplay="!page.delta" :contained="!!container" @keydown="blockNonChat"
                         @error="failed = true" />
            <template v-else>
              <div v-if="!page.delta && !mobileApp && previewStyle && !failed"
                   class="image-lightbox__preview" :style="previewStyle" role="status">
                <span>正在加载原图…</span>
              </div>
              <img v-else-if="page.delta || !loaded" class="chat-thumb" :src="page.preview" alt="" draggable="false" />
              <img v-if="!page.delta" :ref="bindPhoto" class="chat-original" :src="page.url" :alt="alt"
                   :style="[imageStyle, { opacity: loaded ? 1 : 0 }]" :draggable="false"
                   @load="loaded = true" @error="failed = true" />
            </template>
          </div>
        </div>
        <div v-else class="image-lightbox__image-shell"
             :class="{ 'is-dragging': dragging, 'is-zoomed': scale > 1 }"
             @click.stop="tap(false)" @dblclick.stop="doubleTap">
          <VideoPlayer v-if="video" :key="itemKey || currentUrl" :src="currentUrl" autoplay :contained="!!container"
                       @pointerdown="blockNonChat" @keydown="blockNonChat" @error="failed = true" />
          <img v-else ref="photo" v-resource-image="{ lazy: false }" :key="itemKey || currentUrl"
               :src="currentUrl" :alt="alt" @load="loaded = true" @error="failed = true"
               :style="imageStyle" draggable="false" @dragstart.prevent />
        </div>
        <slot name="feedback" />

        <div class="image-lightbox__top image-lightbox__chrome" @click.stop>
          <slot name="caption" />
          <span v-if="safeUrls.length > 1 && !partial" class="image-lightbox__count">
            {{ safeCurrent + 1 }} / {{ safeUrls.length }}
          </span>
          <span v-if="!video && !chat" class="image-lightbox__hint">滚轮缩放 · 双击复位</span>
        </div>

        <button
          type="button"
          class="image-lightbox__close image-lightbox__chrome"
          :aria-label="video ? '关闭视频预览' : '关闭图片预览'"
          autofocus
          @click.stop="requestClose"
        >
          <AppIcon name="close" :size="18" />
        </button>

        <template v-if="safeUrls.length > 1 || partial">
          <button
            type="button"
            class="image-lightbox__nav image-lightbox__chrome is-prev"
            :disabled="!loop && !older && safeCurrent <= 0"
            aria-label="上一张"
            @click.stop="step(-1)"
          >
            <AppIcon name="arrow-left" :size="20" />
          </button>
          <button
            type="button"
            class="image-lightbox__nav image-lightbox__chrome is-next"
            :disabled="!loop && !newer && safeCurrent >= safeUrls.length - 1"
            aria-label="下一张"
            @click.stop="step(1)"
          >
            <AppIcon name="arrow-right" :size="20" />
          </button>
        </template>

        <div v-if="!video" class="image-lightbox__zoom image-lightbox__chrome" @click.stop>
          <button type="button" aria-label="缩小图片" :disabled="scale <= MIN_SCALE" @click="zoomBy(1 / ZOOM_STEP)">−</button>
          <button type="button" class="image-lightbox__zoom-value" title="恢复适应窗口" @click="resetView">
            {{ Math.round(scale * 100) }}%
          </button>
          <button type="button" aria-label="放大图片" :disabled="scale >= MAX_SCALE" @click="zoomBy(ZOOM_STEP)">+</button>
        </div>

        <div class="image-lightbox__actions image-lightbox__chrome" @click.stop>
          <slot name="actions" :close="requestClose" :reset="resetView"></slot>
        </div>
      </template>
    </dialog>
  </Teleport>
</template>

<script setup>
import VideoPlayer from '@/screen/shared/ui/VideoPlayer.vue'
import { imageVariant } from '@/utils/imageVariant'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'

const MIN_SCALE = 0.25
const MAX_SCALE = 5
const ZOOM_STEP = 1.2

const props = defineProps({
  visible: { type: Boolean, default: false },
  video: Boolean,
  chat: Boolean,
  mobileApp: Boolean,
  obscured: Boolean,
  itemKey: String,
  pages: Array,
  older: Boolean,
  newer: Boolean,
  urls: { type: Array, default: () => [] },
  previewSize: { type: String, default: 'm' },
  current: { type: Number, default: 0 },
  alt: { type: String, default: '图片预览' },
  loop: { type: Boolean, default: false },
  container: { type: Object, default: null }
})

const emit = defineEmits(['close', 'step', 'more'])
const partial = computed(() => props.older || props.newer)
const hidden = ref(false)
const track = ref(null)
function bindPhoto(element) { photo.value = element }
let slide = 0, drop = 0, animation, shade
function frame(x, y) {
  return 'translate3d(' + x + 'px,' + y + 'px,0) scale(' + (1 - Math.min(y / 950, .32)) + ')'
}
function paint(x, y) {
  slide = x
  drop = y
  if (!track.value) return
  track.value.classList.toggle('pulling', y > 0)
  track.value.style.transform = frame(x, y)
  if (y || dialog.value.style.opacity) dialog.value.style.opacity = y ? String(Math.max(.18, 1 - y / 360)) : ''
}
function interrupt() {
  if (!animation) return
  const matrix = new DOMMatrixReadOnly(getComputedStyle(track.value).transform)
  animation.cancel()
  shade?.cancel()
  animation = null
  paint(matrix.m41, matrix.m42)
}
// Move the three pages as one compositor layer. Rebase the keyed pages only
// after the incoming page has fully covered the viewport.
function settle(direction, speed = 0, close = false) {
  const width = dialog.value.clientWidth
  const end = -direction * width
  const y = close ? Math.max(drop, 340) : 0
  const duration = matchMedia('(prefers-reduced-motion: reduce)').matches ? 1
    : Math.round(Math.max(150, Math.min(260, 185 + 75 * Math.abs(end - slide) / width - 40 * Math.abs(speed))))
  const options = { duration, easing: 'cubic-bezier(.2,.72,.24,1)', fill: 'forwards' }
  animation = track.value.animate([{ transform: frame(slide, drop) }, { transform: frame(end, y) }], options)
  if (drop) shade = dialog.value.animate([{ opacity: dialog.value.style.opacity }, { opacity: close ? 0 : 1 }], options)
  const current = animation
  current.onfinish = () => {
    if (animation !== current) return
    current.cancel()
    shade?.cancel()
    animation = null
    paint(0, 0)
    if (close) requestClose()
    else if (direction) step(direction)
  }
}
let longPress, tapTimer, suppressUntil = 0, multi = false
function blockNonChat(event) {
  if (!props.chat ||
      (event.type === 'keydown' && !['ArrowLeft','ArrowRight','Escape'].includes(event.key))) event.stopPropagation()
}
function guardClick(event) {
  if (props.chat && performance.now() < suppressUntil && !event.target.closest('.image-lightbox__chrome')) {
    event.preventDefault()
    event.stopPropagation()
  }
}
function tap(backdrop) {
  if (moved || animation) return
  if (!props.chat) {
    if (backdrop) requestClose()
    return
  }
  if (tapTimer && props.mobileApp) return doubleTap()
  clearTimeout(tapTimer)
  tapTimer = setTimeout(() => { tapTimer = null; hidden.value = !hidden.value }, 250)
}
function doubleTap() {
  clearTimeout(tapTimer)
  tapTimer = null
  if (props.chat && props.video) return
  if (props.chat && scale.value === 1) zoomBy(2)
  else resetView()
}
function more() {
  clearTimeout(longPress)
  hidden.value = false
  suppressUntil = performance.now() + 500
  emit('more')
}
function contextMenu(event) {
  if (!props.chat || event.defaultPrevented || event.target.closest('.image-lightbox__chrome')) return
  event.preventDefault()
  if (performance.now() >= suppressUntil) more()
}

const safeUrls = computed(() => (props.urls || []).filter(Boolean))
const safeCurrent = computed(() => {
  if (!safeUrls.value.length) return 0
  return Math.min(Math.max(Number(props.current) || 0, 0), safeUrls.value.length - 1)
})
const currentUrl = computed(() => safeUrls.value[safeCurrent.value] || '')
const active = computed(() => props.visible && Boolean(currentUrl.value))

// 只在当前原图加载较慢或失败时显示对应尺寸的缩略图，不预取相邻页。
const loaded = ref(false)
const failed = ref(false)
const slow = ref(false)
watch([active, currentUrl, () => props.itemKey], ([open], _, cleanup) => {
  loaded.value = failed.value = slow.value = false
  if (!open || props.video) return
  const timer = setTimeout(() => { slow.value = true }, 150)
  cleanup(() => clearTimeout(timer))
}, { immediate: true })
const previewStyle = computed(() => {
  if ((props.chat && props.mobileApp) || props.video || loaded.value || (!failed.value && !slow.value)) return null
  const preview = imageVariant(currentUrl.value, props.previewSize)
  if (preview === currentUrl.value) return null
  return { backgroundImage: 'url(' + JSON.stringify(preview) + ')' }
})

const scale = ref(1)
const offsetX = ref(0)
const offsetY = ref(0)
const dragging = ref(false)
const photo = ref(null)
const pointers = new Map()
let gesture = null
let moved = false
const dialog = ref(null)
watch(() => props.obscured, covered => {
  if (covered) dialog.value?.querySelector('video')?.pause()
})
const imageStyle = computed(() => ({
  transform: `translate3d(${offsetX.value}px, ${offsetY.value}px, 0) scale(${scale.value})`
}))

function resetView() {
  clearTimeout(longPress)
  clearTimeout(tapTimer)
  tapTimer = null
  hidden.value = false
  animation?.cancel()
  shade?.cancel()
  animation = null
  paint(0, 0)
  scale.value = 1
  offsetX.value = 0
  offsetY.value = 0
  dragging.value = false
  moved = false
  pointers.clear()
  gesture = null
}

function position(zoom, x, y) {
  // 限制移动范围，避免拖动后整张照片离开视野。
  const bound = (v, size) => {
    const limit = Math.max(0, zoom - 1) * size / 2
    return Math.max(-limit, Math.min(v, limit))
  }
  scale.value = zoom
  offsetX.value = bound(x, photo.value?.offsetWidth || 0)
  offsetY.value = bound(y, photo.value?.offsetHeight || 0)
}

function zoomBy(factor) {
  if (props.video) return
  const zoom = Math.min(MAX_SCALE, Math.max(MIN_SCALE, scale.value * factor))
  const ratio = zoom / scale.value
  position(Math.abs(zoom - 1) < .015 ? 1 : zoom, offsetX.value * ratio, offsetY.value * ratio)
}

function onWheel(event) {
  // 触控板 delta 较小、传统滚轮较大；把单次倍率限制住，缩放既跟手也不会突然飞走。
  const factor = Math.min(1.28, Math.max(0.78, Math.exp(-event.deltaY * 0.0018)))
  zoomBy(factor)
}

function measure() {
  const [a, b = a] = pointers.values()
  return {
    x: (a.x + b.x) / 2, y: (a.y + b.y) / 2,
    distance: Math.max(1, Math.hypot(b.x - a.x, b.y - a.y))
  }
}

function rebaseGesture() {
  dragging.value = pointers.size === 2 || (pointers.size === 1 && scale.value > 1)
  if (!pointers.size) {
    gesture = null
    return
  }
  const rect = (photo.value || dialog.value).getBoundingClientRect()
  gesture = {
    ...measure(), scale: scale.value, left: offsetX.value, top: offsetY.value,
    centerX: rect.left + rect.width / 2, centerY: rect.top + rect.height / 2
  }
}

function startGesture(event) {
  if ((!photo.value && !(props.chat && props.video)) || event.button !== 0 || pointers.size >= 2 ||
      event.target.closest('.image-lightbox__chrome')) return
  if (props.chat) {
    if (event.target.closest('button:not(.chat-video__start)') || (event.target.tagName === 'VIDEO'
        && event.clientY > event.target.getBoundingClientRect().bottom - 62)) return
    clearTimeout(longPress)
    if (!pointers.size) {
      interrupt()
      suppressUntil = 0
      multi = false
      if (event.pointerType === 'touch') longPress = setTimeout(more, 510)
    } else {
      multi = true
      paint(0, 0)
    }
    if (props.video && multi) return
  }
  moved = pointers.size > 0
  pointers.set(event.pointerId, { x: event.clientX, y: event.clientY })
  event.target.setPointerCapture(event.pointerId)
  rebaseGesture()
  gesture.width = dialog.value.clientWidth
  gesture.baseX = slide
  gesture.baseY = drop
  gesture.sampleX = gesture.x
  gesture.sampleTime = event.timeStamp
  gesture.axis = slide ? 'x' : drop ? 'y' : ''
}

function moveGesture(event) {
  const point = pointers.get(event.pointerId)
  if (!point) return
  point.x = event.clientX
  point.y = event.clientY
  const { x, y, distance } = measure()
  const dx = x - gesture.x
  const dy = y - gesture.y
  if (Math.hypot(dx, dy) > 5) moved = true
  if (moved) {
    clearTimeout(longPress)
    clearTimeout(tapTimer)
    tapTimer = null
  }
  if (props.chat && moved && !multi && pointers.size === 1 && gesture.scale <= 1) {
    gesture.axis ||= Math.abs(dx) > Math.abs(dy) * 1.12 ? 'x' : 'y'
    if (gesture.axis === 'x') {
      const width = gesture.width
      const distance = Math.max(-width, Math.min(width, dx + gesture.baseX))
      const edge = !safeUrls.value[safeCurrent.value + (distance > 0 ? -1 : 1)]
      paint(distance * (edge ? .21 : 1), 0)
      const elapsed = event.timeStamp - gesture.sampleTime
      if (elapsed > 0) gesture.speed = (x - gesture.sampleX) / elapsed
      gesture.lastTime = event.timeStamp
      if (elapsed > 55) {
        gesture.sampleTime = event.timeStamp
        gesture.sampleX = x
      }
    } else paint(0, Math.max(0, dy + gesture.baseY))
    return
  }
  if (!dragging.value) return
  // 以初始双指中心下的图片像素为锚点，同时支持捏合和移动。
  const zoom = pointers.size === 1 ? gesture.scale
    : Math.min(MAX_SCALE, Math.max(Math.min(1, gesture.scale), gesture.scale * distance / gesture.distance))
  const delta = 1 - zoom / gesture.scale
  position(zoom, gesture.left + dx + (gesture.x - gesture.centerX) * delta,
    gesture.top + dy + (gesture.y - gesture.centerY) * delta)
}

function endGesture(event) {
  if (!pointers.delete(event.pointerId)) return
  clearTimeout(longPress)
  if (props.chat && !pointers.size) {
    if (moved || multi) suppressUntil = performance.now() + 300
    const released = event.type === 'pointerup' && !multi
    const speed = event.timeStamp - gesture.lastTime < 90 ? gesture.speed || 0 : 0
    const direction = -Math.sign(slide)
    const flip = released && direction && safeUrls.value[safeCurrent.value + direction]
      && (Math.abs(slide) >= dialog.value.clientWidth * .25 || (Math.abs(slide) > 16 && speed * direction < -.5))
    if (slide || drop) settle(flip ? direction : 0, speed, released && drop > 95)
    else if (released && !moved && props.mobileApp && !props.video && event.pointerType === 'touch'
      && performance.now() >= suppressUntil) {
      // WebView can omit the synthetic click immediately after a pinch or page change.
      tap(false)
      suppressUntil = performance.now() + 320
    }
  }
  rebaseGesture()
}

function requestClose() {
  emit('close')
}

function step(delta) {
  if (animation || pointers.size) return
  if ((delta < 0 && props.older) || (delta > 0 && props.newer)) return emit('step', delta)
  if (safeUrls.value.length <= 1) return
  if (!props.loop && (safeCurrent.value + delta < 0 || safeCurrent.value + delta >= safeUrls.value.length)) return
  emit('step', delta)
}

function onKeydown(event) {
  if (event.isComposing || event.ctrlKey || event.metaKey || event.altKey) return
  if (event.key === 'Tab' && props.container) {
    const buttons = [...dialog.value.querySelectorAll('button:not(:disabled)')]
    const edge = event.shiftKey ? buttons[0] : buttons.at(-1)
    const next = event.shiftKey ? buttons.at(-1) : buttons[0]
    if (next && (!buttons.includes(document.activeElement) || document.activeElement === edge)) {
      event.preventDefault()
      next.focus({ preventScroll: true })
    }
    return
  }
  switch (event.key) {
    case 'Escape': requestClose(); break
    case 'ArrowLeft': step(-1); break
    case 'ArrowRight': step(1); break
    case '+':
    case '=': zoomBy(ZOOM_STEP); break
    case '-': zoomBy(1 / ZOOM_STEP); break
    case '0': resetView(); break
    default: return
  }
  event.preventDefault()
  event.stopPropagation()
}

watch([active, dialog, () => props.container], ([open, element, container], [, , previousContainer]) => {
  if (!element) return
  if (element.open && Boolean(previousContainer) !== Boolean(container)) element.close()
  if (open && !element.open) {
    if (container) element.show()
    else element.showModal()
  }
  if (!open && element.open) element.close()
}, { immediate: true, flush: 'post' })

watch([active, currentUrl, () => props.itemKey || safeCurrent.value], resetView)
onBeforeUnmount(resetView)

onBeforeUnmount(() => dialog.value?.close())
</script>

<style scoped>
:global(html:has(.image-lightbox[open]:not([data-contained]))) { overflow: hidden; }

.image-lightbox.portal-overlay {
  --lightbox-text: #f7f4ec;
  position: fixed;
  inset: 0;
  width: 100%;
  height: 100%;
  max-width: none;
  max-height: none;
  min-height: 0;
  margin: 0;
  border: 0;
  padding: 64px 72px 78px;
  place-items: center;
  overflow: hidden;
  color: var(--lightbox-text);
  background-color: rgba(18, 17, 15, .96);
  background-image: var(--screen-paper-noise);
  overscroll-behavior: contain;
  touch-action: none;
}

.image-lightbox[open] { display: grid; }
.image-lightbox::backdrop { background: #151412; }

.image-lightbox__preview {
  position: absolute;
  inset: 64px 12px 84px;
  display: grid;
  place-items: end center;
  background: center / contain no-repeat;
  pointer-events: none;
}
.image-lightbox__preview span {
  padding: 6px 12px;
  color: #fff;
  background: rgba(19, 22, 31, .78);
  border-radius: 16px;
  font-size: 13px;
}

.image-lightbox__image-shell {
  position: relative;
  z-index: 1;
  display: grid;
  max-width: 100%;
  max-height: 100%;
  place-items: center;
  cursor: default;
  transform-origin: center;
  will-change: transform, filter, opacity;
}

.image-lightbox.portal-overlay.is-video[open] {
  background: #0b0b0e; grid-template: minmax(0, 1fr) / minmax(0, 1fr);
}
.image-lightbox.is-video .image-lightbox__image-shell { width:100%; height:100%; grid-template: minmax(0, 1fr) / minmax(0, 1fr); }
.image-lightbox__image-shell .chat-video { width:100%; height:100%; --video-quality-top:64px; }
.image-lightbox__image-shell.is-zoomed { cursor: grab; }
.image-lightbox__image-shell.is-dragging { cursor: grabbing; }

.image-lightbox__image-shell img {
  display: block;
  max-width: min(1200px, calc(100vw - 144px));
  max-height: calc(100vh - 142px);
  max-height: calc(100dvh - 142px);
  object-fit: contain;
  border-radius: 7px;
  box-shadow: 0 22px 70px rgba(0, 0, 0, .36);
  transition: transform 90ms ease-out;
  user-select: none;
  touch-action: none;
  -webkit-touch-callout: none;
  will-change: transform;
}

.image-lightbox__image-shell.is-dragging img { transition: none; }

.image-lightbox__top {
  position: absolute;
  top: 19px;
  left: 50%;
  z-index: 3;
  display: flex;
  align-items: center;
  gap: 10px;
  transform: translateX(-50%);
}

.image-lightbox__count,
.image-lightbox__hint {
  padding: 5px 12px;
  color: rgba(247, 244, 236, .9);
  background: rgba(247, 244, 236, .1);
  border: 1px solid rgba(247, 244, 236, .14);
  border-radius: 999px;
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

.image-lightbox__hint { color: rgba(247, 244, 236, .62); }

.image-lightbox__close,
.image-lightbox__nav {
  position: absolute;
  z-index: 3;
  display: grid;
  width: 44px;
  height: 44px;
  padding: 0;
  place-items: center;
  color: var(--lightbox-text);
  background: rgba(247, 244, 236, .1);
  border: 1px solid rgba(247, 244, 236, .14);
  border-radius: 50%;
  cursor: pointer;
}

.image-lightbox__close:hover,
.image-lightbox__nav:hover:not(:disabled) { background: rgba(247, 244, 236, .22); }
.image-lightbox__nav:disabled { opacity: .28; cursor: default; }
.image-lightbox__close { top: 18px; right: 22px; }
.image-lightbox__nav { top: 50%; transform: translateY(-50%); }
.image-lightbox__nav.is-prev { left: 18px; }
.image-lightbox__nav.is-next { right: 18px; }

.image-lightbox__zoom {
  position: absolute;
  bottom: 22px;
  left: 50%;
  z-index: 3;
  display: flex;
  height: 46px;
  align-items: stretch;
  overflow: hidden;
  background: rgba(247, 244, 236, .1);
  border: 1px solid rgba(247, 244, 236, .14);
  border-radius: 999px;
  transform: translateX(-50%);
}

.image-lightbox__zoom button {
  min-width: 44px;
  padding: 0 12px;
  color: var(--lightbox-text);
  background: transparent;
  border: 0;
  cursor: pointer;
  font-size: 18px;
}

.image-lightbox__zoom button:hover:not(:disabled) { background: rgba(247, 244, 236, .14); }
.image-lightbox__chrome button:focus-visible,
button.image-lightbox__chrome:focus-visible { outline: 2px solid currentColor; outline-offset: -3px; }
.image-lightbox__zoom button:disabled { opacity: .3; cursor: default; }
.image-lightbox__zoom .image-lightbox__zoom-value { min-width: 66px; border-inline: 1px solid rgba(247,244,236,.14); font-size: 11px; font-variant-numeric: tabular-nums; }

.image-lightbox__actions {
  position: absolute;
  right: 22px;
  bottom: 22px;
  z-index: 3;
}

@media (max-width: 767px) {
  .image-lightbox.portal-overlay { padding: 58px 12px 82px; }
  .image-lightbox__image-shell img { max-width: calc(100vw - 24px); max-height: calc(100dvh - 140px); }
  /* 放大后工具条叠在照片上，使用独立底色，避免被明亮的图片淹没。 */
  .image-lightbox .is-zoomed ~ :is(.image-lightbox__zoom, .image-lightbox__nav, .image-lightbox__close),
  .image-lightbox .is-zoomed ~ .image-lightbox__top .image-lightbox__count,
  .image-lightbox .is-zoomed ~ .image-lightbox__actions:not(:empty) {
    color: #fff;
    background: rgba(19, 22, 31, .78);
    border-radius: 999px;
  }
  .image-lightbox .is-zoomed ~ .image-lightbox__zoom button { color: #fff; }
  .image-lightbox__hint { display: none; }
  .image-lightbox__nav { top: auto; bottom: 23px; transform: none; }
  .image-lightbox__nav.is-prev { left: 12px; }
  .image-lightbox__nav.is-next { right: 12px; }
  .image-lightbox__actions { right: 12px; bottom: 70px; }
}

.image-lightbox.portal-overlay[data-contained] {
  position: absolute;
  z-index: 2;
  grid-template: minmax(0, 1fr) / minmax(0, 1fr);
  padding: 54px 10px 94px;
  pointer-events: auto;
}

.image-lightbox[data-contained] .image-lightbox__image-shell {
  width: 100%;
  height: 100%;
  grid-template: minmax(0, 1fr) / minmax(0, 1fr);
}

.image-lightbox[data-contained] .image-lightbox__image-shell img { max-width: 100%; max-height: 100%; }
.image-lightbox[data-contained] .image-lightbox__hint { display: none; }
.image-lightbox[data-contained] .image-lightbox__top { top: 13px; }
.image-lightbox[data-contained] .image-lightbox__close { top: 8px; right: 8px; }
.image-lightbox[data-contained] :is(.image-lightbox__close, .image-lightbox__nav) { width: 36px; height: 36px; }
.image-lightbox[data-contained] .image-lightbox__nav { top: auto; bottom: 12px; transform: none; }
.image-lightbox[data-contained] .image-lightbox__nav.is-prev { left: 8px; }
.image-lightbox[data-contained] .image-lightbox__nav.is-next { right: 8px; }
.image-lightbox[data-contained] .image-lightbox__zoom { bottom: 12px; height: 36px; }
.image-lightbox[data-contained] .image-lightbox__zoom button { min-width: 32px; padding: 0 5px; }
.image-lightbox[data-contained] .image-lightbox__zoom .image-lightbox__zoom-value { min-width: 48px; }
.image-lightbox[data-contained] .image-lightbox__actions { right: 10px; bottom: 56px; }

.chat-view.is-video .image-lightbox__top { --lightbox-text:white }
.chat-view.hide-chrome .image-lightbox__chrome { opacity:0; pointer-events:none }
.chat-view.is-app .image-lightbox__nav { display:none }
.chat-view .image-lightbox__top { max-width:calc(100% - 112px); white-space:nowrap; top:calc(16px + var(--vx-safe-top,0px)) }
.chat-view .image-lightbox__close { top:calc(10px + var(--vx-safe-top,0px)) }
.chat-view .image-lightbox__count { flex:none }
.chat-view .image-lightbox__actions { bottom:22px }
.chat-failed { position:absolute; z-index:2; pointer-events:none; background:#101114df; color:white; padding:10px 16px; border-radius:14px }
@media(max-width:900px) {
  .chat-view.portal-overlay { padding:calc(60px + var(--vx-safe-top,0px)) 0 106px }
  .chat-view .image-lightbox__actions { right:50%; transform:translateX(50%); bottom:58px }
  .chat-view .image-lightbox__nav { bottom:6px }
  .chat-view .image-lightbox__zoom { bottom:6px; height:42px }
  .chat-view .image-lightbox__image-shell img { max-width:100vw; max-height:calc(100dvh - 166px - var(--vx-safe-top,0px)); border-radius:0 }
}
.chat-view[data-contained] .image-lightbox__actions { right:50%; transform:translateX(50%); bottom:56px }
.chat-view[data-contained] .image-lightbox__image-shell img { max-width:100%; max-height:100% }
@media(prefers-reduced-motion:reduce) { .chat-view .image-lightbox__image-shell { transition:none!important } }

.chat-view::backdrop { background:transparent }
.chat-view .image-lightbox__chrome { transition:opacity .16s ease }
.chat-track, .gallery-pane { position:absolute; inset:0; will-change:transform; touch-action:none; user-select:none }
.pulling .gallery-pane[aria-hidden="true"] { visibility:hidden }
.gallery-pane { display:grid; place-items:center; grid-template:minmax(0,1fr) / minmax(0,1fr); overflow:hidden }
.gallery-pane>img { grid-area:1/1; object-fit:contain; max-width:100%; max-height:100%; -webkit-touch-callout:none; pointer-events:none }
.gallery-pane .chat-original { will-change:transform }
.gallery-pane .chat-video { height:100%; width:100%; border-radius:0; --video-quality-top:64px }
.gallery-pane :deep(.video-cover img) { object-fit:contain }
.gallery-pane :deep(.video-cover) { background:black }
.chat-view:not(.is-app) .gallery-pane { padding:60px 0 108px }
.chat-view.is-app.portal-overlay[open] { padding:0; background:#000; animation:none }
.chat-view.is-app :is(.image-lightbox__top,.image-lightbox__close,.image-lightbox__zoom) { display:none }
.chat-view.is-app .image-lightbox__actions { right:calc(10px + env(safe-area-inset-right,0px)); bottom:calc(10px + env(safe-area-inset-bottom,0px)); transform:none }
.chat-view.is-app .gallery-pane { background:#000 }
.chat-view.is-app .gallery-pane>img { width:100%; height:100% }
.chat-view.is-app .chat-video { height:calc(100% - 76px); align-self:start; background:#000; --video-quality-top:calc(14px + var(--vx-safe-top,0px)) }
.chat-view .chat-failed { z-index:2 }
</style>
