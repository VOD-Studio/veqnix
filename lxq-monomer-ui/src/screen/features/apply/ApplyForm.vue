<template>
  <form class="apply-form" novalidate @submit.prevent="onSubmit">
    <div class="apply-form__field">
      <label class="apply-form__label" for="apply-name">姓名 <i class="apply-form__required">*</i></label>
      <input
        id="apply-name"
        v-model.trim="form.name"
        class="apply-form__input"
        :class="{ 'is-error': errors.name }"
        type="text"
        autocomplete="name"
        enterkeyhint="next"
        placeholder="请输入真实姓名"
        @blur="validateField('name')"
      />
      <p v-if="errors.name" class="apply-form__error" role="alert">{{ errors.name }}</p>
    </div>

    <div class="apply-form__field">
      <label class="apply-form__label" for="apply-phone">手机号 <i class="apply-form__required">*</i></label>
      <input
        id="apply-phone"
        v-model.trim="form.phone"
        class="apply-form__input"
        :class="{ 'is-error': errors.phone }"
        type="tel"
        inputmode="numeric"
        autocomplete="tel"
        enterkeyhint="next"
        maxlength="11"
        placeholder="用于接收面试通知"
        @blur="validateField('phone')"
      />
      <p v-if="errors.phone" class="apply-form__error" role="alert">{{ errors.phone }}</p>
    </div>

    <div class="apply-form__field">
      <label class="apply-form__label" for="apply-email">邮箱 <i class="apply-form__required">*</i></label>
      <input
        id="apply-email"
        v-model.trim="form.email"
        class="apply-form__input"
        :class="{ 'is-error': errors.email }"
        type="email"
        autocomplete="email"
        enterkeyhint="done"
        placeholder="用于接收筛选结果"
        @blur="validateField('email')"
      />
      <p v-if="errors.email" class="apply-form__error" role="alert">{{ errors.email }}</p>
    </div>

    <div class="apply-form__field">
      <label class="apply-form__label" for="apply-file">简历附件 <i class="apply-form__required">*</i></label>
      <label class="apply-form__upload" :class="{ 'is-error': errors.file, 'has-file': file }">
        <input
          id="apply-file"
          ref="fileInput"
          class="apply-form__file-input"
          type="file"
          accept=".pdf,.doc,.docx"
          @change="onFileChange"
        />
        <span class="apply-form__upload-icon" aria-hidden="true"><AppIcon name="file" :size="20" /></span>
        <span v-if="file" class="apply-form__file-name">{{ file.name }}（{{ fileSizeText }}）</span>
        <span v-else class="apply-form__upload-hint">点击选择文件，支持 PDF / Word，不超过 10MB</span>
      </label>
      <p v-if="errors.file" class="apply-form__error" role="alert">{{ errors.file }}</p>
    </div>

    <AppButton native-type="submit" block :loading="submitting" :disabled="submitting">
      {{ submitting ? '正在提交…' : '确认投递' }}
    </AppButton>
    <p class="apply-form__tip">投递即代表同意我们依据简历信息进行 AI 筛选评估</p>
  </form>
</template>

<script setup>
import { computed, reactive, ref } from 'vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'

const props = defineProps({
  // 目标职位名称，作为 targetPosition 随表单提交
  positionName: { type: String, required: true },
  submitting: { type: Boolean, default: false }
})

const emit = defineEmits(['submit'])

const MAX_FILE_SIZE = 10 * 1024 * 1024
const ALLOWED_EXT = ['pdf', 'doc', 'docx']

const form = reactive({ name: '', phone: '', email: '' })
const errors = reactive({ name: '', phone: '', email: '', file: '' })
const file = ref(null)
const fileInput = ref(null)

const fileSizeText = computed(() => {
  if (!file.value) return ''
  const kb = file.value.size / 1024
  return kb >= 1024 ? `${(kb / 1024).toFixed(1)}MB` : `${Math.ceil(kb)}KB`
})

const validators = {
  name: () => (form.name ? '' : '请输入姓名'),
  phone: () => {
    if (!form.phone) return '请输入手机号'
    return /^1[3-9]\d{9}$/.test(form.phone) ? '' : '手机号格式不正确'
  },
  email: () => {
    if (!form.email) return '请输入邮箱'
    return /^[\w.%+-]+@[\w-]+(\.[\w-]+)+$/.test(form.email) ? '' : '邮箱格式不正确'
  },
  file: () => {
    if (!file.value) return '请上传简历附件'
    const ext = file.value.name.split('.').pop().toLowerCase()
    if (!ALLOWED_EXT.includes(ext)) return '仅支持 PDF / Word 格式'
    if (file.value.size > MAX_FILE_SIZE) return '文件不能超过 10MB'
    return ''
  }
}

