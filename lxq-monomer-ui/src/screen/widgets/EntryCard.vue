<template>
  <!-- 门户功能入口卡：白底发丝边 + tint 图标块 + 状态徽标 + chevron（T4 新建，HR 工作台可复用） -->
  <router-link :to="to" class="entry-card fx-card-activate" :class="fxClass">
    <span class="fx-card__beam" aria-hidden="true"><i></i></span>
    <span class="fx-card__spot" aria-hidden="true"></span>
    <span class="entry-card__top">
      <span class="entry-card__icon" :class="{ 'entry-card__icon--violet': tone === 'violet' }">
        <AppIcon :name="icon" :size="18" />
        <span v-if="fxClass === 'fx-signal-bars'" class="entry-card__signal-bars" aria-hidden="true">
          <i></i><i></i><i></i>
        </span>
      </span>
      <span class="fx-card__arrow">
        <AppIcon name="arrow-right" :size="15" class="entry-card__chevron" />
      </span>
    </span>
    <span class="entry-card__title">
      <span class="entry-card__title-wrap">
        {{ title }}
        <svg class="entry-card__brush" viewBox="0 0 100 8" preserveAspectRatio="none" aria-hidden="true">
          <path d="M 2 4 Q 32 1 65 5 T 98 4" />
        </svg>
      </span>
      <span v-if="badge" class="entry-card__badge">{{ badge }}</span>
    </span>
    <span class="entry-card__desc">{{ desc }}</span>
    <span v-if="fxClass === 'fx-radar-sweep'" class="entry-card__radar" aria-hidden="true"><i></i></span>
    <span v-if="fxClass === 'fx-bubble-pop'" class="entry-card__bubbles" aria-hidden="true">
      <i></i><i></i><i></i>
    </span>
    <svg v-if="fxClass === 'fx-ants'" class="entry-card__ants" viewBox="0 0 180 8"
         preserveAspectRatio="none" aria-hidden="true">
      <path pathLength="180" d="M1 4H179" />
    </svg>
  </router-link>
</template>

<script setup>
import AppIcon from '@/screen/shared/ui/AppIcon.vue'

defineProps({
  to: { type: [String, Object], required: true },
  icon: { type: String, required: true },
  title: { type: String, required: true },
  desc: { type: String, default: '' },
  badge: { type: [String, Number], default: '' },
  fxClass: {
    type: String,
    default: '',
    validator: v => ['', 'fx-quantum-pulse', 'fx-signal-bars', 'fx-radar-sweep',
      'fx-dial-halo', 'fx-ants', 'fx-target-rings', 'fx-bubble-pop', 'fx-badge-glow'].includes(v)
  },
  /** neutral：中性灰图标块（默认）；violet：品牌紫图标块（仅 AI/身份性入口） */
  tone: { type: String, default: 'neutral', validator: v => ['neutral', 'violet'].includes(v) }
})
</script>

<style scoped>
.entry-card {
  position: relative;
  display: flex;
  flex-direction: column;
  padding: 18px 20px 16px;
  color: var(--screen-text-primary);
  background-color: var(--screen-bg-card);
  background-image: var(--screen-paper-noise);
  border: 1px solid var(--screen-border-hairline);
  border-radius: var(--screen-radius-md);
  transition: border-color var(--screen-transition-normal),
    transform var(--screen-transition-normal),
    box-shadow var(--screen-transition-normal);
}

/* 科技态装饰层由 tech-fx.css 显示；水墨默认态不占布局、不露 SVG。 */
.fx-card__beam,
.fx-card__spot,
.entry-card__signal-bars,
.entry-card__radar,
.entry-card__bubbles,
.entry-card__ants {
  display: none;
}

.entry-card:hover {
  border-color: var(--screen-border-hover);
  transform: translateY(-3px);
  /* 卡片边缘晕开一圈多层水墨柔雾 */
  box-shadow: var(--screen-shadow-ink-halo);
}
.entry-card__top {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.entry-card__icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 36px;
  height: 36px;
  color: var(--screen-text-primary);
  background: var(--screen-bg-soft);
  border-radius: 12px;
}

.entry-card__icon--violet {
  color: var(--screen-color-violet);
  background: var(--screen-color-violet-soft);
}

.entry-card__chevron {
  color: var(--screen-text-muted);
  transition: color var(--screen-transition-fast);
}

.fx-card__arrow {
  display: inline-flex;
  transition: transform var(--screen-transition-fast);
}

/* hover 时尾部箭头变朱砂色并微移 */
.entry-card:hover .fx-card__arrow {
  transform: translateX(3px);
}

.entry-card:hover .entry-card__chevron {
  color: var(--screen-color-cinnabar);
}
.entry-card__title {
  display: flex;
  align-items: center;
  gap: 8px;
  margin-top: 14px;
  font-size: 15px;
  font-weight: 600;
}

.entry-card__title-wrap {
  position: relative;
  display: inline-block;
}

/* 飞白毛笔笔触下划线 */
.entry-card__brush {
  position: absolute;
  bottom: -3px;
  left: 0;
  width: 100%;
  height: 6px;
  pointer-events: none;
  overflow: visible;
}

.entry-card__brush path {
  fill: none;
  stroke: var(--screen-color-cinnabar);
  stroke-width: 2.2;
  stroke-linecap: round;
  stroke-dasharray: 100;
  stroke-dashoffset: 100;
  opacity: 0;
  transition: stroke-dashoffset 0.38s cubic-bezier(0.22, 1, 0.36, 1), opacity 0.25s ease;
}

.entry-card:hover .entry-card__brush path {
  stroke-dashoffset: 0;
  opacity: 0.85;
}
.entry-card__badge {
  padding: 1px 8px;
  color: var(--screen-text-secondary);
  background: var(--screen-bg-soft);
  border-radius: var(--screen-radius-pill);
  font-size: 11px;
  font-weight: 500;
  white-space: nowrap;
}

.entry-card__desc {
  margin-top: 6px;
  color: var(--screen-text-secondary);
  font-size: 13px;
  line-height: 1.6;
}
</style>
