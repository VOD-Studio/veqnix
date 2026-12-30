<template>
  <!-- 发起群任务弹窗：标题 + 说明 + 可选到点提醒（确认对象为创建时全体在群成员）；
       外壳用系统 AppModal，主题贴合/焦点圈定/遮罩关闭由其统一保证 -->
  <AppModal :fullscreen="inApp" :model-value="visible" title="发起群任务" placement="center" width="420px"
            :dialog-id="dialogId" :dismissible="!submitting" @update:model-value="emit('close')">
    <label class="collab-dialog__field">
      <span>任务标题</span>
      <input ref="titleInputEl" v-model="title" type="text" maxlength="60"
             placeholder="例如：本周五前提交月度报表（1~60 字）" @keydown.enter.prevent="submit" />
    </label>

    <label class="collab-dialog__field">
      <span>任务说明<em>可选</em></span>
      <textarea v-model="description" maxlength="500" rows="3" placeholder="补充说明（最多 500 字）"></textarea>
    </label>

    <div class="collab-dialog__field">
      <span>提醒时间<em>可选；到点全员弹提醒</em></span>
      <div class="collab-dialog__remind">
        <input v-model="remindEnabled" type="checkbox" class="collab-dialog__checkbox"
               :aria-label="`启用提醒${remindEnabled ? '，时间 ' + (remindTime || '待选择') : ''}`" />
        <el-config-provider :locale="zhCn">
          <el-date-picker v-model="remindTime" type="datetime" class="collab-date-editor"
                          :disabled="!remindEnabled" :disabled-date="disabledDate"
                          :clearable="false" :show-now="false"
                          aria-label="提醒时间" placeholder="选择提醒时间"
                          :append-to="'#' + dialogId" popper-class="collab-date-popper"
                          value-format="YYYY-MM-DDTHH:mm" format="YYYY-MM-DD HH:mm" />
        </el-config-provider>
      </div>
    </div>

    <section v-if="!federated" class="items">
      <div><strong>物品清单</strong><button type="button" :disabled="items.length >= 20 || submitting" @click="addItem">＋ 添加</button></div>
      <div v-for="(item,index) in items" :key="item.key">
        <input v-model="item.content" maxlength="60" :aria-label="'清单项 ' + (index+1)" placeholder="准备事项" />
        <button v-if="inApp" class="owner-picker" type="button" :aria-label="'负责人 ' + (index+1)"
                @click="chooseOwner(item)">{{ ownerName(item.assigneeId) || '暂不指定' }} ▾</button>
        <select v-else v-model="item.assigneeId" :aria-label="'负责人 ' + (index+1)">
          <option :value="null">暂不指定</option>
          <option v-for="member in members" :key="member.userId" :value="member.userId">{{ groupMemberName(member, remarks) }}</option>
        </select>
        <button v-if="index" type="button" aria-label="上移" @click="items.splice(index-1,0,...items.splice(index,1))">↑</button>
        <button type="button" aria-label="移除清单项" @click="items.splice(index,1)">×</button>
      </div>
      <p v-if="items.length && canFederate">有清单的任务仅限本站群成员。</p>
    </section>
    <label v-if="canFederate" class="collab-dialog__federation">
      <input v-model="federated" type="checkbox" class="collab-dialog__checkbox" :disabled="submitting || !!items.length" />
      <span>同步到跨站群</span>
    </label>
    <p v-if="canFederate" class="collab-dialog__scope">
      {{ federated ? '各站成员均可查看任务、确认和查看进度。' : '仅本站群成员可见和确认。' }}
    </p>

    <template #footer>
      <div class="collab-dialog__actions">
        <AppButton type="plain" :disabled="submitting" @click="close">取消</AppButton>
        <AppButton :loading="submitting" :disabled="!canSubmit" @click="submit">
          {{ submitting ? '发布中…' : '发布任务' }}
        </AppButton>
      </div>
    </template>
  </AppModal>
  <AppModal :model-value="!!ownerItem && visible" placement="sheet" title="选择负责人" @update:model-value="ownerItem = null">
    <div class="owner-list">
      <button v-for="person in members" :key="person.userId" type="button" :aria-pressed="owner === person.userId"
              @click="owner = person.userId">
        <span>{{ ownerName(person.userId) }}</span>
        <small>{{ Number(person.role) === 1 ? '群主' : Number(person.role) === 2 ? '管理员' : '群成员' }}</small>
      </button>
      <button type="button" :aria-pressed="owner == null" @click="owner = null">暂不指定</button>
    </div>
    <template #footer><AppButton block @click="assignOwner">完成</AppButton></template>
  </AppModal>
