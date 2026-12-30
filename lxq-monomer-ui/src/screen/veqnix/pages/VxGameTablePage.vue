<template>
  <div class="vx-table-root" :class="[`is-${gameType}`, { 'is-werewolf-night': gameType === 'werewolf' && !wolfDay }]">
    <!-- ==================== 加载中 / 无房间 ==================== -->
    <div v-if="loading" class="vx-table-center">
      <VxTopBar mode="detail" :title="gameTitle" />
      <div class="vx-skel" style="width: 220px; height: 220px; border-radius: 32px;"></div>
    </div>

    <div v-else-if="!room" class="vx-table-center">
      <VxTopBar mode="detail" :title="gameTitle" />
      <VxStateView
        :icon="gameIcon"
        :icon-size="140"
        title="没找到这个房间"
        desc="房间可能已经结束或解散了"
        primary-label="回游戏大厅"
        @primary="backHall"
      />
    </div>

    <!-- ==================== 结算视图（AppResult 1:1 复刻，适配全部 5 款游戏） ==================== -->
    <div v-else-if="isSettled && !showReplay" class="vx-result-scroll">
      <VxTopBar mode="detail" :title="waitingRematch ? '再来一局' : ''" :on-back="backHall">
        <template #actions>
          <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="看复盘" @click="openReplay">
            <VxIcon name="history" :size="20" />
          </VxGlass>
        </template>
      </VxTopBar>

      <div class="vx-result-stage">
        <template v-if="waitingRematch">
          <img :src="`/images/games/${gameType}.webp`" width="112" height="112" alt="" class="vx-rematch-art" />
          <h1 class="vx-result-title">等待牌友确认</h1>
          <p class="vx-callout vx-result-sub">{{ gameTitle }} · 房号 {{ roomNumber }}</p>
        </template>
        <template v-else>
          <VxAvatar :src="winnerAvatar" :name="winnerName" :size="86" />
          <h1 class="vx-result-title">{{ resultHeadline }}</h1>
          <p class="vx-callout vx-result-sub">{{ resultSubline }}</p>

          <!-- 麻将胡牌条展示 -->
          <div v-if="gameType === 'mahjong' && resultMahjongTiles.length" class="vx-result-tiles">
            <div v-for="(t, idx) in resultMahjongTiles" :key="`${t}-${idx}`" class="vx-mj-tile is-mini">
              <TileFace :tile="t" />
            </div>
          </div>

          <!-- 座位得分明细卡 -->
          <div v-if="scoreRows.length" class="vx-card vx-score-card">
            <div v-for="row in scoreRows" :key="row.key" class="vx-score-row">
              <VxAvatar :src="row.avatar" :name="row.name" :size="44" />
              <div class="vx-sr-copy">
                <strong class="vx-row-title">{{ row.name }}</strong>
                <span class="vx-caption">{{ row.note }}</span>
              </div>
              <span class="vx-sr-delta" :class="{ 'is-pos': row.delta > 0, 'is-neg': row.delta < 0 }">
                {{ row.deltaText }}
              </span>
            </div>
          </div>

        </template>
        <section v-if="waitingRematch" class="vx-card vx-score-card" aria-live="polite">
          <p v-if="!room.seats?.length" class="vx-caption">请求已发出，等待对方确认</p>
          <div v-for="seat in room.seats || []" :key="seat.seatNo" class="vx-score-row">
            <VxAvatar :src="seat.avatar" :name="seatNameOf(seat)" :size="38" />
            <strong class="vx-sr-copy">{{ seat.seatNo === room.mySeat ? '你' : seatNameOf(seat) || '牌友' }}</strong>
            <span class="vx-caption">{{ seat.seatNo === room.mySeat || Number(seat.rematch) === 1 ? '已确认' : '等待回应' }}</span>
          </div>
        </section>
        <button v-else-if="!isSpectator" type="button" class="vx-btn-solid vx-rematch-btn vx-tap" :disabled="rematching" @click="doRematch">
          {{ rematching ? '正在准备…' : rematchLabel }}
        </button>
        <button type="button" class="vx-back-hall-link" @click="backHall">回大厅</button>
      </div>
    </div>

    <!-- ==================== 等待入座房间（全部 5 款共用） ==================== -->
    <div v-else-if="room.status === 'WAITING'" class="vx-wait-scroll">
      <VxTopBar mode="detail" :title="`${gameTitle} · 等待开局`" :on-back="backHall">
        <template #actions>
          <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="复制房号" @click="copyRoomNo">
            <AppIcon name="copy" :size="20" />
          </VxGlass>
        </template>
      </VxTopBar>

      <div class="vx-wait-stage">
        <button type="button" class="vx-wait-code" :style="{ backgroundImage: `linear-gradient(90deg,#071225b8,transparent),url(/images/games/${gameType}-scene.webp)` }" @click="copyRoomNo">
          <span class="vx-caption">房间号 · 点击复制</span>
          <strong class="vx-room-no" :style="{ '--digits': roomNumber.length }">{{ roomNumber }}</strong>
        </button>

        <div class="vx-wait-count"><strong>等待入座</strong><span>{{ occupiedCount }} / {{ roomCapacity }} 人</span></div>
        <div class="vx-seat-grid">
          <div v-for="(s, idx) in waitingSeats" :key="idx" class="vx-card vx-seat-tile">
            <VxAvatar v-if="s.occupied" :src="s.avatar" :name="s.name" :size="48" />
            <button v-else-if="isRoomOwner" type="button" class="vx-seat-empty" aria-label="邀请好友入座" :disabled="busy" @click="pickerOpen = true">+</button>
            <div v-else class="vx-seat-empty">+</div>
            <strong class="vx-callout vx-ellipsis">{{ s.occupied ? s.name : isRoomOwner ? '邀请好友' : '空位' }}</strong>
            <span class="vx-caption">{{ s.statusText }}</span>
          </div>
        </div>

        <div class="vx-wait-actions">
          <button
            v-if="canStartRoom"
            type="button"
            class="vx-btn-solid"
            style="width: 100%;"
            :disabled="busy"
            @click="doStartGame"
          >
            开始对局
          </button>
          <button v-if="isRoomOwner && inviteQuota" class="vx-btn-solid" type="button" :disabled="busy" @click="pickerOpen = true">邀请好友</button>
          <div class="vx-wait-pair">
            <button
              v-if="isRoomOwner && inviteQuota && ['mahjong', 'werewolf', 'nms'].includes(gameType)"
              type="button"
              class="vx-btn-soft lg"
              :disabled="busy"
              @click="doAddBot"
            >
              加机器人
            </button>
            <button
              v-if="['mahjong', 'werewolf'].includes(gameType)"
              type="button"
              class="vx-btn-soft lg"
              :disabled="busy"
              @click="doToggleReady"
            >
              {{ myReady ? '取消准备' : '准备好了' }}
            </button>
          </div>
          <button type="button" class="vx-back-hall-link" style="color: var(--err);" @click="doLeaveOrCancel">
            {{ isRoomOwner ? '解散房间' : '退出房间' }}
          </button>
        </div>
      </div>
    </div>

    <!-- ==================== 1. 五子棋牌桌（AppRoom1 1:1 复刻） ==================== -->
    <div v-else-if="gameType === 'gomoku'" class="vx-gomoku-stage">
      <VxTopBar mode="detail" title="五子棋" :on-back="backHall">
        <template #actions>
          <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" aria-label="对局信息" @click="openReplay">
            <VxIcon name="eye" :size="20" />
          </VxGlass>
        </template>
      </VxTopBar>

      <!-- 对手栏 -->
      <div class="vx-gm-player">
        <VxAvatar :src="gomokuOpponent.avatar" :name="gomokuOpponent.name" :size="44" />
        <div class="vx-gm-pcopy">
          <div class="vx-gm-pname">
            <strong class="vx-row-title">{{ gomokuOpponent.name }}</strong>
            <span class="vx-stone-badge" :class="gomokuOpponent.color === 1 ? 'is-black' : 'is-white'"></span>
          </div>
          <span class="vx-caption">{{ gomokuMyTurn ? '刚下完，等你' : '正在想下一步…' }}</span>
        </div>
        <span class="vx-clock-pill">{{ gomokuClockText }}</span>
      </div>

      <!-- 15×15 浅蓝棋盘 -->
      <div class="vx-board-frame" :class="{ 'is-zoomed': boardZoomed }">
        <svg viewBox="0 0 320 320" class="vx-board-svg">
          <g stroke="color-mix(in srgb, var(--on) 28%, transparent)" stroke-width="1">
            <line v-for="i in 15" :key="`h${i}`" x1="16" :y1="16 + (i - 1) * 20.57" x2="304" :y2="16 + (i - 1) * 20.57" />
            <line v-for="i in 15" :key="`v${i}`" :x1="16 + (i - 1) * 20.57" y1="16" :x2="16 + (i - 1) * 20.57" y2="304" />
          </g>
          <!-- 星位 -->
          <circle v-for="[sx, sy] in starPoints" :key="`${sx}-${sy}`" :cx="16 + sx * 20.57" :cy="16 + sy * 20.57" r="3" fill="var(--on)" opacity="0.55" />
          <!-- 棋子 -->
          <g v-for="st in gomokuStones" :key="`${st.x}-${st.y}`">
            <circle
              :cx="16 + st.x * 20.57"
              :cy="16 + st.y * 20.57"
              r="9"
              :fill="st.c === 1 ? '#262b35' : '#ffffff'"
              :stroke="st.c === 1 ? '#111' : 'rgba(20,30,50,0.14)'"
              stroke-width="0.8"
            />
            <circle v-if="st.last" :cx="16 + st.x * 20.57" :cy="16 + st.y * 20.57" r="3" fill="var(--warm)" />
          </g>
          <!-- 可点热区 -->
          <g v-if="gomokuMyTurn && !isSpectator">
            <rect
              v-for="cell in 225"
              :key="cell"
              :x="16 + ((cell - 1) % 15) * 20.57 - 10"
              :y="16 + Math.floor((cell - 1) / 15) * 20.57 - 10"
              width="20"
              height="20"
              fill="transparent"
              @click="placeGomoku((cell - 1) % 15, Math.floor((cell - 1) / 15))"
            />
          </g>
        </svg>
      </div>

      <!-- 自己栏 -->
      <div class="vx-gm-player">
        <VxAvatar :src="auth.userInfo?.avatar" :name="auth.userInfo?.nickName || '你'" :size="44" />
        <div class="vx-gm-pcopy">
          <div class="vx-gm-pname">
            <strong class="vx-row-title">你</strong>
            <span class="vx-stone-badge" :class="room.myColor === 1 ? 'is-black' : 'is-white'"></span>
          </div>
          <span class="vx-caption">{{ gomokuMyTurn ? `轮到你，第 ${(room.moveCount || 0) + 1} 手` : `已下 ${room.moveCount || 0} 手` }}</span>
        </div>
        <span class="vx-clock-pill is-mine">{{ gomokuMyTurn ? '你的回合' : '等待中' }}</span>
      </div>

      <!-- 最近一句聊天 -->
      <div v-if="latestChat" class="vx-chat-toast" @click="chatOpen = true">
        <span class="vx-caption">{{ remarks.displayNameOf(latestChat.senderId, latestChat.senderNickName || '站友') }}：{{ latestChat.content }}</span>
      </div>

      <!-- 底部 3 玻璃操作条 -->
      <div class="vx-gm-dock">
        <VxGlass tag="button" type="button" kind="thick" :radius="24" class="vx-gm-pill vx-tap" @click="chatOpen = true">
          <VxIcon name="message-circle" :size="18" /><span>聊天</span>
        </VxGlass>
        <VxGlass tag="button" type="button" kind="thick" :radius="24" class="vx-gm-pill vx-tap" @click="boardZoomed = !boardZoomed">
          <VxIcon name="maximize-2" :size="18" /><span>{{ boardZoomed ? '还原' : '放大' }}</span>
        </VxGlass>
        <VxGlass tag="button" type="button" kind="thick" :radius="24" class="vx-gm-pill vx-tap" :disabled="actionBusy" @click="doResign">
          <VxIcon name="flag" :size="18" /><span>认输</span>
        </VxGlass>
      </div>
    </div>

    <!-- ==================== 2. 红中麻将牌桌（AppRoom 1:1 复刻） ==================== -->
    <div v-else-if="gameType === 'mahjong'" class="vx-felt-stage">
      <div class="vx-felt-top">
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" @click="backHall">
          <VxIcon name="chevron-left" :size="20" />
        </VxGlass>
        <div class="vx-felt-pill">红中麻将 · 第 {{ room.turnNo || 1 }} 巡，剩 {{ room.wallCount ?? 0 }} 张<template v-if="room.match"> · {{ matchText(room.match) }}</template></div>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" @click="chatOpen = true">
          <VxIcon name="message-circle" :size="20" />
        </VxGlass>
      </div>

      <!-- 其余 3 位牌友 -->
      <div class="vx-mj-seats">
        <div v-for="s in otherSeats" :key="s.seatNo" class="vx-mj-seat" :class="{ 'is-turn': s.seatNo === room.currentSeat }">
          <VxAvatar :src="s.avatar" :name="seatNameOf(s) || `座位${s.seatNo + 1}`" :size="36" />
          <div class="vx-mj-sc">
            <strong class="vx-caption" style="color: var(--ink); font-weight: 600;">{{ seatNameOf(s) || `座位${s.seatNo + 1}` }}</strong>
            <span class="vx-caption">{{ s.score != null ? `${s.score} 分` : '' }} · 剩 {{ s.handCount ?? 13 }} 张</span>
          </div>
        </div>
      </div>

      <!-- 中央倒计时环 + 最近弃牌 -->
      <div class="vx-table-mid">
        <div v-for="pile in discardPiles" :key="pile.side" class="vx-river"
             :class="'side-' + pile.side" :aria-label="pile.name + '的弃牌'">
          <span v-for="(tile, i) in pile.tiles" :key="i" class="vx-river-tile"><TileFace :tile="tile" /></span>
        </div>
        <div class="vx-turn-ring">
          <strong>{{ countdownSec }}</strong>
          <span>{{ room.myTurn ? '轮到你' : '等待中' }}</span>
        </div>
        <div v-if="room.lastDiscard?.tile" class="vx-last-discard">
          <span class="vx-caption">刚打出</span>
          <div class="vx-mj-tile is-mini"><TileFace :tile="room.lastDiscard.tile" /></div>
        </div>
      </div>

      <!-- 吃/碰/杠/胡/过 操作钮 -->
      <div v-if="mjActions.length" class="vx-action-bar">
        <button
          v-for="act in mjActions"
          :key="act.key"
          type="button"
          class="vx-act-circle vx-tap"
          :class="{ 'is-primary': act.primary, 'is-busy': actionBusy, 'is-wide': act.label.length > 1 }"
          :disabled="actionBusy"
          @click="act.run()"
        >
          {{ act.label }}
        </button>
      </div>

      <div v-if="ownSeat" class="vx-felt-me">
        <VxAvatar :src="ownSeat.avatar" :name="ownSeat.nickName || '你'" :size="36" />
        <div><strong>{{ ownSeat.nickName || '你' }}</strong><small>{{ ownSeat.isDealer ? '庄家 · ' : '' }}{{ ownSeat.score ?? 0 }} 分</small></div>
        <span>手牌 {{ room.myHand?.length ?? 0 }} 张</span>
      </div>
      <!-- 自己手牌（轻点上提，再点打出） -->
      <div v-if="room.myMelds?.length" class="vx-melds">
        <span v-for="(meld, index) in room.myMelds" :key="index" :aria-label="meld.kindLabel">
          <TileFace v-for="(tile, i) in meldTiles(meld)" :key="i" :tile="tile" />
        </span>
      </div>
      <div class="vx-mj-hand">
        <button
          v-for="(tile, idx) in room.myHand || []"
          :key="`${tile}-${idx}`"
          type="button"
          class="vx-mj-tile vx-tap"
          :class="{ 'is-raised': selectedMjIdx === idx, 'is-busy': actionBusy }"
          :disabled="actionBusy || !canDiscard(tile)"
          @click="tapMjTile(idx, tile)"
        >
          <TileFace :tile="tile" />
        </button>
      </div>
    </div>

    <!-- ==================== 3. 斗地主牌桌（AppRoom0 1:1 复刻） ==================== -->
    <div v-else-if="gameType === 'ddz'" class="vx-felt-stage">
      <div class="vx-felt-top">
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" @click="backHall">
          <VxIcon name="chevron-left" :size="20" />
        </VxGlass>
        <div class="vx-felt-pill">
          斗地主 · 底分 {{ room.bidScore || 1 }}，{{ room.multiplier || 1 }} 倍<template v-if="room.match"> · {{ matchText(room.match) }}</template>
        </div>
        <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" @click="chatOpen = true">
          <VxIcon name="message-circle" :size="20" />
        </VxGlass>
      </div>

      <!-- 底牌 + 对手 -->
      <div v-if="room.bottomCards?.length" class="vx-ddz-bottom">
        <span v-for="c in room.bottomCards" :key="c" class="vx-mini-card" :class="{ 'is-red': isDdzRed(c) }">
          {{ ddzRank(c) }}{{ ddzSuit(c) }}
        </span>
      </div>

      <div class="vx-ddz-opponents">
        <div v-for="s in otherSeats" :key="s.seatNo" class="vx-ddz-opp" :class="{ 'is-turn': s.seatNo === room.currentSeat }">
          <VxAvatar :src="s.avatar" :name="seatNameOf(s) || '牌友'" :size="40" />

          <div class="vx-ddz-ocopy">
            <strong class="vx-caption" style="color: var(--ink); font-weight: 600;">{{ seatNameOf(s) || '牌友' }}</strong>
            <span class="vx-caption">{{ room.status === 'BIDDING' ? '叫分中' : s.seatNo === room.landlordSeat ? '地主' : '农民' }} · {{ s.cardCount ?? 17 }} 张</span>
          </div>
        </div>
      </div>

      <!-- 中央最近出牌 -->
      <div class="vx-table-mid">
        <div v-if="lastDdzPlayedCards.length" class="vx-ddz-played" :style="{ '--count': lastDdzPlayedCards.length }">
          <div v-for="c in lastDdzPlayedCards" :key="c" class="vx-pcard is-mid" :class="{ 'is-red': isDdzRed(c) }">
            <span class="vx-pc-r">{{ ddzRank(c) }}</span>
            <span class="vx-pc-s">{{ ddzSuit(c) }}</span>
          </div>
        </div>
        <span v-else class="vx-caption">{{ room.myTurn ? `轮到你 · ${countdownSec}s` : `等待对手 · ${countdownSec}s` }}</span>
      </div>

      <div v-if="ownSeat" class="vx-felt-me">
        <VxAvatar :src="ownSeat.avatar" :name="ownSeat.nickName || '你'" :size="36" />
        <div><strong>{{ ownSeat.nickName || '你' }}</strong>
          <small>{{ room.status === 'BIDDING' ? '叫分中' : room.mySeat === room.landlordSeat ? '地主' : '农民' }} · 还剩 {{ room.myHand?.length ?? 0 }} 张</small>
        </div>
        <span>{{ countdownSec }} 秒</span>
      </div>
      <!-- 叫分 / 出牌动作栏 -->
      <div v-if="room.myTurn" class="vx-ddz-btns">
        <template v-if="room.status === 'BIDDING'">
          <button type="button" class="vx-btn-soft sm" :disabled="actionBusy" @click="doDdzBid(0)">不叫</button>
          <button v-for="sc in [1, 2, 3]" :key="sc" type="button" class="vx-btn-solid sm-cta" :disabled="actionBusy || (room.bidScore || 0) >= sc" @click="doDdzBid(sc)">
            {{ sc }} 分
          </button>
        </template>
        <template v-else>
          <button v-if="!room.mustLead" type="button" class="vx-btn-soft sm" :disabled="actionBusy" @click="doDdzPass">不出</button>
          <button type="button" class="vx-btn-soft sm" :disabled="actionBusy" @click="doDdzHint">提示</button>
          <button type="button" class="vx-btn-solid sm-cta" :disabled="actionBusy || !selectedDdz.length" @click="doDdzPlay">
            出牌
          </button>
        </template>
      </div>

      <!-- 自己手牌 -->
      <div class="vx-ddz-hand" :class="{ 'is-fanned': room.myHand?.length <= 12 }" :style="{ '--hand-count': room.myHand?.length || 1 }">
        <button
          v-for="(c, i) in room.myHand || []"
          :key="c"
          :style="{ '--offset': i - (room.myHand.length - 1) / 2 }"
          type="button"
          class="vx-pcard vx-tap"
          :class="{ 'is-red': isDdzRed(c), 'is-raised': selectedDdz.includes(c), 'is-busy': actionBusy }"
          :disabled="actionBusy"
          @click="toggleDdzCard(c)"
        >
          <span class="vx-pc-r">{{ ddzRank(c) }}</span>
          <span class="vx-pc-s">{{ ddzSuit(c) }}</span>
        </button>
      </div>
    </div>

    <!-- ==================== 4. 狼人杀牌桌（AppRoom2 1:1 复刻：固定深夜） ==================== -->
    <div v-else-if="gameType === 'werewolf'" class="vx-wolf-stage" :class="{ 'is-day':wolfDay }">
      <VxTopBar mode="detail" title="狼人杀" :on-back="backHall">
        <template #actions>
          <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" @click="chatOpen = true">
            <VxIcon name="message-circle" :size="20" />
          </VxGlass>
        </template>
      </VxTopBar>

      <!-- 圆形座位阵 + 中央夜/昼提示 -->
      <div class="vx-wolf-arena">
        <div class="vx-wolf-center">
          <GameEmblem game="werewolf" :size="84" />
          <span class="vx-caption">第 {{ room.dayNo || 1 }} 天</span>
          <strong class="vx-wolf-phase">{{ room.phaseName || (room.phase === 'SEER' ? '预言家请睁眼' : '天黑请闭眼') }}</strong>
          <span class="vx-wolf-cd">还有 {{ countdownSec }} 秒</span>
        </div>

        <button
          v-for="(s, idx) in room.seats || []"
          :key="s.seatNo"
          type="button"
          class="vx-wolf-seat"
          :class="{ 'is-dead': s.alive === false, 'is-picked': selectedWolfSeat === s.seatNo }"
          :disabled="actionBusy || !wolfTargetAllowed(s.seatNo)"
          :style="wolfSeatStyle(idx, (room.seats || []).length)"
          @click="pickWolfTarget(s.seatNo)"
        >
          <span class="vx-ws-num" :class="{ 'is-picked': selectedWolfSeat === s.seatNo }">{{ s.seatNo + 1 }}</span>
          <VxAvatar :src="s.avatar" :name="seatNameOf(s) || `${s.seatNo + 1}号`" :size="48" />
          <span class="vx-ws-name">{{ s.seatNo === room.mySeat ? '你' : (seatNameOf(s) || `${s.seatNo + 1}号`) }}</span>
          <small v-if="room.myOptions?.wolfMates?.includes(s.seatNo)">同伴</small>
          <small v-else-if="room.myOptions?.seerChecks?.[s.seatNo] != null">{{ room.myOptions.seerChecks[s.seatNo] ? '狼人' : '好人' }}</small>
        </button>
      </div>

      <!-- 底部深夜行动卡片 -->
      <div class="vx-wolf-panel">
        <div class="vx-wp-head">
          <GameEmblem game="werewolf" :size="42" />
          <div>
            <strong class="vx-row-title">{{ wolfRoleTitle }}</strong>
            <div class="vx-caption">{{ wolfPromptDesc }}</div>
          </div>
        </div>

        <div v-if="wolfActions.includes('WOLF_CHAT')" class="vx-wp-speech">
          <div class="vx-wolf-private" aria-label="狼频道">
            <p v-for="chat in room.myOptions.wolfChats" :key="chat.no">{{ chat.seat + 1 }} 号 · {{ chat.text }}</p>
          </div>
          <input v-model.trim="wolfChatText" maxlength="200" class="vx-field" placeholder="狼频道发言（仅同伴可见）" />
          <button type="button" class="vx-btn-soft lg" :disabled="actionBusy || !wolfChatText" @click="sendWolfChat">发送给同伴</button>
        </div>
        <div v-if="wolfActions.includes('SPEECH_DONE')" class="vx-wp-speech">
          <input v-model.trim="speechDraft" maxlength="200" type="text" placeholder="写点发言内容，留空直接过麦" class="vx-field" />
          <button type="button" class="vx-btn-solid" :disabled="actionBusy" @click="doWolfSpeech">结束发言</button>
        </div>
        <div v-if="wolfButtons.length" class="vx-wp-acts">
          <span v-if="room.phase === 'WITCH' && room.myOptions?.witchKnownVictim != null && room.myOptions.witchKnownVictim >= 0">
            今晚 {{ room.myOptions.witchKnownVictim + 1 }} 号被袭击
          </span>
          <button v-for="item in wolfButtons" :key="item.label" type="button" :class="item.soft ? 'vx-btn-soft lg' : 'vx-btn-solid'"
                  :disabled="actionBusy || (item.target && !wolfTargetAllowed(selectedWolfSeat))"
                  @click="submitWolfAction(item)">
            {{ item.label }}{{ item.target ? (selectedWolfSeat == null ? '目标' : (selectedWolfSeat + 1) + ' 号') : '' }}
          </button>
        </div>

        <div class="vx-wp-foot vx-caption">
          <span>存活 {{ room.aliveCount ?? 0 }} 人</span>
          <span v-if="room.voteCommitted">已投票 {{ room.voteCommitted }} 人</span>
        </div>
      </div>
    </div>

    <!-- ==================== 5. 牛马杀牌桌（AppRoom3 1:1 复刻） ==================== -->
    <div v-else-if="gameType === 'nms'" class="vx-nms-stage">
      <VxTopBar mode="detail" :title="`牛马杀，第 ${room.round || 1} 轮`" :on-back="backHall">
        <template #actions>
          <VxGlass tag="button" type="button" kind="thin" class="vx-top-icon-btn vx-tap" :radius="22" @click="chatOpen = true">
            <VxIcon name="message-circle" :size="20" />
          </VxGlass>
        </template>
      </VxTopBar>

      <!-- 本轮公司事件横幅 -->
      <div class="vx-nms-event">
        <div>
          <span class="vx-caption" style="color: var(--on); font-weight: 600;">本轮公司事件</span>
          <strong class="vx-headline" style="display: block; margin: 4px 0;">{{ room.companyEventName || '平稳打工' }}</strong>
          <p class="vx-caption" style="margin: 0;">{{ room.companyEventDescription || `公账 ${room.companyMoney ?? 0} 元` }}</p>
        </div>
        <GameEmblem game="nms" :size="68" />
      </div>

      <!-- 对手玩家卡片网格（点选目标） -->
      <div class="vx-nms-grid">
        <button
          v-for="s in otherSeats"
          :key="s.seatNo"
          type="button"
          class="vx-nms-player vx-tap"
          :class="{ 'is-picked': targetableSeats.has(s.seatNo), 'is-dead': s.alive === false }"
          :disabled="interactionLocked || !(targetableSeats.has(s.seatNo) || prompt?.kind === 'VOTE' || prompt?.kind === 'BOSS_FINE')"
          @click="clickTarget(s)"
        >
          <VxAvatar :src="s.avatar" :name="seatNameOf(s) || '同事'" :size="44" />
          <strong class="vx-callout vx-ellipsis">{{ seatNameOf(s) || `${s.seatNo + 1}号` }}</strong>
          <span class="vx-caption">{{ s.seatNo === room.bossSeat ? '老板 · ' : '' }}{{ s.money ?? 0 }} 元</span>
          <div class="vx-hp-dots">
            <span v-for="h in 4" :key="h" class="vx-hp-dot" :class="{ 'is-on': h <= (s.hp ?? 0) }"></span>
          </div>
        </button>
      </div>

      <!-- 我的身份与体力 -->
      <div class="vx-nms-me">
        <VxAvatar :src="auth.userInfo?.avatar" :name="auth.userInfo?.nickName || '你'" :size="44" />
        <div>
          <strong class="vx-row-title">你是{{ nmsRoleName(room.myRole) }}</strong>
          <div class="vx-caption">存款 {{ room.myMoney ?? 0 }} 元，体力 {{ room.myHp ?? 0 }}</div>
        </div>
      </div>

      <!-- 主操作钮 -->
      <div v-if="room.myTurn && prompt" class="vx-nms-controls vx-card">
        <div v-if="prompt && prompt.kind !== 'PLAY'" class="nms-room__prompt">
          <span>{{ prompt.message }}</span>
          <div class="nms-room__prompt-acts">
            <template v-if="prompt.kind === 'DISCARD'">
              <span class="nms-room__prompt-tip">已选 {{ promptSelected.length }}/{{ prompt.need }} 张（点下方手牌选择）</span>
              <button type="button" class="is-danger" :disabled="promptSelected.length !== prompt.need" @click="replyDiscard">确认弃牌</button>
            </template>
            <template v-else-if="prompt.kind === 'VOTE'">
              <span class="nms-room__prompt-tip">点击上方玩家头像投出你的一票</span>
              <button type="button" @click="replyVote(null)">弃权</button>
            </template>
            <template v-else-if="prompt.kind === 'SKILL_PICK'">
              <button v-for="offer in prompt.offers" :key="offer.code" type="button" class="is-primary"
                      @click="pickSkill(offer.code)">{{ offer.name }}</button>
            </template>
            <template v-else-if="yesNoPrompt">
              <button type="button" class="is-danger" :disabled="!canConfirmYes" @click="replyYes">是</button>
              <button type="button" @click="replyNo">否</button>
            </template>
            <template v-else-if="prompt.kind === 'BOSS_TIE'">
              <button v-for="seatNo in prompt.tied" :key="seatNo" type="button" class="is-primary"
                      @click="replyBossTie(seatNo)">{{ seatName(seatNo) }}</button>
            </template>
            <template v-else-if="prompt.kind === 'BOSS_FINE'">
              <span class="nms-room__prompt-tip">点击上方玩家罚款 ¥{{ prompt.fine }}</span>
              <button type="button" @click="replyNo">不罚</button>
            </template>
            <template v-else-if="prompt.kind === 'ALIGN_PICK'">
              <span class="nms-room__prompt-tip">点下方手牌选 1 张拼点</span>
            </template>
            <template v-else-if="prompt.kind === 'TRADE_ANSWER'">
              <span class="nms-room__prompt-tip">{{ seatName(prompt.fromSeat) }} 想用 ¥{{ prompt.money }} + {{ prompt.tradeCards?.length || 0 }} 张牌交易</span>
              <button type="button" class="is-primary" @click="replyYes">接受</button>
              <button type="button" @click="replyNo">拒绝</button>
            </template>
            <template v-else-if="prompt.kind === 'BORROW_ANSWER'">
              <span class="nms-room__prompt-tip">{{ seatName(prompt.debtorSeat) }} 借 ¥{{ prompt.borrowAmount }}</span>
              <button type="button" class="is-primary" @click="replyYes">借</button>
              <button type="button" @click="replyNo">不借</button>
            </template>
          </div>
        </div>

        <!-- 出牌阶段操作条 -->
        <div v-if="prompt?.kind === 'PLAY'" class="nms-room__acts">
          <!-- 技能待选目标（点上方玩家发动） -->
          <template v-if="armedSkill">
            <span class="nms-room__acts-tip">
              【{{ armedSkill.skill.name }}】{{
                armedSkill.skill.code === 'KONG_JIANG'
                  ? `已选 ${skillCards.length}/2 张，点击目标玩家发动`
                  : '点击目标玩家发动'
              }}
            </span>
            <button type="button" :disabled="interactionLocked" @click="cancelArmedSkill">取消</button>
          </template>
          <!-- 借刀杀人第二步：选被攻击者 -->
          <template v-else-if="borrowVictim">
            <span class="nms-room__acts-tip">
              【借刀杀人】目标：{{ seatName(borrowVictim.toolSeat) }}，请点击被攻击的对象
            </span>
            <button type="button" :disabled="interactionLocked" @click="cancelSelect">取消</button>
          </template>
          <template v-else-if="selectedCard">
            <span class="nms-room__acts-tip">
              {{ selectedCard.name }}：
              {{ playTargetsFor(selectedCard.uid).length ? '点击上方目标玩家使用' : '打出后立即生效' }}
            </span>
            <button type="button" v-if="!playTargetsFor(selectedCard.uid).length" class="is-play" :disabled="interactionLocked" @click="playSelected">
              打出「{{ selectedCard.name }}」
            </button>
            <button type="button" :disabled="interactionLocked" @click="cancelSelect">取消</button>
          </template>
          <template v-else>
            <button type="button" class="is-play" :disabled="interactionLocked" @click="buyDraw">花 ¥1000 摸 1 张</button>
            <button v-if="room.myInDebt" type="button" :disabled="interactionLocked" @click="sellEquip">变卖装备 ¥1000</button>
            <button v-for="skill in activeSkills" :key="skill.code" type="button" class="is-skill"
                    :disabled="interactionLocked" @click="useSkill(skill)">{{ skill.name }}</button>
            <button type="button" :disabled="interactionLocked" @click="openTrade">交易</button>
            <button type="button" class="is-end" :disabled="interactionLocked" @click="endPlay">结束出牌</button>
          </template>
        </div>
      </div>
      <p v-else class="vx-caption">等待其他同事行动（{{ countdownSec }}s）</p>
      <VxSheet :open="tradeVisible" title="发起交易" @close="tradeVisible = false">
        <div class="vx-nms-controls">
          <label>交易对象
            <select v-model="tradeSeat" class="vx-field">
              <option v-for="seat in tradeCandidates" :key="seat" :value="seat">{{ seatName(seat) }}</option>
            </select>
          </label>
          <label>金额<input v-model.number="tradeMoney" class="vx-field" type="number" min="0" step="1" /></label>
          <div class="nms-room__acts">
            <button v-for="card in room.myHand" :key="card.uid" type="button" :aria-pressed="tradeCards.includes(card.uid)"
                    @click="toggleTradeCard(card)">{{ card.name }}</button>
          </div>
          <button type="button" class="vx-btn-solid" :disabled="interactionLocked || tradeSeat == null || !Number.isInteger(tradeMoney) || tradeMoney < 0" @click="sendTrade">发送交易</button>
        </div>
      </VxSheet>

      <!-- 底部扇形手牌 -->
      <div class="vx-nms-hand">
        <button
          v-for="card in room.myHand || []"
          :key="card.uid"
          type="button"
          class="vx-nms-card vx-tap"
          :class="{ 'is-raised': selectedCard?.uid === card.uid || promptSelectedCards.some(c => c.uid === card.uid), 'is-busy': actionBusy }"
          :disabled="interactionLocked || !canSelectHand"
          @click="toggleHand(card)"
        >
          <strong class="vx-row-title">{{ card.name }}</strong>
          <span class="vx-caption">{{ card.type || '卡牌' }}</span>
          <span class="vx-nms-card-ic"><VxIcon :name="nmsCardIcon(card)" :size="18" /></span>
        </button>
      </div>
    </div>

    <!-- ==================== 房间内聊天抽屉 ==================== -->
    <VxSheet :open="chatOpen" title="牌桌聊天" @close="chatOpen = false">
      <div class="vx-tchat-list">
        <div v-for="(m, i) in chatMessages" :key="m.id || i" class="vx-tchat-row">
          <strong class="vx-caption" style="color: var(--ink);">{{ remarks.displayNameOf(m.senderId, m.senderNickName || '站友') }}：</strong>
          <span class="vx-callout">{{ m.content }}</span>
        </div>
        <p v-if="!chatMessages.length" class="vx-caption" style="text-align: center; padding: 14px 0;">还没人说话，先打个招呼</p>
      </div>
      <form class="vx-tchat-form" @submit.prevent="sendTableChat">
        <input v-model.trim="chatDraft" type="text" placeholder="说句话" class="vx-field" />
        <button type="submit" class="vx-btn-solid sm-cta" :disabled="!chatDraft || chatSending">{{ chatSending ? '…' : '发' }}</button>
      </form>
    </VxSheet>

    <!-- ==================== 复盘 / 步数记录抽屉 ==================== -->
    <VxSheet fullscreen :open="replayOpen" title="对局复盘记录" @close="replayOpen = false">
      <div v-if="replayLoading" class="vx-skel" style="height: 120px; border-radius: 18px;"></div>
      <div v-else-if="replayMoves.length" class="vx-replay-list">
        <div v-for="(mv, i) in replayMoves.slice(-40)" :key="i" class="vx-replay-row">
          <span class="vx-caption">#{{ i + 1 }}</span>
          <span class="vx-callout">{{ formatMove(mv) }}</span>
        </div>
      </div>
      <p v-else class="vx-caption" style="text-align: center; padding: 20px 0;">暂无步数记录</p>
    </VxSheet>
    <VxLegacy>
      <OpponentPicker :visible="pickerOpen" :game-name="gameTitle" submit-text="发送邀请"
                      :multiple="gameType !== 'gomoku'" :max-count="inviteQuota"
                      @close="pickerOpen = false" @picked="sendRoomInvites" />
    </VxLegacy>
    <AppConfirm placement="sheet" :state="confirmState" @settle="settle">
      <template #symbol>
        <span class="vx-table-confirm-symbol" aria-hidden="true"><AppIcon :name="room?.status === 'WAITING' ? 'logout' : 'info'" :size="26" /></span>
      </template>
    </AppConfirm>
  </div>
