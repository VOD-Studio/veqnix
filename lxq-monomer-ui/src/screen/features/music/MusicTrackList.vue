<template>
  <div class="music-tracks">
    <p v-if="!tracks.length" class="music-tracks__empty">{{ emptyText }}</p>
    <ol v-else v-sliding-highlight="{ items: '.music-tracks__row', selected: '.music-tracks__row.is-current' }">
      <li v-for="(track, index) in tracks" :key="track.id" v-content-arrival="index" class="music-tracks__row"
          :class="{ 'is-disabled': !track.playable, 'is-current': currentId === track.id }">
        <span class="music-tracks__index">{{ index + 1 }}</span>
        <button type="button" class="music-tracks__play" :aria-label="playLabel(track)" :title="playLabel(track)"
                :disabled="!track.playable" @click="play(track)">
          <AppIcon :name="currentId === track.id && playing ? 'pause' : 'play'" :size="14" />
        </button>
        <img v-if="track.album?.cover" class="music-tracks__cover" :src="imageVariant(track.album.cover, 's')" alt="" loading="lazy" referrerpolicy="no-referrer" />
        <img v-else-if="!inApp && theme.isCloud" class="music-tracks__cover" src="/images/cloud/music.webp" alt="" loading="lazy" />
        <span class="music-tracks__main">
          <strong>
            {{ track.title }}
            <em v-if="track.access === 'vip'" class="music-tracks__badge">会员</em>
            <em v-else-if="track.access === 'paid'" class="music-tracks__badge">付费</em>
          </strong>
          <small>
            <template v-for="(artist, i) in track.artists" :key="artist.id || i">
              <AppAvatar v-if="yundu && artist.name" :name="artist.name" :size="22" />
              <button v-if="artist.id && artist.id !== '0'" type="button" class="music-track__artist"
                      :data-music-origin="`artist-${track.id}-${artist.id}`"
                      @click="$emit('artist', artist, $event.currentTarget)">{{ artist.name }}</button>
              <span v-else>{{ artist.name }}</span>
              <span v-if="i < track.artists.length - 1"> / </span>
            </template>
            <span v-if="track.album?.name" class="music-tracks__album"> · {{ track.album.name }}</span>
          </small>
        </span>
        <span class="music-tracks__duration">{{ formatDuration(track.durationMs) }}</span>
        <button v-if="likeEnabled" type="button" class="music-tracks__like" :class="{ 'is-liked': likedIds.has(track.id) }"
                :title="likedIds.has(track.id) ? '取消喜欢' : '喜欢'" @click="$emit('like', track)">
          <AppIcon name="heart" :size="15" />
        </button>
      </li>
    </ol>
  </div>
</template>

<script setup>
import { imageVariant } from '@/utils/imageVariant'
import { inApp } from '@/screen/shared/native'
import { useThemeStore } from '@/screen/app/store/theme'
import { onBeforeUnmount, ref } from 'vue'
import feedback from '@/utils/feedback'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { useYundu } from '@/screen/shared/theme/yundu'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import { vContentArrival } from '@/screen/features/content-motion/arrival'
import { getLxqMusicPlayer, playTrack } from '@/screen/features/music-player/musicSource'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

const theme = useThemeStore()
const yundu = useYundu()
defineProps({
  tracks: { type: Array, default: () => [] },
  emptyText: { type: String, default: '暂无歌曲' },
  likeEnabled: { type: Boolean, default: false },
  likedIds: { type: Set, default: () => new Set() }
})
defineEmits(['artist', 'like'])

const currentId = ref(null)
const playing = ref(false)
const player = getLxqMusicPlayer()
const unsubscribe = player.subscribe((state) => {
  currentId.value = state.current?.id ?? null
  playing.value = state.playing
})
currentId.value = player.state.current?.id ?? null
playing.value = player.state.playing

async function play(track) {
  if (currentId.value === track.id) {
    player.toggle()
    return
  }
  try {
    await playTrack(track)
  } catch (error) {
    feedback.error(error?.message || '播放失败')
  }
}

