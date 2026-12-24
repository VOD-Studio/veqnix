package com.lxq.yunmenhu

import android.content.Context

/** Ordinary builds do not link or initialize any external messaging service. */
internal object VendorPush {
    var onRegistered: (() -> Unit)? = null
    fun start(context: Context) = Unit
    fun stop(context: Context) = Unit
    fun registration(context: Context): String = ""
}
