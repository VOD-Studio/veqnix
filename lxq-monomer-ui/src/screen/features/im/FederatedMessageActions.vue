<template>
  <span v-if="message.edited" class="federated-message__edited">已编辑</span>
  <div v-if="reactions.length" class="federated-message__reactions" role="group" aria-label="消息回应" @pointerdown.stop>
    <component v-for="reaction in reactions" :is="canReact ? 'button' : 'span'" :key="reaction.emoji"
               class="federated-message__reaction" :type="canReact ? 'button' : undefined"
               :aria-pressed="canReact ? reacted(reaction.emoji) : undefined"
               :aria-label="`${reaction.media?.alt || reaction.emoji} ${reaction.userIds.length} 人回应`"
               :disabled="canReact ? busy : undefined" @click.stop="canReact && toggleReaction(reaction.emoji)">
      <img v-if="reactionImage(reaction)" class="federated-message__reaction-image"
           :src="reactionImage(reaction)" alt="" aria-hidden="true" loading="lazy"
           @error="failedImages.add(reaction.media.url)" />
      <span v-else aria-hidden="true">{{ reaction.media?.alt || reaction.emoji }}</span>
      <span aria-hidden="true">{{ reaction.userIds.length }}</span>
    </component>
  </div>

  <AppModal v-if="mode" :model-value="dialogOpen" :container="container" :title="mode === 'edit' ? '编辑消息' : '添加回应'"
            :dismissible="!busy" :focus-title="mode === 'react'" width="440px" placement="center"
            @update:model-value="dialogOpen = $event" @closed="mode = ''">
    <form v-if="mode === 'edit'" :id="editFormId" class="federated-message__form" @submit.prevent="submitEdit">
      <label :for="editInputId">消息内容</label>
      <textarea :id="editInputId" v-model="editText" maxlength="2000" rows="4" autofocus :disabled="busy" />
    </form>
    <!-- 图片表情依赖联邦的媒体校验，本站消息只提供 Emoji -->
    <EmojiPicker v-else class="federated-message__picker" reaction-mode :emoji-only="!target?.federationId" :panel-transition="false" :disabled="busy"
                 @select="toggleReaction" @select-sticker="toggleStickerReaction" />
    <p v-if="error" class="federated-message__error" role="alert">{{ error }}</p>
    <template #footer>
      <AppButton type="plain" :disabled="busy" @click="dialogOpen = false">取消</AppButton>
      <AppButton v-if="mode === 'edit'" native-type="submit" :form="editFormId" :loading="busy"
                 :disabled="!canEdit || !editText.trim() || editText.trim() === originalText.trim()">保存修改</AppButton>
    </template>
  </AppModal>
</template>

<script setup>
import { computed, onBeforeUnmount, reactive, ref, shallowRef, useId } from 'vue'
import { reactToImFederatedMessage, reactToImMessage, updateImFederatedMessage } from '@/screen/entities/im/api'
import { emojiPreview, resolveMediaUrl } from '@/screen/entities/im/media'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import EmojiPicker from './EmojiPicker.vue'

const props = defineProps({
  message: { type: Object, required: true },
  currentUserId: { type: [String, Number], default: null },
  canReact: Boolean,
  canEdit: Boolean,
  container: { type: Object, default: null }
})
const emit = defineEmits(['update', 'notice'])
const editFormId = useId()
const editInputId = useId()
const mode = ref('')
const dialogOpen = ref(false)
const target = shallowRef(null)
const originalText = ref('')
const editText = ref('')
const busy = ref(false)
const error = ref('')
const failedImages = reactive(new Set())
let mounted = true
onBeforeUnmount(() => { mounted = false })

const reactions = computed(() => (props.message.reactions || []).filter((reaction) => reaction.userIds?.length))

function reacted(emoji, message = props.message) {
  return message.reactions?.find((item) => item.emoji === emoji)?.userIds?.some((id) => String(id) === String(props.currentUserId)) || false
}

function reactionImage(reaction) {
  const url = reaction.media?.url
  return typeof url === 'string' && url.startsWith('/file/statics/') && !failedImages.has(url) ? emojiPreview(resolveMediaUrl(url)) : ''
}

function open(nextMode) {
  if (busy.value || dialogOpen.value) return
  target.value = props.message
  mode.value = nextMode
  error.value = ''
  dialogOpen.value = true
}

