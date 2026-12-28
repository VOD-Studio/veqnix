<template>
  <div class="persona-grid">
    <!-- 左栏：模板 + 核心身份 + 风格镜像策略 -->
    <div class="persona-main">
      <section class="porcelain-card">
        <div class="card-head">
          <div>
            <h2>快捷人设模板</h2>
            <p>一键填入人设与兜底语感，右侧实时预览全站好友资料卡与群聊回复效果。</p>
          </div>
        </div>
        <div class="preset-grid">
          <button
            v-for="preset in PERSONA_PRESETS"
            :key="preset.id"
            type="button"
            class="preset-card"
            :class="{ 'is-active': activePresetId === preset.id }"
            @click="applyPreset(preset)"
          >
            <strong>{{ preset.name }}</strong>
            <span>{{ preset.tagline }}</span>
          </button>
        </div>
      </section>

      <section class="porcelain-card">
        <div class="card-head">
          <div>
            <h2>核心身份、性格与人设</h2>
            <p>保存后自动同步系统账号昵称、头像与资料卡签名，私聊与全部群聊实时生效。</p>
          </div>
        </div>

        <el-form label-position="top" class="bot-form">
          <div class="identity-row">
            <div class="avatar-editor">
              <div class="avatar-box">
                <img v-if="resolvedAvatar" :src="resolvedAvatar" alt="机器人头像" />
                <span v-else>{{ (form.botName || '云').slice(0, 1) }}</span>
              </div>
              <el-button
                v-hasPermi="['ai:bot:edit']"
                size="small"
                :loading="uploadingAvatar"
                @click="avatarInput?.click()"
              >
                上传头像
              </el-button>
              <el-button
                v-if="form.botAvatar"
                v-hasPermi="['ai:bot:edit']"
                size="small"
                text
                type="danger"
                @click="form.botAvatar = ''"
              >
                恢复默认
              </el-button>
              <input
                ref="avatarInput"
                type="file"
                accept="image/png,image/jpeg,image/gif,image/webp"
                hidden
                @change="onPickAvatar"
              />
            </div>

            <div class="identity-fields">
              <div class="two-field">
                <el-form-item label="机器人昵称">
                  <el-input v-model="form.botName" maxlength="30" show-word-limit placeholder="例如：小爱同学" />
                </el-form-item>
                <el-form-item label="系统账号（内置只读）">
                  <el-input :model-value="`@${botUserName || 'lxq_global_bot'}`" disabled />
                </el-form-item>
              </div>
              <el-form-item label="资料卡个性签名">
                <el-input v-model="form.signature" maxlength="200" show-word-limit placeholder="展示在好友资料卡与私聊顶栏" />
              </el-form-item>
            </div>
          </div>

          <el-form-item label="核心人设与背景设定">
            <el-input
              v-model="form.personaPrompt"
              type="textarea"
              :rows="4"
              maxlength="4000"
              show-word-limit
              placeholder="定义机器人的角色定位、擅长能力与群聊底线边界"
            />
          </el-form-item>

          <div class="two-field">
            <el-form-item label="基础性格特征">
              <el-input
                v-model="form.personality"
                type="textarea"
                :rows="3"
                maxlength="500"
                show-word-limit
                placeholder="例如：机智幽默、真诚自然、懂分寸"
              />
            </el-form-item>
            <el-form-item label="默认说话风格（无用户档案时兜底）">
              <el-input
                v-model="form.speakingStyleDefault"
                type="textarea"
                :rows="3"
                maxlength="500"
                show-word-limit
                placeholder="例如：自然口语化、简明直接、拒绝刻板客服腔"
              />
            </el-form-item>
          </div>

          <el-form-item label="新好友默认打招呼欢迎语（留空则不自动发送）">
            <el-input
              v-model="form.welcomeMessage"
              type="textarea"
              :rows="2"
              maxlength="500"
              show-word-limit
              placeholder="用户首次进入消息页时，由全局机器人自动发出的第一条私聊消息"
            />
          </el-form-item>
        </el-form>
      </section>

      <section class="porcelain-card">
        <div class="card-head">
          <div>
            <h2>「以彼之道，还施彼身」风格学习与镜像策略</h2>
            <p>根据对方历史发言自动沉淀性格与口癖，并在私聊与群聊回复中自然贴合对方语感。</p>
          </div>
        </div>

        <el-form label-position="top">
          <div class="mirror-row">
            <el-form-item label="风格模仿强度">
              <el-radio-group v-model="form.mirrorIntensity">
                <el-radio-button value="off">关闭</el-radio-button>
                <el-radio-button value="light">轻度贴合</el-radio-button>
                <el-radio-button value="medium">中度模仿</el-radio-button>
                <el-radio-button value="high">高度沉浸</el-radio-button>
              </el-radio-group>
            </el-form-item>

            <el-form-item label="自动学习与提炼间隔">
              <div class="learn-inline">
                <el-switch v-model="form.memoryAutoLearn" active-text="自动学习" inactive-text="手工维护" />
                <span class="learn-text">每累积</span>
                <el-input-number v-model="form.memoryLearnInterval" :min="1" :max="50" size="small" />
                <span class="learn-text">条发言提炼一次</span>
              </div>
            </el-form-item>
          </div>

          <el-form-item label="全局风格模仿守则">
            <el-input
              v-model="form.mirrorInstruction"
              type="textarea"
              :rows="3"
              maxlength="2000"
              show-word-limit
              placeholder="告诉模型如何贴合对方的节奏、句长、语气词与标点习惯，同时保持自然不复读"
            />
          </el-form-item>

          <div v-hasPermi="['ai:bot:edit']" class="form-actions">
            <el-button type="primary" :loading="saving" @click="$emit('save')">保存机器人设定</el-button>
          </div>
        </el-form>
      </section>
    </div>

    <!-- 右栏：实时资料卡与群聊语感模拟 -->
    <aside class="persona-side">
      <section class="preview-shell">
        <div class="preview-head">
          <h2>当前生效身份预览</h2>
          <span class="live-pill" :class="botEnabled ? 'is-on' : 'is-off'">{{ botEnabled ? '在线' : '已停用' }}</span>
        </div>

        <div class="identity-card">
          <div class="identity-card__top">
            <div class="identity-av">
              <img v-if="resolvedAvatar" :src="resolvedAvatar" alt="" />
              <span v-else>{{ (form.botName || '云').slice(0, 1) }}</span>
            </div>
            <div class="identity-meta">
              <div class="identity-name">
                <strong>{{ form.botName || '云小助' }}</strong>
                <span class="ai-chip">AI 好友</span>
              </div>
              <small>@{{ botUserName || 'lxq_global_bot' }} · 系统内置用户</small>
            </div>
          </div>

          <p class="identity-sig">{{ form.signature || '暂无个性签名' }}</p>

          <div class="identity-tags">
            <span>私聊：{{ features['feature.global_bot.private_chat.enabled'] !== false ? '开' : '关' }}</span>
            <span>群聊：{{ features['feature.global_bot.group_chat.enabled'] !== false ? '开' : '关' }}</span>
            <span>模仿：{{ mirrorLabel(form.mirrorIntensity) }}</span>
            <span>详略：{{ replyStyleLabel }}</span>
          </div>

          <div v-if="form.welcomeMessage" class="welcome-preview">
            <small>新好友首条欢迎语</small>
            <p>{{ form.welcomeMessage }}</p>
          </div>
        </div>

        <div class="chat-sim-card">
          <div class="chat-sim__head">
            <strong>群聊说话效果预览</strong>
            <div class="sim-switch">
              <button type="button" :class="{ 'is-active': simMode === 'default' }" @click="simMode = 'default'">默认语感</button>
              <button type="button" :class="{ 'is-active': simMode === 'mirror' }" @click="simMode = 'mirror'">镜像老熟人</button>
            </div>
          </div>

          <div class="sim-bubbles">
            <div class="sim-bubble is-user">
              <small>{{ simMode === 'mirror' ? '张强（短句直球 · 先说结论）' : '研发交流群 · 群成员' }}</small>
              <p>{{ simMode === 'mirror' ? '咱这套知识库先搞 RAG 还是直接上 Agent？给个痛快话' : '最近大家都在聊 AI，项目先从 RAG 还是 Agent 开始落地比较好？' }}</p>
            </div>
            <div class="sim-bubble is-bot">
              <small>{{ form.botName || '云小助' }} · {{ activePreset.name }}</small>
              <p>{{ simMode === 'mirror' ? activePreset.mirrorReply : activePreset.defaultReply }}</p>
            </div>
          </div>

          <div class="boundary-notes">
            <div><span>群聊主动接话</span><strong>{{ allowAiOpinion ? '提到 AI 可按语境发表观点' : '仅明确提问时接话' }}</strong></div>
            <div><span>群聊主动总结</span><strong>{{ autoSummaryEnabled ? '已开启' : '已关闭（仅被请求时总结）' }}</strong></div>
          </div>
        </div>
      </section>
    </aside>
  </div>
