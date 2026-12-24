<template>
  <!-- 现代水墨动态氛围底座：背景远山视差、流动薄雾、墨点漂浮微粒、鼠标墨痕 -->
  <div class="ink-atmosphere" aria-hidden="true">
    <!-- 1. 远山剪影与水墨薄雾层 -->
    <div
      class="ink-atmosphere__mountains"
      :style="mountainStyle"
    >
      <!-- 远山一层：极淡远黛青墨色 -->
      <svg class="ink-mountain ink-mountain--distant" viewBox="0 0 1440 320" preserveAspectRatio="none">
        <path d="M0 160 Q 240 60 520 140 T 1040 90 T 1440 170 L 1440 320 L 0 320 Z" />
      </svg>
      <!-- 近山二层：重墨写意叠嶂 -->
      <svg class="ink-mountain ink-mountain--near" viewBox="0 0 1440 280" preserveAspectRatio="none">
        <path d="M0 180 Q 320 90 680 180 T 1200 120 T 1440 200 L 1440 280 L 0 280 Z" />
      </svg>
      <!-- 山间缓慢游走的薄雾层 -->
      <div class="ink-mist ink-mist--1"></div>
      <div class="ink-mist ink-mist--2"></div>
    </div>

    <!-- 2. 全屏墨点微粒与鼠标水墨消散轨迹 Canvas -->
    <canvas ref="canvasEl" class="ink-atmosphere__canvas"></canvas>
  </div>
</template>

<script setup>
import { ref, computed, onMounted, onBeforeUnmount } from 'vue'

const canvasEl = ref(null)
const mouseX = ref(0)
const mouseY = ref(0)
const targetX = ref(0)
const targetY = ref(0)

const isTouch = ref(false)
const isReduced = ref(false)

let rafId = null
let ctx = null
let width = 0
let height = 0

// 墨点微粒列表与鼠标墨痕列表
const particles = []
const inkTrails = []

// 远山视差样式（低频阻尼，滚动时不强刷）
const mountainStyle = computed(() => {
  if (isTouch.value || isReduced.value) {
    return {}
  }
  return {
    transform: `translate3d(${mouseX.value * -12}px, ${mouseY.value * -6}px, 0)`
  }
})

// 初始化水墨微粒（精炼数量至 20 颗，移动端 10 颗）
function initParticles() {
  particles.length = 0
  const count = isTouch.value ? 10 : 20

  for (let i = 0; i < count; i++) {
    particles.push({
      x: Math.random() * width,
      y: Math.random() * height,
      r: 1.2 + Math.random() * 2.2,
      vx: (Math.random() - 0.5) * 0.25,
      vy: -0.15 - Math.random() * 0.35,
      alpha: 0.04 + Math.random() * 0.06
    })
  }
}

// 鼠标墨痕（节流且按距离触发，轻量高效）
let lastTrailTime = 0
let lastMouseX = -999
let lastMouseY = -999

function onMouseMove(e) {
  if (isTouch.value || isReduced.value) return

  const nx = (e.clientX / width) - 0.5
  const ny = (e.clientY / height) - 0.5
  targetX.value = nx
  targetY.value = ny

  const now = performance.now()
  const dist = Math.hypot(e.clientX - lastMouseX, e.clientY - lastMouseY)
  if (now - lastTrailTime > 40 && dist > 14) {
    lastTrailTime = now
    lastMouseX = e.clientX
    lastMouseY = e.clientY

    if (inkTrails.length > 10) inkTrails.shift()
    inkTrails.push({
      x: e.clientX,
      y: e.clientY,
      r: 10 + Math.random() * 10,
      maxAge: 450,
      born: now
    })
  }
}
function handleResize() {
  if (!canvasEl.value) return
  width = window.innerWidth
  height = window.innerHeight
  canvasEl.value.width = width
  canvasEl.value.height = height
  initParticles()
}