function openEdit() {
  if (!props.canEdit) return
  let text = String(props.message.content || '')
  if (Number(props.message.msgType) === 5) {
    try { text = JSON.parse(text).text || '' } catch { /* 旧版本的纯文字引用回退为原文 */ }
  }
  originalText.value = text
  editText.value = text
  open('edit')
}

function openReaction() {
  if (props.canReact) open('react')
}

async function submitEdit() {
  if (!props.canEdit || !target.value || !editText.value.trim() || editText.value.trim() === originalText.value.trim()) return
  const { groupId, msgId } = target.value
  await runUpdate(() => updateImFederatedMessage(groupId, msgId, editText.value.trim()), '消息修改失败')
}

async function toggleReaction(emoji, media) {
  if (!props.canReact) return
  const selected = dialogOpen.value ? target.value : props.message
  if (!selected) return
  const { groupId, msgId, federationId } = selected
  const sameMessage = String(props.message.msgId) === String(msgId)
  const active = !reacted(emoji, sameMessage ? props.message : selected)
  await runUpdate(() => federationId
    ? reactToImFederatedMessage(groupId, msgId, emoji, active, media)
    : reactToImMessage({ groupId, msgId }, emoji, active), '未能更新回应')
}

function toggleStickerReaction(url, name) {
  if (typeof url !== 'string' || !url.startsWith('/file/statics/')) return
  const selected = target.value
  const displayed = String(props.message.msgId) === String(selected?.msgId) ? props.message : selected
  const existing = displayed?.reactions?.find((reaction) => reaction.media?.url === url)
  const alt = String(name || '图片表情').slice(0, 24)
  if (existing) return toggleReaction(existing.emoji)
  return toggleReaction(alt, { url, alt })
}

async function runUpdate(request, fallback) {
  if (busy.value) return
  busy.value = true
  error.value = ''
  try {
    const updated = await request()
    if (!mounted) return
    if (updated) emit('update', updated)
    dialogOpen.value = false
  } catch (failure) {
    if (!mounted) return
    const message = failure?.message || fallback
    if (dialogOpen.value) error.value = message
    else emit('notice', { message, tone: 'error' })
  } finally {
    busy.value = false
  }
}

defineExpose({ openEdit, openReaction })
</script>

<style scoped>
.federated-message__edited { color: var(--screen-text-secondary); font-size: var(--screen-font-xs, 11px); }
.federated-message__reactions { display: flex; max-width: 100%; flex-wrap: wrap; gap: 5px; }
.federated-message__reaction {
  display: inline-flex;
  min-height: 26px;
  align-items: center;
  gap: 5px;
  padding: 1px 8px;
  color: var(--screen-text-secondary);
  background: var(--screen-bg-soft);
  border: 1px solid var(--screen-border-hairline);
  border-radius: 999px;
  font-size: var(--screen-font-xs, 11px);
  font-variant-numeric: tabular-nums;
}
button.federated-message__reaction { cursor: pointer; }
button.federated-message__reaction:hover:not(:disabled), .federated-message__reaction[aria-pressed='true'] {
  color: var(--screen-color-primary);
  border-color: var(--screen-color-primary);
  background: var(--screen-color-primary-soft);
}
button.federated-message__reaction:focus-visible { outline: 2px solid var(--screen-color-primary); outline-offset: 2px; }
button.federated-message__reaction:disabled { opacity: .65; cursor: wait; }
.federated-message__reaction-image { width: 20px; height: 20px; object-fit: contain; }
.federated-message__form { display: grid; gap: 8px; }
.federated-message__form textarea {
  width: 100%;
  min-height: 100px;
  resize: vertical;
  padding: 10px 12px;
  color: var(--screen-text-primary);
  background: var(--screen-bg-soft);
  border: 1px solid var(--screen-border-color);
  border-radius: 8px;
  font: inherit;
}
.federated-message__form textarea:focus-visible { outline: 2px solid var(--screen-color-primary); outline-offset: 1px; }
.federated-message__picker { width: 100%; border-radius: 8px; box-shadow: none; }
.federated-message__error { margin: 8px 0 0; color: var(--screen-color-danger); font-size: var(--screen-font-xs, 11px); }
</style>
