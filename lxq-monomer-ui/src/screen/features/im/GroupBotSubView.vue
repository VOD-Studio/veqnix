<template>
  <section class="group-bot" aria-label="群机器人">
    <div class="bot-profile" :class="{ 'is-off': !botState.enabled }">
      <DrawerLandscape />
      <div class="bot-identity">
        <component :is="canEditBot ? 'button' : 'span'" class="bot-photo"
                   :aria-label="canEditBot ? '更换机器人头像' : undefined" :disabled="saving || !canEditBot"
                   @click="avatarInput?.click()">
          <BotPortrait :name="botState.botName" :src="botState.botAvatar" :size="60" />
          <i v-if="canEditBot"><AppIcon name="camera" :size="13" /></i>
        </component>
        <input v-if="canEditBot" ref="avatarInput" type="file" accept="image/png,image/jpeg,image/gif,image/webp" hidden @change="changeAvatar" />
        <div class="bot-name">
          <div>
            <strong :title="botState.botName">{{ botState.botName }}</strong>
            <button v-if="canEditBot" type="button" aria-label="修改机器人昵称" :aria-expanded="editing"
                    :disabled="saving" @click="toggleEdit"><AppIcon name="edit" :size="15" /></button>
          </div>
          <small><i />{{ botState.enabled ? '已启用' : '已停用' }}</small>
        </div>
        <button v-if="canEditBot" type="button" class="bot-power" :disabled="saving" :aria-pressed="botState.enabled"
                :aria-label="botState.enabled ? '停用机器人' : '启用机器人'"
                @click="save({ enabled: !botState.enabled }, botState.enabled ? '已停用群机器人' : '已启用群机器人')">
          <span class="drawer-switch" />
        </button>
      </div>
      <form v-if="editing && canEditBot" class="bot-edit" @submit.prevent="save({ botName: name.trim() }, '群机器人昵称已更新')">
        <input ref="nameInput" aria-label="群机器人昵称" v-model="name" required maxlength="30" :disabled="saving"
               placeholder="输入机器人昵称" @keydown.esc.stop.prevent="toggleEdit" />
        <button class="action" type="submit" :disabled="saving || !name.trim() || name.trim() === botState.botName">保存昵称</button>
      </form>
      <button v-if="canEditBot && botState.botAvatar" class="restore" type="button" :disabled="saving"
              @click="save({ botAvatar: '' }, '已恢复群机器人默认头像')">恢复默认头像</button>
      <p v-if="botState.enabled">在群里 @{{ botState.botName }} 或点头像提问{{ isFederated ? '，跨站成员也可提问' : '' }}；支持风格记忆与全站统一身份。</p>
      <p v-else>机器人已停用，暂不回复群内提问。</p>
      <button v-if="botState.globalBotUserId" type="button" class="bot-dm-link" @click="openDirectChat">
        <AppIcon name="message" :size="14" /> 去和 {{ botState.botName }} 1v1 私聊
      </button>
    </div>

    <section v-if="inApp && !botState.enabled" class="bot-disabled">
      <h3>本群机器人已停用</h3>
      <p>开启后可设置欢迎语、主动接话和每日提醒。自动判断和回复会将消息提交给平台模型，并消耗模型额度。</p>
      <button v-if="canEditBot" class="action" type="button" :disabled="saving"
              @click="save({ enabled: true }, '已启用群机器人')">启用群机器人</button>
    </section>
    <AppSegmented v-else-if="tabs.length" v-model="tab" label="机器人设置" :items="tabs" equal :panel-transition="false">
      <template #item="{ item }">
        <span class="bot-tab"><AppIcon :name="item.icon" :size="16" />{{ item.label }}</span>
      </template>
      <template #panel="{ value }">
        <div v-if="value === 'activity' && canEditBot && options" class="bot-pane">
          <section class="bot-section">
            <h4>全群自动行为 <small>{{ activeCount }} / 3 已选</small></h4>
            <label v-for="item in actions" :key="item.key" class="bot-row">
              <span class="drawer-icon" :class="item.tone"><AppIcon :name="item.icon" :size="18" /></span>
              <span class="bot-copy">{{ item.label }}<small>{{ item.note }}</small></span>
              <input v-model="options[item.key]" :aria-label="item.label" type="checkbox" class="drawer-switch" :disabled="busy" />
            </label>
          </section>
          <section class="bot-section">
            <h4>定时发送 <small>每天 · 服务器时间</small></h4>
            <div v-for="item in schedules" :key="item.key" class="bot-row">
              <span class="drawer-icon" :class="item.tone"><AppIcon :name="item.icon" :size="18" /></span>
              <label class="bot-copy" :for="uid+item.key">{{ item.label }}</label>
              <button type="button" class="schedule-time" :disabled="busy || !options[item.key]"
                      :aria-label="item.label+'时间 '+scheduleDraft[item.key]" aria-haspopup="dialog"
                      @click="editingSchedule = item">
                <AppIcon name="clock" :size="15" />
                <span>{{ scheduleDraft[item.key] }}</span>
                <AppIcon name="chevron-down" :size="13" />
              </button>
              <button type="button" :id="uid+item.key" class="schedule-toggle" role="switch"
                      :aria-label="item.label" :aria-checked="!!options[item.key]"
                      :disabled="busy" @click="options[item.key] = options[item.key] ? '' : scheduleDraft[item.key]">
                <span class="drawer-switch" />
              </button>
            </div>
            <textarea v-if="options.reminderTime" v-model="options.reminderText" maxlength="300" required
                      :disabled="busy" aria-label="每日提醒内容" placeholder="填写提醒内容后即可保存" />
          </section>
          <p class="bot-note"><AppIcon name="bolt" :size="16" />风险提醒和接话会将群消息提交给平台模型，消耗 Token。即使没有接话，判断时也会消耗。</p>
          <button type="button" class="action" :disabled="busy || (Boolean(options.reminderTime) && !options.reminderText?.trim())"
                  @click="persist(true)"><AppIcon name="check" :size="18" />{{ busy ? '处理中…' : '保存全群设置' }}</button>
        </div>
        <div v-else-if="value === 'preference' && personal" class="bot-pane">
          <section class="bot-section preference">
            <h4>我的回复偏好 <small>{{ personal.preference?.length || 0 }} / 300</small></h4>
            <textarea v-model="personal.preference" aria-label="我的回复偏好" rows="4" maxlength="300" :disabled="busy"
                      placeholder="例如，先给结论，再列三条要点" />
            <div class="bot-suggestions" role="group" aria-label="添加回复偏好">
              <button v-for="phrase in suggestions" :key="phrase" type="button"
                      :disabled="busy || personal.preference?.includes(phrase) || withPhrase(phrase).length > 300"
                      @click="personal.preference = withPhrase(phrase)">
                <AppIcon :name="personal.preference?.includes(phrase) ? 'check' : 'plus'" :size="14" />{{ phrase }}
              </button>
            </div>
            <p>只用于你在本群的提问，回答全群可见。请勿填写隐私，清空并保存可删除。</p>
          </section>
          <button type="button" class="action" :disabled="busy" @click="persist(false)">{{ busy ? '处理中…' : '保存偏好' }}</button>
        </div>
        <form v-else-if="value === 'query' && personal && botState.enabled" class="bot-pane" @submit.prevent="search">
          <section class="bot-section bot-fields">
            <h4><AppIcon name="lock" :size="16" />查询其他会话 · 仅自己可见</h4>
            <button v-if="inApp" class="pick-source" type="button" aria-haspopup="dialog"
                    :disabled="busy || !personal.sources.length" @click="draftSource = source; picking = true">
              {{ source?.title || (personal.sources.length ? '选择会话' : '暂无可查询的会话') }}
            </button>
            <label v-else>选择会话
              <select v-model="source" required @change="lines = []">
                <option disabled :value="null">{{ personal.sources.length ? '选择自己参与的群聊或私聊' : '暂无可查询的会话' }}</option>
                <option v-for="item in personal.sources" :key="item.kind + item.id" :value="item">
                  {{ item.kind === 'group' ? '群聊' : '私聊' }} · {{ item.title }}
                </option>
              </select>
            </label>
            <input v-model.trim="keyword" aria-label="搜索聊天内容" maxlength="100" placeholder="关键词，可留空" />
            <textarea v-model.trim="question" aria-label="可选分析问题" maxlength="500" placeholder="可选，填写问题后由 AI 分析" />
            <p>仅显示最近 30 条匹配记录中的文字。填写问题会将这些文字提交给平台模型，结果不会发到群里。</p>
          </section>
          <button class="action" type="submit" :disabled="!source || busy">{{ busy ? '处理中…' : question ? '查询并分析' : '仅查询' }}</button>
          <div v-if="lines.length" class="bot-section" role="status">
            <strong v-if="inApp">仅自己可见 · {{ source?.title }}</strong>
            <p v-for="(line,index) in lines" :key="index" class="bot-line">{{ line }}</p>
            <p v-if="inApp">根据最近 30 条匹配的文字记录整理。结果不会发送到群里。</p>
            <button v-if="inApp" type="button" class="action" @click="lines = []; question = ''; keyword = ''">继续查询</button>
          </div>
        </form>
      </template>
    </AppSegmented>
    <AppModal v-if="inApp && personal && picking" v-model="picking" fullscreen title="选择会话">
      <p>只查询你有权查看的会话。</p>
      <button v-for="item in personal.sources" :key="item.kind + item.id" type="button" class="pick-source"
              :aria-pressed="draftSource === item" @click="draftSource = item">
        {{ item.title }} · {{ item.kind === 'group' ? '群聊' : '私聊' }}
      </button>
      <template #footer>
        <button type="button" class="action" :disabled="!draftSource" @click="selectSource">选定会话</button>
      </template>
    </AppModal>
    <BotTimePicker v-if="canEditBot && options" :schedule="editingSchedule" :time="scheduleDraft[editingSchedule?.key]"
                   @close="editingSchedule = null" @confirm="chooseTime" />
    <p v-if="loading" role="status">正在读取设置…</p>
    <p v-else-if="!personal || (canEditBot && !options)" role="alert">
      部分设置未能加载。<button class="retry" @click="load">重新加载</button>
    </p>
  </section>
