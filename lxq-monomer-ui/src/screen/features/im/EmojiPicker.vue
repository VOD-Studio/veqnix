<template>
  <div ref="picker" class="emoji-picker" :class="{ 'has-extra': $slots.extra }" role="dialog" aria-label="选择表情" data-side="top">
    <slot name="extra" />
    <AppSegmented v-model="activeTab" class="emoji-picker__tabs" label="表情类型" variant="line" equal :items="tabs"
                  :panel-transition="panelTransition">
    <template #panel="{ value }">

    <FacePanel v-if="value === 'faces'" :account="account" :disabled="disabled" @choose="chooseFace" />
    <!-- 小表情：点击插入输入框光标处 -->
    <div v-else-if="value === 'emoji'" class="emoji-picker__pane">
      <section v-for="group in emojiGroups" :key="group.label" class="emoji-picker__group">
        <p class="emoji-picker__group-label">{{ group.label }}</p>
        <div v-sliding-highlight="emojiHighlight" class="emoji-picker__grid emoji-picker__grid--emoji">
          <button v-for="char in group.chars" :key="char" type="button" :aria-label="`${reactionMode || emojiOnly ? '回应' : '插入'} ${char}`"
                  :disabled="disabled"
                  @click="pickEmoji(char)">{{ char }}</button>
        </div>
      </section>
      <p v-if="!emojiGroups.some((group) => group.chars.length)" class="emoji-picker__empty">暂无表情</p>
    </div>

    <!-- 内置大表情：点击直接发送（msgType=2 图片消息） -->
    <div v-else-if="value === 'sticker'" class="emoji-picker__pane">
      <p v-if="stickerLoading" class="emoji-picker__empty tech-loading tech-loading--inline">表情包同步中…</p>
      <p v-else-if="stickerError" class="emoji-picker__empty">{{ stickerError }}</p>
      <p v-else-if="!stickers.length" class="emoji-picker__empty">暂无表情包</p>
      <div v-else v-sliding-highlight="emojiHighlight" class="emoji-picker__grid emoji-picker__grid--sticker">
        <button v-for="sticker in stickers" :key="sticker.name" type="button"
                :aria-label="`${reactionMode ? '回应' : '发送'}表情 ${sticker.name}`"
                :title="`${reactionMode ? '回应' : '发送'} ${sticker.name}`"
                :disabled="disabled" @click="emit('select-sticker', sticker.url, sticker.name)">
          <img v-resource-image :src="imageVariant(resolveMediaUrl(sticker.url), 's')" alt="" loading="lazy" />
        </button>
      </div>
    </div>

    <!-- 收藏的表情：聊天里"收藏为表情"的图片，点击直接发送；管理模式下点击为删除（云端） -->
    <div v-else class="emoji-picker__pane">
      <FacePanel v-if="dynamic" saved :account="account" :disabled="disabled" @choose="chooseFace" />
      <div v-if="customStickers.length && !reactionMode" class="emoji-picker__manage">
        <button type="button" :class="{ 'is-active': managing }" @click="managing = !managing">
          {{ managing ? '完成' : '管理' }}
        </button>
      </div>
      <p v-if="!customStickers.length" class="emoji-picker__empty">
        暂无图片收藏——聊天中点开任意图片，点"收藏为表情"即可加到这里
      </p>
      <div v-else v-sliding-highlight="emojiHighlight" class="emoji-picker__grid emoji-picker__grid--sticker">
        <button v-for="(sticker, index) in customStickers" :key="sticker.url" type="button"
                :class="{ 'is-managed': managing }"
                :aria-label="managing ? `删除收藏表情 ${index + 1}` : `${reactionMode ? '回应' : '发送'}收藏表情 ${index + 1}`"
                :title="managing ? '删除这个收藏' : reactionMode ? '用这个表情回应' : '点击发送'"
                :disabled="disabled"
                @click="onCustomStickerClick(sticker, index)">
          <img v-resource-image :src="imageVariant(resolveMediaUrl(sticker.url), 's')" alt="" loading="lazy" />
          <span v-if="managing" class="emoji-picker__del" aria-hidden="true">
            <AppIcon name="close" :size="9" />
          </span>
        </button>
      </div>
    </div>
    </template>
    </AppSegmented>
  </div>
