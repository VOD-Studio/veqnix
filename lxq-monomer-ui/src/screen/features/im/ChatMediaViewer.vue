<template>
  <ImageLightbox v-if="active && !grid" visible chat :mobile-app="inApp" :container="container"
    :urls="urls" :current="position" :item-key="active.key" :video="active.kind === 'video'"
    :older="older" :newer="newer" @step="step" @close="back" @more="menu = true">
    <template #caption>
      <span class="caption">{{ senderOf(active.message).name }} · {{ timestamp(active.message) }}</span>
    </template>
    <template #actions>
      <div class="tools" @touchend="activateTool">
        <button :disabled="busy" @click="openGrid">全部</button>
        <button :disabled="busy" @click="save([active])"><AppIcon name="download" :size="16" />{{ inApp ? '保存' : '下载' }}</button>
        <button @click="locate">定位</button>
        <button aria-label="更多操作" @click="menu = !menu">•••</button>
        <section v-if="menu" class="options">
          <button :disabled="busy" @click="save([active])">{{ inApp ? '保存到本地' : '下载原件' }}</button>
          <button v-if="active.kind === 'image'" @click="copy">复制图片</button>
          <button v-if="active.kind === 'image'" @click="collect">收藏为表情</button>
          <button @click="locate">定位到聊天消息</button>
          <button @click="menu = false">取消</button>
        </section>
        <div v-if="status" role="status" class="status">{{ status }}</div>
      </div>
    </template>
  </ImageLightbox>
  <Teleport v-if="grid" :to="container || 'body'">
    <dialog ref="album" class="media-album" :class="{ contained: container }" aria-label="全部图片与视频"
      @cancel.prevent="back" @keydown.esc.stop.prevent="back">
      <header>
        <button @click="back">返回</button>
        <strong>图片与视频</strong>
        <button @click="toggleSelection">{{ selecting ? '取消' : '多选' }}</button>
      </header>
      <main>
        <button v-if="newer" :disabled="loading" @click="load(1)">查看更新的记录</button>
        <section v-for="[date, entries] in groups" :key="date">
          <h3>{{ date }}</h3>
          <div class="tiles">
            <button v-for="item in entries" :key="item.key" :aria-label="senderOf(item.message).name + ' ' + timestamp(item.message)"
              :aria-pressed="selecting ? selected.has(item.key) : undefined" @click="choose(item)">
              <VideoCover v-if="item.kind === 'video'" :src="item.url" />
              <img v-else :src="chatPreview(item.url)" loading="lazy" alt="" />
              <small v-if="item.kind === 'video'">▶ {{ duration(item.duration) }}</small>
              <b v-if="selecting">{{ selected.has(item.key) ? '✓' : '' }}</b>
            </button>
          </div>
        </section>
        <button v-if="older" :disabled="loading" @click="load(-1)">查看更早的记录</button>
      </main>
      <footer v-if="selecting || status">
        <span role="status">{{ status }}</span>
        <button v-if="selecting" :disabled="!selected.size || busy" @click="save(items.filter(item => selected.has(item.key)))">
          {{ inApp ? '保存' : '下载' }} ({{ selected.size }})
        </button>
      </footer>
    </dialog>
  </Teleport>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import ImageLightbox from '@/screen/shared/ui/ImageLightbox.vue'
import VideoCover from '@/screen/shared/ui/VideoCover.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { inApp } from '@/screen/shared/native'
import { getToken } from '@/screen/shared/api/token'
import { fetchImGroupMessages, fetchImMessages } from '@/screen/entities/im/api'
import { chatPreview, normalizeMediaUrl } from '@/screen/entities/im/media'
import { saveCustomSticker } from '@/screen/entities/im/customStickers'
import { copyOriginal } from './originalClipboard'
import { saveMedia, timeline } from './chatMedia'

const props = defineProps({
  conversation: Object, messages: Array, start: Object, container: Object, senderOf: Function,
  hasMore: Boolean, hasNewer: Boolean
})
const emit = defineEmits(['close', 'jump', 'change'])
const key = ref(props.start.key)
const older = ref(props.hasMore)
const newer = ref(props.hasNewer)
const before = ref([])
const after = ref([])
const loading = ref(false)
const busy = ref(false)
const grid = ref(false)
const album = ref(null)
const menu = ref(false)
const status = ref('')
const selecting = ref(false)
const selected = ref(new Set())
const controller = new AbortController()
const account = getToken()
let timer

