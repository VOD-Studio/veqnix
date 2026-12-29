<template>
  <!-- 跨页悬浮迷你播放条（支持下滑/右滑收起为侧边小圆钮，暂停时可彻底隐藏，不遮挡页面操作） -->
  <Transition name="vx-mini-bar-tr">
    <div
      v-if="visible && player.currentTrack && effectiveMode === 'bar'"
      class="vx-mini-dock site-music-dock"
      :class="{ 'above-tabbar': aboveTabBar, 'is-tab-mini': aboveTabBar && tabCollapsed, 'is-dragging': barDrag.active }"
      :style="barDragStyle"
      role="region"
      aria-label="迷你播放器"
      @pointerdown="onBarPointerDown"
      @pointermove="onBarPointerMove"
      @pointerup="onBarPointerEnd"
      @pointercancel="onBarPointerEnd"
    >
      <VxGlass
        kind="thick"
        :radius="27"
        class="vx-mini-bar"
        @click="onBarClick"
      >
        <div class="vx-mini-inner">
          <div class="vx-mini-cov-wrap" :class="{ 'is-playing': player.playing }">
            <img
              v-if="player.currentTrack.cover"
              :src="imageVariant(player.currentTrack.cover, 's')"
              alt=""
              class="vx-mini-cov"
              referrerpolicy="no-referrer"
            />
            <div v-else class="vx-mini-cov vx-mini-ph"><VxGlassIcon name="music" :size="20" /></div>
          </div>

          <div class="vx-mini-copy">
            <strong class="vx-mini-title vx-ellipsis">{{ player.currentTrack.title }}</strong>
            <span class="vx-mini-sub vx-ellipsis">
              {{ player.currentTrack.artist || '云音乐' }}<template v-if="player.currentTime > 0"> · {{ formatTime(player.currentTime) }}</template>
            </span>
          </div>

          <div class="vx-mini-controls" @pointerdown.stop>
            <button
              type="button"
              class="vx-mini-hit vx-tap"
              :aria-label="player.playing ? '暂停' : '播放'"
              @click.stop="player.togglePlay()"
            >
              <span class="vx-mini-play-dot">
                <VxIcon :name="player.playing ? 'pause' : 'play'" :size="16" />
              </span>
            </button>
            <button
              type="button"
              class="vx-mini-hit is-subtle vx-tap"
              aria-label="下一首"
              @click.stop="player.next()"
            >
              <VxIcon name="skip-forward" :size="17" />
            </button>
            <button
              type="button"
              class="vx-mini-hit is-subtle is-dismiss vx-tap"
              :aria-label="player.playing ? '收起播放器' : '隐藏播放器'"
              :title="player.playing ? '收起到侧边' : '隐藏播放器'"
              @click.stop="onDismissAction"
            >
              <VxIcon :name="player.playing ? 'chevron-down' : 'x'" :size="17" />
            </button>
          </div>

          <span v-if="progressPct > 0" class="vx-mini-progress" aria-hidden="true">
            <span class="vx-mini-progress-fill" :style="{ width: `${progressPct}%` }"></span>
          </span>
        </div>
      </VxGlass>
    </div>
  </Transition>

  <!-- 收起态圆形专辑头像悬浮球（支持全屏自由拖动，外圈展示播放进度弧，轻点展开播放条） -->
  <Transition name="vx-mini-orb-tr">
    <div
      v-if="visible && effectiveMode === 'orb'"
      class="vx-mini-orb-wrap site-music-dock is-orb"
      :class="{ 'is-dragging': orbDrag.active, 'is-playing': player.playing }"
      :style="orbWrapStyle"
      @dragstart.prevent
      @pointerdown="onOrbPointerDown"
    >
      <button
        type="button"
        class="vx-mini-orb vx-tap"
        :class="{ 'is-playing': player.playing }"
        :aria-label="player.currentTrack ? `${player.currentTrack.title}，展开音乐播放器` : '打开云音乐'"
        @click="onOrbClick"
      >
        <svg class="vx-orb-ring" viewBox="0 0 54 54" aria-hidden="true">
          <circle class="vx-orb-ring-bg" cx="27" cy="27" r="24.5" />
          <circle
            v-if="ringVisible"
            class="vx-orb-ring-arc"
            cx="27"
            cy="27"
            r="24.5"
            :stroke-dasharray="RING_CIRC"
            :stroke-dashoffset="ringDashOffset"
          />
        </svg>
        <span class="vx-orb-disc" :class="{ 'is-playing': player.playing }">
          <img
            v-if="player.currentTrack?.cover"
            :src="imageVariant(player.currentTrack.cover, 's')"
            alt=""
            class="vx-orb-cov"
            draggable="false"
            referrerpolicy="no-referrer"
          />
          <span v-else class="vx-orb-vinyl" aria-hidden="true">
            <span class="vx-orb-vinyl-groove"></span>
            <span class="vx-orb-vinyl-core"></span>
          </span>
        </span>
      </button>
    </div>
  </Transition>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { imageVariant } from '@/utils/imageVariant'
