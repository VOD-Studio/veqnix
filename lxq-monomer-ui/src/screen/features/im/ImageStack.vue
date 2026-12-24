<template>
  <!-- 微信式合并图片：收起=层叠卡片轮播（左右滑动/箭头/方向键切换，点击进大图），展开=九宫格；
       "展开 N / 收起"胶囊贴在叠图靠中间一侧（自己发的在左、对方发的在右，与头像反向） -->
  <div class="imgstack" :class="{ 'is-mine': mine, 'is-expanded': expanded }">
    <Transition name="imgstack-swap" mode="out-in">
      <div v-if="!expanded" key="deck" ref="deckEl" class="imgstack__deck" :style="layout.style" :data-shape="layout.label || undefined" role="group"
           aria-roledescription="轮播" :aria-label="`合并媒体，共 ${items.length} 项，当前第 ${active + 1} 项`"
           tabindex="0" :class="{ 'is-dragging': dragging }"
           @pointerdown="onPointerdown" @pointermove="onPointermove" @pointerup="onPointerup"
           @pointercancel="onPointercancel" @click="onDeckClick" @keydown="onKeydown" @wheel="onWheel">
        <div v-for="(item, idx) in items" :key="item.key" class="imgstack__card"
             :class="{ 'is-front': idx === active }" :style="cardStyle(idx)" :aria-hidden="idx !== active">
          <template v-if="item.video && item.src && !failedKeys.has(item.key)">
            <video :src="item.src" muted playsinline preload="metadata" aria-label="视频" @loadedmetadata="showCover" @error="onImgError(item)" />
            <span class="imgstack__play" aria-hidden="true"><AppIcon name="play" :size="17" /></span>
          </template>
          <img v-else-if="item.src && !failedKeys.has(item.key)" v-resource-image loading="lazy"
               :src="item.thumb" :alt="item.alt || '图片消息'" draggable="false"
               @load="onImageLoad(item, idx, $event)" @error="onImgError(item)" />
          <span v-else class="imgstack__broken">{{ item.status === 'uploading' ? '上传中…' : '加载失败' }}</span>
          <div v-if="item.status === 'uploading'" class="imgstack__overlay"><span class="imgstack__spinner"></span></div>
          <div v-else-if="item.status === 'failed'" class="imgstack__overlay is-failed">
            <span class="imgstack__overlay-error">{{ item.error || '发送失败' }}</span>
            <FailedMessageActions v-if="idx === active" :retry-enabled="retryEnabled" :discardable="item.discardable"
                                  @retry="emit('retry', item.clientMsgId)" @discard="emit('discard', item.message)" />
          </div>
        </div>

        <!-- 桌面悬停箭头（触屏靠滑动，隐藏） -->
        <button v-if="active > 0" type="button" class="imgstack__nav is-prev" aria-label="上一张"
                @click.stop="go(-1)" @pointerdown.stop>
          <AppIcon name="arrow-left" :size="14" />
        </button>
        <button v-if="active < items.length - 1" type="button" class="imgstack__nav is-next" aria-label="下一张"
                @click.stop="go(1)" @pointerdown.stop>
          <AppIcon name="arrow-right" :size="14" />
        </button>

        <span class="imgstack__dots" aria-hidden="true">
          <i v-for="(item, idx) in items" :key="item.key" :class="{ 'is-active': idx === active }"></i>
        </span>
        <span class="imgstack__count">{{ layout.label }} {{ active + 1 }}/{{ items.length }}</span>
      </div>

      <div v-else key="grid" class="imgstack__grid" :class="`is-cols-${gridCols}`" role="group"
           :aria-label="`合并媒体，共 ${items.length} 项`">
        <div v-for="(item, idx) in items" :key="item.key" class="imgstack__cell" :data-stack-index="idx" :data-media-index="item.mediaIndex" :style="{ '--i': idx }">
          <button type="button" class="imgstack__cell-image" :aria-label="`查看第 ${idx + 1} 项${item.video ? '视频' : '图片'}`"
                  :disabled="item.status !== 'ok'" @click="emit('open', idx)">
            <template v-if="item.video && item.src && !failedKeys.has(item.key)">
              <video :src="item.src" muted playsinline preload="metadata" aria-label="视频" @loadedmetadata="showCover" @error="onImgError(item)" />
              <span class="imgstack__play" aria-hidden="true"><AppIcon name="play" :size="17" /></span>
            </template>
            <img v-else-if="item.src && !failedKeys.has(item.key)" v-resource-image loading="lazy"
                 :src="item.thumb" :alt="item.alt || '图片消息'" draggable="false" @error="onImgError(item)" />
            <span v-else class="imgstack__broken">{{ item.status === 'uploading' ? '上传中…' : '加载失败' }}</span>
          </button>
          <div v-if="item.status === 'uploading'" class="imgstack__overlay"><span class="imgstack__spinner"></span></div>
          <div v-else-if="item.status === 'failed'" class="imgstack__overlay is-failed" @click.stop>
            <FailedMessageActions compact :retry-enabled="retryEnabled" :discardable="item.discardable"
                                  @retry="emit('retry', item.clientMsgId)" @discard="emit('discard', item.message)" />
          </div>
        </div>
      </div>
    </Transition>

    <button type="button" class="imgstack__toggle" :aria-expanded="expanded" @click.stop="emit('update:expanded', !expanded)">
      {{ expanded ? '收起' : `展开 ${items.length}` }}
      <AppIcon name="chevron-down" :size="12" class="imgstack__toggle-icon" />
    </button>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { chatImageLayout, naturalSize } from './chatImageLayout'