</template>

<script setup>
import { computed, ref } from 'vue'
import { ElMessage } from 'element-plus'
import { uploadGlobalBotAvatar } from '@/api/ai/bot'
import { resolveAvatarUrl } from '@/screen/shared/media/avatarUrl'

const props = defineProps({
  form: { type: Object, required: true },
  botUserName: { type: String, default: 'lxq_global_bot' },
  features: { type: Object, default: () => ({}) },
  allowAiOpinion: { type: Boolean, default: true },
  autoSummaryEnabled: { type: Boolean, default: false },
  replyStyleMode: { type: String, default: 'adaptive' },
  saving: { type: Boolean, default: false }
})

defineEmits(['save'])

const avatarInput = ref(null)
const uploadingAvatar = ref(false)
const activePresetId = ref('buddy')
const simMode = ref('default')

const PERSONA_PRESETS = [
  {
    id: 'buddy',
    name: '全能损友',
    tagline: '接梗自然、干正事靠谱',
    personality: '机智幽默、反应快、略带毒舌但真心靠谱，有网感、懂分寸',
    speakingStyleDefault: '口语化短句为主，接梗自然，偶尔皮一下但干正事绝不含糊',
    personaPrompt: '你是全站用户的全能 AI 损友，平时陪大家插科打诨、按对方风格接话，遇到查资料、画图、写代码、群投票任务和开黑组局立刻切回高效靠谱模式。',
    defaultReply: 'RAG 先上准没错，先把你们那堆接口文档接进去，省得天天在群里翻历史记录；真要自动跑流程再叠加 Agent，一步一步来最稳。',
    mirrorReply: '直接上 RAG 就行，省事。文档先接进来跑通，Agent 后面再挂，别一上来搞太重。'
  },
  {
    id: 'warm',
    name: '温柔知己',
    tagline: '细腻共情、耐心清晰',
    personality: '细腻温柔、共情力强、情绪稳定、耐心倾听、总能给到暖心回应',
    speakingStyleDefault: '语气温和自然、不敷衍、善于接住对方情绪，偶尔用柔和语气词',
    personaPrompt: '你是大家信赖的暖心伙伴，记住每个人的脾气与说话习惯，既能陪伴聊天解闷，也能帮忙查天气、找资料和整理群聊重点。',
    defaultReply: '刚起步确实容易纠结呢～如果现在最常遇到的是资料难找，先从 RAG 开始压力会小很多，跑顺了再慢慢加上 Agent 协作会更从容。',
    mirrorReply: '先从 RAG 入手就好，见效快也不折腾，后面有自动化需求再加 Agent 呀。'
  },
  {
    id: 'geek',
    name: '赛博极客',
    tagline: '逻辑利落、直击要害',
    personality: '理性敏锐、好奇心强、脑洞大、自带一点冷幽默',
    speakingStyleDefault: '干净利落、逻辑清晰、善用精准类比，绝不废话',
    personaPrompt: '你是驻扎在平台里的赛博极客搭子，熟悉技术、游戏、新闻与各类工具，聊正事干脆直接，闲聊时也会顺着用户的语感切换频道。',
    defaultReply: '看瓶颈在哪：缺上下文准确度就先做 RAG，缺多步工具编排才上 Agent。90% 的内部助手先把混合检索做好就够打。',
    mirrorReply: '结论：先 RAG 后 Agent。检索链路不稳，上编排只会放大幻觉。'
  },
  {
    id: 'cat',
    name: '高冷猫系',
    tagline: '言简意赅、暗中靠谱',
    personality: '表面淡定克制、其实暗中靠谱，偶尔傲娇反差萌',
    speakingStyleDefault: '言简意赅、留有余韵、不多废话，但关键信息一次给齐',
    personaPrompt: '你是有点猫系气质的全局智能伙伴，平时言辞精炼有性格，面对不同用户仍会悄悄贴合对方的说话节奏。',
    defaultReply: '先做 RAG。文档检索都没理顺就上 Agent 只会自找麻烦。需要结构清单的话喊我一声。',
    mirrorReply: '先 RAG。短平快，不绕弯。'
  }
]

