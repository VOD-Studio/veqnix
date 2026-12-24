<template>
  <div class="cloud-home">
    <router-link class="welcome" :to="auth.isLoggedIn ? '/chat' : '/login'">
      <div class="welcome-copy">
        <span class="greeting">
          <AppIcon :name="night ? 'moon' : 'sun'" :size="15" variant="filled" />
          {{ greeting }}
        </span>
        <h1 id="home-title">{{ auth.isLoggedIn ? auth.displayName || '云门户' : '欢迎来到云门户' }}</h1>
        <span class="inbox">
          <i v-if="auth.isLoggedIn && im.unreadTotal" class="inbox-dot" aria-hidden="true"></i>
          <AppIcon :name="auth.isLoggedIn ? 'message' : 'user'" :size="15" />
          <span class="inbox-text" :key="im.unreadTotal">
            <template v-if="!auth.isLoggedIn">立即登录</template>
            <template v-else-if="im.unreadTotal">
              <strong class="inbox-num">{{ im.unreadTotal }}</strong> 条未读消息
            </template>
            <template v-else>查看消息</template>
          </span>
          <AppIcon name="chevron-right" :size="15" class="inbox-arrow" />
        </span>
      </div>
      <div class="mascot" aria-hidden="true"><i></i><i></i></div>
    </router-link>

    <div class="home-sheet">
      <HomeServices />

      <router-link v-if="session" class="resume" :to="{ name: 'AiAssistant', query: { sessionId: String(session.id) } }">
        <span class="resume-badge" aria-hidden="true">
          <ListBadgeIcon name="assistant" />
        </span>
        <span class="resume-title">{{ session.sessionName || '上次提问' }}</span>
        <span class="resume-cta">继续提问 <AppIcon name="chevron-right" :size="15" /></span>
      </router-link>

      <section class="home-card" aria-labelledby="discussions">
        <header>
          <h2 id="discussions">大家在聊</h2>
          <router-link to="/forum?scope=hot">热帖榜 <AppIcon name="chevron-right" :size="15" /></router-link>
        </header>
        <div v-if="pending" class="loading" role="status" aria-label="正在加载热帖">
          <SkeletonBlock v-for="i in 3" :key="i" height="28px" />
        </div>
        <button v-else-if="failed" class="retry" @click="load">热帖加载失败，点此重试</button>
        <router-link v-else-if="!posts.length" class="retry" to="/forum">还没有热帖，去论坛看看</router-link>
        <router-link
          v-for="(post, i) in posts"
          :key="post.postId"
          class="thread"
          :style="{ '--row': i }"
          :to="{ name: 'PortalForumDetail', params: { id: post.postId }, query: { fromHome: '1' } }"
        >
          <b>{{ i + 1 }}</b>
          <span>{{ post.title }}</span>
          <small><AppIcon name="message" :size="14" />{{ post.commentCount || 0 }}</small>
        </router-link>
      </section>

      <section class="home-card" aria-labelledby="home-jobs">
        <header>
          <h2 id="home-jobs">精选职位</h2>
          <router-link to="/jobs">全部职位 <AppIcon name="chevron-right" :size="15" /></router-link>
        </header>
        <div v-if="loading" class="loading" role="status" aria-label="正在加载职位">
          <SkeletonBlock v-for="i in 3" :key="i" height="48px" />
        </div>
        <button v-else-if="error" class="retry" @click="$emit('retry')">{{ error }} 点此重试</button>
        <p v-else-if="!positions.length" class="empty-hint">暂无开放职位</p>
        <router-link v-for="(job, i) in positions" :key="job.id" :style="{ '--row': i }" :to="`/job/${job.id}`" class="job">
          <span class="job-copy">{{ job.name }}<small>{{ job.category }}</small></span>
          <strong>{{ job.salaryRange }}</strong>
        </router-link>
      </section>
    </div>
  </div>
</template>

<script setup>
import { computed, onMounted, onBeforeUnmount, ref } from 'vue'
import { useNow } from '@vueuse/core'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { fetchHotForumPosts } from '@/screen/entities/forum/api'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import ListBadgeIcon from '@/screen/shared/ui/ListBadgeIcon.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'
import HomeServices from './HomeServices.vue'

defineProps({ positions: Array, loading: Boolean, error: String, session: Object })
defineEmits(['retry'])
const auth = useAuthStore()
const im = useImStore()
const now = useNow({ interval: 60000 })
const hour = computed(() => now.value.getHours())
const night = computed(() => hour.value < 5 || hour.value >= 18)
const greeting = computed(() => night.value ? '晚上好' : hour.value < 11 ? '早上好' : hour.value < 14 ? '中午好' : '下午好')
const posts = ref([])
const pending = ref(true)
const failed = ref(false)
const request = new AbortController()

