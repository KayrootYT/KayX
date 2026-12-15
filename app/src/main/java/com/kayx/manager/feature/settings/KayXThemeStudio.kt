package com.kayx.manager.feature.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import com.kayx.manager.data.settings.GlassMaterial
import com.kayx.manager.data.settings.SettingsStore
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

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
        SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
            GlassMaterial.values().forEachIndexed { index, option ->
                SegmentedButton(
                    selected = SettingsStore.glassMaterial == option,
                    onClick = { SettingsStore.updateGlassMaterial(option) },
                    shape = SegmentedButtonDefaults.itemShape(index, GlassMaterial.values().size)
                ) { Text(option.label, maxLines = 1) }
            }
        }
    }
}
