<template>
  <Teleport :to="container || 'body'">
    <dialog
      ref="dialog"
      :id="dialogId || undefined"
      class="portal-overlay app-modal__dialog"
      data-quiet-motion
      :data-entrance="entrance"
      :data-placement="placement"
      :data-fullscreen="fullscreen || undefined"
      :data-contained="container ? '' : undefined"
      :data-state="phase"
      :aria-modal="container ? undefined : 'true'"
      :aria-labelledby="titleId"
      :aria-describedby="descriptionId || undefined"
      :style="{ '--modal-width': width, '--modal-height': viewportHeight,
                '--modal-top': viewportTop + 'px', '--modal-viewport-width': viewportWidth }"
      @pointerdown="onPointerdown"
      @click.self="onBackdrop"
      @keydown="onKeydown"
      @cancel.prevent="onCancel"
      @compositionstart="composing = true"
      @compositionend="composing = false"
    >
      <div v-if="modelValue || phase !== 'closed'" ref="sheet" class="app-modal__sheet"
           @transitionend.self="onSheetTransitionEnd">
        <header class="app-modal__header">
          <DrawerLandscape v-if="placement === 'drawer'" compact />
          <h2 :id="titleId" ref="heading" class="app-modal__title" tabindex="-1">
            <AppIcon v-if="placement === 'drawer' && drawerIcon" :name="drawerIcon" :size="21" />{{ title || '对话框' }}
          </h2>
          <button type="button" class="app-modal__close" aria-label="关闭" :disabled="!dismissible" @click="requestClose">
            <AppIcon name="close" :size="19" />
          </button>
        </header>
        <div class="app-modal__body">
          <slot />
        </div>
        <footer v-if="$slots.footer" class="app-modal__footer">
          <slot name="footer" />
        </footer>
      </div>
    </dialog>
  </Teleport>
</template>

<script setup>
import { nextTick, onBeforeUnmount, ref, useId, watch } from 'vue'
import { usePreferredReducedMotion } from '@vueuse/core'
import DrawerLandscape from './DrawerLandscape.vue'
import AppIcon from './AppIcon.vue'

const props = defineProps({
  drawerIcon: String,
  fullscreen: Boolean,
  modelValue: { type: Boolean, default: false },
  title: { type: String, default: '' },
  width: { type: String, default: '560px' },
  container: { type: Object, default: null },
  closeOnMask: { type: Boolean, default: true },
  dismissible: { type: Boolean, default: true },
  // 可选的关闭前检查。返回 false 会保留弹窗，也支持 Promise<boolean>。
  beforeClose: { type: Function, default: null },
  entrance: {
    type: String,
    default: 'settle',
    validator: (value) => ['settle', 'expand', 'fade'].includes(value)
  },
  placement: {
    type: String,
    default: 'dialog',
    validator: (value) => ['dialog', 'sheet', 'center', 'drawer'].includes(value)
  },
  dialogId: { type: String, default: '' },
  descriptionId: { type: String, default: '' },
  focusTitle: { type: Boolean, default: false }
})

const emit = defineEmits(['update:modelValue', 'closed'])
const dialog = ref(null)
const sheet = ref(null)
const heading = ref(null)
const phase = ref('closed')
const titleId = useId()
const viewportHeight = ref()
const viewportTop = ref(0)
const viewportWidth = ref()
const motion = usePreferredReducedMotion()
const CLOSE_MS = 150
const REDUCED_CLOSE_MS = 100
const FOCUSABLE = 'a[href], button, input:not([type="hidden"]), select, textarea, summary, [tabindex], [contenteditable]'
let startedOnBackdrop = false
let composing = false
let opener = null
let closeTimer

async function requestClose(reason = 'button') {
  if (phase.value !== 'open' || !props.dismissible) return
  if (props.beforeClose) {
    const allowed = await props.beforeClose(reason)
    if (allowed === false) return
  }
  emit('update:modelValue', false)
}

function onPointerdown(event) {
  startedOnBackdrop = event.button === 0 && !event.composedPath().includes(sheet.value)
}

function onBackdrop() {
  if (startedOnBackdrop && props.closeOnMask) requestClose('mask')
  startedOnBackdrop = false
}

