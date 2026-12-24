<template>
  <span class="upload-progress" role="progressbar" :aria-label="label" :aria-valuenow="value"
        :style="{ '--upload-progress': value / 100 }">
    <span aria-hidden="true"></span>
  </span>
</template>

<script setup>
defineProps({
  label: { type: String, default: '附件上传进度' },
  value: { type: Number, required: true }
})
</script>

<style scoped>
.upload-progress {
  position: absolute;
  inset: auto 0 0;
  display: block;
  height: 3px;
  overflow: hidden;
  background: var(--screen-bg-soft);
  pointer-events: none;
}

.upload-progress > span {
  display: block;
  height: 100%;
  background: var(--screen-color-accent);
  transform: scaleX(var(--upload-progress, 0));
  transform-origin: left;
}

@media (prefers-reduced-motion: no-preference) {
  .upload-progress > span { transition: transform var(--motion-float-in) var(--motion-ease); }
}
</style>
