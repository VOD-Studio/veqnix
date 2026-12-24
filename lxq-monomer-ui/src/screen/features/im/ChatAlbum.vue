<template>
  <input ref="picker" hidden type="file" accept="image/*,video/*" multiple @change="picked" />
  <input ref="camera" hidden type="file" accept="image/*" capture="environment" @change="picked" />
  <dialog ref="sheet" class="album" aria-label="选择照片和视频" @cancel.prevent="back">
    <header>
      <button type="button" aria-label="返回" @click="back"><AppIcon :name="focus ? 'arrow-left' : 'close'" :size="24" /></button>
      <strong>{{ focus ? `${items.indexOf(focus) + 1} / ${items.length}` : '最近选择' }}</strong>
      <button type="button" @click="picker.click()">添加</button>
    </header>
    <div v-if="focus" class="album__preview">
      <video v-if="focus.video" :src="focus.url" controls playsinline />
      <img v-else :src="focus.url" alt="照片预览" />
      <button type="button" class="album__mark" :aria-pressed="chosen.includes(focus)" aria-label="选择当前项目"
              @click="toggle(focus)">{{ chosen.indexOf(focus) + 1 || '' }}</button>
    </div>
    <div v-else class="album__grid">
      <div v-for="(item, i) in items" :key="item.url" class="album__tile">
        <button type="button" :aria-label="`预览第 ${i + 1} 项`" @click="focus = item">
          <template v-if="item.video"><video :src="item.url" muted playsinline preload="metadata" /><span>▶ 视频</span></template>
          <img v-else :src="item.url" alt="" />
        </button>
        <button type="button" class="album__mark" :aria-pressed="chosen.includes(item)" :aria-label="`选择第 ${i + 1} 项`"
                @click="toggle(item)">{{ chosen.indexOf(item) + 1 || '' }}</button>
      </div>
    </div>
    <p v-if="hint" role="status">{{ hint }}</p>
    <div v-if="chosen.length >= 2" class="album__mode">
      <label><input type="checkbox" :checked="merge" @change="emit('update:merge', $event.target.checked)" />发送后合并展示</label>
      <label v-if="merge && mixed"><input v-model="byType" type="checkbox" />按类型分组</label>
    </div>
    <footer>
      <button type="button" :disabled="!chosen.length && !focus" @click="focus = focus ? null : chosen[0]">{{ focus ? '返回' : chosen.length ? `预览(${chosen.length})` : '预览' }}</button>
      <span class="album__size">原文件{{ chosen.length ? '(' + sizeLabel + ')' : '' }}</span>
      <button type="button" class="album__send" :disabled="!chosen.length || !active" @click="send">
        发送{{ chosen.length ? ` (${chosen.length})` : '' }}
      </button>
    </footer>
  </dialog>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, shallowRef } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { nativeRequest, supports } from '@/screen/shared/native'
import { IMAGE_BATCH_MAX } from '@/screen/entities/im/media'

const props = defineProps({ active: Boolean, merge: Boolean })
const emit = defineEmits(['send', 'update:merge'])
const picker = ref(null)
const camera = ref(null)
const sheet = ref(null)
const items = shallowRef([])
const chosen = shallowRef([])
const byType = ref(false)
const mixed = computed(() => chosen.value.some(item => item.video) && chosen.value.some(item => !item.video))
const sizeLabel = computed(() => {
  const bytes = chosen.value.reduce((sum, item) => sum + item.file.size, 0)
  if (bytes < 1024) return `${bytes} B`
  if (bytes < 1024 ** 2) return `${Math.ceil(bytes / 1024)} KB`
  return `${(bytes / 1024 ** 2).toFixed(1)} MB`
})
const focus = shallowRef(null)
const hint = ref('')
const limit = `一次最多选择 ${IMAGE_BATCH_MAX} 项`
defineExpose({ open: () => picker.value.click(), capture: () => camera.value.click() })

