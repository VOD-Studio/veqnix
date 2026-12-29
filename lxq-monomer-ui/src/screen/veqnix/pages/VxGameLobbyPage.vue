<template>
  <div class="vx-page vx-lobby-page">
    <VxTopBar mode="detail" title="创建房间" :edge-fade="edgeFade" @back="goBack('/game')">
      <template #actions>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="我的战绩" @click="router.push(`/game/${selectedType}/history`)">
          <VxIcon name="history" :size="20" />
        </VxGlass>
      </template>
    </VxTopBar>

    <!-- 当前选中的游戏主图标、标题与规则简介 -->
    <div class="vx-lobby-hero" :style="{ '--scene': 'url(/images/games/' + activeGame.type + '-scene.webp)' }">
      <span>{{ activeGame.players }}</span>
      <h1 class="vx-lobby-name">{{ activeGame.name }}</h1>
    </div>

    <!-- ?invite= 深链定位组件 -->
    <VxLegacy v-if="route.query.invite">
      <GameInviteLink
        :invite-id="route.query.invite"
        :load-invites="loadInvitesForLink"
        @resolved="onInviteResolved"
      />
    </VxLegacy>

    <!-- 5 款游戏横排切换器（同步 URL） -->
    <div class="vx-game-switcher" role="tablist" aria-label="选择游戏">
      <button
        v-for="g in GAMES"
        :key="g.type"
        type="button"
        role="tab"
        :aria-selected="selectedType === g.type"
        :aria-label="g.name"
        class="vx-gs-btn vx-tap"
        :class="{ 'is-active': selectedType === g.type }"
        @click="selectGame(g.type)"
      >
        <GameEmblem :game="g.type" :size="38" />
        <span>{{ g.name }}</span>
      </button>
    </div>

    <!-- 规则设置卡 -->
    <div class="vx-card vx-rule-card">
      <!-- 麻将 & 斗地主：打几局（含只打 1 局） -->
      <div v-if="selectedType === 'mahjong' || selectedType === 'ddz'" class="vx-rule-row">
        <span class="vx-row-title">局数</span>
        <div class="vx-seg-pills">
          <button
            v-for="r in [1, 4, 8, 16]"
            :key="r"
            type="button"
            class="vx-seg-pill"
            :class="{ 'is-active': rounds === r }"
            @click="rounds = r"
          >
            {{ r === 1 ? '单局' : `${r} 局` }}
          </button>
        </div>
      </div>

      <!-- 斗地主人数 -->
      <div v-if="selectedType === 'ddz'" class="vx-rule-row">
        <span class="vx-row-title">几个人玩</span>
        <div class="vx-seg-pills">
          <button type="button" class="vx-seg-pill" :class="{ 'is-active': ddzPlayers === 3 }" @click="ddzPlayers = 3">3 人</button>
          <button type="button" class="vx-seg-pill" :class="{ 'is-active': ddzPlayers === 4 }" @click="ddzPlayers = 4">4 人</button>
        </div>
      </div>

      <!-- 麻将完整规则（牌库 / 吃牌 / 点炮胡 / 带红中点炮 / 底分 / 杠分 / 番数表） -->
      <template v-if="selectedType === 'mahjong'">
        <div class="vx-rule-row">
          <span class="vx-row-title">牌库</span>
          <div class="vx-seg-pills">
            <button type="button" class="vx-seg-pill" :class="{ 'is-active': !mjRule.includeHonors }" @click="mjRule.includeHonors = false">112 张</button>
            <button type="button" class="vx-seg-pill" :class="{ 'is-active': mjRule.includeHonors }" @click="mjRule.includeHonors = true">136 张</button>
          </div>
        </div>
        <button type="button" class="vx-rule-details" @click="editRules">
          吃胡规则与计分
          <span>底分 {{ mjRule.baseScore }} <VxIcon name="chevron-right" :size="16" /></span>
        </button>

      </template>

      <!-- 狼人杀完整规则（6-12 人 / 角色 / 狼数 / 时限） -->
      <template v-if="selectedType === 'werewolf'">
        <div class="vx-rule-row is-col">
          <span class="vx-row-title">人数（{{ wfRule.playerCount }} 人 = {{ wfRule.wolfCount }} 狼 + {{ wfGodCount }} 神 + {{ wfVillagerCount }} 民）</span>
          <div class="vx-chips">
            <button
              v-for="n in [6, 7, 8, 9, 10, 11, 12]"
              :key="n"
              type="button"
              class="vx-chip is-card"
              :class="{ 'is-active': wfRule.playerCount === n }"
              @click="applyWerewolfPreset(n)"
            >
              {{ n }} 人
            </button>
          </div>
        </div>
        <button type="button" class="vx-rule-details" @click="editRules">
          角色与时限
          <span>{{ wfRule.wolfCount }} 狼 · {{ wfGodCount }} 神 <VxIcon name="chevron-right" :size="16" /></span>
        </button>

      </template>

      <!-- 牛马杀人数（4/5/6/7/8 人）与机器人难度 -->
      <template v-if="selectedType === 'nms'">
        <div class="vx-rule-row is-col">
          <span class="vx-row-title">几个人玩</span>
          <div class="vx-seg-pills">
            <button v-for="n in [4, 5, 6, 7, 8]" :key="n" type="button" class="vx-seg-pill" :class="{ 'is-active': nmsPlayers === n }" @click="nmsPlayers = n">{{ n }} 人</button>
          </div>
        </div>
        <div class="vx-rule-row">
          <span class="vx-row-title">机器人难度</span>
          <div class="vx-seg-pills">
            <button v-for="lvl in BOT_LEVELS" :key="lvl.value" type="button" class="vx-seg-pill" :class="{ 'is-active': nmsBotLevel === lvl.value }" @click="nmsBotLevel = lvl.value">
              {{ lvl.label }}
            </button>
          </div>
        </div>
      </template>

      <!-- 谁能进 -->
      <div v-if="selectedType !== 'gomoku'" class="vx-rule-row">
        <span class="vx-row-title">谁能进</span>
        <div class="vx-seg-pills">
          <button type="button" class="vx-seg-pill" :class="{ 'is-active': accessMode === 'FRIEND' }" @click="accessMode = 'FRIEND'">好友</button>
          <button type="button" class="vx-seg-pill" :class="{ 'is-active': accessMode === 'CODE' }" @click="accessMode = 'CODE'">有房号</button>
          <button type="button" class="vx-seg-pill" :class="{ 'is-active': accessMode === 'PUBLIC' }" @click="accessMode = 'PUBLIC'">所有人</button>
        </div>
      </div>

      <!-- 单人快玩（机器人补满） -->
      <div v-if="['mahjong', 'werewolf', 'nms'].includes(selectedType)" class="vx-rule-row vx-auto-fill">
        <span class="vx-row-title">空位由机器人补齐</span>
        <VxSwitch v-model="withBots" label="机器人补位立即开" />
      </div>


    </div>

    <!-- 叫上谁（支持全站搜索选人 OpponentPicker + 快捷常用好友） -->
    <section class="vx-invite-sec">
      <div class="vx-sec-head" style="margin-top: 0;">
        <h2>叫上谁{{ pickedUsers.length ? `（已选 ${pickedUsers.length} 人）` : '' }}</h2>
        <div class="vx-invite-actions">
          <button type="button" @click="groupPickerOpen = true">发到群聊</button>
          <button type="button" @click="pickerOpen = true">搜索更多好友 <VxIcon name="chevron-right" :size="16" /></button>
        </div>
      </div>
      <div v-if="pickedUsers.length" class="vx-picked-chips">
        <button
          v-for="u in pickedUsers"
          :key="u.userId"
          type="button"
          class="vx-chip is-active"
          @click="removePicked(u.userId)"
        >
          {{ u.displayName }} ×
        </button>
      </div>
      <div v-if="groupTargets.length" class="vx-picked-chips">
        <button v-for="group in groupTargets" :key="group.groupId" type="button" class="vx-chip is-group" @click="removeGroupTarget(group.groupId)">
          群聊：{{ group.groupName || group.name || '群聊' }} ×
        </button>
      </div>
      <div v-if="friends.length" class="vx-friends-strip">
        <button
          v-for="u in friends"
          :key="u.userId"
          type="button"
          class="vx-friend-pick vx-tap"
          @click="toggleFriend(u)"
        >
          <div class="vx-fp-av">
            <VxAvatar :src="u.avatar" :name="u.displayName" :size="54" />
            <span v-if="isPicked(u.userId)" class="vx-fp-ck">
              <VxIcon name="check" :size="13" />
            </span>
          </div>
          <span class="vx-caption vx-ellipsis">{{ u.displayName }}</span>
        </button>
      </div>
    </section>

    <p class="vx-caption vx-rule-desc">{{ gameMeta?.description || gameMeta?.tagline }}</p>
    <div class="vx-lobby-actions">
      <button type="button" class="vx-btn-soft vx-tap" aria-label="按房号加入" @click="joinNoOpen = true">
        <VxIcon name="hash" :size="18" />加入
      </button>
      <button type="button" class="vx-btn-solid vx-tap" :disabled="creating" @click="createRoom">
        {{ createBtnLabel }}
      </button>
    </div>

    <!-- 收到的对战邀请 -->
    <section v-if="invites.length" class="vx-rooms-sec">
      <h2 class="vx-section-title">{{ inviteSectionTitle }}</h2>
      <div class="vx-room-list">
        <div v-for="inv in invites" :key="inv.id" class="vx-card vx-room-card">
          <VxAvatar :src="inv.inviterAvatar" :name="inv.inviterNickName || '好友'" :size="40" />
          <div class="vx-rc-copy">
            <strong class="vx-row-title">{{ inv.inviterNickName || '好友' }}</strong>
            <span class="vx-caption">邀请你玩{{ activeGame.name }}</span>
          </div>
          <button type="button" class="vx-btn-soft sm" @click="rejectInvite(inv)">婉拒</button>
          <button type="button" class="vx-btn-solid sm" @click="acceptInvite(inv)">入座</button>
        </div>
      </div>
    </section>

    <!-- 正在进行 / 开放房间 -->
    <section v-if="activeRooms.length || openRooms.length" class="vx-rooms-sec">
      <h2 class="vx-section-title">这会儿开着的桌</h2>
      <div class="vx-room-list">
        <button
          v-for="r in mergedRooms"
          :key="`${selectedType}-${r.roomId || r.id}`"
          type="button"
          class="vx-card vx-room-card vx-tap"
          @click="enterOrJoin(r)"
        >
          <GameEmblem :game="activeGame.type" :size="36" />
          <div class="vx-rc-copy">
            <strong class="vx-row-title">房号 {{ r.roomNo || r.roomId || r.id }}</strong>
            <span class="vx-caption">
              {{ r._mine ? '你的对局，点此继续' : (r.ruleSummary || `${seatedOf(r)} 人在等`) }}
            </span>
          </div>
          <span class="vx-btn-soft sm">{{ r._mine ? '回到桌边' : '加入' }}</span>
        </button>
      </div>
    </section>

    <!-- 详细规则仅在保存后生效 -->
    <VxSheet fullscreen :open="ruleDraft?.game === 'mahjong' && !fansOpen" title="牌局规则" @close="discardRules">
      <div class="vx-mj-config">
        <div class="vx-config-head">
          <GameEmblem game="mahjong" :size="56" />
          <div><strong>{{ activeGame.name }}</strong><small>4 人 · {{ rounds }} 局</small></div>
        </div>
        <div class="vx-rule-row">
          <span class="vx-row-title">牌库</span>
          <div class="vx-seg-pills">
            <button type="button" class="vx-seg-pill" :class="{ 'is-active': !mjRule.includeHonors }" @click="mjRule.includeHonors = false">112 张</button>
            <button type="button" class="vx-seg-pill" :class="{ 'is-active': mjRule.includeHonors }" @click="mjRule.includeHonors = true">136 张</button>
          </div>
        </div>

        <div class="vx-card vx-rule-card">
          <div class="vx-rule-row">
            <span>允许吃牌</span>
            <VxSwitch v-model="mjRule.enableChi" label="允许吃牌" />
          </div>
          <div class="vx-rule-row">
            <span>允许点炮胡</span>
            <VxSwitch v-model="mjRule.allowDiscardHu" label="允许点炮胡" @change="!$event && (mjRule.allowDiscardHuWithZhong = false)" />
          </div>
          <div v-if="mjRule.allowDiscardHu" class="vx-rule-row">
            <span>手里有红中也能点炮胡</span>
            <VxSwitch v-model="mjRule.allowDiscardHuWithZhong" label="手里有红中也能点炮胡" />
          </div>
        </div>
        <h3>计分与番数</h3>
        <div class="vx-card vx-rule-card">
          <div class="vx-rule-row">
            <span>底分</span>
            <input v-model.number="mjRule.baseScore" type="number" min="1" max="100" class="vx-num-input" aria-label="底分" />
          </div>
          <div class="vx-rule-row">
            <span>启用杠分</span>
            <VxSwitch v-model="mjRule.enableKongScore" label="启用杠分" />
          </div>
          <div v-if="mjRule.enableKongScore" class="vx-rule-row">
            <span>每副杠分</span>
            <input v-model.number="mjRule.kongScore" type="number" min="0" max="100" class="vx-num-input" aria-label="每副杠分" />
          </div>
          <button type="button" class="vx-rule-details" @click="fansOpen = true">
            番数表 <span>查看详情 <VxIcon name="chevron-right" :size="16" /></span>
          </button>
        </div>
      </div>
      <button type="button" class="vx-btn-solid vx-create-btn" @click="ruleDraft = null">保存规则</button>
    </VxSheet>
    <VxSheet fullscreen :open="fansOpen" title="番数表" @close="fansOpen = false">
      <div class="vx-card vx-fan-summary vx-config-head">
        <GameEmblem game="mahjong" :size="46" />
        <div><strong>本局底分 {{ mjRule.baseScore }} 分</strong>
        <p>每份得分为底分乘以总番数。</p></div>
      </div>
      <section v-for="group in FAN_GROUPS" :key="group.name" class="vx-fan-group">
        <h3>{{ group.name }} <small>{{ group.note }}</small></h3>
        <div class="vx-card vx-fan-list">
          <div v-for="fan in group.rows" :key="fan.code" class="vx-fan-row">
            <div>{{ fan.label }}<small>{{ fan.desc }}</small></div>
            <strong>{{ mjRule.fanTable[fan.code] }} 番</strong>
          </div>
        </div>
      </section>
      <button type="button" class="vx-btn-soft vx-create-btn" @click="fansOpen = false">返回牌局规则</button>
    </VxSheet>
    <VxSheet fullscreen :open="ruleDraft?.game === 'werewolf'" title="角色与时限" @close="discardRules">
      <div class="vx-card vx-rule-card">
        <strong>{{ activeGame.name }} · {{ wfRule.playerCount }} 人</strong>

        <div class="vx-sub-rules">
          <div class="vx-rule-row">
            <span>预言家</span>
            <VxSwitch v-model="wfRule.seer" label="预言家" />
          </div>
          <div class="vx-rule-row">
            <span>女巫</span>
            <VxSwitch v-model="wfRule.witch" label="女巫" />
          </div>
          <div v-if="wfRule.witch" class="vx-rule-row">
            <span>女巫可以自救</span>
            <VxSwitch v-model="wfRule.witchSelfSave" label="女巫可以自救" />
          </div>
          <div class="vx-rule-row">
            <span>猎人</span>
            <VxSwitch v-model="wfRule.hunter" label="猎人" />
          </div>
          <div class="vx-rule-row">
            <span>守卫</span>
            <VxSwitch v-model="wfRule.guard" label="守卫" />
          </div>
          <div class="vx-rule-row">
            <span>狼人数</span>
            <input v-model.number="wfRule.wolfCount" type="number" min="1" :max="wfMaxWolves" class="vx-num-input" aria-label="狼人数" />
          </div>
          <div class="vx-rule-row">
            <span>夜晚 / 发言 / 投票（秒）</span>
            <div class="vx-timers">
              <input v-model.number="wfRule.nightSeconds" type="number" min="10" max="180" class="vx-num-input sm" aria-label="夜晚秒数" />
              <input v-model.number="wfRule.speechSeconds" type="number" min="10" max="180" class="vx-num-input sm" aria-label="发言秒数" />
              <input v-model.number="wfRule.voteSeconds" type="number" min="10" max="180" class="vx-num-input sm" aria-label="投票秒数" />
            </div>
          </div>
        </div>
      </div>
      <button type="button" class="vx-btn-solid vx-create-btn" @click="ruleDraft = null">保存规则</button>
    </VxSheet>
    <VxSheet :open="joinNoOpen" title="输入房间号加入" @close="joinNoOpen = false">
      <form class="vx-join-form" @submit.prevent="submitJoinByNo">
        <input
          v-model.trim="roomNoInput"
          type="text"
          maxlength="24"
          placeholder="输入房间号（字母或数字）"
          aria-label="房间号"
          class="vx-field"
        />
        <button type="submit" class="vx-btn-solid" style="width: 100%;" :disabled="!roomNoInput || joiningNo">
          {{ joiningNo ? '正在加入…' : `加入${activeGame.name}房间` }}
        </button>
      </form>
    </VxSheet>

    <!-- 深链邀请确认弹层 -->
    <VxSheet :open="Boolean(resolvedInvite)" :title="`接受${activeGame.name}邀请？`" @close="resolvedInvite = null">
      <p v-if="resolvedInvite" class="vx-body" style="margin: 0 0 18px; color: var(--sub);">
        {{ resolvedInvite.inviterNickName || '好友' }} 邀请你加入{{ activeGame.name }}房间，是否立即入座？
      </p>
      <div style="display: flex; flex-direction: column; gap: 10px;">
        <button type="button" class="vx-btn-solid" style="width: 100%;" @click="confirmResolvedInvite">立即入座</button>
        <button type="button" class="vx-btn-soft lg" style="width: 100%;" @click="declineResolvedInvite">婉拒邀请</button>
      </div>
    </VxSheet>

    <!-- 全站搜索选人组件 -->
    <VxLegacy>
      <OpponentPicker
        :visible="pickerOpen"
        :game-name="activeGame.name"
        :multiple="selectedType !== 'gomoku'"
        :max-count="maxInviteCount"
        submit-text="确定选择"
        @close="pickerOpen = false"
        @picked="onPickedFromModal"
      />
    </VxLegacy>
    <GameGroupPicker :visible="groupPickerOpen" @close="groupPickerOpen = false" @picked="onGroupsPicked" />
  </div>
