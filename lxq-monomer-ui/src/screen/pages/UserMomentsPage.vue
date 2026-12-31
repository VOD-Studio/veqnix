<template>
  <div class="moments-page">
    <header class="moments-hero">
      <div class="page-container moments-hero__inner">
        <button type="button" class="moments-hero__back" @click="goBack">
          <AppIcon name="arrow-left" :size="15" />
          <span>{{ yundu ? '返回上一页' : '返回聊天' }}</span>
        </button>

        <div v-if="profile" class="moments-hero__profile">
          <YunduArt v-if="yundu" scene="lotus" class="yd-moments-lotus" />
          <AppAvatar v-shared="{ name: MOMENT_AVATAR_NAME, id: userId, optOut: String(profile.userId) !== String(userId) }"
                     class="moments-hero__portrait" :name="displayName" :src="profile.avatar" :size="82" data-fx-art />
          <div class="moments-hero__copy">
            <h1>{{ displayName }}的动态</h1>
            <p v-if="profile.signature">{{ profile.signature }}</p>
            <p v-else class="is-muted">这个人很安静，还没有写个人签名。</p>
            <div class="moments-hero__meta">
              <span v-if="displayName !== originalName">昵称：{{ originalName }}</span>
              <span>@{{ profile.userName }}</span>
              <span><i :class="{ 'is-online': profile.online }"></i>{{ profile.online ? '在线' : '离线' }}</span>
            </div>
          </div>
          <div class="moments-hero__actions">
            <button v-if="isSelf" type="button" class="is-primary" @click="composerOpen = true">
              <AppIcon name="edit" :size="14" />
              发布动态
            </button>
            <router-link v-else :to="{ name: 'PortalChat', query: { userId } }" class="is-primary">
              <AppIcon name="message" :size="14" />
              发消息
            </router-link>
            <router-link :to="{ name: 'PortalForum' }">
              <AppIcon name="users" :size="14" />
              逛论坛
            </router-link>
          </div>
        </div>

        <div v-else-if="loading" class="moments-hero__skeleton">
          <SkeletonBlock height="96px" />
        </div>
      </div>
    </header>

    <section class="page-container moments-main" aria-labelledby="moments-heading">
      <div class="moments-main__heading">
        <div>
          <h2 id="moments-heading">全部动态</h2>
        </div>
        <strong v-if="!loading && !error">{{ total }}<small> 篇</small></strong>
      </div>

      <div v-if="loading && !posts.length" class="moments-loading" aria-busy="true">
        <SkeletonBlock v-for="n in 3" :key="n" height="178px" />
      </div>

      <EmptyState v-else-if="error" title="动态暂时无法打开" :description="error">
        <template #action>
          <AppButton @click="load(true)">重新加载</AppButton>
        </template>
      </EmptyState>

      <EmptyState v-else-if="!posts.length" title="还没有发布过动态"
                  :description="isSelf ? '分享一张图片或写点近况吧。' : '等他发布第一篇帖子后，这里就会出现。'">
        <template v-if="isSelf" #action>
          <AppButton @click="composerOpen = true">发布第一篇</AppButton>
        </template>
      </EmptyState>

      <ol v-else class="moments-timeline">
        <li v-for="post in posts" :key="post.postId" class="moment-item">
          <div class="moment-item__date" :title="formatExactTime(post.createTime)">
            <strong>{{ datePart(post.createTime).day }}</strong>
            <span>{{ datePart(post.createTime).month }}</span>
            <small>{{ datePart(post.createTime).year }}</small>
          </div>

          <article class="moment-card" @click="openMomentCard(post, $event)">
            <header class="moment-card__head">
              <AppAvatar v-if="yundu && profile" :name="displayName" :src="profile.avatar" :size="28" />
              <span><AppIcon name="clock" :size="12" />{{ formatExactTime(post.createTime) }}</span>
              <span class="moment-card__visibility">公开</span>
            </header>
            <router-link :to="detailRoute(post)" class="moment-card__title">
              <h3>{{ post.title }}</h3>
            </router-link>
            <p v-if="post.content" class="moment-card__text">{{ post.content }}</p>
            <MediaGrid :attachments="post.attachments" compact :limit="9"
                       @preview="openPreview(post, $event)" />
            <footer class="moment-card__foot">
              <router-link :to="detailRoute(post)">
                <span>查看详情</span>
                <AppIcon name="arrow-right" :size="12" />
              </router-link>
              <router-link :to="commentRoute(post)" class="moment-card__comment">
                <AppIcon name="message" :size="13" />
                <span>{{ post.commentCount || 0 }} 条评论</span>
              </router-link>
            </footer>
          </article>
        </li>
      </ol>

      <div v-if="loadingMore" class="moments-more-loading">
        <SkeletonBlock height="150px" />
      </div>
      <button v-if="hasMore && !loadingMore" type="button" class="moments-more" @click="loadMore">
        查看更早的动态
      </button>
    </section>

    <PostComposer v-model="composerOpen" @created="onPostCreated" />
    <MediaLightbox :visible="lightbox.visible" :urls="lightbox.urls" :current="lightbox.current"
                   @close="lightbox.visible = false" @step="stepPreview" />
  </div>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useAuthStore } from '@/screen/app/store/auth'
