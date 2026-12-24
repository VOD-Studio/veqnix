import { computed, ref } from 'vue'
import { useAuthStore } from '@/screen/app/store/auth'

const STORAGE_KEY = 'lxq:profile-guide'
const stages = new Set(['space', 'profile', 'security'])

function read() {
  try {
    const value = sessionStorage.getItem(STORAGE_KEY)
    if (!value) return null
    if (/^\d+$/.test(value)) return { userId: value, stage: 'space' }
    const saved = JSON.parse(value)
    if (typeof saved?.userId === 'string' && stages.has(saved.stage)) return saved
  } catch { /* 存储不可用时使用当前页状态。 */ }
  return null
}

const pending = ref(read())

function save(value) {
  pending.value = value
  try {
    if (value) sessionStorage.setItem(STORAGE_KEY, JSON.stringify(value))
    else sessionStorage.removeItem(STORAGE_KEY)
  } catch { /* 存储不可用时使用当前页状态。 */ }
}

export function startProfileGuide(userId, providerName) {
  if (userId != null) save({ userId: String(userId), stage: 'space', providerName })
}

export function useProfileGuide() {
  const auth = useAuthStore()
  const stage = computed(() => auth.isLoggedIn && String(auth.userInfo?.userId) === pending.value?.userId
    ? pending.value.stage : null)
  const active = computed(() => stage.value !== null)
  const providerName = computed(() => active.value ? pending.value?.providerName : undefined)

  function beginProfile() {
    if (stage.value === 'space') save({ ...pending.value, stage: 'profile' })
  }

  function openSecurity() {
    if (active.value && stage.value !== 'security') save({ ...pending.value, stage: 'security' })
  }

  function dismiss() {
    if (active.value) save(null)
  }

  return { active, stage, providerName, beginProfile, openSecurity, dismiss }
}
