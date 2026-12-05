package com.kayx.manager.feature.settings

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kayx.manager.data.settings.KayXDesignTheme
import com.kayx.manager.data.settings.SettingsStore
import com.kayx.manager.ui.glass.GlassCard
import com.kayx.manager.ui.theme.LocalPalette
import com.kayx.manager.ui.icons.LiquidGlassIconPreview

@Composable
internal fun KayXThemeStudio() {
    val palette = LocalPalette.current
    val selected = SettingsStore.designTheme
    // Filament is an optional heavyweight GL surface. Keep it out of the Settings
    // composition until the user explicitly asks to open the interactive preview.
    var show3dPreview by rememberSaveable { mutableStateOf(false) }

    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Text("Theme Studio", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = palette.fg)
        Text("Choose a complete KayX visual style. Your choice is saved automatically.", fontSize = 12.sp, color = palette.muted)

        Box(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(14.dp))
                .background(if (show3dPreview) palette.accent.copy(alpha = .12f) else palette.card)
                .clickable { show3dPreview = !show3dPreview }
                .padding(horizontal = 14.dp, vertical = 12.dp)
        ) {
            Text(
                if (show3dPreview) "Close interactive 3D preview" else "Open interactive 3D icon preview",
                color = palette.accent,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold
            )
        }
        if (show3dPreview) {
            LiquidGlassIconPreview(
                modifier = Modifier.fillMaxWidth().height(226.dp),
                accent = palette.accent
            )
        }

        KayXDesignTheme.values().toList().chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { theme ->
                    val active = selected == theme
                    val activeScale by animateFloatAsState(
                        targetValue = if (active) 1.012f else 1f,
                        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
                        label = "kayx-theme-selection"
                    )
                    GlassCard(
                        modifier = Modifier.weight(1f).graphicsLayer { scaleX = activeScale; scaleY = activeScale },
                        shape = RoundedCornerShape(17.dp),
                        tint = if (active) palette.accent else Color.Unspecified,
                        onClick = { SettingsStore.updateDesignTheme(theme) }
                    ) {
                        Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            ThemeSwatch(theme, active)
                            Text(theme.label, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = palette.fg, maxLines = 1)
                            Text(theme.subtitle, fontSize = 10.sp, color = palette.muted, maxLines = 2, minLines = 2)
                            if (active) Text("✓ ACTIVE", fontSize = 9.sp, fontWeight = FontWeight.Bold, color = palette.accent)
                        }
                    }
                }
                if (row.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun ThemeSwatch(theme: KayXDesignTheme, active: Boolean) {
    val p = LocalPalette.current
    val colors = when (theme) {
        KayXDesignTheme.LIQUID_GLASS -> listOf(Color(0xFF101A2B), Color(0xFF4F82C8), Color(0xFF83B3FF))
        KayXDesignTheme.NOTHING_MATRIX -> listOf(Color(0xFF0B100D), Color(0xFF243B2C), Color(0xFF76E6A8))
        KayXDesignTheme.TITANIUM_LUXURY -> listOf(Color(0xFF17191D), Color(0xFF4A4B4D), Color(0xFFD6BD8B))
        KayXDesignTheme.AURORA_GLASS -> listOf(Color(0xFF17142D), Color(0xFF6653A6), Color(0xFF72D9D0))
        KayXDesignTheme.CRYSTAL_LIGHT -> listOf(Color(0xFFEAF2FF), Color(0xFFB9D2F4), Color(0xFF3978CE))
        KayXDesignTheme.AMOLED_PRO -> listOf(Color.Black, Color(0xFF151A23), Color(0xFF78B5FF))
    }
    Box(
        Modifier.fillMaxWidth().height(43.dp).clip(RoundedCornerShape(11.dp))
            .background(Brush.horizontalGradient(colors))
            .then(if (active) Modifier.border(1.dp, p.accent, RoundedCornerShape(11.dp)) else Modifier),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(Modifier.padding(horizontal = 9.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
            repeat(3) { index ->
                Box(
                    Modifier.size(if (index == 0) 18.dp else 25.dp, 22.dp)
                        .clip(RoundedCornerShape(7.dp))
                        .background(if (index == 2) Color.White.copy(alpha = .24f) else Color.White.copy(alpha = .12f))
                        .border(.7.dp, Color.White.copy(alpha = .35f), RoundedCornerShape(7.dp))
                )
            }
        }
    }
}
