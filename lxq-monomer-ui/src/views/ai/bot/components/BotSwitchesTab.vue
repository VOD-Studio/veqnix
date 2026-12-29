<template>
  <div class="switches-tab">
    <!-- 总闸门状态条 -->
    <section class="gate-banner" :class="masterEnabled ? 'is-on' : 'is-off'">
      <div class="gate-left">
        <span class="gate-dot" />
        <div>
          <strong>{{ masterEnabled ? '全局机器人正在服务全站全部群聊与私聊' : '全局机器人总闸门已暂停，全部群聊与私聊暂不回复' }}</strong>
          <p>
            {{ masterEnabled
              ? `已开启 ${enabledCount} / ${totalCount} 项能力 · 涉及群管高风险操作需人工确认 · 保存后热生效无需重启`
              : '重新开启总开关后，下方已启用的子能力将立即恢复运行。' }}
          </p>
        </div>
      </div>
      <div class="gate-actions">
        <el-button v-hasPermi="['ai:model:list']" size="small" plain @click="$emit('go-model-config')">前往模型配置</el-button>
        <el-button
          v-if="canEdit"
          size="small"
          :type="masterEnabled ? 'danger' : 'success'"
          plain
          :loading="saving"
          @click="toggleMaster"
        >
          {{ masterEnabled ? '紧急暂停全部响应' : '恢复全局运行' }}
        </el-button>
        <el-button v-if="canEdit" size="small" @click="restoreRecommended">恢复推荐配置</el-button>
        <el-button v-if="canEdit" size="small" type="primary" :loading="saving" @click="submitSave">
          {{ hasPendingChanges ? '保存全部开关（未保存）' : '保存全部开关' }}
        </el-button>
      </div>
    </section>

    <section v-if="canSeeModel" class="porcelain-card">
      <div class="group-head">
        <h2>机器人实际使用的对话模型</h2>
        <div>
          <el-button size="small" :disabled="testing" @click="refreshModel">刷新</el-button>
          <el-button v-hasPermi="['ai:model:test']" size="small" :loading="testing"
                     :disabled="!model?.model" @click="probeModel">测试机器人</el-button>
        </div>
      </div>
      <p v-if="model?.model">
        <strong>{{ model.model }}</strong> · {{ model.provider }} · {{ model.source }}
        · {{ model.proxy ? '经过代理' : '直连' }} · {{ model.reasoning ? '推理参数' : '常规参数' }}
        · {{ modeLabel(model.mode) }}
      </p>
      <p v-else>{{ model?.error || '正在读取模型配置…' }}</p>
      <p v-if="testMessage" role="status">{{ testMessage }}</p>
      <small>测试使用固定消息和无副作用的检测工具，会消耗模型额度，不会读取或发送聊天记录。</small>
    </section>

    <!-- 三组 19 项真实功能开关 -->
    <section v-for="group in groups" :key="group.title" class="porcelain-card">
      <div class="group-head">
        <div class="group-head__left">
          <h2>{{ group.title }}</h2>
          <span class="count-pill">{{ groupEnabledCount(group) }} / {{ group.items.length }} 开启</span>
        </div>
        <span class="group-sub">{{ group.subtitle }}</span>
      </div>

      <div class="feature-grid">
        <div
          v-for="item in group.items"
          :key="item.key"
          class="feature-item"
          :class="{ 'is-off': !featureForm[item.key] }"
        >
          <div class="feature-item__top">
            <div class="feature-item__title">
              <strong>{{ item.title }}</strong>
              <span v-if="item.badge" class="cap-badge" :data-tone="item.tone || 'neutral'">{{ item.badge }}</span>
            </div>
            <el-switch
              v-model="featureForm[item.key]"
              :disabled="!canEdit"
              :aria-label="item.title"
              @change="hasPendingChanges = true"
            />
          </div>
          <p>{{ item.desc }}</p>
        </div>
      </div>
    </section>

    <div class="security-foot">
      <span>密钥安全提示：本页仅展示模型与外部 API 就绪状态，不展示任何 API 密钥明文；AI 管理员与超级管理员均可维护全部群能力开关。</span>
    </div>
  </div>
</template>

<script setup>
import { currentModel, testBotModel } from '@/api/ai/model'
import { checkPermi } from '@/utils/permission'
import { computed, onMounted, onActivated, ref } from 'vue'
import { ElMessage } from 'element-plus'