</template>

<script setup>
import { chatPreview as imageVariant } from '@/screen/entities/im/media'
import { computed, onMounted, reactive, ref } from 'vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { fetchImStickers } from '@/screen/entities/im/api'
import { listCustomStickers, removeCustomSticker } from '@/screen/entities/im/customStickers'
import { resolveMediaUrl } from '@/screen/entities/im/media'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppSegmented from '@/screen/shared/ui/AppSegmented.vue'
import FacePanel from './faces/FacePanel.vue'
import './chat-picker.css'

const emojiHighlight = { items: 'button' }

// 聊天输入框上方的表情面板：Emoji 插入到输入框光标处；大表情点击直发
const props = defineProps({
  panelTransition: { type: Boolean, default: true },
  dynamic: Boolean,
  account: [String, Number],
  emojiOnly: Boolean,
  reactionMode: Boolean,
  disabled: Boolean
})
const emit = defineEmits(['select', 'select-sticker', 'send-face'])

function chooseFace(face) {
  emit(face.inline ? 'select' : 'send-face', face.token)
}

const activeTab = ref(props.dynamic ? 'faces' : 'emoji')
const picker = ref(null)
const allTabs = [
  { value: 'emoji', label: 'Emoji' },
  { value: 'sticker', label: '大表情' },
  { value: 'custom', label: '收藏' }
]
const tabs = computed(() => props.dynamic
  ? [{ value: 'faces', label: '小表情' }, ...allTabs]
  : props.emojiOnly ? allTabs.slice(0, 1) : allTabs)

function focusSelected() {
  picker.value?.querySelector('[role="tab"][aria-selected="true"]')?.focus({ preventScroll: true })
}

defineExpose({ focusSelected })

// ---- 小表情（unicode，纯文本透传；分组展示，最近使用置顶） ----
const RECENT_KEY = 'im-emoji-recent'
const RECENT_MAX = 18

const EMOJI_SOURCE = [
  {
    label: '笑脸',
    chars: '😀 😃 😄 😁 😆 😅 🤣 😂 🙂 😉 😊 😇 🥰 😍 🤩 😘 😗 😜 🤪 😝 🤗 🤔 🤨 😐 😑 😶 🙄 😏 😴 🥱 😪 😮 😲 🤯 😳 🥵 🥶'
  },
  {
    label: '情绪',
    chars: '😎 🤓 🥳 😒 😞 😔 😟 😕 🙁 😣 😖 😫 😩 🥺 😢 😭 😤 😠 😡 🤬 😱 😨 😰 😥 🤐 😷 🤒 🤕 🤥 🤭 🫡 🙈 🙉 🙊'
  },
  {
    label: '手势',
    chars: '👋 🤚 ✋ 🖖 👌 🤌 🤏 ✌️ 🤞 🤟 🤘 🤙 👈 👉 👆 👇 ☝️ 👍 👎 ✊ 👊 🤛 🤜 👏 🙌 👐 🤲 🤝 🙏 💪 🫶'
  },
  {
    label: '爱心与符号',
    chars: '❤️ 🧡 💛 💚 💙 💜 🖤 🤍 💔 ❣️ 💕 💞 💓 💗 💖 💘 💝 💯 💥 💫 ⭐️ 🔥 ✨ 🎉 🎊 🌸 🌹 🌈 ☀️ 🌙 ⚡️'
  }
]

const recent = reactive({ chars: [] })

function loadRecent() {
  try {
    const saved = JSON.parse(localStorage.getItem(RECENT_KEY) || '[]')
    recent.chars = Array.isArray(saved) ? saved.filter((item) => typeof item === 'string').slice(0, RECENT_MAX) : []
  } catch { recent.chars = [] }
}

function trackRecent(char) {
  const next = [char, ...recent.chars.filter((item) => item !== char)].slice(0, RECENT_MAX)
  recent.chars = next
  try { localStorage.setItem(RECENT_KEY, JSON.stringify(next)) } catch { /* 隐私模式等存储失败静默 */ }
}

const emojiGroups = computed(() => {
  const groups = EMOJI_SOURCE.map((group) => ({ ...group, chars: group.chars.split(' ').filter(Boolean) }))
  return recent.chars.length ? [{ label: '最近', chars: [...recent.chars] }, ...groups] : groups
})

