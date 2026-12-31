<template>
  <GameScene v-if="yundu" :game="game" class="game-emblem" />
  <img v-else-if="cover && !failed" class="game-emblem" :src="cover" :width="size || 88" :height="size || 76"
       alt="" decoding="async" @error="failed = true" />
  <svg v-else class="game-emblem" aria-hidden="true" :width="size || 88" :height="size || 76" viewBox="0 0 104 86" fill="none" stroke="currentColor" stroke-width="1.7" stroke-linecap="round" stroke-linejoin="round">
    <circle cx="51" cy="44" r="38" stroke-opacity=".22" stroke-dasharray="2 5" />
    <path d="M6 66h90M24 72h57M13 18l2 6 6 2-6 2-2 6-2-6-6-2 6-2zM86 9v10m-5-5h10" />
    <g v-if="game === 'gomoku'">
      <path d="M18 59 45 30 88 40 65 66M29 48l44 8M36 40l45 8M33 62l25-29M47 65l25-29" opacity=".6"/>
      <ellipse cx="42" cy="45" rx="14" ry="10" fill="#172c33"/><ellipse cx="62" cy="54" rx="14" ry="10" fill="#fff2d6"/><path d="M34 43q2-4 8-4"/>
    </g>
    <g v-else-if="game === 'werewolf'">
      <path d="m26 16 16 10 10-2 10 2 16-10-4 25 4 9-15 6-11 10-11-10-15-6 4-9zM28 21l10 12m38-12L66 33M37 39l10 6-7-1zm30 0-10 6 7-1zM48 54h8l-4 4z"/>
    </g>
    <g v-else>
      <rect x="25" y="22" rx="4" width="32" height="42" transform="rotate(-14 41 43)" />
      <path d="m28 30 6-2m-4 7 4-1"/>
      <g transform="rotate(10 60 40)"><rect x="42" y="17" width="35" height="46" rx="5" fill="var(--lobby-card)"/>
        <path v-if="game === 'mahjong'" d="M49 32h21v14H49zm10-6v28" stroke-width="3" />
        <path v-else-if="game === 'nms'" d="M55 34q-7 0-7-7-4 9 4 12l4 10h7l4-10q8-3 4-12-1 7-7 7zM56 40h1m5 0h1"/>
        <path v-else fill="currentColor" d="M60 27q-18 16-9 18 4 2 8-2l-3 8h8l-3-8q4 4 8 2 9-2-9-18z"/>
      </g>
    </g>
  </svg>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import GameScene from './GameScene.vue'
import { computed, ref, watch } from 'vue'
import { gameCatalog } from './gameRegistry'

const props = defineProps({
  game: { type: String, required: true },
  size: Number
})
const yundu = useYundu()
const failed = ref(false)
const cover = computed(() => gameCatalog[props.game]?.cover)
watch(cover, () => { failed.value = false })
</script>

<style scoped>
.game-emblem {
  display: block;
  flex: none;
  object-fit: contain;
}
</style>
