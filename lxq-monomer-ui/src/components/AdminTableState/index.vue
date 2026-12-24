<template>
  <div class="admin-table-state" :data-state="state">
    <div v-if="selected && state === 'ready' && $slots.batch" class="admin-table-state__batch">
      <span role="status">已选 {{ selected }} 项</span>
      <slot name="batch" />
    </div>

    <div :aria-busy="loading">
      <div v-show="state === 'ready' || (state === 'loading' && rows.length)" :inert="loading">
        <slot />
      </div>

      <div v-if="state === 'loading' && !rows.length" ref="skeleton" class="admin-table-state__skeleton"
           :class="{ 'is-breathing': inView && visibility === 'visible' }" aria-hidden="true">
        <div v-for="row in 5" :key="row" class="admin-table-state__skeleton-row">
          <span v-for="cell in 4" :key="cell" />
        </div>
      </div>
    </div>

    <p v-if="state === 'loading'" :class="rows.length ? 'admin-table-state__notice' : 'admin-table-state__sr'" role="status">正在加载数据</p>
    <p v-else-if="state === 'empty'" class="admin-table-state__placeholder" role="status">{{ emptyText }}</p>
    <div v-else-if="state === 'error'" class="admin-table-state__placeholder">
      <p role="alert">{{ typeof error === 'string' ? error : '加载失败，请重试' }}</p>
      <el-button type="primary" plain @click="$emit('retry')">重试</el-button>
    </div>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { useDocumentVisibility, useElementVisibility } from '@vueuse/core'

const props = defineProps({
  loading: Boolean,
  error: [String, Boolean],
  rows: { type: Array, default: () => [] },
  selected: { type: Number, default: 0 },
  emptyText: { type: String, default: '暂无数据' }
})
defineEmits(['retry'])

const skeleton = ref(null)
const inView = useElementVisibility(skeleton)
const visibility = useDocumentVisibility()
const state = computed(() => {
  if (props.loading) return 'loading'
  if (props.error) return 'error'
  return props.rows.length ? 'ready' : 'empty'
})
</script>

<style scoped>
.admin-table-state {
  position: relative;
  min-width: 0;
}

.admin-table-state__batch {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 6px 10px;
  padding: 8px 12px;
  border: 1px solid var(--admin-divider);
  border-bottom: 0;
  background: var(--admin-selected);
  color: var(--admin-text);
  font-size: 13px;
}

.admin-table-state__batch > :deep(.el-button) { margin-inline-start: 0; }

.admin-table-state__placeholder {
  display: grid;
  min-height: 176px;
  align-content: center;
  justify-items: center;
  gap: 12px;
  margin: 0;
  padding: 18px;
  border: 1px solid var(--admin-divider);
  background: var(--admin-surface);
  color: var(--admin-muted);
  text-align: center;
}

.admin-table-state__placeholder p { margin: 0; }

.admin-table-state__notice {
  position: absolute;
  z-index: 4;
  inset: 46px auto auto 50%;
  translate: -50% 0;
  margin: 0;
  padding: 6px 12px;
  border: 1px solid var(--admin-divider);
  border-radius: 4px;
  background: var(--admin-overlay);
  color: var(--admin-text);
  white-space: nowrap;
}

.admin-table-state__sr {
  position: absolute;
  width: 1px;
  height: 1px;
  margin: -1px;
  padding: 0;
  clip-path: inset(50%);
  overflow: hidden;
  white-space: nowrap;
}

.admin-table-state__skeleton {
  display: grid;
  overflow: hidden;
  border: 1px solid var(--admin-divider);
  background: var(--admin-surface);
  animation: admin-table-breathe 1.8s var(--motion-ease) infinite;
  animation-play-state: paused;
}

.admin-table-state__skeleton.is-breathing { animation-play-state: running; }

.admin-table-state__skeleton-row {
  display: grid;
  grid-template-columns: .65fr 1.25fr 1fr 1.4fr;
  align-items: center;
  gap: 7%;
  min-height: 44px;
  padding-inline: 12px;
  border-bottom: 1px solid var(--admin-divider);
}

.admin-table-state__skeleton-row:first-child { background: var(--admin-header); }
.admin-table-state__skeleton-row:last-child { border-bottom: 0; }

.admin-table-state__skeleton-row span {
  height: 9px;
  border-radius: 3px;
  background: var(--admin-border);
}

@keyframes admin-table-breathe {
  0%, 100% { opacity: .65; }
  50% { opacity: 1; }
}

@media (prefers-reduced-motion: reduce) {
  .admin-table-state__skeleton { animation: none; }
}
</style>