async function load() {
  pending.value = true
  failed.value = false
  try { posts.value = (await fetchHotForumPosts(request.signal)).slice(0, 5) }
  catch { failed.value = true }
  finally { pending.value = false }
}

onMounted(load)
onBeforeUnmount(() => request.abort())
</script>

<style scoped>
.cloud-home {
  display: flex;
  flex-direction: column;
  min-width: 0;
  color: var(--ink, var(--portal-text));
  font-family: var(--ark-sans, var(--portal-sans));
  font-size: 15.5px;
  font-variant-numeric: tabular-nums;
}

.cloud-home a,
.cloud-home button {
  color: inherit;
  font: inherit;
  text-decoration: none;
}

.cloud-home button {
  background: none;
  border: 0;
  padding: 0;
}

/* 首页欢迎区 */
.welcome {
  position: relative;
  isolation: isolate;
  overflow: hidden;
  display: grid;
  --art-width: clamp(139px, 44vw, 196px);
  align-items: center;
  min-height: clamp(154px, 42vw, 182px);
  padding: 8px var(--art-width) 24px 20px;
  transform-origin: 50% 0;
}

.welcome-copy {
  min-width: 0;
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  z-index: 1;
}

.greeting {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  font-size: 13.5px;
  font-weight: 600;
  color: var(--brand, var(--portal-accent));
  letter-spacing: .2px;
}

.welcome h1 {
  margin: 5px 0 14px;
  max-width: 100%;
  font-family: var(--ark-sans, var(--portal-sans));
  font-size: clamp(21px, 6.6vw, 28px);
  font-weight: 700;
  line-height: 1.24;
  letter-spacing: .3px;
  color: var(--ink, var(--portal-text));
  overflow-wrap: anywhere;
}

/* 玻璃状态胶囊（参照 ArkClash 连接状态行） */
.inbox {
  display: inline-flex;
  align-items: center;
  gap: 7px;
  max-width: 100%;
  min-height: 44px;
  padding: 0 12px 0 11px;
  border-radius: 999px;
  background: var(--ark-glass-btn-bg, rgba(255, 255, 255, .74));
  box-shadow: var(--ark-glass-btn-shadow, 0 2px 10px rgba(20, 30, 60, .08));
  font-size: 13px;
  font-weight: 600;
  color: var(--ink, var(--portal-text));
  overflow: hidden;
}

