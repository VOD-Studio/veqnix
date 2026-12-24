<template>
  <!--
    五子棋棋盘组件（中立位置：门户对战房间/历史回放与后台审计详情共用）。
    零外部依赖：不引 screen 的 --screen-* 变量、不引 Element Plus，样式全部 scoped 自洽。
    board 为二维数组（0 空 1 黑 2 白），与后端 GameRuleService 棋盘编码一致。
  -->
  <div class="gomoku-board" :class="{ 'is-interactive': interactive, 'gomoku-board--portal': portalAppearance, 'is-room': fitRoom, 'preview-white': previewColor === 2 }" :style="boardStyle" role="grid"
       :aria-label="`五子棋棋盘（${size}×${size}）`">
    <div ref="grid" class="gomoku-board__inner" :class="{ 'is-aiming': aim }"
         @pointermove="track" @pointerup="release" @pointercancel="cancel" @lostpointercapture.self="cancel">
      <div v-for="(row, y) in board" :key="y" class="gomoku-board__row" role="row">
        <button v-for="(cell, x) in row" :key="x" type="button" class="gomoku-board__cell" role="gridcell"
                :aria-label="`(${x + 1}, ${y + 1})`" :disabled="!interactive || (fitRoom && cell !== 0)"
                @pointerdown="start($event, x, y)"
                @click="interactive && (!fitRoom || !$event.detail) && $emit('place', { x, y })">
          <span v-if="aim?.x === x && aim.y === y" class="gomoku-board__aim" aria-hidden="true"></span>
          <span v-if="isStar(x, y)" class="gomoku-board__star"></span>
          <span v-if="cell === 1 || cell === 2" class="gomoku-board__stone"
                :class="cell === 1 ? 'is-black' : 'is-white'">
            <i v-if="isLast(x, y)" class="gomoku-board__last"></i>
          </span>
        </button>
      </div>
    </div>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'

const props = defineProps({
  /** 二维数组棋盘（0 空 1 黑 2 白）；行=y 列=x，与后端编码一致 */
  board: { type: Array, required: true },
  /** 最后一手 { x, y }（高亮） */
  lastMove: { type: Object, default: null },
  /** 允许点击落子（false 时纯展示：历史/后台/非本人回合） */
  interactive: { type: Boolean, default: false },
  fitRoom: Boolean,
  previewColor: Number,
  pending: Object,
  portalAppearance: { type: Boolean, default: false },
  /** 渲染尺寸（px，正方形；移动端由外层 transform/宽度约束缩放） */
  sizePx: { type: Number, default: 420 }
})

const emit = defineEmits(['place'])

const size = computed(() => props.board.length || 15)

const boardStyle = computed(() => props.fitRoom ? { '--points': size.value } : ({ '--gomoku-cell': `${Math.floor(props.sizePx / size.value)}px` }))

const grid = ref(null)
const pointer = ref(null)
const hovering = ref(null)
const aim = computed(() => props.interactive && (pointer.value === null ? props.pending : hovering.value))
watch(() => props.interactive, enabled => { if (!enabled) cancel() })

function start(event, x, y) {
  if (!props.fitRoom || !props.interactive || !event.isPrimary || event.button !== 0) return
  grid.value.setPointerCapture(event.pointerId)
  pointer.value = event.pointerId
  hovering.value = { x, y }
}

function track(event) {
  if (pointer.value !== event.pointerId) return
  const bounds = grid.value.getBoundingClientRect()
  const x = Math.floor((event.clientX - bounds.left) * size.value / bounds.width)
  const y = Math.floor((event.clientY - bounds.top) * size.value / bounds.height)
  hovering.value = props.board[y]?.[x] === 0 ? { x, y } : null
}

function release(event) {
  if (event.pointerId !== pointer.value) return
  track(event)
  const point = hovering.value
  cancel()
  if (point && props.interactive) emit('place', point)
}

function cancel() {
  pointer.value = null
  hovering.value = null
}

// 天元与四星位（15 路棋盘惯例）
const stars = computed(() => {
  if (size.value !== 15) return []
  const c = 7
  const o = 3
  return [[c, c], [o, o], [size.value - 1 - o, o], [o, size.value - 1 - o], [size.value - 1 - o, size.value - 1 - o]]
})

function isStar(x, y) {
  return stars.value.some(([sx, sy]) => sx === x && sy === y)
}

