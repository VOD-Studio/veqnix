<template>
  <!-- 发起群投票弹窗：标题 + 单选/多选 + 2~10 个选项 + 可选截止时间；
       外壳用系统 AppModal，主题贴合/焦点圈定/遮罩关闭由其统一保证 -->
  <AppModal :fullscreen="inApp" :model-value="visible" title="发起群投票" placement="center" width="440px"
            :dialog-id="dialogId" :dismissible="!submitting" @update:model-value="emit('close')">
    <label class="collab-dialog__field">
      <span>投票标题</span>
      <input v-model="title" type="text" maxlength="60" autofocus
             placeholder="例如：周五团建去哪儿（1~60 字）" @keydown.enter.prevent="submit" />
    </label>

    <div class="collab-dialog__field">
      <span>投票模式</span>
      <div class="collab-dialog__modes" role="radiogroup" aria-label="投票模式">
        <button type="button" role="radio" :aria-checked="mode === 1" :class="{ 'is-active': mode === 1 }"
                @click="mode = 1">单选</button>
        <button type="button" role="radio" :aria-checked="mode === 2" :class="{ 'is-active': mode === 2 }"
                @click="mode = 2">多选</button>
      </div>
    </div>

    <div class="collab-dialog__field">
      <span>选项（{{ options.length }}/10）<em>至少 2 个，每个 ≤60 字</em></span>
      <div class="collab-dialog__options">
        <div v-for="(option, index) in options" :key="index" class="collab-dialog__option-row">
          <input v-model="options[index]" type="text" maxlength="60"
                 :placeholder="`选项 ${index + 1}`" @keydown.enter.prevent="addOption" />
          <button v-if="index > 0" type="button" class="collab-dialog__option-remove"
                  :aria-label="'上移选项 ' + (index + 1)" :disabled="submitting"
                  @click="options.splice(index - 1, 0, ...options.splice(index, 1))">↑</button>
          <button v-if="options.length > 2" type="button" class="collab-dialog__option-remove"
                  :aria-label="`删除选项 ${index + 1}`" @click="options.splice(index, 1)">
            <AppIcon name="close" :size="12" />
          </button>
        </div>
      </div>
      <button v-if="options.length < 10" type="button" class="collab-dialog__option-add" @click="addOption">
        <AppIcon name="plus" :size="13" /> 添加选项
      </button>
    </div>

    <div class="collab-dialog__field">
      <span>截止时间<em>可选；不填则手动截止</em></span>
      <div class="collab-dialog__remind">
        <input v-model="endEnabled" type="checkbox" class="collab-dialog__checkbox"
               :aria-label="`启用截止时间${endEnabled ? '，时间 ' + (endTime || '待选择') : ''}`" />
        <el-config-provider :locale="zhCn">
          <el-date-picker v-model="endTime" type="datetime" class="collab-date-editor"
                          :disabled="!endEnabled" :disabled-date="disabledDate"
                          :clearable="false" :show-now="false"
                          aria-label="截止时间" placeholder="选择截止时间"
                          :append-to="'#' + dialogId" popper-class="collab-date-popper"
                          value-format="YYYY-MM-DDTHH:mm" format="YYYY-MM-DD HH:mm" />
        </el-config-provider>
      </div>
    </div>

    <label v-if="canFederate" class="collab-dialog__federation">
      <input v-model="federated" type="checkbox" class="collab-dialog__checkbox" :disabled="submitting" />
      <span>同步到跨站群</span>
    </label>
    <p v-if="canFederate" class="collab-dialog__scope">
      {{ federated ? '两站群成员均可投票，并可查看每个选项的投票人。' : '仅本站群成员可见和参与。' }}
    </p>

    <template #footer>
      <div class="collab-dialog__actions">
        <AppButton type="plain" :disabled="submitting" @click="close">取消</AppButton>
        <AppButton :loading="submitting" :disabled="!canSubmit" @click="submit">
          {{ submitting ? '发布中…' : '发起投票' }}
        </AppButton>
      </div>
    </template>
  </AppModal>
</template>

<script setup>
import { inApp } from '@/screen/shared/native'
import feedback from '@/utils/feedback'
import { computed, ref, useId, watch } from 'vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
// Element Plus 日期时间选择器：门户切片不走 adminUi 全量注册，局部按需引入
import { ElConfigProvider, ElDatePicker } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/es/components/date-picker/style/css'
import './collab-date-theme.css'
import { useImStore } from '@/screen/app/store/im'

const props = defineProps({
  visible: { type: Boolean, default: false },
  groupId: { type: [String, Number], default: null },
  canFederate: Boolean
})
const emit = defineEmits(['close', 'created'])
const dialogId = 'group-vote-create-' + useId()

const im = useImStore()
const title = ref('')
const mode = ref(1)
const options = ref(['', ''])
const endEnabled = ref(false)
const endTime = ref('')
const federated = ref(false)
const submitting = ref(false)

function disabledDate(date) {
  return date.getTime() < new Date().setHours(0, 0, 0, 0)
}

const filledOptions = computed(() => options.value.map((item) => item.trim()).filter(Boolean))

const canSubmit = computed(() => title.value.trim().length > 0
  && filledOptions.value.length >= 2
  && filledOptions.value.length === options.value.length
  && (!endEnabled.value || Boolean(endTime.value)))

