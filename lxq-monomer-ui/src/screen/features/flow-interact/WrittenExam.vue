<template>
  <AppModal placement="center"
    :model-value="open"
    title="个性化题目 · 在线作答"
    width="min(720px, 94vw)"
    @update:model-value="emit('update:open', $event)"
  >
    <p class="written-exam__desc">
      以下 {{ questions.length }} 个话题由 AI 结合你的经历生成。写下思路与判断，一次性提交即可；提交后 AI 会继续整理评估，进度将在本页实时更新。
    </p>

    <div class="exam-progress" role="status">
      <strong>已答 {{ answered }} / {{ questions.length }}</strong>
      <span>{{ draftState }}</span>
      <button v-if="dirty && draftState === '保存失败，请勿刷新'" class="exam-retry" type="button" @click="flushDraft">重试保存</button>
      <button v-else-if="dirty" type="button" @click="flushDraft">保存草稿</button>
    </div>
    <form novalidate @submit.prevent="onSubmit">
      <fieldset v-for="(question, index) in questions" :key="question.id" class="written-exam__thread">
        <legend class="written-exam__legend">
          <span class="written-exam__question-avatar">Q{{ index + 1 }}</span>
          <span>
            <strong>{{ question.type === 'CODING' ? '编程话题' : '案例话题' }}</strong>
            <small>智能面试官 · {{ threadIndex(index) }}</small>
          </span>
        </legend>

        <p class="written-exam__content">{{ question.content }}</p>

        <div class="written-exam__reply">
          <AppAvatar name="我" :size="34" />
          <div>
            <label :for="`answer-${question.id}`">你的回答</label>
            <textarea
              :id="`answer-${question.id}`"
              v-model.trim="answers[question.id]"
              :class="{ 'is-error': errors[question.id], 'is-coding': question.type === 'CODING' }"
              :rows="question.type === 'CODING' ? 9 : 6"
              :placeholder="question.type === 'CODING' ? '写下代码与解题思路…' : '从你的判断出发，完整说说方案…'"
              @input="scheduleDraft" @blur="validateOne(question.id); flushDraft()" :disabled="submitting"
            ></textarea>
            <p v-if="errors[question.id]" class="written-exam__error" role="alert">{{ errors[question.id] }}</p>
          </div>
        </div>
      </fieldset>

      <p v-if="submitError" class="written-exam__error written-exam__error--submit" role="alert">{{ submitError }}</p>
    </form>

    <template #footer>
      <AppButton native-type="button" :loading="submitting" block @click="onSubmit">
        {{ submitting ? '正在提交回答…' : '完成对话并提交' }}
      </AppButton>
    </template>
  </AppModal>
  <AppConfirm :state="confirmState" placement="sheet" @settle="settle" />
</template>

<script setup>
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import feedback from '@/utils/feedback'
import { reactive, ref, watch, onBeforeUnmount, computed } from 'vue'
import { saveExamDraft } from '@/screen/veqnix/api'
import { submitExamAnswers } from '@/screen/entities/flow/api'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'

// 笔试作答（HITL）弹框：进入笔试等待态自动弹出；组件常驻挂载，关窗重开不丢草稿
const props = defineProps({
  open: { type: Boolean, default: false },
  flowId: { type: String, required: true },
  questions: { type: Array, required: true }
})

const emit = defineEmits(['update:open', 'submitted'])
const { confirmState, confirm, settle } = useConfirm()
const answers = reactive({})
const errors = reactive({})
const submitting = ref(false)
const submitError = ref('')

const draftState = ref('')
const dirty = ref(false)
const answered = computed(() => props.questions.filter(q => answers[q.id]?.trim()).length)
let timer
let revision = 0
let pending = Promise.resolve()
watch(() => props.flowId, () => {
  clearTimeout(timer)
  revision++
  dirty.value = false
  draftState.value = ''
  for (const k of Object.keys(answers)) delete answers[k]
  for (const k of Object.keys(errors)) delete errors[k]
})
watch([() => props.questions, () => props.flowId], ([questions]) => {
  for (const q of questions) {
    if (!(q.id in answers)) answers[q.id] = q.answer || ''
  }
  if (!dirty.value && !draftState.value && answered.value) draftState.value = '已恢复草稿'
}, { immediate: true })
function scheduleDraft() {
  dirty.value = true
  revision++
  draftState.value = '尚未保存'
  clearTimeout(timer)
  timer = setTimeout(flushDraft, 450)
}
function flushDraft() {
  clearTimeout(timer)
  if (!dirty.value || submitting.value) return
  const id = props.flowId
  const rev = revision
  const payload = props.questions.map(q => ({ questionId: q.id, answer: answers[q.id] || '' }))
  dirty.value = false
  draftState.value = '保存中…'
  pending = pending.then(() => saveExamDraft(id, payload)).then(() => {
    if (rev === revision) draftState.value = '草稿已保存'
  }).catch(() => {
    if (rev !== revision) return
    dirty.value = true
    draftState.value = '保存失败，请勿刷新'
  })
}
watch(() => props.open, open => { if (!open) flushDraft() })
window.addEventListener('online', flushDraft)
onBeforeUnmount(() => {
  window.removeEventListener('online', flushDraft)
  flushDraft()
})
function threadIndex(index) {
  return ['其一', '其二', '其三', '其四', '其五', '其六'][index] || `第 ${index + 1} 题`
}

