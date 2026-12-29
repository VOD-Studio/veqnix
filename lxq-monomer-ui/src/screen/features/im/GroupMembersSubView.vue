<template>
  <section class="group-roster" :class="{ 'is-preview': preview }" aria-label="群成员">
    <label v-if="!preview" class="group-roster__search">
      <AppIcon name="search" :size="16" />
      <input v-model.trim="keyword" type="search" aria-label="搜索群成员" placeholder="搜索群昵称、备注或账号" maxlength="64" />
    </label>
    <p v-if="federatedDirectError" class="group-drawer__member-error" role="alert">{{ federatedDirectError }}</p>
    <div v-sliding-highlight="{ items: 'button.group-drawer__member-btn, .group-drawer__member-add' }" class="group-drawer__members">
      <div v-for="member in displayed" :key="member.userId" class="group-drawer__member"
           :class="`is-role-${member.role || 3}`">
        <component :is="canOpenMember(member) ? 'button' : 'span'" class="group-drawer__member-btn"
                :type="canOpenMember(member) ? 'button' : undefined"
                :title="isBotMember(member) ? '查看 AI 资料' : member.federationId || '查看成员资料'"
                :aria-label="isBotMember(member) ? '查看 AI 资料' : member.federationId && canOpenMember(member) ? `跨站私聊 ${groupMemberName(member, remarkStore)}` : undefined"
                :disabled="member.federationId && canOpenMember(member) ? !!federatedDirectPending : undefined"
                @click.stop="emit('activate', member, $event)">
          <span class="group-drawer__member-avatar">
            <BotPortrait v-if="isBotMember(member) && !member.avatar" :size="42" />
            <AvatarPendant v-else :name="groupMemberName(member, remarkStore)"
                           :src="member.avatar" :size="42"
                           :frame="imAppearance.appearanceFor(member.userId)?.avatarFrameId" />
            <i v-if="member.online" class="is-online"></i>
          </span>
          <span class="group-drawer__member-name">
            {{ groupMemberName(member, remarkStore) }}
          </span>
          <small v-if="!preview && member.federationId" class="group-drawer__member-origin">{{ member.federationId.split('@')[1] }}</small>
          <small v-if="!preview && !isBotMember(member) && member.federationId && canOpenMember(member)" class="group-drawer__member-direct">
            {{ federatedDirectPending === member.federationId ? '打开中…' : '跨站私聊' }}
          </small>
          <em v-if="!preview && member.role === 1" class="group-drawer__role is-owner">群主</em>
          <em v-else-if="!preview && member.role === 2" class="group-drawer__role is-admin">管理员</em>
          <em v-else-if="!preview && isBotMember(member)" class="group-drawer__role is-bot">AI 机器人</em>
          <template v-if="!preview && !isBotMember(member) && member.siteBadges?.length">
            <em v-for="badge in member.siteBadges" :key="badge.label" class="group-drawer__role"
                :class="badge.tone === 'accent' ? 'is-site-accent' : 'is-site-neutral'">{{ badge.label }}</em>
          </template>
          <ImTitleStrip v-if="!preview" :titles="imAppearance.appearanceFor(member.userId)?.titles" />
          <em v-if="!preview && member.muted" class="group-drawer__role is-muted"
              :title="[member.mutedUntil ? `截止 ${member.mutedUntil.slice(0, 16)}` : '永久禁言', member.muteReason ? `原因：${member.muteReason}` : ''].filter(Boolean).join(' · ')">已禁言</em>
          <small v-if="!preview && member.muted && member.muteReason" class="group-drawer__member-origin"
                 :title="member.muteReason">{{ member.muteReason }}</small>
        </component>
        <button v-if="member.federationId && (!isBotMember(member) || memberActions(member).length)" type="button"
                class="group-drawer__member-settings"
                :title="memberActions(member).length ? '管理或设置备注' : '查看资料与备注'"
                :aria-label="`${memberActions(member).length ? '管理' : '查看资料'} ${groupMemberName(member, remarkStore)}`"
                @click.stop="emit('profile', member, $event)">
          <AppIcon :name="memberActions(member).length ? 'shield' : 'edit'" :size="13" />
        </button>
      </div>
      <!-- 加人卡片：全员可拉 -->
      <button v-if="canInviteLocal" type="button" class="group-drawer__member-add" title="邀请成员" @click="emit('invite', $event)">
        <AppIcon name="plus" :size="20" />
        <span>邀请</span>
      </button>
    </div>
    <p v-if="!preview && !displayed.length" class="group-roster__empty">没有匹配的群成员</p>
    <details v-if="!preview && former.length">
      <summary>已退出（{{ former.length }}）</summary>
      <div class="group-drawer__members is-left">
        <div v-for="member in former" :key="member.userId" class="group-drawer__member">
          <span class="group-drawer__member-btn is-left">
            <AvatarPendant :name="groupMemberName(member, remarkStore)" :src="member.avatar" :size="42"
                           :frame="imAppearance.appearanceFor(member.userId)?.avatarFrameId" />
            <span class="group-drawer__member-name">{{ groupMemberName(member, remarkStore) }}</span>
          </span>
        </div>
      </div>
    </details>
  </section>
