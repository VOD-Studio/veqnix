<template>
  <div v-if="!isAdmin && !theme.isPorcelain && !theme.isCloud" class="site-motion-scene" aria-hidden="true">
    <div v-if="moving && !theme.ambientPaused && !isAuth && !isHome" class="site-motion-scene__rails"
         :class="{ 'site-motion-scene__rails--focused': isWorkspace }">
      <div class="site-motion-scene__rail site-motion-scene__rail--left">
        <span class="site-motion-scene__ribbon"></span>
        <i></i><i></i><i></i>
      </div>
      <div class="site-motion-scene__rail site-motion-scene__rail--right">
        <span class="site-motion-scene__ribbon"></span>
        <i></i><i></i><i></i>
      </div>
      <span class="site-motion-scene__edge"></span>
    </div>
    <span v-for="pulse in pulses" :key="pulse.id" class="site-motion-scene__pulse"
          :style="{ '--pulse-x': `${pulse.x}px`, '--pulse-y': `${pulse.y}px` }"
          @animationend.self="removePulse(pulse.id)">
      <i v-for="index in 5" :key="index" :style="{ '--spark-angle': `${index * 72 + pulse.angle}deg` }"></i>
    </span>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useDocumentVisibility, useEventListener, usePreferredReducedMotion } from '@vueuse/core'
import { useThemeStore } from '@/screen/app/store/theme'

const route = useRoute()
const theme = useThemeStore()
const activity = useDocumentVisibility()
const reducedMotion = usePreferredReducedMotion()
const moving = computed(() => reducedMotion.value !== 'reduce' && activity.value === 'visible')
const pulses = ref([])
const pressAnimations = new Map()
const workspaceRoutes = new Set(['PortalChat', 'AiAssistant', 'PortalGameRoom', 'PortalDdzRoom', 'PortalNmsRoom', 'PortalMahjongRoom', 'PortalWerewolfRoom'])
const authRoutes = new Set(['UserLogin', 'UserRegister', 'ForgotPassword', 'SocialCallback', 'HrLogin'])
const isAdmin = computed(() => route.path === '/admin' || route.path.startsWith('/admin/') || route.path === '/lock')
const isWorkspace = computed(() => workspaceRoutes.has(route.name))
const isAuth = computed(() => authRoutes.has(route.name))
const isHome = computed(() => route.name === 'Home')
let pulseId = 0
let artTimer
let artAnimation
let previousArt

function removePulse(id) {
  pulses.value = pulses.value.filter(pulse => pulse.id !== id)
}

useEventListener('click', (event) => {
  if (isAdmin.value || theme.isPorcelain || theme.isCloud || !moving.value || event.button !== 0 || event.ctrlKey || event.metaKey || event.shiftKey || event.altKey) return
  const target = event.target instanceof Element
    ? event.target.closest('button, a[href], [role="button"], input[type="button"], input[type="submit"]')
    : null
  if (!target || target.matches(':disabled') || target.closest('[aria-disabled="true"], [data-no-scene-pulse]')) return

  pressAnimations.get(target)?.cancel()
  const animation = target.animate?.(
    theme.isTech
      ? [{ scale: 1 }, { scale: .96, offset: .25 }, { scale: 1.025, offset: .58 }, { scale: 1 }]
      : [{ scale: 1 }, { scale: .95, offset: .28 }, { scale: 1.018, offset: .69 }, { scale: 1 }],
    { duration: 340, easing: 'cubic-bezier(.2,.7,.25,1)' }
  )
  if (animation) {
    pressAnimations.set(target, animation)
    animation.finished.catch(() => {}).finally(() => {
      if (pressAnimations.get(target) === animation) pressAnimations.delete(target)
    })
  }

  // Dialogs are in the native top layer. Their button gets the same local press
  // response, without drawing a second burst behind the modal.
  if (target.closest('dialog[open], [role="dialog"]')) return
  const box = target.getBoundingClientRect()
  if (!box.width || !box.height) return
  pulses.value = [...pulses.value.slice(-3), {
    id: ++pulseId,
    x: event.detail ? event.clientX : box.left + box.width / 2,
    y: event.detail ? event.clientY : box.top + box.height / 2,
    angle: pulseId * 17 % 72
  }]
}, { capture: true, passive: true })

