<template>
  <router-link
    class="job-card portal-list-card"
    :class="{ 'job-card--marked': sharedInstance }"
    :to="{ name: 'JobDetail', params: { id: position.id } }"
    :data-job-id="position.id"
    @click.capture="markLogo"
  >
    <JobMark v-if="sharedInstance" :job-id="position.id" :instance="sharedInstance" />
    <span class="job-card__copy">
      <strong class="job-card__title">{{ position.name }}</strong>
      <span v-if="companyLine || position.category || position.minWorkYears != null || position.headcount" class="job-card__details">
        <span v-if="companyLine">{{ companyLine }}</span>
        <span v-if="position.category">{{ position.category }}</span>
        <span v-if="position.minWorkYears != null">
          {{ Number(position.minWorkYears) > 0 ? `${position.minWorkYears} 年以上经验` : '经验不限' }}
        </span>
        <span v-if="position.headcount">招 {{ position.headcount }} 人</span>
      </span>
      <span v-if="skillList.length" class="job-card__skills">{{ skillList.join(' · ') }}</span>
    </span>
    <span class="job-card__side">
      <span v-if="position.salaryRange" class="job-card__salary">{{ position.salaryRange }}</span>
      <AppIcon name="arrow-right" :size="16" />
    </span>
  </router-link>
</template>

<script setup>
import { computed } from 'vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { isSharedLinkClick, markSharedSource } from '@/screen/shared/motion/viewTransition/intent'
import { JOB_LOGO_NAME, JOB_SCOPE } from '@/screen/shared/motion/viewTransition/scopes'
import JobMark from '@/screen/widgets/JobMark.vue'
import '@/screen/features/content-motion/list-card.css'

const props = defineProps({
  position: { type: Object, required: true },
  sharedInstance: { type: String, default: '' }
})
const companyLine = computed(() => [props.position.company, props.position.city].filter(Boolean).join(' · '))
const skillList = computed(() => String(props.position.requiredSkills || '').split(/[,，、]/)
  .map((item) => item.trim()).filter(Boolean).slice(0, 4))

function markLogo(event) {
  if (props.sharedInstance && isSharedLinkClick(event)) {
    markSharedSource(JOB_LOGO_NAME, props.position.id, JOB_SCOPE, props.sharedInstance)
  }
}
</script>

<style scoped>
.job-card {
  display: grid;
  grid-template-columns: minmax(0, 1fr) auto;
  align-items: start;
  gap: 12px;
  min-height: 100px;
  padding: 18px 16px;
  color: var(--portal-text, var(--screen-text-primary));
  background: var(--portal-surface, var(--screen-bg-card));
  border: 1px solid var(--portal-border, var(--screen-border-color));
  border-radius: 12px;
}

.job-card--marked { grid-template-columns: auto minmax(0, 1fr) auto; }

.job-card__copy,
.job-card__side {
  display: grid;
  gap: 5px;
  min-width: 0;
}

.job-card__side { justify-items: end; }
.job-card__side .app-icon { color: var(--screen-text-secondary); }

.job-card__title {
  color: var(--portal-text, var(--screen-text-primary));
  font-family: var(--portal-serif, var(--screen-font-serif));
  font-size: clamp(17px, 2.3vw, 21px);
  line-height: 1.4;
  overflow-wrap: anywhere;
}

.job-card__details {
  display: flex;
  flex-wrap: wrap;
  gap: 3px 10px;
  color: var(--portal-muted, var(--screen-text-secondary));
  font-size: 13px;
}

.job-card__skills {
  color: var(--portal-muted, var(--screen-text-secondary));
  font-size: 13px;
  overflow-wrap: anywhere;
}

.job-card__salary {
  max-width: 112px;
  color: var(--portal-accent, var(--screen-color-salary));
  font-size: var(--screen-font-sm);
  font-weight: 650;
  overflow-wrap: anywhere;
  text-align: right;
}

html[data-portal-theme='tech'] .job-card__title { font-family: var(--portal-sans); }
html[data-portal-theme='tech'] .job-card__salary { font-family: var(--portal-mono); }
html[data-portal-theme='tech'] .job-card:hover .job-card__side .app-icon,
html[data-portal-theme='tech'] .job-card:focus-visible .job-card__side .app-icon {
  color: var(--portal-accent);
}

@media (prefers-reduced-motion: no-preference) {
  .job-card__side .app-icon { transition: color 160ms ease, transform 160ms ease; }
  .job-card:focus-visible .job-card__side .app-icon { transform: translateX(3px); }
  @media (hover: hover) and (pointer: fine) {
    .job-card:hover .job-card__side .app-icon { transform: translateX(3px); }
  }
}
</style>
