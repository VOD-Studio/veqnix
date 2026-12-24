<template>
  <div v-if="attachments.length" class="chat-attach-strip" v-sliding-highlight="{ items: '.chat-attach-strip__file' }">
    <template v-for="(a, i) in attachments" :key="i">
      <!-- 图片：缩略图 + 悬停放大提示，点击打开大图（支持多图切换） -->
      <button v-if="a.kind === 'image'" type="button" class="chat-attach-strip__image"
              aria-label="查看大图" :title="`查看大图：${a.name}`" @click="openPreview(i)">
        <img v-resource-image :src="imageVariant(resolveAttachmentUrl(a.url))" alt="" loading="lazy" />
        <span class="chat-attach-strip__zoom" aria-hidden="true">
          <AppIcon v-if="appPhone" name="zoom-in" /><i v-else class="fa-solid fa-magnifying-glass-plus" aria-hidden="true"></i>
        </span>
      </button>
      <!-- 文档：类型色块 + 名称；pdf/txt/md/csv 浏览器新标签预览，office 文件下载 -->
      <a v-else class="chat-attach-strip__file" :href="resolveAttachmentUrl(a.url)"
         :download="isBrowserPreviewable(a.name) ? undefined : a.name"
         :target="isBrowserPreviewable(a.name) ? '_blank' : undefined" :rel="isBrowserPreviewable(a.name) ? 'noopener' : undefined"
         :title="isBrowserPreviewable(a.name) ? `预览 ${a.name}` : `下载 ${a.name}`">
        <span class="chat-attach-strip__badge" :style="{ background: fileTheme(a.name) }">{{ badgeText(a.name) }}</span>
        <span class="chat-attach-strip__meta">
          <span class="chat-attach-strip__name">{{ a.name }}</span>
          <span class="chat-attach-strip__size">{{ formatSize(a.size) }}</span>
        </span>
        <AppIcon v-if="appPhone" :name="isBrowserPreviewable(a.name) ? 'eye' : 'download'" />
        <i v-else class="fa-solid" :class="isBrowserPreviewable(a.name) ? 'fa-arrow-up-right-from-square' : 'fa-download'" aria-hidden="true"></i>
      </a>
    </template>
  </div>

  <!-- 大图预览（公共组件：多图切换 / 键盘操作 / 点遮罩关闭） -->
  <AttachLightbox v-model="previewIndex" :urls="imageUrls" />
</template>

<script setup>
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { useAppPhone } from '@/screen/shared/composables/useAppPhone'
import { imageVariant } from '@/utils/imageVariant'
import { computed, ref } from 'vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import AttachLightbox from './AttachLightbox.vue'
import { resolveAttachmentUrl, fileTheme, formatSize, extOf } from './attachment'

const appPhone = useAppPhone()
const props = defineProps({
  /** 消息附件（历史回放/当轮发送）：[{kind,name,url,size}] */
  attachments: { type: Array, default: () => [] }
})

const previewIndex = ref(-1)

const imageUrls = computed(() =>
  props.attachments.filter((a) => a.kind === 'image').map((a) => resolveAttachmentUrl(a.url))
)

/** 附件下标 → 图片子集下标（预览列表只含图片） */
function imageIndexOf(i) {
  const target = props.attachments[i]
  return Math.max(0, imageUrls.value.indexOf(resolveAttachmentUrl(target?.url)))
}

function openPreview(i) {
  previewIndex.value = imageIndexOf(i)
}

function badgeText(name) {
  return (extOf(name) || 'file').slice(0, 4)
}

/** 浏览器能原生渲染的类型：新标签预览（PDF 阅读器/纯文本）；office 文件走下载 */
function isBrowserPreviewable(name) {
  return ['pdf', 'txt', 'md', 'csv'].includes(extOf(name))
}
</script>

<style scoped>
.chat-attach-strip {
  --sliding-highlight-background: var(--screen-bg-soft);
  --sliding-highlight-radius: 10px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 8px;
}
.chat-attach-strip__image { position: relative; width: 118px; max-width: 100%; height: 118px; padding: 0; overflow: hidden; background: var(--screen-bg-card); border: 1px solid var(--screen-border-color-light); border-radius: 10px; cursor: zoom-in; }
.chat-attach-strip__image img { display: block; width: 100%; height: 100%; object-fit: cover; }
/* 悬停放大提示：让"可点击查看大图"一目了然 */
.chat-attach-strip__zoom {
  position: absolute; inset: 0;
  display: grid; place-items: center;
  color: #fff; font-size: 18px;
  background: rgba(26, 26, 26, .42);
  opacity: 0; transition: opacity .16s ease;
}
.chat-attach-strip__image:hover .chat-attach-strip__zoom,
.chat-attach-strip__image:focus-visible .chat-attach-strip__zoom { opacity: 1; }
.chat-attach-strip__file { display: inline-flex; max-width: min(100%, 246px); align-items: center; gap: 9px; padding: 8px 12px 8px 8px; color: var(--screen-text-primary); border: 1px solid var(--screen-border-color-light); border-radius: 10px; text-decoration: none; transition: border-color var(--motion-duration-160ms) var(--motion-ease-standard); }
.chat-attach-strip__file:hover { border-color: var(--screen-border-color); }
.chat-attach-strip__badge { display: flex; width: 30px; height: 36px; flex: 0 0 auto; align-items: center; justify-content: center; color: #fff; font-size: 9px; font-weight: 700; text-transform: uppercase; border-radius: 5px; clip-path: polygon(0 0, 100% 0, 100% 78%, 78% 100%, 0 100%); }
.chat-attach-strip__meta { display: flex; min-width: 0; flex-direction: column; }
.chat-attach-strip__name { max-width: 146px; overflow: hidden; color: var(--screen-text-primary); font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
.chat-attach-strip__size { margin-top: 2px; color: var(--screen-text-secondary); font-size: 11px; }
.chat-attach-strip__file > i { color: var(--screen-text-secondary); font-size: 12px; }
</style>
