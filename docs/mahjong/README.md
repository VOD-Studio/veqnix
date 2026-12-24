# 红中麻将（mahjong）设计与交付说明

> 2026-12-16 新增，挂在游戏模块 `lxq-modules-game`（包 `game/mahjong/**` + service/controller/vo 各一组）。
> 实施口径：独立四表（照斗地主/牛马杀）、内存引擎权威 + `state_json` 全量快照、复用 `/ws/game`。
> 迁移脚本：`sql/monomer/migrations/V081__create_mahjong_20261216.sql`（dev 已执行）。

## 1. 规则基线（与需求书一致）

| 项 | 实现 |
|---|---|
| 牌池 | 万/筒/条各 9 种 ×4 = 108 + 红中 4 = **112**；`includeHonors=true` 再加东南西北发白 6 种 ×4 = **136** |
| 红中 | 固定 4 张赖子，可替代将、顺、刻、七对的缺牌。不能打出、吃、碰、杠，创房参数无法覆盖。 |
| 人数 | 固定 4 人（`playerCount` 非 4 直接拒绝建房） |
| 吃 | 默认关闭，开启后仅下家能用两张同花色数牌组成顺子。吃碰后不摸牌，必须还能打出一张非红中。 |
| 碰杠 | 碰 / 明杠 / 暗杠 / 补杠；杠后从牌墙**尾部**补牌；补牌后再胡 = 杠上开花 |
| 胡牌 | 默认仅自摸。开启点炮胡后，按胡牌者手中是否有红中判定资格。无抢杠、无一炮多响。 |
| 优先级 | CLAIM 期胡 > 杠 > 碰 > 吃，同级按离出牌者的座位序 |
| 流局 | 牌墙摸完无人胡 → 流局，0 分（杠分开启时杠分仍计） |
| 庄家 | 0 号位（房主）先摸牌；无连庄 |
| 操作 | 摸牌（回合开始自动完成，不是独立动作）、出牌、吃、碰、杠、自摸胡、点炮胡、过 |

### 番数表（`RuleConfig.fanTable`，默认值）

| 番型 | 默认番 | 叠加规则 |
|---|---|---|
| 平胡 PING_HU | 1 | 形状番恰取其一（平胡/碰碰胡/七对，取番值最高者） |
| 碰碰胡 PENG_PENG | 2 | 同上 |
| 七对 QI_DUI | 4 | 同上（4 张相同算 2 对；不可有副露） |
| 清一色 QING_YI_SE | 4 | 叠加：手牌与副露同为一种数牌花色（红中不破色，其余字牌破色） |
| 杠上开花 GANG_SHANG_KAI | 2 | 情境叠加 |
| 海底捞月 HAI_DI_LAO_YUE | 2 | 情境叠加（摸走牌墙最后一张即胡） |

**计分** 每份为 `baseScore × 总番数`。自摸时三家各付一份，点炮时仅出牌者付一份。四家分差合计为 0。
杠分：`enableKongScore`（默认关）开启时每副杠结算另向三家各收 `kongScore`（默认 1）。

## 2. RuleConfig（创建房间时落 `game_mahjong_room.rule_json`，开局后不可改）

| 字段 | 默认 | 说明 |
|---|---|---|
| `includeHonors` | false | 112 ↔ 136 张 |
| `zhongAsWild` | true | 红中赖子 |
| `zhongCanDiscard` | false | 固定为 false |
| `onlySelfDraw` | true | 关闭后允许点炮胡 |
| `enableChi` | false | 允许吃上家的数牌 |
| `allowDiscardHuWithZhong` | false | 胡牌者有红中仍可胡弃牌，若仅自摸则强制关闭 |
| `baseScore` | 1 | 1~100 |
| `fanTable` | 见上表 | 缺项回落枚举默认值，非法值（负数）回落 |
| `enableKongScore` / `kongScore` | false / 1 | 杠分开关 |
| `playerCount` | 4 | 本期只接受 4 |

创建房间表单（`MahjongHallPage`）把全部字段如实展示：含字牌开关实时显示牌墙 112/136、吃牌、点炮胡、持红中点炮胡、底分、杠分、番数表、固定规则清单；
房间页等待期再次展示完整规则卡；大厅卡片带 `ruleSummary`。`GET /api/game/mahjong/rules` 返回默认规则供表单初始化。

## 3. 架构

- **引擎**（`game/mahjong/engine`，纯静态无 Spring 依赖）：`MahjongTiles`（牌编码 1m~9m/1p/1s/zhong/east…，构池/排序/中文名）、
  `MahjongHandParser`（带赖子的胡牌判定/番型/听牌：34 维计数向量回溯，枚举将牌 + 最少赖子数拆面子，带预算剪枝）、
  `MahjongEngine`（状态机 DRAWN→CLAIM→FINISHED，全部合法性校验，审计行）、`MahjongBotBrain`（机器人 + 真人超时代打选牌）、
  `MahjongViewBuilder`（按人脱敏快照）。
