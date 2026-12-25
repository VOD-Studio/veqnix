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

  <!-- 收起态侧边悬浮液态玻璃小唱片（支持上下拖动调整位置，轻点恢复，暂停时右滑隐藏） -->
  <Transition name="vx-mini-orb-tr">
    <div
      v-if="visible && effectiveMode === 'orb'"
      class="vx-mini-orb-wrap site-music-dock is-orb"
      :class="{ 'is-dragging': orbDrag.active }"
      :style="orbWrapStyle"
      @pointerdown="onOrbPointerDown"
      @pointermove="onOrbPointerMove"
      @pointerup="onOrbPointerEnd"
      @pointercancel="onOrbPointerEnd"
    >
      <VxGlass
        tag="button"
        type="button"
        kind="thick"
        :radius="23"
        class="vx-mini-orb vx-tap"
        :aria-label="player.currentTrack ? `${player.currentTrack.title}，展开音乐播放器` : '打开云音乐'"
        @click="onOrbClick"
      >
        <span class="vx-orb-inner" :class="{ 'is-playing': player.playing }">
          <img
            v-if="player.currentTrack?.cover"
            :src="imageVariant(player.currentTrack.cover, 's')"
            alt=""
            class="vx-orb-cov"
            referrerpolicy="no-referrer"
          />
          <VxIcon v-else name="music" :size="18" />
          <span v-if="player.playing" class="vx-orb-bars" aria-hidden="true">
            <i></i><i></i><i></i>
          </span>
        </span>
      </VxGlass>
    </div>
  </Transition>
</template>

<script setup>
import { computed, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { imageVariant } from '@/utils/imageVariant'
import { useVeqnixPlayerStore } from '../store/veqnixPlayer'
import VxGlass from './VxGlass.vue'
import VxGlassIcon from './VxGlassIcon.vue'
import VxIcon from './VxIcon.vue'

const STORAGE_KEY = 'veqnix-mini-player:v1'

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
      return {
        pref: raw.pref === 'orb' ? 'orb' : 'bar',
        orbY: typeof raw.orbY === 'number' && Number.isFinite(raw.orbY) ? raw.orbY : null
      }
    }
  } catch { /* ignore */ }
  return { pref: 'bar', orbY: null }
}

const saved = readSaved()
// 'bar' | 'orb' | 'hidden'
const displayMode = ref(saved.pref)
const preferredMode = ref(saved.pref)
const orbTop = ref(saved.orbY)

function persist() {
  try {
    localStorage.setItem(STORAGE_KEY, JSON.stringify({
      pref: preferredMode.value,
      orbY: orbTop.value
    }))
  } catch { /* ignore */ }
}

// 存在当前曲目或站内启用公共歌单时可挂起；无曲目时自动收为右侧小唱片不挡底部操作
const visible = computed(() => !props.suppressed && Boolean(player.currentTrack || player.publicEnabled) && displayMode.value !== 'hidden')
const effectiveMode = computed(() => (player.currentTrack ? displayMode.value : 'orb'))

const progressPct = computed(() => {
  if (!player.duration || player.duration <= 0) return 0
  return Math.max(0, Math.min(100, (player.currentTime / player.duration) * 100))
})

// 当用户重新播放新歌或恢复播放时，若先前处于完全隐藏态，则平滑唤回（尊重用户偏好的条状/侧边态）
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

// ---- 侧边小圆钮拖动（沿右侧上下拖动避免挡住按钮；暂停态右滑彻底隐藏） ----
const orbDrag = reactive({
  active: false,
  pointerId: null,
  startX: 0,
  startY: 0,
  originTop: 0,
  dx: 0,
  moved: false
})

function clampOrbTop(y) {
  const vh = typeof window !== 'undefined' ? window.innerHeight : 844
  const minY = 96
  const maxY = Math.max(minY + 40, vh - (props.aboveTabBar ? 156 : 88))
  return Math.round(Math.max(minY, Math.min(maxY, y)))
}

