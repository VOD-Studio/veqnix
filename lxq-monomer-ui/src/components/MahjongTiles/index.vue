<template>
  <div class="mjt" :class="[`mjt--${size}`, { 'is-selectable': selectable }]" role="group" aria-label="麻将牌">
    <!-- 对手只传 count。手牌按下标选中，同牌可以分别选择。 -->
    <template v-if="size === 'back'">
      <span v-for="n in count" :key="`b${n}`" class="mjt__tile mjt__tile--back" aria-hidden="true"><i></i></span>
    </template>
    <template v-else>
      <component
        :is="selectable ? 'button' : 'span'"
        v-for="(tile, index) in tiles"
        :key="`${tile}-${index}`"
        :type="selectable ? 'button' : undefined"
        class="mjt__tile"
        :class="[suitClass(tile), {
          'is-selected': selectable && selectedSet.has(index),
          'is-dim': selectable && disabledSet.has(tile),
          'is-highlight': highlightSet.has(tile),
          'is-dragging': drag?.index === index && drag.moved,
          'can-drop': drag?.index === index && drag.ready,
          'is-latest': latest && index === tiles.length - 1
        }]"
        :disabled="selectable ? disabledSet.has(tile) : undefined"
        :aria-pressed="selectable ? selectedSet.has(index) : undefined"
        :aria-label="labelOf(tile)"
        :title="disabledSet.has(tile) ? labelOf(tile) + '（不可打出）' : labelOf(tile)"
        @pointerdown="startDrag($event, index, tile)"
        @pointermove="moveDrag" @pointerup="endDrag"
        @pointercancel="drag = null" @lostpointercapture="drag = null"
        @click="selectable && !$event.detail && emit('toggle', index, tile)"
        :style="drag?.index === index && drag.moved ? { translate: drag.offset } : undefined"
      >
        <TileFace :tile="tile" />
      </component>
    </template>
    <p v-if="size !== 'back' && (!tiles || !tiles.length)" class="mjt__empty">{{ emptyText }}</p>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import TileFace from './TileFace.vue'

const props = defineProps({
  /** 牌编码数组（手牌建议按下标序传入，即后端排好的顺序） */
  tiles: { type: Array, default: () => [] },
  /** 已选中的下标数组（手牌单选时长度为 1） */
  selected: { type: Array, default: () => [] },
  /** 是否可交互（false 时纯展示） */
  selectable: { type: Boolean, default: false },
  /** 不可选的牌编码（如规则禁打的红中：置灰） */
  disabledTiles: { type: Array, default: () => [] },
  /** 高亮的牌编码（听的牌 / 刚打出的牌） */
  highlight: { type: Array, default: () => [] },
  latest: Boolean,
  /** hand=大牌面（手牌） mini=小牌面（弃牌河/副露） tiny=极小（后台审计） back=背面（按 count 张） */
  size: { type: String, default: 'hand' },
  /** back 模式的张数 */
  count: { type: Number, default: 0 },
  emptyText: { type: String, default: '' }
})

const emit = defineEmits(['toggle', 'discard'])
const drag = ref(null)
watch(() => [props.selectable, props.tiles?.join(',')], ([enabled, hand], [, previous]) => {
  if (!enabled || hand !== previous) drag.value = null
})

function startDrag(event, index, tile) {
  if (!props.selectable || !event.isPrimary || event.button !== 0 || props.disabledTiles.includes(tile)) return
  const el = event.currentTarget
  el.setPointerCapture(event.pointerId)
  drag.value = {
    id: event.pointerId, index, tile, x: event.clientX, y: event.clientY,
    threshold: Math.max(40, el.offsetHeight * .85)
  }
}

function moveDrag(event) {
  const state = drag.value
  if (!state || state.id !== event.pointerId) return
  const dx = event.clientX - state.x
  const dy = event.clientY - state.y
  if (!state.moved && Math.hypot(dx, dy) < 9) return
  state.moved = true
  state.offset = dx + 'px ' + dy + 'px'
  state.ready = -dy >= state.threshold && -dy > Math.abs(dx) * .65 &&
    event.clientX >= 0 && event.clientX < innerWidth && event.clientY >= 0
}

function endDrag(event) {
  const state = drag.value
  if (!state || state.id !== event.pointerId) return
  moveDrag(event)
  drag.value = null
  if (!props.selectable || props.disabledTiles.includes(state.tile)) return
  if (state.ready) emit('discard', state.index, state.tile)
  else if (!state.moved) emit('toggle', state.index, state.tile)
}

const selectedSet = computed(() => new Set(props.selected || []))
const disabledSet = computed(() => new Set(props.disabledTiles || []))
const highlightSet = computed(() => new Set(props.highlight || []))

