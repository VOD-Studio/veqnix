<template>
  <div class="vx-post-page">
    <VxTopBar mode="detail" :edge-fade="edgeFade">
      <template #actions>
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

    <!-- AppError 1:1 复刻：帖子不在了 + 这会儿大家在看 -->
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
              <img v-if="firstImage(item)" :src="firstImage(item)" alt="" />
              <div v-else class="vx-error-thumb-ph">
                <VxGlassIcon name="forum" :size="40" />
              </div>
            </div>
            <div class="vx-row-title vx-error-card-title">{{ item.title }}</div>
            <div class="vx-caption">{{ item.commentCount || 0 }} 条评论</div>
          </button>
        </div>
      </section>
    </div>

    <!-- 正常帖子详情（AppPost 1:1 复刻） -->
    <template v-else-if="post">
      <!-- 全宽头图（有图附件时呈现） -->
      <div v-if="heroImage" class="vx-post-hero" @click="openLightbox(0)">
        <img :src="heroImage" alt="" />
      </div>

      <article class="vx-post-sheet" :class="{ 'has-hero': Boolean(heroImage) }">
        <h1 class="vx-post-title">{{ post.title }}</h1>

        <!-- 作者行 + 发消息 / 编辑按钮 -->
        <div class="vx-post-author">
          <button type="button" class="vx-post-author-left vx-tap" @click="openAuthorProfile">
            <VxAvatar :src="post.avatar" :name="authorName" :size="44" />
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

        <!-- 正文段落 -->
        <div v-if="paragraphs.length" class="vx-post-prose">
          <p v-for="(para, idx) in paragraphs" :key="idx" class="vx-body">{{ para }}</p>
        </div>

        <!-- 其余图片 & 视频附件 -->
        <div v-if="restImages.length" class="vx-post-gallery" :class="{ 'is-single': restImages.length === 1 }">
          <button
            v-for="(att, idx) in restImages"
            :key="att.url"
            type="button"
            class="vx-gallery-item vx-tap"
            @click="openLightbox(idx + 1)"
          >
            <img :src="resolveMediaUrl(att.url)" alt="" loading="lazy" />
          </button>
        </div>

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

        <!-- 点赞与评论计数 -->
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
          <span class="vx-caption">{{ totalComments }} 条评论</span>
        </div>

        <!-- 评论列表 -->
        <section class="vx-comments-sec">
          <h2 class="vx-section-title">全部评论</h2>

          <div v-if="commentsLoading && !comments.length" class="vx-comments-skel">
            <div v-for="i in 3" :key="i" class="vx-skel" style="height: 76px; border-radius: 20px;"></div>
          </div>

          <p v-else-if="!comments.length" class="vx-callout vx-comments-empty">还没有评论，来说两句吧</p>

          <div v-else class="vx-comment-list">
            <div v-for="c in comments" :key="c.commentId" class="vx-comment-floor">
              <button type="button" class="vx-tap" @click="c.userId && router.push(`/moments/${c.userId}`)">
                <VxAvatar :src="c.avatar" :name="nameOf(c.userId, c.nickName || c.userName)" :size="36" />
              </button>
              <div class="vx-comment-main">
                <div class="vx-comment-head">
                  <strong class="vx-callout">{{ nameOf(c.userId, c.nickName || c.userName) }}</strong>
                  <span v-if="String(c.userId) === String(post.userId)" class="vx-lz-tag">楼主</span>
                  <span class="vx-caption">{{ c.floor }}楼 · {{ formatTime(c.createTime) }}</span>
                </div>
                <p v-if="c.content" class="vx-body vx-comment-text">{{ c.content }}</p>

                <div v-if="c.attachments?.length" class="vx-comment-media">
                  <img
                    v-for="att in c.attachments.filter((a) => a.kind === 'image')"
                    :key="att.url"
                    :src="resolveMediaUrl(att.url)"
                    alt=""
                    class="vx-comment-img"
                    @click="openCustomLightbox(c.attachments, att.url)"
                  />
                </div>

                <div class="vx-comment-ops">
                  <button v-if="auth.isLoggedIn" type="button" class="vx-text-op" @click="startReply(c, c)">回复</button>
                  <button v-if="canDeleteComment(c)" type="button" class="vx-text-op is-danger" @click="removeComment(c)">删除</button>
                </div>

                <!-- 楼内回复 -->
                <div v-if="c.replies?.length" class="vx-reply-box">
                  <div v-for="r in c.replies" :key="r.commentId" class="vx-reply-item">
                    <div class="vx-reply-head">
                      <strong class="vx-caption" style="color: var(--ink); font-weight: 600;">
                        {{ nameOf(r.userId, r.nickName || r.userName) }}
                      </strong>
                      <span v-if="r.replyToNickName" class="vx-caption">
                        回复 {{ nameOf(r.replyToUserId, r.replyToNickName) }}
                      </span>
                      <span class="vx-caption">{{ formatTime(r.createTime) }}</span>
                    </div>
                    <p v-if="r.content" class="vx-callout vx-reply-text">{{ r.content }}</p>
                    <div class="vx-comment-ops">
                      <button v-if="auth.isLoggedIn" type="button" class="vx-text-op" @click="startReply(c, r)">回复</button>
                      <button v-if="canDeleteComment(r)" type="button" class="vx-text-op is-danger" @click="removeComment(r, c)">删除</button>
                    </div>
                  </div>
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

      <!-- 底部悬浮液态玻璃评论条（AppPost 1:1 复刻） -->
      <div class="vx-post-dock">
        <div v-if="replyTarget" class="vx-reply-banner">
          <span class="vx-caption">回复 {{ replyTarget.label }}</span>
          <button type="button" class="vx-tap" aria-label="取消回复" @click="replyTarget = null">
            <VxIcon name="x" :size="14" />
          </button>
        </div>

        <div v-if="pendingImages.length" class="vx-comment-pending">
          <div v-for="(img, idx) in pendingImages" :key="img.url" class="vx-cp-thumb">
            <img :src="resolveMediaUrl(img.url)" alt="" />
            <button type="button" class="vx-cp-rm" aria-label="移除图片" @click="pendingImages.splice(idx, 1)">
              <VxIcon name="x" :size="12" />
            </button>
          </div>
        </div>

        <VxGlass kind="thick" :radius="26" class="vx-comment-bar">
          <input
            ref="commentInputRef"
            v-model="commentText"
            type="text"
            :placeholder="auth.isLoggedIn ? (replyTarget ? `回复 ${replyTarget.label}` : '写评论') : '登录后写评论'"
            class="vx-comment-input"
            @focus="!auth.isLoggedIn && goLogin()"
            @keydown.enter.prevent="submitComment"
          />
          <button type="button" class="vx-bar-btn vx-tap" aria-label="添加图片" @click="pickImage">
            <VxIcon name="image" :size="20" />
          </button>
          <button
            v-if="commentText.trim() || pendingImages.length"
            type="button"
            class="vx-bar-send vx-tap"
            :disabled="sendingComment"
            @click="submitComment"
          >
            {{ sendingComment ? '…' : '发送' }}
          </button>
          <button v-else type="button" class="vx-bar-btn vx-tap" aria-label="插入表情" @click="emojiOpen = !emojiOpen">
            <VxIcon name="smile" :size="20" />
          </button>
        </VxGlass>

        <div v-if="emojiOpen" class="vx-emoji-tray">
          <button
            v-for="e in quickEmojis"
            :key="e"
            type="button"
            class="vx-emoji-item vx-tap"
            @click="commentText += e"
          >
            {{ e }}
          </button>
        </div>

        <input ref="fileInputRef" type="file" accept="image/*" hidden @change="onPickImage" />
      </div>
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
        <button v-if="isPostMine" type="button" class="vx-menu-row is-danger vx-tap" @click="confirmDeletePost">
          <VxIcon name="x" :size="20" />
          <span>删除这篇帖子</span>
        </button>
      </div>
    </VxSheet>

    <!-- 全屏灯箱 -->
    <Teleport to="body">
      <div v-if="lightbox.open" class="vx-lightbox" @click="lightbox.open = false">
        <img :src="lightbox.urls[lightbox.index]" alt="" @click.stop />
        <button type="button" class="vx-lb-close" aria-label="关闭预览" @click="lightbox.open = false">
          <VxIcon name="x" :size="22" />
        </button>
      </div>
    </Teleport>
  </div>
