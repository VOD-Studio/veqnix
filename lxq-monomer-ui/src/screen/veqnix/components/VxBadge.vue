<template>
  <span v-if="count > 0" class="vx-badge" :class="{ 'is-pill': text.length > 1 }">
    {{ text }}
  </span>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  count: { type: Number, default: 0 }
})

const text = computed(() => (props.count > 99 ? '99+' : String(props.count)))
</script>

<style scoped>
.vx-badge {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  height: 18px;
  min-width: 18px;
  border-radius: 9px;
  background: var(--badge);
  color: var(--badgeT);
  font-size: 11px;
  line-height: 14px;
  font-weight: 600;
  font-variant-numeric: tabular-nums;
  white-space: nowrap;
}

.vx-badge.is-pill {
  padding: 0 7px;
}
</style>
