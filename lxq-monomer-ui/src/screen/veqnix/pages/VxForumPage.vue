<template>
  <div class="vx-page vx-forum-page">
    <VxTopBar mode="tab" :edge-fade="edgeFade">
      <template #actions>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="搜索" @click="openSearch">
          <VxIcon name="search" :size="20" />
        </VxGlass>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="发帖" @click="openCompose">
          <VxIcon name="square-pen" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <h1 class="vx-title vx-tab-title">论坛</h1>

    <!-- 热帖 / 最新 / 我的（SPEC §6.5 分段控件） -->
    <VxSegmented
      v-model="scope"
      :items="scopeItems"
      label="论坛范围"
      class="vx-forum-seg"
    />

    <!-- AppLoading 1:1 复刻呼吸骨架 -->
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

    <!-- 空状态 -->
    <VxStateView
      v-else-if="!posts.length"
      icon="forum"
      :icon-size="168"
      :title="scope === 'mine' ? '你还没发过帖子' : '这里还很安静'"
      :desc="scope === 'mine' ? '写点最近想聊的，大家都能看到' : '来做第一个发帖的人吧'"
      primary-label="写一篇帖子"
      @primary="openCompose"
    />

    <!-- 正常内容：大图头条 + 两列瀑布流（1:1 复刻 AppForum） -->
    <template v-else>
      <!-- 头条 -->
      <article v-if="heroPost" class="vx-forum-hero vx-tap" @click="openPost(heroPost)">
        <div v-if="firstImage(heroPost)" class="vx-forum-hero-img">
          <img :src="firstImage(heroPost)" alt="" />
        </div>
        <h2 class="vx-headline vx-forum-hero-title">{{ heroPost.title }}</h2>
        <div v-if="heroSnippet" class="vx-card vx-hero-quote">
          <VxAvatar :src="heroPost.authorAvatar" :name="heroPost.authorNickName || heroPost.authorName" :size="24" />
          <span class="vx-callout vx-hero-quote-text">{{ heroSnippet }}</span>
        </div>
        <div class="vx-forum-hero-meta">
          <VxAvatar :src="heroPost.authorAvatar" :name="heroPost.authorNickName || heroPost.authorName" :size="22" />
          <span class="vx-caption">
            {{ heroPost.authorNickName || heroPost.authorName || '站友' }}，{{ heroPost.commentCount || 0 }} 条回复
            <template v-if="heroPost.likeCount"> · {{ heroPost.likeCount }} 赞</template>
          </span>
        </div>
      </article>

      <!-- 两列瀑布流 -->
      <div v-if="restPosts.length" class="vx-wf-grid">
        <div class="vx-wf-col">
          <button
            v-for="post in leftCol"
            :key="post.postId"
            type="button"
            class="vx-wf-card vx-tap"
            :class="{ 'is-text-only': !firstImage(post) }"
            @click="openPost(post)"
          >
            <img v-if="firstImage(post)" :src="firstImage(post)" alt="" class="vx-wf-img" />
            <div class="vx-wf-body">
              <div :class="firstImage(post) ? 'vx-row-title' : 'vx-wf-quote-title'">{{ post.title }}</div>
              <div class="vx-wf-meta">
                <VxAvatar :src="post.authorAvatar" :name="post.authorNickName || post.authorName" :size="20" />
                <span class="vx-caption">{{ post.authorNickName || post.authorName || '站友' }}，{{ post.commentCount || 0 }} 条</span>
              </div>
            </div>
          </button>
        </div>

        <div class="vx-wf-col">
          <button
            v-for="post in rightCol"
            :key="post.postId"
            type="button"
            class="vx-wf-card vx-tap"
            :class="{ 'is-text-only': !firstImage(post) }"
            @click="openPost(post)"
          >
            <img v-if="firstImage(post)" :src="firstImage(post)" alt="" class="vx-wf-img" />
            <div class="vx-wf-body">
              <div :class="firstImage(post) ? 'vx-row-title' : 'vx-wf-quote-title'">{{ post.title }}</div>
              <div class="vx-wf-meta">
                <VxAvatar :src="post.authorAvatar" :name="post.authorNickName || post.authorName" :size="20" />
                <span class="vx-caption">{{ post.authorNickName || post.authorName || '站友' }}，{{ post.commentCount || 0 }} 条</span>
              </div>
            </div>
          </button>
        </div>
      </div>

      <div v-if="hasMore && scope !== 'hot'" class="vx-load-more">
        <button type="button" class="vx-btn-soft" :disabled="loadingMore" @click="loadMore">
          {{ loadingMore ? '正在加载…' : '再看几篇' }}
        </button>
      </div>
    </template>
  </div>
