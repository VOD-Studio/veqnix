<template>
  <div class="game-list-feedback">
    <p role="status">
      {{ message }}<span v-if="cached" class="game-list-feedback__previous">以下为上次更新结果。</span>
    </p>
    <AppButton v-if="issue !== 'forbidden'" type="plain" @click="$emit('retry')">重试</AppButton>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'

const props = defineProps({
  issue: { type: String, required: true },
  label: { type: String, required: true },
  cached: Boolean
})
defineEmits(['retry'])

const message = computed(() => ({
  offline: '当前离线，恢复网络后可重试。',
  forbidden: `当前账号无法查看${props.label}。`,
  failed: `${props.label}暂时无法加载。`
}[props.issue] || ''))
</script>

<style scoped>
.game-list-feedback {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 14px;
  padding: 10px 12px;
  margin-block: 6px 12px;
  border-inline-start: 2px solid var(--screen-color-cinnabar);
  background: var(--screen-bg-soft);
  color: var(--screen-text-primary);
  font-size: 13px;
}

.game-list-feedback__previous { color: var(--screen-text-secondary); }
</style>
