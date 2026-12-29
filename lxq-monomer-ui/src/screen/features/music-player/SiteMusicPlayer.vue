<template>
  <!--
    kite-player 全局悬浮播放器，数据源为本站 music 模块（musicSource.js）：后端自研对接各音乐平台，
    登录用户按自己绑定的账号权益播放，匿名访客只能播后台启用的站点歌单。
    注意：api 属性空串是 falsy，元素内不会自建 source，必须在元素挂载前 JS 侧 setSource。
    站点歌单为空时仍可点播；从会话点播的直链不依赖音乐平台配置。
  -->
  <kite-player v-if="ready && showPlayer" :key="identityRevision" ref="playerEl"
               class="site-music-player" :data-portal-surface="theme.isPorcelain || cloud ? '' : undefined"
               :playlists="playlists" position="left" collapse="none"
               :theme="theme.isTech || (cloud && theme.isDark) ? 'dark' : 'light'"
               :initial="compact && !restoredFromDock ? 'orb' : 'bar'"></kite-player>
  <MusicPanelTools v-if="ready && playerEl" :key="`tools-${identityRevision}`" :player-el="playerEl"
                   @dock="setDocked(true)" />
  <button v-if="ready && showFloating && docked" ref="dockEl" type="button" class="site-music-dock"
          aria-label="恢复音乐播放器" title="恢复音乐播放器" @click="setDocked(false)">
    <AppIcon name="music" :size="18" />
  </button>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import '@violetjs/kite-player/element'
import { useAuthStore } from '@/screen/app/store/auth'
import { useThemeStore } from '@/screen/app/store/theme'
import { inApp } from '@/screen/shared/native'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { createLxqMusicSource, getLxqMusicPlayer, guardIdentity, MUSIC_IDENTITY_KEY, resetMusicSource, setQualityCap } from './musicSource'
import { usePlayerDrag } from './playerDrag'
import MusicPanelTools from './MusicPanelTools.vue'

const emit = defineEmits(['expanded'])
const props = defineProps({ config: { type: Object, default: null }, suppressed: Boolean })
const auth = useAuthStore()
const theme = useThemeStore()
const cloud = computed(() => !inApp && theme.isCloud)
const ready = ref(false)
const hasTrack = ref(false)
const playlists = ref('')
const playerEl = ref(null)
const dockEl = ref(null)
const identityRevision = ref(0)
const compactQuery = window.matchMedia('(max-width: 820px)')
const compact = ref(compactQuery.matches)
const restoredFromDock = ref(false)
const showFloating = computed(() => (props.config || hasTrack.value) && !props.suppressed)
const DOCK_KEY = 'lxq:music-player-docked'
const docked = ref(false)
try {
  docked.value = localStorage.getItem(DOCK_KEY) === '1'
} catch {
  /* 存储不可用时仍可在当前页面收起。 */
}
const showPlayer = computed(() => showFloating.value && !docked.value)
// 播放器在独立 Shadow DOM 内。展开与队列共用上层空间，收起即归还给导航。
watch([playerEl, compact], ([host, mobile], _, onCleanup) => {
  const root = host?.shadowRoot
  if (!root || !mobile) return
  const sync = () => emit('expanded', Boolean(root.querySelector('.kp[data-mode="open"], .kp[data-sheet]')))
  const observer = new MutationObserver(sync)
  observer.observe(root, { childList: true, subtree: true, attributes: true, attributeFilter: ['data-mode', 'data-sheet'] })
  sync()
  onCleanup(() => {
    observer.disconnect()
    emit('expanded', false)
  })
}, { flush: 'post' })
const playerDrag = usePlayerDrag(() => playerEl.value)
// 站点歌单请求可能在布局卸载后才返回。
let disposed = false
let unsubscribePlayer

onMounted(() => {
  window.addEventListener('storage', onIdentityStorage)
  compactQuery.addEventListener('change', syncCompact)
  try {
    // 记录本次加载时的登录身份；只在身份真的变化（如标签页常驻期间重新登录）时才清队列
    guardIdentity()
    const player = getLxqMusicPlayer()
    if (!player.hasSource()) player.setSource(createLxqMusicSource())
    hasTrack.value = Boolean(player.state.current)
    unsubscribePlayer = player.subscribe((state) => { hasTrack.value = Boolean(state.current) })
    ready.value = true
    syncMusicConfig(props.config)
  } catch (error) {
    console.error('[Music] 播放器初始化失败', error)
  }
})

function syncMusicConfig(config) {
  const ids = config?.playlists || []
  playlists.value = ids.join(',')
  setQualityCap(config?.quality)
  if (ready.value && ids.length) preloadFirstPlaylist(getLxqMusicPlayer(), ids)
}

watch(() => props.config, syncMusicConfig)

// 首次进站（含匿名）没有任何曲目时预载第一张站点歌单为暂停队列：
// kite-player 的 .kp 无 data-has-track 就把迷你条 display:none——不预载则整站看不见音乐组件
async function preloadFirstPlaylist(player, ids) {
  const token = auth.token
  try {
    const state = player.state
    if (state?.current || state?.queue?.length || !ids.length) return
    const playlist = await createLxqMusicSource().playlist(String(ids[0]))
    if (!disposed && auth.token === token && playlist?.tracks?.length && !player.state?.current) {
      player.setQueue(playlist.tracks, 0, { id: playlist.id, name: playlist.name }, false)
    }
  } catch {
    /* 预载失败：迷你条保持隐藏，不影响页面其余功能 */
  }
}

