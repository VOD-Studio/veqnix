<template>
  <div class="vx-page vx-sub-page">
    <VxTopBar mode="detail" title="生活订阅" :edge-fade="edgeFade" />

    <div v-if="loading" class="vx-sub-skel">
      <div class="vx-skel" style="height: 316px; border-radius: 32px;"></div>
      <div class="vx-skel" style="height: 68px; border-radius: 22px; margin-top: 24px;"></div>
      <div class="vx-skel" style="height: 68px; border-radius: 22px; margin-top: 12px;"></div>
    </div>

    <template v-else>
      <!-- 明早天气主角卡（AppSubscribe 1:1 复刻 + feat/email-weather-tomorrow） -->
      <div v-if="activeCity" class="vx-weather-hero" :class="weatherMood">
        <div class="vx-weather-scrim"></div>
        <div class="vx-weather-pill">
          <VxIcon name="cloud-sun" :size="20" />
          <span>明早</span>
        </div>

        <div class="vx-weather-bottom">
          <div class="vx-weather-left">
            <div class="vx-weather-place">{{ weather?.city || activeCity.city }}，{{ tomorrowWeekday }}</div>
            <div class="vx-weather-temp">
              {{ weather ? `${weather.tempMax}°` : (weatherLoading ? '…' : '--°') }}
            </div>
          </div>
          <div class="vx-weather-right">
            <div class="vx-weather-text">{{ weather?.text || (weatherLoading ? '正在查明早天气' : '明早七点准时寄出') }}</div>
            <div v-if="weather" class="vx-weather-low">
              最低 {{ weather.tempMin }}°，{{ adviceLine }}
            </div>
          </div>
        </div>
      </div>

      <!-- 无订阅时的空态 -->
      <VxStateView
        v-else
        icon="mail"
        :icon-size="148"
        title="还没有订阅城市"
        desc="选一座你在意的城市，每天早上七点寄一封天气信"
        primary-label="添加第一座城市"
        @primary="openAddSheet"
      />

      <!-- 每天早上寄给你 -->
      <section v-if="recipients.length" class="vx-sub-list-sec">
        <h2 class="vx-section-title">每天早上寄给你</h2>
        <div class="vx-sub-list">
          <div
            v-for="item in recipients"
            :key="item.id"
            class="vx-sub-row"
            :class="{ 'is-selected': activeCity?.id === item.id }"
            @click="selectCity(item)"
            @contextmenu.prevent="confirmTarget = item"
          >
            <VxGlassIcon name="mail" :size="40" />
            <div class="vx-sub-copy">
              <div class="vx-sub-city-line">
                <strong class="vx-row-title">{{ item.city || item.province }}</strong>
                <span v-if="item.province && item.province !== item.city" class="vx-caption">{{ item.province }}</span>
              </div>
              <span class="vx-caption">
                {{ item.enabled ? `寄到 ${item.email}` : '暂停中，打开就继续寄' }}
              </span>
            </div>
            <div @click.stop>
              <VxSwitch :model-value="Boolean(item.enabled)" @update:model-value="onToggle(item)" />
            </div>
          </div>
        </div>

        <button type="button" class="vx-btn-soft lg vx-add-city-btn vx-tap" @click="openAddSheet">
          再加一座城市
        </button>

        <p v-if="activeCity" class="vx-caption vx-del-hint">
          <button type="button" class="vx-del-link" @click="confirmTarget = activeCity">移除「{{ activeCity.city }}」订阅</button>
        </p>
      </section>
    </template>

    <!-- 添加城市抽屉 -->
    <VxSheet :open="addOpen" title="再加一座城市" @close="addOpen = false">
      <form class="vx-add-form" @submit.prevent="submitAdd">
        <div class="vx-region-pair">
          <label class="vx-f-col">
            <span class="vx-caption">省份</span>
            <select v-model="form.province" class="vx-field" @change="onProvinceChange">
              <option value="" disabled>选省份</option>
              <option v-for="r in CHINA_REGIONS" :key="r.province" :value="r.province">{{ r.province }}</option>
            </select>
          </label>
          <label class="vx-f-col">
            <span class="vx-caption">城市</span>
            <select v-model="form.city" class="vx-field" :disabled="!form.province">
              <option value="" disabled>{{ form.province ? '选城市' : '先选省份' }}</option>
              <option v-for="c in cityOptions" :key="c" :value="c">{{ c }}</option>
            </select>
          </label>
        </div>

        <label class="vx-f-col">
          <span class="vx-caption">怎么称呼</span>
          <input v-model.trim="form.name" type="text" placeholder="选填，默认用昵称" class="vx-field" />
        </label>

        <label class="vx-f-col">
          <span class="vx-caption">收件邮箱</span>
          <input v-model.trim="form.email" type="email" placeholder="接收早安天气的邮箱" class="vx-field" />
        </label>

        <div v-if="needsEmailCode" class="vx-f-col">
          <span class="vx-caption">邮箱验证码（非本人已验证邮箱需核验）</span>
          <div class="vx-code-row">
            <input v-model.trim="form.code" type="text" inputmode="numeric" maxlength="6" placeholder="6 位数字" class="vx-field" />
            <button type="button" class="vx-btn-soft sm" :disabled="codeCountdown > 0 || sendingCode" @click="sendCode">
              {{ codeCountdown > 0 ? `${codeCountdown}s` : '发验证码' }}
            </button>
          </div>
        </div>

        <button type="submit" class="vx-btn-solid" style="width: 100%; margin-top: 6px;" :disabled="submitting">
          {{ submitting ? '正在保存…' : '确认订阅' }}
        </button>
      </form>
    </VxSheet>

    <!-- 删除确认 -->
    <VxSheet :open="Boolean(confirmTarget)" title="移除这条订阅" @close="confirmTarget = null">
      <p class="vx-body" style="color: var(--sub); margin: 0 0 18px;">
        移除后将不再向 {{ confirmTarget?.email }} 发送「{{ confirmTarget?.city }}」天气邮件。
      </p>
      <div style="display: flex; flex-direction: column; gap: 10px;">
        <button type="button" class="vx-btn-solid" style="width: 100%; background: var(--err);" @click="doDelete">确认移除</button>
        <button type="button" class="vx-btn-soft lg" style="width: 100%;" @click="confirmTarget = null">先留着</button>
      </div>
    </VxSheet>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { addRecipient, deleteRecipient, fetchRecipients, toggleRecipient } from '@/screen/entities/subscription/api'
