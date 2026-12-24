<template>
  <!-- 牛马杀卡牌组件（中立位置：门户房间页/历史回放共用；零外部依赖，样式自洽）。
       卡牌数据来自后端注册表（NmsCardVO：code/name/suit/rank/type/slot/description）。
       size="hand" 大牌面可选中上浮；size="mini" 小牌面纯展示；size="tiny" 装备/判定区角标。
       卡牌介绍：桌面悬浮 / 触屏长按弹出纸质风详情卡（替代原生 title 悬浮，2026-09-17） -->
  <div v-bind="$attrs" class="nms-cards" :class="`nms-cards--${size}`" role="group" aria-label="卡牌">
    <button
      v-for="(card, index) in cards"
      :key="card.uid"
      type="button"
      class="nms-cards__card"
      :class="[
        `is-${(card.type || '').toLowerCase()}`,
        {
          'is-red': isRed(card),
          'is-selected': selectable && selectedIds.has(card.uid),
          'is-selectable': selectable
        }
      ]"
      :style="{ zIndex: selectable ? index : undefined }"
      :aria-pressed="selectable ? selectedIds.has(card.uid) : undefined"
      :aria-disabled="!selectable"
      @click="selectable && $emit('toggle', card)"
      @pointerenter="pop.onEnter($event, cardInfo(card))"
      @pointerleave="pop.onLeave($event)"
      @pointerdown="pop.onPress($event, cardInfo(card))"
      @pointermove="pop.onPressMove($event)"
      @pointerup="pop.onRelease()"
      @pointercancel="pop.onRelease()"
      @contextmenu.prevent
    >
      <span class="nms-cards__corner">
        <em class="nms-cards__rank">{{ rankLabel(card) }}</em>
        <i class="nms-cards__suit">{{ suitLabel(card) }}</i>
      </span>
      <span class="nms-cards__name">{{ card.name }}</span>
      <span v-if="size === 'hand'" class="nms-cards__type">{{ typeLabel(card) }}</span>
    </button>
    <p v-if="!cards || !cards.length" class="nms-cards__empty">{{ emptyText }}</p>
  </div>

  <!-- 卡牌详情弹层（Teleport 到 body：不被手牌/出牌区的滚动容器裁剪）。
       ⚠️ 切勿给弹层加 .screen-scope：该作用域类带 min-height:100vh，会把弹层撑成整屏高（2026-09-17 踩坑） -->
  <Teleport to="body">
    <div v-if="pop.detail.value" ref="panelRef" class="nms-card-pop"
         :class="[`is-${(pop.detail.value.data.type || '').toLowerCase()}`,
                  { 'is-below': !pop.detail.value.above }]"
         role="tooltip" aria-live="polite">
      <header class="nms-card-pop__head">
        <strong>{{ pop.detail.value.data.title }}</strong>
        <em class="nms-card-pop__badge">{{ pop.detail.value.data.badge }}</em>
      </header>
      <p class="nms-card-pop__meta">
        <span class="nms-card-pop__suit" :class="{ 'is-red': pop.detail.value.data.red }">
          {{ pop.detail.value.data.suitText }}
        </span>
        <span v-if="pop.detail.value.data.range">攻击范围 {{ pop.detail.value.data.range }}</span>
        <span v-if="pop.detail.value.data.slot">{{ pop.detail.value.data.slot }}</span>
      </p>
      <p class="nms-card-pop__desc">{{ pop.detail.value.data.text }}</p>
    </div>
  </Teleport>
</template>

<script setup>
import { computed } from 'vue'
import { useDetailPop } from './useDetailPop'

defineOptions({ inheritAttrs: false })

const props = defineProps({
  /** NmsCardVO 数组（后端注册表下发） */
  cards: { type: Array, default: () => [] },
  /** 已选中的卡（NmsCardVO 对象数组，选中态上浮） */
  selected: { type: Array, default: () => [] },
  /** 是否可交互 */
  selectable: { type: Boolean, default: false },
  /** hand=大牌面（手牌） mini=出牌展示 tiny=装备/判定区角标 */
  size: { type: String, default: 'hand' },
  emptyText: { type: String, default: '' },
  /** 是否弹出规则详情（默认开；历史回放等纯展示场景可关） */
  showTitle: { type: Boolean, default: true }
})

defineEmits(['toggle'])

