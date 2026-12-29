<template>
  <div class="vx-post-page">
    <VxTopBar mode="detail" :back-label="backLabel" :edge-fade="edgeFade" @back="handleBack">
      <template #actions>
        <VxGlass v-if="post && auth.isLoggedIn" tag="button" type="button" class="vx-top-icon-btn" :radius="22"
          :aria-pressed="saved.has(postId)" :aria-label="saved.has(postId) ? '取消收藏' : '收藏帖子'" @click="toggleSaved">
          <VxIcon :name="saved.has(postId) ? 'check' : 'bookmark'" :size="20" />
        </VxGlass>
        <VxGlass
          v-if="post"
          tag="button"
          type="button"
          kind="thin"
          class="vx-top-icon-btn vx-tap"
          :radius="22"
          aria-label="更多操作"
          @click="menuOpen = true"
        >
          <VxIcon name="ellipsis" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <!-- 加载骨架 -->
    <div v-if="loading" class="vx-page vx-post-loading">
      <div class="vx-skel" style="height: 220px; border-radius: 26px;"></div>
      <div class="vx-skel" style="height: 28px; width: 82%; margin-top: 20px;"></div>
      <div class="vx-skel" style="height: 18px; width: 48%; margin-top: 12px;"></div>
      <div class="vx-skel" style="height: 120px; border-radius: 20px; margin-top: 20px;"></div>
    </div>

    <!-- 错误与不存在兜底 -->
    <div v-else-if="notFound || loadError" class="vx-page vx-post-error">
      <VxStateView
        icon="file"
        :icon-size="140"
        :title="notFound ? '这篇帖子不在了' : '这篇帖子暂时看不了'"
        :desc="notFound ? '作者刚把它删掉，评论也一起收走了' : loadError"
        :primary-label="notFound ? '回论坛看看' : '重新加载'"
        @primary="notFound ? router.replace('/forum') : load()"
      />

      <section v-if="hotFallback.length" class="vx-error-hot">
        <h2 class="vx-section-title">这会儿大家在看</h2>
        <div class="vx-error-grid">
          <button
            v-for="item in hotFallback.slice(0, 4)"
            :key="item.postId"
            type="button"
            class="vx-error-card vx-tap"
            @click="router.push(`/forum/${item.postId}`)"
          >
            <div class="vx-error-thumb">
              <img v-if="firstImage(item)" :src="thumbOf(firstImage(item), 's')" alt="" loading="lazy" decoding="async" />
              <div v-else class="vx-error-thumb-ph">
                <VxGlassIcon name="forum" :size="40" />
              </div>
            </div>
            <div class="vx-row-title vx-error-card-title">{{ item.title }}</div>
            <div class="vx-caption">{{ nameOf(item.userId, item.nickName || item.userName) }} · {{ item.commentCount || 0 }} 条评论</div>
          </button>
        </div>
      </section>
    </div>

    <!-- 正常帖子详情 -->
    <template v-else-if="post">
      <!-- 全宽头图 -->
      <div v-if="heroImage" class="vx-post-hero" @click="openLightbox(0)">
        <img :key="heroImage" :src="thumbOf(heroImage, 'l')" alt="" decoding="async" @error="recoverPhoto($event, heroImage)" />
      </div>

      <article class="vx-post-sheet" :class="{ 'has-hero': Boolean(heroImage) }">
        <h1 class="vx-post-title">{{ post.title }}</h1>

        <!-- 作者行 -->
        <div class="vx-post-author">
          <button type="button" class="vx-post-author-left vx-tap" @click="openUserCard(post.userId, $event)">
            <VxAvatar :src="post.avatar || post.authorAvatar" :name="authorName" :size="44" />
            <div class="vx-post-author-meta">
              <strong class="vx-row-title">{{ authorName }}</strong>
              <span class="vx-caption">{{ formatTime(post.createTime) }} 发布</span>
            </div>
          </button>

          <button
            v-if="isPostMine"
            type="button"
            class="vx-btn-soft sm vx-tap"
            @click="router.push({ path: '/forum', query: { edit: String(post.postId) } })"
          >
            编辑
          </button>
          <button
            v-else-if="post.userId"
            type="button"
            class="vx-btn-soft sm vx-tap"
            @click="router.push({ path: '/chat', query: { userId: String(post.userId) } })"
          >
            发消息
          </button>
        </div>

        <!-- 正文段落与 ## / ### 节标题锚点（G3） -->
        <div v-if="readingBlocks.length" class="vx-post-prose">
          <component
            :is="block.tag"
            v-for="(block, idx) in readingBlocks"
            :id="block.id"
            :key="idx"
            :tabindex="block.id ? -1 : undefined"
            :class="block.tag === 'p' ? 'vx-body vx-prose-p' : `vx-prose-${block.tag}`"
          >
            {{ block.text }}
          </component>
        </div>

        <!-- 其余图片：超过 6 张折叠并提供「展开全部 N 张」（G2） -->
        <div v-if="restImages.length" class="vx-post-gallery-wrap">
          <div class="vx-post-gallery" :class="{ 'is-single': visibleRestImages.length === 1 }">
            <button
              v-for="(att, idx) in visibleRestImages"
              :key="att.url + idx"
              type="button"
              class="vx-gallery-item vx-tap" :aria-label="'查看帖子图片 ' + (idx + 2)"
              @click="openLightbox(idx + 1)"
            >
              <img :src="thumbOf(resolveMediaUrl(att.url), 'm')" alt="" loading="lazy" decoding="async"
                   @error="recoverPhoto($event, resolveMediaUrl(att.url))" />
            </button>
          </div>
          <button
            v-if="hasHiddenImages"
            type="button"
            class="vx-btn-soft sm vx-expand-gallery"
            @click="galleryExpanded = !galleryExpanded"
          >
            {{ galleryExpanded ? '收起图片' : `展开全部 ${imageAttachments.length} 张` }}
          </button>
        </div>

        <!-- 视频附件 -->
        <div v-if="videoAttachments.length" class="vx-post-videos">
          <video
            v-for="vid in videoAttachments"
            :key="vid.url"
            :src="resolveMediaUrl(vid.url)"
            controls
            playsinline
            preload="metadata"
            class="vx-post-video"
          />
        </div>

        <!-- 点赞与评论计数（F14：区分总评论数与分页楼层数） -->
        <div class="vx-post-stats">
          <button
            type="button"
            class="vx-like-pill vx-tap"
            :class="{ 'is-liked': liked }"
            :disabled="liking"
            @click="toggleLike"
          >
            <VxIcon name="flame" :size="16" />
            <span>{{ liked ? '已赞' : '赞一下' }}{{ likeCount > 0 ? ` · ${likeCount}` : '' }}</span>
          </button>
          <span class="vx-caption">{{ postCommentTotal }} 条评论</span>
        </div>

        <!-- 评论列表 -->
        <section class="vx-comments-sec">
          <h2 class="vx-section-title">全部评论</h2>

          <div v-if="commentsLoading && !comments.length" class="vx-comments-skel">
            <div v-for="i in 3" :key="i" class="vx-skel" style="height: 76px; border-radius: 20px;"></div>
          </div>

          <VxStateView
            v-else-if="commentsError && !comments.length"
            icon="cloud"
            :icon-size="110"
            title="评论加载失败"
            :desc="commentsError"
            primary-label="重试"
            @primary="loadComments(true)"
          />

          <p v-else-if="!comments.length" class="vx-callout vx-comments-empty">还没有评论，来说两句吧</p>

          <div v-else class="vx-comment-list">
            <div v-for="c in comments" :key="c.commentId" class="vx-comment-floor">
              <button type="button" class="vx-avatar-tap vx-tap" aria-label="查看用户资料" @click="openUserCard(c.userId, $event)">
                <VxAvatar :src="c.avatar" :name="nameOf(c.userId, c.nickName || c.userName)" :size="38" />
              </button>
              <div class="vx-comment-main">
                <div class="vx-comment-head">
                  <strong class="vx-callout">{{ nameOf(c.userId, c.nickName || c.userName) }}</strong>
                  <span v-if="String(c.userId) === String(post.userId)" class="vx-lz-tag">楼主</span>
                  <span class="vx-caption">{{ c.floor }}楼 · {{ formatTime(c.createTime) }}</span>
                </div>
                <p v-if="c.content" class="vx-body vx-comment-text">{{ c.content }}</p>

                <div v-if="commentImages(c).length" class="vx-comment-media">
                  <button
                    v-for="(imgUrl, iIdx) in commentImages(c)"
                    :key="imgUrl + iIdx"
                    type="button"
                    class="vx-comment-img-btn"
                    aria-label="预览评论图片"
                    @click="openCustomLightbox(commentImages(c), iIdx)"
                  >
                    <img :src="thumbOf(imgUrl, 's')" alt="" class="vx-comment-img" loading="lazy" decoding="async" />
                  </button>
                </div>

                <div class="vx-comment-ops">
                  <button v-if="auth.isLoggedIn" type="button" class="vx-text-op" @click="startReply(c, c)">回复</button>
                  <button v-if="canDeleteComment(c)" type="button" class="vx-text-op is-danger" @click="askDeleteComment(c, null)">删除</button>
                </div>

                <!-- 楼内回复（F6：支持展示回复带图；F22：过多时折叠） -->
                <div v-if="c.replies?.length" class="vx-reply-box">
                  <div v-for="r in visibleReplies(c)" :key="r.commentId" class="vx-reply-item">
                    <div class="vx-reply-head">
                      <button type="button" class="vx-reply-author" @click="openUserCard(r.userId, $event)">
                        {{ nameOf(r.userId, r.nickName || r.userName) }}
                      </button>
                      <span v-if="r.replyToNickName" class="vx-caption">
                        回复 {{ nameOf(r.replyToUserId, r.replyToNickName) }}
                      </span>
                      <span class="vx-caption">{{ formatTime(r.createTime) }}</span>
                    </div>
                    <p v-if="r.content" class="vx-callout vx-reply-text">{{ r.content }}</p>
                    <div v-if="commentImages(r).length" class="vx-comment-media">
                      <button
                        v-for="(imgUrl, rIdx) in commentImages(r)"
                        :key="imgUrl + rIdx"
                        type="button"
                        class="vx-comment-img-btn"
                        aria-label="预览回复图片"
                        @click="openCustomLightbox(commentImages(r), rIdx)"
                      >
                        <img :src="thumbOf(imgUrl, 's')" alt="" class="vx-comment-img is-reply" loading="lazy" decoding="async" />
                      </button>
                    </div>
                    <div class="vx-comment-ops">
                      <button v-if="auth.isLoggedIn" type="button" class="vx-text-op" @click="startReply(c, r)">回复</button>
                      <button v-if="canDeleteComment(r)" type="button" class="vx-text-op is-danger" @click="askDeleteComment(r, c)">删除</button>
                    </div>
                  </div>
                  <button
                    v-if="c.replies.length > REPLY_FOLD_LIMIT && !expandedFloors.has(String(c.commentId))"
                    type="button"
                    class="vx-expand-replies"
                    @click="expandFloor(c.commentId)"
                  >
                    展开其余 {{ c.replies.length - REPLY_FOLD_LIMIT }} 条回复
                  </button>
                </div>
              </div>
            </div>
          </div>

          <div v-if="commentsHasMore" class="vx-load-more">
            <button type="button" class="vx-btn-soft sm" :disabled="commentsLoadingMore" @click="loadMoreComments">
              {{ commentsLoadingMore ? '加载中…' : '查看更多评论' }}
            </button>
          </div>
        </section>
      </article>

      <!-- 独立评论输入子组件（F17：打字不再触发整页重渲染） -->
      <VxCommentBar
        ref="commentBarRef"
        :post-id="postId"
        :is-logged-in="auth.isLoggedIn"
        :reply-target="replyTarget"
        @clear-reply="replyTarget = null"
        @require-login="goLogin"
        @created="onCommentCreated"
      />
    </template>

    <!-- 更多菜单 -->
    <VxSheet :open="menuOpen" title="帖子操作" @close="menuOpen = false">
      <div class="vx-menu-list">
        <button type="button" class="vx-menu-row vx-tap" @click="copyLink">
          <VxIcon name="link" :size="20" />
          <span>复制帖子链接</span>
        </button>
        <button v-if="isPostMine" type="button" class="vx-menu-row vx-tap" @click="editPost">
          <VxIcon name="pencil" :size="20" />
          <span>编辑这篇帖子</span>
        </button>
        <button v-if="isPostMine" type="button" class="vx-menu-row is-danger vx-tap" @click="requestDeletePost">
          <VxIcon name="x" :size="20" />
          <span>删除这篇帖子</span>
        </button>
      </div>
    </VxSheet>

    <!-- F1 P0：删帖二次确认 -->
    <VxSheet :open="deletePostConfirmOpen" title="删除这篇帖子？" @close="deletePostConfirmOpen = false">
      <p class="vx-body" style="margin: 0 0 18px; color: var(--sub);">
        删除后帖子与其下评论将不再展示，该操作不可恢复。
      </p>
      <div style="display: flex; flex-direction: column; gap: 10px;">
        <button type="button" class="vx-btn-danger" style="width: 100%;" :disabled="deleteBusy" @click="executeDeletePost">
          {{ deleteBusy ? '删除中…' : '确认删除' }}
        </button>
        <button type="button" class="vx-btn-soft lg" style="width: 100%;" @click="deletePostConfirmOpen = false">取消</button>
      </div>
    </VxSheet>

    <!-- F1 P0：删评论二次确认（带级联回复数量提示） -->
    <VxSheet
      :open="Boolean(deleteCommentTarget)"
      :title="deleteCommentCascade > 0 ? '删除这条评论及其回复？' : '删除这条评论？'"
      @close="deleteCommentTarget = null"
    >
      <p class="vx-body" style="margin: 0 0 18px; color: var(--sub);">
        {{ deleteCommentCascade > 0
          ? `该楼层下还有 ${deleteCommentCascade} 条回复，将一并删除，该操作不可恢复。`
          : '删除后将不再展示，该操作不可恢复。' }}
      </p>
      <div style="display: flex; flex-direction: column; gap: 10px;">
        <button type="button" class="vx-btn-danger" style="width: 100%;" :disabled="deleteBusy" @click="executeDeleteComment">
          {{ deleteBusy ? '删除中…' : '确认删除' }}
        </button>
        <button type="button" class="vx-btn-soft lg" style="width: 100%;" @click="deleteCommentTarget = null">取消</button>
      </div>
    </VxSheet>

    <!-- F7 / F10：复用支持翻页、双指缩放、返回键关闭的 ImageLightbox -->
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
import { computed, inject, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useRemarkStore } from '@/screen/app/store/remark'
import {
  deleteForumComment,
  deleteForumPost,
  fetchForumComments,
  fetchForumPost,
  fetchHotForumPosts
} from '@/screen/entities/forum/api'
import { resolveMediaUrl } from '@/screen/entities/forum/media'
import { forumOrigin } from '@/screen/features/forum/forumReturn'
import { openProfileCard } from '@/screen/features/im/profileCard'
import ImageLightbox from '@/screen/shared/ui/ImageLightbox.vue'
import { copyText } from '@/utils/clipboard'
import { imageVariant } from '@/utils/imageVariant'
import feedback from '@/utils/feedback'
import { fetchLikedForumPostIds, likeForumPost, unlikeForumPost } from '../api'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxStateView from '../components/VxStateView.vue'
import VxSheet from '../components/VxSheet.vue'
import VxLegacy from '../components/VxLegacy.vue'
import VxCommentBar from '../components/VxCommentBar.vue'
import { useLeaveGuard } from '../composables/useBackLayer'

