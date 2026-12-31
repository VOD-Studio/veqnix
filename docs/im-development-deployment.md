# 一对一即时聊天开发与部署说明

> 完成时间：2026-09-05  
> 实施模块：`lxq-modules-im`  
> Spring 服务名：`lxq-modules-im`  
> 数据库：`lxq-chat`  
> 服务端口：`9211`  
> 门户路由：`/chat`（当时的微服务部署路径为 `/screen/chat`）
>
> 本文保留 2026-09-05 的微服务开发记录。当前单体生产环境使用 [Docker 部署手册](../deploy/lxq-dt/README.md)。

## 1. 交付结论

本次已在当前项目内完成可运行的一对一文字聊天能力，不是独立 Demo：

- 任意正常、未删除的平台注册用户之间均可直接聊天，不依赖好友关系。
- 支持昵称/账号模糊搜索、分页、创建或获取唯一一对一会话。
- 支持文字消息持久化、WebSocket 实时推送、历史分页、未读统计、送达和已读状态。
- 支持 Redis 在线状态、应用层心跳、断线重连、离线消息上线补发和同一用户多设备连接。
- REST 与 WebSocket 均复用现有 JWT + Redis 登录会话，服务端从可信认证上下文取得发送者，不接受客户端伪造 `senderId`。
- 新聊天页已接入真实门户 `lxq-cloud-screen-ui`；导航中的“聊天”紧跟“生活订阅”，个人中心增加“我的消息”，两处均显示总未读徽标。
- Gateway、Nacos、Redis、MySQL、Nginx、Docker Compose、打包和部署脚本均已纳入实际部署链路。

单体架构下 IM 相关表结构已合入基线与增量脚本（[V040__initial_schema.sql](../sql/monomer/baseline/V040__initial_schema.sql) 及 `sql/monomer/migrations/`）。

## 2. 实际架构

```text
浏览器 /screen/chat
  ├─ REST /screen-api/api/im/**
  └─ WebSocket /screen-api/ws/chat
            │
          Nginx
            │ 去除 /screen-api；WebSocket 保留 Upgrade 与子协议头
            ▼
     Spring Cloud Gateway :9299
       ├─ JWT 签名校验
       ├─ Redis login_tokens 会话校验
       └─ 注入可信 user_id / username 请求头
            │ lb:// / lb:ws://
            ▼
     lxq-modules-im :9211
       ├─ REST @RequiresLogin
       ├─ WebSocket 握手再次校验 JWT + Redis
       ├─ MyBatis-Plus → lxq-chat
       ├─ 只读 lxq-cloud.sys_user
       └─ Redis 有序集合（在线状态）+ Pub/Sub（跨实例实时事件）
```

消息发送严格采用“先提交数据库，再发布实时事件”的顺序。Redis Pub/Sub 只负责低延迟通知，`im_message` 始终是消息事实来源；接收者离线或 Redis 短暂不可用时，下次 WebSocket 建连会从数据库补发 `msg_status=0` 的消息。

## 3. 数据库设计

### 3.1 建库方式

脚本使用：

```sql
CREATE DATABASE IF NOT EXISTS `lxq-chat`
  DEFAULT CHARACTER SET utf8mb4
  COLLATE utf8mb4_bin;
```

它不会删除、重建或清空已有数据库和表。部署脚本在首次部署和后续更新时都执行同一份幂等脚本。若未来需要改变已经存在的列，应另增版本化迁移脚本，不能把 `CREATE TABLE IF NOT EXISTS` 当作破坏式升级。

### 3.2 `im_conversation` 会话表

主要字段：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | `BIGINT AUTO_INCREMENT` | 会话主键 |
| `user_a_id` / `user_b_id` | `BIGINT` | 较小/较大的平台用户 ID |
| `last_message_id` | `BIGINT` | 最后一条消息，可空 |
| `last_message_time` | `DATETIME(3)` | 最后消息时间，可空 |
| `user_a_unread_count` / `user_b_unread_count` | `INT UNSIGNED` | 双方各自未读数 |
| `status` | `CHAR(1)` | `0` 正常、`1` 关闭 |
| `del_flag` | `CHAR(1)` | `0` 正常、`2` 删除 |
| `create_time` / `update_time` | `DATETIME(3)` | 创建与更新时间 |