function onKeydown(event) {
  if (event.defaultPrevented || composing || event.isComposing || event.keyCode === 229) return
  if (event.key === 'Escape' || phase.value === 'closing') {
    event.preventDefault()
    event.stopPropagation()
    if (event.key === 'Escape') requestClose('escape')
  } else if (event.key === 'Tab') trapTab(event)
}

function trapTab(event) {
  if (!dialog.value) return
  // 操作提示同样在原生弹窗的可交互区域内，允许键盘用户阅读和关闭。
  const options = [...dialog.value.querySelectorAll(FOCUSABLE)].filter((element) =>
    element.tabIndex >= 0 && !element.matches(':disabled') && !element.closest('[inert]') &&
    element.getClientRects().length > 0 && getComputedStyle(element).visibility === 'visible'
  )
  const tabRank = (element) => element.tabIndex || Number.MAX_SAFE_INTEGER
  options.sort((a, b) => tabRank(a) - tabRank(b))
  const active = dialog.value.ownerDocument.activeElement
  if (options.includes(active) && active !== (event.shiftKey ? options[0] : options.at(-1))) return
  event.preventDefault()
  const target = (event.shiftKey ? options.at(-1) : options[0]) || heading.value
  target?.focus()
}

function onCancel() {
  if (!composing) requestClose('cancel')
}

function finishClose(notify = true) {
  window.clearTimeout(closeTimer)
  const element = dialog.value
  const wasOpen = element?.open
  const target = opener
  opener = null
  phase.value = 'closed'
  startedOnBackdrop = false
  composing = false
  element?.close()
  // Browsers usually restore the native opener. Cover cases where focus had fallen back to the page.
  const doc = element?.ownerDocument
  if (doc && doc.activeElement === doc.body && target?.isConnected && target.ownerDocument === doc) {
    target.focus({ preventScroll: true })
  }
  if (wasOpen && notify) emit('closed')
}

function onSheetTransitionEnd(event) {
  if (event.propertyName === 'opacity' && phase.value === 'closing' && !props.modelValue &&
    getComputedStyle(event.currentTarget).opacity === '0') finishClose()
}

watch([() => props.modelValue, dialog, () => props.container], async ([open, element, container], [, , previousContainer]) => {
  if (!element) return
  if (open) {
    window.clearTimeout(closeTimer)
    if (element.open && Boolean(previousContainer) !== Boolean(container)) element.close()
    phase.value = 'open'
    if (!element.open) {
      opener = element.ownerDocument.activeElement
      await nextTick()
      if (props.modelValue && element === dialog.value && element.isConnected && !element.open) {
        if (props.container) element.show()
        else element.showModal()
        if (props.focusTitle) heading.value?.focus({ preventScroll: true })
      }
    }
  } else if (element.open && phase.value !== 'closing') {
    phase.value = 'closing'
    const duration = motion.value === 'reduce' ? REDUCED_CLOSE_MS : CLOSE_MS
    closeTimer = window.setTimeout(finishClose, duration + 32)
  } else if (!element.open) {
    opener = null
    phase.value = 'closed'
  }
}, { flush: 'post', immediate: true })

// 聊天页挂载多个备用弹窗，仅在打开时读取视口，避免切页中反复强制布局。
watch([() => props.modelValue, () => props.placement, dialog], ([open, placement, element], _, onCleanup) => {
  if (!open) return
  const view = element?.ownerDocument.defaultView
  if (!view) return
  const viewport = view.visualViewport
  const trackOffset = placement === 'center' || placement === 'drawer'
  const sync = () => {
    viewportHeight.value = `${viewport ? Math.round(viewport.height * viewport.scale) : view.innerHeight}px`
    if (!trackOffset) return
    viewportTop.value = viewport?.offsetTop ?? 0
    viewportWidth.value = `${view.innerWidth}px`
  }
  sync()
  view.addEventListener('resize', sync)
  if (trackOffset) viewport?.addEventListener('scroll', sync)
  viewport?.addEventListener('resize', sync)
  onCleanup(() => {
    view.removeEventListener('resize', sync)
    viewport?.removeEventListener('scroll', sync)
    viewport?.removeEventListener('resize', sync)
    viewportTop.value = 0
    viewportWidth.value = undefined
  })
}, { flush: 'post' })

