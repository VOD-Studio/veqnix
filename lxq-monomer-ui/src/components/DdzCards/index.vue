<template>
  <!-- 斗地主牌组组件（中立位置：门户房间页/历史回放/后台审计抽屉共用；零外部依赖，样式自洽）。
       牌编码与后端 DdzRuleEngine 一致：cardId = deck*54 + seq；seq 0~51 四花色 3..2，52 小王 53 大王。
       仿真实扑克：点数+花色固定在牌面左上角，重叠只压牌身——任何张数的牌，角标始终完整可读
       （欢乐斗地主式扇形平铺）。size="hand" 大牌面可选中上浮；size="mini" 小牌面纯展示 -->
  <div ref="rootRef" class="ddz-cards" :class="[`ddz-cards--${size}`, table && {
         'on-table': true, 'many-cards': count > 20, 'long-hand': count > 12, 'sequence': count > 8
       }]"
       :style="table && count ? { '--count': count, '--half': Math.ceil(count / 2) } : undefined" role="group" aria-label="扑克牌"
       @pointermove="onPointerMove" @pointerup="finishPointer" @pointercancel="gesture = null" @lostpointercapture.self="gesture = null">
    <button
      v-for="(card, index) in cards"
      :key="card"
      type="button"
      class="ddz-cards__card"
      :class="{
        'is-red': isRed(card),
        'is-selected': selectable && selectedIds.has(card),
        'is-selectable': selectable,
        'is-lifted': gesture?.ready && selectedIds.has(card),
        'is-joker': isJoker(card),
        'is-ten': rankOf(card) === 10
      }"
      :style="{ zIndex: selectable ? index : undefined }"
      :disabled="!selectable"
      :aria-pressed="selectable ? selectedIds.has(card) : undefined"
      :aria-label="suitLabel(card) + rankLabel(card)"
      :data-card-id="card"
      @pointerdown="startPointer($event, card)"
      @click="onClick($event, card)"
    >
      <span class="ddz-cards__corner">
        <em class="ddz-cards__rank">{{ rankLabel(card) }}</em>
        <i class="ddz-cards__suit">{{ suitLabel(card) }}</i>
      </span>
      <svg v-if="table && isJoker(card)" class="ddz-cards__joker" viewBox="0 0 60 58" aria-hidden="true" fill="currentColor">
        <path d="M14 45Q14 21 4 25Q11 12 23 24Q22 13 30 6Q39 13 37 24Q50 12 56 25Q46 21 46 45Q30 37 14 45M15 48Q30 42 45 48L44 54Q30 49 16 54Z"/>
        <circle cx="30" cy="6" r="4"/><circle cx="5" cy="28" r="4"/><circle cx="55" cy="28" r="4"/>
      </svg>
      <span v-else class="ddz-cards__center">{{ suitLabel(card) || '★' }}</span>
    </button>
    <span v-if="gesture?.ready" class="ddz-cards__drop" :class="{ 'is-error': drop?.error }">
      {{ drop?.error || '松手出牌 · 拉回取消' }}
    </span>
    <p v-if="!cards || !cards.length" class="ddz-cards__empty">{{ emptyText }}</p>
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'

const props = defineProps({
  table: Boolean,
  canPlay: Boolean,
  evaluatePick: Function,
  turn: String,
  /** 牌 ID 数组（后端编码，建议按 rank 升序传入） */
  cards: { type: Array, default: () => [] },
  /** 已选中的牌 ID 数组（选中态上浮） */
  selected: { type: Array, default: () => [] },
  /** 是否可交互（false 时纯展示） */
  selectable: { type: Boolean, default: false },
  /** hand=大牌面（手牌扇形平铺） mini=小牌面（桌面出牌/回放） */
  size: { type: String, default: 'hand' },
  emptyText: { type: String, default: '' }
})

const emit = defineEmits(['pick', 'drag-play'])
const count = computed(() => props.cards?.length ?? 0)
const rootRef = ref(null)
const gesture = ref(null)
const drop = computed(() => {
  const g = gesture.value
  if (!g?.ready) return null
  return props.evaluatePick?.(g.preview, g.adding && g.initial.length <= 1)
})
const selectedIds = computed(() => new Set(drop.value?.cards ?? gesture.value?.preview ?? props.selected ?? []))
watch(() => [props.cards?.join(','), props.selectable, props.turn], (next, last) => {
  if (next.some((v, i) => v !== last[i])) gesture.value = null
})

