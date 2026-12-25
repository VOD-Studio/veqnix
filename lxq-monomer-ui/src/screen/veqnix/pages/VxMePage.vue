<template>
  <div class="vx-page vx-me-page">
    <VxTopBar mode="tab" :edge-fade="edgeFade">
      <template #actions>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="搜索" @click="openSearch">
          <VxIcon name="search" :size="20" />
        </VxGlass>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="系统设置" @click="router.push({ path: '/me', query: { tab: 'settings' } })">
          <VxIcon name="settings" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <h1 class="vx-title vx-tab-title">我的</h1>

    <!-- 个人信息入口（1:1 复刻 AppMe） -->
    <button
      type="button"
      class="vx-me-header vx-tap"
      @click="auth.isLoggedIn ? router.push({ path: '/me', query: { tab: 'profile' } }) : router.push('/login')"
    >
      <VxAvatar :src="profileAvatar" :name="displayName" :size="62" floating />
      <div class="vx-me-copy">
        <div class="vx-headline vx-me-name">{{ displayName }}</div>
        <div class="vx-callout vx-me-sign">{{ signatureText }}</div>
      </div>
      <VxIcon name="chevron-right" :size="20" class="vx-me-arrow" />
    </button>

    <!-- 全部服务：60px 玻璃图标 3×2 网格 -->
    <section class="vx-card vx-services-card">
      <h2 class="vx-section vx-services-title">全部服务</h2>
      <div class="vx-services-grid">
        <button
          v-for="s in services"
          :key="s.path"
          type="button"
          class="vx-service-cell vx-tap"
          @click="router.push(s.path)"
        >
          <VxGlassIcon :name="s.icon" :size="60" />
          <span class="vx-callout vx-service-label">{{ s.label }}</span>
        </button>
      </div>
    </section>

    <!-- 我的动态 -->
    <section v-if="auth.isLoggedIn">
      <div class="vx-sec-head">
        <h2>我的动态</h2>
        <button type="button" @click="openMyFeed">全部 <VxIcon name="chevron-right" :size="16" /></button>
      </div>
      <div v-if="myPosts.length" class="vx-feed-thumbs">
        <button
          v-for="post in myPosts.slice(0, 3)"
          :key="post.postId"
          type="button"
          class="vx-feed-thumb vx-tap"
          @click="router.push(`/forum/${post.postId}`)"
        >
          <img v-if="firstImage(post)" :src="firstImage(post)" alt="" />
          <div v-else class="vx-feed-text-thumb">
            <span>{{ post.title }}</span>
          </div>
        </button>
      </div>
      <button v-else type="button" class="vx-card vx-feed-empty vx-tap" @click="router.push({ path: '/forum', query: { compose: '1' } })">
        <VxGlassIcon name="feed" :size="40" />
        <div style="flex: 1; text-align: left;">
          <div class="vx-row-title">还没有动态</div>
          <div class="vx-caption">去发第一篇帖子，记录一下此刻</div>
        </div>
        <VxIcon name="chevron-right" :size="18" class="vx-me-arrow" />
      </button>
    </section>

    <!-- 偏好设置 -->
    <section>
      <div class="vx-sec-head">
        <h2>偏好设置</h2>
      </div>
      <div class="vx-group-card vx-pref-list">
        <button type="button" class="vx-pref-row vx-tap" @click="router.push({ path: '/me', query: { tab: 'theme' } })">
          <VxGlassIcon name="moon" :size="36" />
          <span class="vx-row-title vx-pref-label">外观设置</span>
          <span class="vx-callout vx-pref-val">{{ vxTheme.presetName }}</span>
          <VxIcon name="chevron-right" :size="18" class="vx-me-arrow" />
        </button>
        <button type="button" class="vx-pref-row vx-tap" @click="router.push({ path: '/me', query: { tab: 'notice' } })">
          <VxGlassIcon name="bell" :size="36" />
          <span class="vx-row-title vx-pref-label">消息通知</span>
          <span class="vx-callout vx-pref-val">{{ alerts.enabled ? '开着' : '关着' }}</span>
          <VxIcon name="chevron-right" :size="18" class="vx-me-arrow" />
        </button>
        <button type="button" class="vx-pref-row vx-tap" @click="router.push({ path: '/me', query: { tab: 'security' } })">
          <VxGlassIcon name="lock" :size="36" />
          <span class="vx-row-title vx-pref-label">账户安全</span>
          <VxIcon name="chevron-right" :size="18" class="vx-me-arrow" />
        </button>
        <button type="button" class="vx-pref-row vx-tap" @click="router.push({ path: '/me', query: { tab: 'settings' } })">
          <VxGlassIcon name="gear" :size="36" />
          <span class="vx-row-title vx-pref-label">系统设置</span>
          <VxIcon name="chevron-right" :size="18" class="vx-me-arrow" />
        </button>
      </div>
    </section>
  </div>
