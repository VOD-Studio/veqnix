<template>
  <div class="profile-page" :class="{ 'is-detail': phoneDetail && !yundu }">
    <section class="profile-hero">
      <div class="profile-hero__inner">
        <YunduArt v-if="yundu" scene="crane" class="yd-profile-cranes" />
        <div class="profile-hero__avatar" data-fx-art>
          <button type="button" class="profile-hero__avatar-view" aria-label="查看头像" @click="openAvatarViewer">
            <AppAvatar :name="profile.nickName || auth.displayName" :src="profile.avatar || auth.userInfo?.avatar || ''" :size="88" />
            <span v-if="yundu" class="yd-profile-edit"><AppIcon name="edit" :size="14" /></span>
          </button>
          <input ref="fileInput" type="file" accept="image/jpeg,image/png,image/webp" hidden @change="selectAvatar" />
        </div>
        <div class="profile-hero__copy">
          <h1>{{ profile.nickName || auth.displayName || '平台用户' }}</h1>
          <p v-if="yundu && imProfile.signature" class="yd-profile-signature">{{ imProfile.signature }}</p>
          <span v-if="appPhone">{{ profile.userName }}<br />{{ profile.email || '未绑定邮箱' }}</span>
          <span v-else>{{ profile.userName }} · {{ profile.email || '未绑定邮箱' }}</span>
        </div>
        <router-link v-if="inApp && phone && auth.userInfo?.userId" class="android-moments" :to="`/moments/${auth.userInfo.userId}`">
          我的动态 <AppIcon name="chevron-right" :size="16" />
        </router-link>
        <div class="profile-hero__side">
          <router-link v-if="yundu && auth.userInfo?.userId" class="yd-profile-moments" :to="`/moments/${auth.userInfo.userId}`">
            <AppIcon name="calendar" :size="17" /> 我的动态
          </router-link>
          <router-link
            v-if="auth.isSuperAdmin && !inApp" class="profile-hero__admin" to="/admin"
            title="进入平台后台管理"
          >
            <i class="fa-solid fa-gauge-high" aria-hidden="true"></i> 后台管理
          </router-link>
          <button v-if="!yundu" class="profile-hero__logout" type="button" :disabled="signingOut" @click="requestLogout">
            <AppIcon v-if="appPhone" name="logout" :size="18" />
            <i v-else class="fa-solid fa-arrow-right-from-bracket" aria-hidden="true"></i>
            {{ signingOut ? '正在退出…' : '退出登录' }}
          </button>
        </div>
      </div>
    </section>

    <div class="profile-page__body">
      <button v-if="phoneDetail && !yundu" type="button" class="profile-page__back" aria-label="返回我的" @click="closeDetail">
        <AppIcon v-if="appPhone" name="arrow-left" :size="22" />
        <i v-else class="fa-solid fa-arrow-left" aria-hidden="true"></i>{{ tabs.find(t => t.key === activeTab)?.label }}
      </button>
      <nav v-else class="profile-tabs" aria-label="个人中心导航" v-sliding-highlight="pressedButtonHighlight">
        <button v-for="(tab, index) in tabs" :key="tab.key" :style="appPhone ? { '--profile-index': index } : undefined" type="button" :class="{ 'is-active': (yundu || !phone) && activeTab === tab.key }"
                :aria-pressed="phone && !yundu ? undefined : activeTab === tab.key" :data-profile-tab="tab.key" @click="selectTab(tab.key)">
          <ListBadgeIcon v-if="appPhone" :name="tab.key" />
          <AppIcon v-else-if="yundu" :name="tab.glyph" :size="18" />
          <CloudGlyph v-else-if="theme.isCloud" :name="tab.glyph" :size="28" />
          <i v-else :class="`fa-solid ${tab.icon}`" aria-hidden="true"></i>{{ tab.label }}
          <AppIcon v-if="appPhone" name="chevron-right" :size="17" />
          <i v-else-if="phone && !yundu" class="fa-solid fa-chevron-right" aria-hidden="true"></i>
        </button>
        <button v-if="yundu && !phone" class="yd-profile-logout" type="button" :disabled="signingOut" @click="requestLogout">
          <AppIcon name="logout" :size="18" />{{ signingOut ? '正在退出…' : '退出登录' }}
        </button>
        <button v-if="inApp" type="button" class="profile-update" :style="appPhone ? { '--profile-index': tabs.length } : undefined" @click="checkUpdate">
          <ListBadgeIcon v-if="appPhone" name="update" />
          <i v-else class="fa-solid fa-arrows-rotate" aria-hidden="true"></i>检查更新
          <small v-if="appVersion">v{{ appVersion }}</small>
          <AppIcon v-if="appPhone" name="chevron-right" :size="17" />
          <i v-else-if="phone" class="fa-solid fa-chevron-right" aria-hidden="true"></i>
        </button>
      </nav>

      <div v-show="yundu || !phone || phoneDetail" class="profile-content">
        <section v-if="loading && activeTab === 'profile'" class="profile-panel" aria-label="正在加载个人资料">
          <SkeletonBlock height="28px" width="36%" /><SkeletonBlock height="52px" /><SkeletonBlock height="52px" /><SkeletonBlock height="52px" />
        </section>

        <section v-else-if="activeTab === 'profile'" class="profile-panel">
          <header><h2>个人资料</h2><InkSeal v-if="yundu" text="我" :size="27" /></header>
          <WelcomeGuideBubble v-if="profileGuide && guideStage !== 'security'" title="修改个人资料" hint-id="profile-guide-edit-hint"
                              hint="这里可以修改昵称、性别和个性签名。需要添加邮箱、密码或管理第三方登录时，可以前往账户安全。"
                              @dismiss="dismissProfileGuide">
            <button type="button" class="profile-guide__next" @click="editGuidedProfile">开始编辑</button>
            <button v-if="guideStage === 'profile'" type="button" class="profile-guide__next" @click="selectTab('security')">去账户安全</button>
          </WelcomeGuideBubble>
          <form class="profile-form" @submit.prevent="saveProfile">
            <div class="profile-form__grid">
              <label><span>登录账号</span><input :value="profile.userName" disabled /></label>
              <label><span>姓名或昵称</span><input ref="nickNameInput" v-model.trim="profile.nickName" maxlength="30" autocomplete="name" /></label>
              <label><span>手机号码</span><input v-model.trim="profile.phonenumber" type="tel" maxlength="11" inputmode="numeric" autocomplete="tel" /></label>
              <div class="profile-form__choice-field">
                <span>性别</span>
                <div class="profile-form__choices" role="group" aria-label="性别" v-sliding-highlight="pressedButtonHighlight">
                  <button v-for="item in sexes" :key="item.value" type="button" :aria-pressed="profile.sex === item.value" @click="profile.sex = item.value">{{ item.label }}</button>
                </div>
              </div>
              <label><span>个性签名<span v-if="!phone">（聊天资料卡展示）</span></span><input v-model.trim="imProfile.signature" maxlength="200" placeholder="设置你的个性签名" /></label>
              <label><span>拍一拍用语<span v-if="!phone">（聊天"拍一拍"展示）</span></span><input v-model.trim="imProfile.patSuffix" maxlength="50" :placeholder="phone ? '如：的肩膀' : '如：的肩膀（留空使用默认话术）'" /></label>
            </div>
            <p v-if="profileError" class="profile-alert is-error"><AppIcon v-if="appPhone" name="warning" /><i v-else class="fa-solid fa-circle-exclamation"></i>{{ profileError }}</p>
            <footer><AppButton native-type="submit" :loading="savingProfile"><AppIcon v-if="appPhone" name="check" /><i v-else class="fa-solid fa-floppy-disk"></i> 保存资料</AppButton></footer>
          </form>

        </section>

        <section v-else-if="activeTab === 'security'" class="profile-panel profile-panel--security" aria-labelledby="account-security-title">
          <header><h2 id="account-security-title">登录方式</h2><InkSeal v-if="yundu" text="安" :size="27" /></header>
          <WelcomeGuideBubble v-if="profileGuide && guideStage === 'security'" title="补充登录方式"
                              hint-id="profile-guide-security-hint"
                              hint="可以在这里验证常用邮箱、自愿设置密码，或管理已绑定的第三方账号。"
                              @dismiss="dismissProfileGuide">
            <button type="button" class="profile-guide__next" @click="dismissProfileGuide">我知道了</button>
          </WelcomeGuideBubble>
          <AccountSecurity @profile-changed="refreshCredentials" />
          <LoginDevices />
        </section>

        <section v-else-if="activeTab === 'notifications' && desktopAlerts" class="profile-panel">
          <DesktopNotifications />
        </section>

        <section v-else-if="activeTab === 'notifications' && inApp" class="profile-panel">
          <AppNotifications />
        </section>

        <section v-else-if="activeTab === 'updates'" class="profile-panel" aria-labelledby="release-history-title">
          <header>
            <div><p>版本札记</p><h2 id="release-history-title">更新日志</h2></div>
            <span class="release-history__current">当前版本 v{{ release.currentVersion || '—' }}</span>
          </header>
          <div v-if="release.loading && !release.loaded" class="release-history__loading" aria-label="正在加载更新日志" role="status">
            <SkeletonBlock height="26px" width="36%" /><SkeletonBlock height="52px" />
          </div>
          <div v-else-if="release.error && !release.loaded" class="release-history__status">
            <p role="alert">更新日志暂时无法加载。</p>
            <AppButton type="plain" @click="release.load({ force: true })">重新加载</AppButton>
          </div>
          <p v-else-if="!release.notes.length" class="release-history__status">还没有更新记录，下一次发布会出现在这里。</p>
          <ol v-else class="release-history__list" aria-label="历史版本">
            <li v-for="note in release.notes" :key="note.version" class="release-history__entry"
                :class="{ 'release-history__entry--current': note.version === release.currentVersion }">
              <article class="release-history__article">
                <div class="release-history__meta">
                  <strong class="release-history__version">v{{ note.version }}</strong>
                  <time v-if="note.releasedAt" :datetime="releaseDateTime(note.releasedAt)">{{ releaseDateTime(note.releasedAt) }}</time>
                  <span v-if="note.version === release.currentVersion" class="release-history__badge release-history__badge--current">当前</span>
                  <span v-if="!note.read" class="release-history__badge release-history__badge--new">新</span>
                </div>
                <h3 class="release-history__title">{{ note.title || `v${note.version}` }}</h3>
                <ReleaseNoteBody :note="note" compact />
              </article>
            </li>
          </ol>
        </section>

        <section v-else class="profile-panel">
          <header v-if="yundu"><h2>我的服务</h2><InkSeal text="用" :size="27" /></header>
          <header v-else><div><p>云端服务</p><h2>你的常用功能</h2></div><span>一个账号，统一访问</span></header>
          <div class="service-grid" v-sliding-highlight="{ items: 'a' }">
            <router-link v-for="entry in entries" :key="entry.title" :to="entry.to">
              <ServiceIcon v-if="appPhone && serviceIcons[entry.to]" :name="serviceIcons[entry.to]" />
              <AppIcon v-else-if="appPhone" name="message" variant="duotone" :size="30" />
              <YunduArt v-else-if="yundu" :mark="serviceMarks[entry.glyph] || 'book'" class="yd-service-mark" />
              <CloudGlyph v-else-if="theme.isCloud" :name="entry.glyph" :size="38" />
              <i v-else :class="`fa-solid ${entry.icon}`" aria-hidden="true"></i>
              <span>
                <strong>
                  {{ entry.title }}
                  <b v-if="entry.unread && im.unreadTotal" class="service-grid__unread">
                    {{ im.unreadTotal > 99 ? '99+' : im.unreadTotal }}
                  </b>
                </strong>
                <small>{{ entry.desc }}</small>
              </span>
              <AppIcon v-if="appPhone" name="chevron-right" :size="17" />
              <i v-else class="fa-solid fa-arrow-right"></i>
            </router-link>
            <router-link v-if="!inApp" to="/admin">
              <YunduArt v-if="yundu" mark="scroll" class="yd-service-mark" />
              <i v-else class="fa-solid fa-gauge-high" aria-hidden="true"></i>
              <span><strong>后台管理</strong><small>平台控制台</small></span>
              <i class="fa-solid fa-arrow-right"></i>
            </router-link>
          </div>
        </section>
        <FederationProfile v-if="!loading && activeTab === 'profile' && (yundu || !phone || phoneDetail)" settings />
        <button v-if="yundu && phone" class="yd-profile-logout" type="button" :disabled="signingOut" @click="requestLogout">
          <AppIcon name="logout" :size="18" />{{ signingOut ? '正在退出…' : '退出登录' }}
        </button>
      </div>
    </div>

    <ImageLightbox preview-size="s" :visible="avatarPreview" :urls="currentAvatarUrl ? [currentAvatarUrl] : []"
                   alt="我的头像" @close="avatarPreview = false">
      <template #actions>
        <button type="button" class="profile-avatar-change" :disabled="avatarUploading" @click="pickAvatar">
          <AppIcon v-if="appPhone" :name="avatarUploading ? 'clock' : 'camera'" />
          <i v-else :class="avatarUploading ? 'fa-solid fa-spinner fa-spin' : 'fa-solid fa-camera'" aria-hidden="true"></i>
          {{ avatarUploading ? '上传中…' : '更换头像' }}
        </button>
      </template>
    </ImageLightbox>

    <AppConfirm :state="confirmState" @settle="settle" />
  </div>
