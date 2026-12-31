<template>
  <!-- 门户云音乐：搜索/发现/我的（每日推荐、我的歌单）；点歌进全局悬浮播放器 -->
  <section class="music-page page-container" v-swipe-tabs="'.music-page__tabs'">
    <header class="music-page__head">
      <div>
        <h1>云音乐<InkSeal v-if="yundu" text="乐" :size="28" /><CloudGlyph v-else-if="cloud" name="music" :size="43" /><span v-else aria-hidden="true">.</span></h1>
      </div>
      <form class="music-page__search" data-search-field role="search" @submit.prevent="runSearch(true)">
        <AppIcon name="search" :size="16" />
        <input v-model.trim="keyword" type="search" maxlength="100" placeholder="搜索歌曲、歌手、歌单" aria-label="搜索音乐" />
        <select v-model="searchType" aria-label="搜索类型" @change="keyword && runSearch(true)">
          <option value="song">单曲</option>
          <option value="playlist">歌单</option>
        </select>
        <button type="submit" :disabled="!keyword || serviceState !== 'available'">搜索</button>
      </form>
    </header>

    <YunduArt v-if="yundu && serviceState !== 'available'" scene="guqin" class="yd-music-empty" />
    <div v-if="serviceState === 'loading'" class="music-page__notice" role="status">正在加载云音乐…</div>
    <div v-else-if="serviceState === 'disabled'" class="music-page__notice">云音乐服务暂未开放，请稍后再来。</div>
    <div v-else-if="serviceState === 'error'" class="music-page__notice" role="alert">
      暂时无法加载云音乐。<button type="button" class="music-page__more" @click="loadMusicPage">重试</button>
    </div>
    <template v-else>
      <div class="music-page__layout">
        <aside class="music-page__playing" aria-label="播放器和音乐账号">
          <MusicNowPlaying />
          <details ref="accountDetails" class="music-page__account" :open="yundu ? showAccountBinding : !cloud || !startCompact || showAccountBinding">
            <summary>
              <AppAvatar v-if="yundu && auth.isLoggedIn" :name="auth.displayName" :src="auth.userInfo?.avatar" :size="30" />
              <AppIcon v-else name="music" :size="16" />
              <span>{{ account?.bound ? `已绑定${account.providerName || '音乐账号'}` : '绑定音乐平台账号' }}</span>
              <AppIcon name="chevron-down" :size="16" />
            </summary>
            <MusicAccountPanel v-model:account="account" />
          </details>
        </aside>

        <div class="music-page__library">
          <nav v-sliding-highlight="{ items: '[role=tab]', selected: '.is-active' }" class="music-page__tabs"
               aria-label="音乐分类" role="tablist">
            <button v-for="tab in tabs" :key="tab.key" type="button" role="tab" :aria-selected="activeTab === tab.key"
                    :class="{ 'is-active': activeTab === tab.key }" @click="switchTab(tab.key)">
              {{ tab.label }}
            </button>
          </nav>

          <!-- 详情视图（歌单 / 歌手）覆盖在当前标签之上，返回即回到原列表 -->
          <section v-if="detail" class="music-page__panel">
            <button ref="backDetailButton" type="button" class="music-page__back" @click="closeDetail">
              <AppIcon name="arrow-left" :size="14" /> {{ detailTrail.length > 1 ? '返回上一层' : '返回列表' }}
            </button>
            <div v-if="detail.kind === 'playlist'" class="music-page__detail-head">
              <img v-if="detail.data?.cover" :src="imageVariant(detail.data.cover)" alt="" referrerpolicy="no-referrer" />
              <img v-else-if="cloud && !detail.loading" src="/images/cloud/music.webp" alt="" />
              <YunduArt v-else-if="yundu" scene="guqin" class="yd-music-detail" />
              <div>
                <h2>{{ detail.data?.name || detail.title }}</h2>
                <p v-if="detail.data?.creator || detail.data?.trackCount != null">
                  <AppAvatar v-if="yundu && detail.data.creator" :name="detail.data.creator" :size="26" />
                  {{ [detail.data.creator, detail.data.trackCount != null && `${detail.data.trackCount} 首`].filter(Boolean).join(' · ') }}
                </p>
                <button type="button" class="music-page__primary" :disabled="!detail.data?.tracks?.length" @click="playAll(detail.data)">
                  <AppIcon name="play" :size="14" /> 播放全部
                </button>
              </div>
            </div>
            <h2 v-else class="music-page__section-title">{{ detail.title }} · 热门歌曲</h2>
            <div v-if="detail.loading" class="music-page__hint" role="status">加载中…</div>
            <div v-else-if="detail.error" class="music-page__hint">
              <p role="status">{{ detail.error }}</p>
              <button type="button" class="music-page__more" @click="loadDetail(detail)">重试</button>
            </div>
            <MusicTrackList v-else :tracks="detail.tracks" :like-enabled="bound" :liked-ids="likedIds"
                            @artist="openArtist" @like="toggleLike" />
          </section>

          <section v-else-if="activeTab === 'search'" class="music-page__panel">
            <div v-if="search.loading" class="music-page__hint" role="status">搜索中…</div>
            <div v-if="search.error" class="music-page__hint">
              <p role="status">{{ search.error }}</p>
              <button type="button" class="music-page__more" @click="runSearch(false)">重试搜索</button>
            </div>
            <template v-if="(!search.loading && !search.error || search.offset > 0) && search.type === 'playlist'">
              <p v-if="search.total != null" class="music-page__meta">约 {{ search.total }} 个歌单</p>
              <div class="music-page__grid">
                <PlaylistCard v-for="(pl, index) in search.playlists" :key="pl.id" v-content-arrival="index"
                              :playlist="pl" @open="openPlaylist" @play="playAll" />
              </div>
              <p v-if="!search.playlists.length" class="music-page__hint">没有找到相关歌单</p>
            </template>
            <template v-else-if="!search.loading && !search.error || search.offset > 0">
              <p v-if="search.total != null" class="music-page__meta">约 {{ search.total }} 首歌曲</p>
              <MusicTrackList :tracks="search.songs" empty-text="没有找到相关歌曲" :like-enabled="bound" :liked-ids="likedIds"
                              @artist="openArtist" @like="toggleLike" />
            </template>
            <button v-if="search.hasMore && !search.loading && !search.error" type="button" class="music-page__more"
                    @click="runSearch(false)">加载更多</button>
          </section>

          <section v-else-if="activeTab === 'discover'" class="music-page__panel">
            <div v-if="hot.length" v-sliding-highlight="{ items: 'button' }" class="music-page__chips">
              <span>热搜</span>
              <button v-for="item in hot" :key="item.keyword" type="button" @click="quickSearch(item.keyword)">{{ item.keyword }}</button>
            </div>
            <h2 class="music-page__section-title">推荐歌单</h2>
            <div v-if="discoverLoading" class="music-page__hint">加载中…</div>
            <div v-else class="music-page__grid">
              <PlaylistCard v-for="(pl, index) in recommend" :key="pl.id" v-content-arrival="index"
                            :playlist="pl" :featured="index === 0" @open="openPlaylist" @play="playAll" />
            </div>
            <h2 v-content-arrival class="music-page__section-title">新歌速递</h2>
            <MusicTrackList :tracks="newSongs" :like-enabled="bound" :liked-ids="likedIds" @artist="openArtist" @like="toggleLike" />
          </section>

          <section v-else class="music-page__panel">
            <p v-if="!bound" class="music-page__hint">绑定{{ account?.providerName || '平台' }}账号后，这里会显示你的歌单与每日推荐。</p>
            <div v-else-if="mineLoading" class="music-page__hint">加载中…</div>
            <template v-else>
              <h2 class="music-page__section-title">我的歌单<AppAvatar v-if="yundu" :name="auth.displayName" :src="auth.userInfo?.avatar" :size="30" /></h2>
              <div v-if="myPlaylists.length" class="music-page__grid">
                <PlaylistCard v-for="(pl, index) in myPlaylists" :key="pl.id" v-content-arrival="index"
                              :playlist="pl" @open="openPlaylist" @play="playAll" />
              </div>
              <p v-else class="music-page__hint">还没有歌单</p>
              <h2 class="music-page__section-title">
                每日推荐
                <button type="button" class="music-page__primary is-small" :disabled="!daily.length" @click="playDaily">
                  <AppIcon name="play" :size="12" /> 播放
                </button>
              </h2>
              <MusicTrackList :tracks="daily" empty-text="今日推荐暂不可用" like-enabled :liked-ids="likedIds"
                              @artist="openArtist" @like="toggleLike" />
            </template>
          </section>
        </div>
      </div>
    </template>
  </section>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import InkSeal from '@/screen/widgets/ink/InkSeal.vue'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import { imageVariant } from '@/utils/imageVariant'
