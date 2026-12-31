package com.lxq.yunmenhu

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.widget.*
import kotlin.math.roundToInt

class BrandPanel(context: Context) : ScrollView(context) {
    private fun dp(n: Int) = (resources.displayMetrics.density * n).roundToInt()
    private val column = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        gravity = Gravity.CENTER
        setPadding(dp(24), dp(24), dp(24), dp(24))
    }

    init {
        isFillViewport = true
        isVerticalScrollBarEnabled = false
        addView(column)
    }

    fun show(message: String, background: Int, dark: Boolean, retry: (() -> Unit)?, browser: (() -> Unit)?, failure: Failure? = null) {
        this.background = GlassPalette.backdrop(context, background, dark)
        val ink = if (dark) 0xe6ffffff.toInt() else 0xe6000000.toInt()
        val muted = if (dark) 0x99ffffff.toInt() else 0x99000000.toInt()
        val accent = GlassPalette.accent(context)
        column.removeAllViews()
        val state = when (failure) {
            Failure.DOCUMENT -> R.drawable.glass_network to "暂时连不上网络"
            Failure.TLS -> R.drawable.glass_verified to "连接未通过安全验证"
            Failure.ENGINE, Failure.SCRIPT -> R.drawable.glass_window to "需要更新 WebView"
            Failure.RENDERER -> R.drawable.glass_alert to "页面进程已停止"
            Failure.SERVICE, Failure.NOT_READY -> R.drawable.glass_network to "服务暂时不可用"
            Failure.CONFIG -> R.drawable.glass_window to "需要配置站点"
            null -> null
        }
        if (state == null) {
            column.addView(ImageView(context).apply { setImageResource(R.drawable.glass_mascot) }, dp(134), dp(134))
        } else {
            column.addView(ImageView(context).apply {
                setImageResource(state.first)
                setColorFilter(ink)
                this.background = GlassPalette.lens(context, dark, resources.displayMetrics.density)
                elevation = dp(5).toFloat()
                setPadding(dp(22), dp(22), dp(22), dp(22))
            }, dp(92), dp(92))
        }
        column.addView(TextView(context).apply {
            text = state?.second ?: context.getString(R.string.app_name)
            gravity = Gravity.CENTER
            textSize = 23f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(ink)
            setPadding(0, dp(18), 0, dp(8))
        })
        column.addView(TextView(context).apply {
            text = message
            maxWidth = dp(340)
            gravity = Gravity.CENTER
            textSize = 15f
            setTextColor(muted)
            setLineSpacing(0f, 1.25f)
            setPadding(0, 0, 0, dp(26))
            accessibilityLiveRegion = ACCESSIBILITY_LIVE_REGION_POLITE
        })
        fun action(title: String, primary: Boolean, click: () -> Unit) {
            if (!primary) column.addView(Space(context), dp(1), dp(10))
            column.addView(Button(context).apply {
                text = title
                textSize = 16f
                minHeight = dp(50)
                minWidth = dp(284)
                maxWidth = dp(300)
                elevation = 0f
                stateListAnimator = null
                setTextColor(if (!primary) ink else Color.WHITE)
                val shape = GradientDrawable().apply {
                    cornerRadius = dp(999).toFloat()
                    if (primary) colors = GlassPalette.actionColors(accent)
                    else setColor(GlassPalette.control(context, dark))
                    setStroke(dp(1), 0x66ffffff)
                }
                this.background = RippleDrawable(ColorStateList.valueOf(if (primary) 0x33ffffff else androidx.core.graphics.ColorUtils.setAlphaComponent(accent, 48)), shape, null)
                setOnClickListener { click() }
            })
        }
        if (retry == null) column.addView(ProgressBar(context).apply {
            indeterminateTintList = ColorStateList.valueOf(accent)
        }, dp(30), dp(30))
        else action(if (failure == Failure.DOCUMENT) "重新尝试" else "重新加载", true, retry)
        if (browser != null) action("使用系统浏览器打开", false, browser)
        visibility = VISIBLE
    }
}
