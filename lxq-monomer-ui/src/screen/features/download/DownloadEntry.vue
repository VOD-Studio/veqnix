<template>
  <button v-if="!inApp" type="button" class="download-entry" :class="{ compact }"
          aria-label="下载应用" title="下载应用" aria-haspopup="dialog" @click="open = true">
    <AppIcon name="download" :size="18" /><span v-if="!compact">下载应用</span>
  </button>
  <AppModal v-if="!inApp" v-model="open" placement="center" width="640px" title="下载云门户">
    <DownloadCard v-if="open" @navigate="open = false" />
  </AppModal>
</template>
<script setup>
import { ref, defineAsyncComponent } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import { inApp } from '@/screen/shared/native'
const DownloadCard = defineAsyncComponent(() => import('./DownloadCard.vue'))
defineProps({ compact: Boolean })
const open = ref(false)
</script>
<style scoped>
.download-entry {
  display: inline-flex;
  flex: none;
  align-items: center;
  justify-content: center;
  gap: 6px;
  min-height: 44px;
  padding: 0 12px;
  border: 0;
  border-radius: var(--screen-radius-md);
  font: 600 14px var(--portal-sans);
  color: var(--portal-text);
  background: transparent;
  cursor: pointer;
  white-space: nowrap;
}
.download-entry.compact { width: 44px; padding: 0; }
.download-entry:is(:hover,:active,:focus-visible) { background: var(--portal-soft); color: var(--portal-accent); }
</style>
