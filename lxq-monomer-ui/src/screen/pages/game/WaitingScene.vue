<template>
  <section class="waiting-scene" aria-label="入座进度">
    <span>已入座</span>
    <strong aria-live="polite">{{ count }} <small>/ {{ capacity }} 人</small></strong>
    <div class="waiting-progress" aria-hidden="true">
      <i v-for="n in capacity" :key="n" :class="{ 'is-taken': n <= count }" />
    </div>
    <button v-if="owner && (count < capacity || filling)" type="button" :disabled="busy || filling" @click="fillAndStart">
      {{ filling ? '正在开局…' : 'AI 补齐开局' }} <AppIcon name="arrow-right" :size="16" />
    </button>
  </section>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, ref } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import feedback from '@/utils/feedback'

const props = defineProps({
  room: { type: Object, required: true },
  capacity: { type: Number, required: true },
  owner: Boolean,
  busy: Boolean,
  addBot: { type: Function, required: true },
  start: { type: Function, required: true }
})
const emit = defineEmits(['update:busy', 'state'])
const filling = ref(false)
const count = computed(() => props.room.seats?.length || 0)
let disposed = false
onBeforeUnmount(() => {
  disposed = true
  if (filling.value) emit('update:busy', false)
})

// 单个补位接口会返回最新座位，按实有人数串行补齐。切房、离开、开局后立即停止。
async function fillAndStart() {
  if (filling.value || props.busy || !props.owner) return
  const id = props.room.roomId
  const current = () => !disposed && props.room.roomId === id && props.owner && props.room.status === 'WAITING'
  filling.value = true
  emit('update:busy', true)
  try {
    while (current() && count.value < props.capacity) {
      const previous = count.value
      const state = await props.addBot(id)
      if (!current()) return
      emit('state', state)
      await nextTick()
      if (count.value <= previous) throw new Error('座位已变化，请确认后再开局')
    }
    if (current() && count.value === props.capacity) {
      const state = await props.start(id)
      if (current()) emit('state', state)
    }
  } catch (error) {
    if (current()) feedback.error(error?.message || '未能开局，请检查座位后重试')
  } finally {
    filling.value = false
    if (!disposed) emit('update:busy', false)
  }
}
</script>

<style scoped>
.waiting-scene {
  position: relative; isolation: isolate; overflow: hidden; flex: none; display: grid; gap: 6px; justify-items: start;
  align-content: center; min-height: 154px; padding: 20px 26px; color: #fff8e9;
  border-radius: 12px; border: 1px solid #d7b07573; background: var(--stage-ink);
}
.waiting-scene::before, .waiting-scene::after { content: ''; pointer-events: none; position: absolute; inset: 0; z-index: -1; }
.waiting-scene::before { background: var(--stage-art) 66% 46% / cover; }
.waiting-scene::after { background: linear-gradient(90deg, var(--stage-ink), transparent 72%); }
.waiting-scene span { font-weight: 600; font-size: 14px; letter-spacing: .1em; }
.waiting-scene strong { font: bold 32px/1.1 Georgia, serif; }
.waiting-scene small { font: 600 15px var(--screen-font-sans); color: #f1deb6; }
.waiting-progress { display: flex; gap: 4px; margin-block: 3px; }
.waiting-progress i { display: block; background: #fff4; width: 11px; height: 4px; transform: skewX(-20deg); }
.waiting-progress .is-taken { background: #ffe19e; }
.waiting-scene button {
  display: inline-flex; align-items: center; gap: 12px; margin-top: 6px; padding: 0 18px;
  min-height: 48px; color: #37260e; font-size: 14px; font-weight: 750; border-radius: 10px;
  border: 1px solid #ffe6b1; background: linear-gradient(120deg, #fff1c7, #eac077); cursor: pointer;
  box-shadow: inset 0 -2px 0 #98642336, 0 5px 14px #15130944;
}
.waiting-scene button:enabled:hover { filter: brightness(1.08); }
.waiting-scene button:disabled { opacity: .75; cursor: wait; }
@media (min-width: 900px) {
  .waiting-scene { min-height: clamp(220px, 21vw, 300px); padding-inline: clamp(28px, 3vw, 46px); }
  .waiting-scene::before { background-position: right center; background-size: max(75%, 750px) auto; background-repeat: no-repeat; }
  .waiting-scene::after { background: linear-gradient(90deg, var(--stage-ink) 25%, transparent 68%); }
  .waiting-scene strong { font-size: 40px; }
}
@media (max-width: 600px) {
  .waiting-scene { min-height: 120px; gap: 3px; padding: 14px; }
  .waiting-scene::after { background: linear-gradient(90deg, var(--stage-ink), transparent 83%); }
  .waiting-scene strong { font-size: 26px; }
  .waiting-scene button { min-height: 48px; padding-inline: 12px; }
}
@media (prefers-reduced-motion: no-preference) {
  .waiting-progress .is-taken { animation: room-take-seat .38s ease-out; }
  .waiting-scene button { transition: transform .18s ease; }
  .waiting-scene button:enabled:active { transform: scale(.98); }
  @keyframes room-take-seat { 40% { scale: 1.1 1.6; } }
}
</style>