import { useResizeObserver } from '@vueuse/core'
import FailedMessageActions from '@/screen/features/im/FailedMessageActions.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'

const props = defineProps({
  /** 叠图成员：[{ key, src（原图）, thumb（缩略图）, alt, status: 'ok'|'uploading'|'failed', error, clientMsgId, mediaIndex（单条图集内的序号） }]，已按序号排好 */
  items: { type: Array, required: true },
  mine: { type: Boolean, default: false },
  expanded: { type: Boolean, default: false },
  /** 当前卡片下标（v-model:active），由父级持有以便菜单（引用/撤回/复制）作用于当前这张 */
  active: { type: Number, default: 0 },
  retryEnabled: { type: Boolean, default: true }
})

const emit = defineEmits(['update:expanded', 'update:active', 'open', 'load', 'retry', 'discard'])

const sizes = reactive(new Map())
const layout = computed(() => {
  const active = props.items[props.active]
  return active?.video ? {} : chatImageLayout(active, sizes.get(active?.key))
})
const deckEl = ref(null)
const cardW = ref(230)
const failedKeys = reactive(new Set())
const dragging = ref(false)
const dragX = ref(0)

useResizeObserver(deckEl, ([entry]) => {
  if (entry?.contentRect?.width) cardW.value = entry.contentRect.width
})

function showCover({ currentTarget: player }) {
  // WebView 会给未定位的视频叠加系统默认播放图。先解出首帧，再使用统一的播放按钮。
  player.currentTime = Number.isFinite(player.duration) ? Math.min(0.2, player.duration / 4) : 0.01
}

function onImageLoad(item, index, event) {
  sizes.set(item.key, naturalSize(event.target))
  emit('load', index, event)
}

function onImgError(item) {
  failedKeys.add(item.key)
}

// ---- 层叠几何：当前卡居中，左右邻卡各露出一道边（微信式），其余藏在后面 ----
const peek = computed(() => cardW.value * 0.04 + 10)

function cardStyle(idx) {
  const d = idx - props.active
  const w = cardW.value
  const drag = dragX.value
  let transform
  let opacity = 1
  if (d === 0) {
    const p = Math.min(Math.abs(drag) / w, 1)
    transform = `translate3d(${drag}px,0,0) rotate(${(drag / w) * 5}deg) scale(${1 - p * 0.04})`
  } else if (Math.abs(d) === 1) {
    // 拖动时被"拉出来"的那一侧邻卡向中间靠拢并放大
    const towards = drag !== 0 && Math.sign(-drag) === d
    const p = towards ? Math.min(Math.abs(drag) / w, 1) : 0
    transform = `translate3d(${d * peek.value * (1 - p)}px,0,0) scale(${0.92 + 0.08 * p})`
  } else {
    transform = `translate3d(${Math.sign(d) * peek.value}px,0,0) scale(.86)`
    opacity = 0
  }
  return { transform, opacity, zIndex: 10 - Math.abs(d) }
}

function go(delta) {
  const next = Math.min(Math.max(props.active + delta, 0), props.items.length - 1)
  if (next !== props.active) emit('update:active', next)
}

// 成员变化（对方图片陆续到达/某张被撤回）后下标越界要收回
watch(() => props.items.length, (length) => {
  if (props.active > length - 1) emit('update:active', Math.max(length - 1, 0))
})

