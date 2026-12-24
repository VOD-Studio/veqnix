<template>
  <!-- 平台账号绑定：扫码 → 服务端加密保存登录凭据 → 本站只记绑定关系（凭据不出后端） -->
  <section ref="accountPanel" class="music-account">
    <template v-if="account?.bound">
      <img v-if="account.avatarUrl" class="music-account__avatar" :src="imageVariant(account.avatarUrl, 's')" alt="" referrerpolicy="no-referrer" />
      <span v-else class="music-account__avatar music-account__avatar--empty"><AppIcon name="user" :size="20" /></span>
      <div class="music-account__info">
        <div class="music-account__name">
          <strong>{{ account.nickname || (account.providerName + '用户') }}</strong>
          <span v-if="!expired" class="music-account__badge" :class="{ 'is-vip': activeVip }" role="status">
            <AppIcon v-if="activeVip" name="crown" :size="14" />
            {{ membershipLabel }}
          </span>
        </div>
        <small v-if="expired" class="is-warn">登录已失效，请重新扫码绑定</small>
        <small v-else-if="expiryText" class="music-account__expiry" title="北京时间">
          {{ expiryText }} 到期
        </small>
        <small v-else-if="activeVip">平台未提供到期时间</small>
      </div>
      <div class="music-account__actions">
        <button v-if="expired" type="button" class="music-account__btn is-primary" :disabled="busy" @click="startBind">重新扫码</button>
        <button v-else type="button" class="music-account__btn" :disabled="busy" @click="refresh">
          <AppIcon name="refresh" :size="14" />刷新登录
        </button>
        <button type="button" class="music-account__btn is-ghost" :disabled="busy" @click="unbind">解绑</button>
      </div>
    </template>
    <template v-else>
      <ServiceIcon v-if="appPhone" name="music" />
      <span v-else class="music-account__avatar music-account__avatar--empty"><AppIcon name="music" :size="20" /></span>
      <div class="music-account__info">
        <strong>绑定{{ account?.providerName || '音乐平台' }}</strong>
        <small v-if="account && !account.bindable">服务暂未开放账号绑定，可继续搜索和播放免费歌曲</small>
        <small v-else>绑定后可播放会员歌曲、查看每日推荐与我的歌单；未绑定也能搜索和播放免费歌曲</small>
      </div>
      <div class="music-account__actions">
        <button type="button" class="music-account__btn is-primary" :disabled="busy || !account?.bindable" @click="startBind">
          扫码绑定
        </button>
      </div>
    </template>

    <AppModal placement="center" :model-value="Boolean(qr)" :title="(account?.providerName || '音乐平台') + '扫码登录'"
              width="360px" @update:model-value="!$event && closeQr()">
      <div v-if="qr" class="music-qr">
          <div class="music-qr__img" :class="{ 'is-dim': qrState !== 'WAITING' }">
            <img v-if="qrImageSrc" :src="qrImageSrc" :alt="(account?.providerName || '') + '登录二维码'" />
            <a v-else :href="qr.url" target="_blank" rel="noopener">在客户端中打开登录链接</a>
            <button v-if="qrState === 'EXPIRED'" type="button" class="music-qr__reload" :disabled="busy" @click="startBind">
              <AppIcon name="refresh" :size="16" /> 二维码已过期，点击刷新
            </button>
          </div>
          <p class="music-qr__hint">{{ qrMessage }}</p>
          <p class="music-qr__note">打开{{ account?.providerName }}客户端 → 扫一扫。登录凭据仅加密保存在本站服务端，不会出现在页面中。</p>
      </div>
    </AppModal>
  </section>
</template>

<script setup>
import ServiceIcon from '@/screen/shared/ui/ServiceIcon.vue'
import { useAppPhone } from '@/screen/shared/composables/useAppPhone'
import { imageVariant } from '@/utils/imageVariant'
import { computed, nextTick, onBeforeUnmount, ref, watch } from 'vue'
import { useNow } from '@vueuse/core'
import feedback from '@/utils/feedback'
import { ElMessageBox } from 'element-plus'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import {
  checkMusicQrcode,
  createMusicQrcode,
  fetchMusicMembership,
  refreshMusicAccount,
  unbindMusicAccount
} from '@/screen/entities/music/api'
import { resetMusicSource } from '@/screen/features/music-player/musicSource'

const appPhone = useAppPhone()
const props = defineProps({ account: { type: Object, default: null } })
const emit = defineEmits(['update:account'])

const busy = ref(false)
const accountPanel = ref(null)
const qr = ref(null)
const qrState = ref('WAITING')
const qrMessage = ref('')
let pollTimer = null
let bindOrigin = null
let bindRequest = 0