</template>

<script setup>
import DesktopNotifications from '@/screen/features/im/DesktopNotifications.vue'
import { desktopAlerts } from '@/screen/features/im/notify'
import FederationProfile from '@/screen/features/im/FederationProfile.vue'
import { appVersion, checkUpdate, inApp } from '@/screen/shared/native'
import AppNotifications from '@/screen/features/im/AppNotifications.vue'
import { mobileNotifications as alerts } from '@/screen/features/im/mobileNotifications'
import feedback from '@/utils/feedback'
import { computed, onMounted, reactive, ref, watch } from 'vue'
import { useMediaQuery } from '@vueuse/core'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useReleaseStore } from '@/screen/app/store/release'
import { logout } from '@/screen/entities/auth/api'
import { fetchProfile, updateProfile, uploadAvatar } from '@/screen/entities/user/api'
import { fetchImUserProfile, updateImUserProfile } from '@/screen/entities/im/api'
import { squareCropAvatar } from '@/screen/shared/media/avatarCrop'
import { resolveAvatarUrl } from '@/screen/shared/media/avatarUrl'
import AccountSecurity from '@/screen/features/user-auth/AccountSecurity.vue'
import LoginDevices from '@/screen/features/user-auth/LoginDevices.vue'
import WelcomeGuideBubble from '@/screen/features/user-auth/WelcomeGuideBubble.vue'
import { useProfileGuide } from '@/screen/features/user-auth/profileGuide'
import ReleaseNoteBody from '@/screen/features/release/ReleaseNoteBody.vue'
import CloudGlyph from '@/screen/widgets/CloudGlyph.vue'
import { useThemeStore } from '@/screen/app/store/theme'
import { useYundu } from '@/screen/shared/theme/yundu'
import YunduArt from '@/screen/widgets/ink/YunduArt.vue'
import InkSeal from '@/screen/widgets/ink/InkSeal.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import ListBadgeIcon from '@/screen/shared/ui/ListBadgeIcon.vue'
import ServiceIcon from '@/screen/shared/ui/ServiceIcon.vue'
import { phoneServices } from '@/screen/shared/data/mobileNav'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import ImageLightbox from '@/screen/shared/ui/ImageLightbox.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
import { vSlidingHighlight } from '@/shared/motion/slidingHighlight'

