<template>
  <section class="app-release" aria-label="安卓客户端">
    <div class="app-release__info">
      <div class="app-release__identity">
        <AppLogo :size="52" alt="" />
        <div>
          <h2>云门户</h2>
          <p>安卓客户端</p>
        </div>
      </div>
      <p v-if="loading" role="status">正在检查发布状态…</p>
      <p v-else-if="error" role="status">{{ error }}<button type="button" @click="refresh">重试</button></p>
      <div v-else-if="release" class="version">
        <b>v{{ release.versionName }}</b> · {{ (release.size / 1048576).toFixed(2) }} MB ·
        <time :datetime="release.publishedAt">{{ new Date(release.publishedAt).toLocaleDateString('zh-CN') }}</time>
        <p>{{ release.minAndroid.replace(/^Android\s*/i, '安卓 ') }} 及以上，系统网页组件 {{ release.minWebView }} 及以上</p>
      </div>
      <p v-if="embedded">请从右上角菜单选择「在浏览器中打开」，再下载安装。</p>
      <p v-else-if="ios">安装包仅支持安卓系统。iPhone 和 iPad 请继续使用网页版。</p>
      <a v-if="release && !embedded && !ios" class="install" :href="appDownload.apk">
        <AppIcon name="download" />下载安卓安装包
      </a>
      <AppButton v-else block disabled>下载安卓安装包</AppButton>
      <div class="copies">
        <button type="button" :disabled="!release" @click="copy(appDownload.apk)">复制安装包链接</button>
        <button type="button" @click="copy(appDownload.page)">复制介绍页链接</button>
      </div>
      <p v-if="notice" role="status">{{ notice }}</p>
      <input v-if="fallback" readonly :value="fallback" aria-label="手动复制链接" @focus="$event.target.select()" />
      <router-link v-if="!full" to="/download" @click="$emit('navigate')">查看安装步骤与常见问题 →</router-link>
    </div>
    <figure v-if="!phone && !ios && !embedded && (appDownload.qrTarget !== appDownload.apk || release)">
      <canvas ref="canvas" aria-label="安卓手机扫码下载"></canvas>
      <figcaption>{{ appDownload.qrTarget === appDownload.apk ? '扫码下载安装包' : '用手机扫码查看安装指引' }}</figcaption>
    </figure>
    <section v-if="full && release" class="details">
      <h3>本次更新</h3>
      <ul><li v-for="(line, index) in release.changelog" :key="index">{{ line }}</li></ul>
      <p>安装包 SHA-256</p>
      <code>{{ release.sha256 }}</code>
    </section>
  </section>
</template>

<script setup>
import { onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useMediaQuery } from '@vueuse/core'
import qrcode from 'qrcode-generator'
import AppLogo from '@/screen/shared/ui/AppLogo.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { appDownload, loadRelease } from '@/screen/shared/config/appDownload'

defineProps({ full: Boolean })
defineEmits(['navigate'])
const phone = useMediaQuery('(max-width: 767px)')
const ios = /iPhone|iPad|iPod/i.test(navigator.userAgent) || (navigator.platform === 'MacIntel' && navigator.maxTouchPoints > 1)
const embedded = /MicroMessenger|\bQQ\/|QQTheme/i.test(navigator.userAgent)
const release = ref(null)
const loading = ref(true)
const error = ref('')
const notice = ref('')
const fallback = ref('')
const canvas = ref(null)
let controller

watch(canvas, el => {
  if (!el) return
  const qr = qrcode(0, 'M')
  qr.addData(appDownload.qrTarget)
  qr.make()
  const count = qr.getModuleCount()
  const step = 10
  el.width = el.height = (count + 8) * step
  const ctx = el.getContext('2d')
  ctx.fillStyle = '#fff'
  ctx.fillRect(0, 0, el.width, el.height)
  ctx.fillStyle = '#000'
  for (let row = 0; row < count; row++) {
    for (let col = 0; col < count; col++) {
      if (qr.isDark(row, col)) ctx.fillRect((col + 4) * step, (row + 4) * step, step, step)
    }
  }
})

async function refresh() {
  loading.value = true
  error.value = ''
  controller = new AbortController()
  const timeout = setTimeout(() => controller.abort(), 8000)
  try {
    release.value = await loadRelease(controller.signal)
  } catch (e) {
    error.value = e.name === 'AbortError' ? '检查超时' : e instanceof TypeError ? '网络不可用' : e.message
  } finally {
    clearTimeout(timeout)
    loading.value = false
  }
}

async function copy(link) {
  fallback.value = ''
  try {
    await navigator.clipboard.writeText(link)
    notice.value = link === appDownload.page ? '介绍页链接已复制' : '安装包链接已复制'
  } catch {
    notice.value = '请选中下面的链接手动复制'
    fallback.value = link
  }
}
onMounted(refresh)
onBeforeUnmount(() => controller?.abort())
</script>

<style scoped>
.app-release {
  display: flex;
  flex-wrap: wrap;
  gap: 24px;
  align-items: center;
  justify-content: space-between;
  color: var(--portal-text);
  font: 15px/1.65 var(--portal-sans);
}
.app-release__info { flex: 1 1 260px; min-width: 0; }
.app-release__identity { display: flex; align-items: center; gap: 14px; margin-bottom: 16px; }
.app-release h2 { font: 700 24px/1.2 var(--portal-serif); margin: 0; }
.app-release p, figcaption { color: var(--portal-muted); margin: 0; font-size: 14px; }
.app-release a, .app-release button:not(.app-button) {
  display: inline-flex; align-items: center; justify-content: center; min-height: 44px;
  font-size: 14px; border: none; background: none; color: var(--portal-ember); cursor: pointer;
}
.app-release button:not(.app-button) { padding: 0; }
.app-release p button { margin-left: 10px; }
.app-release button:disabled { cursor: not-allowed; opacity: .55; }
.app-release a:hover, .app-release button:enabled:hover { text-decoration: underline; }
.app-release :is(a,button):focus-visible { outline: 2px solid var(--portal-accent); outline-offset: 2px; }
.app-release .install, .app-release .app-button { margin-top: 16px; min-height: 48px; }
.app-release .install {
  display: flex; gap: 10px; border-radius: var(--screen-radius-md); color: var(--portal-on-primary);
  background: var(--portal-primary); font-weight: 600; font-size: 16px;
}
.install:active { transform: translateY(1px); }
.copies { display: flex; flex-wrap: wrap; gap: 0 16px; }
.app-release input { width: 100%; font-size: 16px; }
figure { margin: 0 auto; text-align: center; }
canvas { display: block; width: 174px; height: 174px; margin: 0 auto 6px; }
.details { width: 100%; min-width: 0; border-top: 1px solid var(--portal-border); padding-top: 22px; }
.details h3 { margin: 0; font-size: 18px; }
.details ul { margin: 10px 0 18px; padding-left: 20px; list-style: disc; overflow-wrap: anywhere; }
.details code { font-size: 14px; overflow-wrap: anywhere; }
</style>
