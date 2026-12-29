package com.lxq.yunmenhu

import android.app.Dialog
import android.widget.TextView
import android.widget.Button
import android.view.View
import android.view.ViewGroup
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.os.Build
import android.os.SystemClock
import android.provider.Settings
import android.text.format.Formatter
import android.widget.ProgressBar
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.FileProvider
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.webkit.WebViewCompat
import java.io.File
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.Future
import javax.net.ssl.HttpsURLConnection

/** The web bridge can request a check, never supply a URL, APK or installation command. */
class UpdateCheck(private val host: MainActivity) {
    private val io = Executors.newSingleThreadExecutor()
    private val apkType = "application/vnd.android.package-archive"
    // 每次新启动均检查。返回相册、权限弹窗或安装页时避免连续请求和重复提示。
    private var nextCheck = 0L
    private var offeredCode = 0
    private var offeredAt = 0L
    private var checking = false
    private var manualRequested = false
    private var dialog: Dialog? = null
    private var download: Future<*>? = null
    private var verified: File? = null
    private var awaitingPermission = false
    private val settings = host.registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        awaitingPermission = false
        if (!canInstall()) {
            verified = null
            notice("未允许安装，已取消更新")
        }
    }

    fun onForeground() {
        if (awaitingPermission || dialog?.isShowing == true) return
        if (verified != null) return install()
        if (BuildConfig.ORIGIN.isNotBlank() && SystemClock.elapsedRealtime() >= nextCheck) check(false)
    }

    fun check(manual: Boolean) {
        if (dialog?.isShowing == true || download != null || verified != null) return
        if (manual) {
            manualRequested = true
            notice("正在检查更新")
        }
        if (checking) return
        checking = true
        io.execute {
            val latest = runCatching { fetch() }.getOrNull()
            host.runOnUiThread {
                checking = false
                if (host.isDestroyed || host.isFinishing) return@runOnUiThread
                if (!host.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
                    nextCheck = 0L
                    return@runOnUiThread
                }
                val requested = manualRequested
                manualRequested = false
                val now = SystemClock.elapsedRealtime()
                nextCheck = now + if (latest == null) 30_000L else 15 * 60_000L
                if (latest == null) {
                    if (requested) notice("暂时无法获取版本信息，请稍后重试")
                    return@runOnUiThread
                }
                if (!latest.shouldOffer(BuildConfig.VERSION_CODE, requested, offeredCode, offeredAt, now)) {
                    if (requested) dialog = host.currentVersionPrompt()
                    return@runOnUiThread
                }
                val engine = WebViewCompat.getCurrentWebViewPackage(host)?.versionName?.substringBefore('.')?.toIntOrNull()
                if (Build.VERSION.SDK_INT < latest.minSdk || (engine != null && engine < latest.minWebView)) {
                    if (requested) notice("请先更新系统或 Android 系统 WebView")
                    return@runOnUiThread
                }
                val message = "当前版本 ${BuildConfig.VERSION_NAME}  ·  " + Formatter.formatFileSize(host, latest.size) +
                    "\n\n" + latest.changes
                dialog = host.updatePrompt(latest.name, message) { download(latest) }
                offeredCode = latest.code
                offeredAt = now
            }
        }
    }

    private fun notice(text: String) = Toast.makeText(host, text, Toast.LENGTH_SHORT).show()

    private fun download(update: Update) {
        val progress = host.downloadPanel(update.name) {
            download?.cancel(true)
            download = null
        }
        dialog = progress
        download = io.submit {
            val dir = File(host.cacheDir, "updates")
            val apk = File(dir, "${update.code}.apk")
            val result = runCatching {
                dir.mkdirs()
                dir.listFiles()?.forEach { it.delete() }
                request(update.url, "GET") { response ->
                    requireApk(response, update)
                    response.inputStream.use { input ->
                        apk.outputStream().use { output ->
                            update.copyVerified(input, output) { percent ->
                                host.runOnUiThread {
                                    if (progress.isShowing) {
                                        progress.showPercent(percent)
                                    }
                                }
                            }
                        }
                    }
                }
                verifyPackage(apk, update)
            }
            if (result.isFailure) apk.delete()
            host.runOnUiThread {
                if (host.isDestroyed || host.isFinishing || !progress.isShowing) return@runOnUiThread
                download = null
                progress.dismiss()
                if (result.isFailure) {
                    dialog = host.updateFailure(result.exceptionOrNull() is IllegalArgumentException) {
                        check(true)
                    }
                    return@runOnUiThread
                }
                verified = apk
                if (host.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) install()
            }
        }
    }

    @Suppress("DEPRECATION")
    private fun verifyPackage(apk: File, update: Update) {
        val pm = host.packageManager
        val flags = if (Build.VERSION.SDK_INT >= 28) PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        val candidate = requireNotNull(pm.getPackageArchiveInfo(apk.absolutePath, flags))
        val installed = pm.getPackageInfo(host.packageName, flags)
        fun PackageInfo.code() = if (Build.VERSION.SDK_INT >= 28) longVersionCode else versionCode.toLong()
        fun PackageInfo.signer() = if (Build.VERSION.SDK_INT >= 28) signingInfo?.apkContentsSigners?.singleOrNull()
            else signatures?.singleOrNull()
        require(candidate.packageName == host.packageName && candidate.versionName == update.name)
        require(candidate.code() == update.code.toLong() && candidate.code() > installed.code())
        require(requireNotNull(installed.signer()) == candidate.signer())
    }

    private fun canInstall() = Build.VERSION.SDK_INT < 26 || host.packageManager.canRequestPackageInstalls()

    private fun install() {
        val apk = verified ?: return
        if (!apk.isFile) {
            verified = null
            notice("安装包已被清理，请重新检查更新")
            return
        }
        if (!canInstall()) {
            dialog = host.installPrompt { accepted ->
                if (!accepted) {
                    verified = null
                } else {
                    awaitingPermission = true
                    runCatching {
                        settings.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${host.packageName}".toUri()))
                    }.onFailure {
                        awaitingPermission = false
                        verified = null
                        notice("无法打开安装权限设置，请在系统设置中手动允许后重试")
                    }
                }
            }
            return
        }
        verified = null
        runCatching {
            val uri = FileProvider.getUriForFile(host, "${host.packageName}.camera", apk)
            host.startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri, apkType)
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.onFailure { notice("无法打开系统安装程序，请检查安装权限后重试") }
    }

    private fun requireApk(response: HttpsURLConnection, update: Update) {
        require(response.contentType?.substringBefore(';') == apkType)
        require(response.contentLengthLong == update.size)
    }

    private fun <T> request(url: String, method: String, action: (HttpsURLConnection) -> T): T {
        val connection = URL(url).openConnection() as HttpsURLConnection
        try {
            connection.instanceFollowRedirects = false
            connection.requestMethod = method
            connection.useCaches = false
            connection.connectTimeout = 5000
            connection.readTimeout = 5000
            connection.setRequestProperty("Accept-Encoding", "identity")
            require(connection.responseCode == 200)
            return action(connection)
        } finally {
            connection.disconnect()
        }
    }

    private fun fetch(): Update? {
        val origin = BuildConfig.ORIGIN
        val contents = request("$origin/downloads/latest.json", "GET") { response ->
            require(response.contentType?.substringBefore(';') == "application/json")
            response.inputStream.bufferedReader(Charsets.UTF_8).use { reader ->
                val text = StringBuilder()
                val buffer = CharArray(4096)
                while (true) {
                    val count = reader.read(buffer)
                    if (count < 0) break
                    text.append(buffer, 0, count)
                    require(text.length <= 65536)
                }
                text.toString()
            }
        }
        val update = Update.parse(origin, contents) ?: return null
        if (update.code > BuildConfig.VERSION_CODE) request(update.url, "HEAD") { response ->
            requireApk(response, update)
        }
        return update
    }

    fun close() {
        download?.cancel(true)
        dialog?.dismiss()
        io.shutdownNow()
    }
}

