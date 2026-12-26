<template>
  <AppModal :model-value="modelValue" title="版本更新" dialog-id="release-notes-dialog"
            width="min(620px, 94vw)" placement="center" entrance="settle"
            @update:model-value="dismiss" @closed="emit('closed')">
    <article class="release-note" aria-labelledby="release-note-title">
      <div class="release-note__masthead">
        <strong class="release-note__stamp">v{{ note.version }}</strong>
        <div class="release-note__metadata">
          <p>更新说明</p>
          <time v-if="note.releasedAt" :datetime="releaseDateTime(note.releasedAt)">{{ releaseDateTime(note.releasedAt) }}</time>
        </div>
      </div>
      <h3 id="release-note-title" class="release-note__title">{{ note.title || `v${note.version}` }}</h3>
      <ReleaseNoteBody :note="note" />
      <p v-if="unreadCount > 1" class="release-note__archived">
        另有 {{ unreadCount - 1 }} 个历史版本更新，可在个人空间查看
      </p>
    </article>
    <template #footer>
      <div class="release-note__footer">
        <span class="release-note__current">当前版本 v{{ currentVersion || '—' }}</span>
        <div class="release-note__actions">
          <button class="release-note__button release-note__button--history" type="button" @click="viewHistory">查看全部更新</button>
          <button class="release-note__button release-note__button--confirm" type="button" @click="dismiss">知道了</button>
        </div>
      </div>
    </template>
  </AppModal>
</template>

<script setup>
import { useRouter } from 'vue-router'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import ReleaseNoteBody from './ReleaseNoteBody.vue'

defineProps({
  modelValue: { type: Boolean, default: false },
  note: { type: Object, required: true },
  currentVersion: { type: String, default: '' },
  unreadCount: { type: Number, default: 0 }
})
const emit = defineEmits(['dismiss', 'closed'])
const router = useRouter()

function releaseDateTime(value) {
  const raw = String(value || '').trim()
  return /^\d{4}-\d{2}-\d{2}$/.test(raw) ? `${raw} 00:00:00` : raw
}

function dismiss() {
  emit('dismiss')
}

function viewHistory() {
  dismiss()
  router.push({ name: 'UserCenter', query: { tab: 'updates' } })
}
</script>

<style scoped>
:global(.portal-overlay#release-notes-dialog .app-modal__body) { max-height: min(58vh, 520px); }

.release-note__masthead { display: flex; align-items: center; gap: 14px; }

.release-note__stamp {
  display: grid;
  min-height: 44px;
  min-width: 44px;
  padding-inline: 8px;
  place-items: center;
  border: 1px solid var(--screen-color-cinnabar);
  border-radius: var(--screen-radius-sm);
  color: var(--screen-text-on-primary);
  background: var(--screen-color-cinnabar);
  font-family: var(--screen-font-numeric);
  font-variant-numeric: tabular-nums;
  font-size: var(--screen-font-sm);
  letter-spacing: .05em;
}

.release-note__metadata,
.release-note__current {
  color: var(--screen-text-secondary);
  font-family: var(--screen-font-numeric);
  font-size: var(--screen-font-xs);
  font-variant-numeric: tabular-nums;
  letter-spacing: .08em;
}

.release-note__metadata p { color: var(--screen-text-tertiary); font-weight: 650; }

.release-note__title {
  margin: 14px 0 12px;
  color: var(--screen-text-primary);
  font: 600 clamp(24px, 5vw, 30px)/1.35 var(--screen-font-serif);
  letter-spacing: .01em;
  overflow-wrap: anywhere;
}

.release-note__archived {
  margin-top: 16px;
  padding-top: 10px;
  border-top: 1px solid var(--screen-border-color-light);
  color: var(--screen-text-secondary);
  font-size: var(--screen-font-xs);
}

.release-note__footer {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: space-between;
  width: 100%;
  gap: 6px 12px;
}

.release-note__actions { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 6px; margin-inline-start: auto; }

.release-note__button {
  min-height: var(--screen-touch-min);
  padding-inline: 12px;
  border-radius: var(--screen-radius-sm);
  font-size: var(--screen-font-sm);
  font-weight: 650;
}

.release-note__button--history { color: var(--screen-text-regular); }
.release-note__button--history:hover { background: var(--screen-bg-soft); }
.release-note__button--history:active { background: var(--screen-bg-wash); }
.release-note__button--confirm { color: var(--screen-text-on-primary); background: var(--screen-color-cinnabar); }
.release-note__button--confirm:hover { background: var(--screen-color-cinnabar-hover); }
.release-note__button--confirm:active { background: var(--screen-color-cinnabar-active); }
.release-note__button:focus-visible { outline: 2px solid var(--screen-border-focus); outline-offset: 2px; }
</style>
