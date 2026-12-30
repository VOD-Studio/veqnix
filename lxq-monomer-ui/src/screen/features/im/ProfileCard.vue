<template>
  <Teleport to="body">
    <Transition name="profile-float" @before-leave="disableLeavingCard">
    <div v-if="visible" ref="cardEl" class="im-overlay profile-card" :data-side="placement.side"
         :class="{ 'is-elevated': elevated }" :style="inApp ? undefined : placement.style" role="region" aria-label="用户资料" tabindex="-1"
         @click.stop>
      <div v-if="inApp" class="app-page-bar">
        <button type="button" aria-label="返回" @click="closeAndRestore"><AppIcon name="arrow-left" :size="22" /></button>
        {{ profile && !isSelf && !profile.bot && !profile.federationId ? '好友资料' : '个人资料' }}
      </div>
      <div v-if="loading" class="profile-card__loading tech-loading">用户资料同步中…</div>
      <template v-else-if="profile">
        <header class="profile-card__head">
          <!-- QQ 式头像交互：所有人先看原图，本人可在原图页继续更换头像。 -->
          <button type="button" class="profile-card__avatar-btn"
                  :title="isSelf ? '查看头像原图，可在预览中更换' : '查看头像原图'"
                  :aria-label="isSelf ? '查看头像原图并可更换头像' : '查看头像原图'"
                  :disabled="avatarUploading" @click="openAvatarPreview">
            <BotPortrait v-if="profile.bot && !profile.avatar" :name="displayName" :size="inApp ? 76 : 62" />
            <AvatarPendant v-else v-shared="{ name: MOMENT_AVATAR_NAME, id: profile.userId, instance: avatarInstance }"
                           :name="displayName" :src="profile.avatar" :size="inApp ? 76 : 62" :frame="appearance?.avatarFrameId" />
            <span v-if="isSelf" class="profile-card__avatar-badge" aria-hidden="true">
              <AppIcon :name="avatarUploading ? 'refresh' : 'camera'" :size="12" :class="{ 'is-spinning': avatarUploading }" />
            </span>
          </button>
          <div class="profile-card__title">
            <strong>{{ displayName }}<span v-if="profile.bot" class="profile-card__bot-badge">AI 好友</span></strong>
            <ImTitleStrip :titles="appearance?.titles" />
            <span v-if="!profile.federationId" class="profile-card__presence"><i :class="{ 'is-online': profile.online }"></i>{{ profile.online ? '在线' : '离线' }}</span>
          </div>
        </header>
        <input ref="avatarInputEl" type="file" accept="image/jpeg,image/png,image/webp" hidden @change="onAvatarPicked" />
        <div class="profile-card__meta">
          <span class="profile-card__account">{{ profile.federationId || `@${profile.userName}` }}</span>
          <span v-if="!isSelf && originalName !== displayName" class="profile-card__tag">昵称 {{ originalName }}</span>
          <span v-if="sexText" class="profile-card__tag">{{ sexText }}</span>
          <span v-if="profile.deptName" class="profile-card__tag">{{ profile.deptName }}</span>
        </div>
        <button v-if="!profile.federationId && !profile.bot" type="button" class="profile-card__moments" @click="openMoments">
          <span class="profile-card__moments-icon"><AppIcon name="image" :size="15" /></span>
          <span>
            <strong>{{ isSelf ? '我的动态' : '他的动态' }}</strong>
            <small>查看发布的帖子、图片和评论</small>
          </span>
          <AppIcon name="arrow-right" :size="14" />
        </button>
        <FederationProfile v-if="isSelf" class="profile-card__federation" />
        <ul v-if="!profile.federationId || !isSelf" class="profile-card__rows">
          <li v-if="!profile.federationId && !profile.bot && profile.email">
            <AppIcon name="mail" :size="14" />
            <span>{{ profile.email }}</span>
          </li>
          <li v-if="!profile.federationId && !profile.bot && profile.phonenumber">
            <AppIcon name="message" :size="14" />
            <span>{{ profile.phonenumber }}</span>
          </li>
          <!-- 个人签名：他人只读展示（设置了才占行）；拍一拍用语仅本人可见可改，不对他人展示 -->
          <li v-if="!isSelf && signatureText">
            <AppIcon name="edit" :size="14" />
            <span>{{ signatureText }}</span>
          </li>
          <template v-if="!isSelf">
            <li class="profile-card__edit-row profile-card__remark-row">
              <AppIcon name="edit" :size="14" />
              <div class="profile-card__remark-field">
                <span class="profile-card__remark-head">
                  <label :for="cardId + '-remark'">好友备注</label>
                  <span v-if="remarkStatus" class="profile-card__remark-status"
                        :class="{ 'is-error': remarkStatus === '保存失败' }">{{ remarkStatus }}</span>
                  <button v-if="savedRemark" type="button"
                          :disabled="remarkSaving" @mousedown.prevent @click="restoreRemark">
                    恢复昵称
                  </button>
                </span>
                <input :id="cardId + '-remark'" ref="remarkInputEl" v-model="draftRemark" maxlength="50" placeholder="未设置好友备注"
                       :disabled="remarkSaving" @input="remarkStatus = ''" @blur="saveRemark"
                       @keydown.stop @keydown.enter.prevent="finishRemarkEdit" />
              </div>
            </li>
          </template>
          <template v-if="isSelf && !profile.federationId">
            <li class="profile-card__edit-row">
              <AppIcon name="edit" :size="14" />
              <input v-model="draftSignature" maxlength="200" placeholder="设置个人签名"
                     @keydown.stop />
            </li>
            <li class="profile-card__edit-row">
              <AppIcon name="smile" :size="14" />
              <input v-model="draftPatSuffix" maxlength="50" placeholder="拍一拍用语，如：的肩膀（空=默认）"
                     @keydown.stop />
            </li>
            <li class="profile-card__edit-actions">
              <button type="button" :disabled="saving" @click="saveProfile">
                {{ saving ? '保存中…' : '保存资料' }}
              </button>
            </li>
          </template>
        </ul>
        <CommonGroups v-if="inApp && !isSelf && !profile.federationId && !profile.bot && profile.userId" :key="profile.userId"
                      :user-id="profile.userId" @select="goToGroup" />
        <div v-if="!isSelf || showAppearanceAction" class="profile-card__primary-actions">
          <QqInviteButton v-if="!isSelf && canInvite(profile)" class="profile-card__invite" :peer="profile" variant="profile" />
          <button v-if="isSelf" type="button" @click="emit('appearance', $event)">
            <AppIcon name="sparkles" :size="14" />
            聊天外观
          </button>
          <button v-else type="button" @click="sendMessage">
            <AppIcon name="message" :size="14" />
            {{ profile.federationId ? '跨站私聊' : '发消息' }}
          </button>
          <button v-if="inApp && !isSelf && !profile.bot && !profile.federationId" type="button"
                  class="profile-card__remark-link" @click="remarkInputEl?.focus()">修改备注</button>
        </div>
        <div v-if="directChat" class="profile-card__tools">
          <button v-if="canSearch" type="button" @click="emit('search-history', directChat.conversationId)">查找聊天记录 <AppIcon name="arrow-right" :size="16" /></button>
          <button type="button" role="switch" :aria-checked="!!directChat.notifyMuted" :disabled="savingMute"
                  @click="toggleMute">消息免打扰 <i /></button>
        </div>
        <div v-if="contextActions.length" v-sliding-highlight="{ items: 'button' }" class="profile-card__context-actions"
             :aria-label="contextLabel || '更多操作'">
          <span v-if="contextLabel" class="profile-card__context-label">{{ contextLabel }}</span>
          <button v-for="action in contextActions" :key="action.key" type="button"
                  :class="{ 'is-danger': action.danger }" :disabled="Boolean(contextBusy)"
                  @click="$emit('context-action', action.key)">
            {{ contextBusy === action.key ? (action.pendingLabel || '处理中…') : action.label }}
          </button>
        </div>
        <button v-if="!inApp" type="button" class="profile-card__close" aria-label="关闭资料卡片" @click="closeAndRestore">
          <AppIcon name="close" :size="15" />
        </button>
      </template>
      <div v-else class="profile-card__loading">未获取到用户资料</div>
    </div>
    </Transition>
  </Teleport>
  <ImageLightbox preview-size="s" :visible="avatarPreview" :urls="resolvedAvatar ? [resolvedAvatar] : []"
                 :alt="`${displayName}的头像`" @close="avatarPreview = false">
    <template #actions>
      <button v-if="isSelf" type="button" class="profile-card__avatar-change"
              :disabled="avatarUploading" @click="pickAvatar">
        <AppIcon :name="avatarUploading ? 'refresh' : 'camera'" :size="14"
                 :class="{ 'is-spinning': avatarUploading }" />
        {{ avatarUploading ? '上传中…' : '更换头像' }}
      </button>
    </template>
  </ImageLightbox>
