<template>
  <nav
    class="vx-tabbar-wrap mv"
    :class="{ 'is-mini': collapsed }"
    aria-label="主导航"
  >
    <!-- 展开态玻璃栏：固定尺寸，仅用 transform / opacity 切换，避免每帧触发布局重排与模糊重建 -->
    <VxGlass
      class="vx-tabbar-glass is-full mv"
      :class="{ 'is-hidden': collapsed }"
      :radius="32"
      :inert="collapsed || undefined"
    >
      <div class="vx-tabbar-full">
        <div
          class="vx-tabbar-lens mv"
          :class="{ 'is-moving': moving }"
          :style="lensStyle"
          aria-hidden="true"
        ></div>
        <a
          v-for="(item, idx) in items"
          :key="item.key"
          :href="item.path"
          class="vx-tab-btn"
          :class="{ 'is-active': idx === activeIndex }"
          :aria-current="idx === activeIndex ? 'page' : undefined"
          :aria-label="item.unread > 0 ? `${item.label}，${item.unread} 条未读` : item.label"
          @click.prevent="onTapTab(idx, item)"
        >
          <span class="vx-tab-icon-slot">
            <span class="vx-tab-icon-glass mv" :class="{ 'is-on': idx === activeIndex }">
              <VxGlassIcon v-if="item.key === 'forum'" :name="item.key" :size="30" />
              <VxTabIcon v-else :name="item.key" :size="24" />
            </span>
            <span class="vx-tab-icon-flat mv" :class="{ 'is-on': idx !== activeIndex }">
              <VxTabIcon :name="item.key" :size="24" />
            </span>
          </span>
          <span class="vx-tab-label">{{ item.label }}</span>
          <VxBadge v-if="item.unread > 0" :count="item.unread" class="vx-tab-badge" />
        </a>
      </div>
    </VxGlass>

    <!-- 收起态小岛：136 × 48，独立合成层，transform/opacity 切换 -->
    <VxGlass
      tag="button"
      type="button"
      class="vx-tabbar-glass is-mini-pill mv"
      :class="{ 'is-shown': collapsed }"
      :radius="24"
      :inert="!collapsed || undefined"
      :aria-label="`${currentItem.label}${currentItem.unread > 0 ? `，${currentItem.unread} 条未读` : ''}，点一下展开标签栏`"
      @click="onExpand"
    >
      <span class="vx-tabbar-mini-inner">
        <VxGlassIcon :name="currentItem.key" :size="28" />
        <span class="vx-mini-label">{{ currentItem.label }}</span>
        <VxBadge v-if="currentItem.unread > 0" :count="currentItem.unread" />
      </span>
    </VxGlass>
  </nav>
</template>

<script setup>
import { computed, onBeforeUnmount, ref, watch } from 'vue'
import VxGlass from './VxGlass.vue'
import VxGlassIcon from './VxGlassIcon.vue'
import VxTabIcon from './VxTabIcon.vue'
import VxBadge from './VxBadge.vue'

const props = defineProps({
  items: { type: Array, required: true }, // [{ key, label, path, unread }]
  activeIndex: { type: Number, default: 0 },
  collapsed: { type: Boolean, default: false }
})

const emit = defineEmits(['select', 'reselect', 'expand'])

const moving = ref(false)
let moveTimer = 0

watch(() => props.activeIndex, (next, prev) => {
  if (typeof prev !== 'number' || prev < 0 || next < 0 || next === prev) return
  moving.value = true
  clearTimeout(moveTimer)
  moveTimer = window.setTimeout(() => { moving.value = false }, 210)
})

onBeforeUnmount(() => clearTimeout(moveTimer))

const currentItem = computed(() => props.items[props.activeIndex] || props.items[0])

