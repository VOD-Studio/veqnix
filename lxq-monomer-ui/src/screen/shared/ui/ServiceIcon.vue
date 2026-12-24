<template>
  <svg v-if="art" ref="root" class="service-icon" :class="{ 'is-pressed': pressed }"
       :data-service="art.file" viewBox="0 0 80 80"
       width="50" height="50" fill="none" aria-hidden="true" focusable="false">
    <defs>
      <radialGradient :id="id + '-glow'">
        <stop :stop-color="art.glow" />
        <stop offset="1" :stop-color="art.glow" stop-opacity="0" />
      </radialGradient>
      <image :id="id" :href="'/img/service-icons/' + art.file + '.webp'" width="80" height="80" />
      <!-- 局部复用同一张插画，裁剪坐标与 80 × 80 画幅一致。 -->
      <clipPath v-if="art.part" :id="id + '-part'"><path :d="art.part" /></clipPath>
      <clipPath v-if="art.cut" :id="id + '-base'">
        <path clip-rule="evenodd" :d="'M0 0H80V80H0Z' + art.part" />
      </clipPath>
    </defs>
    <g class="si-glow" :fill="`url(#${id}-glow)`">
      <ellipse cx="40" cy="46" rx="45" ry="37" />
      <ellipse cx="40" cy="70" rx="28" ry="7" />
    </g>
    <g class="si-art">
      <g :key="replay">
        <g :class="{ 'si-bob': name === 'sparkles' }">
          <!-- 静止时只显示完整原图，避免裁剪边缘在小尺寸下出现拼缝。 -->
          <use :href="'#' + id" :class="{ 'si-base': art.cut }"
               :style="art.cut ? { '--si-cut': `url(#${id}-base)` } : undefined" />
          <g v-if="art.part" class="si-accent" :clip-path="`url(#${id}-part)`">
            <use :href="'#' + id" />
          </g>
          <path v-if="name === 'briefcase'" class="si-page" d="M29 48Q39 24 65 24Q61 29 49 33T29 48"
                fill="#bcefff" />
          <path v-else-if="name === 'music'" class="si-wave" d="M9 34Q0 43 7 54M71 36Q80 45 73 56"
                stroke="#fb88a6" stroke-width="2" stroke-linecap="round" />
          <path v-else-if="name === 'sparkles'" class="si-orbit" d="M12 62C-7 79 84 53 68 51"
                stroke="#a8ecff" stroke-width="1.6" stroke-linecap="round" />
          <path v-else-if="name === 'mail'" class="si-leaf" d="M12 33Q12 21 3 21Q2 29 12 33Z"
                stroke="#489c6e" fill="#bce787" />
          <path v-else-if="name === 'chart'" class="si-trend" d="M4 52Q3 65 43 46M59 28Q70 20 67 14"
                stroke="#fff8d2" stroke-width="1.7" stroke-linecap="round" pathLength="1" />
        </g>
        <g :transform="art.star">
          <path class="si-sparkle" d="M0-5Q.8-.8 4.3 0 .8.8 0 5-.8.8-4.3 0-.8-.8 0-5Z"
                :fill="art.light" stroke="white" stroke-width=".8" />
        </g>
      </g>
    </g>
  </svg>
  <AppIcon v-else :name="name" :size="32" />
</template>

<script setup>
import { computed, ref, useId } from 'vue'
import { useEventListener } from '@vueuse/core'
import AppIcon from './AppIcon.vue'

const props = defineProps({ name: { type: String, required: true } })
const id = useId()
const root = ref(null)
const replay = ref(0)
const pressed = ref(false)
const icons = {
  briefcase: {
    file: 'jobs', glow: '#5095ff', light: '#ffc04a', star: 'translate(42 13) scale(.76)',
    cut: true, part: 'M50 10 78 2 78 15 70 18 67 21 53 21Z'
  },
  chart: {
    file: 'progress', glow: '#ffa247', light: '#ffb140', star: 'translate(29 18)',
    part: 'M40 51C40 42 49 38 54 38C64 38 70 48 62 57L72 66Q77 73 70 75L57 61C48 65 40 60 40 51Z'
  },
  file: {
    file: 'resume', glow: '#40b7ff', light: '#79bcff', star: 'translate(68 46) scale(.8)',
    part: 'M47 55 53 54 69 58 73 65 69 72 56 65 51 69Z'
  },
  mail: {
    file: 'subscribe', glow: '#39d69c', light: '#ffd072', star: 'translate(20 9)', cut: true,
    part: 'M49 24Q49 18 54 17L53 14Q55 12 58 15L63 15 59 21 57 21 58 26 51 26Z'
  },
  music: {
    file: 'music', glow: '#ff719b', light: '#ff91a7', star: 'translate(63 65) scale(.84)',
    cut: true,
    part: 'M6 20 11 10 23 11 21 19 18 21 15 27 6 27ZM65 17 75 17 75 30 65 30 63.9 27 63.6 25 65 23Z'
  },
  sparkles: { file: 'assistant', glow: '#a287ff', light: '#bc9aff', star: 'translate(10 23)' },
  grid: { file: 'all', glow: '#709aff', light: '#91dfff', star: 'translate(70 41)' }
}
const art = computed(() => icons[props.name])
// 在已有链接或按钮上监听，整个触控区均可唤醒，不增加焦点和点击层。
const control = computed(() => root.value?.closest('a, button, summary'))
function wake(event) {
  if (event.type === 'pointerdown') {
    if (!event.isPrimary || event.button !== 0) return
    pressed.value = true
  } else if (pressed.value || !event.target.matches(':focus-visible')) return
  replay.value++
}
useEventListener(control, ['pointerdown', 'focus'], wake, { passive: true })
useEventListener(control, ['pointerup', 'pointerleave', 'pointercancel', 'blur'], () => {
  pressed.value = false
}, { passive: true })
</script>

