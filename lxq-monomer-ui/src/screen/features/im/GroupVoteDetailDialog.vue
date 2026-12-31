<template>
  <!-- 群投票详情弹窗：选项 + 实时统计（票数/占比/投票人名单）+ 投票/改票/截止操作；
       外壳用系统 AppModal，主题贴合/焦点圈定/遮罩关闭由其统一保证 -->
  <AppModal :fullscreen="inApp" :model-value="visible" title="群投票详情" placement="center" width="440px"
            :dismissible="!acting" @update:model-value="emit('close')">
    <div v-if="loadError" class="collab-dialog__loading" role="alert">{{ loadError }}</div>
    <div v-else-if="loading || !vote" class="collab-dialog__loading tech-loading tech-loading--inline">投票详情加载中…</div>
    <template v-else>
      <section class="vote-detail__head">
            <h3>{{ vote.title }}</h3>
            <div class="vote-detail__meta">
              <em class="vote-detail__chip">{{ vote.mode === 2 ? '多选' : '单选' }}</em>
              <em class="vote-detail__chip" :class="closed ? 'is-muted' : 'is-active'">{{ closed ? '已截止' : '投票中' }}</em>
              <span>
                <AppAvatar v-if="yundu" :name="participantName(vote.creatorId, vote.creatorName)" :src="members.get(String(vote.creatorId))?.avatar" :size="27" />
                {{ participantName(vote.creatorId, vote.creatorName) }} 发起
              </span>
              <span v-if="vote.endTime">截止 {{ shortTime(vote.endTime) }}</span>
              <span>{{ vote.totalVoters }} 人已投</span>
              <em v-if="vote.federated" class="vote-detail__chip">跨站投票</em>
            </div>
            <p v-if="!closed && !readOnly" class="vote-detail__hint">
              {{ vote.mode === 2 ? '可勾选多个选项' : '请选择一个选项' }}{{ vote.myOptionIds.length ? '，再次提交即改票' : '' }}
            </p>
          </section>

          <ul class="vote-detail__options" aria-label="投票选项">
            <li v-for="option in vote.options" :key="option.optionId">
              <!-- 投票中：可点选行（勾选 + 结果条并排展示，边投边看） -->
              <button v-if="!closed && !readOnly" type="button" class="vote-detail__option"
                      :aria-pressed="isSelected(option)" @click="toggleOption(option)">
                <i class="vote-detail__mark" :class="vote.mode === 2 ? 'is-multi' : 'is-single'">
                  <AppIcon v-if="isSelected(option)" name="check" :size="11" />
                </i>
                <span class="vote-detail__option-main">
                  <span class="vote-detail__option-label">{{ option.content }}</span>
                  <span class="vote-detail__bar" aria-hidden="true"><i :style="{ width: percentOf(option) }"></i></span>
                </span>
                <span class="vote-detail__count">{{ option.ballotCount }}票 · {{ percentOf(option) }}</span>
              </button>
              <!-- 已截止：纯结果展示 -->
              <div v-else class="vote-detail__option is-static">
                <i class="vote-detail__mark is-static-mark">
                  <AppIcon v-if="isSelected(option)" name="check" :size="11" />
                </i>
                <span class="vote-detail__option-main">
                  <span class="vote-detail__option-label">{{ option.content }}</span>
                  <span class="vote-detail__bar" aria-hidden="true"><i :style="{ width: percentOf(option) }"></i></span>
                </span>
                <span class="vote-detail__count">{{ option.ballotCount }}票 · {{ percentOf(option) }}</span>
              </div>
              <!-- 投票人名单（有票才展开） -->
              <ul v-if="option.voters?.length" class="vote-detail__voters" aria-label="投票人名单">
                <li v-for="voter in option.voters" :key="`${option.optionId}-${voter.userId}`">
                  <AppAvatar :name="participantName(voter.userId, voter.displayName)" :size="20"
                             :src="members.get(String(voter.userId))?.avatar || voter.avatar" />
                  <span>{{ participantName(voter.userId, voter.displayName) }}</span>
                  <em v-if="voter.federated || members.get(String(voter.userId))?.federationId"
                      class="vote-detail__remote">跨站</em>
                </li>
              </ul>
              <p v-if="vote.federated && missingVoters(option)" class="vote-detail__hint">
                {{ missingVoters(option) }} 票暂无投票人信息
              </p>
            </li>
          </ul>
        </template>

        <!-- 页脚走 AppModal footer 插槽：投票中给操作，已截止给最终结果说明 -->
        <template v-if="!loadError && !loading && vote" #footer>
          <div class="collab-dialog__actions">
            <AppButton v-if="!closed && !readOnly && isCreator" type="plain" :loading="acting === 'close'" :disabled="Boolean(acting)"
                       @click="closeVote">截止投票</AppButton>
            <AppButton v-if="!closed && !readOnly" :loading="acting === 'cast'"
                       :disabled="!selectedOptionIds.length || Boolean(acting)" @click="submitVote">
              {{ vote.myOptionIds.length ? '改票' : '投票' }}
            </AppButton>
            <span v-else class="vote-detail__mine">{{ closed ? '投票已截止，以上为最终结果' : '群聊已归档，仍可查看投票结果' }}</span>
          </div>
        </template>
  </AppModal>
  <AppConfirm placement="sheet" :state="confirmState" @settle="settle" />
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import { inApp } from '@/screen/shared/native'
import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
const { confirmState, confirm: ask, settle } = useConfirm()
import feedback from '@/utils/feedback'
import { computed, ref, watch } from 'vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { useImStore } from '@/screen/app/store/im'
import { groupMemberName } from '@/screen/entities/im/mentions'
import { useRemarkStore } from '@/screen/app/store/remark'

