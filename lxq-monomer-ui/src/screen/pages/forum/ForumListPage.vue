<template>
  <div v-swipe-tabs="'.forum-page__tabs'" class="forum-page">
    <ForumMasthead v-if="!phone || cloud || yundu">
      <template #action>
        <button v-if="auth.isLoggedIn" type="button" class="forum-page__publish" @click="composerOpen = true">
          <AppIcon name="edit" :size="14" />
          <span>发布新帖</span>
        </button>
        <router-link v-else :to="publishLogin"
                     class="forum-page__publish">
          <AppIcon name="edit" :size="14" />
          <span>登录后发帖</span>
        </router-link>
      </template>
    </ForumMasthead>

    <div v-if="!phone" class="page-container forum-page__featured">
      <ForumHotPosts ref="hotPosts" :post-location="detailLocation" :ranked-list="cloud || yundu" @open="remember(null, $event)" />
      <YunduArt v-if="yundu" scene="tea" class="yd-forum-aside" />
      <aside v-if="cloud && topics.length" class="forum-topics" aria-label="大家在聊">
        <h2><span aria-hidden="true">#</span> 大家在聊</h2>
        <div>
          <router-link v-for="topic in topics" :key="topic" :to="{ name: 'PortalForum', query: { kw: topic } }">
            {{ topic }}
          </router-link>
        </div>
      </aside>
    </div>

    <section class="page-container forum-page__content" aria-label="帖子列表">
      <div class="forum-page__tools">
        <component :is="auth.isLoggedIn ? 'button' : 'router-link'" v-if="phone && !cloud && !yundu" class="forum-page__publish"
                   :to="auth.isLoggedIn ? undefined : publishLogin" :aria-label="auth.isLoggedIn ? '发布新帖' : '登录后发帖'"
                   @click="auth.isLoggedIn && (composerOpen = true)">
          <AppIcon name="edit" :size="17" />发帖
        </component>
        <form class="forum-page__search" data-search-field role="search" @submit.prevent="applyFilters(tab)">
          <button type="submit" aria-label="搜索帖子"><AppIcon name="search" :size="16" /></button>
          <input
            v-model.trim="keyword"
            type="search"
            :placeholder="cloud ? '搜索帖子' : '搜索帖子标题或正文'"
            aria-label="搜索帖子"
          />
          <button v-if="keyword" type="button" aria-label="清除搜索" @click="clearKeyword">
            <AppIcon name="close" :size="14" />
          </button>
        </form>

        <AppSegmented class="forum-page__tabs" label="帖子范围" :equal="inApp && phone"
                      :variant="inApp && phone ? 'soft' : phone || theme.isTech || cloud ? 'line' : 'ink'"
                      :items="scopes" :model-value="tab" @update:model-value="switchTab" />
      </div>

      <div v-if="loading" class="forum-page__list" aria-busy="true" aria-label="帖子加载中">
        <SkeletonBlock v-for="n in 4" :key="n" height="132px" />
      </div>

      <EmptyState v-else-if="error" title="论坛暂时无法打开" :description="error">
        <template #action>
          <AppButton @click="reload()">重新加载</AppButton>
        </template>
      </EmptyState>

      <EmptyState v-else-if="!posts.length"
                  :title="keyword ? '没有找到相关帖子' : '还没有人发帖'"
                  :description="keyword ? '试试更短的关键词。' : '发布第一篇帖子吧。'">
      </EmptyState>

      <template v-else>
        <div class="forum-page__list">
          <article v-for="(post, index) in posts" :key="post.postId" v-content-arrival="restoringVisit || route.meta.appTabDirection ? false : index"
                   :data-forum-post="post.postId" class="forum-card">
            <div class="forum-card__head">
              <AppAvatar :action-label="auth.isLoggedIn ? `查看${nameOf(post)}的资料` : ''" :name="nameOf(post)"
                         v-shared="{ name: MOMENT_AVATAR_NAME, id: post.userId, instance: `list-post:${post.postId}`, optOut: !auth.isLoggedIn }"
                         :src="post.avatar" :size="inApp && phone ? 44 : 34" @click="openProfileCard(post.userId, $event)" />
              <div class="forum-card__author">
                <strong>{{ nameOf(post) }}</strong>
                <time>{{ formatTime(post.createTime) }}</time>
              </div>
              <button v-if="isMine(post)" type="button" class="forum-card__delete" title="删除这篇帖子"
                      @click="removePost(post)">
                <AppIcon name="trash" :size="13" />
                <span>删除</span>
              </button>
            </div>

            <div class="forum-card__entry">
              <router-link :to="detailLocation(post)" class="forum-card__body" @click.capture="remember(post, $event)">
                <h2><span>{{ post.title }}</span></h2>
                <p v-if="post.content">{{ post.content }}</p>
              </router-link>
              <MediaGrid :attachments="post.attachments" :shared-cover="sharedCover(post)"
                         compact @preview="openPreview(post, $event)" />
              <YunduArt v-if="yundu && !post.attachments?.length" class="yd-forum-scene"
                        :scene="postScene(post.postId)" />
              <div class="forum-card__foot">
                <router-link :to="detailLocation(post)" class="forum-card__comments" @click.capture="remember(post, $event)">
                  <AppIcon name="message" :size="inApp && phone ? 17 : 14" />
                  <span>{{ post.commentCount || 0 }} 条评论</span>
                </router-link>
                <button v-if="cloud || yundu" type="button" class="forum-card__share" aria-label="复制帖子链接" @click="sharePost(post)">
                  <AppIcon name="share" :size="16" /> 分享
                </button>
              </div>
            </div>
          </article>
        </div>

        <div v-if="loadingMore" class="forum-page__more-loading">
          <SkeletonBlock height="132px" />
        </div>
        <p v-if="moreError" class="forum-page__more-error" role="status">{{ moreError }}</p>
        <button v-if="hasMore && !loadingMore" type="button" class="forum-page__more" @click="loadMore">
          {{ moreError ? '重试加载更多' : '加载更多帖子' }}
        </button>
      </template>
    </section>

    <PostComposer v-if="auth.isLoggedIn" v-model="composerOpen" @created="onPostCreated" />

    <MediaLightbox :visible="lightbox.visible" :urls="lightbox.urls" :current="lightbox.current"
                   @close="lightbox.visible = false" @step="stepPreview" />

    <AppConfirm :state="confirmState" @settle="settle" />
  </div>