// 渲染循环（requestAnimationFrame）
function loop(time) {
  if (!ctx || isReduced.value) return

  // 平滑缓动视差坐标
  mouseX.value += (targetX.value - mouseX.value) * 0.05
  mouseY.value += (targetY.value - mouseY.value) * 0.05

  ctx.clearRect(0, 0, width, height)

  // 1. 绘制鼠标墨痕（轻量纯色透明度淡出，无需复杂动态渐变计算）
  for (let i = inkTrails.length - 1; i >= 0; i--) {
    const t = inkTrails[i]
    const age = time - t.born
    if (age >= t.maxAge) {
      inkTrails.splice(i, 1)
      continue
    }

    const progress = age / t.maxAge
    const currentRadius = t.r * (1 + progress * 0.35)
    const currentAlpha = (1 - progress) * 0.08

    ctx.beginPath()
    ctx.arc(t.x, t.y, currentRadius, 0, Math.PI * 2)
    ctx.fillStyle = `rgba(35, 42, 46, ${currentAlpha})`
    ctx.fill()
  }

  // 2. 绘制漂浮墨点微粒
  for (let i = 0; i < particles.length; i++) {
    const p = particles[i]
    p.x += p.vx
    p.y += p.vy

    if (p.y < -6) {
      p.y = height + 6
      p.x = Math.random() * width
    }
    if (p.x < -6) p.x = width + 6
    if (p.x > width + 6) p.x = -6

    ctx.beginPath()
    ctx.arc(p.x, p.y, p.r, 0, Math.PI * 2)
    ctx.fillStyle = `rgba(30, 36, 40, ${p.alpha})`
    ctx.fill()
  }
  rafId = requestAnimationFrame(loop)
}

function handleVisibilityChange() {
  if (document.hidden) {
    if (rafId) {
      cancelAnimationFrame(rafId)
      rafId = null
    }
  } else {
    if (!rafId && !isReduced.value) {
      rafId = requestAnimationFrame(loop)
    }
  }
}

onMounted(() => {
  isTouch.value = 'ontouchstart' in window || (navigator.maxTouchPoints && navigator.maxTouchPoints > 0)
  isReduced.value = window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches

  if (canvasEl.value) {
    ctx = canvasEl.value.getContext('2d')
    handleResize()
    window.addEventListener('resize', handleResize)
    window.addEventListener('mousemove', onMouseMove, { passive: true })
    document.addEventListener('visibilitychange', handleVisibilityChange)

    if (!isReduced.value) {
      rafId = requestAnimationFrame(loop)
    }
  }
})

onBeforeUnmount(() => {
  if (rafId) cancelAnimationFrame(rafId)
  window.removeEventListener('resize', handleResize)
  window.removeEventListener('mousemove', onMouseMove)
  document.removeEventListener('visibilitychange', handleVisibilityChange)
})
</script>

<style scoped>
.ink-atmosphere {
  position: fixed;
  inset: 0;
  z-index: 0;
  pointer-events: none;
  overflow: hidden;
  user-select: none;
}

/* 远山视差层 */
.ink-atmosphere__mountains {
  position: absolute;
  inset: -20px;
  pointer-events: none;
  transition: transform 0.4s cubic-bezier(0.25, 0.1, 0.25, 1);
  will-change: transform;
}

.ink-mountain {
  position: absolute;
  bottom: 0;
  left: 0;
  width: 100%;
  pointer-events: none;
}

/* 远山：淡墨青色剪影（移除实时blur，保证高刷新率） */
.ink-mountain--distant {
  height: 38vh;
  fill: #2f3e46;
  opacity: 0.05;
}

/* 近山：稍深淡墨 */
.ink-mountain--near {
  height: 26vh;
  fill: #1a1a1a;
  opacity: 0.045;
}

/* 山间流水般循环飘移的薄雾（天然羽化渐变，彻底免除filter:blur） */
.ink-mist {
  position: absolute;
  bottom: 0;
  width: 160%;
  height: 32vh;
  pointer-events: none;
  opacity: 0.45;
  will-change: transform;
}

.ink-mist--1 {
  background: radial-gradient(ellipse at 40% 85%, rgba(247, 244, 236, 0.85) 0%, rgba(247, 244, 236, 0.45) 40%, transparent 75%);
  animation: mist-float-1 42s linear infinite alternate;
}

.ink-mist--2 {
  background: radial-gradient(ellipse at 70% 75%, rgba(247, 244, 236, 0.75) 0%, rgba(236, 230, 216, 0.35) 45%, transparent 70%);
  animation: mist-float-2 52s linear infinite alternate;
}

@keyframes mist-float-1 {
  0% { transform: translate3d(-10%, 0, 0); }
  100% { transform: translate3d(5%, 0, 0); }
}

@keyframes mist-float-2 {
  0% { transform: translate3d(5%, 0, 0); }
  100% { transform: translate3d(-10%, 0, 0); }
}
.ink-atmosphere__canvas {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  pointer-events: none;
}

@media (prefers-reduced-motion: reduce) {
  .ink-mist {
    animation: none !important;
  }
  .ink-atmosphere__mountains {
    transform: none !important;
    transition: none !important;
  }
}
</style>
