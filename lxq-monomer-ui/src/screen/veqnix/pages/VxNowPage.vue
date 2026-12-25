<template>
  <div class="vx-page vx-now-page">
    <VxTopBar mode="tab" :edge-fade="edgeFade">
      <template #actions>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="搜索" @click="openSearch">
          <VxIcon name="search" :size="20" />
        </VxGlass>
        <button type="button" class="vx-top-avatar-btn vx-tap" :aria-label="auth.isLoggedIn ? '我的' : '登录'" @click="router.push(auth.isLoggedIn ? '/me' : '/login')">
          <VxAvatar :src="auth.userInfo?.avatar || ''" :name="auth.displayName || 'V'" :size="44" floating />
        </button>
      </template>
    </VxTopBar>

    <h1 class="vx-title vx-tab-title">此刻</h1>

    <!-- 头条热帖主角卡 -->
    <div v-if="loadingHot" class="vx-now-hero-skel">
      <div class="vx-skel" style="height: 214px; border-radius: 28px;"></div>
      <div class="vx-skel" style="height: 26px; width: 72%; margin-top: 14px;"></div>
      <div class="vx-skel" style="height: 18px; width: 48%; margin-top: 8px;"></div>
    </div>

    <button
      v-else-if="heroPost"
      type="button"
      class="vx-hero-post vx-tap"
      @click="router.push(`/forum/${heroPost.postId}`)"
    >
      <div class="vx-hero-media">
        <img v-if="heroCover" :src="heroCover" alt="" loading="lazy" decoding="async" />
        <div v-else class="vx-hero-fallback">
          <VxGlassIcon name="forum" :size="76" />
        </div>
      </div>
      <h2 class="vx-headline vx-hero-title">{{ heroPost.title }}</h2>
      <p class="vx-callout vx-hero-meta">
        {{ postAuthorName(heroPost) }}发在论坛，{{ heroPost.commentCount || 0 }} 条回复
      </p>
    </button>

    <!-- 等你处理 -->
    <section class="vx-now-sec">
      <div class="vx-sec-head">
        <h2>等你处理</h2>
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
          <VxGlassIcon :name="item.icon" :size="40" />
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
          <VxGlassIcon name="tile" :size="40" />
          <div class="vx-todo-copy">
            <div class="vx-row-title">去游戏厅找一桌</div>
            <div class="vx-caption">红中麻将、斗地主、五子棋、狼人杀、牛马杀</div>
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

    <!-- 大家在聊 -->
    <section v-if="morePosts.length" class="vx-now-sec">
      <div class="vx-sec-head">
        <h2>大家在聊</h2>
        <button type="button" @click="router.push('/forum')">全部 <VxIcon name="chevron-right" :size="16" /></button>
      </div>

      <div class="vx-talk-list">
        <button
          v-for="post in morePosts"
          :key="post.postId"
          type="button"
          class="vx-card vx-talk-card vx-tap vx-cv-item"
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
  </div>
</template>

<script>
const CACHE_TTL = 60_000
let hotCache = { ts: 0, data: null }
let todosCache = { ts: 0, uid: '', data: null }

export function invalidateVxNowCache() {
  hotCache = { ts: 0, data: null }
  todosCache = { ts: 0, uid: '', data: null }
}
</script>

<script setup>
import { computed, inject, onMounted, ref, watch } from 'vue'
import { useEventListener } from '@vueuse/core'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useRemarkStore } from '@/screen/app/store/remark'
import { fetchHotForumPosts } from '@/screen/entities/forum/api'
import { resolveMediaUrl } from '@/screen/entities/forum/media'
import { imageVariant } from '@/utils/imageVariant'
import { fetchActiveGameRooms, fetchPendingInvites } from '@/screen/entities/game/api'
import { fetchMahjongActiveRooms, fetchMahjongOpenRooms, fetchMahjongPendingInvites, joinMahjongRoom } from '@/screen/entities/game/mahjong'
import { fetchDdzActiveRooms, fetchDdzPendingInvites } from '@/screen/entities/game/ddz'
import { fetchWerewolfActiveRooms, fetchWerewolfPendingInvites } from '@/screen/entities/game/werewolf'
import { fetchNmsActiveRooms, fetchNmsPendingInvites } from '@/screen/entities/game/nms'
import { fetchChatSessions } from '@/screen/entities/ai/api'
import { FLOW_NODES, FLOW_STATUS_TEXT } from '@/screen/entities/flow/nodes'
import { fetchMyApplicationFlows } from '../api'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const router = useRouter()
const auth = useAuthStore()
const remarks = useRemarkStore()
const openSearch = inject('vx-open-search', () => {})

