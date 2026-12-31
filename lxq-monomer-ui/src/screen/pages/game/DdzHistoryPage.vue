<template>
  <GameArchive v-slot="{ records }" game="ddz" replay :fetch-history="fetchDdzHistory"
               :fetch-stats="fetchDdzMyStats" empty-text="还没有已结算的对局">
    <div class="ddz-history__records"
         v-sliding-highlight="{ items: '.ddz-history__row', selected: '.ddz-history__row[aria-expanded=true]' }">
      <div v-for="(room, index) in records" :key="room.roomId" v-content-arrival="index" class="ddz-history__room">
        <button type="button" class="ddz-history__row" :aria-expanded="expanded === room.roomId" @click="toggle(room.roomId)">
          <span class="ddz-history__result" :class="{ 'is-win': room.myWinner }">
            {{ room.myWinner ? '胜' : '负' }}
          </span>
          <span class="ddz-history__info">
            <GamePortraits :room="room" />
            <strong>
              {{ room.resultLabel }} · {{ room.playerMode === 4 ? '4 人局' : '3 人局' }}
              <template v-if="room.multiplier">· {{ room.multiplier }} 倍</template>
              · 我是{{ roleLabel(room.myRole) }}
            </strong>
            <small>{{ seatsLine(room) }} · {{ timeText(room.endTime) }}</small>
          </span>
          <AppIcon :name="expanded === room.roomId ? 'chevron-down' : 'arrow-right'" :size="14" />
        </button>

        <div v-if="expanded === room.roomId" class="ddz-history__replay">
          <div v-if="loadingMoves" class="ddz-history__hint">回放数据同步中…</div>
          <button v-else-if="failed" class="replay-retry" type="button" @click="load(room.roomId)">重试加载回放</button>
          <template v-else>
            <div v-for="move in moves" :key="move.moveNo" class="ddz-history__move">
              <span class="ddz-history__move-no">{{ move.moveNo }}</span>
              <span class="ddz-history__move-label">
                <GamePortraits v-if="move.action !== 'DEAL' && move.action !== 'SETTLE'"
                               :player="room.seats?.find(seat => seat.seatNo === move.seatNo) || move" :size="24" />
                {{ moveLabel(move) }}
              </span>
              <DdzCards v-if="move.action === 'PLAY' && move.cards?.length" :cards="move.cards" size="mini" />
              <span v-else-if="move.action === 'DEAL' && move.dealHands" class="ddz-history__deal">
                <span v-for="(hand, seatNo) in move.dealHands" :key="seatNo" class="ddz-history__deal-seat">
                  <small>
                    <GamePortraits :player="room.seats?.find(seat => seat.seatNo === Number(seatNo))" :size="23" />
                    {{ seatName(room, Number(seatNo)) }}：
                  </small>
                  <DdzCards :cards="hand" size="mini" />
                </span>
              </span>
            </div>
            <p v-if="!moves.length" class="ddz-history__hint">该对局没有可回放的动作记录</p>
          </template>
        </div>
      </div>
    </div>
  </GameArchive>
</template>

<script setup>
import GamePortraits from '@/screen/features/game/GamePortraits.vue'
import { vContentArrival } from '@/screen/features/content-motion/arrival'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import DdzCards from '@/components/DdzCards/index.vue'
import GameArchive from './GameArchive.vue'
import { useGameReplay } from './useGameReplay'
import { fetchDdzHistory, fetchDdzMoves, fetchDdzMyStats } from '@/screen/entities/game/ddz'
import { useRemarkStore } from '@/screen/app/store/remark'

const remarks = useRemarkStore()

/** 他人展示名：好友备注优先，回退昵称（座位名单/行棋记录统一口径） */
function nameOf(userId, fallback) {
  return remarks.displayNameOf(userId, fallback) || fallback
}

const { expanded, moves, loadingMoves, failed, load, toggle } = useGameReplay(fetchDdzMoves)

function roleLabel(role) {
  if (role === 1) return '地主'
  if (role === 2) return '农民'
  return '待定'
}

function seatsLine(room) {
  return (room.seats || []).map((seat) => nameOf(seat.userId, seat.nickName || seat.userName) || '?').join('、')
}

