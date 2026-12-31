<template>
  <input ref="picker" hidden type="file" accept="image/*,video/*" multiple @change="picked" />
  <input ref="camera" hidden type="file" accept="image/*" capture="environment" @change="picked" />
  <dialog ref="sheet" class="album" aria-label="选择照片和视频" @cancel.prevent="back">
    <header>
      <button type="button" aria-label="返回" @click="back"><AppIcon :name="focus ? 'arrow-left' : 'close'" :size="24" /></button>
      <strong>{{ focus ? `${items.indexOf(focus) + 1} / ${items.length}` : '最近选择' }}</strong>
      <button type="button" @click="picker.click()">添加</button>
    </header>
    <div v-if="focus" class="album__preview">
      <video v-if="focus.video" :src="focus.url" controls playsinline />
      <img v-else :src="focus.url" alt="照片预览" />
      <button type="button" class="album__mark" :aria-pressed="chosen.includes(focus)" aria-label="选择当前项目"
              @click="toggle(focus)">{{ chosen.indexOf(focus) + 1 || '' }}</button>
    </div>
    <div
      v-else
      ref="gridEl"
      class="album__grid"
      :class="{ 'is-dragging': dragActive }"
      @pointerdown="onGridPointerDown"
      @pointermove="onGridPointerMove"
      @pointerup="onGridPointerEnd"
      @pointercancel="onGridPointerEnd"
      @click.capture="onGridClickCapture"
    >
      <div
        v-for="(item, i) in items"
        :key="item.url"
        class="album__tile"
        :class="{ 'is-selected': chosen.includes(item) }"
        :data-album-index="i"
      >
        <button type="button" :aria-label="`预览第 ${i + 1} 项`" @click="focus = item">
          <template v-if="item.video"><video :src="item.url" muted playsinline preload="metadata" /><span>▶ 视频</span></template>
          <img v-else :src="item.url" alt="" draggable="false" />
        </button>
        <button type="button" class="album__mark" :aria-pressed="chosen.includes(item)" :aria-label="`选择第 ${i + 1} 项`"
                @click="toggle(item)">{{ chosen.indexOf(item) + 1 || '' }}</button>
      </div>
    </div>
    <p v-if="hint" role="status">{{ hint }}</p>
    <div v-if="chosen.length >= 2" class="album__mode">
      <label><input type="checkbox" :checked="merge" @change="emit('update:merge', $event.target.checked)" />发送后合并展示</label>
      <label v-if="merge && mixed"><input v-model="byType" type="checkbox" />按类型分组</label>
    </div>
    <footer>
      <button type="button" :disabled="!chosen.length && !focus" @click="focus = focus ? null : chosen[0]">{{ focus ? '返回' : chosen.length ? `预览(${chosen.length})` : '预览' }}</button>
      <span class="album__size">{{ chosen.length ? `原文件(${sizeLabel})` : '横滑或长按可多选' }}</span>
      <button type="button" class="album__send" :disabled="!chosen.length || !active" @click="send">
        发送{{ chosen.length ? ` (${chosen.length})` : '' }}
      </button>
    </footer>
  </dialog>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, shallowRef } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { nativeRequest, supports } from '@/screen/shared/native'
import { IMAGE_BATCH_MAX } from '@/screen/entities/im/media'

const props = defineProps({ active: Boolean, merge: Boolean })
const emit = defineEmits(['send', 'update:merge'])
const picker = ref(null)
const camera = ref(null)
const sheet = ref(null)
const gridEl = ref(null)
const items = shallowRef([])
const chosen = shallowRef([])
const byType = ref(false)
const mixed = computed(() => chosen.value.some(item => item.video) && chosen.value.some(item => !item.video))
const sizeLabel = computed(() => {
  const bytes = chosen.value.reduce((sum, item) => sum + item.file.size, 0)
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 ** 2) return `${Math.ceil(bytes / 1024)} KB`
  return `${(bytes / 1024 ** 2).toFixed(1)} MB`
})
const focus = shallowRef(null)
const hint = ref('')
const limit = `一次最多选择 ${IMAGE_BATCH_MAX} 项`
defineExpose({ open: () => picker.value.click(), capture: () => camera.value.click() })

