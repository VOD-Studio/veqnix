<template>
  <div ref="gauge" class="resource-gauge">
    <div class="dial-plate" aria-hidden="true"></div>
    <div class="dial-track" aria-hidden="true"></div>
    <div v-if="value !== null" class="dial-fill" aria-hidden="true"></div>
    <div class="dial-ticks" aria-hidden="true"></div>
    <div
      v-for="mark in scale"
      :key="mark.value"
      class="dial-major-tick"
      :style="{ transform: 'rotate(' + (mark.value * 2.7 - 135) + 'deg)' }"
      aria-hidden="true"
    ></div>
    <div
      v-for="mark in scale"
      :key="'label-' + mark.value"
      class="dial-mark"
      :style="{ left: mark.x + '%', top: mark.y + '%' }"
      aria-hidden="true"
    >{{ mark.value }}</div>

    <div v-if="value !== null" class="dial-pointer" aria-hidden="true"></div>
    <div class="dial-pivot" aria-hidden="true"></div>

    <div class="dial-reading">
      <div class="dial-value">
        {{ valueText }}<span v-if="value !== null">%</span>
      </div>
      <div class="dial-caption">{{ label }}</div>
    </div>
  </div>
</template>

<script setup>
import { useDocumentVisibility, usePreferredReducedMotion } from '@vueuse/core'
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'

const props = defineProps({
  value: { type: Number, default: null },
  valueText: { type: String, required: true },
  label: { type: String, required: true }
})

const gauge = ref(null)
const motionPreference = usePreferredReducedMotion()
const visibility = useDocumentVisibility()
const sweepDuration = 720
let displayedSweep = 0
let animationFrame

function drawSweep(sweep) {
  displayedSweep = sweep
  gauge.value?.style.setProperty('--dial-sweep', `${sweep}deg`)
}

function stopSweep() {
  if (animationFrame !== undefined) cancelAnimationFrame(animationFrame)
  animationFrame = undefined
}

function updateSweep() {
  stopSweep()
  const target = (props.value ?? 0) * 2.7
  if (props.value === null || motionPreference.value === 'reduce' || displayedSweep === target) {
    drawSweep(target)
    return
  }
  if (visibility.value !== 'visible') return

  const from = displayedSweep
  const start = performance.now()
  function advance(now) {
    animationFrame = undefined
    if (visibility.value !== 'visible') return
    const progress = Math.min(1, Math.max(0, (now - start) / sweepDuration))
    if (progress === 1) {
      drawSweep(target)
      return
    }

    const easing = 1 - (1 - progress) ** 3
    drawSweep(from + (target - from) * easing)
    animationFrame = requestAnimationFrame(advance)
  }
  animationFrame = requestAnimationFrame(advance)
}

onMounted(updateSweep)
watch([() => props.value, motionPreference, visibility], updateSweep, { flush: 'post' })
onBeforeUnmount(stopSweep)

const scale = [
  { value: 0, x: 19, y: 82 },
  { value: 25, x: 8, y: 33 },
  { value: 50, x: 50, y: 5 },
  { value: 75, x: 92, y: 33 },
  { value: 100, x: 81, y: 82 }
]
</script>

