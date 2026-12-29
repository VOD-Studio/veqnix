package com.lxq.yunmenhu

import java.net.URI
import org.json.JSONObject

enum class Destination { PAGE, EXTERNAL, HOME, BLOCK }

class Portal(val origin: String) {
    private val site = URI.create(origin)
    private val pages = Regex(
        "/(?:jobs|progress|login|register|forgot-password|me|my-resumes|assistant|subscribe|chat|music|bind-email|" +
            "forum(?:/[0-9]+)?|(?:moments|job)/[0-9]+|(?:flow|apply/success|resume/share)/[A-Za-z0-9_-]+|" +
            "game(?:/(?:pelican|(?:gomoku|ddz|nms|mahjong|werewolf)(?:/(?:history|room/[0-9]+))?))?)?/?"
    )
    private val blocked = Regex("/(?:admin|hr|download|redirect|401|lock)(?:/.*)?", RegexOption.IGNORE_CASE)
    private val invite = Regex(Regex.escape(origin + "/app/qq-invite?user=") + "([1-9][0-9]{0,18})")

    fun emailEntry(url: String?): String? =
        if (url == origin + "/app/verify-email") "/me?tab=security&method=email" else null

    // Only native entry points accept this scheme. WebView and sharing stay HTTPS-only.
    fun incomingInvite(url: String?, packageName: String): String? {
        val prefix = "$packageName://invite/chat?user="
        return if (url != null && url.startsWith(prefix))
            inviteUser(origin + "/app/qq-invite?user=" + url.removePrefix(prefix))
        else {
            val base = origin + "/app/qq-invite?"
            if (url == null || !url.startsWith(base) || url.length > 1024) return null
            val parts = url.removePrefix(base).split('&')
            val user = parts.singleOrNull { it.startsWith("user=") } ?: return null
            // Only ignore inert source markers at the external HTTPS entry point.
            if (parts.any { it != user && !Regex("(?:from|share_source|isappinstalled|_wv|_wwv|_t|source|share_from)=[a-zA-Z0-9_.-]{1,80}").matches(it) }) return null
            inviteUser(base + user)
        }
    }

    fun inviteUser(url: String?): String? =
        invite.matchEntire(url.orEmpty())?.groupValues?.get(1)?.takeIf { it.toLongOrNull() != null }

    private fun URI.httpsPort() = if (port == -1) 443 else port

    fun sameOrigin(uri: URI): Boolean = uri.scheme == "https" && uri.host != null &&
        uri.rawUserInfo == null && !uri.rawAuthority.endsWith(":") &&
        uri.host.equals(site.host, true) && uri.httpsPort() == site.httpsPort()

    fun sameOrigin(url: String?): Boolean =
        url != null && runCatching { sameOrigin(URI(url)) }.getOrDefault(false)

    fun shareCard(data: JSONObject): Map<String, String>? {
        val fields = mapOf("title" to 30, "summary" to 40, "targetUrl" to 2048, "imageUrl" to 2048, "appName" to 3)
        val card = fields.mapValues { (name, limit) ->
            val value = data.opt(name) as? String ?: return null
            if (value.isBlank() || value.codePointCount(0, value.length) > limit || value.any { it.isISOControl() }) return null
            value
        }
        // 不接受网页传入的 OpenID。仅允许专用邀请链接申请原生定向信息。
        val peer = data.opt("inviteeId") as? String
        val extra = if (peer != null && peer.matches(Regex("[1-9][0-9]{0,18}")) && peer.toLongOrNull() != null &&
            inviteUser(card["targetUrl"]) != null) mapOf("inviteeId" to peer) else emptyMap()
        return (card + extra).takeIf {
            it["appName"] == "云门户" && sameOrigin(it["targetUrl"]) && sameOrigin(it["imageUrl"])
        }
    }

    fun classify(url: String?): Destination {
        val uri = runCatching { URI(url ?: "") }.getOrNull() ?: return Destination.BLOCK
        if (uri.scheme != "https" || uri.rawUserInfo != null || uri.host == null ||
            uri.port !in -1..65535 || uri.port == 0 || uri.rawAuthority.endsWith(":")) return Destination.BLOCK
        if (!sameOrigin(uri)) {
            return if (uri.host.equals(site.host, true)) Destination.BLOCK else Destination.EXTERNAL
        }
        val path = uri.rawPath.ifEmpty { "/" }
        return when {
            path.contains("//") || '%' in path || ".." in path -> Destination.BLOCK
            blocked.matches(path) -> Destination.HOME
            pages.matches(path) || inviteUser(url) != null -> Destination.PAGE
            path in setOf("/privacy", "/terms", "/privacy.html", "/terms.html") -> Destination.EXTERNAL
            else -> Destination.BLOCK
        }
    }

    // Save only known GET route paths. Never put authentication state, queries or shared links into a Bundle.
    fun restorable(url: String?): String? {
        if (classify(url) != Destination.PAGE || inviteUser(url) != null) return null
        val path = URI(url).rawPath.trimEnd('/').ifEmpty { "/" }
        return path.takeUnless {
            it in setOf("/login", "/register", "/forgot-password", "/bind-email") ||
                it.startsWith("/resume/") || it.startsWith("/apply/")
        }
    }
}
