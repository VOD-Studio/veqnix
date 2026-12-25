<template>
  <nav
    class="vx-tabbar-wrap mv"
    :class="{ 'is-mini': collapsed }"
    aria-label="主导航"
  >
    <VxGlass
      class="vx-tabbar-glass mv"
      :class="{ 'is-mini': collapsed }"
      :radius="collapsed ? 24 : 32"
    >
      <!-- 展开态：5 个标签 + 液态滑块 -->
      <div
        class="vx-tabbar-full mv"
        :class="{ 'is-hidden': collapsed }"
        :inert="collapsed || undefined"
      >
        <div
          class="vx-tabbar-lens mv"
          :class="{ 'is-moving': moving }"
          :style="lensStyle"
          aria-hidden="true"
        ></div>
        <button
          v-for="(item, idx) in items"
          :key="item.key"
          type="button"
          class="vx-tab-btn"
          :class="{ 'is-active': idx === activeIndex }"
          :aria-current="idx === activeIndex ? 'page' : undefined"
          :aria-label="item.unread > 0 ? `${item.label}，${item.unread} 条未读` : item.label"
          @click="onTapTab(idx, item)"
        >
          <span class="vx-tab-icon-slot">
            <span class="vx-tab-icon-glass mv" :class="{ 'is-on': idx === activeIndex }">
              <VxGlassIcon :name="item.key" :size="30" />
            </span>
            <span class="vx-tab-icon-flat mv" :class="{ 'is-on': idx !== activeIndex }">
              <VxTabIcon :name="item.key" :size="24" />
            </span>
          </span>
          <span class="vx-tab-label">{{ item.label }}</span>
          <VxBadge v-if="item.unread > 0" :count="item.unread" class="vx-tab-badge" />
        </button>
      </div>

      <!-- 收起态小岛：136 × 48 -->
      <button
        type="button"
        class="vx-tabbar-mini mv"
        :class="{ 'is-shown': collapsed }"
        :inert="!collapsed || undefined"
        :aria-label="`${currentItem.label}${currentItem.unread > 0 ? `，${currentItem.unread} 条未读` : ''}，点一下展开标签栏`"
        @click="onExpand"
      >
        <VxGlassIcon :name="currentItem.key" :size="28" />
        <span class="vx-mini-label">{{ currentItem.label }}</span>
        <VxBadge v-if="currentItem.unread > 0" :count="currentItem.unread" />
      </button>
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

watch(() => props.activeIndex, () => {
  moving.value = true
  clearTimeout(moveTimer)
  moveTimer = window.setTimeout(() => { moving.value = false }, 200)
})

onBeforeUnmount(() => clearTimeout(moveTimer))

const currentItem = computed(() => props.items[props.activeIndex] || props.items[0])

const lensStyle = computed(() => {
  const n = props.items.length || 5
  const pad = 5
  const idx = Math.max(0, Math.min(n - 1, props.activeIndex))
  const slotW = `(100% - ${pad * 2}px) / ${n}`
  const baseLeft = `${pad}px + (${slotW}) * ${idx}`
  const expand = moving.value && idx > 0 && idx < n - 1 ? 8 : 0
  return {
    left: `calc(${baseLeft} - ${expand}px)`,
    width: `calc(${slotW} + ${expand * 2}px)`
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
  bottom: calc(20px + var(--vx-safe-bottom));
  transform: translateX(-50%);
  z-index: 40;
  transition: bottom .46s var(--vx-ease-morph);
}

.vx-tabbar-wrap.is-mini {
  bottom: calc(22px + var(--vx-safe-bottom));
}

.vx-tabbar-glass {
  width: min(342px, calc(100vw - 24px));
  height: 64px;
  transition:
    width .46s var(--vx-ease-morph),
    height .46s var(--vx-ease-morph),
    border-radius .46s var(--vx-ease-morph);
}

.vx-tabbar-glass.is-mini {
  width: 136px;
  height: 48px;
}

.vx-tabbar-full {
  position: relative;
  width: 100%;
  height: 100%;
  padding: 5px;
  display: grid;
  grid-template-columns: repeat(5, 1fr);
  align-items: center;
  transition: opacity .2s ease, transform .4s var(--vx-ease-morph);
}

.vx-tabbar-full.is-hidden {
  opacity: 0;
  transform: scale(.6);
  pointer-events: none;
}

.vx-tabbar-lens {
  position: absolute;
  top: 5px;
  height: 54px;
  border-radius: 27px;
  background: var(--lens);
  box-shadow: var(--lsh);
  pointer-events: none;
  transition:
    left .44s var(--vx-ease-lens),
    width .22s ease,
    height .22s ease,
    top .22s ease;
}

.vx-tabbar-lens.is-moving {
  top: 9px;
  height: 46px;
  border-radius: 23px;
}

.vx-tab-btn {
  position: relative;
  z-index: 1;
  height: 54px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 2px;
  color: var(--off);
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
  transition: opacity .22s ease, transform .42s var(--vx-ease-pop);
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

.vx-tabbar-mini {
  position: absolute;
  inset: 0;
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  opacity: 0;
  pointer-events: none;
  transition: opacity .2s ease;
}

.vx-tabbar-mini.is-shown {
  opacity: 1;
  pointer-events: auto;
}

.vx-mini-label {
  font-size: 16px;
  line-height: 22px;
  font-weight: 600;
  color: var(--ink);
}
</style>
