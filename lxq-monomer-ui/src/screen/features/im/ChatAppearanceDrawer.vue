<template>
  <AppModal :fullscreen="inApp"
    :model-value="modelValue"
    title="聊天外观"
    placement="drawer"
    drawer-icon="palette"
    width="560px"
    :description-id="descriptionId"
    :dismissible="!saving"
    :close-on-mask="!saving"
    focus-title
    @update:model-value="emit('update:modelValue', $event)"
    @closed="emit('closed')"
  >
    <div ref="body" class="appearance-drawer" :aria-busy="loading || saving">
      <p :id="descriptionId" class="appearance-drawer__intro">
        气泡和头衔会展示给聊天对象；头像框对所有会话生效。
      </p>

      <p v-if="loading && !draft" class="appearance-drawer__status tech-loading tech-loading--inline" role="status">
        正在读取你的外观…
      </p>
      <div v-if="loadError && !draft" class="appearance-drawer__notice">
        <p role="alert">{{ loadError }}</p>
        <AppButton type="plain" @click="loadAppearance">重试</AppButton>
      </div>

      <template v-if="draft">
        <section class="appearance-preview" aria-label="聊天外观预览">
          <h3>预览</h3>
          <div class="appearance-preview__row">
            <AvatarPendant name="聊天对象" :size="32" />
            <div class="appearance-preview__copy">
              <p class="appearance-preview__bubble chat-bubble" :data-bubble-theme="draft.bubbleThemeId || undefined">
                今晚在群里聊吗？
              </p>
              <time datetime="09:02">09:02</time>
            </div>
          </div>
          <div class="appearance-preview__row appearance-preview__row--mine">
            <AvatarPendant :name="userName" :src="currentUser?.avatar" :frame="draft.avatarFrameId" :size="32" />
            <div class="appearance-preview__copy">
              <div class="appearance-preview__sender">
                <span>{{ userName }}</span>
                <ImTitleStrip :titles="previewTitles" />
              </div>
              <p class="appearance-preview__bubble chat-bubble" data-chat-side="self"
                 :data-bubble-theme="draft.bubbleThemeId || undefined">
                好，九点见。
              </p>
              <time datetime="09:03">09:03</time>
            </div>
          </div>
        </section>

        <div v-if="conflict || loadError" ref="notice" class="appearance-drawer__notice" tabindex="-1">
          <p v-if="conflict" role="alert">
            其他设备已修改外观。当前草稿仍保留；点击“重新加载”后再选择并保存。
          </p>
          <p v-if="loadError" role="alert">{{ loadError }}</p>
          <AppButton v-if="conflict" type="plain" :loading="loading" @click="loadAppearance">重新加载</AppButton>
        </div>

        <section :aria-labelledby="themeHeading" class="appearance-drawer__section">
          <h3 :id="themeHeading">我的气泡 <small v-if="inApp">{{ IM_BUBBLE_THEMES.length }} 款 · {{ IM_BUBBLE_THEMES.find(t => t.id === draft.bubbleThemeId)?.name || '默认' }}</small></h3>
          <div class="appearance-options">
            <button v-for="theme in IM_BUBBLE_THEMES" :key="theme.id" type="button"
                    class="appearance-option appearance-option--bubble" :title="theme.desc"
                    :aria-pressed="draft.bubbleThemeId === theme.id" :disabled="busy"
                    @click="draft.bubbleThemeId = theme.id">
              <span aria-hidden="true" class="appearance-option__bubble chat-bubble"
                    :data-bubble-theme="theme.id || undefined">Aa</span>
              <span>{{ theme.name }}</span>
            </button>
          </div>
        </section>

        <section :aria-labelledby="frameHeading" class="appearance-drawer__section">
          <h3 :id="frameHeading">头像框 <small v-if="inApp">{{ IM_AVATAR_FRAMES.length }} 款 · {{ IM_AVATAR_FRAMES.find(t => t.code === draft.avatarFrameId)?.name || '无挂件' }}</small></h3>
          <div class="appearance-options">
            <button v-for="frame in IM_AVATAR_FRAMES" :key="frame.code" type="button"
                    class="appearance-option appearance-option--frame" :title="frame.desc"
                    :aria-pressed="draft.avatarFrameId === frame.code" :disabled="busy"
                    @click="draft.avatarFrameId = frame.code">
              <span aria-hidden="true" class="appearance-option__frame">
                <AvatarPendant :name="userName" :src="currentUser?.avatar" :frame="frame.code" :size="27" />
              </span>
              <span>{{ frame.name }}</span>
            </button>
          </div>
        </section>

        <section :aria-labelledby="titleHeading" class="appearance-drawer__section">
          <div class="appearance-drawer__section-heading">
            <h3 :id="titleHeading">我的头衔</h3>
            <span class="appearance-drawer__count" aria-live="polite">
              已佩戴 {{ draft.titleCodes.length }}/{{ MAX_EQUIPPED_TITLES }}
            </span>
            <button class="appearance-drawer__clear" type="button" :disabled="busy || !draft.titleCodes.length"
                    @click="draft.titleCodes = []">清空佩戴</button>
          </div>
          <p v-if="atTitleLimit" class="appearance-drawer__status">取消一枚后可继续选择。</p>
          <p v-if="!catalog.length" class="appearance-drawer__status">暂无可选头衔。</p>
          <div v-else class="appearance-options appearance-options--titles">
            <button v-for="title in catalog" :key="title.titleCode" type="button"
                    class="appearance-option appearance-option--title"
                    :class="{ 'is-locked': !ownedCodes.has(title.titleCode) }"
                    :aria-pressed="equippedOrder.has(title.titleCode)"
                    :disabled="busy || !ownedCodes.has(title.titleCode) || (atTitleLimit && !equippedOrder.has(title.titleCode))"
                    @click="toggleTitle(title.titleCode)">
              <span class="appearance-option__title">
                <span class="im-title" :data-color="title.colorKey" aria-hidden="true">
                  <AppIcon :name="title.iconKey" :size="9" />
                </span>
                {{ title.titleName }}
              </span>
              <small v-if="equippedOrder.has(title.titleCode)">第 {{ equippedOrder.get(title.titleCode) }} 枚</small>
              <small v-else-if="!ownedCodes.has(title.titleCode)">未获得</small>
            </button>
          </div>
        </section>
      </template>
    </div>

    <template #footer>
      <AppButton class="appearance-drawer__reset" type="plain" :disabled="busy || alreadyDefault"
                 @click="restoreDefaults">恢复默认</AppButton>
      <AppButton type="plain" :disabled="saving" @click="emit('update:modelValue', false)">取消</AppButton>
      <AppButton :loading="saving" :disabled="loading || !hasChanges || conflict" @click="saveAppearance">
        保存
      </AppButton>
    </template>
  </AppModal>
