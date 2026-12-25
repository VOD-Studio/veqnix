<template>
  <VxGlass
    v-if="auth.isLoggedIn"
    tag="button"
    type="button"
    kind="thin"
    class="vx-bell-btn vx-tap"
    :radius="22"
    :aria-label="badge ? `站内通知，${badge} 条未读` : '站内通知'"
    @click="openNotify"
  >
    <VxIcon name="bell" :size="20" />
    <span v-if="badge" class="vx-bell-badge" aria-hidden="true">{{ badge }}</span>
  </VxGlass>
</template>

<script setup>
import { computed, inject } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { useNotifyStore } from '@/screen/app/store/notify'
import VxGlass from './VxGlass.vue'
import VxIcon from './VxIcon.vue'

const auth = useAuthStore()
const notify = useNotifyStore()
const openNotify = inject('vx-open-notify', () => {})

const badge = computed(() => {
  const n = Number(notify.unreadCount || 0)
  if (n <= 0) return ''
  return n > 99 ? '99+' : String(n)
})
</script>

<style scoped>
.vx-bell-btn {
  position: relative;
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-bell-badge {
  position: absolute;
  top: 3px;
  right: 3px;
  min-width: 17px;
  height: 17px;
  padding: 0 4px;
  border-radius: 999px;
  background: var(--err);
  color: #fff;
  font-size: 10px;
  font-weight: 700;
  line-height: 17px;
  text-align: center;
  font-variant-numeric: tabular-nums;
  box-shadow: 0 0 0 1.5px var(--card);
}
</style>
