<template>
  <section class="face-panel" @pointerdown.capture="suppressClick = false" @click.capture="guardClick">
    <div v-if="!saved" class="face-tools">
      <input v-if="searching" ref="search" v-model.trim="query" type="search" maxlength="32" placeholder="搜索表情，如狗头、赞" aria-label="搜索动态表情" @keydown.esc.stop="toggleSearch" />
      <button v-if="searching" type="button" @click="toggleSearch">取消</button>
      <template v-else>
        <button type="button" aria-label="搜索表情" @click="toggleSearch"><AppIcon name="search" :size="18" /></button>
        <button v-for="item in packs" :key="item.id" type="button" :aria-pressed="pack === item.id" @click="pack = item.id">
          <span v-face="item.cover" aria-hidden="true" />{{ item.name }}
        </button>
      </template>
    </div>
    <div ref="scroll" class="face-scroll" @scroll.passive="cancel">
      <section v-for="group in groups" :key="group.title">
        <h4>{{ group.title }}</h4>
        <div class="face-grid" :class="{ large: group.large }">
          <button v-for="face in group.items" :key="face.token" type="button" :disabled="disabled"
                  :title="face.name" :aria-label="(face.inline ? '插入' : '发送') + face.token"
                  @click="zoom ? preview(face) : pick(face)" @contextmenu.prevent="preview(face)"
                  @pointerenter="hover" @pointerdown="start($event, face)" @pointerup="cancel"
                  @pointermove="move" @pointercancel="cancel" @pointerleave="cancel">
            <span v-face="face" aria-hidden="true" />
            <small v-if="group.large">{{ face.name }}</small>
          </button>
        </div>
      </section>
      <p v-if="!groups.length" class="face-empty">{{ saved ? '长按表情即可收藏到本机' : '没有找到相关表情' }}</p>
    </div>
    <div v-if="!saved" class="face-bottom">
      <button type="button" :aria-pressed="motionEnabled" @click="motionEnabled = !motionEnabled">动效{{ motionEnabled ? '开' : '关' }}</button>
      <span>{{ zoom ? '点击表情查看大图' : '长按预览或收藏' }}</span>
      <button type="button" :aria-pressed="zoom" @click="zoom = !zoom">{{ zoom ? '退出放大' : '放大预览' }}</button>
    </div>
    <dialog ref="dialog" class="face-modal" aria-label="表情预览" @close="current = null" @click.self="dialog.close()"
            @keydown.left.prevent="step(-1)" @keydown.right.prevent="step(1)">
      <template v-if="current">
        <div class="im-face-preview">
          <button class="close" type="button" aria-label="关闭预览" @click="dialog.close()">×</button>
          <button v-if="slides.length > 1" type="button" aria-label="上一个" @click="step(-1)">‹</button>
          <button type="button" class="hero" aria-label="重播动效" @click="replay"><span :key="current.token" ref="hero" v-face="current" /></button>
          <button v-if="slides.length > 1" type="button" aria-label="下一个" @click="step(1)">›</button>
        </div>
        <strong>{{ current.name }}</strong>
        <div class="actions">
          <button type="button" @click="favorite">{{ favorites.includes(current) ? '取消收藏' : '收藏到本机' }}</button>
          <button type="button" :disabled="disabled" @click="pick(current)">{{ current.inline ? '插入' : '发送' }}</button>
        </div>
      </template>
    </dialog>
  </section>
</template>

<script setup>
import { computed, ref, shallowRef, watch, nextTick, onBeforeUnmount } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { faces, faceByToken } from './catalog'
import { motionEnabled, playFace, vFace } from './render'

const props = defineProps({ account: [String, Number], saved: Boolean, disabled: Boolean })
const emit = defineEmits(['choose'])
const packs = [
  { id: 'mini', name: '经典', cover: faces[53] },
  { id: 'sun', name: '日常', cover: faces[0] },
  { id: 'cat', name: '橘猫', cover: faces[30] },
  { id: 'puff', name: '云朵', cover: faces[16] }
]
const pack = ref('mini')
const scroll = ref(null), dialog = ref(null), hero = ref(null), search = ref(null)
const zoom = ref(false), searching = ref(false), query = ref('')
const current = shallowRef(null), slides = shallowRef([])
const recent = shallowRef([]), favorites = shallowRef([])
const storageKey = name => 'im-faces-' + props.account + '-' + name
function read(name) {
  try {
    const tokens = JSON.parse(localStorage.getItem(storageKey(name)) || '[]')
    return [...new Set(tokens.map(faceByToken).filter(Boolean))]
  } catch { return [] }
}
function write(name, items) {
  try { localStorage.setItem(storageKey(name), JSON.stringify(items.map(face => face.token))) } catch { /* private mode */ }
}
watch(() => props.account, () => {
  recent.value = read('recent').slice(0, 10)
  favorites.value = read('favorites')
}, { immediate: true })
watch([pack, query], () => { scroll.value.scrollTop = 0 })

const groups = computed(() => {
  if (props.saved) return [{ title: '本机动态表情', items: favorites.value }].filter(g => g.items.length)
  const q = query.value.toLowerCase()
  if (q) return [{ title: '搜索结果', items: faces.filter(face => face.keywords.includes(q)) }].filter(g => g.items.length)
  const items = faces.filter(face => face.pack === pack.value || (pack.value === 'sun' && face.pack === 'prop'))
  if (pack.value !== 'mini') return [{ title: pack.value === 'sun' ? '日常表情 · 道具点击直发' : '点击直接发送', items, large: true }]
  return [{ title: '最近使用', items: recent.value }, { title: '所有表情', items }].filter(g => g.items.length)
})

