<template>
  <section class="common-groups">
    <button type="button" :disabled="finding" @click="findCommon">
      {{ finding ? '正在查询…' : '共同群聊' }}{{ commonOpen ? ' · ' + common.length : '' }}
    </button>
    <template v-if="commonOpen">
      <button v-for="group in common" :key="group.groupId" type="button"
              @click="$emit('select', group.groupId)">{{ group.groupName }} ›</button>
      <p v-if="incomplete" role="status">部分群聊加载失败，请重试</p>
      <p v-else-if="!finding && !common.length">还没有共同群聊</p>
    </template>
  </section>
</template>
<script setup>
import { ref, computed, onBeforeUnmount } from 'vue'
import { useImStore } from '@/screen/app/store/im'
import { activeGroupMember } from './compact/compactChat.js'

defineEmits(['select'])
const props = defineProps({userId: {type:[String,Number],required:true}})
const im = useImStore()
let mounted = true
onBeforeUnmount(() => { mounted = false })
const commonOpen = ref(false)
const finding = ref(false)
const incomplete = ref(false)
const common = computed(() => im.groupContacts.filter(group =>
  im.groupMembers[group.groupId]?.some(member =>
    String(member.userId) === String(props.userId) && activeGroupMember(member))))
async function findCommon() {
  if (commonOpen.value && !incomplete.value) {
    commonOpen.value = false
    return
  }
  commonOpen.value = true
  finding.value = true
  incomplete.value = false
  try {
    await im.loadGroupContacts()
    if (im.groupContactsError) incomplete.value = true
    const groups = im.groupContacts.slice()
    for (let i = 0; mounted && i < groups.length; i += 3) {
      const result = await Promise.allSettled(groups.slice(i, i + 3).map(group => im.loadGroupMembers(group.groupId)))
      if (result.some(entry => entry.status === 'rejected')) incomplete.value = true
    }
  } catch {
    incomplete.value = true
  } finally {
    finding.value = false
  }
}

</script>
<style scoped>
.common-groups {display:grid;gap:6px;margin:10px 0}
.common-groups button {min-height:46px;background:var(--lg-surface,var(--screen-bg-soft));color:var(--ink,var(--screen-text-primary));box-shadow:var(--lg-depth);border-radius:20px;padding:10px 14px;text-align:left;overflow-wrap:anywhere}
</style>
