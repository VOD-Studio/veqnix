<template>
  <section
    v-if="state"
    ref="nowPanel"
    aria-labelledby="music-now-title"
    class="music-now"
    :class="{ 'has-cover-aura': Boolean(state.current?.album?.cover) }"
    :style="coverAuraStyle"
  >
    <div v-if="state.current?.album?.cover" class="music-now__aura" aria-hidden="true"></div>
    <div class="music-now__header">
      <p class="music-now__label">当前曲目</p>
      <span role="status" class="music-now__signal">
        <span v-if="state.playing && !state.loading" class="music-now__levels" :class="{ 'is-visible': animateActivity }" aria-hidden="true">
          <i></i><i></i><i></i>
        </span>
        {{ statusText }}
      </span>
    </div>
    <div class="music-now__main">
      <div ref="coverArt" class="music-now__cover" :class="{
        'is-placeholder': !state.current?.album?.cover,
        'is-playing': state.playing && !state.loading,
        'in-view': animateActivity,
        'has-atmosphere': coverAtmosphere
      }" aria-hidden="true">
        <img v-if="state.current?.album?.cover" :key="state.current.album.cover" :src="imageVariant(state.current.album.cover)" alt="" referrerpolicy="no-referrer" />
        <YunduArt v-else-if="yundu" scene="guqin" class="yd-music-instrument" />
        <AppIcon v-else name="music" :size="22" />
      </div>
      <div class="music-now__copy">
        <h2 id="music-now-title" :title="state.current?.title">{{ state.current?.title || '尚未选择曲目' }}</h2>
        <p v-if="artists" :title="artists">
          <AppAvatar v-if="yundu && state.current?.artists?.[0]?.name" :name="state.current.artists[0].name" :size="26" />
          {{ artists }}
        </p>
      </div>
      <button v-if="state.current && canPlay(state.current)" type="button" class="music-now__play"
              :aria-label="state.playing ? '暂停' : '播放'" @click="player.toggle()">
        <AppIcon :name="state.playing ? 'pause' : 'play'" :class="{ 'is-triangle': !state.playing }" :size="19" />
      </button>
    </div>

    <div v-if="state.current && state.duration > 0" class="music-now__timeline">
      <span class="music-now__time">{{ formatTime(position) }}</span>
      <input type="range" min="0" :max="state.duration" step="1" :value="position"
             :style="{ '--music-progress': `${position / state.duration * 100}%` }"
             :disabled="!canPlay(state.current)" aria-label="播放进度"
             :aria-valuetext="`${formatTime(position)}，共 ${formatTime(state.duration)}`"
             @input="player.seek($event.target.valueAsNumber)" />
      <span class="music-now__time">{{ formatTime(state.duration) }}</span>
    </div>

    <div v-if="state.current || state.queue.length" v-sliding-highlight="{ items: 'button', selected: 'button[aria-expanded=true]' }"
         class="music-now__details">
      <button v-if="state.current" type="button" :aria-expanded="expanded === 'lyrics'"
              aria-controls="music-now-lyrics" @click="toggle('lyrics')">
        <AppIcon name="mic" :size="15" />歌词
      </button>
      <button v-if="state.queue.length" type="button" :aria-expanded="expanded === 'queue'"
              aria-controls="music-now-queue" @click="toggle('queue')">
        <AppIcon name="music-queue" :size="16" />播放队列 <span>{{ state.queue.length }}</span>
      </button>
    </div>

    <div id="music-now-lyrics" v-show="expanded === 'lyrics' && state.current" class="music-now__panel">
      <p v-if="state.lyricsStatus === 'loading'" class="music-now__hint" role="status">歌词加载中…</p>
      <p v-else-if="state.lyricsStatus === 'failed'" class="music-now__hint" role="status">暂时无法加载歌词。</p>
      <p v-else-if="state.lyrics?.instrumental" class="music-now__hint">纯音乐</p>
      <ol v-else-if="state.lyrics?.lines?.length" v-sliding-highlight="{ items: 'li', active: '[aria-current]', pointer: false }"
          class="music-now__lines" aria-label="歌词" tabindex="0">
        <li v-for="(line, index) in state.lyrics.lines" :key="index"
            :aria-current="index === state.lyricIndex ? 'true' : undefined">
          {{ line.text }}
          <small v-if="line.translation">{{ line.translation }}</small>
        </li>
      </ol>
      <p v-else class="music-now__hint">这首曲目暂无歌词。</p>
    </div>

    <div id="music-now-queue" v-show="expanded === 'queue' && state.queue.length" class="music-now__panel">
      <p v-if="state.playlist?.name" class="music-now__hint">{{ state.playlist.name }}</p>
      <ol v-sliding-highlight="{ items: 'button', selected: 'button[aria-current]' }" class="music-now__queue" aria-label="播放队列">
        <li v-for="(track, index) in state.queue" :key="`${track.id}-${index}`">
          <button type="button" :disabled="!canPlay(track)" :aria-current="index === state.index ? 'true' : undefined"
                  @click="playFromQueue(index, track.id)">
            <span>{{ track.title }}</span>
            <small v-if="index === state.index">当前曲目</small>
            <small v-else-if="!canPlay(track)">无法播放</small>
          </button>
        </li>
      </ol>
    </div>
  </section>
