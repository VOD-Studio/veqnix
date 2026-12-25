<template>
  <div class="vx-page is-inner vx-theme-page">
    <VxTopBar title="外观设置" back-label="返回我的" :edge-fade="edgeFade" @back="goBack('/me')" />

    <!-- 实时外观小预览（1:1 复刻 AppTheme.html） -->
    <div class="vx-theme-preview">
      <div class="vx-preview-in">
        <VxAvatar :name="auth.displayName || '友'" :src="auth.userInfo?.avatar || ''" :size="30" />
        <div class="vx-preview-bubble is-other">今晚在群里聊吗？</div>
      </div>
      <div class="vx-preview-out">
        <div class="vx-preview-bubble is-own">好，九点见</div>
      </div>
      <div class="vx-preview-bottom">
        <div class="vx-preview-icons">
          <VxGlassIcon name="chat" :size="40" />
          <VxGlassIcon name="music" :size="40" />
          <VxGlassIcon name="game" :size="40" />
        </div>
        <div class="vx-preview-btns">
          <span class="vx-btn-soft sm">加入</span>
          <span class="vx-btn-solid sm">发送</span>
        </div>
      </div>
    </div>

    <!-- 六个主题色预设 -->
    <section class="vx-theme-sec">
      <h2 class="vx-section">主题色</h2>
      <div class="vx-presets">
        <button
          v-for="p in VEQNIX_PRESETS"
          :key="p.seed"
          type="button"
          class="vx-preset-btn"
          :aria-pressed="String(isPresetActive(p.seed))"
          @click="pickPreset(p.seed)"
        >
          <span class="vx-preset-slot">
            <span
              class="vx-preset-dot mv"
              :class="{ 'is-active': isPresetActive(p.seed) }"
              :style="{ background: `linear-gradient(145deg, ${p.grad[0]}, ${p.grad[1]})` }"
            >
              <VxIcon
                v-if="isPresetActive(p.seed)"
                name="check"
                :size="20"
                :style="{ color: p.checkColor }"
              />
            </span>
          </span>
          <span class="vx-caption">{{ p.name }}</span>
        </button>
      </div>
    </section>

    <!-- 自己选一个颜色（2D 取色盘 + 十六进制输入 + 对比度护栏提示） -->
    <section class="vx-theme-sec">
      <h2 class="vx-section">自己选一个颜色</h2>
      <div
        ref="padRef"
        class="vx-color-pad"
        tabindex="0"
        role="slider"
        aria-label="自定义颜色：左右换颜色，上下换深浅"
        aria-valuemin="0"
        aria-valuemax="360"
        :aria-valuenow="Math.round(padHue)"
        @pointerdown="onPadDown"
        @pointermove="onPadMove"
        @pointerup="onPadUp"
        @pointercancel="onPadUp"
        @keydown="onPadKey"
      >
        <span class="vx-pad-thumb" aria-hidden="true" :style="thumbPos">
          <span class="vx-pad-dot" :style="{ background: vxTheme.seed }"></span>
        </span>
      </div>

      <div class="vx-hex-card">
        <input
          v-model="hexInput"
          type="text"
          maxlength="7"
          placeholder="#1E6FE8"
          aria-label="颜色值"
          @input="onHexInput"
          @blur="syncHexInput"
        />
        <span class="vx-caption vx-hex-hint">{{ guardrailText }}</span>
      </div>
    </section>

    <!-- 明暗：跟随系统 / 浅色 / 深色（严格复刻三张实时预览卡片） -->
    <section class="vx-theme-sec">
      <h2 class="vx-section">明暗</h2>
      <div class="vx-modes">
        <button
          v-for="m in modes"
          :key="m.value"
          type="button"
          class="vx-mode-btn"
          :aria-pressed="String(vxTheme.mode === m.value)"
          @click="vxTheme.setMode(m.value)"
        >
          <span class="vx-mode-card">
            <span class="vx-mode-canvas" :style="m.value === 'dark' ? darkPreviewStyle : lightPreviewStyle">
              <span class="vx-mc-bar" :style="{ background: m.value === 'dark' ? dTok.ink : lTok.ink }"></span>
              <span class="vx-mc-in" :style="{ background: m.value === 'dark' ? dTok.card : lTok.card }"></span>
              <span class="vx-mc-out" :style="{ background: m.value === 'dark' ? dTok.own : lTok.own }"></span>
              <span class="vx-mc-dock" :style="{ background: m.value === 'dark' ? dTok.card : lTok.card }">
                <span class="vx-mc-pill" :style="{ background: m.value === 'dark' ? dTok.seed : lTok.seed }"></span>
              </span>
            </span>
            <span v-if="m.value === 'system'" class="vx-mode-half">
              <span class="vx-mode-canvas vx-mode-canvas-shift" :style="darkPreviewStyle">
                <span class="vx-mc-bar" :style="{ background: dTok.ink }"></span>
                <span class="vx-mc-in" :style="{ background: dTok.card }"></span>
                <span class="vx-mc-out" :style="{ background: dTok.own }"></span>
                <span class="vx-mc-dock" :style="{ background: dTok.card }">
                  <span class="vx-mc-pill" :style="{ background: dTok.seed }"></span>
                </span>
              </span>
            </span>
          </span>
          <span class="vx-mode-label" :class="{ 'is-active': vxTheme.mode === m.value }">{{ m.label }}</span>
        </button>
      </div>
    </section>

    <!-- 减少透明度与背景动效开关（ANDROID.md §2） -->
    <section class="vx-theme-sec">
      <div class="vx-group-card">
        <div class="vx-solid-row">
          <div>
            <div class="vx-row-title">减少透明效果</div>
            <div class="vx-caption">把悬浮玻璃换成实色，低配机型更省电</div>
          </div>
          <VxSwitch
            :model-value="vxTheme.solidGlass"
            label="减少透明效果"
            @update:model-value="vxTheme.setSolidGlass"
          />
        </div>
        <div class="vx-solid-row is-sep">
          <div>
            <div class="vx-row-title">暂停背景动效</div>
            <div class="vx-caption">关闭顶部晕染慢漂移，画面保持静止</div>
          </div>
          <VxSwitch
            :model-value="vxTheme.ambientPaused"
            label="暂停背景动效"
            @update:model-value="vxTheme.setAmbientPaused"
          />
        </div>
      </div>
    </section>
  </div>