</template>

<script setup>
import { inApp } from '@/screen/shared/native'
import feedback from '@/utils/feedback'
import { computed, nextTick, ref, shallowRef, useId, watch } from 'vue'
import { useImAppearanceStore } from '@/screen/app/store/imAppearance'
import { IM_BUBBLE_THEMES, isKnownTitle, MAX_EQUIPPED_TITLES } from '@/screen/entities/im/appearance'
import { fetchMyImTitles } from '@/screen/entities/im/api'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import AvatarPendant from './AvatarPendant.vue'
import ImTitleStrip from './ImTitleStrip.vue'
import { IM_AVATAR_FRAMES } from './pendantStyles'

const props = defineProps({
  modelValue: { type: Boolean, default: false },
  currentUser: { type: Object, default: null }
})
const emit = defineEmits(['update:modelValue', 'saved', 'closed'])
const id = useId()
const descriptionId = `${id}-appearance-description`
const themeHeading = `${id}-appearance-theme`
const frameHeading = `${id}-appearance-frame`
const titleHeading = `${id}-appearance-title`

const store = useImAppearanceStore()
const body = ref(null)
const notice = ref(null)
const saved = shallowRef(null)
const draft = ref(null)
const catalog = shallowRef([])
const heldTitles = shallowRef([])
const loading = ref(false)
const saving = ref(false)
const loadError = ref('')
const conflict = ref(false)
let session = 0
let loadedTitleRevision = -1

