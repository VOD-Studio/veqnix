<template>
  <!-- 群任务详情弹窗：确认统计 + 已确认/未确认名单 + 确认/完结操作；
       外壳用系统 AppModal，主题贴合/焦点圈定/遮罩关闭由其统一保证 -->
  <AppModal :fullscreen="inApp" :model-value="visible" title="群任务详情" placement="center" width="400px"
            :dismissible="!acting" @update:model-value="emit('close')">
    <div v-if="loadError" class="collab-dialog__loading" role="alert">{{ loadError }}</div>
    <div v-else-if="loading || !task" class="collab-dialog__loading tech-loading tech-loading--inline">任务详情加载中…</div>
    <template v-else>
      <section class="task-detail__head">
            <h3>{{ task.title }}</h3>
            <p v-if="task.description" class="task-detail__desc">{{ task.description }}</p>
            <div class="task-detail__meta">
              <span>
                <AppAvatar v-if="yundu" :name="participantName(task.creatorId, task.creatorName)" :src="members.get(String(task.creatorId))?.avatar" :size="27" />
                <AppIcon v-else name="user" :size="12" /> {{ participantName(task.creatorId, task.creatorName) }} 发起
              </span>
              <span v-if="task.remindTime"><AppIcon name="clock" :size="12" />
                提醒 {{ shortTime(task.remindTime) }}{{ task.remindSent ? '（已提醒）' : '' }}</span>
              <em class="task-detail__chip" :class="statusClass">{{ statusLabel }}</em>
            </div>
            <!-- 确认进度条：一眼看出整体确认率 -->
            <div class="task-detail__progress" role="img"
                 :aria-label="`已确认 ${task.confirmedCount} 人，共 ${task.total} 人`">
              <i :style="{ width: progressPercent }"></i>
            </div>
            <p class="task-detail__stats" :data-tone="allDone ? 'done' : undefined">
              已确认 {{ task.confirmedCount }}/{{ task.total }}
              <template v-if="!allDone"> · 待确认 {{ task.pendingCount }} 人</template>
              <template v-else> · 全部已确认</template>
            </p>
          </section>

          <section v-if="task.items?.length && (!inApp || task.status !== 2)" class="task-detail__items" aria-label="任务清单">
            <h4>清单 {{ task.itemDoneCount }}/{{ task.items.length }}</h4>
            <label v-for="item in task.items" :key="item.itemId" :class="{ 'is-done': item.done }">
              <input type="checkbox" :checked="item.done" :disabled="!canToggle(item)"
                     @click.prevent="toggleItem(item)" />
              <span>{{ item.content }}</span>
              <small v-if="item.done">
                <AppAvatar v-if="yundu && item.doneBy" :name="participantName(item.doneBy, item.doneByName)" :src="members.get(String(item.doneBy))?.avatar" :size="22" />
                {{ participantName(item.doneBy, item.doneByName) }} 已完成
              </small>
              <small v-else-if="item.assigneeId">
                <AppAvatar v-if="yundu" :name="participantName(item.assigneeId, item.assigneeName)" :src="members.get(String(item.assigneeId))?.avatar" :size="22" />
                {{ participantName(item.assigneeId, item.assigneeName) }}负责
              </small>
            </label>
          </section>

          <p v-if="inApp && task.status === 2" role="status">这项任务已取消，无需继续确认。你仍然可以查看取消前的确认名单。</p>
          <p v-else-if="inApp && task.status === 1" role="status">{{ participantName(task.creatorId, task.creatorName) }}已完结这项任务。</p>
          <p v-else-if="inApp && !task.myConfirmed && task.items?.some(item => item.done && sameId(item.doneBy, accountId))" role="status">
            清单进度已保存。准备就绪后，还需点下方的「我确认」。
          </p>
          <!-- 名单页签：未确认在前（默认），已确认名单随后 -->
          <div class="task-detail__tabs" role="tablist">
            <button type="button" role="tab" :aria-selected="tab === 'pending'" :class="{ 'is-active': tab === 'pending' }"
                    @click="tab = 'pending'">未确认（{{ pendingMembers.length }}）</button>
            <button type="button" role="tab" :aria-selected="tab === 'done'" :class="{ 'is-active': tab === 'done' }"
                    @click="tab = 'done'">已确认（{{ doneMembers.length }}）</button>
          </div>
          <ul class="task-detail__list" aria-label="确认名单">
            <li v-for="member in activeMembers" :key="member.userId"
                :class="{ 'is-done': tab === 'done' }">
              <AppAvatar :name="participantName(member.userId, member.displayName)" :src="member.avatar" :size="30" />
              <span class="task-detail__name">{{ participantName(member.userId, member.displayName) }}</span>
              <small v-if="tab === 'done' && member.confirmTime">{{ shortTime(member.confirmTime) }}</small>
              <i v-else-if="sameId(member.userId, accountId)" class="task-detail__me">我</i>
            </li>
            <li v-if="!activeMembers.length" class="task-detail__empty">
              {{ tab === 'done' ? '还没有人确认' : '全部成员已确认' }}
            </li>
          </ul>
        </template>

        <!-- 页脚走 AppModal footer 插槽；任务已结束时无操作，插槽内容为空则不渲染页脚 -->
        <template v-if="!readOnly && !loadError && !loading && task && task.status === 0" #footer>
          <div class="collab-dialog__actions">
            <template v-if="isCreator">
              <AppButton type="danger" :loading="acting === 'cancel'" :disabled="Boolean(acting)" @click="finishTask(true)">
                取消任务
              </AppButton>
              <AppButton type="plain" :loading="acting === 'finish'" :disabled="Boolean(acting)" @click="finishTask(false)">
                完结任务
              </AppButton>
            </template>
            <AppButton v-if="task.myConfirmed === false" :loading="acting === 'confirm'" :disabled="Boolean(acting)"
                       @click="confirmTask">我确认</AppButton>
            <span v-else-if="task.myConfirmed === true" class="task-detail__mine">
              <AppIcon name="check" :size="13" /> 我已确认
            </span>
          </div>
        </template>
  </AppModal>