</template>

<script setup>
import { useNmsActions } from '@/screen/features/game/useNmsActions'

import AppConfirm from '@/screen/shared/ui/AppConfirm.vue'
import { useConfirm } from '@/screen/shared/ui/useConfirm'
const { confirmState, confirm: ask, settle } = useConfirm()
import { computed, onBeforeUnmount, onMounted, ref, watch } from 'vue'
import { useRoute, useRouter } from 'vue-router'
import { useRemarkStore } from '@/screen/app/store/remark'
import { useAuthStore } from '@/screen/app/store/auth'
import { useGameStore } from '@/screen/app/store/game'
import TileFace from '@/components/MahjongTiles/TileFace.vue'
import { matchText, rematchText } from '@/screen/pages/game/matchRounds'
import {
  inviteGame, cancelGameRoom, fetchGameMoves, fetchGameRoom, fetchGameRoomMessages, placeGameMove, rematchGame, resignGame, sendGameRoomMessage
} from '@/screen/entities/game/api'
import {
  addMahjongBot, inviteMahjong, cancelMahjongRoom, fetchMahjongMoves, fetchMahjongRoom, fetchMahjongRoomMessages,
  leaveMahjongRoom, readyMahjongRoom, rematchMahjong, sendMahjongActionRest, sendMahjongRoomMessage, startMahjongGame
} from '@/screen/entities/game/mahjong'
import {
  inviteDdz, cancelDdzRoom, fetchDdzHint, fetchDdzMoves, fetchDdzRoom, fetchDdzRoomMessages,
  leaveDdzRoom, rematchDdz, resignDdz, sendDdzActionRest, sendDdzRoomMessage
} from '@/screen/entities/game/ddz'
import {
  addWerewolfBot, inviteWerewolf, cancelWerewolfRoom, fetchWerewolfMoves, fetchWerewolfRoom, fetchWerewolfRoomMessages,
  leaveWerewolfRoom, readyWerewolfRoom, rematchWerewolf, sendWerewolfActionRest, sendWerewolfRoomMessage, startWerewolfGame
} from '@/screen/entities/game/werewolf'
import {
  addNmsBot, inviteNms, cancelNmsRoom, fetchNmsMoves, fetchNmsRoom, fetchNmsRoomMessages,
  leaveNmsRoom, rematchNms, sendNmsActionRest, sendNmsReplyRest, sendNmsRoomMessage, startNmsGame
} from '@/screen/entities/game/nms'
import feedback from '@/utils/feedback'
import VxTopBar from '../components/VxTopBar.vue'
import VxGlass from '../components/VxGlass.vue'
import GameEmblem from '@/screen/features/game/GameEmblem.vue'
import AppIcon from '@/screen/shared/ui/AppIcon.vue'
import VxIcon from '../components/VxIcon.vue'
import VxAvatar from '../components/VxAvatar.vue'
import VxStateView from '../components/VxStateView.vue'
import VxSheet from '../components/VxSheet.vue'
import OpponentPicker from '@/screen/features/game/OpponentPicker.vue'
import VxLegacy from '../components/VxLegacy.vue'
import { useBackLayer, useLeaveGuard } from '../composables/useBackLayer'

