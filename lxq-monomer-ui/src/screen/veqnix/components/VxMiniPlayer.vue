<template>
  <!-- 跨页悬浮迷你播放条（独立组件隔离 4Hz currentTime 更新，不引发业务页重渲染） -->
  <div
    v-if="visible"
    class="vx-mini-dock site-music-dock"
    :class="{ 'above-tabbar': aboveTabBar }"
    role="region"
    aria-label="迷你播放器"
  >
    <VxGlass
      kind="thick"
      :radius="28"
      class="vx-mini-bar vx-tap"
      @click="openTarget"
    >
      <template v-if="player.currentTrack">
        <img
          v-if="player.currentTrack.cover"
          :src="imageVariant(player.currentTrack.cover, 's')"
          alt=""
          class="vx-mini-cov"
          referrerpolicy="no-referrer"
        />
        <div v-else class="vx-mini-cov vx-mini-ph"><VxGlassIcon name="music" :size="22" /></div>

        <div class="vx-mini-copy">
          <strong class="vx-row-title vx-ellipsis">{{ player.currentTrack.title }}</strong>
          <span class="vx-caption vx-ellipsis">
            {{ player.currentTrack.artist || '云音乐' }}<template v-if="player.currentTime > 0"> · {{ formatTime(player.currentTime) }}</template>
          </span>
        </div>

        <button
          type="button"
          class="vx-mini-act vx-tap"
          :aria-label="player.playing ? '暂停' : '播放'"
          @click.stop="player.togglePlay()"
        >
          <VxIcon :name="player.playing ? 'pause' : 'play'" :size="18" />
        </button>
        <button
          type="button"
          class="vx-mini-act is-subtle vx-tap"
          aria-label="下一首"
          @click.stop="player.next()"
        >
          <VxIcon name="skip-forward" :size="18" />
        </button>
      </template>

      <template v-else>
        <div class="vx-mini-cov vx-mini-ph"><VxGlassIcon name="music" :size="22" /></div>
        <div class="vx-mini-copy">
          <strong class="vx-row-title vx-ellipsis">云音乐</strong>
          <span class="vx-caption vx-ellipsis">去挑一首正在听的歌</span>
        </div>
        <span class="vx-mini-act is-subtle" aria-hidden="true">
          <VxIcon name="chevron-right" :size="18" />
        </span>
      </template>
    </VxGlass>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { useRouter } from 'vue-router'
import { imageVariant } from '@/utils/imageVariant'
import { useVeqnixPlayerStore } from '../store/veqnixPlayer'
import VxGlass from './VxGlass.vue'
import VxGlassIcon from './VxGlassIcon.vue'
import VxIcon from './VxIcon.vue'

const props = defineProps({
  suppressed: { type: Boolean, default: false },
  aboveTabBar: { type: Boolean, default: false }
})

const router = useRouter()
const player = useVeqnixPlayerStore()

const visible = computed(() => !props.suppressed && Boolean(player.currentTrack || player.publicEnabled))

function formatTime(sec) {
  const s = Math.max(0, Math.floor(sec || 0))
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`
}

function openTarget() {
  if (player.currentTrack) router.push({ path: '/music', query: { player: '1' } })
  else router.push('/music')
}
</script>

<style scoped>
.vx-mini-dock {
  position: fixed;
  left: 50%;
  bottom: calc(16px + var(--vx-safe-bottom));
  transform: translateX(-50%);
  z-index: 36;
  width: min(360px, calc(100vw - 24px));
  pointer-events: none;
}

.vx-mini-dock.above-tabbar {
  bottom: calc(92px + var(--vx-safe-bottom));
}

.vx-mini-bar {
  width: 100%;
  min-height: 58px;
  padding: 6px 8px 6px 10px;
  display: flex;
  align-items: center;
  gap: 10px;
  pointer-events: auto;
  cursor: pointer;
}

.vx-mini-cov {
  width: 42px;
  height: 42px;
  border-radius: 14px;
  object-fit: cover;
  flex: none;
}

.vx-mini-ph {
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--own);
}

.vx-mini-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 1px;
}

.vx-mini-act {
  width: 44px;
  height: 44px;
  border-radius: 22px;
  background: var(--solid);
  color: var(--solidT);
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
}

.vx-mini-act.is-subtle {
  background: transparent;
  color: var(--ink);
}
</style>
