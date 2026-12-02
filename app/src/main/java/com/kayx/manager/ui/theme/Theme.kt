package com.kayx.manager.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.ViewConfiguration
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.kayx.manager.data.settings.AccentChoice
import com.kayx.manager.data.settings.SettingsStore
import com.kayx.manager.data.settings.ThemeMode

/** Resolved design tokens for Light, Dark and true-black AMOLED modes. */
@Immutable
class KayXPalette(
    val dark: Boolean,
    val amoled: Boolean,
    val bg: Color,
    val surface: Color,
    val dialog: Color,
    val groupFill: Color,
    val separator: Color,
    val fg: Color,
    val muted: Color,
    val accent: Color,
    val accent2: Color,
    val segTrack: Color,
    val segThumb: Color,
    val switchOff: Color
)

internal fun buildPalette(mode: ThemeMode, systemDark: Boolean, accent: AccentChoice): KayXPalette {
    val resolved = if (mode == ThemeMode.SYSTEM) (if (systemDark) ThemeMode.DARK else ThemeMode.LIGHT) else mode
    return when (resolved) {
        ThemeMode.LIGHT -> KayXPalette(
            dark = false, amoled = false,
            bg = Color(0xFFF3F5F9), surface = Color(0xFFFCFCFE), dialog = Color(0xFFF9FAFC),
            groupFill = Color(0xFFFFFFFF), separator = Color(0x18343D4B),
            fg = Color(0xFF171B22), muted = Color(0xFF727B89),
            accent = accent.light, accent2 = Color(0xFF6258C9),
            segTrack = Color(0xFFE9ECF2), segThumb = Color.White, switchOff = Color(0xFFDDE2EA)
        )
        ThemeMode.AMOLED -> KayXPalette(
            dark = true, amoled = true,
            bg = Color.Black, surface = Color.Black, dialog = Color(0xFF111318),
            groupFill = Color(0xFF090A0D), separator = Color(0xFF282C34),
            fg = Color(0xFFF4F6FA), muted = Color(0xFF929AA8),
            accent = accent.dark, accent2 = Color(0xFF9B91F2),
            segTrack = Color(0xFF191C22), segThumb = Color(0xFF343A45), switchOff = Color(0xFF303641)
        )
        else -> KayXPalette(
            dark = true, amoled = false,
            bg = Color(0xFF0D1118), surface = Color(0xFF151B24), dialog = Color(0xFF202733),
            groupFill = Color(0xFF171E28), separator = Color(0x24FFFFFF),
            fg = Color(0xFFF1F4F8), muted = Color(0xFF9AA5B4),
            accent = accent.dark, accent2 = Color(0xFF9B91F2),
            segTrack = Color(0xFF252D39), segThumb = Color(0xFF3A4657), switchOff = Color(0xFF354151)
        )
    }
}

val LocalPalette = staticCompositionLocalOf { buildPalette(ThemeMode.DARK, true, AccentChoice.BLUE) }

val Accent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent
val Accent2: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent2
val Bg: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.bg
val GlassSurface: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.surface
val TextPrimary: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.fg
val TextMuted: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.muted
val Fg: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.fg

@Composable
fun isKayXDark(): Boolean = when (SettingsStore.themeMode) {
    ThemeMode.DARK, ThemeMode.AMOLED -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM -> isSystemInDarkTheme()
}

private val KayXTypography = Typography().let { t ->
    t.copy(
        displayLarge = t.displayLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-.7).sp),
        headlineLarge = t.headlineLarge.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-.45).sp),
        headlineMedium = t.headlineMedium.copy(fontWeight = FontWeight.SemiBold, letterSpacing = (-.3).sp),
        titleLarge = t.titleLarge.copy(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-.25).sp),
        titleMedium = t.titleMedium.copy(fontSize = 17.sp, fontWeight = FontWeight.SemiBold),
        bodyLarge = t.bodyLarge.copy(fontSize = 16.sp, lineHeight = 23.sp),
        bodyMedium = t.bodyMedium.copy(fontSize = 14.sp, lineHeight = 20.sp)
    )
}

@Composable
fun KayXTheme(content: @Composable () -> Unit) {
    val palette = buildPalette(SettingsStore.themeMode, isSystemInDarkTheme(), SettingsStore.accent)
    val scheme = if (palette.dark) darkColorScheme(
        primary = palette.accent, onPrimary = Color(0xFF06101F), secondary = palette.accent2,
        background = palette.bg, surface = palette.surface,
        onSurface = palette.fg, onBackground = palette.fg,
        surfaceVariant = palette.segTrack, onSurfaceVariant = palette.muted,
        outline = palette.separator,
        surfaceContainer = palette.dialog, surfaceContainerHigh = palette.dialog
    ) else lightColorScheme(
        primary = palette.accent, onPrimary = Color.White, secondary = palette.accent2,
        background = palette.bg, surface = palette.surface,
        onSurface = palette.fg, onBackground = palette.fg,
        surfaceVariant = palette.segTrack, onSurfaceVariant = palette.muted,
        outline = palette.separator,
        surfaceContainer = palette.dialog, surfaceContainerHigh = palette.dialog
    )
    // Keep long-press deliberate so browsing remains tap-first.
    val baseVc = LocalViewConfiguration.current
    val vc = remember(baseVc) {
        object : ViewConfiguration by baseVc { override val longPressTimeoutMillis: Long get() = 650L }
    }
    CompositionLocalProvider(
        LocalPalette provides palette,
        LocalContentColor provides palette.fg,
        LocalViewConfiguration provides vc
    ) {
        MaterialTheme(colorScheme = scheme, typography = KayXTypography, content = content)
    }
}
