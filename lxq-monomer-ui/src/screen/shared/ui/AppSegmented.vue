<template>
  <div class="app-segmented">
    <div ref="track" v-sliding-highlight="{ items: '.app-segmented__item' }" class="app-segmented__track"
         :role="slots.panel ? 'tablist' : 'group'" :aria-label="label"
         :aria-orientation="slots.panel ? orientation : undefined"
         :data-orientation="orientation" :data-variant="variant" :data-equal="equal">
      <span class="app-segmented__indicator" aria-hidden="true"></span>
      <button v-for="(item, index) in items" :id="tabId(index)" :key="item.value" type="button"
              class="app-segmented__item" :role="slots.panel ? 'tab' : undefined"
              :aria-pressed="slots.panel ? undefined : index === selected"
              :aria-selected="slots.panel ? index === selected : undefined"
              :aria-controls="slots.panel && index === selected ? panelId : undefined"
              :tabindex="index === focusIndex ? 0 : -1" :disabled="item.disabled"
              :data-selected="index === selected" @click="activate(index, $event.currentTarget)" @keydown="move($event, index)">
        <slot name="item" :item="item">{{ item.label }}</slot>
      </button>
    </div>
    <Transition name="segmented-panel" :mode="panelTransition ? 'out-in' : undefined" :css="panelTransition">
      <div v-if="slots.panel && selected !== -1" :id="panelId" :key="modelValue" role="tabpanel"
           :aria-labelledby="tabId(selected)" tabindex="0">
        <slot name="panel" :value="modelValue" />
      </div>
    </Transition>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref, useId, useSlots, watch } from 'vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

const props = defineProps({
  label: { type: String, required: true },
  modelValue: { type: [String, Number], default: '' },
  items: { type: Array, required: true },
  variant: { type: String, default: 'soft' },
  orientation: { type: String, default: 'horizontal' },
  equal: Boolean,
  panelTransition: { type: Boolean, default: true }
})
const emit = defineEmits(['update:modelValue'])
const slots = useSlots()
const track = ref(null)
const generatedId = useId()
const panelId = `segments-${generatedId}-panel`
const tabId = (index) => `segments-${generatedId}-${index}`
const selected = computed(() => props.items.findIndex((item) => item.value === props.modelValue))
const focusIndex = computed(() => {
  const index = selected.value
  return index !== -1 && !props.items[index].disabled ? index : props.items.findIndex((item) => !item.disabled)
})
const buttons = () => Array.from(track.value?.querySelectorAll('button.app-segmented__item') ?? [])
let resizeObserver
let measureFrame
let animationFrame

function activate(index, trigger) {
  const item = props.items[index]
  if (!item.disabled) emit('update:modelValue', item.value, trigger)
}

function move(event, index) {
  const horizontal = props.orientation === 'horizontal'
  const rtl = horizontal && getComputedStyle(track.value).direction === 'rtl'
  const next = horizontal ? (rtl ? 'ArrowLeft' : 'ArrowRight') : 'ArrowDown'
  const previous = horizontal ? (rtl ? 'ArrowRight' : 'ArrowLeft') : 'ArrowUp'
  const candidates = props.items.flatMap((item, i) => item.disabled ? [] : [i])
  if (![next, previous, 'Home', 'End'].includes(event.key) || !candidates.length) return

  const offset = event.key === next ? 1 : -1
  const current = candidates.indexOf(index)
  const target = event.key === 'Home' ? candidates[0] : event.key === 'End' ? candidates.at(-1)
    : candidates[(current + offset + candidates.length) % candidates.length]
  event.preventDefault()
  const button = buttons()[target]
  button?.focus()
  activate(target, button)
}

function positionIndicator() {
  measureFrame = undefined
  const node = track.value
  const active = buttons()[selected.value]
  if (!active?.offsetWidth || !node?.offsetWidth) {
    node?.removeAttribute('data-positioned')
    node?.removeAttribute('data-animated')
    node?.ownerDocument.defaultView?.cancelAnimationFrame(animationFrame)
    return
  }
  node.style.setProperty('--segment-x', `${active.offsetLeft}px`)
  node.style.setProperty('--segment-y', `${active.offsetTop}px`)
  node.style.setProperty('--segment-width', `${active.offsetWidth}px`)
  node.style.setProperty('--segment-height', `${active.offsetHeight}px`)
  if (node.hasAttribute('data-positioned')) return
  node.setAttribute('data-positioned', '')
  animationFrame = node.ownerDocument.defaultView?.requestAnimationFrame(() => node.setAttribute('data-animated', ''))
}

