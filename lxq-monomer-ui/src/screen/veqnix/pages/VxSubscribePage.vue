<template>
  <div class="vx-page vx-sub-page">
    <VxTopBar mode="detail" :title="auth.isSuperAdmin ? '全部订阅 · 管理员' : '生活订阅'" :edge-fade="edgeFade">
      <template #actions><VxGlass tag="button" type="button" kind="thin" :radius="22" aria-label="天气操作" class="vx-top-icon-btn vx-tap" style="width:44px;height:44px" @click="menuOpen = true">•••</VxGlass></template>
    </VxTopBar>
    <VxSheet :open="menuOpen" title="天气操作" @close="menuOpen = false">
      <div style="display:grid;gap:12px">
        <button class="vx-btn-soft" @click="menuOpen = false; openAddSheet()">添加订阅</button>
        <button v-if="activeCity" class="vx-btn-soft" @click="menuOpen = false; loadWeather(activeCity)">刷新天气</button>
        <button v-if="activeCity" class="vx-btn-soft" @click="menuOpen = false; requestToggle(activeCity)">{{ activeCity.enabled ? '暂停发送' : '恢复发送' }}</button>
        <button v-if="activeCity" class="vx-btn-soft" @click="menuOpen = false; confirmTarget = activeCity">移除订阅</button>
      </div>
    </VxSheet>

    <div v-if="loading" class="vx-sub-skel">
      <div class="vx-skel" style="height: 296px; border-radius: 32px;"></div>
      <div class="vx-skel" style="height: 68px; border-radius: 22px; margin-top: 22px;"></div>
      <div class="vx-skel" style="height: 68px; border-radius: 22px; margin-top: 12px;"></div>
    </div>

    <VxStateView
      v-else-if="loadError"
      icon="mail"
      :icon-size="140"
      title="订阅列表暂时无法加载"
      :desc="loadError"
      primary-label="重新加载"
      @primary="load"
    />

    <template v-else>
      <!-- 明早天气主角卡 -->
      <div v-if="activeCity" class="vx-weather-hero" :class="weatherMood">
        <div class="vx-weather-scrim"></div>
        <div class="vx-weather-pill">
          <VxIcon name="cloud-sun" :size="20" />
          <span>明早</span>
        </div>

        <div class="vx-weather-bottom">
          <div class="vx-weather-left">
            <div v-if="auth.isSuperAdmin">{{ activeCity.email }}</div>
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
                {{ auth.isSuperAdmin ? item.email : item.enabled ? `寄到 ${item.email}` : '暂停中，打开就继续寄' }}
              </span>
            </div>
            <div @click.stop>
              <VxSwitch
                :label="`${item.city || item.province} 每日发送开关`"
                :model-value="Boolean(item.enabled)"
                @update:model-value="requestToggle(item)"
              />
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

    <!-- 添加城市抽屉（带脏检查防误关） -->
    <VxSheet fullscreen :open="addOpen" title="再加一座城市" :before-close="beforeCloseAdd" @close="addOpen = false">
      <form class="vx-add-form" novalidate @submit.prevent="requestAddSubmit">
        <div class="vx-region-pair">
          <label class="vx-f-col">
            <span class="vx-caption">省份</span>
            <select v-model="form.province" class="vx-field" aria-label="省份" @change="onProvinceChange">
              <option value="" disabled>选省份</option>
              <option v-for="r in CHINA_REGIONS" :key="r.province" :value="r.province">{{ r.province }}</option>
            </select>
          </label>
          <label class="vx-f-col">
            <span class="vx-caption">城市</span>
            <select v-model="form.city" @change="form.district = ''" class="vx-field" aria-label="城市" :disabled="!form.province">
              <option value="" disabled>{{ form.province ? '选城市' : '先选省份' }}</option>
              <option v-for="c in cityOptions" :key="c" :value="c">{{ c }}</option>
            </select>
          </label>
        </div>

        <label class="vx-f-col">
          <span class="vx-caption">区县</span>
          <select v-model="form.district" :disabled="!districts.length" class="vx-field" aria-label="区县">
            <option value="">全市</option>
            <option v-for="name in districts" :key="name" :value="name">{{ name }}</option>
          </select>
        </label>
        <label class="vx-f-col">
          <span class="vx-caption">怎么称呼</span>
          <input v-model.trim="form.name" type="text" placeholder="选填，默认用昵称" class="vx-field" />
        </label>

        <label class="vx-f-col">
          <span class="vx-caption">收件邮箱</span>
          <input v-model.trim="form.email" type="email" placeholder="接收早安天气的邮箱" class="vx-field" />
        </label>

        <div v-if="needsEmailCode" class="vx-f-col">
          <span class="vx-caption">邮箱验证码（{{ !auth.hasVerifiedEmail ? '账号邮箱尚未验证' : '非本人已验证邮箱需核验' }}）</span>
          <div class="vx-code-row">
            <input v-model.trim="form.code" type="text" inputmode="numeric" maxlength="6" placeholder="6 位数字" aria-label="邮箱验证码" class="vx-field" />
            <button type="button" class="vx-btn-soft sm vx-code-btn" :disabled="codeCountdown > 0 || sendingCode" @click="sendCode">
              {{ codeCountdown > 0 ? `${codeCountdown}s` : '发验证码' }}
            </button>
          </div>
        </div>

        <button type="submit" class="vx-btn-solid" style="width: 100%; margin-top: 6px;" :disabled="submitting">
          {{ submitting ? '正在保存…' : '确认订阅' }}
        </button>
      </form>
    </VxSheet>

    <!-- 新增订阅确认（J16） -->
    <VxSheet :open="confirmAddOpen" title="确认添加订阅？" @close="confirmAddOpen = false">
      <p class="vx-body" style="color: var(--sub); margin: 0 0 18px;">
        将每天早上向 {{ form.email }} 发送「{{ locationName }}」早安天气。
      </p>
      <div style="display: flex; flex-direction: column; gap: 10px;">
        <button type="button" class="vx-btn-solid" style="width: 100%;" :disabled="submitting" @click="submitAdd">确认添加</button>
        <button type="button" class="vx-btn-soft lg" style="width: 100%;" @click="confirmAddOpen = false">取消</button>
      </div>
    </VxSheet>

    <!-- 暂停订阅确认（J16） -->
    <VxSheet :open="Boolean(pauseTarget)" title="暂停发送早安天气？" @close="pauseTarget = null">
      <p class="vx-body" style="color: var(--sub); margin: 0 0 18px;">
        暂停后将不再向 {{ pauseTarget?.email }} 发送「{{ pauseTarget?.city }}」天气邮件，随时可以重新打开。
      </p>
      <div style="display: flex; flex-direction: column; gap: 10px;">
        <button type="button" class="vx-btn-solid" style="width: 100%;" @click="confirmPause">确认暂停</button>
        <button type="button" class="vx-btn-soft lg" style="width: 100%;" @click="pauseTarget = null">继续发送</button>
      </div>
    </VxSheet>

    <!-- 删除确认 -->
    <VxSheet :open="Boolean(confirmTarget)" title="移除这条订阅" @close="confirmTarget = null">
      <p class="vx-body" style="color: var(--sub); margin: 0 0 18px;">
        移除后将不再向 {{ confirmTarget?.email }} 发送「{{ confirmTarget?.city }}」天气邮件。
      </p>
      <div style="display: flex; flex-direction: column; gap: 10px;">
        <button type="button" class="vx-btn-danger" style="width: 100%;" @click="doDelete">确认移除</button>
        <button type="button" class="vx-btn-soft lg" style="width: 100%;" @click="confirmTarget = null">先留着</button>
      </div>
    </VxSheet>

    <!-- 放弃未保存表单确认 -->
    <VxSheet :open="discardOpen" title="放弃当前填写？" @close="resolveDiscard(false)">
      <p class="vx-body" style="color: var(--sub); margin: 0 0 18px;">关闭后未保存的订阅信息将被清除。</p>
      <div style="display: flex; flex-direction: column; gap: 10px;">
        <button type="button" class="vx-btn-danger" style="width: 100%;" @click="resolveDiscard(true)">放弃</button>
        <button type="button" class="vx-btn-soft lg" style="width: 100%;" @click="resolveDiscard(false)">继续填写</button>
      </div>
    </VxSheet>
  </div>
