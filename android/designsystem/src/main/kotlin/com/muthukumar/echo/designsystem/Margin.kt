package com.muthukumar.echo.designsystem

import android.content.Context
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * Margin — Echo's design language. "A keyboard that feels like a patient teacher writing in the
 * margin of your own letters." Values mirror `design/tokens.css` (approved 2026-11-26).
 *
 * Deep navy (dark, default) and warm paper (light). One accent, crimson "red pen". Deleted text is
 * crimson and struck through; inserted text is green and underlined.
 */
@Immutable
data class EchoColors(
    val isDark: Boolean,
    val bg: Color, val surface: Color, val surface2: Color, val surface3: Color,
    val line: Color, val line2: Color,
    val ink: Color, val ink2: Color, val ink3: Color,
    val accent: Color, val accentInk: Color, val accentDim: Color, val onAccent: Color,
    val del: Color, val delDim: Color, val ins: Color, val insInk: Color, val insDim: Color,
    val amber: Color, val amberInk: Color, val amberDim: Color, val good: Color,
    val rec: Color, val recDim: Color,
    val bar: Color, val barStrong: Color,
    // keyboard
    val kbBg: Color, val key: Color, val keyMod: Color, val keyInk: Color, val keyInk2: Color, val keyInk3: Color,
    val keyEdge: Color, val trail: Color,
)

object Margin {
    val Dark = EchoColors(
        isDark = true,
        bg = Color(0xFF0F1420), surface = Color(0xFF161C2A), surface2 = Color(0xFF1E2536), surface3 = Color(0xFF262E42),
        line = Color(0x14D6DEF0), line2 = Color(0x24D6DEF0),
        ink = Color(0xFFECE8DF), ink2 = Color(0xFFB4B3AD), ink3 = Color(0xFF7E8292),
        accent = Color(0xFFE0505B), accentInk = Color(0xFFF07F86), accentDim = Color(0x29E0505B), onAccent = Color(0xFFFFFFFF),
        del = Color(0xFFF07F86), delDim = Color(0x24E0505B), ins = Color(0xFF6FBF99), insInk = Color(0xFFA6DDC2), insDim = Color(0x1F6FBF99),
        amber = Color(0xFFE2B66B), amberInk = Color(0xFFEBC88A), amberDim = Color(0x24E2B66B), good = Color(0xFF7FCBA5),
        rec = Color(0xFFE0505B), recDim = Color(0x38E0505B),
        bar = Color(0xFF2C3550), barStrong = Color(0xFF59627E),
        kbBg = Color(0xFF0B0F18), key = Color(0xFF232A3C), keyMod = Color(0xFF171D2C),
        keyInk = Color(0xFFECE8DF), keyInk2 = Color(0xFFA9ABB5), keyInk3 = Color(0xFF6E7386),
        keyEdge = Color(0x8C000000), trail = Color(0xFFF07F86),
    )

    val Light = EchoColors(
        isDark = false,
        bg = Color(0xFFF6F3EC), surface = Color(0xFFFFFDF8), surface2 = Color(0xFFECE7DC), surface3 = Color(0xFFE3DDD0),
        line = Color(0x141C2030), line2 = Color(0x261C2030),
        ink = Color(0xFF1B2030), ink2 = Color(0xFF4D5163), ink3 = Color(0xFF7F8291),
        accent = Color(0xFFB42535), accentInk = Color(0xFFA61F2F), accentDim = Color(0x1AB42535), onAccent = Color(0xFFFFFFFF),
        del = Color(0xFFB42535), delDim = Color(0x14B42535), ins = Color(0xFF2E8360), insInk = Color(0xFF1F6B4C), insDim = Color(0x1A2E8360),
        amber = Color(0xFFB57A12), amberInk = Color(0xFF8E5F0C), amberDim = Color(0x1FB57A12), good = Color(0xFF2E8360),
        rec = Color(0xFFC42B3B), recDim = Color(0x2EC42B3B),
        bar = Color(0xFFDCD6C9), barStrong = Color(0xFF9A9EAD),
        kbBg = Color(0xFFE6E1D6), key = Color(0xFFFFFDF8), keyMod = Color(0xFFD3CDBF),
        keyInk = Color(0xFF1B2030), keyInk2 = Color(0xFF4D5163), keyInk3 = Color(0xFF8A8C98),
        keyEdge = Color(0x381C2030), trail = Color(0xFFB42535),
    )

