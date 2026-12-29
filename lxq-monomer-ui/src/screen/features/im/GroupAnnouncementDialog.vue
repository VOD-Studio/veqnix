<template>
  <AppModal :model-value="visible" :container="container" title="群公告" placement="center"
            :width="editing ? '460px' : '400px'" :fullscreen="inApp || (enlarged && !editing)"
            :dismissible="!saving" @update:model-value="requestClose" @closed="emit('closed')">
    <p v-if="loading" class="group-announcement-dialog__detail" role="status">正在加载群公告…</p>
    <p v-else-if="loadError" class="group-announcement-dialog__error" role="alert">{{ loadError }}</p>
    <template v-else-if="editing">
      <label class="group-announcement-dialog__label" :for="editorId">公告内容</label>
      <textarea :id="editorId" ref="editor" v-model="draft" class="group-announcement-dialog__editor" maxlength="2000"
                :disabled="saving" :readonly="Boolean(confirmation)" :aria-describedby="countId" />
      <p :id="countId" class="group-announcement-dialog__count">{{ draft.length }}/2000</p>
    </template>
    <article v-else-if="announcement?.content" :id="readerId" tabindex="0" aria-label="公告正文"
             class="group-announcement-dialog__reader" :class="{ 'is-enlarged': enlarged }">
      <p class="group-announcement-dialog__body">{{ announcement.content }}</p>
      <footer v-if="announcement.updatedAt" class="group-announcement-dialog__byline">
        <span>{{ im.groupDisplayName(groupId, announcement.updatedBy, announcement.updatedByName || '群成员') }}</span>
        <time :datetime="announcement.updatedAt.replace(' ', 'T')">{{ announcement.updatedAt.slice(0, 16).replace('T', ' ') }}</time>
      </footer>
    </article>
    <div v-else class="group-announcement-dialog__empty">
      <AppIcon name="megaphone" :size="21" aria-hidden="true" />
      <p class="group-announcement-dialog__detail">该群还没有公告</p>
    </div>

    <template #footer>
      <div class="group-announcement-dialog__footer">
        <p v-if="confirmation" class="group-announcement-dialog__prompt" role="status">
          {{ removalCopy[confirmation]?.prompt || '还有未保存的修改，是否放弃？' }}
        </p>
        <div class="group-announcement-dialog__actions">
          <template v-if="confirmation">
            <AppButton ref="keepButton" type="plain" :disabled="saving" @click="cancelConfirmation">
              {{ confirmingDeletion ? '取消' : '保持编辑' }}
            </AppButton>
            <AppButton v-if="confirmingDeletion" type="danger" :loading="saving" @click="save('')">确认删除</AppButton>
            <AppButton v-else-if="confirmation === 'clear'" type="danger" @click="save('')">确认清空</AppButton>
            <AppButton v-else type="danger" @click="discard">放弃修改</AppButton>
          </template>
          <template v-else-if="editing">
            <AppButton type="plain" :disabled="saving" @click="requestCancel">取消</AppButton>
            <AppButton :loading="saving" :disabled="!dirty || !announcement?.canEdit" @click="requestSave">保存</AppButton>
          </template>
          <template v-else>
            <button v-if="!loading && !loadError && announcement?.content" type="button"
                    class="group-announcement-dialog__scale" :aria-controls="readerId" @click="enlarged = !enlarged">
              <AppIcon name="window-maximize" :size="15" aria-hidden="true" />
              {{ inApp ? (enlarged ? '标准字号' : '放大阅读') : (enlarged ? '退出全屏' : '全屏阅读') }}
            </button>
            <AppButton v-if="!loading && !loadError && announcement?.canEdit && announcement.content"
                       ref="deleteButton" type="danger" @click="ask('delete')">删除公告</AppButton>
            <AppButton :type="!loading && !loadError && announcement?.canEdit ? 'plain' : 'primary'" @click="requestClose">我知道了</AppButton>
            <AppButton v-if="loadError" type="plain" @click="load">重新加载</AppButton>
            <AppButton v-else-if="!loading && announcement?.canEdit" ref="editButton" @click="beginEdit">编辑公告</AppButton>
          </template>
        </div>
      </div>
    </template>
  </AppModal>
