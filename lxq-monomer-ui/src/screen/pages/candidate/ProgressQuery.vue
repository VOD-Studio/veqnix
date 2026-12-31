<template>
  <div class="page-container progress-query">
    <div class="progress-query__card">
      <YunduArt v-if="yundu" class="yd-page-art" scene="boats" />
      <ServiceIcon v-if="appPhone" name="chart" />
      <InkPageTitle class="progress-query__title" seal="阅">查询投递进度</InkPageTitle>
      <p class="progress-query__desc">
        输入投递成功后保存的进度链接或流程编号，即可查看实时筛选进度。
      </p>

      <form class="progress-query__form" novalidate @submit.prevent="onQuery">
        <label class="progress-query__label" for="progress-input">进度链接 / 流程编号</label>
        <input
          id="progress-input"
          ref="progressInput"
          v-model.trim="input"
          class="progress-query__input"
          data-search-field
          :class="{ 'is-error': error }"
          type="text"
          autocomplete="off"
          enterkeyhint="search"
          autocapitalize="none"
          spellcheck="false"
          :aria-invalid="Boolean(error)"
          :aria-describedby="error ? 'progress-error' : undefined"
          placeholder="粘贴完整链接，或输入流程编号"
          @input="error = ''"
        />
        <p v-if="error" id="progress-error" :key="errorAttempt" class="progress-query__error">{{ error }}</p>
        <AppButton native-type="submit" block :loading="opening">
          <AppIcon name="search" :size="15" /> 查询进度
        </AppButton>
      </form>

      <div class="progress-query__help">
        <p class="progress-query__help-title">找不到进度链接？</p>
        <p class="progress-query__help-text">
          投递成功页提供了专属链接的复制功能。如果链接丢失，请联系招聘方协助查询，
          筛选结果也会同步发送至你投递时填写的邮箱。
        </p>
      </div>
    </div>
  </div>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'

const yundu = useYundu()

import ServiceIcon from '@/screen/shared/ui/ServiceIcon.vue'
import { useAppPhone } from '@/screen/shared/composables/useAppPhone'
import { nextTick, ref } from 'vue'
import { useRouter } from 'vue-router'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import InkPageTitle from '@/screen/widgets/ink/InkPageTitle.vue'

const appPhone = useAppPhone()
const router = useRouter()
const input = ref('')
const error = ref('')
const errorAttempt = ref(0)
const progressInput = ref(null)
const opening = ref(false)

function extractFlowId(raw) {
  if (!raw) return ''
  // 支持粘贴完整链接：.../flow/<flowId>
  const match = raw.match(/\/flow\/([0-9a-zA-Z-]+)/)
  if (match) return match[1]
  // 支持直接输入编号
  return /^[0-9a-zA-Z-]{6,}$/.test(raw) ? raw : ''
}

async function onQuery() {
  if (opening.value) return
  const flowId = extractFlowId(input.value)
  if (!flowId) {
    errorAttempt.value++
    error.value = input.value ? '无法识别此链接或编号。请检查后重试。' : '请输入进度链接或流程编号。'
    await nextTick()
    progressInput.value?.focus()
    return
  }
  opening.value = true
  try {
    await router.push({ name: 'ScreeningFlow', params: { flowId } })
  } catch {
    errorAttempt.value++
    error.value = '暂时无法打开进度页面，请重试。'
  } finally {
    opening.value = false
  }
}
</script>

<style scoped>
.progress-query {
  --progress-text: var(--portal-text, var(--screen-text-primary));
  --progress-muted: var(--portal-muted, var(--screen-text-secondary));
  --progress-soft: var(--portal-soft, var(--screen-bg-soft));
  --progress-accent: var(--portal-accent, var(--screen-border-focus));
  display: grid;
  justify-items: center;
  padding-block: clamp(35px, 10vw, 106px) 80px;
}

.progress-query__card { width: min(100%, 490px); }

.progress-query__title {
  color: var(--progress-text);
  font-family: var(--portal-serif, var(--screen-font-serif));
  font-size: clamp(32px, 5vw, 46px);
  font-weight: 600;
  line-height: 1.25;
}

.progress-query__desc {
  margin-top: 12px;
  color: var(--progress-muted);
  line-height: 1.75;
}

