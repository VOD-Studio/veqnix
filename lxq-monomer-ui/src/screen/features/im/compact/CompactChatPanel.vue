<template>
  <section v-if="view" class="compact-chat-panel" :data-compact-chat-panel="view.kind"
           :aria-labelledby="titleId" @keydown.esc.stop="back">
    <header class="compact-chat-panel__bar">
      <button type="button" class="compact-chat-panel__icon" :disabled="busy"
              :aria-label="depth > 1 ? '返回上一级' : '返回聊天'" @click="back">
        <AppIcon name="arrow-left" :size="18" />
      </button>
      <h2 :id="titleId" ref="heading" tabindex="-1">{{ titles[view.kind] }}</h2>
      <button v-if="depth > 1" type="button" class="compact-chat-panel__icon" aria-label="关闭操作"
              :disabled="busy" @click="emit('close')">
        <AppIcon name="close" :size="17" />
      </button>
    </header>
    <div ref="body" class="compact-chat-panel__body">
      <CompactMemberPicker v-if="view.kind === 'create' || view.kind === 'invite'" :key="view.kind"
                           :conversation="view.conversation" :current-user-id="currentUserId"
                           :create="view.kind === 'create'" @busy="busy = $event"
                           @created="finish('created', $event)" @invited="back" />
      <CompactGroupPane v-else-if="view.kind === 'group' || view.kind === 'manage'" :key="view.kind"
                        :conversation="view.conversation" :current-user-id="currentUserId"
                        :federated-direct-pending="federatedDirectPending" :federated-direct-error="federatedDirectError"
                        :manage="view.kind === 'manage'" @open="open" @busy="busy = $event"
                        @announcement="emit('announcement', $event)"
                        @message-federated="emit('message-federated', $event)"
                        @message="finish('message-group', $event)" @left="finish('left', $event)" />
      <CompactProfilePane v-else-if="view.kind === 'user'" :key="view.userId" :user-id="view.userId"
                          :current-user-id="currentUserId" :conversation="view.conversation" :federated-member="view.federatedMember"
                          :federated-direct-pending="federatedDirectPending" :federated-direct-error="federatedDirectError"
                          @busy="busy = $event" @saved="emit('profile-saved', $event)"
                          @message-federated="emit('message-federated', $event)"
                          @message-group="finish('message-group', $event)"
                          @message="finish('message-user', $event)" />
    </div>
  </section>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, ref, shallowRef, useId, watch } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import CompactGroupPane from './CompactGroupPane.vue'
import CompactMemberPicker from './CompactMemberPicker.vue'
import CompactProfilePane from './CompactProfilePane.vue'
import './compact-chat-panel.css'

const props = defineProps({
  panel: { type: Object, default: null },
  currentUserId: { type: [String, Number], default: null },
  federatedDirectPending: { type: String, default: '' },
  federatedDirectError: { type: String, default: '' }
})
const emit = defineEmits(['announcement', 'close', 'created', 'left', 'message-federated', 'message-group', 'message-user', 'profile-saved'])

const titles = { create: '发起群聊', group: '群资料', manage: '群管理', invite: '邀请成员', user: '用户资料' }
const titleId = useId()
const heading = ref(null)
const body = ref(null)
const stack = shallowRef([])
const depth = computed(() => stack.value.length)
const view = computed(() => stack.value.at(-1))
const busy = ref(false)
let origin

watch(() => props.panel, (panel, previous) => {
  if (!panel) {
    stack.value = []
    restoreFocus()
    return
  }
  if (!previous) origin = panel.trigger || document.activeElement
  stack.value = [panel]
  busy.value = false
}, { immediate: true })

watch(view, async (next) => {
  if (!next) return
  await nextTick()
  if (view.value !== next) return
  body.value?.scrollTo({ top: 0 })
  heading.value?.focus({ preventScroll: true })
}, { immediate: true })

function restoreFocus() {
  const target = origin?.closest?.('button, a[href], [tabindex]')
  origin = undefined
  nextTick(() => {
    if (target?.isConnected && !target.closest('[inert]')) target.focus({ preventScroll: true })
  })
}

function open(panel) {
  if (!busy.value) stack.value = [...stack.value, panel]
}

function back() {
  if (busy.value) return
  if (depth.value === 1) return emit('close')
  stack.value = stack.value.slice(0, -1)
}

function finish(event, payload) {
  emit('close')
  emit(event, payload)
}

onBeforeUnmount(restoreFocus)
</script>
