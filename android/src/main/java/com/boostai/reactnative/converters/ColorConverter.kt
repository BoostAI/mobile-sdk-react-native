package com.boostai.reactnative.converters

import android.util.Log
import androidx.annotation.ColorInt

/**
 * Converts colours between the JS format and Android ColorInts.
 *
 * The JS format is CSS order on both platforms: `#RRGGBB`, or `#RRGGBBAA` when the colour is not
 * fully opaque (`#RGB` and `#RGBA` shorthands are accepted on input). Android's own `#AARRGGBB`
 * order never crosses the bridge.
 */
object ColorConverter {
    private const val TAG = "BoostAIColorConverter"

    /**
     * Parse a CSS hex colour. An unparseable value yields null (the field is dropped and a warning
     * logged) rather than an error, so one bad colour does not reject a whole config — the same
     * degradation as the SDK's own HexColorSerializer.
     */
    @ColorInt
    fun hexToColorInt(hex: String?): Int? {
        if (hex.isNullOrBlank()) return null
        val parsed = parseCssHex(hex.trim())
        if (parsed == null) Log.w(TAG, "Ignoring invalid colour \"$hex\" (expected #RRGGBB or #RRGGBBAA)")
        return parsed
    }

    /** Format a ColorInt as `#RRGGBB`, or `#RRGGBBAA` when alpha < 255. */
    fun colorIntToHex(@ColorInt color: Int?): String? {
        if (color == null) return null
        val rgb = color and 0xFFFFFF
        val alpha = (color ushr 24) and 0xFF
        return if (alpha == 0xFF) String.format("#%06X", rgb) else String.format("#%06X%02X", rgb, alpha)
    }

    @ColorInt
    private fun parseCssHex(value: String): Int? {
        if (!value.startsWith("#")) return null
        val digits = value.substring(1)
        if (digits.any { Character.digit(it, 16) < 0 }) return null
        val expanded = when (digits.length) {
            3, 4 -> digits.map { "$it$it" }.joinToString("")
            6, 8 -> digits
            else -> return null
        }
        val rgb = expanded.substring(0, 6).toLong(16)
        val alpha = if (expanded.length == 8) expanded.substring(6, 8).toLong(16) else 0xFF
        return ((alpha shl 24) or rgb).toInt()
    }
}
