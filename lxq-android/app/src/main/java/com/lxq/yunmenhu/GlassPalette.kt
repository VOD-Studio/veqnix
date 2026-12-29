package com.lxq.yunmenhu

import android.content.Context
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import androidx.core.graphics.ColorUtils
import org.json.JSONObject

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
            .putInt("accent", color("accent", DEFAULT))
            .putInt("wall", color("wall", DEFAULT))
            .putInt("texture", data.optInt("texture", 100).coerceIn(0, 100))
            .apply()
    }

    fun surface(context: Context, fallback: Int) = prefs(context).getInt("surface", fallback)
    fun accent(context: Context) = prefs(context).getInt("accent", DEFAULT)
    fun actionColors(accent: Int) = intArrayOf(ColorUtils.blendARGB(accent, Color.WHITE, .12f), accent)

    fun wash(context: Context, base: Int): GradientDrawable {
        val wall = prefs(context).getInt("wall", DEFAULT)
        val strength = prefs(context).getInt("texture", 100) / 100f
        val soft = ColorUtils.blendARGB(base, wall, .22f * strength)
        val light = ColorUtils.blendARGB(base, Color.WHITE, if (ColorUtils.calculateLuminance(base) < .18) .04f else .50f)
        return GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(light, soft, base, soft))
    }
}