const route = useRoute()
const router = useRouter()
const auth = useAuthStore()
const remarks = useRemarkStore()
const game = useGameStore()

const roomId = computed(() => String(route.params.roomId || ''))
const gameType = computed(() => {
  const n = String(route.name || '')
  if (n === 'PortalMahjongRoom') return 'mahjong'
  if (n === 'PortalDdzRoom') return 'ddz'
  if (n === 'PortalWerewolfRoom') return 'werewolf'
  if (n === 'PortalNmsRoom') return 'nms'
  return 'gomoku'
})

const META = {
  mahjong: { title: '红中麻将', icon: 'tile', hall: '/game/mahjong' },
  ddz: { title: '斗地主', icon: 'cards', hall: '/game/ddz' },
  gomoku: { title: '五子棋', icon: 'gomoku', hall: '/game/gomoku' },
  werewolf: { title: '狼人杀', icon: 'wolf', hall: '/game/werewolf' },
  nms: { title: '牛马杀', icon: 'ox', hall: '/game/nms' }
}
const gameTitle = computed(() => META[gameType.value].title)
const gameIcon = computed(() => META[gameType.value].icon)

const loading = ref(true)
const room = ref(null)
function seatNameOf(seat) {
  return seat?.bot ? seat.nickName : remarks.displayNameOf(seat?.userId, seat?.nickName)
}
const roomNumber = computed(() => String(room.value?.roomNo || roomId.value))
const busy = ref(false)
const actionBusy = ref(false)
const chatSending = ref(false)
const rematching = ref(false)
const rematchRequested = ref(false)
const waitingRematch = computed(() => isSettled.value && !room.value?.match?.nextRoomId && (
  rematchRequested.value || room.value?.seats?.some(s => s.seatNo === room.value.mySeat && Number(s.rematch) === 1)
))
const nowTick = ref(Date.now())

