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
    <path v-for="(d, i) in variant.d" :key="i" :d="d" fill="currentColor" />
  </svg>
</template>

<script>
import { shallowRef } from 'vue'
import { CORE_ACTION_ICONS } from '../design/icons-core'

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

const variant = computed(() => {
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