</template>

<script setup>
import { computed, inject, onBeforeUnmount, onMounted, reactive, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useAuthStore } from '@/screen/app/store/auth'
import { useGameStore } from '@/screen/app/store/game'
import { useImStore } from '@/screen/app/store/im'
import { useRemarkStore } from '@/screen/app/store/remark'
import { fetchImUsers } from '@/screen/entities/im/api'
import {
  acceptGameInvite, createGameRoom, fetchActiveGameRooms, fetchPendingInvites, inviteGame, rejectGameInvite
} from '@/screen/entities/game/api'
import {
  acceptMahjongInvite, createMahjongRoom, fetchMahjongActiveRooms, fetchMahjongDefaultRule,
  fetchMahjongOpenRooms, fetchMahjongPendingInvites, inviteMahjong, joinMahjongByNo, joinMahjongRoom, rejectMahjongInvite
} from '@/screen/entities/game/mahjong'
import {
  acceptDdzInvite, fetchDdzActiveRooms, fetchDdzOpenRooms, fetchDdzPendingInvites,
  inviteDdz, joinDdzRoom, rejectDdzInvite
} from '@/screen/entities/game/ddz'
import {
  acceptWerewolfInvite, createWerewolfRoom, fetchWerewolfActiveRooms, fetchWerewolfDefaultRule,
  fetchWerewolfOpenRooms, fetchWerewolfPendingInvites, inviteWerewolf, joinWerewolfByNo, joinWerewolfRoom, rejectWerewolfInvite
} from '@/screen/entities/game/werewolf'
import {
  acceptNmsInvite, createNmsRoom, fetchNmsActiveRooms, fetchNmsOpenRooms,
  fetchNmsPendingInvites, inviteNms, joinNmsRoom, rejectNmsInvite
} from '@/screen/entities/game/nms'
import { gameRegistry } from '@/screen/features/game/gameRegistry'
import GameInviteLink from '@/screen/features/game/GameInviteLink.vue'
import OpponentPicker from '@/screen/features/game/OpponentPicker.vue'
import GameGroupPicker from '@/screen/features/game/GameGroupPicker.vue'
import { sendImGroupGameInvite } from '@/screen/entities/im/api'
import { createDdzRoomExt, joinDdzByNo, joinNmsByNo } from '../api'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import GameEmblem from '@/screen/features/game/GameEmblem.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxSwitch from '../components/VxSwitch.vue'
import VxSheet from '../components/VxSheet.vue'
import VxLegacy from '../components/VxLegacy.vue'