const canAnimateArt = computed(() => moving.value && !theme.isPorcelain && !theme.isCloud && !theme.ambientPaused && !isAdmin.value && !isWorkspace.value && !isAuth.value && !isHome.value)

watch([moving, () => theme.ambientPaused], ([active, paused]) => {
  document.documentElement.toggleAttribute('data-ambient-inactive', !active)
  document.documentElement.toggleAttribute('data-ambient-paused', paused)
}, { immediate: true })

function findVisibleArtwork() {
  return Array.from(document.querySelectorAll('[data-fx-art]')).filter((element) => {
    if (element.closest('[hidden], [inert]') || element.matches(':hover, :focus-within')) return false
    const box = element.getBoundingClientRect()
    return box.width >= 28 && box.height >= 28 &&
      box.bottom > 56 && box.top < window.innerHeight - 28 &&
      box.right > 0 && box.left < window.innerWidth &&
      getComputedStyle(element).visibility === 'visible'
  })
}

function runArtworkMotion() {
  if (document.querySelector('dialog[open]') ||
      Array.from(document.querySelectorAll('.el-overlay')).some(element => element.getClientRects().length)) return
  const candidates = findVisibleArtwork()
  const target = candidates.find(element => element !== previousArt) ?? candidates[0]
  if (!target?.animate) return
  previousArt = target
  const initialFilter = getComputedStyle(target).filter
  const filter = initialFilter === 'none' ? '' : initialFilter + ' '
  const tech = theme.isTech
  artAnimation = target.animate([
    { scale: 1, filter: initialFilter },
    { scale: tech ? 1.024 : 1.036, filter: `${filter}brightness(${tech ? 1.23 : 1.12})`, offset: .36 },
    { scale: 1, filter: initialFilter }
  ], { duration: 1650, easing: 'cubic-bezier(.2,.7,.25,1)' })
}

function scheduleArtwork(delay) {
  artTimer = window.setTimeout(() => {
    runArtworkMotion()
    scheduleArtwork(9500)
  }, delay)
}

watch([canAnimateArt, () => route.path, () => theme.theme], ([enabled]) => {
  window.clearTimeout(artTimer)
  artAnimation?.cancel()
  if (enabled) scheduleArtwork(1900)
}, { immediate: true })

function clearPressEffects() {
  pressAnimations.forEach(animation => animation.cancel())
  pressAnimations.clear()
  pulses.value = []
}

watch([moving, isAdmin, () => theme.isPorcelain || theme.isCloud], ([enabled, admin, quiet]) => {
  if (!enabled || admin || quiet) clearPressEffects()
})
onBeforeUnmount(() => {
  window.clearTimeout(artTimer)
  artAnimation?.cancel()
  clearPressEffects()
  document.documentElement.removeAttribute('data-ambient-inactive')
  document.documentElement.removeAttribute('data-ambient-paused')
})
</script>

