<template>
  <section
    v-if="selected || $slots.status"
    :id="id"
    class="featured-carousel"
    :class="{ 'has-status-slot': $slots.status }"
    :aria-labelledby="labelledBy || `${id}-title`"
    :aria-roledescription="selected ? '轮播' : undefined"
    @keydown="onKeydown"
  >
    <header v-if="title || description" class="featured-carousel__heading">
      <h2 v-if="title" :id="`${id}-title`">{{ title }}</h2>
      <p v-if="description">{{ description }}</p>
    </header>

    <div
      ref="stage"
      class="featured-carousel__stage"
      :class="{ 'is-draggable': total > 1, 'is-dragging': dragging, 'is-short': total < 5, 'is-fallback': !selected }"
      :style="{ '--track-position': position }"
      @pointerdown="onPointerDown"
      @pointermove="onPointerMove"
      @pointerup="finishGesture($event, true)"
      @pointercancel="finishGesture"
      @lostpointercapture.self="finishGesture"
      @pointerleave="leaveStage"
      @dragstart.prevent
      @click.capture="suppressDragClick"
    >
      <slot v-if="!selected" name="status" />
      <RouterLink v-for="card in cards" :key="card.slot" :to="card.item.to" custom v-slot="{ href, navigate }">
        <a
          :href="href"
          :aria-label="card.item.title"
          :title="card.active ? undefined : card.item.title"
          :aria-current="card.active ? 'true' : undefined"
          :aria-hidden="!card.active || undefined"
          :aria-keyshortcuts="card.active && total > 1 ? 'ArrowLeft ArrowRight' : undefined"
          :tabindex="card.active ? 0 : -1"
          :data-active="card.active"
          :data-slot="card.slot"
          :data-outside="card.distance > (total < 5 ? 1 : 2) || undefined"
          :data-palette="card.item.palette"
          :style="{ '--slot': card.slot }"
          class="featured-carousel__cover"
          @click="activate($event, card, navigate)"
        >
          <slot name="cover" :item="card.item" :active="card.active">
            <ImageReveal
              v-if="card.item.image && !failedImages.has(card.item.image)"
              class="featured-carousel__image"
              :src="imageVariant(card.item.image, 'l')"
              alt=""
              @error="failedImages.add(card.item.image)"
            />
            <YunduArt v-else-if="yundu && card.fallback" class="yd-cover-art"
                      :scene="['bridge','waterfall','pine','books','river','tea'][card.index % 6]" />
            <img
              v-else-if="card.fallback"
              class="featured-carousel__image featured-carousel__image--original"
              :src="card.fallback"
              alt=""
              draggable="false"
              :loading="card.distance < 2 ? 'eager' : 'lazy'"
              decoding="async"
            />
            <span v-else class="featured-carousel__graphic" aria-hidden="true">
              <AppIcon :name="card.item.art === 'game' ? 'gamepad' : 'file'" :size="66" :stroke-width="1" />
            </span>
          </slot>
          <span class="featured-carousel__veil" aria-hidden="true" />
          <span v-if="ranked" class="featured-carousel__rank" aria-hidden="true">{{ formatIndex(card.index + 1) }}</span>
          <span v-if="card.item.eyebrow" class="featured-carousel__caption" aria-hidden="true">{{ card.item.eyebrow }}</span>
        </a>
      </RouterLink>
    </div>

    <div ref="selection" class="featured-carousel__selection" aria-live="polite">
      <Transition v-if="selected" name="featured-copy" @before-leave="hideLeavingCopy">
        <div :key="selected.id" class="featured-carousel__copy">
          <div class="featured-carousel__summary">
            <h3>{{ selected.title }}</h3>
            <p v-if="selected.description">{{ selected.description }}</p>
            <slot name="details" :item="selected" />
          </div>
          <RouterLink
            :to="selected.to"
            :aria-keyshortcuts="total > 1 ? 'ArrowLeft ArrowRight' : undefined"
            class="featured-carousel__action"
            @click="emit('open', selected, $event)"
          >
            {{ actionLabel }}
          </RouterLink>
        </div>
      </Transition>
    </div>
  </section>
