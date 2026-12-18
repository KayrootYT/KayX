package com.kayx.manager.ui.ios

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.Spring
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kayx.manager.ui.glass.GlassCard
import com.kayx.manager.ui.theme.LocalPalette
import com.kayx.manager.data.settings.SettingsStore
import com.kayx.manager.data.settings.GlassMaterial

/**
 * Shared KayX page heading. Keeps title hierarchy and action alignment consistent
 * across the primary tabs and nested tool screens.
 */
@Composable
fun KayXPageHeader(
    title: String,
    subtitle: String? = null,
    eyebrow: String? = null,
    modifier: Modifier = Modifier,
    leading: @Composable (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {}
) {
    val palette = LocalPalette.current
    Row(
        modifier.fillMaxWidth().padding(vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (leading != null) {
            leading()
            Spacer(Modifier.width(6.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            if (!eyebrow.isNullOrBlank()) {
                Text(eyebrow.uppercase(), color = palette.accent, fontSize = 10.sp,
                    fontWeight = FontWeight.Bold, letterSpacing = 1.35.sp, maxLines = 1)
            }
            Text(title, color = palette.fg, fontSize = 30.sp, lineHeight = 35.sp,
                fontWeight = FontWeight.Bold, letterSpacing = (-.55).sp)
            if (!subtitle.isNullOrBlank()) {
                Text(subtitle, color = palette.muted,
                    style = MaterialTheme.typography.bodySmall, maxLines = 2)
            }
        }
        actions()
    }
}

@Composable
fun KayXToolTopBar(
    title: String,
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    actions: @Composable RowScope.() -> Unit = {}
) {
    GlassCard(modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 5.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = LocalPalette.current.accent)
            }
            Text(title, Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis,
                style = MaterialTheme.typography.titleMedium, color = LocalPalette.current.fg)
            actions()
        }
    }
}

@Composable
fun IosLargeTitle(title: String, modifier: Modifier = Modifier) {
    KayXPageHeader(title = title, modifier = modifier.padding(horizontal = 20.dp))
}

/**
 * Compact metric surface for dashboards. Keeps labels, values and icon treatment
 * consistent without turning every data point into a heavy card.
 */
@Composable
fun KayXMetricTile(
    label: String,
    value: String,
    icon: ImageVector,
    tint: Color,
    modifier: Modifier = Modifier,
    detail: String? = null
) {
    GlassCard(modifier, shape = RoundedCornerShape(19.dp), tint = tint) {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 11.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp)
        ) {
            com.kayx.manager.ui.Icon3D(icon, tint, size = 29.dp, contentDescription = label)
            Text(value, fontSize = 19.sp, lineHeight = 22.sp, fontWeight = FontWeight.Bold,
                color = LocalPalette.current.fg, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(label, fontSize = 11.sp, fontWeight = FontWeight.SemiBold,
                color = LocalPalette.current.muted, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (!detail.isNullOrBlank()) {
                Text(detail, fontSize = 10.sp, color = LocalPalette.current.muted,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** iOS inset-grouped section with an optional expandable settings header. */
@Composable
fun IosSection(
    header: String? = null,
    footer: String? = null,
    modifier: Modifier = Modifier,
    collapsible: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    val p = LocalPalette.current
    var expanded by remember(header) { mutableStateOf(!collapsible || header == "Appearance") }
    Column(modifier.fillMaxWidth().animateContentSize()) {
        if (header != null) {
            Row(
                Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(start = 20.dp, end = 20.dp, bottom = 4.dp)
                    .then(if (collapsible) Modifier.clickable(role = Role.Button) { expanded = !expanded } else Modifier),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(header.uppercase(), Modifier.weight(1f), fontSize = 11.sp,
                    fontWeight = FontWeight.Bold, color = p.accent, letterSpacing = 1.15.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (collapsible) Icon(
                    if (expanded) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                    contentDescription = if (expanded) "Collapse $header" else "Expand $header",
                    tint = p.muted, modifier = Modifier.size(22.dp)
                )
            }
        }
        if (!collapsible || expanded) {
            GlassCard(Modifier.fillMaxWidth().padding(horizontal = 14.dp), shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.fillMaxWidth(), content = content)
            }
            if (footer != null) Text(footer, Modifier.padding(start = 32.dp, end = 32.dp, top = 7.dp), fontSize = 13.sp, color = p.muted)
        }
    }
}

@Composable
fun IosDivider(inset: Dp = 16.dp) {
    Box(Modifier.padding(start = inset).fillMaxWidth().height(0.5.dp).background(LocalPalette.current.separator))
}

private fun settingsTileBrush(p: com.kayx.manager.ui.theme.KayXPalette): Brush = when (SettingsStore.glassMaterial) {
    GlassMaterial.TRANSPARENT -> Brush.verticalGradient(
        listOf(p.surface.copy(alpha = if (p.dark) .075f else .12f), p.groupFill.copy(alpha = .025f))
    )
    GlassMaterial.DARK -> Brush.verticalGradient(
        listOf(p.surface.copy(alpha = if (p.dark) .48f else .56f), p.groupFill.copy(alpha = if (p.dark) .27f else .34f))
    )
    GlassMaterial.LIGHT -> when {
        p.amoled -> Brush.verticalGradient(listOf(Color.White.copy(.065f), Color.White.copy(.025f)))
        p.dark -> Brush.verticalGradient(listOf(p.surface.copy(alpha = .24f), p.groupFill.copy(alpha = .13f)))
        else -> Brush.verticalGradient(listOf(p.surface.copy(alpha = .48f), p.groupFill.copy(alpha = .24f)))
    }
}

@Composable
fun IosRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    icon: ImageVector? = null,
    iconBg: Color = Color(0xFF007AFF),
    titleColor: Color = Color.Unspecified,
    chevron: Boolean = false,
    onClick: (() -> Unit)? = null,
    trailing: @Composable (() -> Unit)? = null
) {
    val p = LocalPalette.current
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) .988f else 1f,
        animationSpec = spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessMedium),
        label = "kayx-settings-row-press"
    )
    val base = if (onClick != null) modifier
        .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
        .clickable(interactionSource = interaction, indication = null, onClick = onClick)
    else modifier
    Row(
        base.fillMaxWidth()
            .padding(horizontal = 8.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(settingsTileBrush(p))
            .border(1.dp, p.separator.copy(alpha = if (SettingsStore.glassMaterial == GlassMaterial.TRANSPARENT) .58f else .78f), RoundedCornerShape(16.dp))
            .heightIn(min = 56.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (icon != null) {
            com.kayx.manager.ui.Icon3D(
                icon,
                iconBg,
                size = 34.dp,
                contentDescription = title,
                pressed = pressed
            )
            Spacer(Modifier.width(13.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 17.sp, color = if (titleColor == Color.Unspecified) p.fg else titleColor,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
            if (subtitle != null) Text(subtitle, fontSize = 13.sp, color = p.muted,
                maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        if (trailing != null) { Spacer(Modifier.width(8.dp)); trailing() }
        if (chevron) {
            Spacer(Modifier.width(4.dp))
            Icon(Icons.Default.ChevronRight, null, tint = p.muted.copy(alpha = .7f), modifier = Modifier.size(20.dp))
        }
    }
}

@Composable
fun IosSwitch(checked: Boolean, onChange: (Boolean) -> Unit) {
    val p = LocalPalette.current
    Switch(
        checked, onChange,
        colors = SwitchDefaults.colors(
            checkedThumbColor = Color.White, checkedTrackColor = Color(0xFF34C759), checkedBorderColor = Color.Transparent,
            uncheckedThumbColor = Color.White, uncheckedTrackColor = p.switchOff, uncheckedBorderColor = Color.Transparent
        )
    )
}

@Composable
fun IosSwitchRow(
    title: String, checked: Boolean, onChange: (Boolean) -> Unit,
    icon: ImageVector? = null, iconBg: Color = Color(0xFF007AFF), subtitle: String? = null
) {
    IosRow(title, subtitle = subtitle, icon = icon, iconBg = iconBg, onClick = { onChange(!checked) }) {
        IosSwitch(checked, onChange)
    }
}

/** iOS segmented control. */
@Composable
fun IosSegmented(options: List<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val p = LocalPalette.current
    Row(modifier.fillMaxWidth().clip(RoundedCornerShape(9.dp)).background(p.segTrack).padding(2.dp)) {
        options.forEachIndexed { i, label ->
            val sel = i == selected
            val segmentScale by animateFloatAsState(
                targetValue = if (sel) 1f else .975f,
                animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
                label = "kayx-segment-$i"
            )
            Box(
                Modifier.weight(1f).graphicsLayer { scaleX = segmentScale; scaleY = segmentScale }
                    .clip(RoundedCornerShape(7.dp))
                    .background(if (sel) p.segThumb else Color.Transparent)
                    .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) { onSelect(i) }
                    .padding(vertical = 7.dp),
                Alignment.Center
            ) {
                Text(label, fontSize = 13.sp, fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Medium, color = p.fg, maxLines = 1)
            }
        }
    }
}

@Composable
fun IosSegmentedRow(title: String, options: List<String>, selected: Int, subtitle: String? = null, onSelect: (Int) -> Unit) {
    val p = LocalPalette.current
    Column(
        Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 3.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(settingsTileBrush(p))
            .border(1.dp, p.separator.copy(alpha = if (SettingsStore.glassMaterial == GlassMaterial.TRANSPARENT) .58f else .78f), RoundedCornerShape(16.dp))
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(7.dp)
    ) {
        Text(title, fontSize = 16.sp, color = p.fg, fontWeight = FontWeight.Medium)
        if (subtitle != null) Text(subtitle, fontSize = 12.sp, color = p.muted)
        IosSegmented(options, selected, onSelect)
    }
}

/** iOS-style − / + stepper. */
@Composable
fun IosStepper(value: Int, onChange: (Int) -> Unit, range: IntRange) {
    val p = LocalPalette.current
    val canDown = value > range.first
    val canUp = value < range.last
    Row(Modifier.clip(RoundedCornerShape(8.dp)).background(p.segTrack), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.clickable(enabled = canDown) { onChange(value - 1) }.padding(horizontal = 14.dp, vertical = 6.dp)) {
            Icon(Icons.Default.Remove, null, tint = p.fg.copy(alpha = if (canDown) 1f else .3f), modifier = Modifier.size(18.dp))
        }
        Box(Modifier.width(1.dp).height(16.dp).background(p.separator))
        Box(Modifier.clickable(enabled = canUp) { onChange(value + 1) }.padding(horizontal = 14.dp, vertical = 6.dp)) {
            Icon(Icons.Default.Add, null, tint = p.fg.copy(alpha = if (canUp) 1f else .3f), modifier = Modifier.size(18.dp))
        }
    }
}
