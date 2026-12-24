<template>
  <figure ref="root" class="gomoku-demo">
    <div class="gomoku-demo__board" role="img" :aria-label="playing ? '正在演示五子棋落子' : '五子棋示意图，五颗黑子连成一线'">
      <div :key="cycle" class="gomoku-demo__field" :class="{ 'is-replaying': playing }" aria-hidden="true">
        <i v-for="([x, y], index) in moves" :key="index" class="gomoku-demo__stone"
           :class="{ 'is-white': index % 2 }"
           :style="{ '--x': x, '--y': y, '--step': index }" />
        <i class="gomoku-demo__line" @animationend.self="complete" />
      </div>
    </div>
    <figcaption>
      <strong>五子连珠</strong>
      <button type="button" class="gomoku-demo__replay" data-no-scene-pulse @click="replay">
        <AppIcon :name="cycle ? 'refresh' : 'play'" :size="14" />
        {{ cycle ? '重播落子' : '演示落子' }}
      </button>
      <span class="gomoku-demo__result" role="status">{{ status }}</span>
    </figcaption>
  </figure>
</template>

<script setup>
import { ref, watch } from 'vue'
import { useContentAtmosphere } from '@/screen/features/content-motion/useContentAtmosphere'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'

const moves = [[3, 3], [2, 4], [2, 3], [1, 2], [4, 3], [4, 4], [1, 3], [3, 2], [5, 3]]
const root = ref(null)
const cycle = ref(0)
const playing = ref(false)
const status = ref('')
const { motionAllowed } = useContentAtmosphere(root)

watch(motionAllowed, (allowed) => {
  if (!allowed && playing.value) complete()
})

function replay() {
  cycle.value += 1
  playing.value = motionAllowed.value
  status.value = playing.value ? '' : '黑子连成一线'
}

function complete() {
  status.value = '黑子连成一线'
  playing.value = false
}
</script>

<style scoped>
.gomoku-demo {
  --demo-ink: #39352e;
  --demo-grid: #9a886f;
  --demo-surface: #e9ddc3;
  --demo-land: 1.55;
  display: grid;
  grid-template-columns: clamp(76px, 9vw, 106px) minmax(95px, 1fr);
  align-items: center;
  gap: clamp(12px, 2.2vw, 19px);
  min-width: 0;
  margin: 0;
}
.gomoku-demo__board {
  position: relative;
  aspect-ratio: 1;
  background: var(--portal-paper-texture, none) var(--demo-surface);
  border: 1px solid var(--demo-grid);
  border-radius: 5px;
  box-shadow: inset 0 0 0 2px color-mix(in srgb, var(--demo-surface) 50%, var(--portal-surface));
}
.gomoku-demo__board::after {
  position: absolute;
  inset: -4px;
  border: 1px solid color-mix(in srgb, var(--portal-accent) 46%, transparent);
  border-radius: inherit;
  content: '';
  opacity: 0;
  pointer-events: none;
}
.gomoku-demo__field {
  position: absolute;
  inset: 12%;
  border-inline-end: 1px solid var(--demo-grid);
  border-block-end: 1px solid var(--demo-grid);
  background-image:
    linear-gradient(90deg, var(--demo-grid) 1px, transparent 1px),
    linear-gradient(var(--demo-grid) 1px, transparent 1px);
  background-size: calc(100% / 6) calc(100% / 6);
}
.gomoku-demo__stone {
  position: absolute;
  inset-inline-start: calc(var(--x) * 100% / 6);
  inset-block-start: calc(var(--y) * 100% / 6);
  z-index: 1;
  inline-size: 12%;
  aspect-ratio: 1;
  background: var(--demo-ink);
  border: 1px solid var(--demo-ink);
  border-radius: 50%;
  translate: -50% -50%;
}
.gomoku-demo__stone.is-white { background: #fff8eb; border-color: #a48d69; }
.gomoku-demo__line {
  position: absolute;
  inset: calc(50% - 1px) auto auto 12%;
  z-index: 2;
  width: 76%;
  height: 2px;
  transform-origin: left;
  background: var(--portal-accent);
  box-shadow: 0 0 0 1px color-mix(in srgb, var(--demo-surface) 72%, transparent);
}
.gomoku-demo figcaption { display: grid; justify-items: start; align-content: center; gap: 3px; }
.gomoku-demo figcaption strong { font-size: 14px; font-weight: 680; }
.gomoku-demo__replay {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 44px;
  margin-inline-start: -7px;
  padding: 0 7px;
  color: var(--portal-accent);
  background: transparent;
  border: 0;
  border-radius: 5px;
  font-size: 13px;
  white-space: nowrap;
}
.gomoku-demo__replay:is(:hover, :focus-visible) { background: var(--portal-accent-soft); }
.gomoku-demo__result { min-height: 16px; color: var(--portal-muted); font-size: 11px; line-height: 16px; }

html[data-portal-theme='tech'] .gomoku-demo {
  --demo-ink: #091a25;
  --demo-grid: #4c7f92;
  --demo-surface: #123144;
  --demo-land: .4;
}
html[data-portal-theme='tech'] .gomoku-demo__stone { border-color: #a7dbe1; }
html[data-portal-theme='tech'] .gomoku-demo__stone.is-white { background: #d4f0f5; }
html[data-portal-theme='tech'] .gomoku-demo__line { box-shadow: 0 0 8px var(--portal-accent); }
html[data-portal-theme='tech'] .gomoku-demo__board::after {
  border-color: var(--portal-accent);
  mask-image: conic-gradient(from -12deg, #000 0 26deg, transparent 26deg 181deg, #000 181deg 210deg, transparent 210deg);
}

@media (prefers-reduced-motion: no-preference) {
  .gomoku-demo__field.is-replaying .gomoku-demo__stone {
    animation: demo-place 390ms var(--portal-motion-ease, ease-out) calc(var(--step) * 160ms) both;
  }
  .gomoku-demo__field.is-replaying .gomoku-demo__line {
    animation: demo-connect 520ms var(--portal-motion-ease, ease-out) 1.58s both;
  }
  @keyframes demo-place {
    from { opacity: 0; scale: var(--demo-land); }
    70% { opacity: 1; scale: 1.04; }
    to { opacity: 1; scale: 1; }
  }
  @keyframes demo-connect {
    from { opacity: .4; scale: 0 1; }
    to { opacity: 1; scale: 1; }
  }
}
</style>