// 登录态切换后按新身份重签播放地址（匿名签名的 VIP 曲目登录后才可播）；
// resetMusicSource 内部会在身份真的变化时先清掉上一个人的队列（含其签发的播放链接），
// 清空后重新预载站点歌单，迷你条不会在登出后整个消失
async function refreshMusicIdentity() {
  const changed = resetMusicSource()
  if (!ready.value) return
  if (changed) {
    playerDrag.unbind()
    // 浮层自己的已展开歌单也随账号清空，仍使用同一个播放核心。
    identityRevision.value++
  }
  preloadFirstPlaylist(getLxqMusicPlayer(), playlists.value ? playlists.value.split(',') : [])
  if (changed) {
    await bindVisiblePlayer()
  }
}

function onIdentityStorage(event) {
  if (event.key === MUSIC_IDENTITY_KEY) refreshMusicIdentity()
}

watch(() => auth.token, refreshMusicIdentity)

function syncCompact(event) {
  compact.value = event.matches
}

async function setDocked(value) {
  if (!value) restoredFromDock.value = true
  docked.value = value
  try {
    if (value) localStorage.setItem(DOCK_KEY, '1')
    else localStorage.removeItem(DOCK_KEY)
  } catch {
    /* 收起状态仍会保留在当前布局。 */
  }
  await nextTick()
  if (value) {
    dockEl.value?.focus({ preventScroll: true })
  } else {
    const host = playerEl.value
    await host?.updateComplete
    if (playerEl.value === host) host?.shadowRoot?.querySelector('.bar .disc')?.focus({ preventScroll: true })
  }
}

async function bindVisiblePlayer() {
  await nextTick()
  if (!disposed && ready.value && showPlayer.value) playerDrag.bind()
}

watch(() => ready.value && showPlayer.value, (visible) => {
  if (visible) bindVisiblePlayer()
  else playerDrag.unbind()
})

onBeforeUnmount(() => {
  disposed = true
  window.removeEventListener('storage', onIdentityStorage)
  compactQuery.removeEventListener('change', syncCompact)
  unsubscribePlayer?.()
  playerDrag.unbind()
})
</script>

<style scoped>
.site-music-player {
  --kite-accent: var(--screen-color-cinnabar);
  --kite-font: var(--screen-font-sans, system-ui);
  --kite-fg: var(--screen-text-primary);
  --kite-muted: var(--screen-text-secondary);
  --kite-sheet: var(--screen-bg-card);
  --kite-ph-bg: var(--screen-bg-soft);
  --kite-ph-fg: var(--screen-text-secondary);
  --kite-line: var(--portal-border, var(--screen-border-color));
  --kite-glass: var(--portal-surface, var(--screen-bg-card));
  --kite-sheet-glass: var(--portal-surface, var(--screen-bg-card));
  --kite-glass-rim: var(--portal-border, var(--screen-border-color));
  --kite-glass-edge: transparent;
  --kite-glass-sheen: transparent;
  --kite-glass-filter: none;
}

.site-music-player::part(bar) {
  background-color: var(--screen-bg-card);
  border: 1px solid var(--screen-border-color);
}

.site-music-dock {
  position: fixed;
  z-index: 2147482000;
  left: 0;
  bottom: calc(24px + var(--portal-dock-space, 0px) + env(safe-area-inset-bottom, 0px));
  display: grid;
  width: 38px;
  height: 44px;
  padding: 0;
  place-items: center;
  color: var(--portal-accent, var(--screen-color-cinnabar));
  background: var(--portal-surface, var(--screen-bg-card));
  border: 1px solid var(--portal-border, var(--screen-border-color));
  border-left: 0;
  border-radius: 0 12px 12px 0;
  box-shadow: var(--screen-shadow-elevated);
  cursor: pointer;
}
.site-music-dock:hover { background: var(--portal-accent-soft, var(--screen-bg-soft)); }
.site-music-dock:focus-visible { outline: 2px solid currentColor; outline-offset: 2px; }

html[data-portal-theme='tech'] .site-music-player {
  --kite-accent: var(--portal-accent);
  --kite-blob: var(--portal-primary);
  --kite-blob-icon: var(--portal-on-primary);
  --kite-chip: var(--portal-accent-soft);
}

@media (max-width: 767px) {
  .site-music-player::part(bar) { bottom: calc(12px + var(--portal-dock-space, 0px) + env(safe-area-inset-bottom, 0px)); }
  .site-music-dock { width: 44px; bottom: calc(12px + var(--portal-dock-space, 0px) + env(safe-area-inset-bottom, 0px)); }

  html.portal-shell[data-app-input] .site-music-player {
    --kite-accent: var(--brand);
    --kite-font: var(--ark-sans);
    --kite-fg: var(--ink);
    --kite-muted: var(--ink2);
    --kite-sheet: var(--sheet);
    --kite-ph-bg: var(--tile);
    --kite-ph-fg: var(--ink2);
    --kite-line: var(--divider);
    --kite-glass: var(--dock-glass);
    --kite-sheet-glass: var(--glass);
    --kite-glass-rim: var(--divider);
    --kite-glass-filter: blur(24px) saturate(1.6);
  }

  html.portal-shell[data-app-input] .site-music-player::part(bar) {
    border: 0;
    border-radius: 26px;
    box-shadow: var(--shadow-dock);
  }

  html.portal-shell[data-app-input] .site-music-dock {
    border: 0;
    border-radius: 0 20px 20px 0;
    background: var(--dock-glass);
    color: var(--brand);
    box-shadow: var(--shadow-dock);
  }
}

@media (prefers-reduced-motion: reduce) {
  .site-music-player::part(bar),
  .site-music-player::part(panel),
  .site-music-player::part(queue) { animation: none; transition: none; }
}
</style>