</template>

<script setup>
import { canInvite } from './qqInvite'
import BotPortrait from './BotPortrait.vue'
import QqInviteButton from './QqInviteButton.vue'
import FederationProfile from './FederationProfile.vue'
import CommonGroups from './CommonGroups.vue'
import { inApp } from '@/screen/shared/native'
import { computed, nextTick, ref, useId, watch } from 'vue'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'
import { useWindowSize } from '@vueuse/core'
import { useRoute, useRouter } from 'vue-router'
import { markSharedSource } from '@/screen/shared/motion/viewTransition/intent'
import { MOMENT_AVATAR_NAME, MOMENT_SCOPE } from '@/screen/shared/motion/viewTransition/scopes'
import { getSharedInstance, vShared } from '@/screen/shared/motion/viewTransition/sharedElement'
import AvatarPendant from '@/screen/features/im/AvatarPendant.vue'
import ImTitleStrip from '@/screen/features/im/ImTitleStrip.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import ImageLightbox from '@/screen/shared/ui/ImageLightbox.vue'
import { updateImFriendRemark, updateImUserProfile } from '@/screen/entities/im/api'
import { uploadAvatar } from '@/screen/entities/user/api'
import { squareCropAvatar } from '@/screen/shared/media/avatarCrop'
import { resolveAvatarUrl } from '@/screen/shared/media/avatarUrl'
import { useAuthStore } from '@/screen/app/store/auth'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useImStore } from '@/screen/app/store/im'
import { useImAppearanceStore } from '@/screen/app/store/imAppearance'
import { useLiveImProfiles } from '@/screen/features/im/useLiveImProfiles'