onBeforeUnmount(() => finishClose(false))
</script>

<style scoped>
:global(html:has(.app-modal__dialog[open]:not([data-contained]))) { overflow: hidden; }

.app-modal__dialog.portal-overlay {
  --modal-gap: clamp(10px, calc(var(--modal-height, 100dvh) * .07), 54px);
  --modal-enter: var(--motion-dialog, 400ms);
  --modal-exit: var(--motion-duration-150ms, 150ms);
  --modal-scrim-in: var(--motion-duration-190ms, 190ms);
  --modal-rise: 14px;
  --modal-close-rise: 7px;
  position: fixed;
  inset: var(--modal-gap) 0 auto;
  width: min(var(--modal-width, 560px), calc(100% - 24px));
  max-width: none;
  max-height: none;
  min-height: 0;
  margin: 0 auto;
  padding: 0;
  overflow: visible;
  color: var(--screen-text-primary);
  border: 0;
  background: transparent;
  font-family: "Microsoft YaHei", "PingFang SC", var(--screen-font-sans);
  line-height: 1.55;
}

html[data-portal-theme='tech'] .app-modal__dialog.portal-overlay:where(:not([data-placement='sheet'])) {
  --modal-rise: 8px;
  --modal-close-rise: 4px;
}

.app-modal__dialog.portal-overlay[data-placement='sheet'] {
  --modal-enter: var(--motion-sheet);
  --modal-rise: var(--motion-rise);
  --modal-close-rise: var(--motion-rise);
  inset: auto 0 0;
  width: min(var(--modal-width, 560px), 100%);
}

.app-modal__dialog.portal-overlay[data-contained] {
  position: absolute;
  z-index: 2;
  inset: 0;
  width: 100%;
  height: 100%;
  padding: 10px;
  overflow: hidden;
  background: var(--screen-bg-mask);
  pointer-events: auto;
}

.app-modal__dialog[data-contained][open] {
  display: grid;
  grid-template: minmax(0, 1fr) / minmax(0, 1fr);
  place-items: center;
}

.app-modal__dialog.portal-overlay[data-entrance='fade'] {
  --modal-rise: 0px;
  --modal-close-rise: 0px;
}

.app-modal__dialog::backdrop {
  opacity: 0;
  background: var(--screen-bg-mask);
  transition: opacity var(--modal-exit) var(--motion-ease-out);
}

.app-modal__dialog[open][data-state='open']::backdrop {
  opacity: 1;
  transition: opacity var(--modal-scrim-in) var(--motion-ease-standard-out);
}

.app-modal__sheet {
  display: flex;
  flex-direction: column;
  max-height: calc(var(--modal-height, 100dvh) - var(--modal-gap) - 12px);
  min-height: 0;
  overflow: hidden;
  background: var(--screen-bg-card);
  border: 1px solid var(--screen-border-color);
  border-radius: 10px;
  box-shadow: var(--screen-shadow-elevated);
  opacity: 0;
  transition: opacity var(--modal-exit) var(--motion-ease-out);
}

.app-modal__dialog[data-placement='sheet'] .app-modal__sheet {
  max-height: min(70dvh, calc(var(--modal-height, 100dvh) - 24px));
  padding-bottom: env(safe-area-inset-bottom, 0px);
  border-radius: 14px 14px 0 0;
}

.app-modal__dialog[data-contained] .app-modal__sheet {
  width: min(var(--modal-width), 100%);
  max-height: 100%;
}

html[data-portal-theme='tech'] .app-modal__sheet { background: var(--screen-bg-page); }

.app-modal__dialog[open][data-state='open'] .app-modal__sheet {
  opacity: 1;
  transition-duration: var(--modal-enter);
  transition-timing-function: var(--motion-ease);
}

.app-modal__dialog[data-state='closing'] .app-modal__sheet { pointer-events: none; }

@starting-style {
  .app-modal__dialog[open][data-state='open'] .app-modal__sheet,
  .app-modal__dialog[open][data-state='open']::backdrop { opacity: 0; }
}

.app-modal__header,
.app-modal__footer {
  display: flex;
  flex-shrink: 0;
  align-items: center;
  gap: 10px;
  padding: 10px clamp(12px, 4vw, 24px);
}

