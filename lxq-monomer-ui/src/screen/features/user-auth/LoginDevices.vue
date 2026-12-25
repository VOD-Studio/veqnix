<template>
  <section class="login-devices" aria-labelledby="login-devices-title" :aria-busy="loading || Boolean(busy)">
    <header>
      <h2 id="login-devices-title">登录设备</h2>
      <button v-if="others.length" type="button" class="login-devices__action" :disabled="Boolean(busy)"
              @click="signOutOthers">退出其他设备</button>
    </header>
    <SkeletonBlock v-if="loading" height="78px" />
    <div v-else-if="loadError" class="login-devices__error" role="alert">
      <span>{{ loadError }}</span>
      <button type="button" class="login-devices__action" @click="load">重试</button>
    </div>
    <template v-else>
      <ul aria-label="已登录的设备">
        <li v-for="device in devices" :key="device.id">
          <AppIcon :name="device.app ? 'mobile' : 'globe'" :size="24" :stroke-width="1.65" />
          <div>
            <h3>{{ device.deviceName }}<em v-if="device.current">当前设备</em></h3>
            <p>{{ time(device.signInTime) }} 登录<template v-if="device.ip"> · {{ device.ip }}</template></p>
          </div>
          <button v-if="!device.current" type="button" class="login-devices__action" :disabled="Boolean(busy)"
                  :aria-label="`让 ${device.deviceName} 退出登录`" @click="signOut(device)">退出登录</button>
        </li>
      </ul>
      <p>手机 App 连续 30 天未使用后退出登录，网页为 12 小时。发现不认识的设备时，请让它退出并修改密码。</p>
    </template>
  </section>
</template>

<script setup>
import { computed, onMounted, ref } from 'vue'
import feedback from '@/utils/feedback'
import { fetchLoginDevices, revokeLoginDevice, revokeOtherLoginDevices } from '@/screen/entities/auth/security'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import SkeletonBlock from '@/screen/shared/ui/SkeletonBlock.vue'

const devices = ref([])
const loading = ref(true)
const loadError = ref('')
const busy = ref('')
const others = computed(() => devices.value.filter((device) => !device.current))

const time = (value) => new Date(value).toLocaleString('zh-CN', {
  year: 'numeric', month: 'numeric', day: 'numeric', hour: '2-digit', minute: '2-digit', hour12: false
})

async function load() {
  loadError.value = ''
  try {
    const list = await fetchLoginDevices()
    devices.value = Array.isArray(list) ? list : []
  } catch (error) {
    loadError.value = error.message || '暂时无法读取登录设备'
  } finally {
    loading.value = false
  }
}

async function run(key, request, message) {
  if (busy.value) return
  busy.value = key
  try {
    await request()
    feedback.success(message)
  } catch (error) {
    feedback.error(error.message || '退出登录失败，请重试')
  }
  // 失败也可能是设备已自行退出，重新读取当前状态。
  await load()
  busy.value = ''
}

const signOut = (device) => run(device.id, () => revokeLoginDevice(device.id), `${device.deviceName} 已退出登录`)
const signOutOthers = () => run('others', revokeOtherLoginDevices, '其他设备已退出登录')

onMounted(load)
</script>

<style scoped>
.login-devices { display: grid; gap: 12px; margin-block-start: 28px; color: var(--portal-text, var(--screen-text-primary)); }
.login-devices header { display: flex; min-block-size: 40px; align-items: center; justify-content: space-between; gap: 12px; }
.login-devices h2 { margin: 0; font-size: 18px; }
.login-devices ul { display: grid; gap: 2px; margin: 0; padding: 6px 0; border-radius: 10px; background: var(--portal-surface, var(--screen-bg-card)); list-style: none; }
.login-devices li { display: grid; grid-template-columns: 32px minmax(0, 1fr) auto; min-block-size: 76px; align-items: center; gap: clamp(10px, 2.1vw, 20px); padding: 10px clamp(12px, 2.6vw, 24px); }
.login-devices h3 { margin: 0 0 5px; font-size: 15px; font-weight: 650; overflow-wrap: anywhere; }
.login-devices em { margin-inline-start: 8px; color: var(--portal-accent, var(--screen-color-primary)); font-size: 12px; font-style: normal; font-weight: 600; }
.login-devices p { margin: 0; color: var(--portal-muted, var(--screen-text-secondary)); font-size: 13px; line-height: 1.5; }
.login-devices__error { display: flex; align-items: center; justify-content: space-between; gap: 10px; font-size: 13px; }
.login-devices__action {
  min-block-size: 40px;
  padding: 0 14px;
  border: 0;
  border-radius: 7px;
  color: inherit;
  background: var(--portal-soft, var(--screen-bg-soft));
  font: inherit;
  font-size: 13px;
  font-weight: 600;
  white-space: nowrap;
  cursor: pointer;
}
.login-devices__action:hover:not(:disabled) { color: var(--portal-accent, var(--screen-color-primary)); }
.login-devices__action:focus-visible { outline: 2px solid var(--portal-accent, var(--screen-color-primary)); outline-offset: 2px; }
.login-devices__action:disabled { opacity: .56; cursor: not-allowed; }
@media (max-width: 620px) {
  .login-devices li { grid-template-columns: 24px minmax(0, 1fr) auto; }
  .login-devices__action { min-block-size: 44px; }
}
</style>