function clear() {
  sheet.value?.close()
  for (const item of items.value) URL.revokeObjectURL(item.url)
  items.value = []; chosen.value = []; focus.value = null; hint.value = ''; byType.value = false
}
onBeforeUnmount(clear)
function back() {
  if (focus.value) focus.value = null
  else clear()
}
function toggle(item) {
  hint.value = ''
  if (chosen.value.includes(item)) chosen.value = chosen.value.filter(other => other !== item)
  else if (chosen.value.length < IMAGE_BATCH_MAX) chosen.value = [...chosen.value, item]
  else hint.value = limit
}
function send() {
  if (!props.active || !chosen.value.length) return
  emit('send', chosen.value.map(item => item.file), byType.value && mixed.value)
  clear()
}
async function picked(event) {
  const files = Array.from(event.target.files || [])
  event.target.value = ''
  if (!files.length) return
  // 1.4.0 只回传原图选项，多图时仍需在这里选择发送方式。
  if (event.target === picker.value && await supports('chatAlbum')) {
    const result = await nativeRequest('albumResult').catch(() => null)
    const multi = files.length >= 2
    if (typeof result?.original === 'boolean' && (!multi || typeof result.merge === 'boolean')
        && props.active && sheet.value && !items.value.length && files.length <= IMAGE_BATCH_MAX) {
      if (multi) emit('update:merge', result.merge)
      emit('send', files, result.byType === true)
      return
    }
  }
  if (!sheet.value) return
  focus.value = null
  for (const file of files) {
    if (items.value.length >= 32) { hint.value = '候选区最多显示 32 项'; break }
    const item = { file, url: URL.createObjectURL(file), video: file.type.startsWith('video/') }
    items.value = [...items.value, item]
    toggle(item)
  }
  if (!sheet.value.open) sheet.value.showModal()
}
</script>

<style scoped>
.album { position:fixed; inset:auto 0 0; box-sizing:border-box; width:100%; max-width:100%; height:76dvh;
  margin:0 auto; padding:0; color:var(--portal-text); background:var(--portal-surface); border:0; border-radius:16px 16px 0 0; }
.album[open] { display:flex; flex-direction:column; }
.album::backdrop { background:rgb(10 9 17 / 52%); }
.album header,.album footer { display:flex; justify-content:space-between; align-items:center; padding:5px 12px; }
.album button { color:inherit; font-size:15px; min-height:44px; min-width:44px; display:grid; place-items:center; }
.album button:disabled { opacity:.4; }
.album button:active:enabled { filter:brightness(.8); }
.album button:focus-visible { outline:2px solid var(--portal-accent); outline-offset:-3px; }
.album__grid { display:grid; grid-template-columns:repeat(4,minmax(0,1fr)); gap:2px; align-content:start; overflow:auto; flex:1; }
.album__tile { aspect-ratio:1; position:relative; background:var(--portal-soft); }
.album__tile button:first-child,.album__tile img,.album__tile video { position:absolute; inset:0; width:100%; height:100%; object-fit:cover; }
.album__tile span { position:absolute; inset:auto auto 5px 7px; font-size:12px; color:#fff; text-shadow:0 1px 3px #000; }
.album__preview { flex:1; position:relative; min-height:0; background:#101014; }
.album__preview :is(img,video) { width:100%; height:100%; object-fit:contain; }
.album .album__mark { position:absolute; inset:0 0 auto auto; width:44px; height:44px; font-weight:650; color:white; }
.album__mark::before { content:''; position:absolute; border:2px solid white; width:21px; height:21px; border-radius:50%; background:#18182155; }
.album__mark[aria-pressed=true] { background:radial-gradient(circle,#6346d9 12px,transparent 13px); }
.album__mark[aria-pressed=true]::before { background:none; }
.album p { text-align:center; font-size:13px; color:var(--portal-muted); }
.album__mode { display:flex; align-items:center; padding:5px 12px; gap:4px; border-top:1px solid var(--portal-border); }
.album__mode { justify-content:space-between; font-size:14px; }
.album footer { border-top:1px solid var(--portal-border); padding-bottom:calc(6px + env(safe-area-inset-bottom)); }
.album__size { color:var(--portal-muted); font-size:13px; font-variant-numeric:tabular-nums; }
.album label { font-size:14px; display:flex; align-items:center; gap:5px; min-height:44px; }
.album label input { appearance:auto; width:19px; height:19px; accent-color:var(--portal-accent); }
.album .album__send { min-width:84px; border-radius:10px; background:#6346d9; color:white; font-weight:600; }
</style>
