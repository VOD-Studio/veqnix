<template>
  <div ref="rootRef" class="quick-message-picker">
    <button ref="triggerRef" type="button" class="quick-message-picker__trigger"
            :class="{ 'is-open': open }" :disabled="disabled" aria-haspopup="dialog"
            :aria-expanded="open" @click.stop="toggle">
      <span class="quick-message-picker__spark" aria-hidden="true">✦</span>
      快捷消息
      <span v-if="messages.length" class="quick-message-picker__count">{{ messages.length }}</span>
    </button>

    <Teleport to="body">
      <Transition name="quick-message-pop">
        <section v-if="open" ref="panelRef" class="quick-message-popover" :style="panelStyle"
                 role="dialog" aria-label="聊天快捷消息" @click.stop>
          <header>
            <div>
              <strong>快捷消息</strong>
              <small>点击后立即发送</small>
            </div>
            <button type="button" aria-label="关闭快捷消息" @click="close">×</button>
          </header>
          <div class="quick-message-popover__list" v-sliding-highlight="{ items: 'button' }">
            <p v-if="loading" class="quick-message-popover__hint tech-loading tech-loading--inline">常用语同步中…</p>
            <p v-else-if="!messages.length" class="quick-message-popover__hint">暂无可用快捷消息</p>
            <button v-for="(message, index) in messages" v-else :key="message.id ?? index" type="button"
                    :disabled="disabled" @click="choose(message.content)">
              <span>{{ index + 1 }}</span>
              <b>{{ message.content }}</b>
            </button>
          </div>
        </section>
      </Transition>
    </Teleport>
  </div>
</template>