function releaseDateTime(value) {
  const raw = String(value || '').trim()
  return /^\d{4}-\d{2}-\d{2}$/.test(raw) ? `${raw} 00:00:00` : raw
}

const pressedButtonHighlight = { items: 'button', selected: 'button[aria-pressed="true"]' }

const router = useRouter()
const route = useRoute()
const theme = useThemeStore()
const yundu = useYundu()
const serviceMarks = { ai: 'brush', mail: 'letter', chat: 'boat', book: 'book', compass: 'form', jobs: 'case', pencil: 'hall' }
const auth = useAuthStore()
const im = useImStore()
const release = useReleaseStore()
const loading = ref(true)
const savingProfile = ref(false)
const signingOut = ref(false)
const avatarUploading = ref(false)
const avatarPreview = ref(false)
const profileError = ref('')
const fileInput = ref(null)
const nickNameInput = ref(null)
const { active: profileGuide, stage: guideStage, beginProfile, openSecurity, dismiss: dismissProfileGuide } = useProfileGuide()

function editGuidedProfile() {
  beginProfile()
  nickNameInput.value?.focus()
}
const profile = reactive({ userName: '', nickName: '', email: '', phonenumber: '', sex: '2', avatar: '' })
const currentAvatarUrl = computed(() => resolveAvatarUrl(profile.avatar || auth.userInfo?.avatar || ''))
/** IM 侧资料（个性签名/拍一拍用语，23 号脚本）：与平台资料分开存取，保存时一并提交 */
const imProfile = reactive({ signature: '', patSuffix: '' })

