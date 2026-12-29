<template>
  <section v-if="latest" class="group-pin-bar" data-no-scene-pulse aria-label="群置顶" @keydown.esc="onEscape">
    <button ref="toggleButton" type="button" class="group-pin-bar__toggle" :aria-expanded="expanded"
            :aria-controls="listId" @click="emit('toggle', !expanded)">
      <AppIcon name="pin" :size="16" />
      <strong>群置顶</strong>
      <template v-if="pins.length === 1">
        <AppAvatar :name="pinSender(latest)" :src="latest.senderAvatar" :size="20" />
        <span class="group-pin-bar__summary">{{ pinSender(latest) }}：<GroupPinPreview :pin="latest" inline /></span>
      </template>
      <span class="group-pin-bar__count" :aria-label="`${pins.length} 条置顶消息`">{{ pins.length }} 条</span>
      <span class="group-pin-bar__action">
        {{ expanded ? '收起' : '展开' }}
        <AppIcon class="group-pin-bar__chevron" name="chevron-down" :size="15" />
      </span>
    </button>
    <div v-show="expanded" :id="listId" class="group-pin-bar__list">
      <GroupPinList v-if="expanded" :pins="pins" :can-manage="canManage" @jump="emit('jump', $event)" @unpin="emit('unpin', $event)" />
    </div>
  </section>
</template>

<script setup>
import { useImStore } from '@/screen/app/store/im'
const im = useImStore()
const pinSender = pin => im.groupDisplayName(pin.groupId, pin.senderId, pin.senderNickName)
import { computed, ref, useId } from 'vue'
import GroupPinPreview from './GroupPinPreview.vue'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import GroupPinList from './GroupPinList.vue'

const props = defineProps({
  pins: { type: Array, default: () => [] },
  canManage: Boolean,
  expanded: Boolean
})
const emit = defineEmits(['toggle', 'jump', 'unpin'])
const listId = useId()
const toggleButton = ref(null)
const latest = computed(() => props.pins[0])

function onEscape(event) {
  if (!props.expanded) return
  event.preventDefault()
  event.stopPropagation()
  emit('toggle', false)
  toggleButton.value?.focus({ preventScroll: true })
}
</script>

<style scoped>
.group-pin-bar {
  --group-pin-top-gap: 8px;
  position: relative;
  display: grid;
  grid-area: 1 / 1 / 3 / 2;
  grid-template-rows: subgrid;
  z-index: 2;
  min-width: 0;
  margin-inline: 14px;
  pointer-events: none;
}
.group-pin-bar__toggle {
  display: flex;
  align-items: center;
  gap: 8px;
  width: 100%;
  min-width: 0;
  min-height: 36px;
  margin-top: var(--group-pin-top-gap);
  padding: 0 10px;
  color: var(--screen-text-primary);
  background: var(--screen-bg-soft);
  border: 1px solid var(--screen-border-color-light);
  border-radius: 8px;
  font-size: 12px;
  text-align: start;
  pointer-events: auto;
  cursor: pointer;
  touch-action: manipulation;
  transition: background-color 150ms ease;
}
.group-pin-bar__toggle:hover { background: var(--screen-bg-hover); }
.group-pin-bar__toggle:focus-visible { outline: 2px solid var(--screen-color-primary); outline-offset: -2px; }
.group-pin-bar__toggle > :not(.group-pin-bar__summary) { flex: none; }
.group-pin-bar__summary { flex: 1; min-width: 0; overflow: hidden; color: var(--screen-text-secondary); text-overflow: ellipsis; white-space: nowrap; }
.group-pin-bar__count { color: var(--screen-text-secondary); font-variant-numeric: tabular-nums; white-space: nowrap; }
.group-pin-bar__action { display: inline-flex; align-items: center; gap: 4px; margin-inline-start: auto; color: var(--screen-color-cinnabar); font-weight: 600; white-space: nowrap; }
.group-pin-bar__toggle[aria-expanded='true'] { border-end-start-radius: 0; border-end-end-radius: 0; }
.group-pin-bar__toggle[aria-expanded='true'] .group-pin-bar__chevron { transform: rotate(180deg); }
.group-pin-bar__list {
  grid-row: 2;
  align-self: start;
  min-height: 0;
  max-height: min(100%, 320px, 40vh);
  max-height: min(100%, 320px, 40dvh);
  overflow: auto;
  overscroll-behavior: contain;
  background: var(--screen-bg-solid, var(--screen-bg-card));
  border: 1px solid var(--screen-border-color-light);
  border-top: 0;
  border-radius: 0 0 8px 8px;
  box-shadow: var(--screen-shadow-subtle);
  pointer-events: auto;
}
@supports not (grid-template-rows: subgrid) {
  .group-pin-bar { display: flow-root; grid-row: 1; }
  .group-pin-bar__list { position: absolute; inset-inline: 0; top: 100%; max-height: min(320px, 40vh); }
}
/* 键盘弹出或小窗过矮时，向上展开，给置顶操作留出可滚动空间。 */
@container chat-history (height < 140px) {
  .group-pin-bar__toggle[aria-expanded='true'] { border-radius: 0 0 8px 8px; }
  .group-pin-bar__toggle[aria-expanded='false'] .group-pin-bar__chevron { transform: rotate(180deg); }
  .group-pin-bar__toggle[aria-expanded='true'] .group-pin-bar__chevron { transform: none; }
  .group-pin-bar__list {
    position: absolute;
    grid-row: auto;
    inset: auto 0 calc(100% - var(--group-pin-top-gap));
    max-height: min(var(--group-pin-upward-height, 144px), 36dvh);
    border: 1px solid var(--screen-border-color-light);
    border-bottom: 0;
    border-radius: 8px 8px 0 0;
  }
}
@media (max-width: 767px) { .group-pin-bar__toggle { min-height: 40px; } }

@media (max-width: 767px) {
  .group-pin-bar { margin-inline: 10px; }
  .group-pin-bar__toggle { min-height: 44px; gap: 6px; }
}
</style>
