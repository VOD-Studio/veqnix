<template>
  <footer v-if="yundu" class="yd-footer">
    <router-link to="/" class="yd-brand"><img src="/images/yundu/cat.svg" width="36" height="30" alt="">云门户</router-link>
    <nav aria-label="服务与隐私"><router-link to="/download">下载应用</router-link><a href="/privacy">隐私政策</a><a href="/terms">用户服务协议</a><router-link to="/admin">管理后台</router-link></nav>
  </footer>
  <footer v-else ref="footer" class="site-footer" :class="{ 'site-footer--visible': visible, 'site-footer--home': onHome, 'site-footer--cloud': cloud }">
    <span class="site-footer__trace" aria-hidden="true"></span>
    <div v-home-arrival="homeArrival" class="site-footer__inner">
      <div class="site-footer__brand">
        <router-link :to="{ name: 'Home' }" class="site-footer__brand-row">
          <img v-if="cloud" src="/images/cloud/mark.svg" width="35" height="35" alt="" />
          <AppLogo v-else :size="24" alt="" />
          <span>云门户</span>
        </router-link>
        <p class="site-footer__intro">{{ publicSiteConfig.siteName }}提供职位与简历服务、社区交流、即时协作和智能问答。</p>
        <nav class="site-footer__policies" aria-label="服务与隐私">
          <a href="/privacy">隐私政策</a>
          <a href="/terms">用户服务协议</a>
        </nav>
        <p>© {{ year }} 云门户</p>
      </div>
      <nav class="site-footer__group" aria-label="公共服务" v-sliding-highlight="{ items: 'a' }">
        <h2><CloudGlyph v-if="cloud" name="compass" :size="24" />公共服务</h2>
        <router-link :to="{ name: 'PositionList' }">机会刊</router-link>
        <router-link :to="{ name: 'PortalForum' }">门户论坛</router-link>
        <router-link :to="{ name: 'ProgressQuery' }">流程查询</router-link>
      </nav>
      <nav class="site-footer__group" aria-label="工作空间" v-sliding-highlight="{ items: 'a' }">
        <h2><CloudGlyph v-if="cloud" name="jobs" :size="24" />工作空间</h2>
        <router-link v-if="!inApp" to="/download">安卓版下载</router-link>
        <router-link v-if="!inApp" to="/hr">招聘工作台</router-link>
        <router-link v-if="!inApp" to="/admin">平台管理后台</router-link>
        <router-link :to="{ name: auth.isLoggedIn ? 'UserCenter' : 'UserLogin' }">
          {{ auth.isLoggedIn ? '个人空间' : '用户登录' }}
        </router-link>
        <SocialSignIn v-if="onHome && !auth.isLoggedIn" compact />
      </nav>
    </div>
  </footer>
</template>

<script setup>
import CloudGlyph from './CloudGlyph.vue'
import AppLogo from '@/screen/shared/ui/AppLogo.vue'
import { inApp } from '@/screen/shared/native'
import { computed, ref } from 'vue'
import { useRoute } from 'vue-router'
import { useIntersectionObserver } from '@vueuse/core'
import { useAuthStore } from '@/screen/app/store/auth'
import { useThemeStore } from '@/screen/app/store/theme'
import { publicSiteConfig } from '@/screen/shared/siteConfig'
import SocialSignIn from '@/screen/features/user-auth/SocialSignIn.vue'
import { vHomeArrival } from '@/screen/features/content-motion/arrival'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

const route = useRoute()
const auth = useAuthStore()
const theme = useThemeStore()
import { useYundu } from '@/screen/shared/theme/yundu'
const yundu = useYundu()
const cloud = computed(() => !inApp && theme.isCloud)
const onHome = computed(() => route.name === 'Home')
const homeArrival = computed(() => onHome.value ? { order: 1, paused: theme.ambientPaused } : undefined)
const year = new Date().getFullYear()
const footer = ref(null)
const visible = ref(false)
useIntersectionObserver(footer, ([entry]) => { visible.value = entry.isIntersecting })
</script>

<style scoped>
.site-footer {
  position: relative;
  margin-top: auto;
  padding: 0 20px;
  overflow: clip;
  color: var(--screen-text-secondary);
  background: var(--portal-bg);
  border-top: 1px solid var(--screen-border-hairline);
}

.site-footer__trace {
  position: absolute;
  inset: 0 0 auto;
  height: 2px;
  background: linear-gradient(90deg, transparent 8%, var(--portal-accent) 45%, transparent 75%);
  opacity: 0;
  pointer-events: none;
  transform-origin: center;
}