const tabs = computed(() => [
  { key: 'profile', label: '个人资料', icon: 'fa-user-pen', glyph: 'user' },
  { key: 'security', label: '账户安全', icon: 'fa-lock', glyph: 'lock' },
  ...(desktopAlerts.value || (inApp && alerts.supported) ? [{ key: 'notifications', label: '消息通知', icon: 'fa-bell', glyph: 'bell' }] : []),
  { key: 'updates', label: '更新日志', icon: 'fa-clock-rotate-left', glyph: 'calendar' },
  { key: 'services', label: '我的服务', icon: 'fa-grip', glyph: 'grid' }
])
const activeTab = computed(() => tabs.value.find(({ key }) => key === route.query.tab)?.key || 'profile')

const phone = useMediaQuery('(max-width: 767px)')
const appPhone = computed(() => inApp && phone.value)
const serviceIcons = Object.fromEntries(phoneServices.map(item => [item.path, item.icon]))
const phoneDetail = computed(() => phone.value && (profileGuide.value || tabs.value.some(t => t.key === route.query.tab)))

function closeDetail() {
  if (profileGuide.value) dismissProfileGuide()
  if (route.query.tab && history.state?.back === '/me') router.back()
  else router.replace({ name: 'UserCenter' })
}

function selectTab(tab) {
  if (route.query.tab === tab) return
  const query = { ...route.query, tab }
  delete query.method
  delete query.qq
  delete query.google
  if (phone.value && !phoneDetail.value) router.push({ query })
  else router.replace({ query })
}

watch([activeTab, () => auth.userInfo, profileGuide], ([tab, user]) => {
  if (tab === 'security' && user) openSecurity()
  if (tab === 'updates' && user) release.load()
}, { immediate: true })

const sexes = [{ value: '0', label: '男' }, { value: '1', label: '女' }, { value: '2', label: '未设置' }]
const entries = [
  { icon: 'fa-wand-magic-sparkles', glyph: 'ai', title: '智能助手', desc: '查询和维护个人数据', to: '/assistant' },
  { icon: 'fa-envelope-open-text', glyph: 'mail', title: '邮件订阅', desc: '天气提醒与邮件设置', to: '/subscribe' },
  { icon: 'fa-comments', glyph: 'chat', title: '我的消息', desc: '查看聊天与未读消息', to: '/chat', unread: true },
  { icon: 'fa-address-card', glyph: 'book', title: '我的简历', desc: '维护职业经历与技能资料', to: '/my-resumes' },
  { icon: 'fa-file-circle-check', glyph: 'compass', title: '流程查询', desc: '跟踪简历筛选状态', to: '/progress' },
  { icon: 'fa-briefcase', glyph: 'jobs', title: '机会刊', desc: '浏览平台开放机会', to: '/jobs' },
  { icon: 'fa-user-tie', glyph: 'pencil', title: '招聘工作台', desc: '面试官工作台（无招聘权限仅可查看）', to: '/hr' }
].filter(entry => !inApp || entry.to !== '/hr')
// 后台管理入口：前端合并后为同应用站内跳转（/admin），与管理端共用同一登录态
const { confirmState, confirm, settle } = useConfirm()

async function requestLogout() {
  if (signingOut.value) return
  const confirmed = await confirm({
    title: '退出登录',
    message: '确定退出当前账号吗？',
    danger: true,
    confirmText: '退出'
  })
  if (!confirmed) return
  signingOut.value = true
  try {
    await logout()
  } catch { /* 连接不可用时仍结束本地会话。 */ }
  finally {
    auth.logout()
  }
  await router.replace({ name: 'UserLogin' })
  signingOut.value = false
}

function validateProfile() {
  if (!profile.nickName || profile.nickName.length > 30) return '姓名或昵称长度应为 1-30 个字符'
  if (profile.phonenumber && !/^1[3-9]\d{9}$/.test(profile.phonenumber)) return '手机号码格式不正确'
  return ''
}

async function load() {
  loading.value = true
  try {
    const user = await fetchProfile()
    Object.assign(profile, user || {})
    // IM 侧资料（签名/拍一拍用语）单独走 IM 接口；失败不阻塞页面，仅留空
    try {
      const imUser = await fetchImUserProfile(auth.userInfo?.userId)
      Object.assign(imProfile, { signature: imUser?.signature || '', patSuffix: imUser?.patSuffix || '' })
    } catch { /* IM 资料加载失败按空值处理 */ }
  } catch (error) { profileError.value = error.message || '个人资料加载失败' }
  finally { loading.value = false }
}

async function saveProfile() {
  profileError.value = validateProfile()
  if (profileError.value) return
  savingProfile.value = true
  try {
    await updateProfile({ nickName: profile.nickName, phonenumber: profile.phonenumber, sex: profile.sex })
    // 签名/拍一拍用语走 IM 接口（同一次"保存资料"一并提交）
    await updateImUserProfile({ signature: imProfile.signature, patSuffix: imProfile.patSuffix })
    await auth.fetchUser()
    await load()
    feedback.success('个人资料已保存')
  } catch (error) { feedback.error(error.message || '保存失败，请重试') }
  finally { savingProfile.value = false }
}

