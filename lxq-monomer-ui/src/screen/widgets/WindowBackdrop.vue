<template>
  <div ref="backdrop" class="window-backdrop" data-window-backdrop :data-window-backdrop-mode="mode" aria-hidden="true">
    <template v-if="!fallback">
      <canvas ref="scene" width="1" height="1" class="window-backdrop__layer window-backdrop__scene" data-window-layer="scene"></canvas>
      <canvas ref="fog" width="1" height="1" class="window-backdrop__layer" data-window-layer="fog"></canvas>
      <canvas ref="glass" width="1" height="1" class="window-backdrop__layer" data-window-layer="glass"></canvas>
    </template>
  </div>
  <Teleport to="body">
    <aside v-if="note" class="window-note" data-window-note role="status" aria-label="窗边时刻">
      <strong>窗边时刻</strong>
      <p>本地时间 <time :datetime="note.datetime">{{ note.time }}</time><span aria-hidden="true"> · </span>{{ note.season }}</p>
      <p>云门户</p>
    </aside>
  </Teleport>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useDocumentVisibility, usePreferredReducedMotion } from '@vueuse/core'
import { createWindowCanvas } from '@/screen/features/home-window/windowCanvas'

const props = defineProps({ inView: { type: Boolean, default: true } })

const RESIZE_DELAY_MS = 150
const NOTE_DURATION_MS = 5_000
const MIST_RETURN_MS = 7_000
const SCROLL_SAMPLE_TAIL_MS = 210
const SCROLL_SAMPLE_COUNT = 12
const SLOW_FRAME_MS = 20
const STROKES_PER_FRAME = 20
const sceneryUrl = '/images/lxq-ink-landscape.webp'

const backdrop = ref(null)
const scene = ref(null)
const fog = ref(null)
const glass = ref(null)
const note = ref(null)
const fallback = ref(false)
const preference = usePreferredReducedMotion()
const visibility = useDocumentVisibility()
const mode = computed(() => fallback.value ? 'fallback' : preference.value === 'reduce' ? 'static' : 'canvas')
const visible = computed(() => props.inView && visibility.value === 'visible')
const moving = computed(() => visible.value && mode.value === 'canvas')

let renderer
let picture
let pendingLandscape
let resizeObserver
let performanceObserver
let bounds
let needsResize = true
let needsLandscape = true
let mistReturnAt = 0
let gesture
let strokes = []
let frame
let resizeTimer
let mistTimer
let noteTimer
let scrollUntil = 0
let sampleStart = 0
let samples = 0
let latestActivity = -Infinity

function syncCanvas() {
  if (!renderer || !visible.value) return
  if (needsResize) {
    const next = backdrop.value.getBoundingClientRect()
    if (!next.width || !next.height) return
    if (next.width !== bounds?.width || next.height !== bounds?.height) {
      renderer.resize(next.width, next.height, picture)
      needsLandscape = false
      mistReturnAt = 0
      window.clearTimeout(mistTimer)
    }
    bounds = next
    needsResize = false
  }
  if (needsLandscape) {
    renderer.setLandscape(picture)
    needsLandscape = false
  }
  if (mistReturnAt) scheduleMistReturn()
}

function scheduleResize() {
  needsResize = true
  window.clearTimeout(resizeTimer)
  if (visible.value) resizeTimer = window.setTimeout(syncCanvas, RESIZE_DELAY_MS)
}

function scheduleMistReturn() {
  window.clearTimeout(mistTimer)
  if (!visible.value || !mistReturnAt) return
  const delay = mistReturnAt - performance.now()
  if (delay > 0) {
    mistTimer = window.setTimeout(scheduleMistReturn, delay)
    return
  }
  renderer?.restoreMist()
  mistReturnAt = 0
}

function stopFrames() {
  window.cancelAnimationFrame(frame)
  frame = undefined
  gesture = undefined
  strokes = []
  scrollUntil = 0
  sampleStart = 0
  samples = 0
  latestActivity = -Infinity
}