</template>

<script setup>
import AppModal from '@/screen/shared/ui/AppModal.vue'
import { inApp } from '@/screen/shared/native'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import AppSegmented from '@/screen/shared/ui/AppSegmented.vue'
import DrawerLandscape from '@/screen/shared/ui/DrawerLandscape.vue'
import { computed, watch, nextTick, useId, ref, onBeforeUnmount, onMounted } from 'vue'
import { useRouter } from 'vue-router'
import feedback from '@/utils/feedback'
import BotTimePicker from './BotTimePicker.vue'
import BotPortrait from './BotPortrait.vue'
import { updateImGroupBot, uploadImFile, fetchBotPersonal, saveBotPreference, queryBotPersonal, fetchBotActivity, saveBotActivity } from '@/screen/entities/im/api'
import { normalizeGroupAvatarUrl } from '@/screen/entities/im/media'

const props = defineProps({
  groupId: { type: [Number, String], required: true },
  botState: { type: Object, required: true },
  canEditBot: Boolean,
  isFederated: Boolean
})
const emit = defineEmits(['saved'])
const router = useRouter()
const avatarInput = ref(null)

function openDirectChat() {
  if (!props.botState?.globalBotUserId) return
  router.push({ path: '/chat', query: { user: String(props.botState.globalBotUserId) } })
}
const name = ref(props.botState.botName)
const saving = ref(false)
let disposed = false
onBeforeUnmount(() => { disposed = true })

