package com.lxq.yunmenhu

enum class Failure(val tip: String) {
    CONFIG("请先配置可信的 HTTPS 测试站点。"),
    ENGINE("需要 Android 系统 WebView 111 或更高版本。请在系统设置中启用 WebView，通过系统更新或设备厂商应用商店更新 WebView 或 Chrome，然后重试。"),
    DOCUMENT("未能加载门户页面，请检查网络连接后重试。"),
    SERVICE("服务暂时不可用，请稍后重试。"),
    TLS("此连接无法通过安全验证，请检查设备时间或联系站点管理员。"),
    SCRIPT("门户脚本解析失败，请更新系统 WebView 后重试。"),
    NOT_READY("门户未能按时启动，请稍后重试。"),
    RENDERER("页面进程已停止。为避免重复提交，未自动恢复。")
}

class Startup {
    var document = false
    var ready = false
    private var rebuilt = false

    fun timeout(): Failure? = when {
        ready -> null
        !document -> Failure.DOCUMENT
        else -> Failure.NOT_READY
    }

    fun canRebuild(route: String?): Boolean {
        if (rebuilt || route == null) return false
        rebuilt = true
        return true
    }
}