import { sendEmailCode } from '@/screen/entities/auth/api'
import { CHINA_REGIONS, citiesOf } from '@/screen/shared/data/chinaRegions'
import { fetchTomorrowWeather } from '../api'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxSwitch from '../components/VxSwitch.vue'
import VxStateView from '../components/VxStateView.vue'
import VxSheet from '../components/VxSheet.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const auth = useAuthStore()
const loading = ref(true)
const recipients = ref([])
const activeCity = ref(null)
const weather = ref(null)
const weatherLoading = ref(false)

const addOpen = ref(false)
const confirmTarget = ref(null)
const submitting = ref(false)
const sendingCode = ref(false)
const codeCountdown = ref(0)
let codeTimer = null

const form = reactive({ name: '', email: '', province: '', city: '', code: '' })
const cityOptions = computed(() => citiesOf(form.province))

const userVerifiedEmail = computed(() => String(auth.userInfo?.email || '').trim().toLowerCase())
const needsEmailCode = computed(() => {
  const email = form.email.trim().toLowerCase()
  if (!email) return false
  return !userVerifiedEmail.value || email !== userVerifiedEmail.value
})

const tomorrowWeekday = computed(() => {
  const d = new Date(Date.now() + 86400000)
  return `周${['日', '一', '二', '三', '四', '五', '六'][d.getDay()]}`
})

const weatherMood = computed(() => {
  const t = weather.value?.text || ''
  if (/雨|雪/.test(t)) return 'is-rain'
  if (/阴|雾/.test(t)) return 'is-cloud'
  return 'is-clear'
})

const adviceLine = computed(() => {
  const w = weather.value
  if (!w) return ''
  if (/雨/.test(w.text || '')) return '出门记得带伞'
  if (w.tempMin <= 8) return '早晚加件外套'
  if (w.tempMax >= 30) return '注意防晒补水'
  return '体感比较舒适'
})

function onProvinceChange() {
  const list = citiesOf(form.province)
  form.city = list.length === 1 ? list[0] : ''
}

function openAddSheet() {
  form.name = auth.userInfo?.nickName || ''
  form.email = auth.userInfo?.email || ''
  form.province = ''
  form.city = ''
  form.code = ''
  addOpen.value = true
}

async function loadWeather(item) {
  if (!item?.id) {
    weather.value = null
    return
  }
  weatherLoading.value = true
  try {
    weather.value = await fetchTomorrowWeather(item.id)
  } catch {
    weather.value = null
  } finally {
    weatherLoading.value = false
  }
}

function selectCity(item) {
  activeCity.value = item
  loadWeather(item)
}

async function onToggle(item) {
  const prev = item.enabled
  item.enabled = !prev
  try {
    await toggleRecipient(item.id)
  } catch (err) {
    item.enabled = prev
    feedback.error(err?.message || '切换失败')
  }
}

async function sendCode() {
  if (!/^[\w.%+-]+@[\w-]+(\.[\w-]+)+$/.test(form.email)) {
    feedback.error('请先填对邮箱')
    return
  }
  sendingCode.value = true
  try {
    await sendEmailCode(form.email, 'SUBSCRIBE')
    feedback.success('验证码已发出')
    codeCountdown.value = 60
    codeTimer = setInterval(() => {
      codeCountdown.value -= 1
      if (codeCountdown.value <= 0) {
        clearInterval(codeTimer)
        codeTimer = null
      }
    }, 1000)
  } catch (err) {
    feedback.error(err?.message || '发送失败')
  } finally {
    sendingCode.value = false
  }
}