defineProps({ edgeFade: { type: Number, default: 0 } })

const route = useRoute()
const router = useRouter()
const goBack = inject('vx-go-back', () => router.replace('/game'))
const auth = useAuthStore()
const game = useGameStore()
const im = useImStore()
const remarks = useRemarkStore()

const GAMES = [
  { type: 'gomoku', name: '五子棋', players: '2 人', routeName: 'PortalGameHall', path: '/game/gomoku' },
  { type: 'ddz', name: '斗地主', players: '3–4 人', routeName: 'PortalDdzHall', path: '/game/ddz' },
  { type: 'mahjong', name: '红中麻将', players: '4 人', routeName: 'PortalMahjongHall', path: '/game/mahjong' },
  { type: 'werewolf', name: '狼人杀', players: '6–12 人', routeName: 'PortalWerewolfHall', path: '/game/werewolf' },
  { type: 'nms', name: '牛马杀', players: '4–8 人', routeName: 'PortalNmsHall', path: '/game/nms' }
]

const FAN_ROWS = [
  { code: 'PING_HU', label: '平胡', desc: '四组面子和一对将牌' },
  { code: 'PENG_PENG', label: '碰碰胡', desc: '四组刻子和一对将牌' },
  { code: 'QI_DUI', label: '七对', desc: '七组对子，无副露' },
  { code: 'QING_YI_SE', label: '清一色', desc: '同一花色，红中不破色' },
  { code: 'GANG_SHANG_KAI', label: '杠上开花', desc: '杠后补牌胡' },
  { code: 'HAI_DI_LAO_YUE', label: '海底捞月', desc: '最后一张胡' }
]

