<template>
  <div class="vx-page vx-music-page" :class="{ 'has-mini': Boolean(player.currentTrack) }">
    <VxTopBar mode="detail" title="云音乐" :edge-fade="edgeFade">
      <template #actions>
        <VxGlass
          tag="button"
          type="button"
          kind="thin"
          class="vx-top-icon-btn vx-tap"
          :radius="22"
          :aria-label="searchOpen ? '关闭搜索' : '搜索歌曲'"
          @click="toggleSearch"
        >
          <VxIcon :name="searchOpen ? 'x' : 'search'" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <!-- 内联搜索框 -->
    <form v-if="searchOpen" class="vx-music-search" @submit.prevent="runSearch">
      <VxIcon name="search" :size="18" class="vx-ms-ic" />
      <input
        ref="searchInputRef"
        v-model.trim="keyword"
        type="search"
        placeholder="搜歌曲、歌手或歌单"
        class="vx-ms-input"
      />
      <button v-if="keyword" type="button" class="vx-ms-clear" @click="clearSearch">
        <VxIcon name="x" :size="16" />
      </button>
    </form>

    <!-- 服务不可用提示 -->
    <VxStateView
      v-if="serviceState === 'disabled'"
      icon="music"
      :icon-size="140"
      title="云音乐暂未开放"
      desc="稍后再来看看"
    />

    <!-- 搜索结果态 -->
    <section v-else-if="searchActive" class="vx-music-sec">
      <div v-if="searching" class="vx-skel-col">
        <div v-for="i in 5" :key="i" class="vx-skel" style="height: 58px; border-radius: 18px;"></div>
      </div>
      <p v-else-if="!searchSongs.length" class="vx-callout vx-empty-hint">没找到相关歌曲，换个词试试</p>
      <div v-else class="vx-track-list">
        <button
          v-for="s in searchSongs"
          :key="s.id"
          type="button"
          class="vx-track-row vx-tap"
          :class="{ 'is-playing': String(player.currentTrack?.id) === String(s.id) }"
          @click="playSongAndOpen(s, searchSongs)"
        >
          <img v-if="s.cover" :src="imageVariant(s.cover, 's')" alt="" class="vx-track-cov" referrerpolicy="no-referrer" />
          <div v-else class="vx-track-cov vx-track-ph"><VxGlassIcon name="music" :size="24" /></div>
          <div class="vx-track-copy">
            <strong class="vx-row-title vx-ellipsis">{{ s.name }}</strong>
            <span class="vx-caption vx-ellipsis">{{ trackSubtitle(s) }}</span>
          </div>
          <VxIcon name="play" :size="18" class="vx-track-play" />
        </button>
      </div>
    </section>

    <!-- 发现主视图（1:1 复刻 AppMusic） -->
    <template v-else>
      <div v-if="loading" class="vx-skel-col">
        <div class="vx-skel" style="height: 192px; border-radius: 28px;"></div>
        <div class="vx-skel" style="height: 168px; border-radius: 22px; margin-top: 22px;"></div>
      </div>

      <template v-else>
        <!-- 每日推荐主角卡（大日期 + 三叠封面 + 实心播放钮） -->
        <div class="vx-daily-hero">
          <div class="vx-daily-left">
            <span class="vx-daily-kicker">每日推荐</span>
            <div class="vx-daily-day">{{ todayDay }}</div>
            <div class="vx-caption">{{ todayLabel }}</div>
            <button
              type="button"
              class="vx-daily-play vx-tap"
              :disabled="!dailyPool.length"
              @click="playDailyAll"
            >
              <VxIcon name="play" :size="15" />
              <span>播放 {{ dailyPool.length || 30 }} 首</span>
            </button>
          </div>
          <div class="vx-daily-stack">
            <div
              v-for="(cov, idx) in heroCovers"
              :key="idx"
              class="vx-stack-cov"
              :class="`is-s${idx}`"
            >
              <img v-if="cov" :src="imageVariant(cov, 's')" alt="" referrerpolicy="no-referrer" />
              <div v-else class="vx-stack-ph"><VxGlassIcon name="music" :size="36" /></div>
            </div>
          </div>
        </div>

        <!-- 推荐歌单横滑 -->
        <section v-if="recommend.length" class="vx-music-sec">
          <h2 class="vx-section-title">推荐歌单</h2>
          <div class="vx-pl-strip">
            <button
              v-for="pl in recommend"
              :key="pl.id"
              type="button"
              class="vx-pl-card vx-tap"
              @click="openPlaylistSheet(pl)"
            >
              <div class="vx-pl-cov">
                <img v-if="pl.cover" :src="imageVariant(pl.cover)" alt="" loading="lazy" referrerpolicy="no-referrer" />
                <div v-else class="vx-stack-ph"><VxGlassIcon name="music" :size="40" /></div>
              </div>
              <div class="vx-row-title vx-ellipsis">{{ pl.name }}</div>
              <div class="vx-caption">{{ pl.trackCount != null ? `${pl.trackCount} 首` : (pl.creator || '精选歌单') }}</div>
            </button>
          </div>
        </section>

        <!-- 大家在搜（双列编号） -->
        <section v-if="hotKeywords.length" class="vx-music-sec">
          <h2 class="vx-section-title">大家在搜</h2>
          <div class="vx-hot-grid">
            <button
              v-for="(item, idx) in hotKeywords.slice(0, 6)"
              :key="item.keyword"
              type="button"
              class="vx-hot-item vx-tap"
              @click="quickSearch(item.keyword)"
            >
              <span class="vx-hot-rank" :class="{ 'is-top': idx < 3 }">{{ idx + 1 }}</span>
              <span class="vx-row-title vx-ellipsis">{{ item.keyword }}</span>
            </button>
          </div>
        </section>

        <!-- 最近分享过（合入分支 feat/im-recent-music） -->
        <section v-if="recentShares.length" class="vx-music-sec">
          <h2 class="vx-section-title">最近分享过</h2>
          <div class="vx-track-list">
            <button
              v-for="item in recentShares"
              :key="`${item.trackId}-${item.msgId}`"
              type="button"
              class="vx-track-row vx-tap"
              @click="playSharedTrack(item)"
            >
              <div class="vx-track-cov vx-track-ph"><VxGlassIcon name="music" :size="24" /></div>
              <div class="vx-track-copy">
                <strong class="vx-row-title vx-ellipsis">{{ item.title || '未命名歌曲' }}</strong>
                <span class="vx-caption vx-ellipsis">
                  {{ item.sharerName ? `${item.sharerName}分享` : '聊天分享' }}
                  <template v-if="item.artist"> · {{ item.artist }}</template>
                  <template v-if="item.duration"> · {{ item.duration }}</template>
                </span>
              </div>
              <VxIcon name="play" :size="18" class="vx-track-play" />
            </button>
          </div>
        </section>

        <!-- 音乐平台账号状态卡 -->
        <section v-if="auth.isLoggedIn && account" class="vx-music-sec">
          <button type="button" class="vx-card vx-acct-card vx-tap" @click="accountSheet = true">
            <VxAvatar :src="account.avatarUrl" :name="account.nickname || '音乐'" :size="42" />
            <div class="vx-track-copy">
              <strong class="vx-row-title">
                {{ account.bound ? (account.nickname || `已绑定${account.providerName || '音乐账号'}`) : `绑定${account.providerName || '音乐平台'}账号` }}
              </strong>
              <span class="vx-caption">
                {{ account.bound ? (account.status === '2' ? '登录已失效，点此重新扫码' : '已同步歌单与每日推荐') : '扫码解锁每日推荐、我的歌单与会员曲目' }}
              </span>
            </div>
            <VxIcon name="chevron-right" :size="18" class="vx-sub-ic" />
          </button>
        </section>
      </template>
    </template>

    <!-- 底部悬浮迷你播放器（AppMusic 1:1 复刻） -->
    <div v-if="player.currentTrack" class="vx-mini-dock">
      <VxGlass kind="thick" :radius="32" class="vx-mini-bar vx-tap" @click="router.push({ path: '/music', query: { player: '1' } })">
        <img
          v-if="player.currentTrack.cover"
          :src="imageVariant(player.currentTrack.cover, 's')"
          alt=""
          class="vx-mini-cov"
          referrerpolicy="no-referrer"
        />
        <div v-else class="vx-mini-cov vx-track-ph"><VxGlassIcon name="music" :size="22" /></div>
        <div class="vx-mini-copy">
          <strong class="vx-row-title vx-ellipsis">{{ player.currentTrack.name }}</strong>
          <span class="vx-caption vx-ellipsis">
            {{ player.currentTrack.artist || '云音乐' }}<template v-if="player.currentTime > 0">，听到 {{ formatDuration(player.currentTime) }}</template>
          </span>
        </div>
        <button
          type="button"
          class="vx-mini-play vx-tap"
          :aria-label="player.playing ? '暂停' : '播放'"
          @click.stop="player.togglePlay()"
        >
          <VxIcon :name="player.playing ? 'pause' : 'play'" :size="20" />
        </button>
      </VxGlass>
    </div>

    <!-- 歌单曲目抽屉 -->
    <VxSheet :open="Boolean(activePlaylist)" :title="activePlaylist?.name || '歌单'" @close="activePlaylist = null">
      <div v-if="playlistLoading" class="vx-skel-col">
        <div v-for="i in 4" :key="i" class="vx-skel" style="height: 52px; border-radius: 16px;"></div>
      </div>
      <template v-else-if="playlistTracks.length">
        <button type="button" class="vx-btn-solid" style="width: 100%; margin-bottom: 14px;" @click="playPlaylistAll">
          播放全部（{{ playlistTracks.length }} 首）
        </button>
        <div class="vx-track-list">
          <button
            v-for="s in playlistTracks"
            :key="s.id"
            type="button"
            class="vx-track-row vx-tap"
            @click="playSongAndOpen(s, playlistTracks)"
          >
            <div class="vx-track-copy">
              <strong class="vx-row-title vx-ellipsis">{{ s.name }}</strong>
              <span class="vx-caption vx-ellipsis">{{ trackSubtitle(s) }}</span>
            </div>
            <VxIcon name="play" :size="18" class="vx-track-play" />
          </button>
        </div>
      </template>
      <p v-else class="vx-callout vx-empty-hint">这个歌单暂时没有可播歌曲</p>
    </VxSheet>

    <!-- 音乐账号扫码绑定面板 -->
    <VxSheet :open="accountSheet" :title="`${account?.providerName || '音乐平台'}账号`" @close="closeAccountSheet">
      <div v-if="qrData" class="vx-qr-box">
        <img v-if="qrSrc" :src="qrSrc" alt="扫码登录二维码" class="vx-qr-img" />
        <p class="vx-callout" style="color: var(--ink);">{{ qrMsg }}</p>
        <p class="vx-caption">打开客户端扫一扫即可完成绑定</p>
        <button v-if="qrStatus === 'EXPIRED'" type="button" class="vx-btn-soft sm" @click="startQrBind">刷新二维码</button>
      </div>
      <div v-else class="vx-acct-actions">
        <p class="vx-callout" style="color: var(--sub); margin: 0 0 16px;">
          {{ account?.bound ? `当前已绑定：${account.nickname || '音乐用户'}` : '绑定后可收听个人每日推荐与歌单，凭据仅加密保存在服务端。' }}
        </p>
        <button
          v-if="!account?.bound || account?.status === '2'"
          type="button"
          class="vx-btn-solid"
          style="width: 100%;"
          :disabled="acctBusy || !account?.bindable"
          @click="startQrBind"
        >
          {{ acctBusy ? '正在生成二维码…' : '扫码绑定账号' }}
        </button>
        <template v-else>
          <button type="button" class="vx-btn-soft lg" style="width: 100%;" :disabled="acctBusy" @click="doRefreshAccount">刷新登录状态</button>
          <button type="button" class="vx-btn-soft lg" style="width: 100%; color: var(--err);" :disabled="acctBusy" @click="doUnbindAccount">解除绑定</button>
        </template>
      </div>
    </VxSheet>
  </div>