async function refreshCredentials() {
  try {
    await auth.fetchUser()
    profile.email = auth.userInfo?.email || ''
  } catch {
    // 账户安全列表已刷新，顶部资料摘要在下次读取个人资料时重试。
  }
}

function pickAvatar() {
  fileInput.value?.click()
}

function openAvatarViewer() {
  if (currentAvatarUrl.value) avatarPreview.value = true
  else pickAvatar()
}

async function selectAvatar(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  if (!['image/jpeg', 'image/png', 'image/webp'].includes(file.type)) { feedback.warning('请上传 jpg、png 或 webp 图片'); return }
  if (file.size > 10 * 1024 * 1024) { feedback.warning('头像大小不能超过 10MB'); return }
  avatarUploading.value = true; profileError.value = ''
  try {
    const cropped = await squareCropAvatar(file)
    const result = await uploadAvatar(cropped)
    profile.avatar = result?.imgUrl || profile.avatar
    await auth.fetchUser()
    feedback.success('头像已自动裁剪并更新')
    avatarPreview.value = false
  } catch (error) { feedback.error(error.message || '头像上传失败') }
  finally { avatarUploading.value = false }
}

onMounted(load)
</script>

<style scoped>
.profile-page {
  min-height: calc(100vh - var(--screen-nav-height));
  min-height: calc(100dvh - var(--screen-nav-height));
  background: var(--screen-bg-page);
}

.profile-hero {
  color: var(--screen-text-primary);
  background: var(--portal-bg);
  border-bottom: 1px solid var(--portal-hairline);
}

.profile-hero__inner {
  display: flex;
  width: min(100% - 40px, 980px);
  min-height: 174px;
  margin: 0 auto;
  padding: 28px 0;
  align-items: center;
  gap: 22px;
}

.profile-hero__avatar {
  position: relative;
  flex: 0 0 auto;
}

.profile-hero__avatar :deep(.app-avatar) {
  border: 3px solid var(--portal-surface);
}

.profile-hero__avatar-view {
  position: relative;
  display: grid;
  place-items: center;
  border-radius: 50%;
  cursor: zoom-in;
}

.profile-hero__avatar-view::after {
  position: absolute;
  inset: -6px;
  border: 1px solid currentColor;
  border-radius: 50%;
  color: var(--portal-accent);
  content: '';
  opacity: 0;
  pointer-events: none;
}

.profile-hero__avatar-view:is(:focus-visible, :active)::after {
  opacity: .85;
}

.profile-avatar-change { display:flex;min-height:38px;padding:0 17px;align-items:center;gap:7px;color:var(--screen-text-on-primary);background:var(--screen-color-primary);border:1px solid rgba(255,255,255,.18);border-radius:19px;font-size:12px;font-weight:650;cursor:pointer;box-shadow:0 8px 24px rgba(0,0,0,.2); }
.profile-avatar-change:disabled { opacity:.65;cursor:progress; }
@media (max-width: 767px) {
  html.portal-shell[data-app-input] .profile-avatar-change {
    min-height: 44px;
    font-size: 14px;
    border-radius: 22px;
    background: var(--glass-primary);
    box-shadow: var(--glass-primary-shadow);
    color: var(--onbrand);
  }
}

.profile-hero__copy {
  min-width: 0;
  flex: 1;
}

.profile-hero__copy p {
  color: var(--screen-color-primary);
  font-size: 11px;
  font-weight: 700;
  letter-spacing: 1.5px;
}

.profile-hero__copy h1 {
  margin-top: 4px;
  overflow: hidden;
  font-family: var(--screen-font-serif);
  font-size: clamp(27px, 5vw, 42px);
  color: var(--screen-text-primary);
  text-overflow: ellipsis;
  white-space: nowrap;
}

.profile-hero__copy span {
  display: block;
  margin-top: 6px;
  color: var(--screen-text-secondary);
  font-size: 13px;
  overflow-wrap: anywhere;
}

.profile-hero__side {
  display: flex;
  flex: 0 0 auto;
  flex-direction: column;
  align-items: stretch;
  gap: 8px;
}

.profile-hero__admin {
  display: inline-flex;
  min-height: 44px;
  padding: 0 16px;
  align-items: center;
  justify-content: center;
  gap: 7px;
  color: var(--portal-on-primary);
  background: var(--screen-color-primary);
  border-radius: 999px;
  font-size: 12px;
  font-weight: 600;
  transition: background var(--screen-transition-fast), transform var(--screen-transition-fast);
}

.profile-hero__admin:hover {
  background: var(--screen-color-primary-hover);
}

.profile-hero__logout {
  display: inline-flex;
  min-height: 44px;
  padding: 0 16px;
  align-items: center;
  justify-content: center;
  gap: 7px;
  color: var(--screen-text-regular);
  background: var(--screen-bg-card);
  border: 1px solid var(--screen-border-color);
  border-radius: 999px;
  font-size: 12px;
  font-weight: 500;
  transition: color var(--screen-transition-fast), border-color var(--screen-transition-fast);
}

.profile-hero__logout:hover:not(:disabled) {
  color: var(--screen-color-danger);
  border-color: var(--screen-color-danger);
}

.profile-hero__logout:disabled {
  opacity: .65;
  cursor: wait;
}

.profile-page__body {
  display: grid;
  width: min(100% - 40px, 980px);
  margin: 0 auto;
  padding: 24px 0 54px;
  gap: 20px;
}

.profile-tabs {
  --sliding-highlight-background: color-mix(in srgb, var(--portal-accent) 8%, transparent);
  --sliding-highlight-radius: 999px;
  --sliding-selected-background:
    linear-gradient(var(--portal-accent), var(--portal-accent)) center bottom 2px / calc(100% - 28px) 2px no-repeat,
    var(--portal-surface);
  --sliding-selected-radius: 999px;
  display: flex;
  padding: 4px;
  gap: 4px;
  overflow-x: auto;
  background: var(--portal-soft);
  border: 1px solid var(--portal-hairline);
  border-radius: var(--screen-radius-md);
}