import { useVeqnixPlayerStore } from '../store/veqnixPlayer'
import VxGlass from './VxGlass.vue'
import VxGlassIcon from './VxGlassIcon.vue'
import VxIcon from './VxIcon.vue'

const STORAGE_KEY = 'veqnix-mini-player:v1'
const ORB_SIZE = 52
const ORB_EDGE = 8
const RING_RADIUS = 24.5
const RING_CIRC = 2 * Math.PI * RING_RADIUS

const props = defineProps({
  suppressed: { type: Boolean, default: false },
  aboveTabBar: { type: Boolean, default: false },
  tabCollapsed: { type: Boolean, default: false }
})

const router = useRouter()
const player = useVeqnixPlayerStore()

function readSaved() {
  try {
    const raw = JSON.parse(localStorage.getItem(STORAGE_KEY) || 'null')
    if (raw && typeof raw === 'object') {
      const pos = raw.orbPos && typeof raw.orbPos.x === 'number' && typeof raw.orbPos.y === 'number'
        && Number.isFinite(raw.orbPos.x) && Number.isFinite(raw.orbPos.y)
        ? { x: raw.orbPos.x, y: raw.orbPos.y }
        : null
      return {
        pref: raw.pref === 'orb' ? 'orb' : 'bar',
        orbPos: pos
      }
    }
  } catch { /* ignore */ }
  return { pref: 'bar', orbPos: null }
}

const saved = readSaved()
// 'bar' | 'orb' | 'hidden'
const displayMode = ref(saved.pref)
const preferredMode = ref(saved.pref)
const orbPos = ref(saved.orbPos)
const orbExpanded = ref(false)

function persist() {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify({
      pref: preferredMode.value,
      orbPos: orbPos.value
    }))
  } catch { /* ignore */ }
}

// 存在当前曲目或站内启用公共歌单时可挂起；首次静默预载未主动播放时以圆形头像悬浮球呈现，避免一进页就遮挡底部内容
const visible = computed(() => !props.suppressed && Boolean(player.currentTrack || player.publicEnabled) && displayMode.value !== 'hidden')
const effectiveMode = computed(() => {
  if (!player.currentTrack) return 'orb'
  if (!player.userActivated && !orbExpanded.value) return 'orb'
  return displayMode.value
})

const progressPct = computed(() => {
  if (!player.duration || player.duration <= 0) return 0
  return Math.max(0, Math.min(100, (player.currentTime / player.duration) * 100))
})

const ringVisible = computed(() => progressPct.value > 0 || player.playing)
const ringDashOffset = computed(() => {
  const ratio = progressPct.value > 0
    ? Math.max(0.04, progressPct.value / 100)
    : (player.playing ? 0.06 : 0)
  return RING_CIRC * (1 - ratio)
})

// 当用户重新播放新歌或恢复播放时，若先前处于完全隐藏态，则平滑唤回（尊重用户偏好的条状/悬浮头像态）
watch(() => [player.currentTrack?.id, player.playing], ([id, playing], [prevId, prevPlaying] = []) => {
  if (!id) {
    return
  }
  if (displayMode.value === 'hidden' && (playing && !prevPlaying || (id !== prevId && playing))) {
    displayMode.value = preferredMode.value
  }
})