// QQ 风格的用户资料卡：出现在点击头像的位置附近，自动防止超出视口；
// 点自己头像同样弹出——多出签名/拍一拍用语两个可编辑项（23 号脚本）
const props = defineProps({
  canSearch: Boolean,
  visible: { type: Boolean, default: false },
  loading: { type: Boolean, default: false },
  profile: { type: Object, default: null },
  /** 当前登录用户ID：与资料 userId 相同即本人卡片（可编辑） */
  groupId: { type: [String, Number], default: null },
  selfId: { type: [String, Number], default: null },
  x: { type: Number, default: 0 },
  y: { type: Number, default: 0 },
  trigger: { type: Object, default: null },
  momentTrigger: { type: Object, default: null },
  /** 被抽屉等高层浮层复用时，资料卡与头像预览需要浮在父浮层之上。 */
  elevated: { type: Boolean, default: false },
  /** 调用方按自身权限矩阵提供的附加操作，普通聊天资料卡不传即完全不变。 */
  contextActions: { type: Array, default: () => [] },
  contextLabel: { type: String, default: '' },
  contextBusy: { type: String, default: '' },
  showAppearanceAction: { type: Boolean, default: false }
})

const emit = defineEmits(['close', 'saved', 'error', 'message', 'context-action', 'appearance', 'search-history'])

const auth = useAuthStore()
const im = useImStore()
const directChat = computed(() => inApp && props.profile?.userId && !isSelf.value &&
  !props.profile.federationId && !props.profile.bot &&
  im.conversations.find(item => !item.groupId && String(item.peerUserId) === String(props.profile.userId)))
const savingMute = ref(false)
async function toggleMute() {
  const target = directChat.value
  if (!target || savingMute.value) return
  savingMute.value = true
  try {
    await im.setConversationMuted(target.conversationId, !target.notifyMuted)
  } catch (error) {
    emit('error', error?.message || '免打扰设置失败')
  } finally {
    savingMute.value = false
  }
}
const imAppearance = useImAppearanceStore()
const liveProfile = useLiveImProfiles(() => props.visible && props.profile?.userId && !props.profile.federationId ? [props.profile.userId] : [])
const profile = computed(() => props.profile?.federationId ? props.profile
  : im.unavailableProfiles[props.profile?.userId] ? null : liveProfile(props.profile))