</template>

<script setup>
import { computed, inject, nextTick, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useRemarkStore } from '@/screen/app/store/remark'
import {
  createForumComment,
  deleteForumComment,
  deleteForumPost,
  fetchForumComments,
  fetchForumPost,
  fetchHotForumPosts,
  uploadForumFile
} from '@/screen/entities/forum/api'
import { resolveMediaUrl } from '@/screen/entities/forum/media'
import { fetchLikedForumPostIds, likeForumPost, unlikeForumPost } from '../api'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxStateView from '../components/VxStateView.vue'
import VxSheet from '../components/VxSheet.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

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
const commentsPage = ref(1)
const commentsHasMore = ref(false)
const totalComments = ref(0)

const commentText = ref('')
const pendingImages = ref([])
const replyTarget = ref(null)
const sendingComment = ref(false)
const emojiOpen = ref(false)
const menuOpen = ref(false)
const commentInputRef = ref(null)
const fileInputRef = ref(null)

const lightbox = reactive({ open: false, urls: [], index: 0 })
const quickEmojis = ['😀', '😂', '🥹', '👍', '🔥', '❤️', '🎉', '👏', '🤔', '🙏', '✨', '💯']

const isPostMine = computed(() => Boolean(auth.userInfo?.userId && post.value && String(post.value.userId) === String(auth.userInfo.userId)))
const authorName = computed(() => post.value ? nameOf(post.value.userId, post.value.nickName || post.value.userName) : '站友')

