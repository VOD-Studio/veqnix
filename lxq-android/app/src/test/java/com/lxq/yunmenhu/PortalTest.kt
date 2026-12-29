package com.lxq.yunmenhu

import org.junit.Assert.*
import org.junit.Test

class PortalTest {
    private val origin = "https://test.example:8443"
    private val portal = Portal(origin)

    @Test fun emailLinkOnlyOpensTheFormOnOurSite() {
        val link = "$origin/app/verify-email"
        assertEquals("/me?tab=security&method=email", portal.emailEntry(link))
        assertNull(portal.emailEntry("$link?code=123456"))
        assertNull(portal.emailEntry("https://other.example/app/verify-email"))
        assertNull(portal.emailEntry("$link#done"))
    }

    @Test fun werewolfRoutesAreRestorableWithoutInviteParameters() {
        for (path in listOf("/game/werewolf", "/game/werewolf/room/23", "/game/werewolf/history")) {
            assertEquals(path, portal.restorable("$origin$path?invite=123"))
        }
        assertEquals(Destination.BLOCK, portal.classify("$origin/game/werewolf/room/bad"))
    }

    @Test fun audioAndSharingAcceptOnlyTrustedHttpsOrigins() {
        val site = Portal("https://test.example")
        assertTrue(site.sameOrigin(java.net.URI("https://TEST.example:443/chat")))
        assertTrue(Portal("https://test.example:443").sameOrigin(java.net.URI("https://test.example")))
        assertFalse(portal.sameOrigin(java.net.URI("https://test.example:443")))
        for (url in listOf("https://test.example:", "http://test.example:443", "https://example.org@test.example",
                "https://test.example.evil.org/", "https://test.example:444", "https://test.example@evil.org")) {
            assertFalse(url, site.sameOrigin(java.net.URI(url)))
        }
    }

    @Test fun qqShareChecksBothUrlsAndBoundsCardText() {
        val data = org.json.JSONObject().put("title", "邀请你上线云门户").put("summary", "点击进入对话")
            .put("targetUrl", "$origin/chat?user=12").put("imageUrl", "$origin/logo.png").put("appName", "云门户")
        assertNotNull(portal.shareCard(data))
        for (key in listOf("targetUrl", "imageUrl")) {
            for (url in listOf("http://test.example:8443", "https://test.example", "$origin@external.example/",
                    "file:///tmp/1", "https://test.example:8443\\@external.example", "bad")) {
                assertNull(portal.shareCard(org.json.JSONObject(data.toString()).put(key, url)))
            }
        }
        assertNull(portal.shareCard(data.put("title", "长".repeat(31))))
    }

    @Test fun onlyExactInvitationLinksSelectAChatAndTheBridgeNeverAcceptsOpenids() {
        val link = "$origin/app/qq-invite?user=12"
        val pkg = "com.lxq.yunmenhu"
        val custom = "$pkg://invite/chat?user=12"
        assertEquals("12", portal.incomingInvite(link, pkg))
        assertEquals("12", portal.incomingInvite("$link&from=qq&_wv=1", pkg))
        assertEquals("12", portal.incomingInvite("$origin/app/qq-invite?from=qq&user=12", pkg))
        for (bad in listOf("$link&user=13", "$link&redirect=evil", "$link#code", "$link&from=qq%26user=1"))
            assertNull(portal.incomingInvite(bad, pkg))
        assertEquals("12", portal.incomingInvite(custom, pkg))
        assertEquals(Destination.BLOCK, portal.classify(custom))
        assertNull(portal.incomingInvite(custom, "$pkg.debug"))
        for (bad in listOf("$custom&user=1", "$custom#token", "$custom&redirect=evil", "$pkg://other/chat?user=12"))
            assertNull(portal.incomingInvite(bad, pkg))
        assertEquals("12", portal.inviteUser(link))
        assertEquals(Destination.PAGE, portal.classify(link))
        assertEquals(Destination.BLOCK, portal.classify("$link&redirect=evil"))
        assertNull(portal.restorable(link))
        for (bad in listOf("$link&user=13", "$link#code=1", "$link&redirect=evil", "$origin/chat?user=12",
                "https://test.example/app/qq-invite?user=12", "$origin/app/qq-invite?user=0",
                "$origin/app/qq-invite?user=9999999999999999999")) assertNull(portal.inviteUser(bad))
        val data = org.json.JSONObject().put("title", "邀请你上线云门户").put("summary", "点击进入对话")
            .put("targetUrl", link).put("imageUrl", "$origin/logo.png").put("appName", "云门户")
            .put("targetOpenid", "bad").put("userOpenid", "bad").put("inviteeId", "34")
        val card = portal.shareCard(data)!!
        assertEquals("34", card["inviteeId"])
        assertNull(card["targetOpenid"])
        assertNull(card["userOpenid"])
        assertNull(portal.shareCard(data.put("inviteeId", "../34"))!!["inviteeId"])
    }

    @Test fun targetedSharingRequiresMatchingAppAndBothIdentifiers() {
        val data = org.json.JSONObject().put("appId", "12345").put("targetOpenid", "peer-id")
        assertNull(QqInvite.extension(data, "12345"))
        data.put("userOpenid", "owner-id")
        assertNull(QqInvite.extension(data, "23456"))
        val extension = org.json.JSONObject(QqInvite.extension(data, "12345")!!)
        assertEquals("peer-id", extension.getString("target_openid"))
        assertEquals("owner-id", extension.getString("user_openid"))
        for (bad in listOf("", "owner-id", "a b", "中", "x".repeat(192), 42, org.json.JSONObject.NULL)) {
            assertNull(QqInvite.extension(data.put("targetOpenid", bad), "12345"))
        }
    }

    @Test fun onlyUnresolvableRecipientFallsBackToPicker() {
        val invalid = """{"ret":1,"msg":"无法分享给该对象"}"""
        assertTrue(QqInvite.canPickManually(-6, invalid))
        assertFalse(QqInvite.canPickManually(-2, invalid))
        for (error in listOf(null, "network", """{"ret":1,"msg":"应用校验失败"}""",
                """{"ret":-10002}""", """{"ret":-10003}""")) assertFalse(QqInvite.canPickManually(-6, error))
    }

    @Test fun navigationIsRestrictedToRealPortalRoutes() {
        for (path in listOf("/", "/job/123", "/game/ddz/room/21", "/login?redirect=%2Fchat", "/forum/3", "/flow/S61001", "/apply/success/S61001")) {
            assertEquals(path, Destination.PAGE, portal.classify(origin + path))
        }
        for (path in listOf("/hr", "/HR/login", "/admin/", "/admin/a", "/download")) {
            assertEquals(Destination.HOME, portal.classify(origin + path))
        }
        for (url in listOf("/statics/post.html","/screen-api/chat","/forum/../chat","/hr%2flogin","//evil","/admin%5cindex")) {
            assertEquals(url, Destination.BLOCK, portal.classify(origin + url))
        }
        for (url in listOf("intent://x", "http://test.example", "https://test.example/", "https://test.example:8443@evil.invalid/")) {
            assertEquals(Destination.BLOCK, portal.classify(url))
        }
        assertEquals(Destination.EXTERNAL, portal.classify("https://example.org/"))
        assertNull(portal.restorable(origin + "/login?code=secret"))
        assertEquals("/chat", portal.restorable(origin + "/chat?thread=3"))
    }
}