</template>

<script setup>
import { inApp } from '@/screen/shared/native'
import { computed, nextTick, ref, useId, watch } from 'vue'
import { useImStore } from '@/screen/app/store/im'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'

const props = defineProps({
  visible: Boolean,
  groupId: { type: [Number, String], default: null },
  startEditing: Boolean,
  container: { type: Object, default: null }
})
const emit = defineEmits(['close', 'closed', 'notice'])
const im = useImStore()
const editorId = useId()
const countId = useId()
const readerId = useId()
const editor = ref(null)
const editButton = ref(null)
const deleteButton = ref(null)
const keepButton = ref(null)
const loading = ref(false)
const saving = ref(false)
const loadError = ref('')
const editing = ref(false)
const enlarged = ref(false)
const draft = ref('')
const original = ref('')
const confirmation = ref('')
const confirmingDeletion = computed(() => confirmation.value === 'delete')
const announcement = computed(() => im.groupAnnouncements[props.groupId])
const dirty = computed(() => draft.value !== original.value)
const removalCopy = {
  clear: { prompt: '清空后所有成员将看不到公告', success: '已清空群公告' },
  delete: { prompt: '删除后所有成员将看不到公告', success: '已删除群公告' }
}
let generation = 0

async function load() {
  const version = ++generation
  const id = props.groupId
  loading.value = true
  loadError.value = ''
  try {
    const result = await im.loadGroupAnnouncement(id, true)
    if (version !== generation || !props.visible) return
    if (!result) {
      loadError.value = '群公告加载失败，请重试'
      return
    }
    loading.value = false
    if (props.startEditing && announcement.value?.canEdit) beginEdit()
    if (result.unread) await im.markGroupAnnouncementRead(id, result.updatedAt).catch(() => {})
  } catch (error) {
    if (version === generation && props.visible) loadError.value = error?.message || '群公告加载失败，请重试'
  } finally {
    if (version === generation) loading.value = false
  }
}

watch([() => props.visible, () => props.groupId], ([visible, id]) => {
  ++generation
  editing.value = false
  saving.value = false
  confirmation.value = ''
  if (visible && id != null) {
    enlarged.value = false
    load()
  }
}, { immediate: true })

function beginEdit() {
  original.value = draft.value = announcement.value?.content ?? ''
  enlarged.value = false
  editing.value = true
  nextTick(() => editor.value?.focus())
}

function ask(action) {
  confirmation.value = action
  nextTick(() => keepButton.value?.$el.focus())
}

function requestClose() {
  if (saving.value) return
  if (confirmingDeletion.value) cancelConfirmation()
  else if (editing.value && dirty.value) ask('close')
  else emit('close')
}

function requestCancel() {
  if (dirty.value) ask('cancel')
  else finishEdit()
}

function cancelConfirmation() {
  const deleting = confirmingDeletion.value
  confirmation.value = ''
  nextTick(() => (deleting ? deleteButton.value?.$el : editor.value)?.focus())
}

function finishEdit() {
  confirmation.value = ''
  editing.value = false
  nextTick(() => editButton.value?.$el.focus())
}

function discard() {
  const close = confirmation.value === 'close'
  if (close) emit('close')
  else finishEdit()
}

function requestSave() {
  const content = draft.value.trim()
  if (!content && announcement.value?.content) ask('clear')
  else save(content)
}