const imageAttachments = computed(() => (post.value?.attachments || []).filter((a) => a.kind === 'image'))
const videoAttachments = computed(() => (post.value?.attachments || []).filter((a) => a.kind === 'video'))
const heroImage = computed(() => imageAttachments.value[0] ? resolveMediaUrl(imageAttachments.value[0].url) : '')
const restImages = computed(() => imageAttachments.value.slice(1))

const paragraphs = computed(() => {
  const text = String(post.value?.content || '').trim()
  if (!text) return []
  return text.split(/\n+/).map((p) => p.trim()).filter(Boolean)
})

function nameOf(uid, fallback) {
  return remarks.displayNameOf(uid, fallback) || fallback || '站友'
}

function firstImage(item) {
  const img = (item?.attachments || []).find((a) => a.kind === 'image')
  return img ? resolveMediaUrl(img.url) : ''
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

function openAuthorProfile() {
  if (post.value?.userId) router.push(`/moments/${post.value.userId}`)
}

function openLightbox(index) {
  const urls = imageAttachments.value.map((a) => resolveMediaUrl(a.url))
  if (!urls.length) return
  lightbox.urls = urls
  lightbox.index = Math.max(0, Math.min(index, urls.length - 1))
  lightbox.open = true
}

function openCustomLightbox(atts, targetUrl) {
  const urls = (atts || []).filter((a) => a.kind === 'image').map((a) => resolveMediaUrl(a.url))
  const idx = urls.indexOf(resolveMediaUrl(targetUrl))
  lightbox.urls = urls
  lightbox.index = Math.max(0, idx)
  lightbox.open = true
}

function goLogin() {
  router.push({ name: 'UserLogin', query: { redirect: route.fullPath } })
}

async function load() {
  if (!postId.value) return
  loading.value = true
  notFound.value = false
  loadError.value = ''
  try {
    const data = await fetchForumPost(postId.value)
    post.value = data
    likeCount.value = Number(data?.likeCount || 0)
    totalComments.value = Number(data?.commentCount || 0)
    if (auth.isLoggedIn) {
      fetchLikedForumPostIds([data.postId]).then((ids) => {
        liked.value = Array.isArray(ids) && ids.some((id) => String(id) === String(data.postId))
      }).catch(() => {})
    }
    loadComments(true)
  } catch (err) {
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
    loading.value = false
  }
}

async function loadComments(reset = true) {
  if (reset) {
    commentsLoading.value = true
    commentsPage.value = 1
  } else {
    commentsLoadingMore.value = true
  }
  try {
    const res = await fetchForumComments(postId.value, { pageNum: commentsPage.value, pageSize: 20 })
    const records = res?.records || res?.rows || []
    comments.value = reset ? records : [...comments.value, ...records]
    totalComments.value = Number(res?.total ?? comments.value.length)
    commentsHasMore.value = comments.value.length < totalComments.value
  } catch { /* ignore */ }
  finally {
    commentsLoading.value = false
    commentsLoadingMore.value = false
  }
}

function loadMoreComments() {
  if (commentsLoadingMore.value || !commentsHasMore.value) return
  commentsPage.value += 1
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
  nextTick(() => commentInputRef.value?.focus())
}

function pickImage() {
  if (!auth.isLoggedIn) return goLogin()
  fileInputRef.value?.click()
}

async function onPickImage(e) {
  const file = e.target.files?.[0]
  e.target.value = ''
  if (!file) return
  try {
    const res = await uploadForumFile(file)
    if (res?.url) {
      pendingImages.value.push({ kind: 'image', url: res.url, name: res.name || file.name, size: file.size })
    }
  } catch (err) {
    feedback.error(err?.message || '图片上传失败')
  }
}

async function submitComment() {
  if (!auth.isLoggedIn) return goLogin()
  const text = commentText.value.trim()
  if (!text && !pendingImages.value.length) return
  if (sendingComment.value) return
  sendingComment.value = true
  try {
    const payload = {
      content: text,
      attachments: pendingImages.value,
      replyToCommentId: replyTarget.value?.replyToCommentId || undefined
    }
    const created = await createForumComment(postId.value, payload)
    if (replyTarget.value) {
      const floor = comments.value.find((c) => c.commentId === replyTarget.value.floorId)
      if (floor) {
        if (!Array.isArray(floor.replies)) floor.replies = []
        floor.replies.push(created)
      } else {
        await loadComments(true)
      }
    } else {
      comments.value.push(created)
    }
    totalComments.value += 1
    commentText.value = ''
    pendingImages.value = []
    replyTarget.value = null
    emojiOpen.value = false
  } catch (err) {
    feedback.error(err?.message || '发送评论失败')
  } finally {
    sendingComment.value = false
  }
}

async function removeComment(target, parentFloor = null) {
  try {
    await deleteForumComment(postId.value, target.commentId)
    if (parentFloor) {
      parentFloor.replies = (parentFloor.replies || []).filter((r) => r.commentId !== target.commentId)
    } else {
      comments.value = comments.value.filter((c) => c.commentId !== target.commentId)
    }
    totalComments.value = Math.max(0, totalComments.value - 1)
    feedback.success('评论已删除')
  } catch (err) {
    feedback.error(err?.message || '删除失败')
  }
}

async function copyLink() {
  menuOpen.value = false
  try {
    await navigator.clipboard.writeText(window.location.href)
    feedback.success('链接已复制')
  } catch {
    feedback.info(window.location.href)
  }
}

function editPost() {
  menuOpen.value = false
  router.push({ path: '/forum', query: { edit: String(post.value.postId) } })
}

async function confirmDeletePost() {
  menuOpen.value = false
  try {
    await deleteForumPost(post.value.postId)
    feedback.success('帖子已删除')
    goBack('/forum')
  } catch (err) {
    feedback.error(err?.message || '删帖失败')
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
  height: 368px;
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
  z-index: 2;
  padding: calc(var(--vx-safe-top) + 64px) 20px calc(var(--vx-safe-bottom) + 116px);
}

.vx-post-sheet.has-hero {
  margin-top: -32px;
  padding-top: 26px;
  border-radius: 32px 32px 0 0;
  background: var(--bg);
}

.vx-post-title {
  margin: 0 0 18px;
  font-size: 26px;
  line-height: 35px;
  font-weight: 700;
  letter-spacing: -0.02em;
  color: var(--ink);
  word-break: break-word;
}

.vx-post-author {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  margin-bottom: 22px;
}

.vx-post-author-left {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
  text-align: left;
}

.vx-post-author-meta {
  display: flex;
  flex-direction: column;
  gap: 2px;
  min-width: 0;
}

.vx-post-prose {
  display: flex;
  flex-direction: column;
  gap: 14px;
  margin-bottom: 20px;
}

.vx-post-prose p {
  margin: 0;
  color: var(--ink);
  line-height: 27px;
  white-space: pre-wrap;
  word-break: break-word;
}

.vx-post-gallery {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px;
  margin-bottom: 18px;
}

.vx-post-gallery.is-single {
  grid-template-columns: 1fr;
}

.vx-gallery-item {
  border-radius: 20px;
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

.vx-post-videos {
  display: flex;
  flex-direction: column;
  gap: 12px;
  margin-bottom: 18px;
}

.vx-post-video {
  width: 100%;
  max-height: 360px;
  border-radius: 22px;
  background: #000;
}

.vx-post-stats {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 22px 0 28px;
}

.vx-like-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  height: 38px;
  padding: 0 16px;
  border-radius: 19px;
  background: var(--fill);
  color: var(--ink);
  font-size: 14px;
  font-weight: 600;
}

.vx-like-pill.is-liked {
  background: var(--btn);
  color: var(--on);
}

.vx-comments-sec {
  margin-top: 8px;
}

.vx-comments-skel {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-comments-empty {
  color: var(--sub);
  text-align: center;
  padding: 28px 0;
}

.vx-comment-list {
  display: flex;
  flex-direction: column;
  gap: 20px;
}

.vx-comment-floor {
  display: flex;
  align-items: flex-start;
  gap: 12px;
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
  padding: 1px 6px;
  border-radius: 6px;
  background: var(--btn);
  color: var(--on);
  font-size: 11px;
  font-weight: 600;
}

.vx-comment-text {
  margin: 0;
  color: var(--ink);
  word-break: break-word;
}

.vx-comment-media {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 8px;
}

.vx-comment-img {
  width: 96px;
  height: 96px;
  border-radius: 14px;
  object-fit: cover;
}

.vx-comment-ops {
  display: flex;
  align-items: center;
  gap: 14px;
  margin-top: 6px;
}

.vx-text-op {
  font-size: 13px;
  font-weight: 500;
  color: var(--sub);
  padding: 4px 0;
}

.vx-text-op.is-danger {
  color: var(--err);
}

.vx-reply-box {
  margin-top: 10px;
  padding: 12px 14px;
  border-radius: 18px;
  background: var(--card);
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-reply-head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.vx-reply-text {
  margin: 3px 0 0;
  color: var(--ink);
}

.vx-load-more {
  display: flex;
  justify-content: center;
  margin-top: 20px;
}

/* 底部悬浮玻璃评论框 */
.vx-post-dock {
  position: fixed;
  left: 16px;
  right: 16px;
  bottom: calc(var(--vx-safe-bottom) + 12px);
  z-index: 40;
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.vx-reply-banner {
  align-self: flex-start;
  display: inline-flex;
  align-items: center;
  gap: 8px;
  padding: 6px 12px;
  border-radius: 14px;
  background: var(--card);
  box-shadow: var(--vx-shadow-card);
}

.vx-comment-pending {
  display: flex;
  gap: 8px;
}

.vx-cp-thumb {
  position: relative;
  width: 56px;
  height: 56px;
  border-radius: 12px;
  overflow: hidden;
}

.vx-cp-thumb img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.vx-cp-rm {
  position: absolute;
  top: 2px;
  right: 2px;
  width: 20px;
  height: 20px;
  border-radius: 50%;
  background: rgba(0, 0, 0, 0.55);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-comment-bar {
  height: 52px;
  padding: 0 8px 0 18px;
  display: flex;
  align-items: center;
  gap: 4px;
}

.vx-comment-input {
  flex: 1;
  min-width: 0;
  height: 100%;
  font-size: 15px;
  color: var(--ink);
}

.vx-comment-input::placeholder {
  color: var(--sub);
}

.vx-bar-btn {
  width: 40px;
  height: 40px;
  border-radius: 50%;
  color: var(--ink);
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-bar-send {
  height: 36px;
  padding: 0 16px;
  border-radius: 18px;
  background: var(--brand);
  color: var(--onbrand);
  font-size: 14px;
  font-weight: 600;
}

.vx-emoji-tray {
  display: grid;
  grid-template-columns: repeat(6, 1fr);
  gap: 6px;
  padding: 12px;
  border-radius: 22px;
  background: var(--card);
  box-shadow: var(--vx-shadow-hero);
}

.vx-emoji-item {
  height: 40px;
  font-size: 22px;
  border-radius: 12px;
}

/* 错误回退页热帖推荐 */
.vx-error-hot {
  margin-top: 24px;
}

.vx-error-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
}

.vx-error-card {
  text-align: left;
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.vx-error-thumb {
  width: 100%;
  aspect-ratio: 4 / 3;
  border-radius: 20px;
  overflow: hidden;
  background: var(--card);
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
  background: var(--own);
}

.vx-error-card-title {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.vx-menu-list {
  display: flex;
  flex-direction: column;
  gap: 8px;
}

.vx-menu-row {
  width: 100%;
  height: 52px;
  padding: 0 16px;
  border-radius: 20px;
  background: var(--card);
  color: var(--ink);
  font-size: 16px;
  font-weight: 500;
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-menu-row.is-danger {
  color: var(--err);
}

.vx-lightbox {
  position: fixed;
  inset: 0;
  z-index: 200;
  background: rgba(0, 0, 0, 0.9);
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
}

.vx-lightbox img {
  max-width: 100%;
  max-height: 90vh;
  border-radius: 16px;
  object-fit: contain;
}

.vx-lb-close {
  position: fixed;
  top: calc(var(--vx-safe-top) + 12px);
  right: 16px;
  width: 44px;
  height: 44px;
  border-radius: 50%;
  background: rgba(255, 255, 255, 0.16);
  color: #fff;
  display: flex;
  align-items: center;
  justify-content: center;
}
</style>