// 交互状态
const boardZoomed = ref(false)
const selectedMjIdx = ref(null)
const selectedDdz = ref([])
const selectedWolfSeat = ref(null)
const speechDraft = ref('')
const mySeatNo = computed(() => room.value?.mySeat ?? -1)
const prompt = computed(() => room.value?.prompt)
function seatName(id) {
  return seatNameOf(room.value?.seats?.find(seat => seat.seatNo === id)) || (id + 1) + ' 号'
}
const {
  selectedCard, armedSkill, skillCards, borrowVictim, promptSelected,
  tradeVisible, tradeSeat, tradeMoney, tradeCards, activeSkills,
  canSelectHand, promptSelectedCards, yesNoPrompt, canConfirmYes, targetableSeats,
  tradeCandidates, playTargetsFor, toggleHand, clickTarget, playSelected,
  cancelSelect, cancelArmedSkill, endPlay, buyDraw, sellEquip,
  useSkill, openTrade, toggleTradeCard, sendTrade, replyYes,
  replyNo, replyDiscard, replyVote, pickSkill, replyBossTie
} = useNmsActions(room, prompt, mySeatNo, seatName, dispatch)
watch(() => [room.value?.round, room.value?.myTurn, prompt.value?.kind, prompt.value?.id], (next, prev) => {
  if (next.every((key, idx) => key === prev[idx])) return
  cancelSelect()
  cancelArmedSkill()
  tradeVisible.value = false
  promptSelected.value = []
})

// 聊天 & 复盘
const chatOpen = ref(false)
const chatMessages = ref([])
const chatDraft = ref('')
const replayOpen = ref(false)
const replayLoading = ref(false)
const replayMoves = ref([])
const showReplay = ref(false)

const starPoints = [[3, 3], [11, 3], [7, 7], [3, 11], [11, 11]]
const latestChat = computed(() => chatMessages.value[chatMessages.value.length - 1] || null)
const interactionLocked = computed(() => busy.value || actionBusy.value || rematching.value)

const isSettled = computed(() => ['SETTLED', 'FINISHED', 'OVER'].includes(String(room.value?.status || '')))
const isSpectator = computed(() => (room.value?.mySeat ?? 0) < 0 && room.value?.myColor == null)
const isRoomOwner = computed(() => Boolean(auth.userInfo?.userId && String(room.value?.ownerId) === String(auth.userInfo.userId)))

useLeaveGuard(
  () => Boolean(room.value && !loading.value && !isSettled.value && ['PLAYING', 'BIDDING', 'RUNNING'].includes(String(room.value.status || ''))),
  {
    title: '离开当前牌桌？',
    desc: '对局仍在进行中，离开后可以从游戏大厅重新进入。',
    confirmLabel: '离开牌桌',
    cancelLabel: '继续对局'
  }
)

const countdownSec = computed(() => {
  const dl = room.value?.deadline
  if (!dl) return 15
  return Math.max(0, Math.ceil((dl - nowTick.value) / 1000))
})

const ownSeat = computed(() => room.value?.seats?.find(seat => seat.seatNo === room.value.mySeat))
const otherSeats = computed(() => {
  const seats = room.value?.seats || []
  const my = room.value?.mySeat
  return seats.filter((s) => s.seatNo !== my)
})

const discardPiles = computed(() => {
  const state = room.value
  const base = Math.max(state?.mySeat ?? 0, 0)
  return (state?.seats || []).map(seat => {
    const mine = seat.seatNo === state.mySeat
    const discards = mine ? state.myDiscards ?? seat.discards : seat.discards
    return {
      side: (seat.seatNo - base + 4) % 4,
      name: mine ? '我' : seatNameOf(seat) || (seat.seatNo + 1) + '号',
      tiles: (discards || []).filter(d => !d.claimed).map(d => d.tile)
    }
  })
})

const myReady = computed(() => {
  const me = (room.value?.seats || []).find((s) => s.seatNo === room.value?.mySeat)
  return Boolean(me?.ready)
})

const roomCapacity = computed(() => {
  const state = room.value
  if (gameType.value === 'gomoku') return 2
  if (gameType.value === 'mahjong') return 4
  const count = gameType.value === 'werewolf'
    ? state?.rule?.playerCount ?? state?.playerCount ?? 9
    : state?.playerMode ?? (gameType.value === 'ddz' ? 3 : 4)
  return Math.max(state?.seats?.length || 0, Number(count) || 0)
})

const waitingSeats = computed(() => {
  const state = room.value
  if (gameType.value === 'gomoku') {
    return ['black', 'white'].map(color => ({
      occupied: Boolean(state?.[color + 'PlayerId'] || state?.[color + 'UserId']),
      name: state?.[color + 'NickName'] || (color === 'black' ? '黑方' : '白方'),
      avatar: state?.[color + 'Avatar'] || '',
      statusText: color === 'black' ? '执黑' : '执白'
    }))
  }
  const seats = state?.seats || []
  return Array.from({ length: roomCapacity.value }, (_, index) => {
    const seat = seats.find(s => s.seatNo === index) ?? (seats[index]?.seatNo == null ? seats[index] : null)
    const bot = seat?.isBot || seat?.bot
    if (!seat?.userId && !bot) return { occupied: false, statusText: '等待入座' }
    return {
      occupied: true, name: seatNameOf(seat) || (bot ? '机器人' : '玩家'), avatar: seat.avatar || '',
      statusText: bot ? '机器人' : String(seat.userId) === String(state.ownerId) ? '房主' : seat.ready ? '已准备' : '已入座'
    }
  })
})
const occupiedCount = computed(() => waitingSeats.value.filter(seat => seat.occupied).length)
const inviteQuota = computed(() => roomCapacity.value - occupiedCount.value)
const canStartRoom = computed(() => {
  if (!isRoomOwner.value) return false
  if (gameType.value === 'nms') return occupiedCount.value >= 4
  return ['mahjong', 'werewolf'].includes(gameType.value) && roomCapacity.value > 0 && !inviteQuota.value
})

const pickerOpen = ref(false)
useBackLayer(pickerOpen, () => { pickerOpen.value = false })
watch([roomId, gameType, isRoomOwner, inviteQuota, () => room.value?.status], () => { pickerOpen.value = false })

async function sendRoomInvites(picked) {
  pickerOpen.value = false
  if (busy.value || !isRoomOwner.value || !inviteQuota.value || room.value?.status !== 'WAITING') return
  const target = roomId.value
  const send = { mahjong: inviteMahjong, gomoku: inviteGame, ddz: inviteDdz, nms: inviteNms, werewolf: inviteWerewolf }[gameType.value]
  const users = Array.isArray(picked) ? picked : [picked]
  busy.value = true
  try {
    const results = await Promise.allSettled(users.map(user => send(target, user.userId)))
    const failed = results.filter(item => item.status === 'rejected').length
    if (failed) feedback.error(`已发送 ${users.length - failed} 份邀请，${failed} 份发送失败`)
    else feedback.success('已发送邀请')
  } finally {
    busy.value = false
  }
}

