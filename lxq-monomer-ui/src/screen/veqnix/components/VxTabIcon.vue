<template>
  <svg
    v-if="icon"
    :width="size"
    :height="size"
    :viewBox="icon.vb"
    fill="none"
    aria-hidden="true"
    class="vx-tab-icon"
  >
    <path v-for="(d, i) in icon.d" :key="i" :d="d" fill="currentColor" />
  </svg>
</template>

<script setup>
import { computed } from 'vue'
import { TAB_ICONS } from '../design/icons-data'

const props = defineProps({
  name: { type: String, required: true },
  size: { type: [Number, String], default: 24 }
})

const icon = computed(() => TAB_ICONS[props.name] || TAB_ICONS.home)
</script>

<style scoped>
.vx-tab-icon {
  display: block;
  flex: none;
}
</style>
