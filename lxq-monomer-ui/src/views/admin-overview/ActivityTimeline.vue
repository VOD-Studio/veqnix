<template>
  <div class="activity-chart" role="group" aria-label="按日的活动趋势">
    <div class="activity-labels" aria-hidden="true">
      <span v-for="item in series" :key="item.key">{{ item.label }}</span>
    </div>
    <div class="activity-axis" :style="{ '--days': days.length, '--series': series.length }">
      <div ref="plot" class="activity-plot" @pointerleave="hovered = ''">
        <button
          v-for="(day, index) in days" :key="day" type="button" class="activity-day"
          :data-tick="isTick(index)" :data-current="index === days.length - 1" :data-active="inspectedDay === day"
          :aria-label="dayLabel(day)" :aria-pressed="day === selected" :tabindex="day === focused ? 0 : -1"
          @pointerenter="hovered = day" @focus="focused = day" @click="select(day)" @keydown="moveDay($event, index)"
        >
          <span v-for="item in series" :key="item.key" class="activity-lane" aria-hidden="true">
            <i v-if="item.values?.get(day) > 0" :data-tone="item.tone" :style="{ '--size': bubbleSize(item, day) }"></i>
          </span>
        </button>
      </div>
      <div class="activity-ticks" aria-hidden="true">
        <span v-for="(day, index) in days" :key="day" :class="{ 'activity-tick--middle': ![0, days.length - 1].includes(index) }">
          <span v-if="isTick(index)">{{ index === days.length - 1 ? '今天' : day.slice(5) }}</span>
        </span>
      </div>
    </div>
    <div class="activity-details">
      <template v-if="inspectedDay">
        <time :datetime="inspectedDay">{{ inspectedDay }}</time>
        <span v-for="item in series" :key="item.key" class="activity-detail">
          <i :data-tone="item.tone" aria-hidden="true"></i>{{ item.label }} {{ item.values ? number.format(item.values.get(inspectedDay) ?? 0) : '—' }}
        </span>
      </template>
      <slot v-else />
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, ref, watch } from 'vue'

const props = defineProps({
  days: { type: Array, required: true },
  series: { type: Array, required: true }
})

const plot = ref(null)
const focused = ref(props.days.at(-1))
const hovered = ref('')
const selected = ref('')
const inspectedDay = computed(() => hovered.value || selected.value)
const number = new Intl.NumberFormat('zh-CN')
const maximum = computed(() => new Map(props.series.map(item => [item.key,
  Math.max(1, ...props.days.map(day => item.values?.get(day) ?? 0))
])))

watch(() => props.days, (days) => {
  hovered.value = ''
  if (!days.includes(focused.value)) focused.value = days.at(-1)
  if (!days.includes(selected.value)) selected.value = ''
})

function isTick(index) {
  return index === props.days.length - 1 || index % (props.days.length > 7 ? 5 : 1) === 0
}

function bubbleSize(item, day) {
  return `${Math.round(6 + 21 * Math.sqrt(item.values.get(day) / maximum.value.get(item.key)))}px`
}

function dayLabel(day) {
  return [day, ...props.series.map(item => `${item.label} ${item.values ? number.format(item.values.get(day) ?? 0) : '未获取'}`)].join('，')
}

function select(day) {
  focused.value = day
  selected.value = selected.value === day ? '' : day
}

async function moveDay(event, index) {
  const last = props.days.length - 1
  const next = { ArrowLeft: Math.max(0, index - 1), ArrowRight: Math.min(last, index + 1), Home: 0, End: last }[event.key]
  if (next === undefined) return
  event.preventDefault()
  hovered.value = ''
  focused.value = props.days[next]
  selected.value = focused.value
  await nextTick()
  plot.value?.children[next]?.focus()
}
</script>

<style scoped>
.activity-chart {
  display: grid;
  grid-template-columns: max-content minmax(0, 1fr);
  column-gap: 12px;
  min-width: 0;
}

.activity-labels {
  display: grid;
  grid-auto-rows: minmax(0, 1fr);
  align-items: center;
  margin-bottom: 28px;
  color: var(--admin-text);
  font-size: 12px;
}

.activity-plot,
.activity-ticks {
  display: grid;
  grid-template-columns: repeat(var(--days), minmax(0, 1fr));
  padding-inline: clamp(10px, 2%, 22px);
}

.activity-plot {
  isolation: isolate;
  min-height: clamp(125px, 16vw, 165px);
}

.activity-day {
  position: relative;
  display: grid;
  grid-template-rows: repeat(var(--series), minmax(0, 1fr));
  min-width: 0;
  padding: 0;
  border: 0;
  background: none;
  cursor: pointer;
}

.activity-day::before {
  position: absolute;
  inset: 0 auto 0 50%;
  border-inline-start: 1px solid var(--admin-divider);
}

.activity-day[data-tick='true']::before,
.activity-day[data-active='true']::before {
  content: '';
}

.activity-day[data-current='true']::before,
.activity-day[data-active='true']::before {
  border-inline-start: 1px dashed var(--admin-accent);
}

.activity-day[data-active='true'] {
  background: color-mix(in srgb, var(--admin-selected) 38%, transparent);
}

.activity-day:focus-visible {
  outline: 2px solid var(--admin-accent);
  outline-offset: -2px;
}

.activity-lane {
  position: relative;
  display: grid;
  place-items: center;
  min-width: 0;
}

.activity-lane::before {
  content: '';
  position: absolute;
  inset: 50% 0 auto;
  border-top: 1px dashed var(--admin-divider);
}

.activity-lane i {
  z-index: 1;
  grid-area: 1 / 1;
  flex: none;
  width: min(var(--size), 88%);
  aspect-ratio: 1;
  border-radius: 50%;
  background: var(--point-tone);
  pointer-events: none;
}

.activity-ticks {
  height: 28px;
  color: var(--admin-muted);
  font-size: 11px;
  font-variant-numeric: tabular-nums;
}

.activity-ticks > span {
  position: relative;
}

.activity-ticks span > span {
  position: absolute;
  inset: auto auto 0 50%;
  white-space: nowrap;
  transform: translateX(-50%);
}

.activity-details {
  display: flex;
  grid-column: 1 / -1;
  flex-wrap: wrap;
  align-content: center;
  align-items: center;
  min-height: 40px;
  gap: 6px 14px;
  margin-top: 12px;
  padding: 9px 0 0;
  border-top: 1px solid var(--admin-divider);
  color: var(--admin-muted);
  font-size: 12px;
}

.activity-detail {
  display: inline-flex;
  align-items: center;
  gap: 5px;
}

.activity-detail i {
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--point-tone);
}

[data-tone='ink'] { --point-tone: var(--admin-text); }
[data-tone='accent'] { --point-tone: var(--admin-accent); }
[data-tone='jade'] { --point-tone: var(--overview-jade); }

@container overview (max-width: 550px) {
  .activity-tick--middle:nth-child(odd) { visibility: hidden; }
  .activity-chart { column-gap: 4px; }
  .activity-labels { font-size: 11px; }
  .activity-ticks { font-size: 10px; }
}
</style>
