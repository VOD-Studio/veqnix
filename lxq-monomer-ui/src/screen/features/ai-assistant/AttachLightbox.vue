<template>
  <ImageLightbox
    :visible="modelValue >= 0"
    :urls="urls"
    :current="Math.max(modelValue, 0)"
    loop
    @close="$emit('update:modelValue', -1)"
    @step="step"
  />
</template>

<script setup>
import ImageLightbox from '@/screen/shared/ui/ImageLightbox.vue'

const props = defineProps({
  /** 可预览的图片地址列表 */
  urls: { type: Array, default: () => [] },
  /** 当前预览下标（v-model），-1 表示关闭 */
  modelValue: { type: Number, default: -1 }
})

const emit = defineEmits(['update:modelValue'])

function step(delta) {
  const count = props.urls.length
  if (!count) return
  emit('update:modelValue', (props.modelValue + delta + count) % count)
}
</script>
