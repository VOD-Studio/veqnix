<template>
  <div v-if="items.length" class="attach-tray">
    <div v-for="item in items" :key="item.uid" class="attach-chip" :class="{ failed: item.status === 'failed' }">
      <!-- 图片：缩略图（上传中用本地 objectURL 乐观预览），el-image 点击看大图 -->
      <div v-if="item.kind === 'image'" class="chip-thumb" :title="`预览 ${item.name}`">
        <el-image class="chip-thumb-img" :src="adminPreview(item.url || item.localUrl)" :preview-src-list="[adminOriginal(item.url || item.localUrl)]"
                  fit="cover" preview-teleported :z-index="3000" hide-on-click-modal>
          <template #error>
            <div class="chip-thumb-broken">图片已失效</div>
          </template>
        </el-image>
        <span class="chip-zoom" aria-hidden="true">
          <svg viewBox="0 0 24 24" width="14" height="14" fill="none">
            <circle cx="11" cy="11" r="7" stroke="#fff" stroke-width="2"/>
            <path d="m16.5 16.5 4 4M11 8v6M8 11h6" stroke="#fff" stroke-width="2" stroke-linecap="round"/>
          </svg>
        </span>
        <span v-if="item.status === 'uploading'" class="chip-mask"><span class="mini-spinner"></span></span>
        <span v-else-if="item.status === 'failed'" class="chip-mask fail">!</span>
      </div>
      <!-- 文档：类型色块 + 名称/大小 -->
      <div v-else class="chip-file">
        <span class="file-badge" :style="{ background: theme(item.name) }">{{ badgeText(item.name) }}</span>
        <span class="file-meta">
          <span class="file-name" :title="item.name">{{ item.name }}</span>
          <span class="file-size">
            <span v-if="item.status === 'uploading'" class="uploading-label"><span class="mini-spinner"></span> 上传中</span>
            <span v-else-if="item.status === 'failed'" class="failed-label">上传失败</span>
            <template v-else>{{ formatSize(item.size) }}</template>
          </span>
        </span>
      </div>
      <!-- 重试 / 移除 -->
      <button v-if="item.status === 'failed'" class="chip-btn retry" title="重新上传" @click="$emit('retry', item)">
        <svg viewBox="0 0 24 24" width="12" height="12" fill="none">
          <path d="M4 12a8 8 0 1 1 2.3 5.6M4 20v-5h5" stroke="currentColor" stroke-width="2.2" stroke-linecap="round" stroke-linejoin="round"/>
        </svg>
      </button>
      <button class="chip-btn remove" title="移除" @click="$emit('remove', item)">
        <svg viewBox="0 0 24 24" width="12" height="12" fill="none">
          <path d="M6 6l12 12M18 6 6 18" stroke="currentColor" stroke-width="2.4" stroke-linecap="round"/>
        </svg>
      </button>
    </div>
  </div>
</template>

<script setup>
import { adminOriginal, adminPreview } from '@/utils/adminImage'
import { fileTheme, formatSize, extOf } from './attachment'

defineProps({
  /** 待发送附件：{ uid, kind, name, size, status: uploading|done|failed, localUrl, url } */
  items: { type: Array, default: () => [] }
})

defineEmits(['remove', 'retry'])

function theme(name) {
  return fileTheme(name)
}

/** 文档色块文案：扩展名（最多 4 字符） */
function badgeText(name) {
  const ext = extOf(name)
  return (ext || 'file').slice(0, 4)
}
</script>

<style scoped>
.attach-tray {
  display: flex; flex-wrap: wrap; gap: 8px;
  padding: 0 2px;
}
.attach-chip {
  position: relative;
  display: inline-flex; align-items: center;
  background: var(--chat-surface, #fff);
  border: 1px solid var(--chat-line-strong, rgba(120, 130, 160, .18));
  border-radius: 10px;
  padding: 5px 26px 5px 6px;
  max-width: 240px;
  animation: tray-in .2s ease;
}
.attach-chip.failed { border-color: var(--el-color-danger-light-5); }
@keyframes tray-in { from { opacity: 0; transform: translateY(6px); } to { opacity: 1; transform: translateY(0); } }

/* 图片缩略图（el-image 点击看大图） */
.chip-thumb { position: relative; width: 52px; height: 52px; border-radius: 7px; overflow: hidden; background: var(--admin-hover); cursor: zoom-in; }
.chip-thumb-img { width: 100%; height: 100%; display: block; }
.chip-thumb-broken { display: grid; width: 100%; height: 100%; place-items: center; font-size: 9px; color: var(--chat-faint, #b3bbcf); }
/* 悬停放大提示（不拦截点击，预览由 el-image 处理） */
.chip-zoom {
  position: absolute; inset: 0; z-index: 1;
  display: flex; align-items: center; justify-content: center;
  background: rgba(20, 26, 45, .35);
  opacity: 0; transition: opacity .16s ease;
  pointer-events: none;
}
.chip-thumb:hover .chip-zoom { opacity: 1; }
.chip-mask {
  position: absolute; inset: 0; z-index: 2;
  display: flex; align-items: center; justify-content: center;
  background: rgba(20, 26, 45, .45);
}
.chip-mask.fail { color: #fff; font-weight: 700; font-size: 18px; background: rgba(245, 108, 108, .55); }

/* 文档卡片 */
.chip-file { display: flex; align-items: center; gap: 8px; min-width: 0; }
.file-badge {
  flex-shrink: 0;
  width: 34px; height: 40px; border-radius: 6px;
  color: var(--admin-text); font-size: 10px; font-weight: 700;
  display: flex; align-items: center; justify-content: center;
  text-transform: uppercase;
  clip-path: polygon(0 0, 100% 0, 100% 78%, 78% 100%, 0 100%);
}
.file-meta { display: flex; flex-direction: column; min-width: 0; }
.file-name {
  font-size: 12px; color: var(--chat-ink, #2b3350);
  overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 150px;
}
.file-size { font-size: 10.5px; color: var(--chat-faint, #b3bbcf); margin-top: 2px; display: inline-flex; align-items: center; gap: 4px; }
.uploading-label, .failed-label { display: inline-flex; align-items: center; gap: 4px; }
.failed-label { color: var(--el-color-danger); }

/* 操作按钮 */
.chip-btn {
  position: absolute; top: -6px; right: -6px;
  width: 18px; height: 18px; padding: 0;
  border: none; border-radius: 50%; cursor: pointer;
  display: flex; align-items: center; justify-content: center;
  color: #fff;
  box-shadow: 0 2px 6px rgba(40, 50, 90, .25);
  transition: transform .15s ease;
}
.chip-btn:hover { transform: scale(1.15); }
.chip-btn.remove { background: rgba(60, 70, 100, .8); }
.chip-btn.retry { color: var(--el-color-warning); background: var(--el-color-warning-light-9); right: 14px; }

.mini-spinner {
  width: 10px; height: 10px; border-radius: 50%;
  border: 2px solid rgba(255, 255, 255, .35); border-top-color: #fff;
  animation: spin .8s linear infinite;
}
.uploading-label .mini-spinner {
  border-color: var(--admin-divider); border-top-color: var(--admin-accent);
}
@keyframes spin { to { transform: rotate(360deg); } }
</style>