function unplayableHint(track) {
  return track.access === 'paid' ? '数字专辑，绑定已购账号后可播放' : '会员歌曲，绑定网易云账号后可播放'
}

function playLabel(track) {
  if (!track.playable) return `${track.title}：${unplayableHint(track)}`
  return `${currentId.value === track.id && playing.value ? '暂停' : '播放'}${track.title}`
}


function formatDuration(ms) {
  const total = Math.floor((ms || 0) / 1000)
  return `${Math.floor(total / 60)}:${String(total % 60).padStart(2, '0')}`
}

onBeforeUnmount(unsubscribe)
</script>

<style scoped>
.music-tracks ol { --sliding-highlight-background:var(--screen-bg-soft);--sliding-selected-background:var(--portal-accent-soft);margin:0;padding:0;list-style:none; }
.music-tracks__empty { padding:26px 0;color:var(--screen-text-secondary);font-size:13px;text-align:center; }
.music-tracks__row { display:flex;align-items:center;gap:10px;padding:8px 4px;border-bottom:1px solid var(--portal-border,var(--screen-border-color)); }
.music-tracks__row.is-current strong { color:var(--screen-color-cinnabar); }
.music-tracks__row.is-disabled { opacity:.5; }
.music-tracks__index { width:22px;flex:0 0 auto;color:var(--screen-text-secondary);font-size:12px;font-variant-numeric:tabular-nums;text-align:right; }
.music-tracks__play,.music-tracks__like { display:grid;width:36px;height:36px;flex:0 0 auto;place-items:center;color:var(--screen-text-secondary);background:transparent;border:1px solid var(--screen-border-hairline);border-radius:50%;cursor:pointer; }
.music-tracks__play:hover:not(:disabled) { color:var(--screen-text-on-primary);background:var(--screen-color-cinnabar);border-color:transparent; }
.music-tracks__play:disabled { cursor:not-allowed; }
.music-tracks__like { border:0; }
.music-tracks__like.is-liked { color:var(--screen-color-cinnabar); }
.music-tracks__like.is-liked :deep(svg) { fill:currentColor; }
.music-tracks__cover { width:38px;height:38px;flex:0 0 auto;border-radius:6px;object-fit:cover; }
.music-tracks__main { display:grid;min-width:0;flex:1;gap:2px; }
.music-tracks__main strong { overflow:hidden;color:var(--screen-text-primary);font-size:14px;font-weight:600;text-overflow:ellipsis;white-space:nowrap; }
.music-tracks__main small { overflow:hidden;color:var(--screen-text-secondary);font-size:12px;text-overflow:ellipsis;white-space:nowrap; }
.music-track__artist { padding:0;color:inherit;background:none;border:0;font-size:inherit;text-decoration:underline;text-underline-offset:2px;cursor:pointer; }
.music-track__artist:hover { color:var(--screen-color-cinnabar); }
.music-tracks__badge { margin-left:6px;padding:0 5px;color:var(--screen-color-cinnabar);border:1px solid currentColor;border-radius:4px;font-size:10px;font-style:normal;font-weight:700;vertical-align:1px; }
.music-tracks__duration { flex:0 0 auto;color:var(--screen-text-secondary);font-size:12px;font-variant-numeric:tabular-nums; }
html[data-portal-theme='tech'] .music-tracks :is(.music-tracks__index,.music-tracks__duration) { font-family:var(--portal-mono); }
html[data-portal-theme='tech'] .music-tracks__play { border-radius:6px; }
html[data-portal-theme='tech'] .music-tracks ol { --sliding-selected-shadow:inset 2px 0 var(--portal-accent); }
@media (max-width:560px) { .music-tracks__album,.music-tracks__index { display:none; } }
@media (pointer:coarse) { .music-tracks__play,.music-tracks__like { width:44px;height:44px; } }
@media (prefers-reduced-motion: no-preference) {
  .music-tracks__row.is-current .music-tracks__play :deep(svg) { animation: music-cue-in 430ms ease-out; }
  @keyframes music-cue-in {
    from { opacity:.32; scale:.66; }
    60% { opacity:1; scale:1.12; }
    to { opacity:1; scale:1; }
  }
}
</style>
