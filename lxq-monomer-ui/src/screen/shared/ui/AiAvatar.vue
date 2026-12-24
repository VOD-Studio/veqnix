<template>
  <!-- AI 助手专属头像：近黑纯色底 + 白色 AI 字标（与云阙标识同族，纯色无渐变） -->
  <svg
    class="ai-avatar"
    :width="size"
    :height="size"
    viewBox="0 0 48 48"
    fill="none"
    xmlns="http://www.w3.org/2000/svg"
    aria-hidden="true"
  >
    <rect class="ai-avatar__base" width="48" height="48" rx="15" />
    <text
      class="ai-avatar__text"
      x="24"
      y="25"
      text-anchor="middle"
      dominant-baseline="central"
      font-family="Inter, -apple-system, 'PingFang SC', 'Noto Sans SC', 'Microsoft YaHei', sans-serif"
      font-size="17"
      font-weight="700"
      letter-spacing="0.5"
    >AI</text>
  </svg>
</template>

<script setup>
defineProps({
  size: { type: Number, default: 30 }
})
</script>

<style scoped>
.ai-avatar {
  display: inline-block;
  flex-shrink: 0;
  border-radius: 31%;
  user-select: none;
}

.ai-avatar__base {
  fill: var(--screen-color-primary);
}

.ai-avatar__text {
  fill: var(--screen-text-on-primary);
}
</style>
