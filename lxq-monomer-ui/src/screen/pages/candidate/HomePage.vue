<template>
  <AndroidHome v-if="inApp && isPhone" :positions="positions" :loading="positionLoading" :error="positionError"
               :session="recentSession" @retry="loadPositions" />
  <!-- 水墨与科技网页保留各自的首屏动效，App 继续沿用原来的路由分配。 -->
  <YunduDashboard v-else-if="yundu" :session="recentSession" />
  <PortalDashboard v-else-if="theme.isCloud || theme.isPorcelain || (inApp && theme.isInk)" :positions="positions" :loading="positionLoading" :error="positionError"
                   :session="recentSession" @retry="loadPositions" />
  <div v-else class="home-editorial" :class="{ 'has-window-backdrop': windowEnabled }">
    <WindowBackdrop v-if="showWindow" :in-view="heroInView" />
    <section ref="hero" class="home-editorial__hero" :class="{ 'is-offscreen': !heroVisible }"
             data-window-blank aria-labelledby="home-title">
      <div class="home-editorial__landscape" aria-hidden="true"></div>
      <div class="home-editorial__grid" aria-hidden="true"></div>
      <SeasonDecorate v-if="showDecoration" />
      <div class="home-editorial__hero-inner">
        <div v-home-arrival="introArrival[0]" class="home-editorial__visual">
          <div class="home-editorial__orbit" aria-hidden="true"></div>
          <component :is="canReplayArtwork ? 'button' : 'div'" class="home-editorial__portrait-frame"
                     :type="canReplayArtwork ? 'button' : undefined" :aria-label="canReplayArtwork ? artworkReplayLabel : undefined"
                     :title="canReplayArtwork ? artworkReplayLabel : undefined"
                     data-no-scene-pulse @click="replayArtwork">
            <img class="home-editorial__portrait" src="/img/hero-mascot-640.webp?v=cat1" alt="" width="640" height="640"
                 fetchpriority="high" />
            <span v-if="canReplayArtwork" class="home-editorial__art-replay" aria-hidden="true">
              <AppIcon name="sparkles" :size="17" />
            </span>
            <span v-if="artworkEffect" :key="artworkReplay" class="home-editorial__art-effect" aria-hidden="true"
                  data-effect-origin="manual" @animationend.self="artworkEffect = false">
              <i></i><i></i><i></i>
            </span>
          </component>
          <span class="home-editorial__visual-label">云门户 · 个人站点</span>
        </div>
        <div class="home-editorial__intro">
          <h1 id="home-title">
            <span v-home-arrival="introArrival[0]" class="home-editorial__greeting">{{ isPhone ? (auth.isLoggedIn ? '欢迎回来' : '你好，欢迎来到') : '你好，这里是' }}</span>
            <span v-home-arrival="introArrival[1]">
              <span class="home-editorial__name">{{ isPhone && auth.displayName ? auth.displayName : '云门户' }}</span><span v-if="!isPhone" class="home-editorial__period">。</span>
            </span>
          </h1>
          <p v-home-arrival="introArrival[1]" v-if="!isPhone" class="home-editorial__lead">在这里发现新的机会，参与讨论，继续手边的协作。</p>
          <nav v-if="!isPhone" v-home-arrival="introArrival[2]" class="home-editorial__links" aria-label="公共服务"
               v-sliding-highlight="{ items: 'a' }">
            <router-link v-for="service in publicServices" :key="service.route" :to="{ name: service.route }">
              <AppIcon :name="service.icon" :size="16" />
              {{ service.title }}
            </router-link>
            <router-link v-if="!inApp" to="/download"><AppIcon name="download" :size="16" />下载应用</router-link>
          </nav>
          <SignatureWrite v-if="!isPhone" :key="theme.theme + theme.ambientPaused" :replayable="!theme.ambientPaused" :repeat="false" initially-written />
        </div>
        <nav v-if="isPhone" v-home-arrival="introArrival[2]" class="home-editorial__links phone-services" aria-label="常用服务">
          <router-link v-for="item in phoneServices" :key="item.name" :to="item.path">
            <AppIcon :name="item.icon" :size="22" />{{ item.title }}
          </router-link>
          <router-link v-if="!inApp" to="/download"><AppIcon name="download" :size="22" />下载应用</router-link>
          <router-link v-else to="/me?tab=security"><AppIcon name="user" :size="22" />账户安全</router-link>
          <button type="button" @click="more.emit($event.currentTarget)">
            <AppIcon name="grid" :size="22" />更多服务
          </button>
        </nav>
      </div>
    </section>

    <div v-if="isPhone" class="home-editorial__container home-brief">
      <h2>今日简报</h2>
      <router-link to="/chat">{{ auth.isLoggedIn ? im.unreadTotal + ' 条未读' : '登录查看消息' }}</router-link>
      <router-link to="/jobs">{{ positionError ? '查看机会' : positionLoading ? '加载中…' : positions.length + ' 个精选职位' }}</router-link>
    </div>
    <div v-else v-home-arrival="sectionArrival[0]" class="home-editorial__rail">
      <div class="home-editorial__container home-editorial__rail-inner">
        <router-link :to="{ name: 'PositionList' }">
          <span class="home-editorial__bullet" aria-hidden="true"></span>
          最新机会
          <span v-if="positions[0]?.name" class="home-editorial__latest">{{ positions[0].name }}</span>
          <AppIcon name="arrow-right" :size="14" />
        </router-link>
        <router-link :to="{ hash: '#services' }">浏览服务 <AppIcon name="chevron-down" :size="15" /></router-link>
      </div>
    </div>

    <div class="home-editorial__container home-editorial__body">
      <section v-home-arrival="sectionArrival[1]" class="home-editorial__section" aria-labelledby="home-jobs">
        <header class="home-editorial__section-head">
          <h2 id="home-jobs">{{ isPhone ? '机会精选' : '近期开放职位' }}</h2>
          <router-link to="/jobs">全部职位 <AppIcon name="arrow-right" :size="15" /></router-link>
        </header>
        <div v-if="positionLoading" class="home-editorial__jobs" aria-busy="true" aria-label="职位加载中">
          <SkeletonBlock v-for="n in 3" :key="n" height="140px" />
        </div>
        <div v-else-if="positions.length" class="home-editorial__jobs">
          <PositionCard v-for="item in positions" :key="item.id" :position="item" />
        </div>
        <EmptyState v-else-if="positionError" title="近期职位暂时无法加载" :description="positionError">
          <template #action><AppButton type="plain" @click="loadPositions">重新加载</AppButton></template>
        </EmptyState>
        <EmptyState v-else title="暂无开放职位" />
      </section>

      <section v-if="showContinue" v-home-arrival="sectionArrival[2]" class="home-editorial__section" aria-labelledby="home-continue">
        <h2 id="home-continue">继续处理</h2>
        <div class="home-editorial__rows" v-sliding-highlight="{ items: 'a' }">
          <router-link v-if="im.unreadTotal > 0" to="/chat">
            <AppIcon name="message" :size="18" />
            <span><strong>即时协作</strong><small>{{ im.unreadTotal }} 条未读</small></span>
            <AppIcon name="arrow-right" :size="15" />
          </router-link>
          <router-link v-if="recentSession" :to="{ name: 'AiAssistant', query: { sessionId: String(recentSession.id) } }">
            <AppIcon name="sparkles" :size="18" />
            <span><strong>智能问数</strong><small>{{ recentSession.sessionName || '未命名会话' }}</small></span>
            <AppIcon name="arrow-right" :size="15" />
          </router-link>
        </div>
        <p v-if="sessionsLoading" class="home-editorial__notice" role="status">正在读取最近会话…</p>
        <p v-if="sessionsFailed" class="home-editorial__notice" role="status">
          最近会话暂不可用
          <button type="button" @click="loadRecentSession">重试</button>
        </p>
        <p v-if="im.unreadError && !im.unreadLoading" class="home-editorial__notice" role="status">
          未读状态暂不可用
          <button type="button" @click="im.loadUnread().catch(() => {})">重试</button>
        </p>
      </section>

      <section id="services" v-home-arrival="sectionArrival[0]" class="home-editorial__section" aria-labelledby="home-services">
        <h2 id="home-services">服务目录</h2>
        <nav class="home-editorial__rows" aria-label="服务目录" v-sliding-highlight="{ items: 'a' }">
          <router-link v-for="service in services" :key="service.route" :to="{ name: service.route }">
            <AppIcon :name="service.icon" :size="18" />
            <span><strong>{{ service.title }}</strong><small>{{ service.description }}</small></span>
            <AppIcon name="arrow-right" :size="15" />
          </router-link>
        </nav>
      </section>
    </div>
  </div>