const lensStyle = computed(() => {
  const n = props.items.length || 5
  const idx = Math.max(0, Math.min(n - 1, props.activeIndex))
  const scaleX = moving.value ? (idx > 0 && idx < n - 1 ? 1.16 : 1.06) : 1
  const scaleY = moving.value ? 0.86 : 1
  return {
    width: `calc((100% - 10px) / ${n})`,
    transform: `translate3d(${idx * 100}%, 0, 0) scale(${scaleX}, ${scaleY})`
  }
})

function onTapTab(idx, item) {
  if (idx === props.activeIndex) emit('reselect', idx, item)
  else emit('select', idx, item)
}

function onExpand() {
  emit('expand')
}
</script>

<style scoped>
.vx-tabbar-wrap {
  position: fixed;
  left: 50%;
  bottom: calc(20px + var(--vx-safe-bottom, env(safe-area-inset-bottom, 0px)));
  transform: translate3d(-50%, 0, 0);
  z-index: 40;
  display: grid;
  place-items: center;
  width: min(342px, calc(100vw - 24px));
  height: 64px;
  pointer-events: none;
  font-family: var(--vx-font, inherit);
}

.vx-tabbar-wrap *,
.vx-tabbar-wrap *::before,
.vx-tabbar-wrap *::after {
  box-sizing: border-box;
}

.vx-tabbar-wrap button {
  margin: 0;
  padding: 0;
  border: 0;
  background: transparent;
  font-family: inherit;
  cursor: pointer;
  -webkit-tap-highlight-color: transparent;
}

.vx-tabbar-glass {
  grid-area: 1 / 1;
  transition: transform .42s var(--vx-ease-morph, cubic-bezier(.3, 1.25, .4, 1)), opacity .22s ease;
}

.vx-tabbar-glass.is-full {
  width: 100%;
  height: 64px;
  pointer-events: auto;
  opacity: 1;
  transform: scale(1);
}

.vx-tabbar-glass.is-full.is-hidden {
  opacity: 0;
  transform: scale(.72, .8);
  pointer-events: none;
}

.vx-tabbar-glass.is-mini-pill {
  width: 136px;
  height: 48px;
  opacity: 0;
  transform: scale(.82);
  pointer-events: none;
}

.vx-tabbar-glass.is-mini-pill.is-shown {
  opacity: 1;
  transform: scale(1);
  pointer-events: auto;
}

.vx-tabbar-full {
  position: relative;
  width: 100%;
  height: 100%;
  padding: 5px;
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  align-items: center;
}

.vx-tabbar-lens {
  position: absolute;
  left: 5px;
  top: 5px;
  height: 54px;
  border-radius: 27px;
  background: var(--lens);
  box-shadow: var(--lsh);
  pointer-events: none;
  will-change: transform;
  transition: transform .42s var(--vx-ease-lens, cubic-bezier(.3, 1.35, .45, 1));
}

.vx-tab-btn {
  position: relative;
  z-index: 1;
  height: 54px;
  min-width: 44px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2px;
  color: var(--off);
  text-decoration: none;
}

.vx-tab-btn.is-active {
  color: var(--on);
}

.vx-tab-icon-slot {
  position: relative;
  width: 30px;
  height: 30px;
  display: flex;
  align-items: center;
  justify-content: center;
}

.vx-tab-icon-glass {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  opacity: 0;
  transform: scale(.8);
  transition: opacity .22s ease, transform .38s var(--vx-ease-pop);
}

.vx-tab-icon-glass.is-on {
  opacity: 1;
  transform: scale(1);
}

.vx-tab-icon-flat {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  opacity: 0;
  transition: opacity .22s ease;
}

.vx-tab-icon-flat.is-on {
  opacity: 1;
}

.vx-tab-label {
  font-size: 11px;
  line-height: 14px;
  font-weight: 600;
}

.vx-tab-badge {
  position: absolute;
  top: 1px;
  right: 8px;
}

.vx-tabbar-mini-inner {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  width: 100%;
  height: 100%;
}

.vx-mini-label {
  font-size: 16px;
  line-height: 22px;
  font-weight: 600;
  color: var(--ink);
}
</style>