</template>

<script setup>
import { computed, inject, onBeforeUnmount, ref, watch } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { useVeqnixThemeStore } from '../store/veqnixTheme'
import { hexToHsl, hslToHex, VEQNIX_PRESETS } from '../design/theme'
import VxTopBar from '../components/VxTopBar.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxSwitch from '../components/VxSwitch.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const goBack = inject('vx-go-back', () => {})
const auth = useAuthStore()
const vxTheme = useVeqnixThemeStore()

const padRef = ref(null)
const hexInput = ref(vxTheme.seed)
let dragging = false
let cachedRect = null
let dragRaf = 0
let pendingColor = ''

watch(() => vxTheme.seed, (v) => {
  if (!dragging) hexInput.value = v
})

const lTok = computed(() => vxTheme.lightTokens)
const dTok = computed(() => vxTheme.darkTokens)
const lightPreviewStyle = computed(() => ({ background: lTok.value.bg }))
const darkPreviewStyle = computed(() => ({ background: dTok.value.bg }))

const guardrailText = computed(() => vxTheme.tokens.adj || '浅色和深色都会跟着它算出来')

const hslNow = computed(() => hexToHsl(vxTheme.seed))
const padHue = computed(() => hslNow.value[0])
const thumbPos = computed(() => {
  const [h, , l] = hslNow.value
  const x = Math.max(0, Math.min(100, (h / 359) * 100))
  const y = Math.max(0, Math.min(100, ((0.94 - l) / 0.82) * 100))
  return { left: `${x}%`, top: `${y}%` }
})

