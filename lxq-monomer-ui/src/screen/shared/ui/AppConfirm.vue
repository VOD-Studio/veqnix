<template>
  <AppModal
    :placement="placement"
    :model-value="state.open"
    :title="state.title || '请确认'"
    :description-id="messageId"
    :container="container"
    width="min(420px, 94vw)"
    :close-on-mask="!state.loading"
    :dismissible="!state.loading"
    @update:model-value="(value) => !value && $emit('settle', false)"
  >
    <slot name="symbol" />
    <p :id="messageId" class="app-confirm__message">{{ state.message }}</p>
    <template #footer>
      <AppButton class="confirm-action" type="plain" autofocus :disabled="state.loading" @click="$emit('settle', false)">{{ state.cancelText || '取消' }}</AppButton>
      <AppButton class="confirm-action" :type="state.danger ? 'danger' : 'primary'" :loading="state.loading" @click="$emit('settle', true)">
        {{ state.confirmText || '确定' }}
      </AppButton>
    </template>
  </AppModal>
</template>

<script setup>
import { useId } from 'vue'
import AppButton from './AppButton.vue'
import AppModal from './AppModal.vue'

// 配合 useConfirm() 使用：页面里放 <AppConfirm :state="confirmState" @settle="settle" />
defineProps({
  placement: { type: String, default: 'center' },
  state: { type: Object, required: true },
  container: { type: Object, default: null }
})
defineEmits(['settle'])
const messageId = useId()
</script>

<style scoped>
.app-confirm__message {
  color: var(--screen-text-regular);
  font-size: 13px;
  line-height: 1.7;
}
@media (max-width: 767px) {
  .app-confirm__message { font-size: 15px; }
  .app-button.confirm-action { flex:1 1 0; min-width:0; min-height:48px; padding:0 10px; border-radius:999px; font-size:16px; }
  .confirm-action.app-button--plain { background:var(--tile, var(--screen-bg-soft)); color:var(--screen-text-primary); border:0; }
  .confirm-action.app-button--danger { background:#c93439; color:white; border:0; }
  html:is([data-resolved-appearance='dark'], [data-portal-theme='tech']) .confirm-action.app-button--danger { background:#ff6b6b; color:#141824; }
}
</style>
