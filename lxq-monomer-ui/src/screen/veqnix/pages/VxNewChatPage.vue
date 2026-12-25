<template>
  <div class="vx-page is-inner vx-newchat">
    <VxTopBar title="发起群聊" back-label="返回消息" :edge-fade="edgeFade" @back="goBack('/chat')">
      <template #right>
        <VxGlass tag="button" type="button" class="vx-top-circle vx-tap" :radius="23" aria-label="搜索好友" @click="searchOpen = !searchOpen">
          <VxIcon name="search" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <!-- 已选头像冒出区（严格复刻 AppNewChat） -->
    <div v-if="selectedUsers.length" class="vx-picked-tray">
      <button
        v-for="(u, i) in selectedUsers.slice(0, 5)"
        :key="u.userId"
        type="button"
        class="vx-picked-av vx-tap"
        :class="{ 'is-center': selectedUsers.length >= 3 && i === 1 }"
        :aria-label="`移除 ${u.displayName}`"
        @click="toggleUser(u)"
      >
        <VxAvatar :src="u.avatar" :name="u.displayName" :size="selectedUsers.length >= 3 && i === 1 ? 68 : 54" floating />
      </button>
    </div>

    <!-- 搜索框（点右上角展开） -->
    <div v-if="searchOpen" class="vx-field vx-nc-field">
      <VxIcon name="search" :size="20" style="color: var(--sub);" />
      <input v-model.trim="keyword" type="search" placeholder="按名字或账号找人" aria-label="搜索联系人" />
      <button v-if="keyword" type="button" @click="keyword = ''"><VxIcon name="circle-x" :size="18" style="color: var(--sub);" /></button>
    </div>

    <!-- 群名称输入 -->
    <div class="vx-field vx-nc-field">
      <input v-model.trim="groupName" type="text" maxlength="32" placeholder="给群起个名字（选填）" aria-label="群名称" />
    </div>

    <div class="vx-sec-head">
      <h2>{{ keyword ? '搜索结果' : '最近聊过的' }}</h2>
    </div>

    <div v-if="loading" class="vx-nc-skel">
      <div v-for="i in 5" :key="i" class="vx-skel" style="height: 58px; border-radius: 18px;"></div>
    </div>

    <div v-else-if="contacts.length" class="vx-nc-list">
      <button
        v-for="u in contacts"
        :key="u.userId"
        type="button"
        class="vx-nc-row vx-tap"
        @click="toggleUser(u)"
      >
        <VxAvatar :src="u.avatar" :name="u.displayName" :size="48" :online="u.online" />
        <div class="vx-nc-copy">
          <div class="vx-row-title">{{ u.displayName }}</div>
          <div class="vx-caption">{{ u.sub }}</div>
        </div>
        <span class="vx-check-dot" :class="{ 'is-checked': selectedMap.has(String(u.userId)) }">
          <VxIcon v-if="selectedMap.has(String(u.userId))" name="check" :size="16" />
        </span>
      </button>
    </div>

    <p v-else class="vx-callout" style="color: var(--sub); text-align: center; padding: 36px 0;">
      没有找到可邀请的好友
    </p>

    <!-- 底部固定建群按钮 -->
    <div class="vx-nc-dock">
      <button
        type="button"
        class="vx-btn-solid vx-nc-submit"
        :disabled="selectedUsers.length < 2 || creating"
        @click="createGroup"
      >
        {{ creating ? '正在建群…' : submitLabel }}
      </button>
    </div>
  </div>
</template>

