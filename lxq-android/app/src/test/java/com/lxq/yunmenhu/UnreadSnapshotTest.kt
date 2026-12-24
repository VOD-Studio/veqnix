package com.lxq.yunmenhu

import org.junit.Assert.*
import org.junit.Test

class UnreadSnapshotTest {
    private fun parse(counts: String, owner: String = "1") =
        UnreadSnapshot.parse("""{"cursor":"${"b".repeat(64)}","owner":"1","counts":$counts}""", owner)

    @Test fun separateDirectAndGroup() {
        assertEquals(mapOf("42" to 7, "g42" to 1), parse("""{"42":7,"g42":1}""").counts)
        assertTrue(parse("{}").counts.isEmpty())
    }

    @Test fun previewsAreOptionalBoundedAndOnlyForUnreadChats() {
        val json = """{"cursor":"${"d".repeat(64)}","owner":"1","counts":{"42":2,"g42":1,"7":1},
            "previews":{"42":{"title":"林清","text":"周末见"},"g42":{"title":"雪 · 群","text":"[图片]"},
            "7":{"title":"名字","text":"${"a".repeat(241)}"},"8":{"title":"别人","text":"无未读"}}}"""
        val data = UnreadSnapshot.parse(json, "1")
        assertEquals(setOf("42", "g42"), data.previews.keys)
        assertEquals("林清", data.previews["42"]?.title)
        assertEquals("[图片]", data.previews["g42"]?.text)
        val revoked = UnreadSnapshot.parse(json.replace("\"owner\"", "\"previewAllowed\":false,\"owner\""), "1")
        assertTrue(revoked.previews.isEmpty())
        assertTrue(revoked.previewRevoked)
        assertTrue(parse("""{"42":2}""").previews.isEmpty())
    }

    @Test fun rejectMismatchedAccountMalformedRouteAndInvalidCounts() {
        assertTrue(runCatching { parse("{}", "2") }.isFailure)
        listOf("""{"42&userId=1":2}""", """{"g01":1}""", """{"1":0}""", """{"2":-1}""",
            """{"g42":"3"}""", """{"42":1.2}""").forEach {
            assertTrue(it, runCatching { parse(it) }.isFailure)
        }
    }
}
