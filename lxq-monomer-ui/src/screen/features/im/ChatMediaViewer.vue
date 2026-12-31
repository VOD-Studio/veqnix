<template>
  <ImageLightbox v-if="active && !grid" visible chat :mobile-app="inApp" :container="container"
    :pages="pages" :urls="urls" :current="position" :item-key="active.key" :video="active.kind === 'video'"
    :older="older" :newer="newer" @step="step" @close="back" @more="menu = true">
    <template #caption>
      <span class="caption">{{ senderOf(active.message).name }} · {{ timestamp(active.message) }}</span>
    </template>
    <template #feedback>
      <Transition name="notice">
        <div v-if="inApp && status" class="hud" :class="{ success: status.startsWith('已'), progress: busy }" role="status">
          <AppIcon v-if="status.startsWith('已')" name="check" :size="44" />
          {{ status }}
        </div>
      </Transition>
    </template>
    <template #actions>
      <div class="tools" :class="{ mobile: inApp }" @touchend="activateTool">
        <template v-if="inApp">
          <button aria-label="转发" @click="showForward"><AppIcon name="forward-media" :size="21" /></button>
          <button aria-label="保存" :disabled="busy" @click="save([active])"><AppIcon name="download" :size="21" /></button>
          <button aria-label="全部图片与视频" @click="openGrid"><AppIcon name="media-grid" :size="20" /></button>
          <button aria-label="更多操作" @click="menu = true"><AppIcon name="more" :size="23" /></button>
        </template>
        <template v-else>
          <button @click="openGrid">全部</button>
          <button :disabled="busy" @click="save([active])"><AppIcon name="download" :size="16" />下载</button>
          <button @click="locate">定位</button>
          <button aria-label="更多操作" @click="menu = !menu">•••</button>
        </template>
        <div v-if="inApp && menu" class="veil" @click.self="back"></div>
        <section v-if="menu" class="options">
          <template v-if="forward">
            <strong>转发给</strong>
            <template v-if="recipient">
              <p>{{ targetName(recipient) }}</p>
              <button class="confirm-forward" @click="sendTo">确认发送{{ active.kind === 'image' ? '图片' : '视频' }}</button>
            </template>
            <div v-else class="recipients">
              <p v-if="!im.orderedConversations.length">暂无可转发的会话</p>
              <button v-for="target in im.orderedConversations" :key="target.conversationId"
                      @click="recipient = target">{{ targetName(target) }}</button>
            </div>
          </template>
          <template v-else>
          <small v-if="inApp">{{ senderOf(active.message).name }} · {{ timestamp(active.message) }}</small>
          <button :disabled="busy" @click="save([active])">{{ inApp ? '保存到本地' : '下载原件' }}</button>
          <button v-if="active.kind === 'image'" @click="copy">复制图片</button>
          <button v-if="active.kind === 'image'" @click="collect">收藏为表情</button>
          <button @click="locate">定位到聊天消息</button>
          </template>
          <button @click="back">取消</button>
        </section>
        <div v-if="status && !inApp" role="status" class="status">{{ status }}</div>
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
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { inApp, nativeRequest } from '@/screen/shared/native'
import { getToken } from '@/screen/shared/api/token'
import { fetchImGroupMessages, fetchImMessages } from '@/screen/entities/im/api'
import { chatPreview, normalizeMediaUrl } from '@/screen/entities/im/media'
import { saveCustomSticker } from '@/screen/entities/im/customStickers'
import { copyOriginal } from './originalClipboard'
import { mediaFile, saveMedia, timeline } from './chatMedia'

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
const pending = ref(new Set())
const loading = computed(() => pending.value.size > 0)
const busy = ref(false)
const grid = ref(false)
const album = ref(null)
const menu = ref(false)
const status = ref('')
const selecting = ref(false)
const selected = ref(new Set())
const controller = new AbortController()
const im = useImStore()
const remarks = useRemarkStore()
const forward = ref(false)
const recipient = ref(null)
const account = getToken()
if (inApp) nativeRequest('mediaFullscreen', { enabled: true }).catch(() => {})
watch(menu, open => {
  if (!open) forward.value = false
})
function targetName(target) {
  return target.groupName || remarks.peerNameOf(target, '联系人')
}
function showForward() {
  recipient.value = null
  forward.value = menu.value = true
}
async function sendTo() {
  const target = recipient.value
  const item = active.value
  menu.value = false
  try {
    const file = await mediaFile(item, null, controller.signal)
    if (controller.signal.aborted || account !== getToken()) return
    if (item.kind === 'video') await im.sendVideoMessage(file, null, target)
    else await im.sendImageMessage(file, null, null, target)
    notify('已转发')
  } catch (error) { notify(error.message || '转发失败，请重试') }
}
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
const pages = computed(() => [-1, 0, 1].flatMap(delta => {
  const item = items.value[position.value + delta]
  return item ? [{ ...item, delta, preview: item.kind === 'image' ? chatPreview(item.url) : '' }] : []
}))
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
  if (controller.signal.aborted) return
  clearTimeout(timer)
  status.value = text
  timer = setTimeout(() => { status.value = '' }, inApp ? 1450 : 3000)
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
  if (event.target.closest('.recipients')) return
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
  if (pending.value.has(direction) || !more.value) return
  pending.value.add(direction)
  const initial = (previous ? items.value[0] : items.value.at(-1))?.key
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
    } while (more.value && initial === (previous ? items.value[0] : items.value.at(-1))?.key)
  } catch {
    notify('加载失败，请重试')
  } finally {
    pending.value.delete(direction)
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
  if (position.value <= 2 && older.value) load(-1)
  if (position.value >= items.value.length - 3 && newer.value) load(1)
}, { immediate: true })
async function save(entries) {
  if (busy.value) return
  menu.value = false
  busy.value = true
  clearTimeout(timer)
  let done = 0, result, duplicates = 0
  try {
    for (const item of entries) {
      if ((!inApp && controller.signal.aborted) || account !== getToken()) return
      const progress = value => { status.value = '下载中 ' + (done + 1) + '/' + entries.length + ' ' + value }
      progress('')
      result = await saveMedia(item, props.container?.ownerDocument, progress, inApp ? undefined : controller.signal)
      if (result.startsWith('已保存过')) duplicates++
      selected.value.delete(item.key)
      done++
    }
    if (done === 1) notify(result)
    else if (duplicates === done) notify('已保存过这些附件')
    else notify((inApp ? '已保存 ' : '已开始下载 ') + (done - duplicates) + ' 个附件' +
      (duplicates ? '，跳过 ' + duplicates + ' 个重复项' : ''))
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
  if (inApp) nativeRequest('mediaFullscreen', { enabled: false }).catch(() => {})
  controller.abort()
})
</script>