defineProps({ edgeFade: { type: Number, default: 0 } })

const REPLY_FOLD_LIMIT = 3
const COMMENTS_PAGE_SIZE = 10

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const remarks = useRemarkStore()
const goBack = inject('vx-go-back', () => router.replace('/forum'))

const postId = computed(() => String(route.params.id || ''))
const loading = ref(true)
const notFound = ref(false)
const loadError = ref('')
const post = ref(null)
const hotFallback = ref([])

const liked = ref(false)
const likeCount = ref(0)
const liking = ref(false)

const comments = ref([])
const commentsLoading = ref(false)
const commentsLoadingMore = ref(false)
const commentsError = ref('')
const commentsPage = ref(1)
const commentsHasMore = ref(false)
const floorTotal = ref(0)
const postCommentTotal = ref(0)
const expandedFloors = ref(new Set())

const replyTarget = ref(null)
import { useCollection } from '../composables/useCollection'
const saved = useCollection('posts',500)
function toggleSaved() {
  if (!post.value || !auth.isLoggedIn) return
  const id=String(postId.value)
  if(saved.has(id)) {
    if(saved.remove(id)) feedback.info('已取消收藏')
  } else if(saved.add({id,title:post.value.title || '帖子'})) feedback.success('已收藏，可在论坛顶部查看')
}
const menuOpen = ref(false)
const deletePostConfirmOpen = ref(false)
const deleteCommentTarget = ref(null) // { target, parentFloor }
const deleteBusy = ref(false)
const galleryExpanded = ref(false)
const commentBarRef = ref(null)

