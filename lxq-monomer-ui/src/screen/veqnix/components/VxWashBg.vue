<template>
  <canvas
    v-if="!disabled"
    ref="canvasRef"
    class="vx-wash"
    :class="{ 'is-drifting': canDrift }"
    width="90"
    height="195"
    aria-hidden="true"
  />
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useVeqnixThemeStore } from '../store/veqnixTheme'
import { paintWash, washConfig } from '../design/wash'

const props = defineProps({
  disabled: { type: Boolean, default: false }
})

const theme = useVeqnixThemeStore()
const canvasRef = ref(null)
const reducedMotion = ref(false)
const pageHidden = ref(typeof document !== 'undefined' ? document.hidden : false)

let ctx = null
let offCanvas = null
let offCtx = null
let imgData = null
let mq = null

const canDrift = computed(() => (
  !props.disabled &&
  !reducedMotion.value &&
  !pageHidden.value &&
  !theme.ambientPaused &&
  !theme.washPaused &&
  !theme.solidGlass
))

function drawStaticWash() {
  if (props.disabled || !ctx || !offCtx || !imgData) return
  const cfg = washConfig(theme.tokens.wash)
  paintWash(imgData.data, 30, 65, 6, cfg)
  offCtx.putImageData(imgData, 0, 0)
  // 将模糊直接烘烤进 90×195 画布，彻底移除全屏元素上的 CSS filter: blur(14px) 和 rAF 循环
  ctx.save()
  ctx.clearRect(0, 0, 90, 195)
  ctx.imageSmoothingEnabled = true
  ctx.imageSmoothingQuality = 'high'
  if ('filter' in ctx) ctx.filter = 'blur(6px)'
  ctx.drawImage(offCanvas, -6, -12, 102, 219)
  ctx.restore()
}

function initCanvas() {
  const el = canvasRef.value
  if (!el || !el.getContext) return
  ctx = el.getContext('2d')
  if (!ctx) return
  if (!offCanvas) {
    offCanvas = document.createElement('canvas')
    offCanvas.width = 30
    offCanvas.height = 65
    offCtx = offCanvas.getContext('2d')
    if (offCtx) imgData = offCtx.createImageData(30, 65)
  }
  drawStaticWash()
}

function syncEnv() {
  reducedMotion.value = Boolean(mq?.matches)
  pageHidden.value = typeof document !== 'undefined' ? document.hidden : false
}

watch(() => theme.tokens.wash, () => {
  if (!theme.washPaused) drawStaticWash()
})

watch(() => theme.washPaused, (paused) => {
  if (!paused) drawStaticWash()
})

watch(() => props.disabled, (off) => {
  if (off) {
    ctx = null
  } else {
    setTimeout(initCanvas, 0)
  }
})

onMounted(() => {
  mq = window.matchMedia?.('(prefers-reduced-motion: reduce)')
  syncEnv()
  if (!props.disabled) initCanvas()
  mq?.addEventListener?.('change', syncEnv)
  document.addEventListener('visibilitychange', syncEnv)
})

onBeforeUnmount(() => {
  mq?.removeEventListener?.('change', syncEnv)
  document.removeEventListener('visibilitychange', syncEnv)
})
</script>

<style scoped>
.vx-wash {
  position: fixed;
  left: -24px;
  top: -24px;
  width: calc(100vw + 48px);
  height: calc(100vh + 96px);
  pointer-events: none;
  z-index: 0;
  transform: translate3d(0, 0, 0);
}

.vx-wash.is-drifting {
  will-change: transform;
  animation: vx-wash-drift 28s ease-in-out infinite alternate;
}

@keyframes vx-wash-drift {
  0% {
    transform: translate3d(0, 0, 0) scale(1);
  }
  50% {
    transform: translate3d(-10px, 8px, 0) scale(1.03);
  }
  100% {
    transform: translate3d(10px, -6px, 0) scale(1.02);
  }
}

@media (prefers-reduced-motion: reduce) {
  .vx-wash.is-drifting {
    animation: none;
    will-change: auto;
  }
}
</style>
