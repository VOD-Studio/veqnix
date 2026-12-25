<template>
  <div class="command-picker" data-side="top">
    <!-- 焦点留在输入框，方向键和回车由输入框转发。 -->
    <div :id="listId" ref="list" class="command-picker__list" role="listbox" aria-label="机器人命令"
         v-sliding-highlight="{ items: '.command-picker__row', active: '.command-picker__row.is-active', prioritizeActive: true }">
      <button v-for="(item, index) in items" :key="item.key" type="button" tabindex="-1"
              :id="`${listId}-option-${index}`" role="option" :aria-selected="activeIndex === index"
              class="command-picker__row" :class="{ 'is-active': activeIndex === index }"
              @mousedown.prevent @click="emit('pick', item)">
        <strong>/{{ item.command.name }}</strong>
        <small>{{ commandDescription(item) }}</small>
      </button>
    </div>
  </div>
</template>

<script setup>
import { computed, nextTick, ref, useId, watch } from 'vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { commandDescription } from '@/screen/entities/im/commands'
import './chat-picker.css'

const props = defineProps({
  /** matchCommands 的结果 */
  items: { type: Array, required: true }
})
const emit = defineEmits(['pick'])

const list = ref(null)
const listId = `chat-commands-${useId()}`
const activeIndex = ref(0)
const activeOptionId = computed(() => `${listId}-option-${activeIndex.value}`)
watch(() => props.items.map((item) => item.key).join('\n'), () => { activeIndex.value = 0 })

function moveActive(delta) {
  const total = props.items.length
  if (!total) return false
  activeIndex.value = (activeIndex.value + delta + total) % total
  nextTick(() => list.value?.querySelector('[aria-selected="true"]')?.scrollIntoView({ block: 'nearest' }))
  return true
}

function pickActive() {
  const item = props.items[activeIndex.value]
  if (!item) return false
  emit('pick', item)
  return true
}

defineExpose({ moveActive, pickActive, listId, activeOptionId })
</script>

<style scoped>
.command-picker { width:min(320px,calc(100vw - 48px));background:var(--screen-bg-card);border:1px solid var(--screen-border-color);border-radius:12px;box-shadow:var(--screen-shadow-elevated);overflow:hidden; }
.command-picker__list { --sliding-highlight-background:var(--screen-bg-soft);--sliding-highlight-radius:8px;max-height:min(264px,40dvh);padding:6px;overflow-y:auto;overscroll-behavior:contain; }
.command-picker__row { display:flex;flex-direction:column;gap:1px;width:100%;padding:6px 8px;background:transparent;border:0;border-radius:8px;cursor:pointer;text-align:left; }
.command-picker__row.is-active { box-shadow:inset 2px 0 var(--screen-color-accent); }
.command-picker__row strong { overflow:hidden;color:var(--screen-text-primary);font-size:12px;font-weight:600;text-overflow:ellipsis;white-space:nowrap; }
.command-picker__row small { overflow:hidden;color:var(--screen-text-placeholder);font-size:10px;text-overflow:ellipsis;white-space:nowrap; }
@media (any-pointer: coarse) {
  .command-picker__row { min-height:48px;justify-content:center; }
  .command-picker__row strong { font-size:14px; }
  .command-picker__row small { font-size:12px; }
}
</style>
