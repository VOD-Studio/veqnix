<template>
  <div class="vx-player-page">
    <VxTopBar mode="detail" title="正在播放">
      <template v-if="player.currentTrack && !player.failedTrack" #actions>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="分享歌曲" @click="shareTrack">
          <VxIcon name="share" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <section v-if="player.failedTrack" class="vx-player-stage vx-playback-error">
      <div class="vx-cover-wrap">
        <img v-if="player.failedTrack.cover" :src="imageVariant(player.failedTrack.cover)"
             alt="" class="vx-player-cover" referrerpolicy="no-referrer" />
        <div v-else class="vx-player-cover vx-cover-ph"><VxGlassIcon name="music" :size="96" /></div>
      </div>
      <div class="vx-track-head">
        <div class="vx-track-meta">
          <h1 class="vx-player-title">{{ player.failedTrack.title }}</h1>
          <p class="vx-callout vx-player-sub">{{ [player.failedTrack.artist, player.failedTrack.albumName].filter(Boolean).join(' · ') }}</p>
        </div>
      </div>
      <div class="vx-card vx-error-actions" role="alert">
        <strong>这首歌暂时无法播放</strong>
        <p>{{ player.error }}</p>
        <div>
          <button type="button" class="vx-btn-soft" @click="player.retryPlayback(1)">下一首</button>
          <button type="button" class="vx-btn-solid" @click="player.retryPlayback()">重试</button>
        </div>
      </div>
      <div class="vx-progress-wrap">
        <div class="vx-progress-track"></div>
        <div class="vx-progress-times">
          <span class="vx-caption">{{ formatTime(0) }}</span>
          <span class="vx-caption">{{ formatTime((player.failedTrack.durationMs || 0) / 1000) }}</span>
        </div>
      </div>
      <div class="vx-failed-controls">
        <button type="button" class="vx-ctrl-btn vx-tap" aria-label="上一首" @click="player.retryPlayback(-1)">
          <VxIcon name="skip-back" :size="26" />
        </button>
        <button type="button" class="vx-play-hero vx-tap" aria-label="重新播放" @click="player.retryPlayback()">
          <VxIcon name="play" :size="28" />
        </button>
        <button type="button" class="vx-ctrl-btn vx-tap" aria-label="跳到下一首" @click="player.retryPlayback(1)">
          <VxIcon name="skip-forward" :size="26" />
        </button>
      </div>
    </section>
    <div v-else-if="!player.currentTrack" class="vx-player-empty">
      <VxStateView
        icon="music"
        :icon-size="150"
        title="还没有在播的歌"
        desc="回云音乐挑一首开始听"
        primary-label="去挑歌"
        @primary="router.replace('/music')"
      />
    </div>

    <div v-else class="vx-player-stage">
      <!-- 大封面 / 完整滚动歌词切换 -->
      <div v-if="!fullLyrics" class="vx-cover-wrap vx-tap" @click="player.lyrics.length && (fullLyrics = true)">
        <img
          v-if="player.currentTrack.cover"
          :src="imageVariant(player.currentTrack.cover)"
          alt=""
          class="vx-player-cover"
          referrerpolicy="no-referrer"
        />
        <div v-else class="vx-player-cover vx-cover-ph">
          <VxGlassIcon name="music" :size="96" />
        </div>
      </div>

      <div v-else ref="fullLrcRef" class="vx-full-lyrics" @click="fullLyrics = false">
        <div
          v-for="(line, idx) in player.lyrics"
          :key="idx"
          :ref="(el) => setLineRef(idx, el)"
          class="vx-full-lrc-line"
          :class="{ 'is-active': idx === player.activeLyricIndex }"
          @click.stop="player.seek(line.time)"
        >
          <p class="vx-full-lrc-main">{{ line.text }}</p>
          <p v-if="line.translation" class="vx-full-lrc-trans">{{ line.translation }}</p>
        </div>
      </div>

      <!-- 歌名 + 歌手 + 收藏 -->
      <div class="vx-track-head">
        <div class="vx-track-meta">
          <h1 class="vx-player-title">{{ player.currentTrack.title }}</h1>
          <p class="vx-callout vx-player-sub">
            {{ player.currentTrack.artist || '云音乐' }}<template v-if="player.currentTrack.albumName"> · {{ player.currentTrack.albumName }}</template>
          </p>
        </div>
        <button
          type="button"
          class="vx-star-btn vx-tap"
          :class="{ 'is-liked': player.isCurrentLiked }"
          :aria-label="player.isCurrentLiked ? '取消喜欢' : '喜欢这首歌'"
          @click="player.toggleLike()"
        >
          <VxGlassIcon name="star" :size="36" />
        </button>
      </div>

      <!-- 3 行实时歌词预览 -->
      <div v-if="!fullLyrics" class="vx-lrc-preview" @click="player.lyrics.length && (fullLyrics = true)">
        <template v-if="player.lyrics.length">
          <p class="vx-lrc-line vx-lrc-dim">{{ prevLyric }}</p>
          <p class="vx-lrc-line vx-lrc-cur">{{ currentLyric }}</p>
          <p class="vx-lrc-line vx-lrc-dim">{{ nextLyric }}</p>
        </template>
        <p v-else class="vx-lrc-line vx-lrc-dim">
          {{ player.error || (player.loading ? '正在加载音频…' : (player.instrumental ? '纯音乐，请欣赏' : '暂无滚动歌词')) }}
        </p>
      </div>

      <!-- 可拖动 + 键盘可访问的进度条 -->
      <div class="vx-progress-wrap">
        <div
          ref="barRef"
          class="vx-progress-hit"
          role="slider"
          tabindex="0"
          aria-label="播放进度"
          :aria-valuemin="0"
          :aria-valuemax="Math.round(player.duration || 0)"
          :aria-valuenow="Math.round(displayTime)"
          :aria-valuetext="`${formatTime(displayTime)}，共 ${formatTime(player.duration)}`"
          @pointerdown="onScrubStart"
          @pointermove="onScrubMove"
          @pointerup="onScrubEnd"
          @pointercancel="onScrubEnd"
          @keydown="onScrubKey"
        >
          <div class="vx-progress-track">
            <div class="vx-progress-fill" :style="{ width: `${progressPct}%` }">
              <span class="vx-progress-thumb" aria-hidden="true"></span>
            </div>
          </div>
        </div>
        <div class="vx-progress-times">
          <span class="vx-caption">{{ formatTime(displayTime) }}</span>
          <span class="vx-caption">{{ formatTime(player.duration) }}</span>
        </div>
      </div>

      <!-- 5 钮播放控制栏 -->
      <div class="vx-controls">
        <button type="button" class="vx-ctrl-btn vx-tap" :title="repeatTitle" :aria-label="repeatTitle" @click="player.cycleRepeat()">
          <VxIcon name="repeat" :size="22" :style="{ color: player.repeatMode === 'list' ? 'var(--ink)' : 'var(--on)' }" />
        </button>
        <button type="button" class="vx-ctrl-btn vx-tap" aria-label="上一首" @click="player.prev()">
          <VxIcon name="skip-back" :size="26" />
        </button>
        <button type="button" class="vx-play-hero vx-tap" :aria-label="player.playing ? '暂停' : '播放'" @click="player.togglePlay()">
          <VxIcon :name="player.playing ? 'pause' : 'play'" :size="28" />
        </button>
        <button type="button" class="vx-ctrl-btn vx-tap" aria-label="下一首" @click="player.next()">
          <VxIcon name="skip-forward" :size="26" />
        </button>
        <button type="button" class="vx-ctrl-btn vx-tap" aria-label="播放队列" @click="queueOpen = true">
          <VxIcon name="list-music" :size="22" />
        </button>
      </div>

      <!-- 音质与音量工具条（K2） -->
      <div class="vx-tools-bar">
        <button type="button" class="vx-tool-pill vx-tap" @click="toolsOpen = true">
          <span>音质 · {{ QUALITY_LABELS[player.quality] || '标准' }}</span>
        </button>
        <button type="button" class="vx-tool-pill vx-tap" @click="toolsOpen = true">
          <VxIcon name="volume" :size="16" />
          <span>{{ Math.round(player.volume * 100) }}%</span>
        </button>
      </div>
    </div>

    <!-- 播放队列抽屉 -->
    <VxTrackActions :track="actionTrack" @close="actionTrack = null" />
    <VxSheet fullscreen :open="queueOpen" :title="`播放列表（${player.queue.length}）`" @close="queueOpen = false">
      <div class="vx-queue-list">
        <button
          v-for="(item, idx) in player.queue"
          :key="`${item.id}-${idx}`"
          type="button"
          class="vx-queue-row vx-tap"
          :class="{ 'is-active': idx === player.currentIndex }"
          @click="player.playTrack(item, player.queue); queueOpen = false"
        >
          <span class="vx-row-title vx-ellipsis">{{ item.title }}</span>
          <span class="vx-caption vx-ellipsis">{{ item.artist || '' }}</span>
        </button>
      </div>
    </VxSheet>

    <!-- 音质（四档）与音量设置抽屉 -->
    <VxSheet :open="toolsOpen" title="音质与音量" @close="toolsOpen = false">
      <div class="vx-tools-sheet">
        <div class="vx-vol-row">
          <span class="vx-row-title">音量</span>
          <input
            type="range"
            min="0"
            max="1"
            step="0.05"
            aria-label="音量"
            :value="player.volume"
            class="vx-vol-slider"
            @input="player.setVolume($event.target.value)"
          />
          <span class="vx-caption" style="width: 38px; text-align: right;">{{ Math.round(player.volume * 100) }}%</span>
        </div>

        <h3 class="vx-caption" style="margin: 12px 0 8px;">音质选择</h3>
        <div class="vx-quality-grid" role="radiogroup" aria-label="音质">
          <button
            v-for="lvl in QUALITY_LEVELS"
            :key="lvl"
            type="button"
            role="radio"
            class="vx-quality-btn vx-tap"
            :aria-checked="player.quality === lvl"
            :class="{ 'is-active': player.quality === lvl }"
            :disabled="isQualityDisabled(lvl)"
            @click="player.setQuality(lvl)"
          >
            {{ QUALITY_LABELS[lvl] }}
          </button>
        </div>
      </div>
    </VxSheet>
  </div>
