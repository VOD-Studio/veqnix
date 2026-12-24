<template>
  <div class="failed-message-actions" :class="{ 'is-compact': compact }" @pointerdown.stop>
    <button type="button" class="failed-message-actions__retry" aria-label="重发" title="重发"
            :disabled="!retryEnabled" @click.stop="emit('retry')">
      <AppIcon name="refresh" :size="12" aria-hidden="true" />
      <span v-if="!compact">重发</span>
    </button>
    <button v-if="discardable" type="button" class="failed-message-actions__discard"
            aria-label="删除失败消息" title="删除失败消息" @click.stop="emit('discard')">
      <AppIcon name="trash" :size="12" aria-hidden="true" />
      <span v-if="!compact">删除</span>
    </button>
  </div>
</template>

<script setup>
import AppIcon from '@/screen/shared/ui/AppIcon.vue'

defineProps({
  retryEnabled: { type: Boolean, default: true },
  discardable: { type: Boolean, default: false },
  compact: { type: Boolean, default: false }
})
const emit = defineEmits(['retry', 'discard'])
</script>

<style scoped>
.failed-message-actions { display: inline-flex; flex-wrap: wrap; justify-content: center; gap: 6px; }
.failed-message-actions button {
  display: inline-flex;
  min-height: 28px;
  align-items: center;
  justify-content: center;
  gap: 4px;
  padding: 0 9px;
  border: 1px solid transparent;
  border-radius: 6px;
  font-size: 11px;
  font-weight: 600;
  white-space: nowrap;
  cursor: pointer;
}
.failed-message-actions button:hover:not(:disabled) { filter: brightness(1.15); }
.failed-message-actions button:focus-visible { outline: 2px solid #fff; outline-offset: 2px; }
.failed-message-actions button:disabled { opacity: .6; cursor: not-allowed; }
.failed-message-actions__retry { color: var(--screen-text-on-primary); background: var(--screen-color-primary); }
.failed-message-actions .failed-message-actions__discard { color: #fff; border-color: #ffffff77; background: #202020a8; }
.failed-message-actions.is-compact { gap: 4px; }
.failed-message-actions.is-compact button { min-width: 26px; min-height: 26px; padding: 0; }
</style>
