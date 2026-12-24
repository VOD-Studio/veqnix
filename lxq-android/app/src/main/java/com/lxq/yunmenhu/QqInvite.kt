package com.lxq.yunmenhu

import org.json.JSONObject

internal object QqInvite {
    private val openid = Regex("[A-Za-z0-9_-]{1,191}")

    fun extension(data: JSONObject?, appId: String): String? {
        if (appId.isEmpty() || data == null || data.opt("appId") != appId) return null
        val target = data.opt("targetOpenid") as? String ?: return null
        val user = data.opt("userOpenid") as? String ?: return null
        if (!openid.matches(target) || !openid.matches(user) || user == target) return null
        return JSONObject().put("target_openid", target).put("user_openid", user).toString()
    }

    // ret=1 也可能表示应用校验失败，仅在 QQ 明确回传目标解析失败时重新选人。
    fun canPickManually(code: Int?, detail: String?): Boolean {
        if (code != -6 || detail.isNullOrBlank()) return false
        val result = runCatching { JSONObject(detail) }.getOrNull() ?: return false
        return result.optInt("ret") == 1 && result.optString("msg") == "无法分享给该对象"
    }
}
