<template>
  <dialog ref="dialog" class="file-view" :class="{ 'is-document': inApp && !warning && ['text', 'document', 'pdf'].includes(kind) }" aria-labelledby="im-file-caption" @cancel.prevent="close" @click.self="close">
    <section>
      <div v-if="inApp && !warning" class="app-page-bar">文件预览</div>
      <header>
        <div>
          <strong id="im-file-caption" :title="file.name">{{ file.name }}</strong>
          <small>{{ formatAttachmentSize(file.size) }} · {{ warning ? '下载确认' : labels[kind] }}</small>
        </div>
        <button type="button" aria-label="关闭预览" autofocus @click="close"><AppIcon name="close" :size="18" /></button>
      </header>
      <main v-if="warning" class="file-view__warning">
        此文件可能含有可执行程序或脚本。请确认来源可信，下载后请勿直接运行未知文件。
      </main>
      <main v-else>
        <p v-if="error || loading" role="status">{{ error || '正在准备预览…' }}</p>
        <pre v-else-if="kind === 'text' || kind === 'document'">{{ content || '未能提取文字' }}</pre>
        <img v-else-if="kind === 'image'" :src="url" :alt="file.name" @error="unavailable">
        <audio v-else-if="kind === 'audio'" controls :src="url" @error="unavailable"></audio>
        <video v-else-if="kind === 'video'" controls playsinline :src="url" @error="unavailable"></video>
        <iframe v-else-if="kind === 'pdf'" title="本地 PDF 预览" :src="url" referrerpolicy="no-referrer"></iframe>
      </main>
      <footer v-if="saveError" class="file-view__retry">
        <strong>未能保存文件</strong>
        <p role="alert">{{ saveError }}</p>
        <button type="button" class="file-view__confirm" @click="$emit('confirm', $event)">重新保存</button>
        <button type="button" @click="$emit('dismissError')">{{ warning ? '取消' : '返回预览' }}</button>
      </footer>
      <footer v-else-if="warning">
        <button type="button" @click="close">取消</button>
        <button type="button" class="file-view__confirm" @click="$emit('confirm', $event)">继续下载</button>
      </footer>
      <footer v-else-if="savable">
        <button type="button" class="file-view__confirm" @click="$emit('confirm', $event)">保存文件</button>
      </footer>
    </section>
  </dialog>
</template>

<script setup>
import { onMounted, onBeforeUnmount, ref } from 'vue'
import { inApp } from '@/screen/shared/native'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { downloadImAttachment, fetchAttachmentText } from '@/screen/entities/im/api'
import { formatAttachmentSize, mediaMime, previewKind, previewText } from '@/screen/entities/im/attachmentFiles'

const props = defineProps({ file: { type: Object, required: true }, warning: Boolean, savable: Boolean, saveError: String })
const emit = defineEmits(['close', 'confirm', 'dismissError'])
const dialog = ref(null)
const url = ref('')
const content = ref('')
const loading = ref(true)
const error = ref('')
const labels = { text: '纯文本预览', document: '内容摘要', image: '图片预览', audio: '音频播放', video: '视频播放', pdf: 'PDF 预览' }
const kind = previewKind(props.file.name, Boolean(props.file.attachmentId))
const abort = new AbortController()
const close = () => emit('close')
const unavailable = () => { error.value = '当前设备无法预览此格式，可使用本地应用打开' }

onMounted(async () => {
  dialog.value.showModal()
  if (props.warning) return
  const file = props.file
  try {
    if (kind === 'document') {
      if (file.size > 50 * 1024 * 1024) throw new Error('文档预览最多支持 50 MB，请下载后查看')
      content.value = await fetchAttachmentText(file.attachmentId, abort.signal)
      return
    }
    const blob = file.attachmentId ? await downloadImAttachment(file.attachmentId, {
      signal: abort.signal, headers: kind === 'text' && file.size > 262144 ? { Range: 'bytes=0-262143' } : {}
    }) : file
    if (abort.signal.aborted) return
    if (kind === 'text') {
      content.value = await previewText(blob, file.size)
    } else {
      const type = kind === 'pdf' ? 'application/pdf' : mediaMime(file.name)
      if (kind === 'pdf' && !((await blob.slice(0, 5).text()) === '%PDF-')) return unavailable()
      if (abort.signal.aborted) return
      if (type) url.value = URL.createObjectURL(blob.slice(0, blob.size, type))
      else unavailable()
    }
  } catch (e) { error.value = e.message || '预览失败' }
  finally { loading.value = false }
})
onBeforeUnmount(() => {
  abort.abort()
  dialog.value?.close()
  if (url.value) URL.revokeObjectURL(url.value)
})
</script>

<style scoped>
.file-view { width:min(780px,94vw); max-width:94vw; max-height:90dvh; padding:0; margin:auto; border:1px solid var(--screen-border-hairline); border-radius:16px; color:var(--screen-text-primary); background:var(--screen-bg-card); box-shadow:0 18px 70px #0003; }
.file-view::backdrop { background:rgb(11 19 34 / 50%); }
.file-view:has(.file-view__warning) { width:min(400px,94vw); }
.file-view__retry { display:grid;gap:8px;justify-content:stretch;text-align:center }
.file-view:has(.file-view__retry) main { max-height:32dvh }
.file-view__retry p {overflow-wrap:anywhere}
html[data-liquid] .file-view { border-radius: 26px; background: var(--lg-surface); backdrop-filter: var(--lg-blur) }
.file-view.is-document {
  width: 100vw;
  max-width: 100%;
  height: 100dvh;
  max-height: 100dvh;
  border: none;
  border-radius: 0;
  background: var(--bg);
  color: var(--ink);
}
.file-view.is-document section {
  display: flex;
  flex-direction: column;
  height: 100%;
  padding-bottom: var(--vx-safe-bottom, 0px);
  background: linear-gradient(145deg, var(--lg-surface), transparent);
}
.file-view.is-document header { border: 0 }
.file-view.is-document main {
  flex: 1;
  margin: 0 16px;
  max-height: none;
  min-height: 0;
  background: var(--lg-surface);
  box-shadow: var(--lg-depth);
  border-radius: 24px;
}
.file-view.is-document pre { padding: 22px; font: 16px/1.8 var(--portal-sans, sans-serif) }
.file-view.is-document iframe { height: 100% }
.file-view.is-document .file-view__confirm { width: 100%; background: var(--lg-action) }
.file-view footer button {min-height:44px;border-radius:20px}
header,footer { display:flex; align-items:center; justify-content:space-between; padding:14px 16px; gap:12px; }
header { border-bottom:1px solid var(--screen-border-hairline); }
header div { display:grid; min-width:0; gap:4px; }
strong { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; font-size:15px; }
small,p { color:var(--screen-text-secondary); font-size:13px; }
button { display:grid; place-items:center; min-height:36px; min-width:36px; padding:0 10px; cursor:pointer; background:var(--screen-bg-soft); border-radius:9px; color:inherit; }
main { display:grid; min-height:96px; max-height:68dvh; overflow:auto; background:var(--screen-bg-soft); }
p,img,video,audio { margin:auto; max-width:100%; max-height:66dvh; }
audio { width:90%; }
iframe { border:0; width:100%; height:66dvh; }
pre { white-space:pre-wrap; overflow-wrap:anywhere; margin:0; padding:16px; font:13px/1.65 ui-monospace,monospace; text-align:left; tab-size:4; user-select:text; }
.file-view__warning { padding:18px; background:none; font-size:14px; line-height:1.7; }
footer { justify-content:flex-end; }
.file-view__confirm { background:var(--screen-color-primary); color:white; }
</style>