.profile-tabs button {
  display: inline-flex;
  min-width: max-content;
  min-height: 44px;
  padding: 0 12px;
  flex: 1;
  align-items: center;
  justify-content: center;
  gap: 8px;
  color: var(--screen-text-secondary);
  border-radius: 999px;
  font-size: 13px;
  font-weight: 500;
}

.profile-tabs button:hover {
  color: var(--screen-text-primary);
}

.profile-update small { color: var(--portal-muted); font-size: 12px; font-variant-numeric: tabular-nums; }
.profile-update:focus-visible { outline: 2px solid var(--portal-accent); outline-offset: -2px; }

.profile-tabs button.is-active {
  color: var(--portal-text);
  font-weight: 600;
}

.profile-content {
  min-width: 0;
}

.profile-panel {
  display: grid;
  gap: 20px;
  padding: 12px 0 28px;
  border-block-end: 1px solid var(--portal-hairline);
}

.profile-panel > header {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  padding-bottom: 18px;
  border-bottom: 1px solid var(--screen-border-color-light);
}

.profile-panel > header p {
  color: var(--screen-color-primary);
  font-size: 10px;
  font-weight: 700;
  letter-spacing: 1.5px;
}

.profile-panel > header h2 {
  margin-top: 4px;
  font-family: var(--screen-font-serif);
  font-size: clamp(22px, 3vw, 30px);
  color: var(--screen-text-primary);
}

.profile-panel > header > span {
  color: var(--screen-text-secondary);
  font-size: 12px;
}

.profile-panel--security > header {
  padding-block-end: 0;
  border-block-end: 0;
}

.release-history__current,
.release-history__meta {
  font-family: var(--screen-font-numeric);
  font-variant-numeric: tabular-nums;
  font-size: var(--screen-font-xs);
  letter-spacing: .06em;
}

.release-history__list {
  --release-history-indent: 20px;
  margin: 0;
  padding: 0 0 0 var(--release-history-indent);
  list-style: none;
}

.release-history__entry {
  position: relative;
  padding: 0 0 24px 20px;
  border-inline-start: 1px solid var(--screen-border-color);
}

.release-history__entry:last-child { padding-bottom: 0; }

.release-history__entry::before {
  position: absolute;
  inset-block-start: 6px;
  inset-inline-start: -5px;
  width: 9px;
  height: 9px;
  border: 1px solid var(--screen-text-secondary);
  border-radius: 50%;
  background: var(--screen-bg-page);
  content: '';
}

.release-history__entry--current::before {
  border-color: var(--screen-color-cinnabar);
  background: var(--screen-color-cinnabar);
}

.release-history__entry + .release-history__entry .release-history__article {
  padding-block-start: 18px;
  border-block-start: 1px solid var(--screen-border-color-light);
}

.release-history__entry + .release-history__entry::before { inset-block-start: 25px; }

.release-history__meta { display: flex; flex-wrap: wrap; align-items: center; gap: 6px 10px; color: var(--screen-text-secondary); }
.release-history__version { color: var(--screen-text-primary); font-size: var(--screen-font-sm); }

.release-history__badge {
  padding: 0 5px;
  border: 1px solid var(--screen-color-cinnabar);
  border-radius: var(--screen-radius-xs);
  color: var(--screen-color-cinnabar);
  font-weight: 650;
  letter-spacing: 0;
}

.release-history__badge--new { color: var(--screen-text-on-primary); background: var(--screen-color-cinnabar); }

.release-history__title {
  margin: 10px 0 6px;
  color: var(--screen-text-primary);
  font: 600 var(--screen-font-lg)/1.4 var(--screen-font-serif);
  overflow-wrap: anywhere;
}

.release-history__status { display: flex; flex-wrap: wrap; align-items: center; gap: 12px; color: var(--screen-text-secondary); }
.release-history__loading { display: grid; gap: 12px; }

.profile-form {
  display: grid;
  gap: 20px;
}

.profile-form__grid {
  display: grid;
  gap: 18px;
}

.profile-form :is(label, .profile-form__choice-field) {
  display: grid;
  min-width: 0;
  gap: 6px;
}

.profile-form :is(label, .profile-form__choice-field) > span {
  color: var(--screen-text-regular);
  font-size: 12px;
  font-weight: 600;
}

.profile-form input,
.profile-form select {
  width: 100%;
  min-height: 44px;
  padding: 0 12px;
  color: var(--screen-text-primary);
  background: var(--portal-soft);
  border: 1px solid transparent;
  border-radius: var(--screen-radius-sm);
  outline: 0;
  transition: border-color var(--screen-transition-fast), box-shadow var(--screen-transition-fast);
}

.profile-form input:focus,
.profile-form select:focus {
  border-color: var(--portal-accent);
  box-shadow: none;
}

.profile-form input:disabled {
  color: var(--screen-text-secondary);
  background: var(--screen-bg-soft);
}

.profile-form__choices {
  --sliding-highlight-background: var(--portal-soft);
  --sliding-highlight-radius: var(--screen-radius-sm);
  --sliding-selected-background: var(--screen-color-primary-soft);
  --sliding-selected-radius: var(--screen-radius-sm);
  --sliding-selected-shadow: inset 0 0 0 1px var(--screen-color-primary);
  display: grid;
  grid-template-columns: repeat(3, 1fr);
  gap: 6px;
}

