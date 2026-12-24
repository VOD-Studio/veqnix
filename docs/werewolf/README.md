# 狼人杀（Werewolf）设计文档

> 版本：2026-12-19 · 模块：`lxq-modules-game`（包 `com.lxq.cloud.module.game.werewolf`）· 照红中麻将（V081）架构模式实现

## 1. 游戏概述

- 类型：多人在线社交推理（狼人杀标准板子）
- 人数：**6~12 人**，支持机器人补位（负数虚拟 user_id）
- 技术：Vue3 门户三页 + Spring Boot 3 单体 + MySQL（monomer-lxq-cloud 单库 4 张表）+ WebSocket（复用 `/ws/game`）
- 入口：门户游戏中心 → `/game/werewolf`（大厅）→ `/game/werewolf/room/:id`（对局）→ `/game/werewolf/history`（历史）

## 2. 角色与板子

| 角色 | 夜晚技能 | 说明 |
|---|---|---|
| 狼人 WEREWOLF | 袭击一名玩家 | 任一存活狼人可锁定，**谁先锁定谁决定**；可空刀；伴随狼频道私聊（仅狼人可见，瞬态不入库） |
| 守卫 GUARD | 守护一名玩家 | **不能连续两晚守护同一人**；可空守；可守自己 |
| 预言家 SEER | 查验一名玩家 | 得知阵营（狼/好）；可跳过；不能验自己 |
| 女巫 WITCH | 解药/毒药 | 各一瓶；**同一晚只能用一瓶**；解药救当夜被袭击者（自救受 `witchSelfSave` 规则，默认可）；毒杀不可被守护、且被毒杀的猎人无法开枪 |
| 猎人 HUNTER | 被动 | 被袭击/被放逐出局时可开枪带走一人（可放弃）；被毒杀不能开枪；枪目标若也是猎人可接力开枪 |
| 平民 VILLAGER | 无 | 发言与投票 |

**板子预设**（创建弹窗可自定义狼数/神职/时限，服务端 normalize 校验）：

| 人数 | 板子 |
|---|---|
| 6 | 2狼 预 女 2民 |
| 7 | 2狼 预 女 猎 2民 |
| 8 | 3狼 预 女 猎 2民 |
| 9 | 3狼 预 女 猎 3民 |
| 10 | 3狼 预 女 猎 守 3民 |
| 11 | 4狼 预 女 猎 守 3民 |
| 12 | 4狼 预 女 猎 守 4民 |

校验：`狼数 ≥1 且 2×狼数 < 总人数`、神职+狼 ≤ 人数、时限 10~180 秒。

## 3. 流程与状态机

```
WAITING ──开局──▶ 第1夜 GUARD → WOLF → SEER → WITCH ──(引擎内连贯推进,缺角色跳过)──▶
  天亮结算 DAWN(不停留)：刀杀=守卫/解药可挡；毒杀不可挡；同守同救目标存活（不设奶穿）
    → 猎人可开枪? SHOT ──▶ 胜负判定
    → 白天 SPEECH(按座位顺序,死者下一位起;平安夜轮换起点;超时=过)
    → VOTE(全员表态,可弃票;平票无人放逐)
    → 放逐(猎人可开枪 SHOT) → 胜负判定 ──▶ 下一夜(dayNo+1) …… 直到分出胜负
```

**胜负**：狼人全部出局→好人胜（`GOOD_WIN`）；存活狼数 ≥ 存活好人数→狼人胜（`WOLF_WIN`）。

## 4. 数据库设计（V083__create_werewolf_20261219.sql）

| 表 | 说明 | 关键列 |
|---|---|---|
| `game_werewolf_room` | 房间+局面快照 | `room_no`(W前缀唯一)、`rule_json`(板子,开局后不可改)、`player_count`、`day_no`、`phase`、`current_seat`、`deadline`、`state_version`(乐观锁)、`state_json`(**含全部身份,严禁直出**)、`result`(GOOD_WIN/WOLF_WIN)、`move_count` |
| `game_werewolf_seat` | 座位 | uk(room_id,user_id)+uk(room_id,seat_no)；机器人 user_id=`-(seat_no+1)`；`role/death_day/death_cause` 仅结算固化（后台审计用） |
| `game_werewolf_move` | 审计日志 | uk(room_id,move_no)；`day_no`、`action`、`detail_json`(含机密,门户按查看者脱敏)、`auto_flag` |
| `game_werewolf_room_message` | 白天公共聊天 | 独立表防自增 ID 跨游戏混用；夜晚狼频道走 WS 瞬态帧不入库 |

复用表：`game_invite`(game_type='werewolf')、`game_user_stat`、`game_quick_message`(预置 12 条)、菜单 动态分配编号 挂 2124 游戏管理、角色 108 授权。

**并发纪律**（全游戏统一）：房间条带锁（64 槽）+ 条件 UPDATE（`WHERE status=? AND state_version=?`）双保险；**任何异常必丢缓存**（`stateCache.remove(roomId)`）。

## 5. API 接口（前缀 `/api/game/werewolf`，全部需登录）

