<template>
  <div ref="root" class="auth-porcelain" aria-hidden="true">
    <div class="auth-porcelain__stage">
      <svg class="auth-porcelain__svg" viewBox="0 0 720 820" fill="none"
           preserveAspectRatio="xMidYMid meet" focusable="false">
        <defs>
          <linearGradient :id="`${uid}-cloud`" x1="360" y1="244" x2="482" y2="372" gradientUnits="userSpaceOnUse">
            <stop offset="0" stop-color="var(--ap-surface)" />
            <stop offset="1" stop-color="var(--ap-cloud-bottom)" />
          </linearGradient>
          <radialGradient :id="`${uid}-glow`" cx="0" cy="0" r="1" gradientUnits="userSpaceOnUse"
                          gradientTransform="translate(438 312) rotate(90) scale(252)">
            <stop offset="0" stop-color="var(--ap-accent)" stop-opacity=".16" />
            <stop offset=".6" stop-color="var(--ap-accent)" stop-opacity=".04" />
            <stop offset="1" stop-color="var(--ap-accent)" stop-opacity="0" />
          </radialGradient>
          <linearGradient :id="`${uid}-paper`" x1="326" y1="198" x2="552" y2="430" gradientUnits="userSpaceOnUse">
            <stop offset="0" stop-color="var(--ap-surface)" stop-opacity=".9" />
            <stop offset="1" stop-color="var(--ap-surface)" stop-opacity=".5" />
          </linearGradient>
        </defs>

        <circle class="ap-glow" cx="438" cy="312" r="252" :fill="`url(#${uid}-glow)`" />

        <!-- 缓慢旋转的星轨层：整幅场景唯一的环境循环 -->
        <g class="ap-orbit auth-porcelain__ambient">
          <circle class="ap-ring-dots" cx="438" cy="312" r="252" />
          <circle class="ap-ring-hair" cx="438" cy="312" r="198" />
          <g transform="translate(438 60)">
            <circle class="ap-orbit-halo" r="10" />
            <circle class="ap-orbit-dot" r="3.1" />
          </g>
          <g transform="translate(622 483)">
            <circle class="ap-orbit-halo" r="7" />
            <circle class="ap-orbit-dot ap-orbit-dot--soft" r="2.4" />
          </g>
          <g transform="translate(315 88)">
            <circle class="ap-orbit-halo" r="6" />
            <circle class="ap-orbit-dot ap-orbit-dot--soft" r="2" />
          </g>
          <g class="ap-orbit-star" transform="translate(650 214)">
            <path d="M0 -7 Q1.6 -1.6 7 0 Q1.6 1.6 0 7 Q-1.6 1.6 -7 0 Q-1.6 -1.6 0 -7 Z" />
          </g>
          <g class="ap-orbit-star" transform="translate(236 446) scale(.72)">
            <path d="M0 -7 Q1.6 -1.6 7 0 Q1.6 1.6 0 7 Q-1.6 1.6 -7 0 Q-1.6 -1.6 0 -7 Z" />
          </g>
        </g>

        <!-- 星轨入场描边 -->
        <circle class="ap-ring ap-ring--outer" cx="438" cy="312" r="252" pathLength="1" />
        <path class="ap-ring ap-ring--arc ap-ring--arc-a" d="M550.4 153.4 A196 196 0 0 1 598.6 426.4" pathLength="1" />
        <circle class="ap-ring ap-ring--inner" cx="438" cy="312" r="138" pathLength="1" />
        <path class="ap-ring ap-ring--arc ap-ring--arc-b" d="M306.6 388.3 A138 138 0 0 0 378 448.8" pathLength="1" />

        <!-- 轻笺：倾斜的纸面，云纹落在其上 -->
        <g class="ap-parallax ap-parallax--back">
          <g class="ap-paper" transform="rotate(-7 438 314)">
            <rect class="ap-paper-shadow" x="332" y="208" width="226" height="232" rx="34" />
            <rect class="ap-paper-fill" x="326" y="198" width="226" height="232" rx="34" :fill="`url(#${uid}-paper)`" />
            <rect class="ap-paper-line" x="326" y="198" width="226" height="232" rx="34" />
            <line class="ap-paper-rule" x1="408" y1="398" x2="468" y2="398" />
            <line class="ap-paper-rule ap-paper-rule--short" x1="422" y1="411" x2="454" y2="411" />
          </g>
        </g>

        <!-- 通往三项服务的信号线 -->
        <g class="ap-links">
          <path class="ap-link ap-link--ai" d="M484 281 C512 250 494 206 504 168" pathLength="1" />
          <path class="ap-link ap-link--chat" d="M523 330 C528 342 528 354 534 364" pathLength="1" />
          <path class="ap-link ap-link--talent" d="M462 362 C492 410 464 486 492 536" pathLength="1" />
          <path class="ap-signal ap-signal--ai" d="M484 281 C512 250 494 206 504 168" />
          <path class="ap-signal ap-signal--chat" d="M523 330 C528 342 528 354 534 364" />
          <path class="ap-signal ap-signal--talent" d="M462 362 C492 410 464 486 492 536" />
        </g>

        <!-- 云纹主体 -->
        <g class="ap-parallax ap-parallax--mid">
          <g class="ap-cloud">
            <path class="ap-cloud-fill" :d="cloudPath" :fill="`url(#${uid}-cloud)`" />
            <path class="ap-cloud-line" :d="cloudPath" pathLength="1" />
            <path class="ap-cloud-inner ap-cloud-inner--a" d="M348 330 C358 306 380 294 404 294" pathLength="1" />
            <path class="ap-cloud-inner ap-cloud-inner--b" d="M436 268 C464 274 488 298 492 326" pathLength="1" />
            <path class="ap-cloud-star" d="M438 300 L443.4 312.6 L456 318 L443.4 323.4 L438 336 L432.6 323.4 L420 318 L432.6 312.6 Z" />
          </g>
        </g>

        <!-- 静态星屑 -->
        <g class="ap-sparkles">
          <g transform="translate(552 228) scale(.72)">
            <path class="ap-sparkle ap-sparkle--1" d="M0 -6 Q1.4 -1.4 6 0 Q1.4 1.4 0 6 Q-1.4 1.4 -6 0 Q-1.4 -1.4 0 -6 Z" />
          </g>
          <g transform="translate(318 168) scale(.58)">
            <path class="ap-sparkle ap-sparkle--2" d="M0 -6 Q1.4 -1.4 6 0 Q1.4 1.4 0 6 Q-1.4 1.4 -6 0 Q-1.4 -1.4 0 -6 Z" />
          </g>
          <g transform="translate(338 498) scale(.62)">
            <path class="ap-sparkle ap-sparkle--3" d="M0 -6 Q1.4 -1.4 6 0 Q1.4 1.4 0 6 Q-1.4 1.4 -6 0 Q-1.4 -1.4 0 -6 Z" />
          </g>
          <g transform="translate(626 586) scale(.5)">
            <path class="ap-sparkle ap-sparkle--4" d="M0 -6 Q1.4 -1.4 6 0 Q1.4 1.4 0 6 Q-1.4 1.4 -6 0 Q-1.4 -1.4 0 -6 Z" />
          </g>
        </g>
      </svg>

      <div class="ap-nodes">
        <div class="ap-node-anchor ap-node-anchor--ai">
          <div class="ap-node">
            <span class="ap-node__icon"><AppIcon name="sparkles" :size="16" /></span>
            <span class="ap-node__copy"><strong>智能问数</strong><small>查数据 · 做分析</small></span>
          </div>
        </div>
        <div class="ap-node-anchor ap-node-anchor--chat">
          <div class="ap-node">
            <span class="ap-node__icon"><AppIcon name="message" :size="16" /></span>
            <span class="ap-node__copy"><strong>即时协作</strong><small>消息 · 群组 · 附件</small></span>
          </div>
        </div>
        <div class="ap-node-anchor ap-node-anchor--talent">
          <div class="ap-node">
            <span class="ap-node__icon"><AppIcon name="briefcase" :size="16" /></span>
            <span class="ap-node__copy"><strong>人才服务</strong><small>职位 · 投递 · 进度</small></span>
          </div>
        </div>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, useId, watch } from 'vue'
