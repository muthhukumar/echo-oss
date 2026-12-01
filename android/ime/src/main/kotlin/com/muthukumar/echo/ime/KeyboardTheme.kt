package com.muthukumar.echo.ime

import android.content.Context
import android.content.res.Configuration
import android.graphics.Matrix
import android.graphics.Path
import android.graphics.Typeface
import androidx.compose.ui.graphics.toArgb
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.PathParser
import com.muthukumar.echo.data.settings.KeyboardSettings
import com.muthukumar.echo.data.settings.ThemeMode
import com.muthukumar.echo.designsystem.EchoColors
import com.muthukumar.echo.designsystem.Margin
import com.muthukumar.echo.designsystem.R as DsR

/** Resolved colours (ARGB ints) and measurements for the Canvas-drawn keyboard. */
class KeyboardTheme(
    val colors: EchoColors,
    val keyBorders: Boolean,
    val density: Float,
    val sans: Typeface,
    val mono: Typeface,
) {
    val isDark = colors.isDark
    val kbBg = colors.kbBg.toArgb()
    val key = colors.key.toArgb()
    val keyMod = colors.keyMod.toArgb()
    val keyPressed = colors.keyMod.toArgb()
    val keyInk = colors.keyInk.toArgb()
    val keyInk2 = colors.keyInk2.toArgb()
    val keyInk3 = colors.keyInk3.toArgb()
    val keyEdge = colors.keyEdge.toArgb()
    val accent = colors.accent.toArgb()
    val accentInk = colors.accentInk.toArgb()
    val accentDim = colors.accentDim.toArgb()
    val onAccent = colors.onAccent.toArgb()
    val trail = colors.trail.toArgb()
    val rec = colors.rec.toArgb()
    val line = colors.line2.toArgb()
    val surface = colors.surface.toArgb()
    val ink = colors.ink.toArgb()
    val ink2 = colors.ink2.toArgb()
    val ink3 = colors.ink3.toArgb()

    fun dp(v: Float) = v * density

    companion object {
        fun resolve(context: Context, s: KeyboardSettings): KeyboardTheme {
            val systemDark = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
            val dark = when (s.theme) { ThemeMode.SYSTEM -> systemDark; ThemeMode.DARK -> true; ThemeMode.LIGHT -> false }
            val colors = if (s.materialYou) Margin.dynamic(context, dark) else if (dark) Margin.Dark else Margin.Light
            val sans = ResourcesCompat.getFont(context, DsR.font.inter_variable) ?: Typeface.DEFAULT
            val mono = ResourcesCompat.getFont(context, DsR.font.jetbrains_mono_variable) ?: Typeface.MONOSPACE
            return KeyboardTheme(colors, s.keyBorders, context.resources.displayMetrics.density, sans, mono)
        }
    }
}

/**
 * Stroke icons drawn on the Canvas, from 24×24 SVG path data (the same shapes as the Phase 0
 * designs). [path] returns a path scaled to [size] px and centred on (cx, cy).
 */
