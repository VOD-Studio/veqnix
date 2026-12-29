<template>
  <span class="pin-preview" :class="{ 'is-inline': inline }">
    <template v-if="images.length">
      <img v-for="(image, index) in images" :key="`${index}:${image.url}`"
           v-resource-image :src="image.src" :alt="image.alt || '图片消息'" loading="lazy"
           @error="failed.add(image.url)" />
      <span v-if="media.caption" class="pin-preview__text">{{ media.caption }}</span>
    </template>
    <template v-else>
      <AppIcon v-if="!inline && !pin.revoked && mediaIcons[pin.msgType]" :name="mediaIcons[pin.msgType]" :size="14" />
      <span class="pin-preview__text">{{ pin.revoked ? '消息已撤回' : preview }}</span>
    </template>
  </span>
</template>

<script setup>
import { chatPreview as imageVariant } from '@/screen/entities/im/media'
import { computed, ref } from 'vue'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { groupPreviewText } from '@/screen/entities/im/mentions'
import { FILE_MESSAGE_TYPE, mediaPreviewText, parseMediaContent } from '@/screen/entities/im/media'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'

const props = defineProps({ pin: { type: Object, required: true }, inline: Boolean })
const mediaIcons = { 2: 'image', 6: 'play', [FILE_MESSAGE_TYPE]: 'file' }
const failed = ref(new Set())
const im = useImStore()
const remarks = useRemarkStore()
const preview = computed(() => {
  const { groupId, content, msgType, mentionList } = props.pin
  const text = mediaPreviewText(msgType, content, (id, fallback) => im.groupDisplayName(groupId, id, fallback))
  return groupPreviewText(text, msgType, mentionList, im.groupMembers[groupId], remarks)
})
const media = computed(() => !props.pin.revoked && Number(props.pin.msgType) === 2
  ? parseMediaContent(props.pin) : null)
const images = computed(() => {
  const photo = media.value
  if (!photo?.url) return []
  const items = photo.items?.filter(item => item.kind === 'image') || photo.images
  const gallery = items?.length ? items : [photo]
  return (props.inline ? gallery.slice(0, 1) : gallery)
    .filter(item => !failed.value.has(item.url))
    .map(({ url, alt }) => ({ url, alt, src: imageVariant(url, 's') }))
})
</script>

<style scoped>
.pin-preview { display:flex;align-items:center;flex-wrap:wrap;gap:6px;min-width:0;color:var(--screen-text-secondary);font-size:12px; }
.pin-preview img { width:76px;height:64px;max-width:100%;object-fit:contain;border-radius:6px;background:var(--screen-bg-soft); }
.pin-preview.is-inline { display:inline-flex;max-width:100%;vertical-align:middle;flex-wrap:nowrap; }
.pin-preview.is-inline img { flex:none;width:26px;height:26px;border-radius:4px; }
.pin-preview__text { min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap; }
.pin-preview svg { flex:none; }
</style>