async function submitAdd() {
  if (!form.province || !form.city) return feedback.error('请选择省份和城市')
  if (!/^[\w.%+-]+@[\w-]+(\.[\w-]+)+$/.test(form.email)) return feedback.error('请填写正确的邮箱')
  if (needsEmailCode.value && !/^\d{6}$/.test(form.code)) return feedback.error('请填写 6 位验证码')
  submitting.value = true
  try {
    await addRecipient({
      name: form.name || auth.userInfo?.nickName || '朋友',
      email: form.email,
      province: form.province,
      city: form.city,
      code: needsEmailCode.value ? form.code : undefined
    })
    feedback.success(`已订阅${form.city}天气`)
    addOpen.value = false
    await load()
  } catch (err) {
    feedback.error(err?.message || '订阅失败')
  } finally {
    submitting.value = false
  }
}

async function doDelete() {
  const target = confirmTarget.value
  if (!target) return
  confirmTarget.value = null
  try {
    await deleteRecipient(target.id)
    recipients.value = recipients.value.filter((r) => r.id !== target.id)
    if (activeCity.value?.id === target.id) {
      activeCity.value = recipients.value[0] || null
      if (activeCity.value) loadWeather(activeCity.value)
      else weather.value = null
    }
    feedback.success('已移除')
  } catch (err) {
    feedback.error(err?.message || '移除失败')
  }
}

async function load() {
  loading.value = true
  try {
    const res = await fetchRecipients()
    recipients.value = Array.isArray(res) ? res : []
    activeCity.value = recipients.value.find((r) => r.enabled) || recipients.value[0] || null
    if (activeCity.value) loadWeather(activeCity.value)
  } catch {
    recipients.value = []
  } finally {
    loading.value = false
  }
}

onMounted(load)
onBeforeUnmount(() => {
  if (codeTimer) clearInterval(codeTimer)
})
</script>

<style scoped>
.vx-sub-skel {
  display: flex;
  flex-direction: column;
}

/* 明早天气大气海报卡（AppSubscribe 1:1） */
.vx-weather-hero {
  position: relative;
  border-radius: 32px;
  min-height: 316px;
  padding: 20px 22px 24px;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  color: #fff;
  box-shadow: var(--vx-shadow-hero);
  background: linear-gradient(155deg, #4b82c8 0%, #6f9cd0 42%, #24405f 100%);
}

.vx-weather-hero.is-rain {
  background: linear-gradient(155deg, #3c5472 0%, #526a87 45%, #1c2838 100%);
}

.vx-weather-hero.is-cloud {
  background: linear-gradient(155deg, #5e7ca3 0%, #7d96b6 45%, #2a3b52 100%);
}

.vx-weather-scrim {
  position: absolute;
  inset: 0;
  background:
    radial-gradient(circle at 22% 18%, rgba(255, 255, 255, 0.24), transparent 52%),
    linear-gradient(180deg, transparent 40%, rgba(10, 18, 30, 0.56) 100%);
  pointer-events: none;
}

.vx-weather-pill {
  position: relative;
  z-index: 2;
  align-self: flex-end;
  width: 64px;
  height: 68px;
  border-radius: 20px;
  background: rgba(255, 255, 255, 0.86);
  color: #161c24;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  gap: 4px;
  font-size: 13px;
  font-weight: 600;
}

.vx-weather-bottom {
  position: relative;
  z-index: 2;
  display: flex;
  align-items: flex-end;
  justify-content: space-between;
  gap: 12px;
}

.vx-weather-place {
  font-size: 17px;
  font-weight: 600;
  margin-bottom: 4px;
}

.vx-weather-temp {
  font-size: 64px;
  line-height: 66px;
  font-weight: 700;
  letter-spacing: -0.04em;
  font-variant-numeric: tabular-nums;
}

.vx-weather-right {
  text-align: right;
  display: flex;
  flex-direction: column;
  gap: 4px;
  padding-bottom: 6px;
}

.vx-weather-text {
  font-size: 15px;
  font-weight: 600;
}

.vx-weather-low {
  font-size: 13px;
  opacity: 0.88;
}

.vx-sub-list-sec {
  margin-top: 26px;
}

.vx-sub-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-sub-row {
  padding: 12px 14px;
  border-radius: 22px;
  display: flex;
  align-items: center;
  gap: 14px;
  transition: background 0.18s ease;
  cursor: pointer;
}

.vx-sub-row.is-selected {
  background: var(--card);
  box-shadow: var(--vx-shadow-card);
}

.vx-sub-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.vx-sub-city-line {
  display: flex;
  align-items: baseline;
  gap: 8px;
}

.vx-add-city-btn {
  width: 100%;
  margin-top: 18px;
}

.vx-del-hint {
  text-align: center;
  margin-top: 14px;
}

.vx-del-link {
  color: var(--sub);
  font-size: 13px;
  padding: 6px 12px;
}

.vx-add-form {
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.vx-region-pair {
  display: grid;
  grid-template-columns: 1fr 1fr;
  gap: 10px;
}

.vx-f-col {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.vx-code-row {
  display: flex;
  gap: 10px;
  align-items: center;
}

.vx-code-row .vx-field {
  flex: 1;
  min-width: 0;
}
</style>