const userName = computed(() => props.currentUser?.nickName || props.currentUser?.userName || '我')
const busy = computed(() => loading.value || saving.value)
const ownedCodes = computed(() => new Set(heldTitles.value.map(({ titleCode }) => titleCode)))
const equippedOrder = computed(() => new Map(draft.value?.titleCodes.map((code, index) => [code, index + 1]) || []))
const atTitleLimit = computed(() => equippedOrder.value.size >= MAX_EQUIPPED_TITLES)
const previewTitles = computed(() => {
  const titles = new Map(heldTitles.value.map((title) => [title.titleCode, title]))
  return (draft.value?.titleCodes || []).map((code) => titles.get(code)).filter(Boolean)
})
const alreadyDefault = computed(() => !draft.value ||
  (!draft.value.avatarFrameId && !draft.value.bubbleThemeId && !draft.value.titleCodes.length))
const hasChanges = computed(() => {
  const value = draft.value
  const baseline = saved.value
  return value && baseline && (value.avatarFrameId !== baseline.avatarFrameId ||
    value.bubbleThemeId !== baseline.bubbleThemeId ||
    value.titleCodes.length !== baseline.titleCodes.length ||
    value.titleCodes.some((code, index) => code !== baseline.titleCodes[index]))
})

function isCurrent(openSession) {
  return props.modelValue && session === openSession
}

function applyTitleOptions(titles, grants) {
  heldTitles.value = Array.isArray(grants) ? grants.filter(isKnownTitle) : []
  const byCode = new Map([...titles, ...heldTitles.value].map((title) => [title.titleCode, title]))
  catalog.value = [...byCode.values()].sort((a, b) => a.sortNo - b.sortNo || a.titleCode.localeCompare(b.titleCode))
}

function setSavedAppearance(appearance) {
  const { avatarFrameId, bubbleThemeId, titleCodes, revision } = appearance
  saved.value = { avatarFrameId, bubbleThemeId, titleCodes, revision }
  draft.value = { ...saved.value, titleCodes: [...titleCodes] }
}

async function loadAppearance() {
  if (busy.value) return
  const openSession = session
  const titleRevision = store.titlesRevision
  loading.value = true
  loadError.value = ''
  try {
    const [appearance, titles, grants] = await Promise.all([
      store.loadMine(true),
      store.loadCatalog(true),
      fetchMyImTitles()
    ])
    if (!isCurrent(openSession)) return

    loadedTitleRevision = titleRevision
    applyTitleOptions(titles, grants)
    setSavedAppearance({ ...appearance, titleCodes: appearance.titleCodes.filter((code) => ownedCodes.value.has(code)) })
    conflict.value = false
    if (body.value) body.value.scrollTop = 0
  } catch (error) {
    if (isCurrent(openSession)) loadError.value = error?.message || '外观暂时无法读取，请重试。'
  } finally {
    if (isCurrent(openSession)) loading.value = false
  }
}

watch([() => store.titlesRevision, busy], async ([titleRevision, working]) => {
  if (!props.modelValue || !saved.value || working || titleRevision === loadedTitleRevision) return
  const openSession = session
  loadedTitleRevision = titleRevision
  try {
    const [titles, grants] = await Promise.all([store.loadCatalog(), fetchMyImTitles()])
    if (!isCurrent(openSession) || titleRevision !== store.titlesRevision) return
    applyTitleOptions(titles, grants)
    const owned = (codes) => codes.filter((code) => ownedCodes.value.has(code))
    saved.value = { ...saved.value, titleCodes: owned(saved.value.titleCodes) }
    draft.value.titleCodes = owned(draft.value.titleCodes)
  } catch {
    if (isCurrent(openSession) && loadedTitleRevision === titleRevision) loadedTitleRevision = -1
  }
})

watch(() => store.mine, (appearance) => {
  if (!props.modelValue || !appearance || !saved.value || busy.value || appearance.revision === saved.value.revision) return
  if (hasChanges.value) conflict.value = true
  else setSavedAppearance(appearance)
})

function toggleTitle(code) {
  if (busy.value || !ownedCodes.value.has(code)) return
  if (equippedOrder.value.has(code)) draft.value.titleCodes = draft.value.titleCodes.filter((item) => item !== code)
  else if (!atTitleLimit.value) draft.value.titleCodes = [...draft.value.titleCodes, code]
}

function restoreDefaults() {
  if (busy.value || !draft.value) return
  draft.value = { ...draft.value, avatarFrameId: '', bubbleThemeId: '', titleCodes: [] }
}

