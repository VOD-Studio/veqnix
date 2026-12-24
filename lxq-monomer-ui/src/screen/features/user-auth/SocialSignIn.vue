<template>
  <component :is="compact ? 'div' : 'nav'" v-if="providers.length" class="social-sign-in"
             :class="{ 'social-sign-in--compact': compact }"
             :role="compact ? 'group' : undefined" aria-label="其他登录方式">
    <p v-if="!compact" class="social-sign-in__label" aria-hidden="true">其他登录方式</p>
    <div class="social-sign-in__options">
      <component :is="inApp ? 'button' : 'a'" v-for="provider in visibleProviders" :key="provider.id"
         class="social-sign-in__link" :type="inApp ? 'button' : undefined" :disabled="inApp && waiting"
         :href="inApp ? undefined : socialStartUrl(provider.id, redirect)" @click="appLogin(provider)">
        <img v-if="provider.id === 'qq' || provider.id === 'qqandroid'" :src="qqLogo" width="16" height="16" alt="" />
        <img v-else-if="provider.id === 'google'" :src="googleLogo" width="16" height="16" alt="" />
        {{ provider.demo ? provider.name + ' 登录演示' : inApp && provider.id === 'qq' ? 'QQ 网页登录' : provider.name + ' 登录' }}
      </component>
    </div>
    <div v-if="waiting" role="status" class="social-sign-in__waiting">
      <span>{{ current === 'qqandroid' ? '请在手机 QQ 中确认授权' : current === 'qq' ? '在浏览器完成 QQ 授权后，点「返回云门户」' : '请在系统浏览器完成授权' }}</span>
      <button class="social-sign-in__link" type="button" @click="cancel">取消授权</button>
    </div>
    <p v-else-if="notice" role="alert">{{ notice }}</p>
  </component>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import { useRouter } from 'vue-router'
import { inApp, supports } from '@/screen/shared/native'
import { useAuthStore } from '@/screen/app/store/auth'
import { completeSocialLogin, useAppAuthorization } from './appAuth'
import { getSocialProviders, socialStartUrl } from '@/screen/entities/auth/api'
import googleLogo from '@/assets/logo/google-connect.svg'
import qqLogo from '@/assets/logo/qq-login-small.png'

const props = defineProps({
  redirect: { type: String, default: '/' },
  compact: Boolean
})

const providers = ref([])
const showWebQq = ref(false)
const visibleProviders = computed(() => showWebQq.value || !providers.value.some(p => p.id === 'qqandroid')
  ? providers.value : providers.value.filter(p => p.id !== 'qq'))
const notice = ref('')
const current = ref('')
const router = useRouter()
const auth = useAuthStore()
const { authorize, waiting, cancel } = useAppAuthorization()
async function appLogin(provider) {
  if (!inApp || waiting.value) return
  notice.value = ''
  current.value = provider.id
  try {
    const data = await authorize(provider.id, 'login', { redirect: props.redirect })
    await completeSocialLogin(auth, router, data, { provider: provider.id, providerName: provider.name, redirect: props.redirect })
  } catch (error) {
    if (provider.id === 'qqandroid') showWebQq.value = true
    notice.value = error.message || '授权失败，请重新尝试。'
  }
}

onMounted(async () => {
  try {
    const data = await getSocialProviders()
    if (Array.isArray(data)) {
      const mobile = data.find(item => item?.id === 'qqandroid' && item.available)
      const native = mobile && inApp && await supports('qqandroid')
      const options = data.filter(provider => provider?.available && provider.name
        && (!inApp || ['qq', 'google'].includes(provider.id))
        && typeof provider.id === 'string' && /^[a-z0-9-]+$/.test(provider.id) && !['wechat', 'qqandroid'].includes(provider.id))
      providers.value = native ? [{ ...mobile, name: 'QQ' }, ...options] : options
    }
  } catch { /* 提供方暂不可用时，常规账号登录仍可用。 */ }
})
</script>

<style scoped>
.social-sign-in {
  --sign-in-line: var(--portal-line, var(--screen-border-color));
  display: grid;
  gap: 10px;
  margin-block-start: 18px;
  font-family: var(--portal-sans, var(--screen-font-sans));
}

.social-sign-in__label {
  display: flex;
  align-items: center;
  gap: 12px;
  margin: 0;
  color: var(--portal-muted, var(--screen-text-secondary));
  font-size: .82rem;
}

.social-sign-in__label::before,
.social-sign-in__label::after {
  content: '';
  flex: 1;
  height: 1px;
  background: var(--sign-in-line);
}

.social-sign-in__options {
  display: flex;
  flex-wrap: wrap;
  align-items: center;
  justify-content: center;
  gap: 8px;
}
.social-sign-in__waiting { display:flex; align-items:center; gap:8px; font-size:14px; line-height:1.5; color:var(--portal-muted); }
.social-sign-in__waiting button { flex:none; }

.social-sign-in__link {
  display: inline-flex;
  align-items: center;
  justify-content: center;
  gap: 8px;
  min-height: 44px;
  padding-inline: clamp(10px, 3vw, 18px);
  white-space: nowrap;
  border: 1px solid var(--sign-in-line);
  border-radius: 999px;
  background: var(--portal-surface, var(--screen-bg-card));
  color: var(--portal-text, var(--screen-text-primary));
  font-size: .9rem;
  font-weight: 550;
  text-decoration: none;
}

.social-sign-in__link:hover,
.social-sign-in__link:active {
  background: var(--portal-soft, var(--screen-bg-hover));
}

.social-sign-in__link:focus-visible {
  outline: 2px solid var(--portal-accent, var(--screen-color-primary));
  outline-offset: 2px;
}

:global(html[data-portal-theme='tech']) .social-sign-in__link { border-radius: 7px; }

.social-sign-in--compact { margin-block-start: 0; }
.social-sign-in--compact .social-sign-in__options { justify-content: flex-start; }
.social-sign-in--compact .social-sign-in__link {
  padding-inline: 0;
  border-color: transparent;
  background: transparent;
  color: var(--portal-muted, var(--screen-text-secondary));
}

.social-sign-in--compact .social-sign-in__link:hover {
  color: var(--portal-accent, var(--screen-color-accent));
  text-decoration: underline;
  text-underline-offset: 3px;
}
</style>