import { fetchForumPosts } from '@/screen/entities/forum/api'
import { resolveMediaUrl } from '@/screen/entities/forum/media'
import { fetchImUserProfile } from '@/screen/entities/im/api'
import MediaGrid from '@/screen/features/forum/MediaGrid.vue'
import MediaLightbox from '@/screen/features/forum/MediaLightbox.vue'
import PostComposer from '@/screen/features/forum/PostComposer.vue'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import EmptyState from '@/screen/shared/ui/EmptyState.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'
import { MOMENT_AVATAR_NAME } from '@/screen/shared/motion/viewTransition/scopes'
import { vShared } from '@/screen/shared/motion/viewTransition/sharedElement'

const PAGE_SIZE = 10

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const yundu = useYundu()
const remarks = useRemarkStore()

const profile = ref(null)
const posts = ref([])
const pageNum = ref(1)
const total = ref(0)
const hasMore = ref(false)
const loading = ref(false)
const loadingMore = ref(false)
const error = ref('')
const composerOpen = ref(false)
const lightbox = ref({ visible: false, urls: [], current: 0 })

const userId = computed(() => Number(route.params.userId))
const isSelf = computed(() => String(auth.userInfo?.userId) === String(userId.value))
const originalName = computed(() => profile.value?.nickName || profile.value?.userName || '平台用户')
const displayName = computed(() => isSelf.value
  ? originalName.value
  : remarks.contactNameOf(profile.value, originalName.value))

async function load(reset = true) {
  if (!Number.isInteger(userId.value) || userId.value <= 0) {
    error.value = '用户ID不合法'
    return
  }
  if (reset) {
    pageNum.value = 1
    posts.value = []
  }
  loading.value = reset
  error.value = ''
  try {
    const [userProfile, result] = await Promise.all([
      fetchImUserProfile(userId.value),
      fetchForumPosts({ userId: userId.value, pageNum: 1, pageSize: PAGE_SIZE })
    ])
    profile.value = userProfile
    posts.value = result?.records || []
    total.value = Number(result?.total || 0)
    hasMore.value = Boolean(result?.hasMore)
  } catch (exception) {
    error.value = exception?.message || '网络异常，请稍后重试'
  } finally {
    loading.value = false
  }
}

async function loadMore() {
  if (loadingMore.value || !hasMore.value) return
  loadingMore.value = true
  try {
    const result = await fetchForumPosts({
      userId: userId.value,
      pageNum: pageNum.value + 1,
      pageSize: PAGE_SIZE
    })
    pageNum.value += 1
    posts.value = [...posts.value, ...(result?.records || [])]
    total.value = Number(result?.total || total.value)
    hasMore.value = Boolean(result?.hasMore)
  } catch (exception) {
    error.value = exception?.message || '加载失败，请稍后重试'
  } finally {
    loadingMore.value = false
  }
}