.inbox-dot {
  flex: none;
  width: 7px;
  height: 7px;
  border-radius: 50%;
  background: var(--brand, #015EC8);
  box-shadow: 0 0 0 3px var(--brand-soft, rgba(1, 94, 200, .14));
}

.inbox svg {
  flex: none;
  color: var(--brand, var(--portal-accent));
}

.inbox-text {
  display: inline-flex;
  align-items: baseline;
  gap: 3px;
  min-width: 0;
  white-space: nowrap;
}

.inbox-num {
  font-family: var(--ark-mono, ui-monospace, monospace);
  font-size: 14.5px;
  font-weight: 700;
  color: var(--brand, var(--portal-accent));
  font-variant-numeric: tabular-nums;
}

@media (max-width: 370px) {
  .inbox:has(.inbox-dot) > .app-icon:first-of-type { display: none; }
}

.inbox-arrow {
  color: var(--ink3);
  margin-left: -2px;
}

.mascot {
  position: absolute;
  right: 6px;
  top: 0;
  bottom: 3px;
  height: min(100%, var(--art-width));
  aspect-ratio: 1;
  margin: auto 0;
  pointer-events: none;
  background: radial-gradient(ellipse closest-side, #c9b4ff80 24%, transparent 100%);
}

.mascot::before {
  content: '';
  position: absolute;
  inset: 0;
  background: url('/img/cloud-cat.webp') center 54.5% / cover no-repeat;
  mask: url('/img/cloud-cat-mask.svg') center / contain no-repeat;
}

html:is([data-resolved-appearance='dark'], [data-portal-theme='tech']) .mascot {
  background: radial-gradient(ellipse closest-side, #ab8dff70 20%, transparent 100%);
}
html:is([data-resolved-appearance='dark'], [data-portal-theme='tech']) .mascot::before {
  filter: brightness(.89) saturate(.95);
}

.mascot i {
  position: absolute;
  width: 16px;
  aspect-ratio: 1;
  top: 20%;
  left: 7%;
  background: #ffbc45;
  clip-path: polygon(50% 0,62% 36%,100% 50%,62% 64%,50% 100%,38% 64%,0 50%,38% 36%);
}
.mascot i + i { inset: 57% 7% auto auto; width: 21px; background: #fff; }

.home-sheet {
  position: relative;
  z-index: 2;
  margin-top: -8px;
  padding: 6px clamp(14px, 4vw, 20px) 20px;
  background: linear-gradient(180deg, transparent, color-mix(in srgb, var(--glass-card-bg) 16%, transparent) 45%, transparent);
  display: grid;
  grid-template-columns: minmax(0, 1fr);
  gap: 14px;
}

.home-card,
.resume {
  position: relative;
  padding: 5px 16px 10px;
  background: var(--glass-card-bg);
  border: 1px solid var(--glass-card-border);
  border-radius: 24px;
  box-shadow: var(--glass-card-shadow);
  backdrop-filter: var(--glass-card-filter);
}

header,
.thread,
.job {
  display: flex;
  align-items: center;
  gap: 12px;
  min-height: 44px;
}

header,
.job {
  justify-content: space-between;
}

h2 {
  font-family: var(--ark-sans, var(--portal-sans));
  font-size: 17px;
  font-weight: 680;
  line-height: 1.35;
  letter-spacing: .15px;
  color: var(--ink, var(--portal-text));
}

.cloud-home header a,
.empty-hint,
.cloud-home .retry {
  display: inline-flex;
  align-items: center;
  gap: 3px;
  font-size: 13px;
  font-weight: 550;
  color: var(--ink3);
  min-height: 44px;
}

.cloud-home .retry {
  color: var(--brand, var(--portal-accent));
}

.loading {
  display: grid;
  gap: 18px;
  padding: 10px 0;
}

/* 继续提问胶囊卡 */
.resume {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 8px 14px 8px 12px;
  min-height: 56px;
}

.resume-badge {
  flex: none;
  width: 34px;
  height: 34px;
  border-radius: 12px;
  display: grid;
  place-items: center;
  background: var(--brand-soft, rgba(1, 94, 200, .10));
  color: var(--brand, #015EC8);
}

.resume-title {
  flex: 1;
  min-width: 0;
  font-size: 14.5px;
  font-weight: 550;
  color: var(--ink, var(--portal-text));
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.resume-cta {
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 2px;
  font-size: 13px;
  font-weight: 600;
  color: var(--brand, var(--portal-accent));
}

/* 大家在聊行 + tonal 排名徽章 */
.thread {
  min-height: 47px;
  padding: 5px 6px;
  margin-inline: -6px;
  border-radius: 14px;
}

.thread span {
  flex: 1;
  min-width: 0;
  font-size: 15px;
  font-weight: 500;
  color: var(--ink, var(--portal-text));
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}

.thread small {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  flex: none;
  font-family: var(--ark-mono, ui-monospace, monospace);
  font-size: 12px;
  color: var(--ink3);
  font-variant-numeric: tabular-nums;
}

.thread b {
  flex: none;
  display: grid;
  place-items: center;
  width: 26px;
  height: 26px;
  border-radius: 9px;
  background: var(--seg-track);
  box-shadow: inset 0 1px 1px var(--glass-card-border);
  letter-spacing: -.03em;
  color: var(--ink3);
  font-family: var(--ark-mono, ui-monospace, monospace);
  font-size: 13px;
  font-weight: 700;
  line-height: 1;
}

.thread:nth-of-type(1) b {
  color: var(--brand, #015EC8);
  background: linear-gradient(140deg, var(--brand-soft), var(--ark-bloom-cool));
}

.thread:nth-of-type(2) b {
  color: #954709;
  background: linear-gradient(145deg, #ffecc6, #ffddce);
}

.thread:nth-of-type(3) b {
  color: #006557;
  background: linear-gradient(145deg, #d1f7e4, #c5efed);
}

html:is([data-resolved-appearance='dark'], [data-portal-theme='tech'], .dark:not([data-resolved-appearance])) .thread:nth-of-type(2) b {
  color: #FBBF24;
  background: rgba(251, 191, 36, .16);
}

html:is([data-resolved-appearance='dark'], [data-portal-theme='tech'], .dark:not([data-resolved-appearance])) .thread:nth-of-type(3) b {
  color: #73e0be;
  background: rgba(115, 224, 190, .14);
}

/* 精选职位行 */
.job {
  position: relative;
  padding: 11px 6px;
  overflow-wrap: anywhere;
  margin-inline: -6px;
  border-radius: 14px;
  font-weight: 550;
}

.job + .job::before {
  content: '';
  position: absolute;
  inset: 0 3px auto;
  height: 1px;
  background: var(--glass-divider);
}

.job-copy {
  min-width: 0;
  flex: 1;
  font-size: 15.5px;
  font-weight: 600;
  color: var(--ink, var(--portal-text));
}

.job small {
  display: block;
  margin-top: 4px;
  font-size: 12.5px;
  font-weight: 450;
  color: var(--ink3);
}

.job strong {
  flex: none;
  max-width: 46%;
  font-family: var(--ark-mono, ui-monospace, monospace);
  font-size: 15px;
  font-weight: 700;
  color: var(--brand, var(--portal-accent));
  text-align: right;
  font-variant-numeric: tabular-nums;
}

.thread:active,
.job:active {
  background: var(--press, var(--portal-soft));
}

@media (max-width: 350px) {
  .welcome {
    padding-left: 14px;
    --art-width: 42vw;
  }
  .inbox { gap: 4px; padding-inline: 8px; font-size: 12px; }
  .welcome h1 {
    font-size: 20px;
  }
  .home-sheet {
    padding: 9px 12px 20px;
  }
}

@media (prefers-reduced-motion: no-preference) {
  /* Tab 切换由路由整体滑入，直达首页时再编排首屏。 */
  html.portal-shell[data-app-input] #portal-main:not([data-app-tab-direction]) .cloud-home .welcome-copy {
    animation: ark-hero-in var(--motion-duration-360ms) var(--motion-ark-ease-fluid) backwards;
  }
  html.portal-shell[data-app-input] #portal-main:not([data-app-tab-direction]) .cloud-home .mascot {
    animation: ark-orb-in var(--motion-duration-440ms) var(--motion-ark-ease-spring) backwards;
  }
  .inbox-text { animation: ark-num-swap var(--motion-duration-270ms) var(--motion-ark-ease-fluid); }
  .resume, .inbox, .thread, .job {
    transition: transform var(--motion-duration-360ms) var(--motion-ark-ease-jelly),
                background-color var(--motion-duration-180ms) var(--motion-ark-ease);
  }
  .resume:active, .welcome:active .inbox, .thread:active, .job:active {
    transform: scale(.985);
    transition-duration: var(--motion-duration-90ms);
    transition-timing-function: var(--motion-ark-ease-press);
  }
  html:not([data-ambient-paused], [data-ambient-inactive]) .mascot::before {
    animation: mascot-float var(--motion-duration-5000ms) var(--motion-ease-standard-in-out) infinite alternate;
  }
  html:not([data-ambient-paused], [data-ambient-inactive]) .mascot i {
    animation: twinkle var(--motion-duration-2400ms) var(--motion-ease-standard-in-out) 3;
  }
  html:not([data-ambient-paused], [data-ambient-inactive]) .mascot i + i { animation-delay: var(--motion-duration-700ms); }

  @keyframes ark-hero-in {
    from { opacity: 0; transform: translateY(10px); }
    to { opacity: 1; transform: translateY(0); }
  }

  @keyframes ark-orb-in {
    from { opacity: 0; transform: scale(.86) translateY(8px); }
    to { opacity: 1; transform: scale(1) translateY(0); }
  }

  #portal-main:not([data-app-tab-direction]) .home-sheet > :nth-child(-n+4) {
    animation: ark-card-rise var(--motion-duration-360ms) var(--motion-ark-ease-fluid) backwards;
    &:nth-child(2) { animation-delay: var(--motion-duration-40ms); }
    &:nth-child(3) { animation-delay: var(--motion-duration-80ms); }
    &:nth-child(4) { animation-delay: var(--motion-duration-120ms); }
  }
  #portal-main:not([data-app-tab-direction]) .home-card :is(.thread, .job):nth-of-type(-n+6) {
    animation: ark-card-rise var(--motion-duration-270ms) var(--motion-ark-ease-fluid) backwards;
    animation-delay: calc(var(--row) * var(--motion-duration-35ms));
  }
  @keyframes ark-card-rise { from { opacity: 0; transform: translateY(8px); } }

  @keyframes ark-num-swap {
    from { opacity: 0; transform: translateY(6px) scale(.98); }
    to { opacity: 1; transform: translateY(0) scale(1); }
  }

  @keyframes mascot-float { to { transform: translateY(-4px); } }
  @keyframes twinkle { 50% { transform: scale(.64) rotate(24deg); opacity: .45; } }

  @supports (animation-timeline: scroll()) {
    html:not([data-ambient-paused], [data-ambient-inactive]) .welcome {
      animation: welcome-scroll linear both;
      animation-timeline: scroll(root);
      animation-range: 0px 145px;
    }

    @keyframes welcome-scroll {
      to {
        transform: translateY(38px) scale(.96);
        opacity: 0;
      }
    }
  }
}
</style>
