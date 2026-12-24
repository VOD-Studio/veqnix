# LXQ 云门户 · 单体版

> 在线演示：[https://lxq.info](https://lxq.info)

[云门户 Android 工程](lxq-android/README.md) · [移动端发布与验收](docs/云门户Android发布与验收.md) · [App 登录与会话](docs/云门户App登录与会话验收.md)

LXQ 云门户把站内沟通、智能助手、社区和招聘服务放在一个站点。用户可以从发现页进入聊天、论坛、音乐和生活订阅。面试官从独立工作台处理职位和候选人，平台管理员在后台配置账号、角色、模型与业务权限。

门户、HR 工作台与管理后台由同一套 Vue 前端构建，认证和全部业务模块打包在单一 `monomer.jar` 中运行。基础运行依赖与主密钥通过环境变量注入，站点公开信息、SMTP 邮件、和风天气与群机器人能力亦可在管理后台 **「系统管理 → 站点与集成配置」** 热更新（敏感项以 AES-256-GCM 加密落库），仓库内不含任何真实凭据。

## 站点入口

| 入口 | 地址 | 能做什么 |
| --- | --- | --- |
| 发现与个人空间 | `/`、`/me` | 进入各项站点服务，管理个人资料和账户 |
| 聊天 | `/chat` | 联系好友和群成员，发送消息与附件，处理群协作 |
| 智能助手 | `/assistant` | 发起对话、查看流式回答，按配置从知识库检索资料 |
| 社区与生活 | `/forum`、`/music`、`/subscribe` | 阅读和发布帖子、收听站点歌单、管理邮件订阅 |
| 招聘 | `/jobs`、`/progress` | 浏览职位、投递简历、查询筛选进度 |
| HR 工作台 | `/hr` | 管理职位与筛选规则，打开候选人档案 |
| 管理后台 | `/admin` | 配置账号与权限、管理业务、查看日志和审计记录 |

## 站点能力

### 即时聊天、群协作和联邦

站内支持私聊、群聊、附件、贴纸、置顶与收藏。群成员可查看公告，使用任务和投票推进协作。聊天的历史和附件通过 HTTP 访问，新消息经 WebSocket 推送。

需要跨站沟通时，先在两个站点间建立互信，再使用联邦地址发起私聊或在群设置中邀请远端成员。跨站群聊可同步引用、编辑、回应等消息动作。群治理、投票和部分状态同步取决于站点设置及双方能力。在线状态按成员的跨站隐私设置处理。 [联邦部署说明](deploy/lxq-dt/README.md) · [功能更新记录](release/changelog.json)

### 智能助手和知识库

智能助手提供流式对话。运营人员在后台配置可用模型，并按权限维护知识库。导入文档后，应用处理索引和检索，对话可使用匹配内容补充回答。应用的 AI 服务还包含按配置开放的业务查询与工具调用。 [AI 模块与知识库代码](lxq-modules/lxq-modules-ai/)

### 社区、生活与互动

论坛承载帖子与评论，个人空间承载个人动态。用户可配置邮件订阅、浏览站点歌单，以及参加内置的在线游戏。模块代码按业务独立组织，游戏规则和联机协议可在仓库中查看。 [论坛模块](lxq-modules/lxq-modules-forum/) · [音乐模块](lxq-modules/lxq-modules-music/) · [游戏文档](docs/nms/GAME_ARCHITECTURE.md)

### 招聘和站点运营

候选人从职位页面发起投递，用进度入口查看筛选结果。面试官在 HR 工作台管理职位、规则和候选人档案。运营端覆盖角色、菜单、业务操作权限以及任务和审计记录。用户登录后可在个人空间查看站点更新日志。 [招聘产品设计](docs/简历筛选产品设计方案.md) · [站点更新记录](release/changelog.json)

## 架构与代码入口

```text
浏览器
  ├─ /          云门户
  ├─ /hr        HR 工作台
  └─ /admin     管理后台
       │
       ▼
  Nginx 或 Vite 开发代理 ─── 静态文件、API、WebSocket、附件
       │
       ▼
  monomer.jar :9299 ───────── 认证、系统、IM、AI、招聘、论坛等
       ├─ MySQL 8.4           业务数据和迁移记录
       ├─ Redis               登录会话和缓存
       └─ Kizuna              启用跨站联邦时使用
```

| 目录 | 职责 |
| --- | --- |
| [`lxq-monomer/`](lxq-monomer/) | Spring Boot 启动入口、环境配置及 JAR 打包 |
| [`lxq-monomer-ui/`](lxq-monomer-ui/README.md) | 门户、HR 工作台、管理后台、前端代理与测试 |
| [`lxq-auth/`](lxq-auth/) · [`lxq-common/`](lxq-common/) | 登录认证、会话和公共依赖 |
| [`lxq-modules/`](lxq-modules/) | 聊天、AI、招聘、论坛、音乐、游戏、邮件和系统管理 |
| [`sql/monomer/`](sql/monomer/) | 数据库基线、版本迁移及历史迁移记录 |
| [`deploy/dev/`](deploy/dev/) · [`deploy/lxq-dt/`](deploy/lxq-dt/README.md) | 开发依赖、生产服务配置、Nginx 与发布脚本 |
| [`release/`](release/) | 站点版本公告与 Android 发布清单 |

后端使用 Java 17、Spring Boot 3.5 与 Maven，前端使用 Vue 3、Vite、Pinia 和 Element Plus。单体业务库为 `monomer-lxq-cloud`。

## 一键部署

在 Linux Docker 主机上安装 Docker Engine 和 Compose 2.30 或更高版本，从仓库根目录以 root 执行。

~~~bash
bash deploy/lxq-dt/one-click.sh
~~~

默认 Web 入口为 `http://<部署主机局域网 IP>:8080/`。生产站点由现有 HTTPS 入口接入，数据库、Redis、Kizuna 控制端口和 Java API 均在内部服务网络。首次上线、已有数据迁入及发布目录配置见 [Docker 部署手册](deploy/lxq-dt/README.md)。

## 本地开发

### 1. 启动依赖并准备数据库

准备 JDK 17、Maven、Node.js 和 npm。可使用已有的开发 MySQL 与 Redis，也可从仓库根目录用 Compose 启动。默认开发端口为 MySQL `3307`、Redis `6379`。

```powershell
docker compose -f deploy/dev/docker-compose.yml up -d --wait
```

需要调整端口或镜像时，参照根目录 [`.env.example`](.env.example) 与 [开发环境变量模板](deploy/dev/.env.example)。首次使用空库时，按 [单体部署手册](docs/单体应用部署与配置手册.md) 应用基线和全部迁移，并初始化首个管理员。已有单体库沿用版本迁移流程，先确认目标数据库与环境相符。

### 2. 构建并运行后端

从仓库根目录执行，`-am` 会在同一轮构建中编译单体依赖的模块。

```powershell
mvn -pl lxq-monomer -am clean package -DskipTests
$env:SPRING_PROFILES_ACTIVE = 'dev'
java "-Dfile.encoding=UTF-8" -jar lxq-monomer/target/monomer.jar
```

后端默认监听 `9299`。应用启动后，可查询当前构建的版本接口。

```powershell
Invoke-RestMethod http://127.0.0.1:9299/system/release/version
```

### 3. 启动前端并验证入口

在另一个终端中从仓库根目录执行。

```powershell
cd lxq-monomer-ui
npm ci
npm run dev
```

打开本机 `http://localhost:80/`，端口以 Vite 输出为准。局域网设备通过开发机 IP 和该端口访问，同一 Web 入口负责页面、API 和经过代理的附件。依次打开门户、`/hr` 与 `/admin`，用对应角色核对登录与菜单，再检查聊天建连、消息推送和附件预览。涉及麦克风等安全上下文功能时，使用客户端信任的 HTTPS 地址。

### 常用验证命令

```powershell
# 仓库根目录：运行 IM 模块及其依赖的测试
mvn -pl lxq-modules/lxq-modules-im -am test

# lxq-monomer-ui 目录：运行前端测试和生产构建
npm run test:browser
npm run build:prod
```

## 发布、升级与回滚

1. 按 [版本发布流程](docs/版本发布流程.md) 准备 SemVer 版本，在 [站点更新记录](release/changelog.json) 填写用户可见的变化。
2. 构建配套的 `monomer.jar`、前端静态资源和 SQL 迁移，按 [Docker 部署手册](deploy/lxq-dt/README.md) 在目标主机通过 Compose 发布或使用 `one-click.sh` 从源码构建。
3. 发布后核对应用版本接口，从站点验证登录、WebSocket 和附件等依赖。用户可在个人空间核对更新日志。
4. 需要回滚时，使用 `deploy.sh --rollback [提交号]` 切换对应的应用和 Web 制品。数据库恢复请先备份并单独执行。

数据库、Redis 和后端服务保持在服务网络。生产 [Nginx 配置](deploy/lxq-dt/nginx-default.conf) 负责对外的页面、WebSocket、SSE 和附件路径。

| 现象 | 先核对 |
| --- | --- |
| 启动失败或提示缺表 | `dev` 配置是否生效，连接是否指向开发单体库，基线和迁移是否已执行 |
| 页面打开但 API 报错 | 实际访问的 Web 地址、API 前缀及 Compose 中 `app` 的状态 |
| 历史消息正常但收不到新消息 | WebSocket 请求路径与 Upgrade 转发，登录会话是否有效 |
| 聊天图片或附件无法预览 | 附件请求的实际 URL、`/statics/` 映射、文件存储与访问权限 |
| 跨站群邀请失败 | 两站的联邦配置与互信状态、目标地址和群联邦设置 |

## 致谢与免责声明

- 本项目后台基础架构与权限脚手架衍生自 [RuoYi-Cloud](https://github.com/yangzongzhuan/RuoYi-Cloud)（MIT License），跨站联邦边车集成 [Kizuna](deploy/lxq-dt/vendor/kizuna/)（MIT License），在此向相关开源社区致谢。
- `lxq-modules-music` 中的第三方音乐平台协议适配代码仅用于个人技术研究与合规自托管场景，请遵守对应平台的服务条款与版权规定，切勿用于商业用途或高频抓取。

## 许可证

本仓库采用 [MIT 许可证](LICENSE)。
