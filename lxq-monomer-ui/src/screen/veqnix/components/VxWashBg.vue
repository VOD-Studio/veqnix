<template>
  <div v-if="!disabled" class="vx-wash" aria-hidden="true"
       :class="[scene, { dark: theme.isDark, still: theme.ambientPaused || theme.washPaused || theme.solidGlass }]">
    <div class="env"><div class="ribbon"></div><div class="prism"></div></div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import { useVeqnixThemeStore } from '../store/veqnixTheme'

defineProps({ disabled: Boolean })
const theme = useVeqnixThemeStore()
const route = useRoute()
const scene = computed(() => {
  if (route.path === '/') return 'm-home'
  if (route.path === '/chat') return Object.keys(route.query).length ? 'm-chat' : 'm-inbox'
  if (route.path.startsWith('/forum')) return 'm-forum'
  if (route.path === '/me') return 'm-me'
  return ''
})
</script>

<style scoped>
.vx-wash { position: fixed; inset: 0; overflow: hidden; pointer-events: none; background: var(--bg); z-index: 0 }
.env { opacity: var(--lg-texture); filter: var(--lg-filter); isolation:isolate }
.env,.ribbon,.prism{position:absolute;inset:0;pointer-events:none}.env{z-index:0;overflow:hidden;background:linear-gradient(160deg,#eff9ff20,#e4eaff42 50%,#daf4ff40),url("/images/liquid/A2.jpg") center 10%/cover;}
.ribbon{inset:-18% -24% -20%;background:url("/images/liquid/A1.jpg") 48% center / cover;transform:rotate(22deg) scale(1.08);opacity:.8;filter:saturate(1.32)}
.prism{background:radial-gradient(ellipse at -3% 10%,#effbfffc 1%,#dff6ffb0 18%,transparent 51%),linear-gradient(170deg,#dfeeff12,#e0f2ff4a 40%,#d4e6ff27 75%,#e4faff88),url("/images/liquid/B1.jpg") 72% 10% / cover;background-blend-mode:normal,normal,screen;background-color:#99c8ff;mix-blend-mode:screen;opacity:.4}
.env:after{content:"";position:absolute;inset:0;background:radial-gradient(ellipse at 0 12%,#e0f8fff0,transparent 55%),linear-gradient(34deg,#b7eaff2e 10%,transparent 30%,#fdfdff2e 55%,transparent 70%),radial-gradient(ellipse at 96% 90%,#fff1f73d,transparent 38%);}
.dark .env{background:#0b1432 url("/images/liquid/C2.jpg") 52% 50%/cover}
.dark .ribbon{background-image:url("/images/liquid/C1.jpg");transform:rotate(-26deg) scale(1.03);background-position:54% center;mix-blend-mode:screen;opacity:.84}
.dark .env:after{background:linear-gradient(145deg,#080f2ba8,#01052e3d 37%,#040a27a1 70%,#08091c77)}
.dark .prism{background:radial-gradient(ellipse at 100% 27%,#5166ffb5,transparent 58%);opacity:.72}
.ribbon{inset:-18% -55% -20%}
.m-home .ribbon{transform:rotate(-18deg) scale(1.12);background-position:55% 61%;opacity:.94}
.m-chat .ribbon{transform:rotate(-35deg) scale(1.24);opacity:.60}
.m-inbox .ribbon{transform:rotate(44deg) scale(1.29);opacity:.75}
.m-forum .ribbon,.m-me .ribbon{transform:rotate(16deg) scale(1.28);background-position:38% 60%}
.dark .ribbon{opacity:.72}
@media (prefers-reduced-motion: no-preference) {
  .vx-wash:not(.still) .prism { animation: prism-light 22s ease-in-out infinite alternate }
}
@keyframes prism-light { to { transform: scale(1.025) } }
</style>