function validateField(key) {
  errors[key] = validators[key]()
}

function onFileChange(event) {
  file.value = event.target.files?.[0] || null
  validateField('file')
}

function onSubmit() {
  Object.keys(validators).forEach(validateField)
  if (Object.values(errors).some(Boolean)) return

  const data = new FormData()
  data.append('name', form.name)
  data.append('phone', form.phone)
  data.append('email', form.email)
  data.append('targetPosition', props.positionName)
  data.append('file', file.value)
  emit('submit', data)
}
</script>

<style scoped>
.apply-form {
  display: grid;
  gap: 18px;
}

.apply-form__label {
  display: block;
  margin-bottom: var(--screen-space-xs);
  font-size: var(--screen-font-sm);
  font-weight: 500;
  color: var(--portal-text, var(--screen-text-primary));
}

.apply-form__required {
  color: var(--screen-color-danger);
  font-style: normal;
}

.apply-form__input {
  width: 100%;
  min-height: 44px;
  padding: 0 13px;
  border: 1px solid transparent;
  border-radius: 8px;
  color: var(--portal-text, var(--screen-text-primary));
  background: var(--portal-soft, var(--screen-bg-soft));
  font-size: 16px;
  transition: border-color var(--screen-transition-fast);
}

.apply-form__input:focus {
  outline: 0;
  border-color: var(--portal-accent, var(--screen-border-focus));
  box-shadow: 0 0 0 3px color-mix(in srgb, var(--portal-accent, var(--screen-border-focus)) 14%, transparent);
}

.apply-form__input::placeholder { color: var(--portal-muted, var(--screen-text-secondary)); }

.apply-form__input.is-error {
  border-color: var(--screen-color-danger);
}

.apply-form__upload {
  display: flex;
  align-items: center;
  gap: var(--screen-space-sm);
  min-height: 56px;
  padding: var(--screen-space-sm) var(--screen-space-md);
  border: 1px dashed var(--portal-border, var(--screen-border-color));
  border-radius: 8px;
  cursor: pointer;
  transition: border-color var(--screen-transition-fast);
}

.apply-form__upload:hover,
.apply-form__upload:focus-within {
  border-color: var(--portal-accent, var(--screen-border-focus));
}

.apply-form__upload.is-error {
  border-color: var(--screen-color-danger);
}

.apply-form__upload.has-file {
  border-style: solid;
  border-color: var(--portal-border, var(--screen-border-color));
  background: var(--portal-soft, var(--screen-bg-soft));
}

.apply-form__file-input {
  position: absolute;
  width: 1px;
  height: 1px;
  opacity: 0;
  pointer-events: none;
}

.apply-form__upload-icon {
  color: var(--screen-color-primary);
  display: inline-flex;
}

.apply-form__upload-hint {
  color: var(--portal-muted, var(--screen-text-secondary));
  font-size: var(--screen-font-sm);
}

.apply-form__file-name {
  color: var(--screen-text-primary);
  font-size: var(--screen-font-sm);
  word-break: break-all;
}

.apply-form__error {
  margin-top: var(--screen-space-xs);
  color: var(--screen-color-danger);
  font-size: var(--screen-font-xs);
}

.apply-form .app-button[type='submit'] {
  min-height: 44px;
  color: var(--portal-bg, var(--screen-bg-page));
  background: var(--portal-text, var(--screen-text-primary));
  border-radius: 999px;
  box-shadow: none;
}

.apply-form .app-button[type='submit']:hover:not(:disabled) { transform: none; }

.apply-form__tip {
  text-align: center;
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-xs);
}

html[data-portal-theme='tech'] .apply-form__input {
  background: var(--portal-bg);
}
html[data-portal-theme='tech'] .apply-form__input:not(.is-error, :focus) {
  border-color: var(--portal-border);
}
html[data-portal-theme='tech'] .apply-form .app-button[type='submit'] {
  background: var(--portal-accent);
  border-radius: 7px;
  font-weight: 650;
}
html[data-portal-theme='tech'] .apply-form .app-button[type='submit']:hover:not(:disabled) {
  background: color-mix(in srgb, var(--portal-accent) 88%, white);
}
@media (prefers-reduced-motion: no-preference) {
  .apply-form__error { animation: application-error-show 190ms ease-out both; }
}

@keyframes application-error-show {
  from { opacity: .25; transform: translateY(3px); }
  to { opacity: 1; transform: translateY(0); }
}

@media (prefers-reduced-motion: reduce) {
  .apply-form__input,
  .apply-form__upload { transition: none; }
}
</style>
