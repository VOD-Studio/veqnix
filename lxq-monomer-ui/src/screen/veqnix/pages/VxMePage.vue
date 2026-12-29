<template>
  <div class="vx-page vx-me-page profile-page">
    <VxTopBar mode="tab" :edge-fade="edgeFade">
      <template #actions>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="搜索" @click="openSearch">
          <VxIcon name="search" :size="20" />
        </VxGlass>
        <VxNotifyBell />
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="系统设置" @click="router.push({ path: '/me', query: { tab: 'settings' } })">
          <VxIcon name="settings" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <h1 class="vx-title vx-tab-title">我的</h1>

    <!-- 个人信息入口：点头像查看大图，点右侧进入个人资料 -->
    <div class="vx-me-header">
      <button
        type="button"
        class="vx-me-av-btn vx-tap"
        :aria-label="auth.isLoggedIn ? '查看头像' : '登录'"
        @click="onAvatarClick"
      >
        <VxAvatar :src="profileAvatar" :name="displayName" :size="80" floating />
      </button>
      <button
        type="button"
        class="vx-me-copy-btn vx-tap"
        data-profile-tab="profile"
        :aria-label="auth.isLoggedIn ? '个人资料' : '登录'"
        @click="auth.isLoggedIn ? router.push({ path: '/me', query: { tab: 'profile' } }) : router.push('/login')"
      >
        <div class="vx-me-copy">
          <div class="vx-headline vx-me-name">{{ displayName }}</div>
          <div class="vx-callout vx-me-sign">{{ signatureText }}</div>
        </div>
        <VxIcon name="chevron-right" :size="20" class="vx-me-arrow" />
      </button>
    </div>

    <!-- 我的动态 -->
    <section v-if="auth.isLoggedIn">
      <div class="vx-sec-head">
        <h2>我的动态</h2>
        <button type="button" class="android-moments" @click="openMyFeed">全部 <VxIcon name="chevron-right" :size="16" /></button>
      </div>
      <div v-if="myPosts.length" class="vx-feed-thumbs">
        <button
          v-for="post in myPosts.slice(0, 3)"
          :key="post.postId"
          type="button"
          class="vx-feed-thumb vx-tap"
          @click="router.push(`/forum/${post.postId}`)"
        >
          <img v-if="firstImage(post)" :src="firstImage(post)" alt="" loading="lazy" decoding="async" />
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

    <!-- 全部服务：60px 玻璃图标 3×2 网格 + 搜索筛选入口 -->
    <section class="vx-card vx-services-card">
      <div class="vx-services-head">
        <h2 class="vx-section vx-services-title">我的服务</h2>
        <button type="button" class="vx-btn-text vx-services-more" @click="openServices">
          全部 <VxIcon name="chevron-right" :size="15" />
        </button>
      </div>
      <div class="vx-services-grid">
        <button
          v-for="s in services.filter(item => item.path !== '/progress')"
          :key="s.path"
          type="button"
          class="vx-service-cell vx-tap"
          @click="router.push(s.path)"
        >
          <VxGlassIcon :name="s.icon" :size="46" />
          <span class="vx-callout vx-service-label">{{ s.label }}</span>
        </button>
      </div>
      <router-link class="vx-btn-text vx-progress-link" to="/progress">进度查询 <VxIcon name="chevron-right" :size="15" /></router-link>
    </section>

    <!-- 偏好设置与关于 -->
    <section>

      <nav class="vx-group-card vx-pref-list profile-tabs" aria-label="个人中心导航">
        <button type="button" class="vx-pref-row vx-tap" data-profile-tab="theme" @click="router.push({ path: '/me', query: { tab: 'theme' } })">
          <VxGlassIcon name="moon" :size="36" />
          <span class="vx-row-title vx-pref-label">外观设置</span>
          <span class="vx-callout vx-pref-val">{{ vxTheme.presetName }}</span>
          <VxIcon name="chevron-right" :size="18" class="vx-me-arrow" />
        </button>
        <button
          v-if="alerts.supported"
          type="button"
          class="vx-pref-row vx-tap"
          data-profile-tab="notifications"
          @click="router.push({ path: '/me', query: { tab: 'notifications' } })"
        >
          <VxGlassIcon name="bell" :size="36" />
          <span class="vx-row-title vx-pref-label">消息通知</span>
          <span class="vx-callout vx-pref-val">{{ alerts.enabled ? '开着' : '关着' }}</span>
          <VxIcon name="chevron-right" :size="18" class="vx-me-arrow" />
        </button>
        <button type="button" class="vx-pref-row vx-tap" data-profile-tab="security" @click="router.push({ path: '/me', query: { tab: 'security' } })">
          <VxGlassIcon name="lock" :size="36" />
          <span class="vx-row-title vx-pref-label">账户安全</span>
          <VxIcon name="chevron-right" :size="18" class="vx-me-arrow" />
        </button>
        <button type="button" class="vx-pref-row vx-tap" data-profile-tab="updates" @click="router.push({ path: '/me', query: { tab: 'updates' } })">
          <VxGlassIcon name="update" :size="36" />
          <span class="vx-row-title vx-pref-label">更新日志</span>
          <VxIcon name="chevron-right" :size="18" class="vx-me-arrow" />
        </button>
        <button type="button" class="vx-pref-row vx-tap" data-profile-tab="settings" @click="router.push({ path: '/me', query: { tab: 'settings' } })">
          <VxGlassIcon name="gear" :size="36" />
          <span class="vx-row-title vx-pref-label">系统设置</span>
          <VxIcon name="chevron-right" :size="18" class="vx-me-arrow" />
        </button>
        <button type="button" class="vx-pref-row profile-update vx-tap" @click="runCheckUpdate">
          <VxGlassIcon name="update" :size="36" />
          <span class="vx-row-title vx-pref-label">检查更新</span>
          <small v-if="appVersion" class="vx-callout vx-pref-val">v{{ appVersion }}</small>
          <VxIcon name="chevron-right" :size="18" class="vx-me-arrow" />
        </button>
      </nav>
    </section>

    <!-- 退出登录（带二次确认） -->
    <button
      v-if="auth.isLoggedIn"
      type="button"
      class="vx-me-logout profile-hero__logout vx-tap"
      :disabled="signingOut"
      @click="requestLogout"
    >
      {{ signingOut ? '正在退出…' : '退出登录' }}
    </button>

    <VxLegacy>
      <ImageLightbox
        preview-size="s"
        :visible="avatarPreview"
        :urls="resolvedAvatarUrl ? [resolvedAvatarUrl] : []"
        alt="我的头像"
        @close="avatarPreview = false"
      >
        <template #actions>
          <button type="button" class="vx-btn-soft sm" @click="goEditAvatar">更换头像</button>
        </template>
      </ImageLightbox>
    </VxLegacy>

    <AppConfirm placement="sheet" :state="confirmState" @settle="settle" />
  </div>
