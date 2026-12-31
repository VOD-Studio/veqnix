package com.lxq.yunmenhu

import android.annotation.SuppressLint
import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import androidx.core.net.toUri
import androidx.core.graphics.toColorInt
import android.net.http.SslError
import android.os.*
import android.view.View
import android.webkit.*
import android.widget.FrameLayout
import android.widget.ImageView
import android.view.Gravity
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import androidx.core.view.*
import androidx.webkit.*
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import android.provider.Settings
import androidx.core.content.edit

class MainActivity : ComponentActivity() {
    private val portal = Portal(BuildConfig.ORIGIN)
    private val updates = UpdateCheck(this)
    private val authorization = Handoff(portal.origin)
    private var qqTicket: Handoff.Ticket? = null
    private val qqLogin = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val ticket = qqTicket ?: return@registerForActivityResult
        qqTicket = null
        val code = result.data?.getStringExtra("receipt").takeIf { result.resultCode == RESULT_OK }
        if (authorization.finishQq(ticket, code, SystemClock.elapsedRealtime())) {
            deliverAuthorization(ticket, if (result.data?.getBooleanExtra("failed", false) == true) "failed" else "cancelled")
        }
    }
    private var shareReply: ((String) -> Unit)? = null
    private val qqShare = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val status = result.data?.getStringExtra("status") ?: "cancelled"
        shareReply?.invoke(status)
        shareReply = null
    }
    private val files = PortalFiles(this)
    private val inbox by lazy { ChatNotifications(this) }
    private val notificationGuide by lazy { NotificationGuide(this) }
    private var pendingChat: String? = null
    private var consentOwner: String? = null
    private var permissionReply: ((Boolean) -> Unit)? = null
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        permissionReply?.invoke(allowed)
        permissionReply = null
    }
    private var microphone: PermissionRequest? = null
    private var micReply: (() -> Unit)? = null
    private var micInFlight = false
    private var micDeferred = false
    private var pageResumed = false
    private var micGuide: android.app.Dialog? = null
    private val micPrefs by lazy { getSharedPreferences("microphone", MODE_PRIVATE) }
    private val micGranted get() = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
    // 首次请求前 rationale 也是 false，只在实际拒绝过后才据此引导用户去设置。
    private val permanentlyDenied get() = !micGranted && micPrefs.getBoolean("blocked", false) &&
        !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO)

    private val mic = registerForActivityResult(ActivityResultContracts.RequestPermission()) { allowed ->
        micInFlight = false
        micPrefs.edit {
            putBoolean("blocked", !allowed && !shouldShowRequestPermissionRationale(Manifest.permission.RECORD_AUDIO))
        }
        finishMicRequest()
    }

    private fun trustedAudio(request: PermissionRequest): Boolean =
        request.resources.contentEquals(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE)) &&
            startup.ready && portal.sameOrigin(page?.url) && portal.sameOrigin(request.origin.toString())

    private fun micStatus(response: JSONObject): JSONObject =
        response.put("granted", micGranted).put("permanentlyDenied", permanentlyDenied)

    private fun openMicSettings(): Boolean = pageResumed && runCatching {
        startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri()))
    }.isSuccess

    private fun requestMic() {
        if (micGranted || permanentlyDenied) return finishMicRequest()
        if (!pageResumed) {
            micDeferred = true
            return
        }
        micInFlight = true
        runCatching { mic.launch(Manifest.permission.RECORD_AUDIO) }.onFailure {
            micInFlight = false
            finishMicRequest()
        }
    }

    // 系统授权结果可能先于 onResume 返回。原生回执和 WebView grant 都须等页面恢复再处理。
    private fun finishMicRequest() {
        if (!pageResumed || micInFlight || isFinishing || isDestroyed || (microphone == null && micReply == null)) return
        val current = microphone
        val reply = micReply
        microphone = null
        micReply = null
        if (current != null) {
            if (micGranted && trustedAudio(current)) current.grant(arrayOf(PermissionRequest.RESOURCE_AUDIO_CAPTURE))
            else current.deny()
        }
        if (permanentlyDenied && micGuide == null && startup.ready) {
            micGuide = microphonePrompt { accepted ->
                if (accepted && !openMicSettings()) toast("请在系统设置中找到云门户并允许录音")
            }.apply { setOnDismissListener { if (micGuide === it) micGuide = null } }
        }
        reply?.invoke()
    }

    private fun cancelRequests() {
        shareReply = null
        micReply = null
        micDeferred = false
        micGuide?.dismiss()
        micGuide = null
        microphone?.deny()
        microphone = null
        if (::frame.isInitialized) WindowCompat.getInsetsController(window, frame).show(WindowInsetsCompat.Type.statusBars())
        files.clear()
    }
    private val expireAuthorization = Runnable { authorization.clear() }
    private val startup = Startup()
    private lateinit var frame: FrameLayout
    private lateinit var panel: BrandPanel
    private lateinit var cover: FrameLayout
    private var connecting = false
    private val showProgress = Runnable {
        if (connecting) {
            connecting = false
            updateCover()
            panel.visibility = View.VISIBLE
        }
    }
    private var page: WebView? = null

    internal fun microphonePrompt(answer: (Boolean) -> Unit) = portalSheet(dark, R.drawable.guide_mic, "需要麦克风权限",
                "发送语音消息需要使用麦克风。请在系统设置中选择「权限 → 麦克风」，允许云门户在使用时录音。",
                "前往设置", "暂不开启", answer)

    internal fun vendorPushPrompt(answer: (Boolean) -> Unit) = portalSheet(dark, R.drawable.notification_bell, "开启备用推送？",
            "极光和已接入的手机厂商会处理设备标识、应用和网络信息，用于传递新消息提示和会话跳转编号。不会发送聊天正文。可在消息通知中随时关闭。",
            "同意并开启", "取消", answer)

    internal fun currentVersionPrompt() = portalSheet(dark, R.drawable.glass_checked, "已是最新版本",
        "云门户 ${BuildConfig.VERSION_NAME}", "查看版本札记", "完成") { openNotes ->
        if (openNotes && !isFinishing && !isDestroyed) page?.loadUrl(portal.origin + "/me?tab=updates")
    }
    private var channel: JavaScriptReplyProxy? = null
    private var safeRoute: String? = null
    private var keyboard = false
    private var safeTop = 0
    private var immersive = false

    // 仅支持安全区协议的页面接管顶部。旧网页、启动页和故障页仍由原生避让。
    private fun setWebImmersive(enabled: Boolean) {
        immersive = enabled
        frame.setPadding(frame.paddingLeft, if (enabled) 0 else safeTop, frame.paddingRight, frame.paddingBottom)
    }
    private var background = Color.WHITE
    internal var dark = false
        private set
    internal fun portalDialog() = android.app.AlertDialog.Builder(
        this, if (dark) R.style.PortalDialogDark else R.style.PortalDialogLight
    )
    private var backId: String? = null
    private var lastExit = 0L
    private var interactedWindow = false
    private val timer = Handler(Looper.getMainLooper())
    private val timeout = Runnable { startup.timeout()?.let(::fail) }

    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (Build.VERSION.SDK_INT >= 29) window.isStatusBarContrastEnforced = false
        frame = FrameLayout(this)
        panel = BrandPanel(this)
        frame.addView(panel)
        cover = FrameLayout(this).apply {
            contentDescription = "正在连接云门户…"
            visibility = View.GONE
            isClickable = true
        }
        // 启动插画独立于网页的安全区。
        setContentView(FrameLayout(this).apply {
            addView(frame)
            addView(cover)
            addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ ->
                if (connecting) updateCover()
            }
        })
        themeColor(GlassPalette.surface(this, getColor(R.color.window_surface)))
        ViewCompat.setOnApplyWindowInsetsListener(frame) { root, insets ->
            val edges = insets.getInsets(WindowInsetsCompat.Type.systemBars() or
                WindowInsetsCompat.Type.displayCutout() or WindowInsetsCompat.Type.ime())
            val topChanged = safeTop != edges.top
            safeTop = edges.top
            root.setPadding(edges.left, if (immersive) 0 else safeTop, edges.right, edges.bottom)
            if (immersive && topChanged) event("statusBar", JSONObject().put("topPx", safeTop))
            val visible = insets.isVisible(WindowInsetsCompat.Type.ime())
            if (keyboard != visible) {
                keyboard = visible
                event("keyboard", JSONObject().put("visible", visible))
            }
            WindowInsetsCompat.CONSUMED
        }
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() = back()
        })
        val route = savedInstanceState?.getString("route")?.let { portal.restorable(portal.origin + it) }
        val inviter = if (intent.action == Intent.ACTION_VIEW) portal.incomingInvite(intent.dataString, packageName) else null
        val emailEntry = if (intent.action == Intent.ACTION_VIEW) portal.emailEntry(intent.dataString) else null
        start(emailEntry ?: inviter?.let { "/chat?user=$it" } ?: route ?: "/")
        VendorPush.onRegistered = { runOnUiThread { if (startup.ready) event("pushRegistered") } }
        if (inviter != null || emailEntry != null) intent.data = null else handleLink(intent)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleLink(intent)
    }

    private fun handleLink(intent: Intent) {
        if (intent.action == ChatNotifications.OPEN || intent.action == "$packageName.OPEN_PUSH") {
            val target = inbox.target(intent) ?: inbox.vendorTarget(intent) ?: return
            pendingChat = target
            intent.action = null
            intent.removeExtra("nonce")
            intent.removeExtra("JMessageExtra")
            if (startup.ready) event("chatOpen")
            return
        }
        if (intent.action != Intent.ACTION_VIEW) return
        val link = intent.dataString.orEmpty()
        intent.data = null
        portal.emailEntry(link)?.let { route ->
            if (startup.ready && channel != null && portal.classify(page?.url) == Destination.PAGE) {
                event("verifyEmailOpen")
            } else {
                start(route)
            }
            return
        }
        portal.incomingInvite(link, packageName)?.let { user ->
            if (startup.ready && channel != null && portal.classify(page?.url) == Destination.PAGE) {
                event("qqInviteOpen", JSONObject().put("user", user))
            } else {
                start("/chat?user=$user")
            }
            return
        }
        val ticket = authorization.take(link, SystemClock.elapsedRealtime())
        if (ticket == null || !startup.ready || channel == null || portal.classify(page?.url) != Destination.PAGE) {
            toast("授权已失效，请返回账号页重新授权")
            return
        }
        deliverAuthorization(ticket)
    }

    private fun deliverAuthorization(ticket: Handoff.Ticket, error: String = "failed") {
        if (!startup.ready || channel == null || portal.classify(page?.url) != Destination.PAGE) return
        val result = JSONObject().put("mode", ticket.mode).put("provider", ticket.provider).put("transaction", ticket.transaction)
        if (ticket.code != null) result.put("code", ticket.code).put("verifier", ticket.verifier)
        else result.put("error", error)
        event("oauthCallback", result)
    }

    private fun themeColor(color: Int) {
        background = color
        dark = androidx.core.graphics.ColorUtils.calculateLuminance(color) < 0.18
        frame.setBackgroundColor(color)
        page?.setBackgroundColor(color)
        WindowCompat.getInsetsController(window, frame).apply {
            isAppearanceLightStatusBars = !dark
            isAppearanceLightNavigationBars = !dark
        }
    }

    private fun updateCover() {
        // 在横屏、平板及狭长分屏用紧凑版，避免裁掉标题或猫耳。
        val show = connecting && frame.width > 0 && frame.height.toFloat() / frame.width in 1.62f..2.56f
        if (connecting) panel.isVisible = !show
        if (show) {
            if (cover.childCount == 0) {
                fun dp(size: Int) = (size * resources.displayMetrics.density).toInt()
                cover.background = GlassPalette.backdrop(this, background, dark)
                val center = android.widget.LinearLayout(this).apply {
                    orientation = android.widget.LinearLayout.VERTICAL
                    gravity = Gravity.CENTER
                    addView(ImageView(context).apply {
                        setImageResource(R.drawable.glass_mascot)
                    }, dp(210), dp(210))
                    addView(android.widget.TextView(context).apply {
                        text = "veqnix"
                        textSize = 32f
                        setTypeface(typeface, android.graphics.Typeface.BOLD)
                        setTextColor(if (dark) Color.WHITE else 0xff122044.toInt())
                    })
                }
                cover.addView(center, FrameLayout.LayoutParams(-2, -2, Gravity.CENTER))
                cover.addView(android.widget.ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
                    isIndeterminate = true
                    indeterminateTintList = android.content.res.ColorStateList.valueOf(GlassPalette.accent(context))
                }, FrameLayout.LayoutParams(dp(86), dp(10), Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                    bottomMargin = dp(60)
                })
            }
        } else if (cover.isVisible) {
            cover.removeAllViews()
            cover.background = null
        }
        cover.isVisible = show
    }

    @SuppressLint("SetJavaScriptEnabled")
    private fun start(route: String) {
        dispose()
        if (portal.origin.isEmpty()) return fail(Failure.CONFIG)
        loading()
        try {
            val provider = WebViewCompat.getCurrentWebViewPackage(this)
            if (Engine.check(provider?.versionName, provider?.applicationInfo?.enabled != false) == Engine.UPDATE) {
                return fail(Failure.ENGINE)
            }
            val view = WebView(this).apply {
                if (Build.VERSION.SDK_INT >= 26) setDefaultFocusHighlightEnabled(false)
                isVerticalScrollBarEnabled = false
                isHorizontalScrollBarEnabled = false
            }
            page = view
            frame.addView(view, 0)
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return fail(Failure.ENGINE)
            WebView.setWebContentsDebuggingEnabled(BuildConfig.DEBUG)
            view.settings.apply {
                javaScriptEnabled = true
                domStorageEnabled = true
                allowFileAccess = false
                allowContentAccess = false
                mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
                userAgentString += " YunmenhuApp/" + BuildConfig.VERSION_NAME
            }
            CookieManager.getInstance().apply {
                setAcceptCookie(true)
                setAcceptThirdPartyCookies(view, false)
            }
            view.setBackgroundColor(background)
            view.webViewClient = Navigation()
            view.webChromeClient = Chrome()
            WebViewCompat.addWebMessageListener(view, "Yunmenhu", setOf(portal.origin)) { sender, msg, source, main, reply ->
                if (sender === page && main && portal.sameOrigin(source.toString()) &&
                    portal.classify(sender.url) == Destination.PAGE && msg.type == WebMessageCompat.TYPE_STRING) {
                    msg.data?.let { receive(it, reply) }
                }
            }
            // Probe the empty local document before navigating, even when package metadata is missing.
            view.evaluateJavascript(
                """!!(window.visualViewport && window.ResizeObserver && window.fetch &&
                    window.ReadableStream && Object.hasOwn && Array.prototype.at && Array.prototype.findLast &&
                    'noModule' in document.createElement('script') && CSS.supports('selector(:has(*))') &&
                    CSS.supports('height','100dvh') && CSS.supports('color','color-mix(in srgb, red, blue)'))"""
            ) { capable ->
                if (page === view) {
                    if (capable == "true") view.loadUrl(portal.origin + route) else fail(Failure.ENGINE)
                }
            }
        } catch (_: RuntimeException) {
            fail(Failure.ENGINE)
        } catch (_: LinkageError) {
            fail(Failure.ENGINE)
        }
    }

    private fun loading() {
        closePlayer()
        setWebImmersive(false)
        consentOwner = null
        ChatNotifications.reading = ""
        cancelRequests()
        authorization.clear()
        channel = null
        backId = null
        startup.document = false
        startup.ready = false
        panel.show("正在连接云门户…", background, dark, null, null)
        connecting = true
        updateCover()
        timer.removeCallbacks(showProgress)
        timer.postDelayed(showProgress, 4500)
        timer.removeCallbacks(timeout)
        timer.postDelayed(timeout, 25000)
    }

    private fun ready() {
        startup.ready = true
        timer.removeCallbacks(timeout)
        timer.removeCallbacks(showProgress)
        connecting = false
        updateCover()
        panel.visibility = View.GONE
        panel.background = null
        page?.requestFocus()
    }

    private fun fail(reason: Failure) {
        dispose()
        connecting = false
        updateCover()
        panel.show(reason.tip, background, dark, {
            startup.apply { ready = false; document = false }
            start("/")
        }, if (portal.origin.isEmpty()) null else ({ external(portal.origin + "/") }), reason)
    }

    private fun failLater(view: WebView, reason: Failure) {
        timer.post { if (page === view) fail(reason) }
    }

    private fun dispose() {
        closePlayer()
        setWebImmersive(false)
        notificationGuide.close()
        timer.removeCallbacksAndMessages(null)
        authorization.clear()
        channel = null
        backId = null
        val old = page ?: return
        page = null
        cancelRequests()
        frame.removeView(old)
        old.webChromeClient = null
        old.webViewClient = WebViewClient()
        old.destroy()
    }

    private fun external(url: String): Boolean {
        if (runCatching { startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addCategory(Intent.CATEGORY_BROWSABLE)) }.isFailure) {
            toast("请安装或启用可信的系统浏览器")
            return false
        }
        return true
    }

    private fun event(type: String, data: JSONObject = JSONObject()) {
        if (channel != null && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
            channel?.postMessage(data.put("type", type).toString())
        }
    }

    private fun receive(text: String, reply: JavaScriptReplyProxy) {
        if (text.length > 176000) return
        val data = runCatching { JSONObject(text) }.getOrNull() ?: return
        val type = data.opt("type") as? String ?: return
        val id = data.opt("id") as? String ?: return
        if (type == "backResult") {
            if (id == backId && data.opt("handled") is Boolean) {
                backId = null
                if (!data.getBoolean("handled")) fallbackBack()
            }
            return
        }
        if (!id.matches(Regex("[0-9]{1,16}"))) return
        val response = JSONObject().put("type", type).put("id", id).put("ok", true)
        if (type == "hello") {
            channel = reply
            response.put("protocol", 1).put("versionCode", BuildConfig.VERSION_CODE)
                .put("versionName", BuildConfig.VERSION_NAME)
                .put("capabilities", JSONArray(listOf("ready", "theme", "statusBar", "back", "cookiesChanged", "oauth", "saveFile", "chatSave", "mediaFullscreen", "chatAlbum", "albumLimit", "copyImage", "checkUpdate", "chatNotifications", "chatBackground", "chatGuide", "chatPreview", "microphone")))
            if (android.os.Build.VERSION.SDK_INT >= 29) response.getJSONArray("capabilities").put("saveAlbum")
            if (BuildConfig.QQ_ID.isNotEmpty() && QqSharing.supported(this)) response.getJSONArray("capabilities").put("qqShare")
            if (BuildConfig.QQ_ID.isNotEmpty() && runCatching {
                    packageManager.getApplicationInfo("com.tencent.mobileqq", 0).enabled
                }.getOrDefault(false)) response.getJSONArray("capabilities").put("qqandroid")
        } else if (channel != null) {
            when (type) {
                "ready" -> ready()
                "statusBar" -> {
                    setWebImmersive(data.opt("immersive") == true)
                    response.put("topPx", safeTop)
                }
                "albumLimit" -> files.albumLimit(data.optInt("count", 9))
                "albumResult" -> files.takeAlbumChoice()?.let {
                    response.put("original", it.original).put("merge", it.merge).put("byType", it.byType)
                }
                "micStatus" -> micStatus(response)
                "micSettings" -> if (!openMicSettings()) response.put("ok", false)
                "micRequest" -> {
                    if (!pageResumed || !startup.ready || micReply != null || micInFlight || microphone != null) {
                        response.put("ok", false)
                    } else {
                        val current = channel
                        micReply = {
                            if (current === channel && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                                reply.postMessage(micStatus(response).toString())
                            }
                        }
                        requestMic()
                        return
                    }
                }
                "chatStatus", "chatPermission", "chatEnable", "chatDisable", "chatReading", "chatSettings", "chatTarget",
                "chatVendor", "chatBackground", "chatGuide", "chatMessageSettings", "chatPreview" -> {
                    val account = data.optString("owner")
                    if (type != "chatDisable" && !ownerPattern.matches(account)) {
                        response.put("ok", false)
                    } else when (type) {
                        "chatStatus" -> {
                            if (inbox.owner.isNotEmpty() && (inbox.owner != account || !inbox.enabled)) clearInbox()
                            val allowed = inbox.allowed
                            response.put("enabled", inbox.enabled).put("allowed", allowed)
                                .put("channelBlocked", !allowed && getSystemService(android.app.NotificationManager::class.java).areNotificationsEnabled())
                                .put("preview", inbox.previewKey.isNotEmpty())
                                .put("backgroundReport", if (inbox.enabled) inbox.backgroundReport() else "")
                                .put("running", ChatDeliveryService.running)
                                .put("batteryExempt", getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(packageName))
                                .put("restricted", Build.VERSION.SDK_INT >= 28 &&
                                    getSystemService(android.app.ActivityManager::class.java).isBackgroundRestricted)
                            inbox.vendorStatus(response)
                        }
                        "chatPreview" -> {
                            val token = data.opt("token") as? String
                            if (!ChatNotifications.foreground || !inbox.enabled || inbox.owner != account || token == null)
                                response.put("ok", false)
                            else runCatching { inbox.changePreview(token) }.onFailure { response.put("ok", false) }
                        }
                        "chatGuide" -> {
                            val current = channel
                            notificationGuide.offer(inbox.enabled && inbox.owner == account && inbox.allowed) { accepted ->
                                if (current === channel && !isDestroyed && !isFinishing &&
                                    WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                                    reply.postMessage(response.put("accepted", accepted).toString())
                                }
                            }
                            return
                        }
                        "chatBackground" -> {
                            val settings = Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:$packageName".toUri())
                            if (!ChatNotifications.foreground || runCatching { startActivity(settings) }.isFailure) response.put("ok", false)
                        }
                        "chatVendor" -> {
                            if (!ChatNotifications.foreground || !inbox.enabled || inbox.owner != account ||
                                BuildConfig.PUSH_KEY.isEmpty() || data.opt("enabled") !is Boolean) response.put("ok", false)
                            else if (!data.getBoolean("enabled")) inbox.changeVendor(false)
                            else {
                                val current = channel
                                val grant = inbox.grant
                                fun finish(accept: Boolean) {
                                    if (current !== channel || isFinishing || isDestroyed) return
                                    if (accept && ChatNotifications.foreground && inbox.grant == grant && inbox.owner == account) {
                                        runCatching { inbox.changeVendor(true) }.onFailure {
                                            inbox.changeVendor(false)
                                            response.put("ok", false).put("error", "备用推送暂不可用")
                                        }
                                    }
                                    if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER))
                                        reply.postMessage(response.toString())
                                }
                                vendorPushPrompt(::finish)
                                return
                            }
                        }
                        "chatPermission" -> {
                            inbox.channels()
                            val current = channel
                            fun answer(allowed: Boolean) {
                                if (channel !== current || !WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) return
                                consentOwner = account.takeIf { allowed && inbox.allowed }
                                reply.postMessage(response.put("allowed", consentOwner != null).toString())
                            }
                            if (!ChatNotifications.foreground || permissionReply != null) response.put("ok", false)
                            else {
                                notificationGuide.markRequested()
                                if (Build.VERSION.SDK_INT >= 33 &&
                                    checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
                                    permissionReply = ::answer
                                    notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
                                } else answer(inbox.allowed)
                                return
                            }
                        }
                        "chatEnable" -> {
                            val grant = data.optString("grant")
                            if ((consentOwner != account && !(inbox.enabled && inbox.owner == account)) ||
                                !inbox.allowed || !grantPattern.matches(grant)) response.put("ok", false)
                            else {
                                val requested = consentOwner == account
                                consentOwner = null
                                runCatching { inbox.enable(account, grant) }.onSuccess {
                                    if (requested) notificationGuide.lockScreen()
                                }.onFailure {
                                    clearInbox()
                                    response.put("ok", false).put("error", "请在应用前台重新开启消息通知")
                                }
                            }
                        }
                        "chatDisable" -> clearInbox()
                        "chatSettings", "chatMessageSettings" -> {
                            if (!notificationGuide.openSettings(type == "chatMessageSettings")) response.put("ok", false)
                        }
                        "chatTarget" -> {
                            if (inbox.enabled && inbox.owner == account) response.put("chat", pendingChat)
                            pendingChat = null
                        }
                        "chatReading" -> if (inbox.enabled && inbox.owner == account) {
                            ChatNotifications.reading = data.optString("chat").takeIf { chatPattern.matches(it) }.orEmpty()
                            if (ChatNotifications.foreground) inbox.read(ChatNotifications.reading)
                        }
                    }
                }
                "checkUpdate" -> updates.check(true)
                "mediaFullscreen" -> {
                    val bars = WindowCompat.getInsetsController(window, frame)
                    if (data.optBoolean("enabled")) bars.hide(WindowInsetsCompat.Type.statusBars())
                    else bars.show(WindowInsetsCompat.Type.statusBars())
                }
                "clipBegin", "chatSave", "saveBegin", "saveChunk", "saveEnd", "saveCancel" -> {
                    val owner = channel
                    files.save(type, data) { ok, reason ->
                        if (owner === channel && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                            reply.postMessage(response.put("ok", ok).put(if (ok) "notice" else "error", reason).toString())
                        }
                    }
                    return
                }
                "cookiesChanged" -> CookieWrites.flushSoon()
                "qqShare" -> {
                    val card = portal.shareCard(data)
                    if (card != null && ChatNotifications.foreground && shareReply == null && QqSharing.supported(this)) {
                        val current = channel
                        shareReply = { status ->
                            if (channel === current && !isFinishing && !isDestroyed &&
                                WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) {
                                reply.postMessage(response.put("status", status).toString())
                            }
                        }
                        val intent = Intent().setClassName(this, "com.lxq.yunmenhu.QqShareActivity")
                            .putExtra("dark", dark)
                        card.forEach { (name, value) -> intent.putExtra(name, value) }
                        if (runCatching { qqShare.launch(intent) }.isSuccess) return
                        shareReply = null
                    }
                    response.put("status", "error")
                }
                "oauthStart" -> {
                    val challenge = authorization.start(data.optString("provider"), data.optString("mode"), SystemClock.elapsedRealtime())
                    if (challenge == null) response.put("ok", false)
                    else {
                        timer.removeCallbacks(expireAuthorization)
                        timer.postDelayed(expireAuthorization, 420000L)
                        response.put("challenge", challenge)
                    }
                }
                "oauthOpen" -> {
                    val transaction = data.optString("transaction")
                    val now = SystemClock.elapsedRealtime()
                    val ticket = authorization.openQq(transaction, now)
                    val started = if (ticket == null) authorization.open(transaction, now)?.let(::external) == true
                    else if (BuildConfig.QQ_ID.isEmpty() || data.optString("appId") != BuildConfig.QQ_ID || qqTicket != null) false
                    else runCatching {
                        qqTicket = ticket
                        qqLogin.launch(Intent().setClassName(this, "com.lxq.yunmenhu.QqLoginActivity")
                            .putExtra("dark", dark).putExtra("transaction", transaction).putExtra("verifier", ticket.verifier))
                    }.onFailure { qqTicket = null }.isSuccess
                    if (!started) {
                        authorization.clear()
                        response.put("ok", false).put("error", "无法启动授权，请重新尝试")
                    }
                }
                "oauthCancel" -> authorization.clear()
                "theme" -> {
                    val color = data.optString("color")
                    if (color.matches(Regex("#[0-9a-fA-F]{6}")) && data.opt("dark") is Boolean) {
                        if (data.has("accent") && !data.optBoolean("temporary")) GlassPalette.save(this, data, color.toColorInt())
                        themeColor(color.toColorInt())
                    }
                    else response.put("ok", false)
                }
                else -> response.put("ok", false)
            }
        } else return
        if (WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)) reply.postMessage(response.toString())
    }

    private fun clearInbox() {
        notificationGuide.close()
        pendingChat = null
        consentOwner = null
        inbox.disable()
    }

    private fun back() {
        if (playerView != null) return closePlayer()
        if (keyboard) {
            WindowCompat.getInsetsController(window, frame).hide(WindowInsetsCompat.Type.ime())
            return
        }
        if (channel == null || !startup.ready) return fallbackBack()
        if (backId != null) return
        val id = "back-" + SystemClock.elapsedRealtime()
        backId = id
        event("back", JSONObject().put("id", id))
        timer.postDelayed({
            if (id == backId) {
                backId = null
                toast("页面暂未响应，请重试")
            }
        }, 1500)
    }

    private fun fallbackBack() {
        val view = page
        if (view != null && portal.restorable(view.url) != "/") {
            val list = view.copyBackForwardList()
            val previous = list.getItemAtIndexOrNull(list.currentIndex - 1)
            if (portal.classify(previous) == Destination.PAGE && previous != view.url) view.goBack()
            else view.loadUrl(portal.origin + "/")
            return
        }
        val now = SystemClock.elapsedRealtime()
        if (lastExit > 0 && now - lastExit <= 2000) finish()
        else {
            lastExit = now
            toast("再按一次退出云门户")
        }
    }

    private fun WebBackForwardList.getItemAtIndexOrNull(index: Int) =
        if (index in 0 until size) getItemAtIndex(index)?.url else null

    private fun toast(text: String) = Toast.makeText(this, text, Toast.LENGTH_SHORT).show()

    private inner class Navigation : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            if (!request.isForMainFrame) return false
            val url = request.url.toString()
            when (portal.classify(url)) {
                Destination.PAGE -> return false
                Destination.HOME -> view.loadUrl(portal.origin + "/")
                Destination.EXTERNAL -> external(url)
                Destination.BLOCK -> toast("已阻止不受信任的链接")
            }
            return true
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            if (!request.isForMainFrame) return null
            if (request.method == "GET" && portal.classify(request.url.toString()) == Destination.PAGE) return null
            return WebResourceResponse("text/plain", "utf-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(byteArrayOf()))
        }

        override fun onPageStarted(view: WebView, url: String, icon: Bitmap?) {
            if (view !== page) return
            if (portal.classify(url) != Destination.PAGE) {
                view.stopLoading()
                view.loadUrl(portal.origin + "/")
                return
            }
            loading()
            safeRoute = portal.restorable(url)
        }

        override fun doUpdateVisitedHistory(view: WebView, url: String, isReload: Boolean) {
            if (view !== page) return
            safeRoute = portal.restorable(url)
            if (portal.classify(url) != Destination.PAGE) view.loadUrl(portal.origin + "/")
        }

        override fun onPageCommitVisible(view: WebView, url: String) {
            if (page === view) startup.document = true
        }

        override fun onPageFinished(view: WebView, url: String) {
            if (page !== view || portal.classify(url) != Destination.PAGE) return
            startup.document = true
            // Older portals predate hello/ready. Require mounted Vue and visible content.
            fun check() {
                if (page !== view || startup.ready || channel != null || view.url != url) return
                view.evaluateJavascript(
                    """!!(document.querySelector('#app[data-v-app] .site-layout, #app[data-v-app] .share-page') &&
                       !document.querySelector('#lxq-boot'))"""
                ) { mounted ->
                    if (page !== view || channel != null || view.url != url) return@evaluateJavascript
                    if (mounted == "true") ready() else timer.postDelayed({ check() }, 750)
                }
            }
            timer.postDelayed({ check() }, 800)
        }

        override fun onReceivedError(view: WebView, request: WebResourceRequest, error: WebResourceError) {
            if (request.isForMainFrame) failLater(view, if (error.errorCode == ERROR_FAILED_SSL_HANDSHAKE) Failure.TLS else Failure.DOCUMENT)
        }

        override fun onReceivedHttpError(view: WebView, request: WebResourceRequest, errorResponse: WebResourceResponse) {
            if (request.isForMainFrame) failLater(view, Failure.SERVICE)
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: SslError) {
            handler.cancel()
            if (view.url == error.url) failLater(view, Failure.TLS)
        }

        override fun onRenderProcessGone(view: WebView, detail: RenderProcessGoneDetail): Boolean {
            if (view === page) {
                val route = safeRoute
                dispose()
                if (startup.canRebuild(route)) start(requireNotNull(route)) else fail(Failure.RENDERER)
            }
            return true
        }
    }

    private var playerView: View? = null
    private var playerCallback: WebChromeClient.CustomViewCallback? = null

    private fun closePlayer() {
        val player = playerView ?: return
        val callback = playerCallback
        playerCallback = null
        playerView = null
        frame.removeView(player)
        callback?.onCustomViewHidden()
    }

    private inner class Chrome : WebChromeClient() {
        override fun onShowCustomView(view: View, callback: CustomViewCallback) {
            if (playerView != null || !startup.ready || !portal.sameOrigin(page?.url)) {
                callback.onCustomViewHidden()
                return
            }
            playerCallback = callback
            playerView = view
            view.setBackgroundColor(Color.BLACK)
            frame.addView(view, FrameLayout.LayoutParams(-1, -1))
        }

        override fun onHideCustomView() = closePlayer()

        override fun onPermissionRequest(request: PermissionRequest) {
            runOnUiThread {
                if (micInFlight || microphone != null || micReply != null || !trustedAudio(request)) {
                    request.deny()
                } else {
                    microphone = request
                    requestMic()
                }
            }
        }

        override fun onPermissionRequestCanceled(request: PermissionRequest) {
            runOnUiThread {
                if (microphone === request) {
                    microphone = null
                    micDeferred = false
                }
            }
        }

        override fun onShowFileChooser(view: WebView, result: ValueCallback<Array<android.net.Uri>>,
                                       options: FileChooserParams): Boolean {
            if (page === view && startup.ready && portal.classify(view.url) == Destination.PAGE)
                files.select(result, options, view.url?.toUri()?.path?.trimEnd('/') == "/chat", dark)
            else result.onReceiveValue(null)
            return true
        }

        override fun onConsoleMessage(message: ConsoleMessage): Boolean {
            if (!startup.ready && message.message().contains("SyntaxError") &&
                message.sourceId()?.startsWith(portal.origin + "/") == true) {
                page?.let { failLater(it, Failure.SCRIPT) }
            }
            return true
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        safeRoute?.let { outState.putString("route", it) }
    }

    override fun onResume() {
        super.onResume()
        updates.onForeground()
        ChatNotifications.foreground = true
        if (inbox.enabled && !inbox.allowed) clearInbox()
        if (android.os.Build.VERSION.SDK_INT >= 30) {
            // Prefer the fastest mode at the current resolution. The OS still controls power policy.
            display?.let { screen ->
                val current = screen.mode
                val hz = screen.supportedModes.filter { it.physicalWidth == current.physicalWidth &&
                    it.physicalHeight == current.physicalHeight }.maxOfOrNull { it.refreshRate }
                if (hz != null && hz > 60f) window.attributes = window.attributes.apply { preferredRefreshRate = hz }
            }
        }
        page?.onResume()
        pageResumed = true
        if (micGranted && micPrefs.getBoolean("blocked", false)) micPrefs.edit { remove("blocked") }
        if (micDeferred && microphone != null) {
            micDeferred = false
            requestMic()
        } else finishMicRequest()
        event("resume")
    }

    override fun onPause() {
        ChatNotifications.foreground = false
        pageResumed = false
        page?.onPause()
        if (page != null) CookieWrites.flushSoon()
        super.onPause()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) interactedWindow = true
    }

    override fun onStop() {
        // 解锁时可能先创建一个从未获得焦点就停止的窗口，保留真正离开应用时的记录。
        if (interactedWindow && !isChangingConfigurations) inbox.scheduleBackgroundSync()
        interactedWindow = false
        super.onStop()
    }

    override fun onDestroy() {
        VendorPush.onRegistered = null
        updates.close()
        dispose()
        files.close()
        super.onDestroy()
    }
}