| 方法+路径 | 说明 |
|---|---|
| POST `/rooms` | 创建房间 `{rule?, withBots?}` → WerewolfStateVO（withBots=true 机器人补满并直接开局） |
| GET `/rooms/open` / `/rooms/active` | 大厅开放房间 / 我参与的进行中 |
| POST `/rooms/join-by-no` `{roomNo}` | 按房号加入 |
| POST `/rooms/{id}/join` | 大厅直接加入 |
| POST `/rooms/{id}/ready` `{ready}` | 准备（仅展示，满员房主开局） |
| POST `/rooms/{id}/bots` · DELETE `/rooms/{id}/bots/{seatNo}` | 加/移除机器人（房主，等待期） |
| POST `/rooms/{id}/start` | 开局（房主，须满板子人数） |
| POST `/rooms/{id}/leave` · `/cancel` | 退出（对局中=整房流局）/ 房主解散 |
| POST `/rooms/{id}/invite` `{inviteeId}` · GET `/invites/pending` · POST `/invites/{id}/accept|reject` | 邀请（复用 game_invite，含 IM 卡片） |
| GET `/rooms/{id}` | **详情=我的视角脱敏快照（断线重连恢复入口）** |
| POST `/rooms/{id}/action` `{action,target?,text?}` | 动作 REST 备用通道 |
| GET `/rooms/{id}/moves` | 审计时间线（机密行对无权者 `{"redacted":true}`） |
| POST `/rooms/{id}/rematch` | 再来一局（全员确认→自动建新房同座次直接开局） |
| GET/POST `/rooms/{id}/messages` | 白天公共聊天（分页/发送） |
| GET `/history` · `/stats/me` · `/stats/leaderboard` | 历史/战绩（复用 game_user_stat） |
| GET `/rules` · `/roles` | 默认板子 / 角色表 |

**WS（`/ws/game`，子协议 `lxq-game`）**：上行 `werewolf_action` `{roomId, action, target?, text?}`；下行 `werewolf.state`（按人脱敏快照，幂等可重放）/`werewolf.over`/`werewolf.invite`/`werewolf.room.event`/`werewolf.rematch.*`/`room.message`。断线自愈：快照帧 3.5s 未到自动轮询详情兜底（serverTime 单调防回退）。

**通知域**：`UserModifiedEvent.DOMAIN_WEREWOLF`(relatedId=roomId，跳房间)/`DOMAIN_WEREWOLF_INVITE`(relatedId=inviteId，跳大厅 `?invite=`)；IM 铃铛与 msgType=7 邀请卡片经 GameInviteEvent 自动适用。

## 6. 脱敏红线（安全设计）

1. **身份**：`players[].role` 只存 `state_json`（服务端）；座位表 role 列仅结算固化；任何接口不出他人角色——例外仅 狼人同伴互见 / 终局全员亮牌。
2. **夜晚行动者**：`currentSeat` 在 GUARD/SEER/WITCH 阶段只对行动者本人下发（他人 phaseName 一律"天黑请闭眼"）；WOLF 阶段不透出谁已行动。
3. **投票**：进行中只给已表态人数，不出投票指向；终局经审计行公开。
4. **审计时间线**：未结算时隐藏他人夜间行动与投票的座位、用户、昵称、代打标记和详情，隐藏天亮记录的具体死因。狼频道消息只保留在内存中，不写入快照和审计表。
5. **女巫知情权**：`witchKnownVictim`（当夜被袭击者）只在 WITCH 阶段对女巫本人下发。
6. **预言家/守卫/狼同伴**：查验记录、连守约束、同伴名单仅本人视角下发。

## 7. 部署说明

1. 执行迁移：`bash deploy/lxq-dt/migrate-db.sh`（V083 幂等，可重跑；回滚语句见脚本头注释）。
2. 构建：`mvn clean install -Dmaven.test.skip=true -pl lxq-monomer -am`（⚠️ 必须带 `-am`）。
3. 部署：生产按 `deploy/lxq-dt/` Compose 流程发布；本机联调 `java -Dfile.encoding=UTF-8 -jar lxq-monomer/target/monomer.jar --spring.profiles.active=dev`（jar 默认 profile 是 `qs`，本机必须显式 dev）。
4. 前端：`lxq-monomer-ui` 随现有工程构建发布，无独立部署单元；游戏中心卡片来自 `game_type` 表 ∩ 前端 gameRegistry。
5. 本地 Docker 验证：`deploy/lxq-dt/` 提供 Compose（MySQL 8.4 + Redis + 单体）；执行 V083 后 `docker compose up -d` 即可联调（nginx 已有 `/screen-api/ws/game` 精确升级转发）。
6. 单实例本地直推（与斗地主/牛马杀/麻将同）；多实例化需照 im 模式改造推送。

## 8. 测试与验证

- 引擎单测：`WerewolfEngineTest`（开局发牌守恒/守卫连守拒绝/女巫一晚一瓶/同守同救存活/猎人枪权与毒杀限制/平票/胜负判定/机器人整局模拟）、`WerewolfRuleConfigTest`（预设与非法组合）、`WerewolfViewBuilderTest`（脱敏红线逐条断言）。
  运行：`mvn -o test -pl lxq-modules/lxq-modules-game -am -Dtest='Werewolf*Test' -Dsurefire.failIfNoSpecifiedTests=false`
- WS 端到端：可使用多 WebSocket 客户端联测夜晚各步推进、视角脱敏与断线重连。
- 页面渲染类问题可使用 Playwright 无头浏览器回归验证。
