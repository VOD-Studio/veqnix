<template>
  <div class="empty-state" role="status">
    <div class="empty-state__icon" aria-hidden="true">
      <slot name="icon">
        <YunduArt v-if="yundu" scene="boats" class="empty-state__boats" />
        <ListBadgeIcon v-else-if="inApp && phone" name="assistant" />
        <AppIcon v-else class="empty-state__default" name="info" :size="44" :stroke-width="1.5" />
      </slot>
    </div>
    <p class="empty-state__title">{{ title }}</p>
    <p v-if="description" class="empty-state__description">{{ description }}</p>
    <div v-if="$slots.action" class="empty-state__action">
      <slot name="action" />
    </div>
  </div>
</template>

<script setup>
import AppIcon from './AppIcon.vue'
import ListBadgeIcon from './ListBadgeIcon.vue'
import { inApp } from '@/screen/shared/native'
import { useMediaQuery } from '@vueuse/core'

import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import { useYundu } from '@/screen/shared/theme/yundu'

const yundu = useYundu()
const phone = useMediaQuery('(max-width: 767px)')

// 空状态规范（设计文档 §6）：必须回答"这里为什么是空的"+"接下来可以做什么"
defineProps({
  title: { type: String, default: '暂无数据' },
  description: { type: String, default: '' }
})
</script>

<style scoped>
.empty-state {
  display: flex;
  flex-direction: column;
  align-items: center;
  padding: var(--screen-space-xl) var(--screen-space-md);
  text-align: center;
}

.empty-state__icon {
  color: var(--screen-text-placeholder);
  margin-bottom: var(--screen-space-md);
}

.empty-state__title {
  font-size: var(--screen-font-md);
  color: var(--screen-text-regular);
}

.empty-state__description {
  margin-top: var(--screen-space-sm);
  font-size: var(--screen-font-sm);
  color: var(--screen-text-secondary);
}

.empty-state__action {
  margin-top: var(--screen-space-lg);
}

@media (max-width: 767px) {
  html.portal-shell[data-app-input] .empty-state {
    & .empty-state__icon {
      display: grid;
      place-items: center;
      min-width: 78px;
      min-height: 78px;
      color: var(--brand);
      background: radial-gradient(ellipse, var(--glass-card-bg) 16%, var(--brand-soft) 54%, transparent 72%);
      filter: drop-shadow(0 5px 8px var(--ark-bloom-cool));
      & .list-badge-icon { width: 56px; height: 56px; }
    }
    & .empty-state__title { font: 650 16px/1.5 var(--ark-sans); color: var(--ink); }
    & .empty-state__description { color: var(--ink3); line-height: 1.65; }
  }
}
</style>
