<template>
  <div class="vx-page is-inner vx-search-page">
    <!-- 顶部返回 + 液态玻璃搜索框（严格复刻 AppSearch） -->
    <header class="vx-search-bar">
      <VxGlass tag="button" type="button" class="vx-s-back vx-tap" :radius="23" aria-label="返回" @click="handleBack">
        <VxIcon name="chevron-left" :size="24" />
      </VxGlass>
      <VxGlass class="vx-s-pill" :radius="23">
        <div class="vx-s-pill-inner">
          <VxIcon name="search" :size="20" class="vx-s-ic" />
          <input
            ref="inputRef"
            v-model="keyword"
            type="search"
            enterkeyhint="search"
            placeholder="搜人、帖子、聊天、歌、职位"
            aria-label="全局搜索"
            @keydown.enter.prevent="runSearch(true)"
          />
          <button v-if="keyword" type="button" class="vx-s-clear" aria-label="清空" @click="clearInput">
            <VxIcon name="circle-x" :size="20" />
          </button>
        </div>
      </VxGlass>
    </header>

    <!-- 分类筛选胶囊 -->
    <div class="vx-chips vx-search-chips" role="tablist" aria-label="搜索分类">
      <button
        v-for="tab in scopes"
        :key="tab.key"
        type="button"
        class="vx-chip is-card"
        :class="{ 'is-active': scope === tab.key }"
        @click="scope = tab.key"
      >
        {{ tab.label }}
      </button>
    </div>

    <!-- 空输入：最近搜过 -->
    <div v-if="!trimmed" class="vx-recent">
      <div v-if="recents.length" class="vx-sec-head">
        <h2>最近搜过</h2>
        <button type="button" @click="clearOpen = true">清空</button>
      </div>
      <div v-if="recents.length" class="vx-recent-tags">
        <button
          v-for="w in recents"
          :key="w"
          type="button"
          class="vx-chip is-card"
          @click="pickRecent(w)"
        >
          {{ w }}
        </button>
      </div>
      <div v-else class="vx-recent-empty">
        <VxGlassIcon name="home" :size="108" />
        <p class="vx-callout" style="color: var(--sub); margin-top: 14px;">输入关键词，一次找齐站内所有内容</p>
      </div>
    </div>

    <!-- 首次加载骨架（保留已有结果时不闪烁骨架） -->
    <div v-else-if="loading && !hasAnyResult && !searchError" class="vx-search-loading">
      <div class="vx-skel" style="height: 164px; border-radius: 24px;"></div>
      <div class="vx-skel" style="height: 64px; border-radius: 20px;"></div>
      <div class="vx-skel" style="height: 64px; border-radius: 20px;"></div>
    </div>

    <!-- 网络或服务错误态 -->
    <VxStateView
      v-else-if="searchError && !hasAnyResult"
      icon="cloud"
      :icon-size="140"
      title="搜索暂时不可用"
      :desc="searchError"
      primary-label="重新搜索"
      @primary="runSearch(false)"
    />

    <!-- 没找到 -->
    <VxStateView
      v-else-if="!loading && !hasAnyResult"
      icon="chat"
      :icon-size="140"
      title="没找到相关内容"
      desc="换个词试试，或者去论坛发一帖问问大家"
      primary-label="去论坛看看"
      @primary="router.push('/forum')"
    />

    <!-- 有结果（后台刷新期间保持旧结果可见） -->
    <div v-else class="vx-results" :class="{ 'is-refreshing': loading }">
      <!-- 帖子 -->
      <section v-if="showSection('posts') && results.posts.length" class="vx-res-sec">
        <div v-if="scope === 'all'" class="vx-sec-head"><h2>帖子</h2></div>
        <button
          v-for="(post, idx) in results.posts"
          :key="post.postId"
          type="button"
          class="vx-post-hit vx-tap vx-contain-item"
          :class="{ 'is-hero': idx === 0 && postCover(post) }"
          @click="router.push(`/forum/${post.postId}`)"
        >
          <img
            v-if="idx === 0 && postCover(post)"
            :src="postCover(post)"
            alt=""
            class="vx-post-hit-img"
            loading="lazy"
            decoding="async"
          />
          <div class="vx-post-hit-title" v-html="highlight(post.title)"></div>
          <div class="vx-caption">{{ postAuthorName(post) }}的帖子，{{ post.commentCount || 0 }} 条评论</div>
        </button>
      </section>

      <!-- 人 -->
      <section v-if="showSection('people') && results.people.length" class="vx-res-sec">
        <div class="vx-sec-head"><h2>人</h2></div>
        <div class="vx-group-card">
          <button
            v-for="u in results.people"
            :key="u.userId"
            type="button"
            class="vx-hit-row vx-tap vx-contain-item"
            @click="router.push(`/moments/${u.userId}`)"
          >
            <VxAvatar :src="u.avatar" :name="remarks.contactNameOf(u)" :size="44" />
            <div class="vx-hit-copy">
              <div class="vx-row-title" v-html="highlight(remarks.contactNameOf(u))"></div>
              <div class="vx-caption">{{ u.signature || u.userName }}</div>
            </div>
            <VxIcon name="chevron-right" :size="18" class="vx-sub-ic" />
          </button>
        </div>
      </section>

      <!-- 聊天里提到过（/api/im/messages/search/global，对应 ImSearchHitVO） -->
      <section v-if="showSection('chats') && results.chats.length" class="vx-res-sec">
        <div class="vx-sec-head"><h2>聊天里提到过</h2></div>
        <div class="vx-chat-hits">
          <button
            v-for="hit in results.chats"
            :key="`${hit.groupId ? 'g' : 'd'}-${hit.msgId || hit.messageId}`"
            type="button"
            class="vx-hit-row vx-tap vx-contain-item"
            @click="openChatHit(hit)"
          >
            <VxAvatar
              :src="hit.conversationAvatar || hit.senderAvatar"
              :name="chatName(hit)"
              :size="44"
            />
            <div class="vx-hit-copy">
              <div class="vx-hit-top">
                <span class="vx-row-title">{{ chatName(hit) }}</span>
                <span class="vx-caption">{{ shortTime(hit.sendTime || hit.createTime) }}</span>
              </div>
              <div class="vx-callout vx-hit-snippet" v-html="highlight(formatChatSnippet(hit))"></div>
            </div>
          </button>
        </div>
      </section>

      <!-- 歌 -->
      <section v-if="showSection('music') && results.music.length" class="vx-res-sec">
        <div class="vx-sec-head"><h2>歌</h2></div>
        <div class="vx-music-hits">
          <div
            v-for="song in results.music"
            :key="song.id"
            class="vx-card vx-song-hit vx-tap vx-contain-item"
            @click="openSong(song)"
          >
            <img
              v-if="songCover(song)"
              :src="songCover(song)"
              alt=""
              class="vx-song-cover"
              loading="lazy"
              decoding="async"
            />
            <div v-else class="vx-song-cover vx-song-fallback">
              <VxGlassIcon name="music" :size="28" />
            </div>
            <div class="vx-hit-copy">
              <div class="vx-row-title" v-html="highlight(song.title || song.name)"></div>
              <div class="vx-caption">{{ songArtists(song) }}</div>
            </div>
            <button type="button" class="vx-play-circle" aria-label="播放" @click.stop="playSong(song)">
              <VxIcon :name="vxPlayer.currentTrack?.id === song.id && vxPlayer.playing ? 'pause' : 'play'" :size="18" />
            </button>
          </div>
        </div>
      </section>

      <!-- 职位 -->
      <section v-if="showSection('jobs') && results.jobs.length" class="vx-res-sec">
        <div class="vx-sec-head"><h2>职位</h2></div>
        <div class="vx-job-hits">
          <button
            v-for="job in results.jobs"
            :key="job.id"
            type="button"
            class="vx-card vx-job-hit vx-tap vx-contain-item"
            @click="router.push(`/job/${job.id}`)"
          >
            <div class="vx-hit-copy">
              <div class="vx-row-title" v-html="highlight(job.name)"></div>
              <div class="vx-caption">{{ [job.company, job.city, job.category].filter(Boolean).join(' · ') }}</div>
            </div>
            <span class="vx-job-sal">{{ job.salaryRange }}</span>
          </button>
        </div>
      </section>
    </div>
    <VxSheet :open="clearOpen" title="清空最近搜索？" @close="clearOpen = false">
      <p>将移除当前账号在此设备上的全部搜索记录。</p>
      <button class="vx-btn-solid" type="button" @click="clearRecents(); clearOpen = false">确认清空</button>
      <button class="vx-btn-soft" type="button" @click="clearOpen = false">取消</button>
    </VxSheet>
  </div>
