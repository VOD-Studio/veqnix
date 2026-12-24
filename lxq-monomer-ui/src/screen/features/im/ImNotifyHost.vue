<template>
  <Teleport to="body">
    <div ref="stack" class="im-toast-stack" aria-label="即时提醒" role="region" aria-live="polite">
      <TransitionGroup :key="prefs.desktopNotifyDetailMode" :name="prefs.desktopNotifyDetailMode === 'hidden' ? undefined : 'im-toast'" :css="prefs.desktopNotifyDetailMode !== 'hidden'" @before-leave="disableLeavingToast">
        <div v-for="toast in notifyState.toasts" :key="toast.id" class="im-toast" :data-toast-id="toast.id"
             :data-tone="toast.kind" :data-mentioned="toast.mentioned ? 'true' : undefined"
             :data-dragging="gesture?.id === toast.id && dragging" @pointerenter="holdHover($event, toast, true)"
             @pointerleave="holdHover($event, toast, false)" @focusin="holdToast(toast.id, 'focus', true)"
             @focusout="releaseFocus($event, toast.id)" @pointerdown="startGesture($event, toast.id)"
             @pointermove="moveGesture" @pointerup="endGesture($event)" @pointercancel="endGesture($event, true)"
             @lostpointercapture.self="endGesture($event, true)">
          <div class="im-toast__surface" :style="{ '--toast-drag': gesture?.id === toast.id ? `${distance}px` : undefined }">
            <button v-if="toast.kind === 'message'" type="button" class="im-toast__main"
                    @click="openConversation(toast.conversationId)">
              <AppAvatar :name="toast.title" :src="toast.avatar" :size="40" aria-hidden="true" />
              <span class="im-toast__copy">
                <strong>
                  <span v-if="toast.mentioned" class="im-toast__mention">有人@我</span>
                  {{ toast.title }}
                  <em v-if="toast.count > 1">{{ toast.count }} 条新消息</em>
                </strong>
                <small>{{ toast.preview }}</small>
              </span>
            </button>
            <div v-else class="im-toast__main">
              <strong>{{ toast.title }}</strong>
            </div>
            <button v-if="toast.undo" type="button" class="im-toast__action"
                    @pointerdown="recordUndoTap" @pointercancel="cancelUndoTap"
                    @pointerup="undoOnTap(toast, $event)" @click="undoDismissal(toast, $event)">撤销</button>
            <button type="button" class="im-toast__close" aria-label="关闭提醒" @click="closeToast(toast, $event)">
              <AppIcon name="close" :size="14" />
            </button>
          </div>
        </div>
      </TransitionGroup>
    </div>
  </Teleport>
</template>

<script setup>
import { nextTick, ref, shallowRef } from 'vue'
import { useSitePreferencesStore } from '@/screen/app/store/sitePreferences'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { dismissToast, dismissWithUndo, holdToast, notifyState, openConversation } from '@/screen/features/im/notify'

const prefs = useSitePreferencesStore()
const stack = ref(null)
const gesture = shallowRef(null)
const dragging = ref(false)
const distance = ref(0)
let undoTap = null

function holdHover(event, toast, held) {
  if (event.pointerType !== 'touch') holdToast(toast.id, 'hover', held)
  if (!held && !dragging.value) endGesture(event, true)
}

function releaseFocus(event, id) {
  if (!event.currentTarget.contains(event.relatedTarget)) holdToast(id, 'focus', false)
}

function disableLeavingToast(node) {
  node.inert = true
  node.setAttribute('aria-hidden', 'true')
  if (String(gesture.value?.id) === node.dataset.toastId) clearGesture()
}

async function focusToast(id, selector) {
  if (id == null) return
  await nextTick()
  const toast = stack.value?.querySelector(`[data-toast-id="${id}"]`)
  const target = toast?.querySelector(selector) || toast?.querySelector('.im-toast__close')
  target?.focus({ preventScroll: true })
}

function closeToast(toast, event) {
  const id = dismissWithUndo(toast.id)
  if (event.detail === 0) focusToast(id ?? notifyState.toasts[0]?.id, '.im-toast__action')
}

function undoDismissal(toast, event) {
  if (!notifyState.toasts.some((item) => item.id === toast.id)) return
  dismissToast(toast.id)
  const id = toast.undo()
  if (event.type === 'click' && event.detail === 0) focusToast(id, '.im-toast__main')
}

function recordUndoTap(event) {
  if (event.pointerType === 'touch') {
    undoTap = { id: event.pointerId, x: event.clientX, y: event.clientY }
  }
}

function cancelUndoTap() {
  undoTap = null
}

function undoOnTap(toast, event) {
  const tap = undoTap
  cancelUndoTap()
  if (event.pointerType !== 'touch' || tap?.id !== event.pointerId) return
  if (Math.hypot(event.clientX - tap.x, event.clientY - tap.y) > 10) return
  const hit = document.elementFromPoint(event.clientX, event.clientY)
  if (event.currentTarget.contains(hit)) undoDismissal(toast, event)
}

function startGesture(event, id) {
  if (event.button !== 0 || gesture.value || event.target.closest('.im-toast__action,.im-toast__close')) return
  gesture.value = { id, pointer: event.pointerId, x: event.clientX, y: event.clientY }
  holdToast(id, 'drag', true)
}