function collapseToOrb() {
  displayMode.value = 'orb'
  preferredMode.value = 'orb'
  persist()
}

function expandToBar() {
  orbExpanded.value = true
  displayMode.value = 'bar'
  preferredMode.value = 'bar'
  persist()
}

function hideCompletely() {
  displayMode.value = 'hidden'
}

function onDismissAction() {
  if (player.playing) collapseToOrb()
  else hideCompletely()
}

function formatTime(sec) {
  const s = Math.max(0, Math.floor(sec || 0))
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`
}

function openTarget() {
  if (player.currentTrack) router.push({ path: '/music', query: { player: '1' } })
  else router.push('/music')
}

// ---- 展开条滑动手势（右滑或下滑收起/隐藏） ----
const barDrag = reactive({
  active: false,
  pointerId: null,
  startX: 0,
  startY: 0,
  dx: 0,
  dy: 0,
  swiped: false
})

const barDragStyle = computed(() => {
  if (!barDrag.active) return undefined
  const tx = Math.max(-24, barDrag.dx)
  const ty = Math.max(-8, barDrag.dy)
  const dist = Math.max(Math.max(0, tx) / 140, Math.max(0, ty) / 80)
  return {
    transform: `translate3d(calc(-50% + ${tx}px), ${ty}px, 0)`,
    opacity: String(Math.max(0.35, 1 - dist * 0.55)),
    transition: 'none'
  }
})

function onBarPointerDown(e) {
  if (e.button !== 0 && e.pointerType === 'mouse') return
  barDrag.pointerId = e.pointerId
  barDrag.startX = e.clientX
  barDrag.startY = e.clientY
  barDrag.dx = 0
  barDrag.dy = 0
  barDrag.active = false
  barDrag.swiped = false
}

function onBarPointerMove(e) {
  if (barDrag.pointerId !== e.pointerId) return
  const dx = e.clientX - barDrag.startX
  const dy = e.clientY - barDrag.startY
  if (!barDrag.active && Math.hypot(dx, dy) > 10) {
    barDrag.active = true
    barDrag.swiped = true
    try { e.currentTarget.setPointerCapture(e.pointerId) } catch { /* ignore */ }
  }
  if (barDrag.active) {
    barDrag.dx = dx
    barDrag.dy = dy
  }
}

function onBarPointerEnd(e) {
  if (barDrag.pointerId !== e.pointerId) return
  const wasActive = barDrag.active
  const dx = barDrag.dx
  const dy = barDrag.dy
  barDrag.pointerId = null
  barDrag.active = false
  barDrag.dx = 0
  barDrag.dy = 0
  if (wasActive && (dx > 52 || dy > 32)) {
    onDismissAction()
  }
  if (wasActive) {
    window.setTimeout(() => { barDrag.swiped = false }, 80)
  }
}

function onBarClick() {
  if (barDrag.swiped) return
  openTarget()
}

// ---- 圆形专辑头像悬浮球全屏自由拖动（支持任意 X / Y 位置并记忆，挂 window 监听防止快速滑动脱手） ----
const orbDrag = reactive({
  active: false,
  pointerId: null,
  startX: 0,
  startY: 0,
  originX: 0,
  originY: 0,
  moved: false
})
let orbDragEl = null

function unbindOrbWindowListeners() {
  window.removeEventListener('pointermove', onOrbPointerMove)
  window.removeEventListener('pointerup', onOrbPointerEnd)
  window.removeEventListener('pointercancel', onOrbPointerEnd)
}

function getSafeInsets() {
  if (typeof window === 'undefined' || typeof getComputedStyle === 'undefined') {
    return { top: 0, bottom: 0 }
  }
  const root = getComputedStyle(document.documentElement)
  const top = parseFloat(root.getPropertyValue('--vx-safe-top')) || 0
  const bottom = parseFloat(root.getPropertyValue('--vx-safe-bottom')) || 0
  return { top, bottom }
}

function clampOrbPos(x, y) {
  const vw = typeof window !== 'undefined' ? window.innerWidth : 390
  const vh = typeof window !== 'undefined' ? window.innerHeight : 844
  const safe = getSafeInsets()
  const minX = ORB_EDGE
  const maxX = Math.max(minX, vw - ORB_SIZE - ORB_EDGE)
  const minY = Math.max(12, Math.round(safe.top) + 8)
  const maxY = Math.max(minY, vh - ORB_SIZE - Math.round(safe.bottom) - 12)
  return {
    x: Math.round(Math.max(minX, Math.min(maxX, x))),
    y: Math.round(Math.max(minY, Math.min(maxY, y)))
  }
}

const orbWrapStyle = computed(() => {
  if (!orbPos.value) return undefined
  const pos = clampOrbPos(orbPos.value.x, orbPos.value.y)
  return {
    left: `${pos.x}px`,
    top: `${pos.y}px`,
    right: 'auto',
    bottom: 'auto',
    transition: orbDrag.active ? 'none' : undefined
  }
})

function onOrbPointerDown(e) {
  if (e.pointerType === 'mouse' && e.button !== 0) return
  const rect = e.currentTarget.getBoundingClientRect()
  orbDragEl = e.currentTarget
  if (e.pointerType === 'mouse') e.preventDefault()
  orbDrag.pointerId = e.pointerId
  orbDrag.startX = e.clientX
  orbDrag.startY = e.clientY
  orbDrag.originX = rect.left
  orbDrag.originY = rect.top
  orbDrag.active = false
  orbDrag.moved = false
  unbindOrbWindowListeners()
  window.addEventListener('pointermove', onOrbPointerMove, { passive: false })
  window.addEventListener('pointerup', onOrbPointerEnd)
  window.addEventListener('pointercancel', onOrbPointerEnd)
}

function onOrbPointerMove(e) {
  if (orbDrag.pointerId !== e.pointerId) return
  const dx = e.clientX - orbDrag.startX
  const dy = e.clientY - orbDrag.startY
  if (!orbDrag.active && Math.hypot(dx, dy) > 6) {
    orbDrag.active = true
    orbDrag.moved = true
    try { orbDragEl?.setPointerCapture(e.pointerId) } catch { /* ignore */ }
  }
  if (orbDrag.active) {
    e.preventDefault()
    orbPos.value = clampOrbPos(orbDrag.originX + dx, orbDrag.originY + dy)
  }
}

function onOrbPointerEnd(e) {
  if (orbDrag.pointerId !== e.pointerId) return
  const wasActive = orbDrag.active
  const pid = orbDrag.pointerId
  const el = orbDragEl
  orbDrag.pointerId = null
  orbDrag.active = false
  orbDragEl = null
  unbindOrbWindowListeners()
  try { el?.releasePointerCapture(pid) } catch { /* ignore */ }
  if (wasActive) {
    persist()
    window.setTimeout(() => { orbDrag.moved = false }, 120)
  }
}

function onOrbClick() {
  if (orbDrag.moved) return
  if (!player.currentTrack) {
    openTarget()
    return
  }
  expandToBar()
}

function onWindowResize() {
  if (!orbPos.value) return
  orbPos.value = clampOrbPos(orbPos.value.x, orbPos.value.y)
}

onMounted(() => {
  window.addEventListener('resize', onWindowResize, { passive: true })
})

onBeforeUnmount(() => {
  unbindOrbWindowListeners()
  window.removeEventListener('resize', onWindowResize)
})
</script>

<style scoped>
.vx-mini-dock {
  position: fixed;
  left: 50%;
  bottom: calc(16px + var(--vx-safe-bottom, env(safe-area-inset-bottom, 0px)));
  transform: translate3d(-50%, 0, 0);
  z-index: 38;
  width: min(354px, calc(100vw - 24px));
  pointer-events: none;
  touch-action: none;
  transition: bottom .32s var(--vx-ease-morph, cubic-bezier(.3, 1.25, .4, 1)), transform .28s var(--vx-ease-morph, cubic-bezier(.3, 1.25, .4, 1)), opacity .2s ease;
}

.vx-mini-dock.above-tabbar {
  bottom: calc(92px + var(--vx-safe-bottom, env(safe-area-inset-bottom, 0px)));
}

.vx-mini-dock.above-tabbar.is-tab-mini {
  bottom: calc(78px + var(--vx-safe-bottom, env(safe-area-inset-bottom, 0px)));
}

.vx-mini-bar {
  width: 100%;
  min-height: 54px;
  pointer-events: auto;
  cursor: pointer;
}

.vx-mini-inner {
  position: relative;
  width: 100%;
  min-height: 54px;
  padding: 5px 6px 5px 8px;
  display: flex;
  align-items: center;
  gap: 9px;
  overflow: hidden;
  border-radius: 27px;
}

.vx-mini-cov-wrap {
  position: relative;
  width: 40px;
  height: 40px;
  border-radius: 14px;
  flex: none;
  overflow: hidden;
  box-shadow: 0 4px 12px rgba(var(--sh, 54, 57, 62), .16);
}

.vx-mini-cov {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-mini-ph {
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--own);
}

.vx-mini-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 1px;
}

.vx-mini-title {
  font-size: 15px;
  line-height: 20px;
  font-weight: 600;
  color: var(--ink);
}

.vx-mini-sub {
  font-size: 12px;
  line-height: 16px;
  color: var(--sub);
  font-variant-numeric: tabular-nums;
}

.vx-mini-controls {
  display: flex;
  align-items: center;
  gap: 0;
  flex: none;
}

.vx-mini-hit {
  width: 44px;
  height: 44px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--ink);
  flex: none;
  border-radius: 22px;
}

.vx-mini-hit.is-subtle {
  width: 40px;
  min-height: 44px;
}

.vx-mini-dock *,
.vx-mini-orb-wrap * {
  box-sizing: border-box;
}

.vx-mini-dock button,
.vx-mini-orb-wrap button {
  margin: 0;
  padding: 0;
  border: 0;
  background: transparent;
  cursor: pointer;
  font-family: var(--vx-font, inherit);
  -webkit-tap-highlight-color: transparent;
}

.vx-mini-hit.is-dismiss {
  color: var(--sub);
}

.vx-mini-play-dot {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  background: var(--solid);
  color: var(--solidT);
  display: inline-flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 4px 12px rgba(var(--sh, 54, 57, 62), .18);
}

.vx-mini-progress {
  position: absolute;
  left: 18px;
  right: 18px;
  bottom: 0;
  height: 2px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--ink) 8%, transparent);
  pointer-events: none;
  overflow: hidden;
}

.vx-mini-progress-fill {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: var(--solid);
  transition: width .25s linear;
}

/* 圆形专辑头像悬浮球（全屏可拖动 + 外圈播放进度弧） */
.vx-mini-orb-wrap {
  position: fixed;
  right: 12px;
  bottom: calc(106px + var(--vx-safe-bottom, env(safe-area-inset-bottom, 0px)));
  z-index: 38;
  width: 52px;
  height: 52px;
  touch-action: none;
  user-select: none;
  -webkit-user-select: none;
  transition: transform .24s var(--vx-ease-morph, cubic-bezier(.3, 1.25, .4, 1)), opacity .2s ease;
}

.vx-mini-orb-wrap.is-dragging {
  z-index: 46;
}

.vx-mini-orb {
  position: relative;
  width: 52px;
  height: 52px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--card, #ffffff);
  box-shadow:
    0 10px 26px rgba(var(--sh, 54, 57, 62), .24),
    0 2px 8px rgba(var(--sh, 54, 57, 62), .12),
    inset 0 0 0 1px color-mix(in srgb, var(--ink) 8%, transparent);
  transition: transform .22s var(--vx-ease-morph, cubic-bezier(.3, 1.25, .4, 1)), box-shadow .22s ease;
}

.vx-mini-orb-wrap.is-dragging .vx-mini-orb {
  transform: scale(1.08);
  box-shadow:
    0 16px 34px rgba(var(--sh, 54, 57, 62), .34),
    0 4px 12px rgba(var(--sh, 54, 57, 62), .18),
    inset 0 0 0 1px color-mix(in srgb, var(--solid) 32%, transparent);
}

.vx-mini-orb.is-playing {
  box-shadow:
    0 10px 28px color-mix(in srgb, var(--solid) 34%, rgba(var(--sh, 54, 57, 62), .22)),
    0 2px 8px rgba(var(--sh, 54, 57, 62), .14);
}

.vx-orb-ring {
  position: absolute;
  inset: 0;
  width: 100%;
  height: 100%;
  transform: rotate(-90deg);
  pointer-events: none;
}

.vx-orb-ring-bg {
  fill: none;
  stroke: color-mix(in srgb, var(--ink) 10%, transparent);
  stroke-width: 2.5;
}

.vx-orb-ring-arc {
  fill: none;
  stroke: var(--solid);
  stroke-width: 2.8;
  stroke-linecap: round;
  transition: stroke-dashoffset .28s linear;
}

.vx-orb-disc {
  position: relative;
  width: 44px;
  height: 44px;
  border-radius: 50%;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  background: radial-gradient(circle at 32% 28%, color-mix(in srgb, var(--seed) 26%, #2a2438), #14121b 74%);
  animation: vx-disc-spin 16s linear infinite;
  animation-play-state: paused;
}

.vx-orb-disc.is-playing {
  animation-play-state: running;
}

.vx-orb-cov {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
  pointer-events: none;
  -webkit-user-drag: none;
}

.vx-orb-vinyl {
  position: relative;
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background:
    radial-gradient(circle at 30% 24%, rgba(255, 255, 255, .24) 0%, transparent 40%),
    repeating-radial-gradient(circle at 50% 50%, rgba(255, 255, 255, .07) 0 1.5px, transparent 1.5px 4px),
    radial-gradient(circle at 50% 50%, color-mix(in srgb, var(--seed) 32%, #241f31), #121018 76%);
}

.vx-orb-vinyl-groove {
  position: absolute;
  inset: 6px;
  border-radius: 50%;
  border: 1px solid rgba(255, 255, 255, .14);
}

.vx-orb-vinyl-core {
  width: 14px;
  height: 14px;
  border-radius: 50%;
  background: linear-gradient(145deg, var(--a1, #9b87f5), var(--solid, #6d5ce7));
  box-shadow: inset 0 0 0 3px rgba(255, 255, 255, .86), 0 1px 4px rgba(0, 0, 0, .35);
}

@keyframes vx-disc-spin {
  from { transform: rotate(0deg); }
  to { transform: rotate(360deg); }
}

/* 显隐动效 */
.vx-mini-bar-tr-enter-active,
.vx-mini-bar-tr-leave-active {
  transition: transform .32s var(--vx-ease-morph, cubic-bezier(.3, 1.25, .4, 1)), opacity .22s ease;
}
.vx-mini-bar-tr-enter-from,
.vx-mini-bar-tr-leave-to {
  opacity: 0;
  transform: translate3d(-50%, 18px, 0) scale(.94);
}

.vx-mini-orb-tr-enter-active,
.vx-mini-orb-tr-leave-active {
  transition: transform .3s var(--vx-ease-pop, cubic-bezier(.3, 1.5, .5, 1)), opacity .2s ease;
}
.vx-mini-orb-tr-enter-from,
.vx-mini-orb-tr-leave-to {
  opacity: 0;
  transform: scale(.72);
}

:global(html:is([data-ambient-paused], [data-ambient-inactive])) .vx-orb-disc {
  animation-play-state: paused !important;
}

@media (prefers-reduced-motion: reduce) {
  .vx-orb-disc { animation: none !important; }
  .vx-mini-dock,
  .vx-mini-orb-wrap,
  .vx-mini-orb,
  .vx-mini-bar-tr-enter-active,
  .vx-mini-bar-tr-leave-active,
  .vx-mini-orb-tr-enter-active,
  .vx-mini-orb-tr-leave-active {
    transition: none !important;
  }
}
</style>