</template>

<script>
const JOBS_CACHE_TTL = 120_000
let cachedPositions = { ts: 0, list: null }
</script>

<script setup>
import feedback from '@/utils/feedback'
import { computed, inject, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useVeqnixPlayerStore } from '../store/veqnixPlayer'
import { fetchImUsers } from '@/screen/entities/im/api'
import { fetchForumPosts } from '@/screen/entities/forum/api'
import { resolveMediaUrl } from '@/screen/entities/forum/media'
import { searchMusic } from '@/screen/entities/music/api'
import { fetchEnabledPositions } from '@/screen/entities/position/api'
import { imageVariant } from '@/utils/imageVariant'
import { searchGlobalImMessages } from '../api'
import VxSheet from '../components/VxSheet.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxStateView from '../components/VxStateView.vue'

const emit = defineEmits(['close'])
const goBack = inject('vx-go-back', () => {})
const closeSearch = inject('vx-close-search', null)
const router = useRouter()
const auth = useAuthStore()
const remarks = useRemarkStore()
const vxPlayer = useVeqnixPlayerStore()

function chatName(hit) {
  const sender = remarks.displayNameOf(hit.senderId, hit.senderName || hit.senderNickName || '聊天')
  const fallback = hit.conversationName || sender
  return hit.groupId ? fallback : remarks.displayNameOf(hit.peerUserId, fallback)
}

