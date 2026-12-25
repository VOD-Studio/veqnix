<template>
  <component :is="tag" class="vx-glass" :style="wrapStyle" v-bind="$attrs">
    <span class="vx-gE" aria-hidden="true" :style="{ borderRadius: radiusCss }"></span>
    <span class="vx-gC" aria-hidden="true" :style="{ borderRadius: innerRadiusCss }"></span>
    <span class="vx-gS" :class="kindClass" aria-hidden="true" :style="{ borderRadius: radiusCss }"></span>
    <span class="vx-glass-body" :style="{ borderRadius: radiusCss }">
      <slot />
    </span>
  </component>
</template>

<script setup>
import { computed } from 'vue'

defineOptions({ inheritAttrs: false })

const props = defineProps({
  tag: { type: String, default: 'div' },
  kind: { type: String, default: 'regular' }, // regular | thick | thin | tint
  radius: { type: [Number, String], default: 23 }
})

const rNum = computed(() => (typeof props.radius === 'number' ? props.radius : parseFloat(props.radius) || 23))
const radiusCss = computed(() => `${rNum.value}px`)
const innerRadiusCss = computed(() => `${Math.max(4, rNum.value - 5)}px`)
const kindClass = computed(() => (props.kind === 'regular' ? '' : props.kind))
const wrapStyle = computed(() => ({ borderRadius: radiusCss.value }))
</script>