const FAN_GROUPS = [
  { name: '基础牌型', note: '取其中最高一项', rows: FAN_ROWS.slice(0, 3) },
  { name: '附加番型', note: '符合条件时叠加', rows: FAN_ROWS.slice(3) }
]
const fansOpen = ref(false)

const BOT_LEVELS = [
  { value: 'SIMPLE', label: '简单' },
  { value: 'NORMAL', label: '普通' },
  { value: 'HARD', label: '困难' }
]

const WF_PRESETS = {
  6: { wolfCount: 2, seer: true, witch: true, hunter: false, guard: false },
  7: { wolfCount: 2, seer: true, witch: true, hunter: true, guard: false },
  8: { wolfCount: 3, seer: true, witch: true, hunter: true, guard: false },
  9: { wolfCount: 3, seer: true, witch: true, hunter: true, guard: false },
  10: { wolfCount: 3, seer: true, witch: true, hunter: true, guard: true },
  11: { wolfCount: 4, seer: true, witch: true, hunter: true, guard: true },
  12: { wolfCount: 4, seer: true, witch: true, hunter: true, guard: true }
}

function detectTypeFromRoute() {
  const n = String(route.name || '')
  if (n === 'PortalDdzHall') return 'ddz'
  if (n === 'PortalGameHall') return 'gomoku'
  if (n === 'PortalWerewolfHall') return 'werewolf'
  if (n === 'PortalNmsHall') return 'nms'
  return 'mahjong'
}

const selectedType = ref(detectTypeFromRoute())
const ruleDraft = ref(null)
function editRules() {
  const rules = selectedType.value === 'mahjong' ? mjRule : wfRule
  ruleDraft.value = { game: selectedType.value, values: JSON.parse(JSON.stringify(rules)) }
}
function discardRules() {
  fansOpen.value = false
  const draft = ruleDraft.value
  if (!draft) return
  Object.assign(draft.game === 'mahjong' ? mjRule : wfRule, draft.values)
  ruleDraft.value = null
}
watch(selectedType, discardRules)
const activeGame = computed(() => GAMES.find((g) => g.type === selectedType.value) || GAMES[0])
const gameMeta = computed(() => gameRegistry[selectedType.value] || null)

const rounds = ref(1)
const accessMode = ref('FRIEND')
const ddzPlayers = ref(3)
const nmsPlayers = ref(6)
const nmsBotLevel = ref('NORMAL')
const withBots = ref(false)

const mjRule = reactive({
  includeHonors: false,
  enableChi: false,
  allowDiscardHu: false,
  allowDiscardHuWithZhong: false,
  baseScore: 1,
  enableKongScore: false,
  kongScore: 1,
  fanTable: { PING_HU: 1, PENG_PENG: 2, QING_YI_SE: 4, QI_DUI: 4, GANG_SHANG_KAI: 2, HAI_DI_LAO_YUE: 2 }
})

