package com.lxq.yunmenhu

import android.app.Activity
import android.app.Dialog
import android.content.res.Configuration
import android.content.Intent
import android.os.Bundle
import android.view.Gravity
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import com.tencent.connect.common.Constants
import com.tencent.tauth.IUiListener
import com.tencent.tauth.Tencent
import com.tencent.tauth.UiError
import org.json.JSONObject
import java.net.URL
import java.util.concurrent.Executors
import javax.net.ssl.HttpsURLConnection

/** Only an opaque single-use receipt returns to the portal. Never send QQ tokens to JavaScript. */
class QqLoginActivity : Activity(), IUiListener {
    private val io = Executors.newSingleThreadExecutor()
    private var sdk: Tencent? = null
    private var received = false
    private var panel: Dialog? = null
    private var dark = false
    private lateinit var transaction: String
    private lateinit var verifier: String

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (savedInstanceState != null) return failed()
        transaction = intent.getStringExtra("transaction") ?: return failed()
        verifier = intent.getStringExtra("verifier") ?: return failed()
        dark = intent.getBooleanExtra("dark",
            resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES)
        intent.replaceExtras(Bundle())
        panel = portalSheet(dark, R.drawable.guide_qq, "使用手机 QQ 授权",
            "即将跳转至手机 QQ 完成身份验证。登录或主动分享邀请时，腾讯 QQ 互联 SDK 将读取必要的设备与应用信息。",
            "同意并打开 QQ", "取消") { if (it) login() else finish() }
    }

    private fun showVerification() {
        val progress = Dialog(this, if (dark) R.style.PortalDialogDark else R.style.PortalDialogLight)
        val size = (24 * resources.displayMetrics.density).toInt()
        progress.window?.setBackgroundDrawable(GlassPalette.wash(this, GlassPalette.card(this, dark)).apply {
            cornerRadius = size.toFloat()
        })
        progress.setContentView(LinearLayout(progress.context).apply {
            gravity = Gravity.CENTER
            setPadding(size, size, size, size)
            addView(ProgressBar(context).apply {
                indeterminateTintList = android.content.res.ColorStateList.valueOf(GlassPalette.accent(context))
            }, size, size)
            addView(TextView(context).apply {
                setText(R.string.qq_verifying)
                setTextColor(GlassPalette.ink(dark))
                textSize = 15f
                setPaddingRelative(size / 2, 0, 0, 0)
            })
        })
        progress.setCancelable(false)
        progress.show()
        panel = progress
    }

    private fun login() {
        runCatching {
            val client = QqSdkConsent.grantAndCreate(this)
            sdk = client
            check(client.isSupportSSOLogin(this))
            client.logout(applicationContext)
            check(client.login(this, "get_user_info", this) == 1)
        }.onFailure { failed() }
    }

    @Deprecated("QQ 互联 SDK 使用原始授权请求码")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        if (requestCode == Constants.REQUEST_LOGIN || requestCode == Constants.REQUEST_APPBAR) {
            if (!Tencent.onActivityResultData(requestCode, resultCode, data, this) && !received && !isFinishing) {
                failed()
            }
        }
        super.onActivityResult(requestCode, resultCode, data)
    }

    override fun onComplete(result: Any?) {
        if (received || isFinishing || isDestroyed) return
        received = true
        val token = (result as? JSONObject)?.optString("access_token")?.takeIf { it.isNotBlank() } ?: return failed()
        showVerification()
        io.execute {
            val receipt = runCatching { verify(token) }.getOrNull()
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                if (receipt == null) return@runOnUiThread failed()
                setResult(RESULT_OK, Intent().putExtra("receipt", receipt))
                finish()
            }
        }
    }

    private fun verify(token: String): String {
        val request = URL(BuildConfig.ORIGIN + "/screen-api/auth/social/app/qq-native").openConnection() as HttpsURLConnection
        try {
            request.instanceFollowRedirects = false
            request.connectTimeout = 8000
            request.readTimeout = 15000
            request.requestMethod = "POST"
            request.doOutput = true
            request.useCaches = false
            request.setRequestProperty("Origin", BuildConfig.ORIGIN)
            request.setRequestProperty("Content-Type", "application/json")
            val payload = JSONObject().put("provider", "qqandroid").put("accessToken", token)
                .put("transaction", transaction).put("verifier", verifier).toString()
            request.outputStream.use { it.write(payload.toByteArray()) }
            check(request.responseCode == 200)
            val response = JSONObject(request.inputStream.bufferedReader().use { it.readText() })
            check(response.getInt("code") == 200)
            return response.getJSONObject("data").getString("code")
        } finally { request.disconnect() }
    }

    private fun failed() {
        setResult(RESULT_CANCELED, Intent().putExtra("failed", true))
        finish()
    }
    override fun onError(error: UiError?) { if (!received && !isFinishing) failed() }
    override fun onCancel() { if (!received && !isFinishing) finish() }
    override fun onWarning(code: Int) = Unit
    override fun onDestroy() {
        panel?.dismiss()
        io.shutdownNow()
        runCatching { sdk?.logout(applicationContext) }
        super.onDestroy()
    }
}
