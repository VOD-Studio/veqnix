package com.lxq.yunmenhu

import android.app.Activity
import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.webkit.CookieManager
import androidx.core.content.edit
import com.tencent.connect.common.Constants
import com.tencent.connect.share.QQShare
import com.tencent.tauth.IUiListener
import com.tencent.tauth.Tencent
import com.tencent.tauth.UiError
import org.json.JSONObject
import java.net.SocketTimeoutException
import java.net.URL
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

internal object QqSharing {
    fun supported(context: Context): Boolean =
        runCatching { Tencent.isSupportShareToQQ(context) }.getOrDefault(false)
}

/** 登录和分享使用同一份 SDK 说明。只记住本机对当前应用 ID 的同意，不保存 QQ 身份或分享内容。 */
internal object QqSdkConsent {
    private fun preferences(context: Context) = context.getSharedPreferences("qq_sdk_consent", Context.MODE_PRIVATE)

    fun granted(context: Context) = preferences(context).getBoolean(BuildConfig.QQ_ID, false)

    fun grantAndCreate(context: Context): Tencent {
        if (!granted(context)) preferences(context).edit { putBoolean(BuildConfig.QQ_ID, true) }
        Tencent.setIsPermissionGranted(true)
        return requireNotNull(Tencent.createInstance(BuildConfig.QQ_ID, context.applicationContext))
    }
}

/** 仅在用户主动邀请时打开 QQ：定向信息由原生层获取，是否显示好友预览由 QQ 决定。 */
class QqShareActivity : Activity(), IUiListener {
    private var panel: Dialog? = null
    private val io = Executors.newSingleThreadExecutor()
    private var directed = false
    private var fallbackReason = "需要双方使用手机 QQ 绑定云门户，且你收到过对方的有效私信。也请确认双方是 QQ 好友。"
    private var pending: Runnable? = null
    private var resumed = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null || !QqSharing.supported(this)) return complete("error")
        if (QqSdkConsent.granted(this)) return prepare()
        panel = portalSheet(intent.getBooleanExtra("dark", false), R.drawable.guide_qq, "通过 QQ 分享邀请",
            "登录或主动分享邀请时，腾讯 QQ 互联 SDK 将读取必要的设备与应用信息。请在手机 QQ 中确认并发送。",
            "同意并打开 QQ", "取消") { if (it) prepare() else complete("cancelled") }
    }

    private fun prepare() {
        val peer = intent.getStringExtra("inviteeId")
        val sender = Portal(BuildConfig.ORIGIN).inviteUser(intent.getStringExtra("targetUrl"))
        if (peer == null || sender == null) return manual("邀请卡片缺少有效的好友信息。")
        val token = CookieManager.getInstance().getCookie(BuildConfig.ORIGIN).orEmpty()
            .split(';').map { it.trim() }.firstOrNull { it.startsWith("Admin-Token=") }
            ?.substringAfter('=')?.takeIf { it.isNotBlank() } ?: return complete("error")
        io.execute {
            val result = runCatching { recipient(peer, sender, token) }
                .recoverCatching {
                    if (it !is SocketTimeoutException) throw it
                    fallbackReason = "查询好友超时，请稍后重试。"
                    null
                }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (result.isFailure) return@runOnUiThread complete("error")
                whenForeground { result.getOrNull()?.let { share(it) } ?: manual(fallbackReason) }
            }
        }
    }

    // 只向本站 HTTPS 接口提交登录态，禁用重定向和缓存，OpenID 不返回 WebView。
    private fun recipient(peer: String, sender: String, token: String): String? {
        val request = URL(BuildConfig.ORIGIN + "/screen-api/api/im/users/$peer/qq-invite/recipient")
            .openConnection() as HttpsURLConnection
        try {
            request.instanceFollowRedirects = false
            request.useCaches = false
            request.connectTimeout = 4000
            request.readTimeout = 5000
            request.requestMethod = "POST"
            request.setRequestProperty("Authorization", "Bearer $token")
            request.setRequestProperty("X-QQ-App-Id", BuildConfig.QQ_ID)
            request.setRequestProperty("X-Invite-From", sender)
            val status = request.responseCode
            // 临时服务故障不影响已取得的普通卡片。会话失效及业务拒绝不能绕过。
            if (status in 500..599 || status == 429) {
                fallbackReason = "好友查询暂不可用，请稍后重试。"
                return null
            }
            when (request.getHeaderField("X-Invite-Status")) {
                "limited" -> fallbackReason = "邀请过于频繁，请等待一分钟再试。"
                "unavailable" -> fallbackReason = "当前版本无法使用定向分享，请检查应用版本和站点配置。"
            }
            check(status == 200)
            val response = JSONObject(request.inputStream.bufferedReader().use { it.readText() })
            check(response.optInt("code") == 200)
            return QqInvite.extension(response.optJSONObject("data"), BuildConfig.QQ_ID)
        } finally { request.disconnect() }
    }

    private fun whenForeground(action: Runnable) {
        if (isFinishing || isDestroyed) return
        if (resumed) action.run() else pending = action
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        val action = pending
        pending = null
        action?.run()
    }

    override fun onPause() {
        resumed = false
        super.onPause()
    }

    private fun manual(reason: String) {
        panel = portalSheet(intent.getBooleanExtra("dark", false), R.drawable.guide_qq,
            "暂时无法预选 QQ 好友", reason, "手动选择好友", "取消") {
            if (it) share(null) else complete("cancelled")
        }
    }

    private fun share(extension: String?) {
        directed = extension != null
        runCatching {
            val client = QqSdkConsent.grantAndCreate(this)
            val params = Bundle().apply {
                putInt(QQShare.SHARE_TO_QQ_KEY_TYPE, QQShare.SHARE_TO_QQ_TYPE_DEFAULT)
                putString(QQShare.SHARE_TO_QQ_TITLE, intent.getStringExtra("title"))
                putString(QQShare.SHARE_TO_QQ_SUMMARY, intent.getStringExtra("summary"))
                putString(QQShare.SHARE_TO_QQ_TARGET_URL, intent.getStringExtra("targetUrl"))
                putString(QQShare.SHARE_TO_QQ_IMAGE_URL, intent.getStringExtra("imageUrl"))
                putString(QQShare.SHARE_TO_QQ_APP_NAME, intent.getStringExtra("appName"))
            }
            extension?.let { params.putString(QQShare.SHARE_TO_QQ_EXT_JSON, it) }
            client.shareToQQ(this, params, this)
        }.onFailure { complete("error") }
    }

    @Deprecated("QQ 互联 SDK 使用原始分享请求码")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == Constants.REQUEST_QQ_SHARE &&
            !Tencent.onActivityResultData(requestCode, resultCode, data, this) && !isFinishing) {
            complete("error")
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    private fun complete(status: String) {
        if (isFinishing || isDestroyed) return
        setResult(RESULT_OK, Intent().putExtra("status", status))
        finish()
    }

    override fun onComplete(result: Any?) = complete("sent")
    override fun onCancel() = complete("cancelled")
    override fun onError(error: UiError?) {
        if (directed && QqInvite.canPickManually(error?.errorCode, error?.errorDetail)) {
            directed = false
            window.decorView.post { whenForeground { manual("QQ 无法识别这位好友，请确认好友关系和当前登录账号。") } }
            return
        }
        complete("error")
    }
    override fun onWarning(code: Int) = Unit
    override fun onDestroy() {
        pending = null
        io.shutdownNow()
        panel?.dismiss()
        super.onDestroy()
    }
}