const router = useRouter()
function goToGroup(groupId) {
  closeAndRestore()
  router.push({ name: 'PortalChat', query: { groupId } })
}
const route = useRoute()
const cardId = useId()
const avatarInstance = computed(() => `profile:${props.profile?.userId}:${cardId}`)

const cardEl = ref(null)
// App 名片固定铺满视口，不需要测量头像旁边的可用空间。
const viewport = inApp ? null : useWindowSize()

const CARD_WIDTH = 288
const isSelf = computed(() =>
  props.selfId != null && String(props.profile?.userId) === String(props.selfId))
const appearance = computed(() => isSelf.value
  ? imAppearance.mineOrDefault
  : imAppearance.peers[String(props.profile?.userId)])

watch([() => props.visible, () => props.profile?.userId, isSelf], ([visible, userId, mine]) => {
  if (!visible || userId == null || props.profile?.federationId) return
  if (mine) imAppearance.loadMine().catch(() => {})
  else imAppearance.loadPeers([userId])
}, { immediate: true })

const originalName = computed(() => String(profile.value?.nickName || profile.value?.userName || '平台用户'))
const remarks = useRemarkStore()
const savedRemark = computed(() => isSelf.value ? '' : remarks.friendRemarkOf(profile.value))
const profileName = computed(() => savedRemark.value || originalName.value)
const displayName = computed(() => props.groupId != null
  ? im.groupDisplayName(props.groupId, profile.value?.userId, profileName.value) : profileName.value)
const resolvedAvatar = computed(() => resolveAvatarUrl(profile.value?.avatar))

/** 他人视角签名展示：未设置不占行 */
const signatureText = computed(() => String(profile.value?.signature || '').trim())

const draftSignature = ref('')
const draftPatSuffix = ref('')
const draftRemark = ref('')
const remarkInputEl = ref(null)
const saving = ref(false)
const remarkSaving = ref(false)
const remarkStatus = ref('')
// 空闲输入框跟随远端更新，正在编辑的草稿保留。
watch([() => profile.value?.userId, signatureText, () => String(profile.value?.patSuffix || ''), savedRemark],
  ([userId, signature, suffix, name], [previousId, previousSignature, previousSuffix, previousName] = []) => {
    const switched = userId !== previousId
    if (switched || draftSignature.value === previousSignature) draftSignature.value = signature
    if (switched || draftPatSuffix.value === previousSuffix) draftPatSuffix.value = suffix
    if (switched || draftRemark.value === previousName) draftRemark.value = name
    if (switched) remarkStatus.value = ''
  }, { immediate: true })

// ---- 本人更换头像：校验 → 居中方裁 → 平台头像接口（与用户中心同链路） ----
const avatarInputEl = ref(null)
const avatarUploading = ref(false)
const avatarPreview = ref(false)

function openAvatarPreview() {
  if (avatarUploading.value) return
  if (resolvedAvatar.value) avatarPreview.value = true
  else if (isSelf.value) pickAvatar()
}

function pickAvatar() {
  if (!avatarUploading.value) avatarInputEl.value?.click()
}

async function onAvatarPicked(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) {
    emit('error', new Error('请上传 jpg、png 或 webp 图片'))
    return
  }
  if (file.size > 10 * 1024 * 1024) {
    emit('error', new Error('头像大小不能超过 10MB'))
    return
  }
  avatarUploading.value = true
  try {
    const cropped = await squareCropAvatar(file)
    const result = await uploadAvatar(cropped)
    const avatar = result?.imgUrl || profile.value?.avatar || ''
    // 刷新全局登录态：顶栏与聊天气泡里的"自己"头像跟着换新（失败不影响卡片内展示）
    auth.fetchUser().catch(() => {})
    emit('saved', { ...profile.value, avatar }, '头像已更新')
  } catch (error) {
    emit('error', error?.message ? error : new Error('头像上传失败'))
  } finally {
    avatarUploading.value = false
  }
}

