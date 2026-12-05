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
import com.kayx.manager.data.settings.KayXDesignTheme

/** Resolved design tokens for Light, Dark and true-black AMOLED modes. */
@Immutable
data class KayXPalette(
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

internal fun buildPalette(mode: ThemeMode, systemDark: Boolean, accent: AccentChoice, designTheme: KayXDesignTheme = KayXDesignTheme.LIQUID_GLASS): KayXPalette {
    val resolved = if (designTheme == KayXDesignTheme.AMOLED_PRO) ThemeMode.AMOLED else if (mode == ThemeMode.SYSTEM || mode == ThemeMode.TRANSPARENT) (if (systemDark) ThemeMode.DARK else ThemeMode.LIGHT) else mode
    val base = when (resolved) {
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
    val themed = when (designTheme) {
        KayXDesignTheme.LIQUID_GLASS -> base.copy(
            bg = if (base.amoled) Color.Black else if (base.dark) Color(0xFF0B101A) else Color(0xFFF2F6FC),
            surface = if (base.amoled) Color(0xFF080C13) else if (base.dark) Color(0xE51A2638) else Color(0xFFFFFFFF),
            dialog = if (base.dark) Color(0xFF202D41) else Color(0xFFF8FAFE),
            groupFill = if (base.dark) Color(0xFF172337) else Color.White,
            accent = base.accent,
            accent2 = Color(0xFF9B65FF)
        )
        KayXDesignTheme.NOTHING_MATRIX -> base.copy(
            bg = if (base.amoled) Color.Black else if (base.dark) Color(0xFF090D0C) else Color(0xFFF1F5F2),
            surface = if (base.dark) Color(0xFF171D1A) else Color(0xFFFDFEFD),
            dialog = if (base.dark) Color(0xFF222B25) else Color(0xFFE9F0EB),
            groupFill = if (base.dark) Color(0xFF111713) else Color.White,
            accent = base.accent,
            accent2 = Color(0xFFB5E7C7)
        )
        KayXDesignTheme.TITANIUM_LUXURY -> base.copy(
            bg = if (base.amoled) Color.Black else if (base.dark) Color(0xFF111316) else Color(0xFFF5F3EF),
            surface = if (base.dark) Color(0xFF202329) else Color(0xFFFFFEFC),
            dialog = if (base.dark) Color(0xFF2A2D33) else Color(0xFFEDEAE4),
            groupFill = if (base.dark) Color(0xFF191C21) else Color.White,
            accent = base.accent,
            accent2 = Color(0xFFB9A27A)
        )
        KayXDesignTheme.AURORA_GLASS -> base.copy(
            bg = if (base.amoled) Color.Black else if (base.dark) Color(0xFF101022) else Color(0xFFF4F3FC),
            surface = if (base.dark) Color(0xFF211F39) else Color(0xFFFEFDFF),
            dialog = if (base.dark) Color(0xFF302C4D) else Color(0xFFEDEBFA),
            groupFill = if (base.dark) Color(0xFF19182E) else Color.White,
            accent = base.accent,
            accent2 = Color(0xFF72D9D0)
        )
        KayXDesignTheme.CRYSTAL_LIGHT -> base.copy(
            bg = if (base.amoled) Color.Black else if (base.dark) Color(0xFF111A29) else Color(0xFFF4F8FF),
            surface = if (base.dark) Color(0xFF202E43) else Color(0xFFFFFFFF),
            dialog = if (base.dark) Color(0xFF2A3A52) else Color(0xFFE8F0FC),
            groupFill = if (base.dark) Color(0xFF18263A) else Color(0xFFFBFDFF),
            accent = base.accent,
            accent2 = Color(0xFF7DB9E8)
        )
        KayXDesignTheme.AMOLED_PRO -> base.copy(
            bg = Color.Black, surface = Color(0xFF08090C), dialog = Color(0xFF11141A),
            groupFill = Color(0xFF050608), accent = base.accent, accent2 = Color(0xFF8BE8D0)
        )
    }
    return if (mode == ThemeMode.TRANSPARENT) themed.copy(
        surface = if (themed.dark) Color(0xB81A2638) else Color(0xBFFFFFFF),
        dialog = if (themed.dark) Color(0xD91B293C) else Color(0xD9F8FBFF),
        groupFill = if (themed.dark) Color(0x8C1C2A3D) else Color(0x8CFBFDFF),
        separator = if (themed.dark) Color(0x66FFFFFF) else Color(0x665B6C80),
        bg = if (themed.dark) Color(0xFF0B1018) else Color(0xFFF1F5FB)
    ) else themed


}

val LocalPalette = staticCompositionLocalOf { buildPalette(ThemeMode.DARK, true, AccentChoice.BLUE, KayXDesignTheme.LIQUID_GLASS) }

val Accent: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent
val Accent2: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.accent2
val Bg: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.bg
val GlassSurface: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.surface
val TextPrimary: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.fg
val TextMuted: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.muted
val Fg: Color @Composable @ReadOnlyComposable get() = LocalPalette.current.fg

@Composable
fun isKayXDark(): Boolean = if (SettingsStore.designTheme == KayXDesignTheme.AMOLED_PRO) true else when (SettingsStore.themeMode) {
    ThemeMode.DARK, ThemeMode.AMOLED -> true
    ThemeMode.LIGHT -> false
    ThemeMode.SYSTEM, ThemeMode.TRANSPARENT -> isSystemInDarkTheme()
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
    val palette = buildPalette(SettingsStore.themeMode, isSystemInDarkTheme(), SettingsStore.accent, SettingsStore.designTheme)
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