.app-modal__header {
  justify-content: space-between;
  border-bottom: 1px solid var(--screen-border-color-light);
}

.app-modal__title {
  min-width: 0;
  overflow-wrap: anywhere;
  font-size: var(--screen-font-md);
  font-weight: 650;
}

.app-modal__close {
  display: grid;
  flex-shrink: 0;
  width: 44px;
  height: 44px;
  place-items: center;
  border-radius: 6px;
  color: var(--screen-text-secondary);
}

.app-modal__close:hover:not(:disabled) { background: var(--screen-bg-soft); }
.app-modal__close:disabled { opacity: .5; cursor: default; }

.app-modal__body {
  min-height: 0;
  padding: clamp(12px, 4vw, 24px);
  overflow: auto;
  overscroll-behavior: contain;
}

.app-modal__footer {
  flex-wrap: wrap;
  justify-content: flex-end;
  border-top: 1px solid var(--screen-border-color-light);
}

.app-modal__dialog.portal-overlay:is([data-placement='center'], [data-placement='drawer']) {
  inset: var(--modal-top) 0 auto;
  /* 百分比宽度会避开门户的 scrollbar-gutter，遮罩应覆盖整块视口。 */
  width: var(--modal-viewport-width, 100dvw);
  height: min(100dvh, var(--modal-height, 100dvh));
  padding: 0;
  overflow: hidden;
}
.app-modal__dialog:is([data-placement='center'], [data-placement='drawer'])[open] {
  display: grid;
  grid-template: minmax(0, 1fr) / minmax(0, 1fr);
  place-items: center;
}
.app-modal__dialog.portal-overlay:is([data-placement='center'], [data-placement='drawer'])[data-contained] {
  inset: 0;
  width: 100%;
  height: 100%;
}
.app-modal__dialog[data-placement='center'] .app-modal__sheet {
  width: min(var(--modal-width), calc(100% - 24px));
  max-height: min(70vh, calc(100% - 20px));
}
.app-modal__dialog[data-placement='drawer'] .app-modal__sheet {
  width: min(var(--modal-width), 100%);
  height: 100%;
  max-height: none;
  justify-self: end;
  border-radius: 14px 0 0 14px;
}
.app-modal__dialog[data-placement='drawer'] .app-modal__header {
  position:relative; isolation:isolate; padding-block:12px;
}
.app-modal__dialog[data-placement='drawer'] .app-modal__title {
  display:flex; align-items:center; gap:10px; margin:0; color:var(--portal-text); font-size:18px; font-weight:700;
}
.app-modal__dialog[data-placement='drawer'] .app-modal__title svg { color:var(--portal-ember); }
.app-modal__dialog[data-placement='drawer'] .app-modal__close {
  background:var(--portal-surface); background-clip:content-box; padding:6px; border-radius:50%;
}
.app-modal__dialog[data-placement='drawer'] .app-modal__close:hover { color:var(--portal-ember); }
.app-modal__dialog[data-placement='drawer'] .app-modal__body {
  flex: 1;
  padding: 0;
  overflow: hidden;
}

@media (max-width: 767px) {
  .app-modal__dialog:is([data-placement='center'], [data-placement='drawer'])[open] { align-items: end; }
  .app-modal__dialog:is([data-placement='center'], [data-placement='drawer']) .app-modal__sheet {
    width: 100%;
    padding-bottom: env(safe-area-inset-bottom, 0px);
    border-radius: 28px 28px 0 0;
  }
  .app-modal__dialog.portal-overlay[data-placement='center'] {
    --modal-rise: 100%;
    --modal-close-rise: 100%;
  }
  .app-modal__dialog[data-placement='center'] .app-modal__sheet { max-height: min(78dvh, 100%); }
  .app-modal__dialog[data-placement='drawer'] .app-modal__sheet { height: min(86dvh, 100%); }
}