const wfRule = reactive({
  playerCount: 9,
  wolfCount: 3,
  seer: true,
  witch: true,
  hunter: true,
  guard: false,
  witchSelfSave: true,
  nightSeconds: 25,
  speechSeconds: 30,
  voteSeconds: 20
})

const wfGodCount = computed(() => [wfRule.seer, wfRule.witch, wfRule.hunter, wfRule.guard].filter(Boolean).length)
const wfMaxWolves = computed(() => Math.max(1, Math.floor((wfRule.playerCount - 1) / 2)))
const wfVillagerCount = computed(() => Math.max(0, wfRule.playerCount - wfRule.wolfCount - wfGodCount.value))

function applyWerewolfPreset(count) {
  wfRule.playerCount = count
  const preset = WF_PRESETS[count]
  if (preset) Object.assign(wfRule, preset)
}

// 邀请人数不在客户端截断，服务端仍会按房间座位与游戏规则返回逐项结果。
const maxInviteCount = 0

const friends = ref([])
const pickedUsers = ref([])
const pickerOpen = ref(false)
const groupPickerOpen = ref(false)
const groupTargets = ref([])
const invites = ref([])
const activeRooms = ref([])
const openRooms = ref([])
const creating = ref(false)
const resolvedInvite = ref(null)

const joinNoOpen = ref(false)
const roomNoInput = ref('')
const joiningNo = ref(false)

let dataGen = 0
let removeFrameListener = () => {}

function seatedOf(room) {
  if (Array.isArray(room?.seats)) return room.seats.filter((s) => s && (s.userId || s.nickName || s.bot)).length
  if (selectedType.value === 'werewolf') return Number(room?.seatedCount || 0)
  return Number(room?.seatedCount || room?.playerCount || 1)
}

const inviteSectionTitle = computed(() => {
  if (selectedType.value === 'gomoku') return '有人约你下棋'
  if (selectedType.value === 'werewolf') return '有人叫你组局'
  if (selectedType.value === 'nms') return '有人叫你开黑'
  return '有人叫你打牌'
})

const mergedRooms = computed(() => {
  const myUid = String(auth.userInfo?.userId || '')
  const isMine = (r) => Boolean(
    r.mySeat >= 0
    || (myUid && r.ownerId != null && String(r.ownerId) === myUid)
    || (myUid && Array.isArray(r.seats) && r.seats.some((s) => s && s.userId != null && String(s.userId) === myUid))
  )
  const seen = new Set()
  const out = []
  for (const r of activeRooms.value) {
    const id = String(r.roomId || r.id)
    seen.add(id)
    out.push({ ...r, _mine: true })
  }
  for (const r of openRooms.value) {
    const id = String(r.roomId || r.id)
    if (!seen.has(id)) out.push({ ...r, _mine: isMine(r) })
  }
  return out.slice(0, 8)
})

const createBtnLabel = computed(() => {
  if (creating.value) return '正在开房…'
  if (withBots.value && ['mahjong', 'werewolf', 'nms'].includes(selectedType.value)) return '马上单人开一局'
  if (pickedUsers.value.length > 0 || groupTargets.value.length > 0) {
    const targetCount = pickedUsers.value.length + groupTargets.value.length
    return `开房并发送邀请（${targetCount} 个目标）`
  }
  return '开房间'
})

function isPicked(uid) {
  return pickedUsers.value.some((u) => String(u.userId) === String(uid))
}

function toggleFriend(u) {
  const idx = pickedUsers.value.findIndex((x) => String(x.userId) === String(u.userId))
  if (idx >= 0) {
    pickedUsers.value.splice(idx, 1)
    return
  }
  pickedUsers.value.push(u)
}

function removePicked(uid) {
  pickedUsers.value = pickedUsers.value.filter((u) => String(u.userId) !== String(uid))
}

function removeGroupTarget(groupId) {
  groupTargets.value = groupTargets.value.filter((group) => String(group.groupId) !== String(groupId))
}

function onGroupsPicked(groups) {
  groupPickerOpen.value = false
  const next = Array.isArray(groups) ? groups : []
  const merged = new Map(groupTargets.value.map((group) => [String(group.groupId), group]))
  next.forEach((group) => merged.set(String(group.groupId), group))
  groupTargets.value = [...merged.values()]
}

function onPickedFromModal(selection) {
  pickerOpen.value = false
  const list = Array.isArray(selection) ? selection : (selection ? [selection] : [])
  const next = list.map((u) => ({
    userId: u.userId,
    displayName: u.remark || remarks.displayNameOf(u.userId, u.nickName || u.userName) || '好友',
    avatar: u.avatar || ''
  }))
  pickedUsers.value = next
}

function selectGame(type) {
  if (selectedType.value === type) return
  selectedType.value = type
  pickedUsers.value = []
  const target = GAMES.find((g) => g.type === type)
  if (target && route.path !== target.path) {
    router.replace(target.path)
  }
}

function goRoom(type, roomId) {
  router.push(`/game/${type}/room/${roomId}`)
}