const orbWrapStyle = computed(() => {
  const style = {}
  if (orbTop.value != null) {
    style.top = `${clampOrbTop(orbTop.value)}px`
    style.bottom = 'auto'
  }
  if (orbDrag.active && orbDrag.dx > 0) {
    style.transform = `translate3d(${Math.min(48, orbDrag.dx)}px, 0, 0)`
    style.transition = 'none'
  }
  return style
})

function onOrbPointerDown(e) {
  if (e.button !== 0 && e.pointerType === 'mouse') return
  const rect = e.currentTarget.getBoundingClientRect()
  orbDrag.pointerId = e.pointerId
  orbDrag.startX = e.clientX
  orbDrag.startY = e.clientY
  orbDrag.originTop = rect.top
  orbDrag.dx = 0
  orbDrag.active = false
  orbDrag.moved = false
}

function onOrbPointerMove(e) {
  if (orbDrag.pointerId !== e.pointerId) return
  const dx = e.clientX - orbDrag.startX
  const dy = e.clientY - orbDrag.startY
  if (!orbDrag.active && Math.hypot(dx, dy) > 8) {
    orbDrag.active = true
    orbDrag.moved = true
    try { e.currentTarget.setPointerCapture(e.pointerId) } catch { /* ignore */ }
  }
  if (orbDrag.active) {
    if (Math.abs(dy) >= Math.abs(dx) * 0.7) {
      orbTop.value = clampOrbTop(orbDrag.originTop + dy)
      orbDrag.dx = 0
    } else if (dx > 0) {
      orbDrag.dx = dx
    }
  }
}

function onOrbPointerEnd(e) {
  if (orbDrag.pointerId !== e.pointerId) return
  const wasActive = orbDrag.active
  const dx = orbDrag.dx
  orbDrag.pointerId = null
  orbDrag.active = false
  orbDrag.dx = 0
  if (wasActive) {
    if (dx > 34 && !player.playing) {
      hideCompletely()
    } else {
      persist()
    }
    window.setTimeout(() => { orbDrag.moved = false }, 80)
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

/* 侧边收起态小唱片 */
.vx-mini-orb-wrap {
  position: fixed;
  right: 12px;
  bottom: calc(106px + var(--vx-safe-bottom, env(safe-area-inset-bottom, 0px)));
  z-index: 38;
  touch-action: none;
  transition: transform .28s var(--vx-ease-morph, cubic-bezier(.3, 1.25, .4, 1)), opacity .2s ease;
}

.vx-mini-orb {
  width: 46px;
  height: 46px;
  color: var(--on);
}

.vx-orb-inner {
  position: relative;
  width: 34px;
  height: 34px;
  border-radius: 50%;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--own);
}

.vx-orb-cov {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-orb-inner.is-playing .vx-orb-cov {
  filter: brightness(.78);
}

.vx-orb-bars {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 2.5px;
}

.vx-orb-bars i {
  width: 2.5px;
  height: 11px;
  border-radius: 2px;
  background: #fff;
  box-shadow: 0 1px 3px rgba(0, 0, 0, .35);
  animation: vx-eq .9s ease-in-out infinite alternate;
}

.vx-orb-bars i:nth-child(2) {
  height: 15px;
  animation-delay: -.35s;
}

.vx-orb-bars i:nth-child(3) {
  height: 8px;
  animation-delay: -.65s;
}

@keyframes vx-eq {
  from { transform: scaleY(.38); }
  to { transform: scaleY(1); }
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
  transform: translate3d(20px, 0, 0) scale(.75);
}

:global(html:is([data-ambient-paused], [data-ambient-inactive])) .vx-orb-bars i {
  animation: none;
}

@media (prefers-reduced-motion: reduce) {
  .vx-orb-bars i { animation: none; }
  .vx-mini-dock,
  .vx-mini-orb-wrap,
  .vx-mini-bar-tr-enter-active,
  .vx-mini-bar-tr-leave-active,
  .vx-mini-orb-tr-enter-active,
  .vx-mini-orb-tr-leave-active {
    transition: none !important;
  }
}
</style>