</template>

<script setup>
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'
import { addRecipient, deleteRecipient, fetchRecipients, toggleRecipient } from '@/screen/entities/subscription/api'
import { sendEmailCode } from '@/screen/entities/auth/api'
import { areaList } from '@vant/area-data'
import { CHINA_REGIONS, citiesOf } from '@/screen/shared/data/chinaRegions'
import { fetchTomorrowWeather } from '../api'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxGlassIcon from '../components/VxGlassIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxSwitch from '../components/VxSwitch.vue'
import VxStateView from '../components/VxStateView.vue'
import VxSheet from '../components/VxSheet.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const auth = useAuthStore()
const loading = ref(true)
const loadError = ref('')
const recipients = ref([])
const activeCity = ref(null)
const weather = ref(null)
const weatherLoading = ref(false)
let weatherSeq = 0

const addOpen = ref(false)
const confirmAddOpen = ref(false)
const pauseTarget = ref(null)
const confirmTarget = ref(null)
const discardOpen = ref(false)
let discardResolver = null

const submitting = ref(false)
const sendingCode = ref(false)
const codeCountdown = ref(0)
let codeTimer = null
let initialAddSnap = ''

const form = reactive({ name: '', email: '', province: '', city: '', district: '', code: '' })
const menuOpen = ref(false)
const locationName = computed(() => [form.city, form.district].filter(Boolean).join('·'))
const districts = computed(() => {
  if (!form.city || !form.province) return []
  const province = Object.keys(areaList.province_list).find(code => areaList.province_list[code].startsWith(form.province))
  if (!province) return []
  const prefix = province.slice(0, 2)
  const city = Object.keys(areaList.city_list).find(code => code.startsWith(prefix) && areaList.city_list[code].startsWith(form.city))
  const direct = ['11', '12', '31', '50'].includes(prefix)
  if (!city && !direct) return []
  return Object.entries(areaList.county_list).filter(([code]) => code.startsWith(direct ? prefix : city.slice(0, 4))).map(([, name]) => name)
})
const cityOptions = computed(() => citiesOf(form.province))

