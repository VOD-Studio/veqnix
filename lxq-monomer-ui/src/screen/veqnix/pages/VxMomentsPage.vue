<template>
  <div class="vx-page is-photo-hero vx-moments">
    <VxTopBar
      :title="edgeFade > 0.35 ? displayName : ''"
      back-label="返回"
      :edge-fade="edgeFade"
      @back="goBack(isSelf ? '/me' : '/chat')"
    >
      <template #right>
        <VxGlass
          v-if="isSelf"
          tag="button"
          type="button"
          class="vx-top-circle vx-tap"
          :radius="23"
          aria-label="写动态"
          @click="router.push({ path: '/forum', query: { compose: '1' } })"
        >
          <VxIcon name="square-pen" :size="20" />
        </VxGlass>
        <VxGlass
          v-else
          tag="button"
          type="button"
          class="vx-top-circle vx-tap"
          :radius="23"
          aria-label="修改备注"
          @click="openRemarkSheet"
        >
          <VxIcon name="ellipsis" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <!-- 封面图渐隐区 -->
    <div class="vx-mo-cover">
      <img v-if="coverPhoto" :src="thumbOf(coverPhoto, 'm')" alt="" decoding="async" />
      <div v-else class="vx-mo-cover-art"></div>
      <div class="vx-mo-cover-fade"></div>
    </div>

    <div class="vx-mo-body">
      <!-- 自己 -->
      <div v-if="isSelf" class="vx-feed-head">
        <div class="vx-feed-head-row">
          <VxAvatar :src="profile.avatar" :name="displayName" :size="74" floating />
          <div class="vx-feed-actions">
            <button type="button" class="vx-btn-soft sm" @click="router.push('/forum')">逛论坛</button>
            <button type="button" class="vx-btn-soft sm" @click="router.push({ path: '/forum', query: { compose: '1' } })">写动态</button>
          </div>
        </div>
        <h1 class="vx-title vx-mo-name">{{ displayName }}</h1>
        <p class="vx-callout vx-mo-sign">{{ profile.signature || '记录此刻正在发生的事' }}</p>
      </div>

      <!-- 朋友 -->
      <div v-else class="vx-friend-head">
        <VxAvatar :src="profile.avatar" :name="displayName" :size="86" floating />
        <div class="vx-name-line">
          <h1 class="vx-title vx-mo-name">{{ displayName }}</h1>
          <span v-if="profile.online" class="vx-online-dot">在线</span>
        </div>
        <p class="vx-callout vx-mo-sign">{{ profile.signature || '这个人还没写签名' }}</p>
        <div class="vx-friend-actions">
          <button type="button" class="vx-btn-solid" @click="messageFriend">发消息</button>
          <button type="button" class="vx-btn-soft lg" @click="openRemarkSheet">备注</button>
        </div>
      </div>

      <div v-if="!loading && !loadError && total > 0" class="vx-mo-count vx-caption">
        共 {{ total }} 篇动态
      </div>

      <!-- 加载骨架 -->
      <div v-if="loading" class="vx-mo-skel">
        <div v-for="i in 3" :key="i" class="vx-skel" style="height: 180px; border-radius: 22px;"></div>
      </div>

      <!-- 错误态（F13） -->
      <VxStateView
        v-else-if="loadError"
        icon="cloud"
        :icon-size="140"
        title="动态暂时加载失败"
        :desc="loadError"
        primary-label="重试"
        @primary="load(true)"
      />

      <!-- 空状态 -->
      <VxStateView
        v-else-if="!posts.length"
        icon="feed"
        :icon-size="144"
        :title="isSelf ? '还没有发过动态' : 'Ta 还没有公开动态'"
        :desc="isSelf ? '去写第一篇帖子，会按时间排在这里' : '去发条消息打个招呼吧'"
        :primary-label="isSelf ? '写动态' : '发消息'"
        secondary-label="逛论坛"
        @primary="isSelf ? router.push({ path: '/forum', query: { compose: '1' } }) : messageFriend()"
        @secondary="router.push('/forum')"
      />

      <!-- 时间线（G8：最多 9 张图可预览、正文摘要、年份分隔、精确时间、直达评论区） -->
      <div v-else class="vx-timeline">
        <template v-for="(post, idx) in posts" :key="post.postId">
          <div v-if="showYearHeader(post, idx)" class="vx-tl-year">{{ yearOf(post.createTime) }} 年</div>
          <article class="vx-tl-item vx-cv-item">
            <div class="vx-tl-date">
              <span class="vx-tl-day">{{ dayNum(post.createTime) }}</span>
              <span class="vx-caption">{{ monthLabel(post.createTime) }}</span>
              <span class="vx-caption vx-tl-hm">{{ hmLabel(post.createTime) }}</span>
            </div>
            <div class="vx-tl-content" @click="openPost(post)">
              <div v-if="postImages(post).length === 1" class="vx-tl-photo-single">
                <img :src="thumbOf(postImages(post)[0], 'm')" alt="" loading="lazy" decoding="async" @click.stop="openGallery(post, 0)" />
              </div>
              <div
                v-else-if="postImages(post).length >= 2"
                class="vx-tl-photo-grid"
                :class="`is-cols-${postImages(post).length === 2 || postImages(post).length === 4 ? 2 : 3}`"
              >
                <button
                  v-for="(img, i) in postImages(post).slice(0, 9)"
                  :key="img + i"
                  type="button"
                  class="vx-tl-grid-cell"
                  :aria-label="`预览第 ${i + 1} 张图片`"
                  @click.stop="openGallery(post, i)"
                >
                  <img :src="thumbOf(img, 's')" alt="" loading="lazy" decoding="async" />
                </button>
              </div>
              <span v-if="hasVideo(post)" class="vx-tl-video-tag">视频</span>
              <div class="vx-body vx-tl-title">{{ post.title }}</div>
              <p v-if="snippetOf(post)" class="vx-caption vx-tl-desc">{{ snippetOf(post) }}</p>
              <div class="vx-tl-stats">
                <button
                  type="button"
                  class="vx-like-btn"
                  :class="{ 'is-liked': likedIds.has(String(post.postId)) }"
                  @click.stop="toggleLike(post)"
                >
                  {{ post.likeCount || 0 }} 个赞
                </button>
                <button
                  type="button"
                  class="vx-comment-link"
                  @click.stop="openPostComments(post)"
                >
                  {{ post.commentCount || 0 }} 条评论
                </button>
              </div>
            </div>
          </article>
        </template>

        <div v-if="hasMore" class="vx-load-more">
          <button type="button" class="vx-btn-soft" :disabled="loadingMore" @click="loadMore">
            {{ loadingMore ? '正在加载…' : '加载更早动态' }}
          </button>
        </div>
      </div>
    </div>

    <!-- 修改好友备注底部面板 -->
    <VxSheet :open="remarkOpen" title="修改备注" @close="remarkOpen = false">
      <div class="vx-field">
        <input v-model.trim="remarkDraft" type="text" maxlength="50" placeholder="未设置好友备注，留空可清除" />
      </div>
      <button type="button" class="vx-btn-solid" style="width: 100%; margin-top: 14px;" :disabled="savingRemark" @click="saveRemark">
        {{ savingRemark ? '正在保存…' : '保存备注' }}
      </button>
    </VxSheet>

    <!-- 多图灯箱（G8） -->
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
import { computed, inject, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { fetchForumPosts } from '@/screen/entities/forum/api'
import { resolveMediaUrl } from '@/screen/entities/forum/media'
import { fetchImUserProfile, updateImFriendRemark } from '@/screen/entities/im/api'
import ImageLightbox from '@/screen/shared/ui/ImageLightbox.vue'
import { imageVariant } from '@/utils/imageVariant'
import feedback from '@/utils/feedback'
import { fetchLikedForumPostIds, likeForumPost, unlikeForumPost } from '../api'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxStateView from '../components/VxStateView.vue'
import VxSheet from '../components/VxSheet.vue'
import VxLegacy from '../components/VxLegacy.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const PAGE_SIZE = 20

const goBack = inject('vx-go-back', () => {})
const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const im = useImStore()
const remarks = useRemarkStore()

const userId = computed(() => String(route.params.userId || ''))
const isSelf = computed(() => userId.value === String(auth.userInfo?.userId || ''))

const profile = reactive({ nickName: '', userName: '', avatar: '', signature: '', remark: '', online: false })
const posts = ref([])
const total = ref(0)
const pageNum = ref(1)
const hasMore = ref(false)
const likedIds = ref(new Set())
const loading = ref(true)
const loadingMore = ref(false)
const loadError = ref('')
const remarkOpen = ref(false)
const remarkDraft = ref('')
const savingRemark = ref(false)
const lightbox = reactive({ open: false, urls: [], index: 0 })

const displayName = computed(() => {
  if (isSelf.value) return profile.nickName || auth.displayName || '我'
  return remarks.contactNameOf(profile, '朋友')
})

const coverPhoto = computed(() => {
  for (const p of posts.value) {
    const imgs = postImages(p)
    if (imgs.length) return imgs[0]
  }
  return ''
})

function postImages(post) {
  return (post?.attachments || [])
    .filter((a) => a.kind === 'image' && a.url)
    .map((a) => resolveMediaUrl(a.url))
}

function hasVideo(post) {
  return (post?.attachments || []).some((a) => a.kind === 'video' && a.url)
}

function thumbOf(url, size = 's') {
  return imageVariant(url, size) || url
}

function snippetOf(post) {
  const s = String(post?.content || '').replace(/^#{2,3}\s+/gm, '').replace(/\s+/g, ' ').trim()
  return s.length > 72 ? `${s.slice(0, 72)}…` : s
}

function yearOf(val) {
  const d = new Date(val)
  return Number.isNaN(d.getTime()) ? 0 : d.getFullYear()
}

function showYearHeader(post, idx) {
  const y = yearOf(post.createTime)
  if (!y) return false
  if (idx === 0) return y !== new Date().getFullYear()
  return y !== yearOf(posts.value[idx - 1].createTime)
}

function dayNum(val) {
  const d = new Date(val)
  return Number.isNaN(d.getTime()) ? '--' : String(d.getDate()).padStart(2, '0')
}

function monthLabel(val) {
  const d = new Date(val)
  return Number.isNaN(d.getTime()) ? '' : `${d.getMonth() + 1} 月`
}

function hmLabel(val) {
  const d = new Date(val)
  if (Number.isNaN(d.getTime())) return ''
  return `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`
}

function messageFriend() {
  router.push({ path: '/chat', query: { userId: userId.value } })
}

function openPost(post) {
  router.push({ name: 'PortalForumDetail', params: { id: post.postId }, query: { fromUser: userId.value } })
}

function openPostComments(post) {
  router.push({
    name: 'PortalForumDetail',
    params: { id: post.postId },
    query: { fromUser: userId.value },
    hash: '#forum-comment-input'
  })
}

function openGallery(post, idx) {
  const urls = postImages(post)
  if (!urls.length) return
  lightbox.urls = urls
  lightbox.index = Math.max(0, Math.min(idx, urls.length - 1))
  lightbox.open = true
}

function openRemarkSheet() {
  remarkDraft.value = remarks.friendRemarkOf(profile)
  remarkOpen.value = true
}

async function saveRemark() {
  savingRemark.value = true
  try {
    const id = userId.value
    const updated = await updateImFriendRemark(id, remarkDraft.value.trim())
    im.applyUserProfile(updated)
    if (id !== userId.value) return
    Object.assign(profile, updated)
    remarkOpen.value = false
    feedback.success('备注改好了')
  } catch (err) {
    feedback.error(err?.message || '修改备注失败')
  } finally {
    savingRemark.value = false
  }
}

async function toggleLike(post) {
  if (!auth.isLoggedIn) { router.push('/login'); return }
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
  } catch {
    const revert = new Set(likedIds.value)
    if (wasLiked) revert.add(id)
    else revert.delete(id)
    likedIds.value = revert
    post.likeCount = Math.max(0, Number(post.likeCount || 0) + (wasLiked ? 1 : -1))
  }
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

async function load(reset = true) {
  const nextPage = reset ? 1 : pageNum.value + 1
  if (reset) {
    loading.value = true
    loadError.value = ''
  } else {
    loadingMore.value = true
  }
  try {
    if (reset) {
      const [prof, postsRes] = await Promise.all([
        fetchImUserProfile(userId.value).catch(() => null),
        fetchForumPosts({ userId: userId.value, pageNum: 1, pageSize: PAGE_SIZE })
      ])
      if (prof) Object.assign(profile, prof)
      const rows = postsRes?.records || postsRes?.rows || []
      posts.value = rows
      pageNum.value = 1
      total.value = Number(postsRes?.total ?? rows.length)
      hasMore.value = rows.length > 0 && posts.value.length < total.value
      hydrateLikes(rows)
    } else {
      const postsRes = await fetchForumPosts({ userId: userId.value, pageNum: nextPage, pageSize: PAGE_SIZE })
      const rows = postsRes?.records || postsRes?.rows || []
      posts.value = [...posts.value, ...rows]
      pageNum.value = nextPage
      total.value = Number(postsRes?.total ?? posts.value.length)
      hasMore.value = rows.length > 0 && posts.value.length < total.value
      hydrateLikes(rows)
    }
  } catch (err) {
    if (reset) loadError.value = err?.message || '请检查网络后重试'
    else feedback.error(err?.message || '加载更早动态失败')
  } finally {
    loading.value = false
    loadingMore.value = false
  }
}

function loadMore() {
  if (loadingMore.value || !hasMore.value) return
  load(false)
}

onMounted(() => load(true))
watch(userId, () => load(true))
</script>

<style scoped>
.vx-top-circle {
  width: 46px;
  height: 46px;
  color: var(--ink);
}

.vx-mo-cover {
  position: relative;
  width: 100%;
  height: 224px;
  overflow: hidden;
}

.vx-mo-cover img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-mo-cover-art {
  width: 100%;
  height: 100%;
  background: linear-gradient(155deg, var(--a1), var(--own));
}

.vx-mo-cover-fade {
  position: absolute;
  inset: auto 0 0;
  height: 100px;
  background: linear-gradient(rgba(var(--bg0), 0), var(--bg));
}

.vx-mo-body {
  position: relative;
  margin-top: -54px;
  padding: 0 20px;
  max-width: 560px;
  margin-left: auto;
  margin-right: auto;
}

.vx-feed-head-row {
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 12px;
}

.vx-feed-actions {
  display: flex;
  gap: 8px;
}

.vx-friend-head {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
  margin-bottom: 24px;
}

.vx-name-line {
  display: flex;
  align-items: center;
  gap: 8px;
}

.vx-online-dot {
  font-size: 12px;
  font-weight: 600;
  color: var(--ok);
  padding: 2px 8px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--ok) 14%, transparent);
}