`uk_im_conversation_users(user_a_id,user_b_id)` 保证两个用户只有一个会话；业务层始终先按用户 ID 大小归一化，并使用 `INSERT ... ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(id)` 处理并发创建。

### 3.3 `im_message` 消息表

主要字段：

| 字段 | 类型 | 说明 |
| --- | --- | --- |
| `id` | `BIGINT AUTO_INCREMENT` | 消息 ID |
| `client_msg_id` | `VARCHAR(64)` | 客户端唯一 ID，用于断线重发去重 |
| `conversation_id` | `BIGINT` | 会话 ID |
| `sender_id` / `receiver_id` | `BIGINT` | 平台用户 ID |
| `content` | `VARCHAR(2000)` | 纯文字正文 |
| `msg_type` | `TINYINT` | 当前固定为 `1`（文字） |
| `msg_status` | `TINYINT` | `0` 已发送、`1` 已送达、`2` 已读 |
| `del_flag` | `CHAR(1)` | 逻辑删除标志 |
| `send_time` / `update_time` | `DATETIME(3)` | 发送与更新时间 |

已建立的关键索引：

- 唯一索引 `uk_im_message_sender_client(sender_id, client_msg_id)`；
- 会话索引 `idx_im_message_conversation(conversation_id)`；
- 收发双方索引 `idx_im_message_sender_receiver(sender_id, receiver_id)`；
- 时间索引 `idx_im_message_send_time(send_time)`；
- 会话状态索引 `idx_im_message_conversation_status(conversation_id, msg_status)`；
- 离线补发索引 `idx_im_message_receiver_status_time(receiver_id, msg_status, del_flag, send_time)`。

没有给跨库 `sys_user` 建外键：这是为了保持现有微服务/跨库边界，并与项目已有模块的做法一致。用户合法性在写入前从 `lxq-cloud.sys_user` 实时校验。

## 4. REST API

统一响应为现有项目 `R<T>`：

```json
{
  "code": 200,
  "msg": null,
  "data": {}
}
```

所有接口都要求 `Authorization: Bearer {JWT}`。分页参数会归一化，单页最大 100；消息正文去除首尾空白后必须非空，最长 2000 个 Java 字符。

| 方法 | 路径 | 参数/请求体 | 返回数据 |
| --- | --- | --- | --- |
| GET | `/api/im/users` | `keyword?`、`pageNum=1`、`pageSize=20` | `ImPageResult<ImUserVO>`，排除当前用户 |
| GET | `/api/im/conversations` | 无 | 当前用户会话列表，按最后消息时间倒序 |
| POST | `/api/im/conversation` | `{ "userId": 2 }` | 已存在或新建的唯一会话 |
| POST | `/api/im/message` | 见下方 | 持久化后的消息；也用于诊断/非 WebSocket 客户端 |
| GET | `/api/im/messages` | `conversationId`、`pageNum=1`、`pageSize=30` | 最新页消息，页内按时间升序 |
| GET | `/api/im/unread/count` | 无 | `{ total, conversations }` |
| PUT | `/api/im/messages/read` | `{ "conversationId": 1 }` | 已读回执及覆盖到的最大消息 ID |

发送请求：

```json
{
  "receiverId": 2,
  "content": "你好",
  "msgType": 1,
  "clientMsgId": "web-20260905-00000001"
}
```

`clientMsgId` 长度为 8～64，只允许字母、数字、点、下划线、冒号和连字符。同一发送者以相同 ID、相同正文重试时返回原消息且不重复增加未读；相同 ID 配不同接收者、正文或类型会被拒绝。

## 5. WebSocket

### 5.1 建连与认证

端点为 `/ws/chat`。浏览器不能为 WebSocket 自定义 `Authorization`，前端使用两个子协议建立连接：

```js
new WebSocket('/screen-api/ws/chat', ['lxq-im', token])
```

