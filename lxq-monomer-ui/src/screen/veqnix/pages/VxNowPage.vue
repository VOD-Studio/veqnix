<template>
  <div class="vx-page vx-now-page">
    <VxTopBar mode="tab" :edge-fade="edgeFade">
      <template #actions>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="搜索" @click="openSearch">
          <VxIcon name="search" :size="20" />
        </VxGlass>
        <VxNotifyBell />
        <button type="button" class="vx-top-avatar-btn vx-tap" :aria-label="auth.isLoggedIn ? '我的' : '登录'" @click="router.push(auth.isLoggedIn ? '/me' : '/login')">
          <VxAvatar :src="auth.userInfo?.avatar || ''" :name="auth.displayName || 'V'" :size="44" floating />
        </button>
      </template>
    </VxTopBar>

    <div class="vx-app-brand"><img src="/images/app-cloud-mark.svg" width="28" height="28" alt="">云门户</div>
    <!-- 欢迎区 + 未读消息入口 -->
    <header class="vx-welcome">
      <img class="cloud-friend" src="/img/cloud-cat.webp" alt="" />
      <span class="vx-caption vx-greeting">{{ now.toLocaleDateString('zh-CN', { month: 'long', day: 'numeric', weekday: 'long' }) }}</span>
      <h1 id="home-title" class="vx-title vx-tab-title">
        {{ auth.isLoggedIn ? (greeting + '，' + (auth.displayName || '朋友')) : '欢迎来到云门户' }}
      </h1>
      <router-link class="vx-inbox-pill vx-tap" :to="auth.isLoggedIn ? '/chat' : '/login'">
        <i v-if="auth.isLoggedIn && im.unreadTotal" class="vx-inbox-dot" aria-hidden="true"></i>
        <VxIcon :name="auth.isLoggedIn ? 'message-circle' : 'user'" :size="16" />
        <span>
          <template v-if="!auth.isLoggedIn">立即登录</template>
          <template v-else-if="im.unreadTotal"><strong>{{ im.unreadTotal }}</strong> 条未读消息</template>
          <template v-else>查看消息</template>
        </span>
        <VxIcon name="chevron-right" :size="15" />
      </router-link>
    </header>

    <!-- 首次第三方登录后的资料完善引导气泡 -->
    <VxLegacy v-if="profileGuide">
      <WelcomeGuideBubble
        :title="`欢迎使用 ${guideProvider || '第三方账号'} 登录`"
        hint-id="home-profile-guide-hint"
        hint="账号已创建，可以前往个人空间完善昵称、头像，或在账户安全中绑定常用邮箱。"
        @dismiss="dismissProfileGuide"
      >
        <router-link class="profile-guide__next" :to="{ path: '/me', query: { tab: 'profile' } }">前往个人空间</router-link>
      </WelcomeGuideBubble>
    </VxLegacy>

    <!-- 等你处理 -->
    <section class="vx-now-sec vx-pending vx-card">
      <div class="vx-sec-head">
        <h2>待处理 <small v-if="todos.length">{{ todos.length }}</small></h2>
      </div>

      <div v-if="!auth.isLoggedIn" class="vx-todo-list">
        <button type="button" class="vx-todo-row vx-tap" @click="router.push('/login')">
          <VxGlassIcon name="chat" :size="40" />
          <div class="vx-todo-copy">
            <div class="vx-row-title">登录 veqnix</div>
            <div class="vx-caption">看你的未读消息、待打牌局和投递进度</div>
          </div>
          <span class="vx-btn-soft sm">登录</span>
        </button>
      </div>

      <div v-else-if="todos.length" class="vx-todo-list">
        <div
          v-for="item in todos"
          :key="item.key"
          class="vx-todo-row vx-tap"
          @click="item.action()"
        >
          <GameEmblem v-if="item.game" :game="item.game" :size="40" />
          <VxGlassIcon v-else :name="item.icon" :size="40" />
          <div class="vx-todo-copy">
            <div class="vx-row-title">{{ item.title }}</div>
            <div class="vx-caption">{{ item.sub }}</div>
          </div>
          <div v-if="item.avatars?.length" class="vx-avatar-stack">
            <VxAvatar
              v-for="(av, i) in item.avatars.slice(0, 3)"
              :key="i"
              :src="av.avatar"
              :name="av.name"
              :size="28"
              class="vx-stack-av"
            />
          </div>
          <button v-if="item.cta" type="button" class="vx-btn-soft sm" @click.stop="item.action()">
            {{ item.cta }}
          </button>
          <VxIcon v-else name="chevron-right" :size="18" class="vx-todo-arrow" />
        </div>
      </div>

      <div v-else class="vx-todo-list">
        <div class="vx-todo-row vx-tap" @click="router.push('/game')">
          <GameEmblem game="mahjong" :size="40" />
          <div class="vx-todo-copy">
            <div class="vx-row-title">去游戏厅找一桌</div>
            <div class="vx-caption">红中麻将、斗地主、五子棋、狼人杀、牛马杀、鹈鹕狂飙</div>
          </div>
          <VxIcon name="chevron-right" :size="18" class="vx-todo-arrow" />
        </div>
        <div class="vx-todo-row vx-tap" @click="router.push('/assistant')">
          <VxGlassIcon name="bot" :size="40" />
          <div class="vx-todo-copy">
            <div class="vx-row-title">问问智能助手</div>
            <div class="vx-caption">查资料、聊简历、问站内事项</div>
          </div>
          <VxIcon name="chevron-right" :size="18" class="vx-todo-arrow" />
        </div>
      </div>
    </section>

    <!-- 常用服务（游客与登录态均可用，支持 4 格自定义编辑与「全部服务」检索） -->
    <section class="vx-home-services" aria-labelledby="home-services-title">
      <div class="vx-hs-head">
        <h2 id="home-services-title" class="vx-row-title">常用服务</h2>
        <button type="button" class="vx-hs-edit vx-tap" aria-label="编辑常用服务" aria-haspopup="dialog" @click="openShortcutEditor">
          <VxIcon name="edit" :size="14" />
          <span>编辑</span>
        </button>
      </div>
      <nav class="vx-hs-grid" aria-label="常用服务">
        <router-link
          v-for="item in shortcuts"
          :key="item.name"
          :to="item.path"
          class="vx-hs-item vx-tap"
        >
          <VxGlassIcon :name="SERVICE_ICON_MAP[item.name] || 'grid'" :size="42" />
          <span class="vx-hs-label">{{ item.title }}</span>
        </router-link>
        <button type="button" class="vx-hs-item vx-tap" aria-label="更多服务" @click="openServices">
          <VxGlassIcon name="grid" :size="42" />
          <span class="vx-hs-label">全部</span>
        </button>
      </nav>
    </section>

    <div v-if="heroPost || loadingHot" class="vx-sec-head feature-heading"><h2>论坛精选</h2><router-link to="/forum">更多 <VxIcon name="chevron-right" :size="15" /></router-link></div>
    <div v-if="loadingHot" class="vx-now-hero-skel">
      <div class="vx-skel" style="height: 214px; border-radius: 28px;"></div>
      <div class="vx-skel" style="height: 26px; width: 72%; margin-top: 14px;"></div>
      <div class="vx-skel" style="height: 18px; width: 48%; margin-top: 8px;"></div>
    </div>

    <div v-else-if="hotError && !hotPosts.length" class="vx-card vx-retry-card">
      <span class="vx-callout" style="color: var(--sub);">热帖加载失败</span>
      <button type="button" class="vx-btn-soft sm" @click="loadHot(true)">热帖加载失败，点此重试</button>
    </div>

    <button
      v-else-if="heroPost"
      type="button"
      class="vx-hero-post thread vx-tap"
      @click="router.push(`/forum/${heroPost.postId}`)"
    >
      <span class="vx-hot-section">今日推荐</span>
      <div class="vx-hero-media">
        <img v-if="heroCover" :src="heroCover" alt="" loading="lazy" decoding="async" />
        <div v-else class="vx-hero-fallback">
          <VxGlassIcon name="forum" :size="76" />
        </div>
      </div>
      <h2 class="vx-headline vx-hero-title">{{ heroPost.title }}</h2>
      <p class="vx-callout vx-hero-meta">
        <VxAvatar :name="postAuthorName(heroPost)" :src="heroPost.avatar || ''" :size="23" /> {{ postAuthorName(heroPost) }}　♡ {{ heroPost.likeCount || 0 }}　{{ heroPost.commentCount || 0 }} 条回复
      </p>
    </button>



    <!-- 大家在聊 -->
    <section v-if="morePosts.length" class="vx-now-sec" aria-labelledby="home-talks">
      <div class="vx-sec-head">
        <h2 id="home-talks">大家在聊</h2>
        <button type="button" @click="router.push('/forum?scope=hot')">热帖榜 <VxIcon name="chevron-right" :size="16" /></button>
      </div>

      <div class="vx-talk-list">
        <button
          v-for="post in morePosts"
          :key="post.postId"
          type="button"
          class="vx-card vx-talk-card thread vx-tap vx-cv-item"
          @click="router.push(`/forum/${post.postId}`)"
        >
          <div class="vx-talk-body">
            <div class="vx-row-title vx-talk-title">{{ post.title }}</div>
            <p v-if="post.content" class="vx-caption vx-talk-desc">{{ stripText(post.content) }}</p>
            <div class="vx-talk-foot">
              <VxAvatar :src="postAuthorAvatar(post)" :name="postAuthorName(post)" :size="20" />
              <span class="vx-caption">{{ postAuthorName(post) }} · {{ post.commentCount || 0 }} 条回复</span>
            </div>
          </div>
          <img v-if="firstImage(post)" :src="firstImage(post)" alt="" class="vx-talk-thumb" loading="lazy" decoding="async" />
        </button>
      </div>
    </section>

    <!-- 精选职位（游客与登录态均可浏览与投递） -->
    <section class="vx-now-sec" aria-labelledby="home-jobs">
      <div class="vx-sec-head">
        <h2 id="home-jobs">精选职位</h2>
        <router-link class="vx-sec-link" to="/jobs">全部职位 <VxIcon name="chevron-right" :size="16" /></router-link>
      </div>

      <div v-if="loadingJobs && !jobs.length" class="vx-talk-list">
        <div v-for="i in 2" :key="i" class="vx-skel" style="height: 68px; border-radius: 20px;"></div>
      </div>
      <div v-else-if="jobsError && !jobs.length" class="vx-card vx-retry-card">
        <span class="vx-callout" style="color: var(--sub);">精选职位暂时无法加载</span>
        <button type="button" class="vx-btn-soft sm" @click="loadJobs(true)">职位加载失败，点此重试</button>
      </div>
      <div v-else-if="jobs.length" class="vx-job-list">
        <router-link
          v-for="job in jobs.slice(0, 3)"
          :key="job.id"
          :to="`/job/${job.id}`"
          class="vx-card vx-job-row job vx-tap"
        >
          <div class="vx-job-copy">
            <strong class="vx-row-title">{{ job.name }}</strong>
            <span class="vx-caption">{{ job.category || '开放机会' }}</span>
          </div>
          <strong class="vx-job-salary">{{ job.salaryRange || '面议' }}</strong>
        </router-link>
      </div>
      <p v-else class="vx-caption" style="margin: 6px 4px;">暂无开放职位</p>
    </section>

    <!-- 首页 4 格常用服务编辑器 -->
    <VxSheet fullscreen :open="editorOpen" title="编辑常用服务" @close="editorOpen = false">
      <p v-if="resetPending" class="vx-caption" role="status">已恢复默认排列，保存后首页才会更新。</p>
      <p class="vx-caption" style="margin: 0 0 12px;">点选位置替换服务，长按拖动交换位置。</p>
      <div class="vx-ed-slots" role="group" aria-label="首页位置">
        <button
          v-for="(item, i) in draftShortcuts"
          :key="i"
          type="button"
          class="vx-ed-slot vx-tap"
          :data-slot="i"
          @pointerdown="startDrag($event, i)" @pointermove="dragOver"
          @pointerup="endDrag" @pointercancel="cancelDrag" @lostpointercapture="cancelDrag"
          @contextmenu.prevent
          :aria-pressed="i === slotIndex"
          :aria-label="`第 ${i + 1} 位，${item.title}`"
          :class="{ 'is-active': i === slotIndex, lifted: moving === i, target: hover === i }"
          @click="chooseSlot(i)"
        >
          <VxGlassIcon :name="SERVICE_ICON_MAP[item.name] || 'grid'" :size="40" />
          <span class="vx-ed-title">{{ item.title }}</span>
        </button>
      </div>

      <div class="vx-ed-choices" role="group" aria-label="可选服务">
        <button
          v-for="item in phoneServices"
          :key="item.name"
          type="button"
          class="vx-ed-choice vx-tap"
          :aria-pressed="item === draftShortcuts[slotIndex]"
          :class="{ 'is-picked': item === draftShortcuts[slotIndex] }"
          @click="replaceSlot(item)"
        >
          <VxGlassIcon :name="SERVICE_ICON_MAP[item.name] || 'grid'" :size="38" />
          <span class="vx-ed-title">{{ item.title }}</span>
        </button>
      </div>

      <div class="vx-ed-footer">
        <button v-if="resetPending" type="button" class="vx-btn-soft lg" @click="undoReset">撤销</button>
        <button v-else type="button" class="vx-btn-soft lg" @click="resetDraftShortcuts">恢复默认</button>
        <button type="button" class="vx-btn-solid" @click="saveShortcuts">完成</button>
      </div>
    </VxSheet>
  </div>
