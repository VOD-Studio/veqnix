package com.lxq.yunmenhu

import android.app.Dialog
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Bitmap
import android.os.SystemClock
import android.view.View
import android.widget.ProgressBar
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class GlassReviewTest {
    private val instrumentation get() = InstrumentationRegistry.getInstrumentation()

    // Screenshots are opt-in and saved to private storage on an isolated emulator.
    private fun capture(id: String) {
        if (InstrumentationRegistry.getArguments().getString("glassReview") != "isolated") return
        SystemClock.sleep(540)
        val bitmap = checkNotNull(instrumentation.uiAutomation.takeScreenshot())
        try {
            File(instrumentation.targetContext.filesDir, "review-$id.png").outputStream().use {
                check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it))
            }
        } finally {
            bitmap.recycle()
        }
    }

    private fun MainActivity.appearance(id: String) {
        val darkPreview = id in setOf("load-error", "os-safe", "native-update", "os-download", "os-lock",
            "audit-cr-vendor-consent")
        MainActivity::class.java.getDeclaredMethod("themeColor", Int::class.javaPrimitiveType).apply {
            isAccessible = true
        }.invoke(this, if (darkPreview) 0xff181327.toInt() else 0xfff5f1ff.toInt())
    }

    @Test fun paletteFollowsSolidAndTransparentPreferences() {
        // Use the test package so this never touches a signed-in user's preferences.
        val context = instrumentation.context
        val prefs = context.getSharedPreferences("portal_appearance", Context.MODE_PRIVATE)
        try {
            val card = Color.parseColor("#173833")
            val accent = Color.parseColor("#1FA97A")
            val surface = Color.parseColor("#0F211C")
            GlassPalette.save(context, JSONObject().put("solidGlass", true)
                .put("accent", "#1FA97A").put("card", "#173833"), surface)
            assertTrue(GlassPalette.opaque(context))
            assertEquals(accent, GlassPalette.accent(context))
            assertEquals(card, GlassPalette.card(context, true))
            assertNotEquals(card, GlassPalette.card(context, false))
            assertEquals(surface, GlassPalette.wash(context, surface).color?.defaultColor)
            assertEquals(255, Color.alpha(GlassPalette.control(context, true)))
            GlassPalette.save(context, JSONObject().put("card", "invalid"), Color.WHITE)
            assertFalse(GlassPalette.opaque(context))
            assertEquals(Color.WHITE, GlassPalette.card(context, false))
            assertNotNull(GlassPalette.wash(context, Color.WHITE).colors)
        } finally {
            prefs.edit().clear().apply()
        }
    }

    @Test fun updateAndPermissionDialogs() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("glassReview") == "isolated")
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val states = mapOf("load-error" to Failure.DOCUMENT, "os-engine" to Failure.ENGINE,
                "os-service" to Failure.SERVICE, "os-safe" to Failure.TLS, "os-stopped" to Failure.RENDERER)
            for ((id, reason) in states) {
                scenario.onActivity { host ->
                    host.appearance(id)
                    MainActivity::class.java.getDeclaredMethod("fail", Failure::class.java).apply {
                        isAccessible = true
                    }.invoke(host, reason)
                }
                capture(id)
            }
            var dialog: Dialog? = null
            fun preview(id: String, create: (MainActivity) -> Dialog) {
                scenario.onActivity { it.appearance(id); dialog = create(it) }
                capture(id)
                scenario.onActivity {
                    val panel = checkNotNull(dialog)
                    assertTrue(panel.isShowing)
                    panel.dismiss()
                }
            }
            preview("prefs-latest") { it.currentVersionPrompt() }
            preview("native-update") { it.updatePrompt("1.7.1", "当前版本 1.7.0  ·  18 MB\n\n调整聊天和游戏界面。") {} }
            preview("os-install") { it.installPrompt {} }
            preview("os-download-error") { it.updateFailure(false) {} }
            preview("os-download") { it.downloadPanel("1.7.1") {}.apply { showPercent(62) } }
            preview("os-mic") { it.microphonePrompt {} }
            preview("audit-cr-vendor-consent") { it.vendorPushPrompt {} }
            lateinit var guide: NotificationGuide
            scenario.onActivity { it.appearance("notifications-guide"); guide = NotificationGuide(it); guide.offer(false) {} }
            capture("notifications-guide")
            instrumentation.uiAutomation.performGlobalAction(1)
            SystemClock.sleep(620)
            scenario.onActivity { it.appearance("os-lock"); guide.lockScreen() }
            capture("os-lock")
        }
    }

    @Test fun albumOnIsolatedEmulator() {
        org.junit.Assume.assumeTrue(InstrumentationRegistry.getArguments().getString("glassReview") == "isolated")
        val intent = Intent(instrumentation.targetContext, ChatAlbumActivity::class.java).putExtra("dark", true)
        ActivityScenario.launch<ChatAlbumActivity>(intent).use { scenario ->
            SystemClock.sleep(1400)
            if (InstrumentationRegistry.getArguments().getString("deny") == "yes") {
                instrumentation.uiAutomation.performGlobalAction(1)
                SystemClock.sleep(600)
                capture("audit-cr-album-denied")
                return@use
            }
            capture("album")
            scenario.onActivity { host ->
                val type = ChatAlbumActivity::class.java
                val items = type.getDeclaredField("library").apply { isAccessible = true }.get(host) as List<*>
                assertTrue(items.isNotEmpty())
                type.getDeclaredMethod("show", List::class.java, Int::class.javaPrimitiveType).apply { isAccessible = true }
                    .invoke(host, items, 0)
            }
            capture("album-preview")
            scenario.onActivity { host ->
                for (name in listOf("closePreview", "folders")) {
                    ChatAlbumActivity::class.java.getDeclaredMethod(name).apply { isAccessible = true }.invoke(host)
                }
            }
            capture("audit-cr-album-folders")
        }
    }

    @Test fun updateCancelDoesNotAuthorizeInstallation() {
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            var accepted: Boolean? = null
            scenario.onActivity { host ->
                val prompt = host.installPrompt { accepted = it }
                prompt.findViewById<View>(R.id.guide_later).performClick()
            }
            instrumentation.waitForIdleSync()
            assertEquals(false, accepted)
            scenario.onActivity { host ->
                var cancelled = false
                val progress = host.downloadPanel("测试版") { cancelled = true }
                progress.showPercent(62)
                assertEquals(62, progress.findViewById<ProgressBar>(android.R.id.progress).progress)
                progress.showPercent(100)
                assertEquals("正在校验安装包…", progress.findViewById<TextView>(R.id.guide_message).text)
                progress.findViewById<View>(R.id.guide_confirm).performClick()
                assertTrue(cancelled)
                assertFalse(progress.isShowing)
            }
        }
    }
}