html[data-portal-theme='tech'] .site-footer__trace {
  height: 1px;
  background: repeating-linear-gradient(90deg, transparent 0 8px, var(--portal-accent) 8px 13px, transparent 13px 18px);
  mask-image: linear-gradient(90deg, transparent, #000 35% 69%, transparent);
  box-shadow: 0 0 10px var(--portal-accent);
}

.site-footer__inner {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 20px;
  width: min(100%, 1120px);
  margin: 0 auto;
  padding: 26px 0;
}

.site-footer__brand {
  grid-column: 1 / -1;
}

.site-footer__brand-row {
  display: inline-flex;
  align-items: center;
  gap: 8px;
  min-height: 40px;
  color: var(--screen-text-primary);
  font: 600 14px/1 var(--portal-mono);
  letter-spacing: .2em;
}

.site-footer__brand p {
  font-size: var(--screen-font-xs);
}

.site-footer__intro { max-width: 30em; line-height: 1.7; }
.site-footer__policies { display: flex; flex-wrap: wrap; gap: 0 20px; margin-block: 4px; }
.site-footer__policies a {
  display: inline-flex;
  align-items: center;
  min-height: 40px;
  color: var(--portal-text);
  font-size: 13px;
  text-underline-offset: 4px;
}
.site-footer__policies a:is(:hover, :focus-visible) { text-decoration: underline; }

.site-footer__group {
  --sliding-highlight-background: var(--portal-soft);
  --sliding-highlight-radius: 4px;
  display: grid;
  justify-items: start;
  align-content: start;
}

.site-footer__group h2 {
  margin-bottom: 3px;
  font-size: var(--screen-font-xs);
}

.site-footer__group a {
  display: inline-flex;
  align-items: center;
  min-height: 38px;
  margin-inline-start: -4px;
  padding-inline: 4px;
  color: var(--screen-text-secondary);
}

.site-footer__group a:hover {
  color: var(--screen-color-accent);
  text-decoration: underline;
  text-underline-offset: 3px;
}

@media (max-width: 767px) {
  .site-footer__group a, .site-footer__policies a { min-height: 44px; }
}

@media (min-width: 700px) {
  .site-footer__inner {
    grid-template-columns: 2fr 1fr 1fr;
    padding: 32px 0;
  }

  .site-footer__brand { grid-column: auto; }
}

.site-footer--cloud {
  padding: 0 var(--cloud-gutter);
  color: var(--cloud-muted);
}
.site-footer--cloud .site-footer__inner {
  width: min(100%, var(--cloud-width) - 2 * var(--cloud-gutter));
  padding: 26px 0 36px;
}
.site-footer--cloud .site-footer__brand-row {
  font: 800 19px/1.4 var(--portal-sans);
  color: var(--cloud-ink);
  letter-spacing: .03em;
}
.site-footer--cloud .site-footer__brand p { margin: 5px 0; font-size: 13px; }
.site-footer--cloud .site-footer__intro { max-width: 26em; }
.site-footer--cloud .site-footer__group { --sliding-highlight-radius: 10px; }
.site-footer--cloud .site-footer__group h2 { display:flex; gap:6px; align-items:center; font-size: 15px; margin: 10px 0; color: var(--cloud-ink); }
.site-footer--cloud .site-footer__group a { color: var(--cloud-muted); font-size: 14px; }
.site-footer--cloud a:is(:hover, :focus-visible) { color: var(--cloud-link); }
@media (max-width: 767px) {
  .site-footer--cloud .site-footer__inner { gap: 10px 24px; padding: 20px 6px 26px; grid-template-columns: repeat(2, minmax(0, 1fr)); }
  .site-footer--cloud .site-footer__brand { grid-column: 1 / -1; }
  .site-footer--cloud .site-footer__brand-row { font-size: 17px; }
  .site-footer--cloud .site-footer__group h2 { margin: 8px 0 2px; }
  .site-footer--cloud .site-footer__group a { font-size: 13px; }
}

@media (prefers-reduced-motion: no-preference) {
  html:not([data-ambient-paused], [data-ambient-inactive]) .site-footer--visible:not(.site-footer--home) .site-footer__trace {
    animation: footer-trace 5.8s ease-in-out infinite;
  }
  @keyframes footer-trace {
    0%, 100% { opacity: 0; transform: translateX(-14%) scaleX(.51); }
    24% { opacity: .62; }
    66% { opacity: .12; transform: translateX(13%) scaleX(.93); }
  }
}
</style>
