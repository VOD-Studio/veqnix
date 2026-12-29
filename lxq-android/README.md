# 云门户 Android 1.4.1

独立 Kotlin 工程，入口为 `app/src/main/java/com/lxq/yunmenhu/MainActivity.kt`。网站与 APK 独立发布，WebView 加载远程 HTTPS 门户。APK 包含启动、错误、权限、文件、授权交接和更新界面，未打包 Vue 站点。图标以门户首页的猫耳吉祥物为原型，包含五档密度、圆形、自适应与单色版本。竖屏启动画面由本地的 `glass_light.jpg`、`glass_dark.jpg` 和 `glass_mascot.png` 组合，跟随上次保存的外观。横屏和其他不适合完整展示插画的窗口使用图标和文字，页面就绪后立即退出启动界面。

| 构建 | 包名 | 站点与版本 |
| --- | --- | --- |
| Debug 云门户测试版 | `com.lxq.yunmenhu.debug` | 只读显式测试配置，测试签名，独立数据与更新源 |
| Release 云门户 | `com.lxq.yunmenhu` | 由 `releaseOrigin` 指定正式 HTTPS 站点（默认 `https://example.com`），未提供正式签名时生成 unsigned APK |
| 默认版本 | 1.4.1 | versionCode 9，网站版本变化不改 APK |

## Windows 原生构建

