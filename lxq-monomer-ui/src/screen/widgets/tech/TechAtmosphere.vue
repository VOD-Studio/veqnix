<template>
  <div class="tech-atmosphere" aria-hidden="true">
    <div class="tech-atmosphere__horizon"></div>
    <div class="tech-atmosphere__glow tech-atmosphere__glow--one"></div>
    <div class="tech-atmosphere__glow tech-atmosphere__glow--two"></div>
    <div class="tech-atmosphere__nebulae"></div>
    <canvas ref="canvasEl" class="tech-atmosphere__canvas"></canvas>
    <div class="tech-atmosphere__scanveil"></div>
    <div class="tech-atmosphere__edge tech-atmosphere__edge--left"></div>
    <div class="tech-atmosphere__edge tech-atmosphere__edge--right"></div>
  </div>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'

const canvasEl = ref(null)
const particles = []
const animatedParticles = []
const digitalPoints = []
const meteors = []

let context = null
let staticCanvas = null
let staticContext = null
let frameId = null
let resizeFrame = null
let scrollTimer = null
let motionQuery = null
let width = 0
let height = 0
let pixelRatio = 1
let lastFrameTime = 0
let lastDrawTime = 0
let nextMeteorAt = 0
let isReduced = false
let isScrolling = false

const FRAME_INTERVAL = 1000 / 30

function randomMeteorDelay() {
  return 4000 + Math.random() * 4000
}

function initParticles() {
  particles.length = 0
  animatedParticles.length = 0
  digitalPoints.length = 0
  const count = width < 768 ? 28 : 70
  const goldCount = count >= 70 ? 2 + Math.floor(Math.random() * 2) : 1
  const blueCount = count >= 70 ? 3 : 1
  const colors = [
    ...Array(goldCount).fill('255, 204, 0'),
    ...Array(blueCount).fill('122, 184, 255'),
    ...Array(count - goldCount - blueCount).fill('190, 244, 255')
  ].sort(() => Math.random() - 0.5)
  const smallCount = Math.round(count * 0.6)
  const largeCount = Math.round(count * 0.1)
  const tiers = [
    ...Array(smallCount).fill('small'),
    ...Array(count - smallCount - largeCount).fill('medium'),
    ...Array(largeCount).fill('large')
  ].sort(() => Math.random() - 0.5)
  for (let index = 0; index < count; index += 1) {
    const tier = tiers[index]
    const radius = tier === 'small' ? 1 : tier === 'medium' ? 1.6 : 2.4
    const alpha = tier === 'small'
      ? 0.38 + Math.random() * 0.16
      : tier === 'medium' ? 0.46 + Math.random() * 0.18 : 0.5 + Math.random() * 0.2
    const particle = {
      x: Math.random() * width,
      y: Math.random() * height,
      tier,
      radius,
      alpha,
      amplitude: tier === 'large' ? 0.4 : tier === 'medium' ? 0.32 : 0.25,
      color: colors[index],
      phase: Math.random() * Math.PI * 2,
      twinkleSpeed: (Math.PI * 2) / (1500 + Math.random() * 2500)
    }
    particles.push(particle)
  }

  // 仅保留少量独立相位的动星；其余星点与连线合并进离屏静态层。
  const candidates = [...particles].sort((a, b) => {
    const tierWeight = { large: 2, medium: 1, small: 0 }
    return tierWeight[b.tier] - tierWeight[a.tier] || Math.random() - 0.5
  })
  animatedParticles.push(...candidates.slice(0, Math.min(12, count)))

  // 与星点共用同一 canvas：桌面 9 个、移动端 4 个，不新增 DOM/观察器。
  const glyphs = '01A3C5E7F9'
  const digitalCount = width < 768 ? 4 : 9
  for (let index = 0; index < digitalCount; index += 1) {
    digitalPoints.push({
      x: width * (0.06 + Math.random() * 0.88),
      y: Math.random() * height,
      glyph: glyphs[Math.floor(Math.random() * glyphs.length)],
      size: 8 + Math.random() * 2,
      alpha: 0.045 + Math.random() * 0.04,
      amplitude: 0.012 + Math.random() * 0.018,
      speed: 0.004 + Math.random() * 0.005,
      phase: Math.random() * Math.PI * 2
    })
  }
}

