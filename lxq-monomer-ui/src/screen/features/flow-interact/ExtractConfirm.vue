<template>
  <AppModal placement="center"
    :model-value="open"
    title="请确认你的信息"
    width="min(600px, 94vw)"
    @update:model-value="emit('update:open', $event)"
  >
    <p class="extract-confirm__desc">
      AI 从简历中识别的联系方式与你填写的不完全一致，请逐项选择要保留的值。确认后筛选流程将继续。
    </p>

    <div class="extract-confirm__fields">
      <!-- 不一致字段：逐项二选一 -->
      <div v-for="c in conflicts" :key="c.field" class="extract-confirm__field">
        <p class="extract-confirm__label">{{ c.label }}</p>
        <div class="extract-confirm__options" role="radiogroup" :aria-label="c.label"
             v-sliding-highlight="{ items: '.extract-confirm__option', selected: '.extract-confirm__option.is-active' }">
          <label
            class="extract-confirm__option"
            :class="{ 'is-active': choices[c.field] === 'form' }"
          >
            <input v-model="choices[c.field]" type="radio" :name="`extract-${c.field}`" value="form" />
            <span class="extract-confirm__option-source">我填写的</span>
            <span class="extract-confirm__option-value">{{ c.formValue }}</span>
          </label>
          <label
            class="extract-confirm__option"
            :class="{ 'is-active': choices[c.field] === 'extracted' }"
          >
            <input v-model="choices[c.field]" type="radio" :name="`extract-${c.field}`" value="extracted" />
            <span class="extract-confirm__option-source">简历识别的</span>
            <span class="extract-confirm__option-value">{{ c.extractedValue }}</span>
          </label>
        </div>
      </div>

      <!-- 一致字段：仅展示，无需选择 -->
      <div v-for="f in agreedFields" :key="f.key" class="extract-confirm__field extract-confirm__field--agreed">
        <p class="extract-confirm__label">{{ f.label }}</p>
        <p class="extract-confirm__agreed-value">
          {{ f.value || '—' }}
          <span class="extract-confirm__agreed-tag">一致</span>
        </p>
      </div>
    </div>

    <p v-if="submitError" class="extract-confirm__error" role="alert">{{ submitError }}</p>

    <template #footer>
      <AppButton native-type="button" :loading="submitting" block @click="onSubmit">
        {{ submitting ? '正在确认…' : '确认无误，继续筛选' }}
      </AppButton>
    </template>
  </AppModal>
</template>

<script setup>
import feedback from '@/utils/feedback'
import { computed, reactive, ref, watch } from 'vue'
import { confirmExtract } from '@/screen/entities/flow/api'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'

// 信息确认（HITL）弹框：姓名/手机/邮箱中「与简历识别不一致」的字段逐项二选一，一致的仅展示
const props = defineProps({
  open: { type: Boolean, default: false },
  flowId: { type: String, required: true },
  // 候选人当前信息（快照中的 candidate，即表单填写值，作为一致字段展示与兜底）
  candidate: { type: Object, default: () => ({}) },
  // 快照 extractConflicts：[{ field, label, formValue, extractedValue }]
  conflicts: { type: Array, default: () => [] }
})

const emit = defineEmits(['update:open', 'confirmed'])

const FIELD_DEFS = [
  { key: 'name', label: '姓名' },
  { key: 'phone', label: '手机号' },
  { key: 'email', label: '邮箱' }
]

// 每个冲突字段的取值来源：form=我填写的 / extracted=简历识别的（默认我填写的）
const choices = reactive({ name: 'form', phone: 'form', email: 'form' })
// 弹框每次打开时重置为默认选择，避免残留上次未提交的选择
watch(() => props.open, (open) => {
  if (open) {
    Object.keys(choices).forEach((k) => { choices[k] = 'form' })
    submitError.value = ''
  }
})

