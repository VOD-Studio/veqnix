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

    fun show(message: String, background: Int, dark: Boolean, retry: (() -> Unit)?, browser: (() -> Unit)?) {
        this.background = GlassPalette.backdrop(context, background, dark)
        val ink = if (dark) 0xe6ffffff.toInt() else 0xe6000000.toInt()
        val muted = if (dark) 0x99ffffff.toInt() else 0x99000000.toInt()
        val accent = GlassPalette.accent(context)
        column.removeAllViews()
        column.addView(ImageView(context).apply { setImageResource(R.drawable.glass_mascot) }, dp(134), dp(134))
        column.addView(TextView(context).apply {
            text = context.getString(R.string.app_name)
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
            column.addView(Button(context).apply {
                text = title
                textSize = 16f
                minHeight = dp(50)
                minWidth = dp(212)
                maxWidth = dp(300)
                elevation = 0f
                stateListAnimator = null
                setTextColor(if (!primary) muted else Color.WHITE)
                val shape = GradientDrawable().apply {
                    cornerRadius = dp(999).toFloat()
                    if (primary) colors = GlassPalette.actionColors(accent)
                    else setColor(if (dark) 0x22ffffff else 0x66ffffff)
                    setStroke(dp(1), 0x66ffffff)
                }
                this.background = RippleDrawable(ColorStateList.valueOf(if (primary) 0x33ffffff else 0x22015ec8), shape, null)
                setOnClickListener { click() }
            })
        }
        if (retry == null) column.addView(ProgressBar(context).apply {
            indeterminateTintList = ColorStateList.valueOf(accent)
        }, dp(30), dp(30))
        else action("重新尝试", true, retry)
        if (browser != null) action("使用系统浏览器打开", false, browser)
        visibility = VISIBLE
    }
}
