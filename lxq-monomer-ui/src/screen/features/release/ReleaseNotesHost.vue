<template>
  <ReleaseNotesDialog v-if="note" :model-value="visible" :note="note" :current-version="release.currentVersion"
                      :unread-count="release.unreadCount" @dismiss="dismiss" @closed="note = null" />
</template>

<script setup>
import feedback from '@/utils/feedback'
import { computed, onBeforeUnmount, onMounted, ref, shallowRef, watch } from 'vue'
import { useRoute } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useReleaseStore } from '@/screen/app/store/release'
import { notifyState } from '@/screen/features/im/notify'
import ReleaseNotesDialog from './ReleaseNotesDialog.vue'
import { useProfileGuide } from '@/screen/features/user-auth/profileGuide'

const auth = useAuthStore()
const release = useReleaseStore()
const route = useRoute()
const { active: profileGuideActive } = useProfileGuide()
const excludedRoutes = new Set(['UserLogin', 'HrLogin', 'SocialCallback'])
const accountSecurityOpen = computed(() => route.name === 'UserCenter' && route.query.tab === 'security')
const eligible = computed(() => Boolean(auth.isLoggedIn && auth.userInfo && !profileGuideActive.value
  && !accountSecurityOpen.value && route.name && !excludedRoutes.has(route.name)))
const visible = ref(false)
const note = shallowRef(null)
const shownVersions = new Set()
let readyAt = 0
let timer
let poll
let mounted = false

function canPresent() {
  return mounted && eligible.value && !note.value && document.visibilityState === 'visible' && document.hasFocus()
}

function hasBlockingOverlay() {
  if (feedback.messages.length || notifyState.toasts.length || document.querySelector('dialog[open]')) return true
  return [...document.querySelectorAll('[role="dialog"]')].some((element) =>
    element.getClientRects().length && getComputedStyle(element).visibility === 'visible')
}

function schedule({ force = false, delay = 0, retries = 3 } = {}) {
  if (timer !== undefined || !canPresent()) return
  timer = window.setTimeout(() => {
    timer = undefined
    check(force, retries)
  }, Math.max(delay, readyAt - Date.now()))
}

async function check(force, retries) {
  if (!canPresent()) return
  if (hasBlockingOverlay()) {
    if (retries) schedule({ force, delay: 1000, retries: retries - 1 })
    return
  }

  const token = auth.token
  await release.load({ force })
  // 请求期间可能切换账号、打开其它弹窗，或最小化浏览器。
  if (token !== auth.token || !canPresent() || release.error) return
  const latest = release.latestUnread
  if (!latest || shownVersions.has(latest.version)) return
  if (hasBlockingOverlay()) {
    if (retries) schedule({ delay: 1000, retries: retries - 1 })
    return
  }
  shownVersions.add(latest.version)
  note.value = latest
  visible.value = true
}

function dismiss() {
  if (!visible.value) return
  visible.value = false
  release.ack(note.value.version)
}

function cancelCheck() {
  window.clearTimeout(timer)
  timer = undefined
}

function checkOnReturn() {
  if (document.visibilityState === 'visible' && document.hasFocus()) schedule({ force: true })
  else cancelCheck()
}

watch(() => auth.sessionIdentity, () => {
  cancelCheck()
  shownVersions.clear()
  visible.value = false
  note.value = null
  release.reset()
}, { flush: 'sync' })

watch([eligible, () => auth.sessionIdentity], ([allowed]) => {
  cancelCheck()
  if (allowed) {
    readyAt = Date.now() + 1200
    schedule()
  } else {
    visible.value = false
    note.value = null
  }
}, { immediate: true })

onMounted(() => {
  mounted = true
  schedule()
  document.addEventListener('visibilitychange', checkOnReturn)
  window.addEventListener('focus', checkOnReturn)
  window.addEventListener('blur', cancelCheck)
  poll = window.setInterval(() => schedule({ force: true }), 10 * 60 * 1000)
})

onBeforeUnmount(() => {
  mounted = false
  cancelCheck()
  window.clearInterval(poll)
  document.removeEventListener('visibilitychange', checkOnReturn)
  window.removeEventListener('focus', checkOnReturn)
  window.removeEventListener('blur', cancelCheck)
})
</script>