</template>

<script setup>
import { computed, inject, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { logout } from '@/screen/entities/auth/api'
import { fetchImUserProfile } from '@/screen/entities/im/api'
import { fetchMyForumPosts } from '@/screen/entities/forum/api'
import { resolveMediaUrl } from '@/screen/entities/forum/media'
import { imageVariant } from '@/utils/imageVariant'
import { mobileNotifications as alerts } from '@/screen/features/im/mobileNotifications'
import { resolveAvatarUrl } from '@/screen/shared/media/avatarUrl'
import { appVersion, checkUpdate } from '@/screen/shared/native'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import ImageLightbox from '@/screen/shared/ui/ImageLightbox.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import { useVeqnixThemeStore } from '../store/veqnixTheme'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import { SERVICE_ICON_MAP } from '../design/serviceIcons'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxNotifyBell from '../components/VxNotifyBell.vue'
import VxLegacy from '../components/VxLegacy.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const router = useRouter()
const auth = useAuthStore()
const vxTheme = useVeqnixThemeStore()
const openSearch = inject('vx-open-search', () => {})
const openServices = inject('vx-open-services', () => {})
const { confirmState, confirm, settle } = useConfirm()

const signature = ref('')
const myPosts = ref([])
const avatarPreview = ref(false)
const signingOut = ref(false)
let loadSeq = 0

const services = [
  { icon: SERVICE_ICON_MAP.PositionList, label: '机会刊', path: '/jobs' },
  { icon: SERVICE_ICON_MAP.ProgressQuery, label: '进度查询', path: '/progress' },
  { icon: SERVICE_ICON_MAP.MyResumes, label: '我的简历', path: '/my-resumes' },
  { icon: SERVICE_ICON_MAP.Subscribe, label: '生活订阅', path: '/subscribe' },
  { icon: SERVICE_ICON_MAP.PortalMusic, label: '云音乐', path: '/music' },
  { icon: SERVICE_ICON_MAP.AiAssistant, label: '智能助手', path: '/assistant' }
]

const displayName = computed(() => auth.isLoggedIn ? (auth.displayName || auth.userInfo?.userName || 'veqnix 用户') : '登录 veqnix')
const profileAvatar = computed(() => auth.userInfo?.avatar || '')
const resolvedAvatarUrl = computed(() => resolveAvatarUrl(profileAvatar.value))
const signatureText = computed(() => {
  if (!auth.isLoggedIn) return '点这里登录或注册账号'
  return signature.value || '写一句个性签名，让朋友认识你'
})

function firstImage(post) {
  const raw = (post?.attachments || []).find((a) => a.kind === 'image' && a.url)?.url || ''
  if (!raw) return ''
  const resolved = resolveMediaUrl(raw)
  return imageVariant(resolved, 's') || resolved
}

function onAvatarClick() {
  if (!auth.isLoggedIn) {
    router.push('/login')
    return
  }
  if (resolvedAvatarUrl.value) avatarPreview.value = true
  else router.push({ path: '/me', query: { tab: 'profile' } })
}

function goEditAvatar() {
  avatarPreview.value = false
  router.push({ path: '/me', query: { tab: 'profile' } })
}

function openMyFeed() {
  const uid = auth.userInfo?.userId
  if (uid) router.push(`/moments/${uid}`)
}

function runCheckUpdate() {
  checkUpdate()
}

async function requestLogout() {
  if (signingOut.value) return
  const confirmed = await confirm({
    title: '退出登录',
    message: '确定退出当前账号吗？',
    danger: true,
    confirmText: '退出'
  })
  if (!confirmed) return
  signingOut.value = true
  try {
    await logout()
  } catch { /* 连接不可用时仍结束本地会话 */ }
  finally {
    auth.logout()
  }
  await router.replace({ name: 'UserLogin' })
  signingOut.value = false
}

async function loadMeData(uid) {
  const seq = ++loadSeq
  signature.value = ''
  myPosts.value = []
  if (!auth.isLoggedIn || !uid) return
  const [imProf, postsRes] = await Promise.all([
    fetchImUserProfile(uid).catch(() => null),
    fetchMyForumPosts({ pageNum: 1, pageSize: 3 }).catch(() => null)
  ])
  if (seq !== loadSeq) return
  if (imProf?.signature) signature.value = imProf.signature
  myPosts.value = postsRes?.records || postsRes?.rows || []
}

watch(() => auth.userInfo?.userId, (uid) => {
  loadMeData(uid)
}, { immediate: true })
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
}

.vx-me-av-btn {
  flex: none;
  border-radius: 50%;
}

.vx-me-copy-btn {
  flex: 1;
  min-width: 0;
  min-height: 54px;
  display: flex;
  align-items: center;
  gap: 10px;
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
  padding: 16px 14px 20px;
  border-radius: 26px;
}

.vx-services-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  margin: 0 4px 12px 6px;
}

.vx-services-title {
  margin: 0;
}

.vx-services-more {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  min-height: 44px;
  font-size: 13px;
  color: var(--sub);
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

.vx-me-logout {
  width: 100%;
  min-height: 52px;
  margin-top: 18px;
  border-radius: 26px;
  background: color-mix(in srgb, var(--err) 11%, var(--card));
  color: var(--err);
  font-size: 16px;
  font-weight: 700;
}
</style>