function startPointer(event, card) {
  if (!props.selectable || !event.isPrimary || event.button !== 0) return
  event.preventDefault()
  const root = rootRef.value
  root.setPointerCapture(event.pointerId)
  const initial = [...props.selected]
  gesture.value = {
    id: event.pointerId, first: props.cards.indexOf(card), x: event.clientX, y: event.clientY,
    initial, adding: !initial.includes(card), top: root.getBoundingClientRect().top,
    threshold: Math.max(45, event.currentTarget.offsetHeight * .55)
  }
  onPointerMove(event)
}

// 按起止下标取整段。即使浏览器合并了移动事件，中间牌也不会丢失。
function onPointerMove(event) {
  const g = gesture.value
  if (!g || g.id !== event.pointerId) return
  const { clientX: x, clientY: y } = event
  const el = document.elementFromPoint(x, y)?.closest('[data-card-id]')
  const dy = g.y - y
  // 双行手牌向上穿过第一行时保留原牌组，只有划出整个牌区才允许打出。
  if (g.vertical == null && (Math.abs(x - g.x) > 9 || Math.abs(dy) > 9)) {
    g.vertical = dy > Math.abs(x - g.x)
  }
  if (!g.vertical && el && rootRef.value.contains(el)) g.last = props.cards.indexOf(Number(el.dataset.cardId))
  const end = g.last ?? g.first
  g.range = props.cards.slice(Math.min(g.first, end), Math.max(g.first, end) + 1)
  g.ready = props.canPlay && dy >= g.threshold && y < g.top && y >= 0 && x >= 0 && x < innerWidth
  if (g.ready) g.wasReady = true
  const set = new Set(g.initial)
  if (g.adding) g.range.forEach(card => set.add(card))
  else if (!g.ready && !g.vertical) g.range.forEach(card => set.delete(card))
  g.preview = props.cards.filter(card => set.has(card))
}

function finishPointer(event) {
  const g = gesture.value
  if (!g || g.id !== event.pointerId) return
  onPointerMove(event)
  const result = drop.value
  gesture.value = null
  if (!props.selectable || ((g.vertical || g.wasReady) && !g.ready)) return
  if (result) {
    emit('pick', result.cards, false)
    if (!result.error) emit('drag-play')
    return
  }
  emit('pick', g.preview, g.adding && g.initial.length <= 1)
}

function onClick(event, card) {
  if (!props.selectable || event.detail !== 0) return
  const adding = !props.selected.includes(card)
  emit('pick', adding ? [...props.selected, card] : props.selected.filter(id => id !== card),
    adding && props.selected.length === 1)
}

// ---- 牌编码解读（与后端 DdzRuleEngine 同一套） ----
const RANK_NAMES = [null, null, null, '3', '4', '5', '6', '7', '8', '9', '10', 'J', 'Q', 'K', 'A', '2', '小王', '大王']
const SUIT_CHARS = ['♦', '♣', '♥', '♠']

function seqOf(card) { return ((Number(card) || 0) % 54 + 54) % 54 }
function rankOf(card) { const seq = seqOf(card); return seq < 52 ? Math.floor(seq / 4) + 3 : seq - 52 + 16 }
function suitOf(card) { const seq = seqOf(card); return seq < 52 ? seq % 4 : -1 }
function rankLabel(card) { return RANK_NAMES[rankOf(card)] || '' }
function suitLabel(card) { const suit = suitOf(card); return suit >= 0 ? SUIT_CHARS[suit] : '' }
function isRed(card) { const suit = suitOf(card); return suit === 0 || suit === 2 || rankOf(card) === 17 }
function isJoker(card) { return rankOf(card) >= 16 }
</script>