const props = defineProps({
  visible: { type: Boolean, default: false },
  readOnly: Boolean,
  voteId: { type: [String, Number], default: null },
  groupId: { type: [String, Number], default: null },
  accountId: { type: [String, Number], default: null }
})
const emit = defineEmits(['close'])

const im = useImStore()
const remarks = useRemarkStore()
const members = computed(() => new Map((im.groupMembers[props.groupId] || []).map(member => [String(member.userId), member])))
const yundu = useYundu()

function participantName(userId, fallback) {
  const member = members.value.get(String(userId))
  return member ? groupMemberName(member, remarks) : remarks.displayNameOf(userId, fallback || '群成员')
}

const selectedOptionIds = ref([])
const acting = ref('')
const loading = ref(false)
const loadError = ref('')

const vote = computed(() => (props.voteId ? im.collabVotes[props.voteId] || null : null))
const closed = computed(() => Number(vote.value?.status ?? 0) === 1)
const isCreator = computed(() => vote.value
  && vote.value.creatorId != null && String(vote.value.creatorId) === String(props.accountId))

const totalBallots = computed(() =>
  (vote.value?.options || []).reduce((sum, option) => sum + Number(option.ballotCount || 0), 0))

function missingVoters(option) {
  return Math.max(0, option.ballotCount - (option.voters?.length || 0))
}

function percentOf(option) {
  if (!totalBallots.value) return '0%'
  return `${Math.round((Number(option.ballotCount || 0) / totalBallots.value) * 100)}%`
}

function isSelected(option) {
  if (closed.value) return vote.value.myOptionIds.some((id) => String(id) === String(option.optionId))
  return selectedOptionIds.value.includes(Number(option.optionId))
}

/** 单选点选即替换；多选切换勾选态。 */
function toggleOption(option) {
  const id = Number(option.optionId)
  if (vote.value.mode === 2) {
    const index = selectedOptionIds.value.indexOf(id)
    if (index >= 0) selectedOptionIds.value.splice(index, 1)
    else selectedOptionIds.value.push(id)
    return
  }
  selectedOptionIds.value = [id]
}

function shortTime(value) {
  const raw = String(value || '')
  return raw.includes('T') ? raw.slice(0, 16).replace('T', ' ') : raw.slice(0, 16)
}

watch(() => [props.visible, props.voteId, props.groupId], ([visible, voteId, groupId], _, onCleanup) => {
  if (!visible || !voteId || !groupId) return
  im.loadGroupMembers(groupId).catch(() => {}) // 名录不可用时仍可查看投票快照
  let current = true
  onCleanup(() => { current = false })
  loading.value = true
  loadError.value = ''
  selectedOptionIds.value = []
  im.refreshGroupVote(voteId, groupId).then((detail) => {
    if (!current) return
    if (!detail) loadError.value = '投票详情加载失败'
    else selectedOptionIds.value = (detail.myOptionIds || []).map(Number)
  }).catch((error) => {
    if (current) loadError.value = error?.message || '投票详情加载失败'
  }).finally(() => {
    if (current) loading.value = false
  })
}, { immediate: true })

function close() {
  if (acting.value) return
  emit('close')
}

async function submitVote() {
  if (props.readOnly || !props.voteId || !selectedOptionIds.value.length || acting.value) return
  if (vote.value.mode !== 2 && selectedOptionIds.value.length > 1) {
    feedback.warning('单选投票只能选择一个选项')
    return
  }
  acting.value = 'cast'
  try {
    await im.castGroupVote(props.voteId, selectedOptionIds.value, props.groupId)
    feedback.success(vote.value?.federated ? '投票已提交，正在同步到跨站群' : '投票成功，结果已同步全员')
  } catch (error) {
    feedback.error(error?.message || '投票失败，请稍后重试')
  } finally {
    acting.value = ''
  }
}

