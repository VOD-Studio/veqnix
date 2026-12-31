<template>
  <section class="game-center screen-scope" :class="{ 'android-games': appPhone }">
    <header v-if="!appPhone" class="game-center__head">
      <h1>游戏中心</h1><span v-if="availableGames.length">{{ availableGames.length }} 款游戏</span>
    </header>
    <!-- 手机目录固定，横滑时先显示卡片，待服务端确认开放状态再启用入口。 -->
    <div v-if="loading && !appPhone" class="game-center__hint" role="status">游戏列表加载中…</div>
    <GameRoomListFeedback v-else-if="typesIssue" :issue="typesIssue" label="游戏列表" @retry="loadPage" />
    <nav v-if="!loading || appPhone" id="game-center-featured" aria-label="游戏大厅" :aria-busy="loading">
      <div v-if="featured && !appPhone" class="game-feature" @touchstart.passive="onTouchStart" @touchend.passive="onTouchEnd">
        <GameScene :game="featured.typeCode" />
        <div :key="featured.typeCode" class="game-feature__copy">
          <span class="game-eyebrow">{{ featured.category }} <i /> {{ featured.players }}</span>
          <h2>{{ featured.name }}</h2>
          <p>{{ featured.tagline }}</p>
          <div class="feature-actions">
            <router-link class="game-feature__enter" :to="featured.hallPath">{{ featured === pelicanGame ? '开始骑行' : '进入大厅' }}<AppIcon name="arrow-right" :size="19" /></router-link>
            <router-link v-if="yundu && featured.historyPath && history[featured.typeCode] != null"
                         class="game-feature__archive" :to="featured.historyPath">
              <GamePortraits mine />历史对局 {{ history[featured.typeCode] }} 局
            </router-link>
            <span v-else-if="history[featured.typeCode] != null">历史对局 {{ history[featured.typeCode] }} 局</span>
            <GamePortraits v-else-if="featured === pelicanGame" mine caption="骑手" />
          </div>
        </div>
        <div v-if="catalog.length > 1" class="feature-arrows">
          <button type="button" aria-label="上一款游戏" @click="step(-1)"><AppIcon name="arrow-left" /></button>
          <button type="button" aria-label="下一款游戏" @click="step(1)"><AppIcon name="arrow-right" /></button>
        </div>
      </div>
      <div class="game-shelf" :style="{ '--count': catalog.length }">
        <component :is="game.enabled ? 'router-link' : 'div'" v-for="(game, i) in catalog" :key="game.typeCode"
                   class="game-entry" :data-game="game.typeCode" :to="game.enabled ? game.hallPath : undefined" :aria-disabled="(!loading && !game.enabled) || undefined"
                   :data-active="!appPhone && featured?.typeCode === game.typeCode" :style="{ '--index': i }"
                   @mouseenter="preview(game, $event)" @focus="preview(game, $event)"
                   @keydown.right.prevent="step(1, true)" @keydown.left.prevent="step(-1, true)">
          <GameScene v-if="yundu" :game="game.typeCode" />
          <img v-else-if="!loading" :src="game.scene" decoding="async" alt="" />
          <span><strong>{{ game.name }}</strong><small>{{ loading || game.enabled ? game.players : '暂未开放' }}<template v-if="appPhone && history[game.typeCode] != null"> · {{ history[game.typeCode] }} 局</template></small></span>
          <AppIcon v-if="game.enabled" name="arrow-right" :size="18" />
        </component>
      </div>
    </nav>
    <GomokuDemo v-if="availableGames.some(game => game.typeCode === 'gomoku')" class="game-center__demo" />
  </section>
</template>

<script setup>
import GamePortraits from '@/screen/features/game/GamePortraits.vue'
import { useYundu } from '@/screen/shared/theme/yundu'
import { useMediaQuery } from '@vueuse/core'
import { useRoute } from 'vue-router'
import { inApp } from '@/screen/shared/native'
import { computed, nextTick, onMounted, reactive, ref } from 'vue'
import GameScene from '@/screen/features/game/GameScene.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { gameRegistry, gameCatalog, pelicanGame } from '@/screen/features/game/gameRegistry'
import GameRoomListFeedback from '@/screen/features/game/GameRoomListFeedback.vue'
import GomokuDemo from '@/screen/features/game/GomokuDemo.vue'
import { useGameRoomList } from '@/screen/features/game/useGameRoomList'
import { fetchGameTypes, fetchGomokuMyStats } from '@/screen/entities/game/api'
import { fetchDdzMyStats } from '@/screen/entities/game/ddz'
import { fetchNmsMyStats } from '@/screen/entities/game/nms'
import { fetchMahjongMyStats } from '@/screen/entities/game/mahjong'
import { fetchWerewolfMyStats } from '@/screen/entities/game/werewolf'
import '@/screen/features/game/lobby.css'