// ---- 滑动多选（支持横滑触发或长按触发，双向可反悔区间，边缘自动滚动） ----
const dragActive = ref(false)
let dragPointerId = null
let downX = 0
let downY = 0
let lastX = 0
let lastY = 0
let downIndex = -1
let gestureDecided = false
let anchorIndex = -1
let lastDragIndex = -1
let selectingMode = true
let baseChosen = []
let longPressTimer = 0
let autoScrollRaf = 0
let autoScrollSpeed = 0
let suppressClickUntil = 0

function tileIndexAt(clientX, clientY) {
  const el = document.elementFromPoint(clientX, clientY)?.closest?.('[data-album-index]')
  if (el) {
    const idx = Number(el.getAttribute('data-album-index'))
    if (Number.isInteger(idx) && idx >= 0 && idx < items.value.length) return idx
  }
  const container = gridEl.value
  if (!container) return -1
  const tiles = container.querySelectorAll('[data-album-index]')
  for (const tile of tiles) {
    const r = tile.getBoundingClientRect()
    if (clientX >= r.left - 3 && clientX <= r.right + 3 && clientY >= r.top - 3 && clientY <= r.bottom + 3) {
      const idx = Number(tile.getAttribute('data-album-index'))
      if (Number.isInteger(idx) && idx >= 0 && idx < items.value.length) return idx
    }
  }
  return -1
}

function startDragSelect(startIdx) {
  if (startIdx < 0 || startIdx >= items.value.length) return
  dragActive.value = true
  anchorIndex = startIdx
  lastDragIndex = -1
  baseChosen = [...chosen.value]
  selectingMode = !baseChosen.includes(items.value[startIdx])
  if (dragPointerId !== null) {
    try { gridEl.value?.setPointerCapture?.(dragPointerId) } catch { /* ignore */ }
  }
  applyDragRange(startIdx)
}

function applyDragRange(targetIdx) {
  if (targetIdx < 0 || targetIdx >= items.value.length || targetIdx === lastDragIndex || anchorIndex < 0) return
  lastDragIndex = targetIdx
  const next = [...baseChosen]
  let hitLimit = false
  const step = targetIdx >= anchorIndex ? 1 : -1
  for (let i = anchorIndex; step > 0 ? i <= targetIdx : i >= targetIdx; i += step) {
    const item = items.value[i]
    if (!item) continue
    const pos = next.indexOf(item)
    if (selectingMode) {
      if (pos === -1) {
        if (next.length < IMAGE_BATCH_MAX) next.push(item)
        else hitLimit = true
      }
    } else if (pos !== -1) {
      next.splice(pos, 1)
    }
  }
  chosen.value = next
  hint.value = hitLimit ? limit : ''
}

function stepAutoScroll() {
  autoScrollRaf = 0
  const container = gridEl.value
  if (!dragActive.value || !container || !autoScrollSpeed) return
  container.scrollTop += autoScrollSpeed
  const idx = tileIndexAt(lastX, lastY)
  if (idx !== -1) applyDragRange(idx)
  autoScrollRaf = requestAnimationFrame(stepAutoScroll)
}

function updateAutoScroll(clientY) {
  const container = gridEl.value
  if (!dragActive.value || !container) {
    autoScrollSpeed = 0
    return
  }
  const rect = container.getBoundingClientRect()
  const zone = 48
  if (clientY < rect.top + zone) {
    const ratio = Math.min(1, Math.max(0, (rect.top + zone - clientY) / zone))
    autoScrollSpeed = -Math.max(3, Math.round(ratio * 14))
  } else if (clientY > rect.bottom - zone) {
    const ratio = Math.min(1, Math.max(0, (clientY - (rect.bottom - zone)) / zone))
    autoScrollSpeed = Math.max(3, Math.round(ratio * 14))
  } else {
    autoScrollSpeed = 0
  }
  if (autoScrollSpeed && !autoScrollRaf) autoScrollRaf = requestAnimationFrame(stepAutoScroll)
  else if (!autoScrollSpeed && autoScrollRaf) {
    cancelAnimationFrame(autoScrollRaf)
    autoScrollRaf = 0
  }
}

