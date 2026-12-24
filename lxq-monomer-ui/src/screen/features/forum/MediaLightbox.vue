<template>
  <ImageLightbox
    :visible="visible"
    :urls="mediaUrls"
    :current="current"
    @close="$emit('close')"
    @step="$emit('step', $event)"
  />
</template>

<script setup>
// 论坛兼容壳：列表、帖子详情与个人动态统一使用全局图片查看器。
import { computed } from 'vue'
import { resolveMediaUrl } from '@/screen/entities/forum/media'
import ImageLightbox from '@/screen/shared/ui/ImageLightbox.vue'

const props = defineProps({
  visible: { type: Boolean, default: false },
  urls: { type: Array, default: () => [] },
  current: { type: Number, default: 0 }
})

defineEmits(['close', 'step'])

const mediaUrls = computed(() => props.urls.map(resolveMediaUrl))
</script>