Gateway 只在路径严格等于 `/ws/chat` 且 `Upgrade: websocket` 时读取第二个子协议值，完成 JWT 签名和 Redis 登录会话校验；IM 服务的 `HandshakeInterceptor` 再校验一次。服务端只协商固定协议 `lxq-im`，不会回显 JWT，也不会把 JWT、消息正文写入业务日志。

### 5.2 客户端发送事件

心跳：

```json
{ "type": "heartbeat", "data": { "foreground": true } }
```

发送文字：

```json
{
  "type": "message",
  "data": {
    "receiverId": 2,
    "content": "你好",
    "msgType": 1,
    "clientMsgId": "7c88eb25-8819-4bce-9386-f80da60c9df9"
  }
}
```

标记已读：

```json
{
  "type": "read",
  "data": { "conversationId": 1 }
}
```

### 5.3 服务端事件

| `type` | `data` | 含义 |
| --- | --- | --- |
| `ready` | `{ userId, serverTime }` | 握手认证完成，可以发送业务消息 |
| `heartbeat_ack` | `{ serverTime }` | 心跳响应 |
| `message` | `ImMessageVO` | 新消息或上线后的离线消息 |
| `message_ack` | `ImMessageVO` | 当前连接发送成功确认 |
| `receipt` | `{ conversationId, messageId, status, time }` | 对端送达/已读回执 |
| `read_ack` | 同回执结构 | 当前连接标记已读确认 |
| `presence` | `{ userId, online, away }` | 在线状态变化 |
| `offline_sync_complete` | `{ delivered, hasMore }` | 本轮上线补发完成 |
| `error` | `{ code, message }` | 可展示的协议或业务错误 |

消息对象示例：

```json
{
  "msgId": 101,
  "clientMsgId": "7c88eb25-8819-4bce-9386-f80da60c9df9",
  "conversationId": 11,
  "senderId": 1,
  "receiverId": 2,
  "content": "你好",
  "msgType": 1,
  "status": 1,
  "sendTime": "2026-09-05 23:00:00.123"
}
```

前端每 25 秒发送心跳，75 秒未收到确认则主动断开；重连采用带随机抖动的指数退避，最大约 30 秒。未确认消息保留同一 `clientMsgId` 重发，由数据库唯一键防重。

## 6. 前端实现

### 6.1 页面与组件

- 路由页：`src/pages/ChatPage.vue`。
- 左侧：`ConversationSidebar.vue`，显示搜索、联系人、最近会话、头像、在线状态、最后消息、时间和未读数。
- 右侧：`ChatWindow.vue`，显示左右消息气泡、时间、发送中/失败/未读/已送达/已读，支持向上加载历史、Enter 发送、Shift+Enter 换行和自动滚动。
- 气泡：`MessageBubble.vue`，正文使用 Vue 文本插值和 `white-space: pre-wrap`，没有使用 `v-html`。
- 状态：`src/app/store/im.js`，集中管理连接、用户搜索、会话、按会话消息、分页、未读、在线状态、乐观发送、去重和回执。
- API：`src/entities/im/api.js`，复用现有 `authApi` 请求与响应拦截器。

桌面采用 330px 左栏加聊天区；小于 768px 时切换为会话列表/聊天窗口单页切换。颜色、圆角、阴影、字体和间距全部使用门户已有 CSS Token，没有引入新 UI 库。

### 6.2 门户入口

- `SiteHeader.vue` 的真实 `primaryNav` 已改为“发现 → 机会 → AI 助手 → 生活订阅 → 聊天”。
- 桌面导航和移动导航的聊天项显示 `99+` 封顶的未读徽标。
- 顶栏服务搜索可以搜索“聊天/消息/沟通/联系人/未读”。
- `UserCenter.vue` 在“邮件订阅”后加入“我的消息”，并显示相同总未读徽标。
- 登录后由根 `App.vue` 建立全局 WebSocket，因此用户不打开聊天页也能更新未读提醒；退出或会话失效时立即断开并清空聊天状态。

## 7. Redis、Gateway 与 Nginx

### 7.1 Redis

