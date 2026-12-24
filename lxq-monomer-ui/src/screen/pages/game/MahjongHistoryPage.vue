<template>
  <GameArchive v-slot="{ records }" game="mahjong" :fetch-history="fetchMahjongHistory" :fetch-stats="fetchMahjongMyStats">
    <GameResultLine v-for="(room, index) in records" :key="room.roomId" v-content-arrival="index"
                    :room="room" :outcome="room.myWinner ? '我胡了' : '未胡'">
      {{ room.poolSize }} 张{{ room.includeHonors === 1 ? '（含字牌）' : '' }}
      <template v-if="room.myScore != null"> · {{ room.myScore > 0 ? '+' : '' }}{{ room.myScore }} 分</template>
    </GameResultLine>
  </GameArchive>
</template>

<script setup>
import { vContentArrival } from '@/screen/features/content-motion/arrival'
import { fetchMahjongHistory, fetchMahjongMyStats } from '@/screen/entities/game/mahjong'
import GameArchive from './GameArchive.vue'
import GameResultLine from './GameResultLine.vue'
</script>
