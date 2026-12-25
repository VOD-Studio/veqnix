<template>
  <svg
    v-if="variant"
    :width="size"
    :height="size"
    :viewBox="variant.vb"
    fill="none"
    aria-hidden="true"
    class="vx-action-icon"
  >
    <template v-if="variant.stroke">
      <path
        v-for="(d, i) in variant.d"
        :key="i"
        :d="d"
        fill="none"
        stroke="currentColor"
        :stroke-width="strokeWidth"
        stroke-linecap="round"
        stroke-linejoin="round"
      />
    </template>
    <template v-else>
      <path v-for="(d, i) in variant.d" :key="i" :d="d" fill="currentColor" />
    </template>
  </svg>
</template>

<script>
import { shallowRef } from 'vue'
import { CORE_ACTION_ICONS } from '../design/icons-core'

// 补齐设计稿外业务扩展操作图标（与 Lucide 1.6dp 视觉线宽完全对齐，避免空白按钮）
const BUILTIN_STROKE_ICONS = {
  bell: {
    vb: '0 0 24 24',
    stroke: true,
    d: [
      'M10.268 21a2 2 0 0 0 3.464 0',
      'M3.262 15.326A1 1 0 0 0 4 17h16a1 1 0 0 0 .74-1.673C19.41 13.956 18 12.499 18 8A6 6 0 0 0 6 8c0 4.499-1.411 5.956-2.738 7.326'
    ]
  },
  'chevron-down': {
    vb: '0 0 24 24',
    stroke: true,
    d: ['M6 9l6 6 6-6']
  },
  'chevron-up': {
    vb: '0 0 24 24',
    stroke: true,
    d: ['M18 15l-6-6-6 6']
  },
  minus: {
    vb: '0 0 24 24',
    stroke: true,
    d: ['M5 12h14']
  },
  music: {
    vb: '0 0 24 24',
    stroke: true,
    d: [
      'M9 18V5l12-2v13',
      'M3 18a3 3 0 1 0 6 0a3 3 0 1 0-6 0',
      'M15 16a3 3 0 1 0 6 0a3 3 0 1 0-6 0'
    ]
  },
  heart: {
    vb: '0 0 24 24',
    stroke: true,
    d: ['M19 14c1.49-1.46 3-3.21 3-5.5A5.5 5.5 0 0 0 16.5 3c-1.76 0-3 .5-4.5 2c-1.5-1.5-2.74-2-4.5-2A5.5 5.5 0 0 0 2 8.5c0 2.3 1.5 4.05 3 5.5l7 7Z']
  },
  'alert-circle': {
    vb: '0 0 24 24',
    stroke: true,
    d: ['M12 2a10 10 0 1 0 0 20a10 10 0 1 0 0-20', 'M12 8v4', 'M12 16h.01']
  },
  edit: {
    vb: '0 0 24 24',
    stroke: true,
    d: [
      'M12 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h14a2 2 0 0 0 2-2v-7',
      'M18.375 2.625a1 1 0 0 1 3 3l-9.013 9.014a2 2 0 0 1-.853.505l-2.873.84a.5.5 0 0 1-.62-.62l.84-2.873a2 2 0 0 1 .506-.852z'
    ]
  },
  volume: {
    vb: '0 0 24 24',
    stroke: true,
    d: [
      'M11 4.702a.705.705 0 0 0-1.203-.498L6.413 7.587A1.4 1.4 0 0 1 5.416 8H3a1 1 0 0 0-1 1v6a1 1 0 0 0 1 1h2.416a1.4 1.4 0 0 1 .997.413l3.383 3.384A.705.705 0 0 0 11 19.298z',
      'M16 9a5 5 0 0 1 0 6',
      'M19.364 18.364a9 9 0 0 0 0-12.728'
    ]
  },
  home: {
    vb: '0 0 24 24',
    stroke: true,
    d: [
      'M15 21v-8a1 1 0 0 0-1-1h-4a1 1 0 0 0-1 1v8',
      'M3 10a2 2 0 0 1 .709-1.528l7-5.999a2 2 0 0 1 2.582 0l7 5.999A2 2 0 0 1 21 10v9a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z'
    ]
  }
}

const extraActionIcons = shallowRef(null)
let extraPromise = null

function ensureExtraActionIcons() {
  if (extraActionIcons.value || extraPromise) return
  extraPromise = import('../design/icons-action-extra').then((mod) => {
    extraActionIcons.value = mod.EXTRA_ACTION_ICONS
  }).catch(() => {
    extraPromise = null
  })
}
</script>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  name: { type: String, required: true },
  size: { type: [Number, String], default: 20 }
})

const strokeWidth = computed(() => {
  const n = Number(props.size) || 20
  // 保持 1.6dp 视觉线宽：24 viewBox 下 1.6 * 24 / size
  return Number(Math.max(1.6, Math.min(2.2, (1.6 * 24) / n)).toFixed(2))
})

const variant = computed(() => {
  if (BUILTIN_STROKE_ICONS[props.name]) return BUILTIN_STROKE_ICONS[props.name]
  let entry = CORE_ACTION_ICONS[props.name]
  if (!entry) {
    const extra = extraActionIcons.value
    if (extra) entry = extra[props.name]
    else ensureExtraActionIcons()
  }
  if (!entry) return null
  const n = Number(props.size) || 20
  // SPEC §8.3: 选最近档位 (16 / 20 / 24) 保持 1.6dp 一致线宽
  const pref = n <= 18 ? ['16', '20', '24'] : n <= 22 ? ['20', '24', '16'] : ['24', '20', '16']
  for (const k of pref) {
    if (entry[k]) return entry[k]
  }
  return Object.values(entry)[0]
})
</script>

<style scoped>
.vx-action-icon {
  display: block;
  flex: none;
}
</style>