<script setup>
import { computed, inject, onMounted, ref, watch } from 'vue'
import { useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { fetchImUsers } from '@/screen/entities/im/api'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const goBack = inject('vx-go-back', () => {})
const router = useRouter()
const auth = useAuthStore()
const im = useImStore()
const remarks = useRemarkStore()

const searchOpen = ref(false)
const keyword = ref('')
const groupName = ref('')
const loading = ref(true)
const creating = ref(false)
const fetchedUsers = ref([])
const selectedUsers = ref([])

const selectedMap = computed(() => new Set(selectedUsers.value.map((u) => String(u.userId))))

const submitLabel = computed(() => {
  const n = selectedUsers.value.length
  if (n < 2) return `再选 ${2 - n} 个人就能建群`
  return `建群，${n + 1} 个人`
})

const contacts = computed(() => {
  const myId = String(auth.userInfo?.userId || '')
  const map = new Map()
  if (!keyword.value) {
    for (const c of (im.conversations || [])) {
      if (c.chatType === 'group' || c.groupId || !c.peerUserId || c.peerBot) continue
      const id = String(c.peerUserId)
      if (id === myId || map.has(id)) continue
      map.set(id, {
        userId: c.peerUserId,
        displayName: remarks.displayNameOf(c.peerUserId, c.peerNickName || c.peerUsername) || '好友',
        avatar: c.peerAvatar || '',
        online: Boolean(c.online),
        sub: c.online ? '在线' : (c.peerUserName || '最近聊过')
      })
    }
  }
  for (const u of fetchedUsers.value) {
    if (u.bot) continue
    const id = String(u.userId)
    if (id === myId || map.has(id)) continue
    map.set(id, {
      userId: u.userId,
      displayName: remarks.displayNameOf(u.userId, u.nickName || u.userName) || '好友',
      avatar: u.avatar || '',
      online: Boolean(u.online),
      sub: u.online ? '在线' : (u.signature || u.userName || '')
    })
  }
  return [...map.values()]
})

function toggleUser(u) {
  const id = String(u.userId)
  if (selectedMap.value.has(id)) {
    selectedUsers.value = selectedUsers.value.filter((x) => String(x.userId) !== id)
  } else {
    selectedUsers.value = [...selectedUsers.value, u]
  }
}

let timer = 0
async function loadUsers(kw = '') {
  loading.value = true
  try {
    const res = await fetchImUsers({ keyword: kw || undefined, pageSize: 30 })
    fetchedUsers.value = Array.isArray(res) ? res : (res?.records || res?.rows || [])
  } catch {
    fetchedUsers.value = []
  } finally {
    loading.value = false
  }
}

watch(keyword, (val) => {
  clearTimeout(timer)
  timer = window.setTimeout(() => loadUsers(val), 250)
})

async function createGroup() {
  if (selectedUsers.value.length < 2 || creating.value) return
  creating.value = true
  try {
    const fallbackName = [auth.displayName, ...selectedUsers.value.slice(0, 2).map((u) => u.displayName)].filter(Boolean).join('、')
    const conv = await im.startGroup({
      name: groupName.value || fallbackName.slice(0, 24),
      memberIds: selectedUsers.value.map((u) => u.userId)
    })
    if (conv?.groupId) {
      await router.replace({ path: '/chat', query: { groupId: String(conv.groupId) } })
    } else {
      goBack('/chat')
    }
  } catch (err) {
    feedback.error(err?.message || '建群失败，再试一次')
  } finally {
    creating.value = false
  }
}

onMounted(() => loadUsers(''))
</script>

<style scoped>
.vx-newchat {
  padding-bottom: calc(104px + var(--vx-safe-bottom));
}

.vx-top-circle {
  width: 46px;
  height: 46px;
  color: var(--ink);
}

.vx-picked-tray {
  display: flex;
  align-items: center;
  justify-content: center;
  gap: 14px;
  min-height: 82px;
  margin-bottom: 18px;
}

.vx-picked-av {
  transition: transform .3s var(--vx-ease-pop);
}

.vx-nc-field {
  margin-bottom: 12px;
}

.vx-nc-skel {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-nc-list {
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.vx-nc-row {
  width: 100%;
  padding: 10px 0;
  display: flex;
  align-items: center;
  gap: 12px;
  text-align: left;
}

.vx-nc-copy {
  flex: 1;
  min-width: 0;
}

.vx-nc-dock {
  position: fixed;
  left: 0;
  right: 0;
  bottom: 0;
  padding: 12px 20px calc(18px + var(--vx-safe-bottom));
  background: linear-gradient(rgba(var(--bg0), 0), rgba(var(--bg0), .92) 40%, var(--bg));
  z-index: 30;
}

.vx-nc-submit {
  width: 100%;
  max-width: 520px;
  margin: 0 auto;
  display: flex;
}
</style>