</template>

<script setup>
import { computed, ref } from 'vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import BotPortrait from './BotPortrait.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { useImAppearanceStore } from '@/screen/app/store/imAppearance'
import { useRemarkStore } from '@/screen/app/store/remark'
import { groupMemberName, isBotMember } from '@/screen/entities/im/mentions'
import AvatarPendant from './AvatarPendant.vue'
import ImTitleStrip from './ImTitleStrip.vue'

const props = defineProps({
  preview: Boolean,
  activeMembers: { type: Array, required: true },
  leftMembers: { type: Array, required: true },
  canInviteLocal: Boolean,
  canOpenMember: { type: Function, required: true },
  memberActions: { type: Function, required: true },
  federatedDirectPending: String,
  federatedDirectError: String
})
const emit = defineEmits(['activate', 'profile', 'invite'])
const remarkStore = useRemarkStore()
const imAppearance = useImAppearanceStore()
const keyword = ref('')
const match = member => !keyword.value || [
  groupMemberName(member, remarkStore), member.groupNickname, member.nickName, member.userName, member.federationId
].some(value => value?.toLowerCase().includes(keyword.value.toLowerCase()))
const displayed = computed(() => props.preview ? props.activeMembers.slice(0, 9) : props.activeMembers.filter(match))
const former = computed(() => props.leftMembers.filter(match))
</script>

