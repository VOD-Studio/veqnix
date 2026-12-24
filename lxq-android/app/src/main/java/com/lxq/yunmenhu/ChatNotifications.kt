package com.lxq.yunmenhu

import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.job.JobInfo
import android.app.job.JobScheduler
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Process
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.core.content.edit
import com.lxq.yunmenhu.BackgroundReceipt.Step
import org.json.JSONObject
import java.util.UUID

internal class ChatNotifications(private val context: Context) {
    companion object {
        const val MESSAGES = "chat.messages"
        private const val CONNECTION = "chat.connection"
        private const val JOB = 6621
        internal const val BACKGROUND_SYNC = 6624
        private const val MESSAGE_ID = 6622
        const val SERVICE_ID = 6623
        const val OPEN = "com.lxq.yunmenhu.CHAT"
        var foreground = false
        var reading = ""
    }

    private val prefs = context.getSharedPreferences("chat_notifications", Context.MODE_PRIVATE)
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val jobs = context.getSystemService(JobScheduler::class.java)
    val owner get() = prefs.getString("owner", "").orEmpty()
    val grant get() = prefs.getString("subscription", "").orEmpty()
    val previewKey get() = prefs.getString("previewKey", "").orEmpty()
    val enabled get() = ownerPattern.matches(owner) && grantPattern.matches(grant) &&
        prefs.getString("origin", "") == BuildConfig.ORIGIN
    val allowed get() = manager.areNotificationsEnabled() && (Build.VERSION.SDK_INT < 26 ||
        manager.getNotificationChannel(MESSAGES)?.importance != NotificationManager.IMPORTANCE_NONE)
    private val instance get() = prefs.getString("pushInstance", "").orEmpty()
    val vendorEnabled get() = BuildConfig.PUSH_KEY.isNotEmpty() && enabled && instance.isNotEmpty()

    fun vendorStatus(response: JSONObject) {
        if (BuildConfig.PUSH_KEY.isEmpty()) return
        response.put("pushKey", BuildConfig.PUSH_KEY).put("pushEnabled", vendorEnabled)
        if (vendorEnabled && allowed) {
            val rid = runCatching {
                VendorPush.start(context)
                VendorPush.registration(context)
            }.getOrDefault("")
            if (rid.isNotBlank()) response.put("registration", JSONObject()
                .put("appKey", BuildConfig.PUSH_KEY).put("rid", rid).put("instance", instance))
        }
    }

    fun changeVendor(on: Boolean) {
        if (on) {
            require(BuildConfig.PUSH_KEY.isNotEmpty() && enabled && allowed)
            if (!vendorEnabled) prefs.edit().putString("pushInstance", UUID.randomUUID().toString()).apply()
            VendorPush.start(context)
        } else if (instance.isNotEmpty()) {
            prefs.edit().remove("pushInstance").apply()
            runCatching { VendorPush.stop(context) }
        }
    }

    fun vendorTarget(intent: Intent): String? {
        if (!vendorEnabled || !allowed || intent.action != "${context.packageName}.OPEN_PUSH") return null
        return pushTarget(intent.getStringExtra("JMessageExtra"), instance)
    }

