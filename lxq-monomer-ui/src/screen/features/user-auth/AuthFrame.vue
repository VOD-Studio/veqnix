<template>
  <CloudAuthFrame v-if="!inApp && theme.isCloud" :title="title" :description="description"
                  :show-policies="showPolicies" :wide="wide" :show-download="featured && !workLogin"
                  @keydown.enter="focusNext">
    <slot />
  </CloudAuthFrame>
  <div
    v-else
    class="auth-frame"
    @keydown.enter="focusNext"
    :class="{
      'auth-frame--mobile': inApp || phone,
      'auth-frame--wide': wide,
      'auth-frame--featured': featured,
      'auth-frame--ambient-paused': theme.ambientPaused,
      'auth-frame--hidden': visibility === 'hidden'
    }"
  >
    <aside class="auth-frame__edition" aria-hidden="true">
      <div v-if="theme.isPorcelain" :key="sceneRevision" class="auth-frame__scene auth-frame__scene--porcelain">

      </div>
      <YunduArt v-if="yundu" :key="sceneRevision" class="yd-auth-art" :scene="wide ? 'crane' : workLogin ? 'pagoda' : featured ? 'bamboo' : 'willow'" />
      <div v-else-if="!theme.isPorcelain" :key="sceneRevision" class="auth-frame__scene" :class="{ 'is-replaying': sceneReplaying }">
        <img class="auth-frame__landscape" src="/images/lxq-ink-landscape.webp" alt=""
             width="1440" height="960" decoding="async" loading="lazy" />
        <span class="auth-frame__mist auth-frame__ambient" @animationend="sceneReplaying = false"></span>
        <span v-if="featured" class="auth-frame__glisten auth-frame__ambient"></span>
        <div class="auth-frame__art">
          <span></span>
          <img src="/images/lxq-branch.webp" alt="" decoding="async" loading="lazy" width="900" height="675" />
        </div>
        <div class="auth-frame__blueprint">
          <span class="auth-frame__blueprint-core"></span>
          <span class="auth-frame__blueprint-sweep auth-frame__ambient" @animationend="!featured && (sceneReplaying = false)"></span>
          <span v-if="featured" class="auth-frame__blueprint-orbit auth-frame__ambient" @animationend="sceneReplaying = false"></span>
        </div>
      </div>
      <div v-if="!yundu" class="auth-frame__caption">
        <span v-if="theme.isPorcelain" class="auth-frame__eyebrow">个人服务与协作平台</span>
        <div class="auth-frame__signature">
          <AppLogo :size="44" alt="" />
          <span>云门户</span>
        </div>
        <p>智能问数、即时协作与人才服务</p>
      </div>
    </aside>
    <section class="auth-frame__body" :aria-labelledby="title ? headingId : undefined">
      <header v-if="title" class="auth-frame__heading">
        <YunduArt v-if="yundu && phone" class="yd-auth-small" :scene="wide ? 'crane' : workLogin ? 'pagoda' : featured ? 'bamboo' : 'willow'" />
        <AppLogo v-if="inApp || phone" class="auth-frame__mark" :size="42" alt="" />
        <div class="auth-frame__title-line">
          <InkPageTitle :id="headingId">{{ title }}</InkPageTitle>
          <button
            v-if="!phone && !inApp && motion !== 'reduce'"
            type="button"
            class="auth-frame__replay"
            :aria-label="replayLabel"
            data-no-scene-pulse
            @click="replayScene"
          >
            <AppIcon :key="sceneRevision" :class="{ 'is-replayed': sceneRevision > 0 }" name="refresh" :size="15" />
            {{ replayText }}
          </button>
        </div>
        <p v-if="description">{{ description }}</p>
      </header>
      <slot />
      <nav v-if="showPolicies" class="auth-frame__policies" aria-label="服务与隐私">
        <a href="/privacy" target="_blank" rel="noopener noreferrer">隐私政策</a>
        <a href="/terms" target="_blank" rel="noopener noreferrer">用户服务协议</a>
      </nav>
      <div v-if="featured && !inApp && !workLogin" class="auth-download">
        <span>在手机上使用云门户</span><DownloadEntry />
      </div>
    </section>
  </div>