<style scoped>
.group-roster__search { display:flex; align-items:center; gap:8px; padding:0 12px; background:var(--screen-bg-soft); border-radius:16px; margin-bottom:12px; }
.group-roster__search input { flex:1; min-width:0; height:44px; color:inherit; background:none; border:none; font-size:14px; }
.group-roster__empty,summary { padding:12px 0; color:var(--screen-text-secondary); font-size:14px; }
summary { cursor:pointer; margin-top:12px; border-top:1px solid var(--screen-border-hairline); }
.group-drawer__members { --sliding-highlight-background:rgba(26,26,26,.045);--sliding-highlight-radius:9px; }
.group-drawer__members { display:grid;grid-template-columns:repeat(auto-fill,minmax(76px,1fr));gap:6px; }
.group-drawer__member { position:relative;min-width:0; }
.group-drawer__member-btn { display:flex;width:100%;padding:7px 2px 6px;flex-direction:column;align-items:center;gap:4px;background:transparent;border:0;border-radius:9px; }
button.group-drawer__member-btn { cursor:pointer; }
.group-drawer__member-btn.is-left { cursor:default;filter:grayscale(.6); }
.group-drawer__member-avatar { position:relative; display:grid; }
.group-drawer__member-avatar i.is-online { position:absolute;right:1px;bottom:2px;width:10px;height:10px;background:var(--screen-color-success);border:2px solid var(--screen-bg-card,#fcfaf5);border-radius:50%; }
.group-drawer__member-name { overflow:hidden;max-width:100%;color:var(--screen-text-primary);font-size:12px;text-overflow:ellipsis;white-space:nowrap; }
.group-drawer__member-origin { overflow:hidden;max-width:100%;color:var(--screen-text-muted);font-size:11px;text-overflow:ellipsis;white-space:nowrap; }
.group-drawer__member-direct { color:var(--screen-color-primary);font-size:12px;font-weight:650; }
.group-drawer__member-settings { display:grid;position:absolute;top:3px;right:0;place-items:center;width:28px;height:28px;padding:0;border:1px solid var(--screen-border-hairline);border-radius:50%;color:var(--screen-text-secondary);background:var(--screen-bg-card);cursor:pointer; }
.group-drawer__member-settings:hover,.group-drawer__member-settings:focus-visible { color:var(--screen-color-primary); }
.group-drawer__member-error { margin:0 0 8px;color:var(--screen-color-danger);font-size:12px;overflow-wrap:anywhere; }
.group-drawer__role { padding:0 5px;border-radius:4px;font-size:11px;font-style:normal;font-weight:700;line-height:1.5; }
.group-drawer__role.is-owner { color:var(--screen-text-on-primary);background:var(--screen-color-primary); }
.group-drawer__role.is-admin { color:var(--screen-color-cinnabar,#b3342a);background:rgba(179,52,42,.12); }
html[data-portal-theme='porcelain'] .group-drawer__role.is-admin {
  color: var(--portal-ember);
  background: var(--portal-accent-soft);
}
.group-drawer__role.is-muted { color:var(--screen-text-secondary);background:rgba(26,26,26,.1); }
.group-drawer__role.is-site-accent { color:var(--screen-color-primary);background:color-mix(in srgb,var(--screen-color-primary) 13%,transparent); }
.group-drawer__role.is-site-neutral { color:var(--screen-text-secondary);background:var(--screen-bg-soft); }
.group-drawer__member-add { display:flex;min-height:74px;padding:7px 2px 6px;flex-direction:column;align-items:center;justify-content:center;gap:4px;color:var(--screen-text-secondary);background:transparent;border:1.5px dashed var(--screen-border-hairline);border-radius:9px;cursor:pointer; }
.group-drawer__member-add:hover { color:var(--screen-color-primary);border-color:var(--screen-color-primary); }
.group-drawer__member-add span { font-size:12px; }

.is-preview .group-drawer__members { grid-template-columns:repeat(5,minmax(0,1fr)); gap:4px; }
.is-preview .group-drawer__member-btn,.is-preview .group-drawer__member-add { padding:3px 2px; }
.is-preview .group-drawer__member-add { border:0; justify-content:flex-start; min-height:0; }
.group-drawer__member-add :deep(.app-icon) { box-sizing:border-box; width:42px; height:42px; padding:10px; border:1px solid color-mix(in srgb,var(--portal-accent) 50%,transparent); border-radius:50%; }
.group-drawer__role.is-bot { color:var(--screen-text-primary); background:var(--screen-bg-active); }
.group-drawer__member-add :deep(.app-icon) { color:var(--portal-ember); background:var(--portal-accent-soft); }
.group-roster:not(.is-preview) .group-drawer__member-btn { background:var(--portal-surface); padding-block:12px; border:1px solid var(--portal-hairline); border-radius:12px; }
@media (prefers-reduced-motion:no-preference) and (hover:hover) {
  .group-drawer__member-avatar, .group-drawer__member-add :deep(.app-icon) { transition:transform .23s var(--motion-ease); }
  button:hover .group-drawer__member-avatar { transform:translateY(-3px); }
  .group-drawer__member-add:hover :deep(.app-icon) { transform:rotate(90deg); }
}
</style>
