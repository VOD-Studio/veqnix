package com.lxq.yunmenhu

import java.security.MessageDigest
import java.security.SecureRandom
import kotlin.io.encoding.Base64

/** One foreground authorization. Never persist the proof, browser cookies or callback. */
class Handoff(private val origin: String) {
    class Ticket(val provider: String, val mode: String, val verifier: String, val expiresAt: Long) {
        var transaction: String? = null
        var code: String? = null
    }

    private var current: Ticket? = null
    private val hex = "[0-9a-f]{64}"
    private val callback = Regex(Regex.escape(origin + "/app/oauth/callback#") + "code=($hex)&transaction=($hex)")

    fun clear() { current = null }

    fun start(provider: String, mode: String, now: Long): String? {
        if (provider !in setOf("google", "qq", "qqandroid") || mode !in setOf("bind", "login")) return null
        val random = ByteArray(32).also { SecureRandom().nextBytes(it) }
        val verifier = Base64.UrlSafe.encode(random).trimEnd('=')
        current = Ticket(provider, mode, verifier, now + 420_000)
        val challenge = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return Base64.UrlSafe.encode(challenge).trimEnd('=')
    }

    private fun pending(now: Long): Ticket? {
        if (now >= (current?.expiresAt ?: 0L)) clear()
        return current
    }

    fun open(transaction: String, now: Long): String? {
        val pending = pending(now) ?: return null
        if (pending.provider == "qqandroid" || pending.transaction != null || !Regex(hex).matches(transaction)) return null
        pending.transaction = transaction
        return "$origin/screen-api/auth/social/app/start?transaction=$transaction"
    }

    fun openQq(transaction: String, now: Long): Ticket? {
        val ticket = pending(now) ?: return null
        if (ticket.provider != "qqandroid" || ticket.transaction != null || !Regex(hex).matches(transaction)) return null
        ticket.transaction = transaction
        return ticket
    }

    fun finishQq(ticket: Ticket, code: String?, now: Long): Boolean {
        if (pending(now) !== ticket || ticket.provider != "qqandroid" || ticket.transaction == null) return false
        clear()
        ticket.code = code?.takeIf { Regex(hex).matches(it) }
        return true
    }

    fun take(url: String, now: Long): Ticket? {
        val pending = pending(now) ?: return null
        val match = callback.matchEntire(url) ?: return null
        if (pending.provider == "qqandroid" || match.groupValues[2] != pending.transaction) return null
        clear()
        pending.code = match.groupValues[1]
        return pending
    }
}