- **服务层**：`MahjongRoomService`（建房/按号加入/准备/机器人/开局/动作/超时/结算/再来一局/大厅/历史；条带锁 + 条件 UPDATE +
  内存缓存，**任何异常必丢缓存**）、`MahjongRealtimeService`（事务提交后分发 + 超时/机器人定时器 + `ApplicationRunner` 重启恢复 +
  连续失败 8 次自动流局）、`MahjongPushService`、`MahjongAdminService`。
- **状态事实来源**：`game_mahjong_room.state_json`（含隐藏手牌，严禁直出）；`game_mahjong_move` 审计（DRAW/HU/SETTLE 行含隐藏信息，
  门户时间线进行中脱敏：他人摸牌内容抹掉、PASS 行过滤）。
- **单实例本地直推**（与五子棋/斗地主/牛马杀同款限制），多实例需照 im 改 Redis Pub/Sub。

### 状态机

```
开局：发 13×4，庄家(0)摸牌 → DRAWN(turnSeat=0)
DRAWN：当前座位可 HU / GANG(AN|BU) / DISCARD
  ├─ HU → FINISHED（WIN）
  ├─ GANG → 牌墙尾部补牌 → DRAWN(afterKong=true)
  └─ DISCARD → 可响应的座位进入 CLAIM(pending)
CLAIM：pending 座位各表态 HU/GANG/PENG/CHI/PASS，全部表态后处理
  ├─ 有 HU → 按出牌顺序取最近一位胡牌者 → FINISHED（WIN）
  ├─ 有 GANG → 明杠者拿牌，尾部补牌 → DRAWN(afterKong)
  ├─ 有 PENG 或 CHI → 吃碰者待出（drawnTile=null，不可直接自摸）→ DRAWN
  └─ 全 PASS → 出牌者下家摸牌 → DRAWN；牌墙空 → FINISHED（DRAW）
```

### 网络

| 方向 | 帧/端点 |
|---|---|
| REST | `POST /api/game/mahjong/rooms`（rule + withBots）、`/rooms/join-by-no`、`/rooms/{id}/join`、`/ready`、`/bots`、`/start`、`/leave`、`/cancel`、`/invite…`、`GET /rooms/{id}`（重连入口）、`POST /rooms/{id}/action`（REST 备用）、`/moves`、`/rematch`、`/messages`、`/history`、`/stats/*`、`/rules`、`/tiles` |
| WS 上行 | `mahjong_action {roomId, action: DISCARD\|HU\|GANG\|PENG\|CHI\|PASS, tile?, gangKind?}`（`/ws/game`） |
| WS 下行 | `mahjong.state`（按人脱敏全量快照）、`mahjong.over`、`mahjong.invite`、`mahjong.room.event`、`mahjong.rematch.offered/started`、复用 `move.rejected` / `room.message` |
| 后台 | `GET /api/game/admin/mahjong/records`（`game:record:list`）、`/records/{id}`（`game:record:query`）；菜单 2148/2149 挂 2124，角色 108 已授权 |
| 通知域 | `mahjong`（relatedId=roomId → 房间）、`mahjong-invite`（relatedId=inviteId → 大厅 `?invite=`） |

### 脱敏红线（`MahjongViewBuilder`）

他人 `hand` 恒为 null（只给 `handCount`）；听牌提示 `myOptions.ting` 仅本人；`claimOpen` 只告诉外人"有人正在响应"，
`claimPending` 只对本人透出自己；公开日志不含摸牌内容；`state_json` 永不出接口。

吃牌时从 `myOptions.chiStarts` 选择一个顺子的起牌并发送 `CHI`，例如上家出三万时传 `tile: "2m"` 表示二三四万。副露 `kind=CHI` 的 `tile` 也存起牌。点炮胡沿用 `HU`，终局 `over.discarderSeat` 为点炮者座号，自摸和流局为空。

## 4. 启动 / 测试

```bash
# 引擎单测（纯 JVM，秒级）
mvn -o test -pl lxq-modules/lxq-modules-game -am -Dtest='Mahjong*Test' -Dsurefire.failIfNoSpecifiedTests=false

# 全量构建（必须 -am）
mvn clean install -Dmaven.test.skip=true -pl lxq-monomer -am

# 本机并行验证实例（jar 默认 profile 是 qs，本机必须显式 dev；5 秒超时便于观察超时路径）
java -Dfile.encoding=UTF-8 -jar lxq-monomer/target/monomer.jar --spring.profiles.active=dev --server.port=9399 --game.mahjong.action-timeout-seconds=5

# 数据库迁移（按需在目标环境执行）
bash deploy/lxq-dt/migrate-db.sh
```

