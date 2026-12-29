<template>
  <div class="vx-page is-inner vx-theme-page">
    <VxTopBar title="外观设置" back-label="返回我的" :edge-fade="edgeFade" @back="goBack('/me')" />

    <div class="vx-theme-preview">
      <div class="vx-preview-in">
        <VxAvatar name="友" :size="34" />
        <div class="vx-preview-bubble is-other">明天一起去看海吗？</div>
      </div>
      <div class="vx-preview-out">
        <div class="vx-preview-bubble is-own">好，早上八点见！</div>
        <VxAvatar :name="auth.displayName || '我'" :src="auth.userInfo?.avatar || ''" :size="34" />
      </div>
      <div class="vx-preview-bottom">
        <div class="vx-preview-icons"><VxIcon name="home" :size="18" /> 此刻 <VxIcon name="message-circle" :size="18" /><VxIcon name="user" :size="18" /></div>
        <span class="vx-btn-solid sm">发送</span>
      </div>
    </div>
    <div class="vx-modes vx-card">
      <button v-for="m in modes" :key="m.value" type="button" class="vx-mode-btn"
              :aria-pressed="vxTheme.mode === m.value" @click="vxTheme.setMode(m.value)">{{ m.label }}</button>
    </div>
    <!-- 六个主题色预设 -->
    <section class="vx-theme-sec">
      <h2 class="vx-section">主题颜色 <small>{{ vxTheme.presetName }}</small></h2>
      <div class="vx-card palette">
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
      <div class="vx-hex-card entry">
        <button type="button" @click="showPad = !showPad" :aria-expanded="showPad"><VxIcon name="edit" :size="19" /> 自选颜色</button>
        <input v-model="hexInput" maxlength="7" aria-label="颜色值" :aria-invalid="invalidHex" @input="onHexInput" />
      </div>
      <div v-if="invalidHex" role="alert">请输入 6 位色号，例如 #147A94。<button type="button" @click="syncHexInput">恢复</button></div>
      <div v-if="showPad">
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

        <p class="vx-caption">{{ guardrailText }}</p>
      </div>
      </div>
    </section>

    <!-- 减少透明度与背景动效开关（ANDROID.md §2） -->
    <section class="vx-theme-sec">
      <div class="vx-group-card">
        <button class="vx-solid-row" type="button" @click="sheet='应用范围'">应用范围 <span>{{ vxTheme.scope === 'wall' ? '仅背景' : '整套主题' }}　〉</span></button>
        <button class="vx-solid-row is-sep" type="button" @click="sheet='背景光纹'">背景光纹 <span>{{ vxTheme.texture }}%　〉</span></button>
        <div class="vx-solid-row is-sep">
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
            <div class="vx-caption">保持背景静止</div>
          </div>
          <VxSwitch
            :model-value="vxTheme.ambientPaused"
            label="暂停背景动效"
            @update:model-value="vxTheme.setAmbientPaused"
          />
        </div>
      </div>
    </section>
    <button class="vx-btn-soft lg reset" type="button" @click="sheet='恢复默认外观？'">恢复默认设置</button>
    <VxSheet :open="!!sheet" :title="sheet" @close="sheet=''">
      <template v-if="sheet === '应用范围'">
        <button v-for="item in scopes" :key="item.id" type="button" class="scope" :aria-pressed="vxTheme.scope === item.id" @click="vxTheme.setScope(item.id)">
          <strong>{{ item.title }}</strong><span>{{ item.hint }}</span>
        </button>
        <button type="button" class="vx-btn-solid reset" @click="sheet=''">应用到所有页面</button>
      </template>
      <template v-else-if="sheet === '背景光纹'">
        <label>光纹强度　{{ vxTheme.texture }}%
          <input type="range" min="0" max="100" :value="vxTheme.texture" @input="vxTheme.setTexture($event.target.valueAsNumber, false)" @change="vxTheme.setTexture($event.target.valueAsNumber)" />
        </label>
        <p class="vx-caption">调低光纹强度不会改变玻璃卡片的透明度。</p>
        <button class="vx-btn-soft lg reset" type="button" @click="vxTheme.setTexture(100)">恢复到 100%</button>
      </template>
      <template v-else>
        <p>恢复第一版蓝紫配色和完整光纹。保留明暗模式、减少透明效果和动效偏好。</p>
        <button class="vx-btn-solid reset" type="button" @click="vxTheme.resetGlass(); syncHexInput(); sheet = ''">恢复默认</button>
        <button class="vx-btn-soft lg reset" type="button" @click="sheet=''">取消</button>
      </template>
    </VxSheet>
  </div>