const loadingHot = ref(!(hotCache.data && Date.now() - hotCache.ts < CACHE_TTL))
const hotPosts = ref(hotCache.data ? [...hotCache.data] : [])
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
    loadingHot.value = false
    return
  }
  if (!hotPosts.value.length) loadingHot.value = true
  try {
    const list = await fetchHotForumPosts()
    const next = Array.isArray(list) ? list : []
    hotPosts.value = next
    hotCache = { ts: Date.now(), data: next }
  } catch {
    if (!hotPosts.value.length) hotPosts.value = []
  } finally {
    loadingHot.value = false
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
    ddzActive, ddzInv,
    goActive, goInv,
    wfActive, wfInv,
    nmsActive, nmsInv,
    flows, sessions
  ] = await Promise.all([
    fetchMahjongActiveRooms().catch(() => []),
    fetchMahjongOpenRooms().catch(() => []),
    fetchMahjongPendingInvites().catch(() => []),
    fetchDdzActiveRooms().catch(() => []),
    fetchDdzPendingInvites().catch(() => []),
    fetchActiveGameRooms().catch(() => []),
    fetchPendingInvites().catch(() => []),
    fetchWerewolfActiveRooms().catch(() => []),
    fetchWerewolfPendingInvites().catch(() => []),
    fetchNmsActiveRooms().catch(() => []),
    fetchNmsPendingInvites().catch(() => []),
    fetchMyApplicationFlows().catch(() => []),
    fetchChatSessions().catch(() => [])
  ])

  // 1. 牌局邀请 / 进行中 / 三缺一开放房
  const firstActive = [
    ...(mjActive || []).map((r) => ({ ...r, g: 'mahjong', label: '红中麻将', icon: 'tile' })),
    ...(ddzActive || []).map((r) => ({ ...r, g: 'ddz', label: '斗地主', icon: 'cards' })),
    ...(goActive || []).map((r) => ({ ...r, g: 'gomoku', label: '五子棋', icon: 'gomoku' })),
    ...(wfActive || []).map((r) => ({ ...r, g: 'werewolf', label: '狼人杀', icon: 'wolf' })),
    ...(nmsActive || []).map((r) => ({ ...r, g: 'nms', label: '牛马杀', icon: 'ox' }))
  ][0]

  if (firstActive) {
    items.push({
      key: `active-${firstActive.g}-${firstActive.roomId}`,
      icon: firstActive.icon,
      title: `${firstActive.label}，还在等你回来`,
      sub: `房间 ${firstActive.roomNo || firstActive.roomId}`,
      cta: '继续',
      action: () => router.push(`/game/${firstActive.g}/room/${firstActive.roomId}`)
    })
  } else if (mjOpen?.length) {
    const r = mjOpen[0]
    const seated = Array.isArray(r.seats) ? r.seats.filter((s) => s && (s.userId || s.nickName)).length : (r.seatedCount || r.playerCount || 1)
    const maxP = r.maxPlayers || 4
    const need = Math.max(1, maxP - seated)
    const hostName = r.seats?.[0]?.nickName || r.ownerNickName || '朋友'
    items.push({
      key: `open-mj-${r.roomId}`,
      icon: 'tile',
      title: need === 1 ? '红中麻将，三缺一' : `红中麻将，${seated} 人在等`,
      sub: `${hostName}开的房间，都在等你`,
      avatars: (r.seats || []).filter((s) => s.userId || s.nickName).map((s) => ({ name: s.nickName || '牌友', avatar: s.avatar || '' })),
      cta: '加入',
      action: async () => {
        try {
          await joinMahjongRoom(r.roomId)
          router.push(`/game/mahjong/room/${r.roomId}`)
        } catch (err) {
          feedback.error(err?.message || '进不去这个房间了')
        }
      }
    })
  } else {
    const pendingInv = [
      ...(mjInv || []).map((i) => ({ ...i, g: 'mahjong', label: '红中麻将', icon: 'tile' })),
      ...(ddzInv || []).map((i) => ({ ...i, g: 'ddz', label: '斗地主', icon: 'cards' })),
      ...(goInv || []).map((i) => ({ ...i, g: 'gomoku', label: '五子棋', icon: 'gomoku' })),
      ...(wfInv || []).map((i) => ({ ...i, g: 'werewolf', label: '狼人杀', icon: 'wolf' })),
      ...(nmsInv || []).map((i) => ({ ...i, g: 'nms', label: '牛马杀', icon: 'ox' }))
    ][0]
    if (pendingInv) {
      items.push({
        key: `inv-${pendingInv.g}-${pendingInv.inviteId || pendingInv.id}`,
        icon: pendingInv.icon,
        title: `${pendingInv.inviterNickName || '朋友'}邀你打${pendingInv.label}`,
        sub: '点进去就能入座',
        cta: '去看看',
        action: () => router.push(`/game/${pendingInv.g}`)
      })
    }
  }

  // 2. 进行中的求职流程（待核对 / 待笔试）
  const activeFlow = (Array.isArray(flows) ? flows : []).find((f) => !['FINISHED_PASSED', 'FINISHED_REJECTED', 'COMPLETED', 'REJECTED', 'FAILED'].includes(f.status))
  if (activeFlow) {
    const nodeName = FLOW_NODES.find((n) => n.key === activeFlow.currentNode)?.name
    const statusText = FLOW_STATUS_TEXT[activeFlow.status]
    items.push({
      key: `flow-${activeFlow.flowId}`,
      icon: 'progress',
      title: activeFlow.targetPosition || '投递流程有新进展',
      sub: activeFlow.currentNodeName || (nodeName ? `${nodeName} · ${statusText || '等你处理'}` : (statusText || '点击查看当前进度')),
      action: () => router.push(`/flow/${activeFlow.flowId}`)
    })
  }

  // 3. 智能助手最近会话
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

  todos.value = items
  todosCache = { ts: Date.now(), uid, data: items }
}

function handleResume() {
  invalidateVxNowCache()
  loadHot(true)
  loadTodos(true)
}

useEventListener(window, ['yunmenhu:resume', 'online'], handleResume)

watch(() => auth.userInfo?.userId, () => {
  todosCache = { ts: 0, uid: '', data: null }
  loadTodos(true)
})

onMounted(() => {
  loadHot()
  loadTodos()
})
</script>

<style scoped>
.vx-tab-title {
  margin: 0 0 18px;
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
</style>