// Keep separate cursors so fetching media never changes scroll position or read receipts.
const rows = computed(() => {
  const seen = new Set()
  return [...before.value, ...props.messages, ...after.value].filter(row => {
    if (!row.msgId || seen.has(String(row.msgId))) return false
    seen.add(String(row.msgId))
    return true
  })
})
const items = computed(() => timeline(rows.value))
const urls = computed(() => items.value.map(item => item.url))
const position = computed(() => items.value.findIndex(item => item.key === key.value))
const active = computed(() => items.value[position.value])
const groups = computed(() => {
  const dates = new Map()
  for (const item of items.value.slice().reverse()) {
    const date = timestamp(item.message).split(' ')[0]
    if (!dates.has(date)) dates.set(date, [])
    dates.get(date).push(item)
  }
  return dates
})
function timestamp(message) {
  const time = new Date(message.sendTime || message.createTime)
  if (isNaN(time)) return '历史消息'
  return time.toLocaleDateString('zh-CN') + ' ' + time.toTimeString().slice(0, 5)
}
function duration(value) {
  return value ? Math.floor(value / 60) + ':' + String(Math.floor(value % 60)).padStart(2, '0') : ''
}
function notify(text) {
  clearTimeout(timer)
  status.value = text
  timer = setTimeout(() => { status.value = '' }, 3000)
}
function back() {
  if (menu.value) menu.value = false
  else if (grid.value) grid.value = false
  else emit('close')
}
function locate() {
  const item = active.value
  emit('close')
  emit('jump', item.message.msgId, { mediaIndex: item.index })
}
// WebView can suppress the compatibility click just after a fast swipe. Activate
// only a single finger released on its original button and cancel the extra click.
function activateTool(event) {
  if (event.touches.length || event.changedTouches.length !== 1 || !event.cancelable) return
  const button = event.target.closest('button')
  if (!button) return
  event.preventDefault()
  const { clientX, clientY } = event.changedTouches[0]
  const target = button.ownerDocument.elementFromPoint(clientX, clientY)
  if (button.contains(target)) button.click()
}
function openGrid() {
  menu.value = false
  if (busy.value) return
  selecting.value = false
  selected.value.clear()
  grid.value = true
}
watch(() => props.container, (container, _, cleanup) => {
  if (!container) return
  const doc = container.ownerDocument
  function escape(event) {
    if (event.key !== 'Escape' || event.defaultPrevented) return
    event.preventDefault()
    back()
  }
  doc.addEventListener('keydown', escape)
  cleanup(() => doc.removeEventListener('keydown', escape))
}, { immediate: true })
watch(album, element => {
  if (element) props.container ? element.show() : element.showModal()
}, { flush: 'post' })
function toggleSelection() {
  selecting.value = !selecting.value
  selected.value.clear()
}
function choose(item) {
  if (selecting.value) {
    if (!selected.value.delete(item.key)) selected.value.add(item.key)
  } else {
    key.value = item.key
    grid.value = false
  }
}
async function load(direction) {
  const previous = direction < 0
  const more = previous ? older : newer
  if (loading.value || !more.value) return
  loading.value = true
  const initial = items.value.length
  try {
    do {
      const anchorId = (previous ? rows.value[0] : rows.value.at(-1)).msgId
      const params = { cursor: previous ? 'before' : 'after', anchorId, mediaOnly: true, pageSize: 36 }
      const conv = props.conversation
      const data = conv.chatType === 'group'
        ? await fetchImGroupMessages({ groupId: conv.groupId, ...params })
        : await fetchImMessages({ conversationId: conv.conversationId, ...params })
      if (controller.signal.aborted || getToken() !== account) return
      const page = data.records || []
      if (previous) before.value.unshift(...page)
      else after.value.push(...page)
      const next = (previous ? rows.value[0] : rows.value.at(-1)).msgId
      more.value = String(next) !== String(anchorId) && Boolean(previous ? data.hasMore : data.hasNewer)
    } while (more.value && initial === items.value.length)
  } catch {
    notify('加载失败，请重试')
  } finally {
    loading.value = false
  }
}
async function step(direction) {
  menu.value = false
  const start = key.value
  if (!items.value[position.value + direction]) {
    if (loading.value) return
    status.value = '正在加载…'
    await load(direction)
    if (status.value === '正在加载…') status.value = ''
  }
  const next = items.value[position.value + direction]
  if (next && key.value === start && !grid.value) key.value = next.key
}
watch(active, item => {
  if (!item) return emit('close')
  emit('change', item)
  for (const index of [position.value - 1, position.value + 1]) {
    const neighbor = items.value[index]
    if (neighbor?.kind === 'image') new Image().src = chatPreview(neighbor.url)
  }
}, { immediate: true })
async function save(entries) {
  if (busy.value) return
  menu.value = false
  busy.value = true
  clearTimeout(timer)
  let done = 0, result
  try {
    for (const item of entries) {
      if (controller.signal.aborted || account !== getToken()) return
      const progress = value => { status.value = '下载中 ' + (done + 1) + '/' + entries.length + ' ' + value }
      progress('')
      result = await saveMedia(item, props.container?.ownerDocument, progress, controller.signal)
      selected.value.delete(item.key)
      done++
    }
    notify(result + (done > 1 ? ' · ' + done + ' 项' : ''))
  } catch (error) {
    if (!controller.signal.aborted) notify(error.message || '保存失败，请重试')
  } finally {
    busy.value = false
  }
}
async function copy() {
  menu.value = false
  try { await copyOriginal(active.value.url); notify('已复制原图') }
  catch { notify('复制失败，请保存原图') }
}
async function collect() {
  menu.value = false
  const item = active.value
  try {
    const url = item.rawUrl || normalizeMediaUrl(JSON.parse(item.message.content).url)
    if (await saveCustomSticker(url) === 'saved') notify('已收藏')
  } catch { notify('收藏失败，请重试') }
}
onBeforeUnmount(() => {
  clearTimeout(timer)
  controller.abort()
})
</script>

