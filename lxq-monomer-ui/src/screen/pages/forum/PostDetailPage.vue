<template>
  <div class="post-detail">
    <div class="page-container post-detail__content">
      <button type="button" class="post-detail__back" @click="goBack">
        <AppIcon name="arrow-left" :size="14" />
        <span>{{ backLabel }}</span>
      </button>

      <div v-if="loading" class="post-detail__body" aria-busy="true" aria-label="帖子加载中">
        <SkeletonBlock height="56px" />
        <SkeletonBlock height="180px" />
        <SkeletonBlock height="132px" />
      </div>

      <EmptyState v-else-if="error" title="这篇帖子看不了" :description="error">
        <template #action>
          <AppButton @click="load">重新加载</AppButton>
        </template>
      </EmptyState>

      <template v-else-if="post">
        <article class="post-detail__body">
          <div ref="readingContent" class="post-detail__reading">
            <h1 class="post-detail__title">{{ post.title }}</h1>
            <div class="post-detail__head">
              <AppAvatar :action-label="profileActionLabel(post)" :name="nameOf(post.userId, post.nickName || post.userName)"
                         v-shared="momentAvatar(post.userId, `post:${post.postId}`)"
                         :src="post.avatar" :size="appPhone ? 44 : 42" @click="openProfileCard(post.userId, $event)" />
              <div class="post-detail__author">
                <strong>{{ nameOf(post.userId, post.nickName || post.userName) }}</strong>
                <time>发布于 {{ formatTime(post.createTime) }}</time>
              </div>
              <div v-if="isPostMine" class="post-detail__owner-actions">
                <button type="button" class="post-detail__delete" @click="openEdit">
                  <AppIcon name="edit" :size="13" />
                  <span>编辑</span>
                </button>
                <button type="button" class="post-detail__delete" @click="removePost">
                  <AppIcon name="trash" :size="13" />
                  <span>删帖</span>
                </button>
              </div>
            </div>

            <div v-if="readingBlocks.length" class="post-detail__text">
              <component :is="block.tag" v-for="(block, index) in readingBlocks" :id="block.id" :key="index"
                         :tabindex="block.id ? -1 : undefined">{{ block.text }}</component>
            </div>
            <MediaGrid :attachments="post.attachments" :shared-cover="{ name: FORUM_COVER_NAME, id: postId }"
                       @preview="openPostPreview" />
          </div>

          <h2 v-content-arrival class="post-detail__divider">全部评论</h2>

          <!-- 顶部快速评论框只发新楼层；点"回复"会在对应楼层下展开跟手输入框 -->
          <CommentInput v-if="auth.isLoggedIn" :post-id="postId" @created="onCommentCreated" />
          <router-link v-else :to="commentLogin"
                       class="post-detail__login-hint">
            <AppIcon name="user" :size="14" />
            <span>登录后可以评论和发图</span>
            <AppIcon name="arrow-right" :size="13" />
          </router-link>

          <div v-if="commentsLoading && !comments.length" class="post-detail__comments" aria-busy="true">
            <SkeletonBlock v-for="n in 3" :key="n" height="92px" />
          </div>

          <EmptyState v-else-if="!comments.length" title="还没有评论"
                      description="来说两句吧。"></EmptyState>

          <ul v-else ref="commentList" class="post-detail__comments">
            <li v-for="comment in comments" :key="comment.commentId" class="floor" :data-comment-id="comment.commentId"
                :data-comment-enter="commentEntering(comment.commentId)" @animationend.self="clearCommentEntrance(comment.commentId)">
              <AppAvatar :action-label="profileActionLabel(comment)" :name="nameOf(comment.userId, comment.nickName || comment.userName)"
                         v-shared="momentAvatar(comment.userId, `comment:${comment.commentId}`)"
                         :src="comment.avatar" :size="appPhone ? 44 : 34" @click="openProfileCard(comment.userId, $event)" />
              <div class="floor__main">
                <div class="floor__head">
                  <strong>{{ nameOf(comment.userId, comment.nickName || comment.userName) }}</strong><span v-if="comment.userId === post.userId" class="floor__owner-badge">楼主</span>
                  <span class="floor__no">{{ comment.floor }}楼</span>
                  <time>{{ formatTime(comment.createTime) }}</time>
                </div>
                <p v-if="comment.content" class="floor__text">{{ comment.content }}</p>
                <MediaGrid :attachments="comment.attachments" compact @preview="openCommentPreview(comment, $event)" />

                <!-- 层内回复（回复的回复仍挂本层，最深两层；带头像） -->
                <div v-if="comment.replies?.length" class="floor__replies">
                  <div v-for="reply in comment.replies" :key="reply.commentId" class="reply" :data-comment-id="reply.commentId"
                       :data-comment-enter="commentEntering(reply.commentId)" @animationend.self="clearCommentEntrance(reply.commentId)">
                    <AppAvatar :action-label="profileActionLabel(reply)" :name="nameOf(reply.userId, reply.nickName || reply.userName)"
                               v-shared="momentAvatar(reply.userId, `reply:${reply.commentId}`)"
                               :src="reply.avatar" :size="appPhone ? 44 : 24" @click="openProfileCard(reply.userId, $event)" />
                    <div class="reply__main">
                      <div class="reply__head">
                        <strong>{{ nameOf(reply.userId, reply.nickName || reply.userName) }}</strong><span v-if="reply.userId === post.userId" class="floor__owner-badge">楼主</span>
                        <span v-if="reply.replyToNickName" class="reply__to">回复 @{{ nameOf(reply.replyToUserId, reply.replyToNickName) }}</span>
                        <time>{{ formatTime(reply.createTime) }}</time>
                      </div>
                      <p v-if="reply.content" class="reply__text">{{ reply.content }}</p>
                      <MediaGrid :attachments="reply.attachments" compact
                                 @preview="openCommentPreview(reply, $event)" />
                      <div class="floor__actions">
                        <button v-if="auth.isLoggedIn" type="button" @click="openInlineReply(comment, reply)">
                          回复
                        </button>
                        <button v-if="canDeleteComment(reply)" type="button" class="is-danger"
                                @click="removeComment(reply, comment)">
                          删除
                        </button>
                      </div>
                    </div>
                  </div>
                </div>

                <!-- B站式跟手回复框：点"回复"在本层展开并聚焦 -->
                <CommentInput v-if="activeReply?.floorId === comment.commentId" inline :post-id="postId"
                              :reply-to="activeReply.target"
                              @created="onInlineReplyCreated(comment, $event)"
                              @cancel-reply="closeInlineReply" />

                <div class="floor__actions">
                  <button v-if="auth.isLoggedIn" type="button" @click="openInlineReply(comment, comment)">
                    回复
                  </button>
                  <button v-if="canDeleteComment(comment)" type="button" class="is-danger"
                          @click="removeComment(comment)">
                    删除
                  </button>
                </div>
              </div>
            </li>
          </ul>

          <div v-if="commentsLoadingMore" class="post-detail__comments-more">
            <SkeletonBlock height="92px" />
          </div>
          <p v-if="commentsMoreError" class="post-detail__comments-error" role="status">{{ commentsMoreError }}</p>
          <button v-if="commentsHasMore" type="button" class="post-detail__more" :aria-disabled="commentsLoadingMore"
                  @click="loadMoreComments">
            {{ commentsLoadingMore ? '正在加载评论…' : '加载更多评论' }}
          </button>
          <p v-else-if="commentsPageNum > 1" class="post-detail__comments-end" role="status">已显示全部评论</p>
        </article>
      </template>
    </div>

    <ArticleRail :content="readingContent" />

    <MediaLightbox :preview-size="lightbox.previewSize" :visible="lightbox.visible" :urls="lightbox.urls" :current="lightbox.current"
                   @close="lightbox.visible = false" @step="stepPreview" />

    <!-- 编辑自己的帖子（预填标题/正文/已有附件） -->
    <PostComposer v-if="auth.isLoggedIn" v-model="editOpen" :edit-post="post" @updated="onPostUpdated" />

    <AppConfirm :state="confirmState" @settle="settle" />
  </div>