function moveGesture(event) {
  const active = gesture.value
  if (active?.pointer !== event.pointerId) return
  const horizontal = event.clientX - active.x
  if (!dragging.value) {
    if (Math.abs(horizontal) < 7 || Math.abs(horizontal) < Math.abs(event.clientY - active.y)) return
    dragging.value = true
    event.currentTarget.setPointerCapture(event.pointerId)
  }
  distance.value = horizontal
}

function clearGesture() {
  gesture.value = null
  dragging.value = false
  distance.value = 0
}

function endGesture(event, canceled = false) {
  const active = gesture.value
  if (active?.pointer !== event.pointerId) return
  const swipe = distance.value
  clearGesture()
  if (!canceled && Math.abs(swipe) >= 72) {
    event.currentTarget.style.setProperty('--toast-exit', swipe < 0 ? '-42px' : '42px')
    dismissWithUndo(active.id)
  } else holdToast(active.id, 'drag', false)
}
</script>

<style scoped>
.im-toast-stack {
  position: fixed;
  z-index: 10000;
  top: calc(var(--screen-nav-height, 56px) + 10px);
  right: max(14px, env(safe-area-inset-right, 0px));
  display: grid;
  gap: 9px;
  width: min(340px, calc(100vw - 24px));
  pointer-events: none;
  font-family: var(--screen-font-sans, sans-serif);
}

.im-toast { position: relative; pointer-events: auto; min-width: 0; }
.im-toast button { appearance: none; border: 0; background: transparent; cursor: pointer; font-family: inherit; }

.im-toast__surface {
  display: flex;
  align-items: center;
  gap: 4px;
  min-height: 56px;
  padding: 4px 7px 4px 10px;
  color: var(--screen-text-primary);
  background: var(--screen-bg-card);
  border: 1px solid var(--screen-border-color);
  border-inline-start: 2px solid var(--screen-color-accent);
  border-radius: 10px;
  box-shadow: var(--screen-shadow-elevated);
  touch-action: pan-y;
  translate: var(--toast-drag, 0px) 0;
}

.im-toast__main {
  display: flex;
  flex: 1;
  align-items: center;
  gap: 9px;
  min-width: 0;
  min-height: 44px;
  color: inherit;
  text-align: start;
  font-size: 13px;
}

.im-toast__copy { display: grid; min-width: 0; gap: 2px; }
.im-toast__copy strong { display: flex; flex-wrap: wrap; align-items: center; gap: 6px; }
.im-toast__mention {
  display: inline-flex;
  align-items: center;
  padding: 1px 6px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--screen-color-danger, #c64037) 14%, transparent);
  color: var(--screen-color-danger, #c64037);
  font-size: 10.5px;
  font-weight: 700;
  line-height: 1.4;
  white-space: nowrap;
}
.im-toast[data-mentioned='true'] .im-toast__surface {
  border-inline-start-width: 3px;
  border-inline-start-color: var(--screen-color-danger, #c64037);
  background: color-mix(in srgb, var(--screen-color-danger, #c64037) 4%, var(--screen-bg-card));
}
.im-toast__copy em { color: var(--screen-color-accent); font-size: 11px; font-style: normal; white-space: nowrap; }
.im-toast__copy small {
  overflow: hidden;
  color: var(--screen-text-secondary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.im-toast__action,
.im-toast__close {
  display: grid;
  min-width: 44px;
  min-height: 44px;
  flex: none;
  place-items: center;
  padding-inline: 5px;
  border-radius: 5px;
  color: var(--screen-text-secondary);
}

.im-toast__action { min-width: 44px; color: var(--screen-color-accent); font-size: 12px; font-weight: 650; }
.im-toast__action:hover,
.im-toast__close:hover { background: var(--screen-bg-soft); color: var(--screen-text-primary); }
:global(html.admin-editorial-shell:not(:where([data-portal-theme='porcelain'])) .im-toast__surface) {
  color: var(--admin-text);
  background: var(--admin-overlay);
  border-color: var(--admin-divider);
  border-inline-start-color: var(--admin-accent);
  box-shadow: var(--admin-shadow);
}

html[data-portal-theme='porcelain'] .im-toast-stack { --screen-bg-card: var(--porcelain-overlay); }
html[data-portal-theme='porcelain'] .im-toast__surface { border-radius: var(--porcelain-card-radius); }
html[data-portal-theme='porcelain'] .im-toast__copy em,
html[data-portal-theme='porcelain'] .im-toast__action:not(:hover) { color: var(--portal-ember); }
html[data-portal-theme='porcelain'] .im-toast button:focus-visible {
  outline: 2px solid var(--portal-accent);
  outline-offset: -2px;
}

.im-toast-enter-active { transition: opacity var(--motion-float-in) var(--motion-ease); }
.im-toast-leave-active {
  position: absolute;
  inset-inline-end: 0;
  width: 100%;
  pointer-events: none;
  transition: opacity var(--motion-float-out) var(--motion-ease-out);
}
.im-toast-enter-from,
.im-toast-leave-to { opacity: 0; }

@media (prefers-reduced-motion: no-preference) {
  .im-toast-enter-active { transition-property: opacity, translate; }
  .im-toast-leave-active { transition-property: opacity, translate; }
  .im-toast-enter-from { translate: 16px 0; }
  .im-toast-leave-to { translate: var(--toast-exit, 22px) 0; }
  .im-toast-move { transition: transform var(--motion-float-in) var(--motion-ease); }
  .im-toast:not([data-dragging='true']) .im-toast__surface { transition: translate var(--motion-float-out) var(--motion-ease); }
}

@media (prefers-reduced-motion: reduce) {
  .im-toast__surface { translate: none; }
}

</style>