async function createRoom() {
  if (creating.value) return
  creating.value = true
  try {
    const t = selectedType.value
    const extraRounds = rounds.value > 1 ? { rounds: rounds.value } : {}
    let res
    if (t === 'mahjong') {
      res = await createMahjongRoom({
        rule: {
          includeHonors: mjRule.includeHonors,
          enableChi: mjRule.enableChi,
          onlySelfDraw: !mjRule.allowDiscardHu,
          allowDiscardHuWithZhong: mjRule.allowDiscardHu && mjRule.allowDiscardHuWithZhong,
          baseScore: mjRule.baseScore,
          enableKongScore: mjRule.enableKongScore,
          kongScore: mjRule.kongScore,
          fanTable: mjRule.fanTable
        },
        withBots: withBots.value,
        accessMode: accessMode.value,
        ...extraRounds
      })
    } else if (t === 'ddz') {
      res = await createDdzRoomExt({
        playerMode: ddzPlayers.value,
        accessMode: accessMode.value,
        ...extraRounds
      })
    } else if (t === 'gomoku') {
      res = await createGameRoom('gomoku')
    } else if (t === 'werewolf') {
      res = await createWerewolfRoom({
        rule: {
          playerCount: wfRule.playerCount,
          wolfCount: wfRule.wolfCount,
          seer: wfRule.seer,
          witch: wfRule.witch,
          hunter: wfRule.hunter,
          guard: wfRule.guard,
          witchSelfSave: wfRule.witchSelfSave,
          nightSeconds: wfRule.nightSeconds,
          speechSeconds: wfRule.speechSeconds,
          voteSeconds: wfRule.voteSeconds
        },
        withBots: withBots.value,
        accessMode: accessMode.value
      })
    } else if (t === 'nms') {
      res = await createNmsRoom({
        playerMode: nmsPlayers.value,
        botLevel: nmsBotLevel.value,
        withBots: withBots.value,
        accessMode: accessMode.value
      })
    }
    const roomId = res?.roomId || res?.id
    if (!roomId) throw new Error('未能创建房间')

    if (pickedUsers.value.length && !withBots.value) {
      const inviteFn = {
        mahjong: inviteMahjong,
        ddz: inviteDdz,
        gomoku: inviteGame,
        werewolf: inviteWerewolf,
        nms: inviteNms
      }[t]
      const list = [...pickedUsers.value]
      await Promise.allSettled(list.map((u) => inviteFn(roomId, u.userId)))
    }
    if (groupTargets.value.length) {
      const card = JSON.stringify({
        roomId,
        roomNo: res?.roomNo || res?.room?.roomNo || '',
        gameType: t,
        gameName: activeGame.value.name,
        status: 'OPEN'
      })
      const sent = await Promise.allSettled(groupTargets.value.map((group) =>
        sendImGroupGameInvite(group.groupId, card,
          `game-group-${roomId}-${String(group.groupId)}-${Date.now()}`)))
      const success = sent.filter((item) => item.status === 'fulfilled').length
      if (success) feedback.success(`已把房间卡片发到 ${success} 个群聊`)
    }
    goRoom(t, roomId)
  } catch (err) {
    feedback.error(err?.message || '开房失败')
  } finally {
    creating.value = false
  }
}

async function enterOrJoin(r) {
  const t = selectedType.value
  const roomId = r.roomId || r.id
  if (r._mine) return goRoom(t, roomId)
  try {
    const joinFn = {
      mahjong: joinMahjongRoom,
      ddz: joinDdzRoom,
      werewolf: joinWerewolfRoom,
      nms: joinNmsRoom
    }[t]
    if (joinFn) await joinFn(roomId)
    goRoom(t, roomId)
  } catch (err) {
    if (/已在该房间|已在房间/.test(err?.message || '')) {
      goRoom(t, roomId)
      return
    }
    feedback.error(err?.message || '加入失败')
  }
}

async function submitJoinByNo() {
  if (!roomNoInput.value || joiningNo.value) return
  const code = roomNoInput.value
  const existing = mergedRooms.value.find((r) => String(r.roomNo || r.roomId || r.id) === String(code) && r._mine)
  if (existing) {
    joinNoOpen.value = false
    roomNoInput.value = ''
    goRoom(selectedType.value, existing.roomId || existing.id)
    return
  }
  joiningNo.value = true
  try {
    const t = selectedType.value
    let res
    if (t === 'mahjong') res = await joinMahjongByNo(code)
    else if (t === 'ddz') res = await joinDdzByNo(code)
    else if (t === 'werewolf') res = await joinWerewolfByNo(code)
    else if (t === 'nms') res = await joinNmsByNo(code)
    else {
      feedback.info('五子棋请从邀请或房间列表进入')
      return
    }
    const roomId = res?.roomId || res?.id
    joinNoOpen.value = false
    roomNoInput.value = ''
    if (roomId) goRoom(t, roomId)
  } catch (err) {
    if (/已在该房间|已在房间/.test(err?.message || '')) {
      const matched = mergedRooms.value.find((r) => String(r.roomNo || r.roomId || r.id) === String(code))
      if (matched) {
        joinNoOpen.value = false
        roomNoInput.value = ''
        goRoom(selectedType.value, matched.roomId || matched.id)
        return
      }
    }
    feedback.error(err?.message || '找不到这个房间号')
  } finally {
    joiningNo.value = false
  }
}

async function acceptInvite(inv) {
  try {
    const t = selectedType.value
    const fn = {
      mahjong: acceptMahjongInvite,
      ddz: acceptDdzInvite,
      gomoku: acceptGameInvite,
      werewolf: acceptWerewolfInvite,
      nms: acceptNmsInvite
    }[t]
    const state = await fn(inv.id)
    goRoom(t, state?.roomId || inv.roomId)
  } catch (err) {
    feedback.error(err?.message || '加入失败')
  }
}

async function rejectInvite(inv) {
  try {
    const fn = {
      mahjong: rejectMahjongInvite,
      ddz: rejectDdzInvite,
      gomoku: rejectGameInvite,
      werewolf: rejectWerewolfInvite,
      nms: rejectNmsInvite
    }[selectedType.value]
    await fn(inv.id)
    invites.value = invites.value.filter((x) => x.id !== inv.id)
  } catch (err) {
    feedback.error(err?.message || '操作失败')
  }
}

function loadInvitesForLink() {
  const fn = {
    mahjong: fetchMahjongPendingInvites,
    ddz: fetchDdzPendingInvites,
    gomoku: fetchPendingInvites,
    werewolf: fetchWerewolfPendingInvites,
    nms: fetchNmsPendingInvites
  }[selectedType.value]
  return fn().then((list) => {
    invites.value = Array.isArray(list) ? list : []
    return invites.value
  })
}

function onInviteResolved(inv) {
  resolvedInvite.value = inv || null
}

async function confirmResolvedInvite() {
  if (!resolvedInvite.value) return
  const target = resolvedInvite.value
  resolvedInvite.value = null
  await acceptInvite(target)
}

async function declineResolvedInvite() {
  if (!resolvedInvite.value) return
  const target = resolvedInvite.value
  resolvedInvite.value = null
  await rejectInvite(target)
}

