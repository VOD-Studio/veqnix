<template>
  <GameArchive v-slot="{ records }" game="nms" :fetch-history="fetchNmsHistory" :fetch-stats="fetchNmsMyStats">
    <GameResultLine v-for="(room, index) in records" :key="room.roomId" v-content-arrival="index"
                    :room="room" :outcome="room.myWinner ? '胜利' : '惜败'">
      {{ room.playerMode }} 人局<template v-if="room.myRole"> · 我是{{ roleText(room.myRole) }}</template>
    </GameResultLine>
  </GameArchive>
</template>

<script setup>
import { vContentArrival } from '@/screen/features/content-motion/arrival'
import { fetchNmsHistory, fetchNmsMyStats } from '@/screen/entities/game/nms'
import GameArchive from './GameArchive.vue'
import GameResultLine from './GameResultLine.vue'

function roleText(role) {
  return { BOSS: '老板', LOYAL_STAFF: '忠实员工', SLAVE_WORKER: '牛马员工', SPY: '商业间谍' }[role] || role
}
</script>