async function saveAppearance() {
  if (busy.value || conflict.value || !hasChanges.value) return
  const openSession = session
  saving.value = true
  try {
    const appearance = await store.save({ ...draft.value, titleCodes: [...draft.value.titleCodes] })
    if (!isCurrent(openSession)) return
    emit('saved', appearance)
    emit('update:modelValue', false)
  } catch (error) {
    if (!isCurrent(openSession)) return
    if (Number(error?.code) === 409 || error?.response?.status === 409) conflict.value = true
    else return feedback.error(error?.message || '保存失败，请重试。')
    await nextTick()
    notice.value?.focus()
  } finally {
    if (isCurrent(openSession)) saving.value = false
  }
}

watch(() => props.modelValue, (open) => {
  session++
  if (!open) return
  loading.value = false
  saving.value = false
  draft.value = null
  saved.value = null
  catalog.value = []
  heldTitles.value = []
  loadedTitleRevision = -1
  conflict.value = false
  loadAppearance()
}, { immediate: true })
</script>

<style scoped>
.appearance-drawer {
  display: grid;
  height: 100%;
  min-width: 0;
  align-content: start;
  gap: 18px;
  padding: 14px clamp(14px, 4vw, 24px) 24px;
  overflow: auto;
  overscroll-behavior: contain;
  scroll-padding-top: 174px;
}

.appearance-drawer__intro,
.appearance-drawer__status,
.appearance-drawer__count {
  color: var(--screen-text-secondary);
  font-size: 12px;
}

.appearance-preview {
  position: sticky;
  z-index: 1;
  top: 0;
  display: grid;
  min-width: 0;
  gap: 6px;
  padding: 9px 13px 11px;
  border: 1px solid var(--portal-border, var(--screen-border-color));
  border-radius: 16px;
  background: color-mix(in srgb,var(--portal-accent-soft),var(--portal-soft));
  box-shadow:0 4px 12px color-mix(in srgb,var(--portal-accent) 8%,transparent);
}

.appearance-preview h3,
.appearance-drawer__section h3 {
  font-size: 14px;
  font-weight: 650;
}

.appearance-preview h3 {
  color: var(--screen-text-secondary);
  font-size: 11px;
}

.appearance-preview__row {
  display: flex;
  min-width: 0;
  align-items: center;
  gap: 11px;
}

.appearance-preview__row--mine { flex-direction: row-reverse; }

.appearance-preview__copy {
  display: flex;
  min-width: 0;
  flex-direction: column;
  align-items: flex-start;
  gap: 2px;
}

.appearance-preview__row--mine .appearance-preview__copy { align-items: flex-end; }

.appearance-preview__sender {
  display: flex;
  min-width: 0;
  max-width: 100%;
  align-items: center;
  gap: 4px;
  color: var(--screen-text-secondary);
  font-size: 11px;
  white-space: nowrap;
}

.appearance-preview__sender > span:first-child {
  min-width: min(3em, 35%);
  overflow: hidden;
  text-overflow: ellipsis;
}

.appearance-preview__bubble { padding: 4px 8px; font-size: 12px; }

.appearance-preview time {
  color: var(--screen-text-secondary);
  font: 10px var(--portal-mono, var(--screen-font-numeric));
}

.appearance-drawer__section { display: grid; min-width: 0; gap: 8px; }
.appearance-drawer__section-heading { display: flex; flex-wrap: wrap; align-items: center; gap: 4px 10px; }
.appearance-drawer__count { font-variant-numeric: tabular-nums; }

.appearance-drawer__clear {
  min-height: 30px;
  margin-inline-start: auto;
  color: var(--screen-text-regular);
  font-size: 12px;
  text-decoration: underline;
  text-underline-offset: 3px;
}

.appearance-drawer__clear:disabled { opacity: .55; }

.appearance-options {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 88px), 1fr));
  gap: 6px;
}

.appearance-options--titles {
  grid-template-columns: repeat(auto-fit, minmax(min(100%, 136px), 1fr));
}

.appearance-option {
  display: flex;
  min-block-size: 52px;
  min-inline-size: 0;
  align-items: center;
  justify-content: center;
  gap: 5px;
  padding: 5px;
  border: 1px solid var(--portal-border, var(--screen-border-color));
  border-radius: 7px;
  background: var(--portal-surface, var(--screen-bg-card));
  color: var(--screen-text-primary);
  font-size: 12px;
  text-align: center;
}

