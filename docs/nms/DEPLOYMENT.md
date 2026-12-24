# DEPLOYMENT.md —— 牛马杀部署与启动（本分支单体架构，无新增中间件）

## 1. 数据库

表结构与初始化数据已统一纳入 `sql/monomer/baseline/V040__initial_schema.sql` 及 `sql/monomer/migrations/`，使用 `bash deploy/lxq-dt/migrate-db.sh` 执行迁移即可。

## 2. 后端

```bash
mvn clean install -Dmaven.test.skip=true -pl lxq-monomer -am
java -Dfile.encoding=UTF-8 -jar lxq-monomer/target/monomer.jar   # 仓库根目录运行
```

- 启动即校验：牌库 108 张/技能 16/公司事件 9（数量不对启动报错，见 NmsRegistryValidator）。
- 新增配置（application.yml，均有默认值）：

```yaml
game:
  nms:
    action-timeout-seconds: 30   # 单步应答限时（防御/救援/投票等）
    play-timeout-seconds: 60     # 出牌阶段限时
```

- 重启恢复：进行中对局由 NmsRealtimeService 启动扫描按 deadline 重挂定时器（已过期立即补执行）。

## 3. 前端

```bash
cd lxq-monomer-ui && npm install && npm run dev   # 开发（80 端口，/dev-api、/screen-api → 9299）
npm run build:prod                                # 生产 dist
```

- 门户入口：`/game`（游戏中心卡片）→ `/game/nms`（大厅）→ `/game/nms/room/{id}`（对局）→
  `/game/nms/history`（战绩）。后台审计：`/admin` → 门户管理 → 游戏管理 → 牛马杀记录（2129）。
- 实时通道：App.vue 随 im 同步连接的 `/ws/game`（store/game.js），牛马杀帧 nms_action/nms.state。

## 4. 生产发布清单

1. 涉及数据库结构、菜单或权限的改动随代码提交增量迁移，按 [Docker 部署手册](../../deploy/lxq-dt/README.md) 部署。
2. Web 容器在 `/screen-api/ws/game` 升级 WebSocket。发布后在 `/game/nms` 创建测试房间，核对出牌和断线重连。

## 5. 玩法入口与说明

- 大厅可直接「创建房间」：勾选机器人（简单/普通/困难）即可 1 人单开一桌；
  不勾选则挂大厅/邀请好友，房主随时点「开始游戏」（4~8 人）。
- 房间等待期房主可「加机器人/移除机器人」。
- 对局内超时自动处理：出牌阶段 60s 自动结束、应答 30s 默认不响应、弃牌自动从末尾弃、
  投票超时弃权——任何玩家（含离线）不会锁死对局。
