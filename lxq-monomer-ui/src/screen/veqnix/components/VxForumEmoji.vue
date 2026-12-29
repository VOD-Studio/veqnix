<template>
  <VxLegacy>
    <EmojiPicker :disabled="busy || disabled" @select="emit('select', $event)" @select-sticker="stage" />
  </VxLegacy>
</template>

<script setup>
import { ref, onBeforeUnmount } from 'vue'
import EmojiPicker from '@/screen/features/im/EmojiPicker.vue'
import { resolveMediaUrl } from '@/screen/entities/im/media'
import feedback from '@/utils/feedback'
import VxLegacy from './VxLegacy.vue'

const props = defineProps({ disabled: Boolean })
const emit = defineEmits(['select', 'files'])
const busy = ref(false)
const controller = new AbortController()
onBeforeUnmount(() => controller.abort())

// 论坛大表情随草稿发布，走与相册相同的校验和上传流程。
async function stage(url) {
  if (busy.value || props.disabled) return
  busy.value = true
  try {
    const response = await fetch(resolveMediaUrl(url), { mode: 'same-origin', signal: controller.signal })
    const blob = await response.blob()
    const ext = /^image\/(png|jpeg|webp|gif)$/i.exec(blob.type)?.[1]
    if (!response.ok || !ext) throw new Error()
    if (!props.disabled && !controller.signal.aborted) emit('files', [new File([blob], 'sticker.' + ext, { type: blob.type })])
  } catch {
    if (!controller.signal.aborted) feedback.warning('表情加载失败，请重试')
  } finally {
    busy.value = false
  }
}
</script>

<style scoped>
:deep(.emoji-picker) { width: 100%; box-sizing: border-box; border-radius: 22px; }
:deep(.emoji-picker__pane) { max-height: min(32dvh, 252px); }
</style>
