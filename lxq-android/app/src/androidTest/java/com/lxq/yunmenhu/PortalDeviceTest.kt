package com.lxq.yunmenhu

import android.content.Intent
import android.net.Uri
import android.os.SystemClock
import android.view.View
import android.view.ViewGroup
import android.webkit.WebView
import android.widget.TextView
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.webkit.WebViewCompat
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class PortalDeviceTest {
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private fun views(v: View): List<View> =
        listOf(v) + if (v is ViewGroup) (0 until v.childCount).flatMap { views(v.getChildAt(it)) } else emptyList()

    @Test fun qqConsentIsVisibleWithoutOpeningQq() {
        if (BuildConfig.QQ_ID.isEmpty()) return
        val automation = InstrumentationRegistry.getInstrumentation().uiAutomation
        for (dark in listOf(false, true)) {
            val intent = Intent().setClassName(context, "com.lxq.yunmenhu.QqLoginActivity")
                .putExtra("dark", dark).putExtra("transaction", "a".repeat(64)).putExtra("verifier", "b".repeat(43))
            ActivityScenario.launch<android.app.Activity>(intent).use {
                val deadline = SystemClock.elapsedRealtime() + 5000
                val button = "同意并打开 QQ"
                while (automation.rootInActiveWindow?.findAccessibilityNodeInfosByText(button).isNullOrEmpty()
                    && SystemClock.elapsedRealtime() < deadline) SystemClock.sleep(100)
                val root = requireNotNull(automation.rootInActiveWindow)
                assertTrue(root.findAccessibilityNodeInfosByText(button).any { it.isVisibleToUser })
                assertTrue(root.findAccessibilityNodeInfosByText("使用手机 QQ 授权").isNotEmpty())
                val cancel = root.findAccessibilityNodeInfosByText("取消").first()
                assertTrue(cancel.performAction(android.view.accessibility.AccessibilityNodeInfo.ACTION_CLICK))
            }
        }
    }

    @Test fun onlyAuthorizationAndInvitationPathsAreIncomingWebLinks() {
        if (BuildConfig.ORIGIN.isEmpty()) return
        fun handles(path: String): Boolean {
            val intent = Intent(Intent.ACTION_VIEW, Uri.parse(BuildConfig.ORIGIN + path)).setPackage(context.packageName)
            return intent.resolveActivity(context.packageManager) != null
        }
        assertTrue(handles("/app/oauth/callback"))
        assertTrue(handles("/app/qq-invite?user=701"))
        assertFalse(handles("/app/qq-invite/other"))
        assertFalse(handles("/chat?user=701"))
        assertFalse(handles("/app/oauth/callback/other"))
        assertFalse(handles("/screen-api/auth/social/google/callback"))
        assertFalse(handles("/downloads/latest.json"))
        assertFalse(handles("/"))
    }

    @Test fun launchShowsOnlyAnEligiblePortalOrTheExpectedNativeGuidance() {
        val provider = WebViewCompat.getCurrentWebViewPackage(context)
        val guidance = when {
            BuildConfig.ORIGIN.isEmpty() -> Failure.CONFIG.tip
            Engine.check(provider?.versionName, provider != null) == Engine.UPDATE -> Failure.ENGINE.tip
            else -> null
        }
        ActivityScenario.launch(MainActivity::class.java).use { scenario ->
            val deadline = SystemClock.elapsedRealtime() + 32000
            do {
                var complete = false
                val result = CountDownLatch(1)
                scenario.onActivity {
                    val all = views(it.window.decorView)
                    if (guidance != null) {
                        complete = all.filterIsInstance<TextView>().any { t -> t.isShown && t.text == guidance }
                        result.countDown()
                    } else {
                        val view = all.filterIsInstance<WebView>().firstOrNull()
                        if (view == null || all.filterIsInstance<BrandPanel>().any(View::isShown)) {
                            result.countDown()
                        } else {
                            assertEquals(Destination.PAGE, Portal(BuildConfig.ORIGIN).classify(view.url))
                            if (android.os.Build.VERSION.SDK_INT >= 26) assertFalse(view.defaultFocusHighlightEnabled)
                            assertFalse(view.isVerticalScrollBarEnabled)
                            assertFalse(view.isHorizontalScrollBarEnabled)
                            assertFalse(all.filterIsInstance<BrandPanel>().any { panel -> panel.isVerticalScrollBarEnabled })
                            assertFalse(view.settings.allowFileAccess)
                            assertFalse(view.settings.allowContentAccess)
                            view.evaluateJavascript(
                                """!!(isSecureContext && window.Yunmenhu && navigator.userAgent.includes('YunmenhuApp/') &&
                                    document.querySelector('#app[data-v-app] .site-layout') &&
                                    document.documentElement.scrollWidth <= window.innerWidth + 1)"""
                            ) { answer -> complete = answer == "true"; result.countDown() }
                        }
                    }
                }
                if (result.await(2, TimeUnit.SECONDS) && complete) return
                SystemClock.sleep(500)
            } while (SystemClock.elapsedRealtime() < deadline)
            fail("Expected a secure mounted portal or the corresponding native guidance")
        }
    }
}