const personal = ref(null)
const options = ref(null)
const source = ref(null)
const picking = ref(false)
const draftSource = ref(null)
function selectSource() {
  if (!personal.value?.sources.includes(draftSource.value)) return
  if (source.value !== draftSource.value) {
    clearQuery()
    source.value = draftSource.value
  }
  picking.value = false
}
watch(() => props.botState.enabled, enabled => {
  if (!enabled) picking.value = false
})
const keyword = ref('')
const question = ref('')
const lines = ref([])
const busy = ref(false)
let searchId = 0

const editing = ref(false)
const nameInput = ref(null)
const uid = useId()
const suggestions = ['先说结论', '分点回答', '多举例子']
const withPhrase = phrase => [personal.value.preference?.trim(), phrase].filter(Boolean).join('，')
const actions = [
  { key:'welcome', label:'欢迎新成员', note:'新成员入群时发送欢迎语', icon:'smile', tone:'jade' },
  { key:'review', label:'违规风险提醒', note:'逐条检查，只提醒不处罚', icon:'shield', tone:'amber' },
  { key:'proactive', label:'主动接话', note:'最多每 15 分钟判断一次', icon:'message', tone:'iris' }
]
const schedules = [
  { key:'summaryTime', label:'每日群聊小结', icon:'calendar', tone:'sky', presets:['18:00','20:00','21:00','22:00'] },
  { key:'reminderTime', label:'每日提醒', icon:'bell', tone:'rose', presets:['08:00','09:00','12:00','18:00'] }
]
// 空时间表示停用，抽屉内保留上一次选择，方便重新开启。
const scheduleDraft = ref({ summaryTime:'21:00', reminderTime:'09:00' })
const editingSchedule = ref(null)