</template>

<script setup>
import { computed, inject, onBeforeUnmount, ref, watch } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { useVeqnixThemeStore } from '../store/veqnixTheme'
import { hexToHsl, hslToHex, VEQNIX_PRESETS } from '../design/theme'
import VxTopBar from '../components/VxTopBar.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxSheet from '../components/VxSheet.vue'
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

const showPad = ref(false)
const sheet = ref('')
const invalidHex = computed(() => !/^#?[0-9a-f]{6}$/i.test(hexInput.value.trim()))
const scopes = [
  { id: 'all', title: '整套主题', hint: '背景、玻璃卡片、按钮、导航和默认聊天气泡一起换色。' },
  { id: 'wall', title: '仅背景', hint: '控件保留蓝紫配色。单独设置的聊天装扮不会改变。' }
]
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

.vx-theme-page .vx-theme-sec {margin-top:13px}
.vx-theme-page h2 {display:flex;justify-content:space-between;align-items:center}
.vx-theme-page small,.vx-solid-row span,.vx-preview-icons {color:var(--on);font-size:13px}
.vx-theme-page .vx-solid-row {width:100%;text-align:left;min-height:52px;padding:11px 16px;font-size:15px;font-weight:600}
.vx-theme-page .vx-caption {font-weight:400}
.vx-theme-page .vx-hex-card.entry {display:flex;justify-content:space-between;align-items:center;gap:6px;border-radius:0;box-shadow:none;background:none;backdrop-filter:none;margin:10px 0 0;padding:0 4px;border-top:1px solid var(--line);min-height:47px;height:auto}
.entry button {display:flex;gap:10px;align-items:center;font-weight:600;min-height:44px}
.entry input {max-width:94px;text-align:right;font-size:16px;color:var(--sub);padding:0}
[role=alert],input[aria-invalid=true]{color:var(--err)}
.palette {padding:14px 10px 3px}
.palette .vx-presets {grid-template-columns:repeat(6,minmax(0,1fr))}
.palette .vx-caption {font-size:clamp(10px,3vw,12px)}
.palette .vx-preset-slot {width:100%;height:40px}
.palette .vx-preset-dot {width:clamp(29px,8.7vw,34px);height:auto;aspect-ratio:1}
.palette .is-active {outline:2px solid var(--on);outline-offset:2px}
.vx-theme-page .vx-preview-out {align-items:center;gap:10px}
.vx-theme-page .vx-preview-bubble {font-size:14px;padding:9px 13px}
.vx-theme-page .vx-preview-bubble.is-own {background:var(--lg-action);color:white}
.vx-theme-page .vx-modes {display:flex;padding:4px;margin-top:12px}
.vx-mode-btn {flex:1;border-radius:20px;min-height:35px;font-weight:600;font-size:14px}
.vx-mode-btn[aria-pressed=true] {background:var(--lg-reflect);box-shadow:var(--lg-depth);color:var(--on)}
.scope,.reset,input[type=range] {display:block;width:100%;margin-top:14px}
input[type=range] {appearance:auto;accent-color:var(--solid);height:34px}
.scope {padding:17px;text-align:left;border-radius:20px;background:var(--lg-surface)}
.scope[aria-pressed=true] {outline:2px solid var(--on)}
.scope span {display:block;font-size:14px;line-height:1.65;margin-top:8px}
</style>