</template>

<script setup>
import { useYundu } from '@/screen/shared/theme/yundu'
import { inApp } from '@/screen/shared/native'
import feedback from '@/utils/feedback'
import { computed, ref, watch } from 'vue'
import AppButton from '@/screen/shared/ui/AppButton.vue'
import AppModal from '@/screen/shared/ui/AppModal.vue'
import AppAvatar from '@/screen/shared/ui/AppAvatar.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import { groupMemberName } from '@/screen/entities/im/mentions'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useImStore } from '@/screen/app/store/im'

const props = defineProps({
  visible: { type: Boolean, default: false },
  readOnly: Boolean,
  taskId: { type: [String, Number], default: null },
  groupId: { type: [String, Number], default: null },
  /** 当前登录用户ID（"我"标记与创建者判定） */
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

const tab = ref('pending')
const acting = ref('')
const loading = ref(false)
const loadError = ref('')

const sameId = (left, right) => left != null && right != null && String(left) === String(right)

const task = computed(() => (props.taskId ? im.collabTasks[props.taskId] || null : null))
const isCreator = computed(() => task.value && sameId(task.value.creatorId, props.accountId))
const doneMembers = computed(() => (task.value?.confirms || []).filter((member) => member.confirmed))
const pendingMembers = computed(() => (task.value?.confirms || []).filter((member) => !member.confirmed))
const activeMembers = computed(() => (tab.value === 'done' ? doneMembers.value : pendingMembers.value))
const allDone = computed(() => task.value && task.value.total > 0
  && task.value.confirmedCount === task.value.total)
const progressPercent = computed(() => (task.value?.total
  ? `${Math.round((task.value.confirmedCount / task.value.total) * 100)}%` : '0%'))
const STATUS_LABELS = { 0: '进行中', 1: '已完结', 2: '已取消' }
const statusLabel = computed(() => STATUS_LABELS[task.value?.status] ?? '')
const statusClass = computed(() => (task.value?.status === 0 ? 'is-active' : 'is-muted'))

function canToggle(item) {
  return !props.readOnly && !acting.value && task.value.status === 0 && task.value.myConfirmed != null
    && (!item.assigneeId || sameId(item.assigneeId, props.accountId) || isCreator.value)
}

async function toggleItem(item) {
  if (!canToggle(item)) return
  acting.value = 'item'
  try {
    await im.updateGroupTaskItem(props.taskId, item.itemId, !item.done, props.groupId)
  } catch (error) {
    feedback.error(error?.message || '清单更新失败，请稍后重试')
  } finally {
    acting.value = ''
  }
}

function shortTime(value) {
  const raw = String(value || '')
  return raw.includes('T') ? raw.slice(0, 16).replace('T', ' ') : raw.slice(0, 16)
}

watch(() => [props.visible, props.taskId, props.groupId], ([visible, taskId, groupId], _, onCleanup) => {
  if (!visible || !taskId || !groupId) return
  let current = true
  onCleanup(() => { current = false })
  tab.value = 'pending'
  loading.value = true
  loadError.value = ''
  im.refreshGroupTask(taskId, groupId).then((detail) => {
    if (current && !detail) loadError.value = '任务详情加载失败'
  }).catch((error) => {
    if (current) loadError.value = error?.message || '任务详情加载失败'
  }).finally(() => {
    if (current) loading.value = false
  })
}, { immediate: true })

function close() {
  if (acting.value) return
  emit('close')
}

async function confirmTask() {
  if (props.readOnly || !props.taskId || acting.value) return
  acting.value = 'confirm'
  try {
    await im.confirmGroupTask(props.taskId, props.groupId)
    feedback.success('已确认')
  } catch (error) {
    feedback.error(error?.message || '确认失败，请稍后重试')
  } finally {
    acting.value = ''
  }
}

async function finishTask(cancel) {
  if (props.readOnly || !props.taskId || acting.value) return
  acting.value = cancel ? 'cancel' : 'finish'
  try {
    await im.finishGroupTask(props.taskId, cancel, props.groupId)
    feedback.success(cancel ? '任务已取消' : '任务已完结')
  } catch (error) {
    feedback.error(error)
  } finally {
    acting.value = ''
  }
}
</script>

<style scoped>
/* 弹窗外壳（遮罩/面板/标题栏/关闭钮/页脚容器）由共享 AppModal 提供，主题贴合随其全局适配；
   此处仅保留内容层：任务头部、名单页签、列表与页脚按钮 */
.collab-dialog__loading { padding:24px 0;color:var(--screen-text-muted);font-size:13px;text-align:center; }
/* 页脚按钮区：系统 AppButton 自带主题样式，此处只负责右对齐（与群公告弹窗同款排布） */
.collab-dialog__actions { display:flex;width:100%;flex-wrap:wrap;justify-content:flex-end;align-items:center;gap:8px; }

.task-detail__head { display:flex;flex-direction:column;gap:8px; }
.task-detail__head h3 { margin:0;font-size:15px;color:var(--screen-text-strong);line-height:1.4; }
.task-detail__desc { margin:0;color:var(--screen-text-secondary);font-size:12.5px;line-height:1.55;white-space:pre-wrap;word-break:break-word; }
.task-detail__meta { display:flex;flex-wrap:wrap;align-items:center;gap:10px;color:var(--screen-text-muted);font-size:11.5px; }
.task-detail__meta span { display:inline-flex;align-items:center;gap:4px; }
.task-detail__chip { padding:1px 8px;border-radius:999px;font-size:10.5px;font-style:normal;font-weight:600;color:var(--screen-text-muted);background:var(--screen-bg-wash); }
.task-detail__chip.is-active { color:var(--screen-color-primary);background:var(--screen-color-primary-soft); }
.task-detail__progress { height:6px;overflow:hidden;background:var(--screen-bg-wash);border-radius:999px; }
.task-detail__progress i { display:block;height:100%;background:var(--screen-color-primary);border-radius:999px;transition:width .35s ease; }
.task-detail__stats { margin:0;font-size:12px;font-weight:600;color:var(--screen-text-secondary); }
.task-detail__stats[data-tone='done'] { color:var(--screen-color-primary); }
.task-detail__items { display:flex;flex-direction:column;gap:4px;margin-top:13px; }
.task-detail__items h4 { margin:0 0 2px;font-size:12px;color:var(--screen-text-secondary); }
.task-detail__items label { display:flex;align-items:center;gap:9px;min-height:36px;padding:4px 8px;border-radius:8px;background:var(--screen-bg-soft);font-size:12.5px;color:var(--screen-text-primary); }
.task-detail__items input { flex:none;width:15px;height:15px;accent-color:var(--screen-color-primary); }
.task-detail__items span { flex:1;min-width:0;overflow-wrap:anywhere; }
.task-detail__items small { flex:none;color:var(--screen-text-secondary);font-size:11px; }
.task-detail__items .is-done span { color:var(--screen-text-secondary);text-decoration:line-through; }
.task-detail__tabs { display:flex;gap:6px; }
.task-detail__tabs button { flex:1;padding:7px 0;border-radius:8px;border:1px solid var(--screen-border-color-light);color:var(--screen-text-secondary);font-size:12px;font-weight:600;background:transparent;transition:border-color .15s ease,color .15s ease; }
.task-detail__tabs button:hover:not(.is-active) { color:var(--screen-text-primary);border-color:var(--screen-border-color); }
.task-detail__tabs button.is-active { color:var(--screen-text-on-primary);background:var(--screen-color-primary);border-color:transparent; }
.task-detail__list { display:flex;flex-direction:column;gap:4px;margin:0;padding:0;list-style:none;max-height:220px;overflow:auto; }
.task-detail__list li { display:flex;align-items:center;gap:9px;padding:6px 8px;border-radius:8px;background:var(--screen-bg-soft);font-size:12.5px;color:var(--screen-text-primary); }
.task-detail__list li.is-done { background:var(--screen-color-primary-soft); }
.task-detail__name { flex:1;min-width:0;overflow:hidden;text-overflow:ellipsis;white-space:nowrap; }
.task-detail__list small { color:var(--screen-text-muted);font-size:11px; }
.task-detail__me { padding:1px 6px;border-radius:999px;background:var(--screen-color-cinnabar);color:var(--screen-text-on-primary);font-size:10px;font-style:normal;font-weight:600; }
.task-detail__empty { justify-content:center;color:var(--screen-text-muted);font-size:12px; }
.task-detail__mine { display:inline-flex;align-items:center;gap:4px;color:var(--screen-color-primary);font-size:12.5px;font-weight:600; }
/* 正文块间距：原由弹窗容器的 gap 提供，改用 AppModal 后在内容层补回 */
.task-detail__head + .task-detail__tabs, .task-detail__items + .task-detail__tabs, .task-detail__tabs + .task-detail__list { margin-top:13px; }
</style>