    fun channels() {
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(MESSAGES, "聊天消息", NotificationManager.IMPORTANCE_HIGH).apply {
                setShowBadge(true)
                enableVibration(true)
                lockscreenVisibility = Notification.VISIBILITY_PRIVATE
            })
            manager.createNotificationChannel(NotificationChannel(CONNECTION, "消息连接", NotificationManager.IMPORTANCE_LOW).apply {
                setShowBadge(false)
                setSound(null, null)
                lockscreenVisibility = Notification.VISIBILITY_SECRET
            })
        }
    }

    fun connection(): Notification {
        val open = PendingIntent.getActivity(context, 0, Intent(context, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        return NotificationCompat.Builder(context, CONNECTION).setSmallIcon(R.drawable.ic_chat)
            .setContentTitle("云门户消息服务").setContentText("后台接收已开启，可在「我的」中关闭")
            .setVisibility(NotificationCompat.VISIBILITY_SECRET).setBadgeIconType(NotificationCompat.BADGE_ICON_NONE)
            .setPriority(NotificationCompat.PRIORITY_LOW).setSilent(true).setOngoing(true)
            .setShowWhen(false).setContentIntent(open).build()
    }

    fun enable(account: String, subscription: String) {
        require(ownerPattern.matches(account) && grantPattern.matches(subscription) && allowed)
        if (owner != account || grant != subscription || !enabled) {
            disable()
            prefs.edit().putString("owner", account).putString("subscription", subscription)
                .putString("origin", BuildConfig.ORIGIN).putString("nonce", UUID.randomUUID().toString()).apply()
        }
        if (jobs.getPendingJob(JOB) == null) {
            jobs.schedule(JobInfo.Builder(JOB, ComponentName(context, ChatSyncJob::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY).setPersisted(true)
                .setPeriodic(15 * 60_000L).build())
        }
        ContextCompat.startForegroundService(context, Intent(context, ChatDeliveryService::class.java))
    }

    fun changePreview(token: String) {
        require(enabled && (token.isEmpty() || (allowed && grantPattern.matches(token))))
        if (token == previewKey) return
        if (token.isEmpty()) forgetPreview()
        else prefs.edit { putString("previewKey", token) }
        ContextCompat.startForegroundService(context, Intent(context, ChatDeliveryService::class.java))
    }

    fun forgetPreview() {
        prefs.edit { remove("previewKey") }
        // Remove identifying text even when the phone is offline.
        val counts = JSONObject(prefs.getString("counts", "{}")!!)
        render(grant, UnreadSnapshot("", counts.keys().asSequence().associateWith { counts.getInt(it) }))
    }

    private fun receipt() = BackgroundReceipt(JSONObject(prefs.getString("receipt", "{}")!!))

    fun backgroundReport() = receipt().describe(Process.getStartElapsedRealtime())

    fun record(step: Step) {
        if (foreground || !enabled || (step != Step.LEFT && !prefs.contains("receipt"))) return
        val log = if (step == Step.LEFT) BackgroundReceipt() else receipt()
        if (log.record(step, System.currentTimeMillis(), Process.getStartElapsedRealtime())) {
            prefs.edit { putString("receipt", log.toString()) }
        }
    }

    fun scheduleBackgroundSync(removed: Boolean = false) {
        if (foreground || !enabled || !allowed) return
        if (!removed || !prefs.contains("receipt")) record(Step.LEFT)
        if (removed) record(Step.REMOVED)
        // 部分系统直接清理进程，无法等到 onTaskRemoved。已有任务不延后。
        val queued = runCatching {
            if (jobs.getPendingJob(BACKGROUND_SYNC) != null) {
                if (removed) return
                true
            } else {
                prefs.edit { remove("syncRetried") }
                jobs.schedule(JobInfo.Builder(BACKGROUND_SYNC, ComponentName(context, ChatSyncJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setMinimumLatency(10_000L).setOverrideDeadline(20_000L).build()) == JobScheduler.RESULT_SUCCESS
            }
        }.getOrDefault(false)
        record(if (queued) Step.QUEUED else Step.REJECTED)
    }

    fun takeRetry(jobId: Int): Boolean {
        if (jobId != BACKGROUND_SYNC || foreground || ChatDeliveryService.running || !enabled ||
            !allowed || prefs.getBoolean("syncRetried", false)) return false
        prefs.edit { putBoolean("syncRetried", true) }
        return true
    }

    fun disable() {
        changeVendor(false)
        prefs.edit().clear().apply()
        reading = ""
        jobs.cancel(JOB)
        jobs.cancel(BACKGROUND_SYNC)
        context.stopService(Intent(context, ChatDeliveryService::class.java))
        manager.activeNotifications.filter { it.id == MESSAGE_ID }.forEach { manager.cancel(it.tag, it.id) }
    }

    fun target(intent: Intent): String? {
        if (!enabled || intent.action != OPEN || intent.getStringExtra("nonce") != prefs.getString("nonce", "")) return null
        return intent.getStringExtra("chat")?.takeIf { chatPattern.matches(it) }
    }

    fun read(key: String) {
        if (!chatPattern.matches(key)) return
        manager.cancel(key, MESSAGE_ID)
        val last = JSONObject(prefs.getString("counts", "{}")!!)
        if (last.has(key)) {
            last.remove(key)
            prefs.edit().putString("counts", last.toString()).apply()
        }
    }

    // 在主线程串行处理，过期请求及已切换账号的响应不能恢复通知。
    @SuppressLint("MissingPermission")
    fun render(subscription: String, snapshot: UnreadSnapshot) {
        if (!enabled || grant != subscription || !allowed) return
        val previous = JSONObject(prefs.getString("counts", "{}")!!)
        val active = manager.activeNotifications.filter { it.id == MESSAGE_ID && it.tag != null }.associateBy { it.tag!! }
        val counts = snapshot.counts.filterKeys { !foreground || reading != it }
        (active.keys - counts.keys).forEach { manager.cancel(it, MESSAGE_ID) }
        for ((key, count) in counts) {
            val old = previous.optInt(key)
            // 尊重用户划掉的通知，只有新增未读才重新显示。
            if (count <= old && key !in active) continue
            val detail = if (previewKey.isEmpty()) null else snapshot.previews[key]
            val title = detail?.title ?: if (key.startsWith('g')) "群聊消息" else "私聊消息"
            val text = detail?.text ?: "你有 $count 条未读消息"
            val extras = active[key]?.notification?.extras
            if (count == old && extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString() == title &&
                extras.getCharSequence(Notification.EXTRA_TEXT)?.toString() == text) continue
            val intent = Intent(context, MainActivity::class.java).setAction(OPEN)
                .setType("application/x-yunmenhu-$key")
                .putExtra("nonce", prefs.getString("nonce", "")).putExtra("chat", key)
            val open = PendingIntent.getActivity(context, 1, intent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
            val hidden = NotificationCompat.Builder(context, MESSAGES).setSmallIcon(R.drawable.ic_chat)
                .setContentTitle("云门户").setContentText("你有新的聊天消息").build()
            val builder = NotificationCompat.Builder(context, MESSAGES).setSmallIcon(R.drawable.ic_chat)
                .setContentTitle(title).setContentText(text).setNumber(count)
                .setContentIntent(open).setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_MESSAGE)
                .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(hidden)
                .setPriority(NotificationCompat.PRIORITY_HIGH).setDefaults(Notification.DEFAULT_ALL)
            if (detail != null) builder.setStyle(NotificationCompat.BigTextStyle().bigText(text))
            if (foreground || count <= old) builder.setSilent(true)
            manager.notify(key, MESSAGE_ID, builder.build())
            if (count > old) record(Step.POSTED)
        }
        prefs.edit().putString("counts", JSONObject(counts).toString()).apply()
    }
}