const modes = [
  { value: 'system', label: '跟随系统' },
  { value: 'light', label: '浅色' },
  { value: 'dark', label: '深色' }
]

function isPresetActive(s) {
  return s.toUpperCase() === vxTheme.seed.toUpperCase()
}

function pickPreset(s) {
  vxTheme.setSeed(s, true)
  hexInput.value = s
}

function colorAtEvent(e) {
  const rect = cachedRect || padRef.value.getBoundingClientRect()
  const x = Math.min(1, Math.max(0, (e.clientX - rect.left) / rect.width))
  const y = Math.min(1, Math.max(0, (e.clientY - rect.top) / rect.height))
  return hslToHex(x * 359, 0.86, 0.94 - y * 0.82)
}

function flushDragColor() {
  dragRaf = 0
  if (!pendingColor) return
  const c = pendingColor
  pendingColor = ''
  hexInput.value = c
  vxTheme.previewSeed(c)
}

function onPadDown(e) {
  dragging = true
  cachedRect = padRef.value?.getBoundingClientRect() || null
  vxTheme.setWashPaused(true)
  try { e.currentTarget.setPointerCapture(e.pointerId) } catch { /* ignore */ }
  const c = colorAtEvent(e)
  hexInput.value = c
  vxTheme.previewSeed(c)
}

function onPadMove(e) {
  if (!dragging) return
  pendingColor = colorAtEvent(e)
  if (!dragRaf) dragRaf = window.requestAnimationFrame(flushDragColor)
}

function onPadUp() {
  if (!dragging) return
  dragging = false
  cachedRect = null
  if (dragRaf) {
    window.cancelAnimationFrame(dragRaf)
    flushDragColor()
  }
  vxTheme.setWashPaused(false)
  vxTheme.setSeed(vxTheme.seed, true)
}

onBeforeUnmount(() => {
  if (dragRaf) window.cancelAnimationFrame(dragRaf)
  vxTheme.setWashPaused(false)
})

function onPadKey(e) {
  const map = { ArrowLeft: [-6, 0], ArrowRight: [6, 0], ArrowUp: [0, 0.04], ArrowDown: [0, -0.04] }
  const d = map[e.key]
  if (!d) return
  e.preventDefault()
  const [h, s, l] = hexToHsl(vxTheme.seed)
  const next = hslToHex((h + d[0] + 360) % 360, Math.max(s, 0.5), Math.min(0.94, Math.max(0.12, l + d[1])))
  hexInput.value = next
  vxTheme.setSeed(next, true)
}

function onHexInput() {
  const raw = hexInput.value.trim()
  const norm = raw.startsWith('#') ? raw : `#${raw}`
  if (/^#[0-9a-f]{6}$/i.test(norm)) {
    vxTheme.setSeed(norm.toUpperCase(), true)
  }
}

function syncHexInput() {
  hexInput.value = vxTheme.seed
}
</script>

<style scoped>
.vx-theme-preview {
  position: relative;
  height: 174px;
  border-radius: 28px;
  background: var(--card);
  box-shadow: var(--vx-sh-card);
  padding: 16px;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
}

.vx-preview-in {
  display: flex;
  align-items: flex-end;
  gap: 8px;
}

.vx-preview-out {
  display: flex;
  justify-content: flex-end;
}

.vx-preview-bubble {
  border-radius: 20px;
  padding: 8px 15px;
  font-size: 16px;
  line-height: 22px;
}

.vx-preview-bubble.is-other {
  background: var(--fill);
  color: var(--ink);
}

.vx-preview-bubble.is-own {
  background: var(--own);
  color: var(--ink);
}