function handleBack() {
  if (closeSearch) closeSearch()
  else {
    emit('close')
    goBack('/')
  }
}

const inputRef = ref(null)
const keyword = ref('')
const scope = ref('all')
const loading = ref(false)
const searchError = ref('')
const clearOpen = ref(false)
const recents = ref([])
const results = reactive({ people: [], posts: [], chats: [], music: [], jobs: [] })

const scopes = [
  { key: 'all', label: '全部' },
  { key: 'people', label: '人' },
  { key: 'posts', label: '帖子' },
  { key: 'chats', label: '聊天' },
  { key: 'music', label: '歌' },
  { key: 'jobs', label: '职位' }
]

const trimmed = computed(() => keyword.value.trim())

function recentKey() {
  const uid = auth.userInfo?.userId
  return `veqnix-recent-search:v1:${uid ? String(uid) : 'guest'}`
}

function loadRecents() {
  try {
    const arr = JSON.parse(localStorage.getItem(recentKey()) || '[]')
    return Array.isArray(arr) ? arr.slice(0, 10) : []
  } catch { return [] }
}

watch(() => auth.userInfo?.userId, () => {
  recents.value = loadRecents()
}, { immediate: true })

function saveRecent(w) {
  if (!w) return
  const next = [w, ...recents.value.filter((x) => x !== w)].slice(0, 10)
  recents.value = next
  try { localStorage.setItem(recentKey(), JSON.stringify(next)) } catch { /* ignore */ }
}

function clearRecents() {
  try {
    localStorage.removeItem(recentKey())
    recents.value = []
    feedback.success('搜索历史已清空')
  } catch {
    feedback.error('清空失败，请检查存储权限后重试')
  }
}

function pickRecent(w) {
  keyword.value = w
  runSearch(true)
}

function clearInput() {
  keyword.value = ''
  searchError.value = ''
  inputRef.value?.focus()
}

function showSection(name) {
  return scope.value === 'all' || scope.value === name
}

const hasAnyResult = computed(() => (
  (showSection('people') && results.people.length > 0) ||
  (showSection('posts') && results.posts.length > 0) ||
  (showSection('chats') && results.chats.length > 0) ||
  (showSection('music') && results.music.length > 0) ||
  (showSection('jobs') && results.jobs.length > 0)
))