/** 卡牌详情弹层（桌面悬浮 / 触屏长按） */
const pop = useDetailPop()
const panelRef = pop.panelRef

const selectedIds = computed(() => new Set((props.selected || []).map((card) => card.uid)))

const SUIT_CHARS = { SPADE: '♠', HEART: '♥', CLUB: '♣', DIAMOND: '♦' }
const RANK_NAMES = { 1: 'A', 11: 'J', 12: 'Q', 13: 'K' }
const TYPE_NAMES = { BASIC: '基本', INSTANT: '锦囊', DELAY: '延时', EQUIPMENT: '装备' }
const SLOT_NAMES = { WEAPON: '武器', ARMOR: '防具', HORSE_DEF: '+1马', HORSE_ATK: '-1马' }

function isRed(card) {
  return card.suit === 'HEART' || card.suit === 'DIAMOND'
}
function rankLabel(card) {
  return RANK_NAMES[card.rank] ?? card.rank
}
function suitLabel(card) {
  return SUIT_CHARS[card.suit] || ''
}
function typeLabel(card) {
  if (card.type === 'EQUIPMENT' && card.slot) return SLOT_NAMES[card.slot] || '装备'
  return TYPE_NAMES[card.type] || ''
}

/** 详情弹层内容（showTitle=false 时不弹） */
function cardInfo(card) {
  if (!props.showTitle) return null
  return {
    title: card.name,
    badge: typeLabel(card),
    type: card.type,
    red: isRed(card),
    suitText: `${suitLabel(card)}${rankLabel(card)}`,
    range: card.range || null,
    slot: card.type === 'EQUIPMENT' && card.slot ? SLOT_NAMES[card.slot] : null,
    text: card.description || ''
  }
}
</script>

