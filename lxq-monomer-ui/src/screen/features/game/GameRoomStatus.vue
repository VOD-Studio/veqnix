<template>
  <section class="room-status" :class="{ 'is-syncing': syncing }" :data-connection="connection" aria-label="房间状态">
    <strong class="room-status__action" :class="{ 'is-mine': myTurn }" role="status">
      <span :key="action">{{ action }}</span>
    </strong>
    <p v-if="seconds !== null" class="room-status__time" :class="{ 'is-urgent': seconds <= 10 }">
      剩余 <strong role="timer">{{ seconds }} 秒</strong>
    </p>
    <span v-if="identity" class="room-status__identity">{{ identity }}</span>
    <span class="room-status__connection" :class="{ 'is-pending': connection !== 'connected' || syncing }"
          role="status">
      <i aria-hidden="true"></i>{{ connectionText }}
    </span>
    <button v-if="showMusic" type="button" class="room-status__music" @click="player.toggle()">
      <AppIcon :name="musicPlaying ? 'pause' : 'play'" :size="14" />
      {{ musicPlaying ? '暂停音乐' : '继续音乐' }}
    </button>
  </section>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, ref } from 'vue'
import { canPlay } from '@violetjs/kite-player'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { getLxqMusicPlayer } from '@/screen/features/music-player/musicSource'

const props = defineProps({
  action: { type: String, required: true },
  connection: { type: String, required: true },
  identity: { type: String, default: '' },
  seconds: { type: Number, default: null },
  myTurn: Boolean,
  syncing: Boolean
})

const musicPlaying = ref(false)
const musicAvailable = ref(false)
const musicWasPlaying = ref(false)
const showMusic = computed(() => musicAvailable.value && musicWasPlaying.value)
let player
let unsubscribe

function syncMusic(state) {
  musicAvailable.value = canPlay(state.current)
  musicPlaying.value = state.playing
  musicWasPlaying.value ||= state.playing
}

onMounted(() => {
  player = getLxqMusicPlayer()
  syncMusic(player.state)
  unsubscribe = player.subscribe(syncMusic)
})
onBeforeUnmount(() => unsubscribe?.())

const connectionText = computed(() => {
  if (props.connection === 'connected' && props.syncing) return '已连接 · 同步局面中'
  return {
    connected: '实时已连接',
    connecting: '实时连接中',
    reconnecting: '实时重连中',
    disconnected: '实时连接已断开'
  }[props.connection] || '实时连接未知'
})
</script>

<style scoped>
.room-status {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  gap: 4px 16px;
  min-height: 48px;
  margin-inline: 0;
  padding: 6px clamp(8px, 2vw, 16px);
  color: var(--screen-text-secondary);
  background: var(--portal-soft, var(--screen-bg-soft));
  border-block: 1px solid var(--portal-border, var(--screen-border-color));
  font-size: 13px;
  line-height: 1.45;
}

.room-status__action { min-width: 0; color: var(--screen-text-primary); font-size: 15px; overflow-wrap: anywhere; }
.room-status__action.is-mine { color: var(--portal-accent, var(--screen-color-cinnabar)); }
.room-status__time.is-urgent { color: var(--screen-color-danger); }
.room-status__time { white-space: nowrap; }
.room-status__time strong { font-variant-numeric: tabular-nums; white-space: nowrap; }
.room-status__identity { margin-inline-start: auto; color: var(--screen-text-primary); font-weight: 650; }
.room-status__connection { display: inline-flex; gap: 6px; align-items: center; white-space: nowrap; }
.room-status__connection { margin-inline-start: auto; }
.room-status__identity + .room-status__connection { margin-inline-start: 0; }
.room-status__connection i { width: 7px; height: 7px; border-radius: 50%; background: var(--screen-color-success); }
.room-status__connection.is-pending i { background: none; border: 1px solid var(--screen-color-warning); }
.room-status__music {
  display: inline-flex; align-items: center; gap: 6px; min-height: 36px; padding-inline: 8px;
  color: var(--screen-text-primary); border: 1px solid var(--screen-border-color); border-radius: 999px; background: var(--screen-bg-card);
}
.room-status__music:hover { border-color: var(--portal-accent, var(--screen-border-focus)); }

html:not([data-portal-theme='tech']) .room-status:has(.room-status__action.is-mine) {
  box-shadow: inset 2px 0 var(--portal-accent);
}
html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .room-status__action { font-family: var(--portal-serif); }

html[data-portal-theme='tech'] .room-status {
  background:
    repeating-linear-gradient(90deg, transparent 0 39px, color-mix(in srgb, var(--portal-border) 45%, transparent) 39px 40px),
    var(--portal-soft);
  box-shadow: inset 2px 0 var(--portal-accent);
}

html[data-portal-theme='tech'] .room-status__time strong { font-family: var(--portal-mono); }
html[data-portal-theme='tech'] .room-status__connection i { border-radius: 1px; }
html[data-portal-theme='tech'] .room-status__music { border-radius: 6px; }

@media (prefers-reduced-motion: no-preference) {
  .room-status__action > span {
    display: inline-block;
    animation: room-state-in 180ms cubic-bezier(.2, .65, .3, 1);
  }
  .room-status__music { transition: border-color 140ms ease; }
  .room-status__time.is-urgent { animation: room-clock-focus 650ms var(--portal-motion-ease, ease-out); }
  html:not([data-portal-theme='tech']):not(:where([data-portal-theme='porcelain'])) .room-status__action > span { animation-duration: 310ms; }
  html[data-portal-theme='tech'] .room-status__action > span {
    animation-name: room-state-register;
    animation-duration: 250ms;
  }
  .room-status:is([data-connection='connecting'], [data-connection='reconnecting'], .is-syncing) .room-status__connection i {
    animation: room-link-pulse 650ms ease-in-out 2;
  }
  @keyframes room-state-in {
    from { opacity: .45; transform: translateY(3px); }
    to { opacity: 1; transform: translateY(0); }
  }
  @keyframes room-link-pulse {
    50% { opacity: .4; }
  }
  @keyframes room-clock-focus {
    35% { scale: 1.12; }
  }
  @keyframes room-state-register {
    from { opacity: .48; transform: translateX(-4px); }
    65% { opacity: 1; transform: translateX(0); }
    to { opacity: 1; transform: translateX(0); }
  }
}

@media (pointer: coarse) { .room-status__music { min-height:44px; } }

@media (max-width: 480px) {
  .room-status { gap: 4px 12px; }
  .room-status__action { flex: 1 1 auto; }
  .room-status__identity,
  .room-status__connection { margin-inline-start: 0; }
}
</style>