const props = defineProps({
  featureForm: { type: Object, required: true },
  capabilities: { type: Object, default: () => ({}) },
  saving: { type: Boolean, default: false },
  canEdit: { type: Boolean, default: true }
})

const emit = defineEmits(['save', 'toggle-master', 'go-model-config'])
const hasPendingChanges = ref(false)

const canSeeModel = checkPermi(['ai:model:list'])
const model = ref(null)
const testing = ref(false)
const testMessage = ref('')
const modeLabel = mode => ({
  DEFAULT: '自动检测工具兼容性',
  RESPONSES: 'Responses 工具调用',
  NO_REASONING: '工具调用时关闭推理',
  TEXT_ONLY: '仅文字回复'
})[mode]

async function refreshModel() {
  if (!canSeeModel) return
  testMessage.value = ''
  try {
    model.value = (await currentModel()).data?.bot || { error: '服务端尚未提供模型状态' }
  } catch {
    model.value = { error: '读取失败，请点击刷新重试' }
  }
}
onMounted(refreshModel)
onActivated(() => { if (model.value) refreshModel() })

async function probeModel() {
  testing.value = true
  testMessage.value = ''
  try {
    const { data } = await testBotModel()
    await refreshModel()
    const tool = data.toolCalled ? '工具调用成功' : data.mode === 'TEXT_ONLY' ? '不支持工具，已切换文字回复' : '模型未调用检测工具'
    testMessage.value = `${data.model} 回复成功，${tool}，用时 ${data.latencyMs} 毫秒`
  } catch {
    testMessage.value = '测试未通过，请检查当前模型配置及错误提示。'
  } finally {
    testing.value = false
  }
}

