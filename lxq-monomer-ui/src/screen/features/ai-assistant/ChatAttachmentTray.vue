<template>
  <div v-if="items.length" class="chat-attach-tray">
    <div v-for="item in items" :key="item.uid" class="chat-attach-tray__chip" :class="{ 'is-failed': item.status === 'failed' }">
      <!-- 图片：缩略图（上传中用本地 objectURL 乐观预览），点击看大图 -->
      <button v-if="item.kind === 'image'" type="button" class="chat-attach-tray__thumb"
              :title="`预览 ${item.name}`" :aria-label="`预览 ${item.name}`" @click="previewItem(item)">
        <img v-resource-image="{ lazy: false }" :src="item.localUrl" alt="" />
        <span class="chat-attach-tray__zoom" aria-hidden="true">
          <AppIcon v-if="appPhone" name="zoom-in" /><i v-else class="fa-solid fa-magnifying-glass-plus" aria-hidden="true"></i>
        </span>
        <span v-if="item.status === 'uploading'" class="chat-attach-tray__mask"><AppIcon v-if="appPhone" name="clock" /><i v-else class="fa-solid fa-spinner fa-spin" aria-hidden="true"></i></span>
        <span v-else-if="item.status === 'failed'" class="chat-attach-tray__mask is-fail"><AppIcon v-if="appPhone" name="exclamation" /><i v-else class="fa-solid fa-exclamation" aria-hidden="true"></i></span>
      </button>
      <!-- 文档：类型色块 + 名称/大小 -->
      <div v-else class="chat-attach-tray__file">
        <span class="chat-attach-tray__badge" :style="{ background: fileTheme(item.name) }">{{ badgeText(item.name) }}</span>
        <span class="chat-attach-tray__meta">
          <span class="chat-attach-tray__name" :title="item.name">{{ item.name }}</span>
          <span class="chat-attach-tray__size">
            <template v-if="item.status === 'uploading'"><AppIcon v-if="appPhone" name="clock" /><i v-else class="fa-solid fa-spinner fa-spin" aria-hidden="true"></i> 上传中</template>
            <template v-else-if="item.status === 'failed'">上传失败</template>
            <template v-else>{{ formatSize(item.size) }}</template>
          </span>
        </span>
      </div>
      <!-- 重试 / 移除 -->
      <button v-if="item.status === 'failed'" type="button" class="chat-attach-tray__btn is-retry" aria-label="重新上传" @click="$emit('retry', item)">
        <AppIcon v-if="appPhone" name="refresh" /><i v-else class="fa-solid fa-rotate-right" aria-hidden="true"></i>
      </button>
      <button type="button" class="chat-attach-tray__btn" aria-label="移除附件" @click="$emit('remove', item)">
        <AppIcon v-if="appPhone" name="close" /><i v-else class="fa-solid fa-xmark" aria-hidden="true"></i>
      </button>
    </div>
  </div>

  <!-- 输入区 chip 的大图预览（上传中也可看本地 objectURL） -->
  <AttachLightbox v-model="previewIndex" :urls="previewUrls" />
</template>

<script setup>
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { useAppPhone } from '@/screen/shared/composables/useAppPhone'
import { ref } from 'vue'
import AttachLightbox from './AttachLightbox.vue'
import { fileTheme, formatSize, extOf, resolveAttachmentUrl } from './attachment'

const appPhone = useAppPhone()
defineProps({
  /** 待发送附件：{ uid, kind, name, size, status: uploading|done|failed, localUrl, url } */
  items: { type: Array, default: () => [] }
})

defineEmits(['remove', 'retry'])

const previewIndex = ref(-1)
const previewUrls = ref([])

/** 点击图片 chip：优先本地预览（上传中立即可看），完成后切服务端地址 */
function previewItem(item) {
  previewUrls.value = [item.localUrl || resolveAttachmentUrl(item.url)]
  previewIndex.value = 0
}

function badgeText(name) {
  return (extOf(name) || 'file').slice(0, 4)
}
</script>

<style scoped>
.chat-attach-tray { display: flex; flex-wrap: wrap; gap: 8px; padding: 2px; }
.chat-attach-tray__chip { position: relative; display: inline-flex; max-width: 232px; align-items: center; padding: 5px 24px 5px 6px; background-color: var(--screen-bg-card); background-image:var(--screen-paper-noise); border: 1px solid var(--screen-border-color); border-radius: 9px; animation: tray-in .2s ease; }
.chat-attach-tray__chip.is-failed { border-color: var(--screen-color-danger); }
@keyframes tray-in { from { opacity: 0; transform: translateY(5px); } to { opacity: 1; transform: translateY(0); } }
.chat-attach-tray__thumb { position: relative; width: 50px; height: 50px; padding: 0; overflow: hidden; background: var(--screen-bg-soft); border: 0; border-radius: 6px; cursor: zoom-in; }
.chat-attach-tray__thumb img { display: block; width: 100%; height: 100%; object-fit: cover; }
/* 悬停放大提示（上传状态遮罩之上不可见时段除外） */
.chat-attach-tray__zoom {
  position: absolute; inset: 0; z-index: 1;
  display: grid; place-items: center;
  color: #fff; font-size: 13px;
  background: rgba(26, 26, 26, .38);
  opacity: 0; transition: opacity .16s ease;
}
.chat-attach-tray__thumb:hover .chat-attach-tray__zoom,
.chat-attach-tray__thumb:focus-visible .chat-attach-tray__zoom { opacity: 1; }
.chat-attach-tray__mask { position: absolute; inset: 0; z-index: 2; display: grid; place-items: center; color: #fff; font-size: 12px; background: rgba(26, 26, 26, .42); }
.chat-attach-tray__mask.is-fail { font-size: 15px; font-weight: 700; background: var(--screen-color-danger); }
.chat-attach-tray__file { display: flex; min-width: 0; align-items: center; gap: 8px; }
.chat-attach-tray__badge { display: flex; width: 32px; height: 38px; flex: 0 0 auto; align-items: center; justify-content: center; color: #fff; font-size: 9px; font-weight: 700; text-transform: uppercase; border-radius: 5px; clip-path: polygon(0 0, 100% 0, 100% 78%, 78% 100%, 0 100%); }
.chat-attach-tray__meta { display: flex; min-width: 0; flex-direction: column; }
.chat-attach-tray__name { max-width: 148px; overflow: hidden; color: var(--screen-text-primary); font-size: 12px; text-overflow: ellipsis; white-space: nowrap; }
.chat-attach-tray__size { display: inline-flex; margin-top: 2px; align-items: center; gap: 4px; color: var(--screen-text-placeholder); font-size: 10.5px; }
.chat-attach-tray__chip.is-failed .chat-attach-tray__size { color: var(--screen-color-danger); }
.chat-attach-tray__btn { position: absolute; top: -6px; right: -6px; display: grid; width: 18px; height: 18px; place-items: center; padding: 0; color: #fff; font-size: 9px; background: rgba(23, 23, 23, .82); border: 0; border-radius: 50%; box-shadow: 0 2px 6px rgba(0, 0, 0, .25); cursor: pointer; }
.chat-attach-tray__btn:hover { transform: scale(1.12); }
.chat-attach-tray__btn.is-retry { right: 15px; background: var(--screen-color-warning); }
</style>
