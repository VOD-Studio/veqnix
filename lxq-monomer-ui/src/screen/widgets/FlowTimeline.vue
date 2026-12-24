<template>
  <ol class="flow-timeline" aria-label="筛选流程进度">
    <li
      v-for="node in nodes"
      :key="node.key"
      class="flow-timeline__item"
      :class="`is-${node.status.toLowerCase().replace('_', '-')}`"
    >
      <span class="flow-timeline__dot" aria-hidden="true">
        <template v-if="node.status === 'PASSED'">✓</template>
        <template v-else-if="node.status === 'FAILED'">✕</template>
        <template v-else-if="node.status === 'RUNNING'"></template>
        <template v-else-if="node.status === 'WAITING_HUMAN'">!</template>
      </span>
      <div class="flow-timeline__content">
        <p class="flow-timeline__name">
          {{ node.name }}
          <span v-if="node.hitl" class="flow-timeline__hitl-badge">需你参与</span>
        </p>
        <p class="flow-timeline__status">
          {{ statusText(node.status) }}
          <span v-if="node.durationMs != null && node.status !== 'RUNNING'" class="flow-timeline__duration">
            · {{ (node.durationMs / 1000).toFixed(1) }}s
          </span>
        </p>
      </div>
    </li>
  </ol>
</template>

<script setup>
import { NODE_STATUS_TEXT } from '@/screen/entities/flow/nodes'

// nodes: [{ key, name, hitl, status, durationMs? }]（已按执行顺序合并快照状态）
defineProps({
  nodes: { type: Array, required: true }
})

function statusText(status) {
  return NODE_STATUS_TEXT[status] || status
}
</script>

<style scoped>
.flow-timeline {
  display: flex;
  flex-direction: column;
}

.flow-timeline__item {
  position: relative;
  display: flex;
  gap: var(--screen-space-md);
  padding-bottom: var(--screen-space-lg);
}

/* 连接线 */
.flow-timeline__item:not(:last-child)::before {
  content: '';
  position: absolute;
  left: 11px;
  top: 26px;
  bottom: 0;
  width: 2px;
  background: var(--screen-border-color);
}

.flow-timeline__item.is-passed:not(:last-child)::before {
  background: var(--screen-color-success);
}

.flow-timeline__dot {
  position: relative;
  z-index: 1;
  flex-shrink: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  width: 24px;
  height: 24px;
  border-radius: 50%;
  background: var(--screen-bg-card);
  border: 2px solid var(--screen-border-color);
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-xs);
  font-weight: 700;
}

.is-running .flow-timeline__dot {
  border-color: var(--screen-color-violet);
  animation: flow-pulse 1.5s ease-in-out infinite;
}

.is-running .flow-timeline__dot::after {
  content: '';
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--screen-color-violet);
}

.is-passed .flow-timeline__dot {
  border-color: var(--screen-color-success);
  background: var(--screen-color-success);
  color: #fff;
}

.is-failed .flow-timeline__dot {
  border-color: var(--screen-color-danger);
  background: var(--screen-color-danger);
  color: #fff;
}

.is-waiting-human .flow-timeline__dot {
  border-color: var(--screen-color-warning);
  background: var(--screen-color-warning);
  color: #fff;
  animation: flow-pulse 1.5s ease-in-out infinite;
}

.flow-timeline__name {
  font-size: var(--screen-font-sm);
  font-weight: 600;
  color: var(--screen-text-primary);
  display: flex;
  align-items: center;
  gap: var(--screen-space-sm);
  flex-wrap: wrap;
}

.is-pending .flow-timeline__name {
  color: var(--screen-text-secondary);
  font-weight: 400;
}

.flow-timeline__hitl-badge {
  padding: 1px var(--screen-space-sm);
  border-radius: 999px;
  background: var(--screen-color-warning-soft);
  color: var(--screen-color-warning);
  font-size: var(--screen-font-xs);
  font-weight: 400;
}

.flow-timeline__status {
  margin-top: 2px;
  font-size: var(--screen-font-xs);
  color: var(--screen-text-secondary);
}

.is-running .flow-timeline__status {
  color: var(--screen-color-violet);
}

.is-waiting-human .flow-timeline__status {
  color: var(--screen-color-warning);
}

.flow-timeline__duration {
  color: var(--screen-text-placeholder);
}

@keyframes flow-pulse {
  0%, 100% {
    box-shadow: 0 0 0 0 rgba(140, 95, 66, 0.32);
  }

  50% {
    box-shadow: 0 0 0 6px rgba(140, 95, 66, 0);
  }
}
</style>