</template>

<script setup>
import { computed, defineAsyncComponent, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import AndroidHome from './AndroidHome.vue'
import { inApp } from '@/screen/shared/native'
import { phoneServices } from '@/screen/shared/data/mobileNav'
import { useEventBus, useDocumentVisibility, useIntersectionObserver, useMediaQuery, usePreferredReducedMotion } from '@vueuse/core'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useThemeStore } from '@/screen/app/store/theme'
import { fetchChatSessions } from '@/screen/entities/ai/api'
import { fetchEnabledPositions } from '@/screen/entities/position/api'
import { vHomeArrival } from '@/screen/features/content-motion/arrival'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import PortalDashboard from './PortalDashboard.vue'
import PositionCard from '@/screen/widgets/PositionCard.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import EmptyState from '@/screen/shared/ui/EmptyState.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'
import SignatureWrite from '@/screen/widgets/SignatureWrite.vue'

import { useYundu } from '@/screen/shared/theme/yundu'

const yundu = useYundu()
const YunduDashboard = defineAsyncComponent(() => import('./YunduDashboard.vue'))
const WindowBackdrop = defineAsyncComponent(() => import('@/screen/widgets/WindowBackdrop.vue'))
const SeasonDecorate = defineAsyncComponent(() => import('@/screen/widgets/SeasonDecorate.vue'))

