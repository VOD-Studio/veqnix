<template>
  <div class="vx-player-page">
    <VxTopBar mode="detail" title="正在播放">
      <template #actions>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="分享歌曲" @click="shareTrack">
          <VxIcon name="share" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <div v-if="!player.currentTrack" class="vx-player-empty">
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
      <!-- 大封面 / 完整歌词切换 -->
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
        <p
          v-for="(line, idx) in player.lyrics"
          :key="idx"
          class="vx-full-lrc-line"
          :class="{ 'is-active': idx === player.activeLyricIndex }"
          @click.stop="player.seek(line.time)"
        >
          {{ line.text }}
        </p>
      </div>

      <!-- 歌名 + 歌手 + 收藏星标 -->
      <div class="vx-track-head">
        <div class="vx-track-meta">
          <h1 class="vx-player-title">{{ player.currentTrack.name }}</h1>
          <p class="vx-callout vx-player-sub">
            {{ player.currentTrack.artist || '云音乐' }}<template v-if="player.currentTrack.album"> · {{ player.currentTrack.album }}</template>
          </p>
        </div>
        <button
          type="button"
          class="vx-star-btn vx-tap"
          :class="{ 'is-liked': player.isCurrentLiked }"
          aria-label="喜欢这首歌"
          @click="player.toggleLike()"
        >
          <VxGlassIcon name="star" :size="36" />
        </button>
      </div>

      <!-- 3 行实时歌词（AppPlayer 1:1 复刻） -->
      <div v-if="!fullLyrics" class="vx-lrc-preview" @click="player.lyrics.length && (fullLyrics = true)">
        <template v-if="player.lyrics.length">
          <p class="vx-lrc-line vx-lrc-dim">{{ prevLyric }}</p>
          <p class="vx-lrc-line vx-lrc-cur">{{ currentLyric }}</p>
          <p class="vx-lrc-line vx-lrc-dim">{{ nextLyric }}</p>
        </template>
        <p v-else class="vx-lrc-line vx-lrc-dim">{{ player.error || (player.loading ? '正在加载音频…' : '暂无滚动歌词') }}</p>
      </div>

      <!-- 进度条 + 时间 -->
      <div class="vx-progress-wrap">
        <div ref="barRef" class="vx-progress-track" @click="onSeekClick">
          <div class="vx-progress-fill" :style="{ width: `${progressPct}%` }"></div>
        </div>
        <div class="vx-progress-times">
          <span class="vx-caption">{{ formatTime(player.currentTime) }}</span>
          <span class="vx-caption">{{ formatTime(player.duration) }}</span>
        </div>
      </div>

      <!-- 5 钮播放控制栏 -->
      <div class="vx-controls">
        <button type="button" class="vx-ctrl-btn vx-tap" :title="repeatTitle" @click="player.cycleRepeat()">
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
    </div>

    <!-- 播放队列抽屉 -->
    <VxSheet :open="queueOpen" :title="`播放列表（${player.queue.length}）`" @close="queueOpen = false">
      <div class="vx-queue-list">
        <button
          v-for="(item, idx) in player.queue"
          :key="`${item.id}-${idx}`"
          type="button"
          class="vx-queue-row vx-tap"
          :class="{ 'is-active': idx === player.currentIndex }"
          @click="player.playTrack(item, player.queue); queueOpen = false"
        >
          <span class="vx-row-title vx-ellipsis">{{ item.name }}</span>
          <span class="vx-caption vx-ellipsis">{{ item.artist || '' }}</span>
        </button>
      </div>
    </VxSheet>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { useRouter } from 'vue-router'
import { imageVariant } from '@/utils/imageVariant'
import { useVeqnixPlayerStore } from '../store/veqnixPlayer'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxStateView from '../components/VxStateView.vue'
import VxSheet from '../components/VxSheet.vue'

const router = useRouter()
const player = useVeqnixPlayerStore()

const fullLyrics = ref(false)
const queueOpen = ref(false)
const barRef = ref(null)

