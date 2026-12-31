# 云门户 App 登录与会话验收

适用于 lxq-monomer 的远程 HTTPS 门户和云门户 Android 客户端。网页、App 共用账号和 Redis 会话。App 的登录扩展只使用现有账号表和短期 Redis 键，无数据库迁移。

## 准备环境

1. 在测试环境配置现有 `SOCIAL_GOOGLE_ENABLED`、`SOCIAL_GOOGLE_CLIENT_ID`、`SOCIAL_GOOGLE_CLIENT_SECRET`、`SOCIAL_GOOGLE_REDIRECT_URI`、`SOCIAL_GOOGLE_PORTAL_ORIGIN`。如服务端需代理，单独配置 `SOCIAL_GOOGLE_PROXY_URL`。QQ 对应变量以 `SOCIAL_QQ_` 开头。凭据只进入服务端密钥配置，正式环境关闭两个 `DEMO` 选项。
2. `PORTAL_ORIGIN` 是客户端实际访问的 HTTPS 源，含非默认端口。服务商回调走同源、已核准的后端地址。Google 路径以 `/auth/social/google/callback` 结尾，QQ 兼容 `/auth/qq/callback` 和 `/auth/social/qq/callback`。保留已注册的 `/prod-api` 或 `/screen-api` 前缀。App Link 无需登记成服务商回调。
3. 测试域只关联 Debug 包和其签名证书，正式站点只关联已获准的正式包和证书。[Android App Links](https://developer.android.com/training/app-links/about) 要求验证域名与应用的关联。仅接管 `/app/oauth/callback` 授权回调和 `/app/qq-invite` 好友邀请。普通网站、下载地址和 OAuth 服务端回调仍由浏览器访问。
4. 入口反向代理保留请求 Origin，允许同源响应头 `X-LXQ-Session-Minutes`，禁止缓存认证响应。所有层的访问日志均应省略 OAuth 查询串、Referer、请求体、Cookie、Authorization、重定向 Location。内层 Nginx 使用无查询串的日志格式，外层代理、CDN 和 APM 需上线前逐项核对。授权失败时不要保存浏览器完整地址、网络包、Cookie 或桥消息正文。

## 会话期限与撤销

### 设备长期登录

安卓 WebView 完成 `cookiesChanged` 能力握手后，密码登录、第三方授权兑换、微信票据兑换和绑定登录会带上 `X-LXQ-Client: app` 和 `X-LXQ-Device-Session: v1`。请求头只选择协议，登录仍需原有的凭据验证。已签发的旧登录不会自动升级，下次正常登录启用设备授权。

- 每台设备的登录授权在 Redis 保留 180 天。服务端用 Secure、HttpOnly、SameSite=Strict、Path=/ 的 `__Host-lxq-device-…` Cookie 交付随机密钥，Redis 仅存摘要。网站必须使用同源 HTTPS，代理需透传 Set-Cookie 和设备协议头，不记录 Cookie、Authorization 或 X-LXQ-Session-Id。
- 页面仍通过 `Admin-Token` 使用 12 小时有效的访问令牌。该 Cookie 的保存期覆盖 180 天，以便冷启动时定位设备。过期令牌不能访问业务接口。原生层只接收写盘通知，localStorage 不保存凭据。
- 启动、回前台、发请求和前台定时检查时，剩余不足 30 分钟则合并请求 `POST /auth/device/renew`。设备续签需要匹配的受保护 Cookie、有效服务端会话和仍可用的账号。成功后轮换设备密钥并顺延 180 天，上一枚摘要保留 120 秒以处理丢包。网络失败保留本地状态，设备授权被拒绝才清除登录。过期的聊天和游戏连接按可重连状态关闭。
- 主动退出请求 `POST /auth/device/revoke` 并撤销访问会话。离线退出仍清除本地登录入口，无法确认远端撤销时可在其他设备的账户安全页撤销。改密和远程退出删除主会话，续签仅能更新仍存在的记录。
- 发布时先更新服务端，再更新门户。实例共用 Redis 和稳定的 JWT 签名配置。保留 Redis 数据以支持服务重启，清空登录缓存会导致重新登录。

### 网页和过渡版本

网页保持会话级 Cookie 和 720 分钟服务端有效期，剩余 120 分钟内的已鉴权请求可续期。只传 `X-LXQ-Client: app` 的旧协议使用 30 天会话，满一天使用时续签。未声明客户端的旧 WebView 仍使用 720 分钟。兼容路径通过 `X-LXQ-Session-Minutes` 同步有效期。

`GET /auth/sessions` 返回本人的登录设备，`DELETE /auth/sessions/{id}` 让一台设备退出，`DELETE /auth/sessions` 让其他设备全部退出，并立即关闭它们的实时连接。返回的 id 是会话摘要，不能用来登录。修改、找回、移除密码以及管理员重置密码都会让所有设备退出。

## 授权与绑定

[Google OAuth 政策](https://developers.google.com/identity/protocols/oauth2/policies) 要求在安全浏览器授权。Google 和「QQ 网页登录」由系统浏览器完成授权，QQ 网站应用在客户端发起时使用移动版授权页。普通网页保持原有跳转和网页票据流程，App 缺少 `oauth` 能力时提示升级。微信入口继续隐藏，保留旧接口与数据。首次登录沿用资料引导，邮箱与密码在账户安全页按现有规则设置，无新增强制绑邮箱限制。

### 启用手机 QQ（Android 1.4.0 起可选）

1. 在 QQ 互联申请移动应用，登记正式包名 `com.lxq.yunmenhu` 和现有正式签名。用 `apksigner verify --print-certs` 在已发布的正式 APK 上核对证书 MD5。测试包 `com.lxq.yunmenhu.debug` 单独登记，不能套用网站应用或正式包的配置。
2. 保留已启用的正式 QQ 网站应用。服务端 `SOCIAL_QQ_ANDROID_CLIENT_ID` 填移动应用 App ID。可在审核期间预配置，腾讯审核通过前授权可能失败，请使用 QQ 网页登录。在 `lxq-android/local.properties` 中设置同一个 `release.QQ_ANDROID_APP_ID`（测试用 `debug.QQ_ANDROID_APP_ID`），将 `qqSdkJar` 指向 QQ 互联 Android SDK 3.5.20 的官方 lite JAR。构建时校验摘要。不要提交 JAR、密钥或本机配置。未设置移动 ID 的版本不会打包腾讯 SDK。
3. 仅在服务端开启、客户端含 SDK、手机 QQ 已安装且启用时展示原生入口。客户端核对服务端返回的 App ID，用户同意后才初始化 SDK。`qqandroid` 事务有效 5 分钟，原生将凭据和校验值经 HTTPS 直接提交 `/screen-api/auth/social/app/qq-native`。服务端核验事务、校验值、腾讯返回的应用号及 OpenID，随后沿用 90 秒交接码兑换。页面不接触 QQ 访问令牌。
4. 「我的 → 账户安全」只显示一个「QQ 绑定」。跨端开启且手机支持时优先调用手机 QQ 授权，其余情况用网站应用授权。登录页优先展示原生入口，取消、失败或未找到匹配账号时展示备用「QQ 网页登录」。未安装 QQ 时直接显示网页入口。手机 QQ 登录没有匹配时不自动注册。

### QQ 邀请上线

- 新邀请链接为同源 `/app/qq-invite?user=发起人ID`。先上线兼容此地址的网页，再更新后端及 APK。已安装且关联生效的安卓设备直接进入发起人会话。QQ 内置浏览器拦截时可点「打开云门户 App」、在系统浏览器打开或继续使用网页版。桌面与 iOS 进入网页版。旧的 `/chat?user=` 保持网页路由。
- 网页优先用系统分享，目标由用户选择。无此能力时提供复制链接及 QQ 网页分享。普通卡片不返回 OpenID。安卓原生层在用户同意后通过当前会话发起定向查询，检查同一移动应用号、离线状态、来自目标用户的有效私信和双方绑定。没有符合条件的记录时仍可普通分享。
- 按[腾讯定向好友分享说明](https://wiki.connect.qq.com/定向好友分享/)用开关已生效的账号验收。分别核对好友预览、非好友回退一次、取消不重试、账号不一致、旧版 QQ 普通选人。成功回调不能证明跳过了选人页。冷启动、热启动和未登录回跳均应定位到发起人。

### QQ 网页与 App 统一绑定

按 [QQ 互联 UnionID 说明](https://wiki.connect.qq.com/unionid介绍/) 核对权限。网站应用与安卓应用的 App ID（分别配置在 `SOCIAL_QQ_CLIENT_ID` 与 `SOCIAL_QQ_ANDROID_CLIENT_ID`）均须正确配置并开通 UnionID。开关由后端读取，修改后重启后端，已有原生授权能力的客户端无需改包。开关只对正式应用生效。

| 阶段 | `SOCIAL_QQ_WEB_UNION_ENABLED` | `SOCIAL_QQ_UNION_ENABLED` | 验收 |
| --- | --- | --- | --- |
| 关闭互通 | false | false | 仅按各应用原有 OpenID 登录，不请求 UnionID。新绑定使用网站授权。 |
| 网站先行 | true | false | 网站 QQ 登录、注册及绑定记录 UnionID。手机端不请求 UnionID，也不通过它登录。 |
| 两端互通（默认） | 任意 | true | 网页或 App 绑定一次后，在另一端用同一个 QQ 登录，确认返回同一云门户用户。旧环境显式配置的 false 会覆盖默认值。 |

服务端请求 `oauth2.0/me` 时附加 `unionid=1`，核对来源应用和 OpenID。`100048` 时重试基础身份接口。已请求但未获得有效 UnionID 时，仅允许已知 OpenID 登录，不新建账号或新增绑定。客户端传来的标识不参与匹配。`sys_user_social` 中的 `qqunion` 只用于内部查找，按网站和安卓的应用 ID 对隔离，不出现在管理员列表或授权响应中。日志和验收记录不保存用户标识、令牌或密钥。

- 老用户用原先绑定的 QQ 渠道登录一次，系统自动补齐标识。密码登录无法补齐。仅绑定过手机 QQ 的老账号应先用手机 QQ 登录，再使用网站，防止网站把尚无法识别的 QQ 当作新用户。上线前检查这类账号的数量。
- 双向验收分别从已绑定网站的账号和已绑定手机的账号开始。在另一端用同一 QQ 登录，核对用户 ID、历史聊天和资料不变。换一个 QQ 不应进入该账号。已分别绑定两端的旧账号沿用各自登录方式，不自动判定两者相同。身份指向不同用户时停止关联，不按昵称、头像或邮箱合并。
- 用户先设置密码再解绑，管理员代解绑也要保留可用登录方式。两条路径都应清除该用户的网页、手机和跨端关联，旧登录票据不能恢复绑定。关闭互通开关后，已保存的各端 OpenID 可继续使用，解绑仍清理全部关联。
- 本地数据库回归使用独立的本机 MySQL 测试库 `qq_union_test`。为测试进程设置 `QQ_TEST_MYSQL_PORT`、`QQ_TEST_MYSQL_USER`、`QQ_TEST_MYSQL_PASSWORD` 后运行 `QqUnionMySqlTest`，每个用例仅使用连接级临时表。未设置测试端口时自动跳过。

### 系统浏览器授权流程

| 步骤 | 操作与校验 |
| --- | --- |
| 发起 | 原生 `oauthStart` 接收 provider 与 mode，限 google、qq 和 login、bind。在内存生成 32 字节随机校验值，按 [RFC 7636 S256](https://www.rfc-editor.org/rfc/rfc7636) 返回 challenge。此校验仅用于 App 和门户的交接。 |
| 创建 | Vue 同源 POST `/screen-api/auth/social/app/login` 或 `/screen-api/auth/social/app/bind`。校验配置开关及完整来源。绑定要求现有会话，展示当前账号，有密码时校验当前密码。Redis 暂存事务 60 秒。 |
| 浏览器授权 | `oauthOpen` 只传事务号。原生拼接固定的 `/screen-api/auth/social/app/start`。原子消费事务后签发 5 分钟 state 与独立 `__Host-lxq_app_state` Cookie。该 Cookie 为 Secure、HttpOnly、SameSite=Lax、Path=/，不设 Domain，遵循 [Host Cookie 规则](https://developer.mozilla.org/en-US/docs/Web/HTTP/Reference/Headers/Set-Cookie#cookie_prefixes)。网页仍使用 lxq_social_state。 |
| 回调 | 按 provider、浏览器 Cookie、state 原子消费。服务端向原 provider 换取身份，并核对 provider 与 clientId。App 回调阶段仅暂存身份，取消和失败仅保存固定错误标识。90 秒交接码放在 `/app/oauth/callback#code=…&transaction=…`，不携带第三方授权码、密码或 Token。 |
| 接回 | 原生验证唯一回跳路径和正在等待的事务号，仅投递一次。Vue 再核对用户、事务、操作与 provider。以 JSON POST 同源 `/screen-api/auth/social/app/login/exchange` 或 `/screen-api/auth/social/app/bind/exchange`。明文 verifier 仅用于这次校验。 |
| 兑换 | 服务端校验发起者证明、操作、事务、来源与服务商。绑定再次核对 userId、原会话标识和有效性。交接码使用现有 Redis 原子读删，单个请求成功后才能继续。登录沿用注册和校验账号、签发会话的逻辑。绑定沿用加锁后的密码哈希校验，仅返回绑定结果。 |
| 失败与重试 | 原生和页面最长等 7 分钟，取消、切换账号、离开页面时清理等待。进程丢失后需要重新授权。关联失败时独立 HTML 立即清除 URL 参数，完整回执仅在页面内存保留最多 90 秒，可点「返回云门户」尝试唤起指定包。刷新或离开后失效。页面无外部脚本，不执行登录或二次兑换。 |

## 隔离回归

在 Windows、JDK 17 和 Maven 环境中，从仓库根目录执行。依赖需按前端锁文件安装，Playwright 需本地 Chromium。

~~~powershell
mvn test -pl lxq-monomer -am "-Dtest=SocialLoginServiceSecurityTest,AccountExposureTest,PhoneSignInTest,QqCallbackTest,*Login*Test,*Social*Test,*Authentication*Test,*Security*Test,*Credential*Test" "-Dsurefire.failIfNoSpecifiedTests=false"
Set-Location lxq-monomer-ui
node --test --test-concurrency=1 tests/app-login.browser.test.mjs tests/account-security.browser.test.mjs tests/social-signup.test.mjs
~~~

- Spring 测试通过控制器和服务接口，使用隔离 Redis 与服务商替身验证错误来源、换号、过期、取消、重复兑换、密码校验、错误 verifier、浏览器隔离和续期边界。现有 Google provider 用例使用环回地址的本地服务。
- 浏览器使用无头 Chromium、测试账号与模拟 Android 消息。校验 Cookie 属性、页面重载、续期、断网、撤销、退出、首次资料引导、绑定、旧客户端提示、微信入口隐藏、浏览器兜底和普通网页行为。站点本地回环测试不代表手机 HTTPS 信任或物理设备重启结果。

## 真机及上线前验收

下表保留给具备可信测试域、已关联 Debug 签名及服务商测试账号的环境。以上自动化不能代替真机验收。仅记录测试账号编号、操作、预期与结果，并脱敏截图。

| 场景 | 操作和预期 |
| --- | --- |
| 域名验证 | 从第二节点确认 `/.well-known/assetlinks.json` 匿名 HTTPS 返回 200 和 JSON。设备验证后，仅授权回调和好友邀请两条路径唤起本包。禁用关联时，授权回调显示静态指引，邀请页仍可进入网页版。 |
| 三种方式 | 密码、Google、QQ 分别新登录，后台恢复、进程回收冷启、系统重启、同签名更高版本覆盖安装，确认服务端有效时恢复对应账号。令牌失效后重新登录。 |
| 账号安全 | 用新账号完成资料引导、绑定邮箱和设置密码。分别绑定、解绑 QQ 与 Google，核对原账号不变。切换账号或改密后旧回跳失败。 |
| 恢复 | 拒绝或取消授权、等待超时、浏览器中断、断网后重试。分别测试正常续期、临界撤销、退出后冷启、切换账号后迟到的接口及旧连接。 |
| 发布与回滚 | 先发布兼容后端和回调页，再验客户端。回滚保留原网页登录、第三方注册回调和已有账号数据。未完成的 App 授权从登录页重新发起，不能复用旧交接码。 |