function chooseTime(time) {
  const key = editingSchedule.value?.key
  if (key && options.value[key]) {
    scheduleDraft.value[key] = time
    options.value[key] = time
  }
  editingSchedule.value = null
}

const activeCount = computed(() => actions.filter(item => options.value?.[item.key]).length)
const loading = ref(false)
const tab = ref('')
const tabs = computed(() => [
  ...(props.canEditBot && options.value ? [{ value:'activity', label:'自动行为', icon:'bolt' }] : []),
  ...(personal.value ? [{ value:'preference', label:'回复偏好', icon:'sliders' }] : []),
  ...(personal.value && props.botState.enabled ? [{ value:'query', label:'会话查询', icon:'search' }] : [])
])

watch(tabs, items => {
  if (!items.some(item => item.value === tab.value)) tab.value = items[0]?.value || ''
})
watch(tab, (_, previous) => {
  if (previous === 'query') clearQuery()
})

function toggleEdit() {
  editing.value = !editing.value
  name.value = props.botState.botName
  if (editing.value) nextTick(() => nameInput.value?.select())
}

onMounted(load)
async function load() {
  if (loading.value) return
  loading.value = true
  const [group, user] = await Promise.allSettled([
    props.canEditBot && !options.value ? fetchBotActivity(props.groupId) : null,
    !personal.value ? fetchBotPersonal(props.groupId) : null
  ])
  if (disposed) return
  if (typeof group.value?.welcome === 'boolean') {
    options.value = group.value
    for (const { key } of schedules) {
      if (group.value[key]) scheduleDraft.value[key] = group.value[key]
    }
  }
  if (Array.isArray(user.value?.sources)) personal.value = user.value
  loading.value = false
}

async function persist(group) {
  busy.value = true
  try {
    if (group) await saveBotActivity(props.groupId, options.value)
    else await saveBotPreference(props.groupId, personal.value.preference)
    if (!disposed) feedback.success('已保存')
  } catch {
    if (!disposed) feedback.error('保存失败，请检查设置和权限')
  } finally { busy.value = false }
}

function clearQuery() {
  ++searchId
  lines.value = []
  source.value = null
  question.value = keyword.value = ''
}

async function search() {
  if (!source.value || busy.value) return
  const current = source.value
  const id = ++searchId
  lines.value = []
  busy.value = true
  try {
    const result = await queryBotPersonal(props.groupId, { kind: current.kind, id: current.id, keyword: keyword.value, question: question.value })
    if (id === searchId && current === source.value && !disposed) lines.value = result?.length ? result : ['没有匹配的可见文本']
  } catch {
    if (!disposed) feedback.error('会话查询未完成')
  } finally { busy.value = false }
}

async function save(patch, success, file) {
  if (!props.canEditBot || saving.value) return
  saving.value = true
  try {
    if (file) {
      const uploaded = await uploadImFile(file)
      if (disposed || !props.canEditBot) return
      patch.botAvatar = normalizeGroupAvatarUrl(uploaded?.url)
      if (!patch.botAvatar) throw new Error('请重新选择图片并上传')
    }
    const updated = await updateImGroupBot(props.groupId, patch)
    if (patch.botName) editing.value = false
    emit('saved', { ...props.botState, ...patch, ...updated })
    feedback.success(success)
  } catch {
    feedback.error('群机器人配置保存失败，请重试。')
  } finally {
    saving.value = false
  }
}

