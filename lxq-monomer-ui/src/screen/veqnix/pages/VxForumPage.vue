<template>
  <div v-swipe-tabs="'.vx-forum-seg'" class="vx-page vx-forum-page">
    <VxTopBar mode="tab" :edge-fade="edgeFade">
      <template #actions>
        <VxGlass v-if="auth.isLoggedIn" tag="button" type="button" class="vx-top-icon-btn" :radius="22" aria-label="收藏的帖子" @click="removed=null; savedOpen=true">
          <VxIcon name="bookmark" :size="20" />
        </VxGlass>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="搜索" :aria-expanded="searchVisible" @click="searchVisible = !searchVisible">
          <VxIcon name="search" :size="20" />
        </VxGlass>
        <VxNotifyBell />
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="发帖" @click="openCompose">
          <VxIcon name="square-pen" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <h1 class="vx-title vx-tab-title">论坛</h1>
    <VxSheet fullscreen :open="savedOpen" title="收藏的帖子" @close="savedOpen = false">
      <p class="vx-caption">本机收藏 · {{ savedPosts.length }} 篇</p>
      <div v-for="entry in savedPosts" :key="entry.id" class="saved-row">
        <button type="button" @click="router.push('/forum/' + entry.id)">{{ entry.title }}</button>
        <button type="button" aria-label="取消收藏" @click="removePost(entry)">移除</button>
      </div>
      <button v-if="removed" type="button" class="vx-btn-soft lg" @click="restorePost">已移除，撤销</button>
    </VxSheet>

    <!-- 坛内搜索框（F9） -->
    <form v-if="searchVisible || kwInput" class="vx-forum-search" role="search" @submit.prevent="applyKeyword">
      <button class="vx-fs-ic" type="button" aria-label="全局搜索" style="min-width:44px;height:44px" @click="openSearch"><VxIcon name="search" :size="18" /></button>
      <input
        v-model="kwInput"
        type="search"
        enterkeyhint="search"
        placeholder="搜帖子标题或内容"
        aria-label="搜索论坛帖子"
        @input="onKwInput"
      />
      <button v-if="kwInput" type="button" class="vx-fs-clear" aria-label="清除搜索" @click="clearKeyword">
        <VxIcon name="circle-x" :size="18" />
      </button>
    </form>

    <!-- 热帖 / 最新 / 我的（未登录不显示「我的」，支持左右滑切换） -->
    <VxSegmented
      v-model="scope"
      :items="scopeItems"
      label="论坛范围"
      class="vx-forum-seg"
    />

    <!-- 骨架屏 -->
    <div v-if="loading" class="vx-forum-loading" role="status" aria-label="正在加载帖子">
      <div class="vx-skel" style="height: 214px; border-radius: 26px;"></div>
      <div class="vx-skel" style="height: 24px; width: 76%; margin-top: 14px;"></div>
      <div class="vx-skel" style="height: 18px; width: 52%; margin-top: 8px;"></div>
      <div class="vx-wf-grid" style="margin-top: 20px;">
        <div class="vx-wf-col">
          <div class="vx-skel" style="height: 186px; border-radius: 22px;"></div>
          <div class="vx-skel" style="height: 18px; width: 85%;"></div>
        </div>
        <div class="vx-wf-col">
          <div class="vx-skel" style="height: 148px; border-radius: 22px;"></div>
          <div class="vx-skel" style="height: 18px; width: 78%;"></div>
          <div class="vx-skel" style="height: 14px; width: 55%;"></div>
        </div>
      </div>
    </div>

    <!-- 网络错误态（F13） -->
    <VxStateView
      v-else-if="loadError"
      icon="cloud"
      :icon-size="150"
      title="帖子暂时加载失败"
      :desc="loadError"
      primary-label="点此重试"
      @primary="load(true)"
    />

    <!-- 空状态 -->
    <VxStateView
      v-else-if="!posts.length"
      icon="forum"
      :icon-size="168"
      :title="activeKw ? '没找到匹配的帖子' : (scope === 'mine' ? '你还没发过帖子' : '这里还很安静')"
      :desc="activeKw ? '换个关键词试试，或清空搜索看全部帖子' : (scope === 'mine' ? '写点最近想聊的，大家都能看到' : '来做第一个发帖的人吧')"
      :primary-label="activeKw ? '清空搜索' : '写一篇帖子'"
      @primary="activeKw ? clearKeyword() : openCompose()"
    />

    <!-- 正常内容：头条 + 两列瀑布流 -->
    <template v-else>
      <!-- 头条 -->
      <article v-if="heroPost" class="vx-forum-hero" @click="openPost(heroPost)">
        <div v-if="postImages(heroPost).length === 1" class="vx-forum-hero-img">
          <img
            :src="thumbUrl(postImages(heroPost)[0], 'm')"
            alt=""
            loading="lazy"
            decoding="async"
          />
          <span v-if="hasVideo(heroPost)" class="vx-video-badge">视频</span>
        </div>
        <div v-else-if="postImages(heroPost).length > 1" class="vx-multi-strip is-hero">
          <button
            v-for="(img, i) in postImages(heroPost).slice(0, 3)"
            :key="img + i"
            type="button"
            class="vx-multi-cell"
            :aria-label="`预览第 ${i + 1} 张图片`"
            @click.stop="openGallery(heroPost, i)"
          >
            <img :src="thumbUrl(img, 'm')" alt="" loading="lazy" decoding="async" />
            <span v-if="i === 2 && postImages(heroPost).length > 3" class="vx-multi-more">
              +{{ postImages(heroPost).length - 3 }}
            </span>
          </button>
        </div>
        <span v-else-if="hasVideo(heroPost)" class="vx-video-pill">视频帖</span>

        <h2 class="vx-headline vx-forum-hero-title">{{ heroPost.title }}</h2>
        <p v-if="heroSnippet" class="vx-callout vx-hero-snippet">{{ heroSnippet }}</p>

        <div class="vx-forum-hero-meta">
          <button type="button" class="vx-author-btn" @click.stop="openAuthor(heroPost, $event)">
            <VxAvatar :src="authorAvatar(heroPost)" :name="authorName(heroPost)" :size="24" />
            <span class="vx-caption vx-author-name">{{ authorName(heroPost) }}</span>
          </button>
          <span class="vx-caption">{{ formatTime(heroPost.createTime) }}</span>
          <span class="vx-meta-spacer"></span>
          <button
            type="button"
            class="vx-meta-like"
            :class="{ 'is-liked': likedIds.has(String(heroPost.postId)) }"
            :aria-label="likedIds.has(String(heroPost.postId)) ? '取消点赞' : '点赞'"
            @click.stop="toggleLike(heroPost)"
          >
            <VxIcon name="flame" :size="14" />
            <span>{{ heroPost.likeCount || 0 }}</span>
          </button>
          <span class="vx-caption">{{ heroPost.commentCount || 0 }} 回复</span>
          <button
            v-if="isOwnPost(heroPost)"
            type="button"
            class="vx-card-del"
            aria-label="删除帖子"
            @click.stop="askDeletePost(heroPost)"
          >
            删除
          </button>
        </div>
      </article>

      <!-- 两列瀑布流 -->
      <div v-if="restPosts.length" class="vx-wf-grid">
        <div v-for="(col, colIdx) in [leftCol, rightCol]" :key="colIdx" class="vx-wf-col">
          <article
            v-for="post in col"
            :key="post.postId"
            class="vx-wf-card vx-cv-item"
            :class="{ 'is-text-only': !postImages(post).length }"
            @click="openPost(post)"
          >
            <div v-if="postImages(post).length === 1" class="vx-wf-media">
              <img
                :src="thumbUrl(postImages(post)[0], 's')"
                alt=""
                class="vx-wf-img"
                loading="lazy"
                decoding="async"
                @click.stop="openGallery(post, 0)"
              />
              <span v-if="hasVideo(post)" class="vx-video-badge">视频</span>
            </div>
            <div v-else-if="postImages(post).length > 1" class="vx-multi-strip is-card">
              <button
                v-for="(img, i) in postImages(post).slice(0, 3)"
                :key="img + i"
                type="button"
                class="vx-multi-cell"
                :aria-label="`预览第 ${i + 1} 张图片`"
                @click.stop="openGallery(post, i)"
              >
                <img :src="thumbUrl(img, 's')" alt="" loading="lazy" decoding="async" />
                <span v-if="i === 2 && postImages(post).length > 3" class="vx-multi-more">
                  +{{ postImages(post).length - 3 }}
                </span>
              </button>
            </div>

            <div class="vx-wf-body">
              <div class="vx-wf-head-line">
                <span v-if="hasVideo(post) && !postImages(post).length" class="vx-video-pill sm">视频</span>
                <div :class="postImages(post).length ? 'vx-row-title vx-wf-title' : 'vx-wf-quote-title'">{{ post.title }}</div>
              </div>
              <p v-if="snippetOf(post)" class="vx-caption vx-wf-snippet">{{ snippetOf(post) }}</p>
              <div class="vx-wf-meta">
                <button type="button" class="vx-author-btn" @click.stop="openAuthor(post, $event)">
                  <VxAvatar :src="authorAvatar(post)" :name="authorName(post)" :size="20" />
                  <span class="vx-caption vx-author-name">{{ authorName(post) }}</span>
                </button>
                <span class="vx-caption vx-wf-time">{{ formatTime(post.createTime) }}</span>
              </div>
              <div class="vx-wf-foot">
                <button
                  type="button"
                  class="vx-meta-like"
                  :class="{ 'is-liked': likedIds.has(String(post.postId)) }"
                  :aria-label="likedIds.has(String(post.postId)) ? '取消点赞' : '点赞'"
                  @click.stop="toggleLike(post)"
                >
                  <VxIcon name="flame" :size="13" />
                  <span>{{ post.likeCount || 0 }}</span>
                </button>
                <span class="vx-caption">{{ post.commentCount || 0 }} 评</span>
                <button
                  v-if="isOwnPost(post)"
                  type="button"
                  class="vx-card-del"
                  aria-label="删除帖子"
                  @click.stop="askDeletePost(post)"
                >
                  删除
                </button>
              </div>
            </div>
          </article>
        </div>
      </div>

      <div v-if="hasMore && scope !== 'hot'" class="vx-load-more">
        <button type="button" class="vx-btn-soft" :disabled="loadingMore" @click="loadMore">
          {{ loadingMore ? '正在加载…' : '再看几篇' }}
        </button>
      </div>
    </template>

    <!-- 列表删帖确认弹层（G5） -->
    <VxSheet :open="Boolean(deletingPost)" title="删除这篇帖子？" @close="deletingPost = null">
      <p class="vx-body" style="margin: 0 0 18px; color: var(--sub);">
        删除后帖子与其下评论将不再展示，该操作不可恢复。
      </p>
      <div style="display: flex; flex-direction: column; gap: 10px;">
        <button type="button" class="vx-btn-danger" style="width: 100%;" :disabled="deletingBusy" @click="confirmDeletePost">
          {{ deletingBusy ? '删除中…' : '确认删除' }}
        </button>
        <button type="button" class="vx-btn-soft lg" style="width: 100%;" @click="deletingPost = null">取消</button>
      </div>
    </VxSheet>

    <!-- 列表多图预览灯箱（G1） -->
    <VxLegacy>
      <ImageLightbox
        :visible="lightbox.open"
        :urls="lightbox.urls"
        :current="lightbox.index"
        @close="lightbox.open = false"
        @update:current="lightbox.index = $event"
      />
    </VxLegacy>
  </div>