</template>

<script>
const CACHE_TTL = 60_000
let hotCache = { ts: 0, data: null }
let jobsCache = { ts: 0, data: null }
let todosCache = { ts: 0, uid: '', data: null }

export function invalidateVxNowCache() {
  hotCache = { ts: 0, data: null }
  jobsCache = { ts: 0, data: null }
  todosCache = { ts: 0, uid: '', data: null }
}
</script>

<script setup>
import { computed, inject, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { useEventListener, useNow } from '@vueuse/core'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { fetchHotForumPosts } from '@/screen/entities/forum/api'
import { resolveMediaUrl } from '@/screen/entities/forum/media'
import { fetchEnabledPositions } from '@/screen/entities/position/api'
import { imageVariant } from '@/utils/imageVariant'
import { fetchActiveGameRooms, fetchPendingInvites } from '@/screen/entities/game/api'
import { fetchMahjongActiveRooms, fetchMahjongOpenRooms, fetchMahjongPendingInvites, joinMahjongRoom } from '@/screen/entities/game/mahjong'
import { fetchDdzActiveRooms, fetchDdzOpenRooms, fetchDdzPendingInvites, joinDdzRoom } from '@/screen/entities/game/ddz'
import { fetchWerewolfActiveRooms, fetchWerewolfOpenRooms, fetchWerewolfPendingInvites, joinWerewolfRoom } from '@/screen/entities/game/werewolf'
import { fetchNmsActiveRooms, fetchNmsOpenRooms, fetchNmsPendingInvites, joinNmsRoom } from '@/screen/entities/game/nms'
import { fetchChatSessions } from '@/screen/entities/ai/api'
import { FLOW_NODES, FLOW_STATUS_TEXT } from '@/screen/entities/flow/nodes'
import { useProfileGuide } from '@/screen/features/user-auth/profileGuide'
import WelcomeGuideBubble from '@/screen/features/user-auth/WelcomeGuideBubble.vue'
import { phoneServices } from '@/screen/shared/data/mobileNav'
import { readStorage, writeStorage } from '@/screen/shared/theme/appearance'
import { fetchMyApplicationFlows } from '../api'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import GameEmblem from '@/screen/features/game/GameEmblem.vue'
import { SERVICE_ICON_MAP } from '../design/serviceIcons'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxSheet from '../components/VxSheet.vue'
import VxNotifyBell from '../components/VxNotifyBell.vue'
import VxLegacy from '../components/VxLegacy.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const router = useRouter()
const auth = useAuthStore()
const im = useImStore()
const remarks = useRemarkStore()
const openSearch = inject('vx-open-search', () => {})
const openServices = inject('vx-open-services', () => {})
const { active: profileGuide, providerName: guideProvider, dismiss: dismissProfileGuide } = useProfileGuide()

const now = useNow({ interval: 60000 })
const greeting = computed(() => {
  const h = now.value.getHours()
  return (h < 5 || h >= 18) ? '晚上好' : h < 11 ? '早上好' : h < 14 ? '中午好' : '下午好'
})

// ---- 首页 4 个可编辑快捷入口（与旧 HomeServices 共用键 lxq-home-services:v1） ----
const SHORTCUT_KEY = 'lxq-home-services:v1'

const findService = (name) => phoneServices.find((item) => item.name === name)
const DEFAULT_SHORTCUTS = ['PositionList', 'ProgressQuery', 'AiAssistant', 'PortalMusic'].map(findService).filter(Boolean)

function readInitialShortcuts() {
  const raw = readStorage(SHORTCUT_KEY)
  const saved = raw?.split(',').map(findService)
  if (saved?.length === DEFAULT_SHORTCUTS.length && saved.every(Boolean) && new Set(saved).size === saved.length) {
    return saved
  }
  return DEFAULT_SHORTCUTS
}

const shortcuts = shallowRef(readInitialShortcuts())
const draftShortcuts = shallowRef([])
const resetPending = ref(false)
let beforeReset = []
function undoReset() {
  draftShortcuts.value = beforeReset.slice()
  resetPending.value = false
  slotIndex.value = 0
}
const slotIndex = ref(0)
const editorOpen = ref(false)
const moving = ref(-1)
const hover = ref(-1)
let hold, pointer, dropped = false
function startDrag(event, index) {
  if (!event.isPrimary || event.button !== 0) return
  dropped = false
  pointer = event.pointerId
  event.currentTarget.setPointerCapture(pointer)
  hold = setTimeout(() => { moving.value = index }, 300)
}
function dragOver(event) {
  if (pointer !== event.pointerId || moving.value < 0) return
  const slot = document.elementFromPoint(event.clientX, event.clientY)?.closest('[data-slot]')
  hover.value = slot && event.currentTarget.parentElement.contains(slot) ? Number(slot.dataset.slot) : -1
}
function chooseSlot(index) {
  if (!dropped) slotIndex.value = index
  dropped = false
}
function endDrag(event) {
  if (pointer !== event.pointerId) return
  dragOver(event)
  if (moving.value >= 0 && hover.value >= 0 && hover.value !== moving.value) {
    slotIndex.value = moving.value
    replaceSlot(draftShortcuts.value[hover.value])
    slotIndex.value = hover.value
    dropped = true
  }
  cancelDrag()
}
function cancelDrag() {
  clearTimeout(hold)
  pointer = null
  moving.value = hover.value = -1
}
watch(editorOpen, cancelDrag)
onBeforeUnmount(cancelDrag)

function openShortcutEditor() {
  draftShortcuts.value = shortcuts.value.slice()
  slotIndex.value = 0
  resetPending.value = false
  editorOpen.value = true
}

function replaceSlot(item) {
  const next = draftShortcuts.value.slice()
  const from = next.indexOf(item)
  if (from >= 0) next[from] = next[slotIndex.value]
  next[slotIndex.value] = item
  resetPending.value = false
  draftShortcuts.value = next
}

function resetDraftShortcuts() {
  beforeReset = draftShortcuts.value.slice()
  resetPending.value = true
  draftShortcuts.value = DEFAULT_SHORTCUTS.slice()
  slotIndex.value = 0
}

function saveShortcuts() {
  shortcuts.value = draftShortcuts.value.slice()
  writeStorage(SHORTCUT_KEY, shortcuts.value.map((item) => item.name).join(','))
  editorOpen.value = false
  feedback.success('新的排列已保存')
}

// ---- 热帖 / 精选职位 / 待办 ----
const loadingHot = ref(!(hotCache.data && Date.now() - hotCache.ts < CACHE_TTL))
const hotError = ref(false)
const hotPosts = ref(hotCache.data ? [...hotCache.data] : [])

const loadingJobs = ref(!(jobsCache.data && Date.now() - jobsCache.ts < CACHE_TTL))
const jobsError = ref(false)
const jobs = ref(jobsCache.data ? [...jobsCache.data] : [])

const todos = ref([])

function postAuthorName(post) {
  if (!post) return '站友'
  const base = post.nickName || post.userName || post.authorNickName || post.authorName || '站友'
  return post.userId ? remarks.displayNameOf(post.userId, base) : base
}

function postAuthorAvatar(post) {
  return post?.avatar || post?.authorAvatar || ''
}

function firstImage(post, size = 's') {
  const raw = (post?.attachments || []).find((a) => a.kind === 'image' && a.url)?.url || ''
  if (!raw) return ''
  const resolved = resolveMediaUrl(raw)
  return imageVariant(resolved, size) || resolved
}

function stripText(s) {
  return String(s || '').replace(/\s+/g, ' ').trim().slice(0, 68)
}

const heroPost = computed(() => hotPosts.value[0] || null)
const heroCover = computed(() => firstImage(heroPost.value, 'm'))
const morePosts = computed(() => hotPosts.value.slice(1, 7))

async function loadHot(force = false) {
  const fresh = !force && hotCache.data && Date.now() - hotCache.ts < CACHE_TTL
  if (fresh) {
    hotPosts.value = [...hotCache.data]
    hotError.value = false
    loadingHot.value = false
    return
  }
  if (!hotPosts.value.length) loadingHot.value = true
  hotError.value = false
  try {
    const list = await fetchHotForumPosts()
    const next = Array.isArray(list) ? list : []
    hotPosts.value = next
    hotCache = { ts: Date.now(), data: next }
  } catch {
    hotError.value = true
  } finally {
    loadingHot.value = false
  }
}

async function loadJobs(force = false) {
  const fresh = !force && jobsCache.data && Date.now() - jobsCache.ts < CACHE_TTL
  if (fresh) {
    jobs.value = [...jobsCache.data]
    jobsError.value = false
    loadingJobs.value = false
    return
  }
  if (!jobs.value.length) loadingJobs.value = true
  jobsError.value = false
  try {
    const list = await fetchEnabledPositions(3)
    const next = Array.isArray(list) ? list : []
    jobs.value = next
    jobsCache = { ts: Date.now(), data: next }
  } catch {
    jobsError.value = true
  } finally {
    loadingJobs.value = false
  }
}

async function loadTodos(force = false) {
  if (!auth.isLoggedIn) {
    todos.value = []
    return
  }
  const uid = String(auth.userInfo?.userId || auth.token || '')
  if (!force && todosCache.data && todosCache.uid === uid && Date.now() - todosCache.ts < CACHE_TTL) {
    todos.value = [...todosCache.data]
    return
  }
  const items = []
  const [
    mjActive, mjOpen, mjInv,
    ddzActive, ddzOpen, ddzInv,
    goActive, goInv,
    wfActive, wfOpen, wfInv,
    nmsActive, nmsOpen, nmsInv,
    flows, sessions
  ] = await Promise.all([
    fetchMahjongActiveRooms().catch(() => []),
    fetchMahjongOpenRooms().catch(() => []),
    fetchMahjongPendingInvites().catch(() => []),
    fetchDdzActiveRooms().catch(() => []),
    fetchDdzOpenRooms().catch(() => []),
    fetchDdzPendingInvites().catch(() => []),
    fetchActiveGameRooms().catch(() => []),
    fetchPendingInvites().catch(() => []),
    fetchWerewolfActiveRooms().catch(() => []),
    fetchWerewolfOpenRooms().catch(() => []),
    fetchWerewolfPendingInvites().catch(() => []),
    fetchNmsActiveRooms().catch(() => []),
    fetchNmsOpenRooms().catch(() => []),
    fetchNmsPendingInvites().catch(() => []),
    fetchMyApplicationFlows().catch(() => []),
    fetchChatSessions().catch(() => [])
  ])

  const firstActive = [
    ...(mjActive || []).map((r) => ({ ...r, g: 'mahjong', label: '红中麻将' })),
    ...(ddzActive || []).map((r) => ({ ...r, g: 'ddz', label: '斗地主' })),
    ...(goActive || []).map((r) => ({ ...r, g: 'gomoku', label: '五子棋' })),
    ...(wfActive || []).map((r) => ({ ...r, g: 'werewolf', label: '狼人杀' })),
    ...(nmsActive || []).map((r) => ({ ...r, g: 'nms', label: '牛马杀' }))
  ][0]

  const firstOpen = [
    ...(mjOpen || []).map((r) => ({ ...r, g: 'mahjong', label: '红中麻将', maxPlayers: 4, join: joinMahjongRoom })),
    ...(ddzOpen || []).map((r) => ({ ...r, g: 'ddz', label: '斗地主', maxPlayers: r.playerMode || r.maxPlayers || 3, join: joinDdzRoom })),
    ...(wfOpen || []).map((r) => ({ ...r, g: 'werewolf', label: '狼人杀', maxPlayers: r.rule?.playerCount || r.playerCount || r.maxPlayers || 9, join: joinWerewolfRoom })),
    ...(nmsOpen || []).map((r) => ({ ...r, g: 'nms', label: '牛马杀', maxPlayers: r.playerMode || r.maxPlayers || 4, join: joinNmsRoom }))
  ][0]

  if (firstActive) {
    items.push({
      key: `active-${firstActive.g}-${firstActive.roomId}`,
      game: firstActive.g,
      title: `${firstActive.label}，还在等你回来`,
      sub: `房间 ${firstActive.roomNo || firstActive.roomId}`,
      cta: '继续',
      action: () => router.push(`/game/${firstActive.g}/room/${firstActive.roomId}`)
    })
  } else if (firstOpen) {
    const r = firstOpen
    const myUid = String(auth.userInfo?.userId || '')
    const alreadyIn = Boolean(
      r.mySeat >= 0
      || (myUid && r.ownerId != null && String(r.ownerId) === myUid)
      || (myUid && (r.seats || []).some((s) => s && s.userId != null && String(s.userId) === myUid))
    )
    const seated = Array.isArray(r.seats)
      ? r.seats.filter((s) => s && (s.userId || s.nickName || s.bot)).length
      : (r.g === 'werewolf' ? Number(r.seatedCount || 0) : Number(r.seatedCount || r.playerCount || 1))
    const maxP = r.maxPlayers || 4
    const need = Math.max(1, maxP - seated)
    const hostName = remarks.displayNameOf(r.seats?.[0]?.userId ?? r.ownerUserId, r.seats?.[0]?.nickName || r.ownerNickName || r.ownerName || '朋友')
    items.push({
      key: `open-${r.g}-${r.roomId}`,
      game: r.g,
      title: maxP === 4 && need === 1 ? `${r.label}，三缺一` : `${r.label}，${seated} 人在等`,
      sub: alreadyIn ? '你已在该房间内，点此直接回到房间' : `${hostName}开的房间，都在等你`,
      avatars: (r.seats || []).filter((s) => s.userId || s.nickName).map((s) => ({ name: remarks.displayNameOf(s.userId, s.nickName || '玩家'), avatar: s.avatar || '' })),
      cta: alreadyIn ? '进入' : '加入',
      action: async () => {
        if (alreadyIn) {
          router.push(`/game/${r.g}/room/${r.roomId}`)
          return
        }
        try {
          await r.join(r.roomId)
          router.push(`/game/${r.g}/room/${r.roomId}`)
        } catch (err) {
          if (/已在该房间|已在房间/.test(err?.message || '')) {
            router.push(`/game/${r.g}/room/${r.roomId}`)
            return
          }
          feedback.error(err?.message || '进不去这个房间了')
        }
      }
    })
  } else {
    const pendingInv = [
      ...(mjInv || []).map((i) => ({ ...i, g: 'mahjong', label: '红中麻将' })),
      ...(ddzInv || []).map((i) => ({ ...i, g: 'ddz', label: '斗地主' })),
      ...(goInv || []).map((i) => ({ ...i, g: 'gomoku', label: '五子棋' })),
      ...(wfInv || []).map((i) => ({ ...i, g: 'werewolf', label: '狼人杀' })),
      ...(nmsInv || []).map((i) => ({ ...i, g: 'nms', label: '牛马杀' }))
    ][0]
    if (pendingInv) {
      items.push({
        key: `inv-${pendingInv.g}-${pendingInv.inviteId || pendingInv.id}`,
        game: pendingInv.g,
        title: `${pendingInv.inviterNickName || '朋友'}邀你打${pendingInv.label}`,
        sub: '点进去就能入座',
        cta: '去看看',
        action: () => router.push(`/game/${pendingInv.g}`)
      })
    }
  }

  const activeFlow = (Array.isArray(flows) ? flows : []).find((f) => !['FINISHED_PASSED', 'FINISHED_REJECTED', 'COMPLETED', 'REJECTED', 'FAILED'].includes(f.status))
  if (activeFlow) {
    const nodeName = FLOW_NODES.find((n) => n.key === activeFlow.currentNode)?.name
    const statusText = FLOW_STATUS_TEXT[activeFlow.status]
    items.push({
      key: `flow-${activeFlow.flowId}`,
      icon: 'progress',
      cta: activeFlow.currentNode === 'writtenExam' ? '继续答题' : '看进度',
      title: activeFlow.targetPosition || '投递流程有新进展',
      sub: activeFlow.currentNodeName || (nodeName ? `${nodeName} · ${statusText || '等你处理'}` : (statusText || '点击查看当前进度')),
      action: () => router.push(`/flow/${activeFlow.flowId}`)
    })
  }

  const recentAi = (Array.isArray(sessions) ? sessions : []).find((s) => s.id && s.messageCount > 0)
  if (recentAi) {
    items.push({
      key: `ai-${recentAi.id}`,
      icon: 'bot',
      title: recentAi.sessionName || '智能助手有新回复',
      sub: '点进去接着聊',
      action: () => router.push({ path: '/assistant', query: { sessionId: String(recentAi.id) } })
    })
  }

  if (uid !== String(auth.userInfo?.userId || auth.token || '')) return
  const important = items.filter(item => item.key.startsWith('flow-'))
  const other = items.filter(item => !item.key.startsWith('flow-'))
  if (im.unreadTotal) important.push({
    key: 'messages', icon: 'chat', title: '即时协作', sub: im.unreadTotal + ' 条未读消息',
    cta: '去回复', action: () => router.push('/chat')
  })
  items.splice(0, items.length, ...important, ...other)
  todos.value = items
  todosCache = { ts: Date.now(), uid, data: items }
}

function handleResume() {
  invalidateVxNowCache()
  loadHot(true)
  loadJobs(true)
  loadTodos(true)
}

useEventListener(window, ['yunmenhu:resume', 'online'], handleResume)

watch(() => auth.userInfo?.userId, () => {
  todosCache = { ts: 0, uid: '', data: null }
  loadTodos(true)
})

onMounted(() => {
  loadHot()
  loadJobs()
  loadTodos()
})
</script>

<style scoped>
.vx-welcome {
  margin-bottom: 16px;
}

.vx-greeting {
  display: block;
  margin-bottom: 2px;
}

.vx-tab-title {
  margin: 0 0 10px;
}

.vx-inbox-pill {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  min-height: 44px;
  padding: 0 14px;
  border-radius: 22px;
  background: var(--btn);
  color: var(--on);
  font-size: 14px;
  font-weight: 600;
  text-decoration: none;
}

.vx-inbox-dot {
  width: 8px;
  height: 8px;
  border-radius: 50%;
  background: var(--err);
}

.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-top-avatar-btn {
  width: 44px;
  height: 44px;
  border-radius: 50%;
}

.vx-home-services {
  padding: 10px 10px 16px;
  margin-bottom: 18px;
  border-radius: 26px;
}

.vx-hs-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  padding: 0 6px 4px;
}

