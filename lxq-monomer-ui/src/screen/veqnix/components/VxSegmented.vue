<template>
  <div class="vx-seg" role="tablist" :aria-label="label">
    <span
      class="vx-seg__thumb mv"
      aria-hidden="true"
      :style="thumbStyle"
    ></span>
    <button
      v-for="(item, idx) in items"
      :key="item.value"
      type="button"
      role="tab"
      class="vx-seg__item"
      :class="{ 'is-active': item.value === modelValue }"
      :aria-selected="String(item.value === modelValue)"
      @click="select(item.value)"
    >
      {{ item.label }}
    </button>
  </div>
</template>

<script setup>
import { computed } from 'vue'

const props = defineProps({
  modelValue: { type: [String, Number], required: true },
  items: { type: Array, required: true }, // [{ value, label }]
  label: { type: String, default: '' }
})
const emit = defineEmits(['update:modelValue'])

const activeIdx = computed(() => Math.max(0, props.items.findIndex((i) => i.value === props.modelValue)))
const thumbStyle = computed(() => {
  const n = Math.max(1, props.items.length)
  return {
    width: `calc((100% - 6px) / ${n})`,
    transform: `translateX(${activeIdx.value * 100}%)`
  }
})

function select(val) {
  if (val !== props.modelValue) emit('update:modelValue', val)
}
</script>

<style scoped>
.vx-seg {
  position: relative;
  display: grid;
  grid-auto-flow: column;
  grid-auto-columns: 1fr;
  height: 44px;
  padding: 3px;
  border-radius: 22px;
  background: var(--fill);
  align-items: center;
}

.vx-seg__thumb {
  position: absolute;
  left: 3px;
  top: 3px;
  bottom: 3px;
  border-radius: 19px;
  background: var(--card);
  box-shadow: 0 2px 8px rgba(var(--sh), .08);
  transition: transform .36s var(--vx-ease-panel);
  pointer-events: none;
}

.vx-seg__item {
  position: relative;
  z-index: 1;
  height: 38px;
  border-radius: 19px;
  font-size: 15px;
  line-height: 22px;
  font-weight: 500;
  color: var(--sub);
  transition: color .2s ease;
  white-space: nowrap;
}

.vx-seg__item.is-active {
  color: var(--ink);
  font-weight: 600;
}
</style>
