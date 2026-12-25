<template>
  <canvas
    v-if="!disabled"
    ref="canvasRef"
    class="vx-wash"
    width="90"
    height="195"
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

let ctx = null
let offCanvas = null
let offCtx = null
let imgData = null

function drawStaticWash() {
  if (props.disabled || !ctx || !offCtx || !imgData) return
  const cfg = washConfig(theme.tokens.wash)
  paintWash(imgData.data, 30, 65, 6, cfg)
  offCtx.putImageData(imgData, 0, 0)
  // 将模糊直接烘烤进 90×195 静态画布，彻底移除全屏 CSS blur、rAF 循环与无限动画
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
  if (!props.disabled) initCanvas()
})

onBeforeUnmount(() => {
  ctx = null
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
</style>
