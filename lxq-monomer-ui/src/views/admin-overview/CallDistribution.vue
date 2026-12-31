<template>
  <div class="distribution">
    <div class="distribution-arch" role="img" :aria-label="chartLabel">
      <span
        v-for="(dot, index) in dots" :key="index" class="distribution-dot"
        :data-tone="dot.item?.tone || 'empty'"
        :data-muted="Boolean(activeItem && activeItem !== dot.item)"
        :style="{ '--x': `${dot.x}%`, '--y': `${dot.y}%`, '--size': `${dot.size}%`, '--shade': dot.shade }"
        aria-hidden="true"
      ></span>
      <div class="distribution-total" aria-hidden="true">
        <span>{{ activeItem?.label || '累计调用' }}</span>
        <strong>{{ total === null ? '—' : formatCount(activeItem?.count ?? total) }}</strong>
      </div>
    </div>
    <ul v-if="items.length" class="distribution-legend" aria-label="用户调用占比" @pointerleave="hovered = null"
        v-sliding-highlight="{ items: 'button', selected: 'button[aria-pressed=true]' }">
      <li v-for="item in items" :key="item.key">
        <button
          type="button" :aria-pressed="item === selectedItem"
          @pointerenter="hovered = item" @focus="focusItem(item, $event)" @blur="focused = null" @click="toggle(item)"
        >
          <span class="distribution-key" :data-tone="item.tone" aria-hidden="true"></span>
          <span class="distribution-user" :title="item.label"><YunduAvatar v-if="yundu && item.key !== 'other'" :src="item.avatar" :name="item.label" :account="item.label" :size="23" />{{ item.label }}</span>
          <span class="distribution-value">{{ formatCount(item.count) }}</span>
          <span class="distribution-percent">{{ formatShare(item.count) }}</span>
        </button>
      </li>
    </ul>
    <p v-else class="distribution-empty" role="status">{{ description }}</p>
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduAvatar from '@/layout/components/YunduAvatar.vue'
import { computed, shallowRef, watch } from 'vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { numeric } from './data'

const props = defineProps({
  rows: { type: Array, default: null },
  description: { type: String, default: '暂无调用记录' }
})

const yundu = useYundu()
const colors = ['ink', 'accent', 'jade']
const countFormat = new Intl.NumberFormat('zh-CN')
const shareFormat = new Intl.NumberFormat('zh-CN', { style: 'percent', minimumFractionDigits: 1, maximumFractionDigits: 1 })
const formatCount = (value) => countFormat.format(value)
const formatShare = (value) => shareFormat.format(total.value > 0 ? value / total.value : 0)
const hovered = shallowRef(null)
const focused = shallowRef(null)
const selectedItem = shallowRef(null)
const activeItem = computed(() => hovered.value || focused.value || selectedItem.value)

const items = computed(() => {
  const sorted = (props.rows ?? []).filter(row => numeric(row.callCount) > 0).slice().sort((a, b) => b.callCount - a.callCount)
  const ranks = sorted.slice(0, 3).map((row, index) => ({
    key: row.userId ?? index, avatar: row.avatar, label: row.userName || `用户 ${row.userId ?? index + 1}`, count: Number(row.callCount), tone: colors[index]
  }))
  const other = sorted.slice(3)
  if (other.length) ranks.push({ key: 'other', label: `其他 ${other.length} 位`, count: other.reduce((sum, row) => sum + Number(row.callCount), 0), tone: 'other' })
  return ranks
})

const total = computed(() => props.rows ? items.value.reduce((sum, row) => sum + row.count, 0) : null)
const chartLabel = computed(() => props.rows ? `排名前十的用户共调用 ${formatCount(total.value)} 次` : props.description)

// Eight concentric rings share the same proportional angular sections as the legend.
const positions = Array.from({ length: 8 }, (_, ring) => {
  const radius = 22 + ring * 3.75
  const steps = Math.round(radius * Math.PI / 3.55)
  return Array.from({ length: steps }, (_, step) => {
    const progress = step / (steps - 1)
    const angle = progress * Math.PI
    return {
      progress,
      x: 50 - radius * Math.cos(angle), y: 97 - radius * Math.sin(angle) * 1.94,
      size: 1.45 + ring * .13, shade: .48 + ring * .073
    }
  })
}).flat()

