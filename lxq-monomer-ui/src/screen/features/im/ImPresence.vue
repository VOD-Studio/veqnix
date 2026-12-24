<template>
  <span class="im-presence" :data-presence="online ? 'online' : 'offline'">
    {{ online ? '在线' : '离线' }}
  </span>
</template>

<script setup>
defineProps({ online: { type: Boolean, default: false } })
</script>

<style scoped>
.im-presence {
  display: inline-flex;
  flex: none;
  align-items: center;
  gap: 4px;
  padding: 1px 6px;
  border: 1px solid var(--screen-border-hairline);
  border-radius: 999px;
  background: var(--screen-bg-soft);
  color: var(--screen-text-secondary);
  font-size: 12px;
  font-weight: 650;
  line-height: 1.25;
  white-space: nowrap;
}

.im-presence::before {
  width: 6px;
  height: 6px;
  flex: none;
  border: 1px solid currentColor;
  border-radius: 50%;
  content: '';
}

.im-presence[data-presence='online'] {
  border-color: transparent;
  background: var(--screen-color-success-soft);
  color: var(--screen-color-success);
}

.im-presence[data-presence='online']::before { background: currentColor; }
</style>