.profile-form__choices button {
  min-height: 44px;
  color: var(--screen-text-regular);
  background: transparent;
  border: 1px solid var(--portal-hairline);
  border-radius: var(--screen-radius-sm);
  cursor: pointer;
}

.profile-form__choices button[aria-pressed='true'] {
  color: var(--screen-color-primary);
  font-weight: 600;
}

.profile-form footer {
  display: flex;
  justify-content: flex-end;
  padding-top: 6px;
}

.profile-alert {
  display: flex;
  padding: 10px 14px;
  align-items: center;
  gap: 8px;
  border-radius: var(--screen-radius-sm);
  font-size: 12px;
}

.profile-alert.is-error {
  color: var(--screen-color-danger);
  background: var(--screen-color-danger-soft);
}

.service-grid {
  --sliding-highlight-background: var(--portal-soft);
  --sliding-highlight-radius: var(--screen-radius-sm);
  display: grid;
  gap: 12px;
}

.service-grid a {
  display: grid;
  grid-template-columns: 40px minmax(0, 1fr) 18px;
  min-height: 66px;
  padding: 12px;
  align-items: center;
  gap: 12px;
  color: var(--screen-text-primary);
  border: 1px solid var(--screen-border-color-light);
  border-radius: var(--screen-radius-sm);
  transition: border-color var(--screen-transition-fast);
}

.service-grid a:hover {
  border-color: var(--screen-color-primary);
}

.service-grid a > i:first-child {
  display: grid;
  width: 40px;
  height: 40px;
  place-items: center;
  color: var(--screen-color-primary);
  background: var(--screen-color-primary-soft);
  border-radius: var(--screen-radius-sm);
}

.service-grid span {
  display: flex;
  min-width: 0;
  flex-direction: column;
}

.service-grid strong {
  display: flex;
  align-items: center;
  gap: 6px;
  font-size: 13px;
}

.service-grid small {
  color: var(--screen-text-secondary);
  font-size: 11px;
}

.service-grid__unread {
  display: inline-grid;
  min-width: 18px;
  height: 18px;
  padding: 0 5px;
  place-items: center;
  color: #ffffff;
  background: var(--screen-color-danger);
  border-radius: 999px;
  font-family: var(--screen-font-numeric);
  font-size: 10px;
  font-weight: 700;
  line-height: 1;
  letter-spacing: 0;
  font-variant-numeric: tabular-nums;
}

@media (prefers-reduced-motion: no-preference) {
  .profile-hero__copy {
    animation: profile-title-arrive 620ms var(--portal-motion-ease, ease-out) backwards;
  }
  .profile-hero__avatar {
    animation: profile-avatar-seat 620ms var(--portal-motion-ease, ease-out) 90ms backwards;
  }
  .profile-hero__avatar-view,
  .profile-hero__avatar-view::after {
    transition: opacity 160ms ease, scale 320ms var(--portal-motion-ease, ease-out);
  }
  .profile-hero__avatar-view::after { scale: .86; }
  .profile-hero__avatar-view:focus-visible::after { scale: 1; }
  .profile-hero__avatar-view:active { scale: .955; }
  @media (hover: hover) and (pointer: fine) {
    .profile-hero__avatar-view:hover:not(:active) { scale: 1.055; }
    .profile-hero__avatar-view:hover::after { opacity: .66; scale: 1; }
  }
  .profile-content .profile-panel {
    animation: profile-panel-turn 510ms var(--portal-motion-ease, ease-out) backwards;
  }
  html[data-portal-theme='tech'] .profile-content .profile-panel {
    animation-name: profile-panel-lock;
  }
  /* Keep focused controls still without restarting the tab animation on blur. */
  .profile-content .profile-panel:focus-within {
    opacity: 1 !important;
    translate: none !important;
  }
}

@keyframes profile-title-arrive {
  from { opacity: .35; translate: 0 18px; }
}

@keyframes profile-avatar-seat {
  from { opacity: .24; scale: .82; }
  67% { opacity: 1; scale: 1.04; }
}

@keyframes profile-panel-turn {
  from { opacity: .37; translate: min(18px, 3.5vw) 0; }
}

@keyframes profile-panel-lock {
  from { opacity: .37; translate: 0 17px; }
}

@media (min-width: 720px) {
  .profile-page__body {
    grid-template-columns: 200px minmax(0, 1fr);
    align-items: start;
  }

  .profile-tabs {
    position: sticky;
    top: calc(var(--screen-nav-height) + 18px);
    flex-direction: column;
  }

  .profile-tabs button {
    flex: none;
    justify-content: flex-start;
  }

  .profile-form__grid,
  .service-grid {
    grid-template-columns: repeat(2, minmax(0, 1fr));
  }
}

@media (max-width: 560px) {
  .profile-tabs {
    display: grid;
    grid-template-columns: repeat(4, minmax(0, 1fr));
    overflow: visible;
  }

  .profile-tabs button {
    min-width: 0;
    flex-direction: column;
    gap: 3px;
    padding: 4px 2px;
    font-size: var(--screen-font-xs);
  }

  .release-history__list { --release-history-indent: 12px; }
  .release-history__entry { padding-inline-start: 16px; }

  .profile-hero__inner {
    flex-wrap: wrap;
  }

  .profile-hero__avatar :deep(.app-avatar) {
    width: 68px !important;
    height: 68px !important;
  }

  .profile-hero__side {
    width: 100%;
    flex-direction: row;
  }

  .profile-hero__side .profile-hero__admin,
  .profile-hero__side .profile-hero__logout {
    flex: 1;
  }

  .profile-panel > header {
    flex-direction: column;
  }

  .profile-form footer :deep(.app-button) {
    width: 100%;
  }

}