<style scoped>
.site-motion-scene {
  --scene-color: var(--portal-ember, #9f4738);
  --scene-light: #8b9581;
  --scene-rhythm: 1;
  position: fixed;
  z-index: 7;
  inset: 0;
  overflow: clip;
  pointer-events: none;
}

.site-motion-scene__rails {
  position: absolute;
  inset: 60px 0 10vh;
}

.site-motion-scene__rails--focused { --scene-rhythm: .67; }

.site-motion-scene__rail {
  position: absolute;
  inset: 0 auto 0 0;
  width: min(16vw, 190px);
  overflow: hidden;
  mask-image: linear-gradient(to right, #000 5%, transparent 95%);
}

.site-motion-scene__rail--right {
  inset: 0 0 0 auto;
  transform: scaleX(-1);
}

.site-motion-scene__rail i {
  position: absolute;
  inset: auto auto auto -22%;
  width: 115%;
  height: 3px;
  border-radius: 100%;
  background: linear-gradient(90deg, transparent, var(--scene-light) 36%, transparent);
  opacity: calc(.18 * var(--scene-rhythm));
}

.site-motion-scene__rail i:nth-of-type(1) { top: 25%; }
.site-motion-scene__rail i:nth-of-type(2) { top: 51%; }
.site-motion-scene__rail i:nth-of-type(3) { top: 79%; }

.site-motion-scene__ribbon {
  position: absolute;
  inset: 11% auto auto -14%;
  width: 117%;
  height: 35%;
  border-radius: 50%;
  background:
    radial-gradient(ellipse at 24% 31%, rgb(110 112 85 / 22%), transparent 60%),
    radial-gradient(ellipse at 30% 64%, rgb(142 132 93 / 24%), transparent 68%),
    radial-gradient(ellipse at 16% 83%, rgb(250 244 220 / 38%), transparent 66%);
  opacity: calc(.24 * var(--scene-rhythm));
}

.site-motion-scene__rail--right .site-motion-scene__ribbon {
  top: 49%;
}

.site-motion-scene__edge {
  position: absolute;
  inset: 14px 0 auto;
  height: 2px;
  background: linear-gradient(90deg, transparent 3%, var(--scene-light) 13%, transparent 37% 62%, var(--scene-color) 88%, transparent);
  opacity: calc(.14 * var(--scene-rhythm));
}

.site-motion-scene__pulse {
  position: absolute;
  top: var(--pulse-y);
  left: var(--pulse-x);
  width: var(--pulse-size, 40px);
  height: var(--pulse-size, 40px);
  border: 1px solid var(--scene-color);
  border-radius: 41% 56% 47% 51%;
  background: radial-gradient(circle, color-mix(in srgb, var(--scene-color) 20%, transparent), transparent 69%);
  transform: translate(-50%, -50%);
  animation: ink-point 560ms cubic-bezier(.18,.63,.25,1) both;
}

.site-motion-scene__pulse i {
  --spark-radius: 29px;
  position: absolute;
  inset: calc(50% - 2px) auto auto calc(50% - 2px);
  width: 4px;
  height: 4px;
  border-radius: 50% 38% 63% 50%;
  background: var(--scene-color);
  transform: rotate(var(--spark-angle)) translateX(11px);
  animation: scene-spark 560ms cubic-bezier(.2,.7,.3,1) both;
}

html[data-portal-theme='tech'] .site-motion-scene {
  --scene-color: #74e9d8;
  --scene-light: #67dacf;
}

html[data-portal-theme='tech'] .site-motion-scene__rail { mask-image: none; }

html[data-portal-theme='tech'] .site-motion-scene__ribbon {
  left: 0;
  width: min(100%, 76px);
  height: 36%;
  border-radius: 0;
  background:
    repeating-linear-gradient(transparent 0 14px, rgb(124 236 225 / 30%) 14px 15px, transparent 15px 25px),
    linear-gradient(90deg, rgb(82 226 211 / 19%), transparent 84%);
  mask-image: linear-gradient(transparent, #000 22% 72%, transparent);
}

html[data-portal-theme='tech'] .site-motion-scene__edge {
  height: 1px;
  background: linear-gradient(90deg, transparent 2%, var(--scene-color) 12%, transparent 31% 74%, var(--scene-color) 89%, transparent);
}

html[data-portal-theme='tech'] .site-motion-scene__rail i {
  left: clamp(4px, 1.3vw, 21px);
  width: 1px;
  height: 17%;
  background: linear-gradient(transparent, var(--scene-light), transparent);
  box-shadow: 0 0 8px rgb(100 232 218 / 50%);
}

html[data-portal-theme='tech'] .site-motion-scene__pulse {
  border-radius: 5px;
  background: none;
  animation-name: signal-point;
}

html[data-portal-theme='tech'] .site-motion-scene__pulse i {
  --spark-radius: 34px;
  width: 7px;
  height: 1px;
  border-radius: 0;
  box-shadow: 0 0 6px var(--scene-color);
}

@keyframes ink-point {
  0% { opacity: .6; scale: .45; }
  100% { opacity: 0; scale: 1.35; }
}
@keyframes signal-point {
  0% { opacity: .66; scale: .5; rotate: 4deg; }
  100% { opacity: 0; scale: 1.2; rotate: 0deg; }
}

@keyframes scene-spark {
  0% { opacity: 0; transform: rotate(var(--spark-angle)) translateX(8px) scale(.4); }
  27% { opacity: .85; }
  100% { opacity: 0; transform: rotate(var(--spark-angle)) translateX(var(--spark-radius)) scale(.6); }
}

@media (max-width: 767px) {
  .site-motion-scene__rails { inset-block: 56px 8vh; }
  .site-motion-scene__rail { width: 44px; }
  .site-motion-scene__rails--focused .site-motion-scene__rail { width: 22px; }
}

@media (prefers-reduced-motion: reduce) {
  .site-motion-scene { display: none; }
}
</style>