function scheduleMeasure() {
  if (measureFrame === undefined) measureFrame = track.value?.ownerDocument.defaultView?.requestAnimationFrame(positionIndicator)
}

function observeButtons() {
  resizeObserver?.disconnect()
  resizeObserver?.observe(track.value)
  buttons().forEach((button) => resizeObserver?.observe(button))
  scheduleMeasure()
}

onMounted(() => {
  if (typeof ResizeObserver === 'function') resizeObserver = new ResizeObserver(scheduleMeasure)
  observeButtons()
})
watch(() => props.items, observeButtons, { flush: 'post' })
watch([selected, () => props.orientation, () => props.equal], scheduleMeasure, { flush: 'post' })
onBeforeUnmount(() => {
  resizeObserver?.disconnect()
  const view = track.value?.ownerDocument.defaultView
  view?.cancelAnimationFrame(measureFrame)
  view?.cancelAnimationFrame(animationFrame)
})
</script>

<style scoped>
.app-segmented { min-width: 0; }

.app-segmented__track {
  --sliding-highlight-background: color-mix(in srgb, var(--screen-text-primary, var(--admin-text)) 8%, transparent);
  --sliding-highlight-radius: 7px;
  position: relative;
  isolation: isolate;
  display: inline-flex;
  max-width: 100%;
  padding: 2px;
  gap: 2px;
  border-radius: 9px;
  background: var(--screen-bg-soft);
}

.app-segmented__track[data-sliding-highlight]::after { z-index: -2; }

.app-segmented__track[data-orientation='vertical'] { flex-direction: column; }
.app-segmented__track[data-equal='true'] { display: flex; }
.app-segmented__track[data-equal='true'] .app-segmented__item { flex: 1 1 0; }
.app-segmented__track[data-equal='true'][data-orientation='vertical'] { display: grid; grid-auto-rows: 1fr; }
.app-segmented__track[data-variant='line'] { padding: 0; background: transparent; }

.app-segmented__item {
  min-width: 0;
  min-height: 44px;
  padding-inline: 12px;
  border-radius: 7px;
  color: var(--screen-text-secondary);
}

.app-segmented__item[data-selected='true'] { color: var(--screen-color-accent); font-weight: 600; }
.app-segmented__item:disabled { opacity: .55; }
.app-segmented__item:focus-visible { outline-offset: -2px; }

.app-segmented__indicator {
  position: absolute;
  z-index: -1;
  inset: 0 auto auto 0;
  width: var(--segment-width, 0px);
  height: var(--segment-height, 0px);
  transform: translate(var(--segment-x, 0px), var(--segment-y, 0px));
  visibility: hidden;
  pointer-events: none;
}

.app-segmented__track[data-positioned] .app-segmented__indicator { visibility: visible; }
.app-segmented__indicator::after { position: absolute; inset: 0; content: ''; border-radius: 7px; }
.app-segmented__track[data-variant='soft'] .app-segmented__indicator::after { background: var(--screen-bg-card); }
.app-segmented__track[data-variant='ink'] .app-segmented__indicator::after {
  background: var(--screen-color-accent-soft);
  box-shadow: inset 0 0 0 1px color-mix(in srgb, var(--screen-color-accent) 31%, transparent);
}
.app-segmented__track[data-variant='line'] .app-segmented__indicator::after {
  inset: auto 5px 1px;
  height: 1px;
  background: var(--screen-color-accent);
}
.app-segmented__track[data-variant='line'][data-orientation='vertical'] .app-segmented__indicator::after {
  inset: 5px 1px 5px auto;
  width: 1px;
  height: auto;
}

@media (prefers-reduced-motion: no-preference) {
  .app-segmented__track[data-animated] .app-segmented__indicator {
    transition: transform var(--motion-indicator) var(--motion-ease),
      width var(--motion-indicator) var(--motion-ease),
      height var(--motion-indicator) var(--motion-ease);
  }
  .segmented-panel-enter-active { transition: opacity var(--motion-float-in) var(--motion-ease); }
  .segmented-panel-enter-from { opacity: 0; }
}
</style>