async function loadDefaultRules(type, gen) {
  try {
    if (type === 'mahjong') {
      const rule = await fetchMahjongDefaultRule()
      if (gen !== dataGen || !rule) return
      mjRule.includeHonors = !!rule.includeHonors
      mjRule.baseScore = rule.baseScore ?? 1
      mjRule.enableKongScore = !!rule.enableKongScore
      mjRule.kongScore = rule.kongScore ?? 1
      if (rule.fanTable) mjRule.fanTable = { ...mjRule.fanTable, ...rule.fanTable }
    } else if (type === 'werewolf') {
      const rule = await fetchWerewolfDefaultRule()
      if (gen !== dataGen || !rule?.playerCount) return
      applyWerewolfPreset(rule.playerCount)
      wfRule.wolfCount = rule.wolfCount ?? wfRule.wolfCount
      wfRule.seer = !!rule.seer
      wfRule.witch = !!rule.witch
      wfRule.hunter = !!rule.hunter
      wfRule.guard = !!rule.guard
      wfRule.witchSelfSave = rule.witchSelfSave !== false
      wfRule.nightSeconds = rule.nightSeconds ?? 25
      wfRule.speechSeconds = rule.speechSeconds ?? 30
      wfRule.voteSeconds = rule.voteSeconds ?? 20
    }
  } catch { /* fallback defaults */ }
}

async function loadGameData() {
  const t = selectedType.value
  const gen = ++dataGen
  // 切换游戏立即清旧列表，避免点到上一游戏的房间
  activeRooms.value = []
  openRooms.value = []
  invites.value = []

  const loaders = {
    mahjong: [fetchMahjongActiveRooms, fetchMahjongOpenRooms, fetchMahjongPendingInvites],
    ddz: [fetchDdzActiveRooms, fetchDdzOpenRooms, fetchDdzPendingInvites],
    gomoku: [fetchActiveGameRooms, () => Promise.resolve([]), fetchPendingInvites],
    werewolf: [fetchWerewolfActiveRooms, fetchWerewolfOpenRooms, fetchWerewolfPendingInvites],
    nms: [fetchNmsActiveRooms, fetchNmsOpenRooms, fetchNmsPendingInvites]
  }[t]

  loadDefaultRules(t, gen)
  const [actRes, openRes, invRes] = await Promise.allSettled(loaders.map((fn) => fn()))
  if (gen !== dataGen) return
  activeRooms.value = actRes.status === 'fulfilled' && Array.isArray(actRes.value) ? actRes.value : []
  openRooms.value = openRes.status === 'fulfilled' && Array.isArray(openRes.value) ? openRes.value : []
  invites.value = invRes.status === 'fulfilled' && Array.isArray(invRes.value) ? invRes.value : []
}

async function loadFriends() {
  const myId = String(auth.userInfo?.userId || '')
  const map = new Map()
  for (const c of im.conversations || []) {
    if (c.chatType !== 'group' && c.peerUserId && String(c.peerUserId) !== myId) {
      map.set(String(c.peerUserId), {
        userId: c.peerUserId,
        displayName: remarks.displayNameOf(c.peerUserId, c.peerNickName || c.peerUsername) || '好友',
        avatar: c.peerAvatar || ''
      })
    }
  }
  try {
    const users = await fetchImUsers({ pageSize: 20 })
    const rows = Array.isArray(users) ? users : (users?.records || users?.rows || [])
    for (const u of rows) {
      if (u.userId && String(u.userId) !== myId && !map.has(String(u.userId))) {
        map.set(String(u.userId), {
          userId: u.userId,
          displayName: remarks.displayNameOf(u.userId, u.nickName || u.userName) || '站友',
          avatar: u.avatar || ''
        })
      }
    }
  } catch { /* fallback to conversations */ }
  friends.value = [...map.values()].slice(0, 12)
}

watch(() => route.name, () => {
  const next = detectTypeFromRoute()
  if (next !== selectedType.value) selectedType.value = next
})

watch(selectedType, () => loadGameData())

onMounted(() => {
  loadFriends()
  loadGameData()
  // 订阅实时对战帧：新邀请实时刷新、我房间开局自动入座
  removeFrameListener = game.addFrameListener((type, data) => {
    const cur = selectedType.value
    if (type === 'game.invite' || type === `${cur}.invite`) {
      loadGameData()
      return
    }
    if (type === 'game.start' && cur === 'gomoku' && data?.roomId) {
      goRoom('gomoku', data.roomId)
      return
    }
    if (type === `${cur}.state` && data?.roomId && data.mySeat != null && data.mySeat >= 0
      && ['BIDDING', 'PLAYING'].includes(data.status)) {
      goRoom(cur, data.roomId)
    }
  })
})

onBeforeUnmount(() => {
  dataGen++
  removeFrameListener()
})
</script>

<style scoped>
.vx-top-icon-btn {
  width: 44px;
  height: 44px;
  color: var(--ink);
}

