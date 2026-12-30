<template>
  <button v-bind="$attrs" type="button" class="qq-invite" :class="'qq-invite--' + variant" :disabled="busy"
          :aria-busy="busy" :aria-label="label" :title="label" data-no-scene-pulse @click="send">
    <span class="qq-invite__face">
      <i aria-hidden="true"></i>
      <span>{{ variant === 'compact' ? '邀请' : variant === 'contact' ? 'QQ 邀请' : 'QQ 邀请上线' }}</span>
    </span>
  </button>
  <AppConfirm :state="confirmState" @settle="settle" />
</template>

<script setup>
import { useRemarkStore } from '@/screen/app/store/remark'
import { computed } from 'vue'
import { inApp } from '@/screen/shared/native'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
defineOptions({ inheritAttrs:false })
const { confirmState, confirm, settle } = useConfirm()
import { inviteViaQq, isInviting } from './inviteViaQq'

const props = defineProps({ peer: { type: Object, required: true }, variant: { type: String, default: 'contact' } })
const emit = defineEmits(['start'])
const remarks = useRemarkStore()
const busy = computed(() => isInviting(props.peer))
const label = computed(() => {
  const p = props.peer
  const name = p.peerUserId != null ? remarks.peerNameOf(p, '好友') : remarks.contactNameOf(p, '好友')
  return busy.value ? '正在打开分享' : '通过 QQ 邀请' + name + '上线'
})

async function send(event) {
  const peer = props.peer
  const trigger = event.currentTarget
  if (inApp) {
    const accepted = await confirm({ title: label.value + '？', message: '符合条件时 QQ 会直接打开好友预览。如出现联系人列表，请手动选择这位好友。', confirmText: '前往 QQ 分享' })
    if (!accepted || peer !== props.peer || busy.value) return
  }
  inviteViaQq(peer, { currentTarget: trigger })
  emit('start')
}
</script>

<style scoped>
button.qq-invite {
  --qq-ink: #0067a9;
  --qq-icon: #0099e7;
  --qq-wash: #e9f7ff;
  --qq-hover: #d6efff;
  --qq-line: #bce7fe;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  flex: none;
  min-height: 48px;
  padding: 0;
  border: 0;
  background: transparent;
  color: var(--qq-ink);
  font: inherit;
  cursor: pointer;
  border-radius: 12px;
}
html:is([data-resolved-appearance='dark'], [data-portal-theme='tech'], [data-veqnix-mode='dark'], .dark:not([data-resolved-appearance])) .qq-invite {
  --qq-ink: #8cdaff;
  --qq-icon: #52c4ff;
  --qq-wash: #119fef24;
  --qq-hover: #119fef40;
  --qq-line: #4bc2ff50;
}
.qq-invite__face {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 5px;
  padding: 0 11px;
  min-height: 31px;
  border: 1px solid var(--qq-line);
  border-radius: 999px;
  background: var(--qq-wash);
  white-space: nowrap;
  font-size: 13px;
  font-weight: 600;
  line-height: 1.25;
  transition: background-color .15s, border-color .15s;
}
.qq-invite i {
  display: block;
  width: 16px;
  height: 17px;
  background: var(--qq-icon);
  mask: url('@/assets/icons/svg/qq.svg') center / contain no-repeat;
}
.qq-invite:focus-visible { outline: 2px solid var(--qq-icon); outline-offset: 1px; }
.qq-invite:disabled { opacity: .58; cursor: progress; }
@media (hover: hover) {
  .qq-invite:hover:not(:disabled) .qq-invite__face { background-color: var(--qq-hover); border-color: var(--qq-icon); }
}
.qq-invite:active:not(:disabled) .qq-invite__face { background: #006eb5; color: #fff; }
.qq-invite:active:not(:disabled) i { background: currentColor; }
.qq-invite--contact { margin-inline-end: 6px; }
.qq-invite--compact .qq-invite__face { min-height: 28px; font-size: 12px; gap: 4px; padding: 0 8px; }
.qq-invite--compact i { width: 15px; height: 16px; }
button.qq-invite--profile { width: 100%; }
.qq-invite--profile .qq-invite__face { width: 100%; border-radius: 9px; min-height: 38px; }
button.qq-invite--menu { width: 100%; justify-content: flex-start; }
.qq-invite--menu .qq-invite__face { background: transparent; border-color: transparent; gap: 8px; padding: 0; }
@media (max-width: 359px) {
  .qq-invite--compact .qq-invite__face { padding-inline: 5px; gap: 2px; }
}
@media (max-width: 600px) {
  .qq-invite--contact { margin-inline-end: 12px; }
  .qq-invite--contact .qq-invite__face { min-height: 34px; }
}
</style>