- 登录态继续使用现有 `login_tokens:{userKey}`。
- 每条连接独立记录 90 秒有效期。Redis 有序集合 `im:connections:<userId>` 记录连接，配套的 `:front` 集合记录前台有效期。Lua 原子更新各连接并聚合多端状态。
- 任一端在前台即显示在线。所有端都进入后台后保留 60 秒宽限，仍有连接时显示暂离。最后一端断开或超时后显示离线。旧客户端未上报前后台时按前台处理。跨站私聊按对端共享的在线状态显示，AI 按启用状态展示可用性。
- 前台聊天定期拉取会话校准，恢复连接时重新同步。请求发出后的实时状态比该次快照优先。置顶会话按置顶时间排在最前，其后优先显示在线私聊（含跨站私聊），再显示其他会话。各档按最后消息时间倒序，无消息时使用创建时间。断网时隐藏好友状态并暂停在线优先，重连后恢复。
- 跨实例事件使用 Pub/Sub channel `im:realtime:events`。
- 所用命令兼容当前开发机 Redis 3.2.100 和生产 Redis 7。

### 7.2 Gateway 路由

实际 Nacos 配置为：

```yaml
- id: lxq-modules-im-websocket
  uri: lb:ws://lxq-modules-im
  predicates:
    - Path=/ws/chat
- id: lxq-modules-im
  uri: lb://lxq-modules-im
  predicates:
    - Path=/api/im/**
```

两个路由均保留原路径，不使用 `StripPrefix`。

### 7.3 Nginx

`/screen-api/ws/chat` 使用独立精确匹配 location，转发到 Gateway `/ws/chat`，保留 `Upgrade`、`Connection` 和 `Sec-WebSocket-Protocol`，读写超时均为 3600 秒。普通 `/screen-api/` 仍走现有 API location。

## 8. 配置项

| 环境变量 | 必需性 | 用途 |
| --- | --- | --- |
| `SPRING_PROFILES_ACTIVE` | 生产必需 | `dev` / `prod` |
| `MYSQL_HOST` / `MYSQL_PORT` | 按环境 | 聊天数据库地址 |
| `MYSQL_USER` / `MYSQL_PASSWORD` | 必需 | 数据库凭据；仓库未新增明文密码 |
| `REDIS_HOST` / `REDIS_PORT` / `REDIS_PASSWORD` | 按环境 | 共享 Redis |
| `SPRING_CLOUD_NACOS_*_SERVER_ADDR` | 容器必需 | Nacos 地址 |
| `IM_ALLOWED_ORIGIN_PATTERNS` | 生产必需 | 允许的门户 Origin，多个值用英文逗号分隔 |

生产环境必须把 `IM_ALLOWED_ORIGIN_PATTERNS` 设置为真实 HTTPS 门户来源，例如 `https://portal.example.com`，不要保留 `*`。JWT 密钥完全复用现有认证体系，没有为聊天新增第二份密钥。

## 9. 本地启动

推荐顺序：

1. 启动 MySQL（当前开发端口 3307）、Redis（6379）和 Nacos（8848）。
2. 按 [单体应用部署与配置手册](./单体应用部署与配置手册.md) 应用 `sql/monomer/baseline/V040__initial_schema.sql` 与全部增量迁移。
3. 在 Git Bash 执行 `cd nacos-config && ./publish.sh dev`，发布共享、Gateway 和 IM 开发配置。
4. 构建所需服务：

   ```powershell
   mvn -pl lxq-gateway,lxq-auth,lxq-modules/lxq-modules-system,lxq-modules/lxq-modules-im -am package -DskipTests
   ```

5. 通过已有批处理依次启动 system、auth、Gateway，再设置数据库密码环境变量并启动 IM：

   ```powershell
   $env:MYSQL_PASSWORD = Read-Host 'MySQL password'
   .\bin\run-modules-im.bat
   ```

6. 启动门户：

   ```powershell
   cd lxq-cloud-screen-ui
   npm install
   npm run dev
   ```

7. 登录后访问门户 `/chat`。Vite 的 `/screen-api` 代理已启用 `ws: true`。

