# WEBSOCKET_PROTOCOL.md —— 牛马杀 WS 协议（/ws/game，子协议 lxq-game）

> 信封：`{type, data}`（GameSocketEnvelope）；与五子棋/斗地主共用连接与心跳。
> 主通道为 WS；REST `/api/game/nms/**` 为弱网备用，两端共用同一 service（动作幂等由状态机校验保证）。

## 1. 连接与握手

```
GET /ws/game HTTP/1.1
Sec-WebSocket-Protocol: lxq-game, <JWT>
```
- 握手时校验 JWT 与 Redis 会话，未认证 401；认证后服务端立即下发 `ready`。
- 心跳：客户端 ≤25s 发 `heartbeat` → 服务端回 `heartbeat_ack`；90s 无入站帧服务端踢线。
- 断线恢复：重连后 REST `GET /api/game/nms/rooms/{id}` 拉取我的脱敏快照（同一构建器）；
  房间页另有 3.5s 无帧自动轮询兜底。

## 2. 上行帧（牛马杀新增）

| type | data | 说明 |
| --- | --- | --- |
| `nms_action` | `{roomId, kind: "act", action, cardUids?, targetSeat?, targetSeatB?, skillCode?, slot?, money?}` | 出牌阶段主动作：play_card/end/buy_draw/sell_equip/use_skill/trade/borrow |
| `nms_action` | `{roomId, kind: "reply", choice: "yes"/"no", cardUids?, payloadSeat?, skillCode?, slot?}` | 询问应答与收集提交（防御/救援/护盾/反击/反制/拼点/借刀/交易/借款/投票/选卡/老板裁决） |
| `heartbeat` | - | 心跳（通用） |
| `room_message` | `{roomId, content}` | 对局内聊天（通用，500 字内） |
| `watch` / `unwatch` | `{roomId}` | 观战订阅（通用；观战者收同一套 nms.state/nms.over 脱敏帧） |

动作失败：服务端回 `move.rejected`（`{roomId, message}`，通用帧，前端全局 toast 提示）。

## 3. 下行帧（牛马杀新增）

| type | data | 说明 |
| --- | --- | --- |
| `nms.state` | NmsStateVO | **按接收者脱敏的全量快照**（每次动作路径后推全员，幂等可重放；断线重连/轮询兜底同构） |
| `nms.over` | NmsOverVO | 终局明细（全员亮身份+阵营胜负+死亡顺位），结果弹层 |
| `nms.invite` | NmsInviteVO | 新邀请实时提醒（离线兜底=nms-invite 域铃铛 + im 卡片） |
| `nms.room.event` | `{roomId, roomNo, action, occurredAt}` | 房间事件（入座/离座/解散/流局/机器人增减） |
| `nms.rematch.offered` | NmsRematchVO | 再来一局意愿看板 |
| `nms.rematch.started` | `{roomId, newRoomId}` | 新房已建，前端跳转 |
| `room.message` | NmsRoomMessageVO | 对局内聊天（通用） |

## 4. nms.state 脱敏规则（防作弊核心）

| 字段 | 本人 | 其他玩家 | 说明 |
| --- | --- | --- | --- |
| role | 明文 | **null**（老板/出局者/终局除外） | 老板全程明牌；出局翻牌；终局全亮 |
| myHand | 完整卡牌 | —（他人仅 handCount） | 手牌绝不外泄 |
| mySkills | 完整 | —（他人 null） | 常驻技能私密 |
| money | 本人 | null | 公账单列公开 |
| prompt | 仅被询问者 | null（只见"X 行动中"） | 询问内容不下发无关者 |
| ecoLogs | 本人+公账条目 | — | 他人经济流水私密 |
| hp/equip/judge/存活 | 公开 | 公开 | 桌面明信息 |
| playTargets | 本人出牌阶段 | — | 卡牌 uid → 合法目标座位（展示高亮；服务端仍全量校验） |

## 5. 动作合法性（服务端权威）

客户端仅上报：动作类型 + 手牌 uid + 目标座位。服务器重校验：轮次归属、阶段、存活、
持牌、距离（武器/坐骑/关系户）、每回合次数（上强度 1/消费摸牌 1）、资金、免疫/禁攻标记。
任何非法动作拒绝并回 move.rejected，状态不变。