// ---- 手势：横向拖动翻页（阈值 6px 才接管，竖向滚动交还浏览器），点按进大图 ----
let pointerId = null
let startX = 0
let startY = 0
let startT = 0
let suppressClick = false
let suppressTimer = null

function onPointerdown(event) {
  if (event.pointerType === 'mouse' && event.button !== 0) return
  // 新一轮按下即解除上次拖动遗留的"吞 click"：只该吞拖动松手那一下补发的 click，不能误伤随后有意的点按
  suppressClick = false
  pointerId = event.pointerId
  startX = event.clientX
  startY = event.clientY
  startT = performance.now()
}

function damp(dx) {
  // 首尾继续往外拖有阻尼，提示"到头了"
  const atStart = props.active === 0 && dx > 0
  const atEnd = props.active === props.items.length - 1 && dx < 0
  return atStart || atEnd ? dx * 0.3 : dx
}

function onPointermove(event) {
  if (event.pointerId !== pointerId) return
  const dx = event.clientX - startX
  const dy = event.clientY - startY
  if (!dragging.value) {
    if (Math.abs(dx) < 6 || Math.abs(dx) < Math.abs(dy)) return
    dragging.value = true
    deckEl.value?.setPointerCapture?.(pointerId)
  }
  dragX.value = damp(dx)
}

function finishDrag(commit) {
  if (!dragging.value) { pointerId = null; return }
  const dx = dragX.value
  const velocity = dx / Math.max(performance.now() - startT, 1)
  dragging.value = false
  dragX.value = 0
  pointerId = null
  if (commit) {
    const w = cardW.value
    // 拖过 22% 宽度，或快速甩动（速度够快且位移 ≥24px，手指轻微一抖不算）
    const flick = Math.abs(dx) >= 24 && Math.abs(velocity) > 0.45
    if (dx < -w * 0.22 || (flick && dx < 0)) go(1)
    else if (dx > w * 0.22 || (flick && dx > 0)) go(-1)
  }
  // 拖动结束会补发一次 click，吞掉防止误开大图
  suppressClick = true
  window.clearTimeout(suppressTimer)
  suppressTimer = window.setTimeout(() => { suppressClick = false }, 60)
}

function onPointerup(event) {
  if (event.pointerId === pointerId) finishDrag(true)
}

function onPointercancel(event) {
  if (event.pointerId === pointerId) finishDrag(false)
}

function onDeckClick() {
  if (suppressClick) return
  const item = props.items[props.active]
  if (item && (item.src || item.status === 'ok')) emit('open', props.active)
}

function onKeydown(event) {
  if (event.target !== event.currentTarget) return
  if (event.key === 'ArrowLeft') { go(-1); event.preventDefault() }
  else if (event.key === 'ArrowRight') { go(1); event.preventDefault() }
  else if (event.key === 'Enter' || event.key === ' ') { onDeckClick(); event.preventDefault() }
}

// 触控板/横向滚轮翻页（节流，惯性滚动不连翻）
let lastWheelAt = 0
function onWheel(event) {
  if (Math.abs(event.deltaX) <= Math.abs(event.deltaY) || Math.abs(event.deltaX) < 18) return
  event.preventDefault()
  const now = performance.now()
  if (now - lastWheelAt < 380) return
  lastWheelAt = now
  go(event.deltaX > 0 ? 1 : -1)
}

// 九宫格列数：2/4 张走两列，其余三列（微信同款）
const gridCols = computed(() => (props.items.length === 2 || props.items.length === 4 ? 2 : 3))

onBeforeUnmount(() => window.clearTimeout(suppressTimer))
</script>

<style scoped>
.imgstack {
  --imgstack-cell: clamp(76px, 24vw, 98px);
  display: flex;
  align-items: center;
  /* 邻卡露边向外探出约 10px（见脚本 peek），刚好落在头像↔气泡的间距里，所以叠图本身不加内边距，
     与同列的单图左缘（对方）/右缘（自己）严格对齐；胶囊一侧留 16px，保证露边不压到胶囊 */
  gap: 16px;
}
.imgstack.is-mine { flex-direction: row-reverse; }
.imgstack.is-expanded { align-items: flex-end; }

/* ---- 叠图 ---- */
.imgstack__deck {
  position: relative;
  width: var(--photo-width, var(--chat-media-width));
  max-width: calc(100% - 84px);
  aspect-ratio: var(--photo-ratio, var(--chat-media-ratio));
  flex: 0 0 auto;
  cursor: zoom-in;
  touch-action: pan-y;
  outline: none;
  -webkit-tap-highlight-color: transparent;
}
.imgstack__deck[data-shape] { min-height:68px; min-width:76px; }
.imgstack__deck:focus-visible { outline: 2px solid var(--screen-color-primary); outline-offset: 6px; border-radius: 14px; }

