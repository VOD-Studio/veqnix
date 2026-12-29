<template>
  <section v-if="state?.current" class="music-card" aria-label="云音乐">
    <div class="bar">
      <h2><CloudGlyph name="music" :size="31" />{{ state.playing ? '正在播放' : '当前曲目' }}</h2>
      <router-link to="/music" aria-label="打开云音乐"><AppIcon name="music-queue" :size="21" /></router-link>
    </div>
    <div class="track">
      <img v-if="state.current.album?.cover" :src="imageVariant(state.current.album.cover, 's')" alt="" referrerpolicy="no-referrer">
      <span v-else class="placeholder"><AppIcon name="music" :size="30" /></span>
      <div class="copy">
        <strong>{{ state.current.title }}</strong>
        <small>{{ artists }}</small>
      </div>
    </div>
    <p v-if="state.error || !canPlay(state.current)" role="status">{{ state.error?.message || '此曲目无法播放' }}</p>
    <div v-else-if="state.duration > 0" class="bar">
      {{ formatTime(position) }}
      <input type="range" min="0" :max="state.duration" :value="position" aria-label="播放进度" @input="player.seek($event.target.valueAsNumber)" />
      {{ formatTime(state.duration) }}
    </div>
    <div class="bar controls">
      <button aria-label="上一首" :disabled="state.queue.length < 2" @click="player.prev()"><i class="fa-solid fa-backward-step" aria-hidden="true"></i></button>
      <button class="toggle" :aria-label="state.playing ? '暂停' : '播放'" :disabled="!canPlay(state.current)" @click="player.toggle()">
        <AppIcon :name="state.playing ? 'pause' : 'play'" :size="21" />
      </button>
      <button aria-label="下一首" :disabled="state.queue.length < 2" @click="player.next()"><i class="fa-solid fa-forward-step" aria-hidden="true"></i></button>
    </div>
  </section>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, shallowRef } from 'vue'
import { canPlay, formatTime } from '@violetjs/kite-player'
import { getLxqMusicPlayer, guardIdentity } from '@/screen/features/music-player/musicSource'
import { imageVariant } from '@/utils/imageVariant'
import CloudGlyph from '@/screen/widgets/CloudGlyph.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'

const state = shallowRef(null)
const artists = computed(() => state.value.current.artists?.map(a => a.name).filter(Boolean).join('、') || '云音乐')
const position = computed(() => Math.min(state.value.duration, Math.max(state.value.time || 0, 0)))
let player
let unsubscribe
onMounted(() => {
  try {
    guardIdentity()
    player = getLxqMusicPlayer()
    state.value = player.state
    unsubscribe = player.subscribe(next => { state.value = next })
  } catch (error) {
    console.warn('[Music] 首页播放器不可用', error)
  }
})
onBeforeUnmount(() => unsubscribe?.())
</script>

<style scoped>
.music-card { min-width: 0; padding: 19px 24px 23px; border-radius: 21px; color: #6c4339; background: #fff0e4; border: 2px solid #efbe9f; box-shadow:var(--cloud-card-shadow); }
html[data-resolved-appearance='dark'] .music-card { color: #ffdbc5; background: #3a2d29; border-color: #604539; }
.bar, h2, .track, button { display: flex; align-items: center; gap: 9px; }
.bar { justify-content: space-between; font-size: 12px; font-variant-numeric: tabular-nums; }
h2 { font-size: 16px; color: inherit; margin: 0; }
.bar a { display: grid; color: inherit; place-items: center; min-height: 30px; min-width: 34px; }
.track { margin: 15px 0; gap: 18px; }
.track img, .placeholder { width: 80px; height: 80px; border-radius: 15px; object-fit: cover; flex: none; }
.placeholder { display: grid; place-items: center; background: #ed84492e; }
.copy { min-width: 0; }
strong, small { display: block; overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
strong { font-size: 19px; }
small { margin-top: 4px; font-size: 13px; }
input { min-width: 0; flex: 1; cursor: pointer; accent-color: #d9673a; }
.controls { justify-content: center; gap: 26px; margin-top: 9px; }
button { width: 44px; height: 44px; justify-content: center; color: inherit; background: none; border: 0; font-size: 17px; border-radius: 50%; cursor: pointer; }
.toggle { box-shadow:inset 0 2px 0 #ffffff55, 0 3px 0 #a13c22; }
button:disabled { opacity: .5; cursor: default; }
button:not(:disabled):hover { background: #ed84492e; }
.toggle, .toggle:not(:disabled):hover { background: #df6437; box-shadow: 0 3px 0 #bf4c27; color: #fff; }
</style>