function esc(s) {
  return String(s || '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]))
}

function highlight(text) {
  const safe = esc(text)
  const kw = trimmed.value
  if (!kw) return safe
  const escapedKw = kw.replace(/[.*+?^${}()|[\]\\]/g, '\\$&')
  return safe.replace(new RegExp(`(${escapedKw})`, 'ig'), '<mark class="vx-hl">$1</mark>')
}

function postAuthorName(post) {
  const base = post?.nickName || post?.userName || post?.authorNickName || post?.authorName || '站友'
  return post?.userId ? remarks.displayNameOf(post.userId, base) : base
}

function postCover(post) {
  const raw = (post?.attachments || []).find((a) => a.kind === 'image' && a.url)?.url || ''
  if (!raw) return ''
  const resolved = resolveMediaUrl(raw)
  return imageVariant(resolved, 'm') || resolved
}

function songCover(song) {
  return song?.album?.cover || song?.cover || song?.picUrl || ''
}

function songArtists(song) {
  if (Array.isArray(song?.artists)) {
    return song.artists.map((a) => (typeof a === 'string' ? a : a?.name)).filter(Boolean).join(' / ')
  }
  return song?.artist || song?.singer || ''
}

function formatChatSnippet(hit) {
  const raw = hit?.matchedText || hit?.snippet || hit?.content || ''
  if (typeof raw !== 'string') return ''
  const text = raw.trim()
  if (text.startsWith('{') && text.endsWith('}')) {
    try {
      const obj = JSON.parse(text)
      if (obj.text) return String(obj.text)
      if (obj.content) return String(obj.content)
      if (obj.title) return String(obj.title)
      if (obj.name || obj.fileName) return `[文件] ${obj.name || obj.fileName}`
      if (obj.url) return '[媒体消息]'
    } catch { /* fallback to raw text */ }
  }
  return text
}

function shortTime(val) {
  if (!val) return ''
  const d = new Date(val)
  if (Number.isNaN(d.getTime())) return ''
  const now = new Date()
  if (d.toDateString() === now.toDateString()) {
    return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
  }
  const diff = Math.floor((now - d) / 86400000)
  if (diff === 1) return '昨天'
  return `${d.getMonth() + 1}/${d.getDate()}`
}

async function getPositionsCached() {
  if (cachedPositions.list && Date.now() - cachedPositions.ts < JOBS_CACHE_TTL) {
    return cachedPositions.list
  }
  const list = await fetchEnabledPositions()
  const arr = Array.isArray(list) ? list : []
  cachedPositions = { ts: Date.now(), list: arr }
  return arr
}

let seq = 0
let debounceTimer = 0
let activeController = null

async function runSearch(save = false) {
  const kw = trimmed.value
  if (!kw) return
  if (save) saveRecent(kw)
  if (typeof navigator !== 'undefined' && navigator.onLine === false) {
    searchError.value = '当前处于离线状态，联网后再试试'
    loading.value = false
    return
  }

  activeController?.abort()
  activeController = new AbortController()
  const { signal } = activeController
  const cur = ++seq
  loading.value = true
  searchError.value = ''

  try {
    const low = kw.toLowerCase()
    const tasks = [
      auth.isLoggedIn ? fetchImUsers({ keyword: kw, pageSize: 6 }) : Promise.resolve(null),
      fetchForumPosts({ kw, pageNum: 1, pageSize: 6 }, signal),
      auth.isLoggedIn ? searchGlobalImMessages(kw, { pageSize: 6 }) : Promise.resolve(null),
      auth.isLoggedIn ? searchMusic({ keyword: kw, type: 'song', limit: 6 }) : Promise.resolve(null),
      getPositionsCached()
    ]
    const settled = await Promise.allSettled(tasks)
    if (cur !== seq) return

    const activeTasks = auth.isLoggedIn ? settled : [settled[1], settled[4]]
    const allFailed = activeTasks.every((s) => s.status === 'rejected')
    if (allFailed) {
      searchError.value = '网络开小差了，请检查连接后重试'
      return
    }

    const peopleRes = settled[0].status === 'fulfilled' ? settled[0].value : null
    const postsRes = settled[1].status === 'fulfilled' ? settled[1].value : null
    const chatsRes = settled[2].status === 'fulfilled' ? settled[2].value : null
    const musicRes = settled[3].status === 'fulfilled' ? settled[3].value : null
    const jobsRes = settled[4].status === 'fulfilled' ? settled[4].value : []

    results.people = Array.isArray(peopleRes) ? peopleRes : (peopleRes?.records || peopleRes?.rows || [])
    results.posts = postsRes?.records || postsRes?.rows || (Array.isArray(postsRes) ? postsRes : [])
    results.chats = chatsRes?.items || chatsRes?.records || (Array.isArray(chatsRes) ? chatsRes : [])
    results.music = musicRes?.songs || (Array.isArray(musicRes) ? musicRes : [])
    results.jobs = (Array.isArray(jobsRes) ? jobsRes : []).filter((j) =>
      [j.name, j.company, j.city, j.category, j.requiredSkills, j.requirements].some((f) => String(f || '').toLowerCase().includes(low))
    ).slice(0, 6)
  } finally {
    if (cur === seq) loading.value = false
  }
}

watch(trimmed, (val) => {
  seq++
  activeController?.abort()
  for (const key of Object.keys(results)) results[key] = []
  searchError.value = ''
  clearTimeout(debounceTimer)
  if (!val) {
    seq++
    activeController?.abort()
    loading.value = false
    searchError.value = ''
    results.people = []
    results.posts = []
    results.chats = []
    results.music = []
    results.jobs = []
    return
  }
  debounceTimer = window.setTimeout(() => runSearch(false), 320)
})

function openChatHit(hit) {
  const msgId = hit.msgId || hit.messageId
  const extra = msgId ? { messageId: String(msgId) } : {}
  if (hit.groupId) router.push({ path: '/chat', query: { groupId: String(hit.groupId), ...extra } })
  else if (hit.conversationId) router.push({ path: '/chat', query: { conversationId: String(hit.conversationId), ...extra } })
  else if (hit.peerUserId) router.push({ path: '/chat', query: { userId: String(hit.peerUserId), ...extra } })
}

function playSong(song) {
  if (vxPlayer.currentTrack?.id === song.id) vxPlayer.togglePlay()
  else vxPlayer.playTrack(song, results.music)
}

function openSong(song) {
  vxPlayer.playTrack(song, results.music)
  router.push({ path: '/music', query: { player: '1' } })
}

onMounted(() => {
  setTimeout(() => inputRef.value?.focus(), 60)
})

onBeforeUnmount(() => {
  clearTimeout(debounceTimer)
  activeController?.abort()
})
</script>

<style scoped>
.vx-search-page {
  padding-top: calc(70px + var(--vx-safe-top));
}

.vx-search-bar {
  position: fixed;
  top: calc(10px + var(--vx-safe-top));
  left: 0;
  right: 0;
  z-index: 30;
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0 16px;
}

.vx-s-back {
  flex: none;
  width: 46px;
  height: 46px;
  color: var(--ink);
}

.vx-s-pill {
  flex: 1;
  min-width: 0;
  height: 46px;
}

.vx-s-pill-inner {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  gap: 8px;
  padding: 0 4px 0 14px;
}

.vx-s-ic {
  color: var(--sub);
}

.vx-s-pill-inner input {
  flex: 1;
  min-width: 0;
  border: 0;
  outline: 0;
  background: transparent;
  font-size: 16px;
  color: var(--ink);
}

.vx-s-clear {
  width: 44px;
  height: 44px;
  display: flex;
  align-items: center;
  justify-content: center;
  color: var(--sub);
}

.vx-search-chips {
  margin-bottom: 14px;
}

.vx-recent-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
}