function switchToFallback() {
  if (fallback.value) return
  fallback.value = true
  stopFrames()
  window.clearTimeout(resizeTimer)
  window.clearTimeout(mistTimer)
  resizeObserver?.disconnect()
  performanceObserver?.disconnect()
  if (pendingLandscape) pendingLandscape.onload = null
  renderer = undefined
  picture = undefined
}

function renderWindowFrame(now) {
  frame = undefined
  if (!moving.value) return
  if (strokes.length) {
    renderer?.wipe(strokes)
    strokes = []
    mistReturnAt = now + MIST_RETURN_MS
    scheduleMistReturn()
  }

  if (now > scrollUntil) {
    sampleStart = 0
    samples = 0
    return
  }
  if (!sampleStart) sampleStart = now
  else samples++
  if (samples >= SCROLL_SAMPLE_COUNT) {
    if ((now - sampleStart) / samples > SLOW_FRAME_MS) {
      switchToFallback()
      return
    }
    sampleStart = now
    samples = 0
  }
  scheduleFrame()
}

function scheduleFrame() {
  if (frame === undefined) frame = window.requestAnimationFrame(renderWindowFrame)
}

function sampleScroll() {
  if (!moving.value) return
  latestActivity = performance.now()
  scrollUntil = latestActivity + SCROLL_SAMPLE_TAIL_MS
  scheduleFrame()
}

function isBlank(event) {
  const page = backdrop.value?.parentElement
  const target = event.target
  return target instanceof Element && (target === page || (page?.contains(target) && target.hasAttribute('data-window-blank')))
}

function point(event) {
  return { x: event.clientX - bounds.left, y: event.clientY - bounds.top }
}

function startWipe(event) {
  gesture = undefined
  if (!moving.value || !bounds || event.button !== 0 || !isBlank(event)) return
  if (event.pointerType === 'mouse' || event.pointerType === 'pen') {
    gesture = { id: event.pointerId, point: point(event) }
  }
}

function wipe(event) {
  if (!moving.value || gesture?.id !== event.pointerId) return
  if (!(event.buttons & 1)) {
    gesture = undefined
    return
  }
  const from = gesture.point
  const to = point(event)
  if (Math.hypot(to.x - from.x, to.y - from.y) < 2) return
  gesture.point = to
  if (strokes.length >= STROKES_PER_FRAME) strokes.at(-1).to = to
  else strokes.push({ from, to })
  latestActivity = performance.now()
  scheduleFrame()
}

function stopWipe(event) {
  if (gesture?.id === event.pointerId) gesture = undefined
}

function knock(event) {
  if (!visible.value || event.button !== 0 || !isBlank(event)) return
  const date = new Date()
  note.value = {
    datetime: date.toISOString(),
    time: date.toLocaleTimeString('zh-CN', { hour: '2-digit', minute: '2-digit', hourCycle: 'h23' }),
    season: ['冬季', '春季', '夏季', '秋季'][Math.floor(((date.getMonth() + 1) % 12) / 3)]
  }
  window.clearTimeout(noteTimer)
  noteTimer = window.setTimeout(() => { note.value = null }, NOTE_DURATION_MS)
}

watch(visible, (active) => {
  if (active) syncCanvas()
  else {
    stopFrames()
    window.clearTimeout(resizeTimer)
    window.clearTimeout(mistTimer)
  }
})

watch(preference, (value) => {
  if (value !== 'reduce') return
  stopFrames()
  if (mistReturnAt) {
    mistReturnAt = performance.now()
    scheduleMistReturn()
  }
})