当前工作站 Maven 全局仓库路径配置异常时，可临时增加 `-Dmaven.repo.local=$env:USERPROFILE\.m2\repository`，不需要改项目 POM。

## 10. 单体生产部署

LXQ 的 IM 模块随 Java 应用和 Web 容器发布，在线状态及事件由 Compose 中的 Redis 提供。部署和数据迁移按 [Docker 部署手册](../deploy/lxq-dt/README.md) 执行。

上线验证使用生产 HTTPS/WSS。核对门户 `/chat`、登录后的 `/screen-api/api/im/users`、`wss://example.com/screen-api/ws/chat` 及真实附件。启用联邦时验证发现接口、公钥和一组测试消息的跨站收发。

## 11. 测试与验证结果

| 验证项 | 结果 |
| --- | --- |
| `lxq_chat.sql` 在本机 MySQL 8.4.4 连续执行两次 | 通过；第二次不破坏已有结构 |
| 表、字段、注释、唯一键、普通索引和 CHECK 约束核对 | 通过 |
| IM Maven 单元测试 | 7/7 通过，0 failure、0 error、0 skipped |
| Gateway + IM reactor 编译 | 通过 |
| IM Spring Boot 可执行 JAR 打包 | 通过 |
| `lxq-cloud-screen-ui` Vite 生产构建 | 通过，773 个模块完成转换 |
| Nacos dev 配置实际发布 | 16/16 成功，包含 Gateway 和 IM |
| IM 注册 Nacos、端口 9211、Actuator | `UP` |
| 无 Token 直连 IM REST | 业务码 401 |
| 无 Token 经 Gateway REST | 业务码 401 |
| 无 Token WebSocket 握手 | 拒绝 |
| 用户搜索、排除自己、会话双向唯一性、自聊拒绝、第三方历史越权拒绝 | 通过 |
| WebSocket ready、心跳、实时消息、送达回执 | 通过 |
| 未读 1 → 已读 0、发送者收到已读回执 | 通过 |
| 离线初始状态 0、上线自动补发、状态更新 1 | 通过 |
| 相同 `clientMsgId` 幂等、不同正文冲突拒绝 | 通过 |
| 同一用户两个 WebSocket 同时收到消息；关闭一个连接仍在线 | 通过 |
| 历史最新页按时间升序、3 条消息全部状态 2 | 通过 |
| 含 `<b>...</b>` 的正文按纯文本 UTF-8 原样保存 | 通过；数据库字节和 HTTP 原始字节均复核 |
| 连接关闭后双方在线状态 | 均为 false |
| `docker compose config --quiet` | 通过；仅有现有未设置业务变量警告 |
| `bash -n` 校验 `deploy.sh`、`package.sh`、`publish.sh` | 通过 |
| `git diff --check` | 通过；只有 Git 的 CRLF 提示，无空白错误 |

端到端联调使用当前开发环境已有的两个账号和一个第三方用户，经过临时端口 9399 的新版 Gateway 和 Nacos 负载均衡访问 IM 服务。测试生成的 3 条 `smoke-*` 消息和对应会话已精确删除；清理后 `lxq-chat` 为 0 会话、0 消息，与测试前一致。

Windows PowerShell 5.1 会把没有显式 charset 的 JSON 响应按旧编码展示；测试最终改为读取 HTTP 原始字节并按 UTF-8 解码，正文断言通过。浏览器 JSON/Axios 按 UTF-8 处理，不存在该显示问题。

## 12. 新增和修改文件清单

### 12.1 修改文件

```text
deploy-server/deploy.sh
deploy-server/docker-compose.yml
deploy-server/nacos-config/lxq-gateway-prod.yml
deploy-server/nginx/conf.d/default.conf
deploy-server/package.sh
lxq-cloud-screen-ui/src/App.vue
lxq-cloud-screen-ui/src/app/router/index.js
lxq-cloud-screen-ui/src/pages/UserCenter.vue
lxq-cloud-screen-ui/src/widgets/SiteHeader.vue
lxq-cloud-screen-ui/vite.config.js
lxq-gateway/src/main/java/com/lxq/gateway/filter/AuthFilter.java
lxq-modules/pom.xml
nacos-config/lxq-gateway-dev.yml
nacos-config/lxq-gateway-prod.yml
```