function drawConnections(target, source) {
  const maxDistance = 110
  for (let first = 0; first < source.length; first += 1) {
    for (let second = first + 1; second < source.length; second += 1) {
      const dx = source[first].x - source[second].x
      const dy = source[first].y - source[second].y
      const distance = Math.hypot(dx, dy)
      if (distance > maxDistance) continue
      target.beginPath()
      target.moveTo(source[first].x, source[first].y)
      target.lineTo(source[second].x, source[second].y)
      target.lineWidth = 0.5
      target.strokeStyle = `rgba(0, 228, 255, ${(1 - distance / maxDistance) * 0.14})`
      target.stroke()
    }
  }
}

function drawStar(target, particle, alpha) {
  target.beginPath()
  target.arc(particle.x, particle.y, particle.radius, 0, Math.PI * 2)
  target.fillStyle = `rgba(${particle.color}, ${alpha})`
  target.fill()
  if (particle.tier !== 'large') return
  const ray = 4.8
  target.save()
  target.beginPath()
  target.moveTo(particle.x - ray, particle.y - ray)
  target.lineTo(particle.x + ray, particle.y + ray)
  target.moveTo(particle.x + ray, particle.y - ray)
  target.lineTo(particle.x - ray, particle.y + ray)
  target.lineWidth = 0.55
  target.strokeStyle = `rgba(${particle.color}, ${alpha * 0.58})`
  target.stroke()
  target.restore()
}

function buildStaticLayer() {
  if (!width || !height) return
  staticCanvas = document.createElement('canvas')
  staticCanvas.width = Math.round(width * pixelRatio)
  staticCanvas.height = Math.round(height * pixelRatio)
  staticContext = staticCanvas.getContext('2d', { alpha: true })
  if (!staticContext) return
  staticContext.setTransform(pixelRatio, 0, 0, pixelRatio, 0, 0)
  drawConnections(staticContext, particles)
  const animated = new Set(animatedParticles)
  particles.forEach((particle) => {
    if (!animated.has(particle)) drawStar(staticContext, particle, particle.alpha)
  })
}

function drawAnimatedStars(time, freeze = false) {
  animatedParticles.forEach((particle) => {
    const pulse = freeze ? 0 : Math.sin(time * particle.twinkleSpeed + particle.phase) * particle.amplitude
    const alpha = Math.max(0.08, Math.min(0.95, particle.alpha + pulse))
    drawStar(context, particle, alpha)
  })
}

function drawDigitalPoints(time, delta, shouldMove) {
  context.save()
  context.textAlign = 'center'
  context.textBaseline = 'middle'
  digitalPoints.forEach((point) => {
    if (shouldMove) {
      point.y -= point.speed * delta
      if (point.y < -14) point.y = height + 14
    }
    const breath = shouldMove ? Math.sin(time / 1800 + point.phase) * point.amplitude : 0
    const alpha = Math.max(0.025, Math.min(0.12, point.alpha + breath))
    context.font = `500 ${point.size.toFixed(1)}px Orbitron, monospace`
    context.fillStyle = `rgba(190, 244, 255, ${alpha})`
    context.fillText(point.glyph, point.x, point.y)
  })
  context.restore()
}

function createMeteor(offset = 0, seed = null) {
  const source = seed || {
    x: width * (0.08 + Math.random() * 0.58),
    velocityX: 0.36 + Math.random() * 0.12,
    velocityY: 0.25 + Math.random() * 0.09,
    duration: 760 + Math.random() * 260
  }
  return {
    x: source.x + offset,
    y: -32 - offset * 0.42,
    velocityX: source.velocityX,
    velocityY: source.velocityY,
    life: 0,
    duration: source.duration
  }
}

function spawnMeteors() {
  const first = createMeteor()
  meteors.push(first)
  if (Math.random() < 0.1) meteors.push(createMeteor(-22, first))
  nextMeteorAt = Number.POSITIVE_INFINITY
}

function drawMeteors(time, delta) {
  if (!meteors.length && time >= nextMeteorAt) spawnMeteors()
  if (!meteors.length) return

  const tail = 168
  for (let index = meteors.length - 1; index >= 0; index -= 1) {
    const meteor = meteors[index]
    meteor.life += delta
    meteor.x += meteor.velocityX * delta
    meteor.y += meteor.velocityY * delta
    const progress = meteor.life / meteor.duration
    const alpha = Math.sin(Math.min(progress, 1) * Math.PI) * 0.88
    context.save()
    context.beginPath()
    context.moveTo(meteor.x, meteor.y)
    context.lineTo(meteor.x - tail, meteor.y - tail * 0.7)
    context.lineWidth = 1.2
    context.strokeStyle = `rgba(190, 244, 255, ${alpha})`
    context.shadowColor = 'rgba(0, 228, 255, 0.9)'
    context.shadowBlur = 10
    context.stroke()
    context.restore()

    if (progress >= 1 || meteor.x > width + tail || meteor.y > height + tail) {
      meteors.splice(index, 1)
    }
  }
  if (!meteors.length) nextMeteorAt = time + randomMeteorDelay()
}