const userVerifiedEmail = computed(() => (
  auth.hasVerifiedEmail ? String(auth.userInfo?.email || '').trim().toLowerCase() : ''
))
// J7：仅当当前账号已验证邮箱且与填写一致时免验证码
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
  form.district = ''
  const list = citiesOf(form.province)
  form.city = list.length === 1 ? list[0] : ''
}

function addSnap() {
  return JSON.stringify(form)
}

function openAddSheet() {
  form.name = auth.userInfo?.nickName || ''
  form.email = auth.hasVerifiedEmail ? (auth.userInfo?.email || '') : ''
  form.province = ''
  form.city = ''
  form.district = ''
  form.code = ''
  initialAddSnap = addSnap()
  addOpen.value = true
}

function beforeCloseAdd() {
  if (submitting.value) return false
  if (addSnap() === initialAddSnap) return true
  discardOpen.value = true
  return new Promise((resolve) => { discardResolver = resolve })
}

function resolveDiscard(ok) {
  discardOpen.value = false
  const fn = discardResolver
  discardResolver = null
  fn?.(ok)
}

async function loadWeather(item) {
  const seq = ++weatherSeq
  if (!item?.id) {
    weather.value = null
    weatherLoading.value = false
    return
  }
  weatherLoading.value = true
  try {
    const res = await fetchTomorrowWeather(item.id)
    if (seq !== weatherSeq) return
    weather.value = res
  } catch {
    if (seq !== weatherSeq) return
    weather.value = null
  } finally {
    if (seq === weatherSeq) weatherLoading.value = false
  }
}

function selectCity(item) {
  activeCity.value = item
  loadWeather(item)
}

function requestToggle(item) {
  if (item.enabled) {
    pauseTarget.value = item
  } else {
    doToggle(item)
  }
}

async function confirmPause() {
  const target = pauseTarget.value
  pauseTarget.value = null
  if (target) await doToggle(target)
}

async function doToggle(item) {
  const prev = item.enabled
  item.enabled = !prev
  try {
    await toggleRecipient(item.id)
    feedback.success(prev ? '已暂停' + item.city + '的天气邮件' : '已恢复' + item.city + '的天气邮件')
  } catch (err) {
    item.enabled = prev
    feedback.error(err?.message || '切换失败')
  }
}

function stopCodeTimer() {
  if (codeTimer) {
    clearInterval(codeTimer)
    codeTimer = null
  }
}

async function sendCode() {
  if (sendingCode.value || codeCountdown.value > 0) return
  if (!/^[\w.%+-]+@[\w-]+(\.[\w-]+)+$/.test(form.email)) {
    feedback.error('请先填对邮箱')
    return
  }
  sendingCode.value = true
  try {
    await sendEmailCode(form.email, 'SUBSCRIBE')
    feedback.success('验证码已发出')
    stopCodeTimer()
    codeCountdown.value = 60
    codeTimer = window.setInterval(() => {
      codeCountdown.value -= 1
      if (codeCountdown.value <= 0) {
        codeCountdown.value = 0
        stopCodeTimer()
      }
    }, 1000)
  } catch (err) {
    feedback.error(err?.message || '发送失败')
  } finally {
    sendingCode.value = false
  }
}

