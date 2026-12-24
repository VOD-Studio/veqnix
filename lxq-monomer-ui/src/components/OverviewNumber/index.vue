<template>
  <span ref="numberElement" class="admin-overview-number" :data-value="terminalValue">
    <span class="admin-overview-number__current" aria-hidden="true">{{ formatNumber(current) }}</span>
    <span class="admin-overview-number__final">{{ terminalValue }}</span>
  </span>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import { useDocumentVisibility, useElementVisibility } from '@vueuse/core'
import { isReducedMotion, onReducedMotionChange } from '@/screen/shared/motion/reducedMotion'

const props = defineProps({
  value: { type: Number, required: true },
  suffix: { type: String, default: '' },
  formatter: { type: Function, default: String }
})

const numberElement = ref(null)
const inView = useElementVisibility(numberElement)
const visibility = useDocumentVisibility()
const reducedMotion = ref(isReducedMotion())
const current = ref(reducedMotion.value ? props.value : 0)
const terminalValue = computed(() => formatNumber(props.value))
const unsubscribeMotion = onReducedMotionChange(value => { reducedMotion.value = value })
let frame
let finished = reducedMotion.value

function formatNumber(value) {
  return props.formatter(value) + props.suffix
}

function finish() {
  if (frame !== undefined) cancelAnimationFrame(frame)
  frame = undefined
  current.value = props.value
  finished = true
}

watch([inView, visibility, reducedMotion], ([visible, documentState, reduced]) => {
  if (finished) return
  if (reduced || (frame !== undefined && (!visible || documentState !== 'visible'))) {
    finish()
    return
  }
  if (!visible || documentState !== 'visible' || frame !== undefined) return

  const start = performance.now()
  function update(now) {
    if (document.hidden || now - start >= 800) {
      finish()
      return
    }
    const progress = Math.max(0, (now - start) / 800)
    current.value = Math.trunc(props.value * (1 - (1 - progress) ** 3))
    frame = requestAnimationFrame(update)
  }
  frame = requestAnimationFrame(update)
})

watch(() => props.value, finish)
onBeforeUnmount(() => {
  unsubscribeMotion()
  if (frame !== undefined) cancelAnimationFrame(frame)
})
</script>

<style scoped>
.admin-overview-number {
  position: relative;
  display: inline-grid;
  font-variant-numeric: tabular-nums;
  white-space: pre;
}

.admin-overview-number::after,
.admin-overview-number__current { grid-area: 1 / 1; }

.admin-overview-number::after {
  content: attr(data-value);
  visibility: hidden;
}

.admin-overview-number__final {
  position: absolute;
  width: 1px;
  height: 1px;
  overflow: hidden;
  clip-path: inset(50%);
}
</style>
