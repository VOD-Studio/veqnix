<template>
  <div class="cloud-auth" :class="{ 'cloud-auth--hr': hrLogin }">
    <aside class="cloud-auth__scene" aria-hidden="true">
      <img src="/images/cloud/login.webp" width="1254" height="1254" alt="" fetchpriority="high" />
      <div class="cloud-auth__caption">
        <strong>见字如面，云上相见</strong>
        <p>聊聊近况，分享日常。</p>
      </div>
    </aside>
    <div class="cloud-auth__main">
      <header v-if="!hrLogin" class="cloud-auth__nav">
        <router-link to="/" class="cloud-auth__brand">
          <img src="/images/cloud/mark.svg" alt="" width="43" height="43" />云门户
        </router-link>
        <router-link to="/"><AppIcon name="arrow-left" :size="17" />返回首页</router-link>
      </header>
      <section class="cloud-auth__form" :class="{ 'is-wide': wide }">
        <h1 :aria-label="title"><span>{{ login ? '欢迎回来' : title }}</span></h1>
        <p v-if="login || hrLogin" class="cloud-auth__note">
          还没有账号？
          <router-link :to="{ path: '/register', query: { redirect: route.query.redirect } }">注册账号</router-link>
        </p>
        <p v-if="description && (!login || route.query.redirect)" class="cloud-auth__note">{{ description }}</p>
        <slot />
      </section>
      <nav v-if="showPolicies || showDownload" class="cloud-auth__links" aria-label="服务与隐私">
        <template v-if="showPolicies">
          <a href="/terms" target="_blank" rel="noopener noreferrer">用户服务协议</a>
          <a href="/privacy" target="_blank" rel="noopener noreferrer">隐私政策</a>
        </template>
        <DownloadEntry v-if="showDownload" />
      </nav>
    </div>
  </div>
</template>

<script setup>
import { computed } from 'vue'
import { useRoute } from 'vue-router'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import DownloadEntry from '@/screen/features/download/DownloadEntry.vue'

defineProps({
  title: String,
  description: String,
  showDownload: Boolean,
  showPolicies: Boolean,
  wide: Boolean
})

const route = useRoute()
const login = computed(() => route.name === 'UserLogin')
const hrLogin = computed(() => route.name === 'HrLogin')
</script>

