<template>
  <section class="screen-scope game-archive" :data-game="game" :style="{ '--archive-art': `url(${entry.scene})` }">
    <header class="archive-cover">
      <YunduArt v-if="yundu" class="game-archive__landscape" :scene="entry.inkScene" aria-hidden="true" />
      <nav aria-label="游戏导航" v-sliding-highlight="{ items: 'a' }">
        <router-link :to="entry.hallPath"><AppIcon name="arrow-left" :size="15" />返回大厅</router-link>
        <router-link to="/game">游戏中心</router-link>
      </nav>
      <h1>{{ entry.name }}战绩</h1>
      <GamePortraits mine :size="43" :caption="entry.name + '战绩'" />
      <dl v-if="stats?.totalGames != null">
        <div><dt>总场次</dt><dd>{{ stats.totalGames }}</dd></div>
        <div><dt>{{ mahjong ? '胡牌场次' : '胜场' }}</dt><dd>{{ stats.winGames ?? '—' }}</dd></div>
        <div><dt>{{ mahjong ? '未胡场次' : '败场' }}</dt><dd>{{ stats.loseGames ?? '—' }}</dd></div>
        <div><dt>{{ mahjong ? '胡牌率' : '胜率' }}</dt><dd>{{ rateText }}</dd></div>
        <div v-if="stats.winRateRank"><dt>排名</dt><dd>{{ stats.winRateRank }}</dd></div>
      </dl>
    </header>
    <div class="archive-heading">
      <h2>对局记录</h2>
      <span v-if="total != null">共 {{ total }} 局</span>
      <span v-if="replay && records.length" class="archive-guide"><AppIcon name="history" :size="15" />点开对局看回放</span>
    </div>
    <GameRoomListFeedback v-if="issue" :issue="issue" :cached="Boolean(records.length)" label="对局记录" @retry="loadNext" />
    <div v-if="loading && !records.length" class="archive-loading" role="status">对局记录同步中…</div>
    <div v-else-if="!issue && !records.length" class="archive-empty">
      <GameEmblem :game="game" />
      <p>{{ emptyText }}</p>
      <router-link :to="entry.hallPath">去大厅开一局<AppIcon name="arrow-right" :size="16" /></router-link>
    </div>
    <slot v-else :records="records" />
    <button v-if="hasMore && !issue" class="archive-more" type="button" :disabled="loading" @click="loadNext">
      {{ loading ? '记录同步中…' : '加载更多' }}
    </button>
  </section>
</template>

<script setup>
import GamePortraits from '@/screen/features/game/GamePortraits.vue'
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import { computed, onMounted, ref } from 'vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { gameOf } from '@/screen/features/game/gameRegistry'
import { useGameHistory } from '@/screen/features/game/useGameHistory'
import GameEmblem from '@/screen/features/game/GameEmblem.vue'
import GameRoomListFeedback from '@/screen/features/game/GameRoomListFeedback.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'

const yundu = useYundu()
const props = defineProps({
  game: { type: String, required: true },
  fetchStats: { type: Function, required: true },
  fetchHistory: { type: Function, required: true },
  replay: Boolean,
  emptyText: { type: String, default: '还没有已结算的对局，去大厅开一局吧' }
})
const entry = computed(() => gameOf(props.game))
const mahjong = computed(() => props.game === 'mahjong')
const { records, loading, issue, hasMore, total, loadNext } = useGameHistory(pageNum => props.fetchHistory({
  ...(props.game === 'gomoku' ? { typeCode: 'gomoku' } : {}), pageNum, pageSize: props.replay ? 10 : 20
}))
const stats = ref(null)
const rateText = computed(() => stats.value?.winRate != null ? `${Math.round(stats.value.winRate * 1000) / 10}%` : '—')

onMounted(async () => {
  loadNext()
  try {
    stats.value = await props.fetchStats()
  } catch { /* 汇总不可用时仍展示可浏览的记录，不填充虚假场次。 */ }
})
</script>

