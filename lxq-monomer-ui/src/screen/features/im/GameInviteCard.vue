<template>
  <button
    type="button"
    class="game-invite-card"
    :class="[`is-${palette}`, { 'is-closed': isClosed }]"
    @click="emit('open')"
  >
    <div class="game-invite-card__main">
      <div class="game-invite-card__logo" :class="{ 'is-svg': isSvgCover }">
        <img
          v-if="coverSrc && !logoFailed"
          :src="coverSrc"
          :alt="displayTitle"
          loading="lazy"
          decoding="async"
          @error="logoFailed = true"
        />
        <GameEmblem v-else :game="normalizedType" class="game-invite-card__emblem" />
      </div>

      <div class="game-invite-card__info">
        <div class="game-invite-card__title-row">
          <strong class="game-invite-card__title">{{ displayTitle }}</strong>
          <span class="game-invite-card__badge" :class="`is-${statusTone}`">
            {{ statusLabel }}
          </span>
        </div>
        <span class="game-invite-card__sub">{{ subMeta }}</span>
      </div>
    </div>

    <div class="game-invite-card__foot">
      <span class="game-invite-card__room" :title="invite.roomNo ? `房间号 ${invite.roomNo}` : ''">
        <span class="game-invite-card__room-tag">房号</span>
        <code>{{ compactRoomNo }}</code>
      </span>
      <span class="game-invite-card__cta">
        <span>{{ ctaLabel }}</span>
        <AppIcon :name="copyMode ? 'copy' : 'arrow-right'" :size="12" />
      </span>
    </div>
  </button>
</template>

<script setup>
import { computed, ref, watch } from 'vue'
import { gameOf } from '@/screen/features/game/gameRegistry'
import GameEmblem from '@/screen/features/game/GameEmblem.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'

const props = defineProps({
  invite: { type: Object, required: true },
  copyMode: { type: Boolean, default: false }
})

const emit = defineEmits(['open'])

const logoFailed = ref(false)

const normalizedType = computed(() => String(props.invite?.gameType || 'gomoku').toLowerCase())
const gameMeta = computed(() => gameOf(normalizedType.value))

const coverSrc = computed(() => gameMeta.value?.cover || '')
const isSvgCover = computed(() => /\.svg(?:\?|$)/i.test(coverSrc.value))
const palette = computed(() => gameMeta.value?.coverPalette || 'indigo')

watch(coverSrc, () => {
  logoFailed.value = false
})

const displayTitle = computed(() => props.invite?.gameName || gameMeta.value?.name || '对战邀请')

const subMeta = computed(() => {
  const parts = []
  if (gameMeta.value?.category) parts.push(gameMeta.value.category)
  if (gameMeta.value?.players) parts.push(gameMeta.value.players)
  return parts.length ? parts.join(' · ') : '好友联机对局'
})

const STATUS_MAP = {
  OPEN: { label: '开放房间', tone: 'open', closed: false },
  PENDING: { label: '待加入', tone: 'pending', closed: false },
  ACCEPTED: { label: '对局中', tone: 'active', closed: false },
  REJECTED: { label: '已拒绝', tone: 'closed', closed: true },
  CANCELED: { label: '已取消', tone: 'closed', closed: true },
  EXPIRED: { label: '已过期', tone: 'closed', closed: true }
}

const statusInfo = computed(() => STATUS_MAP[String(props.invite?.status || 'OPEN').toUpperCase()] || STATUS_MAP.OPEN)
const statusLabel = computed(() => statusInfo.value.label)
const statusTone = computed(() => statusInfo.value.tone)
const isClosed = computed(() => statusInfo.value.closed)

const compactRoomNo = computed(() => {
  const no = String(props.invite?.roomNo || '').trim()
  if (!no) return `#${props.invite?.roomId || ''}`
  if (no.length <= 14) return no
  return `${no.slice(0, 7)}…${no.slice(-5)}`
})

const ctaLabel = computed(() => {
  if (props.copyMode) return '复制链接'
  const st = String(props.invite?.status || '').toUpperCase()
  if (st === 'OPEN') return '加入房间'
  if (st === 'PENDING') return '接受并进入'
  if (isClosed.value) return '查看房间'
  return '进入对局'
})
</script>