</template>

<script setup>
import feedback from '@/utils/feedback'
import { computed, ref, useId, watch } from 'vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import { inApp } from '@/screen/shared/native'
import AppModal from '@/screen/shared/ui/AppModal.vue'
// Element Plus 日期时间选择器：门户切片不走 adminUi 全量注册，局部按需引入
// （组件走 EP ESM 可 tree-shake；样式只引 date-picker 相关，避免主包膨胀）
import { ElConfigProvider, ElDatePicker } from 'element-plus'
import zhCn from 'element-plus/es/locale/lang/zh-cn'
import 'element-plus/es/components/date-picker/style/css'
import './collab-date-theme.css'
import { useRemarkStore } from '@/screen/app/store/remark'
import { groupMemberName } from '@/screen/entities/im/mentions'
import { useImStore } from '@/screen/app/store/im'

const props = defineProps({
  canFederate: Boolean,
  visible: { type: Boolean, default: false },
  groupId: { type: [String, Number], default: null }
})
const emit = defineEmits(['close', 'created'])
const dialogId = 'group-task-create-' + useId()

const im = useImStore()
const remarks = useRemarkStore()
const federated = ref(false)
const items = ref([])
const ownerItem = ref(null)
const owner = ref(null)
function ownerName(id) {
  const person = members.value.find(m => m.userId === id)
  return person && groupMemberName(person, remarks)
}
function chooseOwner(item) {
  ownerItem.value = item
  owner.value = item.assigneeId
}
function assignOwner() {
  if (ownerItem.value && (owner.value == null || ownerName(owner.value))) ownerItem.value.assigneeId = owner.value
  ownerItem.value = null
}
watch(() => props.visible, () => { ownerItem.value = null })
let serial = 0
const members = computed(() => (im.groupMembers[props.groupId] || []).filter(m => String(m.status) === '0' && m.userId && !m.bot))
function addItem() {
  if (items.value.length >= 20) return
  items.value.push({ key: ++serial, content: '', assigneeId: null })
  im.loadGroupMembers(props.groupId).catch(() => feedback.warning('成员读取失败，可稍后指定负责人'))
}
const title = ref('')
const description = ref('')
const remindEnabled = ref(false)
const remindTime = ref('')
const submitting = ref(false)
const titleInputEl = ref(null)

function disabledDate(date) {
  return date.getTime() < new Date().setHours(0, 0, 0, 0)
}

const canSubmit = computed(() => title.value.trim().length > 0
  && title.value.trim().length <= 60
  && (!remindEnabled.value || Boolean(remindTime.value)))

watch(() => props.visible, (value) => {
  if (!value) return
  items.value = []
  federated.value = false
  title.value = ''
  description.value = ''
  remindEnabled.value = false
  remindTime.value = ''
  window.setTimeout(() => titleInputEl.value?.focus(), 60)
})

function close() {
  if (submitting.value) return
  emit('close')
}