function isLast(x, y) {
  return props.lastMove && Number(props.lastMove.x) === x && Number(props.lastMove.y) === y
}
</script>

<style scoped>
.gomoku-board {
  display: inline-block;
  padding: 10px;
  background: linear-gradient(135deg, #dcb35c 0%, #d3a24b 55%, #c99a44 100%);
  border: 1px solid #a97e33;
  border-radius: 8px;
  box-shadow: inset 0 0 18px rgba(120, 80, 20, 0.28), 0 6px 18px rgba(26, 26, 26, 0.14);
  line-height: 0;
}

.gomoku-board__inner { display: flex; flex-direction: column; }

.gomoku-board__row { display: flex; }

.gomoku-board__cell {
  position: relative;
  width: var(--gomoku-cell);
  height: var(--gomoku-cell);
  padding: 0;
  background:
    linear-gradient(to right, transparent calc(50% - .5px), var(--gomoku-grid-line, rgba(70, 45, 10, .55)) calc(50% - .5px) calc(50% + .5px), transparent calc(50% + .5px)),
    linear-gradient(to bottom, transparent calc(50% - .5px), var(--gomoku-grid-line, rgba(70, 45, 10, .55)) calc(50% - .5px) calc(50% + .5px), transparent calc(50% + .5px));
  border: 0;
  cursor: default;
}

.gomoku-board.is-interactive .gomoku-board__cell:not(:disabled) { cursor: pointer; }
.gomoku-board.is-interactive .gomoku-board__cell:not(:disabled):hover::after {
  content: '';
  position: absolute;
  inset: 18%;
  border-radius: 50%;
  background: var(--gomoku-hover, rgba(30, 22, 6, .22));
}

.gomoku-board__star {
  position: absolute;
  top: 50%;
  left: 50%;
  width: 7px;
  height: 7px;
  background: var(--gomoku-star, #46351a);
  border-radius: 50%;
  transform: translate(-50%, -50%);
}

.gomoku-board__stone {
  position: absolute;
  inset: 6%;
  display: block;
  border-radius: 50%;
}

.gomoku-board__stone.is-black {
  background: radial-gradient(circle at 33% 30%, #6b6b6b 0%, #2a2a2a 45%, #060606 100%);
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.5);
}

.gomoku-board__stone.is-white {
  background: radial-gradient(circle at 33% 30%, #ffffff 0%, #f2ede2 55%, #cfc7b4 100%);
  box-shadow: 0 1px 2px rgba(0, 0, 0, 0.4);
}

/* 最后一手标记：反色小方点，黑白子上都可见 */
.gomoku-board__last {
  position: absolute;
  top: 50%;
  left: 50%;
  width: 26%;
  height: 26%;
  border-radius: 2px;
  transform: translate(-50%, -50%) rotate(45deg);
}

.gomoku-board__stone.is-black .gomoku-board__last { background: #f5f0e4; }
.gomoku-board__stone.is-white .gomoku-board__last { background: #1c1c1c; }

.gomoku-board--portal {
  --gomoku-grid-line: #776850;
  --gomoku-star: #534834;
  --gomoku-hover: #63452542;
  background: var(--portal-paper-texture, none) #e5d6b6;
  border-color: #9a8563;
  border-radius: 5px;
  box-shadow: inset 0 0 0 3px #eee2c6, 0 4px 12px #392b191c;
}

.gomoku-board--portal.is-interactive .gomoku-board__cell:focus-visible {
  z-index: 1;
  outline: 2px solid var(--portal-accent, #a23e2d);
  outline-offset: -2px;
  border-radius: 3px;
}

html[data-portal-theme='tech'] .gomoku-board--portal {
  --gomoku-grid-line: #47768b;
  --gomoku-star: #7bc4cf;
  --gomoku-hover: #74d7e168;
  background: #122e3e;
  border-color: #47768b;
  border-radius: 7px;
  box-shadow: inset 0 0 0 3px #173a4e, 0 4px 12px #03090d4d;
}

html[data-portal-theme='tech'] .gomoku-board--portal .gomoku-board__stone.is-black {
  background: #09151f;
  box-shadow: inset 0 0 0 1px #8aabb9, 0 1px 2px #020609;
}

html[data-portal-theme='tech'] .gomoku-board--portal .gomoku-board__stone.is-white {
  background: #d9eef3;
  box-shadow: inset 0 0 0 1px #fff, 0 1px 2px #020609;
}

/* 对局按实际容器排满交点，回放与审计仍按 sizePx 排版。 */
.gomoku-board.is-room {
  --gomoku-grid-line: #64421b;
  --gomoku-star: #493018;
  display: block; width: 100%; height: 100%; position: relative; isolation: isolate;
  padding: 2.25%; border: 1px solid #4c2912; border-radius: 1.8%;
  background: linear-gradient(120deg,#ffe4a2,#e9ab5b 57%,#eebc75);
  box-shadow: inset 0 0 0 3px #f4b96f, inset 0 0 0 5px #96602f, inset 0 0 0 7px #f9d492,
    inset 0 0 20px #8d481caa, 0 5px 0 #78421e,0 10px 23px #10231f6b;
}
.gomoku-board.is-room::before {
  content: ""; position: absolute; inset: 6px; z-index: -1; opacity: .35; mix-blend-mode: multiply;
  background: url("data:image/svg+xml,%3Csvg xmlns='http://www.w3.org/2000/svg' width='460' height='640'%3E%3Cfilter id='g'%3E%3CfeTurbulence type='fractalNoise' baseFrequency='.09 .004' numOctaves='4' stitchTiles='stitch'/%3E%3CfeColorMatrix type='saturate' values='0'/%3E%3C/filter%3E%3Cpath fill='%23fff' filter='url(%23g)' d='M0 0H460V640H0Z'/%3E%3C/svg%3E");
}
.is-room .gomoku-board__inner { height: 100%; position: relative; }
.is-room .gomoku-board__inner::before {
  content: ""; position: absolute; inset: calc(50% / var(--points));
  outline: 1.5px solid var(--gomoku-grid-line);
  background:
    linear-gradient(to right,var(--gomoku-grid-line) 1px,transparent 1px) 0 0 / calc(100% / (var(--points) - 1)) 100%,
    linear-gradient(to bottom,var(--gomoku-grid-line) 1px,transparent 1px) 0 0 / 100% calc(100% / (var(--points) - 1));
}
.is-room .gomoku-board__row { flex: 1; min-height: 0; }
.is-room .gomoku-board__cell { flex: 1; min-width: 0; width: auto; height: auto; background: transparent; opacity: 1; touch-action: none; }
.is-room .gomoku-board__cell:focus-visible { outline: 2px solid #a7311b; outline-offset: -1px; }
.is-room .gomoku-board__star { width: 19%; height: 19%; }
.is-room .gomoku-board__stone { inset: 4%; }
.is-room .gomoku-board__stone.is-black {
  background: radial-gradient(ellipse at 33% 21%,#777e84,#34383f 22%,#14171a 48%,#020305 77%,#464441);
  box-shadow: inset 0 -2px 3px #000b,1px 3px 4px #42200d88;
}
.is-room .gomoku-board__stone.is-white {
  background: radial-gradient(ellipse at 33% 21%,white 12%,#fbfaf4 40%,#ebe9e2 59%,#b8b7ae 82%,#f5f3e5);
  box-shadow: inset 0 -1px 2px #73644f99,1px 3px 4px #42200d77;
}
.is-room .gomoku-board__stone .gomoku-board__last {
  background: #e63525; border-radius: 50%; box-shadow: 0 0 0 1px #fff8de;
}
.is-room.is-interactive .gomoku-board__cell:not(:disabled):hover::after {
  background: #13141566; inset: 8%; border: 1px solid #35210899;
}
.is-room.preview-white.is-interactive .gomoku-board__cell:not(:disabled):hover::after { background: #fffc; }
.gomoku-board__aim {
  position: absolute; inset: 5%; border-radius: 50%; pointer-events: none; z-index: 2;
  background: #191c21ba; box-shadow: 0 0 0 2px #fff9db, 0 0 0 4px #a83d18;
}
.preview-white .gomoku-board__aim { background: #fffefaed; }
.gomoku-board__aim::before,.gomoku-board__aim::after {
  content: ''; position: absolute; left: 50%; top: 50%; transform: translate(-50%,-50%);
  width: 180%; height: 2px; background: #b23418;
}
.gomoku-board__aim::after { width: 2px; height: 180%; }
.is-room .is-aiming .gomoku-board__cell:hover::after { content: none; }
@media (hover: none) {
  .is-room.is-interactive .gomoku-board__cell:not(:disabled):hover::after { content: none; }
}
</style>
