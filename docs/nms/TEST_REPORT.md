# TEST_REPORT.md —— 牛马杀测试报告（2026-09-16/17）

## 结论

**全部通过。** 单元/集成测试 69 例（含 21 例牛马杀新增）全绿；真实服务端到端冒烟
（REST 整局 + WS 全链路 11 项）全部 PASS；前端生产构建成功。

## 1. 自动化测试（mvn test -pl lxq-modules/lxq-modules-game）

| 测试类 | 用例 | 覆盖点 |
| --- | --- | --- |
| NmsCardRegistryTest | 4 | 108 张结构（基本 50/及时 30/延时 8/装备 20）、uid 唯一、武器范围、洗牌守恒 |
| NmsEngineTest | 15 | 4~8 人身份配置、老板数值、发牌与常驻卡收集、老板先手、攻击/无所d谓/超时命中、濒死顺位（自濒死者起）、请假救援（救老板公账奖励）、击杀牛马奖惩（摸 2+悬赏 1000）、老板误杀忠臣惩罚、三种胜负（BOSS/WORKER/SPY）、公账破产、距离对称与 BBA、上强度每回合限 1、不持牌出牌拒绝（防作弊）、快照 JSON 序列化往返后继续推进 |
| NmsBotGameSimulationTest | 2 | **机器人整局模拟：4~8 人全部完整打完 + 6 场种子重放**；断言终局达成、牌守恒（108 不多不少）、身份配置完整、死亡顺位不重复、胜方阵营一致、终局快照可恢复 |
| （回归）Gomoku/Ddz/Room 既有测试 | 48 | 五子棋/斗地主零回归 |

测试驱动修复的引擎级缺陷（均有回归用例固化）：
1. act() 未摘除 PLAY 询问导致工作队列阻塞；
2. takeFromHand 只查找不移除（弃牌/交易/空降高管复制牌）；
3. 抢功把已入弃牌堆的牌再塞给偷家（双区同牌）；
4. 濒死询问重建上下文丢失伤害来源（击杀奖惩永不触发）；
5. 全机器人收集预填后未 finishCollect（选卡/投票死锁）；
6. 拼点亮牌未入弃牌堆（牌丢失）；
7. 三元表达式 int/Integer 混用拆箱陷阱（快照构建 NPE，真实运行期发现）。

## 2. 启动期校验（真实 JVM）

- NmsRegistryValidator：`牛马杀牌库校验通过：30 种 108 张（基本50 锦囊30 延时8 装备20）`
- `技能注册表校验通过：16 个技能`、`公司事件注册表校验通过：9 个事件`
- NmsBotService 决策器注册成功；monomer 启动 13.9s。

## 3. 端到端 REST 冒烟（真实服务 9299）

```
LOGIN ok（平台验证码登录）
ROOM created: status=PLAYING phase=PICK（1 真人 + 3 机器人创建即开局）
MASK ok: myRole 可见，他人身份 MASKED、仅老板明牌
（真人驱动 + 机器人自动行动，74 条审计动作，多轮推进、生活成本、绩效投票、攻防救援均走通）
GAME OVER: result=WORKER_WIN（牛马员工胜利）
REVEAL ok: 终局全员亮身份
STATS ok: game_user_stat 'nms' 累计（total=2：含前一局机器人房自然完结）
AUDIT ok: 74 条审计记录；历史/战绩/详情接口全通
NMS SMOKE ALL PASS
```

## 4. WS 全链路（裸 socket 子协议 lxq-game）

```
PASS WS 握手（子协议 lxq-game）          PASS ready/heartbeat_ack 帧
PASS REST 创建机器人房间                  PASS nms.state 快照帧推送
PASS 快照脱敏：他人身份 MASKED/老板明牌    PASS 快照仅含本人手牌
PASS 常驻卡选择提示下发（SKILL_PICK）      PASS WS nms_action（reply）选卡生效
PASS 出牌阶段 PLAY 提示（机器人先行推进）  PASS WS nms_action（act）结束出牌生效
PASS 非法动作服务端拒绝（rejected/状态未越权）
```

## 5. 前端构建

`npm run build:prod` 成功：NmsHallPage/NmsRoomPage/NmsHistoryPage 三页 + NmsCards 中立组件 +
后台 game/nmsrecord 审计页全部编译进产物；gameRegistry 注册表路由展开正常。

## 6. 已知限制

- WS 测试与 REST 冒烟均对「真人 30 秒应答」即时作答，未覆盖真实人类迟疑超时路径——该路径由
  引擎 onTimeout 单元测试与机器人缺省逻辑覆盖。
- 多实例部署不支持（实时层单实例本地直推），与五子棋/斗地主现状一致；扩展需照 im 模式引入
  Redis Pub/Sub（GAME_ARCHITECTURE.md §2 已注明）。
- 前端交互细节（空降高管选牌/借刀指定等）个别使用 window.prompt 简化交互，功能完整可用。