</template>

<script setup>
import { useRoute } from 'vue-router'
import { inApp } from '@/screen/shared/native'
import DownloadEntry from '@/screen/features/download/DownloadEntry.vue'
import { computed, onBeforeUnmount, ref, useId, watch } from 'vue'
import { useMediaQuery, useDocumentVisibility, usePreferredReducedMotion } from '@vueuse/core'
import { useThemeStore } from '@/screen/app/store/theme'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import InkPageTitle from '@/screen/widgets/ink/InkPageTitle.vue'
import AppLogo from '@/screen/shared/ui/AppLogo.vue'
import CloudAuthFrame from './CloudAuthFrame.vue'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import { useYundu } from '@/screen/shared/theme/yundu'
const yundu = useYundu()

defineProps({
  title: { type: String, default: '' },
  description: { type: String, default: '' },
  wide: Boolean,
  featured: Boolean,
  showPolicies: Boolean
})

const phone = useMediaQuery('(max-width: 767px)')
const route = useRoute()
const workLogin = computed(() => /^\/(?:admin|hr)(?:[/?#]|$)/i.test(String(route.query.redirect || '')))
function focusNext(event) {
  if (event.isComposing || !event.target.matches('.auth-form input[enterkeyhint="next"]')) return
  const inputs = [...event.target.form.querySelectorAll('input:enabled')]
  const next = inputs[inputs.indexOf(event.target) + 1]
  if (next) {
    event.preventDefault()
    next.focus()
  }
}

const headingId = useId()
const theme = useThemeStore()
const motion = usePreferredReducedMotion()
const visibility = useDocumentVisibility()
const sceneRevision = ref(0)
const sceneReplaying = ref(false)
const replayLabel = computed(() => theme.isPorcelain ? '重播云笺动效' : theme.isTech ? '重播蓝图扫描' : '重播水墨画面')
const replayText = computed(() => theme.isPorcelain ? '重播云笺' : theme.isTech ? '重播蓝图' : '重播画卷')
let replayTimer

watch([() => theme.theme, motion], () => {
  sceneReplaying.value = false
  window.clearTimeout(replayTimer)
})

function replayScene() {
  sceneRevision.value++
  sceneReplaying.value = true
  window.clearTimeout(replayTimer)
  // 轻白云笺是有限时长入场，重播后按时复位；水墨/科技沿用动画结束事件复位。
  if (theme.isPorcelain) {
    replayTimer = window.setTimeout(() => { sceneReplaying.value = false }, 2400)
  }
}

onBeforeUnmount(() => { window.clearTimeout(replayTimer) })
</script>

<style scoped>
.auth-frame {
  --auth-form-width: 400px;
  position: relative;
  isolation: isolate;
  display: grid;
  grid-template-columns: minmax(0, 1fr) minmax(0, 1fr);
  min-height: calc(100vh - var(--screen-nav-height));
  min-height: calc(100svh - var(--screen-nav-height));
  color: var(--portal-text, var(--screen-text-primary));
  background: var(--portal-bg, var(--screen-bg-page));
  font-family: var(--portal-serif, var(--screen-font-serif));
}

.auth-frame--wide { --auth-form-width: 480px; }
.auth-frame--featured { --auth-form-width: 600px; }

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .auth-frame {
  background-image: var(--portal-paper-texture, none), var(--portal-ink-wash, none);
}

.auth-frame__edition {
  position: relative;
  display: flex;
  min-width: 0;
  flex-direction: column;
  justify-content: flex-end;
  overflow: hidden;
}

.auth-frame__scene {
  position: absolute;
  inset: 0;
}

.auth-frame__landscape {
  position: absolute;
  inset: auto 0 13% 0;
  width: 100%;
  height: 66%;
  object-fit: cover;
  object-position: 45% center;
  opacity: .86;
  mix-blend-mode: multiply;
  mask-image:
    linear-gradient(180deg, transparent, #000 25% 72%, transparent),
    linear-gradient(90deg, #000 0 80%, transparent);
  mask-composite: intersect;
  pointer-events: none;
}

.auth-frame__mist {
  position: absolute;
  inset: auto 0 18% 0;
  height: 32%;
  background: radial-gradient(ellipse 65% 48% at 54% 58%, color-mix(in srgb, var(--portal-bg) 75%, transparent), transparent);
  pointer-events: none;
}

.auth-frame__glisten {
  position: absolute;
  inset: 2% auto 2% 0;
  width: 63%;
  background: linear-gradient(108deg, transparent 22%, color-mix(in srgb, var(--portal-surface) 84%, transparent) 50%, transparent 73%);
  mask-image: radial-gradient(ellipse 68% 55% at 41% 52%, #000 24%, transparent 82%);
  opacity: .22;
  pointer-events: none;
}

.auth-frame__art {
  position: absolute;
  inset: 0 0 auto -3%;
  width: min(89%, 520px);
  aspect-ratio: 1.34;
  pointer-events: none;
}

.auth-frame__art span {
  position: absolute;
  top: -7%;
  left: 26%;
  width: 64%;
  aspect-ratio: 1;
  border-radius: 50%;
  background: radial-gradient(circle, #d9c69744 0 41%, #d9c69728 42%, transparent 71%);
}

.auth-frame__art img {
  position: relative;
  display: block;
  width: 100%;
  height: 100%;
  object-fit: contain;
  object-position: left top;
  filter: grayscale(.86) sepia(.19) contrast(.89);
  opacity: .83;
}

.auth-frame__blueprint { display: none; }

.auth-frame__caption {
  position: relative;
  padding: 30px 24px clamp(54px, 10svh, 110px) clamp(46px, 8.3vw, 144px);
  line-height: 1.65;
}

.auth-frame__eyebrow {
  display: inline-flex;
  align-items: center;
  gap: 9px;
  margin-bottom: 12px;
  color: var(--portal-accent, #7357f6);
  font: 600 10.5px/1 var(--portal-mono, ui-monospace, monospace);
  letter-spacing: .24em;
  text-transform: uppercase;
}

.auth-frame__eyebrow::before {
  width: 18px;
  height: 1px;
  background: currentColor;
  content: '';
  opacity: .58;
}

.auth-frame__scene--porcelain {
  pointer-events: none;
}

.auth-frame__signature {
  display: flex;
  align-items: center;
  gap: 12px;
}

.auth-frame__signature > span {
  font-size: clamp(29px, 3.6vw, 52px);
  font-weight: 600;
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .auth-frame__signature > span {
  color: var(--portal-signature, var(--portal-text));
  font-family: var(--portal-brush, 'Ma Shan Zheng', 'STKaiti', 'KaiTi', var(--portal-serif));
  font-weight: 400;
}

.auth-frame__caption p {
  margin-top: 8px;
  color: var(--portal-muted, var(--screen-text-secondary));
  font-size: 14px;
}

.auth-frame__policies {
  display: flex;
  justify-content: center;
  flex-wrap: wrap;
  gap: 0 20px;
  margin-top: 12px;
  border-top: 1px solid var(--portal-hairline, var(--screen-border-color));
}

.auth-frame__policies a {
  display: inline-flex;
  align-items: center;
  min-height: 42px;
  color: var(--portal-muted, var(--screen-text-secondary));
  font-size: 13px;
  text-underline-offset: 4px;
}

.auth-frame__policies a:is(:hover, :focus-visible) {
  color: var(--portal-accent);
  text-decoration: underline;
}

.auth-frame__body {
  align-self: center;
  width: min(var(--auth-form-width), calc(100% - clamp(72px, 10vw, 144px)));
  min-width: 0;
  margin-left: clamp(32px, 4.17vw, 72px);
  padding-block: clamp(42px, 8svh, 80px);
}

.auth-frame--featured .auth-frame__body {
  position: relative;
  width: min(var(--auth-form-width), 100% - clamp(24px, 5vw, 76px));
  margin: clamp(24px, 5svh, 52px) auto;
  padding: clamp(24px, 3vw, 42px);
  background-color: color-mix(in srgb, var(--portal-surface) 90%, var(--portal-bg));
  border: 1px solid var(--portal-border);
  border-inline-start-color: var(--portal-accent);
  border-radius: 5px;
  box-shadow: var(--portal-shadow);
}

.auth-frame--featured .auth-frame__heading { margin-bottom: 28px; }
.auth-frame--featured .auth-frame__heading h1 {
  font-size: clamp(48px, 4.5vw, 67px);
  line-height: 1.14;
}
.auth-frame--featured .auth-frame__heading p { font-size: 17px; }
.auth-frame--featured .auth-frame__replay { padding-inline: 14px; font-size: 13px; }

.auth-frame--featured .auth-frame__landscape {
  inset: 0 0 0 auto;
  height: 100%;
  object-position: 69% center;
  mask-image:
    linear-gradient(180deg, transparent 2%, #000 19% 75%, transparent),
    linear-gradient(90deg, #000 0 80%, transparent);
}

.auth-frame--featured .auth-frame__art {
  inset: 1% 0 auto -5%;
  width: min(86%, 660px);
}

.auth-frame--featured .auth-frame__caption {
  padding: 28px clamp(34px, 5.9vw, 98px) clamp(40px, 8svh, 88px);
}
.auth-frame--featured .auth-frame__signature > span { font-size: clamp(38px, 5.5vw, 80px); }
.auth-frame--featured .auth-frame__caption p { font-size: 16px; }

.auth-frame__heading { margin-bottom: 26px; }

.auth-frame__title-line {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  gap: 4px 12px;
}

.auth-frame__replay {
  display: inline-flex;
  min-height: 44px;
  padding: 0 11px;
  align-items: center;
  justify-content: center;
  gap: 6px;
  color: var(--portal-accent);
  background-color: var(--portal-surface);
  border: 1px solid var(--portal-border);
  border-radius: 999px;
  font-family: var(--portal-sans);
  font-size: 12px;
  white-space: nowrap;
}

.auth-frame__replay:is(:hover, :focus-visible, :active) {
  background-color: var(--portal-accent-soft);
  border-color: var(--portal-accent);
}

html[data-portal-theme='tech'] .auth-frame__replay { border-radius: 7px; }

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .auth-frame__heading {
  padding-bottom: 13px;
  border-bottom: 1px solid var(--portal-border);
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .auth-frame--featured .auth-frame__body {
  background-image: var(--portal-paper-texture, none);
}

.auth-frame__heading h1 {
  font-size: clamp(28px, 3vw, 34px);
  font-weight: 600;
  line-height: 1.25;
  overflow-wrap: anywhere;
}

.auth-frame__heading p {
  margin-top: 10px;
  color: var(--portal-muted, var(--screen-text-secondary));
  font-size: 15px;
  line-height: 1.7;
}

html[data-portal-theme='tech'] .auth-frame {
  font-family: var(--portal-sans, var(--screen-font-sans));
}

html[data-portal-theme='tech'] .auth-frame__art,
html[data-portal-theme='tech'] .auth-frame__landscape,
html[data-portal-theme='tech'] .auth-frame__mist,
html[data-portal-theme='tech'] .auth-frame__glisten {
  display: none;
}

html[data-portal-theme='tech'] .auth-frame--featured .auth-frame__body {
  border-inline-start-color: var(--portal-border);
  border-block-start-color: var(--portal-accent);
  border-radius: 13px;
}

html[data-portal-theme='tech'] .auth-frame--featured .auth-frame__blueprint {
  inset: clamp(22px, 7svh, 80px) 0 auto;
  width: min(91%, 680px);
  aspect-ratio: 1.27;
  background-size: 34px 34px, 34px 34px, auto;
}

html[data-portal-theme='tech'] .auth-frame__blueprint {
  --blueprint-line: color-mix(in srgb, var(--portal-accent) 17%, transparent);
  position: absolute;
  inset: clamp(28px, 8svh, 90px) 0 auto;
  display: grid;
  width: min(76%, 475px);
  aspect-ratio: 1.3;
  margin-inline: auto;
  place-items: center;
  overflow: hidden;
  background:
    linear-gradient(to bottom, var(--blueprint-line) 1px, transparent 1px),
    linear-gradient(to right, var(--blueprint-line) 1px, transparent 1px),
    radial-gradient(ellipse at 50% 48%, var(--portal-accent-soft), transparent 64%);
  background-size: 28px 28px, 28px 28px, auto;
  border: 1px solid var(--portal-border);
  border-radius: 5px;
  pointer-events: none;
}

.auth-frame__blueprint::before,
.auth-frame__blueprint::after {
  position: absolute;
  width: 25px;
  height: 25px;
  content: '';
  border-color: var(--portal-accent);
  border-style: solid;
}

.auth-frame__blueprint::before {
  inset: 0 auto auto 0;
  border-width: 2px 0 0 2px;
}

.auth-frame__blueprint::after {
  inset: auto 0 0 auto;
  border-width: 0 2px 2px 0;
}

.auth-frame__blueprint-core {
  display: grid;
  width: 46%;
  max-width: 210px;
  aspect-ratio: 1;
  place-items: center;
  border: 1px dashed color-mix(in srgb, var(--portal-accent) 55%, transparent);
  border-radius: 50%;
}

.auth-frame__blueprint-core::before,
.auth-frame__blueprint-core::after {
  grid-area: 1 / 1;
  aspect-ratio: 1;
  content: '';
  transform: rotate(45deg);
}

.auth-frame__blueprint-core::before {
  width: 55%;
  border: 1px solid color-mix(in srgb, var(--portal-accent) 72%, transparent);
  box-shadow: inset 0 0 24px var(--portal-accent-soft);
}

.auth-frame__blueprint-core::after {
  width: 12%;
  background: var(--portal-accent);
  box-shadow: 0 0 22px color-mix(in srgb, var(--portal-accent) 52%, transparent);
}

.auth-frame__blueprint-sweep {
  position: absolute;
  inset: 0 1px auto;
  height: 24%;
  background: linear-gradient(180deg, var(--portal-accent) 1px, transparent 100%);
  opacity: 0;
}

.auth-frame__blueprint-orbit {
  position: absolute;
  width: 63%;
  max-width: 286px;
  aspect-ratio: 1;
  border-radius: 50%;
  background: conic-gradient(
    from 32deg,
    transparent 19%, color-mix(in srgb, var(--portal-accent) 76%, transparent) 23% 27%, transparent 31% 62%,
    color-mix(in srgb, var(--portal-accent) 62%, transparent) 67% 74%, transparent 79%
  );
  mask-image: radial-gradient(closest-side, transparent 93%, #000 95% 98%, transparent);
  opacity: .68;
  pointer-events: none;
}

html[data-portal-theme='tech'] .auth-frame__signature > span {
  color: var(--portal-accent);
  font-size: clamp(23px, 2.3vw, 32px);
  font-weight: 650;
  letter-spacing: .07em;
}
html[data-portal-theme='tech'] .auth-frame--featured .auth-frame__signature > span {
  font-size: clamp(38px, 4.8vw, 67px);
}

html[data-portal-theme='tech'] .auth-frame__heading {
  position: relative;
  padding-top: 19px;
  border-top: 1px solid var(--portal-border);
}

html[data-portal-theme='tech'] .auth-frame__heading::before {
  position: absolute;
  top: -1px;
  left: 0;
  width: 50px;
  height: 2px;
  content: '';
  background: var(--portal-accent);
}

.auth-frame.auth-frame--featured .auth-frame__heading {
  padding: 0 0 15px;
  border-top: 0;
  border-bottom: 1px solid var(--portal-border);
}

html[data-portal-theme='tech'] .auth-frame--featured .auth-frame__heading::before {
  inset-block: auto -1px;
}

@media (prefers-reduced-motion: no-preference) {
  .auth-frame__replay {
    transition: background-color 160ms ease, border-color 160ms ease, scale 180ms var(--portal-motion-ease, ease-out);
  }
  .auth-frame__replay:active { scale: .95; }
  .auth-frame__replay .is-replayed {
    animation: auth-replay-turn 500ms var(--portal-motion-ease, ease-out);
  }

  .auth-frame__heading {
    animation: auth-title-settle 570ms var(--portal-motion-ease, ease-out) backwards;
  }

  .auth-frame__caption {
    animation: auth-title-settle 630ms var(--portal-motion-ease, ease-out) 220ms backwards;
  }

  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .auth-frame__heading { position: relative; }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .auth-frame__heading::after {
    position: absolute;
    inset: auto 0 -1px;
    height: 1px;
    background: linear-gradient(90deg, var(--portal-accent), transparent 86%);
    content: '';
    transform-origin: left;
    animation: auth-title-rule 950ms var(--portal-motion-ease, ease-out) 140ms backwards;
    pointer-events: none;
  }

  html[data-portal-theme='tech'] .auth-frame__heading::before {
    animation: auth-title-rule 650ms var(--portal-motion-ease, ease-out) 100ms backwards;
    transform-origin: left;
  }

  html[data-portal-theme='tech'] .auth-frame__blueprint::before,
  html[data-portal-theme='tech'] .auth-frame__blueprint::after {
    animation: auth-corner-set 630ms var(--portal-motion-ease, ease-out) backwards;
  }

  html[data-portal-theme='tech'] .auth-frame__blueprint-sweep {
    animation: auth-blueprint-sweep 2.65s cubic-bezier(.3, .1, .3, 1) 140ms 3 both;
  }

  html[data-portal-theme='tech'] .auth-frame__blueprint-core {
    animation: auth-blueprint-lock 750ms cubic-bezier(.22, .72, .32, 1) 240ms backwards;
  }

  html[data-portal-theme='tech'] .auth-frame--featured .auth-frame__blueprint-sweep {
    animation: auth-blueprint-sweep 3.9s cubic-bezier(.3, .1, .3, 1) 120ms infinite both;
  }
  html[data-portal-theme='tech'] .auth-frame__blueprint-orbit {
    animation: auth-blueprint-orbit 9s linear 680ms infinite both;
  }

  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .auth-frame__landscape {
    animation: auth-ink-unroll 1.15s var(--portal-motion-ease, ease-out) backwards;
  }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .auth-frame__mist {
    animation: auth-mist-cross 11s ease-in-out 620ms 3 alternate both;
  }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .auth-frame--featured .auth-frame__mist {
    animation: auth-mist-cross 8.6s ease-in-out 430ms infinite alternate both;
  }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .auth-frame__glisten {
    animation: auth-glisten-cross 7.4s ease-in-out 1.15s infinite alternate both;
  }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .auth-frame__art {
    animation: auth-branch-set 950ms var(--portal-motion-ease, ease-out) 80ms backwards;
    transform-origin: left 85%;
  }

  .auth-frame:has(.auth-frame__body :is(input, select, textarea):focus) .auth-frame__scene:not(.is-replaying) .auth-frame__ambient,
  .auth-frame--ambient-paused .auth-frame__scene:not(.is-replaying) .auth-frame__ambient,
  .auth-frame.auth-frame--hidden .auth-frame__scene .auth-frame__ambient {
    animation-play-state: paused;
  }
  .auth-frame .auth-frame__scene.is-replaying .auth-frame__ambient {
    animation-iteration-count: 1;
  }

  @media (hover: hover) and (pointer: fine) {
    .auth-frame__scene { transition: translate 430ms var(--portal-motion-ease, ease-out); }
    .auth-frame__scene:hover { translate: 5px -4px; }
  }
}

@keyframes auth-replay-turn {
  from { rotate: -88deg; }
}

@keyframes auth-title-settle {
  from { opacity: .34; translate: 0 15px; }
}

@keyframes auth-title-rule {
  from { opacity: 0; scale: .06 1; }
}

@keyframes auth-corner-set {
  from { opacity: .12; scale: .45; }
}

@keyframes auth-blueprint-sweep {
  0%, 7% { opacity: 0; transform: translateY(-25%); }
  24% { opacity: .52; }
  66% { opacity: .28; }
  80%, 100% { opacity: 0; transform: translateY(420%); }
}

@keyframes auth-blueprint-lock {
  from { opacity: .22; transform: rotate(-9deg) scale(.9); }
  75% { opacity: 1; transform: rotate(0) scale(1.035); }
  to { opacity: 1; transform: rotate(0) scale(1); }
}

@keyframes auth-blueprint-orbit {
  from { rotate: -38deg; opacity: .52; }
  35% { opacity: .88; }
  to { rotate: 322deg; opacity: .52; }
}

@keyframes auth-ink-unroll {
  from { opacity: .11; translate: 0 22px; clip-path: inset(0 26% 57% 0); }
  to { opacity: .86; translate: 0 0; clip-path: inset(0); }
}

@keyframes auth-mist-cross {
  from { opacity: .28; translate: -7% 9%; }
  to { opacity: .79; translate: 7% -11%; }
}

@keyframes auth-glisten-cross {
  from { opacity: .14; translate: -28% 3%; }
  44% { opacity: .67; }
  to { opacity: .25; translate: 78% -6%; }
}

@keyframes auth-branch-set {
  from { opacity: .12; rotate: -4deg; translate: -16px 11px; }
}

@media (max-width: 850px) {
  .auth-frame { display: block; }
  .auth-frame__edition {
    position: absolute;
    inset: 8px 0 auto auto;
    width: min(34vw, 155px);
    height: 125px;
    pointer-events: none;
  }
  .auth-frame__art,
  .auth-frame__caption { display: none; }
  .auth-frame__landscape {
    inset: 0 0 auto auto;
    width: 100%;
    height: 98px;
    object-position: right 68%;
    mask-image: linear-gradient(90deg, transparent, #000 66%), linear-gradient(0deg, transparent, #000 65%);
  }
  .auth-frame__mist {
    inset: 18px 0 auto;
    height: 76px;
  }
  html[data-portal-theme='tech'] .auth-frame__blueprint {
    inset: 4px 12px auto auto;
    width: min(86px, 100% - 14px);
    opacity: .58;
    background-size: 15px 15px, 15px 15px, auto;
  }
  html[data-portal-theme='tech'] .auth-frame__blueprint::before,
  html[data-portal-theme='tech'] .auth-frame__blueprint::after {
    width: 12px;
    height: 12px;
  }
  .auth-frame__body {
    position: relative;
    width: min(var(--auth-form-width), 100% - 32px);
    margin-inline: auto;
    padding-block: clamp(36px, 6svh, 65px) 56px;
  }

  .auth-frame--featured .auth-frame__edition {
    position: relative;
    inset: auto;
    width: 100%;
    height: clamp(116px, 29vw, 176px);
    border-block-end: 1px solid var(--portal-border);
  }
  .auth-frame--featured .auth-frame__caption {
    display: block;
    max-width: 72%;
    padding: 18px 17px 15px;
  }
  .auth-frame--featured .auth-frame__signature > span { font-size: clamp(31px, 7.8vw, 46px); }
  .auth-frame--featured .auth-frame__caption p { font-size: 13px; }
  .auth-frame--featured .auth-frame__landscape {
    inset: 0 0 auto;
    height: 100%;
    object-position: 71% 65%;
    mask-image: linear-gradient(90deg, transparent 10%, #000 60%);
  }
  .auth-frame--featured .auth-frame__mist { inset: 11% 0 0; height: auto; }
  html[data-portal-theme='tech'] .auth-frame--featured .auth-frame__blueprint {
    inset: -13px -6px auto auto;
    width: min(59%, 320px);
    aspect-ratio: 1.55;
    opacity: .84;
    background-size: 20px 20px, 20px 20px, auto;
    mask-image: linear-gradient(90deg, transparent, #000 31%);
  }
  html[data-portal-theme='tech'] .auth-frame--featured .auth-frame__signature > span {
    font-size: clamp(29px, 7.1vw, 41px);
  }
  .auth-frame--featured .auth-frame__body,
  html[data-portal-theme='tech'] .auth-frame--featured .auth-frame__body {
    width: min(570px, 100% - 34px);
    margin: 0 auto;
    padding: 24px 0 42px;
    background: transparent;
    border: 0;
    border-radius: 0;
    box-shadow: none;
  }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .auth-frame--featured .auth-frame__body { background-image: none; }
  .auth-frame--featured .auth-frame__heading { margin-bottom: 22px; }
  .auth-frame--featured .auth-frame__heading h1 { font-size: clamp(41px, 11vw, 52px); }
  .auth-frame--featured .auth-frame__heading p { font-size: 15px; }
}
.auth-download {
  display: flex;
  align-items: center;
  justify-content: space-between;
  flex-wrap: wrap;
  border-top: 1px solid var(--portal-border);
  margin-top: 16px;
  padding-top: 8px;
  font-size: 14px;
  color: var(--portal-muted);
}
@media (max-width: 767px) {
  .auth-frame :deep(input:not([type='checkbox'])) { font-size: 16px; }
  .auth-frame :deep(.login-form__password-toggle) { min-width: 44px; min-height: 44px; }
}

/* 手机与横屏 WebView 共用正常文档流，键盘出现时从页首滚动。 */
html .site-layout .auth-frame.auth-frame--mobile {
  --auth-surface: var(--card-elevated, var(--portal-surface));
  display: block;
  min-height: calc(100dvh - var(--screen-nav-height));
  width: 100%;
  padding: 0;
  background: var(--auth-surface);
  font-family: var(--screen-font-sans);
}
html[data-resolved-appearance='dark'] .site-layout .auth-frame--mobile { --auth-surface: #111317; }
html .site-layout .auth-frame--mobile .auth-frame__edition { display: none; }
html .site-layout .auth-frame.auth-frame--mobile .auth-frame__body {
  display: flex;
  flex-direction: column;
  width: 100%;
  min-height: inherit;
  margin: 0;
  padding: clamp(18px, 4dvh, 40px) max(20px, (100% - 500px) / 2) calc(14px + env(safe-area-inset-bottom, 0px));
  background: var(--auth-surface);
  border: 0;
  border-radius: 0;
  box-shadow: none;
}
html .site-layout .auth-frame.auth-frame--mobile .auth-frame__heading {
  display:grid;
  grid-template-columns:auto minmax(0, 1fr);
  gap:8px 12px;
  align-items:center;
  margin-bottom:24px;
  padding:0;
  border:0;
  text-align:start;
}
.auth-frame.auth-frame--mobile .auth-frame__heading::before { display:none; }
.auth-frame.auth-frame--mobile .auth-frame__heading h1 { font:700 27px/1.28 var(--screen-font-sans); }
.auth-frame.auth-frame--mobile .auth-frame__heading p { grid-column:1/-1; margin:0; font-size:14px; line-height:1.55; }
.auth-frame--mobile .auth-frame__policies { margin-top:auto; padding-top:8px; }
.auth-frame--mobile :deep(.login-form--prominent) { margin-bottom:16px; }
.auth-frame--mobile :deep(.social-sign-in__waiting) { justify-content:center; flex-wrap:wrap; text-align:center; }

html[data-portal-theme='porcelain'] .auth-frame__scene--porcelain {
  background: linear-gradient(#f2edff 15%,transparent 58%),url('/images/portal-sky.webp') 95% bottom / auto 78% no-repeat,#f2edff;
}
html[data-portal-theme='porcelain'] .auth-frame__body { border-radius: 22px; }


@media(min-width:900px){
  html[data-portal-theme='porcelain'] .auth-frame .auth-frame__edition .auth-frame__caption { position:absolute; inset: 6% auto auto 0; padding: 22px clamp(36px, 6vw, 100px); color: #22233f; }
  html[data-portal-theme='porcelain'] .auth-frame__edition .auth-frame__caption p { color:#474764; }
}
</style>