function seatName(room, seatNo) {
  const seat = room.seats?.find((item) => item.seatNo === seatNo)
  return nameOf(seat?.userId, seat?.nickName || seat?.userName) || `${seatNo} 号`
}

function timeText(value) {
  return value ? String(value).replace('T', ' ').slice(0, 16) : ''
}

function moveLabel(move) {
  const name = nameOf(move.userId, move.nickName) || `${move.seatNo} 号`
  const autoMark = (isBid3) => (move.auto ? (isBid3 ? '（系统指定地主）' : '（超时）') : '')
  if (move.action === 'DEAL') return '发牌'
  if (move.action === 'BID') return `${name}：${move.bidScore === 0 ? '不叫' : `${move.bidScore} 分`}${autoMark(move.bidScore === 3)}`
  if (move.action === 'PASS') return `${name}：不出${autoMark(false)}`
  if (move.action === 'SETTLE') return '结算'
  return `${name} 出牌`
}
</script>

<style scoped>
.ddz-history__records { --sliding-highlight-background:var(--screen-bg-hover);--sliding-highlight-radius:11px;--sliding-selected-background:var(--screen-color-indigo-soft);--sliding-selected-radius:var(--sliding-highlight-radius); }
.ddz-history__room { margin-bottom:10px;background:color-mix(in srgb,var(--screen-bg-card) 76%,transparent);border:1px solid var(--screen-border-hairline);border-radius:12px;overflow:hidden; }
.ddz-history__row { display:flex;min-height:78px;color:var(--screen-text-secondary);width:100%;align-items:center;gap:12px;padding:14px;background:transparent;border:0;cursor:pointer;text-align:left; }
.ddz-history__result { display: grid; flex: 0 0 auto; place-items: center; color: var(--screen-ink-heavy); background: var(--screen-color-indigo-soft); border-radius: 10px; transform: rotate(-5deg); font: 800 19px var(--archive-serif); width: 38px; height: 38px; outline: 1px solid currentColor; outline-offset: -4px; }
.ddz-history__result.is-win { color: var(--archive-gold); background: var(--archive-ink); }
.ddz-history__info { display:flex;min-width:0;flex:1;flex-direction:column;gap:3px; }
.ddz-history__info strong { color:var(--screen-text-primary);font-size:13px; }
.ddz-history__info small { overflow-wrap: anywhere; color: var(--screen-text-secondary); font-size: 12px; }
.ddz-history__replay { padding:0 14px 14px;background:var(--screen-bg-card);border-top:1px dashed var(--screen-border-hairline); }
.ddz-history__move { display:flex;align-items:center;gap:10px;padding:9px 0;border-bottom:1px solid var(--screen-border-hairline);flex-wrap:wrap; }
.ddz-history__move-label { min-width:0;overflow-wrap:anywhere;color:var(--screen-text-primary);font-size:13px; }
.ddz-history__deal { display:grid;gap:10px;min-width:0; }
.ddz-history__deal-seat { display:flex;flex-wrap:wrap;align-items:center;gap:5px; }
.ddz-history__deal-seat small { color:var(--screen-text-secondary);font-size:10.5px; }

.ddz-history__hint { color: var(--screen-text-secondary); font-size: 14px; padding: 16px; }
.ddz-history__move-no { flex: 0 0 26px; align-self: flex-start; background: var(--screen-bg-soft); line-height: 26px; text-align: center; border-radius: 50%; font-size: 12px; color: var(--screen-text-secondary); }
.ddz-history__deal, .ddz-history__deal-seat, .ddz-history__move :deep(.ddz-cards) { min-width: 0; max-width: 100%; }
.ddz-history__move :deep(.ddz-cards) { flex-wrap: wrap; row-gap: 5px; overflow: visible; padding-inline-start: 10px; }
.ddz-history__move :deep(.ddz-cards__card) { opacity: 1; }
.replay-retry { min-height: 48px; padding-inline: 12px; border: 1px solid var(--screen-border-color); color: var(--screen-text-primary); background: var(--screen-bg-soft); border-radius: 10px; cursor: pointer; }
@media (prefers-reduced-motion: no-preference) {
  .ddz-history__replay { animation: replay-in 210ms ease-out; }
  @keyframes replay-in { from { opacity: .55; transform: translateY(-5px); } }
}
</style>