.vx-preview-bottom {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.vx-preview-icons {
  display: flex;
  align-items: center;
  gap: 14px;
}

.vx-preview-btns {
  display: flex;
  gap: 8px;
}

.vx-theme-sec {
  margin-top: 24px;
}

.vx-theme-sec > h2 {
  margin: 0 0 12px;
}

.vx-presets {
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 4px;
}

.vx-preset-btn {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
}

.vx-preset-slot {
  width: 48px;
  height: 48px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-preset-dot {
  width: 36px;
  height: 36px;
  border-radius: 50%;
  display: flex;
  align-items: center;
  justify-content: center;
  transition: width .3s var(--vx-ease-switch), height .3s var(--vx-ease-switch);
}

.vx-preset-dot.is-active {
  width: 48px;
  height: 48px;
}

.vx-color-pad {
  position: relative;
  width: 100%;
  height: 104px;
  border-radius: 22px;
  background:
    linear-gradient(rgba(255, 255, 255, .72), rgba(255, 255, 255, 0) 50%, rgba(0, 0, 0, 0) 50%, rgba(0, 0, 0, .62)),
    linear-gradient(90deg, #F42525, #F48C25, #F4F425, #8CF425, #25F425, #25F48C, #25F4F4, #258CF4, #2525F4, #8C25F4, #F425F4, #F4258C, #F42525);
  touch-action: none;
  cursor: crosshair;
}

.vx-pad-thumb {
  position: absolute;
  width: 34px;
  height: 34px;
  margin: -17px 0 0 -17px;
  border-radius: 50%;
  background: #FFFFFF;
  box-shadow: 0 3px 10px rgba(0, 0, 0, .3);
  display: flex;
  align-items: center;
  justify-content: center;
  pointer-events: none;
}

.vx-pad-dot {
  width: 24px;
  height: 24px;
  border-radius: 50%;
}

.vx-hex-card {
  margin-top: 10px;
  height: 48px;
  padding: 0 16px;
  border-radius: 18px;
  background: var(--card);
  box-shadow: var(--vx-sh-card);
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-hex-card input {
  width: 88px;
  height: 44px;
  border: 0;
  outline: 0;
  background: transparent;
  font-size: 16px;
  font-weight: 500;
  font-family: var(--vx-mono);
  color: var(--ink);
}

.vx-hex-hint {
  flex: 1;
  min-width: 0;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-modes {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 12px;
}

.vx-mode-btn {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
}

.vx-mode-card {
  position: relative;
  display: block;
  width: 100%;
  max-width: 112px;
  height: 82px;
  border-radius: 20px;
  overflow: hidden;
  box-shadow: 0 8px 20px rgba(var(--sh), .1);
}

.vx-mode-canvas {
  position: absolute;
  inset: 0;
  display: block;
}

.vx-mode-half {
  position: absolute;
  left: 50%;
  top: 0;
  width: 50%;
  height: 100%;
  overflow: hidden;
}

.vx-mode-canvas-shift {
  left: -100%;
  width: 200%;
}

.vx-mc-bar {
  position: absolute;
  left: 10px;
  top: 10px;
  width: 34px;
  height: 7px;
  border-radius: 4px;
}

.vx-mc-in {
  position: absolute;
  left: 10px;
  top: 24px;
  width: 52px;
  height: 13px;
  border-radius: 7px;
}

.vx-mc-out {
  position: absolute;
  right: 10px;
  top: 42px;
  width: 44px;
  height: 13px;
  border-radius: 7px;
}

.vx-mc-dock {
  position: absolute;
  left: 10px;
  right: 10px;
  bottom: 8px;
  height: 15px;
  border-radius: 8px;
}

.vx-mc-pill {
  position: absolute;
  left: 3px;
  top: 3px;
  width: 20px;
  height: 9px;
  border-radius: 5px;
}

.vx-mode-label {
  height: 28px;
  padding: 0 12px;
  border-radius: 14px;
  font-size: 13px;
  line-height: 28px;
  font-weight: 600;
  color: var(--sub);
  transition: background .2s ease, color .2s ease;
}

.vx-mode-label.is-active {
  background: var(--btn);
  color: var(--btnT);
}

.vx-solid-row {
  padding: 16px 18px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.vx-solid-row.is-sep {
  border-top: 1px solid color-mix(in srgb, var(--ink) 7%, transparent);
}
</style>
