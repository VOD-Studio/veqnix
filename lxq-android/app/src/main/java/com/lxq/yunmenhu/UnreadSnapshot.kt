package com.lxq.yunmenhu

import org.json.JSONObject

internal val ownerPattern = Regex("[1-9][0-9]{0,18}")
internal val chatPattern = Regex("g?[1-9][0-9]{0,18}")
internal val grantPattern = Regex("[a-f0-9]{64}")

internal data class MessagePreview(val title: String, val text: String)

internal data class UnreadSnapshot(val cursor: String, val counts: Map<String, Int>,
                                   val previews: Map<String, MessagePreview> = emptyMap(),
                                   val previewRevoked: Boolean = false) {
    companion object {
        fun parse(raw: String, owner: String): UnreadSnapshot {
            val body = JSONObject(raw)
            require(body.getString("owner") == owner)
            val cursor = body.getString("cursor")
            require(grantPattern.matches(cursor))
            val counts = body.getJSONObject("counts")
            val unread = counts.keys().asSequence().associateWith { key ->
                require(chatPattern.matches(key))
                (counts.get(key) as Int).also { require(it > 0) }
            }
            val revoked = body.opt("previewAllowed") == false
            val details = body.optJSONObject("previews")
            val previews = mutableMapOf<String, MessagePreview>()
            if (!revoked && details != null) {
                for (key in unread.keys) {
                    val item = details.optJSONObject(key) ?: continue
                    val title = item.opt("title") as? String ?: continue
                    val text = item.opt("text") as? String ?: continue
                    if (title.isBlank() || text.isBlank() || title.length > 160 || text.length > 240) continue
                    previews[key] = MessagePreview(title, text)
                }
            }
            return UnreadSnapshot(cursor, unread, previews, revoked)
        }
    }
}