<style scoped>
.nms-cards { display:flex;flex-wrap:wrap;align-items:flex-end;gap:6px; }
/* 手牌：可横滚的扇形平铺 */
.nms-cards--hand { flex-wrap:nowrap;overflow-x:auto;padding:6px 4px 10px;scrollbar-width:thin; }
.nms-cards__card {
  position:relative;flex:0 0 auto;width:88px;height:122px;padding:6px 7px;
  display:flex;flex-direction:column;align-items:flex-start;justify-content:flex-end;gap:2px;
  color:#26221b;background:linear-gradient(160deg,#fdfbf4 0%,#f3ecd9 100%);
  border:1px solid #cfc4a8;border-radius:9px;box-shadow:0 2px 5px rgba(30,26,16,.22);
  cursor:default;text-align:left;font-family:'Segoe UI',system-ui,-apple-system,sans-serif;
}
.nms-cards__corner {
  position:absolute;top:5px;left:6px;display:flex;align-items:baseline;gap:2px;line-height:1;
}
.nms-cards__rank { font-style:normal;font-weight:800;font-size:16px; }
.nms-cards__suit { font-style:normal;font-size:13px; }
.nms-cards__name {
  width:100%;overflow:hidden;font-size:14px;font-weight:800;letter-spacing:1px;
  text-overflow:ellipsis;white-space:nowrap;
}
.nms-cards__type { color:#8a8172;font-size:10.5px; }
.nms-cards__card.is-red { color:#b3342a; }
.nms-cards__card.is-instant .nms-cards__name { color:#205295; }
.nms-cards__card.is-instant.is-red .nms-cards__name { color:#b3342a; }
.nms-cards__card.is-delay .nms-cards__name { color:#7a5ea8; }
.nms-cards__card.is-delay.is-red .nms-cards__name { color:#b3342a; }
.nms-cards__card.is-equipment { background:linear-gradient(160deg,#f4f7f2 0%,#e2e9db 100%);border-color:#b7c4ae; }
.nms-cards__card.is-selectable { cursor:pointer;transition:transform .13s ease,box-shadow .13s ease,border-color .13s ease; }
.nms-cards__card.is-selectable:hover { transform:translateY(-8px); }
.nms-cards__card.is-selected {
  transform:translateY(-16px);
  border-color:#b3342a;box-shadow:0 10px 20px rgba(179,52,42,.4);
}
/* mini：桌面出牌/结算展示 */
.nms-cards--mini { gap:0;flex-wrap:wrap; }
.nms-cards--mini .nms-cards__card { width:64px;height:88px;margin-left:-18px;padding:5px 6px;border-radius:7px; }
.nms-cards--mini .nms-cards__card:first-child { margin-left:0; }
.nms-cards--mini .nms-cards__name { font-size:11.5px;letter-spacing:0; }
.nms-cards--mini .nms-cards__type { display:none; }
.nms-cards--mini .nms-cards__rank { font-size:13px; }
.nms-cards--mini .nms-cards__suit { font-size:11px; }
/* tiny：装备区/判定区角标 */
.nms-cards--tiny { gap:4px; }
.nms-cards--tiny .nms-cards__card { width:44px;height:60px;padding:3px 4px;border-radius:6px;box-shadow:0 1px 2px rgba(30,26,16,.18); }
.nms-cards--tiny .nms-cards__name { font-size:10px;letter-spacing:0; }
.nms-cards--tiny .nms-cards__type { display:none; }
.nms-cards--tiny .nms-cards__corner { top:2px;left:3px;gap:1px; }
.nms-cards--tiny .nms-cards__rank { font-size:10px; }
.nms-cards--tiny .nms-cards__suit { font-size:9px; }
.nms-cards__empty { margin:6px 0 0;color:#9a938a;font-size:12.5px; }
.nms-cards__card[aria-disabled="true"] { cursor:default; }
/* 触屏长按预览：禁掉文本选择与系统长按菜单 */
.nms-cards__card { -webkit-touch-callout:none;user-select:none; }

/* ============ 卡牌详情弹层（纸质风，与牌面同款配色；展示性浮层，不拦截点击） ============
   尺寸口径：宽度上限 240px，高度完全由内容撑开（内容多高就多高，不设固定高） */
.nms-card-pop {
  position:fixed;z-index:9100;width:min(240px,calc(100vw - 20px));padding:9px 11px 10px;
  color:#26221b;background:linear-gradient(160deg,#fdfbf4 0%,#f3ecd9 100%);
  border:1px solid #cfc4a8;border-radius:11px;box-shadow:0 12px 30px rgba(30,26,16,.28);
  font-family:'Segoe UI',system-ui,-apple-system,sans-serif;pointer-events:none;
}
.nms-card-pop::after {
  content:'';position:absolute;left:var(--pop-caret,50%);bottom:-5px;width:9px;height:9px;
  background:#f5eddb;border-right:1px solid #cfc4a8;border-bottom:1px solid #cfc4a8;
  transform:translateX(-50%) rotate(45deg);
}
.nms-card-pop.is-below::after {
  bottom:auto;top:-5px;border:0;border-left:1px solid #cfc4a8;border-top:1px solid #cfc4a8;
}
.nms-card-pop__head { display:flex;align-items:center;gap:7px; }
.nms-card-pop__head strong { color:#26221b;font-size:13.5px;letter-spacing:.3px; }
.nms-card-pop__badge {
  margin-left:auto;padding:1px 6px;border-radius:999px;color:#fff;background:#8a6d1a;
  font-size:10px;font-style:normal;font-weight:700;white-space:nowrap;
}
.nms-card-pop__meta { display:flex;align-items:center;gap:8px;margin:4px 0 0;color:#8a8172;font-size:11px; }
.nms-card-pop__suit { color:#26221b;font-weight:800; }
.nms-card-pop__suit.is-red { color:#b3342a; }
.nms-card-pop__desc {
  margin:5px 0 0;padding-top:6px;border-top:1px dashed #ddd2b6;
  color:#3d372c;font-size:12px;line-height:1.6;word-break:break-word;
}
:where(html:not([data-portal-theme='porcelain'])) .nms-card-pop.is-instant .nms-card-pop__badge { background:#205295; }
:where(html:not([data-portal-theme='porcelain'])) .nms-card-pop.is-delay .nms-card-pop__badge { background:#7a5ea8; }
:where(html:not([data-portal-theme='porcelain'])) .nms-card-pop.is-equipment .nms-card-pop__badge { background:#3d7a44; }
html[data-portal-theme='porcelain'] .nms-card-pop__desc { border-color:var(--portal-hairline); }

@media (max-width: 768px) {
  .nms-cards--hand .nms-cards__card { width:64px;height:90px; }
  .nms-cards__name { font-size:11.5px; }
  .nms-cards__type { display:none; }
}
</style>