    /**
     * Material You variant: grounds and keys from the wallpaper's neutral tones, accent from its
     * primary tone. Diff colours and the meaning of the accent stay the same.
     */
    fun dynamic(context: Context, dark: Boolean): EchoColors {
        val base = if (dark) Dark else Light
        if (Build.VERSION.SDK_INT < 31) return base
        fun c(id: Int) = Color(context.getColor(id))
        return if (dark) base.copy(
            bg = c(android.R.color.system_neutral1_900), surface = c(android.R.color.system_neutral1_800),
            surface2 = c(android.R.color.system_neutral2_800), surface3 = c(android.R.color.system_neutral2_700),
            accent = c(android.R.color.system_accent1_300), accentInk = c(android.R.color.system_accent1_200),
            onAccent = c(android.R.color.system_accent1_900), trail = c(android.R.color.system_accent1_200),
            accentDim = c(android.R.color.system_accent1_300).copy(alpha = 0.16f), rec = c(android.R.color.system_accent1_300),
            kbBg = c(android.R.color.system_neutral1_900), key = c(android.R.color.system_neutral2_800),
            keyMod = c(android.R.color.system_neutral1_800), keyInk = c(android.R.color.system_neutral1_50),
            keyInk2 = c(android.R.color.system_neutral2_200), keyInk3 = c(android.R.color.system_neutral2_400),
        ) else base.copy(
            bg = c(android.R.color.system_neutral1_50), surface = c(android.R.color.system_neutral1_10),
            surface2 = c(android.R.color.system_neutral2_100), surface3 = c(android.R.color.system_neutral2_200),
            accent = c(android.R.color.system_accent1_600), accentInk = c(android.R.color.system_accent1_700),
            onAccent = c(android.R.color.system_accent1_0), trail = c(android.R.color.system_accent1_600),
            accentDim = c(android.R.color.system_accent1_600).copy(alpha = 0.12f), rec = c(android.R.color.system_accent1_600),
            kbBg = c(android.R.color.system_neutral2_100), key = c(android.R.color.system_neutral1_10),
            keyMod = c(android.R.color.system_neutral2_200), keyInk = c(android.R.color.system_neutral1_900),
            keyInk2 = c(android.R.color.system_neutral2_700), keyInk3 = c(android.R.color.system_neutral2_500),
        )
    }

    /** Your own sentences, corrections and headings. */
    val Serif = FontFamily(
        Font(R.font.source_serif_variable, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
        Font(R.font.source_serif_variable, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
        Font(R.font.source_serif_variable, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    )

    /** Interface and key labels. */
    val Sans = FontFamily(
        Font(R.font.inter_variable, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
        Font(R.font.inter_variable, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
        Font(R.font.inter_variable, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
        Font(R.font.inter_variable, FontWeight.Bold, variationSettings = FontVariation.Settings(FontVariation.weight(700))),
    )

    /** Figures, tags and stats. */
    val Mono = FontFamily(
        Font(R.font.jetbrains_mono_variable, FontWeight.Normal, variationSettings = FontVariation.Settings(FontVariation.weight(400))),
        Font(R.font.jetbrains_mono_variable, FontWeight.Medium, variationSettings = FontVariation.Settings(FontVariation.weight(500))),
        Font(R.font.jetbrains_mono_variable, FontWeight.SemiBold, variationSettings = FontVariation.Settings(FontVariation.weight(600))),
    )
}

@Immutable
data class EchoType(
    val display: TextStyle = TextStyle(fontFamily = Margin.Serif, fontWeight = FontWeight.Medium, fontSize = 32.sp, lineHeight = 36.sp, letterSpacing = (-0.4).sp),
    val title: TextStyle = TextStyle(fontFamily = Margin.Serif, fontWeight = FontWeight.Medium, fontSize = 22.sp, lineHeight = 28.sp),
    val sentence: TextStyle = TextStyle(fontFamily = Margin.Serif, fontWeight = FontWeight.Normal, fontSize = 17.sp, lineHeight = 26.sp),
    val body: TextStyle = TextStyle(fontFamily = Margin.Sans, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 22.sp),
    val label: TextStyle = TextStyle(fontFamily = Margin.Sans, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 20.sp),
    val small: TextStyle = TextStyle(fontFamily = Margin.Sans, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 18.sp),
    val eyebrow: TextStyle = TextStyle(fontFamily = Margin.Sans, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 14.sp, letterSpacing = 0.9.sp),
    val mono: TextStyle = TextStyle(fontFamily = Margin.Mono, fontWeight = FontWeight.Medium, fontSize = 12.sp, lineHeight = 16.sp),
    val figure: TextStyle = TextStyle(fontFamily = Margin.Mono, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, lineHeight = 26.sp),
)

val LocalEchoColors = staticCompositionLocalOf { Margin.Dark }
val LocalEchoType = staticCompositionLocalOf { EchoType() }

object Echo {
    val colors: EchoColors @Composable get() = LocalEchoColors.current
    val type: EchoType @Composable get() = LocalEchoType.current
}

@Composable
fun EchoTheme(dark: Boolean = isSystemInDarkTheme(), colors: EchoColors = if (dark) Margin.Dark else Margin.Light, content: @Composable () -> Unit) {
    val scheme = if (colors.isDark) darkColorScheme(
        primary = colors.accent, onPrimary = colors.onAccent, secondary = colors.ink2, background = colors.bg,
        onBackground = colors.ink, surface = colors.bg, onSurface = colors.ink, surfaceVariant = colors.surface,
        onSurfaceVariant = colors.ink2, outline = colors.line2, outlineVariant = colors.line, error = colors.del,
        surfaceContainer = colors.surface, surfaceContainerHigh = colors.surface2, surfaceContainerHighest = colors.surface3,
    ) else lightColorScheme(
        primary = colors.accent, onPrimary = colors.onAccent, secondary = colors.ink2, background = colors.bg,
        onBackground = colors.ink, surface = colors.bg, onSurface = colors.ink, surfaceVariant = colors.surface,
        onSurfaceVariant = colors.ink2, outline = colors.line2, outlineVariant = colors.line, error = colors.del,
        surfaceContainer = colors.surface, surfaceContainerHigh = colors.surface2, surfaceContainerHighest = colors.surface3,
    )
    val type = EchoType()
    CompositionLocalProvider(LocalEchoColors provides colors, LocalEchoType provides type) {
        MaterialTheme(
            colorScheme = scheme,
            typography = Typography(bodyLarge = type.body, bodyMedium = type.body, labelLarge = type.label, titleLarge = type.title),
            content = content,
        )
    }
}
