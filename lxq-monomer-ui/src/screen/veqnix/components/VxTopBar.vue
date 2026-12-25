<template>
  <div v-if="edgeFade > 0" class="vx-edge-fade" :style="{ opacity: edgeFade }" aria-hidden="true"></div>

  <!-- 标签页顶栏：大标题随内容滚走，右侧两颗 44px thin 玻璃圆钮固定 -->
  <template v-if="mode === 'tab'">
    <div class="vx-tab-top-actions">
      <slot name="actions" />
    </div>
  </template>

  <!-- 二级页顶栏：左 46px 返回圆钮 + 中 46px 玻璃胶囊标题 + 右侧操作钮 -->
  <header v-else class="vx-inner-top">
    <slot name="left">
      <VxGlass
        v-if="showBack"
        tag="button"
        type="button"
        class="vx-top-circle vx-tap"
        :radius="23"
        :aria-label="backLabel"
        @click="handleBack"
      >
        <VxIcon name="chevron-left" :size="24" />
      </VxGlass>
      <span v-else class="vx-top-spacer"></span>
    </slot>

    <VxGlass v-if="title || subtitle" class="vx-top-pill" :radius="23">
      <div class="vx-top-pill__inner">
        <h1 class="vx-top-pill__title">{{ title }}</h1>
        <p v-if="subtitle" class="vx-top-pill__sub">{{ subtitle }}</p>
      </div>
    </VxGlass>
    <span v-else></span>

    <div class="vx-top-right">
      <slot name="right"><slot name="actions" /></slot>
    </div>
  </header>
</template>

<script setup>
import { getCurrentInstance, inject } from 'vue'
import VxGlass from './VxGlass.vue'
import VxIcon from './VxIcon.vue'

defineProps({
  mode: { type: String, default: 'inner' }, // 'tab' | 'inner' | 'detail'
  title: { type: String, default: '' },
  subtitle: { type: String, default: '' },
  showBack: { type: Boolean, default: true },
  backLabel: { type: String, default: '返回' },
  edgeFade: { type: Number, default: 0 }
})

const emit = defineEmits(['back'])
const instance = getCurrentInstance()
const injectedGoBack = inject('vx-go-back', null)

function handleBack() {
  if (instance?.vnode?.props?.onBack) {
    emit('back')
  } else if (injectedGoBack) {
    injectedGoBack('/')
  } else {
    emit('back')
  }
}
</script>

<style scoped>
.vx-tab-top-actions {
  position: fixed;
  top: calc(12px + var(--vx-safe-top));
  right: 20px;
  z-index: 30;
  display: flex;
  align-items: center;
  gap: 8px;
}

.vx-inner-top {
  position: fixed;
  top: calc(10px + var(--vx-safe-top));
  left: 0;
  right: 0;
  z-index: 30;
  display: grid;
  grid-template-columns: minmax(46px, auto) minmax(0, 1fr) minmax(46px, auto);
  align-items: center;
  gap: 10px;
  padding: 0 16px;
  pointer-events: none;
}

.vx-inner-top > * {
  pointer-events: auto;
}

.vx-top-circle {
  width: 46px;
  height: 46px;
  color: var(--ink);
}

.vx-top-spacer {
  width: 46px;
  height: 46px;
  pointer-events: none;
}

.vx-top-pill {
  justify-self: center;
  height: 46px;
  max-width: 100%;
  min-width: 96px;
}

.vx-top-pill__inner {
  padding: 0 22px;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  min-width: 0;
  max-width: 100%;
}

.vx-top-pill__title {
  margin: 0;
  font-size: 17px;
  line-height: 21px;
  font-weight: 600;
  color: var(--ink);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 100%;
}

.vx-top-pill__sub {
  margin: 0;
  font-size: 11px;
  line-height: 14px;
  color: var(--sub);
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
  max-width: 100%;
}

.vx-top-right {
  display: flex;
  justify-content: flex-end;
  align-items: center;
  min-width: 46px;
  height: 46px;
}
</style>