function drawScene(time = 0, delta = 0, shouldMove = true) {
  if (!context) return
  context.clearRect(0, 0, width, height)
  if (staticCanvas) context.drawImage(staticCanvas, 0, 0, width, height)
  drawAnimatedStars(time, !shouldMove)
  drawDigitalPoints(time, delta, shouldMove)
  if (shouldMove) drawMeteors(time, delta)
}

function animate(time) {
  if (!context || isReduced || document.hidden || isScrolling) return
  frameId = requestAnimationFrame(animate)
  if (time - lastDrawTime < FRAME_INTERVAL) return
  const delta = lastFrameTime ? Math.min(time - lastFrameTime, 50) : FRAME_INTERVAL
  lastFrameTime = time
  lastDrawTime = time
  drawScene(time, delta)
}

function resizeCanvas() {
  if (!canvasEl.value) return
  width = window.innerWidth
  height = window.innerHeight
  pixelRatio = Math.min(window.devicePixelRatio || 1, 1.5)
  canvasEl.value.width = Math.round(width * pixelRatio)
  canvasEl.value.height = Math.round(height * pixelRatio)
  context = canvasEl.value.getContext('2d')
  context?.setTransform(pixelRatio, 0, 0, pixelRatio, 0, 0)
  initParticles()
  buildStaticLayer()
  drawScene(performance.now(), 0, false)
}

function queueResize() {
  if (resizeFrame !== null) cancelAnimationFrame(resizeFrame)
  resizeFrame = requestAnimationFrame(() => {
    resizeFrame = null
    resizeCanvas()
  })
}

function stopAnimation() {
  if (frameId !== null) cancelAnimationFrame(frameId)
  frameId = null
}

function startAnimation() {
  if (frameId !== null || isReduced || document.hidden || isScrolling) return
  lastFrameTime = 0
  lastDrawTime = 0
  if (!nextMeteorAt) nextMeteorAt = performance.now() + randomMeteorDelay()
  frameId = requestAnimationFrame(animate)
}

function handleVisibilityChange() {
  if (document.hidden) stopAnimation()
  else startAnimation()
}

function handleMotionChange(event) {
  isReduced = event.matches
  if (isReduced) {
    stopAnimation()
    drawScene(performance.now(), 0, false)
  } else {
    startAnimation()
  }
}

function handleScroll() {
  if (isReduced || document.hidden) return
  isScrolling = true
  stopAnimation()
  // 滚动期间只合成已缓存的静态星层，不做逐帧 canvas 绘制。
  drawScene(performance.now(), 0, false)
  window.clearTimeout(scrollTimer)
  scrollTimer = window.setTimeout(() => {
    isScrolling = false
    startAnimation()
  }, 200)
}

onMounted(() => {
  motionQuery = window.matchMedia?.('(prefers-reduced-motion: reduce)') || null
  isReduced = Boolean(motionQuery?.matches)
  resizeCanvas()
  window.addEventListener('resize', queueResize, { passive: true })
  window.addEventListener('scroll', handleScroll, { passive: true })
  document.addEventListener('visibilitychange', handleVisibilityChange)
  motionQuery?.addEventListener?.('change', handleMotionChange)
  startAnimation()
})

onBeforeUnmount(() => {
  stopAnimation()
  if (resizeFrame !== null) cancelAnimationFrame(resizeFrame)
  window.clearTimeout(scrollTimer)
  window.removeEventListener('resize', queueResize)
  window.removeEventListener('scroll', handleScroll)
  document.removeEventListener('visibilitychange', handleVisibilityChange)
  motionQuery?.removeEventListener?.('change', handleMotionChange)
  particles.length = 0
  animatedParticles.length = 0
  digitalPoints.length = 0
  meteors.length = 0
  context = null
  staticContext = null
  staticCanvas = null
})
</script>

<style>
html[data-portal-theme='tech'] .screen-scope .tech-atmosphere {
  position: fixed;
  inset: 0;
  z-index: 0;
  overflow: hidden;
  pointer-events: none;
  user-select: none;
}