</template>

<script setup>
import { imageVariant } from '@/utils/imageVariant'
import { computed, onBeforeUnmount, onMounted, ref, shallowRef } from 'vue'
import { useDocumentVisibility, useIntersectionObserver } from '@vueuse/core'
import { canPlay, formatTime } from '@violetjs/kite-player'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { useYundu } from '@/screen/shared/theme/yundu'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import { useContentAtmosphere } from '@/screen/features/content-motion/useContentAtmosphere'
import { getLxqMusicPlayer, guardIdentity } from '@/screen/features/music-player/musicSource'

const player = getLxqMusicPlayer()
const yundu = useYundu()
const state = shallowRef(null)
const expanded = ref(null)
const nowPanel = ref(null)
const coverArt = ref(null)
const { ambient: coverAtmosphere } = useContentAtmosphere(coverArt)
const activityInView = ref(false)
const documentVisibility = useDocumentVisibility()
const animateActivity = computed(() => activityInView.value && documentVisibility.value === 'visible')
let unsubscribe

useIntersectionObserver(nowPanel, ([entry]) => {
  activityInView.value = entry.isIntersecting
}, { threshold: .08 })

const artists = computed(() => state.value?.current?.artists?.map((artist) => artist.name).filter(Boolean).join('、'))
const coverAuraStyle = computed(() => {
  const cover = imageVariant(state.value?.current?.album?.cover)
  return cover ? { '--music-cover-url': `url("${String(cover).replace(/"/g, '%22')}")` } : undefined
})
const position = computed(() => Math.min(state.value.duration, Math.max(0, state.value.time || 0)))
const statusText = computed(() => {
  const snapshot = state.value
  if (!snapshot?.current) return '从列表选一首开始播放'
  if (snapshot.error) return snapshot.error.message || '暂时无法播放'
  if (!canPlay(snapshot.current)) return '此曲目无法播放'
  if (snapshot.loading) return '音频加载中'
  return snapshot.playing ? '正在播放' : '已暂停'
})

function toggle(section) {
  expanded.value = expanded.value === section ? null : section
}

function playFromQueue(index, trackId) {
  const { queue, playlist } = player.state
  if (queue[index]?.id === trackId && canPlay(queue[index])) player.setQueue(queue, index, playlist, true)
}

onMounted(() => {
  guardIdentity()
  state.value = player.state
  unsubscribe = player.subscribe((next, previous) => {
    if (!next.current) expanded.value = null
    if (next !== previous) state.value = next
  })
})
onBeforeUnmount(() => unsubscribe?.())
</script>

<style scoped>
.music-now {
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 10px;
  padding: clamp(12px, 1.4vw, 17px);
  background: var(--portal-surface, var(--screen-bg-card));
  border: 1px solid var(--portal-border, var(--screen-border-color));
  border-radius: 16px;
}

.music-now__header { display: flex; align-items: baseline; justify-content: space-between; gap: 4px 10px; flex-wrap: wrap; font-size: 12px; }
.music-now__label { color: var(--portal-muted, var(--screen-text-secondary)); font-weight: 650; }

.music-now__main {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 12px;
}

.music-now__cover {
  position: relative;
  display: grid;
  place-items: center;
  width: 60px;
  aspect-ratio: 1;
  overflow: hidden;
  color: var(--screen-color-cinnabar);
  background: var(--screen-bg-soft);
  border: 1px solid var(--screen-border-color);
  border-radius: var(--screen-radius-sm);
}