const lightbox = reactive({ open: false, urls: [], index: 0 })

useLeaveGuard(() => Boolean(commentBarRef.value?.isDirty?.()), {
  title: '放弃未发送的评论？',
  desc: '离开后，已经输入的评论和待上传图片会丢失。',
  confirmLabel: '放弃并离开',
  cancelLabel: '继续编辑',
  onConfirm: () => commentBarRef.value?.discardDraft?.()
})

const isPostMine = computed(() => Boolean(auth.userInfo?.userId && post.value && String(post.value.userId) === String(auth.userInfo.userId)))
const authorName = computed(() => post.value ? nameOf(post.value.userId, post.value.nickName || post.value.userName) : '站友')

const backLabel = computed(() => {
  if (route.query.fromHome === '1') return '返回首页'
  if (route.query.fromUser) return '返回动态'
  return '返回论坛'
})

const imageAttachments = computed(() => (post.value?.attachments || []).filter((a) => a.kind === 'image' && a.url))
const videoAttachments = computed(() => (post.value?.attachments || []).filter((a) => a.kind === 'video' && a.url))
const heroImage = computed(() => imageAttachments.value[0] ? resolveMediaUrl(imageAttachments.value[0].url) : '')
const restImages = computed(() => imageAttachments.value.slice(1))
const hasHiddenImages = computed(() => imageAttachments.value.length > 6)
const visibleRestImages = computed(() => (
  hasHiddenImages.value && !galleryExpanded.value ? restImages.value.slice(0, 5) : restImages.value
))