<style scoped>
.game-archive {
  --archive-ink: #0c302e;
  --archive-gold: var(--game-accent);
  background: var(--game-shell-bg);
  --archive-serif: 'Source Han Serif SC', 'Songti SC', 'STSong', var(--portal-serif, serif);
  width: min(100%, 1080px); min-width: 0; margin-inline: auto; padding: clamp(10px, 2vw, 24px) clamp(12px, 2vw, 24px) 72px;
}
.game-archive[data-game=ddz] { --archive-ink: #471b18; }
.game-archive[data-game=mahjong] { --archive-ink: #123e32; }
.game-archive[data-game=nms] { --archive-ink: #22233a; }
.game-archive[data-game=werewolf] { --archive-ink: #171a31; }
.archive-cover {
  isolation: isolate; position: relative; display: grid; align-content: space-between; gap: 24px;
  overflow: hidden; color: #fff9ea; padding: 18px clamp(22px, 3vw, 42px) 28px; border-radius: 22px;
  background: var(--archive-ink); box-shadow: 0 10px 25px #1018101a;
}
.archive-cover::before, .archive-cover::after { content: ''; pointer-events: none; position: absolute; z-index: -1; }
.archive-cover::before {
  inset: 0; background: linear-gradient(90deg, var(--archive-ink) 12%, transparent 85%),
    linear-gradient(0deg, #061014de, #06101480 33%, transparent 72%), var(--archive-art) right center / 78% auto no-repeat;
}
.archive-cover::after { inset: 7px; border: 1px solid #ffe4a936; border-radius: 16px; }
.archive-cover h1 {
  margin: 0; font: 800 clamp(29px, 4vw, 43px)/1.2 var(--archive-serif); letter-spacing: .07em;
  color: inherit; text-shadow: 0 2px 8px #0006;
}
.archive-cover nav { justify-self: start; display: flex; --sliding-highlight-background: #ffffff21; --sliding-highlight-radius: 10px; }
.archive-cover nav a {
  display: inline-flex; align-items: center; justify-content: center; min-height: 42px; gap: 5px; padding-inline: 10px;
  color: var(--archive-gold); font-size: 14px; text-decoration: none;
}
.archive-cover dl { display: flex; gap: clamp(18px, 4vw, 48px); margin: 0; text-shadow: 0 2px 5px #0007; }
.archive-cover dl div { display: flex; flex-direction: column-reverse; gap: 4px; }
.archive-cover dt { font-size: 13px; color: #fff1d7; }
.archive-cover dd { margin: 0; font: 600 clamp(21px, 3vw, 29px)/1 Georgia, serif; color: var(--archive-gold); font-variant-numeric: tabular-nums; }
.archive-heading, .archive-guide { display: flex; align-items: center; gap: 8px; color: var(--screen-text-secondary); font-size: 13px; }
.archive-heading { margin: 28px 0 14px; }
.archive-heading h2 { margin: 0; color: var(--screen-text-primary); font: 800 21px/1.4 var(--archive-serif); }
.archive-guide { margin-inline-start: auto; }
.archive-loading, .archive-empty {
  display: grid; justify-items: center; gap: 16px; padding-block: clamp(24px, 6vh, 64px); text-align: center;
  border: 1px solid var(--screen-border-hairline); background: var(--screen-bg-card); border-radius: 18px;
  color: var(--screen-text-secondary); font-size: 14px;
}
.archive-empty > .game-emblem { --lobby-card: var(--screen-bg-card); width: 118px; height: 98px; color: var(--screen-text-secondary); }
.archive-empty p { margin: 0; }
.archive-more, .archive-empty a {
  display: flex; gap: 9px; min-height: 48px; align-items: center; justify-content: center; cursor: pointer;
  padding-inline: 24px; border-radius: 12px; font-size: 14px; font-weight: 700; text-decoration: none;
}
.archive-empty a { color: var(--archive-gold); background: var(--archive-ink); }
.archive-more { color: var(--screen-text-primary); background: var(--screen-bg-card); margin: 18px auto; border: 1px solid var(--screen-border-color); }
.archive-more:disabled { opacity: .65; cursor: wait; }
.archive-empty a:hover, .archive-more:enabled:hover { filter: brightness(1.15); box-shadow: 0 4px 15px #15202525; }
@media (max-width: 600px) {
  .archive-cover { gap: 20px; padding: 8px 16px 20px; border-radius: 17px; }
  .archive-cover::before { background-size: cover, cover, cover; background-position: center, center, 72% center; }
  .archive-cover nav a { min-height: 48px; padding-inline: 7px; font-size: 13px; }
  .archive-cover dl { gap: 4px; justify-content: space-between; }
  .archive-cover dt { font-size: 12px; }
  .archive-cover dd { font-size: 18px; }
  .archive-heading { margin: 20px 0 12px; font-size: 12px; }
  .archive-guide { font-size: 12px; gap: 4px; }
  .archive-heading h2 { font-size: 18px; }
}
</style>