</template>

<script setup>
import { inApp } from '@/screen/shared/native'
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import { vSwipeTabs } from '@/screen/shared/swipeTabs'
import feedback from '@/utils/feedback'
import { copyText } from '@/utils/clipboard'
// 门户论坛帖子列表：游客可浏览，登录后发帖/删自己的帖
import { computed, defineAsyncComponent, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { deleteForumPost, fetchForumPosts, fetchMyForumPosts, fetchHotForumPosts } from '@/screen/entities/forum/api'
import { useAuthStore } from '@/screen/app/store/auth'
import { vContentArrival } from '@/screen/features/content-motion/arrival'
import { useMediaQuery } from '@vueuse/core'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useThemeStore } from '@/screen/app/store/theme'
import { openProfileCard } from '@/screen/features/im/profileCard'
import ForumHotPosts from '@/screen/features/forum/ForumHotPosts.vue'
import ForumMasthead from '@/screen/features/forum/ForumMasthead.vue'
import MediaGrid from '@/screen/features/forum/MediaGrid.vue'
import MediaLightbox from '@/screen/features/forum/MediaLightbox.vue'
import { readForumVisit, rememberForumVisit } from '@/screen/features/forum/forumReturn'
import { isSharedLinkClick, markSharedSource } from '@/screen/shared/motion/viewTransition/intent'
import { FORUM_COVER_NAME, FORUM_SCOPE, MOMENT_AVATAR_NAME } from '@/screen/shared/motion/viewTransition/scopes'
import { vShared } from '@/screen/shared/motion/viewTransition/sharedElement'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppSegmented from '@/screen/shared/ui/AppSegmented.vue'
import EmptyState from '@/screen/shared/ui/EmptyState.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'