function changeAvatar(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  if (!/^image\/(png|jpe?g|gif|webp)$/i.test(file.type) || file.size > 10 * 1024 * 1024) {
    feedback.warning('请选择 10MB 以内的 PNG、JPG、GIF 或 WebP 图片。')
    return
  }
  save({}, '群机器人头像已更新', file)
}
</script>

<style scoped>
.group-bot, .bot-pane, .bot-fields { display:grid; grid-template-columns:minmax(0,1fr); gap:12px; font-size:14px; }
.group-bot { color:var(--portal-text); }
.group-bot :is(p,h4) { margin:0; }
.group-bot :is(button,label,input[type=checkbox]) { cursor:pointer; }
.group-bot :disabled { opacity:.52; cursor:default; }
.group-bot p, .bot-copy small, h4 small { line-height:1.55; color:var(--portal-muted); font-size:12px; font-weight:400; overflow-wrap:anywhere; }
.bot-profile { position:relative; isolation:isolate; padding:12px 16px 14px; border-radius:18px; }
.bot-profile.is-off { filter:grayscale(.8); }
.bot-profile p { margin-top:6px; color:var(--portal-text); max-width:78%; }
.bot-profile:has(.bot-edit) p, .bot-profile:has(.restore) p { max-width:100%; }
.bot-profile:has(.bot-edit) :deep(.drawer-landscape), .bot-profile:has(.restore) :deep(.drawer-landscape) { opacity:.48; }
.bot-identity, .bot-name div, .bot-name small, .bot-edit, h4, .bot-row, .bot-note, .action, .bot-tab { display:flex; align-items:center; gap:10px; }
.bot-photo { position:relative; flex:none; }
.bot-photo i { position:absolute; bottom:1px; right:0; display:grid; place-items:center; width:23px; height:23px; border-radius:50%; color:var(--portal-ember); background:var(--portal-surface); box-shadow:0 1px 6px #21134724; }
.bot-name { min-width:0; flex:1; }
.bot-name div { gap:2px; }
.bot-name strong { overflow:hidden; text-overflow:ellipsis; white-space:nowrap; font-size:20px; letter-spacing:.02em; }
.bot-name button { display:grid; place-items:center; width:34px; height:36px; flex:none; color:var(--portal-text); border-radius:10px; }
.bot-name small { font-size:12px; gap:6px; }
.bot-name small i { width:7px; height:7px; background:light-dark(#058761,#3addb3); border-radius:50%; box-shadow:0 0 0 3px #00ab7521; }
.bot-edit { margin:8px 0; }
.restore, .retry { min-height:34px; color:var(--portal-ember); font-weight:600; }
.bot-power { display:grid; place-items:center; min-height:44px; }
.bot-tab { justify-content:center; gap:6px; white-space:nowrap; font-weight:600; font-size:13px; }
.group-bot :deep(.app-segmented__track) { margin-bottom:12px; background:color-mix(in srgb,var(--portal-accent) 6%,var(--portal-soft)); border-radius:13px; padding:4px; }
.group-bot :deep(.app-segmented__item) { padding:0 2px; min-height:40px; }
.group-bot :deep(.app-segmented__item[data-selected=true]) { color:var(--portal-ember); }
.group-bot :deep(.app-segmented__indicator::after) { border-radius:10px; background:var(--portal-surface); box-shadow:0 2px 6px #20183912; }
.bot-section { background:var(--portal-surface); border-radius:16px; padding:6px 16px 9px; border:1px solid var(--portal-hairline); }
.bot-section h4 { min-height:37px; font-size:15px; font-weight:700; gap:6px; }
h4 small { margin-left:auto; font-variant-numeric:tabular-nums; }
.bot-row { min-height:56px; padding-block:6px; }
.bot-row + .bot-row, .bot-line + .bot-line { border-top:1px solid var(--portal-hairline); }
.bot-copy { flex:1; font-weight:550; font-size:14px; }
.bot-copy small { display:block; margin-top:2px; }
.group-bot :is(input:not([type=checkbox]):not([hidden]),textarea,select) {
  display:block; box-sizing:border-box; width:100%; min-width:0; min-height:42px;
  padding:8px 11px; border:1px solid var(--portal-border); border-radius:10px; color:inherit;
  background:var(--portal-bg); font:inherit;
}
.schedule-toggle { min-height:44px; display:grid; place-items:center; flex:none; }
.schedule-time {
  display:flex; align-items:center; justify-content:center; gap:6px; height:38px; min-width:102px;
  border-radius:11px; padding-inline:9px; font:650 15px var(--portal-mono); color:var(--portal-ember);
  background:var(--portal-accent-soft);
}
.schedule-time:enabled:hover { box-shadow:inset 0 0 0 1px var(--portal-accent); }
.group-bot .schedule-time:disabled { opacity:1; color:var(--portal-muted); background:var(--portal-soft); font-weight:500; }
.schedule-time:disabled svg:last-child { display:none; }
@media (max-width:380px) {
  .schedule-time { gap:4px; min-width:80px; font-size:14px; padding-inline:5px; }
  .schedule-time:enabled svg:first-child { display:none; }
}
@media (max-width:340px) {
  .bot-row:has(.schedule-time) .drawer-icon { display:none; }
}
.group-bot textarea { resize:vertical; line-height:1.6; }
.bot-fields, .preference { padding-block:13px; }
.bot-fields label { display:grid; gap:7px; }
.bot-suggestions { display:flex; flex-wrap:wrap; gap:6px; margin-bottom:12px; }
.bot-suggestions button { display:flex; align-items:center; gap:3px; background:var(--portal-accent-soft); color:var(--portal-ember); min-height:36px; padding-inline:9px; border-radius:10px; font-size:13px; }
.bot-suggestions button:enabled:hover { box-shadow:inset 0 0 0 1px var(--portal-accent); }
.preference textarea { margin:6px 0 12px; }
.bot-line { white-space:pre-wrap; padding-block:8px; }
.bot-note { gap:6px; align-items:flex-start; padding:0 4px; }
.bot-note svg, .bot-fields h4 svg { color:var(--portal-ember); flex:none; }
.action { justify-content:center; padding:0 16px; min-height:46px; border-radius:13px; font-weight:650; color:var(--portal-accent-on,var(--portal-on-primary)); background:var(--portal-accent); flex:none; }
.action:not(:disabled) { box-shadow:0 4px 12px color-mix(in srgb,var(--portal-accent) 19%,transparent); }
.action:not(:disabled):hover { filter:brightness(1.09); }
.bot-name button:hover { background:var(--portal-surface); }
@media (max-width:380px) {
  .bot-profile, .bot-section { padding-inline:11px; }
  .bot-tab svg { display:none; }
  .bot-row { gap:6px; }

}
@media (prefers-reduced-motion:no-preference) {
  .bot-pane, .bot-edit, .bot-row + textarea { animation:reveal .22s var(--motion-ease); }
  @keyframes reveal { from { transform:translateY(5px); opacity:0; } }
  .schedule-time { transition:background .18s ease, color .18s ease; }
  .bot-photo :deep(svg) { transition:transform .28s var(--motion-ease); }
  button.bot-photo:hover :deep(.bot-portrait) { transform:translateY(-3px) rotate(7deg); }
}
.bot-dm-link {
  margin-top: 8px;
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 6px 12px;
  border: 0;
  border-radius: 999px;
  background: var(--portal-accent-soft);
  color: var(--portal-accent);
  font-size: 12px;
  font-weight: 600;
  cursor: pointer;
}
.bot-dm-link:hover { filter: brightness(0.96); }

.bot-disabled { padding:28px 16px; text-align:center; color:var(--ink) }
.bot-disabled p { margin:16px 0; color:var(--sub) }
.pick-source { display:block; width:100%; min-height:52px; text-align:left; padding:12px 16px;
  background:var(--lg-surface); box-shadow:var(--lg-depth); color:var(--ink); border:0; border-radius:22px; margin:10px 0 }
.pick-source[aria-pressed=true] { outline:2px solid var(--on) }
</style>
