<template>
  <AppModal :model-value="!!schedule" placement="center" width="374px" :title="title" focus-title
            @update:model-value="emit('close')">
    <div v-if="current" class="bot-time-picker">
      <div class="clock-label"><AppIcon name="clock" :size="16" />每天 · 服务器时间 · 24 小时制</div>
      <div class="wheels">
        <div v-for="(unit, i) in units" :key="unit.label" class="column">
          <span>{{ unit.label }}</span>
          <div :ref="el => wheels[i] = el" class="wheel" role="spinbutton" tabindex="0"
               :aria-label="unit.label" :aria-valuemin="0" :aria-valuemax="unit.count - 1"
               :aria-valuenow="values[i]" :aria-valuetext="pad(values[i]) + unit.label"
               @scroll="read(i)" @keydown="keyStep($event,i)">
            <div v-for="n in unit.count" :key="n" aria-hidden="true" :class="{ selected:n - 1 === values[i] }"
                 @click="select(i, n - 1)"><span>{{ pad(n - 1) }}</span></div>
          </div>
        </div>
        <b aria-hidden="true">:</b>
      </div>
      <div class="presets" role="group" aria-label="常用时间">
        <button v-for="time in current.presets" :key="time" type="button" :aria-pressed="time === formatted"
                @click="setTime(time)">{{ time }}</button>
      </div>
    </div>
    <template #footer>
      <div class="time-actions">
        <button type="button" @click="emit('close')">取消</button>
        <button type="button" @click="confirm">确定</button>
      </div>
    </template>
  </AppModal>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'

const props = defineProps({ schedule: Object, time: String })
const emit = defineEmits(['close', 'confirm'])
const units = [{ label:'小时', count:24 }, { label:'分钟', count:60 }]
const wheels = []
const values = ref([0,0])
// Keep the content in place until AppModal finishes its exit transition.
const current = ref(null)
const title = computed(() => (current.value?.label || '') + '时间')
const pad = n => String(n).padStart(2, '0')
const formatted = computed(() => values.value.map(pad).join(':'))

// Scroll positions are only measurable once the native dialog is open.
watch(() => props.schedule, (schedule, _, onCleanup) => {
  if (!schedule) return
  current.value = schedule
  const frame = requestAnimationFrame(() => setTime(props.time))
  onCleanup(() => cancelAnimationFrame(frame))
}, { flush:'post' })

function read(i) {
  const el = wheels[i]
  const height = el?.firstElementChild?.offsetHeight
  if (height) values.value[i] = Math.min(units[i].count - 1, Math.max(0, Math.round(el.scrollTop / height)))
}

function select(i, value) {
  const el = wheels[i]
  if (!el) return
  values.value[i] = value
  el.scrollTop = value * el.firstElementChild.offsetHeight
}

function setTime(time) {
  time.split(':').forEach((part,i) => select(i, Number(part)))
}

function keyStep(event, i) {
  const max = units[i].count - 1
  const value = values.value[i]
  const keys = { ArrowUp:value+1, ArrowDown:value-1, Home:0, End:max, PageUp:value+5, PageDown:value-5 }
  if (event.key === 'Enter') {
    event.preventDefault()
    confirm()
  } else if (Object.hasOwn(keys, event.key)) {
    event.preventDefault()
    select(i, Math.min(max, Math.max(0,keys[event.key])))
  }
}

function confirm() {
  read(0)
  read(1)
  emit('confirm', formatted.value)
}
</script>

<style scoped>
.bot-time-picker { color:var(--portal-text); display:grid; gap:14px; }
.clock-label { display:flex; align-items:center; justify-content:center; gap:6px; color:var(--portal-muted); font-size:13px; }
.clock-label svg { color:var(--portal-ember); }
.wheels {
  --step:44px; position:relative; isolation:isolate; display:grid; grid-template-columns:1fr 1fr; column-gap:20px;
  padding:10px 12px 6px; text-align:center; background:var(--portal-bg); border:1px solid var(--portal-hairline);
  border-radius:18px; color:var(--portal-muted);
}
.column > span { display:block; height:22px; line-height:22px; font-size:12px; font-weight:600; }
.wheels::before, .wheels b {
  position:absolute; bottom:calc(6px + var(--step) * 2); height:var(--step); line-height:var(--step);
  left:12px; right:12px; pointer-events:none;
}
.wheels::before {
  z-index:-1; content:''; border-radius:12px; background:var(--portal-accent-soft);
  box-shadow:inset 0 0 0 1px color-mix(in srgb,var(--portal-accent) 18%,transparent);
}
.wheels b { font:700 23px/var(--step) var(--portal-mono); color:var(--portal-ember); }
.wheel {
  height:calc(var(--step) * 5); overflow-x:hidden; overflow-y:auto; scrollbar-width:none; overscroll-behavior:contain;
  padding-block:calc(var(--step) * 2); box-sizing:border-box; scroll-snap-type:y mandatory;
  user-select:none; mask-image:linear-gradient(transparent,#000 30%,#000 70%,transparent);
}
.wheel::-webkit-scrollbar { display:none; }
.wheel:focus-visible { outline:2px solid var(--portal-accent); outline-offset:-2px; border-radius:12px; }
.wheel div { text-align:center; font:500 18px/var(--step) var(--portal-mono); height:var(--step); scroll-snap-align:center; cursor:pointer; }
.wheel div:hover { color:var(--portal-ember); }
.wheel div span { display:inline-block; }
.wheel .selected span { color:var(--portal-ember); font-weight:700; transform:scale(1.4); }
.presets, .time-actions { display:flex; gap:7px; width:100%; }
.presets button, .time-actions button { flex:1; min-height:42px; border-radius:11px; cursor:pointer; background:var(--portal-soft); color:var(--portal-text); }
.presets button { font:600 13px var(--portal-mono); }
.presets button:is(:hover,[aria-pressed=true]) { color:var(--portal-ember); background:var(--portal-accent-soft); box-shadow:inset 0 0 0 1px var(--portal-accent); }
.time-actions button { font-size:14px; font-weight:600; min-height:44px; }
.time-actions button:last-child { flex:2; background:var(--portal-accent); color:var(--portal-accent-on,var(--portal-on-primary)); }
.time-actions button:hover { filter:brightness(1.07); }
@media (max-height:680px) {
  .wheel { height:calc(var(--step) * 3); padding-block:var(--step); }
  .wheels::before, .wheels b { bottom:calc(6px + var(--step)); }
}
@media (prefers-reduced-motion:no-preference) {
  .wheel div span, .presets button, .time-actions button { transition:transform .16s ease, color .16s ease; }
  button:active { transform:scale(.96); }
}
</style>
