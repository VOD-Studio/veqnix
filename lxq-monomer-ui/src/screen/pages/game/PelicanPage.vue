<template>
  <Teleport to="body">
    <iframe ref="frame" title="鹈鹕狂飙" class="pelican-game" src="/pelican.html"
            allow="autoplay" @load="onFrameLoaded" />
  </Teleport>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref } from 'vue'
import { inApp } from '@/screen/shared/native'
import { useRouter } from 'vue-router'

const frame = ref(null)
const router = useRouter()

// iframe 不会继承父页面的 CSS 变量。只同步菜单用到的颜色，游戏场景沿用原本的渲染。
function onFrameLoaded() {
  const root = frame.value?.contentDocument?.documentElement
  if (root && inApp) {
    root.classList.add('app-menu')
    const theme = getComputedStyle(document.documentElement)
    for (const key of ['--ink','--sub','--on','--lg-surface','--lg-depth','--lg-action','--bg','--lg-filter','--lg-texture']) {
      root.style.setProperty('--menu-' + key.slice(2), theme.getPropertyValue(key))
    }
  }
  frame.value?.focus()
}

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