async function saveProfile() {
  if (saving.value) return
  saving.value = true
  try {
    const updated = await updateImUserProfile({
      signature: draftSignature.value.trim(),
      patSuffix: draftPatSuffix.value.trim()
    })
    emit('saved', updated)
  } catch (error) {
    emit('error', error)
  } finally {
    saving.value = false
  }
}

/** 回车结束编辑，与鼠标点到别处一样走 input 的 blur 自动保存。 */
function finishRemarkEdit(event) {
  event.currentTarget?.blur()
}

/** 只在清空时删除备注。同名备注也要覆盖群昵称。 */
async function saveRemark() {
  const userId = props.profile?.userId
  if (userId == null || isSelf.value || remarkSaving.value) return

  const remark = draftRemark.value.trim()
  if (remark === savedRemark.value) {
    draftRemark.value = remark
    remarkStatus.value = ''
    return
  }
  remarkSaving.value = true
  remarkStatus.value = '保存中…'
  try {
    const updated = await updateImFriendRemark(userId, remark)
    if (props.visible && props.profile?.userId === userId) {
      draftRemark.value = remark
      remarkStatus.value = '已保存'
    }
    emit('saved', updated, remark ? '好友备注已更新' : '已恢复好友昵称')
  } catch (error) {
    if (props.visible && props.profile?.userId === userId) remarkStatus.value = '保存失败'
    emit('error', error)
  } finally {
    remarkSaving.value = false
  }
}

/** 恢复昵称仍是一次明确操作；阻止 mousedown 抢先触发输入框 blur，避免重复提交。 */
function restoreRemark() {
  if (remarkSaving.value) return
  draftRemark.value = ''
  remarkStatus.value = ''
  saveRemark()
}

async function openMoments() {
  const userId = props.profile?.userId
  if (!userId) return
  const destination = { name: 'PortalUserMoments', params: { userId } }
  const returnInstance = getSharedInstance(props.momentTrigger ?? props.trigger, MOMENT_AVATAR_NAME, userId)
  markSharedSource(MOMENT_AVATAR_NAME, userId, MOMENT_SCOPE, avatarInstance.value, {
    from: route.path,
    to: router.resolve(destination).path,
    returnInstance
  })
  try {
    // The card must still be rendered when the router captures the outgoing view.
    await router.push(destination)
  } finally {
    emit('close')
  }
}

function sendMessage() {
  const userId = props.profile?.userId
  if (!userId || isSelf.value) return
  emit('message', userId)
}

const placement = computed(() => {
  if (!viewport) return { side: 'left' }
  const { width: viewportWidth, height: viewportHeight } = viewport
  const width = Math.min(CARD_WIDTH, viewportWidth.value - 24)
  const rightEdge = props.x + 14 + width
  const side = rightEdge <= viewportWidth.value - 12 ? 'right' : 'left'
  const desiredLeft = side === 'right' ? props.x + 14 : props.x - width - 14
  const left = Math.max(12, Math.min(desiredLeft, viewportWidth.value - width - 12))
  const estimatedHeight = (isSelf.value ? 500 : 560) + (props.contextActions.length ? 116 : 0)
  const top = Math.max(12, Math.min(props.y - 24, viewportHeight.value - estimatedHeight - 12))
  return {
    side,
    style: { left: `${left}px`, top: `${top}px`, maxHeight: `${viewportHeight.value - top - 12}px` }
  }
})

const sexText = computed(() => ({ 0: '男', 1: '女', 2: '' })[Number(profile.value?.sex)] || '')

let returnTarget

function restoreFocus(anchor) {
  const target = anchor?.closest('button, a[href], [tabindex]:not([aria-hidden="true"])') || returnTarget
  if (props.visible || !target?.isConnected || target === document.body) return
  target.focus({ preventScroll: true })
}

function closeCard() {
  // 群管理抽屉会在 close 时清空成员资料，先让备注失焦完成本次编辑。
  const input = remarkInputEl.value
  if (input && input.ownerDocument.activeElement === input) input.blur()
  emit('close')
}

function closeAndRestore() {
  const anchor = props.trigger || returnTarget
  closeCard()
  nextTick(() => restoreFocus(anchor))
}