function resetDragState() {
  window.clearTimeout(longPressTimer)
  longPressTimer = 0
  if (autoScrollRaf) {
    cancelAnimationFrame(autoScrollRaf)
    autoScrollRaf = 0
  }
  autoScrollSpeed = 0
  if (dragActive.value) {
    suppressClickUntil = performance.now() + 360
    if (dragPointerId !== null) {
      try { gridEl.value?.releasePointerCapture?.(dragPointerId) } catch { /* ignore */ }
    }
  }
  dragActive.value = false
  dragPointerId = null
  downIndex = -1
  anchorIndex = -1
  lastDragIndex = -1
  gestureDecided = false
}

function onGridPointerDown(event) {
  if (event.button !== undefined && event.button !== 0) return
  if (focus.value || !items.value.length) return
  resetDragState()
  const idx = tileIndexAt(event.clientX, event.clientY)
  if (idx < 0) return
  dragPointerId = event.pointerId
  downX = lastX = event.clientX
  downY = lastY = event.clientY
  downIndex = idx
  longPressTimer = window.setTimeout(() => {
    longPressTimer = 0
    if (!gestureDecided && !dragActive.value && downIndex >= 0 && !focus.value) {
      gestureDecided = true
      startDragSelect(downIndex)
    }
  }, 260)
}

function onGridPointerMove(event) {
  if (event.pointerId !== dragPointerId) return
  lastX = event.clientX
  lastY = event.clientY
  if (dragActive.value) {
    event.preventDefault()
    const idx = tileIndexAt(event.clientX, event.clientY)
    if (idx !== -1) applyDragRange(idx)
    updateAutoScroll(event.clientY)
    return
  }
  if (gestureDecided) return
  const dx = Math.abs(event.clientX - downX)
  const dy = Math.abs(event.clientY - downY)
  if (dx > 10 || dy > 10) {
    window.clearTimeout(longPressTimer)
    longPressTimer = 0
    if (downIndex >= 0 && dx > 10 && dx > dy * 1.15) {
      gestureDecided = true
      event.preventDefault()
      startDragSelect(downIndex)
      const idx = tileIndexAt(event.clientX, event.clientY)
      if (idx !== -1) applyDragRange(idx)
      updateAutoScroll(event.clientY)
    } else if (dy > 10) {
      gestureDecided = true
    }
  }
}

function onGridPointerEnd(event) {
  if (event.pointerId !== dragPointerId) return
  resetDragState()
}

function onGridClickCapture(event) {
  if (performance.now() < suppressClickUntil) {
    event.preventDefault()
    event.stopPropagation()
  }
}

function clear() {
  resetDragState()
  sheet.value?.close()
  for (const item of items.value) URL.revokeObjectURL(item.url)
  items.value = []; chosen.value = []; focus.value = null; hint.value = ''; byType.value = false
}
onBeforeUnmount(clear)
function back() {
  if (focus.value) focus.value = null
  else clear()
}
function toggle(item) {
  hint.value = ''
  if (chosen.value.includes(item)) chosen.value = chosen.value.filter(other => other !== item)
  else if (chosen.value.length < IMAGE_BATCH_MAX) chosen.value = [...chosen.value, item]
  else hint.value = limit
}
function send() {
  if (!props.active || !chosen.value.length) return
  emit('send', chosen.value.map(item => item.file), byType.value && mixed.value)
  clear()
}
async function picked(event) {
  const files = Array.from(event.target.files || [])
  event.target.value = ''
  if (!files.length) return
  // 1.4.0 只回传原图选项，多图时仍需在这里选择发送方式。
  if (event.target === picker.value && await supports('chatAlbum')) {
    const result = await nativeRequest('albumResult').catch(() => null)
    const multi = files.length >= 2
    if (typeof result?.original === 'boolean' && (!multi || typeof result.merge === 'boolean')
        && props.active && sheet.value && !items.value.length && files.length <= IMAGE_BATCH_MAX) {
      if (multi) emit('update:merge', result.merge)
      emit('send', files, result.byType === true)
      return
    }
  }
  if (!sheet.value) return
  focus.value = null
  for (const file of files) {
    if (items.value.length >= 32) { hint.value = '候选区最多显示 32 项'; break }
    const item = { file, url: URL.createObjectURL(file), video: file.type.startsWith('video/') }
    items.value = [...items.value, item]
    toggle(item)
  }
  if (!sheet.value.open) sheet.value.showModal()
}
</script>