<style scoped>
.cloud-auth {
  min-height: 100svh;
  display: grid;
  grid-template-columns: minmax(0, 1.14fr) minmax(0, 1fr);
  padding: 24px;
  color: var(--cloud-ink);
  background: var(--cloud-sky), var(--cloud-bg);
}
.cloud-auth--hr { min-height: calc(100svh - var(--screen-nav-height)); }
.cloud-auth__scene {
  position: relative;
  overflow: hidden;
  border-radius: 31px;
  background: #8fd3ff;
  border:2px solid var(--cloud-line);
  box-shadow:var(--cloud-card-shadow);
}
.cloud-auth__scene img { position: absolute; inset: 0; width: 100%; height: 100%; object-fit: cover; }
.cloud-auth__caption { position: absolute; inset: 6% 3% auto; color: #183967; text-align: center; }
.cloud-auth__caption strong {
  font-size: clamp(31px, 3.4vw, 54px);
  letter-spacing: .05em;
  font-weight: 850;
  line-height: 1.5;
  text-shadow: 0 2px 0 #c9eaff;
}
.cloud-auth__caption p { margin: 11px 0 0; font-size: 17px; letter-spacing: 2px; }
.cloud-auth__main { display: flex; flex-direction: column; gap: 18px; min-width: 0; padding: 10px 40px 14px; }
.cloud-auth__nav, .cloud-auth__links, .cloud-auth__nav a, .cloud-auth__links a { display: flex; align-items: center; }
.cloud-auth__nav { justify-content: space-between; gap: 12px; font-size: 14px; }
.cloud-auth__nav a, .cloud-auth__links a { text-decoration: none; min-height: 44px; gap: 7px; color: var(--cloud-muted); }
.cloud-auth__nav .cloud-auth__brand { font-size: 24px; color: var(--cloud-ink); font-weight: 850; letter-spacing: .04em; }
.cloud-auth__form { width: min(490px, 100%); margin: auto; padding: 20px 0; }
.cloud-auth__form h1 span {
  background:linear-gradient(transparent 72%,var(--cloud-ribbon) 72% 96%,transparent 96%);
}
@media(min-width:801px) {
  .cloud-auth__form {
    position:relative;
    border:2px solid var(--cloud-line);
    box-shadow:var(--cloud-card-shadow);
    background:var(--cloud-surface);
    border-radius:28px;
    margin-block:auto;
    padding:clamp(22px,2.65vw,38px);
  }
  .cloud-auth__form::before {
    content:''; position:absolute; top:-40px; right:8%; width:90px; height:54px;
    background:url('/images/cloud/sky-cat.svg') center/contain no-repeat;
  }
  .cloud-auth__main { gap:44px; }
}
.cloud-auth__form.is-wide { width: min(518px, 100%); }
.cloud-auth__form h1 { margin: 0 0 8px; color: inherit; font-size: 35px; font-weight: 800; line-height: 1.4; }
.cloud-auth__note { color: var(--cloud-muted); font-size: 15px; margin: 0 0 32px; }
.cloud-auth__note:has(+ .cloud-auth__note) { margin-bottom: 6px; }
.cloud-auth__note a, .cloud-auth__nav a:hover, .cloud-auth__links a:hover { color: var(--cloud-link); }
.cloud-auth__links { justify-content: center; flex-wrap: wrap; gap: 0 15px; font-size: 13px; }
.cloud-auth__links a + a::before { content: ''; width: 1px; height: 13px; margin-right: 8px; background: var(--cloud-border); }
.cloud-auth__links :deep(.download-entry) { padding: 0; color: var(--cloud-muted); font-size: 13px; }
html[data-resolved-appearance='dark'] .cloud-auth__scene { filter: brightness(.82); }

@media (max-width: 1050px) {
  .cloud-auth { grid-template-columns: repeat(2, minmax(0, 1fr)); padding: 14px; }
  .cloud-auth__main { padding: 14px 20px 10px; }
  .cloud-auth__caption p { font-size: 14px; }
  .cloud-auth__scene img { object-position: 43% center; }
}
@media (max-width: 800px) {
  .cloud-auth { display: flex; flex-direction: column; padding: 0; }
  .cloud-auth__scene { height: clamp(184px, 31svh, 260px); border-radius: 0; }
  .cloud-auth__scene img { object-position: center 48%; }
  .cloud-auth__caption { display: none; }
  .cloud-auth__main {
    position: relative;
    flex: 1;
    margin-top: -30px;
    padding: 24px clamp(16px, 6vw, 32px) max(14px, env(safe-area-inset-bottom));
    background: var(--cloud-surface);
    border-top:2px solid var(--cloud-line);
    border-radius: 26px 26px 0 0;
  }
  .cloud-auth__form { padding: 8px 0 20px; }
  .cloud-auth__form h1 { font-size: 28px; }
  .cloud-auth__nav .cloud-auth__brand { font-size: 20px; }
  .cloud-auth__links { gap: 0 9px; }
}
</style>

<style>
/* These rules also style the slotted registration, reset and third-party forms. */
html[data-portal-theme='cloud'] .cloud-auth .cloud-auth__form {
  & .login-form--editorial {
    --login-text: var(--cloud-ink);
    --login-field: var(--cloud-surface);
    --login-muted: var(--cloud-muted);
    --login-focus: var(--cloud-link);
    --login-border: var(--cloud-border);
    --login-control-height: 56px;
  }
  & .login-form__field { display: grid; grid-template-columns: minmax(0, 1fr); }
  & .login-form__label { font-size: 15px; font-weight: 620; margin: 0 0 9px; }
  & .login-form__lead-icon { align-self: center; margin-left: 17px; color: var(--cloud-muted); pointer-events: none; z-index: 1; }
  & .login-form__field > .login-form__lead-icon, & #login-username { grid-area: 2 / 1; }
  & .login-form__password { display: flex; align-items: center; }
  & .login-form__password .login-form__lead-icon { position: absolute; }
  & .login-form__field-header a, & .auth-frame__switch a { font-size: 14px; color: var(--cloud-link); }
  & .login-form__input, & .auth-form input, & .login-form__captcha-btn, & .auth-form .email-code-button {
    min-height: 50px;
    border: 1.5px solid var(--cloud-line);
    box-shadow:inset 0 2px 0 color-mix(in srgb,var(--cloud-edge) 52%,transparent);
    background: var(--cloud-surface);
    border-radius: 15px;
    color: var(--cloud-ink);
    font-size: 16px;
  }
  & .login-form__field:has(#login-username) > .login-form__lead-icon,
  & .login-form__password .login-form__lead-icon {
    height:24px; width:24px; margin-left:14px; background:url('/images/cloud/glyphs/user.svg') center / contain no-repeat; stroke:none;
  }
  & .login-form__password .login-form__lead-icon { background-image:url('/images/cloud/glyphs/lock.svg'); }
  & #login-username, & #login-password { min-height: var(--login-control-height); padding-left: 49px; }
  & .auth-form input.is-error, & .login-form__input.is-error { border-color: var(--screen-color-danger); }
  & input:focus { border-color: var(--cloud-link); }
  & :is(.auth-form, .login-form) .app-button[type='submit'] {
    color: white;
    min-height: 54px;
    background: #316cec;
    border:1.5px solid #204eaf;
    box-shadow:var(--cloud-button-shadow);
    border-radius: 16px;
    font-size: 17px;
    letter-spacing: 2px;
    font-weight: 650;
    gap: 12px;
  }
  & .app-button[type='submit']:hover:not(:disabled) { color: white; background: #255ed8; }
  & .social-sign-in { margin-top: 32px; gap: 18px; }
  & .social-sign-in__options { gap: 14px; }
  & .social-sign-in__link {
    flex: 1;
    min-height: 50px;
    background: var(--cloud-surface);
    color: var(--cloud-ink);
    border: 1px solid var(--cloud-border);
    border-radius: 13px;
  }
  & .social-sign-in__link:hover { background: var(--cloud-soft); }
  & .social-sign-in__link img { width: 21px; height: 21px; object-fit: contain; }
  @media (max-width: 550px) {
    & .social-sign-in__options { gap: 8px; }
    & .social-sign-in__link { padding: 0 8px; }
    & .auth-form .email-code-button { font-size: 14px; }
    & .login-form__captcha-btn { width: min(45%, 150px); }
  }
}
</style>
