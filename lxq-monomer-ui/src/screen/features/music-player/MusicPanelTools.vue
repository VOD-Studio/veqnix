<template>
  <Teleport v-if="dockMountEl" :to="dockMountEl">
    <button class="ib lxq-dock-button" type="button" aria-label="收起到页面边缘" title="收起到页面边缘"
            @click="emit('dock')">
      <AppIcon name="arrow-left" :size="18" />
    </button>
  </Teleport>
  <!--
    播放面板音量/音质控件：直接嵌进 kite-player 影子 DOM 里面板自带的底部按钮行 .extra
    （左「从副歌开始」、右「显示翻译」之间原本留空的一段），与原生控件同一行、同一套尺寸与配色：
      左半 = 喇叭图标（点按静音/恢复）+ 细音量条（外观照抄面板播放进度条，悬停显示圆点）
      右半 = 音质标签（当前档位，点按向上弹出四档菜单；超站点上限的档位置灰）
    不再是盖在面板上的独立浮层：随面板拖动/切歌词页淡出/空闲隐藏/沉浸模式重排全部由库自身样式带动，
    不占新空间，不遮挡任何原生控件。Vue 内容经 Teleport 渲染进影子 DOM 的挂载点，
    样式经 adoptedStyleSheets 注入影子根（文档里的 scoped 样式进不了影子 DOM）。
    移动端只保留音质（手机音量走系统按键）。迷你条上滚轮 ±5% 音量的快捷交互保留。
  -->
  <Teleport v-if="mountEl" :to="mountEl">
    <div class="lxq-vol">
      <button
        class="ib lxq-vol-btn"
        :aria-label="volume === 0 ? '取消静音' : '静音'"
        :title="volume === 0 ? '取消静音' : '静音'"
        @click="toggleMute"
      >
        <!-- 与库图标同规格：24 栅格、线宽 1.8、圆角端点 -->
        <svg
          viewBox="0 0 24 24"
          fill="none"
          stroke="currentColor"
          stroke-width="1.8"
          stroke-linecap="round"
          stroke-linejoin="round"
          aria-hidden="true"
        >
          <path d="M3.5 9.5v5h3.5l5 4v-13l-5 4z" />
          <path v-if="volume === 0" d="M16 9.5l5 5M21 9.5l-5 5" />
          <template v-else>
            <path d="M15.5 9a4 4 0 0 1 0 6" />
            <path v-if="volume > 0.5" d="M18.5 6a8 8 0 0 1 0 12" />
          </template>
        </svg>
      </button>
      <div class="lxq-vol-bar" :style="{ '--v': String(volume) }" @wheel.prevent="onBarWheel">
        <span class="lxq-vol-track"></span><span class="lxq-vol-fill"></span
        ><span class="lxq-vol-knob"><span class="lxq-vol-thumb"></span></span>
        <input
          :value="volume"
          type="range"
          min="0"
          max="1"
          step="0.01"
          aria-label="音量"
          :title="`音量 ${Math.round(volume * 100)}%`"
          @input="onVolumeInput"
        />
      </div>
    </div>
    <div v-if="!directAudio" ref="qualityEl" class="lxq-q" @keydown="onQualityKey">
      <button
        class="lxq-q-chip"
        :class="{ 'is-on': menuOpen }"
        aria-haspopup="menu"
        :aria-expanded="String(menuOpen)"
        :aria-label="`音质：${QUALITY_LABELS[shownQuality]}，点按切换`"
        @click="toggleMenu"
      >
        {{ QUALITY_LABELS[shownQuality] }}
        <svg viewBox="0 0 10 10" aria-hidden="true"><path d="M2.5 6.2L5 3.7l2.5 2.5" /></svg>
      </button>
      <div v-if="menuOpen" v-sliding-highlight="{ items: '.lxq-q-item', selected: '.lxq-q-item.is-active' }"
           class="lxq-q-menu" role="menu">
        <button
          v-for="level in menuLevels"
          :key="level"
          class="lxq-q-item"
          :class="{ 'is-active': shownQuality === level }"
          role="menuitemradio"
          :aria-checked="String(shownQuality === level)"
          :disabled="isAboveCap(level)"
          @click="pickQuality(level)"
        >
          <span class="lxq-q-name">{{ QUALITY_LABELS[level] }}</span>
          <span class="lxq-q-note">{{ isAboveCap(level) ? '未开放' : QUALITY_NOTES[level] }}</span>
          <svg class="lxq-q-check" viewBox="0 0 12 12" aria-hidden="true"><path d="M2.5 6.2l2.4 2.4 4.6-4.8" /></svg>
        </button>
      </div>
    </div>
  </Teleport>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { getPlayer } from '@violetjs/kite-player'
