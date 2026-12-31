<template>
  <GameArchive v-slot="{ records }" game="gomoku" replay :fetch-history="fetchGameHistory"
               :fetch-stats="fetchGomokuMyStats" empty-text="还没有已结束的对局">
    <div class="game-history__records"
         v-sliding-highlight="{ items: '.game-history__row', selected: '.game-history__row[aria-expanded=true]' }">
      <article v-for="(record, index) in records" :key="record.roomId" v-content-arrival="index" class="game-history__item">
        <button type="button" class="game-history__row" :aria-expanded="expanded === record.roomId" @click="toggle(record.roomId)">
          <span class="game-history__result" :class="resultClass(record)">{{ resultBadge(record) }}</span>
          <span class="game-history__vs">
            <GamePortraits :room="record" :size="30" />
            <strong>{{ playerName(record, record.blackPlayerId) }}<em>黑</em></strong>
            <i>对</i>
            <strong>{{ playerName(record, record.whitePlayerId) }}<em class="is-white">白</em></strong>
          </span>
          <span class="game-history__meta">
            {{ record.moveCount || 0 }} 手 · 房间 {{ record.roomNo }}<br />
            <small>{{ formatTime(record.endTime || record.createTime) }}</small>
          </span>
          <AppIcon :name="expanded === record.roomId ? 'chevron-down' : 'arrow-right'" :size="15" />
        </button>

        <div v-if="expanded === record.roomId" class="game-history__detail">
          <div class="game-history__board">
            <GomokuBoard :board="replayBoard(record)" :last-move="replayLastMove" fit-room portal-appearance />
          </div>
          <div class="game-history__panel">
            <GamePortraits :room="record" :size="34" />
            <p class="game-history__sub">{{ resultText(record) }}</p>
            <p v-if="loadingMoves" role="status">正在加载棋谱…</p>
            <button v-else-if="failed" class="replay-retry" type="button" @click="load(record.roomId)">重试加载棋谱</button>
            <p v-else-if="!moves.length">暂无棋谱</p>
            <label v-if="moves.length" class="game-history__slider">
              <input type="range" min="0" :max="moves.length" step="1" v-model.number="replayStep" />
              <span>第 {{ replayStep }} / {{ moves.length }} 手</span>
            </label>
            <div v-if="moves.length" class="game-history__step-acts" v-sliding-highlight="{ items: 'button' }">
              <button type="button" @click="replayStep = 0">开局</button>
              <button type="button" :disabled="replayStep <= 0" @click="replayStep -= 1">上一手</button>
              <button type="button" :disabled="replayStep >= moves.length" @click="replayStep += 1">下一手</button>
              <button type="button" @click="replayStep = moves.length">终局</button>
            </div>
            <ol v-if="replayStep > 0" ref="moveLists" class="game-history__moves">
              <li v-for="move in moves.slice(0, replayStep)" :key="move.moveNo"
                  :class="{ 'is-last': move.moveNo === replayStep }">
                {{ move.moveNo }}. {{ move.color === 1 ? '黑' : '白' }} ({{ move.x + 1 }},{{ move.y + 1 }})
              </li>
            </ol>
          </div>
        </div>
      </article>
    </div>
  </GameArchive>
</template>

<script setup>
import GamePortraits from '@/screen/features/game/GamePortraits.vue'
import { vContentArrival } from '@/screen/features/content-motion/arrival'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { computed, ref, watch } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import GomokuBoard from '@/components/GomokuBoard/index.vue'
import { applyMoves, emptyBoard } from '@/screen/features/game/replay'
import GameArchive from './GameArchive.vue'
import { useGameReplay } from './useGameReplay'
import { useRemarkStore } from '@/screen/app/store/remark'
import { fetchGameHistory, fetchGameMoves, fetchGomokuMyStats } from '@/screen/entities/game/api'

const remarks = useRemarkStore()

/** 他人展示名：好友备注优先，回退昵称（对局双方/回放行棋方统一口径） */
function nameOf(userId, fallback) {
  return remarks.displayNameOf(userId, fallback) || fallback
}

const { expanded, moves, loadingMoves, failed, load, toggle } = useGameReplay(fetchGameMoves)
const replayStep = ref(0)
const moveLists = ref([])
watch(moves, list => { replayStep.value = list.length })
watch(replayStep, () => {
  const list = moveLists.value[0]
  if (list) list.scrollTop = list.scrollHeight
}, { flush: 'post' })

// 有棋谱时从空盘逐手重建。请求中或无棋谱时直接展示服务端的终局快照。
function replayBoard(record) {
  const size = record.boardSize || record.board?.length || 15
  if (moves.value.length) return applyMoves(emptyBoard(size), moves.value, replayStep.value)
  return record.board?.length ? record.board : emptyBoard(size)
}
const replayLastMove = computed(() => moves.value[replayStep.value - 1])

function playerName(record, playerId) {
  const isBlack = String(record.blackPlayerId) === String(playerId)
  const name = nameOf(playerId,
    isBlack ? record.blackNickName || record.blackUserName : record.whiteNickName || record.whiteUserName) || '未知'
  return name
}

function resultBadge(record) {
  if (record.result === 'DRAW') return '平'
  if (!record.winnerId || !record.myColor || record.result === 'ABORTED') return '—'
  const player = record.myColor === 1 ? record.blackPlayerId : record.whitePlayerId
  return String(record.winnerId) === String(player) ? '胜' : '负'
}

function resultClass(record) {
  const badge = resultBadge(record)
  return badge === '胜' ? 'is-win' : badge === '负' ? 'is-lose' : 'is-draw'
}

