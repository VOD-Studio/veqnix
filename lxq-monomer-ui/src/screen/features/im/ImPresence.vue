<template>
  <span v-if="bot || im.presenceKnown" class="im-presence" :data-presence="state">
    {{ bot ? (online ? '可用' : '已暂停') : online ? '在线' : away ? '暂离' : '离线' }}
  </span>
</template>

<script setup>
import { computed } from 'vue'
import { useImStore } from '@/screen/app/store/im'
const props = defineProps({ online: Boolean, away: Boolean, bot: Boolean })
const im = useImStore()
const state = computed(() => props.bot ? 'bot' : props.online ? 'online' : props.away ? 'away' : 'offline')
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
.im-presence[data-presence='away'] {
  color: var(--screen-color-warning, #996000);
  background: color-mix(in srgb, currentColor 10%, transparent);
}
.im-presence[data-presence='away']::before { background: currentColor; }
.im-presence[data-presence='bot']::before { display: none; }
</style>