onMounted(() => {
  window.addEventListener('dblclick', knock, { passive: true })
  renderer = createWindowCanvas({ scene: scene.value, fog: fog.value, glass: glass.value })
  if (!renderer) {
    switchToFallback()
    return
  }

  syncCanvas()
  pendingLandscape = new Image()
  pendingLandscape.decoding = 'async'
  pendingLandscape.onload = () => {
    picture = pendingLandscape
    needsLandscape = true
    syncCanvas()
  }
  pendingLandscape.src = sceneryUrl

  if (typeof ResizeObserver === 'function') {
    resizeObserver = new ResizeObserver(scheduleResize)
    resizeObserver.observe(backdrop.value)
  } else window.addEventListener('resize', scheduleResize, { passive: true })

  if (globalThis.PerformanceObserver?.supportedEntryTypes?.includes('longtask')) {
    performanceObserver = new PerformanceObserver((entries) => {
      if (moving.value && entries.getEntries().some((entry) =>
        entry.startTime + entry.duration >= latestActivity && entry.startTime <= latestActivity + SCROLL_SAMPLE_TAIL_MS
      )) switchToFallback()
    })
    performanceObserver.observe({ type: 'longtask' })
  }

  window.addEventListener('scroll', sampleScroll, { passive: true })
  window.addEventListener('pointerdown', startWipe, { passive: true })
  window.addEventListener('pointermove', wipe, { passive: true })
  window.addEventListener('pointerup', stopWipe, { passive: true })
  window.addEventListener('pointercancel', stopWipe, { passive: true })
})

onBeforeUnmount(() => {
  window.removeEventListener('dblclick', knock)
  window.removeEventListener('resize', scheduleResize)
  window.removeEventListener('scroll', sampleScroll)
  window.removeEventListener('pointerdown', startWipe)
  window.removeEventListener('pointermove', wipe)
  window.removeEventListener('pointerup', stopWipe)
  window.removeEventListener('pointercancel', stopWipe)
  window.clearTimeout(noteTimer)
  window.clearTimeout(resizeTimer)
  window.clearTimeout(mistTimer)
  resizeObserver?.disconnect()
  performanceObserver?.disconnect()
  if (pendingLandscape) pendingLandscape.onload = null
  stopFrames()
})
</script>

<style scoped>
.window-backdrop {
  position: fixed;
  inset: 0;
  z-index: -2;
  overflow: clip;
  pointer-events: none;
  background: radial-gradient(ellipse at 9% 40%, color-mix(in srgb, var(--portal-halo) 21%, transparent), transparent 64%);
}

.window-backdrop[data-window-backdrop-mode='fallback'] {
  background:
    radial-gradient(ellipse at 80% 103%, color-mix(in srgb, var(--portal-muted) 15%, transparent), transparent 56%),
    radial-gradient(ellipse at 12% 34%, color-mix(in srgb, var(--portal-halo) 27%, transparent), transparent 67%);
}

.window-backdrop__layer {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
}

.window-backdrop__scene {
  transform: scale(1.05);
}

html:is([data-resolved-appearance='dark'], .dark:not([data-resolved-appearance])) [data-window-layer='scene'] { opacity: .35; }
html:is([data-resolved-appearance='dark'], .dark:not([data-resolved-appearance])) [data-window-layer='fog'] { opacity: .14; }
html:is([data-resolved-appearance='dark'], .dark:not([data-resolved-appearance])) [data-window-layer='glass'] { opacity: .58; }

.window-note {
  position: fixed;
  z-index: 90;
  top: calc(var(--screen-nav-height, 64px) + 16px);
  right: max(16px, env(safe-area-inset-right, 0px));
  max-width: calc(100vw - 32px);
  padding: 11px 16px 12px;
  color: var(--portal-text);
  background-color: var(--portal-surface);
  background-image: var(--portal-ink-wash);
  border: 1px solid var(--portal-border);
  border-radius: 10px;
  box-shadow: var(--portal-shadow);
  font: 13px/1.55 var(--portal-sans);
  pointer-events: none;
}

.window-note strong {
  color: var(--portal-accent);
  font: 600 15px/1.4 var(--portal-serif);
}

.window-note p { margin: 3px 0 0; }
.window-note p:last-child { color: var(--portal-muted); }
.window-note time { font-variant-numeric: tabular-nums; }
</style>