.appearance-option:enabled:hover { border-color: var(--portal-accent, var(--screen-color-accent)); }

.appearance-option[aria-pressed='true'] {
  border-color: var(--portal-accent, var(--screen-color-accent));
  box-shadow: inset 0 0 0 1px var(--portal-accent, var(--screen-color-accent));
}

.appearance-option:disabled { cursor: not-allowed; }
.appearance-option.is-locked { color: var(--screen-text-secondary); background: var(--screen-bg-soft); }
.appearance-option--frame { min-block-size: 64px; flex-direction: column; }
.appearance-option__frame { display: grid; height: 34px; place-items: center; }
/* 每格只画一圈色边，选中后在上方聊天预览中展示完整装饰。 */
.appearance-option__frame :deep(.pendant-avatar::before) {
  border:2px solid;
  border-color:var(--frame-color,transparent);
  background:none;
  box-shadow:none;
}
.appearance-option__frame :deep(.pendant-avatar::after) { content:none; }
.appearance-option__frame :deep(.pendant-avatar--cyberpunk) { --frame-color:#24c9fc #ed42c8 #933dff #42dfff; }
.appearance-option__frame :deep(.pendant-avatar--xianxia) { --frame-color:#e2aa47 #f1ca61 #a16e23 #f6ce79; }
.appearance-option__frame :deep(.pendant-avatar--ironman) { --frame-color:#c41c21 #e13b22 #efb638 #cc8a23; }
.appearance-option__frame :deep(.pendant-avatar--sakura) { --frame-color:#f7b9c4; }
.appearance-option__frame :deep(.pendant-avatar--aurora) { --frame-color:#4fd1c5 #63b3ed #9f7aea #4fd1c5; }
.appearance-option__frame :deep(.pendant-avatar--flame) { --frame-color:#ff9f43 #ee5253 #8e2f1c #ee5253; }
.appearance-option__frame :deep(.pendant-avatar__ears::before),
.appearance-option__frame :deep(.pendant-avatar__ears::after) { background:var(--frame-color); }
.appearance-option__frame :deep(.pendant-avatar--cat) { --frame-color:#ce7992; }
.appearance-option__frame :deep(.pendant-avatar--dog) { --frame-color:#b7784f; }
.appearance-option__bubble { min-width: 29px; padding: 1px 3px; font-size: 11px; font-weight: 600; }
.appearance-option--bubble:has(> .appearance-option__bubble:is([data-bubble-theme='cat'], [data-bubble-theme='dog'])) {
  flex-direction: column;
  gap: 2px;
}
.appearance-option__bubble:is([data-bubble-theme='cat'], [data-bubble-theme='dog']) { min-width: 42px; }

.appearance-option--title { flex-direction: column; align-items: flex-start; padding: 6px 8px; text-align: start; }
.appearance-option__title { display: flex; align-items: center; gap: 4px; overflow-wrap: anywhere; }
.appearance-option small { color: var(--screen-text-secondary); font-size: 10px; }

.appearance-drawer__notice {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px 14px;
  padding: 8px 10px;
  border: 1px solid color-mix(in srgb, var(--screen-color-danger) 45%, transparent);
  border-radius: 7px;
  background: color-mix(in srgb, var(--screen-color-danger) 7%, var(--portal-surface, var(--screen-bg-card)));
  color: var(--screen-text-primary);
  font-size: 12px;
}
.appearance-drawer__notice .app-button { flex: none; padding-inline: 10px; }
.appearance-drawer__reset { margin-inline-end: auto; }

@media (max-height: 490px) {
  .appearance-drawer { scroll-padding-top: 14px; }
  .appearance-preview { position: static; }
}

@media (max-width: 480px) {
  .appearance-option--bubble { flex-direction: column; gap: 2px; }
  .appearance-drawer__notice { flex-wrap: wrap; }
}

@media (prefers-reduced-motion: reduce) {
  :global(.app-modal__dialog:has(.appearance-drawer)::backdrop),
  :global(.app-modal__dialog:has(.appearance-drawer) .app-modal__sheet) {
    transition: none !important;
  }
}
</style>