const dots = computed(() => {
  let boundary = 0
  const groups = items.value.map(item => ({
    item, end: boundary += item.count / total.value
  }))
  return positions.map(position => ({
    ...position, item: groups.find(group => position.progress < group.end)?.item ?? groups.at(-1)?.item
  }))
})

function toggle(item) {
  selectedItem.value = selectedItem.value === item ? null : item
}

function focusItem(item, event) {
  if (event.currentTarget.matches(':focus-visible')) focused.value = item
}

watch(items, () => {
  hovered.value = null
  focused.value = null
  selectedItem.value = null
})
</script>

<style scoped>
.distribution {
  min-width: 0;
}

.distribution-arch {
  position: relative;
  inline-size: min(94%, 340px);
  aspect-ratio: 1.95;
  margin: 12px auto 14px;
}

.distribution-dot {
  position: absolute;
  inset: var(--y) auto auto var(--x);
  width: var(--size);
  aspect-ratio: 1;
  border-radius: 50%;
  opacity: var(--shade);
  background: var(--distribution-tone);
  transform: translate(-50%, -50%);
  transition: opacity 140ms ease;
}

.distribution-dot[data-muted='true'] { opacity: .16; }
[data-tone='ink'] { --distribution-tone: var(--admin-text); }
[data-tone='accent'] { --distribution-tone: var(--admin-accent); }
[data-tone='jade'] { --distribution-tone: var(--overview-jade); }
[data-tone='other'] { --distribution-tone: color-mix(in srgb, var(--admin-muted) 58%, var(--admin-surface)); }
[data-tone='empty'] { --distribution-tone: var(--admin-divider); }

.distribution-total {
  position: absolute;
  inset: auto 28% 0;
  display: grid;
  gap: 2px;
  min-width: 0;
  justify-items: center;
  color: var(--admin-muted);
  font-size: 12px;
  text-align: center;
}

.distribution-total strong {
  max-width: 100%;
  overflow: hidden;
  color: var(--admin-text);
  font-size: clamp(23px, 3vw, 32px);
  font-weight: 600;
  line-height: 1.04;
  letter-spacing: -.04em;
  text-overflow: ellipsis;
}

.distribution-total span {
  max-width: 100%;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.distribution-legend {
  --sliding-highlight-background: var(--admin-hover);
  --sliding-highlight-radius: 4px;
  --sliding-selected-background: var(--admin-selected);
  --sliding-selected-radius: 4px;
  margin: 0;
  padding: 0;
  border-top: 1px solid var(--admin-divider);
  list-style: none;
  font-size: 12px;
}

.distribution-legend li {
  border-bottom: 1px solid var(--admin-divider);
}

.distribution-legend button {
  display: grid;
  grid-template-columns: 8px minmax(0, 1fr) max-content 50px;
  align-items: center;
  gap: 8px;
  width: 100%;
  min-height: 36px;
  padding: 5px 4px;
  border: 0;
  border-radius: 4px;
  background: transparent;
  text-align: start;
  color: var(--admin-text);
  cursor: pointer;
}

.distribution-legend button:focus-visible { outline: 2px solid var(--admin-accent); outline-offset: -2px; }

.distribution-key { width: 8px; height: 8px; border-radius: 3px; background: var(--distribution-tone); }
.distribution-user { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.distribution-percent, .distribution-value { text-align: end; font-variant-numeric: tabular-nums; }
.distribution-value, .distribution-empty { color: var(--admin-muted); }

.distribution-empty {
  min-height: 36px;
  margin: 0;
  padding: 11px 0;
  border-top: 1px solid var(--admin-divider);
  font-size: 12px;
  text-align: center;
}

@media (prefers-reduced-motion: reduce) {
  .distribution-dot { transition: none; }
}
</style>