JDK 17、Gradle Wrapper 8.14.3（固定分发 SHA-256）、AGP 8.13.2、Kotlin 2.2.21、AndroidX WebKit 1.12.1、compileSdk 36、Build Tools 35.0.0、targetSdk 35、minSdk 24。[AGP 兼容表](https://developer.android.com/build/releases/agp-8-13-0-release-notes)与 [Kotlin 兼容表](https://developer.android.com/build/kotlin-support)可供升级核对。无需 IDE、WSL 或容器。首次构建需访问 Google Maven、Maven Central 与 Gradle 分发服务。

先安装 Windows 版 [Android SDK 命令行工具](https://developer.android.com/studio#command-tools)，解压到 SDK 的 `cmdline-tools/latest` 下，确保其中有 `bin` 与 `lib`。在工程目录启动 Windows PowerShell，以下路径对应本机安装，其他环境按实际调整。

~~~powershell
$env:JAVA_HOME = '<你的 JDK 17 路径>'
$env:ANDROID_HOME = '<你的 Android SDK 路径>'
$env:Path = "$env:JAVA_HOME\bin;$env:ANDROID_HOME\cmdline-tools\latest\bin;$env:ANDROID_HOME\platform-tools;$env:ANDROID_HOME\emulator;$env:Path"
java -version
sdkmanager.bat --list_installed
# 新环境由有权人员自行阅读并确认所需许可。没有新许可时无需运行 --licenses。
sdkmanager.bat --install 'platforms;android-36' 'build-tools;35.0.0' 'platform-tools' 'emulator'
adb.exe devices
.\gradlew.bat --version
.\gradlew.bat testDebugUnitTest lintDebug assembleDebug
.\gradlew.bat assembleRelease
~~~

本机 SDK CLI 24 的 `sdkmanager.bat` 调用 Android CLI，可用 `android.exe sdk install platforms/android-36` 等逐包安装。需要人工确认许可时使用 `sdkmanager.bat --licenses`，不要自动回答。只使用安全的已授权测试设备。冷启动测试可以分别安装 `system-images;android-24;default;x86_64`、30、34、35 镜像。当前 WHPX 可用，AVD Manager 使用另装的 cmdline-tools 19.0。JDK 17.0.21.1 的四段版本若被旧脚本误判，先核实 `java -version` 确为 17，再在当前 PowerShell 设置 `$env:SKIP_JDK_VERSION_CHECK='1'`。

~~~powershell
$env:ANDROID_AVD_HOME = '<你的 AVD 目录>'
# 新建时使用空闲名称与端口，已存在的 AVD 直接启动
& "$env:ANDROID_HOME\cmdline-tools\19.0\bin\avdmanager.bat" create avd -n portal35 -k 'system-images;android-35;default;x86_64' -d pixel
Start-Process -WindowStyle Hidden -FilePath "$env:ANDROID_HOME\emulator\emulator.exe" -ArgumentList '-avd portal35 -no-window -no-audio -no-snapshot -no-boot-anim -port 5562'
adb.exe devices
$env:ANDROID_SERIAL = 'emulator-5562'
adb.exe shell getprop sys.boot_completed
adb.exe shell dumpsys webviewupdate
.\gradlew.bat connectedDebugAndroidTest
~~~

设备测试会安装及清理测试包，应与保留数据的覆盖安装验证分开执行。设备需能从真实测试域加载 Vue 页面。结果在 `app/build/reports/tests/testDebugUnitTest/`、`app/build/reports/lint-results-debug.html` 和 `app/build/reports/androidTests/connected/`。

### CI 构建

改动本工程时，GitHub Actions 自动测试并构建测试版 APK。正式签名包需手动触发并获批，配置见[发布文档](../docs/云门户Android发布与验收.md#31-在-ci-中构建)。

### 独立测试域

在 `lxq-android/local.properties` 中仅保存本地设置。路径使用正斜杠，盘符冒号转义，证书文件只能是测试 CA 公钥。测试域须为独立 HTTPS origin，不含路径与结尾斜杠。缺少配置时显示本地提示，禁止回退生产。客户端系统信任的站点可省略 `testCa`。测试 CA 只生成在 Debug 资源中，并限制到该主机。站点需要代理业务 API、静态附件、WebSocket 和 SSE。

~~~properties
sdk.dir=/path/to/android/sdk
releaseOrigin=https://example.com
testOrigin=https://test.example:8443
testCa=/path/to/test-ca.crt
~~~

也可传入 `-PtestOrigin=https://独立域名` 与 `-PtestCa=证书路径`。换域应同时更换或移除旧 CA 设置。生产域与子域禁止作为调试站点。禁止将配置文件、任何密钥、凭据、Cookie、APK 写入 Git。

### 安装与升级

~~~powershell
.\gradlew.bat assembleDebug
$apk = 'app\build\outputs\apk\debug\app-debug.apk'
& "$env:ANDROID_HOME\build-tools\35.0.0\apksigner.bat" verify --verbose --print-certs $apk
adb.exe install -r $apk
adb.exe shell am start -W -n com.lxq.yunmenhu.debug/com.lxq.yunmenhu.MainActivity
# 在隔离测试环境登录并修改一项设置，核对强制停止和设备重启后仍能加载个人空间
adb.exe shell am force-stop com.lxq.yunmenhu.debug
adb.exe shell am start -W -n com.lxq.yunmenhu.debug/com.lxq.yunmenhu.MainActivity
.\gradlew.bat -PtestVersionCode=10 assembleDebug
adb.exe install -r $apk
adb.exe shell dumpsys package com.lxq.yunmenhu.debug | Select-String 'versionCode='
~~~

升级测试必须保留原包和应用数据，复核登录有效性、个人设置、退出再冷启动。重新生成默认版需再次执行 `assembleDebug`。同包名同签名高版本占用设备时，默认版会被系统拒绝降级，继续使用更高测试版本。版本覆盖参数只影响 Debug。

## WebView 与安全边界

- Android 7.0 与内核版本分别判断。[Vite 6 默认目标](https://v6.vite.dev/config/build-options)含 Chrome 87，门户还依赖 ES 模块、`Object.hasOwn`、`Array.at/findLast`、`ResizeObserver`、`visualViewport`、动态视口、[CSS :has](https://developer.chrome.com/blog/new-in-chrome-105)、color-mix 和受来源限制的消息通道。要求内核 111+ 且能力探测通过，111 是功能门槛，最低实测可运行版本为 113。升级 WebView 应优先选受支持的最新版本。
- [WebViewCompat](https://developer.android.com/reference/androidx/webkit/WebViewCompat) 先查提供程序，在安全初始化后对空白文档做能力探测。缺失、禁用、过旧、初始化或探测失败时显示中文更新说明、重试和外部浏览器入口。旧内核单靠语法转译仍缺少 Web API 和安全桥接能力，因此保留 minSdk 24 与独立内核门槛。
- 独立原生超时为 25 秒，区分主文档、脚本解析、服务、TLS 和页面就绪失败。旧站无握手时检查 Vue 挂载与引导层移除。API 26+ 按 [WebViewClient](https://developer.android.com/reference/android/webkit/WebViewClient) 销毁失效实例，仅对可恢复的页面路径重建一次。API 24/25 仅靠启动状态、超时和再启动兜底。只保存安全路径，丢弃查询参数、表单、共享链接和授权状态。
- `Portal.kt` 对顶层 URL 逐项限制 HTTPS、主机、端口、路径和请求方法。后台、HR、下载推广回首页，文件、API、未知 HTML、非 HTTPS、危险 scheme 不进入容器。外部 HTTPS 委托系统。禁止本地文件访问、混合内容、忽略 TLS 错误和 Release 调试。
- Android 使用 WindowInsets 处理四边系统栏、刘海及键盘；网页用实际可视空间布局。原生先隐藏键盘，再通过带编号的 back/backResult 让网页消费最上层；未处理时检查历史，根页面 2 秒内再次返回才退出。前台恢复发送 resume，WebSocket 与补拉逻辑留在网站。
- [AndroidX WebMessageListener](https://developer.android.com/privacy-and-security/risks/insecure-webview-native-bridges) 仅匹配确定来源，原生额外校验主框架和当前路径。UA 后缀 `YunmenhuApp/1.3.1` 仅用于显示。协议 1 的 `hello` 回应版本与支持的 ready、theme、back、cookiesChanged、oauth、saveFile、checkUpdate、chatNotifications、chatBackground、chatGuide、chatPreview。响应复用字符串 id、type 和布尔 ok。前端对应 `lxq-monomer-ui/src/screen/shared/native.js`。无接口或超时应走安全网页流程。

## 聊天通知

登录后首次进入会话列表时询问是否开启通知。选择开启后，Android 13 及以上按需申请[系统通知权限](https://developer.android.com/develop/ui/views/notifications/notification-permission)。跳过或拒绝后不自动再次询问，可在「我的 → 消息通知 → 新消息通知」手动开启。

门户在本机按账号记住「新消息通知」和「消息预览」两个开关。退出登录后停止接收并清除订阅和预览凭据。同一账号重新登录时，如果系统仍允许通知，门户会用新会话重新订阅。只有之前单独开启过预览，才会重新申请预览凭据。其他账号不会继承这些选择。手动关闭预览后只恢复普通通知，手动关闭新消息通知会同时清除两项选择。备用推送仍需单独同意。

登录、启动和回到前台时，门户会检查系统通知权限和「聊天消息」分类。账号开关已开但被系统拦截时，保留开关并弹出提醒。「去系统设置」直接打开对应设置，返回后复查权限。「稍后再说」会保留设置页提示，同一页面会话内不再重复弹窗。重新登录或恢复权限后再次关闭会重新提醒。旧版客户端未返回 `channelBlocked` 时使用通用提示。

首次成功开启后显示锁屏引导。升级前已开启通知的用户在首次进入会话列表时看到这条引导。两条引导按本机安装记录，切换账号或关闭通知不会重置。在「我的 → 消息通知 → 锁屏与声音设置」可再次打开[聊天消息分类](https://developer.android.com/develop/ui/views/notifications/channels)。无法直达时回退到应用通知管理或应用详情。系统全局锁屏显示、收到通知时亮屏等选项由用户在系统设置中决定，客户端不会把跳转成功当作已授权。

系统设置中可分别管理「聊天消息」和「消息连接」。默认显示会话类型和未读数。用户在「我的 → 消息通知」单独开启「消息预览」后，私聊可显示发送者和最新消息摘要，群聊同时显示群名。图片、文件、语音等仅显示类型。系统限制锁屏敏感内容时只提示有新消息。关闭预览后立即将当前通知恢复为未读数。点击后由当前账号进入私聊或群聊。桌面角标跟随活动通知，未读清零后移除。桌面可能显示圆点、数字或不显示。

`ChatDeliveryService` 通过 HTTPS 长轮询获取未读数，开启期间保留静默连接通知。系统回收进程后可重新拉起服务，`ChatSyncJob` 另以 15 分钟为请求周期在有网络时补收，系统可能推迟执行。应用退到后台时提前安排一次联网补收，收到任务移除回调时检查是否已安排。请求的时间窗口为 10 至 20 秒，实际可能更晚。补收时暂停旧轮询，单次同步完成后恢复仍在运行的连接。没有常驻服务时，单次补收失败可向系统再请求一次重试。默认网络恢复或切换时，服务会重新连接。部分系统会同时清理连接及任务，或不发送移除回调。强行停止、厂商后台限制、深度省电、断网或登录失效都可能中断接收。关闭开关会停止服务，取消任务，移除本机凭据及消息通知。

个人使用可直接构建默认包。无需 Google 服务、额外 App 或推送平台账号。锁屏后遗漏消息时，进入「我的 → 消息通知 → 后台运行设置」，在系统应用详情中检查后台、电池和自启动权限。不同手机入口有差异，放宽限制可能增加耗电。强行停止后需重新打开应用。

只有配置了 `push.properties` 或对应 Gradle 属性的构建才包含极光及选定厂商插件。配置示例见 [push.properties.example](push.properties.example)。服务器和客户端的 AppKey 匹配后才能单独开启备用推送。注册成功仅表示应用已绑定设备，厂商通道需另行审核和真机验证。详见[备用推送配置与验收](../docs/云门户Android发布与验收.md#61-可选备用推送)。

`ChatNotifications` 保存当前账号标识、独立设备订阅凭据、可选预览凭据、来源、点击校验值、计数及补收状态。「上次后台接收记录」仅保存最近一次后台期间的阶段时间和进程启动时间，关闭通知或切换账号会清除。普通订阅只能获取计数，预览需额外的设备凭据。两者均不能续期登录。应用不在通知偏好中保存消息正文，系统通知历史由设备管理。打开通知时重新核对当前账号与会话权限。后端部署和验收见[发布文档](../docs/云门户Android发布与验收.md)。

## 会话、权限和授权

网页通过同源会话写入 Admin-Token，按服务端分钟期限转为 Secure、SameSite=Lax 的有限期 Cookie。App 只在写入提示和暂停时合并调用 [CookieManager.flush](https://developer.android.com/reference/android/webkit/CookieManager)，不读取、复制或延长令牌。服务端撤销和过期始终优先。

Google 与 QQ 的登录、绑定按 [OAuth 浏览器要求](https://developers.google.com/identity/protocols/oauth2/policies) 使用系统浏览器。原生只在内存保留一个 7 分钟 [PKCE S256](https://www.rfc-editor.org/rfc/rfc7636) 校验值，网站发起短事务，浏览器在同一上下文完成校验。App 只接受同源 `/app/oauth/callback` 的匹配事务片段，向可信主框架一次性交接短码与校验值，由网页向服务端兑换。进程回收、用户取消、超时或事务不符需重试。微信入口不开放。

[App Links](https://developer.android.com/training/app-links/about) 需要用户可访问且由系统信任的 HTTPS 域名。将对应 APK 的签名证书 SHA-256 和对应包名配置到该域 `/.well-known/assetlinks.json`。域名、包名、证书必须区分环境。浏览器通过 8443 访问的测试 CA 不会让系统自动信任 443 的域名关联。ADB 校验指令如下。

~~~powershell
adb.exe shell pm verify-app-links --re-verify com.lxq.yunmenhu.debug
adb.exe shell pm get-app-links com.lxq.yunmenhu.debug
adb.exe shell cmd package resolve-activity --brief -a android.intent.action.VIEW -d https://test.example/app/oauth/callback
~~~

- `RECORD_AUDIO` 按[首次录音请求](https://developer.android.com/media/platform/mediarecorder)，仅授予当前可信门户单独请求的音频资源。拒绝后其他业务可用。系统相机通过 FileProvider 临时 URI，选择文件通过系统文档选择器，取消归还空结果，不申请 CAMERA 或宽泛存储权限。
- 私有下载由网页完成原接口授权和 Blob 校验。`saveBegin` 验文件名、扩展名、MIME 与 1 字节至 50 MiB 大小，用户选取系统文档位置。`saveChunk` 严格校验顺序和偏移，每块最多 128 KiB，拒绝 HTML 与 JSON 错误前缀。`saveEnd` 校验总长度并关闭流，失败、取消、超时尝试删除未完成文档。提供者不支持删除或系统强杀时可能残留部分文件。

## 正式签名与更新

本次没有配置或生成正式密钥。未签名制品 `app/build/outputs/apk/release/app-release-unsigned.apk` 无法安装或发布。有授权后使用已有签名身份，将 `signing.properties.example` 复制为本地 `signing.properties`，填入外部 storeFile、storePassword、keyAlias、keyPassword。长期备份并隔离保管。重新执行 `assembleRelease`，对 `app-release.apk` 使用 `apksigner verify --verbose --print-certs`，比对历史签名证书指纹，不能用 APK 文件摘要替代。版本号与说明单独维护，参见 [发布脚本](../scripts/publish-android.ps1) 与 [站点部署手册](../deploy/lxq-dt/README.md)。

冷启动即异步读取本站 `/downloads/latest.json`，也可从「我的 → 检查更新」或关于入口手动检查。恢复前台时，距上次成功检查至少 15 分钟才重新检查，失败 30 秒后可重试。同一主界面实例对同版自动提醒间隔 24 小时，手动不限。清单要求正整数 versionCode、size、minSdk、minWebView，字符串 versionName、minAndroid、publishedAt、sha256、apkUrl 和非空字符串数组 changelog。地址精确匹配同源版本化文件，禁止重定向并核对 HEAD、MIME、长度。

1.4.1 起点「立即更新」后原生下载到私有缓存，可随时取消下载。校验长度、SHA-256、包名、版本名、递增版本号及已安装应用的签名证书后，通过 FileProvider 临时只读授权系统安装。首次可能需要允许云门户作为安装来源，返回后由用户确认覆盖安装。网页只能请求检查更新。1.4.0 及以下版本仍按原流程经浏览器下载一次。

## 已验证范围

Windows WHPX 无窗口 AOSP x86_64 运行。API 24 / WebView 52 与 API 30 / 83 进入原生升级指引。API 24 的独立探针加载基线 HTTPS 构建出现脚本解析失败，30 秒仍未挂载。API 34 / 113 与 API 35 / 124 能加载测试门户。高负载第一次模拟器启动出现过临时探针及系统 UI 无响应，重试后完成测试。API 35 断网冷启、恢复后手动重试、登录态强杀和覆盖保留、设备重启后重试、退出再冷启、异签和降级拒绝、输入法收放、测试文件保存与摘要比对均已实测。API 34 已验横竖屏、前后台以及旧网页兼容。数据来自隔离夹具，浏览器和原生设备结果分开记录。

真实手机、API 25、恰好 111 的内核、分屏、折叠和刘海适配、真实相机及完整上传链、真实录音、Google/QQ 授权、真实 App Links 自动唤起、生产安装与升级未验。模拟器录音拒绝返回 NotAllowedError，仅本次允许后无音频输入，返回 NotReadableError。IP 测试域系统验证为 legacy_failure。需要获准的手机、可信测试域与对应授权后台，复测第三方首次登录和绑定、重放与取消、启动恢复、撤权、录音中断、附件中断、相机取消、断线重连与会话切换。