function toggleSearch() {
  searching.value = !searching.value
  query.value = ''
  nextTick(() => search.value?.focus())
}
function pick(face) {
  if (!face || props.disabled) return
  if (dialog.value.open) dialog.value.close()
  // 连续点选时不挪动按钮，重新打开面板时再更新最近使用。
  write('recent', [face, ...read('recent').filter(item => item !== face)].slice(0, 10))
  emit('choose', face)
}
function favorite() {
  const face = current.value
  favorites.value = favorites.value.includes(face) ? favorites.value.filter(item => item !== face) : [face, ...favorites.value]
  write('favorites', favorites.value)
}
function replay() { playFace(hero.value, true) }
async function preview(face) {
  cancel()
  if (!face || props.disabled) return
  if (!dialog.value.open) {
    slides.value = [...new Set(groups.value.flatMap(g => g.items))]
    dialog.value.showModal()
  }
  current.value = face
  await nextTick()
  replay()
}
function step(dir) {
  const list = slides.value
  preview(list[(list.indexOf(current.value) + dir + list.length) % list.length])
}
function hover(event) {
  if (event.pointerType === 'mouse') playFace(event.currentTarget.firstElementChild)
}
let timer, point, suppressClick = false
function cancel() { clearTimeout(timer); point = null }
function start(event, face) {
  cancel()
  if (event.button !== 0) return
  point = { x: event.clientX, y: event.clientY }
  timer = setTimeout(() => { suppressClick = true; preview(face) }, 460)
}
function move(event) {
  if (point && Math.hypot(event.clientX - point.x, event.clientY - point.y) > 8) cancel()
}
function guardClick(event) {
  if (suppressClick && event.detail) { event.preventDefault(); event.stopPropagation(); suppressClick = false }
}
onBeforeUnmount(cancel)
</script>

<style scoped>
.face-panel { container-type:inline-size;color:var(--screen-text-primary); }
.face-panel button { cursor:pointer;display:flex;align-items:center;justify-content:center;background:none;border:0;color:inherit;padding:0;border-radius:8px;touch-action:manipulation; }
.face-panel button:disabled { opacity:.55;cursor:default; }
.face-panel button:focus-visible { outline:2px solid var(--screen-color-primary);outline-offset:-2px; }
.face-panel button[aria-pressed="true"] { background:var(--screen-color-primary-soft);color:var(--screen-color-primary); }
@media(hover:hover){ .face-panel button:hover { background:var(--screen-bg-soft); } }
.face-tools,.face-bottom,.actions { display:flex;align-items:center;padding:5px 9px;gap:4px; }
.face-tools { border-bottom:1px solid var(--screen-border-color-light); }
.face-tools button { gap:3px;flex:1;height:36px;font-size:13px;white-space:nowrap;--face-size:25px; }
.face-tools button:first-child { flex:0 0 34px; }
.face-tools input { flex:5;border-radius:9px;border:1px solid var(--screen-border-color);background:var(--screen-bg-soft);color:inherit;height:36px;min-width:0;font-size:16px;padding:0 10px; }
.face-scroll { max-height:min(325px,36dvh);overflow-y:auto;overscroll-behavior:contain;scrollbar-width:thin;padding:3px 10px 9px; }
h4,.face-empty { color:var(--screen-text-secondary);font-size:12px;font-weight:400;margin:9px 6px 6px; }
.face-grid { display:grid;grid-template-columns:repeat(10,minmax(0,1fr));gap:3px 0; }
.face-grid button { min-width:0;min-height:43px;--face-size:min(36px,9cqw);user-select:none;-webkit-touch-callout:none;touch-action:pan-y; }
.face-grid.large { grid-template-columns:repeat(4,minmax(0,1fr));gap:6px 3px; }
.face-grid.large button { flex-direction:column;--face-size:min(73px,19cqw);gap:3px;padding:3px; }
.face-grid small { color:var(--screen-text-secondary);font-size:12px; }
.face-bottom { justify-content:space-between;border-top:1px solid var(--screen-border-color-light);font-size:12px;color:var(--screen-text-secondary); }
.face-bottom button { font-size:12px;min-height:30px;padding:0 8px; }
.face-modal { margin:auto;padding:0;width:min(345px,91vw);max-height:92dvh;overflow:auto;border:1px solid var(--screen-border-color);border-radius:18px;background:var(--screen-bg-card);color:var(--screen-text-primary);box-shadow:var(--screen-shadow-elevated);text-align:center; }
.face-modal::backdrop { background:#10213a66; }
.im-face-preview { display:flex;align-items:center;justify-content:space-between;position:relative;overflow:hidden;background:var(--screen-bg-soft);height:min(272px,48dvh);padding:10px; }
.im-face-preview button { font-size:26px;width:36px;height:36px;border-radius:50%;background:var(--screen-bg-card); }
.im-face-preview .hero { margin:auto;--face-size:min(174px,31dvh,50vw);width:var(--face-size);height:var(--face-size);background:none; }
.im-face-preview .close { position:absolute;top:10px;right:10px; }
.face-modal strong { display:block;font-size:18px;padding:13px 0 2px; }
.actions { padding:14px 16px 18px;gap:10px; }
.actions button { flex:1;min-height:40px;font-size:14px;background:var(--screen-bg-soft); }
.actions button:last-child { background:var(--screen-color-primary);color:var(--screen-text-on-primary); }
@container (max-width: 425px) {
  .face-grid:not(.large) { grid-template-columns:repeat(8,minmax(0,1fr)); }
  .face-grid:not(.large) button { --face-size:min(34px,11cqw); }
  .face-tools { gap:1px;padding-inline:4px; }
  .face-tools button { font-size:12px;gap:1px;--face-size:22px; }
}
@container (max-width: 305px) { .face-tools .im-face { display:none; } }
@media(max-width:767px) { .face-scroll { max-height:min(26dvh,220px); } }
</style>
