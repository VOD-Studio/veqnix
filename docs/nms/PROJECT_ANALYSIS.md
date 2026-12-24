# PROJECT_ANALYSIS.md —— 《牛马杀》接入前项目分析（2026-09-16）

> 结论先行：本项目已具备承载《牛马杀》的全部技术条件，**不新建模块、不引入新框架**，
> 在 `lxq-modules-game` 内新增 `nms` 子域（包 `com.lxq.cloud.module.game.nms`），
> 完全复用斗地主（2026-09-15）验证过的「房间-座位-动作-推送-超时-战绩」骨架，
> 差异点（隐藏身份、多阶段回合、交互询问链、机器人）在 nms 子域内独立实现。

## 1. 当前项目架构

- **单体应用分支 lxq-monomer**：原 Spring Cloud 微服务（RuoYi-Cloud v3.6.8 衍生）合并为单一可执行
  `monomer.jar`（端口 9299），Nacos/Gateway/Feign 已移除。Spring Boot **3.5.16** + **Java 17**。
- 11 个业务模块经 `lxq-monomer` 聚合；游戏模块 `lxq-modules-game`（2026-09-14 首期五子棋、
  2026-09-15 斗地主）**无 URL 前缀**：REST `/api/game/**`、WS `/ws/game`（子协议 `lxq-game`）。
- 数据库：单库 `monomer-lxq-cloud`（MySQL 127.0.0.1:3307 / 生产 3306），6 组数据源显式装配但同指此库；
  game 组独立事务管理器 `gameTransactionManager`（**新增 @Transactional 必须带该 qualifier**）。

## 2. 后端技术栈

| 项 | 值 |
| --- | --- |
| 框架 | Spring Boot 3.5.16（jakarta.* 命名空间） |
| 语言 | Java 17（record/switch 模式匹配已在用） |
| ORM | MyBatis-Plus（注解 SQL，纯文本块 `<` 直写；无 mapper XML） |
| WebSocket | spring-boot-starter-websocket（原生 TextWebSocketHandler，非 STOMP） |
| Redis | spring-data-redis（RedisTemplate 单实现；game 组仅用于在线状态/断线判胜） |
| 安全 | AuthenticationFilter 注入用户头 + @RequiresLogin/@RequiresPermissions；SecurityUtils.getUserId() |
| JSON | Jackson ObjectMapper（spring 容器单例） |
| 返回结构 | `R<T>`（common-core）；异常 `ServiceException` → GameExceptionHandler |

## 3. 前端技术栈

- **单工程 lxq-monomer-ui**：Vue 3 + Vite + Pinia + Vue Router（无 TS，JS + JSDoc 风格）。
- 门户（`/` SiteLayout，.screen-scope 样式作用域）+ 后台（`/admin/**` 动态菜单）。
- 双 axios 切片：管理端 `/dev-api`；门户 `authApi`（screen/shared/api/request.js，裸 JSON 解包）。
- 游戏 WS：`screen/app/store/game.js`（模块作用域 socket + 页面级帧监听器 frameListeners）。
- 游戏页注册表：`screen/features/game/gameRegistry.js`（新增游戏=注册一项 + Portal 前缀路由）。
- 中立组件：`src/components/GomokuBoard`、`src/components/DdzCards`（门户/后台共用，零样式依赖）。

## 4. 用户体系与登录认证

- 平台统一账号 `sys_user`，门户/后台/IM WS/Game WS 共用 Cookie Admin-Token 会话。
- WS 鉴权：`GameHandshakeInterceptor` 从子协议数组取 token（`['lxq-game', token]`），
  会话属性存 userId；未认证拒绝握手。
- 游戏动作入口统一 `SecurityUtils.getUserId()`，**绝不信任客户端上报的身份/资源字段**。

## 5. 数据库结构（game 组现状，27 号脚本）

```
game_type        游戏类型注册（gomoku/ddz；新增游戏插一行）
game_room        五子棋双人房间（黑/白两列，不适用于多人——nms 不复用）
game_move        五子棋落子日志
game_invite      通用邀请表（room_id+game_type+inviter/invitee+PENDING/ACCEPTED/...）→ nms 直接复用
game_room_message  五子棋房间聊天（nms 不复用：room_id 自增撞号，照 ddz 惯例独立建表）
game_ddz_room    斗地主房间（deadline 列驱动超时；状态机 WAITING→BIDDING→PLAYING→SETTLED）
game_ddz_seat    斗地主座位（room_id 内 seat_no/user_id 双唯一）
game_ddz_move    斗地主动作日志（(room_id,move_no) 唯一；局面由重放推导）
game_ddz_room_message  斗地主房间聊天
game_user_stat   战绩统计（user_id+game_type 唯一；recordOutcomes UPSERT 累计）→ nms 复用
```

## 6. Redis 使用方式

- game 模块仅用 `GamePresenceService`（RedisTemplate）：`game:offline:{userId}` 断线时间戳
  （WS 全端断开写入/重连清除），五子棋"断线判胜"权威校验。nms 沿用同一在线判定。