async function save(content) {
  if (saving.value || !announcement.value?.canEdit) return
  const version = generation
  const id = props.groupId
  const message = removalCopy[confirmation.value]?.success || '群公告已保存'
  const deleting = confirmingDeletion.value
  if (!deleting) confirmation.value = ''
  saving.value = true
  try {
    await im.saveGroupAnnouncement(id, content)
    if (version !== generation || !props.visible) return
    emit('close')
    emit('notice', { message, tone: 'success' })
  } catch (error) {
    if (version !== generation || !props.visible) return
    const fallback = deleting ? '群公告删除失败，请重试' : '群公告保存失败，请重试'
    emit('notice', { message: error?.message || fallback })
    nextTick(() => (deleting ? keepButton.value?.$el : editor.value)?.focus())
  } finally {
    if (version === generation) saving.value = false
  }
}
</script>

<style scoped>
.group-announcement-dialog__reader {
  padding: 14px 16px;
  border: 1px solid var(--screen-border-color-light);
  border-radius: 10px;
  background: var(--portal-soft, var(--screen-bg-soft));
}
.group-announcement-dialog__reader:focus-visible { outline: 2px solid var(--screen-border-focus); outline-offset: -2px; }
.group-announcement-dialog__body {
  margin: 0;
  color: var(--screen-text-primary);
  font-size: 15px;
  white-space: pre-wrap;
  overflow-wrap: anywhere;
  line-height: 1.75;
  /* 字号与弹窗宽度同步切换，不参加全局减弱动效过渡。 */
  transition-property: none;
}
.group-announcement-dialog__reader.is-enlarged {
  max-width: 48rem;
  margin-inline: auto;
  padding: clamp(4px, 2vw, 24px);
  background: transparent;
  border: 0;
}
.group-announcement-dialog__reader.is-enlarged .group-announcement-dialog__body { font-size: 18px; }
.group-announcement-dialog__byline { display: flex; flex-wrap: wrap; gap: 4px 9px; margin-top: 12px; padding-top: 8px; border-top: 1px solid var(--screen-border-color-light); color: var(--screen-text-secondary); font-size: 12px; overflow-wrap: anywhere; }
.group-announcement-dialog__byline time { font-variant-numeric: tabular-nums; }
.group-announcement-dialog__empty { display: grid; place-items: center; gap: 2px; padding: 16px; color: var(--screen-text-secondary); }
.group-announcement-dialog__empty p { margin: 0; }
.group-announcement-dialog__detail { color: var(--screen-text-secondary); font-size: 12px; overflow-wrap: anywhere; }
.group-announcement-dialog__label { display: block; margin-bottom: 6px; color: var(--screen-text-secondary); font-size: 12px; }
.group-announcement-dialog__editor {
  display: block;
  box-sizing: border-box;
  width: 100%;
  min-height: 120px;
  padding: 10px;
  resize: vertical;
  color: var(--screen-text-primary);
  background: var(--screen-bg-soft);
  font-size: 16px;
  border: 1px solid var(--screen-border-color);
  border-radius: 8px;
  overflow-wrap: anywhere;
}
.group-announcement-dialog__editor:focus-visible { outline: 2px solid var(--screen-color-primary); outline-offset: 2px; }
.group-announcement-dialog__count { margin: 4px 0 0; text-align: end; color: var(--screen-text-secondary); font-size: 12px; }
.group-announcement-dialog__error, .group-announcement-dialog__prompt { color: var(--screen-color-cinnabar); overflow-wrap: anywhere; }
.group-announcement-dialog__footer { width: 100%; }
.group-announcement-dialog__prompt { margin: 0 0 6px; font-size: 12px; }
.group-announcement-dialog__actions { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 8px; }
.group-announcement-dialog__scale { display: inline-flex; align-items: center; gap: 6px; margin-inline-end: auto; padding-inline: 8px; border-radius: 6px; color: var(--portal-accent, var(--screen-color-accent)); font-size: 13px; }
.group-announcement-dialog__scale:hover { background: var(--screen-bg-soft); }
.group-announcement-dialog__scale:focus-visible { outline: 2px solid var(--screen-border-focus); outline-offset: -2px; }
.group-announcement-dialog__actions > button { min-height: 36px; padding-inline: 10px; }
@media (max-width: 767px) { .group-announcement-dialog__actions > button { min-height: 40px; } }
</style>