import { mountSlidingHighlight, vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import slidingHighlightCss from '@/shared/motion/slidingHighlight.css?inline'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import {
  QUALITY_LEVELS,
  QUALITY_LABELS,
  effectiveQuality,
  getQualityCap,
  isDirectAudioTrack,
  setPreferredQuality
} from './musicSource'

const props = defineProps({
  /** kite-player 宿主元素 */
  playerEl: { type: Object, required: true }
})
const emit = defineEmits(['dock'])

const QUALITY_NOTES = { standard: '128k', exhigh: '320k', lossless: 'FLAC', hires: '24bit' }

const mountEl = ref(null)
const dockMountEl = ref(null)
const qualityEl = ref(null)
const menuOpen = ref(false)
const volume = ref(1)
const effective = ref(effectiveQuality())
const highQuality = ref(true)
const directAudio = ref(false)

// 高音质在上、与常见播放器菜单一致
const menuLevels = [...QUALITY_LEVELS].reverse()

/** 面板封面角标（库自带的高音质开关）关掉时实际走标准音质，标签如实显示 */
const shownQuality = computed(() => (highQuality.value ? effective.value : 'standard'))

let shadowObserver = null
let disposed = false
let unsubscribe = null
let sheet = null
const queueSurfaces = [
  ['.sheet .list', { items: '.row:not(.locked)', selected: '.row.cur' }],
  ['.sheet .tabs', { items: '[role=tab]' }]
]
const queueHighlights = new Map()

function isAboveCap(level) {
  return QUALITY_LEVELS.indexOf(level) > QUALITY_LEVELS.indexOf(getQualityCap())
}

function applyVolume(value) {
  const v = Math.min(1, Math.max(0, Number(value.toFixed(2))))
  volume.value = v
  getPlayer().setVolume(v)
}

let lastAudible = 1

function toggleMute() {
  if (volume.value === 0) {
    applyVolume(lastAudible || 1)
  } else {
    lastAudible = volume.value
    applyVolume(0)
  }
}

function onVolumeInput(event) {
  applyVolume(Number(event.target.value))
}

function onBarWheel(event) {
  applyVolume(volume.value + (event.deltaY < 0 ? 0.05 : -0.05))
}

function toggleMenu() {
  effective.value = effectiveQuality()
  menuOpen.value = !menuOpen.value
}

function pickQuality(level) {
  effective.value = setPreferredQuality(level)
  // 选了档位即以菜单为准：若封面角标把高音质关了，一并打开，否则所选档位不生效
  const player = getPlayer()
  if (!player.state.highQuality) player.setHighQuality(true)
  menuOpen.value = false
}

function onQualityKey(event) {
  // 面板自身监听 Esc 收起整个面板——菜单开着时 Esc 只收菜单
  if (event.key === 'Escape' && menuOpen.value) {
    event.stopPropagation()
    menuOpen.value = false
  }
}

/** 点菜单外收起。document 捕获阶段先于目标执行，必须按事件路径判断（composedPath 可穿透 open 影子根） */
function onDocPointerDown(event) {
  if (!menuOpen.value) return
  const path = event.composedPath ? event.composedPath() : []
  if (qualityEl.value && path.includes(qualityEl.value)) return
  menuOpen.value = false
}

/** 迷你条上滚轮调音量（±5%）；面板内滚轮归库（歌词滚动），只在 .bar 上生效 */
function onHostWheel(event) {
  const path = event.composedPath ? event.composedPath() : []
  for (const el of path) {
    if (el === props.playerEl) return
    if (typeof el.matches === 'function' && el.matches('.bar')) {
      event.preventDefault()
      applyVolume(volume.value + (event.deltaY < 0 ? 0.05 : -0.05))
      return
    }
  }
}

/**
 * 保证挂载点在 .extra 里（插在「显示翻译」按钮前）并注入样式。
 * Lit 只认自己模板里的绑定位置，.extra 内没有子节点绑定，插入的节点不会被重渲染清掉；
 * 万一整块被重建，下一轮检查会把同一个挂载点（连同 Teleport 内容）搬进新的 .extra。
 */
function ensureMounted() {
  const root = props.playerEl && props.playerEl.shadowRoot
  if (!root) return
  if (sheet && !root.adoptedStyleSheets.includes(sheet)) {
    root.adoptedStyleSheets = [...root.adoptedStyleSheets, sheet]
  }
  for (const [selector, options] of queueSurfaces) {
    const element = root.querySelector(selector)
    const current = queueHighlights.get(selector)
    if (current?.element === element) {
      current.highlight.update(options)
      continue
    }
    current?.highlight.destroy()
    if (element) queueHighlights.set(selector, { element, highlight: mountSlidingHighlight(element, options) })
    else queueHighlights.delete(selector)
  }
  const barControls = root.querySelector('.bar .bar-ctl')
  if (barControls) {
    const dock = dockMountEl.value ?? document.createElement('span')
    if (dock.parentNode !== barControls) barControls.append(dock)
    if (!dockMountEl.value) dockMountEl.value = dock
  }
  const extra = root.querySelector('.stage .extra')
  if (!extra) return
  let el = mountEl.value
  if (!el) {
    el = document.createElement('div')
    el.className = 'lxq-tools'
  }
  if (el.parentNode !== extra) {
    extra.insertBefore(el, extra.querySelector('.trans-btn'))
  }
  if (!mountEl.value) mountEl.value = el
  // 面板收起或翻到歌词页（该行淡出且不可点）时收起菜单
  const kp = root.querySelector('.kp')
  const stage = root.querySelector('.stage')
  if (menuOpen.value && (!stage || stage.hidden || (kp && kp.dataset.view === 'lyrics' && !kp.hasAttribute('data-immersive')))) {
    menuOpen.value = false
  }
}

const SHEET_CSS = `${slidingHighlightCss}
.lxq-dock-button svg{width:18px;height:18px}
.sheet :is(.list,.tabs)[data-sliding-highlight]{--sliding-highlight-background:var(--kite-chip);--sliding-highlight-radius:8px}
.sheet .list[data-sliding-selected]{--sliding-selected-background:color-mix(in srgb,var(--kite-accent) 18%,transparent)}
.sheet .list[data-sliding-highlight] .row:hover{background:transparent}
.kp[data-mode=orb] .lxq-dock-button{visibility:hidden}
.bar .bar-text{right:240px}
.kp[data-device=mobile] .bar .bar-text{right:172px}
.extra .lxq-tools{flex:1;min-width:0;display:flex;align-items:center;justify-content:space-between;margin:0 4px;height:40px}
.lxq-vol{display:flex;align-items:center;min-width:0}
.lxq-vol-bar{position:relative;width:84px;height:24px;margin-left:2px;flex:none}
.lxq-vol-track,.lxq-vol-fill{position:absolute;left:0;right:0;top:10.5px;height:3px;border-radius:2px;transition:height .16s,top .16s}
.lxq-vol-track{background:#ffffff38}
.lxq-vol-fill{background:#fff;opacity:.85;transform-origin:0 50%;transform:scaleX(var(--v,1))}
.lxq-vol-knob{position:absolute;inset:0;transform:translate(calc(var(--v,1) * 100%));pointer-events:none}
.lxq-vol-thumb{position:absolute;top:6px;left:-6px;width:12px;height:12px;border-radius:50%;background:#fff;box-shadow:0 2px 6px #00000040;transform:scale(0);transition:transform .18s var(--ease)}
.lxq-vol-bar:focus-within .lxq-vol-thumb,.lxq-vol-bar:active .lxq-vol-thumb{transform:scale(1)}
@media(hover:hover){.lxq-vol-bar:hover .lxq-vol-thumb{transform:scale(1)}.lxq-vol-bar:hover .lxq-vol-track,.lxq-vol-bar:hover .lxq-vol-fill{height:5px;top:9.5px}}
.lxq-vol-bar input{position:absolute;inset:0;width:100%;height:100%;margin:0;opacity:0;cursor:pointer}
.kp[data-device=mobile] .lxq-vol{visibility:hidden}
.lxq-q{position:relative;flex:none}
.lxq-q-chip{display:inline-flex;align-items:center;gap:3px;height:22px;padding:0 6px 0 8px;border-radius:6px;border:1px solid rgba(255,255,255,.4);font-size:11px;line-height:20px;font-weight:700;letter-spacing:.02em;color:#ffffffd9;white-space:nowrap;transition:background-color .16s,border-color .16s,color .16s}
.lxq-q-chip svg{width:10px;height:10px;fill:none;stroke:currentColor;stroke-width:1.5;stroke-linecap:round;stroke-linejoin:round;transition:transform .2s var(--ease)}
.lxq-q-chip.is-on svg{transform:rotate(180deg)}
@media(hover:hover){.lxq-q-chip:hover{background:#ffffff1f;border-color:rgba(255,255,255,.6);color:#fff}}
.lxq-q-chip.is-on{background:#ffffff26;border-color:rgba(255,255,255,.6);color:#fff}
.lxq-q-menu{--sliding-highlight-background:#ffffff1a;--sliding-highlight-radius:9px;position:absolute;right:-4px;bottom:calc(100% + 10px);z-index:4;min-width:132px;padding:5px;border-radius:14px;background:rgba(24,26,34,.72);-webkit-backdrop-filter:blur(20px) saturate(1.6);backdrop-filter:blur(20px) saturate(1.6);box-shadow:0 0 0 .5px rgba(255,255,255,.14) inset,0 14px 36px -12px rgba(0,0,0,.5);transform-origin:right bottom;animation:lxq-q-in .16s var(--ease)}
@keyframes lxq-q-in{from{opacity:0;transform:translateY(4px) scale(.96)}}
.lxq-q-item{display:flex;align-items:center;width:100%;height:32px;padding:0 8px 0 10px;border-radius:9px;color:#ffffffe0;font-size:13px;text-align:left}
.lxq-q-name{flex:1}
.lxq-q-note{margin-left:10px;font-size:11px;color:#ffffff80;font-variant-numeric:tabular-nums}
.lxq-q-check{width:12px;height:12px;margin-left:8px;fill:none;stroke:currentColor;stroke-width:1.8;stroke-linecap:round;stroke-linejoin:round;opacity:0}
.lxq-q-item.is-active{color:#fff;font-weight:600}
.lxq-q-menu[data-sliding-selected]{--sliding-selected-background:#ffffff32}
.lxq-q-item.is-active .lxq-q-check{opacity:1}
.lxq-q-item[disabled]{color:#ffffff4d;cursor:default}
.lxq-q-item[disabled] .lxq-q-note{color:#ffffff40}
button:focus-visible { outline: 2px solid var(--kite-accent); outline-offset: 2px; }
:host-context(html[data-app-input]) * { scrollbar-width: none; }
:host-context(html[data-app-input]) *::-webkit-scrollbar { display: none; }
:host-context(html[data-app-input="touch"]) button:focus-visible { outline: none; }
:host-context(html[data-app-input]) .stage { border-radius: 28px; }
:host-context(html[data-app-input]) .stage .cover { border-radius: 24px; box-shadow: 0 18px 44px -10px rgba(0, 0, 0, .38); }
:host-context(html[data-app-input]) .stage .times { font-family: var(--ark-mono, ui-monospace, monospace); font-variant-numeric: tabular-nums; }
:host-context(html[data-app-input]) .sheet { border-radius: 28px 28px 0 0; }
:host([data-portal-surface]) .stage {
  color: var(--portal-text);
  background-color: var(--cloud-surface, var(--porcelain-overlay));
  border-radius: var(--cloud-radius, var(--porcelain-panel-radius));
  box-shadow: var(--portal-shadow);
}
:host([data-portal-surface]) .stage-amb {
  background: var(--cloud-surface, var(--porcelain-overlay));
}
:host([data-portal-surface]) :is(.stage-amb .amb, .stage-amb .scrim, .bq-gold, .bq-sheen, .bq-streak) {
  display: none;
}
:host([data-portal-surface]) :is(
  .stage .meta-sub, .stage .head-sub, .stage .times, .stage .extra, .stage .lyr-trans,
  .stage .tag, .stage .lt, .stage .tr, .stage .lyr-empty, .stage .mode,
  .lyrics.manual .line.cur:not(.focus) .lt, .lyrics.manual .line.cur:not(.focus) .tr
) {
  color: var(--portal-muted);
}
:host([data-portal-surface]) :is(.stage .line.cur, .stage .line.focus) :is(.lt, .tr) {
  color: var(--portal-text);
}
:host([data-portal-surface]) .stage .line.cur .u {
  background-image: linear-gradient(90deg, var(--portal-ember) 50%, var(--portal-text) 50%);
}
:host([data-portal-surface]) .stage .line.focus .u {
  color: var(--portal-text);
  background: none;
}
:host([data-portal-surface]) :is(.stage .ptrack, .stage .pchorus, .dots button, .lxq-vol-track) {
  background: var(--portal-control-border);
}
:host([data-portal-surface]) :is(
  .stage .pfill, .stage .pthumb, .lxq-vol-fill, .lxq-vol-thumb, .lyr-empty .eq i,
  .kp[data-view=cover] .dots button[data-go=cover], .kp[data-view=lyrics] .dots button[data-go=lyrics]
) {
  background: var(--portal-accent);
}
:host([data-portal-surface]) .lxq-vol-bar:focus-within {
  outline: 2px solid var(--portal-accent);
  outline-offset: 2px;
  border-radius: 6px;
}
:host([data-portal-surface]) .stage .buttons .blob .blob-shape { fill: var(--portal-primary); }
:host([data-portal-surface]) .stage .buttons .blob :is(.i-play, .i-pause) { fill: var(--portal-on-primary); }
:host([data-portal-surface]) :is(.kp[data-trans] .trans-btn, .stage .seek, .bq-label, .bq-detail) {
  color: var(--portal-ember);
  background: var(--portal-accent-soft);
  border-color: var(--portal-control-border);
}
:host([data-portal-surface]) :is(.stage .tag, .lxq-q-chip) {
  color: var(--portal-text);
  background: var(--portal-surface);
  border-color: var(--portal-control-border);
}
:host([data-portal-surface]) .lxq-q-chip:is(:hover, .is-on) {
  color: var(--portal-ember);
  background: var(--portal-accent-soft);
  border-color: var(--portal-accent);
}
:host([data-portal-surface]) .lxq-q-menu {
  --sliding-highlight-background: var(--cloud-bg, var(--porcelain-hover));
  --sliding-selected-background: var(--portal-accent-soft);
  background: var(--cloud-surface, var(--porcelain-overlay));
  border: 1px solid var(--portal-hairline);
  box-shadow: var(--portal-shadow);
}
:host([data-portal-surface]) .lxq-q-item { color: var(--portal-text); }
:host([data-portal-surface]) .lxq-q-item.is-active { color: var(--portal-ember); }
:host([data-portal-surface]) :is(.lxq-q-note, .lxq-q-item[disabled], .lxq-q-item[disabled] .lxq-q-note) {
  color: var(--portal-muted);
}
@media (pointer: coarse) {
  .bar-ctl .ib, .bar-ctl .blob, .stage .close, .sheet .close-queue, .lxq-q-chip, .lxq-q-item {
    min-width:44px;
    min-height:44px;
  }
  .kp[data-device=mobile] { --bar-h:64px; }
  .kp[data-device=mobile] .bar-ctl { top:10px;gap:2px; }
  .kp[data-device=mobile] .bar .bar-text { right:196px; }
  .kp[data-device=desktop] .bar .bar-text { right:252px; }
}
@media (prefers-reduced-motion: reduce) {
  .lxq-q-menu { animation:none; }
  .lxq-q-chip, .lxq-q-chip svg, .lxq-q-item { transition:none; }
}
`

onMounted(async () => {
  const host = props.playerEl
  if (!host) return
  try {
    sheet = new CSSStyleSheet()
    sheet.replaceSync(SHEET_CSS)
  } catch {
    sheet = null
  }
  const player = getPlayer()
  volume.value = player.state.volume ?? 1
  highQuality.value = player.state.highQuality !== false
  directAudio.value = isDirectAudioTrack(player.state.current)
  unsubscribe = player.subscribe((state, prev) => {
    if (state.volume !== prev.volume) volume.value = state.volume
    if (state.highQuality !== prev.highQuality) highQuality.value = state.highQuality !== false
    if (state.current !== prev.current) {
      directAudio.value = isDirectAudioTrack(state.current)
      if (directAudio.value) menuOpen.value = false
    }
  })
  host.addEventListener('wheel', onHostWheel, { passive: false })
  document.addEventListener('pointerdown', onDocPointerDown, true)
  await host.updateComplete
  if (disposed || !host.shadowRoot) return
  ensureMounted()
  shadowObserver = new MutationObserver(ensureMounted)
  shadowObserver.observe(host.shadowRoot, {
    childList: true, subtree: true, attributes: true,
    attributeFilter: ['hidden', 'data-view', 'data-immersive']
  })
})

onBeforeUnmount(() => {
  disposed = true
  const host = props.playerEl
  if (host) host.removeEventListener('wheel', onHostWheel)
  document.removeEventListener('pointerdown', onDocPointerDown, true)
  shadowObserver?.disconnect()
  for (const { highlight } of queueHighlights.values()) highlight.destroy()
  queueHighlights.clear()
  if (unsubscribe) unsubscribe()
  const el = mountEl.value
  if (el && el.parentNode) el.parentNode.removeChild(el)
  dockMountEl.value?.remove()
  const root = host && host.shadowRoot
  if (root && sheet) root.adoptedStyleSheets = root.adoptedStyleSheets.filter((s) => s !== sheet)
})
</script>
