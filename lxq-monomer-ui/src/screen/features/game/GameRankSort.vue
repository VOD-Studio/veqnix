<template>
  <div class="game-rank-sort" role="tablist" aria-label="排行榜排序方式"
       v-sliding-highlight="{ items: 'button', selected: 'button[aria-selected=true]' }">
    <button v-for="item in options" :key="item.value" type="button" role="tab"
            :aria-selected="modelValue === item.value" @click="$emit('update:modelValue', item.value)">
      {{ item.label }}
    </button>
  </div>
</template>

<script setup>
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

defineProps({ options: { type: Array, required: true }, modelValue: { type: String, required: true } })
defineEmits(['update:modelValue'])
</script>

<style scoped>
.game-rank-sort {
  --sliding-highlight-background: var(--screen-bg-hover);
  --sliding-highlight-radius: 8px;
  --sliding-selected-background: var(--screen-color-indigo-soft);
  --sliding-selected-radius: var(--sliding-highlight-radius);
  --sliding-selected-shadow: inset 0 0 0 1px var(--screen-color-indigo);
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: 5px;
}

.game-rank-sort button {
  min-height: 31px;
  padding: 0 5px;
  color: var(--screen-text-secondary);
  border: 1px solid var(--screen-border-hairline);
  border-radius: var(--sliding-highlight-radius);
  font-size: 10.5px;
  cursor: pointer;
}

.game-rank-sort button:hover { color: var(--screen-text-primary); }
.game-rank-sort button[aria-selected='true'] {
  color: var(--screen-text-primary);
  font-weight: 700;
}

html[data-portal-theme='tech'] .game-rank-sort { --sliding-highlight-radius: 7px; }
</style>