function onPointerOutside(event) {
  if (avatarPreview.value || document.querySelector('dialog:modal')) return
  const anchor = props.trigger || returnTarget
  const path = event.composedPath()
  if (path.includes(cardEl.value) || path.includes(anchor)) return
  closeCard()
  window.requestAnimationFrame(() => {
    if (document.activeElement === document.body || document.activeElement?.matches('main[tabindex="-1"]')) restoreFocus(anchor)
  })
}
function onKeydown(event) {
  if (event.key !== 'Escape' || event.isComposing || event.keyCode === 229 ||
    avatarPreview.value || document.querySelector('dialog:modal')) return
  event.preventDefault()
  event.stopPropagation()
  closeAndRestore()
}

function disableLeavingCard(card) {
  card.inert = true
}

watch(() => props.visible, async (visible, _, onCleanup) => {
  if (!visible) {
    avatarPreview.value = false
    return
  }
  returnTarget = document.activeElement
  document.addEventListener('pointerdown', onPointerOutside, true)
  document.addEventListener('keydown', onKeydown, true)
  onCleanup(() => {
    document.removeEventListener('pointerdown', onPointerOutside, true)
    document.removeEventListener('keydown', onKeydown, true)
  })
  await nextTick()
  if (props.visible) cardEl.value?.focus({ preventScroll: true })
}, { immediate: true, flush: 'post' })
</script>

<style scoped>
.profile-card { position:fixed;z-index:1100;width:min(288px,calc(100vw - 24px));min-height:0;overflow-x:hidden;overflow-y:auto;background-color:var(--screen-bg-card);background-image:var(--screen-paper-noise);border:1px solid var(--screen-border-hairline);border-radius:14px;box-shadow:0 18px 48px rgba(26,26,26,.18); }
.profile-card.is-elevated { z-index:var(--im-floating-overlay-layer,9100); }
/* 暗黑（Teleport 到 body，不在 .chat-page 收口范围内，单独适配） */
html.dark .profile-card { background:var(--screen-bg-card);border-color:var(--screen-border-color);box-shadow:var(--screen-shadow-elevated); }
.profile-card[data-side='right'] { --profile-direction: -1; }
.profile-card[data-side='left'] { --profile-direction: 1; }
.profile-float-enter-active { transition: opacity var(--motion-float-in) var(--motion-ease); }
.profile-float-leave-active { transition: opacity var(--motion-float-out) var(--motion-ease-out); }
.profile-float-enter-from,.profile-float-leave-to { opacity: 0; }