.vx-lobby-hero {
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  justify-content: flex-end;
  min-height: clamp(122px, 40vw, 200px);
  padding: 18px;
  margin-top: 8px;
  color: white;
  background: linear-gradient(40deg,#061734bd,transparent 68%),var(--scene) center/cover;
  border: 1px solid #ffffff94;
  box-shadow: var(--lg-depth);
  text-shadow: 0 1px 5px #04102788;
}
.vx-lobby-hero span { font-size: 14px }
.vx-lobby-name { margin: 6px 0 0; font-size: 28px; line-height: 34px; color: inherit }
.vx-game-switcher { display: grid; grid-template-columns: repeat(5, minmax(0,1fr)); margin: 12px 0 14px; padding: 4px }
.vx-gs-btn { display: flex; min-width: 0; flex-direction: column; gap: 2px; align-items: center; justify-content: center; border-radius: 22px; min-height: 64px; font-size: 13px; color: var(--sub) }
.vx-gs-btn.is-active { background: var(--lg-surface); color: var(--on); box-shadow: var(--lg-depth); font-weight: 700 }
.vx-lobby-actions { position: sticky; bottom: calc(var(--vx-safe-bottom) + 12px); z-index: 2; display: grid; grid-template-columns: 31% 1fr; gap: 12px; margin: 10px 0 18px }
.vx-lobby-actions button { min-width: 0; padding-inline: 8px; backdrop-filter: var(--lg-blur); box-shadow: var(--lg-depth) }
.vx-lobby-page .vx-rule-desc { margin: 18px auto 10px; text-align: center }
.vx-rule-card {
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 14px;
}

.vx-rule-row {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.vx-rule-row.is-col {
  flex-direction: column;
  align-items: stretch;
  gap: 8px;
}

.vx-seg-pills {
  display: inline-flex;
  padding: 3px;
  border-radius: 18px;
  background: var(--fill);
  gap: 2px;
  flex-wrap: wrap;
}

.vx-seg-pill {
  min-height: 38px;
  padding: 0 12px;
  border-radius: 15px;
  font-size: 13px;
  font-weight: 600;
  color: var(--sub);
  transition: background 0.16s ease, color 0.16s ease;
}

.vx-seg-pill.is-active {
  background: var(--card);
  color: var(--ink);
  box-shadow: 0 2px 8px rgba(0, 0, 0, 0.08);
}

.vx-rule-details {
  display: flex;
  justify-content: space-between;
  align-items: center;
  width: 100%;
  min-height: 48px;
  font-size: 15px;
  font-weight: 600;
  color: var(--ink);
  border-block: 1px solid color-mix(in srgb, var(--ink) 12%, transparent);
  order: 2;
}
.vx-rule-details span { display: inline-flex; align-items: center; gap: 4px; color: var(--sub); font-size: 14px; font-weight: 400 }
.vx-rule-card > .vx-auto-fill { order: 3 }
.vx-rule-card > .vx-rule-row > .vx-seg-pills { flex: 0 1 72%; border-radius: 26px; background: var(--lg-surface); box-shadow: inset 0 1px 4px #535ca727 }
.vx-rule-card > .vx-rule-row > .vx-seg-pills button { flex: 1 0 auto; min-width: 40px; padding-inline: 6px; min-height: 39px; font-size: 14px; border-radius: 24px }
.vx-rule-card > .vx-rule-row > .vx-seg-pills button.is-active { color: var(--on); background: var(--lg-surface); box-shadow: var(--lg-depth) }
.vx-rule-card > .vx-rule-row > .vx-row-title { flex-shrink: 0 }
.vx-rule-card > .vx-rule-row.is-col > .vx-row-title { white-space: normal }
@media(max-width: 370px) {
  .vx-rule-card { padding: 12px }
  .vx-rule-row { gap: 5px }
  .vx-gs-btn { font-size: 12px }
  .vx-rule-card > .vx-rule-row > .vx-seg-pills button { padding-inline: 3px; min-width: 35px; font-size: 13px }
}
.vx-sub-rules {
  display: flex;
  flex-direction: column;
  gap: 10px;
  padding-top: 8px;
}

.vx-num-input {
  width: 72px;
  min-height: 40px;
  padding: 0 10px;
  border-radius: 12px;
  background: var(--fill);
  color: var(--ink);
  font-size: 16px;
  text-align: center;
}

.vx-num-input.sm {
  width: 58px;
  padding: 0 6px;
}

.vx-timers {
  display: flex;
  gap: 6px;
}

.vx-config-head { display: flex; gap: 12px; align-items: center; }
.vx-config-head small { display: block; margin-top: 4px; color: var(--sub); }
.vx-mj-config { display: grid; gap: 18px; min-height: calc(100dvh - var(--vx-safe-top) - var(--vx-safe-bottom) - 190px); align-content: start; }
.vx-mj-config h3 { font-size: 17px; margin: 6px 4px -6px; }
.vx-mj-config > .vx-rule-row { display: grid; gap: 8px; grid-template-columns: minmax(0, 1fr); }
.vx-mj-config .vx-seg-pills { background: var(--lg-surface); border-radius: 24px; box-shadow: var(--lg-depth); }
.vx-mj-config .vx-seg-pill { flex: 1; min-height: 44px; border-radius: 24px; }
.vx-mj-config .vx-seg-pill.is-active { color: var(--on); background: var(--lg-surface); box-shadow: var(--lg-depth); }
.vx-mj-config .vx-rule-card { gap: 0; padding-block: 4px; }
.vx-mj-config .vx-rule-card > * { min-height: 54px; }
.vx-mj-config .vx-rule-card > * + * { border-top: 1px solid color-mix(in srgb, var(--ink) 10%, transparent); }
.vx-fan-summary { padding: 16px; }
.vx-fan-summary p, .vx-fan-group small { font-weight: 400; color: var(--sub); font-size: 14px; margin: 4px 0 0; display: block; }
.vx-fan-group { margin: 22px 0; }
.vx-fan-group h3, .vx-fan-row { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.vx-fan-group h3 { font-size: 17px; margin: 0 6px 10px; }
.vx-fan-list { padding: 0 18px; }
.vx-fan-row { padding: 14px 0; font-size: 16px; font-weight: 600; }
.vx-fan-row + .vx-fan-row { border-top: 1px solid color-mix(in srgb, var(--ink) 12%, transparent); }
.vx-fan-row strong { white-space: nowrap; color: var(--on); padding: 6px 10px; background: var(--lg-surface); border-radius: 16px; }

.vx-rule-desc {
  margin: 0;
  padding-top: 10px;
  border-top: 1px solid color-mix(in srgb, var(--ink) 8%, transparent);
}

.vx-invite-sec {
  margin-top: 22px;
}

.vx-invite-actions {
  display: flex;
  align-items: center;
  gap: 10px;
}

.vx-invite-actions button {
  color: var(--brand);
  background: transparent;
  border: 0;
  cursor: pointer;
}

.vx-picked-chips .is-group {
  color: var(--brand);
}

.vx-picked-chips {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-bottom: 10px;
}

.vx-friends-strip {
  display: flex;
  gap: 14px;
  overflow-x: auto;
  scrollbar-width: none;
  margin: 0 -20px;
  padding: 2px 20px;
}
.vx-friends-strip::-webkit-scrollbar { display: none; }

.vx-friend-pick {
  flex: none;
  width: 60px;
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 6px;
}

.vx-fp-av {
  position: relative;
}

.vx-fp-ck {
  position: absolute;
  right: -2px;
  bottom: -2px;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: var(--brand);
  color: var(--onbrand);
  display: flex;
  align-items: center;
  justify-content: center;
  box-shadow: 0 0 0 2px var(--bg);
}

.vx-create-btn {
  width: 100%;
  margin-top: 22px;
}

.vx-rooms-sec {
  margin-top: 26px;
}

.vx-room-list {
  display: flex;
  flex-direction: column;
  gap: 10px;
}

.vx-room-card {
  width: 100%;
  padding: 14px 16px;
  display: flex;
  align-items: center;
  gap: 12px;
  text-align: left;
}

.vx-rc-copy .vx-row-title { overflow-wrap: anywhere; white-space: normal; }

.vx-rc-copy {
  flex: 1;
  min-width: 0;
  display: flex;
  flex-direction: column;
  gap: 2px;
}

.vx-join-form {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.vx-ellipsis {
  max-width: 60px;
  white-space: nowrap;
  overflow: hidden;
  text-overflow: ellipsis;
}
</style>
