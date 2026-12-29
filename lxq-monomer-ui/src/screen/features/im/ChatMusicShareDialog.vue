<template>
  <AppModal :fullscreen="inApp" placement="center" :model-value="modelValue" :container="container" :dismissible="!sendingId"
            title="分享音乐" width="520px" @update:model-value="emit('update:modelValue', $event)">
    <section class="music-share-dialog">
      <p class="music-share-dialog__destination">
        <AppIcon name="message" :size="15" />
        <span>分享到 <strong>{{ conversationTitle }}</strong></span>
      </p>
      <form role="search" aria-label="搜索网易云音乐" @submit.prevent="search(false)">
        <label class="music-share-dialog__field" data-search-field>
          <AppIcon name="search" :size="18" />
          <input v-model="keyword" type="search" aria-label="搜索歌曲或歌手" placeholder="输入歌曲名或歌手"
                 maxlength="100" enterkeyhint="search" autocomplete="off" autofocus :disabled="Boolean(sendingId)"
                 @compositionstart="composing = true" @compositionend="composing = false" />
        </label>
      </form>

      <p v-if="error" class="music-share-dialog__status is-error" role="status">
        {{ error }}
        <button v-if="!searched" type="button" class="music-share-dialog__retry" @click="search(false)">重试</button>
      </p>
      <p v-else-if="!songs.length" class="music-share-dialog__status" role="status">
        {{ waitingForResults ? '正在搜索网易云音乐…' : searched ? '没有找到歌曲，试试其他关键词。' : '在网易云音乐曲库中搜索单曲。' }}
      </p>
      <ul v-if="songs.length" class="music-share-dialog__results" aria-label="歌曲搜索结果" :aria-busy="searching">
        <li v-for="song in songs" :key="song.id" class="music-share-dialog__result">
          <button type="button" class="music-share-dialog__cover" @click="listen(song)"
                  :disabled="!!pending || !!sendingId" :aria-label="(playingId === song.id ? '暂停试听 ' : '试听 ') + song.title">
            <img v-if="song.album?.cover && !failedCovers.has(song.id)" :src="imageVariant(song.album.cover, 's')" alt=""
                 loading="lazy" referrerpolicy="no-referrer" @error="failedCovers.add(song.id)" />
            <span class="music-share-dialog__control">
              <AppIcon :name="playingId === song.id ? 'pause' : 'play'" :size="16" />
            </span>
          </button>
          <span class="music-share-dialog__song">
            <strong :title="song.title">{{ song.title || '未命名歌曲' }}</strong>
            <small :title="songDetails(song)">{{ pending === song.id ? '正在加载…' : playingId === song.id ? '正在试听 · ' + songDetails(song) : songDetails(song) }}</small>
          </span>
          <AppButton type="plain" class="music-share-dialog__send" :aria-label="`分享 ${song.title || '未命名歌曲'}`"
                     :disabled="!canShare || Boolean(sendingId)" :loading="sendingId === song.id" @click="share(song)">
            <AppIcon name="send" :size="14" />分享
          </AppButton>
        </li>
        <li v-if="more" class="music-share-dialog__more">
          <AppButton type="plain" :loading="searching" :disabled="Boolean(sendingId)" @click="search(true)">加载更多</AppButton>
        </li>
      </ul>
      <p v-if="!canShare && songs.length && !sendingId" class="music-share-dialog__status" role="status">当前会话暂时无法发送消息。</p>
    </section>
  </AppModal>
</template>

<script setup>
import { inApp } from '@/screen/shared/native'
import { imageVariant } from '@/utils/imageVariant'
import { feedbackFor } from '@/utils/feedback'
import { computed, onBeforeUnmount, reactive, ref, watch } from 'vue'
import { createSharePreview, subscribeSharedPlayback } from '@/screen/features/music-player/musicSource'
import { searchMusic } from '@/screen/entities/music/api'
import { formatCatalogMusicShare, neteaseSongUrl } from '@/screen/entities/im/musicShare'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'