watch(() => props.visible, (value) => {
  if (!value) return
  title.value = ''
  mode.value = 1
  options.value = ['', '']
  endEnabled.value = false
  endTime.value = ''
  federated.value = false
})

function close() {
  if (submitting.value) return
  emit('close')
}

function addOption() {
  if (options.value.length >= 10) return
  options.value.push('')
}

async function submit() {
  const normalized = title.value.trim()
  if (!normalized) {
    feedback.warning('请填写投票标题')
    return
  }
  if (filledOptions.value.length < 2 || filledOptions.value.length !== options.value.length) {
    feedback.warning('请填写完整的 2~10 个选项')
    return
  }
  const duplicate = filledOptions.value.findIndex((option,i,list) => list.indexOf(option) !== i)
  if (duplicate >= 0) {
    feedback.warning('第 ' + (duplicate+1) + ' 项与其他选项重复，请修改或删除。')
    return
  }
  if (endEnabled.value && !endTime.value) {
    feedback.warning('请选择截止时间，或关闭截止时间')
    return
  }
  if (endEnabled.value && !(new Date(endTime.value).getTime() > Date.now())) {
    feedback.warning('截止时间必须晚于当前时间')
    return
  }
  const payload = { title: normalized, mode: mode.value, options: filledOptions.value }
  if (endEnabled.value) payload.endTime = endTime.value
  if (props.canFederate && federated.value) payload.federated = true
  submitting.value = true
  try {
    const detail = await im.createGroupVote(props.groupId, payload)
    emit('created', detail)
    emit('close')
  } catch (error) {
    feedback.error(error?.message || '投票发起失败，请稍后重试')
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
/* 弹窗外壳（遮罩/面板/标题栏/关闭钮）由共享 AppModal 提供，主题贴合随其全局适配；
   此处仅保留内容层：字段、模式切换、选项编辑、日期时间选择、页脚按钮 */
.collab-dialog__field { display:flex;flex-direction:column;gap:7px; }
.collab-dialog__field + .collab-dialog__field { margin-top:14px; }
.collab-dialog__field > span { display:flex;align-items:baseline;gap:6px;font-size:12.5px;font-weight:600;color:var(--screen-text-strong); }
.collab-dialog__field > span em { font-weight:500;font-size:11px;color:var(--screen-text-muted);font-style:normal; }
.collab-dialog__field input[type='text'] {
  width:100%;padding:9px 11px;border:1px solid var(--screen-border-color-light);border-radius:9px;
  font-size:13px;color:var(--screen-text-primary);background:var(--screen-bg-soft);
  transition:border-color .15s ease;
}
.collab-dialog__field input[type='text']:hover { border-color:var(--screen-border-color); }
.collab-dialog__field input[type='text']:focus {
  outline:2px solid var(--screen-focus-ring);border-color:transparent;
}
/* 日期时间选择器（Element Plus）：输入框本体与浮层的主题绑定统一在
   collab-date-theme.css（--el-* → --portal-* 根级映射，三主题自动跟随）；
   此处仅做宽度撑满与高度对齐 */
.collab-dialog__field .collab-date-editor { width:100%; }
.collab-dialog__modes { display:flex;gap:6px; }
.collab-dialog__modes button { flex:1;padding:8px 0;border-radius:9px;border:1px solid var(--screen-border-color-light);color:var(--screen-text-secondary);font-size:12.5px;font-weight:600;background:transparent;cursor:pointer;font-family:inherit;transition:border-color .15s ease,color .15s ease,background-color .15s ease; }
.collab-dialog__modes button:hover:not(.is-active) { border-color:var(--screen-border-color);color:var(--screen-text-primary); }
.collab-dialog__modes button.is-active { color:var(--screen-text-on-primary);background:var(--screen-color-primary);border-color:transparent; }
.collab-dialog__options { display:flex;flex-direction:column;gap:7px; }
.collab-dialog__option-row { display:flex;align-items:center;gap:7px; }
.collab-dialog__option-row input { flex:1; }
.collab-dialog__option-remove { display:inline-flex;padding:7px;border-radius:8px;color:var(--screen-text-muted); }
.collab-dialog__option-add { display:inline-flex;align-items:center;gap:5px;align-self:flex-start;padding:7px 12px;border-radius:9px;border:1px dashed var(--screen-border-color-light);color:var(--screen-text-secondary);font-size:12px;font-weight:600; }
.collab-dialog__remind { display:flex;align-items:center;gap:9px; }
.collab-dialog__checkbox { width:15px;height:15px;accent-color:var(--screen-color-primary);cursor:pointer; }
.collab-dialog__federation { display:flex;align-items:center;gap:8px;margin-top:14px;color:var(--screen-text-primary);font-size:13px;cursor:pointer; }
.collab-dialog__scope { margin:4px 0 0 22px;color:var(--screen-text-muted);font-size:12px;line-height:1.5; }
/* 页脚按钮区：系统 AppButton 自带主题样式，此处只负责右对齐（与群公告弹窗同款排布） */
.collab-dialog__actions { display:flex;width:100%;flex-wrap:wrap;justify-content:flex-end;gap:8px; }
</style>