const more = useEventBus('portal:more')
const publicServices = [
  { route: 'PositionList', title: '机会刊', icon: 'briefcase' },
  { route: 'PortalForum', title: '门户论坛', icon: 'message' },
  { route: 'ProgressQuery', title: '流程查询', icon: 'file' },
]

const services = [
  { route: 'AiAssistant', title: '智能问数', icon: 'sparkles', description: '查业务数据，继续提问' },
  { route: 'PortalChat', title: '即时协作', icon: 'message', description: '查看私聊与群聊消息' },
  { route: 'PortalMusic', title: '云音乐', icon: 'music', description: '浏览歌单与播放队列' },
  { route: 'PortalGame', title: '游戏中心', icon: 'gamepad', description: '五子棋、斗地主、牛马杀' },
  { route: 'Subscribe', title: '生活早报', icon: 'mail', description: '设置城市与收信时间' },
]

const auth = useAuthStore()
const im = useImStore()
const theme = useThemeStore()
const isPhone = useMediaQuery('(max-width: 767px)')
const windowEnabled = computed(() => !yundu.value && !(inApp && isPhone.value) && theme.theme === 'ink' && !theme.ambientPaused)
const decorReady = ref(false)
const showWindow = computed(() => windowEnabled.value && decorReady.value)
const showDecoration = computed(() => showWindow.value && (
  theme.decoration === 'on' || (theme.decoration === 'auto' && !isPhone.value)
))
const introArrival = computed(() => [0, 1, 2].map(order => ({ order, intro: true, paused: theme.ambientPaused })))
const sectionArrival = computed(() => [0, 1, 2].map(order => ({ order, paused: theme.ambientPaused })))
const motionPreference = usePreferredReducedMotion()
const canReplayArtwork = computed(() => motionPreference.value !== 'reduce' && !theme.ambientPaused)
const artworkReplayLabel = computed(() => theme.isPorcelain ? '点亮头像星光' : theme.isTech ? '重播头像扫描' : '重播画轴墨韵')
const artworkReplay = ref(0)
const artworkEffect = ref(false)
const hero = ref(null)
const heroInView = ref(true)
const documentVisibility = useDocumentVisibility()
const heroVisible = computed(() => heroInView.value && documentVisibility.value === 'visible' && !theme.ambientPaused)

useIntersectionObserver(hero, ([entry]) => { heroInView.value = entry.intersectionRatio >= .25 }, { threshold: .25 })

let decorFrame
function cancelDecorLoad() {
  if (decorFrame !== undefined) window.cancelAnimationFrame(decorFrame)
  decorFrame = undefined
}

function loadDecorAfterPaint() {
  cancelDecorLoad()
  if (decorReady.value || !windowEnabled.value || !heroVisible.value) return
  // Leave the first paint to the static hero before requesting the optional modules.
  let frames = 0
  function afterFrame() {
    if (++frames < 3) {
      decorFrame = window.requestAnimationFrame(afterFrame)
      return
    }
    decorFrame = undefined
    decorReady.value = true
  }
  decorFrame = window.requestAnimationFrame(afterFrame)
}

watch([heroVisible, windowEnabled], loadDecorAfterPaint)
onMounted(loadDecorAfterPaint)
onBeforeUnmount(cancelDecorLoad)

function replayArtwork() {
  if (!canReplayArtwork.value) return
  artworkReplay.value += 1
  artworkEffect.value = true
}

watch([canReplayArtwork, heroVisible, () => theme.theme], () => { artworkEffect.value = false })

const positions = ref([])
const positionError = ref('')
const positionLoading = ref(true)
const recentSession = ref(null)
const sessionsLoading = ref(false)
const sessionsFailed = ref(false)
let sessionRequest = 0

const showContinue = computed(() => auth.isLoggedIn && (
  im.unreadTotal > 0 || im.unreadError || recentSession.value || sessionsLoading.value || sessionsFailed.value
))

async function loadRecentSession() {
  const request = ++sessionRequest
  const token = auth.token
  recentSession.value = null
  sessionsFailed.value = false
  sessionsLoading.value = Boolean(token)
  if (!token) return
  try {
    const sessions = await fetchChatSessions()
    if (request !== sessionRequest || auth.token !== token) return
    if (!Array.isArray(sessions)) {
      sessionsFailed.value = true
      return
    }
    recentSession.value = sessions.find((session) => session.id && session.messageCount > 0) || null
  } catch {
    if (request === sessionRequest && auth.token === token) sessionsFailed.value = true
  } finally {
    if (request === sessionRequest) sessionsLoading.value = false
  }
}

async function loadPositions() {
  positionLoading.value = true
  positionError.value = ''
  try {
    const list = await fetchEnabledPositions(3)
    positions.value = (list || []).slice(0, 3)
  } catch {
    positions.value = []
    positionError.value = navigator.onLine ? '请稍后重试。' : '当前离线。联网后可重新加载。'
  } finally {
    positionLoading.value = false
  }
}