// G3: 解析正文中的 ## / ### 为标题并带 post-section-N 锚点
const readingBlocks = computed(() => {
  const text = String(post.value?.content || '').trim()
  if (!text) return []
  const blocks = []
  let para = []
  let headingNo = 0
  const flush = () => {
    const raw = para.join('\n').trim()
    if (raw) blocks.push({ tag: 'p', text: raw })
    para = []
  }
  for (const line of text.split(/\r?\n/)) {
    const m = /^(#{2,3})[\t ]+(\S.*)$/.exec(line)
    if (m) {
      flush()
      blocks.push({ tag: `h${m[1].length}`, id: `post-section-${++headingNo}`, text: m[2].trimEnd() })
    } else if (!line.trim()) {
      flush()
    } else {
      para.push(line)
    }
  }
  flush()
  return blocks
})

const deleteCommentCascade = computed(() => {
  const item = deleteCommentTarget.value?.target
  if (!item || item.rootCommentId) return 0
  return item.replies?.length || 0
})

function nameOf(uid, fallback) {
  return (uid ? remarks.displayNameOf(uid, fallback) : '') || fallback || '站友'
}

function firstImage(item) {
  const img = (item?.attachments || []).find((a) => a.kind === 'image' && a.url)
  return img ? resolveMediaUrl(img.url) : ''
}

function commentImages(item) {
  return (item?.attachments || [])
    .filter((a) => a.kind === 'image' && a.url)
    .map((a) => resolveMediaUrl(a.url))
}

function recoverPhoto(event, original) {
  const image = event.currentTarget
  if (image.dataset.fallback) return
  if (image.getAttribute('src') !== original && original) {
    image.src = original
    return
  }
  image.dataset.fallback = 'true'
  image.alt = '图片加载失败，点按查看原图'
  image.src = '/images/liquid/A1.jpg'
}

function thumbOf(url, size = 'm') {
  return imageVariant(url, size) || url
}

function formatTime(val) {
  if (!val) return ''
  const d = new Date(val)
  if (Number.isNaN(d.getTime())) return String(val)
  const now = new Date()
  const hh = String(d.getHours()).padStart(2, '0')
  const mm = String(d.getMinutes()).padStart(2, '0')
  if (d.toDateString() === now.toDateString()) return `今天 ${hh}:${mm}`
  const diff = Math.floor((now - d) / 86400000)
  if (diff === 1) return `昨天 ${hh}:${mm}`
  return `${d.getMonth() + 1}月${d.getDate()}日 ${hh}:${mm}`
}

function canDeleteComment(c) {
  const uid = auth.userInfo?.userId
  if (!uid) return false
  return isPostMine.value || String(c.userId) === String(uid)
}

function visibleReplies(floor) {
  const list = floor.replies || []
  if (list.length <= REPLY_FOLD_LIMIT || expandedFloors.value.has(String(floor.commentId))) return list
  return list.slice(0, REPLY_FOLD_LIMIT)
}

function expandFloor(commentId) {
  const next = new Set(expandedFloors.value)
  next.add(String(commentId))
  expandedFloors.value = next
}

function openUserCard(uid, event) {
  if (!uid) return
  if (auth.isLoggedIn) openProfileCard(uid, event)
  else router.push(`/moments/${uid}`)
}

function openLightbox(index) {
  const urls = imageAttachments.value.map((a) => resolveMediaUrl(a.url))
  if (!urls.length) return
  lightbox.urls = urls
  lightbox.index = Math.max(0, Math.min(index, urls.length - 1))
  lightbox.open = true
}

function openCustomLightbox(urls, idx) {
  if (!urls?.length) return
  lightbox.urls = urls
  lightbox.index = Math.max(0, Math.min(idx, urls.length - 1))
  lightbox.open = true
}

function goLogin() {
  const redirect = router.resolve({
    name: 'PortalForumDetail',
    params: route.params,
    query: route.query,
    hash: '#forum-comment-input'
  }).fullPath
  router.push({ name: 'UserLogin', query: { redirect } })
}

function handleBack() {
  const back = history.state?.back
  const origin = forumOrigin(router, route.query.fromForum)
  if (route.query.fromHome === '1' && back === '/') {
    router.back()
    return
  }
  if (forumOrigin(router, back)) {
    router.back()
    return
  }
  if (route.query.fromUser && back && router.resolve(back).name === 'PortalUserMoments') {
    router.back()
    return
  }
  if (typeof route.query.fromUser === 'string' && /^\d+$/.test(route.query.fromUser)) {
    router.push({ name: 'PortalUserMoments', params: { userId: route.query.fromUser } })
    return
  }
  if (origin) {
    router.push({ ...origin, state: { restoreForumList: true } })
    return
  }
  goBack('/forum')
}

async function scrollToHashTarget() {
  const hash = route.hash
  if (!hash) return
  await nextTick()
  if (hash === '#forum-comment-input') {
    commentBarRef.value?.focusInput?.()
    return
  }
  const el = document.getElementById(hash.slice(1))
  el?.scrollIntoView({ behavior: 'smooth', block: 'start' })
}

let loadSeq = 0

async function load() {
  if (!postId.value) return
  const seq = ++loadSeq
  loading.value = true
  notFound.value = false
  loadError.value = ''
  galleryExpanded.value = false
  expandedFloors.value = new Set()
  try {
    const data = await fetchForumPost(postId.value)
    if (seq !== loadSeq) return
    post.value = data
    likeCount.value = Number(data?.likeCount || 0)
    postCommentTotal.value = Number(data?.commentCount || 0)
    if (auth.isLoggedIn) {
      fetchLikedForumPostIds([data.postId]).then((ids) => {
        if (seq !== loadSeq) return
        liked.value = Array.isArray(ids) && ids.some((id) => String(id) === String(data.postId))
      }).catch(() => {})
    }
    loadComments(true)
    scrollToHashTarget()
  } catch (err) {
    if (seq !== loadSeq) return
    const status = err?.response?.status ?? err?.code
    if (status === 404 || /不存在|已删/.test(err?.message || '')) {
      notFound.value = true
      fetchHotForumPosts().then((list) => {
        hotFallback.value = Array.isArray(list) ? list : []
      }).catch(() => {})
    } else {
      loadError.value = err?.message || '请稍后再试'
    }
  } finally {
    if (seq === loadSeq) loading.value = false
  }
}

async function loadComments(reset = true) {
  const nextPage = reset ? 1 : commentsPage.value + 1
  if (reset) {
    commentsLoading.value = true
    commentsError.value = ''
  } else {
    commentsLoadingMore.value = true
  }
  try {
    const res = await fetchForumComments(postId.value, { pageNum: nextPage, pageSize: COMMENTS_PAGE_SIZE })
    const records = res?.records || res?.rows || []
    if (reset) {
      comments.value = records
      commentsPage.value = 1
    } else {
      comments.value = [...comments.value, ...records]
      commentsPage.value = nextPage
    }
    floorTotal.value = Number(res?.total ?? comments.value.length)
    commentsHasMore.value = comments.value.length < floorTotal.value
  } catch (err) {
    if (reset) commentsError.value = err?.message || '加载评论失败，请重试'
    else feedback.error(err?.message || '加载更多评论失败')
  } finally {
    commentsLoading.value = false
    commentsLoadingMore.value = false
  }
}

function loadMoreComments() {
  if (commentsLoadingMore.value || !commentsHasMore.value) return
  loadComments(false)
}

async function toggleLike() {
  if (!auth.isLoggedIn) {
    goLogin()
    return
  }
  if (liking.value || !post.value) return
  liking.value = true
  const prevLiked = liked.value
  const prevCount = likeCount.value
  liked.value = !prevLiked
  likeCount.value = Math.max(0, prevCount + (liked.value ? 1 : -1))
  try {
    const res = liked.value ? await likeForumPost(post.value.postId) : await unlikeForumPost(post.value.postId)
    if (res) {
      liked.value = Boolean(res.liked)
      likeCount.value = Number(res.likeCount ?? likeCount.value)
    }
  } catch (err) {
    liked.value = prevLiked
    likeCount.value = prevCount
    feedback.error(err?.message || '点赞失败')
  } finally {
    liking.value = false
  }
}

function startReply(floor, target) {
  replyTarget.value = {
    floorId: floor.commentId,
    replyToCommentId: target.commentId,
    label: nameOf(target.userId, target.nickName || target.userName)
  }
}

function onCommentCreated({ comment: created, replyTarget: target }) {
  if (target) {
    const floor = comments.value.find((c) => c.commentId === target.floorId)
    if (floor) {
      if (!Array.isArray(floor.replies)) floor.replies = []
      floor.replies.push(created)
      expandFloor(floor.commentId)
    } else {
      loadComments(true)
    }
  } else {
    comments.value.push(created)
    floorTotal.value += 1
  }
  postCommentTotal.value += 1
  replyTarget.value = null
}

function askDeleteComment(target, parentFloor) {
  deleteCommentTarget.value = { target, parentFloor }
}

async function executeDeleteComment() {
  if (!deleteCommentTarget.value || deleteBusy.value) return
  const { target, parentFloor } = deleteCommentTarget.value
  const cascade = deleteCommentCascade.value
  deleteBusy.value = true
  try {
    await deleteForumComment(postId.value, target.commentId)
    if (parentFloor) {
      parentFloor.replies = (parentFloor.replies || []).filter((r) => r.commentId !== target.commentId)
    } else {
      comments.value = comments.value.filter((c) => c.commentId !== target.commentId)
      floorTotal.value = Math.max(0, floorTotal.value - 1)
    }
    postCommentTotal.value = Math.max(0, postCommentTotal.value - 1 - cascade)
    deleteCommentTarget.value = null
    feedback.success('评论已删除')
  } catch (err) {
    feedback.error(err?.message || '删除失败')
  } finally {
    deleteBusy.value = false
  }
}

async function copyLink() {
  menuOpen.value = false
  const ok = await copyText(window.location.href)
  if (ok) feedback.success('链接已复制')
  else feedback.info(window.location.href)
}

function editPost() {
  menuOpen.value = false
  router.push({ path: '/forum', query: { edit: String(post.value.postId) } })
}

function requestDeletePost() {
  menuOpen.value = false
  deletePostConfirmOpen.value = true
}

async function executeDeletePost() {
  if (!post.value || deleteBusy.value) return
  deleteBusy.value = true
  try {
    await deleteForumPost(post.value.postId)
    deletePostConfirmOpen.value = false
    feedback.success('帖子已删除')
    handleBack()
  } catch (err) {
    feedback.error(err?.message || '删帖失败')
  } finally {
    deleteBusy.value = false
  }
}

onMounted(load)
watch(postId, () => load())
</script>

<style scoped>
.vx-post-page {
  min-height: 100%;
  position: relative;
}

.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-post-hero {
  width: 100%;
  height: 320px;
  overflow: hidden;
  background: var(--fill);
  cursor: pointer;
}

.vx-post-hero img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-post-sheet {
  position: relative;
  max-width: 560px;
  margin: 0 auto;
  padding: calc(74px + var(--vx-safe-top)) 20px calc(118px + var(--vx-safe-bottom));
}

.vx-post-sheet.has-hero {
  margin-top: -28px;
  padding-top: 24px;
  border-radius: 28px 28px 0 0;
  background: var(--bg);
}

.vx-post-title {
  margin: 0 0 16px;
  font-size: 24px;
  line-height: 32px;
  font-weight: 700;
  color: var(--ink);
}

.vx-post-author {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 18px;
}

.vx-post-author-left {
  display: flex;
  align-items: center;
  gap: 10px;
  text-align: left;
  min-width: 0;
}

.vx-post-author-meta {
  display: flex;
  flex-direction: column;
  min-width: 0;
}

.vx-post-prose {
  margin-bottom: 18px;
}

.vx-prose-p {
  margin: 0 0 12px;
  white-space: pre-line;
  overflow-wrap: anywhere;
}

.vx-prose-h2 {
  margin: 20px 0 10px;
  font-size: 20px;
  line-height: 28px;
  font-weight: 700;
  color: var(--ink);
}

.vx-prose-h3 {
  margin: 16px 0 8px;
  font-size: 17px;
  line-height: 24px;
  font-weight: 600;
  color: var(--ink);
}

.vx-post-gallery-wrap {
  margin-bottom: 18px;
}

.vx-post-gallery {
  display: grid;
  grid-template-columns: repeat(2, 1fr);
  gap: 8px;
}

.vx-post-gallery.is-single {
  grid-template-columns: 1fr;
}

.vx-gallery-item {
  border-radius: 18px;
  overflow: hidden;
  background: var(--fill);
  aspect-ratio: 4 / 3;
}

.vx-gallery-item img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-expand-gallery {
  margin-top: 10px;
  width: 100%;
}

.vx-post-videos {
  display: flex;
  flex-direction: column;
  gap: 10px;
  margin-bottom: 18px;
}

.vx-post-video {
  width: 100%;
  max-height: 360px;
  border-radius: 18px;
  background: #000;
}

.vx-post-stats {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 12px 0 18px;
  border-bottom: 1px solid color-mix(in srgb, var(--ink) 8%, transparent);
}

.vx-like-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 44px;
  padding: 0 16px;
  border-radius: 22px;
  background: var(--card);
  color: var(--ink);
  font-size: 14px;
  font-weight: 600;
  box-shadow: var(--vx-sh-card);
}

