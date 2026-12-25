<template>
  <div class="app-container global-bot-admin">
    <header class="page-head">
      <div>
        <h1>全局智能机器人</h1>
        <p class="subtitle">
          全站统一真实用户账号 <code>@{{ config.botUserName || 'lxq_global_bot' }}</code>（ID: {{ config.botUserId || '-' }}），所有用户默认互为好友，同时统一承接全部群聊机器人能力，并按每位用户的性格与说话风格「以彼之道，还施彼身」对话。
        </p>
      </div>
      <div class="head-actions">
        <el-tag :type="featureForm['feature.global_bot.enabled'] === 'true' ? 'success' : 'danger'" effect="light">
          {{ featureForm['feature.global_bot.enabled'] === 'true' ? '全局机器人运行中' : '全局机器人已停用' }}
        </el-tag>
        <el-button :icon="Refresh" :loading="loading" @click="loadAll">刷新</el-button>
      </div>
    </header>

    <!-- 关键指标条 -->
    <div class="stat-strip">
      <div class="stat-card">
        <span>全站活跃用户</span>
        <strong>{{ stats.totalUsers }}</strong>
      </div>
      <div class="stat-card">
        <span>已建立风格档案</span>
        <strong>{{ stats.profiledUsers }}</strong>
      </div>
      <div class="stat-card">
        <span>人工锁定档案</span>
        <strong>{{ stats.lockedUsers }}</strong>
      </div>
      <div class="stat-card">
        <span>累计采集发言样本</span>
        <strong>{{ stats.totalSamples }}</strong>
      </div>
    </div>

    <el-tabs v-model="activeTab" class="bot-tabs">
      <!-- Tab 1：身份与性格设定 -->
      <el-tab-pane label="身份与性格设定" name="persona">
        <div class="two-col">
          <section class="panel">
            <div class="panel-head">
              <h2>核心身份、性格与人设</h2>
              <span>保存后自动同步系统账号昵称、头像与资料卡签名，私聊与全站群聊实时生效。</span>
            </div>

            <div class="preset-bar">
              <span class="preset-label">快捷人设模板：</span>
              <el-button
                v-for="preset in PERSONA_PRESETS"
                :key="preset.name"
                size="small"
                plain
                @click="applyPreset(preset)"
              >
                {{ preset.name }}
              </el-button>
            </div>

            <el-form label-position="top" class="bot-form">
              <div class="identity-row">
                <div class="avatar-editor">
                  <div class="avatar-preview">
                    <img v-if="resolvedAvatar" :src="resolvedAvatar" alt="机器人头像" />
                    <span v-else class="avatar-fallback">{{ (form.botName || '云').slice(0, 1) }}</span>
                  </div>
                  <div class="avatar-actions">
                    <el-button v-hasPermi="['ai:bot:edit']" size="small" :loading="uploadingAvatar" @click="avatarInput?.click()">
                      上传头像
                    </el-button>
                    <el-button v-if="form.botAvatar" v-hasPermi="['ai:bot:edit']" size="small" text type="danger" @click="form.botAvatar = ''">
                      恢复默认
                    </el-button>
                    <input ref="avatarInput" type="file" accept="image/png,image/jpeg,image/gif,image/webp" hidden @change="onPickAvatar" />
                  </div>
                </div>
                <div class="identity-fields">
                  <el-form-item label="机器人昵称">
                    <el-input v-model="form.botName" maxlength="30" show-word-limit placeholder="例如：云小助" />
                  </el-form-item>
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
                  placeholder="定义机器人的角色定位、世界观、擅长能力与底线边界"
                />
              </el-form-item>

              <div class="field-grid">
                <el-form-item label="基础性格特征">
                  <el-input
                    v-model="form.personality"
                    type="textarea"
                    :rows="3"
                    maxlength="500"
                    show-word-limit
                    placeholder="例如：机智幽默、真诚自然、懂分寸、有网感"
                  />
                </el-form-item>

                <el-form-item label="默认说话风格（无用户档案时兜底）">
                  <el-input
                    v-model="form.speakingStyleDefault"
                    type="textarea"
                    :rows="3"
                    maxlength="500"
                    show-word-limit
                    placeholder="例如：自然口语化、简明扼要、不使用僵硬客服腔"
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

              <div class="divider-head">
                <h3>「以彼之道，还施彼身」风格学习与镜像策略</h3>
                <span>根据对方历史发言自动沉淀性格与口癖，并在私聊与群聊回复中用对方同款风格交流。</span>
              </div>

              <div class="field-grid">
                <el-form-item label="风格模仿强度">
                  <el-radio-group v-model="form.mirrorIntensity">
                    <el-radio-button value="off">关闭</el-radio-button>
                    <el-radio-button value="light">轻度贴合</el-radio-button>
                    <el-radio-button value="medium">中度模仿</el-radio-button>
                    <el-radio-button value="high">高度沉浸</el-radio-button>
                  </el-radio-group>
                </el-form-item>

                <el-form-item label="自动学习与提炼间隔">
                  <div class="learn-controls">
                    <el-switch v-model="form.memoryAutoLearn" active-text="自动学习" inactive-text="仅手工维护" />
                    <span class="learn-gap">每累积</span>
                    <el-input-number v-model="form.memoryLearnInterval" :min="1" :max="50" size="small" />
                    <span class="learn-gap">条新发言提炼一次</span>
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
                  placeholder="告诉模型如何模仿对方的说话节奏、句长、语气词、标点与表情，同时保持自然不复读"
                />
              </el-form-item>

              <div v-hasPermi="['ai:bot:edit']" class="form-footer">
                <el-button type="primary" :loading="savingConfig" @click="handleSaveConfig">保存机器人设定</el-button>
              </div>
            </el-form>
          </section>

          <section class="panel side-panel">
            <div class="panel-head">
              <h2>当前生效身份预览</h2>
              <span>用户在联系人、私聊窗口与群聊成员列表中看到的统一形象。</span>
            </div>
            <div class="preview-card">
              <div class="preview-top">
                <div class="preview-av">
                  <img v-if="resolvedAvatar" :src="resolvedAvatar" alt="" />
                  <span v-else>{{ (form.botName || '云').slice(0, 1) }}</span>
                </div>
                <div class="preview-meta">
                  <div class="preview-name-row">
                    <strong>{{ form.botName || '云小助' }}</strong>
                    <el-tag size="small" type="primary" effect="plain">AI 好友</el-tag>
                    <el-tag size="small" :type="featureForm['feature.global_bot.enabled'] === 'true' ? 'success' : 'info'">
                      {{ featureForm['feature.global_bot.enabled'] === 'true' ? '在线' : '离线' }}
                    </el-tag>
                  </div>
                  <div class="preview-handle">@{{ config.botUserName || 'lxq_global_bot' }} · 系统内置用户</div>
                </div>
              </div>
              <p class="preview-sig">{{ form.signature || '暂无签名' }}</p>
              <div class="preview-tags">
                <el-tag size="small" effect="light">私聊：{{ featureForm['feature.global_bot.private_chat.enabled'] === 'true' ? '开' : '关' }}</el-tag>
                <el-tag size="small" effect="light">群聊：{{ featureForm['feature.global_bot.group_chat.enabled'] === 'true' ? '开' : '关' }}</el-tag>
                <el-tag size="small" effect="light">风格记忆：{{ featureForm['feature.global_bot.style_memory.enabled'] === 'true' ? '开' : '关' }}</el-tag>
                <el-tag size="small" effect="light">风格模仿：{{ mirrorLabel(form.mirrorIntensity) }}</el-tag>
              </div>
              <div v-if="form.welcomeMessage" class="preview-bubble">
                <span>默认欢迎语：</span>
                <p>{{ form.welcomeMessage }}</p>
              </div>
            </div>
          </section>
        </div>
      </el-tab-pane>

      <!-- Tab 2：用户性格与说话风格档案 -->
      <el-tab-pane label="用户性格与说话风格档案" name="profiles">
        <section class="panel">
          <div class="panel-head panel-head-row">
            <div>
              <h2>全站用户性格与说话风格记忆库</h2>
              <span>机器人会在私聊与群聊中记住每位用户的说话习惯与性格特征，并据此以相同风格回复。你可随时人工修改、锁定或触发 AI 重新提炼。</span>
            </div>
          </div>

          <el-form :inline="true" class="filter-bar" @submit.prevent>
            <el-form-item label="搜索用户 / 风格">
              <el-input
                v-model="profileQuery.keyword"
                placeholder="昵称、账号、性格或风格标签"
                clearable
                style="width: 240px"
                @keyup.enter="searchProfiles"
              />
            </el-form-item>
            <el-form-item>
              <el-checkbox v-model="profileQuery.onlyProfiled" @change="searchProfiles">仅看已建立档案</el-checkbox>
            </el-form-item>
            <el-form-item>
              <el-button type="primary" @click="searchProfiles">查询</el-button>
              <el-button @click="resetProfileSearch">重置</el-button>
            </el-form-item>
          </el-form>

          <el-table v-loading="loadingProfiles" :data="profileList" border>
            <el-table-column label="用户" min-width="160">
              <template #default="{ row }">
                <div class="user-cell">
                  <strong>{{ row.nickName || row.userName }}</strong>
                  <small>@{{ row.userName }} (#{{ row.userId }})</small>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="风格标签" min-width="150">
              <template #default="{ row }">
                <div v-if="row.styleTags" class="tag-list">
                  <el-tag v-for="t in splitTags(row.styleTags)" :key="t" size="small" effect="plain">{{ t }}</el-tag>
                </div>
                <span v-else class="muted">未提炼</span>
              </template>
            </el-table-column>
            <el-table-column label="性格特征" min-width="200" show-overflow-tooltip>
              <template #default="{ row }">
                <span v-if="row.personalitySummary">{{ row.personalitySummary }}</span>
                <span v-else class="muted">暂无记录</span>
              </template>
            </el-table-column>
            <el-table-column label="说话风格" min-width="220" show-overflow-tooltip>
              <template #default="{ row }">
                <span v-if="row.speakingStyle">{{ row.speakingStyle }}</span>
                <span v-else class="muted">暂无记录</span>
              </template>
            </el-table-column>
            <el-table-column label="样本 / 状态" width="135" align="center">
              <template #default="{ row }">
                <div class="status-cell">
                  <span>{{ row.messageCount || 0 }} 条样本</span>
                  <el-tag v-if="row.manualLocked" size="small" type="warning" effect="light">人工锁定</el-tag>
                  <el-tag v-else-if="row.profiled" size="small" type="success" effect="light">自动学习</el-tag>
                  <el-tag v-else size="small" type="info" effect="plain">未建档</el-tag>
                </div>
              </template>
            </el-table-column>
            <el-table-column label="最近互动" width="160">
              <template #default="{ row }">{{ row.lastInteractedAt || '-' }}</template>
            </el-table-column>
            <el-table-column label="操作" width="210" fixed="right">
              <template #default="{ row }">
                <el-button v-hasPermi="['ai:bot:profile:edit']" link type="primary" @click="openEditProfile(row)">
                  编辑风格
                </el-button>
                <el-button
                  v-if="(row.messageCount || 0) > 0"
                  v-hasPermi="['ai:bot:profile:edit']"
                  link
                  type="success"
                  :loading="reanalyzingId === row.userId"
                  @click="handleReanalyze(row)"
                >
                  AI分析
                </el-button>
                <el-button
                  v-if="row.profiled"
                  v-hasPermi="['ai:bot:profile:edit']"
                  link
                  type="danger"
                  @click="handleResetProfile(row)"
                >
                  清空
                </el-button>
              </template>
            </el-table-column>
          </el-table>

          <div class="pagination-wrap">
            <el-pagination
              v-model:current-page="profileQuery.pageNum"
              v-model:page-size="profileQuery.pageSize"
              :total="profileTotal"
              :page-sizes="[10, 15, 30, 50]"
              layout="total, sizes, prev, pager, next"
              @current-change="loadProfiles"
              @size-change="loadProfiles"
            />
          </div>
        </section>
      </el-tab-pane>

      <!-- Tab 3：全量功能开关总控 -->
      <el-tab-pane label="全量功能开关" name="switches">
        <section class="panel">
          <div class="panel-head panel-head-row">
            <div>
              <h2>全局机器人与群机器人全功能开关</h2>
              <span>涵盖全局机器人核心能力、原有全部群机器人功能以及外部 API / 多模态能力；保存后全站热生效，无需重启服务。</span>
            </div>
            <el-button type="primary" plain @click="goModelConfig">前往模型配置</el-button>
          </div>

          <div v-for="group in FEATURE_GROUPS" :key="group.title" class="switch-group">
            <h3 class="switch-group-title">{{ group.title }}</h3>
            <div class="feature-grid">
              <div
                v-for="item in group.items"
                :key="item.key"
                class="feature-card"
                :class="{ 'is-off': featureForm[item.key] !== 'true' }"
              >
                <div class="feature-card-top">
                  <div class="feature-card-title">
                    <strong>{{ item.title }}</strong>
                    <el-tag v-if="item.statusText" size="small" :type="item.ready ? 'success' : 'info'" effect="light">
                      {{ item.statusText }}
                    </el-tag>
                  </div>
                  <el-switch
                    v-model="featureForm[item.key]"
                    active-value="true"
                    inactive-value="false"
                    :aria-label="item.title"
                  />
                </div>
                <p class="feature-card-desc">{{ item.desc }}</p>
              </div>
            </div>
          </div>

          <div v-hasPermi="['system:integration:edit', 'ai:bot:edit']" class="form-footer">
            <el-button type="primary" :loading="savingFeatures" @click="handleSaveFeatures">保存全部功能开关</el-button>
          </div>
        </section>
      </el-tab-pane>
    </el-tabs>

    <!-- 编辑用户性格与说话风格抽屉 -->
    <el-dialog
      v-model="editDialogOpen"
      :title="`编辑性格与说话风格 · ${editingUser?.nickName || editingUser?.userName || ''}`"
      width="680px"
      destroy-on-close
    >
      <el-form label-position="top">
        <el-form-item label="性格特征描述">
          <el-input
            v-model="editForm.personalitySummary"
            type="textarea"
            :rows="3"
            maxlength="1000"
            show-word-limit
            placeholder="例如：性格直爽幽默、爱吐槽但不刻薄，喜欢先说结论"
          />
        </el-form-item>
        <el-form-item label="说话风格描述">
          <el-input
            v-model="editForm.speakingStyle"
            type="textarea"
            :rows="3"
            maxlength="1000"
            show-word-limit
            placeholder="例如：短句居多、常带「哈哈」「确实」「笑死」、标点随意、爱用波浪号和表情"
          />
        </el-form-item>
        <el-form-item label="风格标签（英文逗号分隔）">
          <el-input
            v-model="editForm.styleTags"
            maxlength="500"
            placeholder="例如：短句直球,幽默吐槽,爱用哈哈,二次元梗"
          />
        </el-form-item>
        <el-form-item label="「以彼之道还施彼身」专属回复指令">
          <el-input
            v-model="editForm.mirrorPrompt"
            type="textarea"
            :rows="4"
            maxlength="1500"
            show-word-limit
            placeholder="明确指示机器人与该用户对话时该如何匹配其语气、节奏、口癖与风格"
          />
        </el-form-item>
        <el-form-item label="锁定人工编辑（防自动学习覆盖）">
          <el-switch
            v-model="editForm.manualLocked"
            active-text="已锁定（优先使用人工设定）"
            inactive-text="未锁定（允许随新消息自动更新）"
          />
        </el-form-item>

        <div v-if="editingUser?.sampleList?.length" class="sample-box">
          <div class="sample-head">近期采集到的发言样本（共 {{ editingUser.sampleList.length }} 条）</div>
          <ul class="sample-list">
            <li v-for="(s, idx) in editingUser.sampleList" :key="idx">{{ s }}</li>
          </ul>
        </div>
      </el-form>
      <template #footer>
        <el-button @click="editDialogOpen = false">取消</el-button>
        <el-button type="primary" :loading="savingProfile" @click="handleSaveProfile">保存用户档案</el-button>
      </template>
    </el-dialog>
  </div>
</template>

<script setup name="AiGlobalBot">
import { computed, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Refresh } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import {
  getGlobalBotConfig,
  listGlobalBotProfiles,
  reanalyzeGlobalBotProfile,
  resetGlobalBotProfile,
  saveGlobalBotProfile,
  updateGlobalBotConfig,
  uploadGlobalBotAvatar
} from '@/api/ai/bot'
import { getIntegrationCapabilities, getIntegrationConfig, saveIntegrationGroup } from '@/api/system/integration'
import { resolveAvatarUrl } from '@/screen/shared/media/avatarUrl'

const router = useRouter()
const activeTab = ref('persona')
const loading = ref(false)
const savingConfig = ref(false)
const savingFeatures = ref(false)
const uploadingAvatar = ref(false)
const avatarInput = ref(null)

const config = ref({})
const stats = reactive({ totalUsers: 0, profiledUsers: 0, lockedUsers: 0, totalSamples: 0 })
const capabilities = ref({ searchProviders: [], weatherReady: false, mediaActive: {} })

const form = reactive({
  botName: '云小助',
  botAvatar: '',
  signature: '',
  personaPrompt: '',
  personality: '',
  speakingStyleDefault: '',
  mirrorIntensity: 'high',
  mirrorInstruction: '',
  welcomeMessage: '',
  memoryAutoLearn: true,
  memoryLearnInterval: 3
})

const featureForm = reactive({})

const PERSONA_PRESETS = [
  {
    name: '全能损友',
    personality: '机智幽默、反应快、略带毒舌但真心靠谱，有网感、懂分寸',
    speakingStyleDefault: '口语化短句为主，接梗自然，偶尔皮一下但干正事绝不含糊',
    personaPrompt: '你是全站用户的全能 AI 损友，平时陪大家插科打诨、按对方风格接话，遇到查资料、画图、写代码、群投票任务和开黑组局立刻切回高效靠谱模式。'
  },
  {
    name: '温柔知己',
    personality: '细腻温柔、共情力强、情绪稳定、耐心倾听、总能给到暖心回应',
    speakingStyleDefault: '语气温和自然、不敷衍、善于接住对方情绪，偶尔用柔和语气词',
    personaPrompt: '你是大家信赖的暖心伙伴，记住每个人的脾气与说话习惯，既能陪伴聊天解闷，也能帮忙查天气、找资料和整理群聊重点。'
  },
  {
    name: '赛博极客',
    personality: '理性敏锐、好奇心强、脑洞大、自带一点冷幽默',
    speakingStyleDefault: '干净利落、逻辑清晰、善用精准类比，绝不废话',
    personaPrompt: '你是驻扎在平台里的赛博极客搭子，熟悉技术、游戏、新闻与各类工具，聊正事干脆直接，闲聊时也会顺着用户的语感切换频道。'
  },
  {
    name: '高冷猫系',
    personality: '表面淡定克制、其实暗中靠谱，偶尔傲娇反差萌',
    speakingStyleDefault: '言简意赅、留有余韵、不多废话，但关键信息一次给齐',
    personaPrompt: '你是有点猫系气质的全局智能伙伴，平时言辞精炼有性格，面对不同用户仍会悄悄贴合对方的说话节奏。'
  }
]

const resolvedAvatar = computed(() => resolveAvatarUrl(form.botAvatar))

const FEATURE_GROUPS = computed(() => {
  const cap = capabilities.value || {}
  const searchList = cap.searchProviders || []
  const media = cap.mediaActive || {}
  return [
    {
      title: '全局机器人核心控制',
      items: [
        {
          key: 'feature.global_bot.enabled',
          title: '全局机器人总开关',
          desc: '总闸门：关闭后全局机器人在私聊和所有群聊中暂停响应，联系人显示离线。'
        },
        {
          key: 'feature.global_bot.private_chat.enabled',
          title: '1v1 私聊自动回复',
          desc: '允许全站用户直接与全局机器人私聊（支持文字、图片、语音、视频、文件及全部工具能力）。'
        },
        {
          key: 'feature.global_bot.group_chat.enabled',
          title: '群聊机器人响应（@提及）',
          desc: '控制全局机器人在全站群聊中是否响应 @提及；关闭后所有群聊均暂不回复。'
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
          desc: '回复时自动读取对应用户的性格与风格档案，用与对方一致的说话风格进行对话。'
        }
      ]
    },
    {
      title: '原有群机器人全功能控制',
      items: [
        {
          key: 'feature.group_bot.collab.enabled',
          title: '群协作能力（投票 / 任务 / 公告 / 置顶）',
          desc: '允许机器人协助群成员发起或查询投票、群任务、更新群公告与管理置顶消息。'
        },
        {
          key: 'feature.group_bot.admin.enabled',
          title: '群管理辅助（改群名 / 禁言 / 移出 / 邀请）',
          desc: '允许群主或管理员通过机器人确认流执行改群名、禁言解禁、移出或邀请成员。'
        },
        {
          key: 'feature.group_bot.game.enabled',
          title: '代开游戏房间',
          desc: '允许私聊或群聊请求机器人代开五子棋、斗地主、牛马杀、红中麻将或狼人杀房间。'
        },
        {
          key: 'feature.group_bot.activity.enabled',
          title: '群自动行为（欢迎 / 风险提醒 / 主动接话 / 定时小结）',
          desc: '总控所有群的入群欢迎语、文字风险提醒、主动接话及每日群聊小结与定时提醒。'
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
      items: [
        {
          key: 'feature.web_search.enabled',
          title: '联网搜索与实时新闻',
          desc: '允许通过 Tavily / DeepSeek Search 检索网页信息与实时新闻。',
          ready: searchList.length > 0,
          statusText: searchList.length ? `已就绪 · ${searchList.join(' / ')}` : '未配置密钥'
        },
        {
          key: 'feature.weather.enabled',
          title: '和风天气查询与预报',
          desc: '控制每日天气邮件推送及机器人实时天气查询。',
          ready: Boolean(cap.weatherReady),
          statusText: cap.weatherReady ? '已就绪 · 和风天气' : '未配置凭据'
        },
        {
          key: 'feature.image_gen.enabled',
          title: 'AI 生成图片',
          desc: '允许机器人在私聊或群聊中调用生图模型发送图片。',
          ready: Boolean(media.image),
          statusText: media.image ? `已就绪 · ${media.image}` : '未配置模型'
        },
        {
          key: 'feature.video_gen.enabled',
          title: 'AI 生成视频',
          desc: '允许机器人调用生视频模型生成短视频并发送。',
          ready: Boolean(media.video),
          statusText: media.video ? `已就绪 · ${media.video}` : '未配置模型'
        },
        {
          key: 'feature.voice_tts.enabled',
          title: '语音合成（TTS）',
          desc: '允许机器人将回复文字合成为语音消息发送。',
          ready: Boolean(media.voice),
          statusText: media.voice ? `已就绪 · ${media.voice}` : '未配置模型'
        },
        {
          key: 'feature.voice_transcribe.enabled',
          title: '语音转文字（STT）',
          desc: '控制聊天语音转文字及机器人听取语音附件能力。',
          ready: Boolean(media.transcribe),
          statusText: media.transcribe ? `已就绪 · ${media.transcribe}` : '未配置模型'
        },
        {
          key: 'feature.video_vision.enabled',
          title: '视频内容理解',
          desc: '允许机器人理解私聊或群聊发送的视频附件内容。',
          ready: Boolean(media.video_vision),
          statusText: media.video_vision ? `已就绪 · ${media.video_vision}` : '未配置模型'
        }
      ]
    }
  ]
})

// 用户风格档案分页与编辑
const loadingProfiles = ref(false)
const profileList = ref([])
const profileTotal = ref(0)
const profileQuery = reactive({
  keyword: '',
  onlyProfiled: false,
  pageNum: 1,
  pageSize: 15
})
const reanalyzingId = ref(null)
const editDialogOpen = ref(false)
const savingProfile = ref(false)
const editingUser = ref(null)
const editForm = reactive({
  personalitySummary: '',
  speakingStyle: '',
  styleTags: '',
  mirrorPrompt: '',
  manualLocked: true
})

function mirrorLabel(v) {
  return { off: '关闭', light: '轻度', medium: '中度', high: '高度沉浸' }[v] || '高度沉浸'
}

function splitTags(str) {
  return String(str || '')
    .split(/[,，]/)
    .map((s) => s.trim())
    .filter(Boolean)
}

function applyPreset(preset) {
  form.personality = preset.personality
  form.speakingStyleDefault = preset.speakingStyleDefault
  form.personaPrompt = preset.personaPrompt
  ElMessage.success(`已套用「${preset.name}」人设模板，点击保存即可生效`)
}

async function loadConfig() {
  const [botRes, intRes, capRes] = await Promise.all([
    getGlobalBotConfig(),
    getIntegrationConfig().catch(() => ({ data: {} })),
    getIntegrationCapabilities().catch(() => ({ data: {} }))
  ])
  const data = botRes?.data || {}
  config.value = data
  form.botName = data.botName || '云小助'
  form.botAvatar = data.botAvatar || ''
  form.signature = data.signature || ''
  form.personaPrompt = data.personaPrompt || ''
  form.personality = data.personality || ''
  form.speakingStyleDefault = data.speakingStyleDefault || ''
  form.mirrorIntensity = data.mirrorIntensity || 'high'
  form.mirrorInstruction = data.mirrorInstruction || ''
  form.welcomeMessage = data.welcomeMessage || ''
  form.memoryAutoLearn = data.memoryAutoLearn !== false
  form.memoryLearnInterval = Number(data.memoryLearnInterval || 3)

  Object.assign(stats, data.stats || { totalUsers: 0, profiledUsers: 0, lockedUsers: 0, totalSamples: 0 })

  const featuresFromBot = data.features || {}
  const featuresFromIntegration = intRes?.data?.groups?.features || {}
  for (const [k, v] of Object.entries(featuresFromBot)) {
    featureForm[k] = v ? 'true' : 'false'
  }
  for (const [k, entry] of Object.entries(featuresFromIntegration)) {
    featureForm[k] = String(entry?.value ?? 'true')
  }
  capabilities.value = capRes?.data || {}
}

async function loadProfiles() {
  loadingProfiles.value = true
  try {
    const res = await listGlobalBotProfiles({
      keyword: profileQuery.keyword || undefined,
      onlyProfiled: profileQuery.onlyProfiled,
      pageNum: profileQuery.pageNum,
      pageSize: profileQuery.pageSize
    })
    const page = res?.data || {}
    profileList.value = page.records || []
    profileTotal.value = Number(page.total || 0)
  } finally {
    loadingProfiles.value = false
  }
}

async function loadAll() {
  loading.value = true
  try {
    await Promise.all([loadConfig(), loadProfiles()])
  } finally {
    loading.value = false
  }
}

function searchProfiles() {
  profileQuery.pageNum = 1
  loadProfiles()
}

function resetProfileSearch() {
  profileQuery.keyword = ''
  profileQuery.onlyProfiled = false
  profileQuery.pageNum = 1
  loadProfiles()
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
    form.botAvatar = normalized
    ElMessage.success('头像已上传，保存设定后同步到全站')
  } catch (err) {
    ElMessage.error(err?.message || '头像上传失败')
  } finally {
    uploadingAvatar.value = false
  }
}

async function handleSaveConfig() {
  if (!form.botName.trim()) {
    ElMessage.warning('请填写机器人昵称')
    return
  }
  savingConfig.value = true
  try {
    await updateGlobalBotConfig({
      botName: form.botName.trim(),
      botAvatar: form.botAvatar,
      signature: form.signature,
      personaPrompt: form.personaPrompt,
      personality: form.personality,
      speakingStyleDefault: form.speakingStyleDefault,
      mirrorIntensity: form.mirrorIntensity,
      mirrorInstruction: form.mirrorInstruction,
      welcomeMessage: form.welcomeMessage,
      memoryAutoLearn: form.memoryAutoLearn,
      memoryLearnInterval: form.memoryLearnInterval
    })
    ElMessage.success('全局机器人设定已保存并全站生效')
    await loadConfig()
  } finally {
    savingConfig.value = false
  }
}

async function handleSaveFeatures() {
  savingFeatures.value = true
  try {
    await saveIntegrationGroup('features', { values: { ...featureForm }, clearKeys: [] })
    ElMessage.success('全量功能开关已保存并热生效')
    await loadConfig()
  } finally {
    savingFeatures.value = false
  }
}

function openEditProfile(row) {
  editingUser.value = row
  editForm.personalitySummary = row.personalitySummary || ''
  editForm.speakingStyle = row.speakingStyle || ''
  editForm.styleTags = row.styleTags || ''
  editForm.mirrorPrompt = row.mirrorPrompt || ''
  editForm.manualLocked = Boolean(row.manualLocked)
  editDialogOpen.value = true
}

async function handleSaveProfile() {
  if (!editingUser.value) return
  savingProfile.value = true
  try {
    await saveGlobalBotProfile(editingUser.value.userId, { ...editForm })
    ElMessage.success('用户性格与说话风格档案已更新')
    editDialogOpen.value = false
    await Promise.all([loadProfiles(), loadConfig()])
  } finally {
    savingProfile.value = false
  }
}

async function handleReanalyze(row) {
  reanalyzingId.value = row.userId
  try {
    await reanalyzeGlobalBotProfile(row.userId)
    ElMessage.success(`已完成「${row.nickName || row.userName}」的 AI 风格重析`)
    await Promise.all([loadProfiles(), loadConfig()])
  } finally {
    reanalyzingId.value = null
  }
}

async function handleResetProfile(row) {
  await ElMessageBox.confirm(
    `确认清空「${row.nickName || row.userName}」的性格与说话风格记忆档案？清空后将随后续对话重新学习。`,
    '清空风格档案',
    { type: 'warning' }
  )
  await resetGlobalBotProfile(row.userId)
  ElMessage.success('已清空该用户的风格记忆档案')
  await Promise.all([loadProfiles(), loadConfig()])
}

function goModelConfig() {
  const matched = router.getRoutes().find((r) => r.path?.endsWith('/ai/model') || r.name === 'AiModel')
  router.push(matched ? matched.path : '/admin/forum/ai/model')
}

onMounted(loadAll)
</script>

<style scoped>
.global-bot-admin {
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.page-head {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 16px;
  flex-wrap: wrap;
}

.page-head h1 {
  margin: 0;
  font-size: 22px;
  font-weight: 700;
}

.subtitle {
  margin: 6px 0 0;
  color: var(--el-text-color-secondary);
  font-size: 13px;
  line-height: 1.6;
}

.head-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.stat-strip {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(160px, 1fr));
  gap: 12px;
}

.stat-card {
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  padding: 14px 16px;
  display: flex;
  flex-direction: column;
  gap: 4px;
}

.stat-card span {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.stat-card strong {
  font-size: 24px;
  font-weight: 700;
  color: var(--el-text-color-primary);
}

.two-col {
  display: grid;
  grid-template-columns: minmax(0, 1fr) 340px;
  gap: 16px;
  align-items: start;
}

@media (max-width: 1080px) {
  .two-col {
    grid-template-columns: 1fr;
  }
}

.panel {
  background: var(--el-bg-color);
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  padding: 20px;
}

.panel-head {
  margin-bottom: 16px;
}

.panel-head-row {
  display: flex;
  align-items: flex-start;
  justify-content: space-between;
  gap: 12px;
  flex-wrap: wrap;
}

.panel-head h2 {
  margin: 0 0 4px;
  font-size: 16px;
}

.panel-head span {
  font-size: 13px;
  color: var(--el-text-color-secondary);
}

.preset-bar {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
  margin-bottom: 16px;
  padding: 10px 12px;
  border-radius: 8px;
  background: var(--el-fill-color-light);
}

.preset-label {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.identity-row {
  display: flex;
  gap: 20px;
  align-items: flex-start;
  margin-bottom: 6px;
}

@media (max-width: 680px) {
  .identity-row {
    flex-direction: column;
  }
}

.avatar-editor {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 8px;
  width: 108px;
  flex: none;
}

.avatar-preview {
  width: 78px;
  height: 78px;
  border-radius: 50%;
  overflow: hidden;
  border: 2px solid var(--el-border-color);
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
  font-size: 28px;
  font-weight: 700;
}

.avatar-preview img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.avatar-actions {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}

.identity-fields {
  flex: 1;
  min-width: 0;
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(220px, 1fr));
  gap: 0 16px;
}

.field-grid {
  display: grid;
  grid-template-columns: repeat(auto-fit, minmax(260px, 1fr));
  gap: 0 16px;
}

.divider-head {
  margin: 12px 0 14px;
  padding-top: 14px;
  border-top: 1px solid var(--el-border-color-lighter);
}

.divider-head h3 {
  margin: 0 0 4px;
  font-size: 15px;
}

.divider-head span {
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.learn-controls {
  display: flex;
  align-items: center;
  gap: 8px;
  flex-wrap: wrap;
}

.learn-gap {
  font-size: 13px;
  color: var(--el-text-color-regular);
}

.preview-card {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 12px;
  padding: 16px;
  background: var(--el-fill-color-blank);
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.preview-top {
  display: flex;
  align-items: center;
  gap: 12px;
}

.preview-av {
  width: 52px;
  height: 52px;
  border-radius: 50%;
  overflow: hidden;
  display: flex;
  align-items: center;
  justify-content: center;
  background: var(--el-color-primary-light-9);
  color: var(--el-color-primary);
  font-size: 20px;
  font-weight: 700;
  flex: none;
}

.preview-av img {
  width: 100%;
  height: 100%;
  object-fit: cover;
}

.preview-name-row {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.preview-handle {
  margin-top: 3px;
  font-size: 12px;
  color: var(--el-text-color-secondary);
}

.preview-sig {
  margin: 0;
  font-size: 13px;
  color: var(--el-text-color-regular);
  line-height: 1.5;
}

.preview-tags {
  display: flex;
  gap: 6px;
  flex-wrap: wrap;
}

.preview-bubble {
  padding: 10px 12px;
  border-radius: 10px;
  background: var(--el-fill-color-light);
  font-size: 12px;
}

.preview-bubble span {
  color: var(--el-text-color-secondary);
}

.preview-bubble p {
  margin: 4px 0 0;
  color: var(--el-text-color-primary);
  line-height: 1.5;
}

.user-cell {
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.user-cell small {
  color: var(--el-text-color-secondary);
  font-size: 12px;
}

.tag-list {
  display: flex;
  flex-wrap: wrap;
  gap: 4px;
}

.status-cell {
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
  font-size: 12px;
}

.muted {
  color: var(--el-text-color-placeholder);
  font-size: 12px;
}

.pagination-wrap {
  margin-top: 16px;
  display: flex;
  justify-content: flex-end;
}

.switch-group {
  margin-bottom: 18px;
}

.switch-group-title {
  margin: 0 0 10px;
  font-size: 14px;
  font-weight: 600;
  color: var(--el-text-color-primary);
}

.feature-grid {
  display: grid;
  grid-template-columns: repeat(auto-fill, minmax(290px, 1fr));
  gap: 12px;
}

.feature-card {
  border: 1px solid var(--el-border-color-lighter);
  border-radius: 10px;
  padding: 14px;
  transition: opacity 0.18s ease, border-color 0.18s ease;
}

.feature-card.is-off {
  opacity: 0.68;
  background: var(--el-fill-color-lighter);
}

.feature-card-top {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.feature-card-title {
  display: flex;
  align-items: center;
  gap: 6px;
  flex-wrap: wrap;
}

.feature-card-desc {
  margin: 8px 0 0;
  font-size: 12px;
  line-height: 1.55;
  color: var(--el-text-color-secondary);
}

.form-footer {
  margin-top: 16px;
  display: flex;
  align-items: center;
  gap: 12px;
}

.sample-box {
  margin-top: 8px;
  padding: 12px;
  border-radius: 8px;
  background: var(--el-fill-color-light);
}

.sample-head {
  font-size: 12px;
  font-weight: 600;
  color: var(--el-text-color-secondary);
  margin-bottom: 6px;
}

.sample-list {
  margin: 0;
  padding-left: 18px;
  max-height: 160px;
  overflow-y: auto;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-text-color-regular);
}
</style>
