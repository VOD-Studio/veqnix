<template>
  <!-- 卷轴开幕：宣纸色幕布从中轴向左右展开（打开长卷），露出内容，1.5s 内完成 -->
  <div
    v-if="visible"
    class="scroll-curtain"
    :class="{ 'is-opening': isOpening, 'is-finished': isFinished }"
    aria-hidden="true"
  >
    <!-- 左半侧宣纸画卷 -->
    <div class="scroll-curtain__panel scroll-curtain__panel--left">
      <div class="scroll-curtain__texture"></div>
      <div class="scroll-curtain__roller scroll-curtain__roller--left">
        <div class="scroll-curtain__roller-cap scroll-curtain__roller-cap--top"></div>
        <div class="scroll-curtain__roller-body"></div>
        <div class="scroll-curtain__roller-cap scroll-curtain__roller-cap--bottom"></div>
      </div>
    </div>

    <!-- 右半侧宣纸画卷 -->
    <div class="scroll-curtain__panel scroll-curtain__panel--right">
      <div class="scroll-curtain__texture"></div>
      <div class="scroll-curtain__roller scroll-curtain__roller--right">
        <div class="scroll-curtain__roller-cap scroll-curtain__roller-cap--top"></div>
        <div class="scroll-curtain__roller-body"></div>
        <div class="scroll-curtain__roller-cap scroll-curtain__roller-cap--bottom"></div>
      </div>
    </div>

    <!-- 中轴启卷标识（开幕瞬间淡出） -->
    <div class="scroll-curtain__seal">
      <AppLogo :size="52" alt="" />
      <span class="scroll-curtain__seal-text">云卷山青</span>
    </div>
  </div>
</template>

<script setup>
import AppLogo from '@/screen/shared/ui/AppLogo.vue'
import { onBeforeUnmount, onMounted, ref } from 'vue'

const visible = ref(true)
const isOpening = ref(false)
const isFinished = ref(false)
let startTimer = null
let finishTimer = null
let removeTimer = null

onMounted(() => {
  // 检查减弱动效
  if (window.matchMedia && window.matchMedia('(prefers-reduced-motion: reduce)').matches) {
    visible.value = false
    return
  }

  // 微驻留 200ms，让用户先凝视中轴印章与画卷中缝，再徐徐向两侧展开
  startTimer = setTimeout(() => {
    isOpening.value = true
  }, 200)

  // 2.3s 展卷结束，开始整层柔和淡出
  finishTimer = setTimeout(() => {
    isFinished.value = true
  }, 2350)

  // 2.7s 完全卸载释放
  removeTimer = setTimeout(() => {
    visible.value = false
  }, 2700)
})

onBeforeUnmount(() => {
  if (startTimer) clearTimeout(startTimer)
  if (finishTimer) clearTimeout(finishTimer)
  if (removeTimer) clearTimeout(removeTimer)
})
</script>

<style scoped>
.scroll-curtain {
  position: fixed;
  inset: 0;
  z-index: 9999;
  display: flex;
  pointer-events: auto;
  overflow: hidden;
  transition: opacity 0.45s cubic-bezier(0.25, 0.1, 0.25, 1);
}

.scroll-curtain.is-finished {
  opacity: 0;
  pointer-events: none;
}

.scroll-curtain__panel {
  position: relative;
  width: 50%;
  height: 100%;
  background-color: var(--screen-bg-page, #f7f4ec);
  background-image: var(--screen-paper-noise);
  box-shadow: inset 0 0 60px rgba(47, 62, 70, 0.08);
  /* 平稳悠缓的长卷展开曲线，全程约 2.1s */
  transition: transform 2.1s cubic-bezier(0.25, 0.1, 0.25, 1);
  will-change: transform;
}

.scroll-curtain__panel--left {
  transform: translateX(0);
  border-right: 2px solid rgba(47, 62, 70, 0.15);
}

.scroll-curtain__panel--right {
  transform: translateX(0);
  border-left: 2px solid rgba(47, 62, 70, 0.15);
}

.scroll-curtain.is-opening .scroll-curtain__panel--left {
  transform: translateX(-100%);
}

.scroll-curtain.is-opening .scroll-curtain__panel--right {
  transform: translateX(100%);
}

/* 卷轴画杆 */
.scroll-curtain__roller {
  position: absolute;
  top: 0;
  bottom: 0;
  width: 14px;
  display: flex;
  flex-direction: column;
  align-items: center;
  z-index: 2;
  box-shadow: 0 0 12px rgba(26, 26, 26, 0.25);
}

.scroll-curtain__roller--left {
  right: -7px;
}

.scroll-curtain__roller--right {
  left: -7px;
}

.scroll-curtain__roller-body {
  flex: 1;
  width: 8px;
  background: linear-gradient(to right, #2a1b14, #4a3328, #2a1b14);
  border-radius: 4px;
}

.scroll-curtain__roller-cap {
  width: 14px;
  height: 20px;
  background: linear-gradient(to right, #b49b6b, #e0d0a8, #9a8050);
  border-radius: 3px;
  box-shadow: 0 2px 4px rgba(0, 0, 0, 0.3);
}

/* 中间开卷朱砂小印 */
.scroll-curtain__seal {
  position: absolute;
  top: 50%;
  left: 50%;
  transform: translate(-50%, -50%);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  z-index: 10;
  pointer-events: none;
  transition: opacity 0.8s cubic-bezier(0.25, 0.1, 0.25, 1);
}

.scroll-curtain.is-opening .scroll-curtain__seal {
  opacity: 0;
  transform: translate(-50%, -50%) scale(0.9);
}

.scroll-curtain__seal-text {
  font-family: var(--screen-font-calligraphy, serif);
  font-size: 15px;
  color: var(--screen-ink-deep, #3d3d3d);
  letter-spacing: 0.2em;
}

@media (prefers-reduced-motion: reduce) {
  .scroll-curtain {
    display: none !important;
  }
}
</style>
