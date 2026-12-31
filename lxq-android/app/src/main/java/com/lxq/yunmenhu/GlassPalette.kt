package com.lxq.yunmenhu

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import androidx.core.graphics.ColorUtils
import org.json.JSONObject
import kotlin.math.roundToInt

/** Only the visual preferences needed before WebView is ready. */
internal object GlassPalette {
    private fun prefs(context: Context) = context.getSharedPreferences("portal_appearance", Context.MODE_PRIVATE)
    private const val DEFAULT = 0xff4d53e5.toInt()

    fun save(context: Context, data: JSONObject, surface: Int) {
        fun color(key: String, fallback: Int): Int {
            val value = data.optString(key)
            return if (value.matches(Regex("#[0-9a-fA-F]{6}"))) Color.parseColor(value) else fallback
        }
        prefs(context).edit()
            .putInt("surface", surface)
            .putBoolean("solidGlass", data.optBoolean("solidGlass"))
            .putInt("card", color("card", surface))
            .putInt("accent", color("accent", DEFAULT))
            .putInt("wall", color("wall", DEFAULT))
            .putInt("texture", data.optInt("texture", 100).coerceIn(0, 100))
            .apply()
    }

    fun surface(context: Context, fallback: Int) = prefs(context).getInt("surface", fallback)
    fun accent(context: Context) = prefs(context).getInt("accent", DEFAULT)
    fun opaque(context: Context) = prefs(context).getBoolean("solidGlass", false)
    fun card(context: Context, dark: Boolean): Int {
        val fallback = if (dark) 0xff192449.toInt() else 0xfff6f9ff.toInt()
        val saved = prefs(context).getInt("card", fallback)
        return if ((ColorUtils.calculateLuminance(saved) < .18) == dark) saved else fallback
    }
    fun ink(dark: Boolean) = if (dark) 0xfffcfcff.toInt() else 0xff122044.toInt()
    fun control(context: Context, dark: Boolean) =
        ColorUtils.blendARGB(card(context, dark), accent(context), if (dark) .3f else .12f)

    fun actionColors(accent: Int) = if (accent == DEFAULT) {
        intArrayOf(0xff286af0.toInt(), DEFAULT, 0xff6936e9.toInt())
    } else intArrayOf(ColorUtils.blendARGB(accent, Color.WHITE, .10f), accent)

    fun lens(context: Context, dark: Boolean, density: Float) = GradientDrawable().apply {
        val base = control(context, dark)
        if (opaque(context)) setColor(base)
        else {
            orientation = GradientDrawable.Orientation.TL_BR
            colors = intArrayOf(if (dark) 0x55ffffff else Color.WHITE,
                ColorUtils.setAlphaComponent(base, 185), base)
        }
        shape = GradientDrawable.OVAL
        setStroke(density.roundToInt().coerceAtLeast(1), if (dark) 0x80ffffff.toInt() else Color.WHITE)
    }

    fun backdrop(context: Context, base: Int, dark: Boolean): LayerDrawable {
        val preferences = prefs(context)
        val resource = if (dark) R.drawable.glass_dark else R.drawable.glass_light
        val image = requireNotNull(context.getDrawable(resource)).mutate()
        val wall = preferences.getInt("wall", 0xff5a68f8.toInt())
        val strength = preferences.getInt("texture", 100)
        image.alpha = strength * 255 / 100
        if (wall != 0xff5a68f8.toInt()) {
            val hsv = FloatArray(3)
            Color.colorToHSV(wall, hsv)
            val radians = Math.toRadians((hsv[0] - 233).toDouble())
            val c = kotlin.math.cos(radians).toFloat()
            val s = kotlin.math.sin(radians).toFloat()
            val a = (1f - c) / 3f
            val b = s / kotlin.math.sqrt(3f)
            image.colorFilter = android.graphics.ColorMatrixColorFilter(floatArrayOf(
                a+c, a-b, a+b, 0f, 0f,
                a+b, a+c, a-b, 0f, 0f,
                a-b, a+b, a+c, 0f, 0f,
                0f,  0f,  0f,  1f, 0f
            ))
        }
        return LayerDrawable(arrayOf(android.graphics.drawable.ColorDrawable(base), image))
    }

    fun wash(context: Context, base: Int): GradientDrawable {
        if (opaque(context)) return GradientDrawable().apply { setColor(base) }
        val wall = prefs(context).getInt("wall", DEFAULT)
        val strength = prefs(context).getInt("texture", 100) / 100f
        val soft = ColorUtils.blendARGB(base, wall, .22f * strength)
        val light = ColorUtils.blendARGB(base, Color.WHITE, if (ColorUtils.calculateLuminance(base) < .18) .04f else .50f)
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(light, soft, base, soft))
    }
}