const expired = computed(() => props.account?.status === '2')
const providerCode = computed(() => props.account?.provider)
const membership = ref(null)
const checkingMembership = ref(false)
const now = useNow({ interval: 30000 })
const expiresAt = computed(() => Number(membership.value?.expiresAt) || 0)
const expiryFormat = new Intl.DateTimeFormat('zh-CN', {
  timeZone: 'Asia/Shanghai', year: 'numeric', month: 'long', day: 'numeric',
  hour: '2-digit', minute: '2-digit', hourCycle: 'h23'
})
const expiryText = computed(() => expiresAt.value > 0 ? expiryFormat.format(expiresAt.value) : '')
const activeVip = computed(() => membership.value?.member === true && (!expiresAt.value || expiresAt.value > now.value.getTime()))
const membershipLabel = computed(() => {
  if (checkingMembership.value) return '查询会员中…'
  if (activeVip.value) return 'VIP 会员'
  if (expiryText.value) return '会员已过期'
  return membership.value?.member === false ? '非会员' : '会员状态未知'
})

watch(() => props.account, async (account, _, onCleanup) => {
  membership.value = null
  checkingMembership.value = false
  if (!account?.bound || account.status !== '0') return
  const controller = new AbortController()
  onCleanup(() => controller.abort())
  checkingMembership.value = true
  try {
    const result = await fetchMusicMembership(account.provider, controller.signal)
    if (!controller.signal.aborted && result?.providerUserId === account.providerUserId) membership.value = result
  } catch {
    // 平台暂时不可用时保留绑定信息，不能推断为非会员。
  } finally {
    if (!controller.signal.aborted) checkingMembership.value = false
  }
}, { immediate: true })

const qrImageSrc = computed(() => {
  const image = qr.value?.qrImage
  if (!image) return ''
  return image.startsWith('data:') ? image : `data:image/png;base64,${image}`
})

async function startBind(event) {
  if (busy.value) return
  const request = ++bindRequest
  if (!qr.value) bindOrigin = event?.currentTarget
  busy.value = true
  stopPolling()
  try {
    const ticket = await createMusicQrcode(providerCode.value)
    if (request !== bindRequest) return
    qr.value = ticket
    qrState.value = 'WAITING'
    qrMessage.value = `请使用${props.account?.providerName || ''}客户端扫码`
    pollTimer = setTimeout(poll, 2000)
  } catch (error) {
    if (request !== bindRequest) return
    feedback.error(error.message || '获取二维码失败')
    if (!qr.value) restoreBindFocus()
  } finally {
    if (request === bindRequest) busy.value = false
  }
}

function restoreBindFocus() {
  const origin = bindOrigin
  bindOrigin = null
  nextTick(() => {
    const target = origin?.isConnected && !origin.disabled
      ? origin
      : accountPanel.value?.closest('details')?.querySelector('summary')
    target?.focus({ preventScroll: true })
  })
}

watch(qr, (ticket, previousTicket) => {
  if (!ticket && previousTicket) restoreBindFocus()
}, { flush: 'post' })

async function poll() {
  pollTimer = null
  const ticket = qr.value
  if (!ticket) return
  try {
    const result = await checkMusicQrcode(ticket.key, providerCode.value)
    // 请求在途时关闭/刷新了二维码：旧结果作废，且不能再续一条轮询（否则新旧两条链并行，旧 EXPIRED 会盖掉新码状态）
    if (qr.value !== ticket) return
    qrState.value = result.status
    qrMessage.value = result.message
    if (result.status === 'CONFIRMED') {
      emit('update:account', result.account)
      resetMusicSource()
      feedback.success(`${props.account?.providerName || ''}账号绑定成功`)
      qr.value = null
      return
    }
    if (result.status === 'EXPIRED') return
  } catch (error) {
    if (qr.value !== ticket) return
    // 绑定冲突等业务错误直接终止轮询并提示；网络抖动继续轮询
    if (error.code) {
      feedback.error(error.message)
      qr.value = null
      return
    }
  }
  if (qr.value === ticket) pollTimer = setTimeout(poll, 2000)
}

function stopPolling() {
  if (pollTimer) clearTimeout(pollTimer)
  pollTimer = null
}

function closeQr() {
  bindRequest++
  busy.value = false
  stopPolling()
  qr.value = null
}

async function refresh() {
  busy.value = true
  try {
    const account = await refreshMusicAccount(providerCode.value)
    emit('update:account', account)
    if (account.status === '2') feedback.warning('登录已失效，请重新扫码')
    else feedback.success('已刷新登录态')
  } catch (error) {
    feedback.error(error.message || '刷新失败')
  } finally {
    busy.value = false
  }
}