</template>

<script setup>
import { useAppPhone } from '@/screen/shared/composables/useAppPhone'
import { inApp } from '@/screen/shared/native'
import feedback from '@/utils/feedback'
// 帖子详情：正文+媒体、两层评论（楼层+层内回复，作者昵称/楼层/回复@某人/图片），
// 删除权限：帖子作者删自己的帖+删任意评论，评论作者删自己的评论；跟手回复框在楼层内展开
import { computed, defineAsyncComponent, nextTick, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { usePreferredReducedMotion } from '@vueuse/core'
import { useRoute, useRouter } from 'vue-router'
import {
  deleteForumComment,
  deleteForumPost,
  fetchForumComments,
  fetchForumPost
} from '@/screen/entities/forum/api'
import { useAuthStore } from '@/screen/app/store/auth'
import { vContentArrival } from '@/screen/features/content-motion/arrival'
import { useRemarkStore } from '@/screen/app/store/remark'
import { openProfileCard } from '@/screen/features/im/profileCard'
import { vShared } from '@/screen/shared/motion/viewTransition/sharedElement'
import CommentInput from '@/screen/features/forum/CommentInput.vue'
import MediaGrid from '@/screen/features/forum/MediaGrid.vue'
import MediaLightbox from '@/screen/features/forum/MediaLightbox.vue'
import { forumOrigin } from '@/screen/features/forum/forumReturn'
import { FORUM_COVER_NAME, MOMENT_AVATAR_NAME } from '@/screen/shared/motion/viewTransition/scopes'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import EmptyState from '@/screen/shared/ui/EmptyState.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import ArticleRail from '@/screen/widgets/ArticleRail.vue'

const COMMENT_PAGE_SIZE = 10
const MAX_COMMENT_ENTRANCES = 3
const PostComposer = defineAsyncComponent(() => import('@/screen/features/forum/PostComposer.vue'))

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const remarks = useRemarkStore()
const { confirmState, confirm, settle } = useConfirm()

const postId = computed(() => route.params.id)
const post = ref(null)
const loading = ref(false)
const error = ref('')
const readingContent = ref(null)
const appPhone = useAppPhone()
const readingBlocks = computed(() => splitReadingContent(post.value?.content || ''))
let loadRevision = 0

const comments = ref([])
const commentList = ref(null)
const enteringComments = ref([])
const motion = usePreferredReducedMotion()
const commentsLoading = ref(false)
const commentsLoadingMore = ref(false)
const commentsMoreError = ref('')
const commentsPageNum = ref(1)
const commentsHasMore = ref(false)
const commentTotal = ref(0)
/** B站式跟手回复：{ floorId, target:{commentId, floor?, nickName, userName} }，同一时刻只展开一层 */
const activeReply = ref(null)
const editOpen = ref(false)

const lightbox = ref({ visible: false, urls: [], current: 0 })

const currentUserId = computed(() => auth.userInfo?.userId)
/** 帖子作者可删帖、可删帖下任意评论 */
const isPostMine = computed(() => auth.isLoggedIn && post.value && currentUserId.value === post.value.userId)
const fromAppHome = computed(() => inApp && history.state?.back === '/' && route.query.fromHome === '1')
const backLabel = computed(() => fromAppHome.value ? '返回首页' : route.query.fromUser ? '返回个人动态' : '返回论坛')
const commentLogin = computed(() => ({
  name: 'UserLogin',
  query: {
    redirect: router.resolve({ name: 'PortalForumDetail', params: route.params, query: route.query, hash: '#forum-comment-input' }).fullPath,
  }
}))

function splitReadingContent(text) {
  const blocks = []
  let paragraph = []
  let headingNumber = 0
  function flushParagraph() {
    const raw = paragraph.join('\n')
    const value = appPhone.value ? raw.replace(/^\n+|\n+$/g, '') : raw
    if (value.trim()) blocks.push({ tag: 'p', text: value })
    paragraph = []
  }
  for (const line of text.split(/\r?\n/)) {
    // Forum bodies are plain text. Only explicit section markers become headings.
    const heading = /^(#{2,3})[\t ]+(\S.*)$/.exec(line)
    if (heading) {
      flushParagraph()
      blocks.push({ tag: `h${heading[1].length}`, id: `post-section-${++headingNumber}`, text: heading[2].trimEnd() })
    } else paragraph.push(line)
  }
  flushParagraph()
  return blocks
}

function canDeleteComment(comment) {
  if (!auth.isLoggedIn) return false
  return isPostMine.value || currentUserId.value === comment.userId
}

function profileActionLabel(author) {
  if (!auth.isLoggedIn) return ''
  const name = nameOf(author.userId, author.nickName || author.userName)
  return name ? `查看${name}的资料` : '查看用户资料'
}

function momentAvatar(userId, instance) {
  return { name: MOMENT_AVATAR_NAME, id: userId, instance, optOut: !auth.isLoggedIn || !userId }
}

/** 用户展示名：好友备注优先，回退昵称/账号（未登录游客自动回退昵称） */
function nameOf(userId, fallback) {
  return remarks.displayNameOf(userId, fallback) || fallback
}

// 后端 LocalDateTime 序列化为 ISO 形态（2026-09-09T11:41:51.7），展示前去掉 T
function formatTime(value) {
  const text = String(value || '').replace('T', ' ')
  const thisYear = new Date().getFullYear()
  return text.startsWith(String(thisYear)) ? text.slice(5, 16) : text.slice(0, 16)
}

function goBack() {
  const back = history.state?.back
  const origin = forumOrigin(router, route.query.fromForum)
  if (fromAppHome.value || forumOrigin(router, back) || (route.query.fromUser && back && router.resolve(back).name === 'PortalUserMoments')) {
    router.back()
  } else if (typeof route.query.fromUser === 'string' && /^\d+$/.test(route.query.fromUser)) {
    router.push({ name: 'PortalUserMoments', params: { userId: route.query.fromUser } })
  } else {
    router.push({ ...(origin || { name: 'PortalForum' }), state: { restoreForumList: Boolean(origin) } })
  }
}

async function load() {
  const revision = ++loadRevision
  const id = postId.value
  if (!id) return
  loading.value = true
  error.value = ''
  comments.value = []
  enteringComments.value = []
  commentsPageNum.value = 1
  commentsHasMore.value = false
  commentsLoadingMore.value = false
  commentsMoreError.value = ''
  activeReply.value = null
  editOpen.value = false
  lightbox.value.visible = false
  try {
    const detail = await fetchForumPost(id)
    if (revision !== loadRevision) return
    post.value = detail
    commentTotal.value = post.value?.commentCount || 0
    loadComments(id, revision)
  } catch (exception) {
    if (revision === loadRevision) error.value = exception.message || '帖子不存在或已删除'
  } finally {
    if (revision === loadRevision) {
      loading.value = false
      const hash = route.hash
      nextTick(() => {
        if (revision !== loadRevision) return
        if (hash === '#forum-comment-input') {
          const target = document.getElementById('forum-comment-input')
          target?.scrollIntoView({ block: 'center' })
          if (window.matchMedia('(min-width: 768px)').matches) target?.querySelector('textarea')?.focus({ preventScroll: true })
        } else if (hash.startsWith('#post-section-')) {
          document.getElementById(hash.slice(1))?.scrollIntoView({ block: 'start', behavior: 'instant' })
        }
      })
    }
  }
}

async function loadComments(id, revision) {
  commentsLoading.value = true
  try {
    const result = await fetchForumComments(id, { pageNum: 1, pageSize: COMMENT_PAGE_SIZE })
    if (revision !== loadRevision) return
    mergeComments(result?.records || [])
    commentTotal.value = Number(result?.total ?? commentTotal.value)
    commentsHasMore.value = Boolean(result?.hasMore)
  } catch {
    // Keep the post readable if the comments could not be loaded.
    if (revision === loadRevision) commentsHasMore.value = false
  } finally {
    if (revision === loadRevision) commentsLoading.value = false
  }
}

function mergeComments(records) {
  const existing = new Set(comments.value.map(({ commentId }) => String(commentId)))
  const additions = []
  for (const comment of records) {
    const key = String(comment.commentId)
    if (existing.has(key)) continue
    existing.add(key)
    additions.push(comment)
  }
  comments.value = [...comments.value, ...additions].sort((a, b) => Number(a.floor) - Number(b.floor))
}

function captureCommentAnchor() {
  const scroller = document.scrollingElement
  if (!scroller || !commentList.value?.children.length) return null
  const floors = Array.from(commentList.value.children)
  const viewportHeight = window.innerHeight
  for (const element of floors) {
    const bounds = element.getBoundingClientRect()
    if (bounds.bottom > 0 && bounds.top < viewportHeight) return { scroller, element, top: bounds.top }
    if (bounds.top >= viewportHeight) return null
  }
  // The load button follows the last floor. Retain its relative position if all floors are above the viewport.
  return { scroller, scrollTop: scroller.scrollTop, scrollHeight: scroller.scrollHeight }
}

function restoreCommentAnchor(anchor, prepended) {
  if (!anchor) return
  const { scroller, element } = anchor
  if (element?.isConnected) {
    scroller.scrollTo({ top: scroller.scrollTop + element.getBoundingClientRect().top - anchor.top, behavior: 'instant' })
  } else if (!element && prepended) {
    scroller.scrollTo({ top: anchor.scrollTop + scroller.scrollHeight - anchor.scrollHeight, behavior: 'instant' })
  }
}

async function loadMoreComments() {
  if (commentsLoadingMore.value || commentsLoading.value || !commentsHasMore.value) return
  const revision = loadRevision
  const pageNum = commentsPageNum.value + 1
  commentsLoadingMore.value = true
  commentsMoreError.value = ''
  let anchor
  let prepended = false
  try {
    const result = await fetchForumComments(postId.value, { pageNum, pageSize: COMMENT_PAGE_SIZE })
    if (revision !== loadRevision) return
    const records = result?.records || []
    anchor = captureCommentAnchor()
    prepended = records.some(({ floor }) => Number(floor) < Number(comments.value[0]?.floor))
    mergeComments(records)
    commentsPageNum.value = pageNum
    commentsHasMore.value = Boolean(result?.hasMore)
  } catch {
    if (revision === loadRevision) commentsMoreError.value = '未能加载更多评论，请重试。'
  } finally {
    if (revision === loadRevision) {
      commentsLoadingMore.value = false
      if (anchor) {
        await nextTick()
        if (revision === loadRevision) restoreCommentAnchor(anchor, prepended)
      }
    }
  }
}

function commentEntering(id) {
  return enteringComments.value.includes(String(id)) ? '' : undefined
}

function animateCommentEntrance(id) {
  if (document.hidden || motion.value === 'reduce') return
  const key = String(id)
  enteringComments.value = [...enteringComments.value.filter((item) => item !== key), key].slice(-MAX_COMMENT_ENTRANCES)
}

function clearCommentEntrance(id) {
  enteringComments.value = enteringComments.value.filter((item) => item !== String(id))
}

/** 顶部快速评论框：发布即新楼层 */
function onCommentCreated(comment) {
  mergeComments([comment])
  animateCommentEntrance(comment.commentId)
  bumpCommentCount(1)
}

/** 层内跟手回复：挂回所属楼层（不新开一楼），收起输入框 */
function onInlineReplyCreated(floor, comment) {
  floor.replies = [...(floor.replies || []), comment]
  floor.replyCount = (floor.replyCount || 0) + 1
  animateCommentEntrance(comment.commentId)
  bumpCommentCount(1)
  activeReply.value = null
}

function openInlineReply(floor, target) {
  activeReply.value = {
    floorId: floor.commentId,
    target: {
      commentId: target.commentId,
      floor: target.floor ?? null,
      userId: target.userId,
      nickName: target.nickName,
      userName: target.userName
    }
  }
}

function closeInlineReply() {
  activeReply.value = null
}

function bumpCommentCount(delta) {
  commentTotal.value = Math.max(0, commentTotal.value + delta)
  if (post.value) post.value.commentCount = commentTotal.value
}

function openEdit() {
  editOpen.value = true
}

function onPostUpdated(updated) {
  if (updated) post.value = updated
}

async function removePost() {
  const id = postId.value
  const okay = await confirm({
    title: '删除这篇帖子？',
    message: '删除后帖子与其下评论将不再展示，该操作不可恢复。',
    danger: true,
    confirmText: '删除'
  })
  if (!okay || id !== postId.value) return
  try {
    await deleteForumPost(id)
    if (id !== postId.value) return
    feedback.success('帖子已删除')
    goBack()
  } catch (exception) {
    if (id === postId.value) feedback.error(exception.message || '删除失败，请稍后重试')
  }
}

async function removeComment(comment, parentFloor = null) {
  const id = postId.value
  // 楼层删除会级联删掉其下全部层内回复，计数按实际删除条数回退
  const cascade = comment.rootCommentId ? 0 : (comment.replies?.length || 0)
  const okay = await confirm({
    title: cascade > 0 ? '删除这条评论及其回复？' : '删除这条评论？',
    message: cascade > 0
      ? `该楼层下还有 ${cascade} 条回复，将一并删除，该操作不可恢复。`
      : '删除后将不再展示，该操作不可恢复。',
    danger: true,
    confirmText: '删除'
  })
  if (!okay || id !== postId.value) return
  try {
    await deleteForumComment(id, comment.commentId)
    if (id !== postId.value) return
    if (parentFloor && comment.rootCommentId) {
      parentFloor.replies = (parentFloor.replies || []).filter((item) => item.commentId !== comment.commentId)
      parentFloor.replyCount = Math.max(0, (parentFloor.replyCount || 0) - 1)
    } else {
      comments.value = comments.value.filter((item) => item.commentId !== comment.commentId)
    }
    bumpCommentCount(-1 - cascade)
    feedback.success('评论已删除')
  } catch (exception) {
    if (id === postId.value) feedback.error(exception.message || '删除失败，请稍后重试')
  }
}

function openPostPreview(index) {
  const urls = (post.value?.attachments || []).filter((item) => item?.kind === 'image').map((item) => item.url)
  if (!urls.length) return
  lightbox.value = { visible: true, urls, previewSize: 'l', current: Math.min(Math.max(index, 0), urls.length - 1) }
}

function openCommentPreview(comment, index) {
  const urls = (comment.attachments || []).filter((item) => item?.kind === 'image').map((item) => item.url)
  if (!urls.length) return
  lightbox.value = { visible: true, urls, current: Math.min(Math.max(index, 0), urls.length - 1) }
}

function stepPreview(delta) {
  const next = lightbox.value.current + delta
  if (next < 0 || next >= lightbox.value.urls.length) return
  lightbox.value.current = next
}

onMounted(load)
watch(postId, load)
watch(motion, (value) => { if (value === 'reduce') enteringComments.value = [] })
onBeforeUnmount(() => { loadRevision += 1 })
</script>

<style scoped>
.post-detail__content {
  max-width: 800px;
  padding-block: clamp(22px, 4vw, 55px) clamp(76px, 10vw, 144px);
}

.post-detail__back,
.post-detail__delete,
.post-detail__more {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  min-height: 44px;
  padding-inline: 14px;
  color: var(--portal-muted, var(--screen-text-secondary));
  background: var(--portal-surface, var(--screen-bg-card));
  border: 1px solid var(--portal-border, var(--screen-border-color));
  border-radius: 999px;
  font-size: 13px;
  white-space: nowrap;
}

.post-detail__back { margin-bottom: clamp(26px, 5vw, 54px); }
.post-detail__back:hover, .post-detail__delete:hover, .post-detail__more:hover {
  color: var(--portal-text, var(--screen-text-primary));
  border-color: var(--portal-accent, var(--screen-border-focus));
}
.post-detail__owner-actions .post-detail__delete:last-child:hover { color: var(--screen-color-danger); }

.post-detail__body { display: grid; gap: clamp(16px, 2.4vw, 25px); }
.post-detail__reading { display: grid; gap: inherit; min-width: 0; }
.post-detail__head { display: flex; align-items: center; flex-wrap: wrap; gap: 12px; }
.post-detail .is-clickable { cursor: pointer; }
.post-detail__author { display: grid; gap: 3px; min-width: 0; }
.post-detail__author strong { color: var(--portal-text, var(--screen-text-primary)); font-size: 14px; }
.post-detail__author time { color: var(--portal-muted, var(--screen-text-secondary)); font-size: 12px; }
.post-detail__owner-actions { display: flex; flex-wrap: wrap; gap: 6px; margin-inline-start: auto; }

.post-detail__title {
  color: var(--portal-text, var(--screen-text-primary));
  font-family: var(--portal-serif, var(--screen-font-serif));
  font-size: clamp(30px, 5.4vw, 58px);
  font-weight: 680;
  letter-spacing: -.04em;
  line-height: 1.18;
  overflow-wrap: anywhere;
}

.post-detail__text {
  color: var(--portal-text, var(--screen-text-regular));
  font-size: clamp(15px, 1.6vw, 17px);
  line-height: 1.9;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}

.post-detail__text :is(h2, h3) {
  margin-top: 1.15em;
  margin-bottom: .46em;
  scroll-margin-top: calc(var(--screen-nav-height) + 24px);
  font-family: var(--portal-serif, var(--screen-font-serif));
  font-weight: 650;
  line-height: 1.35;
}

.post-detail__text :is(h2, h3):first-child { margin-top: 0; }
.post-detail__text h2 { font-size: clamp(22px, 3vw, 28px); }
.post-detail__text h3 { font-size: clamp(18px, 2.2vw, 22px); }
html[data-portal-theme='tech'] .post-detail__text :is(h2, h3) { font-family: var(--portal-sans); }

.post-detail__divider {
  position: relative;
  margin-top: clamp(18px, 4vw, 42px);
  padding-top: 21px;
  color: var(--portal-text, var(--screen-text-primary));
  border-top: 1px solid var(--portal-border, var(--screen-border-color));
  font-family: var(--portal-serif, var(--screen-font-serif));
  font-size: 24px;
  line-height: 1.3;
}

.post-detail__login-hint {
  display: flex;
  align-items: center;
  gap: 9px;
  padding: 13px 16px;
  color: var(--portal-text, var(--screen-text-primary));
  background: var(--portal-surface, var(--screen-bg-card));
  border: 1px solid var(--portal-border, var(--screen-border-color));
  border-radius: 12px;
  font-size: 14px;
}
.post-detail__login-hint svg:last-child { margin-inline-start: auto; }
.post-detail__login-hint:hover { border-color: var(--portal-accent, var(--screen-border-focus)); }

.post-detail__comments { display: grid; gap: 10px; margin: 0; padding: 0; list-style: none; }
.floor {
  display: flex;
  gap: 12px;
  padding: 15px 0;
  border-bottom: 1px solid var(--portal-border, var(--screen-border-color));
}
.floor__main, .reply__main { display: grid; flex: 1; min-width: 0; gap: 6px; }
.floor__head, .reply__head { display: flex; align-items: baseline; flex-wrap: wrap; gap: 7px; }
.floor__head strong, .reply__head strong { color: var(--portal-text, var(--screen-text-primary)); font-size: 13px; }
.floor__no, .floor__owner-badge {
  padding: 2px 8px;
  color: var(--portal-accent, var(--screen-color-accent));
  background: var(--portal-soft, var(--screen-bg-soft));
  border-radius: 999px;
  font-size: 11px;
}
.floor__head time, .reply__head time, .reply__to { color: var(--portal-muted, var(--screen-text-secondary)); font-size: 11px; }
.floor__text, .reply__text {
  margin: 0;
  color: var(--portal-text, var(--screen-text-regular));
  font-size: 14px;
  line-height: 1.7;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.floor__replies {
  display: grid;
  gap: 12px;
  padding: 11px 14px;
  background: var(--portal-soft, var(--screen-bg-soft));
  border-radius: 12px;
}
.reply { display: flex; min-width: 0; gap: 8px; }
.floor__actions { display: flex; gap: 12px; }
.floor__actions button {
  min-height: 36px;
  padding-inline: 2px;
  color: var(--portal-muted, var(--screen-text-secondary));
  font-size: 12px;
}
.floor__actions button:hover { color: var(--portal-accent, var(--screen-color-accent)); }
.floor__actions button.is-danger:hover { color: var(--screen-color-danger); }
.post-detail__comments-more { display: grid; }
.post-detail__more { width: fit-content; margin-inline: auto; }
.post-detail__more[aria-disabled='true'] { cursor: wait; }
.post-detail__comments-error { color: var(--portal-muted); text-align: center; font-size: 13px; }
.post-detail__comments-end {
  display: grid;
  min-height: 44px;
  place-items: center;
  color: var(--portal-muted);
  font-size: 13px;
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) article.post-detail__body {
  padding: clamp(16px, 4vw, 38px);
  background-image: var(--portal-paper-texture, var(--screen-paper-noise, none));
  background-color: var(--portal-surface);
  border: 1px solid var(--portal-border);
  border-radius: 5px 8px 8px 5px;
  box-shadow: inset 2px 0 color-mix(in srgb, var(--portal-accent) 40%, transparent), 0 4px 22px rgb(62 47 31 / 7%);
}
html:not([data-portal-theme='tech']) .post-detail__title { font-weight: 700; }
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .post-detail__divider { border-color: var(--portal-border); }
html:not([data-portal-theme='tech']) .post-detail .floor__owner-badge {
  color: var(--portal-accent);
  background: var(--portal-accent-soft);
  border-radius: 3px;
}

html[data-portal-theme='tech'] .post-detail :is(.post-detail__title, .post-detail__divider) { font-family: var(--portal-sans); }
html[data-portal-theme='tech'] .post-detail :is(.post-detail__back, .post-detail__delete, .post-detail__login-hint, .post-detail__more, .floor__replies) { border-radius: 8px; }
html[data-portal-theme='tech'] .post-detail__author time,
html[data-portal-theme='tech'] .floor__no { font-family: var(--portal-mono); }
html[data-portal-theme='tech'] .floor__replies { box-shadow: inset 2px 0 var(--portal-border); }

@media (prefers-reduced-motion: no-preference) {
  article.post-detail__body { animation: forum-post-in 240ms cubic-bezier(.2, .65, .3, 1) backwards; }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) article.post-detail__body { animation-duration: 380ms; }

  .post-detail__back svg,
  .post-detail__login-hint svg:last-child { transition: transform 170ms ease; }
  .post-detail__back:is(:hover, :focus-visible) svg { transform: translateX(-3px); }
  .post-detail__login-hint:is(:hover, :focus-visible) svg:last-child { transform: translateX(3px); }

  .post-detail__divider[data-content-arrival]::before {
    position: absolute;
    inset: -1px 0 auto;
    height: 2px;
    background: linear-gradient(90deg, var(--portal-accent), transparent);
    content: '';
    transform-origin: left;
    animation: post-comment-rule 470ms var(--portal-motion-ease, ease-out) backwards;
  }

  .post-detail__comments :is(.floor, .reply)[data-comment-enter] {
    animation: post-comment-in var(--motion-duration-200ms, 200ms) var(--motion-ease-standard-out) backwards;
  }

  @keyframes post-comment-in { from { opacity: .5; } }

  @keyframes post-comment-rule {
    from { opacity: .8; transform: scaleX(0); }
    70% { opacity: .65; transform: scaleX(1); }
    to { opacity: 0; transform: scaleX(1); }
  }

  @keyframes forum-post-in {
    from { opacity: .55; transform: translateY(6px); }
    to { opacity: 1; transform: translateY(0); }
  }
}

@media (max-width: 530px) {
  .post-detail__owner-actions { margin-inline-start: 0; }
  .floor { gap: 8px; }
  .floor__actions button { min-height: 44px; }
  .floor__replies { padding: 8px; }
}
@media (max-width: 767px) {
  .post-detail { background: var(--portal-surface); }
  .post-detail .post-detail__content { width: 100%; padding: 0 16px 24px; }
  .post-detail .post-detail__back {
    position: sticky; top: 0; z-index: 10; min-height: 52px; background: var(--portal-surface);
    width: 100%; padding: 0; margin: 0; justify-content: flex-start; font-size: 16px; color: var(--portal-text);
    border: 0; border-bottom: 1px solid var(--portal-border); border-radius: 0;
  }
  .post-detail__back svg { width: 20px; height: 20px; }
  html.portal-shell .post-detail article.post-detail__body { border: 0; border-radius: 0; background: transparent; padding: 8px 0 18px; box-shadow: none; }
  .post-detail .post-detail__title { font: 680 23px/1.4 var(--portal-sans); }
}
</style>