- 游戏实时状态**不进 Redis**：斗地主用「move 日志重放」、五子棋用「落子日志重放」做单一事实来源。

## 7. WebSocket 现状

- 单 handler `GameWebSocketHandler`（TextWebSocketHandler + SubProtocolCapable），
  帧信封 `{type, data}`（GameSocketEnvelope），类型常量 GameFrameTypes。
- 上行：heartbeat / game_move / resign / rematch / watch / unwatch / room_message / ddz_action。
- 下行：ready / heartbeat_ack / ddz.state / ddz.over / move.made / move.rejected / room.message / error …
- `GameSessionRegistry`：userId→多会话表 + 房间观战订阅 + synchronized 串行写 + 空闲清扫。
- 推送为**单实例本地直推**（不经 Redis Pub/Sub），与 monomer 单进程部署匹配。

## 8. 可直接复用的代码

| 复用件 | 说明 |
| --- | --- |
| GameWebSocketHandler/Registry/Handshake/IdleSweeper | WS 通道全套装配（新增 nms_action 上行帧 + nms 下行帧类型即可） |
| GameSessionRegistry 观战订阅 | watch/unwatch/watch.ack 全套现成 |
| game_invite + DdzInvite 同款邀请流 | 改 game_type='nms'，铃铛/im 卡片链路现成 |
| GameUserStatService.recordOutcomes | 战绩累计（'nms' 维度）零改动复用 |
| GameExceptionHandler / GamePageResult / R | 统一异常与分页 |
| DdzRealtimeService 超时骨架 | deadline 落库 + ScheduledExecutor + ApplicationRunner 重启恢复扫描 |
| 前端 game store / OpponentPicker / gameRegistry / entities API 分层 | 前端三页（大厅/房间/历史）照 ddz 模板 |

## 9. 需要新增的代码

- **后端** `com.lxq.cloud.module.game.nms`：卡牌注册表（108 张）、回合引擎（六阶段状态机）、
  交互询问链（攻击/濒死/绩效投票）、技能与装备结算、距离系统、经济系统、机器人决策、
  NmsRoomService/NmsRealtimeService/NmsPushService/NmsController、按人脱敏快照 NmsStateVO。
- **通用件小改**：GameFrameTypes 增 nms 帧；GameWebSocketHandler 增 nms_action 分发；
  UserModifiedEvent 增 DOMAIN_NMS/DOMAIN_NMS_INVITE；ImNotifyService 增 2 个 case 文案；
  SiteHeader 增 2 个跳转分支；application.yml 增 game.nms 配置段。
- **前端**：`entities/game/nms.js`、`NmsCards` 中立牌面组件、`NmsHallPage`/`NmsRoomPage`/
  `NmsHistoryPage` 三页、gameRegistry 注册、store 增 sendNmsAction。
- **SQL**：30 号脚本 `game_nms_room/game_nms_seat/game_nms_move/game_nms_room_message` 四表
  + game_type 注册行 + （可选）后台菜单。

## 10. 存在的架构风险与对策

| 风险 | 对策 |
| --- | --- |
| 《牛马杀》状态远比斗地主复杂（隐藏身份/多阶段/询问链/装备），move 日志重放推导不可行 | 改用「内存权威 GameState + 全量快照 JSON 落库（game_nms_room.state_json）」：每动作路径结束后快照，重启恢复/断线重连/后台审计同源；move 日志保留做审计时间线 |
| 交互询问链（30 秒应答/濒死依次询问）跨多次超时 | 引擎内建**工作队列 + 单活跃询问**模型：每个任务自带上下午文，应答/超时触发续跑，无需 continuation 序列化 |
| 多玩家同时响应导致状态竞态 | 沿用「房间条带锁 + 条件 UPDATE（WHERE status/current_seat/version）」双保险，超时定时器与用户动作只有一方生效 |
| 身份泄露（抓包/日志） | 快照按接收者构建（本人明、他人 MASKED、老板全场明）；出局才翻牌；日志不输出他人身份 |
| 状态快照体积（8 人局含牌堆） | 全牌 108 张、手牌≤几十张，快照 JSON 数十 KB 级，LONGTEXT 足够；仅在动作路径结束时写一次 |

## 11. 《牛马杀》接入方案（结论）

- **定位**：game 模块第三款游戏，type_code=`nms`，4~8 人身份推理卡牌（服务端权威）。
- **组局**：大厅直接加入 + 好友邀请（复用 game_invite）+ **机器人补位**（1 真人 + 3~7 机器人
  完整成局；机器人经与真人相同的动作入口出牌，严禁直改状态）。
- **状态管理**：内存 GameState（条带锁内变更）+ state_json 快照持久化 + move 审计日志 +
  deadline 超时定时器（重启恢复扫描）。
- **通信**：复用 /ws/game，上行 `nms_action`，下行按人脱敏全量快照 `nms.state`（主）+
  `nms.over`/`nms.prompt`/`nms.log`（辅）；REST `/api/game/nms/**` 备用通道。
- **战绩**：game_user_stat 增 'nms' 维度；房间行固化结果供历史与后台审计。
