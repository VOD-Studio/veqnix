<template>
  <GameArchive v-slot="{ records }" game="werewolf" :fetch-history="fetchWerewolfHistory" :fetch-stats="fetchWerewolfMyStats">
    <GameResultLine v-for="(room, index) in records" :key="room.roomId" v-content-arrival="index"
                    :room="room" :outcome="room.myWinner ? '我方获胜' : '我方落败'">
      {{ room.ruleSummary || '狼人杀' }}
    </GameResultLine>
  </GameArchive>
</template>

<script setup>
import { vContentArrival } from '@/screen/features/content-motion/arrival'
import { fetchWerewolfHistory, fetchWerewolfMyStats } from '@/screen/entities/game/werewolf'
import GameArchive from './GameArchive.vue'
import GameResultLine from './GameResultLine.vue'
</script>
