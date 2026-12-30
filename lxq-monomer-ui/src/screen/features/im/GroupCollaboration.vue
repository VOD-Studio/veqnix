<template>
  <button type="button" class="group-row compact-chat-panel__button" @click="show">任务与投票　〉</button>
  <AppModal :model-value="open" title="任务与投票" placement="sheet" @update:model-value="open = false">
    <div class="tabs">
      <button v-for="(label,index) in ['进行中','已结束']" :key="label" type="button"
              :aria-pressed="finished === Boolean(index)" @click="finished = Boolean(index)">{{ label }}</button>
    </div>
    <section class="cards">
      <button v-for="row in filtered" :key="row.key" type="button" @click="selected = row">
        <small>{{ row.task ? '群任务' : '群投票' }}　{{ im.groupDisplayName(groupId, row.data.creatorId, row.data.creatorName) }}</small>
        <strong>{{ row.data.title }}</strong>
        <span v-if="row.task">{{ row.data.confirmedCount }} / {{ row.data.total }} 人已确认</span>
        <span v-else>{{ row.data.totalVoters }} 人已投票</span>
      </button>
      <p v-if="busy" role="status">正在读取…</p>
      <p v-else-if="!filtered.length">当前记录中没有{{ finished ? '已结束' : '进行中' }}的任务或投票。</p>
      <button v-if="failed" type="button" @click="show">部分记录未能读取，点此重试</button>
      <button v-if="more && !busy" type="button" @click="fetchPage">加载更早记录</button>
    </section>
    <template v-if="!readOnly" #footer>
      <AppButton type="plain" @click="creating='task'">发起任务</AppButton>
      <AppButton @click="creating='vote'">发起投票</AppButton>
    </template>
  </AppModal>
  <GroupTaskCreateDialog v-if="creating==='task'" visible :group-id="groupId" :can-federate="canFederate" @created="show" @close="creating=''" />
  <GroupVoteCreateDialog v-if="creating==='vote'" visible :group-id="groupId" :can-federate="canFederate" @created="show" @close="creating=''" />
  <GroupTaskDetailDialog v-if="selected?.task" visible :read-only="readOnly" :task-id="selected.id"
                         :group-id="groupId" :account-id="accountId" @close="selected=null" />
  <GroupVoteDetailDialog v-else-if="selected" visible :read-only="readOnly" :vote-id="selected.id"
                         :group-id="groupId" :account-id="accountId" @close="selected=null" />
</template>

<script setup>
import { computed, ref, onBeforeUnmount } from 'vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import { searchImGroupMessages } from '@/screen/entities/im/api'
import { useImStore } from '@/screen/app/store/im'
import GroupTaskCreateDialog from './GroupTaskCreateDialog.vue'
import GroupVoteCreateDialog from './GroupVoteCreateDialog.vue'
import GroupTaskDetailDialog from './GroupTaskDetailDialog.vue'
import GroupVoteDetailDialog from './GroupVoteDetailDialog.vue'

const props = defineProps({groupId:[String, Number], accountId:[String, Number], readOnly:Boolean, canFederate:Boolean})
const im = useImStore()
const open = ref(false), finished = ref(false), busy = ref(false), more = ref(false), failed = ref(false)
const rows = ref([]), selected = ref(null), creating = ref('')
let page = 1, generation = 0
onBeforeUnmount(() => { generation++ })
const filtered = computed(() => rows.value.map(row => ({
  ...row, data: (row.task ? im.collabTasks : im.collabVotes)[row.id]
})).filter(row => row.data && Boolean(Number(row.data.status)) === finished.value))

function show() {
  open.value = true
  finished.value = more.value = failed.value = false
  page = 1
  rows.value = []
  fetchPage()
}

async function fetchPage() {
  const request = ++generation
  busy.value = true
  try {
    // Use the same history visibility rules as message search, including join time and hidden messages.
    const result = await searchImGroupMessages(props.groupId, {category:'collaboration', pageNum:page, pageSize:12})
    if (generation !== request) return
    const unique = new Map()
    for (const message of result.records || []) {
      if (![10,11].includes(Number(message.msgType))) continue
      const task = Number(message.msgType) === 10
      let card
      try { card = JSON.parse(message.content) } catch { continue }
      if (!card) continue
      const id = task ? card.taskId : card.voteId
      const key = (task ? 't' : 'v') + id
      if (/^[1-9]\d*$/.test(id) && !rows.value.some(r=>r.key===key)) unique.set(key,{id,key,task})
    }
    const next = [...unique.values()]
    for (let i=0; i<next.length; i+=3) {
      if (generation !== request) return
      const batch = next.slice(i,i+3)
      const loaded = await Promise.allSettled(batch.map(r => r.task
        ? im.refreshGroupTask(r.id,props.groupId) : im.refreshGroupVote(r.id,props.groupId)))
      if (generation !== request) return
      loaded.forEach((res,j) => {
        if (res.status==='fulfilled') rows.value.push(batch[j])
        else failed.value = true
      })
    }
    page++
    more.value = Boolean(result.hasMore)
  } catch { if (generation === request) failed.value = true }
  finally { if (generation === request) busy.value = false }
}
</script>

<style scoped>
.group-row {width:100%;min-height:48px;padding:12px 16px;border-radius:20px;display:flex;justify-content:space-between;background:var(--lg-surface,var(--screen-bg-soft));color:var(--ink,var(--screen-text-primary));box-shadow:var(--lg-depth);font-size:15px;text-align:left}
.tabs,.cards {display:grid;gap:10px}
.tabs {grid-template-columns:1fr 1fr;background:var(--portal-soft);border-radius:25px;padding:4px}
.tabs button,.cards button {min-height:41px;border-radius:21px;color:inherit}
.tabs button[aria-pressed=true],.cards button {background:var(--lg-surface,var(--portal-surface));box-shadow:var(--lg-depth)}
.cards {margin-block:16px;max-height:51dvh;overflow:auto;padding:5px}
.cards button {display:grid;gap:7px;text-align:left;padding:15px;overflow-wrap:anywhere}
.cards span {color:var(--portal-accent);font-size:13px}
</style>