.vx-hs-head h2 {
  margin: 0;
}

.vx-hs-edit {
  min-height: 44px;
  padding: 0 8px;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  font-size: 13px;
  font-weight: 600;
  color: var(--sub);
}

.vx-hs-grid {
  display: grid;
  grid-template-columns: repeat(5, minmax(0, 1fr));
  gap: 4px;
}

.vx-hs-item {
  min-height: 68px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  color: var(--ink);
  text-decoration: none;
}

.vx-hs-label {
  font-size: 12px;
  line-height: 16px;
  font-weight: 500;
  text-align: center;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 100%;
}

.vx-retry-card {
  padding: 16px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
  margin-bottom: 14px;
}

.vx-hero-post {
  display: block;
  width: 100%;
  text-align: left;
}

.vx-hero-media {
  width: 100%;
  height: 214px;
  border-radius: 28px;
  overflow: hidden;
  background: var(--card);
  box-shadow: var(--vx-sh-raised);
  margin-bottom: 14px;
}

.vx-hero-media img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.vx-hero-fallback {
  width: 100%;
  height: 100%;
  background: linear-gradient(145deg, var(--own), var(--btn));
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-hero-title {
  margin: 0 0 6px;
}

.vx-hero-meta {
  margin: 0;
  color: var(--sub);
}

.vx-now-sec {
  margin-top: 8px;
}

.vx-sec-link {
  display: inline-flex;
  align-items: center;
  gap: 2px;
  min-height: 44px;
  font-size: 14px;
  font-weight: 500;
  color: var(--sub);
  text-decoration: none;
}

.vx-todo-list {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.vx-todo-row {
  display: flex;
  align-items: center;
  gap: 12px;
  min-height: 54px;
  text-align: left;
  cursor: pointer;
}

.vx-todo-copy {
  flex: 1;
  min-width: 0;
}

.vx-todo-copy .vx-row-title,
.vx-todo-copy .vx-caption {
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.vx-avatar-stack {
  display: flex;
  align-items: center;
}

.vx-stack-av {
  margin-left: -6px;
  box-shadow: 0 0 0 2px var(--bg);
}
.vx-stack-av:first-child { margin-left: 0; }

.vx-todo-arrow {
  color: var(--sub);
  flex: none;
}

.vx-job-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-job-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
  padding: 14px 16px;
  text-decoration: none;
  color: var(--ink);
}

.vx-job-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 3px;
}

.vx-job-salary {
  flex: none;
  font-size: 15px;
  font-weight: 700;
  color: var(--on);
  font-variant-numeric: tabular-nums;
}

.vx-talk-list {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-talk-card {
  width: 100%;
  padding: 16px;
  display: flex;
  align-items: center;
  gap: 14px;
  text-align: left;
}

.vx-talk-body {
  flex: 1;
  min-width: 0;
}

.vx-talk-title {
  display: -webkit-box;
  -webkit-line-clamp: 2;
  -webkit-box-orient: vertical;
  overflow: hidden;
  margin-bottom: 4px;
}

.vx-talk-desc {
  margin: 0 0 8px;
  display: -webkit-box;
  -webkit-line-clamp: 1;
  -webkit-box-orient: vertical;
  overflow: hidden;
}

.vx-talk-foot {
  display: flex;
  align-items: center;
  gap: 6px;
}

.vx-talk-thumb {
  flex: none;
  width: 78px;
  height: 78px;
  border-radius: 16px;
  object-fit: cover;
}

/* 常用服务编辑器 */
.vx-ed-slots, .vx-ed-choices {
  padding: 12px 8px;
  background: var(--lg-surface);
  box-shadow: var(--lg-depth);
  border-radius: 24px;
  backdrop-filter: var(--lg-blur);
}
.vx-ed-slots {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
  margin-bottom: 16px;
}

.vx-ed-slot,
.vx-ed-choice {
  min-height: 76px;
  padding: 8px 4px;
  border-radius: 18px;
  background: var(--fill);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 6px;
  color: var(--ink);
  border: 2px solid transparent;
}

.vx-ed-slot.is-active,
.vx-ed-choice.is-picked {
  background: var(--own);
  border-color: var(--seed);
}

.vx-ed-choices {
  display: grid;
  grid-template-columns: repeat(4, minmax(0, 1fr));
  gap: 8px;
  margin-bottom: 18px;
}

.vx-ed-title {
  font-size: 12px;
  font-weight: 600;
  text-align: center;
}

.vx-ed-footer {
  position: sticky;
  bottom: 0;
  z-index: 1;
  background: var(--lg-surface);
  backdrop-filter: var(--lg-blur);
  border-radius: 28px;
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}


.vx-app-brand {height:51px;display:flex;align-items:center;gap:8px;font-size:20px;font-weight:700}
.vx-now-page .vx-welcome {position:relative;display:flex;align-items:flex-start;flex-direction:column;justify-content:center;gap:7px;min-height:177px;margin:0;padding:0 3px;text-align:left}
.cloud-friend {position:absolute;right:-13px;width:45%;aspect-ratio:1;object-fit:cover;object-position:50% 54.5%;mask:url("/img/cloud-cat-mask.svg") center/100% 100% no-repeat;pointer-events:none}
.vx-welcome .vx-greeting {color:var(--sub);font-weight:500}
.vx-now-page .vx-welcome .vx-tab-title {max-width:62%;margin:0;white-space:nowrap;text-overflow:ellipsis;overflow:hidden;font-size:clamp(21px,6.4vw,28px)}
.vx-welcome .vx-inbox-pill {position:static;align-self:flex-start;min-height:39px;margin:3px 0 0;color:var(--ink);background:var(--lg-surface);box-shadow:var(--lg-depth)}
.vx-now-page .vx-pending {padding:0;margin:0;box-shadow:none;background:transparent;backdrop-filter:none}
.vx-pending .vx-sec-head {position:absolute;width:1px;height:1px;overflow:hidden;clip-path:inset(50%)}
.vx-pending .vx-todo-list {gap:0;padding:0 15px}
.vx-pending .vx-todo-row {min-height:80px;background:none;padding:10px 0;border-radius:0;box-shadow:none}
.vx-pending .vx-todo-row+.vx-todo-row {border-top:1px solid var(--line)}
.vx-pending .vx-todo-row .vx-btn-soft {background:var(--ink);color:var(--bg);min-height:38px;white-space:nowrap}
.vx-now-page .vx-hs-head,.vx-now-page .feature-heading {height:54px;display:flex;align-items:center;margin:0}
.vx-hs-head h2 {font-weight:700;font-size:19px}
.vx-now-page .vx-home-services {margin:0;padding:0}
.vx-hs-grid {padding:14px 9px;gap:2px}
.vx-hs-item {gap:7px;min-height:70px}
.vx-hs-label {font-size:clamp(10px,3.1vw,13px);font-weight:600}
.vx-ed-slot {touch-action:none;user-select:none}
.vx-ed-slot.lifted {transform:translateY(-6px) rotate(-6deg);box-shadow:var(--lg-depth)}
.vx-ed-slot.target {outline:2px solid var(--on)}
.vx-now-page .vx-hero-post {isolation:isolate;position:relative;display:flex;flex-direction:column;justify-content:flex-end;align-items:flex-start;text-align:left;min-height:208px;overflow:hidden;padding:17px;margin:0;border-radius:26px;background:var(--solid);color:white}
.vx-hot-section {position:absolute;top:15px;left:15px;background:#16284541;box-shadow:inset 0 0 1px 1px #ffffffaa;backdrop-filter:blur(10px);padding:6px 12px;border-radius:22px;font-size:13px}
.vx-hero-post .vx-hero-media {position:absolute;inset:0;z-index:-2;width:100%;height:100%;margin:0;border-radius:0}
.vx-hero-post::before {position:absolute;content:"";inset:0;z-index:-1;background:linear-gradient(transparent 15%,#09193218 40%,#071931db)}
.vx-hero-post .vx-hero-title {color:white;font-size:22px;margin:43px 0 5px}
.vx-hero-post .vx-hero-meta {color:white;font-size:13px;display:flex;align-items:center;gap:6px;margin:0}
</style>
