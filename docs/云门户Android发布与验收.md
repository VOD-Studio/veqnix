# 云门户 Android 发布与验收

正式包名为 `com.lxq.yunmenhu`，Debug 单独使用 `.debug` 后缀。两个版本的登录数据、更新源和域名关联分别管理。从测试版切换到正式版需要重新登录。首个正式版本为 1.3.1（7），支持查看后台接收记录、退到后台时提前安排补收和联网恢复重连。后续发布前须核对历史发布记录、最高 versionCode 和原签名证书，沿用原身份并增加版本号。

## 1. 模块与兼容范围

| 位置 | 职责 |
| --- | --- |
| [Android 工程](../lxq-android/) | Kotlin、AndroidX WebKit、图标、原生错误页、系统栏与输入法、来源限制、文件选择和录音、更新检查。入口为 MainActivity、Portal、Engine、Startup。 |
| [门户布局](../lxq-monomer-ui/src/screen/app/layouts/SiteLayout.vue)、SiteHeader、mobileNav、usePortalViewport | 767px 内固定首页、论坛、聊天、游戏、我的。智能助手保留在首页和更多服务。会话、编辑、播放器、键盘按状态避让。网页侧管理安全区和 visualViewport，离开时还原 viewport。Android 1.8.1 起，门户通过 statusBar 能力接管顶部安全区，背景铺满，控件避开状态栏和挖孔。原生仍扣除左右、底部和输入法高度。旧网页和旧客户端继续由原生扣除全部安全区。管理和 HR 保留独立布局。 |
| [功能组件](../lxq-monomer-ui/src/screen/features/)、pages 与 App.vue | 首页宫格和更多服务、登录、机会投递、简历、进度、论坛编辑、聊天与群组、AI 抽屉、音乐和牌桌布局。沿用业务路由、WS、SSE 与鉴权。恢复前台合并补拉会话、通知及邀请，换号清理旧连接和挂载实例。 |
| [native.js](../lxq-monomer-ui/src/screen/shared/native.js)、nativeFiles、permission.js 和 router | UA 仅控制展示。协议 1 握手逐项判断能力，返回事件只消费一次。App 阻止工作台、下载推广、接口和上传文件作为门户顶层页面。旧网页检查挂载，旧 APK 缺能力时回到安全网页行为或提示升级。 |
| [授权与会话](云门户App登录与会话验收.md) | SocialAuthController、SocialLoginService、RedisService、TokenService、appAuth、auth store 和 token/request。保留网页回调，增加独立 App 事务、一次性交接和续期头，无新表。 |
| [发布配置](../lxq-monomer-ui/src/screen/shared/config/appDownload.js)、DownloadEntry、DownloadCard、PortalDownload | 匿名 /download 与弹窗共用最新清单、固定和稳定文件 HEAD 校验。二维码默认指向 `${VITE_SITE_ORIGIN}/download`，构建时 VITE_APP_QR_TARGET=apk 仅改变二维码。二维码本地生成，未发布禁用安装和直链复制。 |
| [App 记录](../release/android.json)、[发布脚本](../scripts/publish-android.ps1)、[服务端发布脚本](../deploy/lxq-dt/publish-android.sh)、[记录生成](../scripts/android-release-record.mjs)、[关联脚本](../scripts/new-android-links.ps1)、[验收脚本](../scripts/verify-android-download.mjs) | 与网站版本独立。本机发布用 android-artifact.ps1，流水线发布在服务器上按同样规则校验；两者共用包名、可调试标志、SDK、签名和摘要检查。 |
| [部署目录](../deploy/lxq-dt/) | one-click.sh 和 deploy.sh 创建目录，compose.yml 给 Web 只读挂载，nginx-default.conf 精确托管关联、回跳和下载。nginx-kizuna.locations 和网页发布清理范围保持原样。 |

