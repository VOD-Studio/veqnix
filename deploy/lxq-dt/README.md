# LXQ 单体 Docker 部署

Docker Compose 运行 Web、Java 应用、MySQL、Redis 和 Kizuna。源码构建、发布和回滚使用同一套服务配置。生产站点可由外层共享 HTTPS 入口转发，示例外部访问地址为 `https://example.com`。

## 一键部署

在 Linux 主机准备 Docker Engine、Compose 2.30 或更高版本、Git 和常用 Linux 工具（Bash、OpenSSL、tar、flock）。以下命令在仓库根目录以 root 执行，Maven 和 Node.js 构建都在 Docker 中运行。Compose 版本要求来自原样读取凭据环境文件的 `env_file.format: raw`。 [Docker Compose 环境文件](https://docs.docker.com/compose/how-tos/environment-variables/set-environment-variables/)

~~~bash
bash deploy/lxq-dt/one-click.sh
~~~

空环境由脚本准备配置、持久化目录和应用制品。脚本构建 Git 的当前提交，本地未提交改动需要先提交。空库首次登录前，按 [管理员初始化](../../docs/单体应用部署与配置手册.md#空库首次使用) 建立管理员。启动后，在同一局域网的另一台设备打开 `http://<部署主机局域网 IP>:8080/`，检查 `/admin`、`/hr` 及这三个入口使用的 API 和附件。默认 HTTP 地址取自部署机的主 IPv4，端口为 `8080`，用于局域网验收。启用需要安全上下文的浏览器能力、外部回调或跨站联邦时，使用客户端信任的 HTTPS。首次部署可设 `LXQ_PUBLIC_ORIGIN=https://你的域名`；Compose 采用该地址配置应用回调和 WebSocket Origin。

同一台主机上开第二套实例时，分别设置 `LXQ_PROJECT_NAME`、`LXQ_ROOT`、`LXQ_ETC` 和 `LXQ_WEB_PORT`，避免与已有项目、数据目录或端口重叠。

已有构建产物时，也可在服务器上使用同一个 `deploy/lxq-dt/deploy.sh` 入口发布。

## Android 分发与域名关联

`deploy.sh` 和 `one-click.sh` 为存量及新站点准备 `$LXQ_ROOT/data/downloads` 与 `$LXQ_ROOT/data/app-links`。Web 容器分别只读挂载到 `/srv/lxq/downloads` 和 `/srv/lxq/links`。首次启用要重建 Web 服务。两处数据独立备份，不能由前端发布同步或清空。缺少文件时下载和关联路径直接返回 404。

外层 HTTPS 入口原样转发下载与回跳路径，逐项检查 `/.well-known/assetlinks.json` 和 Kizuna 发现地址。已有权威关联需先确认归属并合并，禁止直接部署模板或调试指纹。授权请求的访问、错误和监控日志须脱敏。发布、暂停和恢复见 [Android 发布与验收](../../docs/云门户Android发布与验收.md)，OAuth 环境变量见 [App 登录与会话](../../docs/云门户App登录与会话验收.md)。

## 数据与网络

| 组件 | 持久化及访问方式 |
| --- | --- |
| Web | 局域网新实例的默认端口为 `8080`。线上从共享 HTTPS 入口接入。Nginx 提供三个页面入口、两个 API 前缀、WebSocket、SSE 和 `/statics/`。 |
| Java 应用 | 内部监听 `9299`。既有实例保留容器内 `/opt/lxq-dt` 工作目录和 `/opt/lxq-dt/data` 路径，保证简历、Offer、公开上传和受保护附件仍能按原路径读取。 |
| MySQL | MySQL 8.4 数据目录与应用制品独立。运行账号、迁移账号和 AI 只读账号各按用途配置。数据库只在服务网络开放。 |
| Redis | 持久化目录保留快照或 AOF。保留在线会话数据，检查新实例的数据库编号、认证和过期行为。 |
| Kizuna | 保留 SQLite、媒体及快照目录、适配密钥、公私钥与互信配置。`/.well-known/kizuna` 公开发现端点展示仍在使用的生产站点身份。 |

默认部署根目录为 `/opt/lxq-dt`，配置目录为 `/etc/lxq-dt`。Compose 用 `compose.env` 配置 Web 监听、站点地址和环境路径，应用从 `database.env`、`music.env`、`kizuna.env` 及可选的 `app.env` 加载凭据（`one-click.sh` 会自动生成强随机数据库密码、JWT、邮件与分享加密密钥）。文件内容为 `KEY=value`，按原值读取。如站点由宿主机共享 HTTPS 反向代理接入，可将 Web 端口绑定到内网回环或专用网桥地址。

数据库连接、应用身份签名、音乐凭据加密与播放签名等密钥由部署主机保存。既有实例应沿用当前值。更换 `MUSIC_CREDENTIAL_KEY` 会影响此前已绑定的网易云账号，日常发布延用现有密钥。数据库备份、密钥、私有附件和联邦状态仅供运维账号访问。

## QQ 登录

在 QQ 互联登记的生产回调示例为 `https://example.com/prod-api/auth/qq/callback`（也可使用 `/screen-api/auth/social/qq/callback` 路径）。请将 `SOCIAL_QQ_REDIRECT_URI` 设为 QQ 互联登记的完整 HTTPS 地址，域名须与门户一致。部署需包含 V080 数据库迁移，并配置可发验证码的邮件服务。 [QQ 互联回调地址规范](https://wiki.connect.qq.com/回调地址常见问题及修改方法/)

在应用的 `app.env` 配置 `SOCIAL_QQ_ENABLED=true`、`SOCIAL_QQ_CLIENT_ID`、`SOCIAL_QQ_CLIENT_SECRET`、`SOCIAL_QQ_PORTAL_ORIGIN`（站点 HTTPS 来源）与 `SOCIAL_QQ_REDIRECT_URI`（登记的完整地址）。AppSecret 由部署环境提供。QQ 开关默认关闭。QQ 首次授权会直接登录，用户可以在个人空间验证绑定邮箱后自愿设置密码，已有账号也可绑定 QQ。密码登录接受登录账号、已验证邮箱或唯一登记的手机号。忘记密码时通过已验证邮箱找回。解绑 QQ 或移除密码时必须保留可用的登录方式。

安卓版配置 `SOCIAL_QQ_ANDROID_CLIENT_ID`，与正式包编译时的 `release.QQ_ANDROID_APP_ID` 一致。网站应用的 ID 和密钥保持原值。账户安全页统一显示「QQ 绑定」。复用 V080，无新增表结构。

正式应用配置齐全后默认开启跨端互通。升级时检查 `app.env`，若原来显式设置 `SOCIAL_QQ_UNION_ENABLED=false`，改为 `true` 并重启后端。先更新后端再发布前端。回退时关闭跨端开关，保留现有 OpenID 登录。不要直接回滚到不认识内部身份行的旧服务。启用及验收步骤见[客户端登录与会话验收](../../docs/云门户App登录与会话验收.md)。

## Google 登录

在 Google Cloud Console 创建 OAuth 2.0 Web 客户端，将已获授权的重定向 URI 设为 `https://example.com/prod-api/auth/social/google/callback`（请换成你的实际域名及代理前缀 `/prod-api` 或 `/screen-api`）。[Google 要求回调地址完全匹配](https://developers.google.com/identity/protocols/oauth2/web-server)，包括协议、域名、端口、路径和末尾斜杠。本项目仅请求 `openid email profile`，测试用户限制见 [Google 受众说明](https://support.google.com/cloud/answer/15549945?hl=zh-Hans)。

品牌验证前，请用 Google Cloud 项目所有者或编辑者的账号在 Search Console 验证你的站点域名。在 [Google Auth Platform 品牌页](https://console.cloud.google.com/auth/branding) 填入首页 `https://example.com/`、隐私政策 `https://example.com/privacy` 和用户服务协议 `https://example.com/terms`，并核对运营者名称、联系邮箱和实际数据处理方式。

两份政策是独立静态页面，需同时发布前端产物和 Nginx 配置。发布后用匿名请求确认首页有政策链接，两个地址分别返回带有对应标题和正文的 HTML。若返回门户加载页，请检查反向代理的 SPA 回退规则。确认政策页面可访问后再申请品牌验证。

默认关闭。在部署环境的 `app.env` 填写以下配置，应用重建时生效。Client Secret 仅保存在部署环境，请勿提交至仓库。生产环境保持演示模式关闭。

```dotenv
SOCIAL_GOOGLE_ENABLED=true
SOCIAL_GOOGLE_CLIENT_ID=<Web 客户端 ID>
SOCIAL_GOOGLE_CLIENT_SECRET=<客户端密钥>
SOCIAL_GOOGLE_PORTAL_ORIGIN=https://example.com
SOCIAL_GOOGLE_REDIRECT_URI=https://example.com/prod-api/auth/social/google/callback
```

若服务器无法直连 Google，可在 `app.env` 设置 `SOCIAL_GOOGLE_PROXY_URL=http://lxq-google-proxy:7890`。留空时沿用默认网络。该配置仅作用于 Google 的令牌交换和用户资料请求，浏览器仍需自行访问 Google 授权页。代理地址不接受用户名、密码、路径或订阅链接。

生产机的独立代理容器 `lxq-google-proxy` 接入 `lxq-dt_front`，不发布宿主机端口。仅允许 CONNECT 到 `oauth2.googleapis.com:443` 和 `openidconnect.googleapis.com:443`，保留应用的 HTTPS 证书校验。主机 `/etc/lxq-dt/google-proxy/` 保存启动脚本和单节点配置，不自动更新订阅。节点凭据变更时更新该目录内的 `config.yaml`，重建代理容器后从应用容器复测。无令牌请求资料接口应返回 401，其他域名应被拒绝。勿把节点配置、订阅链接或客户端密钥打入发布包。

已绑定的用户授权后直接登录。未绑定的 Google 身份首次登录时会在允许注册的站点创建新账号，不按邮箱合并。已有账号请先登录，在个人空间的安全中心绑定 Google。自助解绑须验证当前密码，移除密码须保留已启用且已绑定的第三方登录。管理员可在用户管理详情中查看并解绑第三方账号，但须保留至少一种登录或找回方式。

复用 V080 的 `sys_user_social`，无需新增迁移。超过 64 个字符的客户端 ID 在数据库中按 SHA-256 十六进制摘要匹配，环境变量仍填写完整值。

## 模型出站代理

境内服务器通常无法直连 OpenAI 等境外模型端点。在应用的 `app.env` 设置 `AI_MODEL_PROXY_URL=http://lxq-google-proxy:7890` 并重建应用后，可在「AI助手 → 模型配置」里按模型打开「出站代理」开关。开关仅对文本对话、视觉多模态、向量三类生效，保存即热生效，「测试连接」同样走代理。留空时开关不可开启，所有模型直连。地址格式要求与 Google 登录代理相同，不合法时应用拒绝启动。

复用 `lxq-google-proxy` 时，须在其 CONNECT 白名单里放行对应的模型域名（例如 `api.openai.com:443`），并确认出口节点位于服务商支持的地区。OpenAI 不对中国大陆和香港提供访问，出口不满足时接口返回 403 `unsupported_country_region_territory`。生图、生视频、语音等媒体类型和联网搜索不经此代理。

模型若属于 OpenAI 的推理模型（o 系列、GPT-5 及后续），还需打开「推理模型」开关：请求改发 `max_completion_tokens`，不带温度与 top_p。未打开时，「测试连接」遇到这类报错会提示打开。

## 模型用量与余额

站点管理员在「AI助手 → 模型配置」查看数据，也可以在智能问答中询问“本月 GPT 花了多少钱”“DeepSeek 余额还有多少”。普通用户的个人统计保留原来的查询路径。

- V104 按北京时间汇总文本、视觉和机器人等经统一模型管理器返回的用量，含连接测试。历史回复仅回填总 Token，包含软删除记录。未返回用量、绕过管理器的服务、向量及媒体调用不计入。工具调用可能合并计数，缓存命中仅统计接口返回的明细。
- 同一 DeepSeek 密钥只查询一次，停用的配置也可查询。同一账号的不同密钥可能显示相同余额，切勿相加。账户数据缓存五分钟，手动刷新最小间隔五秒。查询失败不会记作零余额。
- 可选在服务器 app.env 设置 `OPENAI_ADMIN_KEY`，重建应用后查询该密钥所属组织本月 UTC 对话用量和全部费用。请核实组织归属，管理密钥不填进模型配置。实际预付余额在官方账单页查看。
- 站内预估按 2026-12-29 [DeepSeek Flash](https://api-docs.deepseek.com/zh-cn/quick_start/pricing/) 工作日高低峰和 [GPT-6.2 Sol](https://developers.openai.com/api/docs/models/gpt-6.2-sol) 标准档计算，节假日、缓存写入、工具及特殊模式可能导致偏差。人民币和美元分别统计，未定价的模型仅统计 Token。
- 低余额默认提醒线为人民币 2 元，月预算默认关闭。预算按本站可估价的当月记录判断，仅提醒。可在 app.env 中配置 `AI_USAGE_ALERT_EMAIL` 为获授权的管理员邮箱并重建应用，使用站点 SMTP 每小时检查，按日合并提醒，默认不发送邮件。

## 已有生产实例迁入

1. 锁定当前生产版本和配套数据库迁移，备份应用制品、MySQL、Redis、上传和简历等目录、Kizuna 状态、现有密钥及站点入口配置。记录迁移前业务表、行数、关键附件和 Kizuna 发现公钥。
2. `legacy-data.sh capture stage <绝对备份目录>` 可取得演练备份。在隔离环境用同一线上应用版本和恢复副本演练，隔离公网联邦和外发配置。`verify` 校验备份，`restore-files` 恢复到独立空目录，`restore-mysql` 和 `verify-mysql` 恢复和核对目标 Docker MySQL。
3. 切换时暂停旧实例写入，再用 `legacy-data.sh capture final <绝对备份目录>` 获取最终备份。迁入最终数据后只启动一个生产写入实例。共享 HTTPS 入口只调整 LXQ 的转发，核对其余站点仍正常。
4. 对比生产表、迁移台账和附件，并验证登录及权限、论坛、聊天、游戏、跨站联邦、AI 流、音乐和 HR 等使用路径。
5. 核对旧服务无依赖后再清理旧运行产物。保留经过恢复验证的备份。切换后已发生写入时，恢复旧应用需要继续使用当前数据，涉及数据库恢复时先保全切换后的写入。

## 发布与回滚

发布入口接受配套的 Jar、前端包和 SQL 迁移。迁移台账按 SHA-256 记录版本，已执行的 SQL 保持原样。发布快照位于 `/opt/lxq-dt/releases/<提交号>`，运行指针为 `current-release` 和 `previous-release`，日志为 `/opt/lxq-dt/DEPLOY.log`。

~~~bash
bash deploy/lxq-dt/deploy.sh --status
bash deploy/lxq-dt/deploy.sh --rollback
~~~

使用 `--rollback <提交号>` 切回一个已保留的发布。应用回滚继续使用当前持久化数据。数据库和有状态服务的恢复单独处理。

生产主机的固定运维入口为 `sudo /opt/lxq-dt/bin/deploy.sh --status`。同一路径的 `--rollback` 可启用上一套通过验收的应用制品。首次容器化只有一个成功发布版本时，数据库和原运行制品由迁移备份保护。已预备的制品在确认没有待恢复的发布后，可在主机用 `sudo /opt/lxq-dt/bin/deploy.sh --activate <提交号>` 重试已有快照，保留首次制品与数据库台账的关联。

### 单机蓝绿发布

后端发布时，`deploy.sh` 在 `app` 和 `app-green` 之间交替切换。平时只运行一个 Java 实例。`current-slot` 记录已验收的槽位。前端单独发布仍按原方式原子替换入口。请沿用发布脚本，直接运行 `docker compose up` 可能重建承载流量的实例，也不会执行后台任务接管。

1. 发布前检查活动槽位和内存。默认每个后端容器上限为 1408 MiB，可在 `compose.env` 设置 `LXQ_APP_MEMORY`。可用物理内存不足 900 MiB，或加上空闲交换区不足 1600 MiB 时中止更新。阈值是对当前小规格主机的初步保护，首次生产切换需观测峰值、交换和 API 延时。
2. 原实例继续提供服务。数据库迁移必须兼容新旧两版，删列、改名和长时间锁表操作请分期处理。两槽共用 Redis、上传目录和数据库。候选实例通过论坛查询、Redis、版本、登录签名配置检查后，才允许入口切换。
3. Nginx 测试新配置并平滑重载，通过容器内的 `127.0.0.1:9300/slot` 验证实际路由。再验证两套 API、首页和联邦发现，发布前端和公告。验收失败会切回仍在运行的旧实例。停止旧实例后才允许新实例接管 Quartz、Spring 定时任务和游戏房间恢复。旧实例退出到任务接管之间可能有短暂的调度延迟。
4. 正常 HTTP 请求可继续完成。Spring 优雅停机每阶段等待 30 秒，容器总宽限为 60 秒，超长的流式请求可能仍需重试。聊天和游戏使用 WebSocket 1012 通知客户端快速重连，原 TCP 连接不会迁移。首次升级时旧客户端和旧后端仍使用原有重连机制。

首次从旧架构上线请同时发布后端、前端和部署包。原 Web 容器保留挂载，脚本在其可写层更新 Nginx 主配置引用，不修改历史快照。新建 Web 容器直接挂载 `nginx/live`。Kizuna 模板的旧适配地址会迁移至仅容器网络可达的 `web:9299`，边车在首次迁移时会重建，跨站处理可能短暂停顿。自定义适配地址需要单独核对。应用以服务名在重载时解析，手工重建活动容器后若 IP 改变，需要重新验证并重载 Nginx。

正常验收失败时查看 `DEPLOY.log`。若进程中断并残留 `pending-release`，先检查 `--status`，再用 `--rollback` 恢复已验收的槽位。首次升级尚未安装新版固定入口时使用 `sudo /opt/lxq-dt/bin/rollout.sh --rollback`。回滚到不支持待机的历史 JAR 时，为避免重复执行任务，脚本会先停当前实例，期间会有中断。手工回滚和自动恢复都不撤销 SQL。

原生 Linux 主机上可执行以下隔离演练。使用真实 Nginx 和模拟业务响应，不连接生产服务，也不向宿主机映射端口。两种模式分别覆盖已有 Web 容器的单文件挂载与新部署的目录挂载。

~~~bash
docker pull nginx:1.27.5-alpine
sudo bash deploy/lxq-dt/tests/rolling-deploy.sh legacy
sudo bash deploy/lxq-dt/tests/rolling-deploy.sh managed
~~~

### 联邦配置

启用发布时，`kizuna.sh sync` 会把模板新增的媒体类型补进 `$LXQ_ROOT/kizuna/config/config-streaming.yaml`，只增不删，互信配置等现场改动保持原样。配置内容变化后，`deploy.sh` 会重建 Kizuna 容器。手工修改配置并需要立即生效时，重启 Compose 项目的 `kizuna` 服务容器。

跨站机器人功能清单、逐次审批、交还权限、受控自动守护（含 `member.invite`）与来源站点自定义身份徽标同步要求两端都升级边车。仓库内置 [Kizuna 0.4.1 正式版](https://github.com/VOD-Studio/kizuna/releases/tag/v0.4.1) 的 Linux amd64 和 arm64 离线包，运行 `bash deploy/lxq-dt/kizuna.sh verify` 核对两种架构的 SHA-256。切换前备份边车状态和 MySQL；与包含 V105 徽标及禁言原因迁移的应用一起升级。旧授权不会自动获得委托或自动守护权限，功能策略变化后要按新清单重新授权。要限制或关闭开放项，按[跨站群机器人](../../docs/跨站群机器人.md)在应用的 `app.env` 设置 `LXQ_IM_FEDERATION_BOT_FUNCTIONS_*`。

从站点入口检查当前后端版本和联邦身份。缺失的哈希静态资源应返回 `404`，页面深链接应加载 SPA。

~~~bash
curl -fsS https://example.com/screen-api/system/release/version
curl -fsS https://example.com/.well-known/kizuna
~~~

对端联邦节点可用自己的 `https://peer.example/.well-known/kizuna` 公开发现接口核对站点身份。验收消息、引用、撤回或媒体同步应使用有联邦权限的测试群，并核对收发两端。

## GitHub Actions 自动部署（Pull / 代理拉取）

`.github/workflows/ci-cd.yml` 的 `Deploy to Production` 作业默认采用 **Pull 拉取模式**：构建完成后通过 SSH 通知生产机并行拉取当前运行产生的 `backend-release`、`frontend-release`、`scripts-release` 制品并逐项做 SHA-256 校验，再调用 `deploy.sh`。

- 若生产机直连 GitHub 较慢，可在生产机建立仅监听本机回环的受限代理（白名单仅放行 `github.com`、`api.github.com`、`*.githubusercontent.com`、`*.blob.core.windows.net` 的 443 端口），并将代理地址写入宿主机 `/etc/lxq-dt/deploy-proxy.env`（例如 `DEPLOY_PROXY_URL=http://127.0.0.1:17890`，权限 `0600`），或在 GitHub 仓库变量中设置 `DEPLOY_PROXY_URL`。
- 若部署机无法访问 GitHub 且不使用代理，可在 GitHub 仓库变量中设置 `DEPLOY_TRANSFER_MODE=scp` 切回由 Runner 直接 `scp` 推送。
