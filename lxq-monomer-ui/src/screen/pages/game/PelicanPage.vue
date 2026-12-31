<template>
  <Teleport to="body">
    <iframe ref="frame" title="鹈鹕狂飙" class="pelican-game" src="/pelican.html"
            allow="autoplay" @load="onFrameLoaded" />
  </Teleport>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { avatarPreviewUrl } from '@/screen/shared/media/avatarUrl'
import { useYundu } from '@/screen/shared/theme/yundu'
import { inApp } from '@/screen/shared/native'
import { useRouter } from 'vue-router'

const frame = ref(null)
const router = useRouter()
const auth = useAuthStore()
const yundu = useYundu()

// 同源 iframe 只接收显示所需的头像，不将登录信息拼进 URL 或另存一份。
function syncRider() {
  const doc = frame.value?.contentDocument
  if (!doc || inApp) return
  const name = auth.displayName
  const src = auth.userInfo?.avatar
  for (const badge of doc.querySelectorAll('.rider-avatar')) {
    badge.hidden = !yundu.value || !(name || src)
    badge.textContent = ''
    if (badge.hidden) continue
    badge.title = name
    badge.setAttribute('role', 'img')
    badge.setAttribute('aria-label', name ? name + '的头像' : '我的头像')
    const fallback = () => { badge.textContent = name?.trim().slice(0, 1) || '我' }
    if (src) {
      const image = doc.createElement('img')
      image.alt = ''
      image.onerror = () => { if (badge.contains(image)) fallback() }
      badge.append(image)
      image.src = avatarPreviewUrl(src)
    } else fallback()
  }
}
watch([yundu, () => auth.displayName, () => auth.userInfo?.avatar], syncRider)


// App 菜单仍沿用原生主题，Web 在游戏文档内读取外观偏好。
function onFrameLoaded() {
  syncRider()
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