async function unbind() {
  try {
    await ElMessageBox.confirm(
      `解绑后将无法播放会员歌曲与查看我的歌单，本站保存的${props.account?.providerName || ''}登录态会一并删除。`,
      `解绑${props.account?.providerName || ''}账号`,
      { type: 'warning', confirmButtonText: '解绑', cancelButtonText: '取消' }
    )
  } catch {
    return
  }
  busy.value = true
  try {
    await unbindMusicAccount(providerCode.value)
    emit('update:account', { ...props.account, bound: false, status: null, nickname: null, avatarUrl: null })
    resetMusicSource()
    feedback.success('已解绑')
  } catch (error) {
    feedback.error(error.message || '解绑失败')
  } finally {
    busy.value = false
  }
}

// 置空 qr 而不只是清定时器：在途的轮询请求回来后据此停止，不会在卸载后继续续轮询
onBeforeUnmount(closeQr)
</script>

<style scoped>
.music-account { display:flex;align-items:center;flex-wrap:wrap;gap:12px;padding:8px 0 16px; }
.music-account__avatar { width:46px;height:46px;flex:0 0 auto;border-radius:50%;object-fit:cover; }
.music-account__avatar--empty { display:grid;place-items:center;color:var(--screen-color-cinnabar);background:var(--screen-color-cinnabar-soft); }
.music-account__info { display:grid;min-width:0;flex:1;gap:3px; }
.music-account__name { display:flex;align-items:center;flex-wrap:wrap;gap:4px 8px; }
.music-account__info strong { color:var(--screen-text-primary);font-size:15px;overflow-wrap:anywhere; }
.music-account__badge {
  display: inline-flex;
  align-items: center;
  gap: 4px;
  padding: 2px 7px;
  border-radius: 6px;
  background: var(--screen-bg-soft);
  color: var(--screen-text-secondary);
  font-size: 12px;
  font-weight: 600;
  line-height: 1.5;
}
.music-account__badge.is-vip { color: #754305; background: #ffedc7; }
.music-account__badge.is-vip svg { fill: #edb043; }
.music-account__expiry { font-variant-numeric: tabular-nums; }
.music-account__info small { color:var(--screen-text-secondary);font-size:12px;line-height:1.5; }
.music-account__info small.is-warn { color:var(--screen-color-cinnabar); }
.music-account__actions { display:flex; width:100%; gap:8px; padding-left:58px; flex-wrap:wrap; }
.music-account__btn { display:inline-flex;align-items:center;gap:6px;min-height:40px;padding:0 14px;color:var(--screen-text-primary);background:var(--screen-bg-soft);border:1px solid var(--screen-border-color-light);border-radius:999px;font-size:13px;cursor:pointer; }
.music-account__btn:is(:hover,:focus-visible):not(:disabled) { border-color:var(--portal-accent); }
.music-account__btn.is-primary { color:var(--screen-bg-page);background:var(--screen-text-primary);border-color:transparent; }
.music-account__btn.is-ghost { background:transparent; }
.music-account__btn:disabled { opacity:.55;cursor:not-allowed; }
.music-qr { text-align:center; }
.music-qr__img { position:relative;display:grid;width:min(100%,200px);aspect-ratio:1;margin:0 auto;place-items:center;background:#fff;border-radius:10px; }
.music-qr__img img { width:100%;height:100%;object-fit:contain; }
.music-qr__img.is-dim img { opacity:.25; }
.music-qr__img a { color:#30271c;font-size:13px;text-decoration:underline; }
.music-qr__reload { position:absolute;inset:0;display:flex;align-items:center;justify-content:center;gap:6px;color:#30271c;background:transparent;border:0;font-size:13px;font-weight:700;cursor:pointer; }
html[data-portal-theme='porcelain'] .music-qr__img:has(a) { background: var(--portal-soft); }
html[data-portal-theme='porcelain'] .music-qr__img a { color: var(--portal-ember); }
html[data-portal-theme='porcelain'] .music-qr__reload {
  color: var(--portal-text);
  background: color-mix(in srgb, var(--portal-surface) 92%, transparent);
  border-radius: inherit;
}
html[data-portal-theme='porcelain'] .music-qr__reload:hover:not(:disabled) {
  background: color-mix(in srgb, var(--portal-soft) 92%, transparent);
}
html[data-portal-theme='porcelain'] .music-qr__reload:focus-visible {
  outline: 2px solid var(--portal-accent);
  outline-offset: -2px;
}
.music-qr__hint { margin:14px 0 6px;color:var(--screen-text-primary);font-size:13px; }
.music-qr__note { margin:0;color:var(--screen-text-secondary);font-size:11px;line-height:1.6; }
</style>