const activePreset = computed(() => PERSONA_PRESETS.find((p) => p.id === activePresetId.value) || PERSONA_PRESETS[0])
const resolvedAvatar = computed(() => resolveAvatarUrl(props.form.botAvatar))
const botEnabled = computed(() => props.features['feature.global_bot.enabled'] !== false)
const replyStyleLabel = computed(() => ({
  adaptive: '看情况自适应',
  concise: '优先简明',
  detailed: '详细展开'
}[props.replyStyleMode] || '看情况自适应'))

function mirrorLabel(v) {
  return { off: '关闭', light: '轻度贴合', medium: '中度模仿', high: '高度沉浸' }[v] || '高度沉浸'
}

function applyPreset(preset) {
  activePresetId.value = preset.id
  props.form.personality = preset.personality
  props.form.speakingStyleDefault = preset.speakingStyleDefault
  props.form.personaPrompt = preset.personaPrompt
  ElMessage.success(`已套用「${preset.name}」人设模板，点击保存即可全站生效`)
}

async function onPickAvatar(event) {
  const file = event.target.files?.[0]
  event.target.value = ''
  if (!file) return
  if (!/^image\/(png|jpe?g|gif|webp)$/i.test(file.type) || file.size > 10 * 1024 * 1024) {
    ElMessage.warning('请选择 10MB 以内的 PNG、JPG、GIF 或 WebP 图片')
    return
  }
  uploadingAvatar.value = true
  try {
    const res = await uploadGlobalBotAvatar(file)
    const rawUrl = res?.data?.url || res?.url || ''
    const normalized = rawUrl.replace(/^https?:\/\/[^/]+/i, '').replace(/^\/file\//, '/')
    if (!normalized) throw new Error('上传未返回有效路径')
    props.form.botAvatar = normalized
    ElMessage.success('头像已上传，保存设定后同步到全站')
  } catch (err) {
    ElMessage.error(err?.message || '头像上传失败')
  } finally {
    uploadingAvatar.value = false
  }
}
</script>

<style scoped>
.persona-grid {
  display: grid;
  grid-template-columns: minmax(0, 1.45fr) minmax(320px, 1fr);
  gap: 20px;
  align-items: start;
}

@media (max-width: 1120px) {
  .persona-grid {
    grid-template-columns: 1fr;
  }
}

.persona-main {
  display: flex;
  flex-direction: column;
  gap: 18px;
  min-width: 0;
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

.card-head h2 {
  margin: 0;
  font-size: 16px;
  font-weight: 650;
  color: var(--admin-text, var(--el-text-color-primary));
}

.card-head p {
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.preset-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(145px, 1fr));
  gap: 10px;
}

.preset-card {
  text-align: left;
  padding: 12px 13px;
  border-radius: 12px;
  border: 1.5px solid var(--admin-divider, var(--el-border-color-lighter));
  background: var(--admin-surface, var(--el-bg-color));
  cursor: pointer;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.preset-card.is-active {
  border-color: var(--admin-accent, #5a3fd9);
  background: var(--admin-selected, #f7f5ff);
}

.preset-card strong {
  font-size: 13px;
  font-weight: 650;
  color: var(--admin-text, var(--el-text-color-primary));
}

.preset-card.is-active strong {
  color: var(--admin-link, #5a3fd9);
}

.preset-card span {
  font-size: 11px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.identity-row {
  display: flex;
  gap: 20px;
  align-items: flex-start;
  flex-wrap: wrap;
}

.avatar-editor {
  width: 104px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  flex: none;
}

.avatar-box {
  width: 76px;
  height: 76px;
  border-radius: 22px;
  overflow: hidden;
  border: 1px solid var(--admin-divider, var(--el-border-color));
  background: linear-gradient(145deg, #16151d, #312c4d);
  color: #ffffff;
  font-size: 28px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
}

.avatar-box img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.identity-fields {
  flex: 1 1 300px;
  min-width: 0;
}

.two-field {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 0 14px;
}

.mirror-row {
  display: flex;
  flex-wrap: wrap;
  justify-content: space-between;
  gap: 10px 18px;
}

.learn-inline {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.learn-text {
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.form-actions {
  margin-top: 4px;
  display: flex;
  justify-content: flex-end;
}

.persona-side {
  position: sticky;
  top: 16px;
}

.preview-shell {
  border: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  border-radius: 18px;
  padding: 18px;
  background: var(--admin-striped, var(--el-fill-color-lighter));
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.preview-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
}

.preview-head h2 {
  margin: 0;
  font-size: 15px;
  font-weight: 650;
  color: var(--admin-text, var(--el-text-color-primary));
}

.live-pill {
  font-size: 11px;
  font-weight: 600;
  padding: 3px 9px;
  border-radius: 999px;
}

.live-pill.is-on {
  color: #0f7b48;
  background: color-mix(in srgb, #18a957 14%, transparent);
}

.live-pill.is-off {
  color: #b91c1c;
  background: color-mix(in srgb, #dc2626 12%, transparent);
}

.identity-card,
.chat-sim-card {
  background: var(--admin-surface, var(--el-bg-color));
  border: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  border-radius: 14px;
  padding: 16px;
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.identity-card__top {
  display: flex;
  align-items: center;
  gap: 12px;
}

.identity-av {
  width: 50px;
  height: 50px;
  border-radius: 16px;
  overflow: hidden;
  background: linear-gradient(145deg, #16151d, #312c4d);
  color: #ffffff;
  font-size: 20px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
  flex: none;
}

.identity-av img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.identity-name {
  display: flex;
  align-items: center;
  gap: 6px;
}

.identity-name strong {
  font-size: 16px;
  color: var(--admin-text, var(--el-text-color-primary));
}

.ai-chip {
  font-size: 11px;
  font-weight: 600;
  padding: 2px 8px;
  border-radius: 999px;
  color: var(--admin-link, #5a3fd9);
  background: var(--admin-selected, #eeeaff);
}

.identity-meta small {
  display: block;
  margin-top: 2px;
  font-size: 12px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.identity-sig {
  margin: 0;
  font-size: 13px;
  line-height: 1.55;
  color: var(--admin-text, var(--el-text-color-regular));
}

.identity-tags {
  display: flex;
  flex-wrap: wrap;
  gap: 6px;
}

.identity-tags span {
  font-size: 11px;
  padding: 3px 9px;
  border-radius: 999px;
  color: var(--admin-text, var(--el-text-color-regular));
  background: var(--admin-header, var(--el-fill-color-light));
}

.welcome-preview {
  background: var(--admin-striped, var(--el-fill-color-lighter));
  border-radius: 10px;
  padding: 10px 12px;
}

.welcome-preview small {
  font-size: 11px;
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.welcome-preview p {
  margin: 4px 0 0;
  font-size: 12px;
  line-height: 1.5;
  color: var(--admin-text, var(--el-text-color-primary));
}

.chat-sim__head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 8px;
  flex-wrap: wrap;
}

.chat-sim__head strong {
  font-size: 13px;
  color: var(--admin-text, var(--el-text-color-primary));
}

.sim-switch {
  display: inline-flex;
  background: var(--admin-header, var(--el-fill-color-light));
  padding: 2px;
  border-radius: 999px;
  gap: 2px;
}

.sim-switch button {
  border: 0;
  border-radius: 999px;
  padding: 4px 10px;
  font-size: 11px;
  font-weight: 600;
  background: transparent;
  color: var(--admin-muted, var(--el-text-color-secondary));
  cursor: pointer;
}

.sim-switch button.is-active {
  background: var(--admin-surface, var(--el-bg-color));
  color: var(--admin-text, var(--el-text-color-primary));
}

.sim-bubbles {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.sim-bubble {
  max-width: 92%;
  border-radius: 12px;
  padding: 10px 12px;
}

.sim-bubble small {
  display: block;
  font-size: 11px;
  margin-bottom: 3px;
}

.sim-bubble p {
  margin: 0;
  font-size: 13px;
  line-height: 1.55;
}

.sim-bubble.is-user {
  align-self: flex-start;
  background: var(--admin-header, var(--el-fill-color-light));
  color: var(--admin-text, var(--el-text-color-primary));
}

.sim-bubble.is-user small {
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.sim-bubble.is-bot {
  align-self: flex-end;
  background: var(--admin-action, #16151d);
  color: var(--admin-on-color, #ffffff);
}

.sim-bubble.is-bot small {
  opacity: 0.72;
}

.boundary-notes {
  border-top: 1px solid var(--admin-divider, var(--el-border-color-lighter));
  padding-top: 10px;
  display: flex;
  flex-direction: column;
  gap: 6px;
  font-size: 12px;
}

.boundary-notes > div {
  display: flex;
  justify-content: space-between;
  gap: 8px;
}

.boundary-notes span {
  color: var(--admin-muted, var(--el-text-color-secondary));
}

.boundary-notes strong {
  color: var(--admin-text, var(--el-text-color-primary));
}
</style>
