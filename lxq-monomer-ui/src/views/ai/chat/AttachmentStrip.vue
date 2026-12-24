<template>
  <div v-if="attachments.length" class="attach-strip">
    <!-- 图片：缩略图 + 悬停放大提示；el-image 内置大图预览（左右切换/缩放/键盘） -->
    <template v-for="(a, i) in attachments" :key="i">
      <div v-if="a.kind === 'image'" class="strip-image-wrap" :title="`查看大图：${a.name}`">
        <el-image class="strip-image"
                  :src="adminPreview(a.url)" loading="lazy" :preview-src-list="imageUrls" :initial-index="imageIndex(i)"
                  fit="cover" preview-teleported :z-index="3000" hide-on-click-modal>
          <template #error>
            <div class="strip-image broken">图片已失效</div>
          </template>
        </el-image>
        <span class="strip-zoom" aria-hidden="true">
          <svg viewBox="0 0 24 24" width="18" height="18" fill="none">
            <circle cx="11" cy="11" r="7" stroke="#fff" stroke-width="2"/>
            <path d="m16.5 16.5 4 4M11 8v6M8 11h6" stroke="#fff" stroke-width="2" stroke-linecap="round"/>
          </svg>
        </span>
      </div>
      <!-- 文档：类型色块 + 名称；pdf/txt/md/csv 浏览器新标签预览，office 文件下载 -->
      <a v-else class="strip-file" :href="resolveFileUrl(a.url)"
         :download="isBrowserPreviewable(a.name) ? undefined : a.name"
         :target="isBrowserPreviewable(a.name) ? '_blank' : undefined" :rel="isBrowserPreviewable(a.name) ? 'noopener' : undefined"
         :title="isBrowserPreviewable(a.name) ? `预览 ${a.name}` : `下载 ${a.name}`">
        <span class="file-badge" :style="{ background: fileTheme(a.name) }">{{ badgeText(a.name) }}</span>
        <span class="file-meta">
          <span class="file-name">{{ a.name }}</span>
          <span class="file-size">{{ formatSize(a.size) }}</span>
        </span>
        <svg v-if="isBrowserPreviewable(a.name)" class="dl-icon" viewBox="0 0 24 24" width="14" height="14" fill="none">
          <path d="M14 4h6v6M20 4l-9 9M10 5H6a2 2 0 0 0-2 2v11a2 2 0 0 0 2 2h11a2 2 0 0 0 2-2v-4" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>
        </svg>
        <svg v-else class="dl-icon" viewBox="0 0 24 24" width="14" height="14" fill="none">
          <path d="M12 4v11m0 0 4-4m-4 4-4-4M5 19h14" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round"/>
        </svg>
      </a>
    </template>
  </div>
</template>

<script setup>
import { adminOriginal, adminPreview } from '@/utils/adminImage'
import { computed } from 'vue'
import { resolveFileUrl, fileTheme, formatSize, extOf } from './attachment'

const props = defineProps({
  /** 消息附件（历史回放/当轮发送）：[{kind,name,url,size}] */
  attachments: { type: Array, default: () => [] }
})

const imageUrls = computed(() => props.attachments.filter(a => a.kind === 'image').map(a => adminOriginal(a.url)))

/** el-image 预览索引以图片子集为准 */
function imageIndex(i) {
  const target = props.attachments[i]
  return Math.max(0, imageUrls.value.indexOf(adminOriginal(target?.url)))
}

function badgeText(name) {
  const ext = extOf(name)
  return (ext || 'file').slice(0, 4)
}

/** 浏览器能原生渲染的类型：新标签预览（PDF 阅读器/纯文本）；office 文件走下载 */
function isBrowserPreviewable(name) {
  return ['pdf', 'txt', 'md', 'csv'].includes(extOf(name))
}
</script>

<style scoped>
.attach-strip {
  display: flex; flex-wrap: wrap; gap: 8px;
  margin-bottom: 8px;
}
.strip-image-wrap {
  position: relative;
  width: 120px; height: 120px;
  border-radius: 10px; overflow: hidden; cursor: zoom-in;
  border: 1px solid var(--chat-line, rgba(120, 130, 160, .14));
}
.strip-image {
  width: 100%; height: 100%;
  background: var(--admin-hover);
}
.strip-image.broken {
  display: flex; align-items: center; justify-content: center;
  font-size: 11px; color: var(--chat-faint, #b3bbcf); cursor: default;
}
/* 悬停放大提示：让"可点击查看大图"一目了然 */
.strip-zoom {
  position: absolute; inset: 0;
  display: flex; align-items: center; justify-content: center;
  background: rgba(20, 26, 45, .35);
  opacity: 0;
  transition: opacity var(--motion-duration-160ms) var(--motion-ease-standard);
  pointer-events: none;
}
.strip-image-wrap:hover .strip-zoom { opacity: 1; }
.strip-file {
  display: inline-flex; align-items: center; gap: 9px;
  padding: 8px 12px 8px 8px;
  background: color-mix(in srgb, currentColor 16%, transparent);
  border: 1px solid rgba(255, 255, 255, .35);
  border-radius: 10px;
  max-width: 250px;
  text-decoration: none;
  transition: background-color var(--motion-duration-160ms) var(--motion-ease-standard),
              transform var(--motion-duration-160ms) var(--motion-ease-standard);
}
.strip-file:hover { background: color-mix(in srgb, currentColor 26%, transparent); transform: translateY(-1px); }
.file-badge {
  flex-shrink: 0;
  width: 30px; height: 36px; border-radius: 5px;
  color: var(--admin-text); font-size: 9px; font-weight: 700;
  display: flex; align-items: center; justify-content: center;
  text-transform: uppercase;
  clip-path: polygon(0 0, 100% 0, 100% 78%, 78% 100%, 0 100%);
}
.file-meta { display: flex; flex-direction: column; min-width: 0; }
.file-name {
  font-size: 12px; color: inherit;
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 150px;
}
.file-size { font-size: 10.5px; color: currentColor; margin-top: 2px; }
.dl-icon { color: currentColor; flex-shrink: 0; }
</style>