@media (prefers-reduced-motion: no-preference) {
  .app-modal__sheet {
    translate: 0 var(--modal-close-rise);
    transition-property: opacity, translate;
    transform-origin: top center;
  }

  .app-modal__dialog[data-placement='sheet'] .app-modal__sheet { transform-origin: bottom center; }

  .app-modal__dialog[open][data-state='open'] .app-modal__sheet { translate: none; }
  .app-modal__dialog[data-entrance='expand'] .app-modal__sheet { transition-property: opacity, translate, scale; }
  .app-modal__dialog[data-entrance='fade'] .app-modal__sheet { transition-property: opacity; }

  @starting-style {
    .app-modal__dialog[open][data-state='open'] .app-modal__sheet {
      translate: 0 var(--modal-rise);
    }

    .app-modal__dialog[open][data-state='open'][data-entrance='expand'] .app-modal__sheet { scale: .975; }
  }

  .app-modal__dialog[data-state='open']:not([data-placement='drawer']) .app-modal__body {
    animation: app-modal-content-in var(--motion-float-in) var(--motion-ease) 90ms backwards;
  }

  .app-modal__dialog[data-state='open']:not([data-placement='drawer']) .app-modal__footer {
    animation: app-modal-content-in var(--motion-float-in) var(--motion-ease) 130ms backwards;
  }

  @keyframes app-modal-content-in { from { opacity: .65; } }
}

@media (min-width: 768px) and (prefers-reduced-motion: no-preference) {
  .app-modal__dialog[data-placement='drawer'] .app-modal__sheet { translate: var(--modal-close-rise) 0; }
  .app-modal__dialog[data-placement='drawer'][open][data-state='open'] .app-modal__sheet { translate: none; }
  @starting-style {
    .app-modal__dialog[data-placement='drawer'][open][data-state='open'] .app-modal__sheet {
      translate: var(--modal-rise) 0;
    }
  }
}

@media (prefers-reduced-motion: reduce) {
  .app-modal__dialog[open] .app-modal__sheet,
  .app-modal__dialog[open]::backdrop {
    transition-duration: 100ms !important;
  }
}

.app-modal__dialog.portal-overlay[data-fullscreen] .app-modal__sheet {
  width: 100%;
  max-width: none;
  height: 100%;
  max-height: none;
  border-radius: 0;
  padding: var(--vx-safe-top, env(safe-area-inset-top)) env(safe-area-inset-right) env(safe-area-inset-bottom) env(safe-area-inset-left);
}
.app-modal__dialog[data-fullscreen] .app-modal__body { flex: 1; }

@media (max-width: 767px) {
  .app-modal__dialog[data-fullscreen] .app-modal__header {
    justify-content: flex-start;
    padding-block: 0;
    padding-inline-start: 0;
  }
  .app-modal__dialog[data-fullscreen] .app-modal__close {
    order: -1;
    width: 56px;
    height: 56px;
  }
}

/* 手机端非全屏底部面板。保留内嵌对话框的定位和关闭机制。 */
@media (max-width: 767px) {
  html.portal-shell[data-app-input] .app-modal__dialog.portal-overlay:not([data-contained], [data-fullscreen]) {
    font-family: var(--ark-sans);
    &::backdrop { background: var(--scrim); }
    & .app-modal__sheet {
      border-radius: 24px;
      background: var(--glass-sheet-bg);
      backdrop-filter: var(--glass-float-filter);
      border: 1px solid var(--glass-card-border);
      box-shadow: var(--glass-float-shadow);
    }
    &:not([data-placement='dialog']) .app-modal__sheet {
      max-height: min(92dvh, calc(var(--modal-height, 100dvh) - 24px));
      border-radius: 28px 28px 0 0;
      border-bottom: 0;
      &::before {
        content: '';
        flex: none;
        margin: 9px auto 0;
        width: var(--glass-grabber-width);
        height: var(--glass-grabber-height);
        border-radius: 4px;
        background: var(--glass-grabber);
      }
    }
    & .app-modal__header, & .app-modal__footer { border: none; }
    & .app-modal__close { border-radius: 50%; color: var(--ink3); }
    & .app-modal__close:active { background: var(--brand-soft); }
    @media (prefers-reduced-motion: no-preference) {
      &:not([data-entrance='fade'], [data-placement='dialog']) {
        --modal-rise: 100%;
        --modal-close-rise: 100%;
        --modal-enter: var(--motion-duration-320ms);
      }
      &[data-state='open'] .app-modal__sheet { transition-timing-function: var(--motion-ark-ease-fluid); }
    }
  }
}
</style>