const PAGE_SIZE = 10
const PostComposer = defineAsyncComponent(() => import('@/screen/features/forum/PostComposer.vue'))

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const remarks = useRemarkStore()
const theme = useThemeStore()
const cloud = computed(() => !inApp && theme.isCloud)
const yundu = useYundu()
const postScenes = ['willow', 'books', 'plum', 'tea', 'boats', 'bridge', 'lotus']
function postScene(id) {
  return postScenes[(Number(String(id).slice(-3)) || 0) % postScenes.length]
}
const { confirmState, confirm, settle } = useConfirm()

const hotPosts = ref(null)
const posts = ref([])
const restoringVisit = ref(false)
const loading = ref(true)
const loadingMore = ref(false)
const error = ref('')
const moreError = ref('')
const keyword = ref(typeof route.query.kw === 'string' ? route.query.kw : '')
const phone = useMediaQuery('(max-width: 767px)')
const topics = computed(() => {
  // 只展示当前结果中作者主动标注的话题，不推断分类，也不制造演示标签。
  const tags = new Set()
  for (const post of posts.value) {
    for (const match of `${post.title || ''}\n${post.content || ''}`.matchAll(/(?:^|\s)(#[\p{L}\p{N}_-]{1,18})(?![\p{L}\p{N}_-])/gu)) {
      tags.add(match[1])
      if (tags.size >= 8) return [...tags]
    }
  }
  return [...tags]
})
const tab = computed(() => {
  if ((phone.value || cloud.value || yundu.value) && route.query.scope === 'hot' && !route.query.kw) return 'hot'
  return auth.isLoggedIn && route.query.scope === 'mine' ? 'mine' : 'latest'
})
const scopes = computed(() => [
  { value: 'latest', label: '最新' },
  ...(phone.value || cloud.value || yundu.value ? [{ value: 'hot', label: '热帖' }] : []),
  ...(auth.isLoggedIn ? [{ value: 'mine', label: '我的' }] : [])
])
const pageNum = ref(1)
const hasMore = ref(false)
const composerOpen = ref(false)
let listRequest

const lightbox = ref({ visible: false, urls: [], current: 0 })

const currentUserId = computed(() => auth.userInfo?.userId)
const listAccount = computed(() => tab.value === 'mine' ? String(currentUserId.value ?? '') : null)
const publishLogin = computed(() => ({
  name: 'UserLogin',
  query: { redirect: router.resolve({ name: 'PortalForum', query: { ...route.query, compose: '1' } }).fullPath }
}))

function detailLocation(post) {
  return { name: 'PortalForumDetail', params: { id: post.postId }, query: { fromForum: route.fullPath } }
}

async function sharePost(post) {
  // 分享公开地址时不要带上浏览者的搜索词和来源页。
  const { href } = router.resolve({ name: 'PortalForumDetail', params: { id: post.postId } })
  if (await copyText(new URL(href, window.location.href).href)) feedback.success('帖子链接已复制')
  else feedback.error('无法复制，请打开帖子后复制地址栏中的链接。')
}

function sharedCover(post) {
  return { name: FORUM_COVER_NAME, id: post.postId, instance: `post-list:${post.postId}` }
}

function remember(post, event) {
  if (event.metaKey || event.ctrlKey || event.shiftKey || event.altKey) return
  if (post?.attachments?.some((attachment) => attachment?.kind === 'image' && attachment.url)
    && isSharedLinkClick(event)) {
    const { name, id, instance } = sharedCover(post)
    markSharedSource(name, id, FORUM_SCOPE, instance)
  }
  const card = post && event.currentTarget.closest('[data-forum-post]')
  rememberForumVisit({
    path: route.fullPath, account: listAccount.value, page: pageNum.value,
    post: post ? String(post.postId) : '', offset: card?.getBoundingClientRect().top ?? 0, scrollTop: window.scrollY,
  })
}

function isMine(post) {
  return auth.isLoggedIn && currentUserId.value === post.userId
}

/** 帖子作者展示名：好友备注优先，回退昵称/账号（未登录游客自动回退昵称） */
function nameOf(post) {
  const fallback = post.nickName || post.userName || ''
  return remarks.displayNameOf(post.userId, fallback) || fallback
}

// 后端 LocalDateTime 序列化为 ISO 形态（2026-09-09T11:41:51.7），展示前去掉 T
function formatTime(value) {
  const text = String(value || '').replace('T', ' ')
  const thisYear = new Date().getFullYear()
  return text.startsWith(String(thisYear)) ? text.slice(5, 16) : text.slice(0, 16)
}

async function fetchPage(page, signal) {
  if (tab.value === 'hot') {
    const list = await fetchHotForumPosts(signal)
    if (!Array.isArray(list)) throw new Error('热帖返回格式无效')
    return { records: list.slice(0, PAGE_SIZE), hasMore: false }
  }
  const kw = typeof route.query.kw === 'string' ? route.query.kw : undefined
  const params = { pageNum: page, pageSize: PAGE_SIZE, kw }
  return tab.value === 'mine' ? fetchMyForumPosts(params, signal) : fetchForumPosts(params, signal)
}

async function reload(visit = null) {
  listRequest?.abort()
  const request = new AbortController()
  listRequest = request
  restoringVisit.value = Boolean(visit)
  pageNum.value = 1
  posts.value = []
  hasMore.value = false
  loading.value = true
  loadingMore.value = false
  error.value = ''
  moreError.value = ''
  try {
    const pages = Number.isSafeInteger(visit?.page) ? Math.max(1, visit.page) : 1
    for (let page = 1; page <= pages; page += 1) {
      const result = await fetchPage(page, request.signal)
      if (request.signal.aborted) return
      appendPage(result, page)
      if (!hasMore.value) break
    }
  } catch (exception) {
    if (request.signal.aborted) return
    if (posts.value.length) moreError.value = '后续帖子暂时无法加载，请重试。'
    else error.value = exception.message || '网络异常，请稍后重试'
  } finally {
    if (!request.signal.aborted) loading.value = false
  }
  if (!visit || request.signal.aborted) return
  await nextTick()
  if (request.signal.aborted) return
  const anchor = document.querySelector(`[data-forum-post="${CSS.escape(visit.post)}"]`)
  window.scrollTo({
    top: anchor ? window.scrollY + anchor.getBoundingClientRect().top - visit.offset : visit.scrollTop,
    behavior: 'instant',
  })
  anchor?.querySelector('.forum-card__body')?.focus({ preventScroll: true })
  restoringVisit.value = false
}

function appendPage(result, page) {
  const seen = new Set(posts.value.map((post) => post.postId))
  posts.value = [...posts.value, ...(result?.records || []).filter((post) => !seen.has(post.postId))]
  pageNum.value = page
  hasMore.value = Boolean(result?.hasMore)
}

async function loadMore() {
  if (loading.value || loadingMore.value || !hasMore.value) return
  const request = listRequest
  loadingMore.value = true
  moreError.value = ''
  try {
    const page = pageNum.value + 1
    const result = await fetchPage(page, request.signal)
    if (!request.signal.aborted) appendPage(result, page)
  } catch {
    if (!request.signal.aborted) moreError.value = '后续帖子暂时无法加载，请重试。'
  } finally {
    if (!request.signal.aborted) loadingMore.value = false
  }
}

function applyFilters(scope) {
  const query = {}
  if (keyword.value) query.kw = keyword.value
  else if (scope === 'hot') query.scope = scope
  if (scope === 'mine' && auth.isLoggedIn) query.scope = scope
  const target = { name: 'PortalForum', query }
  if (router.resolve(target).fullPath === route.fullPath) reload()
  else router.replace(target)
}

function switchTab(next) {
  if (tab.value === next) return
  if (next === 'hot') keyword.value = ''
  applyFilters(next)
}

function clearKeyword() {
  keyword.value = ''
  applyFilters(tab.value)
}

function onPostCreated() {
  // 新帖即时回到列表顶部（当前筛选下重拉第一页）
  reload()
  hotPosts.value?.reload()
}

async function removePost(post) {
  const okay = await confirm({
    title: '删除这篇帖子？',
    message: '删除后帖子与其下评论将不再展示，该操作不可恢复。',
    danger: true,
    confirmText: '删除'
  })
  if (!okay) return
  try {
    await deleteForumPost(post.postId)
    posts.value = posts.value.filter((item) => item.postId !== post.postId)
    hotPosts.value?.reload(post.postId)
    feedback.success('帖子已删除')
  } catch (exception) {
    feedback.error(exception.message || '删除失败，请稍后重试')
  }
}

function openPreview(post, index) {
  const urls = (post.attachments || []).filter((item) => item?.kind === 'image').map((item) => item.url)
  if (!urls.length) return
  lightbox.value = { visible: true, urls, current: Math.min(Math.max(index, 0), urls.length - 1) }
}

function stepPreview(delta) {
  const next = lightbox.value.current + delta
  if (next < 0 || next >= lightbox.value.urls.length) return
  lightbox.value.current = next
}

defineExpose({ reload })

watch([() => route.query.kw, tab, listAccount, () => tab.value === 'mine' ? auth.token : ''], () => {
  if (route.name !== 'PortalForum') return
  keyword.value = typeof route.query.kw === 'string' ? route.query.kw : ''
  reload(readForumVisit(route.fullPath, listAccount.value))
}, { immediate: true })

watch([() => route.query.compose, () => auth.isLoggedIn], ([compose, loggedIn]) => {
  if (compose !== '1' || !loggedIn || route.name !== 'PortalForum') return
  composerOpen.value = true
  const { compose: _compose, ...query } = route.query
  router.replace({ name: 'PortalForum', query })
}, { immediate: true })

onBeforeUnmount(() => listRequest?.abort())
</script>

<style scoped>
.forum-page .forum-page__featured {
  max-width: 980px;
  padding-block: 0 clamp(14px, 2vw, 28px);
}

.forum-page__content {
  max-width: 980px;
  padding-bottom: clamp(72px, 10vw, 140px);
}

.forum-page__publish {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  min-height: 44px;
  padding: 0 18px;
  color: var(--portal-bg, var(--screen-bg-page));
  background: var(--portal-text, var(--screen-text-primary));
  border-radius: 999px;
  font-size: 14px;
  font-weight: 650;
}

.forum-page__publish:hover { background: var(--portal-accent, var(--screen-color-accent)); }

.forum-page__tools {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding-block: 16px;
  border-block: 1px solid var(--portal-border, var(--screen-border-color));
}

.forum-page__search {
  display: flex;
  min-width: 0;
  align-items: center;
  width: min(100%, 360px);
  min-height: 44px;
  background: var(--portal-surface, var(--screen-bg-card));
  border: 1px solid var(--portal-border, var(--screen-border-color));
  border-radius: 999px;
}

.forum-page__search:focus-within { border-color: var(--portal-accent, var(--screen-border-focus)); }

.forum-page__search input {
  min-width: 0;
  flex: 1;
  color: var(--portal-text, var(--screen-text-primary));
  background: transparent;
  border: 0;
  outline: 0;
  font-size: 14px;
}

.forum-page__search input::-webkit-search-cancel-button { -webkit-appearance: none; }

.forum-page__search button {
  display: grid;
  width: 44px;
  min-height: 42px;
  flex: 0 0 auto;
  place-items: center;
  color: var(--portal-muted, var(--screen-text-secondary));
  border-radius: 50%;
}

.forum-page__search button:hover { color: var(--portal-accent, var(--screen-color-accent)); }

.forum-page__tabs {
  flex: 0 0 auto;
}

.forum-page__list[aria-busy='true'] {
  display: grid;
  gap: 14px;
  padding-block: 24px;
}

.forum-card {
  position: relative;
  display: grid;
  grid-template-columns: minmax(155px, .36fr) minmax(0, 1fr);
  gap: clamp(18px, 4vw, 62px);
  align-items: start;
  padding: 24px clamp(18px, 3vw, 32px);
  background: var(--portal-surface);
}

.forum-card + .forum-card::after {
  content: ''; position: absolute; inset: 0 clamp(18px, 3vw, 32px) auto;
  height: 1px; background: var(--portal-border); pointer-events: none;
}

.forum-card__head {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  min-width: 0;
  gap: 9px;
}

.forum-card__author { display: grid; min-width: 0; gap: 4px; }

.forum-card__author strong {
  color: var(--portal-text, var(--screen-text-primary));
  font-size: 13px;
  overflow-wrap: anywhere;
}

.forum-card__author time {
  color: var(--portal-muted, var(--screen-text-secondary));
  font-family: var(--portal-mono, var(--screen-font-numeric));
  font-size: 11px;
}

.forum-card__delete {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  min-height: 36px;
  padding-inline: 9px;
  color: var(--portal-muted, var(--screen-text-secondary));
  border-radius: 999px;
  font-size: 12px;
}

.forum-card__delete:hover { color: var(--screen-color-danger); background: var(--screen-color-danger-soft); }
.forum-card__entry { display: grid; min-width: 0; gap: 10px; }
.forum-card__body { display: grid; gap: 9px; color: inherit; }

.forum-card__body h2 {
  display: flex;
  justify-content: space-between;
  align-items: baseline;
  gap: 14px;
  color: var(--portal-text, var(--screen-text-primary));
  font-family: var(--portal-serif, var(--screen-font-serif));
  font-size: clamp(19px, 1.55vw, 22px);
  font-weight: 680;
  line-height: 1.35;
  overflow-wrap: anywhere;
}



.forum-card__body p {
  display: -webkit-box;
  overflow: hidden;
  color: var(--portal-muted, var(--screen-text-secondary));
  font-size: 14px;
  line-height: 1.7;
  overflow-wrap: anywhere;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 2;
}

@media (hover: hover) and (pointer: fine) {
  .forum-card__body:hover h2 { color: var(--portal-accent); }
}
.forum-card__body:focus-visible { outline: 2px solid var(--portal-accent); outline-offset: 4px; }

.forum-card__comments {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 36px;
  color: var(--portal-muted, var(--screen-text-secondary));
  font-size: 12px;
}

.forum-card__comments:hover { color: var(--portal-accent, var(--screen-color-accent)); }

.forum-page__more-loading, .forum-page__more-error { margin-top: 18px; }
.forum-page__more-error { color: var(--screen-color-danger); text-align: center; font-size: 14px; }

.forum-page__more {
  display: block;
  width: fit-content;
  min-height: 44px;
  margin: 22px auto 0;
  padding-inline: 22px;
  color: var(--portal-text, var(--screen-text-primary));
  background: var(--portal-surface, var(--screen-bg-card));
  border: 1px solid var(--portal-border, var(--screen-border-color));
  border-radius: 999px;
  font-size: 14px;
}

.forum-page__more:hover { border-color: var(--portal-accent, var(--screen-border-focus)); }

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .forum-page__publish {
  color: var(--portal-on-primary);
  background: var(--portal-accent);
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .forum-page__publish:hover {
  background: color-mix(in srgb, var(--portal-accent) 84%, var(--portal-text));
}
html:not([data-portal-theme='tech']) .forum-page__tools {
  padding-inline: 10px;
  background-image: var(--portal-paper-texture, var(--screen-paper-noise, none));
  background-color: color-mix(in srgb, var(--portal-surface) 76%, transparent);
}
html[data-portal-theme='tech'] .forum-page :is(.forum-page__search, .forum-page__publish, .forum-page__more) { border-radius: 8px; }
html[data-portal-theme='tech'] .forum-page__publish {
  color: var(--portal-on-primary);
  background: var(--portal-primary);
}
html[data-portal-theme='tech'] .forum-page__publish:hover { background: var(--portal-primary-hover); }
html[data-portal-theme='tech'] .forum-card__body h2 { font-family: var(--portal-sans); }

@media (prefers-reduced-motion: no-preference) {
  .forum-page__publish,
  .forum-page__more { transition: color 160ms ease, background-color 160ms ease, border-color 160ms ease; }

  .forum-card__body h2 { transition: color 160ms ease; }
  .forum-page__publish:active { transform: translateY(1px) scale(.985); }

  .forum-card[data-content-arrival]::before {
    position: absolute;
    inset: auto 0 -1px;
    height: 2px;
    pointer-events: none;
    content: '';
    transform-origin: left;
  }
  .forum-card[data-content-arrival='ink']::before {
    background: linear-gradient(90deg, var(--portal-accent), color-mix(in srgb, var(--portal-accent) 26%, transparent) 60%, transparent);
    animation: forum-brush-rule 590ms var(--portal-motion-ease, ease-out) both;
  }
  .forum-card[data-content-arrival='tech']::before {
    background: linear-gradient(90deg, var(--portal-accent), var(--portal-border) 68%, transparent);
    animation: forum-brush-rule 410ms cubic-bezier(.15,.8,.2,1) both;
  }
  @keyframes forum-brush-rule {
    from { opacity: .65; transform: scaleX(.04); }
    62% { opacity: .65; transform: scaleX(1); }
    to { opacity: 0; transform: scaleX(1); }
  }
}

@media (max-width: 767px) {
  .forum-page { background: var(--portal-surface); }
  .forum-page .forum-page__content { width: 100%; padding: 0 0 20px; }
  html.portal-shell .forum-page .forum-page__tools {
    display: grid; grid-template-columns: minmax(0,1fr) auto; gap: 5px 10px;
    padding: 8px 16px 0; background: var(--portal-surface); border-top: 0;
  }
  .forum-page__search { grid-area: 1 / 1; width: 100%; background: var(--portal-soft); border: 0; border-radius: 10px; }
  .forum-page__search:focus-within { outline: 1px solid var(--portal-accent); }
  .forum-page__search input { width: 0; }
  .forum-page__search button { height: 44px; }
  html.portal-shell .forum-page .forum-page__publish { grid-area: 1 / 2; padding: 0 12px; gap: 5px; border-radius: 10px; }
  .forum-page__tabs { grid-column: 1 / -1; }
  .forum-page__tabs :deep(.app-segmented__item) { min-width: 54px; min-height: 44px; font-size: 16px; }
  .forum-card { grid-template-columns: minmax(0, 1fr); gap: 9px; padding: 16px 16px 9px; }
  .forum-card + .forum-card::after { inset-inline: 16px; }
  .forum-card__head { flex-wrap: nowrap; gap: 10px; }
  .forum-card__author { flex: 1; display: flex; align-items: center; justify-content: space-between; gap: 8px; }
  .forum-card__author strong { font-size: 14px; text-overflow: ellipsis; overflow: hidden; white-space: nowrap; }
  .forum-card__author time { white-space: nowrap; font: 12px var(--portal-sans); }
  .forum-card__entry { gap: 6px; }
  .forum-card__body { gap: 5px; }
  .forum-card__body h2 { font: 650 18px/1.4 var(--portal-sans); }
  .forum-card__body p { font-size: 15px; line-height: 1.55; -webkit-line-clamp: 3; }
  .forum-card__delete { margin-inline-start: auto; }
  .forum-card__comments, .forum-card__delete { min-height: 44px; font-size: 13px; margin-block: -4px; }
  .forum-card:has(.forum-card__body:active) { background: var(--portal-soft); }
  .forum-page__list[aria-busy=true] { padding-inline: 16px; }
}
</style>