<style scoped>
.game-invite-card {
  --gic-accent: #5b4fe0;
  --gic-accent-soft: rgba(91, 79, 224, 0.12);
  --gic-glow: rgba(91, 79, 224, 0.16);
  display: flex;
  flex-direction: column;
  width: min(296px, 100%);
  padding: 0;
  border-radius: 16px;
  overflow: hidden;
  text-align: left;
  cursor: pointer;
  color: var(--ink, var(--portal-text, var(--screen-text-primary, #181a20)));
  background: var(--card, var(--portal-surface, var(--screen-bg-card, #ffffff)));
  border: 1px solid color-mix(in srgb, var(--gic-accent) 22%, var(--portal-hairline, var(--screen-border-hairline, rgba(0, 0, 0, 0.08))));
  box-shadow: 0 6px 18px -8px var(--gic-glow), 0 2px 6px rgba(0, 0, 0, 0.04);
  transition: transform 0.16s ease, box-shadow 0.18s ease, border-color 0.18s ease;
}

.game-invite-card.is-cinnabar {
  --gic-accent: #d44d34;
  --gic-accent-soft: rgba(212, 77, 52, 0.13);
  --gic-glow: rgba(212, 77, 52, 0.22);
}

.game-invite-card.is-jade {
  --gic-accent: #178a65;
  --gic-accent-soft: rgba(23, 138, 101, 0.13);
  --gic-glow: rgba(23, 138, 101, 0.2);
}

.game-invite-card.is-indigo {
  --gic-accent: #5848d6;
  --gic-accent-soft: rgba(88, 72, 214, 0.13);
  --gic-glow: rgba(88, 72, 214, 0.22);
}

.game-invite-card:hover {
  border-color: color-mix(in srgb, var(--gic-accent) 52%, transparent);
  box-shadow: 0 10px 24px -10px var(--gic-glow), 0 2px 8px rgba(0, 0, 0, 0.06);
}

.game-invite-card:active {
  transform: scale(0.985);
}

.game-invite-card.is-closed {
  opacity: 0.78;
}

.game-invite-card__main {
  display: flex;
  align-items: center;
  gap: 12px;
  padding: 12px 13px 11px;
  background: linear-gradient(135deg, var(--gic-accent-soft) 0%, transparent 62%);
}

.game-invite-card__logo {
  position: relative;
  width: 54px;
  height: 54px;
  flex: none;
  border-radius: 13px;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  background: linear-gradient(145deg, color-mix(in srgb, var(--gic-accent) 18%, var(--fill, var(--screen-bg-soft, #f2f4f8))), var(--fill, var(--screen-bg-soft, #f2f4f8)));
  border: 1px solid color-mix(in srgb, var(--gic-accent) 22%, transparent);
  box-shadow: 0 4px 10px -4px var(--gic-glow);
}

.game-invite-card__logo img {
  width: 100%;
  height: 100%;
  object-fit: cover;
  display: block;
}

.game-invite-card__logo.is-svg img {
  padding: 5px;
  object-fit: contain;
}

.game-invite-card__emblem {
  width: 44px;
  height: 38px;
  color: var(--gic-accent);
}

.game-invite-card__info {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.game-invite-card__title-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 6px;
}

.game-invite-card__title {
  font-size: 15px;
  font-weight: 700;
  line-height: 1.25;
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
  color: var(--ink, var(--portal-text, var(--screen-text-primary, #181a20)));
}

.game-invite-card__badge {
  flex: none;
  font-size: 10.5px;
  font-weight: 650;
  line-height: 1;
  padding: 4px 7px;
  border-radius: 999px;
}

.game-invite-card__badge.is-open {
  color: #0f7b48;
  background: rgba(24, 169, 87, 0.14);
}

.game-invite-card__badge.is-pending {
  color: #b45309;
  background: rgba(245, 158, 11, 0.16);
}

.game-invite-card__badge.is-active {
  color: var(--gic-accent);
  background: var(--gic-accent-soft);
}

.game-invite-card__badge.is-closed {
  color: var(--sub, var(--screen-text-secondary, #6b7280));
  background: var(--fill, var(--screen-bg-soft, #eef2f6));
}

.game-invite-card__sub {
  font-size: 12px;
  line-height: 1.35;
  color: var(--sub, var(--portal-muted, var(--screen-text-secondary, #6b7280)));
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.game-invite-card__foot {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  padding: 8px 13px 10px;
  border-top: 1px solid color-mix(in srgb, currentColor 7%, transparent);
  background: color-mix(in srgb, var(--fill, var(--screen-bg-soft, #f5f7fa)) 65%, transparent);
}

.game-invite-card__room {
  display: inline-flex;
  align-items: center;
  gap: 5px;
  min-width: 0;
  font-size: 11.5px;
  color: var(--sub, var(--portal-muted, var(--screen-text-secondary, #6b7280)));
}

.game-invite-card__room-tag {
  flex: none;
  font-size: 10.5px;
  opacity: 0.78;
}

.game-invite-card__room code {
  font-family: var(--vx-mono, var(--portal-mono, ui-monospace, Consolas, monospace));
  font-size: 11.5px;
  font-weight: 600;
  color: var(--ink, var(--portal-text, var(--screen-text-primary, #181a20)));
  overflow: hidden;
  text-overflow: ellipsis;
  white-space: nowrap;
}

.game-invite-card__cta {
  flex: none;
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 5px 11px;
  border-radius: 999px;
  font-size: 12px;
  font-weight: 650;
  color: #ffffff;
  background: var(--gic-accent);
  box-shadow: 0 3px 10px -3px var(--gic-glow);
}

.game-invite-card.is-closed .game-invite-card__cta {
  color: var(--sub, var(--screen-text-secondary, #6b7280));
  background: var(--fill, var(--screen-bg-soft, #e5e7eb));
  box-shadow: none;
}

:global(html[data-portal-theme='tech']) .game-invite-card,
:global(html[data-veqnix-mode='dark']) .game-invite-card {
  background: color-mix(in srgb, var(--card, #181c24) 94%, var(--gic-accent));
  border-color: color-mix(in srgb, var(--gic-accent) 36%, rgba(255, 255, 255, 0.08));
}

:global(html[data-portal-theme='tech']) .game-invite-card__badge.is-open,
:global(html[data-veqnix-mode='dark']) .game-invite-card__badge.is-open {
  color: #4ade80;
  background: rgba(34, 197, 94, 0.18);
}

:global(html[data-portal-theme='tech']) .game-invite-card__badge.is-pending,
:global(html[data-veqnix-mode='dark']) .game-invite-card__badge.is-pending {
  color: #fbbf24;
  background: rgba(245, 158, 11, 0.18);
}
</style>
