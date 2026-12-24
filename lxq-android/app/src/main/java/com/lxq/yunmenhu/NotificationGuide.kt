package com.lxq.yunmenhu

import android.app.Activity
import android.app.Dialog
import android.app.NotificationManager
import android.content.Intent
import android.os.Build
import android.provider.Settings
import android.widget.Toast
import androidx.core.content.edit
import androidx.core.net.toUri

/** The device's notification choices outlive a chat subscription and account changes. */
internal class NotificationGuide(private val host: MainActivity) {
    private val prefs = host.getSharedPreferences("notification_guide", Activity.MODE_PRIVATE)
    private var dialog: Dialog? = null
    private val active get() = ChatNotifications.foreground && !host.isFinishing && !host.isDestroyed

    fun markRequested() = prefs.edit { putBoolean("requested", true) }

    fun offer(enabled: Boolean, answer: (Boolean) -> Unit) {
        if (enabled) {
            lockScreen()
            answer(false)
            return
        }
        if (!active || dialog != null || prefs.getBoolean("requested", false)) {
            answer(false)
            return
        }
        showGuide(R.drawable.notification_bell, "开启新消息通知？",
            "收到私聊或群聊消息时，点通知就能进入会话。默认隐藏消息正文。\n\n后台接收会保留一条静默通知，并使用少量流量。",
            "暂不开启", "开启通知", answer)
        markRequested()
    }

    fun lockScreen() {
        if (!active || dialog != null || prefs.getBoolean("lockShown", false)) return
        val vivo = listOf(Build.MANUFACTURER, Build.BRAND).any {
            it.equals("vivo", true) || it.equals("iqoo", true)
        }
        val hint = if (vivo) "如需亮屏提醒，请打开手机「设置 → 通知与状态栏 → 锁屏通知」。"
            else "如需亮屏提醒，可在手机设置中查看是否支持。"
        showGuide(R.drawable.notification_lock, "锁屏时也想看到提醒？",
            "在「聊天消息」中允许锁屏通知，还可以设置声音和振动。「消息连接」可保持静默。\n\n$hint",
            "稍后再说", "去系统设置") { accepted ->
            if (accepted && !openSettings(true)) Toast.makeText(host, "请在系统设置中打开云门户的通知管理", Toast.LENGTH_LONG).show()
        }
        prefs.edit { putBoolean("requested", true).putBoolean("lockShown", true) }
    }

    private fun showGuide(icon: Int, title: String, message: String, later: String, confirm: String, answer: (Boolean) -> Unit) {
        dialog = host.portalSheet(host.dark, icon, title, message, confirm, later) { accepted ->
            answer(active && accepted)
        }.apply { setOnDismissListener { if (dialog === it) dialog = null } }
    }

    fun openSettings(messages: Boolean): Boolean {
        if (!active) return false
        fun launch(intent: Intent) = runCatching { host.startActivity(intent) }.isSuccess
        if (Build.VERSION.SDK_INT >= 26) {
            val manager = host.getSystemService(NotificationManager::class.java)
            if (messages && manager.areNotificationsEnabled() &&
                manager.getNotificationChannel(ChatNotifications.MESSAGES) != null &&
                launch(Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, host.packageName)
                    .putExtra(Settings.EXTRA_CHANNEL_ID, ChatNotifications.MESSAGES))) return true
            if (launch(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS)
                    .putExtra(Settings.EXTRA_APP_PACKAGE, host.packageName))) return true
        }
        return launch(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, "package:${host.packageName}".toUri()))
    }

    fun close() {
        dialog?.dismiss()
        dialog = null
    }
}