<script setup>
import { nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

defineProps({
  messages: { type: Array, default: () => [] },
  loading: { type: Boolean, default: false },
  disabled: { type: Boolean, default: false }
})

const emit = defineEmits(['select', 'open'])
const rootRef = ref(null)
const triggerRef = ref(null)
const panelRef = ref(null)
const open = ref(false)
const panelStyle = ref({})

function updatePosition() {
  if (!open.value || !triggerRef.value) return
  const rect = triggerRef.value.getBoundingClientRect()
  const viewportWidth = window.innerWidth
  const viewportHeight = window.innerHeight
  const width = Math.min(340, viewportWidth - 24)
  const left = Math.max(12, Math.min(rect.right - width, viewportWidth - width - 12))
  const below = viewportHeight - rect.bottom - 12
  const above = rect.top - 12

  if (below >= 210 || below >= above) {
    panelStyle.value = {
      top: `${rect.bottom + 7}px`,
      left: `${left}px`,
      width: `${width}px`,
      maxHeight: `${Math.max(150, Math.min(390, below))}px`
    }
  } else {
    panelStyle.value = {
      bottom: `${viewportHeight - rect.top + 7}px`,
      left: `${left}px`,
      width: `${width}px`,
      maxHeight: `${Math.max(150, Math.min(390, above))}px`
    }
  }
}

async function toggle() {
  open.value = !open.value
  if (!open.value) return
  emit('open')
  await nextTick()
  updatePosition()
}

function close() {
  open.value = false
}

function choose(content) {
  const normalized = String(content || '').trim()
  if (!normalized) return
  close()
  emit('select', normalized)
}

function handlePointerDown(event) {
  if (!open.value) return
  if (rootRef.value?.contains(event.target) || panelRef.value?.contains(event.target)) return
  close()
}

function handleKeydown(event) {
  if (event.key === 'Escape') close()
}

onMounted(() => {
  document.addEventListener('pointerdown', handlePointerDown)
  window.addEventListener('resize', updatePosition)
  window.addEventListener('scroll', updatePosition, true)
  window.addEventListener('keydown', handleKeydown)
})

onBeforeUnmount(() => {
  document.removeEventListener('pointerdown', handlePointerDown)
  window.removeEventListener('resize', updatePosition)
  window.removeEventListener('scroll', updatePosition, true)
  window.removeEventListener('keydown', handleKeydown)
})
</script>

<style scoped>
.quick-message-picker { display:inline-flex;position:relative; }
.quick-message-picker__trigger {
  display:inline-flex;min-height:32px;padding:0 9px;align-items:center;gap:5px;color:var(--screen-text-regular);
  background-color:var(--screen-bg-card);background-image:var(--screen-paper-noise);border:1px solid var(--screen-border-color);border-radius:999px;
  font-family:inherit;font-size:13px;font-weight:600;line-height:1;
  cursor:pointer;transition:color .16s ease,background .16s ease,border-color .16s ease,transform .16s ease;
}
.quick-message-picker__trigger:hover,.quick-message-picker__trigger.is-open {
  color:var(--screen-text-on-primary);background-color:var(--screen-color-cinnabar);background-image:none;border-color:var(--screen-color-cinnabar);transform:translateY(-1px);
}
.quick-message-picker__trigger:disabled { opacity:.56;cursor:not-allowed;transform:none; }
.quick-message-picker__spark { color:var(--screen-color-gold,#c49e62);font-size:12px; }
.quick-message-picker__trigger:hover .quick-message-picker__spark,
.quick-message-picker__trigger.is-open .quick-message-picker__spark { color:var(--screen-text-on-primary); }
.quick-message-picker__count {
  display:grid;min-width:17px;height:17px;padding:0 4px;place-items:center;color:var(--screen-text-on-primary);background:var(--screen-color-cinnabar);
  border-radius:999px;font-size:12px;line-height:1;
}
.quick-message-picker__trigger:hover .quick-message-picker__count,
.quick-message-picker__trigger.is-open .quick-message-picker__count { color:var(--screen-color-cinnabar);background:var(--screen-bg-card); }
.quick-message-popover, .quick-message-popover * { box-sizing:border-box; }
.quick-message-popover {
  font-family:var(--portal-sans);
  position:fixed;z-index:9200;display:flex;min-height:150px;flex-direction:column;color:var(--screen-text-regular);
  background:var(--game-surface,#13282e);border:1px solid var(--game-border);border-radius:16px;
  box-shadow:var(--screen-shadow-elevated);overflow:hidden;
}
.quick-message-popover header {
  display:flex;flex:0 0 auto;padding:11px 12px;align-items:center;justify-content:space-between;
  background-color:var(--screen-bg-soft);background-image:var(--screen-paper-noise);border-bottom:1px solid var(--screen-border-hairline);
}
.quick-message-popover header div { display:flex;min-width:0;flex-direction:column;gap:2px; }
.quick-message-popover header strong { color:var(--screen-text-primary);font-family:var(--screen-font-serif);font-size:15px;line-height:1.25; }
.quick-message-popover header small { color:var(--screen-text-secondary);font-size:12px;line-height:1.25; }
.quick-message-popover header > button {
  display:grid;width:32px;height:32px;padding:0;place-items:center;color:var(--screen-text-secondary);background:transparent;
  border:0;border-radius:50%;font-size:20px;line-height:1;cursor:pointer;
}
.quick-message-popover header > button:hover { color:var(--screen-text-on-primary);background:var(--screen-color-cinnabar); }
.quick-message-popover__list { --sliding-highlight-background:var(--screen-color-cinnabar-soft);--sliding-highlight-radius:7px;min-height:0;padding:7px;overflow-y:auto;overscroll-behavior:contain; }
.quick-message-popover__list > button {
  display:flex;width:100%;padding:9px 9px;align-items:flex-start;gap:9px;color:var(--screen-text-regular);background:transparent;
  border:0;border-bottom:1px solid var(--screen-border-hairline);border-radius:7px;text-align:left;cursor:pointer;
}
.quick-message-popover__list > button:last-child { border-bottom:0; }
.quick-message-popover__list > button:not(:disabled):hover { color:var(--screen-color-cinnabar); }
.quick-message-popover__list > button:disabled { opacity:.55;cursor:not-allowed; }
.quick-message-popover__list > button span {
  display:grid;flex:0 0 21px;height:21px;place-items:center;color:var(--screen-text-on-primary);background:var(--screen-color-indigo);border-radius:6px;
  font-size:12px;font-weight:700;
}
.quick-message-popover__list > button:not(:disabled):hover span { background:var(--screen-color-cinnabar); }
.quick-message-popover__list > button b { font-size:14px;font-weight:500;line-height:1.55;word-break:break-word; }
.quick-message-popover__hint { margin:0;padding:28px 12px;color:var(--screen-text-secondary);font-size:12px;text-align:center; }
.quick-message-pop-enter-active,.quick-message-pop-leave-active { transition:opacity .16s ease,transform .16s ease; }
.quick-message-pop-enter-from,.quick-message-pop-leave-to { opacity:0;transform:translateY(-5px) scale(.985); }
@media (max-width: 520px) {
  .quick-message-picker__trigger { min-height:32px;padding:0 8px; }
  .quick-message-popover { border-radius:11px; }
}
@media (prefers-reduced-motion: reduce) {
  .quick-message-picker__trigger, .quick-message-pop-enter-active, .quick-message-pop-leave-active { transition:none; }
}
</style>