const groups = computed(() => {
  const cap = props.capabilities || {}
  const searchList = cap.searchProviders || []
  const media = cap.mediaActive || {}
  return [
    {
      title: '全局机器人核心控制',
      subtitle: '总开关关闭后，全部私聊与群聊立即暂停响应',
      items: [
        {
          key: 'feature.global_bot.enabled',
          title: '全局机器人总开关',
          desc: '总闸门：关闭后全局机器人在私聊和所有群聊中暂停响应，联系人显示离线。',
          badge: '核心闸门',
          tone: 'accent'
        },
        {
          key: 'feature.global_bot.private_chat.enabled',
          title: '1v1 私聊自动回复',
          desc: '允许全站用户直接与全局机器人私聊（支持文字、图片、语音、视频、文件及全部工具能力）。'
        },
        {
          key: 'feature.global_bot.group_chat.enabled',
          title: '群聊机器人响应（@提及与 AI 话题）',
          desc: '控制全局机器人在全站群聊中是否响应 @提及以及 AI 话题主动判断接话。'
        },
        {
          key: 'feature.global_bot.auto_friend.enabled',
          title: '全员默认好友与自动建会话',
          desc: '自动为存量及新注册用户建立全局机器人默认私聊会话并发送欢迎语。'
        },
        {
          key: 'feature.global_bot.style_memory.enabled',
          title: '用户性格与说话风格记忆',
          desc: '从私聊与群聊中持续采集发言样本并自动提炼、更新每位用户的性格与说话风格档案。'
        },
        {
          key: 'feature.global_bot.style_mirror.enabled',
          title: '「以彼之道还施彼身」风格模仿',
          desc: '回复时自动读取对应用户的性格与风格档案，用贴合对方节奏的说话风格交流。'
        }
      ]
    },
    {
      title: '群聊协作与自动化能力',
      subtitle: '高风险群管操作执行前均需人工二次确认',
      items: [
        {
          key: 'feature.group_bot.collab.enabled',
          title: '群协作能力（投票 / 任务 / 公告 / 置顶）',
          desc: '允许机器人协助群成员发起或查询投票、群任务、更新群公告与管理置顶消息。'
        },
        {
          key: 'feature.group_bot.admin.enabled',
          title: '群管理辅助（改群名 / 禁言 / 移出 / 邀请）',
          desc: '允许群主或管理员通过确认卡片执行改群名、禁言解禁、移出或邀请成员。',
          badge: '需人工确认',
          tone: 'warn'
        },
        {
          key: 'feature.group_bot.game.enabled',
          title: '代开游戏房间',
          desc: '允许私聊或群聊请求机器人代开五子棋、斗地主、牛马杀、红中麻将或狼人杀房间。'
        },
        {
          key: 'feature.group_bot.activity.enabled',
          title: '群自动行为（欢迎 / 风险提醒 / 主动接话）',
          desc: '总控入群欢迎语、风险提醒与主动接话；主动定时群聊小结遵循全局策略默认关闭。',
          badge: '不主动总结',
          tone: 'neutral'
        },
        {
          key: 'feature.group_bot.personal_query.enabled',
          title: '个人回复偏好与跨会话私密查询',
          desc: '控制群设置中的「我的回复偏好」和「查询其他会话（仅自己可见）」入口。'
        },
        {
          key: 'feature.group_bot.public_tools.enabled',
          title: '全站公共资料检索（知识库 / 论坛 / 公开岗位）',
          desc: '允许机器人在私聊和群聊中查询平台公共知识库、公开论坛帖子评论与在招岗位。'
        }
      ]
    },
    {
      title: '外部 API 与多模态能力开关',
      subtitle: '凭据与模型在「模型配置」统一维护，此处仅控制机器人是否可调用',
      items: [
        {
          key: 'feature.web_search.enabled',
          title: '联网搜索与实时新闻',
          desc: '允许通过 Tavily / DeepSeek Search 检索网页信息与实时新闻。',
          badge: searchList.length ? `已就绪 · ${searchList.join(' / ')}` : '未配置密钥',
          tone: searchList.length ? 'ok' : 'muted'
        },
        {
          key: 'feature.weather.enabled',
          title: '和风天气查询与预报',
          desc: '控制每日天气邮件推送及机器人实时天气查询。',
          badge: cap.weatherReady ? '已就绪 · 和风天气' : '未配置凭据',
          tone: cap.weatherReady ? 'ok' : 'muted'
        },
        {
          key: 'feature.image_gen.enabled',
          title: 'AI 生成图片',
          desc: '允许机器人在私聊或群聊中调用生图模型发送图片。',
          badge: media.image ? `已就绪 · ${media.image}` : '未配置模型',
          tone: media.image ? 'ok' : 'muted'
        },
        {
          key: 'feature.video_gen.enabled',
          title: 'AI 生成视频',
          desc: '允许机器人调用生视频模型生成短视频并发送。',
          badge: media.video ? `已就绪 · ${media.video}` : '未配置模型',
          tone: media.video ? 'ok' : 'muted'
        },
        {
          key: 'feature.voice_tts.enabled',
          title: '语音合成（TTS）',
          desc: '允许机器人将回复文字合成为语音消息发送。',
          badge: media.voice ? `已就绪 · ${media.voice}` : '未配置模型',
          tone: media.voice ? 'ok' : 'muted'
        },
        {
          key: 'feature.voice_transcribe.enabled',
          title: '语音转文字（STT）',
          desc: '控制聊天语音转文字及机器人听取语音附件能力。',
          badge: media.transcribe ? `已就绪 · ${media.transcribe}` : '未配置模型',
          tone: media.transcribe ? 'ok' : 'muted'
        },
        {
          key: 'feature.video_vision.enabled',
          title: '视频内容理解',
          desc: '允许机器人理解私聊或群聊发送的视频附件内容。',
          badge: media.video_vision ? `已就绪 · ${media.video_vision}` : '未配置模型',
          tone: media.video_vision ? 'ok' : 'muted'
        }
      ]
    }
  ]
})

const masterEnabled = computed(() => Boolean(props.featureForm['feature.global_bot.enabled']))
const totalCount = computed(() => groups.value.reduce((acc, g) => acc + g.items.length, 0))
const enabledCount = computed(() =>
  groups.value.reduce((acc, g) => acc + g.items.filter((i) => Boolean(props.featureForm[i.key])).length, 0)
)

function groupEnabledCount(group) {
  return group.items.filter((i) => Boolean(props.featureForm[i.key])).length
}

function toggleMaster() {
  emit('toggle-master', !masterEnabled.value)
}

function submitSave() {
  hasPendingChanges.value = false
  emit('save')
}