function resultText(record) {
  const labels = {
    BLACK_WIN: '黑方五连获胜', WHITE_WIN: '白方五连获胜', DRAW: '棋盘下满，平局',
    BLACK_RESIGN: '黑方认输', WHITE_RESIGN: '白方认输',
    BLACK_TIMEOUT: '黑方断线判负', WHITE_TIMEOUT: '白方断线判负', ABORTED: '流局'
  }
  return labels[record.result] || record.result || '对局结束'
}

function formatTime(value) {
  return value ? String(value).replace('T', ' ').slice(0, 16) : ''
}
</script>

<style scoped>
.game-history__records { --sliding-highlight-background:var(--screen-bg-hover);--sliding-highlight-radius:11px;--sliding-selected-background:var(--screen-color-indigo-soft);--sliding-selected-radius:var(--sliding-highlight-radius); }
.game-history__item { margin-top:12px;background:color-mix(in srgb,var(--screen-bg-card) 76%,transparent);border:1px solid var(--screen-border-hairline);border-radius:12px;overflow:hidden; }
.game-history__row { display:flex;min-height:78px;color:var(--screen-text-secondary);width:100%;align-items:center;gap:14px;padding:14px 16px;background:transparent;border:0;cursor:pointer;text-align:left; }
.game-history__result { display: grid; flex: 0 0 auto; place-items: center; color: #fff; border-radius: 10px; transform: rotate(-5deg); font: 800 19px var(--archive-serif); width: 38px; height: 38px; outline: 1px solid currentColor; outline-offset: -4px; }
.game-history__result.is-win { color: var(--archive-gold); background: var(--archive-ink); }
.game-history__result.is-lose { color:var(--screen-color-danger);background:var(--screen-color-danger-soft); }
.game-history__result.is-draw { background:#625b50; }
.game-history__vs { display:flex;min-width:0;flex:1;align-items:center;gap:6px;color:var(--screen-text-primary);font-size:14px; }
.game-history__vs strong { display:inline-flex;align-items:center;gap:4px;overflow:hidden;font-weight:700;text-overflow:ellipsis;white-space:nowrap; }
.game-history__vs em { padding:1px 5px;color:#fff;background:#141824;border:1px solid #b4b6bc;border-radius:999px;font-size:9.5px;font-style:normal; }
.game-history__vs em.is-white { color:#393126;background:#f5f0e4; }
.game-history__vs i { color:var(--screen-text-placeholder);font-size:10.5px;font-style:normal; }
.game-history__meta { flex:0 0 auto;color:var(--screen-text-secondary);font-size:12px;line-height:1.5;text-align:right; }
.game-history__meta small { color:var(--screen-text-placeholder); }
.game-history__detail { display:flex;gap:18px;padding:20px;background:var(--screen-bg-card);border-top:1px solid var(--screen-border-hairline); }
.game-history__board { width:min(100%, 406px);aspect-ratio:1;align-self:center; }
.game-history__panel { display:flex;min-width:220px;flex:1;flex-direction:column;gap:10px; }
.game-history__sub { margin:4px 0 0;color:var(--screen-text-primary);font-size:13px;font-weight:700; }
.game-history__slider { display:flex;flex-direction:column;gap:4px;color:var(--screen-text-secondary);font-size:11.5px; }
.game-history__slider input { width:100%;min-height:32px;accent-color:var(--screen-color-cinnabar); }
.game-history__step-acts { --sliding-highlight-radius:7px;display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:6px; }
.game-history__step-acts button { min-height:48px;padding:0;color:var(--screen-text-secondary);background:transparent;border:1px solid var(--screen-border-hairline);border-radius:7px;font-size:13px;cursor:pointer; }
.game-history__step-acts button:disabled { cursor:not-allowed;opacity:.45; }
.game-history__moves { display:grid;grid-template-columns:repeat(auto-fill,minmax(105px,1fr));max-height:200px;margin:0;padding:6px 10px;overflow-y:auto;color:var(--screen-text-secondary);background:var(--screen-bg-wash);border-radius:8px;font-size:13px;line-height:1.9;list-style:none; }
.game-history__moves li.is-last { color:var(--screen-color-cinnabar);font-weight:700; }

.game-history__panel p:not(.game-history__sub) { color: var(--screen-text-secondary); font-size: 14px; }
.game-history__step-acts button:enabled:hover { background: var(--screen-bg-hover); }
.game-history__sub, .game-history__slider { font-size: 14px; }
@media (max-width: 768px) {
  .game-history__row { display: grid; grid-template-columns: auto minmax(0,1fr) auto; gap: 4px 10px; }
  .game-history__result { grid-row: span 2; }
  .game-history__meta { grid-row: 2; grid-column: 2; text-align: left; }
  .game-history__meta br { display: none; }
  .game-history__meta small { margin-left: 6px; font-size: 11px; }
  .game-history__detail { flex-direction: column; align-items: center; padding: 14px; }
  .game-history__panel { width: 100%; }
}
@media (prefers-reduced-motion: no-preference) {
  .game-history__board :deep(.gomoku-board__stone:has(.gomoku-board__last)) { animation: replay-land .18s ease-out; }
  @keyframes replay-land { from { scale: 1.22; opacity: .48; } }
}
.replay-retry { min-height: 48px; padding-inline: 12px; border: 1px solid var(--screen-border-color); color: var(--screen-text-primary); background: var(--screen-bg-soft); border-radius: 10px; cursor: pointer; }
@media (prefers-reduced-motion: no-preference) {
  .game-history__detail { animation: replay-in 210ms ease-out; }
  @keyframes replay-in { from { opacity: .55; transform: translateY(-5px); } }
}
</style>