</template>

<script setup>
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import { useYundu } from '@/screen/shared/theme/yundu'

const yundu = useYundu()
import { imageVariant } from '@/utils/imageVariant'
import { computed, nextTick, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { usePreferredReducedMotion } from '@vueuse/core'
import { useThemeStore } from '@/screen/app/store/theme'
import AppIcon from './AppIcon.vue'
import ImageReveal from './ImageReveal.vue'

const props = defineProps({
  id: { type: String, required: true },
  title: { type: String, default: '' },
  labelledBy: { type: String, default: '' },
  description: { type: String, default: '' },
  items: { type: Array, required: true },
  actionLabel: { type: String, required: true },
  ranked: Boolean
})
const emit = defineEmits(['open'])

const coverArt = {
  forum: ['/images/carousel/forum.webp', '/images/carousel/forum-archive.webp'],
  jobs: ['/images/carousel/jobs.webp', '/images/carousel/jobs-studio.webp', '/images/carousel/jobs-engineering.webp']
}
const theme = useThemeStore()
const selectedSlot = ref(0)
const position = ref(0)
const stage = ref(null)
const selection = ref(null)
const dragging = ref(false)
const failedImages = reactive(new Set())
const motion = usePreferredReducedMotion()
let gesture = null
let skipPointerClick = false
let frame

const total = computed(() => props.items.length)
const selectedIndex = computed(() => wrap(selectedSlot.value, total.value))
const selected = computed(() => props.items[selectedIndex.value])
const motionAllowed = computed(() => motion.value !== 'reduce' && !theme.ambientPaused)
const trackCenter = computed(() => Math.round(position.value))

const cards = computed(() => {
  const size = total.value
  const center = trackCenter.value
  // Slots keep a fixed order as the camera moves. Only recycle copies beyond the faded edges.
  const slots = size < 3
    ? props.items.map((_item, index) => index)
    : Array.from({ length: 9 }, (_, index) => center + index - 4)
  if (size > 2 && !slots.includes(selectedSlot.value)) slots.push(selectedSlot.value)
  return slots.map((slot) => {
    const index = wrap(slot, size)
    const item = props.items[index]
    const images = coverArt[item.art]
    return {
      item,
      index,
      slot,
      active: slot === selectedSlot.value,
      distance: Math.abs(slot - selectedSlot.value),
      fallback: images?.[index % images.length]
    }
  })
})

watch(() => props.items.map((item) => item.id), (ids, previous) => {
  if (ids.length === previous.length && ids.every((id, index) => id === previous[index])) return
  const activeId = previous[wrap(selectedSlot.value, previous.length)]
  stopAnimation()
  if (gesture) {
    skipPointerClick = Boolean(gesture.axis)
    gesture = null
    dragging.value = false
  }
  selectedSlot.value = Math.max(0, ids.indexOf(activeId))
  position.value = selectedSlot.value
})

watch(motionAllowed, (allowed) => {
  if (!allowed && frame !== undefined) settle(selectedSlot.value)
})
onBeforeUnmount(stopAnimation)

function formatIndex(index) {
  return String(index).padStart(2, '0')
}

function wrap(index, size) {
  return size ? ((index % size) + size) % size : 0
}

function stopAnimation() {
  if (frame !== undefined) window.cancelAnimationFrame(frame)
  frame = undefined
}

function settle(target) {
  stopAnimation()
  selectedSlot.value = target
  const start = position.value
  const distance = target - start
  if (!motionAllowed.value || Math.abs(distance) < .002) {
    position.value = target
    return
  }

  const started = performance.now()
  const duration = Math.min(620, 300 + Math.abs(distance) * 105)
  const move = (now) => {
    const progress = Math.min(1, (now - started) / duration)
    position.value = start + distance * (1 - (1 - progress) ** 3)
    frame = progress < 1 ? window.requestAnimationFrame(move) : undefined
  }
  frame = window.requestAnimationFrame(move)
}

function step(amount) {
  if (total.value < 2) return
  const target = selectedSlot.value + amount
  settle(total.value === 2 ? wrap(target, 2) : target)
}

function hideLeavingCopy(element) {
  element.inert = true
  element.setAttribute('aria-hidden', 'true')
}

function activate(event, card, navigate) {
  if (event.button || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return
  if (!card.active) {
    event.preventDefault()
    settle(card.slot)
    return
  }
  emit('open', card.item, event)
  navigate(event)
}

function onKeydown(event) {
  if (event.altKey || event.ctrlKey || event.metaKey || event.shiftKey || total.value < 2) return
  if (event.key !== 'ArrowLeft' && event.key !== 'ArrowRight') return
  const onCover = stage.value?.contains(event.target)
  if (!onCover && !event.target.matches('.featured-carousel__action')) return
  event.preventDefault()
  step(event.key === 'ArrowLeft' ? -1 : 1)
  nextTick(() => {
    const link = onCover
      ? stage.value?.querySelector('[data-active="true"]')
      : selection.value?.querySelector('.featured-carousel__copy:not([inert]) .featured-carousel__action')
    link?.focus({ preventScroll: true })
  })
}

function onPointerDown(event) {
  if (!event.isPrimary || event.button !== 0 || gesture) return
  skipPointerClick = false
  if (total.value < 2 || event.altKey || event.ctrlKey || event.metaKey || event.shiftKey) return
  const element = event.currentTarget
  const width = element.querySelector('.featured-carousel__cover')?.offsetWidth || element.clientWidth
  gesture = {
    id: event.pointerId,
    x: event.clientX,
    y: event.clientY,
    axis: '',
    stepWidth: width * .69,
    threshold: Math.min(96, Math.max(38, element.clientWidth * .11))
  }
}

function onPointerMove(event) {
  if (gesture?.id !== event.pointerId) return
  const x = event.clientX - gesture.x
  const y = event.clientY - gesture.y
  const element = event.currentTarget
  if (!gesture.axis) {
    if (Math.max(Math.abs(x), Math.abs(y)) < 7) return
    gesture.axis = Math.abs(x) > Math.abs(y) * 1.15 ? 'horizontal' : 'vertical'
    if (gesture.axis === 'horizontal') {
      stopAnimation()
      gesture.start = position.value
      dragging.value = true
      element.setPointerCapture(event.pointerId)
    }
  }
  if (gesture.axis !== 'horizontal') return
  const offset = Math.max(-1.12, Math.min(1.12, x / gesture.stepWidth))
  const next = gesture.start - offset
  position.value = total.value < 3
    ? Math.max(-.22, Math.min(total.value - .78, next))
    : next
}

function finishGesture(event, released = false) {
  if (gesture?.id !== event.pointerId) return
  const { x, axis, threshold } = gesture
  gesture = null
  dragging.value = false
  if (released && axis) skipPointerClick = true
  if (axis !== 'horizontal') return
  const distance = event.clientX - x
  const direction = distance < 0 ? 1 : -1
  const target = selectedSlot.value + direction
  if (released && Math.abs(distance) >= threshold && (total.value > 2 || (target >= 0 && target < total.value))) step(direction)
  else settle(selectedSlot.value)
}

function leaveStage(event) {
  if (!dragging.value) finishGesture(event)
}

function suppressDragClick(event) {
  if (!skipPointerClick || event.detail === 0) return
  skipPointerClick = false
  event.preventDefault()
  event.stopPropagation()
}
</script>

<style scoped>
.featured-carousel {
  --featured-copy-title-size: clamp(21px, 2.7vw, 31px);
  --featured-copy-text-size: 14px;
  --featured-copy-action-size: 44px;
  display: grid;
  grid-template-columns: minmax(0, 1.85fr) minmax(230px, 1fr);
  align-items: center;
  gap: 0 clamp(16px, 3vw, 46px);
  min-width: 0;
  padding-block: 0 clamp(16px, 2.8vw, 30px);
  color: var(--portal-text);
  text-align: start;
}

.featured-carousel__heading {
  grid-column: 1 / -1;
  margin-block-end: clamp(8px, 1.4vw, 17px);
}
.featured-carousel__heading h2 {
  margin: 0;
  font: 650 clamp(24px, 3.1vw, 38px)/1.22 var(--portal-serif);
  letter-spacing: -.032em;
}
.featured-carousel__heading p { margin: 6px 0 0; max-width: 54ch; color: var(--portal-muted); font-size: 14px; line-height: 1.65; }

.featured-carousel__stage {
  --cover-width: clamp(196px, 20vw, 275px);
  --cover-height: calc(var(--cover-width) * 1.09);
  --cover-step: calc(var(--cover-width) * .69);
  --visible-edge: 3.15;
  position: relative;
  isolation: isolate;
  height: calc(var(--cover-height) + 20px);
  overflow: hidden;
  overflow: clip;
  -webkit-user-select: none;
  user-select: none;
  touch-action: pan-y;
}
.featured-carousel__stage.is-draggable {
  cursor: grab;
  mask-image: linear-gradient(to right, transparent, black 20px, black calc(100% - 20px), transparent);
}
.featured-carousel__stage.is-short { --visible-edge: 1.78; }
.featured-carousel__stage.is-dragging { cursor: grabbing; }
.featured-carousel__stage.is-fallback {
  display: grid;
  align-content: center;
  justify-items: start;
  padding: clamp(18px, 3vw, 32px);
  border: 1px solid var(--portal-border);
  border-radius: 11px;
  background: var(--portal-surface);
}

.featured-carousel__cover {
  --cover-tint: #664834;
  --offset: calc(var(--slot) - var(--track-position));
  --distance: max(var(--offset), calc(var(--offset) * -1));
  --lean: clamp(-1, var(--offset), 1);
  --depth: min(var(--distance), 4);
  position: absolute;
  inset: 6px auto auto 50%;
  display: block;
  width: var(--cover-width);
  height: var(--cover-height);
  overflow: hidden;
  border: 1px solid rgb(255 251 231 / 23%);
  border-radius: 11px;
  background: #241f1a;
  color: #fff9ee;
  box-shadow: 0 7px 18px rgb(23 19 16 / 16%);
  cursor: inherit;
  text-align: start;
  z-index: calc(100 - var(--depth) * 20);
  transform: translate(calc(-50% + var(--offset) * var(--cover-step)), calc(var(--depth) * 6px))
    perspective(920px) rotateY(calc(var(--lean) * -17deg)) scale(calc(1 - var(--depth) * .068));
  opacity: clamp(0, calc((var(--visible-edge) - var(--distance)) * 2.1), 1);
  filter: brightness(calc(1 - var(--depth) * .09));
}

.featured-carousel__stage:not(.is-draggable) .featured-carousel__cover {
  inset-inline-start: 0;
  transform: none;
  cursor: pointer;
}
.featured-carousel__cover[data-outside] {
  pointer-events: none;
}
.featured-carousel__cover[data-palette='jade'] { --cover-tint: #365955; }
.featured-carousel__cover[data-palette='amber'] { --cover-tint: #725025; }
.featured-carousel__cover[data-palette='cinnabar'] { --cover-tint: #7a342b; }
.featured-carousel__cover[data-palette='indigo'] { --cover-tint: #3b496e; }
.featured-carousel__image { width: 100%; height: 100%; display: block; object-fit: cover; }
.featured-carousel__image--original { filter: saturate(.82); }
.featured-carousel__graphic {
  display: grid;
  width: 100%;
  height: 100%;
  place-items: center;
  color: #f9e2c0;
  background: repeating-linear-gradient(135deg, transparent 0 24px, rgb(255 255 255 / 8%) 25px 26px), var(--cover-tint);
}
.featured-carousel__veil {
  position: absolute;
  inset: 0;
  pointer-events: none;
  background: linear-gradient(to bottom, rgb(9 12 12 / 14%), transparent 30% 62%, rgb(7 9 9 / 42%));
}
.featured-carousel__image--original + .featured-carousel__veil {
  background: linear-gradient(to bottom, transparent 52%, color-mix(in srgb, var(--cover-tint) 56%, transparent));
}

.featured-carousel__rank {
  position: absolute;
  inset: 14px auto auto 14px;
  display: grid;
  min-width: 35px;
  min-height: 32px;
  padding-inline: 7px;
  place-items: center;
  border: 1px solid rgb(255 249 227 / 40%);
  border-radius: 4px;
  background: #332d25;
  color: #fff9ee;
  font: 600 12px/1 var(--portal-mono);
  opacity: max(0, calc(1 - var(--distance) * 1.3));
}
.featured-carousel__caption {
  position: absolute;
  inset: auto auto 12px 12px;
  padding: 5px 9px;
  border-radius: 4px;
  background: rgb(26 24 20 / 86%);
  color: #fff3db;
  font-size: 12px;
  line-height: 1.35;
  opacity: max(0, calc(1 - var(--distance) * 1.3));
}

.featured-carousel__selection {
  display: grid;
  min-width: 0;
}
.featured-carousel__copy { grid-area: 1 / 1; min-width: 0; }
.featured-copy-enter-active { transition: opacity 230ms ease, transform 230ms ease; }
.featured-copy-leave-active { pointer-events: none; transition: opacity 170ms ease; }
.featured-copy-enter-from { opacity: 0; transform: translateY(3px); }
.featured-copy-leave-to { opacity: 0; }

.featured-carousel__summary h3 {
  display: -webkit-box;
  overflow: hidden;
  margin: 0;
  color: var(--portal-text);
  font: 650 var(--featured-copy-title-size)/1.3 var(--portal-serif);
  overflow-wrap: anywhere;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}
.featured-carousel__summary p {
  display: -webkit-box;
  overflow: hidden;
  max-width: 58ch;
  margin: 7px 0 0;
  color: var(--portal-muted);
  font-size: var(--featured-copy-text-size);
  line-height: 1.65;
  overflow-wrap: anywhere;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}
.featured-carousel__action {
  display: inline-flex;
  align-items: center;
  min-height: var(--featured-copy-action-size);
  color: var(--portal-accent);
  font-size: 14px;
  font-weight: 620;
  text-decoration: underline;
  text-underline-offset: 4px;
  text-decoration-color: color-mix(in srgb, var(--portal-accent) 35%, transparent);
}
.featured-carousel__action:hover { text-decoration-color: currentColor; }
:is(.featured-carousel__cover, .featured-carousel__action):focus-visible {
  outline: 2px solid var(--portal-accent);
  outline-offset: 3px;
}

html[data-portal-theme='tech'] .featured-carousel__cover { border-radius: 9px; border-color: var(--portal-border); }
html[data-portal-theme='tech'] .featured-carousel__rank { color: #cefff7; background: #102a32; border-color: #4a8a8d; }

@media (max-width: 700px) {
  .featured-carousel {
    --featured-copy-text-size: 13px;
    grid-template-columns: minmax(0, 1fr);
  }
  .featured-carousel__stage {
    --cover-width: min(61vw, 242px);
  }
  .featured-carousel__selection { padding-block-start: 7px; }
  .featured-carousel__heading p { font-size: var(--featured-copy-text-size); }
  .featured-carousel.has-status-slot .featured-carousel__selection {
    /* Reserve two lines per text block when the selected item follows the covers. */
    min-block-size: calc(14px + var(--featured-copy-title-size) * 2.6 + var(--featured-copy-text-size) * 3.3 + var(--featured-copy-action-size));
  }
}

@media (prefers-reduced-motion: reduce) {
  .featured-copy-enter-active, .featured-copy-leave-active { transition: none; }
  .featured-copy-enter-from { transform: none; }
}

html[data-ambient-paused] :is(.featured-copy-enter-active, .featured-copy-leave-active) {
  transition: none;
}
</style>