门户从远程 HTTPS 加载，普通 Vue 业务改动随站点发布。修改 Manifest、原生桥、系统权限、兼容门槛、图标或升级逻辑需重新发包。API 24 是系统下限，已知内核版本下限为 111，另做 AndroidX 来源限制和实际 Web API 探测。旧内核缺少模块、视口或消息能力时只转译 JS 无法补齐安全条件。保留 API 24 以允许装有新内核的旧设备使用，111 边界待实测。不能用系统版本推算内核。失败页支持重试、系统或厂商更新提示及外部浏览器。API 26 起渲染进程退出只允许安全页面路径重建一次，API 24/25 依赖启动超时和下次启动。

1.4.0 起在手机聊天中点「＋ → 相册」打开原生相册，此时才申请照片和视频权限。可只授权部分照片，也可拒绝后点「添加」使用系统选择器。网页和旧客户端通过系统选取后在聊天面板确认。拍照使用临时 content URI。麦克风只在可信页面发起录音时请求。私有附件沿用已有带鉴权的 Blob 请求，文件名、扩展名、响应类型、大小和错误内容先校验。聊天上限 50 MiB，简历上限 10 MiB。桥按 96 KiB 分块发送，使用系统文件选择器保存，不传下载地址或令牌。Web 仍会先取得完整 Blob，原生不缓存整份文件。App 简历需保存后在系统应用中打开。

回归时分别验证浅色和深色、首格触控、相册筛选、半屏与全屏、预览、取消、原图、超过 9 项时的提示。按图片、视频、图片的顺序勾选，默认按原序逐条发送。勾选「发送后合并展示」后，每项仍有独立消息 ID。额外勾选「按类型分组」时两张照片相邻，视频单发。展开后长按第二张图引用，核对缩略图和原消息定位。1.4.1 起原生相册提供两种选项，1.4.0 多图由网页补充确认。取消时不上传，上传过程中切换聊天时不误发到其他会话。使用 320 像素宽度检查长文本、群任务按钮和展开图集，消息区应只能纵向滚动。检查图片、视频封面统一取景，播放后恢复原比例，结束时收起播放控制条。

## 2. 本地准备与测试

Windows PowerShell 7.2+，JDK 17，Node 22+。Android 工具安装、模拟器与 Wrapper 见 [Android README](../lxq-android/README.md)。使用 Android SDK，Gradle 8.14.3、AGP 8.13.2、Kotlin 2.2.21、compileSdk 36、targetSdk 35、Build Tools 35.0.0。Debug 仅配置所有者控制的独立测试 HTTPS 源，必要时通过 testCa 指定测试 CA 的公开证书。Release 通过 `releaseOrigin` 配置正式站点源（如 `https://example.com`）。

~~~powershell
# 仓库根目录。指定可信测试域，设备只连接获准的测试实例
$env:ANDROID_HOME = '<你的 Android SDK 路径>'
$env:Path = "$env:ANDROID_HOME\platform-tools;$env:Path"
adb devices -l
Push-Location lxq-monomer-ui
npm ci
npm run build:prod
npm run release:check
npm run test:browser -- --test-concurrency=2
Pop-Location
Push-Location lxq-android
.\gradlew.bat --version
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
.\gradlew.bat assembleRelease
.\gradlew.bat connectedDebugAndroidTest
Pop-Location
~~~

运行 [登录文档](云门户App登录与会话验收.md) 中的 Maven 测试。浏览器可单独运行 `node --test --test-concurrency=1 tests/mobile-portal.browser.test.mjs tests/download.test.mjs tests/native-portal.test.mjs tests/app-files.test.mjs tests/app-login.browser.test.mjs`。需要保留页面矩阵和截图时预建空目录并设置 `LXQ_MOBILE_SCREENSHOTS`。用无头浏览器、隔离账号和非生产数据。内核版本可用 `adb shell dumpsys webviewupdate` 检查。代理只给其他节点开放 Web 入口。

