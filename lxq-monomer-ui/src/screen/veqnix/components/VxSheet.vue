<template>
  <Transition name="vx-sheet-fade">
    <div v-if="open" class="vx-sheet-backdrop" @click.self="close">
      <VxGlass class="vx-sheet-panel mv" kind="thick" :radius="36" role="dialog" aria-modal="true" :aria-label="title">
        <div class="vx-sheet-inner">
          <div class="vx-sheet-grab" aria-hidden="true"></div>
          <header v-if="title" class="vx-sheet-head">
            <h2>{{ title }}</h2>
            <button type="button" class="vx-sheet-close" aria-label="关闭" @click="close">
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
import { onBeforeUnmount, watch } from 'vue'
import VxGlass from './VxGlass.vue'
import VxIcon from './VxIcon.vue'

const props = defineProps({
  open: { type: Boolean, default: false },
  title: { type: String, default: '' }
})
const emit = defineEmits(['close'])

function close() {
  emit('close')
}

function onBack(e) {
  if (!props.open) return
  e.preventDefault()
  close()
}

watch(() => props.open, (v) => {
  if (v) window.addEventListener('yunmenhu:back', onBack)
  else window.removeEventListener('yunmenhu:back', onBack)
}, { immediate: true })

onBeforeUnmount(() => window.removeEventListener('yunmenhu:back', onBack))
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
  width: 36px;
  height: 36px;
  border-radius: 18px;
  background: var(--fill);
  color: var(--ink);
  display: flex;
  align-items: center;
  justify-content: center;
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
  transition: transform .42s var(--vx-ease-sheet), opacity .24s ease;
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
