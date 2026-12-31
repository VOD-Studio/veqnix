<template>
  <AppModal
    :model-value="modelValue"
    :title="modalTitle"
    :placement="isMobile ? 'sheet' : 'dialog'"
    width="min(760px, 94vw)"
    @update:model-value="emit('update:modelValue', $event)"
  >
    <div v-if="loading" class="cand-detail__loading" aria-busy="true">
      <SkeletonBlock height="74px" />
      <SkeletonBlock height="180px" />
    </div>
    <p v-else-if="error" class="cand-detail__error" role="alert">{{ error }}</p>
    <div v-else-if="detail" class="cand-detail">
      <header class="cand-detail__head">
        <AppAvatar :name="detail.name" :src="yundu ? detail.avatarUrl || detail.avatar || '' : ''" :size="52" />
        <div class="cand-detail__identity">
          <h3>{{ detail.name || '未命名候选人' }}</h3>
          <p>
            {{ detail.targetPosition || '未填写意向岗位' }}
            <template v-if="detail.workYears != null"> · {{ detail.workYears }} 年经验</template>
            <template v-if="detail.education"> · {{ detail.education }}</template>
          </p>
        </div>
        <div class="cand-detail__actions">
          <AppButton v-if="detail.hasResume" type="plain" size="sm" :loading="openingFile" @click="openAttachment">
            <AppIcon name="file" :size="14" /> 查看原附件
          </AppButton>
        </div>
      </header>

      <dl class="cand-detail__facts">
        <div><dt>手机号</dt><dd>{{ detail.phone || '未填写' }}</dd></div>
        <div><dt>邮箱</dt><dd>{{ detail.email || '未填写' }}</dd></div>
        <div><dt>毕业院校</dt><dd>{{ detail.school || '未填写' }}<span v-if="detail.doubleFirstClass" class="cand-detail__badge">双一流</span></dd></div>
        <div><dt>学历 / 学制</dt><dd>{{ detail.education || '待补充' }}{{ detail.fullTime === false ? '（非全日制）' : detail.fullTime ? '（全日制）' : '' }}</dd></div>
      </dl>

      <section v-if="skills.length" class="cand-detail__section">
        <h4>技能栈</h4>
        <div class="cand-detail__skills">
          <span v-for="item in skills" :key="item">{{ item }}</span>
        </div>
      </section>

      <section v-if="detail.workExperience" class="cand-detail__section">
        <h4>工作经历</h4>
        <div class="cand-detail__prose">{{ detail.workExperience }}</div>
      </section>

      <section v-if="detail.projectExperience" class="cand-detail__section">
        <h4>项目经历</h4>
        <div class="cand-detail__prose">{{ detail.projectExperience }}</div>
      </section>

      <section v-if="!detail.workExperience && !detail.projectExperience && detail.rawText" class="cand-detail__section">
        <h4>简历原文</h4>
        <div class="cand-detail__prose">{{ detail.rawText }}</div>
      </section>

      <p v-if="fileError" class="cand-detail__error" role="alert">{{ fileError }}</p>
    </div>

    <template #footer>
      <AppButton type="plain" @click="emit('update:modelValue', false)">关闭</AppButton>
    </template>
  </AppModal>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'

const yundu = useYundu()

import { computed, ref, watch } from 'vue'
import { useMediaQuery } from '@vueuse/core'
import { fetchCandidateDetail, fetchResumeAttachment } from '@/screen/entities/candidate/api'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  candidateId: { type: [Number, String], default: null }
})
const emit = defineEmits(['update:modelValue'])
const isMobile = useMediaQuery('(max-width: 640px)')

const loading = ref(false)
const openingFile = ref(false)
const error = ref('')
const fileError = ref('')
const detail = ref(null)
let seq = 0

