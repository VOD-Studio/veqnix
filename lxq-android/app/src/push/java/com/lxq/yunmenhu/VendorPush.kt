package com.lxq.yunmenhu

import android.content.Context
import cn.jiguang.api.utils.JCollectionAuth
import cn.jpush.android.api.JPushInterface
import cn.jpush.android.service.JCommonService
import cn.jpush.android.service.JPushMessageReceiver

class PortalPushService : JCommonService()

class PortalPushReceiver : JPushMessageReceiver() {
    override fun onRegister(context: Context, registrationId: String) {
        if (ChatNotifications(context).vendorEnabled) VendorPush.onRegistered?.invoke()
    }
}

internal object VendorPush {
    var onRegistered: (() -> Unit)? = null
    private var started = false

    fun start(context: Context) {
        if (started) return
        val app = context.applicationContext
        JCollectionAuth.enableAutoWakeup(app, false)
        JCollectionAuth.enableDynamicLoad(app, false)
        JCollectionAuth.setAuth(app, true)
        JPushInterface.init(app)
        JPushInterface.resumePush(app)
        started = true
    }

    fun stop(context: Context) {
        started = false
        val app = context.applicationContext
        try {
            JPushInterface.stopPush(app)
            JPushInterface.clearAllNotifications(app)
        } finally {
            JCollectionAuth.setAuth(app, false)
        }
    }

    fun registration(context: Context): String =
        JPushInterface.getRegistrationID(context.applicationContext).orEmpty()
}
