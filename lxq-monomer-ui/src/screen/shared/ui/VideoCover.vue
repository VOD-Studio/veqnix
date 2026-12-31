<template>
  <span ref="host" class="video-cover" aria-hidden="true">
    <img v-if="poster" :src="poster" alt="" draggable="false" @error="poster = ''" />
  </span>
</template>

<script setup>
import { ref, watch } from 'vue'
import { videoEndpoint, videoPath } from './videoPlayback'

const props = defineProps({ src: String, eager: Boolean })
const emit = defineEmits(['info'])
const host = ref(null)
const poster = ref('')

watch([host, () => props.src, () => props.eager], ([element, src, eager], _, cleanup) => {
  if (!element) return
  poster.value = ''
  const path = videoPath(src)
  if (!path) {
    emit('info', {})
    return
  }
  let timer, observer, request, visible = false, attempts = 0
  async function refresh() {
    const controller = new AbortController()
    request = controller
    const timeout = setTimeout(() => controller.abort(), 4500)
    try {
      const response = await fetch(videoEndpoint('info', path), { signal: controller.signal })
      if (!response.ok) throw new Error('video info')
      const data = await response.json()
      if (controller !== request) return
      if (data.cover) poster.value = videoEndpoint('cover', path, data.version)
      emit('info', {
        duration: data.duration,
        smooth: data.smooth ? videoEndpoint('smooth', path, data.version) : '',
        processing: data.processing
      })
      if (data.processing && attempts++ < 16) {
        timer = setTimeout(refresh, Math.min(15000, attempts * 1500))
      } else observer?.disconnect()
    } catch {
      if (controller === request) emit('info', {})
    } finally {
      clearTimeout(timeout)
    }
  }
  function suspend() {
    clearTimeout(timer)
    request?.abort()
    request = null
  }
  if (eager || typeof IntersectionObserver === 'undefined') refresh()
  else {
    observer = new IntersectionObserver(([entry]) => {
      if (visible === entry.isIntersecting) return
      visible = entry.isIntersecting
      if (visible) refresh()
      else suspend()
    }, { rootMargin: '120px' })
    observer.observe(element)
  }
  cleanup(() => {
    observer?.disconnect()
    suspend()
  })
}, { flush: 'post' })
</script>

<style scoped>
.video-cover { display:block; overflow:hidden; background:#17191d; }
.video-cover img { display:block; width:100%; height:100%; object-fit:cover; }
</style>