const progressPct = computed(() => {
  if (!player.duration) return 0
  return Math.max(0, Math.min(100, (player.currentTime / player.duration) * 100))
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

function formatTime(sec) {
  const s = Math.max(0, Math.floor(sec || 0))
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`
}

function onSeekClick(e) {
  if (!barRef.value || !player.duration) return
  const rect = barRef.value.getBoundingClientRect()
  const ratio = Math.max(0, Math.min(1, (e.clientX - rect.left) / rect.width))
  player.seek(ratio * player.duration)
}

async function shareTrack() {
  const t = player.currentTrack
  if (!t) return
  const text = `${t.name}${t.artist ? ` - ${t.artist}` : ''}`
  try {
    await navigator.clipboard.writeText(text)
    feedback.success('已复制歌名，可去聊天里分享')
  } catch {
    feedback.info(text)
  }
}
</script>

<style scoped>
.vx-player-page {
  height: 100%;
  display: flex;
  flex-direction: column;
  padding: calc(var(--vx-safe-top) + 64px) 24px calc(var(--vx-safe-bottom) + 28px);
}

.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-player-empty {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-player-stage {
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  max-width: 420px;
  width: 100%;
  margin: 0 auto;
}

.vx-cover-wrap {
  display: flex;
  justify-content: center;
  margin-top: 8px;
}

.vx-player-cover {
  width: min(312px, 76vw);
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
  max-height: 320px;
  overflow-y: auto;
  padding: 12px 0;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.vx-full-lrc-line {
  margin: 0;
  font-size: 16px;
  line-height: 24px;
  color: var(--sub);
  transition: color 0.2s ease, font-size 0.2s ease;
}

.vx-full-lrc-line.is-active {
  font-size: 20px;
  line-height: 28px;
  font-weight: 700;
  color: var(--ink);
}

.vx-track-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-top: 18px;
}

.vx-track-meta {
  min-width: 0;
  flex: 1;
}

.vx-player-title {
  margin: 0 0 4px;
  font-size: 24px;
  line-height: 30px;
  font-weight: 700;
  color: var(--ink);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-player-sub {
  margin: 0;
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
  opacity: 0.45;
  transition: opacity 0.2s ease, transform 0.2s ease;
}

.vx-star-btn.is-liked {
  opacity: 1;
  transform: scale(1.06);
}

.vx-lrc-preview {
  display: flex;
  flex-direction: column;
  gap: 8px;
  margin: 14px 0;
  min-height: 92px;
  justify-content: center;
}

.vx-lrc-line {
  margin: 0;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-lrc-dim {
  font-size: 15px;
  line-height: 22px;
  color: var(--sub);
}

.vx-lrc-cur {
  font-size: 20px;
  line-height: 28px;
  font-weight: 700;
  color: var(--ink);
}

.vx-progress-wrap {
  margin-top: 8px;
}

.vx-progress-track {
  height: 5px;
  border-radius: 3px;
  background: var(--fill);
  overflow: hidden;
  cursor: pointer;
}

.vx-progress-fill {
  height: 100%;
  border-radius: 3px;
  background: var(--brand);
  transition: width 0.15s linear;
}

.vx-progress-times {
  display: flex;
  justify-content: space-between;
  margin-top: 8px;
  font-variant-numeric: tabular-nums;
}

.vx-controls {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin-top: 14px;
}

.vx-ctrl-btn {
  width: 46px;
  height: 46px;
  border-radius: 50%;
  color: var(--ink);
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-play-hero {
  width: 68px;
  height: 68px;
  border-radius: 50%;
  background: var(--brand);
  color: var(--onbrand);
  box-shadow: 0 14px 30px color-mix(in srgb, var(--brand) 36%, transparent);
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-queue-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.vx-queue-row {
  padding: 10px 12px;
  border-radius: 16px;
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  text-align: left;
}

.vx-queue-row.is-active {
  background: var(--btn);
}

.vx-queue-row.is-active .vx-row-title {
  color: var(--on);
}

.vx-ellipsis {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
</style>
