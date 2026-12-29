<template>
  <div class="chat-music-card chat-bubble" :class="{ 'is-playing': playing }">
    <button type="button" class="chat-music-card__toggle" :aria-label="`${action} ${track.title}`"
            :aria-busy="loading || undefined" :aria-expanded="share.embedUrl ? embedOpen : undefined"
            @click.stop="toggle">
      <span class="chat-music-card__cover">
        <img v-if="cover && !coverFailed" :src="imageVariant(cover, 's')" alt="" loading="lazy"
             referrerpolicy="no-referrer" @error="coverFailed = true" />
        <AppIcon v-else name="music" :size="20" />
      </span>
      <span class="chat-music-card__copy">
        <strong :title="track.title">{{ track.title }}</strong>
        <span class="chat-music-card__meta" :title="metadata.join(' · ')">
          <span class="chat-music-card__artist">{{ metadata[0] }}</span>
          <span v-if="metadata.length > 1" class="chat-music-card__details"> · {{ metadata.slice(1).join(' · ') }}</span>
        </span>
      </span>
      <span class="chat-music-card__control" :class="{ 'is-loading': loading }">
        <AppIcon v-if="!loading" :name="embedOpen ? 'close' : playing ? 'pause' : 'play'" :size="17" />
      </span>
    </button>
    <iframe v-if="embedOpen" :src="share.embedUrl" :title="`${provider} · ${track.title}`"
            :height="embedHeight" class="chat-music-card__embed" allow="autoplay; encrypted-media"
            sandbox="allow-scripts allow-same-origin allow-presentation"
            referrerpolicy="strict-origin-when-cross-origin" />

    <p v-if="error" class="chat-music-card__source is-error" role="status">
      <span>{{ error.message }}</span>
      <span class="chat-music-card__actions">
        <RouterLink v-if="accountAction" :to="{ name: 'PortalMusic', query: { account: 'netease' } }" @click.stop>
          {{ accountAction }}
        </RouterLink>
        <a :href="originalUrl" target="_blank" rel="noopener noreferrer" @click.stop>打开原链接</a>
      </span>
    </p>
    <p v-else-if="embedOpen" class="chat-music-card__source">
      <a :href="originalUrl" target="_blank" rel="noopener noreferrer" @click.stop>在{{ provider }}打开</a>
    </p>
  </div>
</template>

<script>
import { shallowRef } from 'vue'

const activeEmbed = shallowRef(null)
const EMBED_HEIGHTS = { qq: 104, spotify: 152, apple: 175, soundcloud: 166 }
</script>

<script setup>
import { imageVariant } from '@/utils/imageVariant'
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { MUSIC_SHARE_PROVIDERS, formatMusicDuration, musicShareTitle, readCatalogMusicShare } from '@/screen/entities/im/musicShare'
import { pauseSharedPlayback, sharedTrackKey, subscribeSharedPlayback, toggleSharedTrack } from '@/screen/features/music-player/musicSource'

const props = defineProps({
  share: { type: Object, required: true },
  messageText: { type: String, default: '' },
  preview: { type: Object, default: null },
  originalUrl: { type: String, required: true }
})

const instance = Symbol('chat music embed')
const key = computed(() => sharedTrackKey(props.share))
const playback = shallowRef(null)
const attemptError = shallowRef(null)
const coverFailed = ref(false)
const playedDuration = ref('')
const cover = computed(() => props.preview?.image || (playback.value?.key === key.value ? playback.value.cover : ''))
const track = computed(() => musicShareTitle(props.messageText, props.preview, props.share))
const provider = computed(() => MUSIC_SHARE_PROVIDERS[props.share.provider])
const active = computed(() => Boolean(key.value) && playback.value?.key === key.value)
const playing = computed(() => active.value && playback.value.playing)
const loading = computed(() => Boolean(key.value) && (playback.value?.pendingKey === key.value
  || (active.value && playback.value.loading)))
const duration = computed(() => readCatalogMusicShare(props.messageText)?.duration
  || formatMusicDuration(props.preview?.music?.durationSeconds) || playedDuration.value)
const metadata = computed(() => [track.value.artist || provider.value, duration.value,
  active.value && playback.value.trial ? '试听' : ''].filter(Boolean))
const error = computed(() => attemptError.value || (active.value && playback.value.error
  ? { message: playback.value.error, code: playback.value.errorCode } : null))
const accountAction = computed(() => {
  if (props.share.provider !== 'netease') return ''
  if (error.value?.code === 'ACCOUNT_REQUIRED') return '绑定网易云账号'
  if (error.value?.code === 'ACCOUNT_EXPIRED') return '重新绑定网易云账号'
  return ''
})
const embedOpen = computed(() => Boolean(props.share.embedUrl) && activeEmbed.value === instance)
const embedHeight = computed(() => EMBED_HEIGHTS[props.share.provider])
const action = computed(() => {
  if (embedOpen.value) return '收起播放器'
  if (loading.value) return '取消播放'
  return playing.value ? '暂停' : '播放'
})