<style scoped>
@media (max-width: 767px) {
  html.portal-shell[data-app-input] .service-icon {
    display: block;
    overflow: visible;
    pointer-events: none;
    flex: none;
    width: clamp(48px, 13vw, 52px);
    height: auto;
    aspect-ratio: 1;
  }
  html.portal-shell[data-app-input] #site-more-services .service-icon { width: 68px; height: 68px; }
  html.portal-shell[data-app-input] #home-shortcut-editor .slots .service-icon { width: 40px; height: 40px; }
  html.portal-shell[data-app-input] #home-shortcut-editor .choices .service-icon { width: 34px; height: 34px; }
  .si-art { filter: var(--glass-art-filter); }
  .si-glow { opacity: var(--glass-glow-opacity); }
  .si-glow, .si-art, .si-bob, .si-wave, .si-orbit { transform-origin: 40px 44px; }
  .si-accent, .si-leaf, .si-wave, .si-orbit, .si-trend, .si-page { opacity: 0; }
}

@media (max-width: 767px) and (prefers-reduced-motion: no-preference) {
  html.portal-shell[data-app-input] .service-icon {
    --si-delay: var(--service-delay, var(--motion-duration-0ms));
    --si-motion: var(--motion-duration-360ms) var(--motion-ark-ease-fluid) var(--si-delay) backwards;
  }
  .si-art, .si-glow {
    transition: transform var(--motion-duration-360ms) var(--motion-ark-ease-jelly),
                opacity var(--motion-duration-240ms) var(--motion-ark-ease);
  }
  .service-icon.is-pressed, :focus-visible .service-icon { --service-delay: var(--motion-duration-0ms); }
  .is-pressed .si-art, .is-pressed .si-glow {
    transform: scale(.88);
    transition-duration: var(--motion-duration-90ms);
    transition-timing-function: var(--motion-ark-ease-press);
  }
  .is-pressed .si-glow { transform: scale(1.18); opacity: .62; }
  .si-sparkle { animation: si-flash var(--si-motion); }
  .si-base { animation: si-cut var(--si-motion); }
  .si-bob { animation: si-nod var(--si-motion); }
  .si-wave { animation: si-echo var(--si-motion); }
  .si-orbit { animation: si-turn var(--si-motion); }
  .si-trend { stroke-dasharray: 1; animation: si-sweep var(--si-motion); }
  .si-page { transform-origin: 29px 48px; animation: si-page var(--si-motion); }
  [data-service="jobs"] .si-accent { transform-origin: 62px 13px; animation: si-flight var(--si-motion); }
  [data-service="progress"] .si-accent { transform-origin: 52px 51px; animation: si-lens var(--si-motion); }
  [data-service="resume"] .si-accent { transform-origin: 52px 54px; animation: si-ribbon var(--si-motion); }
  [data-service="subscribe"] .si-accent { transform-origin: 55px 15px; animation: si-swing var(--si-motion); }
  .si-leaf { transform-origin: 12px 33px; animation: si-leaf var(--si-motion); }
  [data-service="music"] .si-accent { animation: si-note var(--si-motion); }
}

@media (max-width: 767px) and (prefers-reduced-motion: reduce) {
  html.portal-shell[data-app-input] .service-icon :is(.si-art, .si-glow) {
    transition: none !important;
  }
}

@keyframes si-cut {
  from, to { clip-path: var(--si-cut); }
}
@keyframes si-flash {
  from { transform: scale(.5) rotate(-60deg); opacity: .3; }
  55% { transform: scale(1.15) rotate(15deg); }
  to { transform: none; }
}
@keyframes si-page {
  48% { transform: rotate(-8deg); opacity: .8; }
}
@keyframes si-flight {
  from, to { opacity: 1; }
  from { transform: translate(-8px, 4px) rotate(12deg) scale(.76); }
  63% { transform: translate(2px, -2px) rotate(-6deg); }
}
@keyframes si-lens {
  45% { transform: scale(1.09) rotate(-4deg); opacity: 1; }
}
@keyframes si-ribbon {
  30% { transform: rotate(-7deg) scale(1.06); opacity: 1; }
  68% { transform: rotate(4deg); opacity: .85; }
}
@keyframes si-swing {
  from, to { opacity: 1; }
  22% { transform: rotate(-12deg); }
  48% { transform: rotate(10deg); }
  72% { transform: rotate(-6deg); }
}
@keyframes si-leaf {
  35% { transform: rotate(-12deg); opacity: .9; }
  65% { transform: rotate(8deg); opacity: .7; }
}
@keyframes si-sweep {
  from { stroke-dashoffset: 1; opacity: 1; }
  to { stroke-dashoffset: 0; opacity: 0; }
}
@keyframes si-note {
  from, to { opacity: 1; }
  48% { transform: translateY(-4px); }
}
@keyframes si-echo {
  from { transform: scale(.9); opacity: .86; }
  to { transform: scale(1.2); opacity: 0; }
}
@keyframes si-nod {
  40% { transform: translateY(-3px) rotate(5deg); }
  76% { transform: translateY(1px) rotate(-2deg); }
}
@keyframes si-turn {
  from { transform: rotate(-10deg); opacity: 0; }
  45% { opacity: 1; }
  to { transform: rotate(12deg); opacity: 0; }
}
</style>
