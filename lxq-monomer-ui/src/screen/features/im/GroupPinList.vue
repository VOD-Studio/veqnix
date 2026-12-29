<template>
  <ul class="group-pin-list" :class="{ 'is-compact': compact }" aria-label="置顶消息">
    <li v-for="pin in pins" :key="pin.messageId" class="group-pin-list__row">
      <button type="button" class="group-pin-list__jump" @click="emit('jump', pin.messageId)">
        <AppAvatar :name="pinSender(pin)" :src="pin.senderAvatar" :size="34" />
        <span class="group-pin-list__copy">
          <span class="group-pin-list__meta">
            <strong>{{ pinSender(pin) }}</strong>
            <time v-if="pin.sendTime" :datetime="pin.sendTime.replace(' ', 'T')">{{ pin.sendTime.slice(0, 16) }}</time>
          </span>
          <GroupPinPreview :pin="pin" />
        </span>
      </button>
      <div v-if="pinnedBy(pin) || canManage" class="group-pin-list__details">
        <span v-if="pinnedBy(pin)" class="group-pin-list__attribution">
          <span>置顶者</span>
          <AppAvatar :name="pinnedBy(pin)" :src="pin.pinnedByAvatar" :size="16" />
          <span>{{ pinnedBy(pin) }}</span>
        </span>
        <div v-if="canManage" class="group-pin-list__controls">
          <template v-if="armedId === pin.messageId">
            <button ref="keepButton" type="button" class="group-pin-list__action"
                    @click="cancel(pin.messageId)">保留</button>
            <button type="button" class="group-pin-list__action group-pin-list__action--confirm"
                    @click="confirm(pin.messageId)">确认取消置顶</button>
          </template>
          <button v-else type="button" class="group-pin-list__action group-pin-list__action--unpin"
                  :ref="el => setUnpinButton(pin.messageId, el)" @click="arm(pin.messageId)">取消置顶</button>
        </div>
      </div>
    </li>
  </ul>
</template>

<script setup>
import { useImStore } from '@/screen/app/store/im'
const im = useImStore()
const pinnedBy = pin => im.groupDisplayName(pin.groupId, pin.pinnedBy, pin.pinnedByName)
const pinSender = pin => im.groupDisplayName(pin.groupId, pin.senderId, pin.senderNickName)
import { nextTick, ref, watch } from 'vue'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import GroupPinPreview from './GroupPinPreview.vue'

const props = defineProps({
  pins: { type: Array, default: () => [] },
  canManage: Boolean,
  compact: Boolean
})
const emit = defineEmits(['jump', 'unpin'])
const armedId = ref(null)
const keepButton = ref([])
const unpinButtons = new Map()

function setUnpinButton(id, element) {
  if (element) unpinButtons.set(id, element)
  else unpinButtons.delete(id)
}

function arm(id) {
  armedId.value = id
  nextTick(() => keepButton.value[0]?.focus())
}

function cancel(id) {
  armedId.value = null
  nextTick(() => unpinButtons.get(id)?.focus({ preventScroll: true }))
}

function confirm(id) {
  cancel(id)
  emit('unpin', id)
}

watch(() => props.canManage, (allowed) => {
  if (!allowed) armedId.value = null
})
watch(() => props.pins, (pins) => {
  if (!pins.some((pin) => pin.messageId === armedId.value)) armedId.value = null
})
</script>

<style scoped>
.group-pin-list { --pin-message-indent: 43px; margin: 0; padding: 0; list-style: none; }
.group-pin-list__row { padding: 8px 12px 5px; }
.group-pin-list__row + .group-pin-list__row { border-top: 1px solid var(--screen-border-color-light); }
.group-pin-list.is-compact .group-pin-list__row { padding-inline: 6px; border-radius: 7px; }
.group-pin-list__row:focus-within { background: var(--screen-bg-hover); }
.group-pin-list__jump { display: grid; grid-template-columns: var(--pin-message-indent) minmax(0, 1fr); align-items: start; width: 100%; min-width: 0; padding: 0; border-radius: 5px; color: var(--screen-text-primary); text-align: start; cursor: pointer; }
.group-pin-list__jump:focus-visible, .group-pin-list__action:focus-visible { outline: 2px solid var(--screen-border-focus); outline-offset: 1px; }
.group-pin-list__copy { display: grid; gap: 3px; min-width: 0; }
.group-pin-list__meta, .group-pin-list__attribution { display: flex; align-items: center; gap: 6px; min-width: 0; }
.group-pin-list__meta { flex-wrap: wrap; column-gap: 10px; row-gap: 2px; font-size: 13px; }
.group-pin-list__meta strong, .group-pin-list__attribution > span:last-child { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.group-pin-list__attribution > span:first-child { flex: none; }
.group-pin-list__meta time { flex: none; color: var(--screen-text-secondary); font-size: 11px; font-variant-numeric: tabular-nums; }
.group-pin-list__details { display: flex; align-items: center; gap: 8px; min-height: 24px; margin-inline-start: var(--pin-message-indent); }
.group-pin-list__attribution { gap: 5px; color: var(--screen-text-secondary); font-size: 11px; }
.group-pin-list__controls { display: inline-flex; flex: none; align-items: center; gap: 2px; }
.group-pin-list__attribution + .group-pin-list__controls::before { width: 1px; height: 12px; margin-inline-end: 3px; background: var(--screen-border-color); content: ''; }
.group-pin-list__action { min-height: 32px; padding-inline: 6px; border-radius: 5px; color: var(--screen-text-secondary); font-size: 12px; font-weight: 600; white-space: nowrap; cursor: pointer; }
.group-pin-list__action--unpin, .group-pin-list__action--confirm { color: var(--screen-color-cinnabar); }
.group-pin-list__action:hover, .group-pin-list__action:active { background: var(--screen-bg-hover); color: var(--screen-text-primary); }
.group-pin-list__action--unpin:hover, .group-pin-list__action--unpin:active,
.group-pin-list__action--confirm { background: var(--screen-color-cinnabar-soft); color: var(--screen-color-cinnabar); }
.group-pin-list__action--confirm:hover, .group-pin-list__action--confirm:active { background: var(--screen-color-cinnabar); color: var(--screen-text-on-primary); }
@media (hover: hover) {
  .group-pin-list__row:hover { background: var(--screen-bg-hover); }
}
@media (max-width: 767px) {
  .group-pin-list__jump { min-height: 40px; }
  .group-pin-list__action { min-height: 40px; }
}
</style>
