package com.lxq.yunmenhu

import android.app.Activity
import android.app.Dialog
import android.os.Build
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.ImageView
import android.widget.TextView
import androidx.core.view.ViewCompat
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.widget.TextViewCompat
import kotlin.math.roundToInt

/** 只在用户操作后展示。系统窗口动画跟随设备动效开关，短屏时内容可滚动。 */
internal fun Activity.portalSheet(
    dark: Boolean, icon: Int, title: String, message: String, confirm: String, later: String,
    answer: (Boolean) -> Unit
): Dialog {
    val panel = Dialog(this, if (dark) R.style.PortalSheetDark else R.style.PortalSheetLight)
    panel.setContentView(R.layout.notification_guide)
    val mask = panel.findViewById<View>(R.id.guide_mask)
    val sheet = panel.findViewById<View>(R.id.guide_sheet)
    panel.window?.let { window ->
        WindowCompat.setDecorFitsSystemWindows(window, false)
        window.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND)
        window.setBackgroundDrawableResource(android.R.color.transparent)
        // 非浮窗 Dialog 不能只依赖主题的 backgroundDimAmount，部分系统会采用全黑遮罩。
        window.setDimAmount(if (dark) 0.52f else 0.28f)
        if (Build.VERSION.SDK_INT >= 29) window.isNavigationBarContrastEnforced = false
        WindowCompat.getInsetsController(window, mask).isAppearanceLightNavigationBars = !dark
    }
    ViewCompat.setOnApplyWindowInsetsListener(mask) { _, insets ->
        val safe = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.displayCutout())
        mask.setPadding(0, safe.top, 0, 0)
        sheet.setPadding(safe.left, 0, safe.right, safe.bottom)
        WindowInsetsCompat.CONSUMED
    }
    ViewCompat.setAccessibilityPaneTitle(sheet, title)
    val density = resources.displayMetrics.density
    val maxWidth = (520 * density).roundToInt()
    (sheet.layoutParams as android.widget.FrameLayout.LayoutParams).apply {
        gravity = android.view.Gravity.BOTTOM or android.view.Gravity.CENTER_HORIZONTAL
        width = minOf(resources.displayMetrics.widthPixels, maxWidth)
    }
    panel.findViewById<ImageView>(R.id.guide_icon).apply {
        setImageResource(icon)
        background = GlassPalette.lens(context, dark, density)
        elevation = 4 * density
        if (icon !in setOf(R.drawable.guide_mic, R.drawable.notification_bell, R.drawable.notification_lock, R.drawable.guide_qq)) {
            setColorFilter(GlassPalette.ink(dark))
        }
    }
    panel.findViewById<TextView>(R.id.guide_title).apply {
        text = title
        setTextColor(GlassPalette.ink(dark))
    }
    panel.findViewById<TextView>(R.id.guide_message).apply {
        text = message
        setTextColor(GlassPalette.ink(dark))
        TextViewCompat.setLineHeight(this, (textSize * 1.55f).roundToInt())
    }
    val accent = GlassPalette.accent(this)
    val surface = GlassPalette.card(this, dark)
    sheet.background = GlassPalette.wash(this, surface).apply {
        val radius = 30 * density
        cornerRadii = floatArrayOf(radius, radius, radius, radius, 0f, 0f, 0f, 0f)
        setStroke(1, if (dark) 0x66ffffff else 0xddffffff.toInt())
    }
    if (!GlassPalette.opaque(this) && Build.VERSION.SDK_INT >= 31 && windowManager.isCrossWindowBlurEnabled) {
        panel.window?.apply {
            addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            attributes = attributes.apply { blurBehindRadius = (10 * density).roundToInt() }
        }
        sheet.background.alpha = 224
    }
    mask.setOnClickListener { panel.cancel() }
    panel.setOnCancelListener { answer(false) }
    panel.findViewById<Button>(R.id.guide_later).apply {
        text = later
        setTextColor(GlassPalette.ink(dark))
        backgroundTintList = null
        background = GlassPalette.lens(context, dark, density).apply {
            shape = android.graphics.drawable.GradientDrawable.RECTANGLE
            cornerRadius = 28 * density
        }
        setOnClickListener { panel.cancel() }
    }
    panel.findViewById<Button>(R.id.guide_confirm).apply {
        text = confirm
        backgroundTintList = null
        background = android.graphics.drawable.GradientDrawable(
            android.graphics.drawable.GradientDrawable.Orientation.TL_BR, GlassPalette.actionColors(accent)
        ).apply { cornerRadius = 28 * density }
        setTextColor(android.graphics.Color.WHITE)
        setOnClickListener {
            isEnabled = false
            panel.dismiss()
            answer(!isFinishing && !isDestroyed)
        }
    }
    panel.show()
    return panel
}
