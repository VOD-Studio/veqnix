package com.lxq.yunmenhu

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PushTargetTest {
    @Test fun onlyCurrentSubscriptionMayRouteToChat() {
        val extras = JSONObject().put("instance", "current")
        for (chat in listOf("902", "g42")) {
            extras.put("chat", chat)
            for (format in listOf(extras, extras.toString())) {
                val raw = JSONObject().put("n_extras", format).toString()
                assertEquals(chat, pushTarget(raw, "current"))
                assertNull(pushTarget(raw, "previous"))
                assertNull(pushTarget(raw, ""))
            }
        }
        for (bad in listOf("0", "g-2", "g", "https://example.com/", "42&groupId=1")) {
            assertNull(pushTarget(JSONObject().put("n_extras", extras.put("chat", bad)).toString(), "current"))
        }
        assertNull(pushTarget("bad", "current"))
        assertNull(pushTarget(null, "current"))
    }
}