</template>

<script setup>
import { computed, nextTick, onBeforeUnmount, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { imageVariant } from '@/utils/imageVariant'
import { useAuthStore } from '@/screen/app/store/auth'
import {
  checkMusicQrcode,
  createMusicQrcode,
  fetchDailySongs,
  fetchHotKeywords,
  fetchMusicAccount,
  fetchNewSongs,
  fetchPlayerPlaylist,
  fetchRecommendPlaylists,
  refreshMusicAccount,
  searchMusic,
  unbindMusicAccount
} from '@/screen/entities/music/api'
import { fetchRecentImMusicShares } from '../api'
import { useVeqnixPlayerStore } from '../store/veqnixPlayer'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxStateView from '../components/VxStateView.vue'
import VxSheet from '../components/VxSheet.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const router = useRouter()
const auth = useAuthStore()
const player = useVeqnixPlayerStore()

const loading = ref(true)
const serviceState = ref('available')
const account = ref(null)
const dailySongs = ref([])
const newSongs = ref([])
const recommend = ref([])
const hotKeywords = ref([])
const recentShares = ref([])

const searchOpen = ref(false)
const keyword = ref('')
const searching = ref(false)
const searchActive = ref(false)
const searchSongs = ref([])
const searchInputRef = ref(null)

const activePlaylist = ref(null)
const playlistTracks = ref([])
const playlistLoading = ref(false)

const accountSheet = ref(false)
const acctBusy = ref(false)
const qrData = ref(null)
const qrStatus = ref('WAITING')
const qrMsg = ref('')
let qrTimer = null

const now = new Date()
const todayDay = now.getDate()
const todayLabel = `${now.getMonth() + 1} 月，星期${['日', '一', '二', '三', '四', '五', '六'][now.getDay()]}`

const dailyPool = computed(() => dailySongs.value.length ? dailySongs.value : newSongs.value)
const heroCovers = computed(() => {
  const fromPool = dailyPool.value.map((s) => s.cover).filter(Boolean)
  const fromRec = recommend.value.map((p) => p.cover).filter(Boolean)
  const merged = [...fromPool, ...fromRec]
  return [merged[0] || '', merged[1] || '', merged[2] || '']
})

const qrSrc = computed(() => {
  const img = qrData.value?.qrImage
  if (!img) return ''
  return img.startsWith('data:') ? img : `data:image/png;base64,${img}`
})

function trackSubtitle(s) {
  const artist = s.artist || (Array.isArray(s.artists) ? s.artists.map((a) => a.name).join(' / ') : '')
  return [artist, s.album].filter(Boolean).join(' · ') || '单曲'
}

function formatDuration(sec) {
  const s = Math.max(0, Math.floor(sec || 0))
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`
}

function toggleSearch() {
  searchOpen.value = !searchOpen.value
  if (searchOpen.value) {
    nextTick(() => searchInputRef.value?.focus())
  } else {
    clearSearch()
  }
}

function clearSearch() {
  keyword.value = ''
  searchActive.value = false
  searchSongs.value = []
}

function quickSearch(kw) {
  searchOpen.value = true
  keyword.value = kw
  runSearch()
}

async function runSearch() {
  if (!keyword.value) return
  searchActive.value = true
  searching.value = true
  try {
    const res = await searchMusic({ keyword: keyword.value, type: 'song', limit: 30, offset: 0 })
    searchSongs.value = res?.songs || []
  } catch (err) {
    feedback.error(err?.message || '搜索失败')
  } finally {
    searching.value = false
  }
}

function playSongAndOpen(song, list) {
  player.playTrack(song, list)
  router.push({ path: '/music', query: { player: '1' } })
}

function playDailyAll() {
  if (!dailyPool.value.length) return
  playSongAndOpen(dailyPool.value[0], dailyPool.value)
}

function playSharedTrack(item) {
  const song = {
    id: item.trackId,
    name: item.title,
    artist: item.artist,
    cover: ''
  }
  const queue = recentShares.value.map((x) => ({ id: x.trackId, name: x.title, artist: x.artist, cover: '' }))
  playSongAndOpen(song, queue)
}

async function openPlaylistSheet(pl) {
  activePlaylist.value = pl
  playlistTracks.value = []
  playlistLoading.value = true
  try {
    const res = await fetchPlayerPlaylist(pl.id)
    playlistTracks.value = res?.tracks || res?.songs || []
  } catch (err) {
    feedback.error(err?.message || '歌单加载失败')
  } finally {
    playlistLoading.value = false
  }
}

function playPlaylistAll() {
  if (!playlistTracks.value.length) return
  const tracks = playlistTracks.value
  activePlaylist.value = null
  playSongAndOpen(tracks[0], tracks)
}

function stopQrPoll() {
  if (qrTimer) clearTimeout(qrTimer)
  qrTimer = null
}

function closeAccountSheet() {
  stopQrPoll()
  qrData.value = null
  accountSheet.value = false
}

async function startQrBind() {
  acctBusy.value = true
  stopQrPoll()
  try {
    qrData.value = await createMusicQrcode(account.value?.provider)
    qrStatus.value = 'WAITING'
    qrMsg.value = `请使用${account.value?.providerName || '音乐'}客户端扫码`
    qrTimer = setTimeout(pollQr, 2000)
  } catch (err) {
    feedback.error(err?.message || '生成二维码失败')
  } finally {
    acctBusy.value = false
  }
}

async function pollQr() {
  const ticket = qrData.value
  if (!ticket) return
  try {
    const res = await checkMusicQrcode(ticket.key, account.value?.provider)
    if (qrData.value !== ticket) return
    qrStatus.value = res.status
    qrMsg.value = res.message || qrMsg.value
    if (res.status === 'CONFIRMED') {
      account.value = res.account
      feedback.success('绑定成功')
      closeAccountSheet()
      load()
      return
    }
    if (res.status === 'EXPIRED') return
  } catch { /* retry */ }
  if (qrData.value === ticket) qrTimer = setTimeout(pollQr, 2000)
}

async function doRefreshAccount() {
  acctBusy.value = true
  try {
    account.value = await refreshMusicAccount(account.value?.provider)
    feedback.success('登录状态已刷新')
  } catch (err) {
    feedback.error(err?.message || '刷新失败')
  } finally {
    acctBusy.value = false
  }
}

async function doUnbindAccount() {
  acctBusy.value = true
  try {
    await unbindMusicAccount(account.value?.provider)
    account.value = { ...account.value, bound: false, nickname: null, avatarUrl: null }
    feedback.success('已解绑')
    closeAccountSheet()
  } catch (err) {
    feedback.error(err?.message || '解绑失败')
  } finally {
    acctBusy.value = false
  }
}

async function load() {
  loading.value = true
  try {
    if (auth.isLoggedIn) {
      const acct = await fetchMusicAccount().catch(() => null)
      account.value = acct
      if (acct && acct.serviceEnabled === false) {
        serviceState.value = 'disabled'
        return
      }
      const [hotRes, recRes, newRes, dailyRes, shareRes] = await Promise.allSettled([
        fetchHotKeywords(),
        fetchRecommendPlaylists(10),
        fetchNewSongs(16),
        acct?.bound && acct.status === '0' ? fetchDailySongs() : Promise.resolve([]),
        fetchRecentImMusicShares(12)
      ])
      hotKeywords.value = hotRes.status === 'fulfilled' ? (hotRes.value || []) : []
      recommend.value = recRes.status === 'fulfilled' ? (recRes.value || []) : []
      newSongs.value = newRes.status === 'fulfilled' ? (newRes.value || []) : []
      dailySongs.value = dailyRes.status === 'fulfilled' ? (dailyRes.value || []) : []
      recentShares.value = shareRes.status === 'fulfilled' ? (shareRes.value || []) : []
      player.loadLikes()
    }
  } finally {
    loading.value = false
  }
}

onMounted(load)
onBeforeUnmount(stopQrPoll)
</script>

<style scoped>
.vx-music-page.has-mini {
  padding-bottom: calc(var(--vx-safe-bottom) + 112px);
}

.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-music-search {
  display: flex;
  align-items: center;
  gap: 8px;
  height: 46px;
  padding: 0 14px;
  border-radius: 23px;
  background: var(--fill);
  margin-bottom: 18px;
}

.vx-ms-ic, .vx-ms-clear {
  color: var(--sub);
}

.vx-ms-input {
  flex: 1;
  min-width: 0;
  font-size: 15px;
  color: var(--ink);
}

.vx-skel-col {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

/* 每日推荐 Hero 卡 */
.vx-daily-hero {
  position: relative;
  overflow: hidden;
  border-radius: 30px;
  padding: 20px;
  background: linear-gradient(135deg, var(--own), var(--btn));
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  min-height: 196px;
}

.vx-daily-left {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  z-index: 2;
}

.vx-daily-kicker {
  font-size: 13px;
  font-weight: 600;
  color: var(--on);
}

.vx-daily-day {
  font-size: 46px;
  line-height: 52px;
  font-weight: 800;
  letter-spacing: -0.04em;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
  margin-top: 2px;
}

.vx-daily-play {
  margin-top: 16px;
  height: 38px;
  padding: 0 16px;
  border-radius: 19px;
  background: var(--brand);
  color: var(--onbrand);
  font-size: 14px;
  font-weight: 600;
  display: inline-flex;
  align-items: center;
  gap: 6px;
}

.vx-daily-stack {
  position: relative;
  width: 156px;
  height: 136px;
  flex: none;
}

.vx-stack-cov {
  position: absolute;
  width: 112px;
  height: 112px;
  border-radius: 22px;
  overflow: hidden;
  box-shadow: 0 12px 26px rgba(10, 18, 32, 0.22);
  background: var(--card);
}

.vx-stack-cov img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-stack-cov.is-s0 {
  left: 0;
  top: 10px;
  z-index: 3;
  transform: rotate(-5deg);
}

.vx-stack-cov.is-s1 {
  left: 26px;
  top: 14px;
  z-index: 2;
  transform: rotate(3deg);
  opacity: 0.9;
}

.vx-stack-cov.is-s2 {
  left: 48px;
  top: 20px;
  z-index: 1;
  transform: rotate(10deg);
  opacity: 0.78;
}

.vx-stack-ph {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--card);
}

.vx-music-sec {
  margin-top: 26px;
}

.vx-pl-strip {
  display: flex;
  gap: 14px;
  overflow-x: auto;
  scrollbar-width: none;
  margin: 0 -20px;
  padding: 0 20px;
}
.vx-pl-strip::-webkit-scrollbar { display: none; }

.vx-pl-card {
  flex: none;
  width: 148px;
  text-align: left;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.vx-pl-cov {
  width: 148px;
  height: 148px;
  border-radius: 24px;
  overflow: hidden;
  background: var(--fill);
  box-shadow: var(--vx-shadow-card);
}

.vx-pl-cov img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-hot-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 14px 16px;
}

.vx-hot-item {
  display: flex;
  align-items: center;
  gap: 12px;
  min-height: 36px;
  text-align: left;
}

.vx-hot-rank {
  width: 18px;
  font-size: 16px;
  font-weight: 700;
  color: var(--sub);
  font-variant-numeric: tabular-nums;
}

.vx-hot-rank.is-top {
  color: var(--on);
}

.vx-track-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.vx-track-row {
  width: 100%;
  padding: 8px 0;
  display: flex;
  align-items: center;
  gap: 12px;
  text-align: left;
}

.vx-track-row.is-playing .vx-row-title {
  color: var(--on);
}

.vx-track-cov {
  width: 48px;
  height: 48px;
  border-radius: 14px;
  object-fit: cover;
  flex: none;
  background: var(--fill);
}

.vx-track-ph {
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--own);
}

.vx-track-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.vx-track-play {
  color: var(--sub);
  flex: none;
}

.vx-acct-card {
  width: 100%;
  padding: 14px 16px;
  display: flex;
  align-items: center;
  gap: 12px;
  text-align: left;
}

.vx-sub-ic {
  color: var(--sub);
  flex: none;
}

/* 迷你播放条 */
.vx-mini-dock {
  position: fixed;
  left: 16px;
  right: 16px;
  bottom: calc(var(--vx-safe-bottom) + 14px);
  z-index: 40;
}

.vx-mini-bar {
  height: 64px;
  padding: 0 10px;
  display: flex;
  align-items: center;
  gap: 12px;
  cursor: pointer;
}

.vx-mini-cov {
  width: 44px;
  height: 44px;
  border-radius: 50%;
  object-fit: cover;
  flex: none;
}

.vx-mini-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.vx-mini-play {
  width: 44px;
  height: 44px;
  border-radius: 50%;
  background: var(--brand);
  color: var(--onbrand);
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
}

.vx-ellipsis {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-empty-hint {
  text-align: center;
  color: var(--sub);
  padding: 28px 0;
}

.vx-qr-box {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 10px;
  text-align: center;
}

.vx-qr-img {
  width: 196px;
  height: 196px;
  border-radius: 18px;
  background: #fff;
  padding: 8px;
}

.vx-acct-actions {
  display: flex;
  flex-direction: column;
  gap: 10px;
}
</style>