const unsubscribe = subscribeSharedPlayback((snapshot) => {
  playback.value = snapshot
  if (snapshot.playing && activeEmbed.value) activeEmbed.value = null
  if (key.value && snapshot.key === key.value) {
    const duration = formatMusicDuration(snapshot.trackDuration || (snapshot.trial ? 0 : snapshot.duration))
    if (duration) playedDuration.value = duration
    if (snapshot.playing) attemptError.value = null
  }
})

watch(cover, () => { coverFailed.value = false })
watch(key, () => {
  attemptError.value = null
  playedDuration.value = ''
})
watch(() => props.share.embedUrl, closeEmbed)
onBeforeUnmount(() => {
  unsubscribe()
  closeEmbed()
})

function closeEmbed() {
  if (activeEmbed.value === instance) activeEmbed.value = null
}

async function toggle() {
  if (loading.value) {
    pauseSharedPlayback()
    return
  }
  if (props.share.embedUrl) {
    if (embedOpen.value) {
      closeEmbed()
      return
    }
    pauseSharedPlayback()
    activeEmbed.value = instance
    return
  }
  activeEmbed.value = null
  attemptError.value = null
  const requested = key.value
  try {
    await toggleSharedTrack({ ...props.share, ...track.value, imageUrl: cover.value })
  } catch (failure) {
    if (key.value === requested) {
      attemptError.value = { message: failure?.message || '获取播放信息失败，请重试', code: failure?.code }
    }
  }
}

</script>

<style scoped>
.chat-music-card {
  --music-muted: color-mix(in srgb, var(--bubble-ink) 74%, var(--bubble-bg));
  --music-surface: color-mix(in srgb, var(--bubble-bg) 93%, var(--bubble-ink));
  --music-control-bg: color-mix(in srgb, var(--bubble-bg) 97%, var(--bubble-ink));
  box-sizing: border-box;
  inline-size: min(320px, 100%);
  max-inline-size: 100%;
  padding: 6px;
}
.chat-music-card__toggle {
  display: grid;
  width: 100%;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 11px;
  padding: 8px 9px;
  color: inherit;
  text-align: start;
  background: var(--music-surface);
  border: 0;
  border-radius: 10px;
  cursor: pointer;
}
.chat-music-card__toggle:focus-visible {
  outline: 2px solid var(--bubble-ink);
  outline-offset: 2px;
}
.chat-music-card__cover {
  display: grid;
  width: 50px;
  height: 50px;
  place-items: center;
  overflow: hidden;
  color: var(--music-muted);
  background: color-mix(in srgb, var(--bubble-bg) 84%, var(--bubble-ink));
  border-radius: 7px;
}
.chat-music-card__cover img { display: block; width: 100%; height: 100%; object-fit: cover; }
.chat-music-card__copy { display: grid; min-width: 0; gap: 3px; }
.chat-music-card__copy strong,
.chat-music-card__artist { overflow: hidden; white-space: nowrap; text-overflow: ellipsis; }
.chat-music-card__copy strong { font: 650 15.5px/1.25 var(--portal-serif, var(--screen-font-sans)); }
.chat-music-card__meta {
  display: flex;
  min-width: 0;
  gap: 3px;
  color: var(--music-muted);
  font-size: 12px;
  line-height: 1.3;
  font-variant-numeric: tabular-nums;
}
.chat-music-card__details { flex: none; white-space: nowrap; }
.chat-music-card__control {
  display: grid;
  width: 40px;
  height: 40px;
  place-items: center;
  color: var(--bubble-ink);
  background: var(--music-control-bg);
  border-radius: 50%;
  transition: background-color 150ms ease, color 150ms ease;
}
.chat-music-card__toggle:is(:hover, :focus-visible) .chat-music-card__control {
  background: color-mix(in srgb, var(--bubble-bg) 85%, var(--bubble-ink));
}
.chat-music-card.is-playing .chat-music-card__control { color: var(--bubble-bg); background: var(--bubble-ink); }
.chat-music-card__control.is-loading::before {
  content: '';
  width: 15px;
  height: 15px;
  border: 2px solid currentColor;
  border-inline-end-color: transparent;
  border-radius: 50%;
  animation: chat-music-loading .7s linear infinite;
}
@keyframes chat-music-loading { to { transform: rotate(1turn); } }
.chat-music-card__embed {
  display: block;
  width: 100%;
  margin-block-start: 4px;
  border: 0;
  border-radius: 10px;
}
.chat-music-card__source {
  padding: 5px 10px 8px;
  margin: 0;
  font-size: 12px;
  overflow-wrap: anywhere;
}
.chat-music-card__source.is-error { display: grid; gap: 4px; color: var(--portal-danger, var(--music-muted)); }
.chat-music-card__actions { display: flex; flex-wrap: wrap; gap: 4px 10px; }
.chat-music-card__source a { color: inherit; text-decoration: underline; }
@media (prefers-reduced-motion: reduce) {
  .chat-music-card__control { transition: none; }
  .chat-music-card__control.is-loading::before { animation: none; }
}
</style>
