<template>
  <button v-if="preview" type="button" class="group-announcement-bar" data-no-scene-pulse :class="{ 'is-unread': unread }"
          aria-label="查看群公告" @click="$emit('open', $event.currentTarget)">
    <AppIcon name="megaphone" :size="16" />
    <strong>群公告</strong>
    <span class="group-announcement-bar__preview">{{ preview }}</span>
    <span v-if="unread" class="group-announcement-bar__badge">新</span>
    <span class="group-announcement-bar__view" aria-hidden="true">查看</span>
    <AppIcon class="group-announcement-bar__chevron" name="chevron-down" :size="15" />
  </button>
</template>

<script setup>
import AppIcon from '@/screen/shared/ui/AppIcon.vue'

defineProps({
  preview: { type: String, default: '' },
  unread: Boolean
})
defineEmits(['open'])
</script>

<style scoped>
.group-announcement-bar {
  display: flex;
  flex: 0 0 38px;
  align-items: center;
  gap: 8px;
  min-width: 0;
  min-height: 38px;
  margin: 8px 14px 0;
  padding: 0 10px;
  color: var(--screen-text-primary);
  background: var(--screen-bg-soft);
  border: 1px solid var(--screen-border-color-light);
  border-radius: 8px;
  font-size: 12px;
  text-align: start;
  cursor: pointer;
  touch-action: manipulation;
  transition: background-color 150ms ease, border-color 150ms ease;
}
.group-announcement-bar:hover { border-color: var(--screen-border-hover); }
.group-announcement-bar:focus-visible { outline: 2px solid var(--screen-color-primary); outline-offset: 2px; }
.group-announcement-bar.is-unread { box-shadow: inset 2px 0 var(--screen-color-cinnabar); }
.group-announcement-bar > :not(.group-announcement-bar__preview) { flex: none; }
.group-announcement-bar__preview { flex: 1; overflow: hidden; color: var(--screen-text-secondary); text-overflow: ellipsis; white-space: nowrap; }
.group-announcement-bar__badge { color: var(--screen-color-cinnabar); font-weight: 700; }
.group-announcement-bar__view { color: var(--portal-accent, var(--screen-color-accent)); font-weight: 650; }
.group-announcement-bar__chevron { margin-inline-start: -5px; transform: rotate(-90deg); color: var(--screen-text-secondary); }
@media (max-width: 767px) { .group-announcement-bar { flex-basis: 44px; min-height: 44px; margin-inline: 10px; gap: 6px; } }
</style>