<style scoped>
.album { position:fixed; inset:auto 0 0; box-sizing:border-box; width:100%; max-width:100%; height:76dvh;
  margin:0 auto; padding:0; color:var(--portal-text); background:var(--portal-surface); border:0; border-radius:24px 24px 0 0; }
.album[open] { display:flex; flex-direction:column; }
.album::backdrop { background:rgb(10 9 17 / 52%); }
.album header,.album footer { display:flex; justify-content:space-between; align-items:center; padding:5px 12px; }
.album button { color:inherit; font-size:15px; min-height:44px; min-width:44px; display:grid; place-items:center; }
.album button:disabled { opacity:.4; }
.album button:active:enabled { filter:brightness(.8); }
.album button:focus-visible { outline:2px solid var(--portal-accent); outline-offset:-3px; }
.album__grid { display:grid; grid-template-columns:repeat(4,minmax(0,1fr)); gap:2px; align-content:start; overflow:auto; flex:1; user-select:none; -webkit-user-select:none; }
.album__grid.is-dragging { touch-action:none; }
.album__tile { aspect-ratio:1; position:relative; background:var(--portal-soft); overflow:hidden; }
.album__tile.is-selected button:first-child::after { content:''; position:absolute; inset:0; background:rgb(0 0 0 / 32%); pointer-events:none; }
.album__tile button:first-child,.album__tile img,.album__tile video { position:absolute; inset:0; width:100%; height:100%; object-fit:cover; }
.album__tile span { position:absolute; inset:auto auto 5px 7px; font-size:12px; color:#fff; text-shadow:0 1px 3px #000; }
.album__preview { flex:1; position:relative; min-height:0; background:#101014; }
.album__preview :is(img,video) { width:100%; height:100%; object-fit:contain; }
.album .album__mark { position:absolute; inset:0 0 auto auto; width:44px; height:44px; font-weight:650; color:var(--solidT, white); }
.album__mark::before { content:''; position:absolute; border:2px solid white; width:22px; height:22px; border-radius:50%; background:#18182155; transition:background .15s ease, border-color .15s ease; }
.album__mark[aria-pressed=true] { background:radial-gradient(circle, var(--solid, var(--portal-accent, #1e6fe8)) 12px, transparent 13px); }
.album__mark[aria-pressed=true]::before { background:none; border-color:transparent; }
.album p { text-align:center; font-size:13px; color:var(--portal-muted); }
.album__mode { display:flex; align-items:center; padding:5px 12px; gap:4px; border-top:1px solid var(--portal-border); }
.album__mode { justify-content:space-between; font-size:14px; }
.album footer { border-top:1px solid var(--portal-border); padding-bottom:calc(6px + env(safe-area-inset-bottom)); }
.album__size { color:var(--portal-muted); font-size:13px; font-variant-numeric:tabular-nums; }
.album label { font-size:14px; display:flex; align-items:center; gap:5px; min-height:44px; }
.album label input { appearance:auto; width:19px; height:19px; accent-color:var(--solid, var(--portal-accent)); }
.album .album__send { min-width:84px; padding:0 14px; border-radius:22px; background:var(--solid, var(--portal-accent, #1e6fe8)); color:var(--solidT, white); font-weight:600; }
html[data-liquid] .album button {
  background: transparent;
  border: 0;
  color: var(--ink);
}
html[data-liquid] .album :is(header,footer) button:not(.album__send) {
  background: var(--fill);
  border-radius: 24px;
  color: var(--on);
}
html[data-liquid] .album .album__send { background: var(--lg-action); color: var(--solidT); }
html[data-liquid] .album .album__mark { color: white; }
html[data-liquid] .album .album__mark[aria-pressed=true] { background: radial-gradient(circle, var(--solid) 12px, transparent 13px); }
</style>