const modalTitle = computed(() => (detail.value?.name ? `${detail.value.name} · 候选人详情` : '候选人详情'))
const skills = computed(() =>
  [...new Set(String(detail.value?.techStack || '').split(/[,，、;；|/]/).map((s) => s.trim()).filter(Boolean))]
)

watch(() => [props.modelValue, props.candidateId], async ([open, id]) => {
  if (!open || !id) return
  const token = ++seq
  loading.value = true
  error.value = ''
  fileError.value = ''
  detail.value = null
  try {
    const res = await fetchCandidateDetail(id)
    if (token !== seq) return
    detail.value = res
  } catch (err) {
    if (token !== seq) return
    error.value = err?.message || '候选人档案加载失败'
  } finally {
    if (token === seq) loading.value = false
  }
}, { immediate: true })

async function openAttachment() {
  if (!detail.value?.id || openingFile.value) return
  openingFile.value = true
  fileError.value = ''
  try {
    const blob = await fetchResumeAttachment(detail.value.id)
    const url = URL.createObjectURL(blob)
    window.open(url, '_blank', 'noopener,noreferrer')
    window.setTimeout(() => URL.revokeObjectURL(url), 60000)
  } catch (err) {
    fileError.value = err?.message || '附件读取失败'
  } finally {
    openingFile.value = false
  }
}
</script>

<style scoped>
.cand-detail__loading { display: grid; gap: 12px; }
.cand-detail { display: grid; gap: 18px; color: var(--hr-ink, var(--portal-text)); }
.cand-detail__head {
  display: flex;
  align-items: center;
  gap: 14px;
  flex-wrap: wrap;
  padding-bottom: 14px;
  border-bottom: 1px solid var(--hr-line, var(--portal-border));
}
.cand-detail__identity { flex: 1 1 200px; min-width: 0; }
.cand-detail__identity h3 {
  margin: 0;
  font-family: var(--hr-font-serif, var(--portal-serif));
  font-size: 20px;
}
.cand-detail__identity p {
  margin: 4px 0 0;
  color: var(--hr-muted, var(--portal-muted));
  font-size: 13px;
}
.cand-detail__facts {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 10px 16px;
  padding: 12px 14px;
  background: var(--screen-bg-soft, var(--portal-soft));
  border: 1px solid var(--hr-line, var(--portal-border));
  border-radius: 10px;
}
.cand-detail__facts dt { font-size: 12px; color: var(--hr-muted, var(--portal-muted)); }
.cand-detail__facts dd { margin: 3px 0 0; font-size: 14px; overflow-wrap: anywhere; }
.cand-detail__badge {
  margin-left: 6px;
  padding: 1px 7px;
  border-radius: 999px;
  font-size: 11px;
  color: var(--hr-accent, var(--portal-accent));
  background: var(--hr-accent-soft, var(--portal-accent-soft));
}
.cand-detail__section h4 {
  margin: 0 0 8px;
  font-size: 14px;
  font-weight: 650;
  color: var(--hr-ink, var(--portal-text));
}
.cand-detail__skills { display: flex; flex-wrap: wrap; gap: 6px; }
.cand-detail__skills span {
  padding: 3px 10px;
  border-radius: 999px;
  font-size: 12px;
  background: var(--screen-bg-soft, var(--portal-soft));
  border: 1px solid var(--hr-line, var(--portal-border));
}
.cand-detail__prose {
  padding: 12px 14px;
  border-radius: 8px;
  background: var(--screen-bg-soft, var(--portal-soft));
  font-size: 14px;
  line-height: 1.75;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
}
.cand-detail__error {
  margin: 0;
  padding: 10px 12px;
  border-radius: 8px;
  color: var(--screen-color-danger);
  background: var(--screen-color-danger-soft);
  font-size: 13px;
}
@media (max-width: 560px) {
  .cand-detail__facts { grid-template-columns: 1fr; }
  .cand-detail__actions { width: 100%; }
  .cand-detail__actions :deep(button) { width: 100%; }
}
</style>