import { usePreferredReducedMotion } from '@vueuse/core'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'

// 一朵三瓣祥云：中间高、两侧低，底部平收，保持轻白主题的克制线条感。
const cloudPath = 'M338 362 C318 362 303 346 303 326 C303 305 320 290 342 290 '
  + 'C350 260 377 239 411 239 C445 239 473 260 481 290 '
  + 'C505 292 523 308 523 330 C523 350 506 362 484 362 Z'

const uid = `ap-${useId().replace(/[^a-zA-Z0-9_-]/g, '')}`
const root = ref(null)
const reducedMotion = usePreferredReducedMotion()
const canParallax = computed(() => reducedMotion.value !== 'reduce' &&
  Boolean(globalThis.matchMedia?.('(hover: hover) and (pointer: fine)').matches))

let frame = 0
let targetX = 0
let targetY = 0

function applyParallax() {
  frame = 0
  const node = root.value
  if (!node) return
  node.style.setProperty('--ap-px', targetX.toFixed(3))
  node.style.setProperty('--ap-py', targetY.toFixed(3))
}

function onPointerMove(event) {
  if (!canParallax.value || frame) return
  const rect = root.value?.getBoundingClientRect()
  if (!rect || !rect.width || !rect.height) return
  targetX = Math.max(-1, Math.min(1, ((event.clientX - rect.left) / rect.width - .5) * 2))
  targetY = Math.max(-1, Math.min(1, ((event.clientY - rect.top) / rect.height - .5) * 2))
  frame = requestAnimationFrame(applyParallax)
}