const yundu = useYundu()
const phone = useMediaQuery('(max-width: 767px)')
const appPhone = computed(() => inApp && phone.value)
// 接口与横滑并行，等横滑结束再替换链接、解码大图和挂载棋盘。
const tabFinished = useRoute().meta.appTabFinished
const { rows: serverTypes, loading, issue: typesIssue, load: loadTypes } = useGameRoomList(async () => {
  const [types] = await Promise.all([fetchGameTypes(), tabFinished])
  return types
})
const history = reactive({})
const historyFetchers = { gomoku: fetchGomokuMyStats, ddz: fetchDdzMyStats, nms: fetchNmsMyStats, mahjong: fetchMahjongMyStats, werewolf: fetchWerewolfMyStats }
const availableGames = computed(() => [...serverTypes.value.map(item => gameRegistry[item.typeCode]).filter(game => game?.hallPath), pelicanGame])
const catalog = computed(() => (appPhone.value ? Object.values(gameCatalog) : availableGames.value).map(game => ({
  ...game, enabled: game === pelicanGame || (!loading.value && availableGames.value.includes(game))
})))
const selected = ref('')
const featured = computed(() => availableGames.value.find(game => game.typeCode === selected.value) || availableGames.value[0])
let touchStart
function onTouchStart(event) { touchStart = event.touches[0] }
function onTouchEnd(event) {
  if (!touchStart) return
  const dx = event.changedTouches[0].clientX - touchStart.clientX
  const dy = event.changedTouches[0].clientY - touchStart.clientY
  if (Math.abs(dx) > Math.max(48, Math.abs(dy) * 1.5)) step(dx > 0 ? -1 : 1)
  touchStart = null
}
function preview(game, event) {
  if (game.enabled && (event.type === 'focus' || matchMedia('(hover:hover)').matches)) selected.value = game.typeCode
}
function step(delta, focus = false) {
  const games = availableGames.value
  if (!games.length) return
  selected.value = games[(games.indexOf(featured.value) + delta + games.length) % games.length].typeCode
  if (focus) nextTick(() => document.querySelector(`.game-shelf a[href="${featured.value.hallPath}"]`)?.focus())
}
async function loadPage() {
  await loadTypes()
  if (typesIssue.value) return
  for (const { typeCode } of availableGames.value) {
    historyFetchers[typeCode]?.().then((stats) => {
      if (Number.isFinite(stats?.totalGames)) history[typeCode] = stats.totalGames
    }).catch(() => {})
  }
}
onMounted(loadPage)
</script>