.vx-recent-empty {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: 64px 0;
  text-align: center;
}

.vx-search-loading {
  display: flex;
  flex-direction: column;
  gap: 14px;
  margin-top: 8px;
}

.vx-results.is-refreshing {
  opacity: .72;
  transition: opacity .16s ease;
}

.vx-res-sec {
  margin-bottom: 18px;
}

.vx-post-hit {
  display: block;
  width: 100%;
  text-align: left;
  margin-bottom: 14px;
}

.vx-post-hit-img {
  width: 100%;
  height: 180px;
  object-fit: cover;
  border-radius: 24px;
  display: block;
  margin-bottom: 12px;
}

.vx-post-hit-title {
  font-size: 20px;
  line-height: 28px;
  font-weight: 600;
  color: var(--ink);
  margin-bottom: 4px;
}

.vx-hit-row {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 14px;
  text-align: left;
}

.vx-chat-hits .vx-hit-row {
  padding: 10px 0;
}

.vx-hit-copy {
  flex: 1;
  min-width: 0;
}

.vx-hit-top {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: 8px;
}

.vx-hit-snippet {
  color: var(--sub);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-sub-ic {
  color: var(--sub);
}

.vx-music-hits,
.vx-job-hits {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-song-hit,
.vx-job-hit {
  width: 100%;
  padding: 12px 14px;
  display: flex;
  align-items: center;
  gap: 12px;
  text-align: left;
}

.vx-song-cover {
  width: 48px;
  height: 48px;
  border-radius: 14px;
  object-fit: cover;
  flex: none;
}

.vx-song-fallback {
  background: var(--fill);
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-play-circle {
  flex: none;
  width: 44px;
  height: 44px;
  border-radius: 22px;
  background: var(--btn);
  color: var(--btnT);
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-job-sal {
  flex: none;
  font-size: 15px;
  font-weight: 600;
  color: var(--on);
}

:deep(.vx-hl) {
  background: transparent;
  color: var(--on);
  font-weight: 600;
}
</style>
