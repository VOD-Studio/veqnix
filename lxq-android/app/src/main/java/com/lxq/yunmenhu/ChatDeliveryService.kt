package com.lxq.yunmenhu

import android.app.Service
import android.app.job.JobParameters
import android.app.job.JobService
import android.content.Intent
import android.net.ConnectivityManager
import android.net.Network
import android.os.Handler
import android.os.Looper
import com.lxq.yunmenhu.BackgroundReceipt.Step
import java.net.URL
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import javax.net.ssl.HttpsURLConnection

/** 同源、只读的未读订阅。不会创建 WebView，不会携带网页登录凭据或延长登录。 */
private class Delivery(private val inbox: ChatNotifications, private val done: ((Boolean) -> Unit)? = null) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private var cursor = ""
    private var delay = 2L
    @Volatile private var stopped = false
    @Volatile private var connection: HttpsURLConnection? = null

    fun start() {
        if (stopped) return
        if (!inbox.enabled || !inbox.allowed) {
            inbox.disable()
            done?.invoke(false)
            return
        }
        val grant = inbox.grant
        val owner = inbox.owner
        val previewKey = inbox.previewKey
        worker.execute {
            val result = runCatching { fetch(owner, grant, previewKey) }
            main.post {
                if (stopped) return@post
                if (inbox.grant != grant || inbox.previewKey != previewKey) {
                    cursor = ""
                    if (done == null) start() else done.invoke(false)
                    return@post
                }
                val response = result.getOrNull()
                if (response?.first == 401 || response?.first == 403) {
                    inbox.disable()
                    done?.invoke(false)
                    return@post
                }
                if (result.isFailure) inbox.record(Step.FAILED)
                response?.second?.let {
                    inbox.record(Step.SYNCED)
                    if (previewKey.isNotEmpty() && it.previewRevoked) inbox.forgetPreview()
                    inbox.render(grant, it)
                }
                if (done != null) {
                    done.invoke(result.isFailure)
                    return@post
                }
                cursor = response?.second?.cursor.orEmpty()
                val wait = if (result.isFailure) delay * 1000 else if (cursor.isEmpty()) 350L else 0L
                delay = if (result.isFailure) (delay * 2).coerceAtMost(120) else 2L
                worker.schedule({ main.post { start() } }, wait, TimeUnit.MILLISECONDS)
            }
        }
    }

    private fun fetch(owner: String, grant: String, previewKey: String): Pair<Int, UnreadSnapshot?> {
        val request = URL(BuildConfig.ORIGIN + "/screen-api/api/im/device/unread").openConnection() as HttpsURLConnection
        connection = request
        try {
            request.instanceFollowRedirects = false
            request.useCaches = false
            request.connectTimeout = 8000
            request.readTimeout = if (cursor.isEmpty()) 12000 else 70000
            request.setRequestProperty("X-Device-Grant", grant)
            if (previewKey.isNotEmpty()) request.setRequestProperty("X-Device-Preview", previewKey)
            if (cursor.isNotEmpty()) request.setRequestProperty("X-Unread-Cursor", cursor)
            val status = request.responseCode
            if (status == 204 || status == 401 || status == 403) return status to null
            require(status == 200)
            val text = request.inputStream.bufferedReader().use { reader ->
                val raw = StringBuilder()
                val buffer = CharArray(4096)
                while (true) {
                    val length = reader.read(buffer)
                    if (length < 0) break
                    require(raw.length + length <= 262144)
                    raw.append(buffer, 0, length)
                }
                raw.toString()
            }
            val snapshot = UnreadSnapshot.parse(text, owner)
            require(snapshot.cursor != cursor)
            return status to snapshot
        } finally {
            request.disconnect()
            connection = null
        }
    }

    fun stop() {
        stopped = true
        worker.shutdownNow()
        connection?.let { request -> Thread { request.disconnect() }.start() }
    }
}

class ChatDeliveryService : Service() {
    companion object {
        internal var current: ChatDeliveryService? = null
            private set
        internal val running get() = current != null
    }
    private val inbox by lazy { ChatNotifications(this) }
    private var delivery: Delivery? = null
    private var activeGrant = ""
    private var activePreview = ""
    private val main = Handler(Looper.getMainLooper())
    private val network by lazy { getSystemService(ConnectivityManager::class.java) }
    private val changes = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            main.post {
                if (current === this@ChatDeliveryService && network != connected) {
                    connected = network
                    reconnect()
                }
            }
        }
        override fun onLost(network: Network) {
            main.post { if (network == connected) connected = null }
        }
    }
    private var connected: Network? = null

    internal fun pausePolling() {
        delivery?.stop()
        delivery = null
    }

    internal fun reconnect() {
        if (ChatSyncJob.syncing || current !== this || !inbox.enabled) return
        pausePolling()
        activeGrant = inbox.grant
        activePreview = inbox.previewKey
        inbox.record(Step.RECONNECTED)
        delivery = Delivery(inbox).also { it.start() }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (!inbox.enabled || !inbox.allowed) {
            inbox.disable()
            stopSelf()
            return START_NOT_STICKY
        }
        if (current !== this) {
            inbox.channels()
            startForeground(ChatNotifications.SERVICE_ID, inbox.connection())
            current = this
            runCatching {
                connected = network.activeNetwork
                network.registerDefaultNetworkCallback(changes)
            }
        }
        if (delivery == null || activeGrant != inbox.grant || activePreview != inbox.previewKey) reconnect()
        return START_STICKY
    }

    override fun onBind(intent: Intent?) = null
    override fun onTaskRemoved(rootIntent: Intent?) {
        inbox.scheduleBackgroundSync(removed = true)
        super.onTaskRemoved(rootIntent)
    }
    override fun onDestroy() {
        if (current === this) current = null
        runCatching { network.unregisterNetworkCallback(changes) }
        main.removeCallbacksAndMessages(null)
        pausePolling()
        inbox.record(Step.STOPPED)
        super.onDestroy()
    }
}

/** 补收期间暂停旧长轮询，避免网络半断开时漏收，也避免旧响应覆盖新计数。 */
class ChatSyncJob : JobService() {
    companion object {
        internal var syncing = false
            private set
    }
    private var delivery: Delivery? = null
    private var activeId = -1
    override fun onStartJob(params: JobParameters): Boolean {
        if (syncing || ChatNotifications.foreground && ChatDeliveryService.running) return false
        val inbox = ChatNotifications(this)
        if (!inbox.enabled || !inbox.allowed) {
            inbox.disable()
            return false
        }
        syncing = true
        activeId = params.jobId
        ChatDeliveryService.current?.pausePolling()
        inbox.record(Step.STARTED)
        val request = Delivery(inbox) { failed ->
            finishSync()
            jobFinished(params, failed && inbox.takeRetry(params.jobId))
        }
        delivery = request
        request.start()
        return true
    }

    private fun finishSync() {
        activeId = -1
        delivery?.stop()
        delivery = null
        syncing = false
        ChatDeliveryService.current?.reconnect()
    }

    override fun onStopJob(params: JobParameters): Boolean {
        if (params.jobId != activeId) return false
        finishSync()
        return ChatNotifications(this).takeRetry(params.jobId)
    }

    override fun onDestroy() {
        if (delivery != null) finishSync()
        super.onDestroy()
    }
}
