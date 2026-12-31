<template>
  <div class="chat-video" @click.stop>
    <VideoCover :src="src" :eager="requested || autoplay || standby" @info="onInfo" />
    <video v-if="!standby" v-show="started" :class="{ preparing: buffering && !seconds }" ref="video" :aria-label="label" :controls="started && !buffering" playsinline preload="none"
           :controlslist="contained ? 'nodownload nofullscreen noremoteplayback' : undefined"
           :disablePictureInPicture="contained" @loadedmetadata="onMetadata" @waiting="onWaiting"
           @ended="stop" @error="onError" @play="onPlay" />
    <button v-if="!started && !requested" type="button" class="chat-video__start" :disabled="disabled"
            :aria-label="'播放' + label" @click="openPreview ? openPreview() : play()">
      <span class="chat-video__play"><AppIcon name="play" :size="20" /></span>
      <span v-if="time" class="chat-video__time">{{ time }}</span>
      <span v-if="info?.processing" class="chat-video__note">流畅版生成中 · 原画播放</span>
    </button>
    <button v-if="requested || buffering" type="button" class="chat-video__loading" @click="stop">
      {{ requested ? '正在准备视频' : '正在缓冲' }} · 取消
    </button>
    <button v-if="started && info?.smooth && !failedSmooth" class="chat-video__quality" type="button"
            :aria-label="smooth ? '切换到原画' : '切换到流畅'" @click="switchQuality">
      {{ smooth ? '流畅' : '原画' }} ⇄
    </button>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onDeactivated, ref, watch } from 'vue'
import AppIcon from './AppIcon.vue'
import VideoCover from './VideoCover.vue'
import { bufferReady, claimPlayback, releasePlayback } from './videoPlayback'

const props = defineProps({
  src: { type: String, required: true },
  label: { type: String, default: '视频' },
  duration: Number,
  contained: Boolean,
  disabled: Boolean,
  openPreview: Function,
  standby: Boolean,
  autoplay: Boolean
})
const emit = defineEmits(['error'])
const video = ref(null)
const info = ref(null)
const started = ref(false)
const requested = ref(false)
const buffering = ref(false)
const smooth = ref(false)
const failedSmooth = ref(false)
const seconds = ref(0)
const time = computed(() => {
  const value = Math.ceil(props.duration || info.value?.duration || seconds.value)
  return Number.isFinite(value) && value > 0 ? Math.floor(value / 60) + ':' + String(value % 60).padStart(2, '0') : ''
})
let timer, stalls = 0, resumeTime = 0, autoPending = false

function onInfo(value) {
  info.value = value
  if (requested.value || autoPending) play()
}

function play() {
  if (props.disabled || !props.src) return
  autoPending = false
  claimPlayback(stop)
  if (!info.value) {
    requested.value = true
    return
  }
  requested.value = false
  openSource(Boolean(info.value.smooth && !failedSmooth.value), 0)
}

function openSource(useSmooth, position) {
  const player = video.value
  clearInterval(timer)
  started.value = true
  smooth.value = useSmooth
  resumeTime = position
  stalls = 0
  player.preload = 'auto'
  player.src = useSmooth ? info.value.smooth : props.src
  // 在用户手势内授权播放。Android 若拒绝延迟播放，保留原生播放按钮。
  player.play().catch(() => {})
  startBuffer()
}

function onMetadata() {
  const player = video.value
  seconds.value = player.duration
  if (resumeTime > 0) player.currentTime = Math.min(resumeTime, player.duration || resumeTime)
  resumeTime = 0
}

function onPlay() {
  if (!started.value) return
  claimPlayback(stop)
}

function onWaiting() {
  const player = video.value
  if (!started.value || buffering.value || player.paused || player.ended) return
  if (!player.seeking) stalls++
  startBuffer()
}

function startBuffer() {
  const player = video.value
  buffering.value = true
  player.pause()
  const since = performance.now()
  clearInterval(timer)
  timer = setInterval(() => {
    const elapsed = performance.now() - since
    if (elapsed < 12000 && !bufferReady(player, stalls, elapsed)) return
    clearInterval(timer)
    buffering.value = false
    player.play().catch(() => {}) // 自动播放受限时可由用户直接操作原生控件
  }, 150)
}

function switchQuality() {
  openSource(!smooth.value, video.value.currentTime || resumeTime)
}

function onError() {
  if (!started.value || !video.value?.error) return
  if (smooth.value) {
    failedSmooth.value = true
    openSource(false, video.value.currentTime || resumeTime)
  } else {
    stop()
    emit('error')
  }
}

function stop() {
  clearInterval(timer)
  releasePlayback(stop)
  autoPending = requested.value = buffering.value = started.value = false
  const player = video.value
  if (player?.hasAttribute('src')) {
    player.pause()
    player.removeAttribute('src')
    player.load()
  }
}

watch(() => props.src, () => {
  stop()
  info.value = null
  seconds.value = 0
  failedSmooth.value = false
  autoPending = props.autoplay
}, { immediate: true })
watch(() => props.standby, standby => {
  if (standby) stop()
  else {
    autoPending = true
    nextTick(() => { if (props.autoplay && autoPending && info.value && video.value) play() })
  }
}, { flush: 'sync' })
onBeforeUnmount(stop)
onDeactivated(stop)
</script>

<style scoped>
.chat-video { position:relative; width:100%; aspect-ratio:var(--chat-media-ratio,16 / 9); border-radius:12px; overflow:hidden; background:#15151a; }
.chat-video video,.chat-video .video-cover { position:absolute; inset:0; width:100%; height:100%; object-fit:contain; }
.chat-video video { background:#000; }
.chat-video video.preparing { opacity:0 }
.chat-video button { position:absolute; border:0; color:white; cursor:pointer; font:500 12px/1.4 system-ui,sans-serif; }
.chat-video__start { inset:0; display:grid; place-items:center; background:linear-gradient(transparent 65%,rgb(0 0 0 / 46%)); }
.chat-video__play { display:grid; place-items:center; width:44px; height:44px; border-radius:50%; background:rgb(0 0 0 / 48%); border:1.5px solid rgb(255 255 255 / 90%); }
.chat-video__play svg { fill:currentColor; margin-left:3px; }
.chat-video__start:is(:hover,:focus-visible) .chat-video__play { background:rgb(0 0 0 / 68%); }
.chat-video__start:disabled { visibility:hidden; }
.chat-video__time { position:absolute; bottom:8px; right:10px; font-variant-numeric:tabular-nums; text-shadow:0 1px 3px #000; }
.chat-video__quality,.chat-video__note,.chat-video__loading { padding:6px 10px; background:#101218ce; border-radius:14px; }
.chat-video__quality,.chat-video__note { position:absolute; top:8px; left:8px; }
.chat-video__quality { top:var(--video-quality-top,8px); }
.chat-video__loading { left:50%; top:50%; transform:translate(-50%,-50%); white-space:nowrap; }
</style>
