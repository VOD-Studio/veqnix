# GAME_ARCHITECTURE.md —— 《牛马杀》系统架构设计（2026-09-16）

## 1. 总体架构（复用 game 模块骨架）

```
Vue3 门户 /game/nms 三页
   ↕ authApi(REST) + /ws/game（子协议 lxq-game，上行 nms_action）
Spring Boot monomer（9299）
   ├─ NmsController            REST 备用通道 /api/game/nms/**
   ├─ GameWebSocketHandler     nms_action 帧主通道（新增分发分支）
   ├─ NmsRealtimeService       REST/WS/超时定时器/机器人 四入口统一编排（事务提交后推送）
   ├─ NmsRoomService           房间/入座/邀请/动作校验/结算/战绩（条带锁 + 条件 UPDATE）
   ├─ NmsEngine                纯内存回合引擎（六阶段状态机 + 工作队列询问链）
   ├─ NmsCardRegistry          108 张卡牌静态注册表（启动校验数量）
   ├─ NmsSkillRegistry         常驻技能注册表（老板4/员工6）
   ├─ NmsBotService            机器人决策（简单/普通/困难）
   └─ NmsPushService           按人脱敏快照推送（nms.state）
MyBatis-Plus → MySQL monomer-lxq-cloud（game 组事务 gameTransactionManager）
```

分层原则（服务端权威）：
- **Controller/WS 只做协议转换**，全部规则在 NmsEngine；前端零规则（只渲染快照与按钮可用性）。
- 客户端仅发送 `GameAction`（动作+参数+requestId），服务器校验（轮次/阶段/存活/持牌/距离/次数）
  后执行，生成事件日志并广播脱敏快照。

## 2. 状态管理：内存权威 + 快照持久化（与斗地主重放式的差异说明）

斗地主局面可从 DEAL/PLAY/PASS 日志确定性重放；《牛马杀》含隐藏身份、装备区、判定区、
询问链、经济流水，重放推导复杂度过高。故采用：

- **NmsGameState**（纯内存 POJO，条带锁内独占变更）：玩家数组、牌堆/弃牌堆、回合指针、
  阶段、工作队列、活跃询问、日志缓冲、胜负结果。
- 每条动作路径（用户动作/超时/机器人触发的原子处理段）结束时：
  1. 条件 UPDATE `game_nms_room`（status/current_seat/version 乐观锁 + deadline + state_json 快照）；
  2. 追加 `game_nms_move` 审计行（敏感字段只在 SETTLE 行落全量，进行中脱敏）；
  3. 事务提交后（NmsRealtimeService.dispatch）按人构建脱敏 `nms.state` 快照推送。
- **重启恢复**：ApplicationRunner 扫描 PLAYING 房间 → 反序列化 state_json → 重挂超时定时器
  （已过期立即补执行）。**断线重连**：REST 详情接口读同一快照构建个人视角。

## 3. 回合状态机

### 3.1 全局状态机

```
WAITING → DEALING → PLAYING ⇄ ROUND_SETTLEMENT（生活成本/公司事件/绩效）
   → CHECK_WIN → NEXT_ROUND → PLAYING … → GAME_OVER（SETTLED）
旁路：CANCELED（房主解散/未开局退出）/ ABORTED（开局后成员退出流局）/ EXPIRED（24h 未开局）
```

### 3.2 个人回合六阶段（PREPARE→JUDGE→DRAW→PLAY→DISCARD→END）

由 NmsEngine 内部推进，客户端只读 `phase` 字段：

| 阶段 | 服务端行为 |
| --- | --- |
| PREPARE | 触发常驻技能（如卷王/老油条）；跳过标记（带薪拉屎）在此结算 |
| JUDGE | 判定区从顶到底翻判定牌：调休（非红桃跳过出牌）/驳回审批（非梅花跳过摸牌）/背锅（黑桃2~9扣3血并下移）；判定牌随即入弃牌堆 |
| DRAW | 摸 2 张（竞业协议封锁跳过）；牌堆空则洗弃牌堆重组 |
| PLAY | 玩家主动出牌/发动技能/变卖装备/借款/消费摸牌（1000 元限 1 次）；【上强度】每回合限 1 张（空降高管除外）；主动「结束出牌」 |
| DISCARD | 手牌 > 手牌上限（=当前体力；老板恒 6）时进入弃牌询问，30 秒超时自动从末尾弃 |
| END | 结算结束类技能；回合指针移到下一位存活玩家；整圈结束触发 ROUND_SETTLEMENT |

### 3.3 ROUND_SETTLEMENT（每整圈）

1. **公司事件**：随机抽 1 张公司事件卡，立即生效（事件注册表见 GAME_RULE_ENGINE.md）。
2. **生活成本**：所有存活员工 -500 元（300 入老板公账、200 回银行）；扣后 <0 进入负债缓冲。
3. **负债结算**：出牌阶段结束前未补至 ≥0（变卖装备 1000 元/张或向他人借款）→ 破产离职（死亡）。
4. **绩效暗投**（第 3、6 轮）：全员背投 1 票（30 秒，超时弃权）→ 最高票 +1500、最低票 -1500 入
   老板公账；平票老板指定（老板被投且公账 ≥3000 可追加罚 1 人 1000）。
5. 常驻卡发放：开局 2 选 1；第 4 轮结束高级卡 2 选 1。

## 4. 交互询问链：工作队列 + 单活跃询问