<style scoped>
.caption { overflow:hidden; text-overflow:ellipsis; font-size:13px; color:var(--lightbox-text); padding:6px 9px; border-radius:16px; background:#0003 }
.tools, header, footer { display:flex; align-items:center; justify-content:space-between; gap:4px }
.tools, .options { background:#23262ef5; border:1px solid #ffffff24; border-radius:22px; color:white }
.tools button, .media-album button { display:flex; justify-content:center; align-items:center; gap:4px; color:var(--media-control, #fff)!important; background:none; border:0; padding:0 12px; font-size:14px; min-height:42px; white-space:nowrap; cursor:pointer; border-radius:22px }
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

.mobile.tools { border:none; background:none; gap:4px }
.mobile.tools>button {
  width:46px; height:46px; padding:0; border-radius:50%;
  border:3px solid transparent; background:rgba(84,84,86,.82); background-clip:padding-box;
  box-shadow:inset 0 1px 0 #ffffff18; transition:transform .15s, background-color .15s;
  -webkit-tap-highlight-color:transparent;
}
.mobile.tools>button:active { transform:scale(.91); background-color:#727276 }
.hud {
  position:absolute; z-index:6; pointer-events:none; padding:12px 18px; border-radius:16px;
  display:grid; place-items:center; gap:8px; font-size:14px; color:white;
  background:#242426dc; backdrop-filter:blur(16px); animation:appear .18s ease-out;
}
.notice-leave-active { transition:opacity .16s ease }
.notice-leave-to { opacity:0 }
.hud.progress { bottom:84px; font-variant-numeric:tabular-nums; padding:7px 14px; font-size:13px }
.hud.success { min-width:148px; min-height:126px; padding:20px; background:#363638e8 }
@keyframes appear { from { opacity:0; transform:translateY(5px) scale(.96) } }
.veil { position:fixed; inset:0; background:#0006 }
.mobile .options {
  position:fixed; inset:auto 0 0; width:100%; border:none; border-radius:24px 24px 0 0;
  background:#222226f7; backdrop-filter:blur(24px); text-align:center;
  padding:20px 12px calc(12px + env(safe-area-inset-bottom,0px)); animation:appear .18s ease-out;
}
.mobile .options { max-height:90dvh; overflow-y:auto; touch-action:pan-y }
.mobile .options small { color:#c2c2c7; display:block; margin-bottom:10px; overflow-wrap:anywhere }
.mobile .options button { min-height:50px; font-size:16px; white-space:normal; overflow-wrap:anywhere }
.mobile .options>button:last-child { background:#ffffff10; margin-top:8px; border-radius:16px }
.recipients { max-height:50dvh; overflow:auto; overscroll-behavior:contain; margin-top:12px; touch-action:pan-y }

html[data-liquid] .media-album {
  --media-control: var(--on);
  color: var(--ink);
  background: var(--bg);
  padding-bottom: calc(10px + var(--vx-safe-bottom));
}
html[data-liquid] .media-album :is(header, footer) {
  border-radius: 24px;
  background: var(--lg-surface);
  box-shadow: var(--lg-depth);
  padding: 4px;
}
html[data-liquid] .media-album footer { margin-top: 8px; padding-left: 16px; gap: 8px; }
html[data-liquid] .media-album footer span { overflow-wrap: anywhere; }
html[data-liquid] .media-album .tiles button { --media-control: white; background: var(--fill); border-radius: 12px; }
html[data-liquid] .media-album .tiles [aria-pressed=true] b,
html[data-liquid] .media-album footer button,
html[data-liquid] .mobile.tools .options .confirm-forward {
  --media-control: var(--solidT);
  background: var(--lg-action);
}
html[data-liquid] .media-album button:disabled { opacity: .48; }
html[data-liquid] .mobile.tools { --media-control: var(--ink); color: var(--ink); }
html[data-liquid] .mobile.tools > button,
html[data-liquid] .mobile.tools .options,
html[data-liquid] .hud {
  color: var(--ink);
  background: var(--vx-panel);
  box-shadow: var(--lg-depth);
  backdrop-filter: var(--lg-blur);
}
html[data-liquid] .mobile.tools > button { border: 0; }
html[data-liquid] .mobile.tools > button:active { background: var(--btn); }
html[data-liquid] .mobile .options small { color: var(--sub); }
html[data-liquid] .mobile .options > button:last-child { background: var(--fill); }
html[data-liquid] .recipients button { justify-content: flex-start; border-bottom: 1px solid var(--line); border-radius: 0; }
html[data-liquid] .hud.success svg { color: var(--ok); }
html[data-liquid] .hud.progress { color: var(--on); }
</style>