watch(() => auth.token, loadRecentSession, { immediate: true })
watch(yundu, active => { if (!active) loadPositions() }, { immediate: true })
onBeforeUnmount(() => { sessionRequest += 1 })
</script>

<style scoped>
.home-editorial {
  --home-gutter: clamp(20px, 5vw, 56px);
  isolation: isolate;
}

.home-editorial.has-window-backdrop:not(:has(> [data-window-backdrop-mode='fallback'])) {
  --home-landscape-opacity: .4;
}

.home-editorial__container {
  width: min(calc(100% - 2 * var(--home-gutter)), 1120px);
  margin-inline: auto;
}

.home-editorial__hero {
  position: relative;
  isolation: isolate;
  display: grid;
  min-height: clamp(510px, calc(100svh - 154px), 750px);
  align-items: center;
  overflow: clip;
  padding: 74px var(--home-gutter);
}

.home-editorial__hero-inner {
  position: relative;
  z-index: 1;
  display: grid;
  width: min(100%, 940px);
  grid-template-columns: 212px minmax(0, 1fr);
  align-items: center;
  gap: clamp(36px, 5.6vw, 78px);
  margin-inline: auto;
}

.home-editorial__portrait {
  display: block;
  width: 100%;
  height: auto;
  aspect-ratio: 1;
  border: 1px solid var(--portal-border);
  border-radius: 14px;
  background: var(--portal-soft);
  object-fit: cover;
  object-position: center;
}

.home-editorial__visual {
  position: relative;
  min-width: 0;
  isolation: isolate;
}

.home-editorial__portrait-frame { position: relative; display: block; width: 100%; }

button.home-editorial__portrait-frame {
  color: inherit;
  text-align: start;
  padding: 0;
}

.home-editorial__art-replay {
  position: absolute;
  z-index: 2;
  top: 8px;
  right: 8px;
  display: grid;
  width: 31px;
  height: 31px;
  place-items: center;
  color: var(--portal-accent);
  background: var(--portal-surface);
  border: 1px solid var(--portal-border);
  border-radius: 7px;
  pointer-events: none;
}

.home-editorial__art-effect {
  position: absolute;
  z-index: 1;
  inset: 0;
  overflow: hidden;
  border-radius: inherit;
  pointer-events: none;
}

.home-editorial__art-effect i {
  position: absolute;
  inset: 12% 14%;
  border: 1.5px solid color-mix(in srgb, var(--portal-accent) 68%, transparent);
  border-radius: 42% 57% 44% 55%;
  transform: rotate(-13deg);
}

.home-editorial__art-effect i:nth-child(2) { inset: 22% 4%; transform: rotate(19deg); }
.home-editorial__art-effect i:nth-child(3) { inset: 5% 23%; transform: rotate(8deg); }

.home-editorial__art-effect::before {
  position: absolute;
  inset: -2%;
  background:
    radial-gradient(ellipse at 35% 70%, rgb(130 52 31 / 18%), transparent 53%),
    radial-gradient(ellipse at 65% 30%, rgb(232 209 159 / 61%), transparent 47%);
  mix-blend-mode: multiply;
  opacity: 0;
  pointer-events: none;
  content: '';
}

html[data-portal-theme='tech'] .home-editorial__art-effect i {
  inset: 0;
  border: 0;
  border-radius: 3px;
  background: linear-gradient(transparent 45%, rgb(87 231 218 / 52%) 49%, var(--portal-accent) 50%, transparent 51%);
  transform: none;
}

html[data-portal-theme='tech'] .home-editorial__art-effect::before {
  background:
    radial-gradient(ellipse at 55% 46%, rgb(86 241 220 / 23%), transparent 61%),
    repeating-linear-gradient(transparent 0 5px, rgb(91 244 223 / 27%) 5px 6px, transparent 6px 9px);
  mix-blend-mode: screen;
}
.home-editorial__visual-label, .home-editorial__orbit, .home-editorial__grid,
.home-editorial__landscape { display: none; }

.home-editorial__intro > :deep(.signature) {
  margin-top: 16px;
  margin-left: auto;
}

.home-editorial__intro h1 {
  color: var(--portal-text);
  font: 600 clamp(38px, 4.65vw, 67px)/1.23 var(--portal-serif);
  letter-spacing: -.035em;
  text-wrap: balance;
}

.home-editorial__intro h1 span { display: inline-block; }

.home-editorial__intro .home-editorial__name {
  color: var(--portal-accent);
  text-decoration: underline wavy color-mix(in srgb, var(--portal-accent) 38%, transparent);
  text-decoration-thickness: .063em;
  text-underline-offset: .17em;
  white-space: nowrap;
}

.home-editorial__lead {
  max-width: 37ch;
  margin-top: clamp(22px, 3vw, 35px);
  padding-left: 17px;
  border-left: 1px solid var(--portal-border);
  color: var(--portal-muted);
  font: 400 clamp(17px, 2vw, 22px)/1.8 var(--portal-serif);
}