function requestAddSubmit() {
  if (!form.province || !form.city) return feedback.error('请选择省份和城市')
  if (!/^[\w.%+-]+@[\w-]+(\.[\w-]+)+$/.test(form.email)) return feedback.error('请填写正确的邮箱')
  if (needsEmailCode.value && !/^\d{6}$/.test(form.code)) return feedback.error('请填写 6 位验证码')
  confirmAddOpen.value = true
}

async function submitAdd() {
  if (submitting.value) return
  confirmAddOpen.value = false
  submitting.value = true
  try {
    // J3：后端 EmailRecipient 读取 verifyCode 字段
    await addRecipient({
      name: form.name || auth.userInfo?.nickName || '朋友',
      email: form.email,
      province: form.province,
      city: locationName.value,
      verifyCode: needsEmailCode.value ? form.code : undefined
    })
    feedback.success(`已订阅${locationName.value}天气`)
    initialAddSnap = addSnap()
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
  loadError.value = ''
  try {
    const res = await fetchRecipients()
    recipients.value = Array.isArray(res) ? res : []
    activeCity.value = recipients.value.find((r) => r.enabled) || recipients.value[0] || null
    if (activeCity.value) loadWeather(activeCity.value)
  } catch (err) {
    recipients.value = []
    loadError.value = err?.message || '请检查网络连接后重试'
  } finally {
    loading.value = false
  }
}

onMounted(load)
onBeforeUnmount(stopCodeTimer)
</script>

<style scoped>
.vx-sub-skel { display: flex; flex-direction: column; }

.vx-weather-hero {
  position: relative; border-radius: 32px; min-height: 292px; padding: 20px 22px 24px;
  overflow: hidden; display: flex; flex-direction: column; justify-content: space-between;
  color: #fff; box-shadow: var(--vx-sh-raised);
  background: linear-gradient(155deg, #4b82c8 0%, #6f9cd0 42%, #24405f 100%);
}
.vx-weather-hero.is-rain { background: linear-gradient(155deg, #3c5472 0%, #526a87 45%, #1c2838 100%); }
.vx-weather-hero.is-cloud { background: linear-gradient(155deg, #5d6f85 0%, #8093a8 45%, #2f3b4c 100%); }
.vx-weather-scrim { position: absolute; inset: 0; background: linear-gradient(180deg, rgba(10, 18, 30, .06), rgba(10, 18, 30, .42)); pointer-events: none; }
.vx-weather-pill {
  position: relative; z-index: 2; align-self: flex-start;
  display: inline-flex; align-items: center; gap: 6px; padding: 8px 14px; border-radius: 999px;
  background: rgba(255, 255, 255, .2); font-size: 14px; font-weight: 600;
}
.vx-weather-bottom { position: relative; z-index: 2; display: flex; align-items: flex-end; justify-content: space-between; gap: 12px; }
.vx-weather-place { font-size: 15px; font-weight: 600; opacity: .94; margin-bottom: 4px; }
.vx-weather-temp { font-size: 56px; line-height: 60px; font-weight: 800; letter-spacing: -.04em; font-variant-numeric: tabular-nums; }
.vx-weather-right { text-align: right; }
.vx-weather-text { font-size: 16px; font-weight: 700; }
.vx-weather-low { font-size: 13px; opacity: .88; margin-top: 4px; }

.vx-sub-list-sec { margin-top: 22px; }
.vx-sub-list { display: flex; flex-direction: column; gap: 10px; }
.vx-sub-row {
  padding: 12px 14px; border-radius: 22px; background: var(--card); box-shadow: var(--vx-sh-card);
  display: flex; align-items: center; gap: 12px; cursor: pointer;
}
.vx-sub-row.is-selected { box-shadow: inset 0 0 0 1.5px var(--seed), var(--vx-sh-card); }
.vx-sub-copy { flex: 1; min-width: 0; display: flex; flex-direction: column; gap: 2px; }
.vx-sub-city-line { display: flex; align-items: baseline; gap: 6px; }
.vx-add-city-btn { width: 100%; margin-top: 14px; }
.vx-del-hint { text-align: center; margin: 12px 0 0; }
.vx-del-link { min-height: 44px; padding: 0 12px; color: var(--err); font-weight: 600; }

.vx-add-form { display: flex; flex-direction: column; gap: 12px; }
.vx-region-pair { display: grid; grid-template-columns: 1fr 1fr; gap: 10px; }
.vx-f-col { display: flex; flex-direction: column; gap: 6px; }
.vx-code-row { display: flex; gap: 8px; align-items: center; }
.vx-code-row .vx-field { flex: 1; min-width: 0; }
.vx-code-btn { flex: none; }
</style>
