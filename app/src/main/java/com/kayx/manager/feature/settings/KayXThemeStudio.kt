package com.kayx.manager.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.kayx.manager.data.settings.GlassMaterial
import com.kayx.manager.data.settings.SettingsStore
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kayx.manager.ui.ios.IosSegmented

@Composable
internal fun KayXThemeStudio() {

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Text("Glass appearance", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
        Text(
            "Choose how the glass surface looks. Transparent keeps the background visible through the glass.",
            fontSize = 12.sp,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        val options = GlassMaterial.values()
        IosSegmented(
            options = options.map { it.label },
            selected = options.indexOf(SettingsStore.glassMaterial).coerceAtLeast(0),
            onSelect = { index -> SettingsStore.updateGlassMaterial(options[index]) }
        )
    }
}