</template>

<script setup>
import { computed, inject, nextTick, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useRemarkStore } from '@/screen/app/store/remark'
import { deleteForumPost, fetchForumPosts, fetchHotForumPosts, fetchMyForumPosts } from '@/screen/entities/forum/api'
import { resolveMediaUrl } from '@/screen/entities/forum/media'
import { readForumVisit, rememberForumVisit, cacheForumList, takeForumList } from '@/screen/features/forum/forumReturn'
import { openProfileCard } from '@/screen/features/im/profileCard'
import { vSwipeTabs } from '@/screen/shared/swipeTabs'
import ImageLightbox from '@/screen/shared/ui/ImageLightbox.vue'
import { imageVariant } from '@/utils/imageVariant'
import feedback from '@/utils/feedback'
import { fetchLikedForumPostIds, likeForumPost, unlikeForumPost } from '../api'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxSegmented from '../components/VxSegmented.vue'
import VxStateView from '../components/VxStateView.vue'
import VxSheet from '../components/VxSheet.vue'
import VxLegacy from '../components/VxLegacy.vue'
import VxNotifyBell from '../components/VxNotifyBell.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const route = useRoute()
const router = useRouter()
import { useCollection } from '../composables/useCollection'
const auth = useAuthStore()
const savedOpen = ref(false), removed = ref(null)
const {items:savedPosts,remove,add} = useCollection('posts',500)
function removePost(entry) {
  if (remove(entry.id)) removed.value = entry
}
function restorePost() {
  if (removed.value && add(removed.value)) removed.value=null
}
watch(()=>auth.userInfo?.userId,()=>{removed.value=null;savedOpen.value=false})
const remarks = useRemarkStore()
const openSearch = inject('vx-open-search', () => {})
const scrollerRef = inject('vx-scroller-ref', null)