.progress-query__form {
  display: grid;
  gap: 9px;
  margin-top: 32px;
}

.progress-query__label {
  color: var(--progress-text);
  font-size: 14px;
  font-weight: 500;
}

.progress-query__input {
  width: 100%;
  min-height: 46px;
  padding-inline: 13px;
  color: var(--progress-text);
  background: var(--progress-soft);
  border: 1px solid transparent;
  border-radius: 8px;
  font-size: 16px;
}

.progress-query__input::placeholder { color: var(--progress-muted); }
.progress-query__input:focus { outline: 0; border-color: var(--progress-accent); }
.progress-query__input.is-error { border-color: var(--screen-color-danger); }

.progress-query__error {
  color: var(--screen-color-danger);
  font-size: 13px;
}

.progress-query__form .app-button {
  min-height: 44px;
  margin-top: 8px;
  color: var(--portal-bg, var(--screen-bg-page));
  background: var(--progress-text);
  border-radius: 999px;
  box-shadow: none;
}

.progress-query__form .app-button:hover:not(:disabled) { transform: none; }

.progress-query__help {
  margin-top: 36px;
  padding-top: 18px;
  border-top: 1px solid var(--portal-border, var(--screen-border-color));
}

.progress-query__help-title {
  color: var(--progress-text);
  font-size: 15px;
  font-weight: 600;
}

.progress-query__help-text {
  margin-top: 7px;
  color: var(--progress-muted);
  font-size: 13px;
  line-height: 1.75;
}

html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .progress-query__card {
  background-image: var(--portal-paper-texture, none);
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .progress-query__help {
  border-top: 3px double var(--portal-border);
}

html[data-portal-theme='tech'] .progress-query__title {
  font-family: var(--portal-sans);
  font-weight: 650;
}
html[data-portal-theme='tech'] .progress-query__title::before {
  display: block;
  width: 44px;
  height: 2px;
  margin-bottom: 15px;
  content: '';
  background: var(--progress-accent);
}
html[data-portal-theme='tech'] .progress-query__input {
  background: var(--portal-surface);
}
html[data-portal-theme='tech'] .progress-query__input:not(.is-error, :focus) {
  border-color: var(--portal-border);
}
html[data-portal-theme='tech'] .progress-query__form .app-button {
  background: var(--progress-accent);
  border-radius: 7px;
  font-weight: 650;
}
html[data-portal-theme='tech'] .progress-query__form .app-button:hover:not(:disabled) {
  background: color-mix(in srgb, var(--progress-accent) 88%, white);
}

@media (prefers-reduced-motion: no-preference) {
  .progress-query__input { transition: border-color 150ms ease, background-color 150ms ease; }
  .progress-query__title {
    animation: progress-context-appear 600ms var(--portal-motion-ease, ease-out) backwards;
  }
  .progress-query__desc,
  .progress-query__help {
    animation: progress-context-appear 520ms var(--portal-motion-ease, ease-out) 115ms backwards;
  }
  .progress-query__help { animation-delay: 290ms; }
  .progress-query__form {
    animation: progress-form-ready 450ms var(--portal-motion-ease, ease-out) 150ms backwards;
  }
  .progress-query__error { animation: progress-error-show 360ms var(--portal-motion-ease, ease-out) backwards; }
  .progress-query__form :deep(.app-button .app-icon) {
    transition: translate 230ms var(--portal-motion-ease, ease-out);
  }
  .progress-query__form :deep(.app-button:is(:hover, :focus-visible) .app-icon) {
    translate: 3px -2px;
  }
  .progress-query__form :deep(.app-button:active .app-icon) { translate: 1px 1px; }
}

@keyframes progress-context-appear {
  from { opacity: .35; translate: 0 16px; }
}

@keyframes progress-form-ready {
  from { opacity: .42; }
}

@keyframes progress-error-show {
  from { opacity: .35; clip-path: inset(0 70% 0 0); }
}

html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.progress-query__card) {
  border: 1px solid var(--portal-border);
  border-radius: 20px;
  box-shadow: 0 4px 16px rgb(34 38 80 / 3%);
  background-color: var(--portal-surface);
}

</style>