function goBack() {
  if (window.history.length > 1) router.back()
  else router.push({ name: 'PortalChat', query: { userId: userId.value } })
}

function detailRoute(post) {
  return { name: 'PortalForumDetail', params: { id: post.postId }, query: { fromUser: userId.value } }
}

function commentRoute(post) {
  return { ...detailRoute(post), hash: '#forum-comment-input' }
}

/** 整张动态卡都是详情入口；图片预览、评论链接等内嵌交互仍保持各自语义。 */
function openMomentCard(post, event) {
  const target = event?.target
  if (target?.closest?.('a, button, video, input, textarea, select, [contenteditable="true"]')) return
  const selection = window.getSelection?.()
  if (selection && !selection.isCollapsed && event?.currentTarget?.contains(selection.anchorNode)) return
  router.push(detailRoute(post))
}

function datePart(value) {
  const date = new Date(String(value || '').replace(' ', 'T'))
  if (Number.isNaN(date.getTime())) return { day: '--', month: '--', year: '' }
  return {
    day: String(date.getDate()).padStart(2, '0'),
    month: `${String(date.getMonth() + 1).padStart(2, '0')}月`,
    year: String(date.getFullYear())
  }
}

function formatExactTime(value) {
  const text = String(value || '').replace('T', ' ')
  return text.slice(0, 16)
}

function openPreview(post, index) {
  const urls = (post.attachments || [])
    .filter((item) => item?.kind === 'image')
    .map((item) => resolveMediaUrl(item.url))
  if (!urls.length) return
  lightbox.value = { visible: true, urls, current: Math.min(Math.max(index, 0), urls.length - 1) }
}

function stepPreview(delta) {
  const next = lightbox.value.current + delta
  if (next < 0 || next >= lightbox.value.urls.length) return
  lightbox.value.current = next
}

function onPostCreated() {
  load(true)
}

watch(() => route.params.userId, () => load(true), { immediate: true })
</script>

