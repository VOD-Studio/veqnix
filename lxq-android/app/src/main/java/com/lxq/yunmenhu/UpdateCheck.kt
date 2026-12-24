package com.lxq.yunmenhu

import android.app.AlertDialog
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
    private var dialog: AlertDialog? = null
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
                    if (requested) notice("当前已是最新版本")
                    return@runOnUiThread
                }
                val engine = WebViewCompat.getCurrentWebViewPackage(host)?.versionName?.substringBefore('.')?.toIntOrNull()
                if (Build.VERSION.SDK_INT < latest.minSdk || (engine != null && engine < latest.minWebView)) {
                    if (requested) notice("请先更新系统或 Android 系统 WebView")
                    return@runOnUiThread
                }
                val message = "当前版本 ${BuildConfig.VERSION_NAME}  ·  " + Formatter.formatFileSize(host, latest.size) +
                    "\n\n" + latest.changes
                dialog = host.portalDialog()
                    .setTitle("发现新版本 " + latest.name)
                    .setMessage(message)
                    .setNegativeButton("稍后", null)
                    .setPositiveButton("立即更新") { _, _ -> download(latest) }
                    .show()
                offeredCode = latest.code
                offeredAt = now
            }
        }
    }

    private fun notice(text: String) = Toast.makeText(host, text, Toast.LENGTH_SHORT).show()

    private fun download(update: Update) {
        val bar = ProgressBar(host, null, android.R.attr.progressBarStyleHorizontal)
        val inset = (24 * host.resources.displayMetrics.density).toInt()
        bar.setPadding(inset, 0, inset, 0)
        val progress = host.portalDialog()
            .setTitle("正在下载 ${update.name}")
            .setMessage("0%")
            .setView(bar)
            .setCancelable(false)
            .setNegativeButton("取消") { _, _ ->
                download?.cancel(true)
                download = null
            }.show()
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
                                        bar.progress = percent
                                        progress.setMessage(if (percent == 100) "正在校验安装包…" else "$percent%")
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
                    notice(if (result.exceptionOrNull() is IllegalArgumentException) "安装包校验失败，已停止更新"
                        else "下载失败，请检查网络和存储空间后重试")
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
            dialog = host.portalDialog()
                .setTitle("允许云门户安装更新")
                .setMessage("请在系统设置中允许安装来自云门户的应用。返回后继续安装，更新完成后可关闭此权限。")
                .setNegativeButton("取消") { _, _ -> verified = null }
                .setOnCancelListener { verified = null }
                .setPositiveButton("去设置") { _, _ ->
                    awaitingPermission = true
                    runCatching {
                        settings.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, "package:${host.packageName}".toUri()))
                    }.onFailure {
                        awaitingPermission = false
                        verified = null
                        notice("无法打开安装权限设置，请在系统设置中手动允许后重试")
                    }
                }.show()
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
