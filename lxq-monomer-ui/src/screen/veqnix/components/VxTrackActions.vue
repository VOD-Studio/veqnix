<template>
  <VxSheet :open="!!track" :title="choosing ? '分享给好友' : track?.title" @close="close">
    <div v-if="track" class="song-actions">
      <div class="song-info">
        <img v-if="track.cover" :src="track.cover" alt="" referrerpolicy="no-referrer">
        <div><strong>{{ track.title }}</strong><p>{{ track.artist }}</p></div>
      </div>
      <template v-if="recipient">
        <p>发送给 {{ recipient.nickName || recipient.userName }}（{{ recipient.userName }}）</p>
        <button class="vx-btn-solid" :disabled="busy" @click="send">{{ busy ? '发送中…' : '确认发送' }}</button>
        <button class="vx-btn-soft" :disabled="busy" @click="recipient = null">重新选择</button>
      </template>
      <VxPeople v-else-if="choosing" @select="recipient = $event" />
      <template v-else>
        <button class="vx-btn-solid" @click="share">分享给好友</button>
        <button class="vx-btn-soft" @click="player.toggleLike(track.id)">{{ player.likedSet.has(String(track.id)) ? '取消喜欢' : '喜欢歌曲' }}</button>
        <button class="vx-btn-soft" @click="copy">复制歌名</button>
        <button v-if="track.artists?.[0]?.id && showArtist" class="vx-btn-soft" @click="$emit('artist', track.artists[0]); close()">查看歌手</button>
      </template>
    </div>
  </VxSheet>
</template>
<script setup>
import { ref, watch } from 'vue'
import { useImStore } from '@/screen/app/store/im'
import { useAuthStore } from '@/screen/app/store/auth'
import { formatCatalogMusicShare } from '@/screen/entities/im/musicShare'
import { copyText } from '@/utils/clipboard'
import feedback from '@/utils/feedback'
import { useVeqnixPlayerStore } from '../store/veqnixPlayer'
import VxSheet from './VxSheet.vue'
import VxPeople from './VxPeople.vue'
const props = defineProps({ track: Object, showArtist: Boolean })
const emit = defineEmits(['close', 'artist'])
const auth = useAuthStore()
const player = useVeqnixPlayerStore()
const im = useImStore()
const choosing = ref(false)
const busy = ref(false)
const recipient = ref(null)
watch(() => auth.userInfo?.userId, close)
function close() {
  if (busy.value) return
  choosing.value = false
  recipient.value = null
  emit('close')
}
function share() {
  if (!auth.isLoggedIn) return feedback.info('请先登录后分享给好友')
  choosing.value = true
}
function description() {
  return [props.track.title, props.track.artist].filter(Boolean).join(' - ')
}
async function copy() {
  const text = description()
  if (await copyText(text)) feedback.success('已复制歌名')
  else feedback.info(text)
}
async function send() {
  if (busy.value || !recipient.value || !auth.isLoggedIn) return
  busy.value = true
  const owner = auth.userInfo?.userId
  const text = formatCatalogMusicShare(props.track) || description()
  try {
    const conversation = await im.startConversation(recipient.value.userId)
    if (!conversation || auth.userInfo?.userId !== owner) return
    await im.sendText(text, [], conversation)
    feedback.success('已提交发送，可在聊天中查看')
    busy.value = false
    close()
  } catch (err) {
    feedback.error(err?.message || '分享失败，请重试')
  } finally {
    busy.value = false
    if (auth.userInfo?.userId !== owner) close()
  }
}
</script>
<style scoped>
.song-actions { display:grid; gap:12px; overflow-wrap:anywhere }
.song-info { display:flex; gap:14px; align-items:center }
.song-info img { width:62px; height:62px; border-radius:18px }
.song-info p { margin:5px 0 0; color:var(--sub) }
</style>
