<template>
  <article class="result-line" :class="{ 'is-win': room.myWinner }">
    <b class="result-seal" aria-hidden="true">{{ draw ? '平' : room.myWinner ? '胜' : '负' }}</b>
    <div class="result-copy">
      <GamePortraits v-if="room.seats?.length" :room="room" />
      <GamePortraits v-else mine />
      <strong>{{ draw ? '流局' : `${outcome} · ${room.resultLabel || '已结算'}` }}</strong>
      <span><slot /> · 房间 {{ room.roomNo }}</span>
    </div>
    <time v-if="room.endTime">{{ String(room.endTime).replace('T', ' ').slice(0, 16) }}</time>
  </article>
</template>

<script setup>
import GamePortraits from '@/screen/features/game/GamePortraits.vue'
import { computed } from 'vue'
const props = defineProps({ room: { type: Object, required: true }, outcome: { type: String, required: true } })
const draw = computed(() => props.room.resultLabel === '流局')
</script>

<style scoped>
.result-line {
  display: grid; grid-template-columns: auto 1fr auto; align-items: center; gap: 6px 15px;
  margin-bottom: 10px; padding: 16px; background: var(--screen-bg-card); border: 1px solid var(--screen-border-hairline);
  border-radius: 14px; color: var(--screen-text-secondary); font-size: 13px;
}
.result-copy { display: grid; gap: 4px; overflow-wrap: anywhere; }
.result-copy strong { color: var(--screen-text-primary); font-size: 15px; }
.result-seal {
  display: grid; place-items: center; width: 38px; height: 38px; border: 1px solid currentColor; border-radius: 10px;
  font: 800 19px var(--archive-serif); transform: rotate(-5deg); outline: 1px solid currentColor; outline-offset: -4px;
}
.is-win .result-seal { color: var(--archive-gold); background: var(--archive-ink); border-color: var(--archive-ink); }
.result-line time { font-variant-numeric: tabular-nums; }
@media (max-width: 540px) {
  .result-line { grid-template-columns: auto 1fr; padding: 14px; font-size: 12px; }
  .result-seal { grid-row: 1 / span 2; }
}
</style>