@media (prefers-reduced-motion: no-preference) {
  .profile-float-enter-active { transition-property: opacity, translate, border-radius; }
  .profile-float-leave-active { transition-property: opacity, translate; }
  .profile-float-enter-from {
    translate: calc(var(--profile-direction) * 6px) 0;
    border-radius: 10px;
  }
  .profile-float-leave-to { translate: calc(var(--profile-direction) * 4px) 0; }
  html[data-portal-theme='tech'] .profile-float-enter-from {
    translate: calc(var(--profile-direction) * 4px) 0;
  }
  html[data-portal-theme='tech'] .profile-float-leave-to { translate: calc(var(--profile-direction) * 2px) 0; }
}
.profile-card__head { display:flex;padding:18px 18px 14px;align-items:center;gap:14px;background:var(--screen-color-primary);color:var(--screen-text-on-primary); }
/* 头像统一可点原图；本人右下角相机角标提示预览中可更换。 */
.profile-card__avatar-btn { position:relative;flex:0 0 auto;padding:0;background:none;border:0;border-radius:50%;cursor:pointer; }
.profile-card__avatar-btn:disabled { cursor:progress; }
.profile-card__avatar-badge { position:absolute;right:-2px;bottom:-2px;display:grid;width:20px;height:20px;place-items:center;color:#fff;background:rgba(26,26,26,.6);border:1px solid rgba(247,244,236,.38);border-radius:50%; }
.profile-card__avatar-btn:hover .profile-card__avatar-badge { background:rgba(26,26,26,.82); }
.app-icon.is-spinning { animation:profile-avatar-spin .8s linear infinite; }
@keyframes profile-avatar-spin { to { transform:rotate(360deg); } }
.profile-card__title { display:grid;grid-template-columns:minmax(0,1fr);gap:4px;min-width:0; }
.profile-card__title strong { overflow:hidden;font-size:17px;text-overflow:ellipsis;white-space:nowrap; }
.profile-card__head .profile-card__title :deep(.im-title) {
  --title-fg: var(--title-dark-fg);
  --title-bg: color-mix(in srgb, rgb(var(--title-rgb)) 18%, #22251f);
  --title-border: rgb(var(--title-rgb) / .65);
}
.profile-card__presence { display:flex;align-items:center;gap:5px;color:inherit;font-size:11px; }
.profile-card__presence i { width:8px;height:8px;background:#737373;border-radius:50%; }
.profile-card__presence i.is-online { background:var(--screen-color-success);box-shadow:0 0 0 3px var(--screen-color-success-soft); }
.profile-card__meta { display:flex;padding:12px 18px 0;align-items:center;gap:7px;flex-wrap:wrap; }
.profile-card__account { overflow:hidden;color:var(--screen-text-secondary);font-size:12px;text-overflow:ellipsis;white-space:nowrap; }
.profile-card__tag { padding:2px 9px;color:var(--screen-color-primary);background:var(--screen-color-primary-soft);border-radius:999px;font-size:10px;font-weight:600; }
.profile-card__moments { display:flex;width:calc(100% - 36px);min-height:54px;margin:12px 18px 0;padding:8px 10px;align-items:center;gap:10px;color:var(--screen-text-primary);background:var(--screen-bg-soft);border:1px solid var(--screen-border-color-light);border-radius:10px;text-align:left;cursor:pointer;transition:border-color var(--screen-transition-fast),transform var(--screen-transition-fast); }
.profile-card__moments:hover { border-color:var(--screen-color-primary);transform:translateY(-1px); }
.profile-card__moments-icon { display:grid;width:32px;height:32px;flex:0 0 auto;place-items:center;color:var(--screen-color-primary);background:var(--screen-color-primary-soft);border-radius:8px; }
.profile-card__moments > span:nth-child(2) { display:grid;min-width:0;flex:1;gap:2px; }
.profile-card__moments strong { font-size:12px; }
.profile-card__moments small { color:var(--screen-text-secondary);font-size:9px; }
.profile-card__moments > .app-icon { color:var(--screen-text-placeholder); }
.profile-card__primary-actions { padding:0 18px 18px; }
.profile-card__primary-actions button:not(.profile-card__invite) { display:flex;width:100%;min-height:36px;align-items:center;justify-content:center;gap:7px;color:var(--screen-text-on-primary);background:var(--screen-color-primary);border:0;border-radius:9px;font-size:12px;font-weight:650;cursor:pointer; }
.profile-card__primary-actions button:hover { filter:brightness(1.08); }
.profile-card__context-actions { --sliding-highlight-background:var(--screen-bg-soft);--sliding-highlight-radius:8px;display:grid;margin:-6px 18px 18px;padding-top:12px;grid-template-columns:repeat(2,minmax(0,1fr));gap:7px;border-top:1px solid var(--screen-border-color-light); }
.profile-card__context-label { grid-column:1/-1;color:var(--screen-text-secondary);font-size:10px;font-weight:700;letter-spacing:.08em; }
.profile-card__context-actions button { min-height:33px;padding:0 8px;color:var(--screen-color-primary);background:color-mix(in srgb,var(--screen-color-primary-soft) 57%,transparent);border:1px solid var(--screen-border-color);border-radius:8px;font-size:11px;font-weight:650;cursor:pointer;transition:border-color var(--screen-transition-fast); }
.profile-card__context-actions button:hover:not(:disabled) { border-color:var(--screen-color-primary); }
.profile-card__context-actions button:disabled { cursor:progress;opacity:.58; }
.profile-card__context-actions button:only-of-type,
.profile-card__context-actions button.is-danger { grid-column:1/-1; }
.profile-card__context-actions button.is-danger { color:var(--screen-color-danger);background:color-mix(in srgb,var(--screen-color-danger) 8%,transparent);border-color:color-mix(in srgb,var(--screen-color-danger) 30%,transparent); }
.profile-card__context-actions button.is-danger:hover:not(:disabled) { border-color:var(--screen-color-danger); }
.profile-card__federation { margin: 12px 18px 0; }
.profile-card__rows { margin:12px 0 0;padding:4px 18px 16px;list-style:none; }
.profile-card__rows li { display:flex;min-height:34px;align-items:center;gap:10px;color:var(--screen-text-regular);border-top:1px solid var(--screen-border-color-light);font-size:12px; }
.profile-card__rows li:first-child { border-top:0; }
.profile-card__rows .app-icon { flex:0 0 auto;color:var(--screen-text-placeholder); }
.profile-card__rows span { overflow-wrap:anywhere; }
/* 本人编辑行（签名/拍一拍用语）与保存按钮 */
.profile-card__edit-row input { flex:1;min-width:0;min-height:28px;padding:0 8px;color:var(--screen-text-primary);background:var(--screen-bg-soft);border:1px solid var(--screen-border-color-light);border-radius:7px;font-size:12px;outline:none; }
.profile-card__edit-row input:focus { border-color:var(--screen-color-primary); }
.profile-card__remark-row { align-items:flex-start !important;padding:9px 0; }
.profile-card__remark-row > .app-icon { margin-top:19px; }
.profile-card__remark-field { display:grid;min-width:0;flex:1;gap:5px; }
.profile-card__remark-head { display:flex;min-height:16px;align-items:center;gap:7px;color:var(--screen-text-secondary);font-size:10px; }
.profile-card__remark-status { margin-left:auto;color:var(--screen-color-primary); }
.profile-card__remark-status.is-error { color:var(--screen-color-danger); }
.profile-card__remark-head button { margin-left:auto;padding:0;color:var(--screen-color-primary);background:none;border:0;font-size:10px;cursor:pointer; }
.profile-card__remark-status + button { margin-left:0; }
.profile-card__remark-head button:disabled { opacity:.55;cursor:default; }
.profile-card__edit-actions { justify-content:flex-end; }
.profile-card__edit-actions button { min-height:28px;padding:0 16px;color:var(--screen-text-on-primary);background:var(--screen-color-primary);border:0;border-radius:14px;font-size:11px;font-weight:600;cursor:pointer; }
.profile-card__edit-actions button:disabled { opacity:.6;cursor:default; }
.profile-card__edit-actions button.is-plain { color:var(--screen-text-secondary);background:transparent;border:1px solid var(--screen-border-color); }
.profile-card__loading { padding:34px 0;color:var(--screen-text-secondary);font-size:12px;text-align:center; }
.profile-card__close { position:absolute;top:10px;right:10px;display:grid;width:28px;height:28px;place-items:center;color:#d4d4d4;background:color-mix(in srgb,var(--screen-bg-card) 14%,transparent);border:0;border-radius:50%;cursor:pointer; }
.profile-card__close:hover { background:color-mix(in srgb,var(--screen-bg-card) 28%,transparent); }
.profile-card__avatar-change { display:flex;min-height:38px;padding:0 17px;align-items:center;gap:7px;color:var(--screen-text-on-primary);background:var(--screen-color-primary);border:1px solid rgba(255,255,255,.18);border-radius:19px;font-size:12px;font-weight:650;cursor:pointer;box-shadow:0 8px 24px rgba(0,0,0,.2); }
.profile-card__avatar-change:disabled { opacity:.65;cursor:progress; }
@media (max-width:560px) {
  .profile-card { inset:0!important;width:100%;max-height:100dvh!important;border:0;border-radius:0; }
  .profile-card__head { min-height:112px;padding-top:calc(22px + var(--vx-safe-top, env(safe-area-inset-top,0px))); }
  .profile-card__close { top:calc(12px + var(--vx-safe-top, env(safe-area-inset-top,0px))); }
}
@media (prefers-reduced-motion:reduce) { .profile-card { animation:none; } }
.profile-card__bot-badge {
  display: inline-flex;
  align-items: center;
  margin-left: 6px;
  padding: 1px 7px;
  border-radius: 999px;
  background: color-mix(in srgb, var(--screen-color-primary) 16%, transparent);
  color: var(--screen-color-primary);
  font-size: 10px;
  font-weight: 700;
  vertical-align: middle;
}
</style>