html[data-portal-theme='porcelain'] .profile-page__body {
  gap: clamp(14px, 2vw, 24px);
}
html[data-portal-theme='porcelain'] .profile-tabs {
  --sliding-selected-background: var(--portal-accent-soft);
  --sliding-selected-radius: 12px;
  --sliding-highlight-radius: 12px;
  background: var(--portal-surface);
  padding: 6px;
  border-radius: var(--porcelain-card-radius);
}
html[data-portal-theme='porcelain'] .profile-tabs button.is-active {
  color: var(--portal-ember);
}
html[data-portal-theme='porcelain'] .profile-content .profile-panel {
  padding: clamp(16px, 3vw, 30px);
  grid-template-columns: minmax(0, 1fr);
  border-color: var(--portal-border);
  overflow-wrap: anywhere;
}
html[data-portal-theme='porcelain'] .profile-panel > header h2 {
  font-size: clamp(20px, 2vw, 24px);
  margin: 0;
}
html[data-portal-theme='porcelain'] .profile-form :is(input,select,.profile-form__choices button) {
  border: 1px solid var(--portal-border);
  border-radius: 10px;
  min-width: 0;
}
html[data-portal-theme='porcelain'] .profile-form :is(input,select):enabled {
  background: var(--portal-surface);
}
html[data-portal-theme='porcelain'] .profile-form :is(input,select):focus {
  border-color: var(--portal-accent);
  box-shadow: 0 0 0 3px var(--portal-halo);
}
html[data-portal-theme='porcelain'] .profile-form__choices {
  --sliding-selected-background: var(--portal-accent-soft);
  --sliding-selected-shadow: inset 0 0 0 1px var(--portal-accent);
  --sliding-selected-radius: 10px;
}
html[data-portal-theme='porcelain'] .profile-form__choices button[aria-pressed='true'] { color: var(--portal-ember); }
.profile-form__grid { min-width: 0; }
@media (max-width: 767px) {
  .profile-page__body { width: calc(100% - 24px); }
  .profile-tabs button { min-height: 50px; }
  .profile-form input { font-size: 16px; }
  .profile-panel > header { flex-wrap: wrap; }
}
@media (max-width: 767px) {
  .profile-page { display: flex; flex-direction: column; }
  .profile-page .profile-hero, .profile-page .profile-hero__inner { display: contents; }
  .profile-page.is-detail .profile-hero { display: none; }
  .profile-hero__avatar { align-self: center; margin-top: 22px; }
  .profile-hero .profile-hero__copy h1 { font: 680 21px/1.4 var(--portal-sans); }
  .profile-hero__copy { flex: none; text-align: center; padding: 12px 16px 22px; }
  .profile-hero__side { order: 2; padding: 14px 0; justify-content: center; }
  .profile-hero__side .profile-hero__logout { width: 100%; min-height: 50px; border: 0; border-radius: 0; background: var(--portal-surface); color: var(--screen-color-danger); font-size: 15px; }
  html.portal-shell .profile-page .profile-page__body { display: block; width: 100%; padding: 0; margin: 0; }
  html.portal-shell .profile-page .profile-tabs {
    position: relative; top: auto; display: grid; grid-template-columns: 1fr; background: var(--portal-surface);
    border: 0; border-radius: 0; padding: 0 16px; gap: 0; margin: 0;
  }
  .profile-page .profile-tabs button, .profile-page__back { display: flex; align-items: center; flex-direction: row; gap: 14px; justify-content: start; padding: 0; min-height: 54px; border-radius: 0; color: var(--portal-text); font-size: 16px; }
  .profile-page__back { position: sticky; top: 0; z-index: 2; width: 100%; padding-inline: 16px; background: var(--portal-surface); border-bottom: 1px solid var(--portal-border); font-weight: 650; }
  .profile-panel:has(.profile-form) > header { position: absolute; clip-path: inset(50%); width: 1px; height: 1px; overflow: hidden; }
  .profile-page .profile-tabs button + button { border-top: 1px solid var(--portal-border); }
  .profile-page .profile-tabs button:active { background: var(--portal-soft); }
  .profile-page .profile-tabs i { width: 24px; font-size: 17px; text-align: center; color: var(--portal-accent); }
  .profile-page .profile-tabs .fa-chevron-right { margin-left: auto; font-size: 12px; color: var(--portal-muted); }
  .profile-page .profile-update small { margin-left: auto; }
  .profile-page .profile-update small + .fa-chevron-right { margin-left: 0; }
  html.portal-shell .profile-page .profile-content .profile-panel { margin: 0; padding: 14px 16px; background: var(--portal-surface); border: 0; border-radius: 0; box-shadow: none; }
  .profile-page .profile-form__grid { gap: 0; grid-template-columns: minmax(0,1fr); }
  .profile-form .profile-form__grid :is(label,.profile-form__choice-field) { grid-template-columns: minmax(76px,32%) minmax(0,1fr); align-items: center; min-height: 56px; border-bottom: 1px solid var(--portal-border); }
  .profile-form .profile-form__grid label > span, .profile-form .profile-form__choice-field > span { font-size: 14px; font-weight: 500; }
  html.portal-shell .profile-page .profile-form input:not(:focus) { background: transparent; border: 0; padding-inline: 0; text-align: right; font-weight: 400; text-overflow: ellipsis; }
  .profile-page .profile-form__choices button { padding-inline: 6px; }
}

html[data-portal-theme='porcelain']:not([data-veqnix-app]) :is(.profile-tabs,.profile-content) {
  border: 1px solid var(--portal-border);
  border-radius: 20px;
  box-shadow: 0 4px 16px rgb(34 38 80 / 3%);
  background-color: var(--portal-surface);
}

</style>