async function closeVote() {
  if (props.readOnly || !props.voteId || acting.value) return
  const target = props.voteId
  if (!await ask({title:'提前截止投票？', message:'截止后无法再投票或改票，已有结果会保留。', danger:true, confirmText:'确认截止'})) return
  if (!props.visible || target !== props.voteId || closed.value || acting.value || props.readOnly) return
  acting.value = 'close'
  try {
    await im.closeGroupVote(props.voteId, props.groupId)
    feedback.success('投票已截止')
  } catch (error) {
    feedback.error(error?.message || '截止失败，请稍后重试')
  } finally {
    acting.value = ''
  }
}
</script>

<style scoped>
/* 弹窗外壳（遮罩/面板/标题栏/关闭钮/页脚容器）由共享 AppModal 提供，主题贴合随其全局适配；
   此处仅保留内容层：投票头部、选项与结果条、投票人名单、页脚按钮。
   全部取门户语义变量，随纸墨/纸墨暗色/科技深空蓝三主题自动切换 */
.collab-dialog__loading { padding:24px 0;color:var(--screen-text-muted);font-size:13px;text-align:center; }
/* 页脚按钮区：系统 AppButton 自带主题样式，此处只负责右对齐（与群公告弹窗同款排布） */
.collab-dialog__actions { display:flex;width:100%;flex-wrap:wrap;justify-content:flex-end;align-items:center;gap:8px; }

.vote-detail__head { display:flex;flex-direction:column;gap:8px; }
.vote-detail__head h3 { margin:0;font-size:15px;color:var(--screen-text-strong);line-height:1.4; }
.vote-detail__meta { display:flex;flex-wrap:wrap;align-items:center;gap:8px;overflow-wrap:anywhere;color:var(--screen-text-muted);font-size:11.5px; }
.vote-detail__chip { padding:1px 8px;border-radius:999px;font-size:10.5px;font-style:normal;font-weight:600;color:var(--screen-text-muted);background:var(--screen-bg-wash); }
.vote-detail__chip.is-active { color:var(--screen-color-primary);background:var(--screen-color-primary-soft); }
.vote-detail__hint { margin:0;color:var(--screen-text-muted);font-size:11.5px; }
.vote-detail__options { display:flex;flex-direction:column;gap:8px;margin:13px 0 0;padding:0;list-style:none; }
.vote-detail__options > li { display:flex;flex-direction:column;gap:5px; }
.vote-detail__option { display:flex;align-items:center;gap:9px;width:100%;padding:9px 11px;border:1px solid var(--screen-border-color-light);border-radius:10px;background:var(--screen-bg-soft);text-align:left;cursor:pointer;font-family:inherit;transition:border-color .15s ease,background-color .15s ease; }
.vote-detail__option:hover:not(.is-static) { border-color:var(--screen-border-color); }
.vote-detail__option[aria-pressed='true'] { border-color:var(--screen-color-primary);background:var(--screen-color-primary-soft); }
.vote-detail__option.is-static { cursor:default;background:var(--screen-bg-wash);border-color:transparent; }
.vote-detail__mark { display:inline-flex;flex:0 0 auto;width:18px;height:18px;align-items:center;justify-content:center;border:1.5px solid var(--screen-border-color);border-radius:50%;color:var(--screen-text-on-primary);transition:background-color .15s ease,border-color .15s ease; }
.vote-detail__mark.is-multi { border-radius:5px; }
.vote-detail__option[aria-pressed='true'] .vote-detail__mark,
.vote-detail__option.is-static .vote-detail__mark { background:var(--screen-color-primary);border-color:transparent; }
.vote-detail__option-main { display:flex;flex:1;min-width:0;flex-direction:column;gap:5px; }
.vote-detail__option-label { font-size:12.5px;color:var(--screen-text-primary); }
.vote-detail__bar { height:5px;overflow:hidden;background:var(--screen-bg-wash);border-radius:999px; }
.vote-detail__bar i { display:block;height:100%;background:var(--screen-color-primary);border-radius:999px;transition:width .35s ease; }
.vote-detail__count { flex:0 0 auto;color:var(--screen-text-muted);font-size:11px;white-space:nowrap;font-variant-numeric:tabular-nums; }
.vote-detail__voters { display:flex;flex-wrap:wrap;gap:5px;margin:0;padding:0 0 0 4px;list-style:none; }
.vote-detail__voters li { display:inline-flex;max-width:100%;align-items:center;gap:5px;padding:2px 8px 2px 3px;border-radius:999px;background:var(--screen-bg-wash);color:var(--screen-text-secondary);font-size:11px; }
.vote-detail__voters li > span:not(:first-child) { overflow:hidden;text-overflow:ellipsis;white-space:nowrap; }
.vote-detail__remote { flex:none;color:var(--screen-color-primary);font-size:10.5px;font-style:normal; }
.vote-detail__mine { color:var(--screen-text-muted);font-size:12px; }
</style>