function resetParallax() {
  if (frame) cancelAnimationFrame(frame)
  frame = 0
  root.value?.style.setProperty('--ap-px', '0')
  root.value?.style.setProperty('--ap-py', '0')
}

watch(canParallax, (enabled) => {
  if (!enabled) resetParallax()
})

onMounted(() => {
  window.addEventListener('pointermove', onPointerMove, { passive: true })
  window.addEventListener('blur', resetParallax)
})

onBeforeUnmount(() => {
  window.removeEventListener('pointermove', onPointerMove)
  window.removeEventListener('blur', resetParallax)
  if (frame) cancelAnimationFrame(frame)
})
</script>

<style scoped>
.auth-porcelain {
  --ap-accent: var(--portal-accent, #7357f6);
  --ap-ember: var(--portal-ember, var(--portal-accent, #5a3fd9));
  --ap-surface: var(--portal-surface, #ffffff);
  --ap-border: var(--portal-hairline, rgb(22 21 29 / .07));
  --ap-cloud-bottom: color-mix(in srgb, var(--ap-surface) 78%, var(--ap-accent) 22%);
  position: absolute;
  inset: 0;
  overflow: hidden;
  pointer-events: none;
  user-select: none;
}

/* 极淡的网格纸与两处柔光，给轻白左栏一层纸面空气感。 */
.auth-porcelain::before {
  position: absolute;
  inset: 0;
  background:
    radial-gradient(ellipse 64% 54% at 74% 30%, color-mix(in srgb, var(--ap-accent) 15%, transparent), transparent 68%),
    radial-gradient(ellipse 46% 40% at 10% 86%, color-mix(in srgb, var(--ap-accent) 8%, transparent), transparent 72%),
    radial-gradient(circle at 1px 1px, color-mix(in srgb, var(--ap-accent) 22%, transparent) 1px, transparent 1.4px);
  background-size: auto, auto, 22px 22px;
  mask-image: radial-gradient(ellipse 92% 86% at 66% 36%, #000 18%, transparent 82%);
  content: '';
  opacity: .85;
}

.auth-porcelain__stage {
  position: absolute;
  top: 50%;
  right: 0;
  width: min(100%, 700px);
  aspect-ratio: 720 / 820;
  transform: translateY(-50%);
}

.auth-porcelain__svg {
  display: block;
  width: 100%;
  height: 100%;
  overflow: visible;
}

.auth-porcelain__ambient {
  transform-box: view-box;
  transform-origin: 438px 312px;
}

.ap-glow { opacity: 1; }

.ap-ring {
  stroke: color-mix(in srgb, var(--ap-accent) 26%, transparent);
  stroke-width: 1;
  stroke-dasharray: 1;
  stroke-dashoffset: 0;
}

.ap-ring--outer { stroke-opacity: .55; }
.ap-ring--inner { stroke-opacity: .34; }

.ap-ring--arc {
  stroke: var(--ap-accent);
  stroke-width: 2.2;
  stroke-linecap: round;
  stroke-opacity: .62;
}

.ap-ring-dots {
  stroke: color-mix(in srgb, var(--ap-accent) 34%, transparent);
  stroke-width: 1.6;
  stroke-linecap: round;
  stroke-dasharray: .5 9;
}

.ap-ring-hair {
  stroke: color-mix(in srgb, var(--ap-accent) 18%, transparent);
  stroke-width: 1;
}

.ap-orbit-dot { fill: var(--ap-accent); opacity: .78; }
.ap-orbit-dot--soft { opacity: .42; }
.ap-orbit-halo { fill: var(--ap-accent); opacity: .1; }
.ap-orbit-star path { fill: var(--ap-accent); opacity: .34; }

.ap-paper-shadow { fill: var(--ap-accent); opacity: .06; }
.ap-paper-fill { opacity: 1; }
.ap-paper-line {
  stroke: color-mix(in srgb, var(--ap-accent) 22%, var(--ap-border));
  stroke-width: 1;
}
.ap-paper-rule {
  stroke: color-mix(in srgb, var(--ap-accent) 28%, transparent);
  stroke-width: 1.4;
  stroke-linecap: round;
}
.ap-paper-rule--short { stroke-opacity: .6; }

.ap-link {
  stroke: color-mix(in srgb, var(--ap-accent) 38%, transparent);
  stroke-width: 1.2;
  stroke-linecap: round;
  stroke-dasharray: 1;
  stroke-dashoffset: 0;
}

.ap-link--chat { stroke-dasharray: 1; }

.ap-signal {
  stroke: var(--ap-accent);
  stroke-width: 2;
  stroke-linecap: round;
  stroke-dasharray: 14 320;
  stroke-dashoffset: 20;
  opacity: 0;
}

.ap-cloud-fill { opacity: 1; }

.ap-cloud-line {
  stroke: var(--ap-accent);
  stroke-opacity: .76;
  stroke-width: 1.8;
  stroke-linecap: round;
  stroke-linejoin: round;
  stroke-dasharray: 1;
  stroke-dashoffset: 0;
}

.ap-cloud-inner {
  stroke: color-mix(in srgb, var(--ap-accent) 48%, transparent);
  stroke-width: 1.3;
  stroke-linecap: round;
  stroke-dasharray: 1;
  stroke-dashoffset: 0;
}

.ap-cloud-star { fill: var(--ap-accent); opacity: .86; }

.ap-sparkle { fill: var(--ap-accent); opacity: .5; }

.ap-parallax {
  transition: translate 420ms cubic-bezier(.22, 1, .36, 1);
}

.ap-parallax--back { translate: calc(var(--ap-px, 0) * 4px) calc(var(--ap-py, 0) * 3px); }
.ap-parallax--mid { translate: calc(var(--ap-px, 0) * 9px) calc(var(--ap-py, 0) * 7px); }

.ap-nodes { position: absolute; inset: 0; }

.ap-node-anchor {
  position: absolute;
  transform: translate(-50%, -50%);
  translate: calc(var(--ap-px, 0) * 5px) calc(var(--ap-py, 0) * 4px);
  transition: translate 420ms cubic-bezier(.22, 1, .36, 1);
}

.ap-node-anchor--ai { left: 82%; top: 19%; }
.ap-node-anchor--chat { left: 85%; top: 44.5%; }
.ap-node-anchor--talent { left: 75%; top: 69%; }

.ap-node {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 8px 14px 8px 9px;
  color: var(--portal-text, #16151d);
  background: color-mix(in srgb, var(--ap-surface) 86%, transparent);
  border: 1px solid color-mix(in srgb, var(--ap-accent) 24%, var(--ap-border));
  border-radius: 14px;
  box-shadow:
    0 14px 30px -20px color-mix(in srgb, var(--portal-text, #16151d) 34%, transparent),
    0 1px 2px color-mix(in srgb, var(--portal-text, #16151d) 5%, transparent);
  font-family: var(--portal-sans, system-ui, sans-serif);
  white-space: nowrap;
  -webkit-backdrop-filter: blur(10px);
  backdrop-filter: blur(10px);
}

.ap-node__icon {
  display: grid;
  width: 28px;
  height: 28px;
  flex: none;
  place-items: center;
  color: var(--ap-ember);
  background: color-mix(in srgb, var(--ap-accent) 12%, var(--ap-surface));
  border-radius: 9px;
}

.ap-node__copy { display: grid; gap: 1px; line-height: 1.35; }
.ap-node__copy strong { font-size: 12.5px; font-weight: 600; letter-spacing: -.01em; }
.ap-node__copy small { color: var(--portal-muted, #696777); font-size: 10.5px; }

/* 暂停状态由 porcelain-motion.css 统一控制（需要命中 html[data-ambient-*]）。 */

@media (prefers-reduced-motion: no-preference) {
  .auth-porcelain::before {
    animation: ap-wash-in 1100ms cubic-bezier(.22, 1, .36, 1) backwards;
  }

  .ap-glow { animation: ap-fade-in 900ms ease-out backwards; }

  .ap-orbit {
    animation: ap-orbit-drift 72s linear infinite;
  }

  .ap-ring--outer { animation: ap-ring-draw 1000ms cubic-bezier(.33, .1, .25, 1) 60ms backwards; }
  .ap-ring--arc-a { animation: ap-ring-draw 900ms cubic-bezier(.33, .1, .25, 1) 220ms backwards; }
  .ap-ring--inner { animation: ap-ring-draw 980ms cubic-bezier(.33, .1, .25, 1) 340ms backwards; }
  .ap-ring--arc-b { animation: ap-ring-draw 760ms cubic-bezier(.33, .1, .25, 1) 500ms backwards; }

  .ap-paper { animation: ap-fade-in 780ms ease-out 120ms backwards; }
  .ap-paper-rule { animation: ap-fade-in 600ms ease-out 720ms backwards; }

  .ap-link--ai { animation: ap-ring-draw 720ms cubic-bezier(.33, .1, .25, 1) 680ms backwards; }
  .ap-link--chat { animation: ap-ring-draw 600ms cubic-bezier(.33, .1, .25, 1) 820ms backwards; }
  .ap-link--talent { animation: ap-ring-draw 760ms cubic-bezier(.33, .1, .25, 1) 900ms backwards; }

  .ap-signal--ai { animation: ap-signal-run 1500ms cubic-bezier(.3, .1, .3, 1) 1400ms both; }
  .ap-signal--chat { animation: ap-signal-run 1200ms cubic-bezier(.3, .1, .3, 1) 1650ms both; }
  .ap-signal--talent { animation: ap-signal-run 1600ms cubic-bezier(.3, .1, .3, 1) 1580ms both; }

  .ap-cloud-fill { animation: ap-fade-in 700ms ease-out 520ms backwards; }
  .ap-cloud-line { animation: ap-ring-draw 1250ms cubic-bezier(.33, .1, .25, 1) 260ms backwards; }
  .ap-cloud-inner--a { animation: ap-ring-draw 820ms cubic-bezier(.33, .1, .25, 1) 880ms backwards; }
  .ap-cloud-inner--b { animation: ap-ring-draw 900ms cubic-bezier(.33, .1, .25, 1) 960ms backwards; }
  .ap-cloud-star {
    transform-box: fill-box;
    transform-origin: center;
    animation: ap-star-in 620ms cubic-bezier(.22, 1, .36, 1) 1220ms backwards;
  }

  .ap-node { animation: ap-node-in 620ms cubic-bezier(.22, 1, .36, 1) backwards; }
  .ap-node-anchor--ai .ap-node { animation-delay: 780ms; }
  .ap-node-anchor--chat .ap-node { animation-delay: 940ms; }
  .ap-node-anchor--talent .ap-node { animation-delay: 1100ms; }

  .ap-sparkle { animation: ap-sparkle-in 760ms ease-out backwards; }
  .ap-sparkle--1 { animation-delay: 1080ms; }
  .ap-sparkle--2 { animation-delay: 1220ms; }
  .ap-sparkle--3 { animation-delay: 1360ms; }
  .ap-sparkle--4 { animation-delay: 1480ms; }

  @keyframes ap-wash-in {
    from { opacity: 0; }
    to { opacity: .85; }
  }

  @keyframes ap-fade-in {
    from { opacity: 0; }
  }

  @keyframes ap-ring-draw {
    from { stroke-dashoffset: 1; }
    to { stroke-dashoffset: 0; }
  }

  @keyframes ap-node-in {
    from { opacity: 0; transform: translateY(10px); }
    to { opacity: 1; transform: translateY(0); }
  }

  @keyframes ap-star-in {
    from { opacity: 0; scale: .35; rotate: -25deg; }
    to { opacity: .86; scale: 1; rotate: 0deg; }
  }

  @keyframes ap-sparkle-in {
    from { opacity: 0; scale: .3; }
    to { opacity: .5; scale: 1; }
  }

  @keyframes ap-orbit-drift {
    from { transform: rotate(0deg); }
    to { transform: rotate(360deg); }
  }

  @keyframes ap-signal-run {
    0% { opacity: 0; stroke-dashoffset: 20; }
    12% { opacity: .88; }
    70% { opacity: .88; }
    100% { opacity: 0; stroke-dashoffset: -316; }
  }
}

/* 窄屏时左栏被压缩：隐藏节点副文案，保持图形与文字不相互拥挤。 */
@media (max-width: 1180px) {
  .ap-node { padding: 7px 11px 7px 8px; gap: 7px; border-radius: 12px; }
  .ap-node__icon { width: 24px; height: 24px; border-radius: 8px; }
  .ap-node__copy small { display: none; }
  .ap-node__copy strong { font-size: 12px; }
}

@media (max-width: 980px) {
  .ap-node-anchor--ai { left: 78%; top: 16%; }
  .ap-node-anchor--chat { left: 80%; top: 42%; }
  .ap-node-anchor--talent { left: 70%; top: 68%; }
}

@media (prefers-reduced-motion: reduce) {
  .auth-porcelain,
  .auth-porcelain * {
    animation: none !important;
  }
}
</style>