<style scoped>
.ddz-cards { display:flex;flex-wrap:wrap;align-items:flex-end;gap:5px; }
/* 手牌：扇形平铺——重叠只压牌身、每张露出 25px 角标条（点数+花色完整可读）；超长手牌横向滚动 */
.ddz-cards--hand { flex-wrap:nowrap;gap:0;overflow-x:auto;padding:38px 6px 8px;scrollbar-width:thin;user-select:none;touch-action:pan-y; }
.ddz-cards--hand .ddz-cards__card { margin-left:-33px; }
.ddz-cards--hand .ddz-cards__card:first-child { margin-left:0; }
.ddz-cards__card {
  position:relative;flex:0 0 auto;width:58px;height:84px;
  color:#20242b;background:#fdfcf8;border:1px solid #d5cfbe;border-radius:7px;
  box-shadow:0 1px 3px rgba(20,20,20,.2);cursor:default;
  font-family:'Segoe UI',system-ui,-apple-system,sans-serif;
}
/* 左上角标：点数在上花色在下，固定宽度=重叠露出量，保证任意张数下完整可见 */
.ddz-cards__corner {
  position:absolute;top:3px;left:1px;width:24px;
  display:flex;flex-direction:column;align-items:center;gap:0;line-height:1;
}
.ddz-cards__rank { font-style:normal;font-weight:800;font-size:17px;letter-spacing:-.5px;white-space:nowrap; }
.ddz-cards__suit { font-style:normal;font-size:13px;line-height:1.1; }
.ddz-cards__center { position:absolute;inset:0;display:grid;place-items:center;font-size:26px;opacity:.22;pointer-events:none; }
.ddz-cards__card.is-red { color:#c0392b; }
.ddz-cards__card.is-joker { color:#1f3d8f; }
.ddz-cards__card.is-joker.is-red { color:#c0392b; }
.ddz-cards__card.is-selectable { cursor:pointer;transition:transform .13s ease,box-shadow .13s ease,border-color .13s ease; }
/* 悬停微抬/选中大幅抬出扇面——层叠保持 DOM 序（后牌压前牌）：抬起牌露出的上半身可见，
   右邻牌的角标也始终可见（选中牌不再抬 z-index 压住邻牌角标） */
.ddz-cards__card.is-selectable:hover { transform:translateY(-8px); }
.ddz-cards__card.is-selected {
  transform:translateY(-38px) scale(1.05);
  box-shadow:0 10px 20px rgba(179,52,42,.42);
  border-color:#b3342a;
}
/* 小牌面：桌面出牌/回放——同样只露角标条 */
.ddz-cards--mini { gap:0;flex-wrap:wrap; }
.ddz-cards--mini .ddz-cards__card { width:32px;height:46px;margin-left:-14px;border-radius:5px;box-shadow:0 1px 1px rgba(20,20,20,.14); }
.ddz-cards--mini .ddz-cards__card:first-child { margin-left:0; }
.ddz-cards--mini .ddz-cards__corner { top:2px;left:1px;width:17px; }
.ddz-cards--mini .ddz-cards__rank { font-size:13px;letter-spacing:-1px; }
.ddz-cards--mini .ddz-cards__suit { font-size:10px; }
.ddz-cards--mini .ddz-cards__center { display:none; }
.ddz-cards__empty { margin:6px 0 0;color:#9a938a;font-size:13px; }
.ddz-cards__card:disabled { opacity:1; }

/* 手机端：手牌收小（地主 20 张也一屏放下不横滚），角标条同比收窄 */
@media (max-width: 480px) {
  .ddz-cards--hand { padding:28px 2px 5px; }
  .ddz-cards--hand .ddz-cards__card { width:42px;height:60px;margin-left:-25px; }
  .ddz-cards__corner { top:2px;width:17px; }
  .ddz-cards__rank { font-size:13px;letter-spacing:-1px; }
  .ddz-cards__suit { font-size:9.5px; }
  .ddz-cards__center { font-size:16px; }
  .ddz-cards__card.is-selected { transform:translateY(-26px) scale(1.04); }
  .ddz-cards--mini .ddz-cards__card { width:26px;height:37px;margin-left:-11px; }
  .ddz-cards--mini .ddz-cards__corner { width:14px; }
  .ddz-cards--mini .ddz-cards__rank { font-size:11px; }
  .ddz-cards--mini .ddz-cards__suit { font-size:8.5px; }
}

/* 牌桌单独适配，历史与审计仍沿用小牌组。每列露出完整角标，末列保留整张。 */
.ddz-cards.on-table {
  --columns: var(--count, 1);
  --card: min(9.5cqw,14.2cqh,132px);
  --step: min(calc(var(--card) * .52),calc((94cqw - var(--card)) / max(1,var(--columns) - 1)));
  --rank: min(calc(var(--step) * .8),calc(var(--card) * .36));
  --lift: calc(var(--card) * .29);
  display: grid; grid-template-columns: repeat(var(--columns),var(--step));
  width: max-content; padding: var(--lift) calc(var(--card) - var(--step)) 0 0;
  overflow: visible; gap: 0; touch-action: none;
}
.on-table.ddz-cards--mini {
  --card: min(5.3cqw,9cqh,72px);
  --step: min(calc(var(--card) * .55),calc((var(--spread,40cqw) - var(--card)) / max(1,var(--columns) - 1)));
  --lift: 0px;
}
.ddz-cards.on-table .ddz-cards__card {
  display: block; margin: 0; padding: 0; width: var(--card); height: calc(var(--card) * 1.39);
  color: #252026; border-radius: calc(var(--card) * .09); border: 1px solid #d8cdba;
  box-shadow: -1px 2px 4px #10234840,0 2px 0 #9daac1;
  background: linear-gradient(160deg,#fff 50%,#fbf5ea);
}
.ddz-cards.on-table .ddz-cards__card.is-red { color: #b31829; }
.ddz-cards.on-table .ddz-cards__corner {
  top: 5%; left: 0; width: calc(var(--step) - 1px); font-family: 'Arial',sans-serif;
}
.on-table .ddz-cards__rank { font-size: var(--rank); letter-spacing: -.06em; line-height: 1.08; }
.on-table .is-ten .ddz-cards__rank { transform: scaleX(.87); }
.on-table .ddz-cards__suit { font-size: calc(var(--rank) * 1.04); font-family: Georgia,serif; }
.on-table .is-joker .ddz-cards__rank {
  writing-mode: vertical-rl; font-size: calc(var(--rank) * .83); letter-spacing: .05em;
}
.on-table .ddz-cards__center {
  display: block; inset: auto 7% 5% auto; font: calc(var(--card) * .68)/1 Georgia,serif; opacity: .95;
}
.on-table .ddz-cards__joker { position: absolute; width: 64%; bottom: 6%; right: 5%; }
.on-table .ddz-cards__card:not(:last-child) :is(.ddz-cards__center,.ddz-cards__joker) { opacity: .12; }
.on-table .ddz-cards__card.is-selectable:hover { transform: translateY(-4%); }
.on-table .ddz-cards__card.is-selectable.is-selected {
  transform: translateY(calc(-1 * var(--lift))); background: linear-gradient(155deg,#fffacb,#ffd475);
  border-color: #e69a12; box-shadow: 0 0 0 1px #ffcf59,0 6px 12px #27141677;
}
.on-table .ddz-cards__card.is-selectable.is-selected.is-lifted {
  transform: translateY(calc(-1 * var(--lift) - 12px));
  box-shadow: 0 0 0 2px #fff6aa, 0 0 22px #ffd353;
}
.ddz-cards__drop {
  position: absolute; bottom: 102%; left: 50%; transform: translateX(-50%); z-index: 40;
  background: #39171c; color: #ffe9a8; border: 1px solid #e7b64a; padding: 4px 12px;
  border-radius: 20px; white-space: nowrap; font: 600 13px/1.4 sans-serif; pointer-events: none;
}
.ddz-cards__drop.is-error { background: #762116; border-color: #ff9976; color: white; }
.on-table .ddz-cards__card:focus-visible { outline: 3px solid #ffbc34; outline-offset: -3px; }
.on-table.ddz-cards--mini.long-hand { --columns: var(--half); row-gap: 2px; --card: min(4cqw,5.4cqh,52px); }
@container (max-width: 720px) and (height > 410px) {
  .on-table.ddz-cards--hand.many-cards { --columns: var(--half); row-gap: var(--lift); }
}
@container (max-width: 720px) {
  .on-table.ddz-cards--mini { --card: min(8cqw,8cqh); }
  .on-table.ddz-cards--mini.sequence { --columns: var(--half); row-gap: 2px; --card: min(5cqw,5cqh); }
}
@container (max-width: 500px) {
  .on-table.ddz-cards--hand { --card: min(14.5cqw,11.2cqh); --lift: calc(var(--card) * .24); }

}
@container (max-width: 460px) and (min-height: 410px) {
  .on-table.ddz-cards--hand.long-hand { --columns: var(--half); row-gap: var(--lift); }
  .on-table.ddz-cards--hand.many-cards { --card: min(14cqw,9.4cqh); }
}
@container (max-height: 410px) {
  .on-table.ddz-cards--hand { --columns: var(--count); --card: min(8cqw,15cqh); }
}
@media (prefers-reduced-motion: reduce) {
  .on-table .ddz-cards__card { transition: none; }
}
</style>
