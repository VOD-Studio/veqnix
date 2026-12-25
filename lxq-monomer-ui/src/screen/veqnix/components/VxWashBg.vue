<template>
  <canvas
    v-if="!disabled"
    ref="canvasRef"
    class="vx-wash"
    width="30"
    height="65"
    aria-hidden="true"
  />
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useVeqnixThemeStore } from '../store/veqnixTheme'
import { paintWash, washConfig } from '../design/wash'

const props = defineProps({
  disabled: { type: Boolean, default: false }
})

const theme = useVeqnixThemeStore()
const canvasRef = ref(null)

let rafId = 0
let t = 6
let last = 0
let ctx = null
let imgData = null
let cfg = null
let mq = null

function draw() {
  if (!ctx || !imgData || !cfg) return
  paintWash(imgData.data, 30, 65, t, cfg)
  ctx.putImageData(imgData, 0, 0)
}

function step(now) {
  rafId = requestAnimationFrame(step)
  if (now - last < 48) return
  t += Math.min(0.12, (now - last) / 1000)
  last = now
  draw()
}

function syncLoop() {
  if (rafId) {
    cancelAnimationFrame(rafId)
    rafId = 0
  }
  const reduced = Boolean(mq?.matches)
  if (!props.disabled && !reduced && !document.hidden && ctx) {
    last = performance.now()
    rafId = requestAnimationFrame(step)
  }
}

function initCanvas() {
  const el = canvasRef.value
  if (!el || !el.getContext) return
  ctx = el.getContext('2d')
  if (!ctx) return
  imgData = ctx.createImageData(30, 65)
  cfg = washConfig(theme.tokens.wash)
  draw()
  syncLoop()
}

watch(() => theme.tokens.wash, (wash) => {
  cfg = washConfig(wash)
  draw()
})

watch(() => props.disabled, (off) => {
  if (off) {
    if (rafId) { cancelAnimationFrame(rafId); rafId = 0 }
    ctx = null
  } else {
    setTimeout(initCanvas, 0)
  }
})

onMounted(() => {
  mq = window.matchMedia?.('(prefers-reduced-motion: reduce)')
  if (!props.disabled) initCanvas()
  mq?.addEventListener?.('change', syncLoop)
  document.addEventListener('visibilitychange', syncLoop)
})

onBeforeUnmount(() => {
  if (rafId) cancelAnimationFrame(rafId)
  mq?.removeEventListener?.('change', syncLoop)
  document.removeEventListener('visibilitychange', syncLoop)
})
</script>

<style scoped>
.vx-wash {
  position: fixed;
  left: -20px;
  top: -20px;
  width: calc(100vw + 40px);
  height: calc(100vh + 88px);
  filter: blur(14px);
  pointer-events: none;
  z-index: 0;
}
</style>