function validateOne(id) {
  errors[id] = answers[id] ? '' : '这段对话还没有回答'
}

async function onSubmit() {
  props.questions.forEach((question) => validateOne(question.id))
  if (Object.values(errors).some(Boolean)) {
    submitError.value = '还有话题没有回答，请检查后再提交。'
    return
  }

  if (submitting.value || !props.questions.length || confirmState.value.open) return
  const currentFlow = props.flowId
  const ok = await confirm({
    title: '确认交卷？',
    message: '已回答全部 ' + answered.value + ' 道题。交卷后无法再修改。',
    confirmText: '确认交卷',
    cancelText: '继续检查'
  })
  if (!ok || submitting.value || !props.open || props.flowId !== currentFlow) return
  clearTimeout(timer)
  submitting.value = true
  submitError.value = ''
  try {
    await pending
    if (!props.open || currentFlow !== props.flowId) return
    await submitExamAnswers(currentFlow, {
      answers: props.questions.map((question) => ({ questionId: question.id, answer: answers[question.id] }))
    })
    dirty.value = false
    emit('update:open', false)
    feedback.success('笔试答案已提交')
    emit('submitted')
  } catch (exception) {
    feedback.error(exception.message || '提交失败，请稍后重试')
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.exam-retry { min-height: 44px; padding: 0 14px; border-radius: 22px; background: var(--screen-bg-soft); color: var(--screen-color-primary); }
.exam-progress { display:flex;flex-wrap:wrap;align-items:center;gap:10px;padding:12px 16px;color:var(--screen-text-primary);background:rgba(113,83,237,.09);border-radius:14px;font-size:14px }
.exam-progress strong { margin-right:auto }
.exam-progress button { border:0;background:transparent;color:inherit;text-decoration:underline;min-height:40px }
.written-exam__desc {
  margin: 0 0 var(--screen-space-sm);
  color: var(--screen-text-regular);
  font-size: var(--screen-font-sm);
  line-height: 1.8;
}

.written-exam__thread {
  min-width: 0;
  margin: 0;
  padding: 22px 0;
  border: 0;
  border-bottom: 1px solid var(--screen-border-color-light);
}

.written-exam__legend {
  display: flex;
  align-items: center;
  gap: 10px;
  padding: 0;
}

.written-exam__question-avatar {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  width: 34px;
  height: 34px;
  color: #f8f2e9;
  background: #4d534b;
  border-radius: 50%;
  font-family: var(--screen-font-serif);
  font-size: 9px;
  font-weight: 700;
}

.written-exam__legend strong,
.written-exam__legend small {
  display: block;
}

.written-exam__legend strong {
  color: var(--screen-text-primary);
  font-size: 11px;
}

.written-exam__legend small {
  margin-top: 1px;
  color: var(--screen-text-secondary);
  font-size: 9px;
  font-weight: 400;
}

.written-exam__content {
  margin: 18px 0 0 44px;
  color: var(--screen-text-primary);
  font-family: var(--screen-font-serif);
  font-size: 15px;
  line-height: 1.9;
  white-space: pre-line;
}

.written-exam__reply {
  display: grid;
  grid-template-columns: 34px minmax(0, 1fr);
  gap: 10px;
  margin: 20px 0 0 44px;
  padding-top: 17px;
  border-top: 1px dashed var(--screen-border-color);
}

.written-exam__reply label {
  display: block;
  margin-bottom: 7px;
  color: var(--screen-color-primary);
  font-size: 9px;
  font-weight: 650;
  letter-spacing: 0.5px;
}

.written-exam__reply textarea {
  width: 100%;
  padding: 13px 14px;
  color: var(--screen-text-primary);
  background: var(--screen-bg-page);
  border: 1px solid var(--screen-border-color-light);
  border-radius: 8px;
  outline: none;
  resize: vertical;
  font-family: var(--screen-font-serif);
  font-size: 12px;
  line-height: 1.85;
}

.written-exam__reply textarea.is-coding {
  background: #292d2a;
  color: #ece7df;
  font-family: 'JetBrains Mono', Consolas, monospace;
}

.written-exam__reply textarea:focus {
  background: var(--screen-bg-card);
  border-color: var(--screen-color-primary);
}

.written-exam__reply textarea.is-coding:focus {
  background: #292d2a;
}

.written-exam__reply textarea.is-error {
  border-color: var(--screen-color-danger);
}

.written-exam__error {
  margin-top: 7px;
  color: var(--screen-color-danger);
  font-size: 10px;
}

.written-exam__error--submit {
  text-align: center;
  font-size: var(--screen-font-xs);
}

@media (max-width: 520px) {
  .written-exam__content,
  .written-exam__reply {
    margin-left: 0;
  }
}
</style>
