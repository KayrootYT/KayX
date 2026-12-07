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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private enum class KayXGlassOption(val label: String, val storedValue: String) {
    LIGHT("Light", "LIGHT"),
    DARK("Dark", "DARK"),
    TRANSPARENT("Transparent", "CLEAR")
}

@Composable
internal fun KayXThemeStudio() {
    val context = LocalContext.current
    val prefs = remember(context) { context.getSharedPreferences("kayx_settings", android.content.Context.MODE_PRIVATE) }
    var selected by remember {
        mutableStateOf(
            KayXGlassOption.values().firstOrNull {
                it.storedValue == prefs.getString("liquid_glass_material", "LIGHT")
            } ?: KayXGlassOption.LIGHT
        )
    }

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
            KayXGlassOption.values().forEachIndexed { index, option ->
                SegmentedButton(
                    selected = selected == option,
                    onClick = {
                        selected = option
                        prefs.edit().putString("liquid_glass_material", option.storedValue).apply()
                    },
                    shape = SegmentedButtonDefaults.itemShape(index, KayXGlassOption.values().size)
                ) { Text(option.label, maxLines = 1) }
            }
        }
    }
}
