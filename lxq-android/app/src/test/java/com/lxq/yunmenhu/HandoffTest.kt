package com.lxq.yunmenhu

import org.junit.Assert.*
import org.junit.Test

class HandoffTest {
    @Test fun nativeQqCannotUseBrowserLinksOrCompleteAnotherAttempt() {
        val auth = Handoff("https://portal.test")
        val id = "a".repeat(64)
        val code = "c".repeat(64)
        auth.start("qqandroid", "login", 1)
        assertNull(auth.open(id, 2))
        val first = auth.openQq(id, 3)!!
        assertNull(auth.take("https://portal.test/app/oauth/callback#code=$code&transaction=$id", 4))
        auth.start("qqandroid", "bind", 5)
        val next = auth.openQq("b".repeat(64), 6)!!
        assertFalse(auth.finishQq(first, code, 7))
        assertTrue(auth.finishQq(next, code, 8))
        assertEquals(code, next.code)
        assertFalse(auth.finishQq(next, code, 9))
    }

    @Test fun callbackIsBoundToExactOriginTransactionAndDeadline() {
        val host = "https://test.example:8443"
        val transaction = "a".repeat(64)
        val url = "$host/app/oauth/callback#code=${"b".repeat(64)}&transaction=$transaction"
        val auth = Handoff(host)
        assertNull(auth.open(transaction, 1))
        assertNull(auth.start("wechat", "login", 1))
        assertEquals(43, auth.start("qq", "bind", 1)!!.length)
        assertEquals("$host/screen-api/auth/social/app/start?transaction=$transaction", auth.open(transaction, 2))
        assertNull(auth.take(url.replace("8443", "8444"), 3))
        assertNull(auth.take(url.replace(transaction, "f".repeat(64)), 3))
        assertEquals("bind", auth.take(url, 3)?.mode)
        assertNull(auth.take(url, 4))
        auth.start("google", "login", 1)
        auth.open(transaction, 2)
        assertNull(auth.take(url, 420001))
    }
}