.music-now__cover img { width: 100%; height: 100%; object-fit: cover; }
.music-now__cover::before {
  position: absolute;
  inset: -14%;
  z-index: 1;
  background: radial-gradient(ellipse at 48% 58%, #fff4d9bd, #dcae793e 40%, transparent 72%);
  content: '';
  opacity: 0;
  pointer-events: none;
}
.music-now__cover.is-playing::after {
  position: absolute;
  inset: 3px;
  z-index: 2;
  border: 2px solid transparent;
  border-block-start-color: var(--portal-accent);
  border-radius: 50%;
  content: '';
  pointer-events: none;
}
.music-now__copy { min-width: 0; }
.music-now__copy h2 { display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 2; overflow: hidden; color: var(--screen-text-primary); font-family: var(--portal-serif, var(--screen-font-serif)); font-size: clamp(17px, 2vw, 21px); line-height: 1.35; overflow-wrap: anywhere; }
.music-now__copy p { margin-top: 4px; color: var(--screen-text-secondary); font-size: 13px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
.music-now__signal {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  color: var(--portal-ember, var(--screen-color-cinnabar));
  overflow-wrap: anywhere;
  font-weight: 650;
}
.music-now__levels { display: inline-flex; align-items: end; gap: 2px; width: 13px; height: 12px; }
.music-now__levels i { width: 3px; height: 45%; background: currentColor; border-radius: 1px; transform-origin: center bottom; }
.music-now__levels i:nth-child(2) { height: 90%; }
.music-now__levels i:nth-child(3) { height: 62%; }
.music-now__timeline { display: grid; grid-template-columns: auto minmax(0, 1fr) auto; align-items: center; gap: 10px; }
.music-now__time { font-size: 12px; font-variant-numeric: tabular-nums; color: var(--portal-muted); }
.music-now__time:first-child { color: var(--portal-text); font-weight: 600; }
.music-now__timeline input {
  --track: color-mix(in srgb, var(--portal-accent) 12%, var(--portal-soft));
  --fill: linear-gradient(to right, var(--portal-accent) var(--music-progress), var(--track) var(--music-progress));
  appearance: none;
  width: 100%;
  height: 34px;
  margin: 0;
  padding: 0;
  border: none;
  background: transparent;
  cursor: pointer;
}
.music-now__timeline input::-webkit-slider-runnable-track { height: 5px; border-radius: 5px; background: var(--fill); }
.music-now__timeline input::-moz-range-track { height: 5px; border-radius: 5px; background: var(--fill); }
.music-now__timeline input::-webkit-slider-thumb {
  appearance: none;
  width: 13px;
  height: 13px;
  margin-top: -4px;
  background: var(--portal-accent);
  border: 2px solid var(--portal-surface);
  border-radius: 50%;
  box-shadow: 0 0 0 1px color-mix(in srgb, var(--portal-accent) 40%, transparent);
}
.music-now__timeline input::-moz-range-thumb {
  width: 10px;
  height: 10px;
  background: var(--portal-accent);
  border: 2px solid var(--portal-surface);
  border-radius: 50%;
}
.music-now__timeline input:focus-visible { outline: 2px solid var(--portal-accent); outline-offset: 1px; }
.music-now__timeline input:disabled { opacity: .55; cursor: default; }
.music-now__play {
  display: grid;
  place-items: center;
  width: 44px;
  height: 44px;
  padding: 0;
  border-radius: 50%;
  background: var(--portal-accent);
  color: var(--portal-accent-on, var(--portal-bg));
}
.music-now__play svg { fill: currentColor; }
/* 三角形的视觉重心偏向左侧底边，单独向右补偿。 */
.music-now__play .is-triangle { translate: 9% 0; }
.music-now__play:hover { background: color-mix(in srgb, var(--portal-accent) 86%, var(--portal-text)); }
.music-now .music-now__play:focus-visible { outline-offset: 3px; }
@media (hover: hover) {
  .music-now__timeline input:enabled:hover::-webkit-slider-thumb { transform: scale(1.2); }
  .music-now__timeline input:enabled:hover::-moz-range-thumb { transform: scale(1.2); }
}

.music-now__details,.music-now__lines,.music-now__queue { --sliding-highlight-background: var(--screen-bg-soft); --sliding-highlight-radius: 6px; }
.music-now__details {
  --sliding-selected-background: var(--screen-bg-soft);
  --sliding-selected-shadow: inset 0 -2px var(--screen-color-cinnabar);
  display: flex; flex-wrap: wrap; gap: 6px;
  padding-top: 6px;
  border-top: 1px solid var(--portal-border);
}
.music-now__details button {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 6px;
  flex: 1 1 auto;
  min-height: 40px;
  padding-inline: 6px;
  font-size: 13px;
  color: var(--screen-text-primary);
  border-block-end: 2px solid transparent;
  background: transparent;
}

.music-now__details button[aria-expanded='true'] { font-weight: 650; }
.music-now__details span { color: var(--screen-text-secondary); font-size: 12px; font-variant-numeric: tabular-nums; }
.music-now__panel { max-height: min(300px, 44dvh); overflow: auto; overscroll-behavior: contain; }
.music-now__hint { padding: 6px 10px; color: var(--screen-text-secondary); font-size: 13px; }
.music-now__lines,
.music-now__queue { list-style: none; padding: 0; margin: 0; }
.music-now__lines li { padding: 7px 10px; color: var(--screen-text-secondary); overflow-wrap: anywhere; }
.music-now__lines li small { display: block; font-size: 12px; }
.music-now__lines li[aria-current='true'] { color: var(--screen-text-primary); font-weight: 650; }

.music-now__queue button {
  display: flex;
  justify-content: space-between;
  gap: 8px;
  align-items: center;
  width: 100%;
  min-height: 44px;
  padding: 6px 10px;
  text-align: start;
  border-block-end: 1px solid var(--screen-border-color-light);
}

.music-now__queue button > span { overflow-wrap: anywhere; }
.music-now__queue { --sliding-selected-background: var(--screen-bg-soft); }
.music-now__queue button[aria-current='true'] { color: var(--screen-color-cinnabar); font-weight: 650; }
.music-now__queue button:disabled { color: var(--screen-text-secondary); cursor: not-allowed; }
.music-now__queue small { flex: 0 0 auto; }
.music-now button:focus-visible { outline: 2px solid var(--screen-border-focus); outline-offset: -2px; }

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .music-now {
  background-image: var(--portal-paper-texture, var(--screen-paper-noise, none));
  border-radius: 5px 10px 10px 5px;
  box-shadow: inset 2px 0 var(--portal-border), 2px 3px 0 color-mix(in srgb, var(--portal-border) 48%, transparent);
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .music-now__label {
  width: fit-content;
  padding-inline-start: 7px;
  color: var(--portal-accent);
  border-inline-start: 2px solid var(--portal-accent);
  font-family: var(--portal-serif);
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .music-now__cover.is-placeholder {
  color: var(--portal-accent);
  background:
    repeating-radial-gradient(circle at center, transparent 0 9px, color-mix(in srgb, var(--portal-text) 10%, transparent) 9px 10px),
    var(--portal-soft);
  border-radius: 50%;
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .music-now__signal { color: var(--portal-accent); }
html:not([data-portal-theme='tech']) .music-now__queue {
  --sliding-selected-background: var(--portal-accent-soft);
  --sliding-selected-shadow: inset 2px 0 var(--portal-accent);
}
html:not([data-portal-theme='tech']) .music-now__queue button[aria-current='true'] { color: var(--portal-accent); }

html[data-portal-theme='tech'] .music-now {
  background:
    linear-gradient(var(--portal-accent), var(--portal-accent)) left top / 24px 1px no-repeat,
    linear-gradient(var(--portal-accent), var(--portal-accent)) right bottom / 24px 1px no-repeat,
    var(--portal-surface);
  border-radius: 8px;
}
html[data-portal-theme='tech'] .music-now :is(.music-now__play, .music-now__cover) { border-radius: 6px; }
html[data-portal-theme='tech'] .music-now__copy h2 { font-family: var(--portal-sans); }
html[data-portal-theme='tech'] .music-now__cover::before {
  background: linear-gradient(110deg, transparent 29%, #55d3ed6e 45%, #d1faff96 49%, #55d3ed49 53%, transparent 68%);
}
html[data-portal-theme='tech'] .music-now__cover.is-playing::after { border-inline-end-color: color-mix(in srgb, var(--portal-accent) 60%, transparent); }
html[data-portal-theme='tech'] .music-now__time { font-family: var(--portal-mono); }
html[data-portal-theme='tech'] .music-now__signal { color: var(--portal-accent); }
html[data-portal-theme='tech'] .music-now__panel::before {
  display: block;
  width: 100%;
  height: 1px;
  background: linear-gradient(90deg, var(--portal-accent), var(--portal-border) 36%, transparent);
  content: '';
  transform-origin: left;
}

@media (prefers-reduced-motion: no-preference) {
  html:not(:where([data-portal-theme='porcelain'])) .music-now__cover.has-atmosphere::before {
    animation: music-cover-paper 8.5s linear infinite;
  }
  html[data-portal-theme='tech'] .music-now__cover.has-atmosphere::before {
    animation: music-cover-sweep 7.6s linear infinite;
  }
  .music-now__panel { animation: music-details-in 485ms var(--portal-motion-ease, ease-out); }
  .music-now__cover img { animation: music-cover-in 360ms ease-out; }
  .music-now__cover.is-playing::after { animation: music-cover-turn 3s linear infinite paused; }
  .music-now__cover.is-playing.in-view::after { animation-play-state: running; }
  .music-now__timeline input::-webkit-slider-thumb { transition: transform 150ms ease; }
  .music-now__timeline input::-moz-range-thumb { transition: transform 150ms ease; }
  .music-now__details button { transition: color 150ms ease, border-color 150ms ease; }
  .music-now__levels i { animation: music-activity 790ms ease-in-out infinite; animation-play-state: paused; }
  .music-now__levels.is-visible i { animation-play-state: running; }
  .music-now__levels i:nth-child(2) { animation-delay: 80ms; }
  .music-now__levels i:nth-child(3) { animation-delay: 150ms; }
  html[data-portal-theme='tech'] .music-now__panel::before {
    animation: music-queue-register 480ms var(--portal-motion-ease, ease-out);
  }

  @keyframes music-details-in {
    from { opacity: .42; transform: translateY(10px); }
    to { opacity: 1; transform: translateY(0); }
  }

  @keyframes music-activity {
    50% { transform: scaleY(.4); }
  }

  @keyframes music-cover-in { from { opacity: .35; transform: scale(1.035); } to { opacity: 1; transform: scale(1); } }
  @keyframes music-cover-turn { to { rotate: 1turn; } }
  @keyframes music-cover-paper {
    0% { opacity: 0; translate: -44% 34%; }
    11% { opacity: .6; }
    27% { opacity: .54; }
    42%, 100% { opacity: 0; translate: 36% -35%; }
  }
  @keyframes music-cover-sweep {
    0% { opacity: 0; translate: -100% 0; }
    8% { opacity: .85; }
    20% { opacity: .72; }
    30%, 100% { opacity: 0; translate: 100% 0; }
  }
  @keyframes music-queue-register { from { opacity: .5; transform: scaleX(0); } to { opacity: 1; transform: scaleX(1); } }
}

@media (min-width: 781px) and (max-width: 1000px) {
  .music-now__main { gap: 8px; }
  .music-now__cover { width: 48px; }
}

/* ArkClash · UED 移动端 App 播放卡封面取色极光氛围 */
.music-now__aura { display: none; }

@media (max-width: 767px) {
  html.portal-shell[data-app-input] .music-now {
    position: relative;
    isolation: isolate;
    overflow: hidden;
  }

  html.portal-shell[data-app-input] .music-now__aura {
    display: block;
    position: absolute;
    inset: -32px;
    z-index: -1;
    background-image: var(--music-cover-url);
    background-size: cover;
    background-position: center;
    filter: blur(42px) saturate(1.45);
    opacity: .16;
    transform: scale(1.18);
    pointer-events: none;
  }

  html.portal-shell[data-app-input]:is([data-resolved-appearance='dark'], [data-portal-theme='tech'], .dark:not([data-resolved-appearance])) .music-now__aura {
    opacity: .24;
  }

  html.portal-shell[data-app-input] .music-now__cover {
    border-radius: 18px;
  }

  html.portal-shell[data-app-input] .music-now__cover.is-playing::after {
    border-radius: 16px;
  }
}

@media (max-width: 767px) and (prefers-reduced-motion: no-preference) {
  /* 播放时一组音浪与一层背光。停止旧主题的逐柱循环和封面旋转。 */
  html.portal-shell[data-app-input] .music-now {
    & .music-now__cover::before, & .music-now__cover::after, & .music-now__levels i {
      animation: none;
    }
  }

  html.portal-shell[data-app-input]:not([data-ambient-paused], [data-ambient-inactive]) .music-now {
    & .music-now__levels.is-visible {
      transform-origin: center bottom;
      animation: music-wave var(--motion-duration-900ms) var(--motion-ease-standard-in-out) infinite;
    }
    &:has(.music-now__levels.is-visible) .music-now__play::before {
      animation: music-play-glow var(--motion-duration-2400ms) var(--motion-ease-standard-in-out) infinite alternate;
    }
  }
  @keyframes music-wave {
    0%, 100% { transform: scaleY(.6); }
    27% { transform: scaleY(1.15); }
    52% { transform: scaleY(.75); }
    78% { transform: scaleY(1); }
  }
  @keyframes music-play-glow {
    from { transform: scale(.78); opacity: .26; }
    to { transform: scale(1); opacity: .72; }
  }
}
</style>
