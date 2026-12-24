<template>
  <div class="chat-video">
    <video ref="video" :src="src" :aria-label="label" :controls="started" playsinline preload="metadata"
           :controlslist="contained ? 'nofullscreen noremoteplayback' : undefined"
           :disablePictureInPicture="contained" @loadedmetadata="showCover" @ended="showCover"
           @error="emit('error')"></video>
    <button v-if="!started" type="button" :disabled="disabled" :aria-label="`播放${label}`" @click="play">
      <span class="chat-video__play"><AppIcon name="play" :size="20" /></span>
      <span v-if="time" class="chat-video__time">{{ time }}</span>
    </button>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'

const props = defineProps({
  src: { type: String, required: true },
  label: { type: String, default: '视频' },
  duration: Number,
  contained: Boolean,
  disabled: Boolean
})
const emit = defineEmits(['error'])
const video = ref(null)
const started = ref(false)
const seconds = ref(0)
const time = computed(() => {
  const value = Math.ceil(props.duration || seconds.value)
  return Number.isFinite(value) && value > 0 ? `${Math.floor(value / 60)}:${String(value % 60).padStart(2, '0')}` : ''
})

function showCover(event) {
  const player = event.currentTarget
  seconds.value = player.duration
  if (event.type === 'ended') started.value = false
  // 移动端仅预载元数据时可能没有画面，定位到开头附近的可解码帧。
  if (!started.value && Number.isFinite(player.duration) && player.duration > 0) {
    player.currentTime = Math.min(0.2, player.duration / 4)
  }
}

async function play() {
  const player = video.value
  started.value = true
  try {
    player.currentTime = 0
    await player.play()
  } catch {
    started.value = false
  }
}
</script>

<style scoped>
.chat-video { position:relative; width:100%; aspect-ratio:var(--chat-media-ratio); border-radius:12px; overflow:hidden; background:#15151a; }
.chat-video video { display:block; width:100%; height:100%; object-fit:cover; }
.chat-video video[controls], .chat-video video:fullscreen { object-fit:contain; }
.chat-video button { position:absolute; inset:0; display:grid; place-items:center; width:100%; height:100%; color:white; cursor:pointer; background:linear-gradient(transparent 65%,rgb(0 0 0 / 46%)); }
.chat-video button:focus-visible { outline:3px solid white; outline-offset:-4px; border-radius:inherit; }
.chat-video__play { display:grid; place-items:center; width:44px; height:44px; border-radius:50%; background:rgb(0 0 0 / 48%); border:1.5px solid rgb(255 255 255 / 90%); }
.chat-video__play svg { fill:currentColor; margin-left:3px; }
.chat-video button:is(:hover,:focus-visible) .chat-video__play { background:rgb(0 0 0 / 68%); }
.chat-video button:active .chat-video__play { transform:scale(.94); }
.chat-video button:disabled { visibility:hidden; }
.chat-video__time { position:absolute; bottom:8px; right:10px; font:600 12px/1.25 var(--screen-font-numeric,sans-serif); font-variant-numeric:tabular-nums; text-shadow:0 1px 3px #000; }
</style>
