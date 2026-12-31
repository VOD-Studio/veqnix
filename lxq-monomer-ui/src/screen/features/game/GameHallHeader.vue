<template>
  <header class="hall-overview">
    <div class="hall-cover">
      <GameScene :game="game" />
      <GameHallBackLink />
      <div class="hall-copy">
        <span class="game-eyebrow">{{ entry.category }} <i /> {{ entry.players }}</span>
        <h1>{{ entry.name }}大厅</h1>
        <p>{{ entry.tagline }}</p>
      </div>
      <div class="hall-actions"><slot /></div>
    </div>
    <div class="hall-summary">
      <GamePortraits mine :size="46" caption="我的战绩" />
      <dl class="hall-overview__stats" :aria-label="entry.name + '战绩'">
        <div><dt>总场数</dt><dd>{{ stats?.totalGames ?? '—' }}</dd></div>
        <div><dt>{{ game === 'mahjong' ? '胡牌场次' : '胜场数' }}</dt><dd>{{ stats?.winGames ?? '—' }}</dd></div>
        <div><dt>{{ game === 'mahjong' ? '胡牌率' : '胜率' }}</dt><dd>{{ winRate || '—' }}</dd></div>
        <div><dt>排名</dt><dd>{{ stats ? (stats.winRateRank ? `第 ${stats.winRateRank} 名` : '未上榜') : '—' }}</dd></div>
      </dl>
      <router-link :to="entry.historyPath"><AppIcon name="history" :size="17" />我的对局<AppIcon name="arrow-right" :size="15" /></router-link>
    </div>
  </header>
</template>

<script setup>
import GamePortraits from './GamePortraits.vue'
import { computed } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import GameHallBackLink from '@/screen/shared/ui/GameHallBackLink.vue'
import GameScene from './GameScene.vue'
import { gameOf } from './gameRegistry'

const props = defineProps({
  game: { type: String, required: true },
  stats: { type: Object, default: null },
  winRate: { type: String, default: '' }
})
const entry = computed(() => gameOf(props.game))
</script>

<style scoped>
.hall-overview { overflow: hidden; border-radius: 20px; border: 1px solid var(--lobby-line); box-shadow: 0 16px 50px #0003; }
.hall-cover { position: relative; isolation: isolate; display: grid; justify-items: start; align-content: space-between; min-height: clamp(316px,30vw,398px); padding: 12px clamp(26px,4vw,62px) 36px; gap: 22px; }
.hall-cover :deep(.hall-back) { margin: 0 0 0 -8px; }
.hall-cover :deep(.hall-back__link) { color: #f5eee0; background: transparent; border: none; padding: 0 8px; min-height: 48px; text-shadow: 0 2px 6px #001; }
.hall-cover :deep(.hall-back__link:hover) { color: var(--lobby-gold); }
.hall-copy p { font-size: 15px; line-height: 1.6; text-shadow: 0 2px 6px #07141e; color: #f4efe5; }
.hall-actions { display: flex; gap: 12px; }
.hall-summary { display: flex; align-items: center; padding: 17px 4%; background: linear-gradient(110deg,var(--lobby-card),#101d28); border-top: 1px solid #ffe8ae55; }
.hall-summary a { color: var(--lobby-gold); display: flex; align-items: center; justify-content: center; gap: 8px; min-height: 48px; padding-inline: 16px; border-radius: 9px; background: #ffd88b0b; border: 1px solid #f6d39844; font-size: 14px; }
.hall-summary a:hover { background: #ffd88b22; }
.hall-overview__stats { flex: 1; display: grid; grid-template-columns: repeat(4,minmax(0,1fr)); margin: 0; }
.hall-overview__stats div { padding-left: clamp(16px,3vw,40px); border-left: 1px solid var(--lobby-line); }
.hall-overview__stats div:first-child { padding-left: 0; border-left: 0; }
.hall-overview__stats dt { color: var(--lobby-muted); font-size: 13px; }
.hall-overview__stats dd { color: #fff5e3; margin: 5px 0 0; font: 600 clamp(19px,2vw,26px)/1.2 var(--lobby-serif); font-variant-numeric: tabular-nums; }
.hall-overview__stats div:last-child dd { color: var(--lobby-gold); }
@media (max-width: 690px) {
  .hall-cover { padding: 4px 18px 20px; min-height: 297px; gap: 16px; align-content: end; grid-template-rows: 1fr auto auto; }
  .hall-cover :deep(.hall-back) { align-self: start; }
  .hall-copy p { font-size: 13px; }
  .hall-actions { width: 100%; gap: 9px; }
  .hall-summary { padding: 15px 0; }
  .hall-summary a { position: absolute; right: 13px; top: 5px; text-shadow: 0 1px 4px #000; color: #fff; border: none; padding: 0 10px; font-size: 13px; background: #06151da3; border-radius: 12px; }
  .hall-summary a:hover { background: #06151dd6; }
  .hall-summary a svg:last-child { display: none; }
  .hall-overview { position: relative; }
  .hall-overview__stats div { text-align: center; padding-left: 0; }
  .hall-overview__stats dt { font-size: 12px; }
  .hall-overview__stats dd { font-size: clamp(14px,4.2vw,19px); }
}
</style>
