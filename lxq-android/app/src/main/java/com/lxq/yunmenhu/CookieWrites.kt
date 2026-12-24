package com.lxq.yunmenhu

import android.webkit.CookieManager
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Coalesce lifecycle and same-origin notifications, with no Cookie reads. */
object CookieWrites {
    private val worker = Executors.newSingleThreadScheduledExecutor()
    private var queued = false

    @Synchronized fun flushSoon() {
        if (queued) return
        queued = true
        worker.schedule({
            synchronized(this) { queued = false }
            CookieManager.getInstance().flush()
        }, 120, TimeUnit.MILLISECONDS)
    }
}
