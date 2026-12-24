<template>
  <div v-if="message" class="invite-link">
    <p role="status">{{ message }}</p>
    <AppButton v-if="status === 'error'" type="plain" @click="resolveInvite">重试</AppButton>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'

const props = defineProps({
  inviteId: { type: [String, Array], default: null },
  loadInvites: { type: Function, required: true }
})
const emit = defineEmits(['resolved'])
const status = ref('')
const errorMessage = ref('')
let sequence = 0

const message = computed(() => ({
  loading: '正在核对邀请状态…',
  missing: '这条邀请已处理、已失效，或当前账号无法访问。',
  error: errorMessage.value
}[status.value] || ''))

async function resolveInvite() {
  const id = props.inviteId
  const request = ++sequence
  emit('resolved', null)
  status.value = id ? 'loading' : ''
  if (!id) return
  try {
    const pending = await props.loadInvites()
    if (request !== sequence) return
    const invite = typeof id === 'string' && pending?.find(item => String(item.id) === id)
    status.value = invite ? '' : 'missing'
    if (invite) emit('resolved', invite)
  } catch {
    if (request !== sequence) return
    errorMessage.value = navigator.onLine ? '暂时无法查询邀请状态。' : '网络已断开，恢复后可重试。'
    status.value = 'error'
  }
}

watch(() => props.inviteId, resolveInvite, { immediate: true })
onBeforeUnmount(() => { sequence++ })
</script>

<style scoped>
.invite-link {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 8px 16px;
  margin-block: 12px;
  padding: 9px 14px;
  color: var(--screen-text-primary);
  background: var(--screen-bg-soft);
  border-inline-start: 2px solid var(--screen-color-cinnabar);
  font-size: 14px;
}
</style>
