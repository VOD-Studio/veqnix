<template>
  <div class="music-preview">
    <el-table :data="tracks" size="small" max-height="calc(100vh - 220px)" empty-text="暂无曲目">
      <el-table-column type="index" width="50" align="center" />
      <el-table-column label="歌曲" min-width="200">
        <template #default="{ row }">
          <div class="music-preview__title">
            {{ row.title }}
            <el-tag v-if="row.access === 'vip'" size="small" type="danger" effect="plain">会员</el-tag>
            <el-tag v-else-if="row.access === 'paid'" size="small" type="warning" effect="plain">付费</el-tag>
          </div>
          <div class="music-preview__sub">{{ artistNames(row) }}{{ row.album?.name ? ' · ' + row.album.name : '' }}</div>
        </template>
      </el-table-column>
      <el-table-column label="时长" width="70" align="center">
        <template #default="{ row }">{{ formatDuration(row.durationMs) }}</template>
      </el-table-column>
      <el-table-column label="编号" prop="id" width="110" />
      <el-table-column label="试听" width="70" align="center">
        <template #default="{ row }">
          <el-button link :type="playingId === row.id ? 'danger' : 'primary'" :disabled="!row.playable"
                     :icon="playingId === row.id ? 'VideoPause' : 'VideoPlay'" @click="toggle(row)" />
        </template>
      </el-table-column>
    </el-table>
    <audio ref="audioRef" class="music-preview__audio" preload="none" @ended="playingId = null" @pause="onPause"
           @error="onError" />
  </div>
</template>

<script setup>
import feedback from '@/utils/feedback'

defineProps({ tracks: { type: Array, default: () => [] } })

const audioRef = ref(null)
const playingId = ref(null)

// stream 是后端签名的相对路径（/api/music/stream/…），经管理端 API 前缀反代到单体
function streamUrl(track) {
  return (import.meta.env.VITE_APP_BASE_API || '') + track.stream
}

function toggle(track) {
  const audio = audioRef.value
  if (playingId.value === track.id) {
    audio.pause()
    return
  }
  audio.src = streamUrl(track)
  playingId.value = track.id
  audio.play().catch(() => {
    playingId.value = null
  })
}

function onPause() {
  if (audioRef.value?.ended === false) playingId.value = null
}

function onError() {
  if (playingId.value) feedback.warning('这首歌暂时无法试听（权益或版权限制）')
  playingId.value = null
}

function artistNames(track) {
  return (track.artists || []).map((artist) => artist.name).join(' / ')
}

function formatDuration(ms) {
  const total = Math.floor((ms || 0) / 1000)
  return `${Math.floor(total / 60)}:${String(total % 60).padStart(2, '0')}`
}

onBeforeUnmount(() => audioRef.value?.pause())
</script>

<style scoped>
.music-preview__title { display:flex;align-items:center;gap:6px;font-weight:600; }
.music-preview__sub { color:var(--el-text-color-secondary);font-size:12px; }
.music-preview__audio { display:none; }
</style>
