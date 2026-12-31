<template>
  <header ref="header" class="forum-masthead" :class="{ 'has-atmosphere': ambient }">
    <div class="page-container forum-masthead__inner">
      <YunduArt v-if="yundu" scene="pavilion" class="yd-forum-pavilion" />
      <template v-else>
        <span class="forum-masthead__art" aria-hidden="true"></span>
        <span class="forum-masthead__air" aria-hidden="true"><i></i></span>
      </template>
      <div class="forum-masthead__heading">
        <h1 class="forum-masthead__title">
          云端漫谈<span class="forum-masthead__point" aria-hidden="true">.</span>
          <CloudGlyph v-if="!inApp && theme.isCloud" name="forum" :size="43" />
          <span class="forum-masthead__seal" aria-hidden="true"><InkSeal text="谈" :size="34" /></span>
        </h1>
        <p>分享见闻，展开讨论。</p>
      </div>
      <div class="forum-masthead__action">
        <slot name="action" />
      </div>
    </div>
  </header>
</template>

<script setup>
import { ref } from 'vue'
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import { inApp } from '@/screen/shared/native'
import { useThemeStore } from '@/screen/app/store/theme'
import CloudGlyph from '@/screen/widgets/CloudGlyph.vue'
import { useContentAtmosphere } from '@/screen/features/content-motion/useContentAtmosphere'
import InkSeal from '@/screen/widgets/ink/InkSeal.vue'

const header = ref(null)
const yundu = useYundu()
const theme = useThemeStore()
const { ambient } = useContentAtmosphere(header)
</script>

<style scoped>
.forum-masthead__inner {
  position: relative;
  isolation: isolate;
  display: flex;
  justify-content: space-between;
  align-items: end;
  gap: 20px;
  max-width: 980px;
  padding-block: clamp(44px, 7vw, 96px) 28px;
}

.forum-masthead__heading {
  display: grid;
  gap: 12px;
  min-width: 0;
}

.forum-masthead__title {
  color: var(--portal-text, var(--screen-text-primary));
  font-family: var(--portal-serif, var(--screen-font-serif));
  font-size: clamp(38px, 6vw, 70px);
  font-weight: 680;
  letter-spacing: -.045em;
  line-height: 1.08;
}

.forum-masthead__point { color: var(--portal-accent, var(--screen-color-accent)); margin-inline-start: 4px; }
.forum-masthead__seal { display: none; }
.forum-masthead__heading p { color: var(--portal-muted, var(--screen-text-secondary)); font-size: 15px; }

.forum-masthead__action { flex: 0 0 auto; }

.forum-masthead__art {
  position: absolute;
  inset: 0 0 3px auto;
  z-index: -1;
  width: min(65%, 600px);
  pointer-events: none;
}

