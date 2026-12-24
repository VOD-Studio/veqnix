# DATABASE_DESIGN.md —— 牛马杀数据库设计（2026-09-16，30 号脚本）

> 库：`monomer-lxq-cloud`（game 组数据源）；表结构已合入 `sql/monomer/baseline/V040__initial_schema.sql`。
> 复用表：`game_invite`（game_type='nms'）、`game_user_stat`（'nms' 维度）、`sys_user`（昵称头像 LEFT JOIN）。

## 1. game_nms_room（房间表，局面事实来源）

| 列 | 类型 | 说明 |
| --- | --- | --- |
| id | bigint PK | 房间 ID |
| room_no | varchar(20) UK | N+时间戳+随机（用户展示） |
| game_type | varchar(32) | 恒 'nms' |
| player_mode | tinyint | 4~8 人局 |
| bot_level | varchar(10) | SIMPLE/NORMAL/HARD（机器人补位难度） |
| owner_id | bigint | 房主（固定 0 号座位） |
| status | varchar(16) | WAITING→PLAYING→SETTLED / CANCELED / ABORTED / EXPIRED |
| round_no | int | 当前大轮次 |
| phase | varchar(16) | PICK/PREPARE/JUDGE/DRAW/PLAY/DISCARD/END/VOTE/SETTLE |
| current_seat | tinyint | 当前待动作座位（出牌者/被询问者/收集中首个未提交） |
| deadline | datetime(3) | 当前动作截止（驱动超时定时器，重启恢复锚点） |
| state_version | int | 乐观锁（每次动作路径 +1，与条带锁构成双保险） |
| **state_json** | longtext | **全量状态快照（唯一实时事实来源）**：玩家/牌堆/工作队列/询问/收集/日志/经济流水。含隐藏信息，严禁直出客户端 |
| result | varchar(24) | BOSS_WIN/WORKER_WIN/SPY_WIN |
| winner_camp | varchar(16) | BOSS_SIDE/REBEL_SIDE/SPY_SIDE |
| move_count | int | 审计行数（与 game_nms_move 行数一致） |
| start/end_time, create/update_time | datetime(3) | 时间轴 |

索引：`uk_room_no`、`idx(owner_id,status)`、`idx(status,player_mode)`、`idx(create_time)`。

## 2. game_nms_seat（座位表）

| 列 | 说明 |
| --- | --- |
| room_id + seat_no | UK（0=房主，行动顺位 0→1→…循环） |
| room_id + user_id | UK（**机器人为负数虚拟 ID：-(seat+1)**，LEFT JOIN sys_user 时昵称服务端覆写） |
| is_bot / bot_level | 机器人标记与难度 |
| role / alive / hp / money / is_winner | **快照冗余列**：开局写 role/hp，结算固化全部（历史与后台查询用，实时以 state_json 为准） |
| rematch | 再来一局意愿（全员确认自动建新房） |

## 3. game_nms_move（动作审计日志）

- `(room_id, move_no)` UK；round_no/seat_no/user_id/action/detail_json/auto_flag。
- action 枚举：START/TURN/PLAY/END_PLAY/DISCARD/TRADE/DAMAGED/DIE/ROUND/GAME_OVER。
- **进行中脱敏**：detail_json 只记公开行为（出牌/受伤/出局身份在 DIE 行才公开——出局即翻牌）；
  GAME_OVER 行落终局全量。后台审计页直接展示时间线。

## 4. game_nms_room_message（房间聊天）

room_id + sender_id + content(1~500) + create_time；独立成表避免与其他游戏房间消息自增 ID 撞号。

## 5. 快照（state_json）内容结构

```
NmsGameState: roomId/playerMode/botLevel/players[]/round/turnSeat/roundStartSeat/phase/bossSeat
              companyMoney/drawPile/discardPile/queue[]/ask/collect/logs[]/ecoLogs[]
              companyEvent/votedRounds/deathOrder/result/winnerCamp/winnerSeats/finished/version
NmsPlayerState: seat/userId/bot/botLevel/role/hp/maxHp/money/inDebt/alive
                hand[]/weapon/armor/horseDef/horseAtk/judgeArea[]/skills[]
                回合标记(upperUsed/skipPlay/skipDraw/drawSealed/immuneTargets/forbidAttack...)
NmsTask: {kind, ctx}（工作队列任务；ctx 为 JSON 小对象）
NmsAsk: {kind, seat, deadline(epoch ms), ctx}（单活跃询问）
NmsCollect: {kind, deadline, pending[], replies{seat:json}, ctx}（多人收集：投票/选卡）
```

- 卡牌实例：`{uid, code, suit, rank}`（uid 局内唯一 1~108；code 指向 NmsCardRegistry 静态定义）。
- SecureRandom 瞬态不序列化（@JsonIgnore + 懒重建）；`@JsonIgnoreProperties(ignoreUnknown=true)` 保证前向兼容。

## 6. Redis

仅复用 `login_tokens:*`（平台会话）与 `game:offline:{userId}`（在线状态，五子棋断线判胜同款）。
牛马杀实时状态**不进 Redis**（内存权威 + DB 快照，单实例条带锁已保证一致性）。