internal fun MainActivity.updatePrompt(version: String, message: String, download: () -> Unit): Dialog =
    portalSheet(dark, R.drawable.glass_update, "发现新版本 $version", message, "立即更新", "稍后") {
        if (it) download()
    }

internal fun MainActivity.installPrompt(answer: (Boolean) -> Unit): Dialog =
    portalSheet(dark, R.drawable.glass_verified, "允许云门户安装更新",
        "请在系统设置中允许安装来自云门户的应用。返回后继续安装，更新完成后可关闭此权限。", "去设置", "取消", answer)

internal fun MainActivity.updateFailure(invalid: Boolean, retry: () -> Unit): Dialog =
    portalSheet(dark, R.drawable.glass_alert, if (invalid) "安装包校验失败" else "下载失败",
        if (invalid) "已停止更新，未安装此文件。请重新检查版本。" else "请检查网络和存储空间后重试。",
        "重新检查更新", "稍后再试") { if (it) retry() }

internal fun MainActivity.downloadPanel(version: String, cancel: () -> Unit): Dialog =
    portalSheet(dark, R.drawable.glass_download, "正在下载更新 · $version", "0%", "取消下载", "取消") {
        cancel()
    }.apply {
        findViewById<Button>(R.id.guide_later).visibility = View.GONE
        val message = findViewById<TextView>(R.id.guide_message)
        val bar = ProgressBar(this@downloadPanel, null, android.R.attr.progressBarStyleHorizontal).apply {
            id = android.R.id.progress
            progressTintList = android.content.res.ColorStateList.valueOf(GlassPalette.accent(context))
        }
        val parent = message.parent as ViewGroup
        parent.addView(bar, parent.indexOfChild(message))
        showPercent(0)
        setCancelable(false)
        findViewById<View>(R.id.guide_mask).setOnClickListener(null)
    }

internal fun Dialog.showPercent(percent: Int) {
    findViewById<ProgressBar>(android.R.id.progress).progress = percent
    findViewById<TextView>(R.id.guide_message).text = if (percent == 100) "正在校验安装包…" else "云门户 Android 安装包  ·  $percent%"
}
