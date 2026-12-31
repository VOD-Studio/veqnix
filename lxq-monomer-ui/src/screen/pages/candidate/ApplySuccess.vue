<template>
  <div class="page-container apply-success">
    <div class="apply-success__card">
      <YunduArt v-if="yundu" class="yd-page-art" scene="crane" />
      <span class="apply-success__icon" aria-hidden="true">
        <AppIcon name="check" :size="30" :stroke-width="2.5" />
      </span>
      <InkPageTitle class="apply-success__title" seal="成">投递成功</InkPageTitle>
      <p class="apply-success__desc">
        AI 正在分析你的简历，整个过程约几分钟。
        保存下方专属链接，随时回来查看筛选进度。
      </p>

      <div class="apply-success__link-box" :class="{ 'is-copied': copied }">
        <span v-if="copied" :key="copyPulse" class="apply-success__copy-pulse" aria-hidden="true"></span>
        <p class="apply-success__link-label">你的专属进度链接</p>
        <p class="apply-success__link">{{ progressUrl }}</p>
        <div class="apply-success__actions">
          <AppButton @click="copyLink">
            <AppIcon :name="copied ? 'check' : 'copy'" :size="15" /> {{ copied ? '已复制' : '复制链接' }}
          </AppButton>
          <AppButton type="plain" @click="goFlow">立即查看进度</AppButton>
        </div>
      </div>

      <p class="apply-success__tip">
        建议截图保存本页或复制链接。链接丢失将无法自助查询进度（筛选结果也会发送至你的邮箱）。
      </p>
    </div>
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'

const yundu = useYundu()

import feedback from '@/utils/feedback'
import { copyText } from '@/utils/clipboard'
import { computed, onBeforeUnmount, ref } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import InkPageTitle from '@/screen/widgets/ink/InkPageTitle.vue'

const route = useRoute()
const router = useRouter()
const copied = ref(false)
const copyPulse = ref(0)
let copyVersion = 0
let copyTimer

const progressUrl = computed(() =>
  `${window.location.origin}${import.meta.env.BASE_URL}flow/${route.params.flowId}`
)

async function copyLink() {
  const version = ++copyVersion
  const link = progressUrl.value
  const success = await copyText(link)
  if (version !== copyVersion) return
  window.clearTimeout(copyTimer)
  copied.value = success
  if (success) {
    feedback.success('进度链接已复制')
    copyPulse.value++
    copyTimer = window.setTimeout(() => { copied.value = false }, 2000)
  } else {
    feedback.error('未能复制，请手动选择进度链接复制')
  }
}

function goFlow() {
  router.push(`/flow/${route.params.flowId}`)
}

onBeforeUnmount(() => {
  copyVersion++
  window.clearTimeout(copyTimer)
})
</script>

<style scoped>
.apply-success {
  display: grid;
  justify-items: center;
  padding-block: clamp(40px, 9vw, 100px) 80px;
}

.apply-success__card {
  width: min(100%, 490px);
}

.apply-success__icon {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 48px;
  height: 48px;
  border-radius: 50%;
  background: var(--screen-color-success-soft);
  color: var(--screen-color-success);
}

.apply-success__title {
  margin-top: 16px;
  color: var(--portal-text);
  font-family: var(--portal-serif);
  font-size: clamp(32px, 5vw, 46px);
  font-weight: 600;
  line-height: 1.25;
}

.apply-success__desc {
  margin-top: 13px;
  color: var(--portal-muted);
  line-height: 1.8;
}

.apply-success__link-box {
  position: relative;
  margin-top: var(--screen-space-lg);
  padding: 16px;
  background: var(--portal-soft);
  border: 1px solid var(--portal-border);
  border-radius: 12px;
}

.apply-success__copy-pulse { display: none; }

.apply-success__link-label {
  font-size: var(--screen-font-xs);
  color: var(--portal-muted);
}

.apply-success__link {
  margin-top: var(--screen-space-xs);
  font-size: var(--screen-font-xs);
  color: var(--portal-text);
  overflow-wrap: anywhere;
  font-family: var(--portal-mono);
}

.apply-success__actions {
  display: flex;
  flex-direction: column;
  gap: var(--screen-space-sm);
  margin-top: var(--screen-space-md);
}

.apply-success__tip {
  margin-top: var(--screen-space-lg);
  font-size: var(--screen-font-xs);
  color: var(--screen-text-secondary);
  line-height: 1.7;
}

html[data-portal-theme='tech'] .apply-success__title { font-family: var(--portal-sans); }
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .apply-success__link-box {
  background-image: var(--portal-paper-texture, none);
  border-radius: 4px;
}
html[data-portal-theme='tech'] .apply-success__link-box {
  background: var(--portal-surface);
  border-inline-start: 2px solid var(--portal-accent);
  border-radius: 0 8px 8px 0;
}

.apply-success__link-box.is-copied {
  border-color: var(--screen-color-success);
}

@media (prefers-reduced-motion: no-preference) {
  .apply-success__icon { animation: application-success-mark 620ms var(--portal-motion-ease, ease-out) backwards; }
  .apply-success__desc { animation: application-success-content 520ms var(--portal-motion-ease, ease-out) 90ms backwards; }
  .apply-success__link-box {
    transition: border-color 160ms ease;
    animation: application-link-ready 460ms var(--portal-motion-ease, ease-out) 210ms backwards;
  }
  .apply-success__copy-pulse {
    position: absolute;
    inset: 0 9px auto;
    display: block;
    height: 2px;
    background: linear-gradient(90deg, var(--portal-accent), var(--screen-color-success), transparent);
    transform-origin: left;
    animation: application-copy-ink 660ms var(--portal-motion-ease, ease-out) both;
    pointer-events: none;
  }
}

@keyframes application-success-mark {
  from { opacity: .14; scale: .62; }
  66% { opacity: 1; scale: 1.1; }
}

@keyframes application-success-content {
  from { opacity: .28; translate: 0 13px; }
}

@keyframes application-link-ready {
  from { opacity: .42; }
}

@keyframes application-copy-ink {
  from { opacity: .15; scale: .05 1; }
  55% { opacity: 1; }
  to { opacity: 0; scale: 1 1; }
}

@media (min-width: 500px) {
  .apply-success__actions {
    flex-direction: row;
  }
}

html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.apply-success__card) {
  border: 1px solid var(--portal-border);
  border-radius: 20px;
  box-shadow: 0 4px 16px rgb(34 38 80 / 3%);
  background-color: var(--portal-surface);
}

</style>
