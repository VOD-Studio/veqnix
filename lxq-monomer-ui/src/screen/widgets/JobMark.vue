<template>
  <span v-shared="{ name: JOB_LOGO_NAME, id: jobId, instance }"
        class="job-mark" :class="{ 'job-mark--detail': detail }" aria-hidden="true">
    <AppIcon name="briefcase" :size="detail ? 29 : 19" />
  </span>
</template>

<script setup>
import { vShared } from '@/screen/shared/motion/viewTransition/sharedElement'
import { JOB_LOGO_NAME } from '@/screen/shared/motion/viewTransition/scopes'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'

defineProps({
  jobId: { type: [Number, String], required: true },
  instance: { type: String, default: undefined },
  detail: Boolean
})
</script>

<style scoped>
.job-mark {
  display: grid;
  width: 40px;
  height: 40px;
  flex: none;
  place-items: center;
  color: var(--portal-accent);
  background: var(--portal-soft);
  border: 1px solid var(--portal-border);
  border-radius: 11px;
}

.job-mark--detail {
  width: 60px;
  height: 60px;
}

html[data-portal-theme='tech'] .job-mark {
  border-radius: 6px;
}
</style>
