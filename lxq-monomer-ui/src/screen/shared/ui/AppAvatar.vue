<template>
  <component
    :is="actionLabel ? 'button' : 'span'"
    :type="actionLabel ? 'button' : undefined"
    class="app-avatar fx-resource-host"
    :class="{
      'app-avatar--action': actionLabel,
      'is-grayscale': grayscale,
      'has-resource-loading': showImage && !imageLoaded,
      'has-resource-error': Boolean(src) && imageFailed
    }"
    :style="{
      width: size + 'px',
      height: size + 'px',
      backgroundColor: showImage ? 'var(--screen-bg-wash)' : tone,
      fontSize: fontSize + 'px'
    }"
    :aria-hidden="actionLabel ? undefined : 'true'"
    :aria-label="actionLabel || undefined"
  >
    <img v-if="showImage" :src="resolvedSrc" alt="" loading="lazy" decoding="async"
         class="fx-resource-image" :class="imageLoaded ? 'is-resource-loaded' : 'is-resource-loading'"
         @load="imageLoaded = true" @error="onImageError" />
    <template v-else>{{ initial }}</template>
  </component>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { avatarPreviewUrl } from '@/screen/shared/media/avatarUrl'

// 首字母头像只用低饱和“墨色矿物”纯色；同一名字稳定映射，避免彩色渐变跳出水墨体系。
const INK_TONES = [
  'var(--screen-avatar-tone-1, #455b60)', // 黛青
  'var(--screen-avatar-tone-2, #4b4a46)', // 浓墨
  'var(--screen-avatar-tone-3, #526158)', // 松烟
  'var(--screen-avatar-tone-4, #716653)', // 赭石
  'var(--screen-avatar-tone-5, #625b63)', // 墨紫灰
  'var(--screen-avatar-tone-6, #536468)'  // 青灰
]

const props = defineProps({
  name: { type: String, default: '' },
  src: { type: String, default: '' },
  size: { type: Number, default: 40 },
  grayscale: { type: Boolean, default: false },
  actionLabel: { type: String, default: '' }
})

const imageFailed = ref(false)
const imageLoaded = ref(false)
const showImage = computed(() => Boolean(props.src) && !imageFailed.value)

const resolvedSrc = computed(() => avatarPreviewUrl(props.src))

const initial = computed(() => (props.name || '?').trim().slice(0, 1).toUpperCase())

const tone = computed(() => {
  const name = props.name || ''
  let hash = 0
  for (let i = 0; i < name.length; i++) {
    hash = (hash * 31 + name.charCodeAt(i)) >>> 0
  }
  return INK_TONES[hash % INK_TONES.length]
})

const fontSize = computed(() => Math.round(props.size * 0.42))

function onImageError() {
  imageLoaded.value = false
  imageFailed.value = true
}

watch(() => props.src, () => {
  imageFailed.value = false
  imageLoaded.value = false
})
</script>

<style scoped>
.app-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--screen-avatar-foreground, #fff9ee);
  border-radius: 50%;
  font-weight: 600;
  flex-shrink: 0;
  user-select: none;
  overflow: hidden;
  box-shadow: inset 0 0 0 1px var(--screen-avatar-ring, rgba(26, 26, 26, 0.08));
}

.app-avatar img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.app-avatar.is-grayscale { filter: grayscale(1); }

.app-avatar--action {
  flex: none;
  padding: 0;
  border: 0;
  cursor: pointer;
}
</style>
