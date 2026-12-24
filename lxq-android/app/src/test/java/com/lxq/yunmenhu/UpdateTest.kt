package com.lxq.yunmenhu

import org.junit.Assert.*
import org.junit.Test

class UpdateTest {
    @Test fun updatesRequireAnExactPinnedVersionAndAreThrottledPerCode() {
        val site = "https://test.example:8443"
        val manifest = """{"versionCode":2,"versionName":"1.0.1","size":4096,"minSdk":24,
            "minAndroid":"Android 7.0","minWebView":111,"publishedAt":"2026-01-22T12:34:56.000Z",
            "sha256":"${"a".repeat(64)}","changelog":["修复登录"],
            "apkUrl":"$site/downloads/yunmenhu-android-v1.0.1-2.apk"}"""
        val update = Update.parse(site, manifest)!!
        assertFalse(update.shouldOffer(2, false, 0, 0, 100))
        assertFalse(update.shouldOffer(1, false, 2, 40, 100))
        assertTrue(update.shouldOffer(1, true, 2, 40, 100))
        assertTrue(update.shouldOffer(1, false, 2, 40, 86400040))
        assertTrue(update.shouldOffer(1, false, 1, 40, 100))
        val small = Update.parse(site, manifest.replace("4096", "3").replace("a".repeat(64),
            "BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD"))!!
        val output = java.io.ByteArrayOutputStream()
        small.copyVerified("abc".byteInputStream(), output) { assertEquals(100, it) }
        assertEquals("abc", output.toString("UTF-8"))
        for (bad in listOf("ab", "abcd", "abd")) {
            assertThrows(IllegalArgumentException::class.java) {
                small.copyVerified(bad.byteInputStream(), java.io.ByteArrayOutputStream()) {}
            }
        }
        for (bad in listOf("{}", manifest.replace(site, "https://other.example"),
            manifest.replace("-2.apk", "-3.apk"), manifest.replace("4096", "\"4096\""),
            manifest.replace("2026-01-22", "2026-02-31"))) {
            assertNull(Update.parse(site, bad))
        }
    }
}
