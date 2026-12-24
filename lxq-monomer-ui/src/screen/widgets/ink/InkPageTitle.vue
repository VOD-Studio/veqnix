<template>
  <h1 class="ink-page-title">
    <span class="ink-page-title__words"><slot /></span>
    <InkSeal v-if="seal" class="ink-page-title__seal" :text="seal" :size="34" aria-hidden="true" />
  </h1>
</template>

<script setup>
import InkSeal from './InkSeal.vue'

defineProps({
  seal: { type: String, default: '' }
})
</script>

<style scoped>
.ink-page-title {
  display: flex;
  align-items: baseline;
  gap: 10px;
}

.ink-page-title__words { min-width: 0; overflow-wrap: anywhere; }

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .ink-page-title__words {
  color: var(--portal-text);
  font-family: var(--portal-brush, 'Ma Shan Zheng', 'STKaiti', 'KaiTi', var(--portal-serif));
  font-weight: 400;
}

.ink-page-title__seal {
  --screen-color-cinnabar: var(--portal-ember, #913d30);
  --screen-text-on-primary: #fffaf0;
  align-self: center;
  opacity: .93;
}

html[data-portal-theme='tech'] .ink-page-title__seal { display: none; }

@media (prefers-reduced-motion: no-preference) {
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .ink-page-title__seal {
    animation: page-seal-imprint 460ms cubic-bezier(.22, .72, .32, 1) 90ms backwards;
  }
}

@keyframes page-seal-imprint {
  from { opacity: 0; transform: rotate(-7deg) scale(1.26); }
  70% { opacity: .93; transform: rotate(-1.5deg) scale(.96); }
  to { opacity: .93; transform: rotate(-1.5deg) scale(1); }
}
</style>
