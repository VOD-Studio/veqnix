<template>
  <figure ref="root" class="signature" :class="{ 'is-paused': !playing }" :aria-label="publicSiteConfig.signatureLabel">
    <div v-if="active" class="signature__art">
      <svg
        :class="{ 'signature__svg--hidden': dissolving, 'signature__svg--written': initiallyWritten && cycle === 0 }"
        :key="`svg-${cycle}`"
        :viewBox="VIEW_BOX.join(' ')"
        fill="none"
        xmlns="http://www.w3.org/2000/svg"
        aria-hidden="true"
      >
        <g class="signature__pen">
          <path
            v-for="(p, i) in PATHS"
            :key="`${cycle}-${i}`"
            :d="p.d"
            :class="{ 'signature__flourish': p.flourish }"
            pathLength="1"
            :style="`--i:${i}`"
            @animationend="completeStroke(p)"
          />
        </g>
      </svg>
      <!-- 散去阶段的粒子画布（覆盖原签名位置） -->
      <canvas v-if="dissolving" ref="powderCanvas" class="signature__powder" aria-hidden="true"></canvas>
    </div>
    <button v-if="replayable && active && motion !== 'reduce'" type="button" class="signature__replay" aria-label="重写签名"
            title="重写签名" :aria-disabled="dissolving || !playing" @click="replay">
      <AppIcon name="refresh" :size="15" />
    </button>
  </figure>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useDocumentVisibility, useIntersectionObserver, usePreferredReducedMotion } from '@vueuse/core'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { publicSiteConfig } from '@/screen/shared/siteConfig'
import { rasterizeStrokes, runPowder } from '@/screen/shared/utils/powder'

/* 签名路径即设计资产：flourish = 收尾捺笔下划线 */
const PATHS = [
  { d: 'M34 108C40 76 47 48 55 39c6-6 9 1 5 14-8 26-16 45-12 51 3 5 12-2 20-8' },
  { d: 'M76 92c2-6 4-10 6-12 1 6-3 18-5 23 4-4 9-9 13-11' },
  { d: 'M83 66c1-3 3-3 2 1' },
  { d: 'M98 84c-2 10-4 18 0 21 4 3 10-5 14-13-2 8-3 14 0 15 4 1 10-7 14-11' },
  { d: 'M132 88c4 6 12 14 20 18' },
  { d: 'M150 84c-6 10-14 18-20 22' },
  { d: 'M160 84c2 6 0 16-2 21 4-4 9-9 13-11' },
  { d: 'M167 66c1-3 3-3 2 1' },
  { d: 'M192 86c-6-2-14 2-14 11 0 7 6 9 12 3 4-4 6-10 7-16 0 8 1 16 5 19 3 2 8-3 12-7' },
  { d: 'M226 85c-8 2-12 11-10 17 2 6 10 5 14-2 3-6 2-14-4-15zm4 7c4-4 10-6 14-4' },
  { d: 'M266 86c-8-2-14 4-13 12 1 7 8 8 13 2 4-5 5-12 6-17 0 15-2 39-8 55-3 7 4 8 10 0 6-8 10-20 12-30' },
  { d: 'M296 84c2 6 0 16-2 21 4-4 9-9 13-11' },
  { d: 'M303 66c1-3 3-3 2 1' },
  { d: 'M318 86c-2 8-4 16-2 19 2-7 8-17 14-19 5-1 6 4 4 10-1 5-2 9 0 10 3 1 9-6 13-10' },
  { d: 'M368 86c-8-2-14 4-13 12 1 6 7 7 12 2 4-5 5-12 6-17 0 15-2 41-11 55-5 7-14 4-10-4 4-8 16-14 28-18' },
  { d: 'M44 138C120 128 268 124 348 128c30 2 56 6 72 12', flourish: true }
]

const VIEW_BOX = [0, 24, 460, 132]
const REST_MS = 7500

const props = defineProps({
  autoplay: { type: Boolean, default: true },
  repeat: { type: Boolean, default: true },
  replayable: { type: Boolean, default: false },
  initiallyWritten: { type: Boolean, default: false }
})
const emit = defineEmits(['written', 'dissolved'])

const cycle = ref(0)
const dissolving = ref(false)
const active = ref(props.autoplay)
const written = ref(props.initiallyWritten)
const root = ref(null)
const powderCanvas = ref(null)
const inView = ref(false)
const motion = usePreferredReducedMotion()
const documentVisibility = useDocumentVisibility()
const playing = computed(() => inView.value && motion.value !== 'reduce' && documentVisibility.value === 'visible')

useIntersectionObserver(root, ([entry]) => { inView.value = entry.isIntersecting }, { threshold: 0.15 })

let timer
let powder
let disposed = false

