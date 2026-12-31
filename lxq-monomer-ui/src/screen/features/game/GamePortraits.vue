<template>
  <span v-if="yundu && people.length" class="game-portraits"
        :class="{ 'is-labelled': caption }" :title="title">
    <span class="game-portraits__faces" role="img" :aria-label="title">
      <AppAvatar v-for="(person, index) in people" :key="person.userId ?? index"
                 :name="person.avatarName" :src="person.avatar" :size="size" />
    </span>
    <span v-if="caption" class="game-portraits__label">
      <strong>{{ people[0].name }}</strong><small>{{ caption }}</small>
    </span>
  </span>
</template>

<script setup>
import { computed } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { useYundu } from '@/screen/shared/theme/yundu'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'

const props = defineProps({
  room: Object,
  player: Object,
  seats: Array,
  seatNo: Number,
  mine: Boolean,
  size: { type: Number, default: 28 },
  caption: String
})
const yundu = useYundu()
const auth = useAuthStore()

// 棋局返回黑白两方，牌局返回座位数组。只显示接口实际提供的人，不补空席。
const people = computed(() => {
  const { room, player, seats, seatNo, mine } = props
  const self = auth.userInfo
  const players = mine ? [self] : seats ? [seats.find(p => p.seatNo === seatNo)] : player ? [player] : room?.seats ||
    (room ? ['black', 'white'].map(colour => ({
      userId: room[colour + 'PlayerId'],
      nickName: room[colour + 'NickName'],
      userName: room[colour + 'UserName'],
      avatar: room[colour + 'Avatar']
    })) : [])
  return players.filter(p => p && (p.userId != null || p.nickName || p.userName || p.name || p.avatar)).map(p => {
    const current = self?.userId != null && String(p.userId) === String(self.userId)
    const bot = p.isBot || p.bot
    const name = (current && auth.displayName) || p.name || p.nickName || p.userName || (bot ? '机器人' : '玩家')
    return {
      userId: p.userId,
      name,
      avatarName: bot ? name.replace(/^AI\s*·?\s*/i, '') || '机器人' : name,
      avatar: (current && self.avatar) || p.avatar || ''
    }
  })
})
const title = computed(() => people.value.map(p => p.name).join('、'))
</script>