.home-editorial__links {
  --sliding-highlight-background: var(--portal-accent-soft);
  --sliding-highlight-radius: 5px;
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 23px;
}

.home-editorial__links a {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 7px;
  min-height: 44px;
  padding: 6px 13px;
  color: var(--portal-text);
  background: color-mix(in srgb, var(--portal-surface) 40%, transparent);
  border: 1px solid transparent;
  border-radius: 999px;
  font-size: 13px;
  white-space: nowrap;
}

.home-editorial__links a:hover {
  border-color: var(--portal-border);
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__hero-inner {
  width: min(100%, 1060px);
  grid-template-columns: minmax(0, 1fr) clamp(196px, 20vw, 265px);
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__intro {
  grid-column: 1;
  grid-row: 1;
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__landscape {
  position: absolute;
  z-index: -1;
  inset: 0 0 0 auto;
  display: block;
  width: min(83%, 1280px);
  background: url('/images/lxq-ink-landscape.webp') right 69% / cover no-repeat;
  mix-blend-mode: multiply;
  mask-image: linear-gradient(to right, transparent 0, #000 32%),
    linear-gradient(to bottom, transparent, #000 20%, #000 90%, transparent);
  mask-composite: intersect;
  opacity: var(--home-landscape-opacity, .83);
  pointer-events: none;
}

html:is([data-resolved-appearance='dark'], .dark:not([data-resolved-appearance])):not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__landscape {
  background-color: #4e3c28;
  background-blend-mode: multiply;
  mix-blend-mode: screen;
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__greeting {
  display: block;
  margin-bottom: 3px;
  color: var(--portal-muted);
  font: 500 clamp(15px, 2vw, 22px)/1.5 var(--portal-serif);
  letter-spacing: .12em;
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__intro .home-editorial__name {
  color: var(--portal-text);
  font: 400 clamp(78px, 8.4vw, 128px)/1.05 var(--portal-brush);
  letter-spacing: -.035em;
  text-decoration: none;
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__period { display: none; }

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__lead { border-left-color: var(--portal-accent); }

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__intro > :deep(.signature) { margin-left: 0; }

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__links a {
  color: var(--portal-text);
  border-color: var(--portal-border);
  border-radius: 5px;
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__links a :deep(svg) { color: var(--portal-accent); }
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__links a:is(:hover, :focus-visible) {
  border-color: var(--portal-accent);
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__portrait-frame {
  padding: 14% 10% 18%;
  background: var(--portal-paper-texture), #eee3ca;
  border: 1px solid #d1bea0;
  box-shadow: 0 18px 36px rgb(61 47 29 / 16%);
  transform: rotate(2deg);
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__portrait-frame::before,
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__portrait-frame::after {
  position: absolute;
  inset: -3px -7px auto;
  height: 6px;
  border-radius: 2px;
  background: linear-gradient(180deg, #736145, #483b2b);
  content: '';
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__portrait-frame::after { inset: auto -7px -3px; }

html:is([data-resolved-appearance='dark'], .dark:not([data-resolved-appearance])):not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__portrait-frame {
  background-color: #3a2d21;
  border-color: var(--portal-border);
  box-shadow: var(--portal-shadow);
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__portrait {
  border-radius: 0;
  border-color: #9e88766b;
}

html[data-portal-theme='tech'] .home-editorial__hero {
  background: radial-gradient(ellipse at 25% 43%, rgb(23 103 119 / 26%), transparent 55%);
}

html[data-portal-theme='tech'] .home-editorial__grid {
  position: absolute;
  z-index: -1;
  inset: 0;
  display: block;
  overflow: hidden;
  pointer-events: none;
  background-image: radial-gradient(circle at 1px 1px, rgb(127 224 233 / 30%) 1px, transparent 1.5px),
                    linear-gradient(90deg, rgb(110 214 224 / 10%) 1px, transparent 1px),
                    linear-gradient(rgb(110 214 224 / 10%) 1px, transparent 1px);
  background-size: 40px 40px;
  mask-image: radial-gradient(ellipse at 49% 56%, #000 38%, transparent 83%);
}

html[data-portal-theme='tech'] .home-editorial__orbit {
  position: absolute;
  z-index: -1;
  inset: -17%;
  display: block;
  border: 1px dashed rgb(100 232 218 / 36%);
  border-radius: 50%;
  opacity: .8;
}

.home-editorial__orbit::after {
  position: absolute;
  top: 12%;
  right: 12%;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--portal-accent);
  box-shadow: 0 0 14px var(--portal-accent);
  content: '';
}

html[data-portal-theme='tech'] .home-editorial__portrait-frame { padding: 6px; }

html[data-portal-theme='tech'] .home-editorial__portrait-frame::after {
  position: absolute;
  inset: 0;
  background:
    linear-gradient(var(--portal-accent), var(--portal-accent)) left top / 23px 1px,
    linear-gradient(var(--portal-accent), var(--portal-accent)) left top / 1px 23px,
    linear-gradient(var(--portal-accent), var(--portal-accent)) right bottom / 23px 1px,
    linear-gradient(var(--portal-accent), var(--portal-accent)) right bottom / 1px 23px;
  background-repeat: no-repeat;
  content: '';
  pointer-events: none;
}

html[data-portal-theme='tech'] .home-editorial__portrait {
  border-radius: 5px;
  box-shadow: 0 0 38px rgb(77 229 215 / 17%);
}

html[data-portal-theme='tech'] .home-editorial__visual-label {
  display: block;
  margin-top: 12px;
  color: var(--portal-accent);
  font: 560 9px/1.3 var(--portal-instrument);
  letter-spacing: .16em;
  text-align: center;
}

html[data-portal-theme='tech'] .home-editorial__intro h1 {
  font-family: var(--portal-sans);
  font-weight: 750;
}

html[data-portal-theme='tech'] .home-editorial__intro .home-editorial__name {
  text-decoration-style: solid;
  text-decoration-thickness: 1px;
  text-shadow: 0 0 24px rgb(100 232 218 / 22%);
}

html[data-portal-theme='tech'] .home-editorial__links { --sliding-highlight-radius: 7px; }
html[data-portal-theme='tech'] .home-editorial__links a {
  border-color: var(--portal-border);
  border-radius: 7px;
}

html[data-portal-theme='tech'] .home-editorial__links a:hover {
  color: var(--portal-accent);
  border-color: var(--portal-accent);
}

.home-editorial__rail {
  border-block: 1px solid var(--portal-hairline);
}

.home-editorial__rail-inner {
  display: flex;
  justify-content: space-between;
  align-items: center;
  gap: 14px;
}

.home-editorial__rail a,
.home-editorial__section-head a {
  display: inline-flex;
  min-width: 0;
  min-height: 48px;
  align-items: center;
  gap: 8px;
  color: var(--portal-muted);
  font-size: 13px;
  white-space: nowrap;
}

.home-editorial__rail a:hover,
.home-editorial__section-head a:hover {
  color: var(--portal-accent);
}

.home-editorial__latest {
  overflow: hidden;
  color: var(--portal-text);
  text-overflow: ellipsis;
}

.home-editorial__bullet {
  flex-shrink: 0;
  width: 6px;
  height: 6px;
  border-radius: 50%;
  background: var(--portal-accent);
}

.home-editorial__body {
  display: grid;
  gap: clamp(36px, 7vw, 76px);
  padding: clamp(40px, 7vw, 78px) 0;
}

.home-editorial__section {
  min-width: 0;
  scroll-margin-top: calc(var(--screen-nav-height) + 18px);
}

.home-editorial__section h2 {
  margin-bottom: 12px;
  color: var(--portal-text);
  font: 600 clamp(24px, 3vw, 34px)/1.3 var(--portal-serif);
}

.home-editorial__section-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
}

.home-editorial__rows {
  --sliding-highlight-background: var(--portal-soft);
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  column-gap: 32px;
}

.home-editorial__rows > a {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 13px;
  min-height: 72px;
  padding: 10px 3px;
  color: var(--portal-accent);
  border-top: 1px solid var(--portal-hairline);
}

.home-editorial__rows strong, .home-editorial__rows small { display: block; overflow-wrap: anywhere; }
.home-editorial__rows strong { color: var(--portal-text); font-size: 15px; }
.home-editorial__rows small { margin-top: 3px; color: var(--portal-muted); font-size: 13px; line-height: 1.5; }
.home-editorial__rows > a > :last-child { color: var(--portal-muted); }

.home-editorial__notice {
  color: var(--portal-muted);
  font-size: 13px;
}

.home-editorial__notice button {
  padding: 8px;
  color: var(--portal-accent);
  text-decoration: underline;
  text-underline-offset: 3px;
}

.home-editorial__jobs {
  display: grid;
  grid-template-columns: repeat(3, minmax(0, 1fr));
  gap: var(--porcelain-card-gap, 12px);
}

@media (max-width: 980px) {
  .home-editorial__hero-inner { grid-template-columns: minmax(140px, 23%) minmax(0, 1fr); }
}

@media (max-width: 767px) {
  .home-editorial.has-window-backdrop:not(:has(> [data-window-backdrop-mode='fallback'])) {
    --home-landscape-opacity: .3;
  }

  .home-editorial__hero {
    min-height: unset;
    padding-block: clamp(42px, 8vh, 80px) 42px;
  }
  .home-editorial__hero-inner { grid-template-columns: 1fr; gap: 26px; }
  .home-editorial__visual { width: min(47vw, 177px); margin-inline: auto; }
  .home-editorial__intro h1 { font-size: clamp(27px, 8.2vw, 52px); }
  .home-editorial__lead { margin-top: 20px; padding-left: 13px; }
  .home-editorial__links { margin-top: 19px; }
  .home-editorial__rows, .home-editorial__jobs { grid-template-columns: 1fr; }
  .home-editorial__intro > :deep(.signature) { margin-top: 8px; }
  html[data-portal-theme='tech'] .home-editorial__orbit { inset: -10%; }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__hero-inner { grid-template-columns: 1fr; gap: 25px; }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__intro { grid-row: 2; }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__visual { width: min(38vw, 166px); }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__landscape {
    inset: 0 0 auto;
    width: 100%;
    height: 61%;
    background-position: right bottom;
    mask-image: linear-gradient(to bottom, transparent, #000 25%, #000 55%, transparent);
    opacity: var(--home-landscape-opacity, .67);
  }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .home-editorial__intro .home-editorial__name {
    font-size: clamp(63px, 16vw, 94px);
  }
}

@media (max-width: 374px) {
  .home-editorial { --home-gutter: 16px; }
  .home-editorial__links a { padding-inline: 9px; }
}

@media (prefers-reduced-motion: no-preference) {
  .home-editorial__art-effect { animation: home-replay-field 1480ms ease-out both; }
  .home-editorial__art-effect i { animation: home-ink-spread 1120ms var(--portal-motion-ease) both; }
  .home-editorial__art-effect::before { animation: home-art-material 1370ms ease-in-out both; }
  .home-editorial__art-effect i:nth-child(2) { animation-delay: 95ms; }
  .home-editorial__art-effect i:nth-child(3) { animation-delay: 170ms; }
  html[data-portal-theme='tech'] .home-editorial__art-effect i { animation-name: home-replay-scan; }
  .home-editorial__art-replay { transition: color 180ms ease, scale 260ms var(--portal-motion-ease), rotate 350ms var(--portal-motion-ease); }
  .home-editorial__portrait-frame:is(:hover, :focus-visible) .home-editorial__art-replay { scale: 1.14; rotate: 12deg; }
  .home-editorial__portrait-frame:active .home-editorial__art-replay { scale: .9; }

  .home-editorial__orbit { animation: home-orbit 11s linear infinite; }
  .home-editorial__hero.is-offscreen .home-editorial__orbit {
    animation-play-state: paused;
  }

  .home-editorial__rows a > :last-child {
    transition: translate var(--portal-motion-fast) var(--portal-motion-ease);
  }

  .home-editorial__rows a:is(:hover, :focus-visible) > :last-child { translate: 3px; }

  @keyframes home-replay-field {
    88% { opacity: 1; }
    100% { opacity: 0; }
  }
  @keyframes home-art-material {
    0%, 100% { opacity: 0; transform: scale(.84); }
    31% { opacity: .82; }
    71% { opacity: .37; transform: scale(1.04); }
  }
  @keyframes home-ink-spread {
    0% { opacity: 0; scale: .36; }
    26% { opacity: .86; }
    82%, 100% { opacity: 0; scale: 1.22; }
  }
  @keyframes home-replay-scan {
    0% { opacity: 0; translate: 0 -48%; }
    14% { opacity: 1; }
    68%, 100% { opacity: 0; translate: 0 52%; }
  }
  @keyframes home-orbit {
    to { transform: rotate(1turn); }
  }
}

html[data-portal-theme='porcelain'] .home-editorial__intro > :deep(.signature) {
  margin-inline: 0;
  width: min(100%, 236px);
}
html[data-portal-theme='porcelain'] .home-editorial__portrait-frame {
  border-radius: var(--porcelain-panel-radius);
}
html[data-portal-theme='porcelain'] .home-editorial__art-replay {
  color: var(--portal-ember);
  border-radius: 50%;
  box-shadow: var(--portal-shadow);
}
@media (prefers-reduced-motion: no-preference) {
  html[data-portal-theme='porcelain'] .home-editorial__art-effect::before {
    inset: -25%;
    mix-blend-mode: normal;
    background: linear-gradient(112deg, transparent 33%, #b69bff55 43%, #ffffffdc 50%, #ffd2f288 55%, transparent 65%);
    animation: porcelain-prism 1100ms ease-in-out both;
  }
  html[data-portal-theme='porcelain'] .home-editorial__art-effect i {
    inset: 18% auto auto 20%;
    width: 15%;
    aspect-ratio: 1;
    border: 0;
    background: radial-gradient(circle, white 20%, #ad96ff 70%);
    clip-path: polygon(50% 0,59% 39%,100% 50%,59% 60%,50% 100%,41% 60%,0 50%,41% 39%);
    animation-name: porcelain-spark;
  }
  html[data-portal-theme='porcelain'] .home-editorial__art-effect i:nth-child(2) { left: 68%; top: 64%; width: 19%; }
  html[data-portal-theme='porcelain'] .home-editorial__art-effect i:nth-child(3) { left: 79%; top: 28%; width: 10%; }
  html[data-portal-theme='porcelain'] .home-editorial__portrait-frame:has(.home-editorial__art-effect) {
    animation: porcelain-glow 1400ms ease-out both;
  }
  @keyframes porcelain-glow {
    35% { box-shadow: 0 12px 48px var(--portal-halo), 0 0 0 8px var(--portal-halo); }
  }
  @keyframes porcelain-prism {
    from { transform: translateX(-90%); opacity: 0; }
    45% { opacity: .9; }
    to { transform: translateX(90%); opacity: 0; }
  }
  @keyframes porcelain-spark {
    from { opacity: 0; transform: translateY(25%) rotate(-32deg) scale(.15); }
    44% { opacity: 1; transform: rotate(12deg) scale(1); }
    to { opacity: 0; transform: translateY(-55%) rotate(48deg) scale(.1); }
  }
}
@media (max-width: 767px) {
  html.portal-shell .home-editorial .home-editorial__hero { padding-block: 20px 16px; min-height: 0; }
  html.portal-shell .home-editorial .home-editorial__hero-inner {
    grid-template-columns: minmax(0, 1fr) 60px;
    gap: 18px 12px;
  }
  html.portal-shell .home-editorial .home-editorial__intro { grid-area: 1 / 1; }
  html.portal-shell .home-editorial .home-editorial__visual { grid-area: 1 / 2; width: 100%; }
  .home-editorial__visual-label { display: none; }
  html.portal-shell .home-editorial .home-editorial__intro h1 { font: 680 23px/1.35 var(--portal-sans); overflow-wrap: anywhere; }
  html.portal-shell .home-editorial .home-editorial__intro .home-editorial__name { font-size: inherit; }
  html.portal-shell .home-editorial .home-editorial__intro .home-editorial__greeting {
    display: block; font-size: 14px; margin-bottom: 5px;
  }
  html.portal-shell .home-editorial .home-editorial__lead {
    margin-top: 8px; padding: 0; border: 0; font-size: 14px; line-height: 1.55;
  }
  .home-editorial .phone-services {
    grid-column: 1 / -1;
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    margin: 0;
    gap: 10px 4px;
  }
  html.portal-shell .home-editorial .phone-services :is(a,button) {
    display: flex;
    flex-direction: column;
    align-items: center;
    justify-content: center;
    gap: 7px;
    padding: 4px 0;
    color: var(--portal-text);
    background: transparent;
    font-size: 13px;
    font-weight: 500;
    border: none;
    min-height: 62px;
    border-radius: 10px;
  }
  html.portal-shell .home-editorial .phone-services :is(a,button):active,
  html.portal-shell:not(:where([data-app-input='touch'])) .home-editorial .phone-services :is(a,button):focus-visible {
    background: var(--portal-accent-soft);
  }
  .phone-services :deep(svg) { color: var(--portal-accent); }
  .home-brief {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 0 12px;
    padding-block: 6px;
    border-bottom: 1px solid var(--portal-border);
  }
  .home-brief h2 { margin-right: auto; font-size: 15px; }
  .home-brief a { display: flex; align-items: center; min-height: 44px; color: var(--portal-accent); font-size: 13px; }
  .home-editorial__body { padding-block-start: 20px; }
}
@media (max-width: 767px) {
  html.portal-shell .home-editorial .home-editorial__hero { background: var(--portal-surface); padding-block: 16px; }
  html.portal-shell .home-editorial .home-editorial__art-replay { display: none; }
  .home-editorial .phone-services :deep(svg) { box-sizing: content-box; padding: 10px; border-radius: 15px; color: var(--service-color,var(--portal-accent)); background: color-mix(in srgb, currentColor 10%, transparent); }
  html[data-portal-theme=porcelain][data-resolved-appearance=light] .phone-services :is(a:nth-child(2),a:nth-child(6)) { --service-color: #147e75; }
  html[data-portal-theme=porcelain][data-resolved-appearance=light] .phone-services :is(a:nth-child(3),a:nth-child(5)) { --service-color: #b65931; }
  html[data-portal-theme=porcelain][data-resolved-appearance=light] .phone-services :is(a:nth-child(4),a:nth-child(7)) { --service-color: #3069b8; }
  .home-editorial .home-brief { width: 100%; padding: 4px 16px; background: var(--portal-surface); border: 0; border-top: 1px solid var(--portal-border); }
  .home-editorial__section h2 { font: 660 18px/1.4 var(--portal-sans); }
  .home-editorial__jobs { gap: 0; background: var(--portal-surface); border-radius: 14px; overflow: clip; }
  html.portal-shell .home-editorial__jobs :deep(.job-card) { border: 0; background: transparent; box-shadow: none; border-radius: 0; padding: 15px; min-height: 76px; translate: none; outline-offset: -3px; }
  html.portal-shell .home-editorial .home-editorial__jobs :deep(.job-card:active),
  html.portal-shell:not(:where([data-app-input='touch'])) .home-editorial .home-editorial__jobs :deep(.job-card:is(:hover,:focus-visible)) { box-shadow: none; background: var(--portal-soft); }
  html.portal-shell .home-editorial__jobs :deep(.job-card + .job-card) { border-top: 1px solid var(--portal-border); }
}
</style>