function write() {
  if (disposed || props.autoplay || active.value) return
  written.value = motion.value === 'reduce'
  active.value = true
  cycle.value += 1
  if (written.value) emit('written')
}

async function erase() {
  if (disposed || props.autoplay || !active.value || dissolving.value) return
  await runDissolve()
  if (disposed) return
  active.value = false
  emit('dissolved')
}

async function runDissolve() {
  if (!playing.value || !written.value) return
  const svg = root.value?.querySelector('svg')
  const path = svg?.querySelector('path')
  if (!path || !svg.clientWidth || !svg.clientHeight) return
  const source = rasterizeStrokes({
    paths: PATHS.map(p => p.d),
    viewBox: VIEW_BOX,
    cssWidth: svg.clientWidth,
    cssHeight: svg.clientHeight,
    strokeStyle: getComputedStyle(path).stroke,
    strokeWidth: 2.1,
    scale: Math.min(window.devicePixelRatio || 1, 2)
  })
  dissolving.value = true
  await nextTick()
  const canvas = powderCanvas.value
  if (disposed || !canvas || !playing.value) {
    dissolving.value = false
    return
  }
  canvas.width = source.width
  canvas.height = source.height
  powder = new AbortController()
  await runPowder({ canvas, source, duration: 1100, stride: 2, sweep: 280, signal: powder.signal })
  powder = null
  if (disposed) return
  dissolving.value = false
}

function schedule() {
  window.clearTimeout(timer)
  if (playing.value && written.value && props.autoplay && props.repeat) {
    timer = window.setTimeout(replay, REST_MS)
  }
}

function completeStroke(path) {
  if (!path.flourish) return
  written.value = true
  emit('written')
  schedule()
}

async function replay() {
  if (disposed || !playing.value || dissolving.value) return
  window.clearTimeout(timer)
  await runDissolve()
  if (disposed) return
  written.value = false
  cycle.value += 1
}

watch(playing, (canPlay) => {
  if (!canPlay) powder?.abort()
  schedule()
})

watch(() => props.repeat, schedule)

onBeforeUnmount(() => {
  disposed = true
  window.clearTimeout(timer)
  powder?.abort()
})

defineExpose({ write, erase })
</script>

<style scoped>
.signature {
  --signature-ink: var(--portal-signature, var(--screen-color-indigo));
  position: relative;
  display: grid;
  width: min(100%, 238px);
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: center;
  gap: 3px;
  margin: 0;
  user-select: none;
}

.signature__art {
  position: relative;
  grid-area: 1 / 1;
  min-width: 0;
}

.signature__art > svg {
  display: block;
  width: 100%;
  aspect-ratio: 460 / 132;
  transform: rotate(-3deg);
}

.signature__powder {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  pointer-events: none;
  transform: rotate(-3deg);
}

.signature:not(:has(.signature__replay)) { grid-template-columns: minmax(0, 1fr); }

/* 散去阶段隐藏原 SVG 用 visibility（占住布局，上方文字不位移） */
.signature__svg--hidden {
  visibility: hidden;
}

.signature__pen path {
  stroke: var(--signature-ink);
  stroke-width: 2.1;
  stroke-linecap: round;
  stroke-linejoin: round;
  stroke-dasharray: 1;
  stroke-dashoffset: 1;
  opacity: 0.9;
  animation: signature-draw 0.7s var(--screen-ease) forwards;
  animation-delay: calc(0.12s + var(--i) * 0.24s);
}

.signature.is-paused .signature__pen path { animation-play-state: paused; }

.signature__svg--written .signature__pen path {
  animation: none;
  stroke-dashoffset: 0;
}

.signature__replay {
  display: grid;
  width: 44px;
  height: 44px;
  place-items: center;
  color: var(--portal-muted, var(--screen-text-secondary));
  border-radius: 50%;
}

.signature__replay:hover:not([aria-disabled='true']) {
  color: var(--signature-ink);
  background: var(--portal-soft, var(--screen-bg-soft));
}

.signature__replay svg {
  width: 15px;
  aspect-ratio: 1;
  transition: rotate 280ms var(--screen-ease);
}

.signature__replay:hover svg { rotate: -26deg; }
.signature__replay[aria-disabled='true'] { opacity: .5; cursor: default; }

/* 捺笔下划线：更重、更慢，收尾 */
.signature__pen .signature__flourish {
  stroke-width: 2.8;
  opacity: 0.75;
  animation-duration: 1s;
}

@keyframes signature-draw {
  to {
    stroke-dashoffset: 0;
  }
}

@media (prefers-reduced-motion: reduce) {
  .signature__pen path {
    animation: none;
    stroke-dashoffset: 0;
  }
}
</style>