const scopeItems = computed(() => {
  const base = [
    { value: 'hot', label: '热帖' },
    { value: 'latest', label: '最新' }
  ]
  if (auth.isLoggedIn) base.push({ value: 'mine', label: '我的' })
  return base
})

function resolveInitialScope() {
  const q = String(route.query.scope || '')
  if (q === 'mine' && auth.isLoggedIn) return 'mine'
  if (q === 'latest' || q === 'hot') return q
  if (route.query.kw) return 'latest'
  return 'hot'
}

const scope = ref(resolveInitialScope())
const searchVisible = ref(false)
const kwInput = ref(String(route.query.kw || ''))
const activeKw = ref(String(route.query.kw || '').trim())
const loading = ref(true)
const loadingMore = ref(false)
const loadError = ref('')
const posts = ref([])
const likedIds = ref(new Set())
const pageNum = ref(1)
const hasMore = ref(false)

const deletingPost = ref(null)
const deletingBusy = ref(false)
const lightbox = reactive({ open: false, urls: [], index: 0 })

let listSeq = 0
let listController = null
let kwTimer = 0
let syncingUrl = false

function authorName(post) {
  const base = post?.nickName || post?.userName || post?.authorNickName || post?.authorName || '站友'
  return post?.userId ? remarks.displayNameOf(post.userId, base) : base
}

