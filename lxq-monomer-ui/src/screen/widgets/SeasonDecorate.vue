<template>
  <div ref="layer" class="season-decorate" :data-season="season" :data-playing="playing" aria-hidden="true">
    <svg v-if="scene" :viewBox="scene.viewBox" focusable="false">
      <g v-for="branch in scene.branches" :key="branch.transform" :transform="branch.transform">
        <path class="season-decorate__stem" :d="branch.stem" />
        <g v-for="twig in branch.twigs" :key="twig.path">
          <path class="season-decorate__twig" :d="twig.path" />
          <path class="season-decorate__tip" :d="seasonShape" :transform="twig.tip" />
        </g>
      </g>
      <g class="season-decorate__particles">
        <g v-for="(particles, edge) in scene.particles" :key="edge" :data-edge="edge">
          <path v-for="particle in particles" :key="particle.transform" :d="seasonShape"
                :transform="particle.transform" :opacity="particle.opacity" />
        </g>
      </g>
    </svg>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { useDocumentVisibility, useElementSize, useIntersectionObserver, usePreferredReducedMotion } from '@vueuse/core'

const shapes = {
  spring: 'M0 0 C-8 -4 -6 -10 0 -7 C5 -11 9 -4 0 0Z',
  summer: 'M0 0 C-6 -8 2 -14 8 -13 C9 -6 6 1 0 0Z',
  autumn: 'M0 0 C-5 -5 -8 -11 -5 -17 C-3 -14 0 -15 2 -20 C4 -14 10 -15 9 -13 C10 -6 5 -3 0 0Z',
  winter: 'M0 -6 L1 -2 L5 -3 L3 0 L5 3 L1 2 L0 6 L-1 2 L-5 3 L-3 0 L-5 -3 L-1 -2Z'
}

const date = new Date()
const season = ['winter', 'spring', 'summer', 'autumn'][Math.floor((date.getMonth() + 1) / 3) % 4]
const seasonShape = shapes[season]
const dateSeed = date.getFullYear() * 10000 + (date.getMonth() + 1) * 100 + date.getDate()
const layer = ref(null)
const inView = ref(false)
const visibility = useDocumentVisibility()
const motion = usePreferredReducedMotion()
const { width, height } = useElementSize(layer)
useIntersectionObserver(layer, ([entry]) => { inView.value = entry.isIntersecting }, { threshold: 0.06 })

const playing = computed(() => inView.value && visibility.value === 'visible' && motion.value !== 'reduce')

function seededRandom(seed) {
  let state = seed >>> 0
  return () => {
    state = (Math.imul(state, 1664525) + 1013904223) >>> 0
    return state / 4294967296
  }
}

const round = (value) => Math.round(value * 10) / 10

function drawBranch(random, length, rise, transform) {
  const twigs = Array.from({ length: 7 }, (_, index) => {
    const progress = (index + 2) / 10
    const x = round(length * progress)
    const y = round(-rise * progress * progress)
    const reach = 10 + random() * 17
    const angle = index % 2 === 0 ? -1 : 1
    const tipX = round(x + reach)
    const tipY = round(y + angle * reach * 1.25)
    const scale = round(0.6 + random() * 0.6)
    return {
      path: `M${x} ${y} Q${x + 6} ${tipY} ${tipX} ${tipY}`,
      tip: `translate(${tipX} ${tipY}) rotate(${angle * 27}) scale(${scale})`
    }
  })
  return { transform, stem: `M0 0 Q${length / 2} 0 ${length} ${-rise}`, twigs }
}

const scene = computed(() => {
  const w = Math.round(width.value)
  const h = Math.round(height.value)
  if (!w || !h) return null
  const random = seededRandom(dateSeed ^ Math.imul(w, 73856093) ^ Math.imul(h, 19349663))
  const margin = Math.min(112, w * 0.15)
  const branches = [
    drawBranch(random, round(margin * 0.78), 52, `translate(0 ${round(h * 0.82)})`),
    drawBranch(random, round(margin * 0.9), 66, `translate(${w} ${round(h * 0.34)}) scale(-1 1)`)
  ]
  // 分开两侧的动画包围盒，避免每次漂移都重绘横跨正文的整块背景。
  const particles = { left: [], right: [] }
  const count = w < 768 ? 8 : 18
  for (let index = 0; index < count; index++) {
    const edge = index % 2 === 0 ? 'left' : 'right'
    const inset = round(9 + random() * margin)
    const x = edge === 'left' ? inset : w - inset
    const y = round(h * (0.11 + random() * 0.78))
    const scale = round(0.3 + random() * 0.62)
    const rotation = Math.round(random() * 80 - 40)
    particles[edge].push({
      transform: `translate(${x} ${y}) rotate(${rotation}) scale(${scale})`,
      opacity: round(0.22 + random() * 0.33)
    })
  }
  return { viewBox: `0 0 ${w} ${h}`, branches, particles }
})
</script>

<style scoped>
.season-decorate {
  --season-ink: var(--portal-ember);
  position: absolute;
  z-index: 0;
  inset: 0;
  overflow: clip;
  pointer-events: none;
}

.season-decorate[data-season='summer'] { --season-ink: var(--portal-success); }
.season-decorate[data-season='autumn'] { --season-ink: var(--portal-warning); }
.season-decorate[data-season='winter'] { --season-ink: var(--portal-info); }

.season-decorate svg {
  display: block;
  width: 100%;
  height: 100%;
}

.season-decorate__stem,
.season-decorate__twig {
  fill: none;
  stroke: var(--portal-signature);
  stroke-linecap: round;
}

.season-decorate__stem { stroke-width: 1.4; opacity: .27; }
.season-decorate__twig { stroke-width: .9; opacity: .2; }
.season-decorate__tip { fill: var(--season-ink); opacity: .28; }
.season-decorate__particles { fill: var(--season-ink); }

@property --season-tick {
  syntax: '<integer>';
  inherits: true;
  initial-value: 0;
}

@media (prefers-reduced-motion: no-preference) {
  /* 共用一个时钟，奇偶步交替更新两侧。单侧 64 步漂移 12px，每步不足 0.2px。 */
  .season-decorate__particles { animation: season-drift 16s ease-in-out infinite alternate paused; }
  .season-decorate[data-playing='true'] .season-decorate__particles { animation-play-state: running; }
  .season-decorate__particles [data-edge] {
    --progress: calc(round(down, var(--season-tick), 2) / 128);
    opacity: calc(.55 + .3 * var(--progress));
    transform: translateY(calc(-4px + 12px * var(--progress)));
  }
  .season-decorate__particles [data-edge='right'] {
    --progress: calc(round(up, var(--season-tick), 2) / 128);
  }
  @supports not (opacity: round(down, 0.5, 0.1)) {
    .season-decorate__particles { animation-name: season-drift-legacy; animation-timing-function: steps(64); }
  }
}

@keyframes season-drift-legacy {
  from { opacity: .55; transform: translateY(-4px); }
  to { opacity: .85; transform: translateY(8px); }
}

@keyframes season-drift {
  from { --season-tick: 0; }
  to { --season-tick: 128; }
}
</style>