html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__horizon {
  position: absolute;
  right: -16%;
  bottom: -19vh;
  left: -16%;
  height: 58vh;
  background-image:
    linear-gradient(rgba(0, 228, 255, 0.12) 1px, transparent 1px),
    linear-gradient(90deg, rgba(0, 228, 255, 0.12) 1px, transparent 1px);
  background-position: 0 0;
  background-size: 48px 48px;
  opacity: 0.72;
  transform: perspective(460px) rotateX(58deg) scale(1.18);
  transform-origin: center bottom;
  -webkit-mask-image: linear-gradient(to bottom, transparent 3%, #000 56%, #000 100%);
  mask-image: linear-gradient(to bottom, transparent 3%, #000 56%, #000 100%);
}

html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__glow {
  position: absolute;
  width: min(48vw, 720px);
  aspect-ratio: 1;
  border-radius: 50%;
  background: radial-gradient(circle, rgba(0, 228, 255, 0.62), rgba(0, 122, 255, 0.18) 46%, transparent 72%);
  filter: blur(60px);
  opacity: 0.1;
}

html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__glow--one {
  top: -26%;
  right: -8%;
  opacity: 0.14;
  transform: translate3d(-4vw, 5vh, 0) scale(1.04);
}

html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__glow--two {
  bottom: -34%;
  left: -14%;
  opacity: 0.12;
  transform: translate3d(7vw, -4vh, 0) scale(1.08);
}

html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__nebulae {
  position: absolute;
  inset: -26%;
  background:
    radial-gradient(ellipse 34% 30% at 28% 42%, rgba(0, 150, 255, 0.05), transparent 72%),
    radial-gradient(ellipse 38% 34% at 74% 62%, rgba(90, 80, 255, 0.04), transparent 74%);
  opacity: 0.96;
  transform: translate3d(-2vw, 1vh, 0) scale(1.04);
  animation: tech-nebula-drift 76s ease-in-out -21s infinite alternate;
  will-change: transform;
}

html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__canvas {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
}

/* 可拆卸极弱光幕：删掉 SiteLayout 根上的 .fx-scanveil-on 即整体关闭。 */
html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__scanveil {
  display: none;
  position: absolute;
  top: -140px;
  right: 0;
  left: 0;
  height: 120px;
  background: linear-gradient(180deg, transparent, rgba(0, 228, 255, 0.055) 48%, transparent);
  opacity: 0.06;
  pointer-events: none;
  transform: translate3d(0, 0, 0);
  will-change: transform;
}

html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__edge {
  position: absolute;
  display: none;
  top: 0;
  bottom: 0;
  width: 2px;
  background: rgba(0, 228, 255, 0.18);
  box-shadow: 0 0 7px rgba(0, 228, 255, 0.08);
  opacity: 0.18;
  overflow: hidden;
}

html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__edge::before {
  position: absolute;
  top: -32vh;
  left: 0;
  width: 2px;
  height: 30vh;
  content: '';
  background: linear-gradient(180deg, transparent, rgba(190, 244, 255, 0.92) 48%, rgba(0, 228, 255, 0.44) 72%, transparent);
  filter: blur(0.5px);
  will-change: transform;
}

html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__edge--left {
  left: 0;
}

html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__edge--left::before {
  animation: tech-edge-fall 26s ease-in-out -7s infinite alternate;
}

html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__edge--right {
  right: 0;
}

html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__edge--right::before {
  animation: tech-edge-fall 34s ease-in-out -19s infinite alternate-reverse;
}

@keyframes tech-edge-fall {
  from { transform: translate3d(0, 0, 0); }
  to { transform: translate3d(0, 132vh, 0); }
}

@keyframes tech-nebula-drift {
  from { transform: translate3d(-2vw, 1vh, 0) scale(1.04); }
  to { transform: translate3d(3vw, -2vh, 0) scale(1.08); }
}

@media (min-width: 992px) {
  html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__edge { display: block; }
  html[data-portal-theme='tech'] .screen-scope.fx-scanveil-on .tech-atmosphere__scanveil {
    display: block;
    animation: tech-scanveil-fall 7s linear infinite;
  }
}

@media (max-width: 767.98px) {
  html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__horizon { display: none; }
  html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__glow { width: 82vw; }
}

@media (prefers-reduced-motion: reduce) {
  html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__nebulae {
    animation: none !important;
    will-change: auto;
    transform: translate3d(0, 0, 0) scale(1.05);
  }

  html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__edge::before {
    animation: none !important;
    will-change: auto;
    transform: translate3d(0, 54vh, 0);
  }

  html[data-portal-theme='tech'] .screen-scope .tech-atmosphere__scanveil {
    animation: none !important;
    opacity: 0.025;
    transform: translate3d(0, 46vh, 0);
    will-change: auto;
  }
}
</style>
