<template>
  <div class="game-scene" aria-hidden="true">
    <template v-if="yundu">
      <YunduArt :key="game" class="game-scene__landscape" :scene="gameCatalog[game].inkScene" />
      <GameInkMotif v-if="game !== 'gomoku'" :game="game" />
    </template>
    <img v-else :key="game" :src="gameCatalog[game].scene" alt="" fetchpriority="high" />
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import GameInkMotif from './GameInkMotif.vue'
import { gameCatalog } from './gameRegistry'

const yundu = useYundu()

defineProps({ game: { type: String, required: true } })
</script>

<style scoped>
.game-scene { position: absolute; inset: 0; pointer-events: none; overflow: hidden; z-index: -1; background: #101f27; }
.game-scene img { width: 100%; height: 100%; object-fit: cover; object-position: 55% 22%; }
.game-scene::after { content: ''; position: absolute; inset: 0; background: linear-gradient(90deg,#07141ec9, #0a141fa8 33%, transparent 65%), linear-gradient(0deg,#081623a8,transparent 35%); }
@media (max-width: 640px) {
  .game-scene img { object-position: 61% 40%; }
  .game-scene::after { background: linear-gradient(90deg,#08151ed9, #08151e91 51%, transparent 91%),linear-gradient(0deg,#091720 2%,#091720d6 24%,transparent 70%); }
}
</style>