const HONORS = { east: '东风', south: '南风', west: '西风', north: '北风', zhong: '红中', fa: '发财', bai: '白板' }
const SUIT_LABELS = { m: '万', p: '筒', s: '条' }
const NUMERALS = ['一', '二', '三', '四', '五', '六', '七', '八', '九']

function isHonor(tile) {
  return Object.hasOwn(HONORS, tile)
}

function suitClass(tile) {
  if (isHonor(tile)) return `mjt__tile--${tile}`
  const suit = tile.charAt(1)
  return suit === 'm' || suit === 'p' || suit === 's' ? `mjt__tile--${suit}` : ''
}

function labelOf(tile) {
  if (isHonor(tile)) return HONORS[tile]
  const number = Number(tile.charAt(0))
  return `${NUMERALS[number - 1] || tile.charAt(0)}${SUIT_LABELS[tile.charAt(1)] || ''}`
}
</script>

<style scoped>
.mjt {
  --mjt-w: 42px;
  --mjt-gap: 2px;
  --depth: calc(var(--mjt-w) * .12);
  display: flex;
  flex-wrap: wrap;
  align-items: flex-end;
  gap: var(--mjt-gap);
  min-width: 0;
}
.mjt--mini { --mjt-w: 30px; }
.mjt--tiny { --mjt-w: 22px; --mjt-gap: 1px; }
.mjt--back { --mjt-w: 18px; --mjt-gap: 1px; }
.mjt .mjt__tile {
  position: relative;
  display: block;
  flex: none;
  box-sizing: border-box;
  width: var(--mjt-w);
  height: var(--mjt-h, calc(var(--mjt-w) * 1.38));
  margin: 0;
  padding: 0 0 var(--depth);
  user-select: none;
  border: 0;
  border-radius: calc(var(--mjt-w) * .115);
  background: linear-gradient(90deg, #969f90, #d4dbcb 9%, #b9c4b7 91%, #87988e);
  box-shadow: 0 1px 1px #002c27b3, 0 calc(var(--depth) * .6) var(--depth) #00201f66;
  transition: transform .13s ease, box-shadow .13s ease;
}
.mjt__tile > svg {
  border-radius: inherit;
  background: linear-gradient(155deg,#fff 10%,#fffef6 53%,#f0eee2);
  box-shadow: inset 0 0 0 1px #75683c42, inset 0 -2px 2px #cfc9af52, inset 0 2px 2px white;
}
.mjt .mjt__tile--back {
  background: linear-gradient(90deg,#b4c8b9,#faf8e7 10%,#ecead4 90%,#99ad9f);
}
.mjt__tile--back i {
  display: block;
  height: 100%;
  border-radius: inherit;
  background: linear-gradient(163deg,#76e6ba,#21bd93 26%,#0d9f80 85%,#08745f);
  box-shadow: inset 0 0 0 1px #006956, inset 0 2px 2px #ccffef, inset 0 -2px 1px #005a50;
}
.mjt.is-selectable button { cursor: pointer; touch-action: none; }
.mjt.is-selectable button:focus-visible { outline: 3px solid #ffca59; outline-offset: 2px; }
@media (hover:hover) {
  .is-selectable button:not(:disabled,:active,.is-selected):hover { transform: translateY(-5%); }
}
.mjt .mjt__tile.is-selected, .mjt .mjt__tile.is-highlight, .mjt .mjt__tile.is-latest {
  box-shadow: 0 0 0 2px #ffcb52, 0 0 12px #ffcc53aa, 0 4px 6px #001e18aa;
}
.mjt .mjt__tile.is-selected { transform: translateY(-17%); }
.mjt .mjt__tile.is-dragging { z-index: 20; cursor: grabbing; transform: scale(1.1); transition: none; }
.mjt .mjt__tile.can-drop { box-shadow: 0 0 0 3px #ffcb52,0 8px 18px #00201faa; }
.mjt__tile.can-drop::after {
  content: '松手出牌'; position: absolute; bottom: 110%; left: 50%; transform: translateX(-50%);
  padding: 3px 7px; white-space: nowrap; background: #083e36; color: #ffe9ab;
  border-radius: 6px; font: bold 12px/1.5 sans-serif;
}
.mjt__tile.is-highlight > svg { background: #ffd76c; }
@media (prefers-reduced-motion: no-preference) {
  .mjt__tile.is-latest { animation: discard-land .22s ease-out; }
  @keyframes discard-land { from { opacity: .35; transform: translateY(75%) scale(1.45); } }
}
.mjt__tile.is-selected > svg, .mjt__tile.is-latest > svg { background: #fff2b2; }
.mjt .mjt__tile.is-dim { cursor: not-allowed; opacity: 1; }
.mjt__tile.is-dim > svg { background: #dceadf; }
.mjt__empty { margin: 0; color: var(--screen-text-placeholder, #9a9a9a); font-size: 12px; }
@media (prefers-reduced-motion: reduce) {
  .mjt .mjt__tile { transition: none; }
}
</style>