function authorAvatar(post) {
  return post?.avatar || post?.authorAvatar || ''
}

function postImages(post) {
  return (post?.attachments || [])
    .filter((a) => a.kind === 'image' && a.url)
    .map((a) => resolveMediaUrl(a.url))
}

function hasVideo(post) {
  return (post?.attachments || []).some((a) => a.kind === 'video' && a.url)
}

function thumbUrl(url, size = 's') {
  return imageVariant(url, size) || url
}

function snippetOf(post, maxLen = 46) {
  const s = String(post?.content || '').replace(/^#{2,3}\s+/gm, '').replace(/\s+/g, ' ').trim()
  if (!s) return ''
  return s.length > maxLen ? `${s.slice(0, maxLen)}…` : s
}

function formatTime(val) {
  if (!val) return ''
  const d = new Date(val)
  if (Number.isNaN(d.getTime())) return ''
  const now = new Date()
  if (d.toDateString() === now.toDateString()) {
    return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
  }
  const diff = Math.floor((now - d) / 86400000)
  if (diff === 1) return '昨天'
  if (d.getFullYear() === now.getFullYear()) return `${d.getMonth() + 1}/${d.getDate()}`
  return `${d.getFullYear()}/${d.getMonth() + 1}/${d.getDate()}`
}

function isOwnPost(post) {
  return Boolean(auth.isLoggedIn && auth.userInfo?.userId && String(post?.userId) === String(auth.userInfo.userId))
}

const heroPost = computed(() => posts.value[0] || null)
const heroSnippet = computed(() => snippetOf(heroPost.value, 64))
const restPosts = computed(() => posts.value.slice(1))
const leftCol = computed(() => restPosts.value.filter((_, i) => i % 2 === 0))
const rightCol = computed(() => restPosts.value.filter((_, i) => i % 2 === 1))

function syncUrlQuery() {
  const nextQuery = {}
  if (scope.value !== 'hot') nextQuery.scope = scope.value
  if (activeKw.value) nextQuery.kw = activeKw.value
  const sameScope = String(route.query.scope || '') === String(nextQuery.scope || '')
  const sameKw = String(route.query.kw || '') === String(nextQuery.kw || '')
  if (sameScope && sameKw) return
  syncingUrl = true
  router.replace({ name: 'PortalForum', query: nextQuery }).finally(() => {
    syncingUrl = false
  })
}

async function hydrateLikes(rows) {
  if (!auth.isLoggedIn || !rows?.length) return
  try {
    const ids = await fetchLikedForumPostIds(rows.map((p) => p.postId))
    if (Array.isArray(ids)) {
      const merged = new Set(likedIds.value)
      for (const id of ids) merged.add(String(id))
      likedIds.value = merged
    }
  } catch { /* ignore */ }
}

async function fetchPage(targetScope, targetKw, page, signal) {
  if (targetScope === 'hot' && !targetKw) {
    const list = await fetchHotForumPosts(signal)
    const rows = Array.isArray(list) ? list : []
    return { rows, hasMore: false }
  }
  if (targetScope === 'mine') {
    if (!auth.isLoggedIn) return { rows: [], hasMore: false }
    const res = await fetchMyForumPosts({ pageNum: page, pageSize: 12, kw: targetKw || undefined }, signal)
    const rows = res?.records || res?.rows || []
    const total = Number(res?.total || 0)
    return { rows, total, hasMore: rows.length > 0 && page * 12 < total }
  }
  const res = await fetchForumPosts({ pageNum: page, pageSize: 12, kw: targetKw || undefined }, signal)
  const rows = res?.records || res?.rows || []
  const total = Number(res?.total || 0)
  return { rows, total, hasMore: rows.length > 0 && page * 12 < total }
}

async function load(reset = true, targetPages = 1, restoreScrollY = null, background = false) {
  listController?.abort()
  listController = new AbortController()
  const { signal } = listController
  const seq = ++listSeq
  const nextPage = reset ? 1 : pageNum.value + 1

  if (reset) {
    loading.value = !background
    loadError.value = ''
  } else {
    loadingMore.value = true
  }

  try {
    if (reset && targetPages > 1 && !(scope.value === 'hot' && !activeKw.value)) {
      const collected = []
      let more = false
      let loadedPage = 1
      for (let p = 1; p <= targetPages; p++) {
        const res = await fetchPage(scope.value, activeKw.value, p, signal)
        if (seq !== listSeq) return
        collected.push(...res.rows)
        more = res.hasMore
        loadedPage = p
        if (!more) break
      }
      posts.value = collected
      pageNum.value = loadedPage
      hasMore.value = more
      hydrateLikes(collected)
    } else {
      const res = await fetchPage(scope.value, activeKw.value, nextPage, signal)
      if (seq !== listSeq) return
      if (reset) {
        posts.value = res.rows
        pageNum.value = 1
      } else {
        posts.value = [...posts.value, ...res.rows]
        pageNum.value = nextPage
      }
      hasMore.value = res.hasMore
      hydrateLikes(res.rows)
    }
    if (restoreScrollY != null) {
      await nextTick()
      requestAnimationFrame(() => {
        if (scrollerRef?.value) scrollerRef.value.scrollTop = restoreScrollY
      })
    }
  } catch (err) {
    if (err?.code === 'ERR_CANCELED' || err?.name === 'AbortError' || seq !== listSeq) return
    if (background) return
    if (reset) {
      loadError.value = err?.message || '请检查网络后重试'
    } else {
      feedback.error(err?.message || '加载更多失败，请重试')
    }
  } finally {
    if (seq === listSeq) {
      loading.value = false
      loadingMore.value = false
    }
  }
}

function loadMore() {
  if (loadingMore.value || !hasMore.value) return
  load(false)
}

function applyKeyword() {
  clearTimeout(kwTimer)
  const next = kwInput.value.trim()
  if (next && scope.value === 'hot') scope.value = 'latest'
  activeKw.value = next
  syncUrlQuery()
  load(true)
}

function onKwInput() {
  clearTimeout(kwTimer)
  kwTimer = window.setTimeout(() => applyKeyword(), 360)
}

function clearKeyword() {
  clearTimeout(kwTimer)
  kwInput.value = ''
  activeKw.value = ''
  syncUrlQuery()
  load(true)
}

function openCompose() {
  const query = { compose: '1' }
  if (scope.value !== 'hot') query.scope = scope.value
  if (activeKw.value) query.kw = activeKw.value
  if (!auth.isLoggedIn) {
    const redirect = router.resolve({ path: '/forum', query }).fullPath
    router.push({ name: 'UserLogin', query: { redirect } })
  } else {
    router.push({ path: '/forum', query })
  }
}

function openPost(post) {
  const scrollTop = scrollerRef?.value?.scrollTop || 0
  const visit = {
    path: route.fullPath,
    account: String(auth.userInfo?.userId || ''),
    scope: scope.value,
    kw: activeKw.value,
    pageNum: pageNum.value,
    scrollTop
  }
  cacheForumList(visit, posts.value, hasMore.value)
  rememberForumVisit(visit)
  router.push({
    name: 'PortalForumDetail',
    params: { id: post.postId },
    query: { fromForum: route.fullPath }
  })
}

function openAuthor(post, event) {
  if (!post?.userId) return
  if (auth.isLoggedIn) openProfileCard(post.userId, event)
  else router.push(`/moments/${post.userId}`)
}

function openGallery(post, index) {
  const urls = postImages(post)
  if (!urls.length) return
  lightbox.urls = urls
  lightbox.index = Math.max(0, Math.min(index, urls.length - 1))
  lightbox.open = true
}

async function toggleLike(post) {
  if (!auth.isLoggedIn) {
    router.push({ name: 'UserLogin', query: { redirect: route.fullPath } })
    return
  }
  const id = String(post.postId)
  const wasLiked = likedIds.value.has(id)
  const nextSet = new Set(likedIds.value)
  if (wasLiked) nextSet.delete(id)
  else nextSet.add(id)
  likedIds.value = nextSet
  post.likeCount = Math.max(0, Number(post.likeCount || 0) + (wasLiked ? -1 : 1))
  try {
    const res = wasLiked ? await unlikeForumPost(post.postId) : await likeForumPost(post.postId)
    if (res && typeof res.likeCount === 'number') post.likeCount = res.likeCount
  } catch (err) {
    const revert = new Set(likedIds.value)
    if (wasLiked) revert.add(id)
    else revert.delete(id)
    likedIds.value = revert
    post.likeCount = Math.max(0, Number(post.likeCount || 0) + (wasLiked ? 1 : -1))
    feedback.error(err?.message || '点赞失败')
  }
}

function askDeletePost(post) {
  deletingPost.value = post
}

async function confirmDeletePost() {
  if (!deletingPost.value || deletingBusy.value) return
  const target = deletingPost.value
  deletingBusy.value = true
  try {
    await deleteForumPost(target.postId)
    posts.value = posts.value.filter((p) => String(p.postId) !== String(target.postId))
    deletingPost.value = null
    feedback.success('帖子已删除')
  } catch (err) {
    feedback.error(err?.message || '删除失败')
  } finally {
    deletingBusy.value = false
  }
}

watch(scope, () => {
  if (syncingUrl) return
  syncUrlQuery()
  load(true)
})

watch(() => auth.isLoggedIn, (loggedIn) => {
  if (!loggedIn && scope.value === 'mine') scope.value = 'hot'
})

onMounted(() => {
  const visit = readForumVisit(route.fullPath, String(auth.userInfo?.userId || ''))
  if (visit) {
    if (['hot', 'latest', 'mine'].includes(visit.scope) && (visit.scope !== 'mine' || auth.isLoggedIn)) {
      syncingUrl = true
      scope.value = visit.scope
      kwInput.value = visit.kw || ''
      activeKw.value = visit.kw || ''
      nextTick(() => { syncingUrl = false })
    }
    const cached = takeForumList(visit)
    const pages = Math.max(1, Number(visit.pageNum || 1))
    if (cached && cached.posts.length && scope.value === visit.scope) {
      posts.value = cached.posts
      pageNum.value = pages
      hasMore.value = cached.hasMore
      loading.value = false
      nextTick(() => {
        if (scrollerRef?.value) scrollerRef.value.scrollTop = visit.scrollTop
      })
      load(true, pages, null, true)
    } else {
      load(true, pages, Number(visit.scrollTop || 0))
    }
  } else {
    load(true)
  }
})

onBeforeUnmount(() => {
  clearTimeout(kwTimer)
  listController?.abort()
})
</script>

<style scoped>
.saved-row {display:flex;align-items:center;gap:14px;border-bottom:1px solid var(--line)}
.saved-row button {min-height:54px;color:var(--on);text-align:left}
.saved-row button:first-child {flex:1;overflow-wrap:anywhere;color:var(--ink);font-weight:600}
.vx-forum-page .vx-tab-title {max-width:calc(100% - 208px);white-space:nowrap}
@media(max-width:365px){.vx-forum-page :deep(.vx-tab-top-actions){gap:3px;right:10px}}

.vx-tab-title {
  margin: 0 0 12px;
}

.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-forum-search {
  display: flex;
  align-items: center;
  gap: 8px;
  min-height: 44px;
  padding: 0 6px 0 14px;
  border-radius: 22px;
  background: var(--card);
  box-shadow: var(--vx-sh-card);
  margin-bottom: 12px;
}

.vx-fs-ic {
  color: var(--sub);
  flex: none;
}

.vx-forum-search input {
  flex: 1;
  min-width: 0;
  height: 44px;
  font-size: 16px;
  color: var(--ink);
}

.vx-fs-clear {
  width: 44px;
  height: 44px;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  color: var(--sub);
}

.vx-forum-seg {
  margin-bottom: 18px;
}

.vx-forum-hero {
  margin-bottom: 22px;
  cursor: pointer;
}

.vx-forum-hero-img {
  position: relative;
  width: 100%;
  height: 214px;
  border-radius: 26px;
  overflow: hidden;
  box-shadow: var(--vx-sh-raised);
  margin-bottom: 14px;
}

.vx-forum-hero-img img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-multi-strip {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 6px;
  overflow: hidden;
}

.vx-multi-strip.is-hero {
  height: 164px;
  border-radius: 24px;
  margin-bottom: 14px;
  box-shadow: var(--vx-sh-raised);
}

.vx-multi-strip.is-card {
  height: 112px;
}

.vx-multi-cell {
  position: relative;
  width: 100%;
  height: 100%;
  overflow: hidden;
  background: var(--fill);
}

.vx-multi-cell img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-multi-more {
  position: absolute;
  inset: 0;
  background: rgba(0, 0, 0, .48);
  color: #fff;
  font-size: 16px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-video-badge {
  position: absolute;
  right: 10px;
  bottom: 10px;
  padding: 2px 8px;
  border-radius: 999px;
  background: rgba(0, 0, 0, .65);
  color: #fff;
  font-size: 12px;
  font-weight: 600;
}

.vx-video-pill {
  display: inline-flex;
  align-items: center;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--btn);
  color: var(--btnT);
  font-size: 12px;
  font-weight: 600;
  margin-bottom: 6px;
}

.vx-video-pill.sm {
  font-size: 11px;
  margin-bottom: 0;
  margin-right: 4px;
}

.vx-forum-hero-title {
  margin: 0 0 8px;
}

.vx-hero-snippet {
  margin: 0 0 10px;
  color: var(--sub);
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.vx-forum-hero-meta {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.vx-author-btn {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 36px;
  min-width: 0;
  max-width: 140px;
}

.vx-author-name {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-meta-spacer {
  flex: 1;
}

.vx-meta-like {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 3px;
  min-width: 44px;
  min-height: 44px;
  padding: 0 8px;
  font-size: 13px;
  color: var(--sub);
}

.vx-meta-like.is-liked {
  color: var(--on);
  font-weight: 600;
}

.vx-card-del {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 44px;
  min-height: 44px;
  padding: 0 8px;
  font-size: 13px;
  color: var(--err);
  font-weight: 500;
}

.vx-wf-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
  align-items: start;
}

.vx-wf-col {
  display: flex;
  flex-direction: column;
  gap: 12px;
  min-width: 0;
}

.vx-wf-card {
  width: 100%;
  text-align: left;
  border-radius: 22px;
  overflow: hidden;
  background: var(--card);
  box-shadow: var(--vx-sh-card);
  display: flex;
  flex-direction: column;
  cursor: pointer;
}

.vx-wf-card.is-text-only {
  background: var(--own);
  box-shadow: none;
}

.vx-wf-media {
  position: relative;
}

.vx-wf-img {
  width: 100%;
  height: 168px;
  object-fit: cover;
  display: block;
}

.vx-wf-body {
  padding: 12px 12px 10px;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.vx-wf-title {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.vx-wf-quote-title {
  font-size: 17px;
  line-height: 24px;
  font-weight: 600;
  color: var(--ink);
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.vx-wf-snippet {
  margin: 0;
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.vx-wf-meta {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 4px;
  min-width: 0;
}

.vx-wf-time {
  flex: none;
  font-size: 12px;
}

.vx-wf-foot {
  display: flex;
  align-items: center;
  gap: 6px;
}

.vx-load-more {
  display: flex;
  justify-content: center;
  margin-top: 20px;
}
</style>