function restoreRecommended() {
  const cap = props.capabilities || {}
  const media = cap.mediaActive || {}
  const readyExternal = {
    'feature.web_search.enabled': Boolean((cap.searchProviders || []).length),
    'feature.weather.enabled': Boolean(cap.weatherReady),
    'feature.image_gen.enabled': Boolean(media.image),
    'feature.video_gen.enabled': Boolean(media.video),
    'feature.voice_tts.enabled': Boolean(media.voice),
    'feature.voice_transcribe.enabled': Boolean(media.transcribe),
    'feature.video_vision.enabled': Boolean(media.video_vision)
  }
  for (const g of groups.value) {
    for (const item of g.items) {
      if (Object.prototype.hasOwnProperty.call(readyExternal, item.key)) {
        props.featureForm[item.key] = readyExternal[item.key]
      } else {
        props.featureForm[item.key] = true
      }
    }
  }
  hasPendingChanges.value = true
  ElMessage.info('已恢复推荐配置（核心能力全开、外部能力按已就绪状态启用），请点击「保存全部开关」生效')
}
</script>

<style scoped>
.switches-tab {
  display: flex;
  flex-direction: column;
  gap: 18px;
}

.gate-banner {
  border-radius: 14px;
  padding: 14px 18px;
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 14px;
  flex-wrap: wrap;
}

.gate-banner.is-on {
  border: 1px solid color-mix(in srgb, #18a957 26%, transparent);
  background: color-mix(in srgb, #18a957 6%, var(--admin-surface, #fff));
}

.gate-banner.is-off {
  border: 1px solid color-mix(in srgb, #dc2626 28%, transparent);
  background: color-mix(in srgb, #dc2626 6%, var(--admin-surface, #fff));
}

.gate-left {
  display: flex;
  align-items: center;
  gap: 12px;
  min-width: 0;
}

.gate-dot {
  width: 10px;
  height: 10px;
  border-radius: 50%;
  flex: none;
  background: #18a957;
}

.gate-banner.is-off .gate-dot {
  background: #dc2626;
}

.gate-left strong {
  font-size: 14px;
  color: var(--admin-text, var(--el-text-color-primary));
}

.gate-left p {
  margin: 3px 0 0;
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.gate-actions {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.porcelain-card {
  background: var(--admin-surface, var(--el-bg-color));
  border: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  border-radius: 16px;
  padding: 18px 20px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.group-head {
  display: flex;
  align-items: baseline;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.group-head__left {
  display: flex;
  align-items: center;
  gap: 10px;
}

.group-head h2 {
  margin: 0;
  font-size: 15px;
  font-weight: 650;
  color: var(--admin-text, var(--el-text-color-primary));
}

.count-pill {
  font-size: 11px;
  padding: 2px 8px;
  border-radius: 999px;
  color: var(--admin-muted, var(--el-text-color-secondary));
  background: var(--admin-header, var(--el-fill-color-light));
  font-variant-numeric: tabular-nums;
}

.group-sub {
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.feature-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(310px, 1fr));
  gap: 10px;
}

.feature-item {
  border: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  border-radius: 12px;
  padding: 13px 14px;
  background: var(--admin-surface, var(--el-bg-color));
  display: flex;
  flex-direction: column;
  gap: 6px;
  transition: opacity 0.16s ease, background-color 0.16s ease;
}

.feature-item.is-off {
  opacity: 0.72;
  background: var(--admin-striped, var(--el-fill-color-lighter));
}

.feature-item__top {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 10px;
}

.feature-item__title {
  display: flex;
  align-items: center;
  flex-wrap: wrap;
  gap: 6px;
}

.feature-item__title strong {
  font-size: 13px;
  font-weight: 650;
  color: var(--admin-text, var(--el-text-color-primary));
}

.feature-item p {
  margin: 0;
  font-size: 12px;
  line-height: 1.55;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.cap-badge {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
}

.cap-badge[data-tone='accent'] {
  color: var(--admin-link, #5a3fd9);
  background: var(--admin-selected, #eeeaff);
}

.cap-badge[data-tone='warn'] {
  color: #9a520a;
  background: color-mix(in srgb, #d97706 14%, transparent);
}

.cap-badge[data-tone='ok'] {
  color: #0f7b48;
  background: color-mix(in srgb, #18a957 12%, transparent);
}

.cap-badge[data-tone='neutral'],
.cap-badge[data-tone='muted'] {
  color: var(--admin-muted, var(--el-text-color-secondary));
  background: var(--admin-header, var(--el-fill-color-light));
}

.security-foot {
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
  padding: 0 4px;
}
</style>