.vx-mo-name {
  margin: 10px 0 4px;
}

.vx-mo-sign {
  margin: 0 0 18px;
  color: var(--sub);
}

.vx-friend-actions {
  display: grid;
  grid-template-columns: 1.35fr 1fr;
  gap: 12px;
  width: 100%;
  max-width: 310px;
}

.vx-mo-count {
  margin-bottom: 14px;
}

.vx-mo-skel {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.vx-timeline {
  display: flex;
  flex-direction: column;
  gap: 24px;
  margin-top: 8px;
}

.vx-tl-year {
  font-size: 20px;
  font-weight: 700;
  color: var(--ink);
  margin-top: 6px;
}

.vx-tl-item {
  box-sizing: border-box;
  padding: 16px;
  display: grid;
  grid-template-columns: minmax(44px, max-content) minmax(0, 1fr);
  gap: clamp(10px, 3.5vw, 16px);
  align-items: start;
}

.vx-tl-date {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
}

.vx-tl-day {
  font-size: 26px;
  line-height: 30px;
  font-weight: 700;
  color: var(--ink);
  font-variant-numeric: tabular-nums;
}

.vx-tl-hm {
  font-size: 11px;
  margin-top: 2px;
}

.vx-tl-content {
  min-width: 0;
  overflow-wrap: anywhere;
  cursor: pointer;
}

.vx-tl-photo-single img {
  width: 100%;
  max-height: 260px;
  object-fit: cover;
  border-radius: 20px;
  display: block;
  margin-bottom: 10px;
}

.vx-tl-photo-grid {
  display: grid;
  gap: 6px;
  margin-bottom: 10px;
}

.vx-tl-photo-grid.is-cols-2 {
  grid-template-columns: repeat(2, 1fr);
}

.vx-tl-photo-grid.is-cols-3 {
  grid-template-columns: repeat(3, 1fr);
}

.vx-tl-grid-cell {
  aspect-ratio: 1;
  border-radius: 14px;
  overflow: hidden;
  background: var(--fill);
}

.vx-tl-grid-cell img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-tl-video-tag {
  display: inline-block;
  padding: 2px 8px;
  border-radius: 999px;
  background: var(--btn);
  color: var(--btnT);
  font-size: 11px;
  font-weight: 600;
  margin-bottom: 6px;
}

.vx-tl-title {
  font-weight: 600;
  margin-bottom: 4px;
}

.vx-tl-desc {
  margin: 0 0 6px;
}

.vx-tl-stats {
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-like-btn,
.vx-comment-link {
  min-height: 36px;
  font-size: 13px;
  line-height: 18px;
  color: var(--sub);
  display: inline-flex;
  align-items: center;
}

.vx-like-btn.is-liked {
  color: var(--on);
  font-weight: 600;
}

.vx-load-more {
  display: flex;
  justify-content: center;
  margin-top: 8px;
}
</style>