object Icons {
    private val data = mapOf(
        "clip" to "M8 3h8v4h-8z M8 5H6a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-2",
        "emoji" to "M21 12a9 9 0 1 1-18 0a9 9 0 1 1 18 0z M8.5 14.5c0 0 1.3 2 3.5 2s3.5-2 3.5-2 M9 9.5h.01 M15 9.5h.01",
        "onehand" to "M11 3h7a2 2 0 0 1 2 2v14a2 2 0 0 1-2 2h-7a2 2 0 0 1-2-2V5a2 2 0 0 1 2-2z M4.5 8v8",
        "gear" to "M15 12a3 3 0 1 1-6 0a3 3 0 1 1 6 0z M12 2.5v3 M12 18.5v3 M5.3 5.3l2.1 2.1 M16.6 16.6l2.1 2.1 M2.5 12h3 M18.5 12h3 M5.3 18.7l2.1-2.1 M16.6 7.4l2.1-2.1",
        "mic" to "M12 3a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0V6a3 3 0 0 1 3-3z M5.5 11a6.5 6.5 0 0 0 13 0 M12 17.5V21",
        "bksp" to "M21 5H9l-6 7 6 7h12a1 1 0 0 0 1-1V6a1 1 0 0 0-1-1z M17.5 9.5l-5 5 M12.5 9.5l5 5",
        "shift" to "M12 4L4.5 12H8.5v7h7v-7h4z",
        "send" to "M4 12L20 4.5l-5.5 15-3.2-6.3z M11.3 13.2L20 4.5",
        "next" to "M5 12h14 M13 6l6 6-6 6",
        "previous" to "M19 12H5 M11 6l-6 6 6 6",
        "enter" to "M20 5v7a2 2 0 0 1-2 2H5 M9 10l-4 4 4 4",
        "search" to "M17.5 11a6.5 6.5 0 1 1-13 0a6.5 6.5 0 1 1 13 0z M20 20l-4.4-4.4",
        "done" to "M5 12.5l4.5 4.5L19 7.5",
        "go" to "M5 12h14 M13 6l6 6-6 6",
        "grid" to "M4 4h6v6h-6z M14 4h6v6h-6z M4 14h6v6h-6z M14 14h6v6h-6z",
        "edit" to "M4 7h16 M4 12h10 M4 17h7 M17 14l3 3-3 3",
        "close" to "M6 6l12 12 M18 6L6 18",
        "back" to "M15 5l-7 7 7 7",
        "left" to "M15 5l-7 7 7 7",
        "right" to "M9 5l7 7-7 7",
        "up" to "M5 15l7-7 7 7",
        "down" to "M5 9l7 7 7-7",
        "pin" to "M9 3h6l-1 6 3 3H7l3-3z M12 12v9",
        "trash" to "M4 7h16 M9.5 7V4.5h5V7 M6.5 7l1 13h9l1-13",
        "swap" to "M7 7h12l-3-3 M17 17H5l3 3",
        "expand" to "M4 9V4h5 M20 15v5h-5 M15 4h5v5 M9 20H4v-5",
        "clock" to "M21 12a9 9 0 1 1-18 0a9 9 0 1 1 18 0z M12 7v5l3 2",
        "abc" to "M4 17l3-10 3 10 M5 14h4 M13 7v10h3a2.5 2.5 0 0 0 0-5h-3 M13 7h2.5a2.5 2.5 0 0 1 0 5",
        "undo" to "M9 14L4 9l5-5 M4 9h10.5a5.5 5.5 0 0 1 0 11H11",
        "copy" to "M9 9h11v11H9z M5 15H4V4h11v1",
        "cut" to "M9 6.5a2.5 2.5 0 1 1-5 0a2.5 2.5 0 1 1 5 0z M9 17.5a2.5 2.5 0 1 1-5 0a2.5 2.5 0 1 1 5 0z M8.5 8L20 18 M8.5 16L20 6",
        "paste" to "M8 3h8v4h-8z M8 5H6a2 2 0 0 0-2 2v12a2 2 0 0 0 2 2h12a2 2 0 0 0 2-2V7a2 2 0 0 0-2-2h-2 M9 13h6",
        "selectall" to "M4 4h16v16H4z M8 8h8v8H8z",
        "select" to "M5 4v16 M19 4v16 M9 12h6",
        "home" to "M5 4v16 M19 12H9 M13 8l-4 4 4 4",
        "end" to "M19 4v16 M5 12h10 M11 8l4 4-4 4",
    )
    private val cache = HashMap<String, Path>()

    fun has(name: String) = name in data

    /** The icon's path scaled from 24 units to [size] px, centred on (cx, cy). */
    fun path(name: String, cx: Float, cy: Float, size: Float): Path {
        val base = cache.getOrPut(name) { PathParser.createPathFromPathData(data.getValue(name)) }
        val p = Path(base)
        val m = Matrix()
        val s = size / 24f
        m.setScale(s, s)
        m.postTranslate(cx - size / 2f, cy - size / 2f)
        p.transform(m)
        return p
    }
}
