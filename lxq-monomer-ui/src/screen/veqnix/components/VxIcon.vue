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

<script setup>
import { computed } from 'vue'
import { ACTION_ICONS } from '../design/icons-data'

const props = defineProps({
  name: { type: String, required: true },
  size: { type: [Number, String], default: 20 }
})

const variant = computed(() => {
  const entry = ACTION_ICONS[props.name]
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