function pickEmoji(char) {
  trackRecent(char)
  emit('select', char)
}

// ---- 内置大表情（后端 classpath 静态资源；模块级缓存避免每次打开都请求） ----
let stickerCache = null
const stickers = ref([])
const stickerLoading = ref(false)
const stickerError = ref('')

// ---- 收藏的表情（云端，打开面板时重读；管理模式点击删除） ----
const customStickers = ref([])
const managing = ref(false)

function onCustomStickerClick(sticker, index) {
  if (!managing.value) {
    emit('select-sticker', sticker.url, sticker.name || `收藏表情 ${index + 1}`)
    return
  }
  removeCustomSticker(sticker.url).then((ok) => {
    if (ok) customStickers.value = customStickers.value.filter((item) => item.url !== sticker.url)
  })
}

onMounted(async () => {
  if (props.emojiOnly) return
  listCustomStickers().then((list) => { customStickers.value = list || [] }).catch(() => {})
  if (stickerCache) {
    stickers.value = stickerCache
    return
  }
  stickerLoading.value = true
  try {
    const list = await fetchImStickers()
    stickerCache = Array.isArray(list) ? list : []
    stickers.value = stickerCache
  } catch (error) {
    stickerError.value = error?.message || '表情包加载失败'
  } finally {
    stickerLoading.value = false
  }
})
</script>

<style scoped>
.emoji-picker { width:min(342px,calc(100vw - 48px));background:var(--screen-bg-card);border:1px solid var(--screen-border-color);border-radius:12px;box-shadow:var(--screen-shadow-elevated);overflow:hidden; }
.emoji-picker__tabs :deep(.app-segmented__track) { border-bottom:1px solid var(--screen-border-color-light); }
.emoji-picker.has-extra { position: relative; }
.emoji-picker.has-extra .emoji-picker__tabs :deep(.app-segmented__track) { margin-inline-end: 68px; }
.emoji-picker__tabs :deep(.app-segmented__item) { font-size:12px; }
.emoji-picker__pane { max-height:252px;padding:8px 10px 10px;overflow-y:auto;overscroll-behavior:contain; }
.emoji-picker__group { margin-bottom:2px; }
.emoji-picker__group-label { margin:6px 2px 4px;color:var(--screen-text-placeholder);font-size:10px; }
.emoji-picker__grid { --sliding-highlight-background:var(--screen-bg-soft);--sliding-highlight-radius:8px;display:grid;gap:2px; }
.emoji-picker__grid--emoji { grid-template-columns:repeat(auto-fill,minmax(34px,1fr)); }
.emoji-picker__grid--sticker { grid-template-columns:repeat(auto-fill,minmax(54px,1fr)); }
.emoji-picker__grid button { display:grid;place-items:center;min-height:34px;background:transparent;border:0;border-radius:8px;cursor:pointer; }
.emoji-picker__grid button:disabled { opacity:.65;cursor:wait; }
.emoji-picker__grid--emoji button { font-size:20px;line-height:1; }
.emoji-picker__grid--sticker button { min-height:54px;padding:5px; }
.emoji-picker__grid--sticker img { width:40px;height:40px; }
.emoji-picker__empty { padding:28px 10px;color:var(--screen-text-placeholder);font-size:11px;text-align:center; }
/* 收藏管理：右上角"管理/完成"入口 + 删除角标 */
.emoji-picker__manage { display:flex;justify-content:flex-end; }
.emoji-picker__manage button { min-height:26px;padding:0 10px;color:var(--screen-text-secondary);background:var(--screen-bg-soft);border:0;border-radius:13px;font-size:10px;font-weight:600; }
.emoji-picker__manage button.is-active { color:var(--screen-color-primary);background:var(--screen-color-primary-soft); }
.emoji-picker__grid--sticker button.is-managed { position:relative;background:color-mix(in srgb,var(--screen-bg-soft) 68%,transparent); }
.emoji-picker__grid--sticker button.is-managed img { opacity:.45; }
.emoji-picker__del { position:absolute;top:4px;right:4px;display:grid;width:16px;height:16px;place-items:center;color:var(--screen-text-on-primary);background:var(--screen-color-danger);border-radius:50%; }
</style>