// 无冲突（双方一致或简历未识别到）的字段：直接展示表单值
const agreedFields = computed(() => {
  const conflictKeys = new Set(props.conflicts.map((c) => c.field))
  return FIELD_DEFS.filter((f) => !conflictKeys.has(f.key))
    .map((f) => ({ ...f, value: props.candidate?.[f.key] }))
})

const submitting = ref(false)
const submitError = ref('')

const validators = {
  name: (v) => (v ? '' : '姓名不能为空'),
  phone: (v) => (/^1[3-9]\d{9}$/.test(v) ? '' : '手机号格式不正确'),
  email: (v) => (/^[\w.%+-]+@[\w-]+(\.[\w-]+)+$/.test(v) ? '' : '邮箱格式不正确')
}

function finalValue(key) {
  const conflict = props.conflicts.find((c) => c.field === key)
  if (!conflict) return props.candidate?.[key] || ''
  return choices[key] === 'extracted' ? conflict.extractedValue : conflict.formValue
}

async function onSubmit() {
  const payload = { name: finalValue('name'), phone: finalValue('phone'), email: finalValue('email') }
  const firstError = Object.keys(validators).map((k) => validators[k](payload[k])).find(Boolean)
  if (firstError) {
    submitError.value = firstError
    return
  }

  submitting.value = true
  submitError.value = ''
  try {
    await confirmExtract(props.flowId, payload)
    emit('update:open', false)
    feedback.success('信息已确认')
    emit('confirmed')
  } catch (e) {
    feedback.error(e?.message || '确认失败，请稍后重试')
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.extract-confirm__desc {
  margin: 0 0 var(--screen-space-md);
  color: var(--screen-text-regular);
  font-size: var(--screen-font-sm);
  line-height: 1.8;
}

.extract-confirm__fields {
  display: flex;
  flex-direction: column;
  gap: var(--screen-space-md);
}

.extract-confirm__label {
  margin-bottom: var(--screen-space-xs);
  font-size: var(--screen-font-xs);
  font-weight: 600;
  color: var(--screen-text-secondary);
  letter-spacing: 1px;
}

.extract-confirm__options {
  --sliding-highlight-background: var(--screen-bg-soft);
  --sliding-highlight-radius: var(--screen-radius-md);
  --sliding-selected-background: var(--screen-color-cinnabar-soft);
  --sliding-selected-shadow: inset 0 0 0 2px var(--screen-color-cinnabar);
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: var(--screen-space-sm);
}

.extract-confirm__option {
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding: 10px 12px;
  border: 1px solid var(--screen-border-color);
  border-radius: var(--screen-radius-md);
  cursor: pointer;
  transition: border-color var(--screen-transition-fast);
}

.extract-confirm__option:hover {
  border-color: var(--screen-color-primary);
}

.extract-confirm__option:has(:focus-visible) {
  outline: 2px solid var(--screen-color-primary);
  outline-offset: 2px;
}

.extract-confirm__option input {
  position: absolute;
  opacity: 0;
  pointer-events: none;
}

.extract-confirm__option-source {
  font-size: 11px;
  font-weight: 600;
  color: var(--screen-text-secondary);
}

.extract-confirm__option.is-active .extract-confirm__option-source {
  color: var(--screen-color-cinnabar);
}

.extract-confirm__option-value {
  font-size: var(--screen-font-sm);
  font-weight: 600;
  word-break: break-all;
}

.extract-confirm__agreed-value {
  display: flex;
  align-items: center;
  gap: 8px;
  font-size: var(--screen-font-sm);
}

.extract-confirm__agreed-tag {
  padding: 1px 8px;
  border-radius: 999px;
  background: var(--screen-color-success-soft);
  color: var(--screen-color-success);
  font-size: 11px;
}

.extract-confirm__error {
  margin-top: var(--screen-space-md);
  color: var(--screen-color-danger);
  font-size: var(--screen-font-xs);
}

@media (max-width: 520px) {
  .extract-confirm__options {
    grid-template-columns: 1fr;
  }
}
</style>