.vx-like-pill.is-liked {
  background: var(--btn);
  color: var(--btnT);
}

.vx-comments-sec {
  margin-top: 20px;
}

.vx-comments-empty {
  color: var(--sub);
  text-align: center;
  padding: 24px 0;
}

.vx-comment-list {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.vx-comment-floor {
  display: flex;
  align-items: flex-start;
  gap: 10px;
}

.vx-avatar-tap {
  flex: none;
  min-width: 44px;
  min-height: 44px;
  display: flex;
  align-items: flex-start;
  justify-content: center;
}

.vx-comment-main {
  flex: 1;
  min-width: 0;
}

.vx-comment-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 4px;
}

.vx-lz-tag {
  font-size: 11px;
  padding: 1px 6px;
  border-radius: 8px;
  background: var(--btn);
  color: var(--btnT);
  font-weight: 600;
}

.vx-comment-text {
  margin: 0 0 8px;
  white-space: pre-line;
  overflow-wrap: anywhere;
}

.vx-comment-media {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 8px;
}

.vx-comment-img-btn {
  border-radius: 12px;
  overflow: hidden;
  background: var(--fill);
}

.vx-comment-img {
  width: 88px;
  height: 88px;
  object-fit: cover;
  display: block;
}

.vx-comment-img.is-reply {
  width: 72px;
  height: 72px;
}

