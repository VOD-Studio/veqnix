<template>
  <button type="button" class="rate" @click="open=true">{{ submitted ? '已收到你的反馈' : '回答反馈' }}</button>
  <AppModal v-if="open" :model-value="open" title="哪里需要改进？" placement="sheet" :dismissible="!busy" @update:model-value="open=false">
    <div class="choices">
      <button v-for="label in reasons" :key="label" :aria-pressed="reason===label" :disabled="busy" type="button" @click="reason=label">{{label}}</button>
    </div>
    <textarea v-model.trim="detail" rows="4" maxlength="500" :disabled="busy" aria-label="补充说明" placeholder="补充说明（选填），请勿包含敏感信息" />
    <template #footer><AppButton :disabled="!reason || busy" @click="submit">提交反馈</AppButton></template>
  </AppModal>
</template>
<script setup>
import { ref } from 'vue'
import { rateAnswer } from '@/screen/entities/ai/api'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import feedback from '@/utils/feedback'

const props = defineProps({messageId: {type:[String,Number], required:true}})
const reasons=['信息不准确','遗漏了内容','没回答问题','其他']
const open=ref(false), busy=ref(false), submitted=ref(false), reason=ref(''), detail=ref('')
async function submit(){
  if(!reason.value || busy.value) return
  busy.value=true
  try {
    await rateAnswer(props.messageId,{reason:reason.value,detail:detail.value})
    submitted.value=true
    open.value=false
    feedback.success('已收到你的反馈')
  } catch (e) {feedback.error(e.message || '提交失败，请重试')}
  finally {busy.value=false}
}
</script>
<style scoped>
.rate {color:var(--on);font-size:13px;min-height:38px}
.choices {display:flex;flex-wrap:wrap;gap:9px}
.choices button {border-radius:20px;padding:10px 15px;background:var(--lg-surface);box-shadow:var(--lg-depth)}
.choices button[aria-pressed=true] {background:var(--lg-action);color:white}
textarea {width:100%;margin-top:20px;border-radius:18px;padding:14px;background:var(--fill);color:var(--ink);border:none}
</style>