async function submit() {
  const normalized = title.value.trim()
  if (!normalized) {
    feedback.warning('请填写任务标题')
    return
  }
  if (remindEnabled.value && !remindTime.value) {
    feedback.warning('请选择提醒时间，或关闭提醒')
    return
  }
  if (remindEnabled.value && !(new Date(remindTime.value).getTime() > Date.now())) {
    feedback.warning('提醒时间必须晚于当前时间')
    return
  }
  const payload = { title: normalized, description: description.value.trim() }
  if (items.value.some(item => !item.content.trim())) {
    feedback.warning('请填写清单内容或移除空白项')
    return
  }
  if (items.value.length && !federated.value) {
    payload.items = items.value.map(({content, assigneeId}) => ({content: content.trim(), assigneeId}))
  }
  if (props.canFederate && federated.value) payload.federated = true
  if (remindEnabled.value) payload.remindTime = remindTime.value
  submitting.value = true
  try {
    const detail = await im.createGroupTask(props.groupId, payload)
    emit('created', detail)
    emit('close')
  } catch (error) {
    feedback.error(error?.message || '任务发布失败，请稍后重试')
  } finally {
    submitting.value = false
  }
}
</script>

<style scoped>
.items {margin-block:14px}
.items div {display:flex;align-items:center;gap:5px;margin-bottom:8px}
.items strong {flex:1}
.items button {min-width:30px;min-height:38px;color:var(--portal-accent)}
.items input,.items select {min-width:0;flex:1;height:41px;border-radius:14px;background:var(--portal-soft);color:inherit;padding-inline:7px}
.items select,.items .owner-picker {max-width:110px}
.items .owner-picker { overflow:hidden;white-space:nowrap;text-overflow:ellipsis;color:var(--screen-color-primary) }
.owner-list {display:grid;gap:6px}
.owner-list button {display:flex;justify-content:space-between;align-items:center;gap:12px;background:var(--screen-bg-wash);min-height:48px;padding:10px 15px;border-radius:16px;color:inherit;text-align:left;overflow-wrap:anywhere}
.owner-list small {flex:none}
.owner-list button[aria-pressed=true] {background:var(--screen-color-primary-soft);color:var(--screen-color-primary);box-shadow:inset 0 0 0 1px currentColor}

/* 弹窗外壳（遮罩/面板/标题栏/关闭钮）由共享 AppModal 提供，主题贴合随其全局适配；
   此处仅保留内容层：字段、日期时间选择、页脚按钮 */
.collab-dialog__field { display:flex;flex-direction:column;gap:6px; }
.collab-dialog__field + .collab-dialog__field { margin-top:14px; }
.collab-dialog__field > span { display:flex;align-items:baseline;gap:6px;font-size:12.5px;font-weight:600;color:var(--screen-text-strong); }
.collab-dialog__field > span em { font-weight:500;font-size:11px;color:var(--screen-text-muted);font-style:normal; }
.collab-dialog__field input[type='text'],
.collab-dialog__field textarea {
  width:100%;padding:9px 11px;border:1px solid var(--screen-border-color-light);border-radius:9px;
  font-size:13px;color:var(--screen-text-primary);background:var(--screen-bg-soft);
  transition:border-color .15s ease;
}
.collab-dialog__field textarea { resize:vertical;min-height:64px; }
.collab-dialog__field input[type='text']:hover { border-color:var(--screen-border-color); }
.collab-dialog__field input[type='text']:focus,
.collab-dialog__field textarea:focus {
  outline:2px solid var(--screen-focus-ring);border-color:transparent;
}
/* 日期时间选择器（Element Plus）：输入框本体与浮层的主题绑定统一在
   collab-date-theme.css（--el-* → --portal-* 根级映射，三主题自动跟随）；
   此处仅做宽度撑满 */
.collab-dialog__field .collab-date-editor { width:100%; }
.collab-dialog__remind { display:flex;align-items:center;gap:9px; }
.collab-dialog__checkbox { width:15px;height:15px;accent-color:var(--screen-color-primary);cursor:pointer; }
.collab-dialog__federation { display:flex;align-items:center;gap:8px;margin-top:14px;color:var(--screen-text-primary);font-size:13px;cursor:pointer; }
.collab-dialog__scope { margin:4px 0 0 22px;color:var(--screen-text-muted);font-size:12px;line-height:1.5; }
/* 页脚按钮区：系统 AppButton 自带主题样式，此处只负责右对齐（与群公告弹窗同款排布） */
.collab-dialog__actions { display:flex;width:100%;flex-wrap:wrap;justify-content:flex-end;gap:8px; }
</style>