.imgstack__card {
  position: absolute;
  inset: 0;
  overflow: hidden;
  background: var(--screen-bg-soft);
  border-radius: 12px;
  box-shadow: 0 1px 2px rgba(20, 16, 10, .12), 0 6px 18px -6px rgba(20, 16, 10, .28);
  transition: transform 380ms cubic-bezier(.22, .9, .3, 1), opacity 260ms ease;
  will-change: transform;
  user-select: none;
}
.imgstack__card:not(.is-front)::after {
  /* 邻卡压暗一点，露出的那道边更像"在后面" */
  position: absolute;
  inset: 0;
  background: rgba(20, 16, 10, .14);
  content: '';
  pointer-events: none;
}
.imgstack__deck.is-dragging { cursor: grabbing; }
.imgstack__deck.is-dragging .imgstack__card { transition: none; }
.imgstack video { width:100%; height:100%; object-fit:cover; pointer-events:none; background:#16171a; }
.imgstack__play svg { fill:currentColor; margin-left:2px; }
.imgstack__play { position:absolute; inset:0; margin:auto; display:grid; place-items:center; width:36px; height:36px; border-radius:50%; color:white; background:#14142099; pointer-events:none; }
.imgstack__card img { display: block; width: 100%; height: 100%; object-fit: contain; pointer-events: none; }

.imgstack__broken {
  display: grid;
  width: 100%;
  height: 100%;
  place-items: center;
  color: var(--screen-text-placeholder);
  font-size: 11px;
}

.imgstack__overlay { position: absolute; inset: 0; z-index: 1; display: grid; place-items: center; background: rgba(26, 26, 26, .28); }
.imgstack__overlay.is-failed { display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 7px; padding: 10px; background: rgba(26, 26, 26, .56); }
.imgstack__overlay-error { max-width: 180px; color: #fff; font-size: 10px; line-height: 1.4; text-align: center; overflow-wrap: anywhere; }
.imgstack__spinner { width: 22px; height: 22px; border: 2.5px solid rgba(255, 255, 255, .4); border-top-color: #fff; border-radius: 50%; animation: imgstack-spin .8s linear infinite; }
@keyframes imgstack-spin { to { transform: rotate(360deg); } }

/* 圆点指示 + 序号：压在当前卡片底部，深色半透明底保证任意图片上都可读 */
.imgstack__dots {
  position: absolute;
  bottom: 9px;
  left: 50%;
  z-index: 20;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 4px 7px;
  background: rgba(20, 16, 10, .42);
  border-radius: 999px;
  transform: translateX(-50%);
  pointer-events: none;
  backdrop-filter: blur(4px);
}
.imgstack__dots i { width: 5px; height: 5px; background: rgba(255, 255, 255, .5); border-radius: 999px; transition: width 220ms ease, background 220ms ease; }
.imgstack__dots i.is-active { width: 14px; background: #fff; }
.imgstack__count {
  position: absolute;
  top: 8px;
  right: 8px;
  z-index: 20;
  padding: 1px 8px;
  color: #fff;
  background: rgba(20, 16, 10, .42);
  border-radius: 999px;
  font-size: 10.5px;
  font-variant-numeric: tabular-nums;
  line-height: 18px;
  pointer-events: none;
  backdrop-filter: blur(4px);
}

.imgstack__nav {
  position: absolute;
  top: 50%;
  z-index: 20;
  display: grid;
  width: 28px;
  height: 28px;
  padding: 0;
  place-items: center;
  color: #fff;
  background: rgba(20, 16, 10, .45);
  border: 0;
  border-radius: 50%;
  cursor: pointer;
  opacity: 0;
  /* 隐藏时不接收指针：否则触屏上从叠图边缘起手的滑动/轻点会被这个看不见的按钮截走 */
  pointer-events: none;
  transform: translateY(-50%) scale(.9);
  transition: opacity 180ms ease, transform 180ms ease, background 180ms ease;
}
.imgstack__nav.is-prev { left: 8px; }
.imgstack__nav.is-next { right: 8px; }
.imgstack__nav:hover { background: rgba(20, 16, 10, .7); }
/* 箭头只给有悬停能力的设备（鼠标）；触屏靠滑动，整个不渲染 */
@media (hover: hover) {
  .imgstack__deck:hover .imgstack__nav,
  .imgstack__deck:focus-within .imgstack__nav { opacity: 1; pointer-events: auto; transform: translateY(-50%) scale(1); }
}
@media (hover: none) {
  .imgstack__nav { display: none; }
}

/* ---- 展开：九宫格 ---- */
.imgstack__grid { display: grid; gap: 4px; }
.imgstack__grid.is-cols-2 { grid-template-columns: repeat(2, var(--imgstack-cell)); }
.imgstack__grid.is-cols-3 { grid-template-columns: repeat(3, var(--imgstack-cell)); }
.imgstack__cell {
  position: relative;
  width: var(--imgstack-cell);
  aspect-ratio: 1;
  padding: 0;
  overflow: hidden;
  background: var(--screen-bg-soft);
  border: 0;
  border-radius: 8px;
}
.imgstack__cell-image { display: block; width: 100%; height: 100%; padding: 0; border: 0; background: none; cursor: zoom-in; }
.imgstack__cell-image:disabled { cursor: default; }
.imgstack__cell-image:focus-visible { outline: 2px solid var(--screen-color-primary); outline-offset: -2px; }
.imgstack__cell-image img { display: block; width: 100%; height: 100%; object-fit: cover; transition: scale 220ms ease; }
.imgstack__cell-image:hover:not(:disabled) img { scale: 1.05; }
.imgstack__cell .imgstack__overlay.is-failed { padding: 3px; }

/* ---- 展开/收起胶囊（对照微信：浅灰底药丸，贴在叠图中间侧） ---- */
.imgstack__toggle {
  display: inline-flex;
  flex: 0 0 auto;
  min-height: 28px;
  padding: 0 12px;
  align-items: center;
  gap: 3px;
  color: var(--screen-text-secondary);
  background: var(--screen-bg-soft);
  border: 0;
  border-radius: 999px;
  font-size: 12px;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
  cursor: pointer;
  transition: background 160ms ease, color 160ms ease;
}
.imgstack__toggle:hover { color: var(--screen-text-primary); background: var(--screen-color-primary-soft, var(--screen-bg-soft)); }
.imgstack__toggle:focus-visible { outline: 2px solid var(--screen-color-primary); outline-offset: 2px; }
.imgstack__toggle-icon { transition: transform 220ms ease; }
.imgstack.is-expanded .imgstack__toggle-icon { transform: rotate(180deg); }

/* ---- 收起/展开切换 ---- */
.imgstack-swap-enter-active { transition: opacity 200ms ease, transform 240ms cubic-bezier(.22, .9, .3, 1); }
.imgstack-swap-leave-active { transition: opacity 110ms ease; }
.imgstack-swap-enter-from { opacity: 0; transform: scale(.94); }
.imgstack-swap-leave-to { opacity: 0; }
/* 九宫格格子依次浮现 */
.imgstack__cell { animation: imgstack-cell-in 260ms cubic-bezier(.22, .9, .3, 1) backwards; animation-delay: calc(var(--i, 0) * 28ms); }
@keyframes imgstack-cell-in { from { opacity: 0; transform: translateY(8px) scale(.94); } }

/* 手机：气泡列只有 78% 宽，叠图 + 邻卡露边 + 胶囊要放得下 */
@media (max-width: 767px) {
  .imgstack__deck { width:var(--photo-mobile-width, var(--chat-media-width));aspect-ratio:var(--photo-mobile-ratio, var(--chat-media-ratio)); }
  .imgstack { gap: 10px; max-width: 100%; }
  .imgstack__deck { flex-shrink: 1; min-width: 0; }
  .imgstack.is-expanded { flex-direction: column; align-items: flex-start; gap: 6px; }
  .imgstack.is-expanded.is-mine { align-items: flex-end; }
  .imgstack__grid { max-width: 100%; }
  .imgstack__grid.is-cols-3 { width: min(302px, 68vw); grid-template-columns: repeat(3, minmax(0,1fr)); }
  .imgstack__grid.is-cols-3 .imgstack__cell { width: 100%; }
  .imgstack__toggle { padding: 0 10px; }
}

@media (prefers-reduced-motion: reduce) {
  .imgstack__card,
  .imgstack__dots i,
  .imgstack__toggle-icon { transition: none; }
  .imgstack__cell { animation: none; }
  .imgstack-swap-enter-active,
  .imgstack-swap-leave-active { transition: none; }
}
</style>