.forum-masthead__air {
  position: absolute;
  z-index: -1;
  inset: 5% 0 1% auto;
  width: min(72%, 660px);
  overflow: clip;
  pointer-events: none;
  mask-image: radial-gradient(ellipse at 63% 60%, #000 20%, transparent 73%);
}
.forum-masthead__air i {
  position: absolute;
  inset: 18% 3% auto auto;
  width: 70%;
  height: 27%;
  background: radial-gradient(ellipse at center, #fff9e9d9, #e3d7ba67 55%, transparent 76%);
  opacity: 0;
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .forum-masthead__art {
  background: url('/images/lxq-ink-landscape.webp') right 78% / cover no-repeat;
  mask-image: radial-gradient(ellipse 49% 58% at 51% 54%, #000 28%, transparent 100%);
  opacity: .42;
}

html[data-portal-theme='tech'] .forum-masthead__art {
  background:
    repeating-linear-gradient(90deg, transparent 0 29px, color-mix(in srgb, var(--portal-accent) 12%, transparent) 30px 31px),
    repeating-linear-gradient(0deg, transparent 0 29px, color-mix(in srgb, var(--portal-accent) 11%, transparent) 30px 31px),
    radial-gradient(ellipse at 68% 58%, var(--portal-accent-soft), transparent 72%);
  mask-image: radial-gradient(ellipse at 72% 55%, #000 12%, transparent 76%);
}
html[data-portal-theme='tech'] .forum-masthead__air i {
  height: 12%;
  background:
    linear-gradient(0deg, transparent 45%, #81eef497 47% 53%, transparent 55%),
    linear-gradient(90deg, transparent 20%, #52c8db56 62%, transparent 92%);
  mask-image: linear-gradient(90deg, transparent, #000 25% 78%, transparent);
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .forum-masthead__title {
  display: flex;
  align-items: center;
  gap: 9px;
  font-family: var(--portal-calligraphy, 'KaiTi', 'STKaiti', 'Kaiti SC', var(--portal-serif));
  font-weight: 650;
  letter-spacing: -.035em;
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .forum-masthead__point { display: none; }
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .forum-masthead__seal {
  display: inline-flex;
  flex: none;
  transform: rotate(3deg);
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .forum-masthead__heading p { border-inline-start: 1px solid var(--portal-accent); padding-inline-start: 9px; }

html[data-portal-theme='tech'] .forum-masthead__title {
  font-family: var(--portal-sans);
  letter-spacing: -.06em;
}

html[data-portal-theme='tech'] .forum-masthead__point {
  display: inline-block;
  width: .17em;
  height: .17em;
  margin-inline-start: .18em;
  color: transparent;
  background: var(--portal-accent);
  clip-path: polygon(0 0, 100% 0, 100% 100%, 35% 100%, 0 65%);
}

@media (prefers-reduced-motion: no-preference) {
  .forum-masthead.has-atmosphere .forum-masthead__air i {
    animation: forum-fog-drift 11s linear infinite;
  }
  html[data-portal-theme='tech'] .forum-masthead.has-atmosphere .forum-masthead__air i {
    animation-name: forum-grid-pulse;
    animation-duration: 9s;
  }

  .forum-masthead__heading,
  .forum-masthead__action {
    animation: forum-heading-in 480ms var(--portal-motion-ease, ease-out) backwards;
  }

  .forum-masthead__action { animation-delay: 100ms; }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .forum-masthead__seal {
    animation: forum-seal-print 420ms var(--portal-motion-ease, ease-out) 120ms backwards;
  }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .forum-masthead__art {
    animation: forum-paper-landscape-in 620ms var(--portal-motion-ease, ease-out);
  }
  html[data-portal-theme='tech'] .forum-masthead__point {
    animation: forum-index-register 330ms ease-out 120ms backwards;
  }

  @keyframes forum-heading-in {
    from { opacity: .26; transform: translateY(13px); }
    to { opacity: 1; transform: translateY(0); }
  }

  @keyframes forum-seal-print {
    from { opacity: 0; transform: translateY(-7px) scale(1.12) rotate(-3deg); }
    62% { opacity: 1; transform: translateY(0) scale(.95) rotate(3deg); }
    to { opacity: 1; transform: translateY(0) scale(1) rotate(3deg); }
  }

  @keyframes forum-index-register {
    from { opacity: 0; transform: scaleX(.1); }
    62% { opacity: 1; transform: scaleX(1); }
    79% { opacity: .6; }
    to { opacity: 1; }
  }

  @keyframes forum-paper-landscape-in {
    from { opacity: 0; transform: translateX(-6px); }
    to { opacity: .42; transform: translateX(0); }
  }
  @keyframes forum-fog-drift {
    0% { opacity: 0; translate: 26% 7%; }
    13% { opacity: .86; }
    38% { opacity: .58; }
    58%, 100% { opacity: 0; translate: -45% -16%; }
  }
  @keyframes forum-grid-pulse {
    0% { opacity: 0; translate: -38% -30%; scale: .44 1; }
    6% { opacity: .9; }
    25% { opacity: .7; }
    43%, 100% { opacity: 0; translate: 38% 45%; scale: 1 1; }
  }
}

@media (max-width: 520px) {
  .forum-masthead__inner { align-items: start; flex-direction: column; gap: 16px; padding-bottom: 22px; }
}
</style>