## 3. 首次正式签名与域名准备

以下操作均需另获正式授权。密钥所有者核对已有安装包的历史证书 SHA-256、签名别名、加密备份及恢复演练。若未拿到原密钥或指纹不符，停止发布。不要从本次待发布文件反推可信指纹。证书 SHA-256 确认签名身份，文件 SHA-256 对应本次具体安装包。

1. 在受控签名机上可对 unsigned 包先运行 zipalign，再用 apksigner 签署，口令由凭据管理器临时提供。也可用 [signing.properties.example](../lxq-android/signing.properties.example) 配置本机忽略的 signing.properties，按下方示例构建。避免命令行明文密码、上传构建扫描、记录环境变量或发布整个输出目录。私钥和口令只留在受控签名机与加密备份中。
2. 更新 app/build.gradle 的 versionCode、versionName，追加 release/android.json 同编号条目。保留旧记录。调整兼容门槛时同步 Engine、启动提示、APK、清单和校验脚本。构建后使用 [apksigner](https://developer.android.com/tools/apksigner) 核验。
3. 核对外层 HTTPS 入口的 `/.well-known/assetlinks.json` 归属。已有托管时下载并在本地审查现有 JSON，合并后仅保留一处权威文件。若内层负责，外层透传该精确路径、/app/oauth/callback、/download、/downloads/、站点 API 和静态资源。禁止拦截整个 .well-known。OAuth 访问日志不得含查询、Referer、凭据和重定向内容，另核查错误日志、网关与监控。配置名称和服务商回调详见登录文档。

~~~powershell
# 必须先由所有者设置 ANDROID_HOME、LXQ_ANDROID_CERT_SHA256、LXQ_LINKS_WORKFILE
Push-Location lxq-android
.\gradlew.bat assembleRelease
if ($LASTEXITCODE) { throw 'Release 构建失败' }
Pop-Location
$apk = (Get-Item .\lxq-android\app\build\outputs\apk\release\app-release.apk -ErrorAction Stop).FullName
$tools = "$env:ANDROID_HOME\build-tools\35.0.0"
& "$tools\apksigner.bat" verify --verbose --print-certs $apk
if ($LASTEXITCODE) { throw '签名无效' }
$identity = @{ ExpectedCertificate=$env:LXQ_ANDROID_CERT_SHA256; BuildTools=$tools }
$publish = '.\scripts\publish-android.ps1'
& $publish @identity -Action Check -Apk $apk
& $publish @identity -Action Stage -Apk $apk
& .\scripts\new-android-links.ps1 @identity -Apk $apk -Output $env:LXQ_LINKS_WORKFILE
~~~

Stage 仅写本机临时目录 yunmenhu-stage，保留历史并拒绝重复编号。关联工作文件指向上述已有 JSON 的本地副本，首次无旧文件时使用空目录下的 assetlinks.json。脚本保留其他应用声明，拒绝测试和正式混用；同包不同签名先核实轮换。仅供结构说明的 [模板](../deploy/lxq-dt/assetlinks.template.json) 含占位符，严禁直接挂载。Debug 另用 `-DebugPackage`、测试证书、Debug APK 和 assetlinks.debug.json，核对后仅在测试站以 assetlinks.json 提供。域名使用受信 HTTPS 标准端口，匿名 200 JSON，不重定向，缺文件真实 404。

### 3.1 在 CI 中构建并发布

[ci-cd.yml](../.github/workflows/ci-cd.yml) 为统一全栈与 Android 流水线。改动 `lxq-android/` 或 `release/android.json` 时，自动核对发布记录、运行单元测试和 lint，并构建测试版 APK（`android-debug` 制品，保留 7 天）。测试站点由仓库变量 `ANDROID_TEST_ORIGIN` 指定，留空时安装后只显示未配置提示。测试版每次使用不同的调试签名，覆盖安装前需先卸载旧的测试版。

正式签名与发布支持手动触发（Actions → CI / CD → Run workflow，在 `scenario` 中选择 `app-signed-only`、`app-release`、`app-hotfix`、`full-all`、`backend-and-app` 或 `frontend-and-app`），也可在推送至 `main` 的提交信息中附带 `[deploy:app]`、`[deploy:app-hotfix]`、`[deploy:all]` 等指令触发。首次使用前由密钥所有者在仓库 Settings → Environments 新建 `android-release`，可设置 Required reviewers，只允许 `main` 分支，再填写：

| 类型 | 名称 | 内容 |
| --- | --- | --- |
| Secret | `ANDROID_KEYSTORE_BASE64` | 原签名密钥库文件的 Base64 |
| Secret | `ANDROID_KEYSTORE_PASSWORD`、`ANDROID_KEY_ALIAS`、`ANDROID_KEY_PASSWORD` | 与 signing.properties 对应 |
| Variable | `ANDROID_CERT_SHA256` | 已核实的签名证书 SHA-256，不从待发布文件反推 |
| Variable | `ANDROID_QQ_APP_ID` | 与后端 `SOCIAL_QQ_ANDROID_CLIENT_ID` 一致 |
| Variable | `ANDROID_QQ_SDK_URL` | QQ 互联 Android 3.5.20 官方 SDK 下载包的 HTTPS 地址（zip 内含 lite.jar，或直接的 jar），构建时核对 SHA-256。官方包：`https://tangram-1251316161.file.myqcloud.com/files/20261124/3e6a2af1515c450a0fc74d3813564db8.zip` |
| Variable | `VITE_SITE_ORIGIN` | 正式站点源，与网站构建共用 |

缺少任何一项都会停止构建，避免产出缺少 QQ 登录或指向错误站点的正式包。通过包名、版本、证书和可调试标记检查后，安装包与 `SHA256SUMS` 存为 `android-release` 制品，保留 14 天。仓库公开时，登录 GitHub 的用户均可下载制品。CI 签名包不含备用推送，需要时在签名机构建。

勾选 `publish` 后，同一次运行会继续执行「Publish to Production」作业：不信任构建日志，重新核验制品的证书、包名、版本和可调试标记，按 `release/android.json` 生成与 `publish-android.ps1` 同格式的发布记录，把安装包、记录和摘要上传到生产机临时目录，经 SSH 执行 [publish-android.sh](../deploy/lxq-dt/publish-android.sh) 完成第 4 节的排它锁、前置校验、pending.json 和原子切换，最后在运行器上执行 `node scripts/verify-android-download.mjs https://你的域名` 做线上验收。版本号不高于线上、证书不一致、历史异常或存在未完成事务时，脚本在改动任何文件前退出。发布使用仓库 Secrets 中的 `DEPLOY_*`（与网站部署相同）。发布脚本的自测 `deploy/lxq-dt/tests/publish-android.sh` 随网站流水线的 scripts-and-sql 作业运行。

## 4. 挂载、发布和验证

流水线发布见 [3.1](#31-在-ci-中构建并发布)。本节描述手工发布的等价流程：本机签名后用 `publish-android.ps1` 写入映射的下载目录，或经 SSH 执行同一份服务端脚本 `publish-android.sh`（`--check` 只校验不改动）。

首次在正式 Linux 部署主机使用与该版本匹配的 deploy.sh 或 one-click.sh 初始化，已有站点按 [Docker 部署手册](../deploy/lxq-dt/README.md) 部署兼容后端和网页并重建 Web 服务。原站点默认根目录 /opt/lxq-dt。服务端 `data/downloads` 和 `data/app-links` 分别只读挂载至 Web 容器 /srv/lxq/downloads 和 /srv/lxq/links。主机上授予发布者写权限和 Web 用户读取权限，限制其他写入。用同目录临时文件和原子重命名替换核准的 assetlinks.json。站点发布及网页回滚只操作 nginx/html。回滚到缺少新挂载的旧 Compose 会暂时失去下载和关联访问，先保留兼容 Web 配置。

在受控 Windows 发布机把目标下载目录安全映射到独立路径。目标文件系统必须支持排它打开、同目录原子替换和读回校验。先在非公开目录验证这些特性。仅有 SSH 时在受控部署通道实现等价的服务端锁、传输至同目录临时文件、摘要核验和重命名，禁止把暂存区直接整目录同步到线上。

~~~powershell
# LXQ_ANDROID_DOWNLOADS 明确指向目标主机的 data/downloads，不能指向网页 dist
$dest = $env:LXQ_ANDROID_DOWNLOADS
if (!$dest -or ![IO.Path]::IsPathFullyQualified($dest)) { throw '缺少发布目录' }
& $publish @identity -Action Check -Destination $dest -Apk $apk
& $publish @identity -Action Publish -Destination $dest -Apk $apk
node scripts/verify-android-download.mjs https://example.com
curl.exe --fail --show-error --include https://example.com/.well-known/assetlinks.json
curl.exe --fail --show-error --include https://example.com/.well-known/kizuna
adb shell pm verify-app-links --re-verify com.lxq.yunmenhu
# Android 12+ 等待系统完成验证后检查
adb shell pm get-app-links com.lxq.yunmenhu
adb shell am start -W -a android.intent.action.VIEW -d https://example.com/app/oauth/callback
adb shell am start -W -a android.intent.action.VIEW -d https://example.com/download
~~~

验收时不指定包名强制打开，观察系统解析结果。专用空回跳仅应唤起客户端并提示事务失效。下载页、网站首页、服务商回调保持浏览器打开。补测禁用关联、真实授权与取消，参照 [Android App Links 验证](https://developer.android.com/training/app-links/verify-applinks)。从第二台设备复核登录、两条 WS 的实时通信和重连、两条 SSE 的逐段输出、静态附件、私有附件权限、Kizuna 和扫码下载。核对服务器上的 `nginx -t`，确认下载 200/206、404、类型、长度、文件名、缓存、摘要和签名。缓存层不得改写 APK 或向登录页重定向。

**发布顺序**　排它锁和校验证书后写入 .history/pending.json，复制并校验不可变版本 APK，再切换稳定直链，最后切换 latest.json。每个替换均在同目录完成。两个文件之间存在短暂切换窗口。App 只打开清单内的固定版本 URL。统一流水线的 `android-publish` 作业仅在显式选择 `app-release` / `full-all` / `backend-and-app` / `frontend-and-app` 或携带对应提交指令时执行：凭据由 `android-release` 环境和仓库 Secrets 注入，在服务器上按同一顺序执行并归档指纹、摘要、版本和验证结果；普通的网站或热更新场景（`frontend-only` / `backend-only` / `backend-and-frontend` / `app-hotfix`）不会触碰 APK 发布。签名与发布见 [3.1](#31-在-ci-中构建并发布)。

**恢复**　备份整个下载目录及隐藏的 .history，包含历史编号、证书和发布事务。中断后使用原文件恢复。若已分发的问题包需撤回，先暂停并清理边缘缓存，再恢复可用的历史版本。暂停移走当前版本、稳定文件和清单，已被浏览器缓存的副本无法远程删除。仅直接 Restore 不会撤下仍然公开的旧版本文件。回退后仍要求高于历史最高编号，已安装高版本的设备应发布更高 versionCode 的修复包。禁止指导用户卸载以绕过签名或降级保护。

~~~powershell
# 根据故障只执行对应操作
& $publish @identity -Action Recover -Destination $dest -Apk $apk
& $publish @identity -Action Pause -Destination $dest
& $publish @identity -Action Restore -Destination $dest -RestoreCode 1
~~~

## 5. 清单和隔离验收

下列是格式示例，数值、摘要与链接仅用于说明，不能部署。versionCode、size（字节）、minSdk、minWebView 为正整数。versionName、apkUrl、sha256、publishedAt、minAndroid 为字符串，发布脚本额外记录 certificateSha256。时间为 ISO 8601 UTC，changelog 为 1 至 50 条非空字符串，每条不超过 500 个字符。

~~~json
{
  "versionCode": 1,
  "versionName": "1.0.0",
  "apkUrl": "https://example.com/downloads/yunmenhu-android-v1.0.0-1.apk",
  "size": 1234567,
  "sha256": "0123456789abcdef0123456789abcdef0123456789abcdef0123456789abcdef",
  "publishedAt": "2026-12-19T00:00:00Z",
  "minSdk": 24,
  "minAndroid": "Android 7.0",
  "minWebView": 111,
  "changelog": ["安装包格式示例，请勿发布"]
}
~~~

本地模拟用不含正式签名配置的独立工程，构建两个递增版本的非调试 APK，仅用现有 Android Debug 身份测试签署。提供匹配的本地测试记录，使用 `-IsolatedTest -ReleaseNotes <测试记录>`，不得传 Destination。此开关只写系统临时目录 yunmenhu-lab-加测试指纹（去冒号大写），不允许把它挂到局域网或公网。可在仅回环的 HTTPS Nginx 把该目录映射为 downloads，并设置 NODE_EXTRA_CA_CERTS 指向实验 CA 公钥证书。运行 `node scripts/verify-android-download.mjs https://127.0.0.1:端口`。依次 Stage 1、Publish 2、Pause、Restore 1、模拟 pending 后 Recover 2，再次暂停并恢复 1。验证未签名、错误指纹、Debug、重复与倒退均拒绝。此验证脚本会下载两份包并校验每份内容。

## 6. 消息通知与验收

1. 先部署单体后端，确认 Redis、聊天未读查询、事务提交后的消息事件正常。再更新门户，最后分发经授权签名的 APK。老客户端不显示通知入口。无需数据库迁移。
2. `POST`、`DELETE /screen-api/api/im/device/subscription` 使用登录会话开通和撤销订阅。`GET /screen-api/api/im/device/unread` 独立校验 `X-Device-Grant` 和原登录会话，使用 `X-Unread-Cursor` 最长等待 55 秒。代理应保留请求头、禁用缓存并使读取超时大于 55 秒。日志不得记录凭据或订阅响应。收取未读数不会延长登录。
3. 在「我的 → 消息通知」打开新消息通知。验收拒绝及重新授权、私聊和群聊、锁屏隐私、前台阅读抑制、冷启动和热启动跳转、跨端已读与角标消失。关闭后核对通知、服务、定时任务清理。切换账号、登录撤销或过期后不得显示旧账号的新提醒。
4. Android 14 模拟器配合隔离数据已验证私聊、群聊、锁屏、通知点击进入私聊、进程终止后系统重启服务、手动触发定时任务补收、关闭清理。开启系统桌面通知访问后验证了角标圆点及清零。服务端另测异步 HTTP、会话、提交和回滚，未与真实数据库和 Redis 联调。
5. 正式上线前需用两台获准的设备和真实测试后端复核收发、群聊跳转、未读清零、断网恢复、长时间待机、登录失效和不同厂商桌面。系统决定角标样式、锁屏可见性与任务执行时间。后台连接保留静默提示。普通包无第三方推送 SDK，不能保证进程被回收或深度省电后的即时送达。强行停止后请重新打开云门户。

6. 1.2.1 起首次进入会话列表询问用户是否启用。检查拒绝和跳过后无订阅、重进不重复弹出，手动开启仍可用。启用后检查锁屏引导能打开「聊天消息」分类或回退至系统通知设置。覆盖升级且已有订阅时仅提示锁屏设置。使用 iQOO 或 vivo 真机分别验证通知栏收到、锁屏可见、自动亮屏，三项独立记录。

7. 1.3.0 起仅在支持 `chatPreview` 且已启用通知时显示「消息预览」，默认关闭。开启时通过登录会话 `POST /screen-api/api/im/device/details` 取得预览凭据，与普通订阅同时使用。仅在 `X-Device-Preview` 有效时返回未读消息的标题和摘要。不能将该接口加入登录白名单。代理不得记录请求头和响应内容。验证撤回、隐藏、已读、群成员权限、回复引用及附件链接不会泄露。关闭时先清理本机凭据、重绘当前通知，再用 `DELETE` 撤销。主订阅关闭时同步撤销预览，备用推送始终只发通用提醒。

   门户按本机账号保存开关，更新时沿用仍在生效的预览。验收时先开启预览，退出后确认本机凭据已清除，再用同一账号登录，确认先订阅后取得新预览凭据。普通回前台不应重复申请。换账号、系统禁止通知、手动关闭预览或关闭总开关后再开启通知，均不应自动显示内容。
8. 安卓 14 模拟器已按手势划掉最近任务，确认任务消失后再注入模拟私聊，前台服务仍在且通知显示发件人和摘要。独立终止进程后系统重启服务，收到群聊摘要。关闭预览后现有两条通知恢复为计数。系统强行停止期间无新通知。真机需单独验证最近任务移除、系统回收和强行停止。1.3.0 的移除回调仅申请一次有网络约束的补收，最早 10 秒后执行，实际调度和进程恢复由系统决定。

9. 安卓 15 简体中文模拟器使用隔离服务，点击「8 秒后提醒我」后划掉任务并锁屏。确认任务已消失、锁屏已生效，熄屏期间新增通知，唤醒后可见发件人和摘要。强行停止的对照测试中，重新打开后补收。关闭主开关后通知、前台服务和补收任务均已清理。测试页的确认时间根据客户端下一次携带对应游标的请求计算，只能说明客户端已处理消息，无法证明手机亮屏、响铃或用户已读。单次补收可能没有后续游标请求，需对照本机记录。

10. 1.3.1 在窗口获得焦点后退到后台时安排补收，移除任务时检查是否已安排。安卓 15 模拟器已验证，划掉并锁屏后停止连接服务、结束应用进程，系统重新调度任务后，锁屏出现模拟私聊预览。另测断网再联网可恢复通知。复测时保留锁屏约 60 秒，再展开「我的 → 消息通知 → 上次后台接收记录」。关注是否执行补收、同步成功、提交通知及进程重启。调度时间由系统决定，未验证 iQOO 真机。

### 6.1 可选备用推送

**个人自用**　无需配置推送平台。只安装云门户，开启新消息通知。通过「后台运行设置」进入应用详情，在手机提供相应选项时允许后台运行和自启动。后台常驻会消耗少量流量和电量。定时补收由系统调度，15 分钟是请求周期，实际可能更长。

**厂商资格**　按[极光厂商通道参数申请指南](https://docs.jiguang.cn/jpush/client/Android/android_3rd_param)整理，正式权限以各厂商针对该包名的实际审核结果为准。

| 通道 | 开发者要求 | 正式使用需上架 |
| --- | --- | --- |
| 小米及 Redmi | 企业 | 是 |
| OPPO | 企业 | 是 |
| vivo | 企业 | 是 |
| 荣耀 | 企业 | 否 |

[极光免费版](https://www.jiguang.cn/push)可以使用极光通道，厂商通道需要另行配置。按[厂商资源限制](https://docs.jiguang.cn/jpush/client/Android/android_3rd_qps)，非 VIP 每次请求可分配到厂商通道的用户占比上限为 30%，各通道实际分配会变化。该数字不能用来推算单台手机的送达率。单独使用极光长连接也无法保证进程回收后立即通知。

**获批后配置**

1. 在极光和相应厂商平台按包名、签名分别创建或核对应用，开通通知栏推送，在极光控制台启用获批的厂商通道。按[插件指南](https://docs.jiguang.cn/jpush/client/Android/android_3rd_guide)配置证书、通知分类及通道权限。先用独立测试应用，避免测试和正式环境共用密钥。
2. 从 [push.properties.example](../lxq-android/push.properties.example) 复制到同目录已忽略的 `push.properties`。按 `debug.` 或 `release.` 填写 `JPUSH_APPKEY` 和获批插件要求的全部客户端字段。其余厂商留空。OPPO 客户端字段由构建自动补齐 `OP-` 前缀。APK 内的所有参数均可被读取，严禁放入极光 Master Secret 和厂商服务端密钥。
3. 后端私有环境配置 `LXQ_JPUSH_APP_KEY`、`LXQ_JPUSH_MASTER_SECRET` 与 `LXQ_JPUSH_PACKAGE_NAME`。最后一项默认 `com.lxq.yunmenhu`，独立测试服务使用 `com.lxq.yunmenhu.debug`。未配置则不发送。禁止在日志、工单或聊天中粘贴凭据。仅允许服务端通过 HTTPS 请求[极光推送接口](https://docs.jiguang.cn/jpush/server/push/rest_api_v3_push)。
4. 检查[隐私合规要求](https://docs.jiguang.cn/jpush/practice/compliance)、合并清单及网络行为。登录并开启新消息通知后，在配置匹配的客户端单独同意备用推送。`POST /screen-api/api/im/device/push` 绑定设备注册标识和随机订阅标识，`DELETE` 解除绑定。两者都需要登录。测试拒绝后无注册、关闭后本机停用、旧通知不能跳转到新账号。
5. 后端在消息事务提交后等待约 4 秒，同一接收者的同一会话合并提醒。检查登录有效期、权限、未读和设备确认状态后，按设备发送通用提醒。载荷含会话编号和随机订阅标识，无聊天正文、发送者姓名或登录凭据。设备确认按未读快照判断，网络延迟、重连仍可能产生重复提醒。短时待发任务保存在进程内，服务重启时依赖未读同步补收。
6. 用获批机型分别验证前台、后台、系统回收、锁屏和强行停止。记录厂商实际下发通道、回执及[通知点击跳转](https://docs.jiguang.cn/jpush/practice/intent)，确认私聊与群聊均由云门户打开。检查撤回、跨端已读、换号、退出登录和关闭通知。当前仅以占位配置完成四插件编译检查，未连接真实推送平台，未验证厂商离线送达。

## 7. 版本范围与后续验收

1.4.1 冷启动异步检查新版本，不阻塞登录。同一次运行中恢复前台可重新检查，同版自动提示至少间隔 24 小时。「我的 → 检查更新」和关于入口可手动检查。点击「立即更新」后在应用内下载，可取消。仅允许清单指定的同源版本化 APK，拒绝重定向，核验 HEAD、类型、长度、SHA-256、包名、版本和签名证书。用户按需允许来源后在系统安装界面确认。旧版用户首次升级到此版本仍通过浏览器下载。

| 规划 | 接入位置和依赖 | 验收 |
| --- | --- | --- |
| 应用内更新真机回归 | UpdateCheck、FileProvider 临时只读授权与系统安装确认 | 覆盖取消、失败恢复、权限拒绝、空间不足、签名不符和升级后保留登录。 |
| 群免打扰 | 群偏好与服务端未读筛选 | 免打扰、提及例外与换号隐私。 |
| 后台音乐和锁屏控制 | 播放器状态与原生 MediaSession、音频焦点和媒体前台服务协作 | 锁屏切歌、来电暂停、蓝牙断开、退出与进程恢复。 |
| 系统分享接收 | 独立受限 Intent 入口，核对 content URI、临时授权、类型和大小 | 多文件、越权 URI、登录回跳、用户选择会话、取消和确认后才发送。 |