### 12.2 新增文件

```text
bin/run-modules-im.bat
deploy-server/modules/im/Dockerfile
deploy-server/nacos-config/lxq-modules-im-prod.yml
docs/im-development-deployment.md
lxq-cloud-screen-ui/src/app/store/im.js
lxq-cloud-screen-ui/src/entities/im/api.js
lxq-cloud-screen-ui/src/features/im/ChatWindow.vue
lxq-cloud-screen-ui/src/features/im/ConversationSidebar.vue
lxq-cloud-screen-ui/src/features/im/MessageBubble.vue
lxq-cloud-screen-ui/src/pages/ChatPage.vue
lxq-modules/lxq-modules-im/pom.xml
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/LxqModulesImApplication.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/config/ImRedisRealtimeConfig.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/config/ImWebSocketConfig.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/config/MybatisPlusConfig.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/controller/ImConversationController.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/controller/ImMessageController.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/controller/ImUserController.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/dto/CreateConversationRequest.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/dto/ReadMessagesRequest.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/dto/SendMessageRequest.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/entity/ImConversation.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/entity/ImMessage.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/event/ImMessageCreatedEvent.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/event/ImReceiptCreatedEvent.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/handler/ImExceptionHandler.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/mapper/ImConversationMapper.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/mapper/ImMessageMapper.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/mapper/ImUserMapper.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/realtime/ImMessageEventListener.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/realtime/ImPushEvent.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/realtime/ImRealtimePublisher.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/realtime/ImRedisSubscriber.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/service/ImConversationService.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/service/ImMessageService.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/service/ImOfflineMessageService.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/service/ImOnlineService.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/service/ImUserService.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/vo/ImConversationVO.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/vo/ImMessageVO.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/vo/ImPageResult.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/vo/ImPresenceVO.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/vo/ImReceiptVO.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/vo/ImUnreadVO.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/vo/ImUserVO.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/websocket/ImHandshakeInterceptor.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/websocket/ImSessionRegistry.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/websocket/ImSocketEnvelope.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/websocket/ImWebSocketAttributes.java
lxq-modules/lxq-modules-im/src/main/java/com/lxq/cloud/module/im/websocket/ImWebSocketHandler.java
lxq-modules/lxq-modules-im/src/main/resources/bootstrap.yml
lxq-modules/lxq-modules-im/src/main/resources/logback.xml
lxq-modules/lxq-modules-im/src/test/java/com/lxq/cloud/module/im/service/ImConversationServiceTest.java
lxq-modules/lxq-modules-im/src/test/java/com/lxq/cloud/module/im/service/ImMessageServiceTest.java
nacos-config/lxq-modules-im-dev.yml
nacos-config/lxq-modules-im-prod.yml
sql/monomer/baseline/V040__initial_schema.sql
```

## 13. 已知边界与后续扩展

- 本期按需求只支持一对一文字消息；图片、文件、语音、撤回、引用、表情和群聊尚未实现。
- 服务异常退出时无法执行断开回调，Redis 在线 key 最迟约 90 秒自动过期；正常关闭会立即离线。
- 单次上线补发设置了保护上限：200 条/批、最多 20 批；极端情况下剩余消息仍保留在数据库，历史查询可见，并会在下次建连继续补发。后续可改为游标任务队列。
- Redis Pub/Sub 不保存事件，故不能替代数据库；当前实现已经通过上线补发和会话/未读 REST 刷新做最终一致性补偿。
- 建表脚本不会擅自修改已有同名表。若目标环境已有自定义 `im_*` 表，应先对照本脚本做结构评审再部署。
- 当前已完成构建和协议级真实联调；上线前仍建议用目标域名、真实 TLS 证书和主流浏览器做一次桌面/移动端视觉验收与压力测试。

可优先扩展：消息游标分页、撤回与软删除、图片/文件对象存储、群聊、消息全文检索、敏感内容审计、端到端加密、推送通知、在线状态订阅优化，以及基于监控指标的 WebSocket 连接容量告警。