## 5. 测试覆盖（对应需求书 8 条）

| # | 需求 | 落点 |
|---|---|---|
| 1 | 112/136 张、红中恒 4、关字牌池中无字牌 | `MahjongTilesTest`、`MahjongEngineTest.closedHonorsPoolNeverContainsHonorTiles`、冒烟（wall=83/59） |
| 2 | 出红中/碰杠红中/非本人回合被拒 | `MahjongEngineTest.redCenterAlwaysRejectedEvenWithForgedRule`、`gangShouldRejectInvalidCases`、冒烟（打红中被拒） |
| 3 | 红中替将/顺/刻、七对带红中 | `MahjongHandParserTest`（含 500 手随机样本与"枚举红中替换"暴力法交叉验证） |
| 4 | 默认无吃、仅自摸，创房可调整 | `chiOnlyWhenEnabledForNextSeat`、`discardWinRequiresRoomPermissionAndOnlyDiscarderPays`、`redCenterRestrictionAppliesToWinnerEvenWhenChiIsAvailable` |
| 5 | 碰/明杠/暗杠/补杠 + 尾部补牌 + 杠上开花 | `MahjongEngineTest.*Gang*`、`pengShouldTakeTile…`、`gangShouldBeatPeng` |
| 6 | 流局；分值正确；重连不丢状态 | `emptyWallShouldEndInDrawGame`、`settlementShouldUseBaseScoreAndFanTable`、`kongScore…`、`snapshotRoundTrip…`、冒烟中途断线重连 |
| 7 | 开字牌后风/发/白可碰杠不可吃 | `honorsShouldBePengGangableButNeverChi` |
| 8 | 他人看不到手牌；改前端不能直接胡 | `MahjongViewBuilderTest`、冒烟伪造 HU/DISCARD 被拒 |

## 6. 已知限制 / 假设

- 摸牌自动（回合开始即摸，不是独立操作）；出牌超时 = 系统代打"最无用"的牌（保听优先，红中永不出）。
- 准备仅展示：满 4 人房主即可开始，不强制全员准备。
- 七对允许 4 张相同算 2 对；七对与碰碰胡互斥，取番值最高者。
- 无抢杠/一炮多响/杠后炮/流局连庄/杠分即时结算；杠分（开启时）在结算一次性计入。
- 应答窗口的存在本身会泄露"有人能响应"（线上麻将固有），但不泄露是谁。
- 单实例推送；向量/缓存等无；机器人仅简单策略（能胡则胡、能杠则杠、字牌边张才碰、保听优先出牌）。
- 封面为手绘 SVG 占位（`public/images/games/mahjong.svg`），可换 webp。

## 7. 后续可扩展点

- 更多番型（杠上炮、抢杠胡、一条龙、字一色）：`MahjongFan` 加枚举 + `MahjongHandParser.fans` 加判定 + 默认 fanTable 补项。
- 2/3 人局：`playerCount` 放开 + 发牌/回合数参数化（引擎 `PLAYERS` 常量需改为按房间）。
- 杠分即时结算、连庄、多实例推送（照 im 的 Redis Pub/Sub）。

## 8. 验收清单（手动）

1. 游戏中心出现「红中麻将」卡片（`/images/games/mahjong.svg`）→ 进入大厅。
2. 创建房间：切「含东南西北发白」牌墙数字 112↔136 实时变化；番数表与固定规则可见。勾选点炮胡后，可选择手里有红中时能否胡别人的弃牌。
3. 等待页：按房间号加入；非房主点准备显示"已准备"；房主加机器人至 4 人 → 「开始游戏」可点；不足 4 人置灰且后端拒绝。
4. 对局：庄家先摸 14 张；他人只见牌背与张数；红中在手置灰不可选；听牌提示只出现在自己回合。
5. 出牌后仅候选人收到可选操作，吃牌须可选择具体顺子。杠后从牌墙尾部补牌。
6. 倒计时归零：系统代打（战报显示打出），碰杠窗口超时自动过。
7. 自摸胡或点炮胡 → 结算弹层：番型拆解、每家分值、四家亮牌；分值和为 0；再来一局全员确认自动开新房。
8. 断线：刷新页面/断网重连后 `GET /rooms/{id}` 恢复手牌与牌局；3.5 秒无帧自动轮询兜底。
9. 后台「游戏管理 → 麻将记录」：列表筛选牌池/状态/结果，详情四家手牌全亮 + 完整时间线。
10. 铃铛：邀请与终局通知点开分别到大厅 `?invite=` 与房间页。