import { vSwipeTabs } from '@/screen/shared/swipeTabs'
import { computed, defineComponent, h, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import feedback from '@/utils/feedback'
import { useRoute } from 'vue-router'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import CloudGlyph from '@/screen/widgets/CloudGlyph.vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { useThemeStore } from '@/screen/app/store/theme'
import { inApp } from '@/screen/shared/native'
import { vContentArrival } from '@/screen/features/content-motion/arrival'
import MusicAccountPanel from '@/screen/features/music/MusicAccountPanel.vue'
import MusicNowPlaying from '@/screen/features/music/MusicNowPlaying.vue'
import MusicTrackList from '@/screen/features/music/MusicTrackList.vue'
import { playPlaylist, playQueue } from '@/screen/features/music-player/musicSource'
import {
  fetchArtistTop,
  fetchDailySongs,
  fetchHotKeywords,
  fetchLikedIds,
  fetchMusicAccount,
  fetchMyPlaylists,
  fetchNewSongs,
  fetchPlayerPlaylist,
  fetchRecommendPlaylists,
  likeSong,
  searchMusic
} from '@/screen/entities/music/api'

const PAGE_SIZE = 30
const route = useRoute()
const theme = useThemeStore()
const yundu = useYundu()
const playlistScenes = ['guqin', 'boats', 'moon', 'lotus', 'willow', 'pine']
const cloud = computed(() => !inApp && theme.isCloud)
// 仅决定首次展开，后续旋转或调整窗口时保持访客的选择。
const startCompact = window.matchMedia('(max-width: 767px)').matches
const accountDetails = ref(null)
const showAccountBinding = computed(() => route.query.account === 'netease')
watch([showAccountBinding, accountDetails], ([show, details]) => {
  if (show && details) {
    details.open = true
    details.scrollIntoView({ block: 'nearest' })
  }
}, { flush: 'post' })

/** 歌单卡片：封面 + 名称，悬停出播放按钮 */
const PlaylistCard = defineComponent({
  props: {
    playlist: { type: Object, required: true },
    featured: Boolean
  },
  emits: ['open', 'play'],
  setup(props, { emit }) {
    const subtitle = computed(() => [
      props.playlist.creator,
      props.playlist.trackCount != null ? `${props.playlist.trackCount} 首` : null
    ].filter(Boolean).join(' · '))
    return () => h('article', { class: 'music-card' }, [
      h('button', {
        type: 'button', class: 'music-card__open',
        'data-music-origin': `playlist-${props.playlist.id}`,
        onClick: (event) => emit('open', props.playlist, event.currentTarget)
      }, [
        h('span', { class: 'music-card__cover' }, [
          props.playlist.cover
            ? h('img', {
              src: imageVariant(props.playlist.cover),
              alt: '', loading: 'lazy', referrerpolicy: 'no-referrer',
              'data-fx-art': props.featured ? '' : undefined
            })
            : yundu.value
              ? h(YunduArt, { scene: playlistScenes[(Number(String(props.playlist.id).slice(-2)) || 0) % playlistScenes.length], class: 'yd-playlist-art' })
              : h('span', { class: 'music-card__placeholder' }, [h(AppIcon, { name: 'music', size: 28 })])
        ]),
        h('strong', props.playlist.name),
        h('small', yundu.value && props.playlist.creator
          ? [h(AppAvatar, { name: props.playlist.creator, size: 23 }), h('span', subtitle.value)]
          : subtitle.value)
      ]),
      h('button', {
        type: 'button', class: 'music-card__play', 'aria-label': '播放歌单',
        onClick: () => emit('play', props.playlist)
      }, [h(AppIcon, { name: 'play', size: 16 })])
    ])
  }
})

const keyword = ref('')
const auth = useAuthStore()
const searchType = ref('song')
const account = ref(null)
const serviceState = ref('loading')
const activeTab = ref('discover')
const detail = ref(null)
const detailTrail = ref([])
const backDetailButton = ref(null)

const hot = ref([])
const recommend = ref([])
const newSongs = ref([])
const discoverLoading = ref(true)

const daily = ref([])
const myPlaylists = ref([])
const mineLoading = ref(false)
const mineLoaded = ref(false)
const likedIds = ref(new Set())

const search = reactive({
  loading: false, type: 'song', keyword: '', total: null,
  offset: 0, songs: [], playlists: [], hasMore: false, error: ''
})
let pageSeq = 0
let searchSeq = 0
let mineSeq = 0

const bound = computed(() => Boolean(account.value?.bound && account.value.status === '0'))
const tabs = computed(() => [
  ...(search.keyword ? [{ key: 'search', label: `搜索：${search.keyword}` }] : []),
  { key: 'discover', label: '发现' },
  { key: 'mine', label: '我的' }
])

async function loadMusicPage() {
  const seq = ++pageSeq
  serviceState.value = 'loading'
  try {
    const next = await fetchMusicAccount()
    if (seq !== pageSeq) return
    account.value = next
    serviceState.value = account.value?.serviceEnabled ? 'available' : 'disabled'
  } catch {
    if (seq === pageSeq) serviceState.value = 'error'
  }
  if (seq === pageSeq && serviceState.value === 'available') loadDiscover(seq)
}

onMounted(loadMusicPage)
onBeforeUnmount(() => { pageSeq++; mineSeq++; searchSeq++ })
watch(() => auth.sessionIdentity, () => {
  account.value = null
  likedIds.value = new Set()
  daily.value = []
  myPlaylists.value = []
  detail.value = null
  detailTrail.value = []
  activeTab.value = 'discover'
  keyword.value = ''
  mineSeq++
  searchSeq++
  Object.assign(search, { loading: false, keyword: '', total: null, offset: 0, songs: [], playlists: [], hasMore: false, error: '' })
  loadMusicPage()
})

watch(bound, (value) => {
  mineSeq++
  mineLoading.value = false
  mineLoaded.value = false
  likedIds.value = new Set()
  if (value) {
    const scope = pageSeq
    fetchLikedIds().then((ids) => {
      if (scope === pageSeq && bound.value) likedIds.value = new Set(ids || [])
    }).catch(() => {})
    if (activeTab.value === 'mine') loadMine()
  } else {
    daily.value = []
    myPlaylists.value = []
  }
})

async function loadDiscover(seq) {
  discoverLoading.value = true
  const [hotResult, recommendResult, newResult] = await Promise.allSettled([
    fetchHotKeywords(), fetchRecommendPlaylists(12), fetchNewSongs(10)
  ])
  if (seq !== pageSeq) return
  hot.value = hotResult.status === 'fulfilled' ? (hotResult.value || []).slice(0, 12) : []
  recommend.value = recommendResult.status === 'fulfilled' ? recommendResult.value || [] : []
  newSongs.value = newResult.status === 'fulfilled' ? newResult.value || [] : []
  discoverLoading.value = false
}

async function loadMine() {
  if (!bound.value || mineLoaded.value) return
  const seq = ++mineSeq
  mineLoading.value = true
  const [dailyResult, playlistResult] = await Promise.allSettled([fetchDailySongs(), fetchMyPlaylists({ limit: 60 })])
  if (seq !== mineSeq) return
  daily.value = dailyResult.status === 'fulfilled' ? dailyResult.value || [] : []
  myPlaylists.value = playlistResult.status === 'fulfilled' ? playlistResult.value?.records || [] : []
  if (dailyResult.status === 'rejected') feedback.warning(dailyResult.reason?.message || '每日推荐加载失败')
  mineLoading.value = false
  mineLoaded.value = true
  // 账号可能在服务端被判失效：重新拉取状态让面板提示重新扫码
  if (dailyResult.status === 'rejected' || playlistResult.status === 'rejected') {
    fetchMusicAccount().then((value) => { if (seq === mineSeq) account.value = value }).catch(() => {})
  }
}

function switchTab(key) {
  detail.value = null
  detailTrail.value = []
  activeTab.value = key
  if (key === 'mine') loadMine()
}

function quickSearch(value) {
  keyword.value = value
  searchType.value = 'song'
  runSearch(true)
}

async function runSearch(reset) {
  if (!(reset ? keyword.value : search.keyword) || serviceState.value !== 'available') return
  // 加载更多连点会以同一 offset 重复请求、结果重复追加
  if (!reset && search.loading) return
  detail.value = null
  detailTrail.value = []
  activeTab.value = 'search'
  if (reset) {
    Object.assign(search, { keyword: keyword.value, type: searchType.value, offset: 0, songs: [], playlists: [], total: null, hasMore: false })
  }
  const seq = ++searchSeq
  search.loading = true
  search.error = ''
  try {
    const result = await searchMusic({ keyword: search.keyword, type: search.type, limit: PAGE_SIZE, offset: search.offset })
    if (seq !== searchSeq) return
    if (search.type === 'playlist') search.playlists.push(...(result.playlists || []))
    else search.songs.push(...(result.songs || []))
    search.total = Number.isFinite(result.total) ? result.total : null
    const received = (result.playlists || []).length + (result.songs || []).length
    search.offset += received
    search.hasMore = received === PAGE_SIZE && (search.total == null || search.offset < search.total)
  } catch {
    if (seq === searchSeq) search.error = navigator.onLine ? '暂时无法完成搜索。' : '当前离线，恢复后可重试。'
  } finally {
    if (seq === searchSeq) search.loading = false
  }
}

function openPlaylist(playlist, trigger) {
  openDetail({ kind: 'playlist', id: playlist.id, title: playlist.name, data: playlist }, trigger)
}

function openArtist(artist, trigger) {
  openDetail({ kind: 'artist', id: artist.id, title: artist.name }, trigger)
}

async function openDetail(entry, trigger) {
  detailTrail.value.push({
    entry: detail.value, top: window.scrollY, origin: trigger?.dataset.musicOrigin
  })
  detail.value = { ...entry, loading: true, tracks: [], error: '' }
  loadDetail(detail.value)
  await nextTick()
  backDetailButton.value?.scrollIntoView({ block: 'start' })
  backDetailButton.value?.focus({ preventScroll: true })
}

async function closeDetail() {
  const origin = detailTrail.value.pop()
  detail.value = origin?.entry || null
  await nextTick()
  if (!origin) return
  window.scrollTo({ top: origin.top, behavior: 'instant' })
  const trigger = origin.origin
    ? document.querySelector(`[data-music-origin="${CSS.escape(origin.origin)}"]`)
    : null
  trigger?.focus({ preventScroll: true })
}

async function loadDetail(entry) {
  const scope = pageSeq
  entry.loading = true
  entry.error = ''
  try {
    if (entry.kind === 'playlist') {
      const playlist = await fetchPlayerPlaylist(entry.id)
      if (scope !== pageSeq) return
      entry.data = playlist
      entry.tracks = playlist.tracks || []
    } else {
      const tracks = await fetchArtistTop(entry.id)
      if (scope !== pageSeq) return
      entry.tracks = tracks || []
    }
  } catch {
    if (scope === pageSeq) entry.error = navigator.onLine ? '暂时无法加载歌曲。' : '当前离线，恢复后可重试。'
  } finally {
    if (scope === pageSeq) entry.loading = false
  }
}

async function playAll(playlist) {
  try {
    await playPlaylist(playlist.id)
  } catch (error) {
    if (error?.name !== 'AbortError') feedback.error(error?.message || '歌单播放失败')
  }
}

function playDaily() {
  if (!daily.value.some((track) => track.playable)) return
  playQueue(daily.value, '每日推荐')
}

async function toggleLike(track) {
  const scope = pageSeq
  const next = !likedIds.value.has(track.id)
  try {
    const result = await likeSong(track.id, next)
    if (scope !== pageSeq) return
    const ids = new Set(likedIds.value)
    if (result?.liked ?? next) ids.add(track.id)
    else ids.delete(track.id)
    likedIds.value = ids
  } catch (error) {
    if (scope === pageSeq) feedback.error(error.message || '操作失败')
  }
}
</script>

<style scoped>
.music-page { max-width: 1140px; padding-block: clamp(44px, 7vw, 92px) clamp(90px, 12vw, 156px); }
.music-page__head { display: flex; align-items: end; justify-content: space-between; gap: 22px; flex-wrap: wrap; padding-bottom: 27px; border-bottom: 1px solid var(--portal-border, var(--screen-border-color)); }
.music-page__head h1 {
  color: var(--portal-text, var(--screen-text-primary));
  font-family: var(--portal-serif, var(--screen-font-serif));
  font-size: clamp(38px, 6vw, 70px);
  font-weight: 680;
  letter-spacing: -.045em;
  line-height: 1.08;
}
.music-page__head h1 span { margin-inline-start: 4px; color: var(--portal-accent, var(--screen-color-accent)); }
.music-page__search {
  display: flex;
  align-items: center;
  gap: 8px;
  width: min(100%, 440px);
  min-height: 49px;
  padding: 3px 4px 3px 13px;
  color: var(--portal-muted, var(--screen-text-secondary));
  background: var(--portal-surface, var(--screen-bg-card));
  border: 1px solid var(--portal-border, var(--screen-border-color));
  border-radius: 999px;
}
.music-page__search:focus-within { border-color: var(--portal-accent, var(--screen-border-focus)); }
.music-page__search input { min-width: 0; flex: 1; color: var(--portal-text, var(--screen-text-primary)); background: transparent; border: 0; outline: 0; font-size: 14px; }
.music-page__search select { max-width: 82px; min-height: 40px; padding-inline: 4px; color: var(--portal-muted, var(--screen-text-secondary)); background: var(--portal-surface, var(--screen-bg-card)); border: 0; font-size: 13px; }
.music-page__search button, .music-page__primary { display: inline-flex; align-items: center; gap: 7px; min-height: 42px; padding-inline: 15px; color: var(--portal-bg, var(--screen-bg-page)); background: var(--portal-text, var(--screen-text-primary)); border: 0; border-radius: 999px; font-size: 13px; font-weight: 650; white-space: nowrap; }
.music-page__search button:disabled, .music-page__primary:disabled { opacity: .5; cursor: not-allowed; }
.music-page__search button:hover:not(:disabled), .music-page__primary:hover:not(:disabled) { background: var(--portal-accent, var(--screen-color-accent)); }
html[data-portal-theme='porcelain'] .music-page__search button,
html[data-portal-theme='porcelain'] .music-page__primary {
  color: var(--portal-accent-on);
  background: var(--portal-accent);
}
html[data-portal-theme='porcelain'] .music-page__search button:hover:not(:disabled),
html[data-portal-theme='porcelain'] .music-page__primary:hover:not(:disabled) {
  background: var(--porcelain-accent-hover);
}
.music-page__layout { display: grid; grid-template-columns: minmax(260px, .55fr) minmax(0, 1.2fr); gap: clamp(24px, 5vw, 58px); padding-top: clamp(24px, 4vw, 38px); }
.music-page__playing, .music-page__library { min-width: 0; }
.music-page__playing { padding: 0; margin: 0; background: transparent; color: inherit; font: inherit; }
.music-page__account { margin-top: 15px; border-block: 1px solid var(--portal-border, var(--screen-border-color)); }
.music-page__account summary { display: flex; align-items: center; gap: 8px; min-height: 46px; padding: 8px 2px; color: var(--portal-muted, var(--screen-text-secondary)); font-size: 13px; list-style: none; cursor: pointer; }
.music-page__account summary::-webkit-details-marker { display: none; }
.music-page__account summary > span { flex: 1; }
.music-page__account[open] summary svg:last-child { rotate: 180deg; }
.music-page__notice, .music-page__hint { padding: 24px 0; color: var(--portal-muted, var(--screen-text-secondary)); font-size: 14px; text-align: center; }
.music-page__tabs {
  --sliding-highlight-background: var(--portal-soft, var(--screen-bg-soft));
  --sliding-highlight-radius: 8px 8px 0 0;
  --sliding-selected-background: var(--portal-accent-soft);
  --sliding-selected-shadow: inset 0 -2px var(--portal-accent, var(--screen-border-focus));
  display: flex; gap: 7px; border-bottom: 1px solid var(--portal-border, var(--screen-border-color)); overflow-x: auto;
}
.music-page__tabs button { position: relative; flex: 0 0 auto; min-height: 44px; padding-inline: 8px; color: var(--portal-muted, var(--screen-text-secondary)); border: 0; font-size: 14px; font-weight: 650; cursor: pointer; }
.music-page__tabs button.is-active { color: var(--portal-text, var(--screen-text-primary)); }
.music-page__panel { min-width: 0; padding-top: 18px; }
.music-page__section-title { display: flex; align-items: center; gap: 10px; margin: 22px 0 13px; color: var(--portal-text, var(--screen-text-primary)); font-family: var(--portal-serif, var(--screen-font-serif)); font-size: clamp(20px, 2vw, 27px); font-weight: 680; }
.music-page__section-title:first-child { margin-top: 0; }
.music-page__meta { margin: 0 0 10px; color: var(--portal-muted, var(--screen-text-secondary)); font-size: 13px; }
.music-page__chips { --sliding-highlight-background: var(--portal-accent-soft); --sliding-highlight-radius: 999px; display: flex; flex-wrap: wrap; align-items: center; gap: 7px; margin-bottom: 7px; }
.music-page__chips span { color: var(--portal-muted, var(--screen-text-secondary)); font-size: 12px; font-weight: 650; }
.music-page__chips button { min-height: 32px; padding-inline: 10px; color: var(--portal-text, var(--screen-text-primary)); background: color-mix(in srgb, var(--portal-soft, var(--screen-bg-soft)) 52%, transparent); border: 1px solid var(--portal-border, var(--screen-border-color)); border-radius: 999px; font-size: 12px; }
.music-page__chips button:hover { color: var(--portal-accent, var(--screen-color-accent)); }
.music-page__grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(140px, 1fr)); gap: 14px; }
.music-page__back { display: inline-flex; align-items: center; gap: 5px; min-height: 44px; margin-bottom: 12px; padding: 0 12px; color: var(--portal-muted, var(--screen-text-secondary)); background: var(--portal-surface, var(--screen-bg-card)); border: 1px solid var(--portal-border, var(--screen-border-color)); border-radius: 999px; font-size: 13px; scroll-margin-top: calc(var(--screen-nav-height) + 10px); }
.music-page__detail-head { display: flex; align-items: center; gap: 16px; margin-bottom: 17px; }
.music-page__detail-head img { width: clamp(80px, 11vw, 140px); aspect-ratio: 1; flex: 0 0 auto; border-radius: 13px; object-fit: cover; }
.music-page__detail-head > div { min-width: 0; }
.music-page__detail-head h2 { color: var(--portal-text, var(--screen-text-primary)); font-family: var(--portal-serif, var(--screen-font-serif)); font-size: clamp(21px, 2.8vw, 32px); overflow-wrap: anywhere; }
.music-page__detail-head p { margin: 6px 0 12px; color: var(--portal-muted, var(--screen-text-secondary)); font-size: 13px; overflow-wrap: anywhere; }
.music-page__primary.is-small { min-height: 36px; font-family: var(--portal-sans, var(--screen-font-sans)); font-size: 12px; }
.music-page__more { display: block; min-height: 44px; margin: 14px auto 0; padding-inline: 16px; color: var(--portal-text, var(--screen-text-primary)); background: var(--portal-surface, var(--screen-bg-card)); border: 1px solid var(--portal-border, var(--screen-border-color)); border-radius: 999px; font-size: 13px; }
.music-page__back:hover, .music-page__more:hover { border-color: var(--portal-accent, var(--screen-border-focus)); }
.music-page :deep(.music-card) { position: relative; min-width: 0; }
.music-page :deep(.music-card__open) { display: grid; gap: 7px; width: 100%; min-width: 0; padding: 0; background: transparent; border: 0; text-align: start; cursor: pointer; }
.music-page :deep(.music-card__cover) { position: relative; display: block; aspect-ratio: 1; overflow: hidden; background: var(--portal-soft, var(--screen-bg-soft)); border: 1px solid var(--portal-border, var(--screen-border-color)); border-radius: 14px; }
.music-page :deep(.music-card__cover img) { width: 100%; height: 100%; object-fit: cover; }
.music-page :deep(.music-card__cover::after) {
  position: absolute;
  inset: 0;
  background: repeating-radial-gradient(circle at 112% 106%, transparent 0 12px, #fff8e5a6 13px, transparent 14px 17px);
  mask-image: radial-gradient(circle at 100% 100%, #000 9%, transparent 74%);
  box-shadow: inset 0 0 0 1px var(--portal-accent);
  content: '';
  opacity: 0;
  pointer-events: none;
}
.music-page :deep(.music-card__open:is(:focus-visible, :active) .music-card__cover::after) { opacity: 1; }
.music-page :deep(.music-card__open:focus-visible) { outline: 2px solid var(--portal-accent); outline-offset: 4px; }
.music-page :deep(.music-card__placeholder) { display: grid; width: 100%; height: 100%; place-items: center; color: var(--portal-accent, var(--screen-color-accent)); }
.music-page :deep(.music-card__play) { position: absolute; right: 8px; top: 8px; display: grid; width: 44px; height: 44px; place-items: center; color: var(--portal-bg, var(--screen-bg-page)); background: var(--portal-text, var(--screen-text-primary)); border: 0; border-radius: 50%; opacity: 0; transform: translateY(4px); transition: opacity .2s ease, transform .2s ease; }
.music-page :deep(.music-card:hover .music-card__play), .music-page :deep(.music-card__play:focus-visible) { opacity: 1; transform: none; }
.music-page :deep(.music-card strong) { display: -webkit-box; overflow: hidden; color: var(--portal-text, var(--screen-text-primary)); font-size: 14px; line-height: 1.5; -webkit-line-clamp: 2; -webkit-box-orient: vertical; }
.music-page :deep(.music-card small) { color: var(--portal-muted, var(--screen-text-secondary)); font-size: 12px; }

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .music-page__head {
  background-image: radial-gradient(ellipse 50% 68% at 66% 60%, color-mix(in srgb, var(--portal-muted) 9%, transparent), transparent 72%);
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .music-page__head h1 {
  font-family: var(--portal-calligraphy, 'KaiTi', 'STKaiti', 'Kaiti SC', var(--portal-serif));
  font-weight: 650;
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .music-page .music-page__search button:not(:disabled),
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .music-page .music-page__primary:not(:disabled) {
  color: var(--portal-on-primary);
  background: var(--portal-accent);
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .music-page :deep(.music-card__cover) {
  background-image: var(--portal-paper-texture, var(--screen-paper-noise, none));
  border-radius: 5px 9px 9px 5px;
  box-shadow: inset 2px 0 var(--portal-border);
}

html[data-portal-theme='tech'] .music-page :is(.music-page__head h1, .music-page__section-title, .music-page__detail-head h2) { font-family: var(--portal-sans); }
html[data-portal-theme='tech'] .music-page :is(.music-page__search, .music-page__search button, .music-page__primary, .music-page__back, .music-page__more) { border-radius: 8px; }
html[data-portal-theme='tech'] .music-page :is(.music-page__search button, .music-page__primary) {
  color: var(--portal-on-primary);
  background: var(--portal-primary);
}
html[data-portal-theme='tech'] .music-page :is(.music-page__search button, .music-page__primary):hover:not(:disabled) { background: var(--portal-primary-hover); }
html[data-portal-theme='tech'] .music-page :deep(.music-card__cover) { border-radius: 7px; }
html[data-portal-theme='tech'] .music-page :deep(.music-card__cover::after) {
  background:
    repeating-linear-gradient(0deg, transparent 0 8px, #c4f9ff43 9px, transparent 10px),
    linear-gradient(160deg, transparent 25%, #215d76a3);
  mask-image: none;
}
html[data-portal-theme='tech'] .music-page :deep(.music-card__play) {
  color: var(--portal-on-primary);
  background: var(--portal-primary);
  border-radius: 7px;
}

@media (prefers-reduced-motion: no-preference) {
  .music-page :deep(.music-card__cover img) { transition: scale 480ms var(--portal-motion-ease, ease-out); }
  .music-page :deep(.music-card__cover::after) { transition: opacity 260ms ease; }
  .music-page :deep(.music-card__open:focus-visible .music-card__cover img) { scale: 1.075; }
  .music-page :deep(.music-card__open:active .music-card__cover img) { scale: .985; }
  .music-page :deep(.music-card__open:focus-visible .music-card__cover::after) {
    animation: music-cover-mark 480ms var(--portal-motion-ease, ease-out);
  }
  .music-page__head { animation: music-header-in 270ms cubic-bezier(.2, .65, .3, 1) backwards; }
  .music-page__account[open] > :deep(.music-account) { animation: music-panel-in 195ms ease-out; }
  .music-page__panel { animation: music-paper-turn 530ms var(--portal-motion-ease, ease-out); }
  html[data-portal-theme='tech'] .music-page__panel { animation: music-module-open 410ms var(--portal-motion-ease, ease-out); }
  .music-page__tabs button { transition: color 150ms ease; }
  .music-page__account summary svg:last-child { transition: rotate 160ms ease; }
  .music-page__search button:not(:disabled):active { transform: scale(.975); }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .music-page__head { animation-duration: 390ms; }

  @keyframes music-cover-mark {
    from { clip-path: inset(100% 0 0); }
    to { clip-path: inset(0); }
  }

  @media (hover: hover) {
    .music-page :deep(.music-card__open:hover .music-card__cover::after) {
      animation: music-cover-mark 480ms var(--portal-motion-ease, ease-out);
    }
    .music-page :deep(.music-card__open:hover:not(:active) .music-card__cover img) { scale: 1.075; }
  }

  @keyframes music-header-in {
    from { opacity: .5; transform: translateY(7px); }
    to { opacity: 1; transform: translateY(0); }
  }

  @keyframes music-panel-in {
    from { opacity: .45; }
    to { opacity: 1; }
  }
  @keyframes music-paper-turn {
    from { opacity: .34; translate: 0 15px; }
    74% { opacity: 1; translate: 0 -1px; }
    to { opacity: 1; translate: 0 0; }
  }
  @keyframes music-module-open {
    from { opacity: .42; translate: -8px 0; }
    to { opacity: 1; translate: 0 0; }
  }
}

@media (max-width: 780px) {
  .music-page__layout { grid-template-columns: minmax(0, 1fr); }
  .music-page__head { align-items: start; flex-direction: column; }
  .music-page__search { width: 100%; }
}
@media (max-width: 490px) {
  .music-page__grid { grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .music-page__search button, .music-page__search select { min-height: 44px; }
  .music-page__chips button { min-height: 40px; }
}
@media (hover: none) { .music-page :deep(.music-card__play) { opacity: 1; transform: none; } }
@media (hover: hover) {
  .music-page :deep(.music-card__open:hover .music-card__cover::after) { opacity: 1; }
}
@media (prefers-reduced-motion: reduce) {
  .music-page :deep(.music-card__cover img), .music-page :deep(.music-card__play) { transition: none; transform: none; }
}

@media (max-width: 767px) {
  html.portal-shell[data-app-input] .music-page :deep(.music-card__cover) {
    background-image: none;
    border: 0;
    border-radius: 20px;
    box-shadow: var(--app-card-shadow);
  }

  html.portal-shell[data-app-input] .music-page__detail-head img {
    border-radius: 22px;
    box-shadow: var(--shadow-card);
  }

  html.portal-shell[data-app-input] .music-page__search button:not(:disabled),
  html.portal-shell[data-app-input] .music-page__primary:not(:disabled) {
    background: var(--brand);
    color: var(--onbrand);
  }
}

html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.music-page__playing,.music-page__library) {
  border: 1px solid var(--portal-border);
  border-radius: 20px;
  box-shadow: 0 4px 16px rgb(34 38 80 / 3%);
  background-color: var(--portal-surface);
}
@media(min-width: 780px) {
  html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.music-page__playing,.music-page__library) { padding: 22px 26px; }
}
</style>