</template>

<script setup>
import { computed, inject, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { fetchForumPosts, fetchHotForumPosts, fetchMyForumPosts } from '@/screen/entities/forum/api'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxSegmented from '../components/VxSegmented.vue'
import VxStateView from '../components/VxStateView.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const openSearch = inject('vx-open-search', () => {})

const scopeItems = [
  { value: 'hot', label: '热帖' },
  { value: 'latest', label: '最新' },
  { value: 'mine', label: '我的' }
]

const scope = ref(['hot', 'latest', 'mine'].includes(String(route.query.scope)) ? String(route.query.scope) : 'hot')
const loading = ref(true)
const loadingMore = ref(false)
const posts = ref([])
const pageNum = ref(1)
const hasMore = ref(false)

function firstImage(post) {
  return (post?.attachments || []).find((a) => a.kind === 'image' && a.url)?.url || ''
}

const heroPost = computed(() => posts.value[0] || null)
const heroSnippet = computed(() => {
  const s = String(heroPost.value?.content || '').replace(/\s+/g, ' ').trim()
  return s.length > 42 ? `${s.slice(0, 42)}…` : s
})
const restPosts = computed(() => posts.value.slice(1))
const leftCol = computed(() => restPosts.value.filter((_, i) => i % 2 === 0))
const rightCol = computed(() => restPosts.value.filter((_, i) => i % 2 === 1))

async function load(reset = true) {
  if (reset) {
    loading.value = true
    pageNum.value = 1
  } else {
    loadingMore.value = true
  }
  try {
    if (scope.value === 'hot') {
      const list = await fetchHotForumPosts()
      posts.value = Array.isArray(list) ? list : []
      hasMore.value = false
    } else if (scope.value === 'mine') {
      if (!auth.isLoggedIn) {
        posts.value = []
        hasMore.value = false
        return
      }
      const res = await fetchMyForumPosts({ pageNum: pageNum.value, pageSize: 12 })
      const rows = res?.records || res?.rows || []
      posts.value = reset ? rows : [...posts.value, ...rows]
      hasMore.value = posts.value.length < Number(res?.total || 0)
    } else {
      const res = await fetchForumPosts({ pageNum: pageNum.value, pageSize: 12 })
      const rows = res?.records || res?.rows || []
      posts.value = reset ? rows : [...posts.value, ...rows]
      hasMore.value = posts.value.length < Number(res?.total || 0)
    }
  } catch {
    if (reset) posts.value = []
  } finally {
    loading.value = false
    loadingMore.value = false
  }
}

function loadMore() {
  pageNum.value += 1
  load(false)
}

function openCompose() {
  if (!auth.isLoggedIn) router.push({ name: 'UserLogin', query: { redirect: '/forum?compose=1' } })
  else router.push({ path: '/forum', query: { compose: '1' } })
}

function openPost(post) {
  router.push(`/forum/${post.postId}`)
}

watch(scope, () => load(true))
onMounted(() => load(true))
</script>

<style scoped>
.vx-tab-title {
  margin: 0 0 14px;
}

.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-forum-seg {
  margin-bottom: 18px;
}

.vx-forum-hero {
  margin-bottom: 22px;
  cursor: pointer;
}

.vx-forum-hero-img {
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

.vx-forum-hero-title {
  margin: 0 0 10px;
}

.vx-hero-quote {
  padding: 10px 14px;
  border-radius: 18px;
  display: flex;
  align-items: center;
  gap: 10px;
  margin-bottom: 10px;
}

.vx-hero-quote-text {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-forum-hero-meta {
  display: flex;
  align-items: center;
  gap: 8px;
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
}

.vx-wf-card.is-text-only {
  background: var(--own);
  box-shadow: none;
}

.vx-wf-img {
  width: 100%;
  height: 176px;
  object-fit: cover;
  display: block;
}

.vx-wf-body {
  padding: 12px 14px 14px;
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-wf-quote-title {
  font-size: 18px;
  line-height: 26px;
  font-weight: 600;
  color: var(--ink);
  display: -webkit-box;
  -webkit-line-clamp: 4;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.vx-wf-meta {
  display: flex;
  align-items: center;
  gap: 6px;
}

.vx-wf-meta .vx-caption {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-load-more {
  display: flex;
  justify-content: center;
  margin-top: 20px;
}
</style>