</template>

<script setup>
import { computed, nextTick, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { imageVariant } from '@/utils/imageVariant'
import VxTrackActions from '../components/VxTrackActions.vue'
import { QUALITY_LABELS, QUALITY_LEVELS, useVeqnixPlayerStore } from '../store/veqnixPlayer'
const actionTrack = ref(null)
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxStateView from '../components/VxStateView.vue'
import VxSheet from '../components/VxSheet.vue'
import { useBackLayer } from '../composables/useBackLayer'

const router = useRouter()
const player = useVeqnixPlayerStore()

const fullLyrics = ref(false)
const queueOpen = ref(false)
const toolsOpen = ref(false)
const barRef = ref(null)
const fullLrcRef = ref(null)
const lineEls = new Map()

useBackLayer(fullLyrics, () => { fullLyrics.value = false })

const scrubbing = ref(false)
const scrubTime = ref(0)

const displayTime = computed(() => (scrubbing.value ? scrubTime.value : player.currentTime))

const progressPct = computed(() => {
  if (!player.duration) return 0
  return Math.max(0, Math.min(100, (displayTime.value / player.duration) * 100))
})

const prevLyric = computed(() => {
  const i = player.activeLyricIndex
  return i > 0 ? player.lyrics[i - 1]?.text || '' : ''
})
const currentLyric = computed(() => {
  const i = player.activeLyricIndex
  return i >= 0 ? player.lyrics[i]?.text || '' : (player.lyrics[0]?.text || '')
})
const nextLyric = computed(() => {
  const i = player.activeLyricIndex
  return player.lyrics[i + 1]?.text || ''
})

const repeatTitle = computed(() => {
  if (player.repeatMode === 'single') return '单曲循环'
  if (player.repeatMode === 'shuffle') return '随机播放'
  return '列表循环'
})

function setLineRef(idx, el) {
  if (el) lineEls.set(idx, el)
  else lineEls.delete(idx)
}

function scrollActiveLyric() {
  if (!fullLyrics.value) return
  const el = lineEls.get(player.activeLyricIndex)
  if (!el) return
  const reduced = window.matchMedia?.('(prefers-reduced-motion: reduce)')?.matches
  el.scrollIntoView({ behavior: reduced ? 'auto' : 'smooth', block: 'center' })
}

watch(() => player.activeLyricIndex, () => nextTick(scrollActiveLyric))
watch(fullLyrics, (open) => { if (open) nextTick(scrollActiveLyric) })

onMounted(() => {
  if (player.currentTrack?.id && !player.lyrics.length) {
    player.fetchLyricsFor(player.currentTrack.id)
  }
})

function formatTime(sec) {
  const s = Math.max(0, Math.floor(sec || 0))
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`
}

function calcTimeFromEvent(e) {
  if (!barRef.value || !player.duration) return 0
  const rect = barRef.value.getBoundingClientRect()
  const ratio = Math.max(0, Math.min(1, (e.clientX - rect.left) / Math.max(1, rect.width)))
  return ratio * player.duration
}

function onScrubStart(e) {
  if (!player.duration) return
  scrubbing.value = true
  scrubTime.value = calcTimeFromEvent(e)
  barRef.value?.setPointerCapture?.(e.pointerId)
}

function onScrubMove(e) {
  if (!scrubbing.value) return
  scrubTime.value = calcTimeFromEvent(e)
}

function onScrubEnd(e) {
  if (!scrubbing.value) return
  const target = calcTimeFromEvent(e)
  scrubbing.value = false
  player.seek(target)
}

function onScrubKey(e) {
  if (!player.duration) return
  if (e.key === 'ArrowRight') { e.preventDefault(); player.seek(player.currentTime + 1) }
  else if (e.key === 'ArrowLeft') { e.preventDefault(); player.seek(player.currentTime - 1) }
  else if (e.key === 'Home') { e.preventDefault(); player.seek(0) }
  else if (e.key === 'End') { e.preventDefault(); player.seek(player.duration) }
}

function isQualityDisabled(lvl) {
  return QUALITY_LEVELS.indexOf(lvl) > QUALITY_LEVELS.indexOf(player.qualityCap)
}

function shareTrack() { actionTrack.value = player.currentTrack }
</script>

<style scoped>
.vx-player-page {
  height: 100%;
  overflow-y:auto;
  overscroll-behavior:contain;
  display: flex;
  flex-direction: column;
  padding: calc(var(--vx-safe-top) + 64px) 24px calc(var(--vx-safe-bottom) + 20px);
}

.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-player-page .vx-playback-error { flex: 1 0 auto; gap: 16px }
.vx-error-actions { padding: 16px; overflow-wrap: anywhere }
.vx-error-actions p { color: var(--sub); margin: 8px 0 14px }
.vx-error-actions > div { display: flex; gap: 10px }
.vx-error-actions button { flex: 1; min-height: 46px }
.vx-failed-controls { display: flex; align-items: center; justify-content: space-evenly }
.vx-player-empty {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
}

@media(max-height:620px) { .vx-player-page .vx-player-stage{flex:none;min-height:440px;gap:10px} }
.vx-player-stage {
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  max-width: 420px;
  width: 100%;
  margin: 0 auto;
  min-height: 0;
}

.vx-cover-wrap {
  display: flex;
  justify-content: center;
  margin-top: 4px;
}

.vx-player-cover {
  width: min(296px, 72vw, max(120px, 36dvh));
  aspect-ratio: 1;
  border-radius: 28px;
  object-fit: cover;
  box-shadow: 0 22px 46px rgba(10, 20, 40, 0.18);
  background: var(--card);
}

.vx-cover-ph {
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(145deg, var(--own), var(--btn));
}

.vx-full-lyrics {
  flex: 1;
  min-height: 200px;
  max-height: 44dvh;
  overflow-y: auto;
  padding: 20px 6px;
  display: flex;
  flex-direction: column;
  gap: 14px;
  scrollbar-width: none;
}
.vx-full-lyrics::-webkit-scrollbar { display: none; }

.vx-full-lrc-line {
  text-align: center;
  cursor: pointer;
  color: var(--sub);
  transition: color .2s ease, transform .2s ease;
}

.vx-full-lrc-line.is-active {
  color: var(--ink);
  font-weight: 700;
  transform: scale(1.03);
}

.vx-full-lrc-main { margin: 0; font-size: 16px; line-height: 24px; }
.vx-full-lrc-trans { margin: 2px 0 0; font-size: 13px; color: var(--sub); }

.vx-track-head {
  display: flex;
  align-items: center;
  gap: 12px;
  margin-top: 10px;
}

.vx-track-meta { flex: 1; min-width: 0; }
.vx-player-title {
  margin: 0;
  font-size: 22px;
  line-height: 28px;
  font-weight: 700;
  color: var(--ink);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.vx-player-sub {
  margin: 2px 0 0;
  color: var(--sub);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-star-btn {
  width: 44px;
  height: 44px;
  display: flex;
  align-items: center;
  justify-content: center;
  opacity: .75;
}
.vx-star-btn.is-liked { opacity: 1; }

.vx-lrc-preview {
  min-height: 76px;
  display: flex;
  flex-direction: column;
  justify-content: center;
  gap: 4px;
  text-align: center;
  cursor: pointer;
}

.vx-lrc-line {
  margin: 0;
  font-size: 14px;
  line-height: 20px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
.vx-lrc-dim { color: var(--sub); opacity: .75; }
.vx-lrc-cur { color: var(--ink); font-size: 15px; font-weight: 700; }

.vx-progress-wrap {
  margin-top: 4px;
}

.vx-progress-hit {
  min-height: 44px;
  display: flex;
  align-items: center;
  cursor: pointer;
  touch-action: none;
}

.vx-progress-track {
  position: relative;
  width: 100%;
  height: 6px;
  border-radius: 3px;
  background: var(--fill);
}

.vx-progress-fill {
  position: relative;
  height: 100%;
  border-radius: 3px;
  background: var(--seed);
}

.vx-progress-thumb {
  position: absolute;
  right: -7px;
  top: 50%;
  transform: translateY(-50%);
  width: 14px;
  height: 14px;
  border-radius: 50%;
  background: var(--solid);
  box-shadow: 0 2px 6px rgba(0, 0, 0, .25);
}

.vx-progress-times {
  display: flex;
  justify-content: space-between;
  margin-top: -6px;
  font-variant-numeric: tabular-nums;
}

.vx-controls {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 8px;
}

.vx-ctrl-btn {
  width: 46px;
  height: 46px;
  border-radius: 23px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--ink);
}

.vx-play-hero {
  width: 68px;
  height: 68px;
  border-radius: 34px;
  background: var(--solid);
  color: var(--solidT);
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: var(--vx-sh-float);
}

.vx-tools-bar {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 10px;
  margin-top: 8px;
}

.vx-tool-pill {
  min-height: 44px;
  padding: 0 14px;
  border-radius: 22px;
  background: var(--fill);
  color: var(--ink);
  font-size: 13px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.vx-queue-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.vx-queue-row {
  width: 100%;
  min-height: 50px;
  padding: 8px 12px;
  border-radius: 14px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  text-align: left;
}

.vx-queue-row.is-active {
  background: var(--own);
  color: var(--on);
}

.vx-tools-sheet {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.vx-vol-row {
  display: flex;
  align-items: center;
  gap: 12px;
  min-height: 44px;
}

.vx-vol-slider {
  flex: 1;
  accent-color: var(--seed);
}

.vx-quality-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 8px;
}

.vx-quality-btn {
  min-height: 44px;
  border-radius: 16px;
  background: var(--fill);
  color: var(--ink);
  font-size: 14px;
  font-weight: 600;
}

.vx-quality-btn.is-active {
  background: var(--own);
  color: var(--on);
}

.vx-quality-btn:disabled {
  opacity: .4;
}
</style>