const props = defineProps({
  modelValue: Boolean,
  container: { type: Object, default: null },
  conversationTitle: { type: String, required: true },
  canShare: Boolean,
  deliver: { type: Function, required: true }
})
const emit = defineEmits(['update:modelValue'])
const PAGE_SIZE = 15
const SEARCH_DELAY_MS = 250
const keyword = ref('')
const query = computed(() => keyword.value.trim())
const composing = ref(false)
const songs = ref([])
const failedCovers = reactive(new Set())
const searching = ref(false)
const searched = ref(false)
const more = ref(false)
const error = ref('')
const sendingId = ref('')
const waitingForResults = computed(() => Boolean(query.value && !composing.value && !searched.value))
let request
let searchTimer
let offset = 0
let openVersion = 0
let preview
const pending = ref('')
const playingId = ref('')
let selectedId = ''
const unsubscribe = subscribeSharedPlayback(state => {
  playingId.value = state.playing && state.key === selectedId ? selectedId : ''
})
onBeforeUnmount(unsubscribe)

async function listen(song) {
  if (pending.value) return
  preview ??= createSharePreview()
  const session = preview
  selectedId = pending.value = song.id
  error.value = ''
  try {
    const track = await session.toggle(song.id)
    if (session === preview && track?.album?.cover) {
      song.album = { ...song.album, cover: track.album.cover }
      failedCovers.delete(song.id)
    }
  } catch (failure) {
    if (session === preview) error.value = failure?.message || '暂时无法试听'
  } finally {
    if (session === preview) pending.value = ''
  }
}

function resetSearch() {
  preview?.close()
  preview = null
  playingId.value = selectedId = pending.value = ''
  clearTimeout(searchTimer)
  request?.abort()
  request = null
  offset = 0
  songs.value = []
  searched.value = false
  searching.value = false
  more.value = false
  error.value = ''
  failedCovers.clear()
}

// v-model 提交输入法的选字以后，才用当前完整关键词发起搜索。
watch([query, composing], ([term, isComposing]) => {
  resetSearch()
  if (props.modelValue && term && !isComposing) searchTimer = setTimeout(() => search(false), SEARCH_DELAY_MS)
}, { flush: 'sync' })
watch(() => props.modelValue, () => {
  openVersion += 1
  keyword.value = ''
  composing.value = false
  resetSearch()
  sendingId.value = ''
})
onBeforeUnmount(resetSearch)

async function search(append) {
  const term = query.value
  if (!props.modelValue || !term || composing.value || searching.value || sendingId.value) return
  if (append ? !more.value : searched.value) return
  clearTimeout(searchTimer)
  const controller = new AbortController()
  request = controller
  searching.value = true
  error.value = ''
  try {
    const result = await searchMusic({ keyword: term, provider: 'netease', type: 'song', limit: PAGE_SIZE, offset }, controller.signal)
    if (controller.signal.aborted) return
    const page = Array.isArray(result?.songs) ? result.songs : []
    const byId = new Map(songs.value.map((song) => [song.id, song]))
    for (const song of page) {
      const id = String(song?.id ?? '')
      if (neteaseSongUrl(id) && !byId.has(id)) byId.set(id, { ...song, id })
    }
    songs.value = [...byId.values()]
    offset += page.length
    more.value = page.length > 0 && offset < Number(result?.total)
    searched.value = true
  } catch (failure) {
    if (!controller.signal.aborted) error.value = failure?.message || '搜索失败，请重试。'
  } finally {
    if (request === controller) {
      request = null
      searching.value = false
    }
  }
}

async function share(song) {
  if (sendingId.value || !props.canShare) return
  const text = formatCatalogMusicShare(song)
  if (!text) return
  const version = openVersion
  sendingId.value = song.id
  error.value = ''
  try {
    await props.deliver(text)
    // 发送帧入队后，聊天气泡继续展示回执与重试状态。
    if (openVersion === version) emit('update:modelValue', false)
  } catch (failure) {
    if (openVersion === version) feedbackFor(props.container?.ownerDocument).error(failure?.message || '分享失败，请重试。')
  } finally {
    if (openVersion === version) sendingId.value = ''
  }
}