<style scoped>
.caption { overflow:hidden; text-overflow:ellipsis; font-size:13px; color:var(--lightbox-text); padding:6px 9px; border-radius:16px; background:#0003 }
.tools, header, footer { display:flex; align-items:center; justify-content:space-between; gap:4px }
.tools, .options { background:#23262ef5; border:1px solid #ffffff24; border-radius:22px; color:white }
.tools button, .media-album button { display:flex; justify-content:center; align-items:center; gap:4px; color:#fff!important; background:none; border:0; padding:0 12px; font-size:14px; min-height:42px; white-space:nowrap; cursor:pointer; border-radius:22px }
button:disabled { opacity:.55 }
.tools button:hover, header button:hover { background:#ffffff24 }
.options, .status { position:absolute; bottom:calc(100% + 10px); right:0; width:100%; padding:6px; box-shadow:0 8px 28px #0003 }
.options button { width:100% }
.status { border-radius:14px; background:#111e; text-align:center; font-size:13px; pointer-events:none }
.media-album { position:fixed; inset:0; padding:calc(8px + var(--vx-safe-top,0px)) 10px 10px; border:0; width:min(620px,100%); height:100%; max-width:100%; max-height:100%; margin:auto; color:#fff; background:#101114; overscroll-behavior:contain }
.media-album.contained { position:absolute; z-index:4; pointer-events:auto }
.media-album[open] { display:flex; flex-direction:column }
.media-album::backdrop { background:#08090bd9 }
.media-album main { flex:1; overflow-y:auto; overscroll-behavior:contain }
.media-album main>button { margin:auto }
.tiles { display:grid; grid-template-columns:repeat(3,minmax(0,1fr)); gap:3px }
.media-album .tiles button { position:relative; aspect-ratio:1; overflow:hidden; border-radius:5px; background:#23262e; padding:0 }
.tiles img,.tiles .video-cover { width:100%; height:100%; object-fit:cover }
.tiles small,.tiles b { position:absolute; right:6px; bottom:6px; background:#111b; border-radius:10px; padding:2px 6px }
.tiles b { top:6px; bottom:auto; border:1px solid white; width:22px; height:22px; padding:0 }
.tiles [aria-pressed=true] b, footer button { background:#147859 }
h3 { font-size:14px; margin:14px 0 8px; font-weight:500 }
</style>
