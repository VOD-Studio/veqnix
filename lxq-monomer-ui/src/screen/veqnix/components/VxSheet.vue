<template>
  <Transition name="vx-sheet-fade" @before-leave="onBeforeLeave">
    <div v-if="open" class="vx-sheet-backdrop" @click.self="requestClose('backdrop')">
      <VxGlass
        ref="panelRef"
        class="vx-sheet-panel mv"
        kind="thick"
        :radius="36"
        :role="open ? 'dialog' : undefined"
        :aria-modal="open ? 'true' : undefined"
        :aria-label="title || '弹层'"
        tabindex="-1"
        @keydown.esc.stop.prevent="requestClose('escape')"
      >
        <div class="vx-sheet-inner">
          <div class="vx-sheet-grab" aria-hidden="true"></div>
          <header v-if="title" class="vx-sheet-head">
            <h2>{{ title }}</h2>
            <button type="button" class="vx-sheet-close" aria-label="关闭" @click="requestClose('button')">
              <VxIcon name="x" :size="20" />
            </button>
          </header>
          <div class="vx-sheet-body">
            <slot />
          </div>
        </div>
      </VxGlass>
    </div>
  </Transition>
</template>

<script setup>
import { nextTick, onBeforeUnmount, ref, watch } from 'vue'
import VxGlass from './VxGlass.vue'
import VxIcon from './VxIcon.vue'
import { useBackLayer } from '../composables/useBackLayer'

const props = defineProps({
  open: { type: Boolean, default: false },
  title: { type: String, default: '' },
  beforeClose: { type: Function, default: null }
})
const emit = defineEmits(['close'])

const panelRef = ref(null)
let prevFocus = null

function requestClose(reason = 'back') {
  if (props.beforeClose) {
    const res = props.beforeClose(reason)
    if (res === false) return
    if (res && typeof res.then === 'function') {
      res.then((allow) => { if (allow !== false) emit('close') })
      return
    }
  }
  emit('close')
}

function onBeforeLeave(el) {
  const panel = el?.querySelector?.('[role="dialog"]')
  if (panel) {
    panel.removeAttribute('role')
    panel.setAttribute('aria-hidden', 'true')
  }
}

useBackLayer(() => props.open, () => requestClose('back'))

watch(() => props.open, async (v) => {
  if (v) {
    prevFocus = document.activeElement
    await nextTick()
    const el = panelRef.value?.$el || panelRef.value
    if (el && typeof el.focus === 'function') el.focus({ preventScroll: true })
  } else if (prevFocus && prevFocus.isConnected && typeof prevFocus.focus === 'function') {
    prevFocus.focus({ preventScroll: true })
    prevFocus = null
  }
}, { immediate: true })

onBeforeUnmount(() => {
  prevFocus = null
})
</script>

<style scoped>
.vx-sheet-backdrop {
  position: fixed;
  inset: 0;
  z-index: 80;
  background: rgba(var(--scrim), .28);
  display: flex;
  align-items: flex-end;
  justify-content: center;
  padding: 12px 12px calc(12px + var(--vx-safe-bottom));
}

.vx-sheet-panel {
  width: min(100%, 420px);
  max-height: 82dvh;
  outline: none;
}

.vx-sheet-inner {
  width: 100%;
  max-height: 82dvh;
  display: flex;
  flex-direction: column;
  padding: 10px 20px 20px;
}

.vx-sheet-grab {
  width: 36px;
  height: 4px;
  border-radius: 2px;
  background: var(--sub);
  opacity: .28;
  margin: 0 auto 12px;
  flex: none;
}

.vx-sheet-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-bottom: 14px;
  flex: none;
}

.vx-sheet-head h2 {
  margin: 0;
  font-size: 18px;
  line-height: 24px;
  font-weight: 600;
  color: var(--ink);
}

.vx-sheet-close {
  width: 44px;
  height: 44px;
  border-radius: 22px;
  background: var(--fill);
  color: var(--ink);
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
}

.vx-sheet-body {
  overflow-y: auto;
  scrollbar-width: none;
}
.vx-sheet-body::-webkit-scrollbar { display: none; }

.vx-sheet-fade-enter-active,
.vx-sheet-fade-leave-active {
  transition: opacity .24s ease;
}
.vx-sheet-fade-enter-active .vx-sheet-panel,
.vx-sheet-fade-leave-active .vx-sheet-panel {
  transition: transform .36s var(--vx-ease-sheet), opacity .24s ease;
}
.vx-sheet-fade-enter-from,
.vx-sheet-fade-leave-to {
  opacity: 0;
}
.vx-sheet-fade-enter-from .vx-sheet-panel,
.vx-sheet-fade-leave-to .vx-sheet-panel {
  transform: translateY(40px);
  opacity: 0;
}
</style>