// ---- 五子棋计算 ----
const gomokuMyTurn = computed(() => Boolean(room.value?.myColor && room.value?.currentTurn === room.value?.myColor))
const gomokuOpponent = computed(() => {
  const isBlack = room.value?.myColor === 1
  return {
    name: isBlack ? (room.value?.whiteNickName || '对手') : (room.value?.blackNickName || '对手'),
    avatar: isBlack ? (room.value?.whiteAvatar || '') : (room.value?.blackAvatar || ''),
    color: isBlack ? 2 : 1
  }
})
const gomokuClockText = computed(() => {
  const s = countdownSec.value
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`
})
const gomokuStones = computed(() => {
  const board = room.value?.board
  if (!Array.isArray(board)) return []
  const out = []
  const lx = room.value?.lastX
  const ly = room.value?.lastY
  for (let y = 0; y < board.length; y++) {
    const row = board[y] || []
    for (let x = 0; x < row.length; x++) {
      if (row[x] === 1 || row[x] === 2) {
        out.push({ x, y, c: row[x], last: x === lx && y === ly })
      }
    }
  }
  return out
})

// ---- 麻将动作 ----
function mjTileName(tile) {
  const names = { east: '东风', south: '南风', west: '西风', north: '北风', zhong: '红中', fa: '发财', bai: '白板' }
  return names[tile] || tile[0] + ({ m: '万', p: '筒', s: '条' }[tile[1]] || '')
}
function meldTiles(meld) {
  if (meld.kind === 'CHI') return [0, 1, 2].map(i => (Number(meld.tile[0]) + i) + meld.tile[1])
  return Array(meld.count || (meld.kind === 'PENG' ? 3 : 4)).fill(meld.tile)
}
const mjActions = computed(() => {
  if (gameType.value !== 'mahjong' || !room.value?.myTurn) return []
  const opt = room.value?.myOptions || {}
  const list = []
  if (opt.canHu) list.push({ key: 'hu', label: '胡', primary: true, run: () => dispatchMj({ action: 'HU' }) })
  const discarded = room.value.lastDiscard?.tile
  function choice(key, label, payload) {
    list.push({ key, label, run: () => dispatchMj(payload) })
  }
  if (opt.canMingGang) choice('gang', '杠', { action: 'GANG', tile: discarded, gangKind: 'MING_GANG' })
  for (const [tiles, gangKind, label] of [[opt.anGang, 'AN_GANG', '暗杠'], [opt.buGang, 'BU_GANG', '补杠']]) {
    for (const tile of tiles || []) choice(gangKind + tile, label + mjTileName(tile), { action: 'GANG', tile, gangKind })
  }
  if (opt.canPeng) choice('peng', '碰', { action: 'PENG', tile: discarded })
  for (const tile of opt.chiStarts || []) {
    const start = Number(tile[0])
    choice('chi' + tile, '吃 ' + start + (start + 1) + (start + 2) + mjTileName(tile).slice(-1), { action: 'CHI', tile })
  }
  if (opt.canPass || room.value.phase === 'CLAIM') choice('pass', '过', { action: 'PASS' })
  return list
})

// ---- 斗地主牌面解码 ----
const DDZ_RANKS = ['3', '4', '5', '6', '7', '8', '9', '10', 'J', 'Q', 'K', 'A', '2']
const DDZ_SUITS = ['♠', '♥', '♣', '♦']
function ddzRank(id) {
  const seq = ((Number(id) % 54) + 54) % 54
  if (seq === 52) return '小王'
  if (seq === 53) return '大王'
  return DDZ_RANKS[Math.floor(seq / 4)] || '?'
}
function ddzSuit(id) {
  const seq = ((Number(id) % 54) + 54) % 54
  if (seq >= 52) return ''
  return DDZ_SUITS[seq % 4] || ''
}
function isDdzRed(id) {
  const seq = ((Number(id) % 54) + 54) % 54
  if (seq === 53) return true
  if (seq === 52) return false
  return seq % 4 === 1 || seq % 4 === 3
}
const lastDdzPlayedCards = computed(() => {
  const acts = room.value?.lastActions || []
  for (let i = acts.length - 1; i >= 0; i--) {
    if (!acts[i].pass && acts[i].cards?.length) return acts[i].cards
  }
  return []
})

// ---- 狼人杀视图 ----
const WOLF_ROLE_CN = { WEREWOLF: '狼人', SEER: '预言家', WITCH: '女巫', HUNTER: '猎人', GUARD: '守卫', VILLAGER: '平民' }
const wolfRoleTitle = computed(() => `你是${WOLF_ROLE_CN[room.value?.myRole] || '参与者'}`)
const wolfPromptDesc = computed(() => {
  const p = room.value?.phase
  if (p === 'SEER') return '选一个人，查 TA 是好人还是狼'
  if (p === 'WOLF') return '和同伴商量，选定今晚的目标'
  if (p === 'GUARD') return '选一个人，今晚守住 TA'
  if (p === 'WITCH') return '决定今晚要不要用药'
  if (p === 'VOTE') return '选出你觉得最像狼人的一位'
  if (p === 'SPEECH') return '轮流发言，找出隐藏的狼人'
  return '安静等待这一步结束'
})
const wolfChatText = ref('')
const wolfDay = computed(() => ['SPEECH', 'VOTE', 'DAWN', 'EXILE'].includes(room.value?.phase))
const wolfActions = computed(() => {
  const opt = room.value?.myOptions
  if (!opt?.canAct) return []
  if (Array.isArray(opt.actions)) return opt.actions
  const legacy = { SEER:'SEER_CHECK', GUARD:'GUARD', WOLF:'WOLF_KILL', VOTE:'VOTE', SHOT:'HUNTER_SHOT', SPEECH:'SPEECH_DONE' }
  return [legacy[room.value.phase]].filter(Boolean)
})
const wolfButtons = computed(() => {
  const buttons = []
  const allowed = action => wolfActions.value.includes(action)
  function offer(action, label, skip, skipLabel) {
    if (!allowed(action)) return
    buttons.push({action, label, target:true})
    buttons.push({action:skip, label:skipLabel, soft:true})
  }
  offer('GUARD','守护','GUARD','今晚空守')
  offer('WOLF_KILL','袭击','WOLF_KILL','今晚空刀')
  offer('SEER_CHECK','查验','SEER_SKIP','跳过查验')
  offer('VOTE','投给','VOTE_ABSTAIN','弃票')
  offer('HUNTER_SHOT','开枪带走','HUNTER_SKIP','放弃开枪')
  if (allowed('WITCH_SAVE')) buttons.push({action:'WITCH_SAVE',label:'使用解药'})
  if (allowed('WITCH_POISON')) buttons.push({action:'WITCH_POISON',label:'使用毒药 · ',target:true})
  if (allowed('WITCH_SKIP')) buttons.push({action:'WITCH_SKIP',label:'今晚不用药',soft:true})
  return buttons
})
function wolfTargetAllowed(seat) {
  return seat != null && wolfButtons.value.some(b => b.target) && room.value?.myOptions?.targets?.includes(seat)
}
watch(() => [room.value?.phase, room.value?.myOptions], ([phase], [previous]) => {
  if (phase !== previous || !wolfTargetAllowed(selectedWolfSeat.value)) selectedWolfSeat.value = null
  if (phase !== previous) wolfChatText.value = ''
})


function wolfSeatStyle(idx, total) {
  const n = Math.max(1, total)
  const angle = -Math.PI / 2 + (idx * 2 * Math.PI) / n
  const rx = 40
  const ry = 41
  const left = 50 + rx * Math.cos(angle)
  const top = 50 + ry * Math.sin(angle)
  return { left: `${left}%`, top: `${top}%` }
}

// ---- 牛马杀视图 ----
function nmsRoleName(r) {
  return { BOSS: '老板', LOYAL: '忠臣', WORKER: '牛马', SPY: '商业间谍' }[r] || (r || '打工人')
}
function nmsCardIcon(c) {
  const t = String(c?.type || '').toUpperCase()
  if (t.includes('ATTACK') || t === 'BASIC') return 'flame'
  if (t.includes('DEFENSE')) return 'shield'
  if (t.includes('HEAL')) return 'umbrella'
  if (t.includes('TRICK')) return 'undo-2'
  return 'trophy'
}


// ---- 结算计算 ----
const resultHeadline = computed(() => {
  const over = room.value?.over
  if (gameType.value === 'mahjong') {
    if (over?.winnerSeat === room.value?.mySeat) return '你胡了'
    if (over?.draw) return '流局了'
    return '这局没胡'
  }
  if (gameType.value === 'gomoku') {
    if (room.value?.winnerColor === room.value?.myColor) return '你赢了'
    if (room.value?.winnerColor === 0) return '和棋'
    return '这局惜败'
  }
  if (over?.myWin || over?.winnerSeat === room.value?.mySeat) return '你赢了'
  return '对局结束'
})
const resultSubline = computed(() => room.value?.over?.summary || room.value?.over?.reason || `${gameTitle.value}结算完成`)
const resultMahjongTiles = computed(() => room.value?.over?.winnerHand || room.value?.myHand || [])
const winnerName = computed(() => {
  const s = (room.value?.seats || []).find((x) => x.seatNo === room.value?.over?.winnerSeat)
  return seatNameOf(s) || auth.userInfo?.nickName || '赢家'
})
const winnerAvatar = computed(() => {
  const s = (room.value?.seats || []).find((x) => x.seatNo === room.value?.over?.winnerSeat)
  return s?.avatar || auth.userInfo?.avatar || ''
})
const scoreRows = computed(() => {
  const seats = room.value?.seats || []
  const deltas = room.value?.over?.scoreDeltas || room.value?.over?.scores || []
  return seats.map((s, idx) => {
    const d = Number(deltas[s.seatNo] ?? s.scoreDelta ?? 0)
    return {
      key: s.seatNo ?? idx,
      name: s.seatNo === room.value?.mySeat ? '你' : (seatNameOf(s) || `${(s.seatNo ?? idx) + 1}号`),
      avatar: s.avatar || '',
      note: s.role ? (WOLF_ROLE_CN[s.role] || nmsRoleName(s.role)) : (s.seatNo === room.value?.landlordSeat ? '地主' : ''),
      delta: d,
      deltaText: d > 0 ? `+${d}` : `${d}`
    }
  })
})
const rematchLabel = computed(() => rematchText(room.value?.match))

function backHall() {
  router.replace(META[gameType.value].hall)
}

async function copyRoomNo() {
  const no = roomNumber.value
  try {
    await navigator.clipboard.writeText(no)
    feedback.success(`房号 ${no} 已复制`)
  } catch {
    feedback.info(`房号：${no}`)
  }
}

// ---- 动作发送 ----
async function placeGomoku(x, y) {
  if (!gomokuMyTurn.value || busy.value) return
  if (room.value?.board?.[y]?.[x]) return
  busy.value = true
  try {
    const sent = game.sendMove(roomId.value, x, y)
    if (!sent) await placeGameMove(roomId.value, x, y)
    await loadRoom(true)
  } catch (err) {
    feedback.error(err?.message || '落子失败')
  } finally {
    busy.value = false
  }
}

async function doResign() {
  if (interactionLocked.value) return
  const target = roomId.value
  if (!await ask({title:'确认认输？', message:'当前对局将按认输结算，此操作无法撤销。', danger:true, confirmText:'确认认输'})) return
  if (target !== roomId.value || interactionLocked.value || isSettled.value) return
  actionBusy.value = true
  try {
    if (gameType.value === 'gomoku') await resignGame(roomId.value)
    else if (gameType.value === 'ddz') await resignDdz(roomId.value)
    await loadRoom(true)
  } catch (err) {
    feedback.error(err?.message || '认输失败')
  } finally {
    actionBusy.value = false
  }
}

let actionUnlockTimer = null
function unlockAction() {
  clearTimeout(actionUnlockTimer)
  actionUnlockTimer = null
  actionBusy.value = false
}

function holdActionUntilServerReply(sent) {
  if (!sent) {
    unlockAction()
    return
  }
  clearTimeout(actionUnlockTimer)
  actionUnlockTimer = setTimeout(unlockAction, 900)
}

async function dispatchMj(payload) {
  if (interactionLocked.value) return
  actionBusy.value = true
  let sent = false
  try {
    sent = game.sendMahjongAction(roomId.value, payload)
    if (!sent) room.value = await sendMahjongActionRest(roomId.value, payload)
    selectedMjIdx.value = null
    holdActionUntilServerReply(sent)
  } catch (err) {
    feedback.error(err?.message || '操作失败')
    unlockAction()
  } finally {
    if (!sent) unlockAction()
  }
}

function canDiscard(tile) {
  const state = room.value
  if (!state?.myTurn || state.phase === 'CLAIM' || state.myOptions?.mustDiscard === false) return false
  const legal = state.myOptions?.legalDiscards
  return legal?.length ? legal.includes(tile) : tile !== 'zhong'
}

function tapMjTile(idx, tile) {
  if (!canDiscard(tile) || interactionLocked.value) return
  if (selectedMjIdx.value === idx) {
    dispatchMj({ action: 'DISCARD', tile })
  } else {
    selectedMjIdx.value = idx
  }
}

function toggleDdzCard(c) {
  if (interactionLocked.value) return
  const i = selectedDdz.value.indexOf(c)
  if (i >= 0) selectedDdz.value.splice(i, 1)
  else selectedDdz.value.push(c)
}

async function dispatchDdz(action, payload = {}) {
  if (interactionLocked.value) return
  actionBusy.value = true
  let sent = false
  try {
    sent = game.sendDdzAction(roomId.value, action, payload)
    if (!sent) room.value = await sendDdzActionRest(roomId.value, { action, ...payload })
    selectedDdz.value = []
    holdActionUntilServerReply(sent)
  } catch (err) {
    feedback.error(err?.message || '出牌失败')
    unlockAction()
  } finally {
    if (!sent) unlockAction()
  }
}

const doDdzBid = (score) => dispatchDdz('bid', { bidScore: score })
const doDdzPass = () => dispatchDdz('pass')
const doDdzPlay = () => dispatchDdz('play', { cards: [...selectedDdz.value] })
async function doDdzHint() {
  if (interactionLocked.value) return
  actionBusy.value = true
  try {
    const res = await fetchDdzHint(roomId.value)
    if (res?.mustPass) feedback.info('这轮要不起，点不出吧')
    else if (res?.cards?.length) selectedDdz.value = [...res.cards]
  } catch (err) {
    feedback.error(err?.message || '提示失败')
  } finally {
    actionBusy.value = false
  }
}

function pickWolfTarget(seatNo) {
  if (interactionLocked.value || !wolfTargetAllowed(seatNo)) return
  selectedWolfSeat.value = selectedWolfSeat.value === seatNo ? null : seatNo
}

async function dispatchWolf(payload) {
  if (interactionLocked.value) return
  actionBusy.value = true
  let sent = false
  try {
    sent = game.sendWerewolfAction(roomId.value, payload)
    if (!sent) room.value = await sendWerewolfActionRest(roomId.value, payload)
    selectedWolfSeat.value = null
    holdActionUntilServerReply(sent)
  } catch (err) {
    feedback.error(err?.message || '行动失败')
    unlockAction()
  } finally {
    if (!sent) unlockAction()
  }
}

function submitWolfAction(item) {
  if (!wolfButtons.value.includes(item) || (item.target && !wolfTargetAllowed(selectedWolfSeat.value))) return
  dispatchWolf(item.target ? {action:item.action,target:selectedWolfSeat.value} : {action:item.action})
}
function sendWolfChat() {
  if (!wolfChatText.value || !wolfActions.value.includes('WOLF_CHAT')) return
  dispatchWolf({action:'WOLF_CHAT', text:wolfChatText.value})
  wolfChatText.value = ''
}
function doWolfSpeech() {
  const text = speechDraft.value
  speechDraft.value = ''
  dispatchWolf({ action: 'SPEECH_DONE', text })
}

async function dispatch(payload, reply = false) {
  if (interactionLocked.value) return
  let sent = false
  try {
    actionBusy.value = true
    sent = reply ? game.sendNmsReply(roomId.value, payload) : game.sendNmsAct(roomId.value, payload)
    if (!sent) room.value = await (reply ? sendNmsReplyRest : sendNmsActionRest)(roomId.value, payload)
    holdActionUntilServerReply(sent)
  } catch (err) {
    feedback.error(err?.message || '操作失败')
    unlockAction()
  } finally {
    if (!sent) unlockAction()
  }
}

// ---- 等待室管理 ----
async function doAddBot() {
  if (busy.value) return
  busy.value = true
  try {
    if (gameType.value === 'mahjong') room.value = await addMahjongBot(roomId.value)
    else if (gameType.value === 'werewolf') room.value = await addWerewolfBot(roomId.value)
    else if (gameType.value === 'nms') room.value = await addNmsBot(roomId.value)
  } catch (err) {
    feedback.error(err?.message || '添加机器人失败')
  } finally { busy.value = false }
}

async function doToggleReady() {
  if (busy.value) return
  busy.value = true
  try {
    if (gameType.value === 'mahjong') room.value = await readyMahjongRoom(roomId.value, !myReady.value)
    else if (gameType.value === 'werewolf') room.value = await readyWerewolfRoom(roomId.value, !myReady.value)
  } catch (err) {
    feedback.error(err?.message || '准备失败')
  } finally { busy.value = false }
}

async function doStartGame() {
  if (busy.value) return
  busy.value = true
  try {
    if (gameType.value === 'mahjong') room.value = await startMahjongGame(roomId.value)
    else if (gameType.value === 'werewolf') room.value = await startWerewolfGame(roomId.value)
    else if (gameType.value === 'nms') room.value = await startNmsGame(roomId.value)
  } catch (err) {
    feedback.error(err?.message || '开局失败')
  } finally { busy.value = false }
}

async function doLeaveOrCancel() {
  if (busy.value) return
  const target = roomId.value
  const owner = isRoomOwner.value
  const label = owner ? '解散房间' : '退出房间'
  if (!await ask({
    title: '确定' + label + '？',
    message: owner ? `房号 ${roomNumber.value} · 解散后所有玩家都会离开，原邀请将失效。` : '将释放你的座位并返回大厅。',
    danger: true, confirmText: label, cancelText: owner ? '保留房间' : '留在房间'
  })) return
  if (target !== roomId.value || owner !== isRoomOwner.value || busy.value || isSettled.value) return
  busy.value = true
  try {
    const t = gameType.value
    if (isRoomOwner.value) {
      const fn = { mahjong: cancelMahjongRoom, ddz: cancelDdzRoom, gomoku: cancelGameRoom, werewolf: cancelWerewolfRoom, nms: cancelNmsRoom }[t]
      await fn(roomId.value)
    } else {
      const fn = { mahjong: leaveMahjongRoom, ddz: leaveDdzRoom, werewolf: leaveWerewolfRoom, nms: leaveNmsRoom }[t]
      if (fn) await fn(roomId.value)
    }
    backHall()
  } catch (err) {
    feedback.error(err?.message || '退出失败')
  } finally {
    busy.value = false
  }
}

async function doRematch() {
  if (rematching.value || waitingRematch.value || isSpectator.value) return
  const target = roomId.value
  rematching.value = true
  try {
    const fn = { mahjong: rematchMahjong, ddz: rematchDdz, gomoku: rematchGame, werewolf: rematchWerewolf, nms: rematchNms }[gameType.value]
    const res = await fn(target)
    if (target !== roomId.value) return
    if (res?.newRoomId) router.replace(`/game/${gameType.value}/room/${res.newRoomId}`)
    else {
      rematchRequested.value = true
      await loadRoom(true)
    }
  } catch (err) {
    feedback.error(err?.message || '操作失败')
  } finally { if (target === roomId.value) rematching.value = false }
}

async function sendTableChat() {
  if (!chatDraft.value || chatSending.value) return
  const text = chatDraft.value
  chatDraft.value = ''
  chatSending.value = true
  try {
    const fn = {
      mahjong: sendMahjongRoomMessage, ddz: sendDdzRoomMessage, gomoku: sendGameRoomMessage,
      werewolf: sendWerewolfRoomMessage, nms: sendNmsRoomMessage
    }[gameType.value]
    const msg = await fn(roomId.value, text)
    if (msg) chatMessages.value.push(msg)
  } catch (err) {
    feedback.error(err?.message || '发送失败')
    chatDraft.value = text
  } finally {
    chatSending.value = false
  }
}

async function openReplay() {
  replayOpen.value = true
  replayLoading.value = true
  try {
    const fn = { mahjong: fetchMahjongMoves, ddz: fetchDdzMoves, gomoku: fetchGameMoves, werewolf: fetchWerewolfMoves, nms: fetchNmsMoves }[gameType.value]
    const res = await fn(roomId.value)
    replayMoves.value = Array.isArray(res) ? res : []
  } catch {
    replayMoves.value = []
  } finally { replayLoading.value = false }
}

function formatMove(mv) {
  if (mv.summary || mv.description || mv.message) return mv.summary || mv.description || mv.message
  if (mv.x != null && mv.y != null) return `${mv.color === 1 ? '黑子' : '白子'} 落子 (${mv.x + 1}, ${mv.y + 1})`
  return `${mv.action || '动作'} ${mv.tile || ''}`.trim()
}

async function loadRoom(silent = false) {
  const requestId = ++roomRequestId
  if (!silent) loading.value = true
  try {
    const fn = { mahjong: fetchMahjongRoom, ddz: fetchDdzRoom, gomoku: fetchGameRoom, werewolf: fetchWerewolfRoom, nms: fetchNmsRoom }[gameType.value]
    const nextRoom = await fn(roomId.value)
    if (requestId === roomRequestId) room.value = nextRoom
  } catch {
    if (!silent && requestId === roomRequestId) room.value = null
  } finally {
    if (!silent && requestId === roomRequestId) loading.value = false
  }
}

let chatRequestId = 0
async function loadChat() {
  const requestId = ++chatRequestId
  try {
    const fn = {
      mahjong: fetchMahjongRoomMessages, ddz: fetchDdzRoomMessages, gomoku: fetchGameRoomMessages,
      werewolf: fetchWerewolfRoomMessages, nms: fetchNmsRoomMessages
    }[gameType.value]
    const res = await fn(roomId.value, { pageNum: 1, pageSize: 40 })
    if (requestId === chatRequestId) chatMessages.value = res?.records || []
  } catch { /* ignore */ }
}

let removeFrame = null
let tickTimer = null
let pollTimer = null
let roomRequestId = 0

function resetTransientState() {
  rematching.value = false
  rematchRequested.value = false
  boardZoomed.value = false
  selectedMjIdx.value = null
  selectedDdz.value = []
  selectedWolfSeat.value = null
  speechDraft.value = ''
  cancelSelect()
  cancelArmedSkill()
  promptSelected.value = []
  tradeVisible.value = false
  chatOpen.value = false
  chatDraft.value = ''
  replayOpen.value = false
  replayLoading.value = false
  replayMoves.value = []
  showReplay.value = false
  unlockAction()
  chatSending.value = false
}

onMounted(async () => {
  await loadRoom(false)
  loadChat()
  removeFrame = game.addFrameListener((type, data) => {
    if (!data || String(data.roomId) !== String(roomId.value)) return
    if (['mahjong.state', 'ddz.state', 'werewolf.state', 'nms.state', 'move.made', 'move.rejected', 'game.started', 'game.over', 'room.updated'].includes(type)) {
      unlockAction()
    }
    if (['mahjong.state', 'ddz.state', 'werewolf.state', 'nms.state'].includes(type)) {
      room.value = data
    } else if (['move.made', 'game.started', 'game.over', 'room.updated', 'mahjong.over', 'ddz.over', 'werewolf.over', 'nms.over'].includes(type)) {
      loadRoom(true)
    } else if (type.endsWith('rematch.offered')) {
      loadRoom(true)
    } else if (type.endsWith('rematch.started') && data.newRoomId) {
      router.replace(`/game/${gameType.value}/room/${data.newRoomId}`)
    } else if (type === 'room.message') {
      chatMessages.value.push(data)
    }
  })
  tickTimer = setInterval(() => { nowTick.value = Date.now() }, 500)
  pollTimer = setInterval(() => {
    if (document.visibilityState === 'visible' && (!isSettled.value || waitingRematch.value)) loadRoom(true)
  }, 4000)
})

watch([() => route.name, () => route.params.roomId], ([nextName, nextRoomId], [prevName, prevRoomId]) => {
  if (!prevName && !prevRoomId) return
  if (nextName === prevName && nextRoomId === prevRoomId) return
  resetTransientState()
  room.value = null
  loadRoom(false)
  loadChat()
})

onBeforeUnmount(() => {
  roomRequestId += 1
  chatRequestId += 1
  unlockAction()
  removeFrame?.()
  clearInterval(tickTimer)
  clearInterval(pollTimer)
})
</script>

<style scoped>
.vx-table-root {
  height: 100%;
  width: 100%;
  overflow: hidden;
  display: flex;
  flex-direction: column;
  background: color-mix(in srgb,var(--bg) 58%,transparent);
}

.vx-table-root button:disabled {
  cursor: not-allowed;
  opacity: 0.58;
}

.vx-table-root button.is-busy {
  pointer-events: none;
}

.vx-table-root.is-werewolf-night {
  background: radial-gradient(circle at 50% 24%, #18233a 0%, #0b101b 70%, #070a12 100%);
  color: #edf1f8;
}

.vx-top-icon-btn { width: 44px; height: 44px; color: var(--ink); }

.vx-table-center {
  flex: 1;
  display: flex;
  align-items: center;
  justify-content: center;
  padding: 20px;
}

/* 结算与等待室可滚动 */
.vx-result-scroll, .vx-wait-scroll {
  flex: 1;
  overflow-y: auto;
  padding: calc(var(--vx-safe-top) + 64px) 20px calc(var(--vx-safe-bottom) + 32px);
}

.vx-rematch-art { object-fit: contain; filter: drop-shadow(0 8px 14px #22335c26) }
.vx-result-stage {
  display: flex;
  flex-direction: column;
  align-items: center;
  text-align: center;
}

.vx-result-title {
  margin: 14px 0 6px;
  font-size: 32px;
  line-height: 38px;
  font-weight: 800;
  color: var(--ink);
}

.vx-result-sub { margin: 0 0 20px; color: var(--sub); }

.vx-result-tiles {
  display: flex;
  flex-wrap: wrap;
  justify-content: center;
  gap: 3px;
  padding: 10px;
  border-radius: 20px;
  background: var(--own);
  margin-bottom: 20px;
}

.vx-score-card {
  width: 100%;
  padding: 16px 18px;
  display: flex;
  flex-direction: column;
  gap: 14px;
  text-align: left;
}

.vx-score-row {
  display: flex;
  align-items: center;
  gap: 12px;
}

.vx-sr-copy { flex: 1; min-width: 0; display: flex; flex-direction: column; }

.vx-sr-delta {
  font-size: 20px;
  font-weight: 800;
  font-variant-numeric: tabular-nums;
  color: var(--sub);
}
.vx-sr-delta.is-pos { color: var(--on); }

.vx-rematch-btn { width: 100%; margin-top: 22px; }
.vx-back-hall-link { margin-top: 14px; padding: 10px 16px; font-size: 15px; font-weight: 600; color: var(--on); }

/* 等待室 */
.vx-wait-stage { display: flex; flex-direction: column; gap: 18px; }
.vx-wait-code { container-type: inline-size; box-sizing: border-box; width: 100%; min-width: 0; padding: 22px 18px; text-align: left; cursor: pointer;
  background-size: cover; background-position: center; border: 0; border-radius: 28px; box-shadow: var(--lg-depth); }
.vx-wait-code :is(.vx-caption, .vx-room-no) { color: white; text-shadow: 0 1px 4px #0009; }
.vx-wait-count { display: flex; justify-content: space-between; align-items: center; }
.vx-wait-count span { color: var(--sub); font-size: 14px; }
.vx-wait-actions > button:not(.vx-back-hall-link) { width: 100%; }
.vx-seat-tile .vx-ellipsis { max-width: 100%; }
button.vx-seat-empty { border: 0; color: var(--on); cursor: pointer; }
.vx-room-no { display: block; margin-top: 4px; font-family: var(--vx-mono); font-weight: 700;
  font-size: 18px;
  font-size: clamp(16px, calc(150cqi / var(--digits)), 34px);
  line-height: 1.25; letter-spacing: .02em; overflow-wrap: anywhere; white-space: normal;
  color: var(--on); font-variant-numeric: tabular-nums; }
.vx-seat-grid { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: 12px; }
.vx-seat-tile { min-width: 0; padding: 16px; display: flex; flex-direction: column; align-items: center; gap: 6px; }
.vx-seat-empty { width: 48px; height: 48px; border-radius: 50%; background: var(--fill); color: var(--sub); font-size: 24px; display: flex; align-items: center; justify-content: center; }
.vx-wait-actions { display: flex; flex-direction: column; align-items: center; gap: 10px; margin-top: 6px; }
.vx-wait-pair { display: grid; grid-template-columns: repeat(auto-fit, minmax(120px, 1fr)); gap: 10px; width: 100%; }

/* 1. 五子棋 */
.vx-gomoku-stage {
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding: calc(var(--vx-safe-top) + 64px) 18px calc(var(--vx-safe-bottom) + 16px);
}

.vx-gm-player { display: flex; align-items: center; gap: 12px; }
.vx-gm-pcopy { flex: 1; min-width: 0; }
.vx-gm-pname { display: flex; align-items: center; gap: 8px; }
.vx-stone-badge { width: 16px; height: 16px; border-radius: 50%; display: inline-block; }
.vx-stone-badge.is-black { background: radial-gradient(circle at 35% 30%, #555, #181c22); }
.vx-stone-badge.is-white { background: radial-gradient(circle at 35% 30%, #fff, #d6dbe6); box-shadow: 0 1px 3px rgba(0, 0, 0, 0.16); }

.vx-clock-pill {
  padding: 8px 16px;
  border-radius: 18px;
  background: var(--card);
  color: var(--ink);
  font-size: 16px;
  font-weight: 700;
  font-variant-numeric: tabular-nums;
}
.vx-clock-pill.is-mine { background: var(--own); color: var(--on); }

.vx-board-frame {
  width: 100%;
  aspect-ratio: 1;
  border-radius: 26px;
  background: var(--own);
  padding: 6px;
  box-shadow: var(--vx-shadow-card);
  overflow: auto;
}
.vx-board-frame.is-zoomed .vx-board-svg { width: 145%; height: 145%; }
.vx-board-svg { width: 100%; height: 100%; display: block; }

.vx-chat-toast {
  align-self: flex-start;
  padding: 8px 14px;
  border-radius: 16px;
  background: var(--card);
  box-shadow: var(--vx-shadow-card);
}

.vx-gm-dock { display: grid; grid-template-columns: repeat(3, 1fr); gap: 10px; }
.vx-gm-pill { height: 48px; display: inline-flex; align-items: center; justify-content: center; gap: 6px; color: var(--ink); font-size: 14px; font-weight: 600; }

/* 2 & 3. 麻将 / 斗地主牌桌 */
.vx-felt-stage {
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding: calc(var(--vx-safe-top) + 12px) 14px calc(var(--vx-safe-bottom) + 16px);
  background: radial-gradient(circle at 50% 44%, var(--bg) 0%, var(--own) 100%);
}

.vx-felt-top { display: flex; align-items: center; justify-content: space-between; gap: 8px; }
.vx-felt-pill { padding: 8px 16px; border-radius: 20px; background: var(--card); font-size: 13px; font-weight: 600; color: var(--ink); box-shadow: var(--vx-shadow-card); }

.vx-mj-seats { display: grid; grid-template-columns: repeat(3, 1fr); gap: 8px; }
.vx-mj-seat { padding: 8px 10px; border-radius: 18px; background: var(--card); display: flex; align-items: center; gap: 8px; }
.vx-mj-seat.is-turn { box-shadow: 0 0 0 2px var(--brand); }
.vx-mj-sc { min-width: 0; display: flex; flex-direction: column; }

.vx-table-mid { display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 12px; min-height: 112px; }
.vx-turn-ring {
  width: 82px;
  height: 82px;
  border-radius: 50%;
  background: var(--card);
  box-shadow: 0 0 0 4px var(--brand), var(--vx-shadow-card);
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
}
.vx-turn-ring strong { font-size: 26px; line-height: 28px; font-weight: 800; color: var(--ink); font-variant-numeric: tabular-nums; }
.vx-turn-ring span { font-size: 11px; color: var(--sub); }

.vx-last-discard { display: flex; align-items: center; gap: 8px; }

.vx-melds { display: flex; flex-wrap: wrap; gap: 8px; justify-content: center; }
.vx-melds span { display: flex; gap: 1px; }
.vx-melds :deep(svg) { width: 18px; height: 26px; background: #fff; border-radius: 3px; }
.vx-action-bar { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: 10px; }
.vx-act-circle.is-wide { width: auto; border-radius: 26px; padding-inline: 12px; font-size: 15px; }
.vx-act-circle {
  width: 52px;
  height: 52px;
  border-radius: 50%;
  background: var(--card);
  color: var(--ink);
  font-size: 18px;
  font-weight: 800;
  box-shadow: var(--vx-shadow-card);
}
.vx-act-circle.is-primary { background: var(--brand); color: var(--onbrand); }

.vx-mj-hand {
  display: flex;
  gap: 3px;
  overflow-x: auto;
  padding: 16px 2px 4px;
  scrollbar-width: none;
}
.vx-mj-hand::-webkit-scrollbar { display: none; }

.vx-mj-tile {
  flex: none;
  width: 38px;
  height: 54px;
  border-radius: 9px;
  background: #fff;
  box-shadow: 0 4px 0 var(--brand), 0 6px 12px rgba(10, 20, 40, 0.14);
  display: flex;
  align-items: center;
  justify-content: center;
  transition: transform 0.16s ease;
}
.vx-mj-tile.is-mini { width: 28px; height: 38px; border-radius: 6px; box-shadow: 0 2px 0 var(--brand); }
.vx-mj-tile.is-raised { transform: translateY(-14px); }

/* 斗地主 */
.vx-ddz-bottom { display: flex; justify-content: center; gap: 6px; }
.vx-mini-card { padding: 4px 8px; border-radius: 8px; background: #fff; color: #161c24; font-size: 13px; font-weight: 700; }
.vx-mini-card.is-red { color: #d63638; }

.vx-ddz-opponents { display: flex; justify-content: space-between; gap: 10px; }
.vx-ddz-opp { padding: 8px 12px; border-radius: 20px; background: var(--card); display: flex; align-items: center; gap: 8px; }
.vx-ddz-opp.is-turn { box-shadow: 0 0 0 2px var(--brand); }
.vx-ddz-ocopy { display: flex; flex-direction: column; }

.vx-ddz-played { display: flex; justify-content: center; max-width: 100%; }
.vx-ddz-played .vx-pcard.is-mid:first-child { margin-left: 0; }
.vx-felt-me { display: flex; align-items: center; gap: 10px; color: #fff; font-size: 14px; padding: 4px 8px; }
.vx-felt-me > div { min-width: 0; }
.vx-felt-me strong { display: block; white-space: nowrap; text-overflow: ellipsis; overflow: hidden; }
.vx-felt-me small { display: block; margin-top: 3px; color: #deefff; }
.vx-felt-me > span { margin-left: auto; white-space: nowrap; }
@media (max-height: 680px) {
  .vx-felt-me { padding: 0; font-size: 12px; }
  .vx-felt-me small { display: inline; }
}
.vx-ddz-btns { display: flex; justify-content: center; gap: 10px; }
.sm-cta { height: 40px; padding: 0 18px; border-radius: 20px; font-size: 14px; }

.vx-ddz-hand { display: flex; overflow-x: auto; padding: 18px 8px 4px; scrollbar-width: none; }
.vx-ddz-hand::-webkit-scrollbar { display: none; }

.vx-pcard {
  flex: none;
  width: 48px;
  height: 72px;
  margin-left: -16px;
  padding: 5px 6px;
  border-radius: 12px;
  background: #fff;
  color: #161c24;
  box-shadow: -2px 4px 12px rgba(10, 20, 40, 0.14);
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  transition: transform 0.16s ease;
}
.vx-pcard:first-child { margin-left: 0; }
.vx-pcard.is-red { color: #d63638; }
.vx-pcard.is-raised { transform: translateY(-16px); }
.vx-pcard.is-mid { width: 42px; height: 60px; margin-left: -14px; }
.vx-pc-r { font-size: 15px; font-weight: 800; line-height: 16px; }
.vx-pc-s { font-size: 14px; line-height: 16px; }

/* 4. 狼人杀深夜 */
.vx-wolf-stage {
  flex: 1;
  display: flex;
  flex-direction: column;
  justify-content: space-between;
  padding: calc(var(--vx-safe-top) + 64px) 18px calc(var(--vx-safe-bottom) + 18px);
}

.vx-wolf-arena {
  position: relative;
  flex: 1;
  min-height: 310px;
  max-height: 410px;
}

.vx-wolf-center {
  position: absolute;
  inset: 0;
  display: flex;
  flex-direction: column;
  align-items: center;
  justify-content: center;
  pointer-events: none;
  text-align: center;
}

.vx-wolf-phase { font-size: 24px; line-height: 32px; font-weight: 800; color: #fff; margin: 4px 0; }
.vx-wolf-cd { font-size: 14px; font-weight: 600; color: var(--brand); }

.vx-wolf-seat {
  position: absolute;
  transform: translate(-50%, -50%);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 4px;
}
.vx-wolf-seat.is-dead { opacity: 0.36; }
.vx-ws-num {
  position: absolute;
  top: -4px;
  left: -4px;
  z-index: 2;
  width: 22px;
  height: 22px;
  border-radius: 50%;
  background: rgba(20, 26, 38, 0.9);
  color: #fff;
  font-size: 11px;
  font-weight: 700;
  display: flex;
  align-items: center;
  justify-content: center;
}
.vx-ws-num.is-picked { background: var(--brand); }
.vx-ws-name { font-size: 12px; color: rgba(255, 255, 255, 0.88); max-width: 60px; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }

.vx-wolf-panel {
  padding: 18px;
  border-radius: 26px;
  background: rgba(24, 31, 46, 0.92);
  display: flex;
  flex-direction: column;
  gap: 14px;
}
.vx-wp-head { display: flex; align-items: center; gap: 12px; }
.vx-wp-speech, .vx-wp-acts { display: flex; flex-direction: column; gap: 10px; }
.vx-wp-foot { display: flex; justify-content: space-between; }

/* 5. 牛马杀 */
.vx-nms-stage {
  flex: 1;
  overflow-y: auto;
  padding: calc(var(--vx-safe-top) + 64px) 18px calc(var(--vx-safe-bottom) + 18px);
  display: flex;
  flex-direction: column;
  gap: 16px;
}

.vx-nms-event {
  padding: 18px 20px;
  border-radius: 26px;
  background: linear-gradient(135deg, var(--own), var(--btn));
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 10px;
}

.vx-nms-grid { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: 10px; }
.vx-nms-player {
  padding: 14px 8px;
  border-radius: 22px;
  background: var(--card);
  display: flex;
  flex-direction: column;
  align-items: center;
  gap: 5px;
  box-shadow: var(--vx-shadow-card);
}
.vx-nms-player.is-picked { background: var(--own); }
.vx-nms-player.is-dead { opacity: 0.4; }
.vx-hp-dots { display: flex; gap: 4px; margin-top: 2px; }
.vx-hp-dot { width: 10px; height: 5px; border-radius: 3px; background: var(--fill); }
.vx-hp-dot.is-on { background: var(--brand); }

.vx-nms-me { display: flex; align-items: center; gap: 12px; }
.vx-nms-controls { display:grid;gap:12px;padding:14px;min-width:0 }
.vx-nms-controls :is(.nms-room__acts,.nms-room__prompt-acts) {display:flex;flex-wrap:wrap;gap:8px}
.vx-nms-controls .nms-room__prompt-acts {margin-top:10px}
.vx-nms-controls button {flex:1 1 auto;min-height:44px;border-radius:22px;padding:10px;background:var(--lg-surface);color:var(--ink);box-shadow:var(--lg-depth)}
.vx-nms-controls button:is(.is-primary,.is-danger,.is-play,[aria-pressed=true],.vx-btn-solid) {background:var(--lg-action);color:white}
.vx-nms-controls button:disabled {opacity:.55}
.vx-nms-controls :is(.nms-room__acts-tip,.nms-room__prompt-tip) {width:100%;overflow-wrap:anywhere}
.vx-nms-controls label {display:grid;gap:6px}

.vx-nms-hand { display: flex; gap: 8px; overflow-x: auto; padding: 12px 2px 4px; scrollbar-width: none; }
.vx-nms-hand::-webkit-scrollbar { display: none; }
.vx-nms-card {
  flex: none;
  width: 92px;
  height: 128px;
  padding: 12px 10px;
  border-radius: 20px;
  background: var(--card);
  box-shadow: var(--vx-shadow-card);
  display: flex;
  flex-direction: column;
  align-items: flex-start;
  text-align: left;
  transition: transform 0.16s ease;
}
.vx-nms-card.is-raised { transform: translateY(-12px); background: var(--own); }
.vx-nms-card-ic { margin-top: auto; width: 34px; height: 34px; border-radius: 12px; background: var(--own); color: var(--on); display: flex; align-items: center; justify-content: center; }

/* 聊天与复盘抽屉 */
.vx-tchat-list, .vx-replay-list { max-height: 46vh; overflow-y: auto; display: flex; flex-direction: column; gap: 10px; margin-bottom: 12px; }
.vx-tchat-form { display: flex; gap: 8px; align-items: center; }
.vx-tchat-form .vx-field { flex: 1; min-width: 0; }
.vx-replay-row { display: flex; gap: 10px; padding: 8px 12px; border-radius: 14px; background: var(--card); }
.vx-ellipsis { max-width: 100%; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }

@media (orientation: landscape) and (max-height: 600px) {
  .vx-result-scroll, .vx-wait-scroll { padding-top: calc(var(--vx-safe-top) + 58px); padding-bottom: calc(var(--vx-safe-bottom) + 18px); }
  .vx-felt-stage { padding: calc(var(--vx-safe-top) + 8px) 16px calc(var(--vx-safe-bottom) + 8px); }
  .vx-felt-pill { padding: 6px 14px; }
  .vx-mj-seats { gap: 10px; }
  .vx-mj-seat { padding: 6px 10px; }
  .vx-table-mid { min-height: 82px; gap: 8px; }
  .vx-turn-ring { width: 72px; height: 72px; }
  .vx-mj-hand { padding-top: 8px; }
  .vx-mj-tile { width: 34px; height: 48px; }
  .vx-ddz-hand { padding-top: 8px; }
  .vx-pcard { width: 42px; height: 62px; }
  .vx-pcard.is-mid { width: 38px; height: 54px; }
}

@media (max-width: 360px) {
  .vx-gomoku-stage, .vx-wolf-stage, .vx-nms-stage { padding-left: 12px; padding-right: 12px; }
  .vx-gm-dock { gap: 6px; }
  .vx-gm-pill { font-size: 13px; }
  .vx-nms-grid { gap: 7px; }
  .vx-nms-player { padding-inline: 5px; }
  .vx-nms-card { width: 84px; }
}

/* 夜场牌桌把主题色留给桌面反光和操作按钮，白色牌面保持原色。 */
.vx-felt-stage, .vx-wolf-stage {
  --ink: #f8fbff;
  --sub: #e0edff;
  --on: #edf6ff;
  --card: #172a53b0;
  --btn: #345993;
  --btnT: #eef9ff;
  --lg-surface: linear-gradient(145deg,#ccedff35,#3051ae21), #0a20415c;
  min-height: 0;
  overflow-y: auto;
  isolation: isolate;
  position: relative;
  color: var(--ink);
  background: #0c1b3d;
}
.vx-felt-stage::before,.vx-wolf-stage::before {
  content: "";
  position: absolute;
  inset: 0;
  z-index: -1;
  pointer-events: none;
  background: linear-gradient(180deg,#071a4573,#133f6e27 50%,#10102c8f), url("/images/liquid/C2.jpg") center/cover;
  opacity: var(--lg-texture);
  filter: var(--lg-filter);
}
.vx-felt-stage { gap: 10px; }
.vx-felt-stage > *, .vx-wolf-stage > .vx-wolf-panel { flex-shrink: 0; }
.vx-felt-stage :is(.vx-mj-seat,.vx-ddz-opp,.vx-felt-pill,.vx-turn-ring),
.vx-wolf-stage .vx-wolf-panel {
  background: var(--lg-surface);
  box-shadow: inset 0 0 0 1px #def6ff70, inset 0 2px 4px #fff3, 0 8px 24px #00132e35;
  backdrop-filter: var(--lg-blur);
}
.vx-felt-stage :is(.vx-mj-seat,.vx-ddz-opp) { min-width: 0; padding: 8px; gap: 5px; }
.vx-felt-stage :is(.vx-mj-seat,.vx-ddz-opp).is-turn { outline: 2px solid #93e9ff; }
.vx-ddz-ocopy { min-width: 0; }
.vx-felt-stage .vx-caption { overflow-wrap: anywhere; }
.vx-felt-stage .vx-table-mid {
  margin-inline: auto;
  width: min(100%, 410px);
  border-radius: 48px;
  position: relative;
  background: radial-gradient(ellipse, #286b9861, #16315835);
  box-shadow: inset 0 0 0 1px #cff5ff38;
  min-height: clamp(120px,23dvh,210px);
}
.is-mahjong .vx-table-mid {
  background: radial-gradient(ellipse at 40% 30%, #7ac2bc91,#0c5f68bf);
  box-shadow: inset 0 0 0 2px #d3f7ff85,inset 0 6px 30px #80eed044,0 10px 22px #06193755;
  min-height: clamp(232px,36dvh,340px);
}
.vx-turn-ring { color: white; }
.vx-river {
  position: absolute;
  width: 116px;
  max-height: 62px;
  overflow-y: auto;
  display: grid;
  grid-template-columns: repeat(6, 18px);
  gap: 1px;
}
.vx-river.side-0 { bottom: 8px; }
.vx-river.side-1 { right: -18px; transform: rotate(-90deg); }
.vx-river.side-2 { top: 10px; transform: rotate(180deg); }
.vx-river.side-3 { left: -18px; transform: rotate(90deg); }
.vx-river-tile { display: grid; place-items: center; height: 23px; border-radius: 3px; background: white; overflow: hidden; }
.vx-river-tile :deep(svg) { width: 100%; height: 22px; }
.vx-last-discard { position: absolute; top: calc(50% + 44px); }
.vx-mj-hand {
  gap: 1px;
  justify-content: safe center;
  padding: 17px 3px 7px;
  border-radius: 18px;
  box-shadow: inset 0 0 0 1px #d3f7ff70;
  background: #14326177;
}
.vx-mj-hand .vx-mj-tile {
  width: clamp(22px, calc((100% - 13px) / 14),38px);
  height: clamp(44px,11vw,56px);
  border-radius: 5px;
}
.vx-mj-hand .vx-mj-tile :deep(svg) { width: 100%; }
.is-gomoku .vx-gm-player {
  border-radius: 22px;
  background: var(--lg-surface);
  box-shadow: var(--lg-depth);
  padding: 8px 12px;
}
.vx-nms-stage :is(.vx-nms-player, .vx-nms-event) {
  box-shadow: var(--lg-depth);
  background: var(--lg-surface);
  backdrop-filter: var(--lg-blur);
}
.vx-nms-stage .vx-nms-player.is-picked { outline: 2px solid var(--on); }
.vx-ddz-btns > button { min-height: 46px; flex: 1; padding-inline: 6px; }
.vx-ddz-hand { justify-content: safe center; padding-inline: 0; }
.vx-felt-stage .vx-felt-me {
  background: var(--lg-surface);
  border-radius: 20px;
  box-shadow: inset 0 0 0 1px #cff5ff90, inset 0 1px 4px #fff4;
  padding: 8px 12px;
}
.is-ddz .vx-table-mid { background: #10245423; border-radius: 90px; min-height: clamp(132px, 25dvh, 250px); }
.is-ddz .vx-pcard.is-mid { width: 50px; height: 70px; }
.is-ddz .vx-ddz-played .vx-pcard.is-mid + .vx-pcard {
  margin-left: min(-6px, calc((min(100vw - 56px, 380px) - 50px) / max(1, var(--count) - 1) - 50px));
}
@media (min-width: 360px) and (min-height: 680px) {
  .vx-ddz-hand.is-fanned { padding: 26px 5px 16px; }
  .vx-ddz-hand.is-fanned .vx-pcard {
    rotate: calc(var(--offset) * 2deg);
    translate: 0 calc(var(--offset) * var(--offset) * .32px);
  }
  .vx-ddz-hand.is-fanned .vx-pcard.is-raised { rotate: 0deg; translate: 0; }
}
.vx-ddz-hand .vx-pcard + .vx-pcard {
  margin-left: clamp(-25px, calc((100vw - 80px) / max(1, var(--hand-count) - 1) - 48px), -10px);
}
.vx-wolf-stage { gap: 24px; }
.vx-wolf-stage .vx-wolf-panel { --ink: #fff; --sub: #deefff; }
.vx-wolf-stage .vx-wolf-arena { margin: auto 0; }
.vx-wolf-stage .vx-wolf-arena::before {
  content: ""; position: absolute; inset: 9% 10%; border-radius: 50%;
  border: 1px solid #d8f5ff63; background: radial-gradient(circle, #3466ac27, #daefff0e);
}
.vx-wolf-phase { font-size: clamp(16px,5vw,21px); }
.vx-wolf-cd { color: #bce7ff; }
.vx-wolf-panel .vx-caption { color: var(--sub); }
html[data-veqnix-solid-glass] :is(.vx-wolf-stage,.vx-felt-stage) { --lg-surface: #162d54; }
@media(max-width: 380px) {
  .vx-mj-seat,.vx-ddz-opp { flex-direction: column; text-align: center; }
  .vx-felt-stage .vx-felt-pill { font-size: 12px; padding: 7px 10px; }
}
@media(max-height: 660px) {
  .vx-felt-stage { gap: 6px; }
  .vx-felt-stage .vx-table-mid { min-height: 90px; }
  .is-mahjong .vx-table-mid { min-height: 232px; }
  .vx-river { max-height: 36px; }
  .vx-last-discard { top: calc(50% + 35px); }
}

.vx-wolf-stage .vx-wolf-private {max-height:110px;overflow:auto;overflow-wrap:anywhere}
.vx-wolf-stage .vx-wp-acts {display:grid;gap:10px}
.vx-wolf-stage .vx-wp-acts button {width:100%}
.vx-wolf-stage.is-day {background:none;--ink:var(--screen-text-strong);--sub:var(--screen-text-secondary);--lg-sheet:var(--card)}
.vx-wolf-stage.is-day::before {display:none}
.vx-wolf-stage.is-day .vx-wolf-arena {display:grid;grid-template-columns:repeat(4,minmax(0,1fr));gap:14px 6px;height:auto;min-height:0;aspect-ratio:auto;width:100%}
.vx-wolf-stage.is-day .vx-wolf-arena::before {display:none}
.vx-wolf-stage.is-day .vx-wolf-center {grid-column:1/-1;position:static;transform:none;display:flex;justify-content:center;align-items:center;width:auto}
.vx-wolf-stage.is-day .vx-wolf-seat {position:relative;inset:auto!important;transform:none;width:100%;background:var(--lg-surface);box-shadow:var(--lg-depth);border-radius:20px;padding:10px 4px}
.vx-wolf-stage.is-day :is(.vx-wolf-phase,.vx-ws-name) {color:var(--ink)}
.vx-wolf-stage.is-day .vx-wolf-panel {--ink:var(--screen-text-strong);--sub:var(--screen-text-secondary);color:var(--ink);box-shadow:var(--lg-depth)}
</style>