<style scoped>
.moments-page { min-height:calc(100vh - var(--screen-nav-height));padding-bottom:70px; }
.moments-hero { color:var(--portal-text);background:var(--portal-bg);border-bottom:1px solid var(--portal-hairline); }
.moments-hero__inner { max-width:900px;padding-top:26px;padding-bottom:34px; }
.moments-hero__back { display:inline-flex;min-height:44px;padding:0 12px;align-items:center;gap:6px;color:var(--portal-muted);background:var(--portal-soft);border-radius:999px;font-size:13px; }
.moments-hero__back:hover { color:var(--portal-text);background:var(--portal-surface); }
.moments-hero__profile { display:flex;margin-top:28px;align-items:center;gap:20px; }
.moments-hero__profile > :deep(.app-avatar) { border:3px solid var(--portal-surface); }
.moments-hero__copy { display:grid;min-width:0;flex:1;gap:5px; }
.moments-hero__copy h1 { margin:0;font-family:var(--portal-serif);font-size:clamp(27px,4vw,42px);font-weight:650;overflow-wrap:anywhere; }
.moments-hero__copy > p { margin:0;color:var(--portal-muted);font-size:14px;line-height:1.7; }
.moments-hero__meta { display:flex;margin-top:3px;gap:12px;flex-wrap:wrap;color:var(--portal-muted);font-size:12px; }
.moments-hero__meta span { display:inline-flex;align-items:center;gap:5px; }
.moments-hero__meta i { width:7px;height:7px;background:#777;border-radius:50%; }
.moments-hero__meta i.is-online { background:var(--screen-color-success);box-shadow:0 0 0 3px var(--screen-color-success-soft); }
.moments-hero__actions { display:flex;margin-left:auto;gap:8px;flex-wrap:wrap;justify-content:flex-end; }
.moments-hero__actions a,.moments-hero__actions button { display:inline-flex;min-height:44px;padding:0 15px;align-items:center;justify-content:center;gap:6px;color:var(--portal-text);background:var(--portal-soft);border:1px solid var(--portal-border);border-radius:999px;font-size:13px; }
.moments-hero__actions .is-primary { color:var(--portal-on-primary);background:var(--portal-primary);border-color:transparent; }
.moments-hero__actions a:hover,.moments-hero__actions button:hover { background:var(--portal-surface); }
.moments-hero__actions .is-primary:hover { background:var(--portal-primary-hover); }
.moments-hero__skeleton { max-width:600px;margin-top:26px;opacity:.35; }
.moments-main { max-width:900px !important;padding-top:28px; }
.moments-main__heading { display:flex;margin-bottom:24px;padding-bottom:14px;align-items:end;justify-content:space-between;border-bottom:1px solid var(--screen-border-color); }
.moments-main__heading h2 { margin:3px 0 0;color:var(--screen-text-primary);font-family:var(--screen-font-serif);font-size:21px; }
.moments-main__heading > strong { color:var(--screen-text-primary);font-family:var(--screen-font-numeric);font-size:25px; }
.moments-main__heading > strong small { color:var(--screen-text-secondary);font-size:10px;font-weight:500; }
.moments-loading { display:grid;gap:14px; }
.moments-timeline { position:relative;display:grid;gap:18px;margin:0;padding:0;list-style:none; }
.moments-timeline::before { position:absolute;top:6px;bottom:8px;left:51px;width:1px;content:'';background:var(--portal-border); }
.moment-item { position:relative;display:grid;grid-template-columns:78px minmax(0,1fr);gap:18px;align-items:start; }
.moment-item__date { position:sticky;top:calc(var(--screen-nav-height) + 12px);z-index:1;display:grid;padding:8px 10px 8px 0;justify-items:end;background:var(--screen-bg-page);line-height:1; }
.moment-item__date::after { position:absolute;top:16px;right:21px;width:7px;height:7px;content:'';background:var(--screen-color-cinnabar);border:3px solid var(--screen-bg-page);border-radius:50%;transform:translateX(34px);box-sizing:content-box; }
.moment-item__date strong { color:var(--screen-text-primary);font-family:var(--screen-font-numeric);font-size:25px; }
.moment-item__date span { margin-top:4px;color:var(--screen-text-secondary);font-size:10px; }
.moment-item__date small { margin-top:4px;color:var(--screen-text-placeholder);font-size:9px; }
.moment-card { display:grid;gap:11px;padding:18px 4px;border-bottom:1px solid var(--portal-hairline);cursor:pointer; }
.moment-card:hover { border-color:var(--screen-border-hover); }
:where(html:not([data-app-input='touch'])) .moment-card:focus-visible { border-color:var(--screen-color-cinnabar);box-shadow:0 0 0 3px var(--screen-focus-ring,rgba(179,52,42,.14)),var(--screen-shadow-card); }
.moment-card__head { display:flex;align-items:center;justify-content:space-between;gap:8px;color:var(--screen-text-tertiary);font-size:9px; }
.moment-card__head > span:first-child { display:inline-flex;align-items:center;gap:5px; }
.moment-card__visibility { padding:2px 8px;color:var(--screen-text-secondary);background:var(--screen-bg-soft);border-radius:999px; }
.moment-card__title { width:fit-content;color:var(--screen-text-primary); }
.moment-card__title h3 { margin:0;font-size:17px;line-height:1.45; }
.moment-card__title:hover { color:var(--screen-color-cinnabar); }
.moment-card__text { margin:0;color:var(--screen-text-regular);font-size:12px;line-height:1.85;white-space:pre-wrap;word-break:break-word; }
.moment-card__foot { display:flex;padding-top:9px;align-items:center;justify-content:space-between;gap:12px;border-top:1px solid var(--screen-border-hairline); }
.moment-card__foot a { display:inline-flex;align-items:center;gap:5px;color:var(--screen-text-secondary);font-size:10px; }
.moment-card__foot a:hover { color:var(--screen-color-cinnabar); }
.moments-more-loading { margin:16px 0 0 96px; }
.moments-more { width:calc(100% - 96px);min-height:42px;margin:16px 0 0 96px;color:var(--screen-text-secondary);background:var(--screen-bg-card);border:1px solid var(--screen-border-color);border-radius:999px;font-size:11px;cursor:pointer; }
.moments-more:hover { color:var(--screen-color-cinnabar);border-color:var(--screen-color-cinnabar); }
@media (prefers-reduced-motion: no-preference) {
  .moments-hero__profile > :deep(.app-avatar) {
    animation: moments-portrait-seat 610ms var(--portal-motion-ease, ease-out) backwards;
  }
  .moments-hero__portrait {
    outline: 1px solid transparent;
    outline-offset: 4px;
    transition: outline-color 220ms ease, outline-offset 230ms ease,
      scale 350ms var(--portal-motion-ease, ease-out);
  }
  .moments-hero__profile:focus-within .moments-hero__portrait {
    outline-color: var(--portal-accent);
    outline-offset: 2px;
    scale: 1.045;
  }
  @media (hover: hover) and (pointer: fine) {
    .moments-hero__portrait:hover {
      outline-color: var(--portal-accent);
      outline-offset: 2px;
      scale: 1.07;
    }
  }
  .moments-hero__copy {
    animation: moments-heading-reveal 580ms var(--portal-motion-ease, ease-out) 90ms backwards;
  }
  .moments-main__heading {
    animation: moments-heading-reveal 560ms var(--portal-motion-ease, ease-out) 165ms backwards;
  }
  .moment-item .moment-card {
    transition: transform 160ms ease, border-color 160ms ease;
  }
  .moment-item .moment-card:hover { transform: translateY(-2px); }

  @supports (animation-timeline: view()) {
    .moments-timeline { view-timeline-name: --moments-story; }
    .moment-item {
      view-timeline-name: --moment-card-read;
      view-timeline-inset: var(--screen-nav-height) var(--portal-dock-space, 0px);
    }
    .moments-timeline::before {
      transform-origin: top;
      animation: moments-timeline-trace 1s linear both;
      animation-timeline: --moments-story;
      animation-range: entry 0% exit 100%;
    }
    .moment-item .moment-card:not(:focus-within) {
      animation: moments-item-reveal 1s linear both;
      animation-timeline: --moment-card-read;
      animation-range: entry 0% entry 81%;
    }
  }
}

@keyframes moments-portrait-seat {
  from { opacity: .28; scale: .8; }
  70% { opacity: 1; scale: 1.06; }
}

@keyframes moments-heading-reveal {
  from { opacity: .33; translate: 0 16px; }
}

@keyframes moments-timeline-trace {
  from { opacity: .2; scale: 1 .04; }
}

@keyframes moments-item-reveal {
  from { opacity: .38; translate: min(18px, 3.5vw) 0; }
}

@media (max-width:679px) {
  .moments-hero__inner { padding-top:14px;padding-bottom:24px; }
  .moments-hero__profile { margin-top:20px;align-items:flex-start;gap:13px;flex-wrap:wrap; }
  .moments-hero__profile > :deep(.app-avatar) { width:66px !important;height:66px !important; }
  .moments-hero__copy { flex:1 1 calc(100% - 82px); }
  .moments-hero__actions { width:100%;margin-left:79px;justify-content:flex-start; }
  .moments-hero__actions a,.moments-hero__actions button { flex:1; }
  .moments-main { padding-top:20px; }
  .moments-timeline::before { left:34px; }
  .moment-item { grid-template-columns:54px minmax(0,1fr);gap:10px; }
  .moment-item__date { padding-right:5px; }
  .moment-item__date::after { right:14px;transform:translateX(25px); }
  .moment-item__date strong { font-size:20px; }
  .moment-card { padding:14px 12px; }
  .moment-card__foot { align-items:flex-start; }
  .moments-more-loading { margin-left:64px; }
  .moments-more { width:calc(100% - 64px);margin-left:64px; }
}
</style>