<style scoped>
.game-center__head { display: flex; align-items: baseline; gap: 18px; margin: 0 0 18px; }
.game-center .game-center__head h1 { font: bold clamp(28px,3vw,40px)/1.4 var(--lobby-serif); color: #ffefcf; letter-spacing: .06em; }
.game-center__head span,.game-center__hint,.feature-actions span { color: var(--lobby-muted); font-size: 14px; }
.game-feature { position: relative; isolation: isolate; overflow: hidden; border-radius: 20px; display: flex; align-items: center; min-height: clamp(330px,33vw,448px); padding: 36px clamp(26px,5vw,76px); border: 1px solid #ffdf9a44; touch-action: pan-y; }
.game-feature__copy p { color: #f3ebdd; font-size: 16px; line-height: 1.6; text-shadow: 0 1px 5px #071419; }
.feature-actions { display: flex; gap: 20px; align-items: center; margin-top: 26px; }
.feature-actions span { color: #fff3db; text-shadow: 0 1px 4px #04090f; }
.feature-arrows { position: absolute; display: flex; gap: 10px; bottom: 24px; right: 24px; }
.feature-arrows button { display: grid; place-items: center; background: #081522ab; color: #fff4de; border-radius: 50%; width: 48px; height: 48px; border: 1px solid #f8e0b085; cursor: pointer; }
.feature-arrows button:hover { background: #101b22; }
.game-shelf { margin-top: 20px; display: grid; grid-template-columns: repeat(var(--count),minmax(0,1fr)); gap: clamp(10px,1.3vw,18px); }
.game-entry { display: flex; position: relative; align-items: end; justify-content: space-between; overflow: hidden; border-radius: 14px; min-height: clamp(156px,14vw,190px); isolation: isolate; background: #172933; color: #fff3d6; padding: 16px; border: 1px solid var(--lobby-line); }
.game-entry[data-active=true] { border-color: var(--lobby-gold); box-shadow: 0 0 0 2px #f8d49333; }
.game-entry img,.game-entry::before { position: absolute; width: 100%; height: 100%; inset: 0; object-fit: cover; object-position: 82% 50%; z-index: -2; }
.game-entry::before { content: ''; background: linear-gradient(0deg,#07121afc, #081622ab 30%,transparent 79%); z-index: -1; }
.game-entry strong,.game-entry small { display: block; color: #fff8e8; text-shadow: 0 1px 4px #000; }
.game-entry strong { font: 700 clamp(20px,2vw,26px)/1.5 var(--lobby-serif); letter-spacing: .06em; }
.game-entry small { font-size: 13px; color: #f9e6c1; }
.game-entry[aria-disabled] { filter: grayscale(.8); opacity: .64; }
.game-center .game-center__demo { margin-top: 22px; padding: 14px 18px; background: #ffffff05; border-radius: 12px; border: 1px solid var(--lobby-line); color: #fff2d6; --demo-surface: #f0cf90; --demo-grid: #846440; }
.game-center__demo :deep(figcaption) { display: flex; align-items: center; gap: 8px 18px; flex-wrap: wrap; }
.game-center__demo :deep(.gomoku-demo__replay) { color: var(--lobby-gold); min-height: 48px; padding-inline: 12px; }
.game-center__demo :deep(.gomoku-demo__result:empty) { display: none; }
@media (prefers-reduced-motion: no-preference) {
  .game-entry img { transition: transform .55s ease; }
  .game-entry:hover img,.game-entry:focus-visible img { transform: scale(1.09); }
  .game-entry { animation: shelf-in .42s ease-out calc(var(--index)*65ms) backwards; }
  @keyframes shelf-in { from { opacity: 0; transform: translateY(12px); } }
}
.game-entry[data-game=nms] img { object-position: 89% center; }
.game-entry[data-game=pelican] img { object-position: 86% center; }
@media (min-width: 801px) and (max-width: 1050px) {
  .game-shelf { grid-template-columns: repeat(3,minmax(0,1fr)); }
}
@media (max-width: 800px) {
  .game-center__demo :deep(figcaption) { display: grid; gap: 0; }
  .game-shelf { grid-template-columns: repeat(2,minmax(0,1fr)); margin-top: 12px; }
  .game-entry { min-height: clamp(146px,36vw,180px); padding: 12px; }
  .game-entry:first-child:nth-last-child(odd) { grid-column: 1/-1; }
  .android-games .game-shelf { margin-top: 0; }
  .android-games .game-entry:first-child:nth-last-child(odd) { min-height: clamp(180px,50vw,280px); }
  .android-games .game-entry:first-child:nth-last-child(odd) strong { font-size: 30px; }
  .game-entry:first-child img { object-position: 58% 55%; }
  .game-feature { min-height: 310px; padding: 18px; align-items: end; }
  .game-feature__copy p { font-size: 13px; }
  .feature-arrows { top: 10px; right: 10px; bottom: auto; gap: 6px; }
  .feature-actions { gap: 10px; margin-top: 17px; flex-wrap: wrap; }
  .feature-actions span { font-size: 12px; }
  .game-center .game-feature__enter { padding-inline: 12px; min-width: 120px; }
}

html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.game-feature) {
  border: 1px solid var(--portal-border);
  border-radius: 20px;
  box-shadow: 0 4px 16px rgb(34 38 80 / 3%);
}

</style>