</template>

<script setup>
import { computed, inject, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useVeqnixThemeStore } from '../store/veqnixTheme'
import { fetchImUserProfile } from '@/screen/entities/im/api'
import { fetchMyForumPosts } from '@/screen/entities/forum/api'
import { mobileNotifications as alerts } from '@/screen/features/im/mobileNotifications'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const router = useRouter()
const auth = useAuthStore()
const vxTheme = useVeqnixThemeStore()
const openSearch = inject('vx-open-search', () => {})

const signature = ref('')
const myPosts = ref([])

const services = [
  { icon: 'job', label: '机会刊', path: '/jobs' },
  { icon: 'progress', label: '进度查询', path: '/progress' },
  { icon: 'resume', label: '我的简历', path: '/my-resumes' },
  { icon: 'mail', label: '生活订阅', path: '/subscribe' },
  { icon: 'music', label: '云音乐', path: '/music' },
  { icon: 'bot', label: '智能助手', path: '/assistant' }
]

const displayName = computed(() => auth.isLoggedIn ? (auth.displayName || auth.userInfo?.userName || 'veqnix 用户') : '登录 veqnix')
const profileAvatar = computed(() => auth.userInfo?.avatar || '')
const signatureText = computed(() => {
  if (!auth.isLoggedIn) return '点这里登录或注册账号'
  return signature.value || '写一句个性签名，让朋友认识你'
})

function firstImage(post) {
  return (post?.attachments || []).find((a) => a.kind === 'image' && a.url)?.url || ''
}

function openMyFeed() {
  const uid = auth.userInfo?.userId
  if (uid) router.push(`/moments/${uid}`)
}

onMounted(async () => {
  if (!auth.isLoggedIn) return
  const uid = auth.userInfo?.userId
  const [imProf, postsRes] = await Promise.all([
    uid ? fetchImUserProfile(uid).catch(() => null) : null,
    fetchMyForumPosts({ pageNum: 1, pageSize: 3 }).catch(() => null)
  ])
  if (imProf?.signature) signature.value = imProf.signature
  myPosts.value = postsRes?.records || postsRes?.rows || []
})
</script>

<style scoped>
.vx-tab-title { margin: 0 0 18px; }

.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-me-header {
  width: 100%;
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 6px 0 22px;
  text-align: left;
}

.vx-me-copy {
  flex: 1;
  min-width: 0;
}

.vx-me-name {
  margin: 0 0 3px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-me-sign {
  color: var(--sub);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-me-arrow {
  color: var(--sub);
  flex: none;
}

.vx-services-card {
  padding: 18px 14px 20px;
  border-radius: 26px;
}

.vx-services-title {
  margin: 0 0 16px 6px;
}

.vx-services-grid {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  row-gap: 20px;
}

.vx-service-cell {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
}

.vx-service-label {
  color: var(--ink);
  font-weight: 500;
}

.vx-feed-thumbs {
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 10px;
}

.vx-feed-thumb {
  aspect-ratio: 1;
  border-radius: 18px;
  overflow: hidden;
  background: var(--card);
  box-shadow: var(--vx-sh-card);
  padding: 0;
}

.vx-feed-thumb img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-feed-text-thumb {
  width: 100%;
  height: 100%;
  padding: 10px;
  background: var(--own);
  display: flex;
  align-items: flex-end;
  text-align: left;
  font-size: 13px;
  line-height: 18px;
  font-weight: 500;
  color: var(--ink);
}

.vx-feed-text-thumb span {
  display: -webkit-box;
  -webkit-line-clamp: 3;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.vx-feed-empty {
  width: 100%;
  padding: 14px 16px;
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-pref-list {
  padding: 4px 0;
}

.vx-pref-row {
  width: 100%;
  min-height: 60px;
  padding: 10px 16px;
  display: flex;
  align-items: center;
  gap: 12px;
  text-align: left;
}

.vx-pref-label {
  flex: 1;
}

.vx-pref-val {
  color: var(--sub);
}
</style>