<style scoped>
.resource-gauge {
  --dial-sweep: 0deg;
  --dial-surface: var(--el-bg-color);
  --dial-muted: var(--el-text-color-secondary);
  --dial-ink: var(--el-text-color-primary);
  --dial-track: color-mix(in srgb, var(--metric-color) 21%, var(--dial-surface));
  --dial-warn: color-mix(in srgb, var(--el-color-warning) 42%, var(--dial-surface));
  --dial-critical: color-mix(in srgb, var(--el-color-danger) 48%, var(--dial-surface));
  --dial-tick: color-mix(in srgb, var(--dial-muted) 61%, var(--dial-surface));
  --dial-rim-mask: radial-gradient(farthest-side, transparent 80%, #000 81% 99%, transparent 100%);
  position: relative;
  aspect-ratio: 1;
  overflow: clip;
  container-type: inline-size;
}

.dial-plate,
.dial-track,
.dial-fill,
.dial-ticks {
  position: absolute;
  border-radius: 50%;
}

.dial-plate {
  inset: 19%;
  border: 1px solid color-mix(in srgb, var(--metric-color) 19%, var(--dial-surface));
  background: radial-gradient(
    circle at 50% 64%,
    var(--dial-surface) 42%,
    color-mix(in srgb, var(--metric-color) 7%, var(--dial-surface)) 100%
  );
  mask: linear-gradient(#000 48%, transparent 87%);
}

.dial-plate::after {
  content: '';
  position: absolute;
  inset: 0;
  border-radius: inherit;
  background: radial-gradient(
    ellipse at 50% 12%,
    color-mix(in srgb, var(--metric-color) 18%, transparent),
    transparent 70%
  );
  opacity: var(--resource-dial-glow, 0);
}

.resource-gauge:hover .dial-plate::after { opacity: 1; }

.dial-track,
.dial-fill {
  inset: 13%;
  mask: var(--dial-rim-mask);
}

.dial-track {
  background: conic-gradient(
    from 225deg,
    var(--dial-track) 0deg 215deg,
    transparent 215deg 217deg,
    var(--dial-warn) 217deg 242deg,
    transparent 242deg 244deg,
    var(--dial-critical) 244deg 270deg,
    transparent 270deg
  );
}

.dial-fill {
  background: conic-gradient(
    from 225deg,
    color-mix(in srgb, var(--usage-color) 66%, var(--dial-surface)),
    var(--usage-color) var(--dial-sweep),
    transparent var(--dial-sweep)
  );
}

.dial-ticks {
  inset: 9.5%;
  background: repeating-conic-gradient(
    from 224.6deg, var(--dial-tick) 0deg .8deg, transparent .8deg 5.4deg
  );
  mask:
    radial-gradient(farthest-side, transparent 94%, #000 95% 99%, transparent 100%),
    conic-gradient(from 224.6deg, #000 0deg 271deg, transparent 271deg);
  mask-composite: intersect;
}

.dial-major-tick {
  position: absolute;
  inset: 8.5%;
}

.dial-major-tick::before {
  content: '';
  position: absolute;
  top: 0;
  left: 50%;
  width: 1.5px;
  height: 6%;
  border-radius: 2px;
  background: var(--dial-muted);
  transform: translateX(-50%);
}

.dial-mark {
  position: absolute;
  transform: translate(-50%, -50%);
  color: var(--dial-muted);
  font: 500 clamp(9px, 5.5cqi, 11px)/1 var(--admin-mono, monospace);
  font-variant-numeric: tabular-nums;
}

.dial-pointer {
  position: absolute;
  inset: 0;
  transform: rotate(calc(var(--dial-sweep) - 135deg));
  filter: drop-shadow(0 2px 3px color-mix(in srgb, var(--usage-color) 33%, transparent));
}

.dial-pointer::before {
  content: '';
  position: absolute;
  bottom: 45.5%;
  left: 46.2%;
  width: 7.6%;
  height: 37%;
  background: linear-gradient(
    90deg,
    color-mix(in srgb, var(--usage-color) 70%, var(--dial-surface)) 50%,
    var(--usage-color) 50%
  );
  clip-path: polygon(50% 0, 100% 80%, 67% 100%, 33% 100%, 0 80%);
}

.dial-pointer::after {
  content: '';
  position: absolute;
  top: 17%;
  left: 50%;
  width: clamp(4px, 2.7cqi, 6px);
  aspect-ratio: 1;
  border: 1px solid var(--usage-color);
  border-radius: 50%;
  background: var(--dial-surface);
  box-shadow: 0 0 5px color-mix(in srgb, var(--usage-color) 60%, transparent);
  transform: translate(-50%, -50%);
}

.dial-pivot {
  position: absolute;
  top: 50%;
  left: 50%;
  width: 7%;
  aspect-ratio: 1;
  border: 2px solid var(--metric-color);
  border-radius: 50%;
  background: var(--dial-surface);
  box-shadow: 0 0 0 2px var(--dial-surface);
  transform: translate(-50%, -50%);
}

.dial-reading {
  position: absolute;
  top: 73.5%;
  inset-inline: 0;
  text-align: center;
  pointer-events: none;
}

.dial-value {
  color: var(--dial-ink);
  font: 650 clamp(22px, 15cqi, 40px)/1.06 var(--admin-sans, sans-serif);
  font-variant-numeric: tabular-nums;
  letter-spacing: -.045em;
  white-space: nowrap;
}

.dial-value span {
  margin-left: .12em;
  color: var(--dial-muted);
  font-size: .48em;
  letter-spacing: 0;
}

.dial-caption {
  margin-top: 4px;
  color: var(--dial-muted);
  font-size: clamp(10px, 5.6cqi, 12px);
  line-height: 1.35;
}

@media (prefers-reduced-motion: no-preference) {
  .dial-plate::after { transition: opacity 260ms ease-out; }

}

</style>