.vx-comment-ops {
  display: flex;
  align-items: center;
  gap: 4px;
}

.vx-text-op {
  min-height: 44px;
  min-width: 44px;
  padding: 0 8px;
  font-size: 13px;
  font-weight: 500;
  color: var(--sub);
  display: inline-flex;
  align-items: center;
  justify-content: center;
}

.vx-text-op.is-danger {
  color: var(--err);
}

.vx-reply-box {
  margin-top: 6px;
  padding: 10px 12px;
  border-radius: 16px;
  background: var(--fill);
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-reply-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
  margin-bottom: 2px;
}

.vx-reply-author {
  font-size: 13px;
  font-weight: 600;
  color: var(--ink);
}

.vx-reply-text {
  margin: 0 0 4px;
  white-space: pre-line;
  overflow-wrap: anywhere;
}

.vx-expand-replies {
  min-height: 44px;
  color: var(--on);
  font-size: 13px;
  font-weight: 600;
  text-align: left;
}

.vx-load-more {
  display: flex;
  justify-content: center;
  margin-top: 18px;
}

.vx-menu-list {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.vx-menu-row {
  width: 100%;
  min-height: 50px;
  padding: 0 12px;
  border-radius: 16px;
  display: flex;
  align-items: center;
  gap: 12px;
  font-size: 16px;
  color: var(--ink);
}

.vx-menu-row.is-danger {
  color: var(--err);
}

.vx-error-hot {
  margin-top: 24px;
}

.vx-error-grid {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 12px;
}

.vx-error-card {
  text-align: left;
  background: var(--card);
  border-radius: 20px;
  padding: 10px;
  box-shadow: var(--vx-sh-card);
}

.vx-error-thumb {
  height: 96px;
  border-radius: 14px;
  overflow: hidden;
  margin-bottom: 8px;
  background: var(--fill);
}

.vx-error-thumb img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-error-thumb-ph {
  width: 100%;
  height: 100%;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-error-card-title {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  margin-bottom: 4px;
}
</style>