function songDetails(song) {
  const artist = song.artists?.map((entry) => entry.name).filter(Boolean).join('、') || '未知歌手'
  const access = song.access === 'vip' ? 'VIP 曲目' : song.access === 'paid' ? '需单独购买' : ''
  return [artist, song.album?.name, access].filter(Boolean).join(' · ')
}
</script>

<style scoped>
.music-share-dialog {
  --share-ink: var(--portal-text, var(--screen-text-primary));
  --share-muted: var(--portal-muted, var(--screen-text-secondary));
  --share-accent: var(--portal-accent, var(--screen-color-primary));
  --share-border: var(--portal-hairline, var(--screen-border-hairline));
  display: grid;
  gap: 12px;
  color: var(--share-ink);
}
.music-share-dialog__destination {
  display: flex;
  align-items: center;
  gap: 7px;
  min-width: 0;
  margin: 0;
  color: var(--share-muted);
  font-size: 12px;
}
.music-share-dialog__destination span { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.music-share-dialog__destination strong { color: var(--share-ink); font-weight: 650; }
.music-share-dialog__field {
  display: flex;
  align-items: center;
  gap: 8px;
  padding-inline: 10px;
  border: 1px solid var(--share-border);
  border-radius: 9px;
  color: var(--share-muted);
  transition-property: box-shadow;
  background: var(--portal-soft, var(--screen-bg-soft));
}
.music-share-dialog__field:focus-within { color: var(--share-accent); border-color: currentColor; }
.music-share-dialog__field input {
  width: 100%;
  min-width: 0;
  min-height: 42px;
  padding: 0;
  border: 0;
  outline: none;
  background: none;
  color: var(--share-ink);
  font: inherit;
  font-size: 16px;
}
.music-share-dialog__status { margin: 0; padding: 4px 2px; color: var(--share-muted); font-size: 13px; overflow-wrap: anywhere; }
.music-share-dialog__status.is-error { color: var(--portal-danger, var(--screen-color-danger)); }
.music-share-dialog__retry {
  padding: 3px 6px;
  border: 0;
  color: inherit;
  background: none;
  text-decoration: underline;
  cursor: pointer;
}
.music-share-dialog__results {
  max-block-size: min(48dvh, 370px);
  overflow: auto;
  overscroll-behavior: contain;
  margin: 0;
  padding: 0 3px;
  list-style: none;
  scrollbar-gutter: stable;
  border-block: 1px solid var(--share-border);
}
.music-share-dialog__result {
  display: grid;
  grid-template-columns: auto minmax(0, 1fr) auto;
  align-items: center;
  gap: 9px;
  min-width: 0;
  padding-block: 6px;
}
.music-share-dialog__result + .music-share-dialog__result { border-block-start: 1px solid var(--share-border); }
.music-share-dialog__cover {
  display: grid;
  width: 40px;
  height: 40px;
  place-items: center;
  overflow: hidden;
  border: 0;
  padding: 0;
  position: relative;
  cursor: pointer;
  border-radius: 50%;
  color: white;
  background: repeating-radial-gradient(circle, #37374a 0 2px, #222236 2px 4px);
}
.music-share-dialog__control {
  display: grid;
  place-items: center;
  position: absolute;
  inset: 0;
  background: rgb(0 0 0 / 32%);
}
.music-share-dialog__cover img { width: 100%; height: 100%; object-fit: cover; }
.music-share-dialog__song { display: grid; gap: 3px; }
.music-share-dialog__song strong, .music-share-dialog__song small { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.music-share-dialog__song strong { font-size: 14px; font-weight: 650; }
.music-share-dialog__song small { color: var(--share-muted); font-size: 12px; }
.music-share-dialog__send { padding-inline: 9px; }
.music-share-dialog__more { display: grid; place-items: center; padding-block: 8px; }
</style>
