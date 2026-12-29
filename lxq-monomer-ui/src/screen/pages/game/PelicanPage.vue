<template>
  <Teleport to="body">
    <iframe ref="frame" title="鹈鹕狂飙" class="pelican-game" src="/pelican.html"
            allow="autoplay" @load="frame?.focus()" />
  </Teleport>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'

const frame = ref(null)
const router = useRouter()

function handleExit(event) {
  if (event.origin !== location.origin || event.source !== frame.value?.contentWindow || event.data !== 'pelican:exit') return
  if (window.history.state?.back === '/game') router.back()
  else router.replace('/game')
}

onMounted(() => window.addEventListener('message', handleExit))
onBeforeUnmount(() => window.removeEventListener('message', handleExit))
</script>

<style scoped>
.pelican-game {
  position: fixed;
  inset: 0;
  width: 100%;
  height: 100%;
  z-index: 2000;
  border: 0;
  background: #141d37;
}
</style>