```
NmsGameState
  ├─ workQueue : Deque<NmsTask>     待执行任务（自带上下午文，JSON 可序列化随快照持久化）
  └─ activeAsk : NmsAsk?            当前活跃询问（who/kind/options/deadline/上下文）
```

- 任务类型（@JsonTypeInfo 多态，随 state_json 持久化）：
  `ResolveAttack`（含防具/武器联动）、`AskDodge`（无所d谓询问）、`ApplyDamage`、
  `AskRescue`（濒死按行动顺位逐个询问）、`Die`（翻身份/奖惩/胜负检查）、
  `AskDiscard`、`AskVote`（绩效暗投）、`AskCounter`（已读不回抵消询问）、
  `AskExchange`（会议对齐拼点）、`AskTrade`（玩家交易）、`AskBorrow`（负债借款）、
  `ContinueTurn`（回到当前回合继续）等。
- 处理循环 `drain()`：在条带锁内弹出任务执行；需要玩家应答时挂出 activeAsk 并返回
  （**非阻塞**）；应答到达或超时 → 以 `NmsAskReply` 任务入队继续 drain。
- 30 秒倒计时：deadline 落 `game_nms_room.deadline` + 内存定时器（DdzRealtimeService 同款）；
  超时=默认应答（不响应/不救/自动弃牌/弃权票），**任何玩家都不会锁死游戏**。
- 机器人：活跃询问目标是机器人 → 立即（延迟 300~1200ms 拟人）由 NmsBotService 决策，
  走与真人完全相同的 `NmsRoomService.act()` 入口。

## 5. 卡牌多态体系

```
NmsCardDef（record，注册表静态定义）: code, name, type(BASIC/INSTANT/DELAY/EQUIPMENT),
                                     subType, count, description, effectCode
NmsCard（实例）: cardId(雪花), code, suit(♠♥♣♦), rank(1~13)
效果执行：NmsEffectExecutor 按 effectCode 分派（注册表 map，禁止巨型 switch 散落）：
  ATTACK(上强度) DODGE(无所d谓) HEAL(摸鱼) RESCUE(请假)
  DUEL(出来单挑) OVERTIME(今晚加班) UNDERWORKED(工作不饱和) DRAW2(画大饼)
  STEAL(抢功) TRASH(甩锅) BORROW_BLADE(借刀杀人) COUNTER(已读不回)
  PAID_BREAK(带薪拉屎) MEET_ALIGN(会议对齐) + 3 张延时 + 8 武器/3 防具/2 坐骑装备
```

## 6. 常驻技能系统（NmsSkillRegistry）

`NmsSkill {code, name, owner(NmsRole/ANY), stage(NORMAL/ADVANCED), trigger, condition, effect}`；
触发点（引擎钩子）：PREPARE / END / ON_DAMAGED / ON_ATTACK / ON_OTHER_DIE / ON_TURN_START。
老板：股权激励/铁腕管理/空降高管/优化名单；员工：老油条/卷王/甩锅高手/摸鱼圣手/关系户/双面间谍。
每人持有 1 张普通（开局 2 选 1）+ 第 4 轮结束追加 1 张高级（2 选 1）；使用次数/消耗在技能对象内记账。

## 7. 防作弊与脱敏

- **快照按接收者构建**（NmsStateVO.forViewer）：本人手牌/身份明文；他人身份=MASKED（老板除外，
  老板全程明牌）、他人手牌仅 handCount；牌堆/弃牌堆只出数量；询问只发给被询问者本人，
  其他人只见「X 正在思考」。
- 出局时翻开身份（role 字段全体可见），终局全员亮身份。
- 服务端日志不输出他人身份/手牌；审计 move 行进行中只记行为摘要。
- 客户端上报仅 userId 来源会话 + 卡牌实例 ID + 目标座位；服务器全量重校验。

## 8. 并发控制

- 房间条带锁（64 槽，roomId 哈希）：真人动作/超时/机器人动作/房间管理全部串行。
- 条件 UPDATE 乐观锁：`WHERE status=? AND current_seat=? AND state_version=?`，
  快照与 move 行写入同一 game 组事务；竞态败者 affected=0 → 抛「请刷新」。
- 内存引擎变更只发生在锁内；锁外只读已提交快照。

## 9. 机器人系统（NmsBotService）

- 难度：SIMPLE/NORMAL/HARD（决策评分噪声递减、防守倾向递增）。
- 决策输入 = **仅公开信息 + 自己私有信息**（身份/手牌/体力/存款/距离/已出局身份/行为记忆），
  **引擎不向机器人泄露他人隐藏身份**——同一脱敏接口。
- 评分模型：ActionCandidate{类型, 目标, 期望收益分}（攻击价值=目标低血/敌对证据、
  防守价值、救援价值=队友权重、经济价值、残局价值），带难度噪声取最优。
- 阵营推断：对「已暴露敌对行为」的玩家加权（攻击过老板/自己 → 记仇恨表）。

## 10. 通知与社交

- 邀请：复用 game_invite + GameInviteEvent（im msgType=7 卡片，gameType='nms' 自动寻路）
  + UserModifiedEvent 新域 `DOMAIN_NMS('nms', relatedId=roomId)`、`DOMAIN_NMS_INVITE('nms-invite', relatedId=inviteId)`。
- 终局通知除发起者外全员；前端 SiteHeader 增 nms 两个跳转分支。
- 战绩：game_user_stat 'nms' 维度（胜场=所属阵营获胜）；大厅排行区块复用 leaderBoard 接口。
