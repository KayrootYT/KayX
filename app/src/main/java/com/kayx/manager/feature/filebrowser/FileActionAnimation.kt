package com.kayx.manager.feature.filebrowser

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.dp
import com.kayx.manager.ui.glass.GlassCard
import com.kayx.manager.ui.theme.Accent
import com.kayx.manager.ui.theme.Fg

enum class FileActionKind { DELETE, MOVE, COPY, RENAME, ZIP, UNZIP, CREATE, DUPLICATE, RESTORE, UNDO, OTHER }

data class FileActionVisualState(
    val id: String,
    val kind: FileActionKind,
    val title: String,
    val fileName: String,
    val progress: Float? = null,
    val detail: String? = null,
    val complete: Boolean = false
)

/** Small, low-cost Liquid Glass animation shared by file operations. */
@Composable
internal fun FileActionAnimationCard(
    state: FileActionVisualState,
    modifier: Modifier = Modifier,
    paused: Boolean = false
) {
    var sceneReady by remember(state.id) { mutableStateOf(false) }
    var sceneFailed by remember(state.id) { mutableStateOf(false) }
    val loop = rememberInfiniteTransition(label = "kayx-file-action")
    val phase by loop.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1650), RepeatMode.Reverse),
        label = "kayx-file-action-phase"
    )
    val accent = Accent
    val foreground = Fg
    GlassCard(modifier.fillMaxWidth()) {
        Column(Modifier.fillMaxWidth()) {
            if (!sceneFailed) key(state.id) {
                FileActionScene3D(
                    state = state,
                    paused = paused,
                    onReady = { sceneReady = true },
                    onFailed = { sceneFailed = true; sceneReady = false },
                    modifier = Modifier.fillMaxWidth().height(96.dp).padding(horizontal = 8.dp)
                )
            }
            Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!sceneReady) Box(Modifier.size(width = 104.dp, height = 68.dp), contentAlignment = Alignment.Center) {
                Canvas(Modifier.size(width = 104.dp, height = 68.dp)) {
                    val w = size.width
                    val h = size.height
                    val glass = Brush.linearGradient(
                        listOf(Color.White.copy(alpha = .34f), accent.copy(alpha = .22f), Color.White.copy(alpha = .08f))
                    )
                    val edge = Color.White.copy(alpha = .72f)
                    val travel = state.progress?.coerceIn(0f, 1f) ?: phase
                    val sourceX = w * (.13f + .67f * travel)

                    fun drawFile(x: Float, y: Float, scale: Float = 1f, alpha: Float = 1f) {
                        val fw = 23f * scale
                        val fh = 29f * scale
                        drawRoundRect(
                            brush = glass,
                            topLeft = Offset(x - fw / 2f, y - fh / 2f),
                            size = Size(fw, fh),
                            cornerRadius = CornerRadius(5f * scale),
                            alpha = alpha
                        )
                        drawRoundRect(
                            color = edge.copy(alpha = alpha),
                            topLeft = Offset(x - fw / 2f, y - fh / 2f),
                            size = Size(fw, fh),
                            cornerRadius = CornerRadius(5f * scale),
                            style = Stroke(width = 1.3f)
                        )
                        repeat(2) { index ->
                            drawLine(
                                color = foreground.copy(alpha = .58f * alpha),
                                start = Offset(x - fw * .25f, y - fh * .05f + index * 6f * scale),
                                end = Offset(x + fw * .23f, y - fh * .05f + index * 6f * scale),
                                strokeWidth = 1.1f * scale
                            )
                        }
                    }

                    when (state.kind) {
                        FileActionKind.DELETE -> {
                            val binX = w * .80f
                            val binY = h * .53f
                            drawRoundRect(glass, Offset(binX - 13f, binY - 12f), Size(26f, 27f),
                                CornerRadius(5f), alpha = .82f)
                            drawRoundRect(edge, Offset(binX - 13f, binY - 12f), Size(26f, 27f),
                                CornerRadius(5f), style = Stroke(1.5f))
                            val lidLift = ((travel - .52f) / .48f).coerceIn(0f, 1f) * 5f
                            val binShake = kotlin.math.sin(travel * Math.PI * 8.0).toFloat() * 1.3f
                            drawLine(edge, Offset(binX - 16f + binShake, binY - 16f - lidLift),
                                Offset(binX + 16f + binShake, binY - 16f - lidLift), 2f)
                            drawLine(edge.copy(alpha = .75f), Offset(binX - 5f, binY - 6f), Offset(binX - 5f, binY + 9f), 1.2f)
                            drawLine(edge.copy(alpha = .75f), Offset(binX + 4f, binY - 6f), Offset(binX + 4f, binY + 9f), 1.2f)
                            val fileAlpha = (1f - travel).coerceIn(.04f, 1f)
                            drawFile(sourceX, h * .48f, 1f - travel * .22f, fileAlpha)
                            if (travel > .52f) {
                                val burst = (travel - .52f) / .48f
                                repeat(9) { index ->
                                    val angle = (index * 40f) * (Math.PI / 180.0)
                                    val distance = 2f + burst * 7f
                                    drawCircle(
                                        accent.copy(alpha = (1f - burst).coerceIn(0f, 1f) * .85f),
                                        radius = 1.5f + (index % 3) * .45f,
                                        center = Offset(binX + kotlin.math.cos(angle).toFloat() * distance,
                                            binY + kotlin.math.sin(angle).toFloat() * distance)
                                    )
                                }
                            }
                        }
                        FileActionKind.COPY, FileActionKind.DUPLICATE -> {
                            drawFile(w * .28f, h * .52f, 1f, .58f)
                            drawFile(w * (.48f + .22f * travel), h * .52f, .92f, 1f)
                            drawCircle(accent.copy(alpha = .8f), 2.2f, Offset(w * .53f, h * .52f))
                        }
                        FileActionKind.MOVE -> {
                            drawRoundRect(glass, Offset(w * .72f, h * .28f), Size(24f, 29f),
                                CornerRadius(6f), alpha = .30f)
                            drawRoundRect(edge.copy(alpha = .65f), Offset(w * .72f, h * .28f), Size(24f, 29f),
                                CornerRadius(6f), style = Stroke(1.2f))
                            drawFile(sourceX, h * .52f, 1f - travel * .15f, 1f)
                            drawLine(accent.copy(alpha = .8f), Offset(w * .42f, h * .52f),
                                Offset(w * .69f, h * .52f), 2f)
                        }
                        FileActionKind.ZIP -> {
                            drawRoundRect(glass, Offset(w * .15f, h * .25f), Size(38f, 35f),
                                CornerRadius(7f), alpha = .72f)
                            drawRoundRect(edge, Offset(w * .15f, h * .25f), Size(38f, 35f),
                                CornerRadius(7f), style = Stroke(1.3f))
                            repeat(4) { index ->
                                val y = h * (.33f + index * .075f)
                                drawRoundRect(accent.copy(alpha = .72f), Offset(w * (.34f - travel * .13f), y),
                                    Size(5f, 4f), CornerRadius(1f))
                            }
                            drawFile(w * (.68f - travel * .18f), h * .50f, .78f, 1f - travel * .4f)
                        }
                        FileActionKind.UNZIP -> {
                            drawRoundRect(glass, Offset(w * .66f, h * .24f), Size(35f, 34f),
                                CornerRadius(7f), alpha = .55f)
                            drawRoundRect(edge, Offset(w * .66f, h * .24f), Size(35f, 34f),
                                CornerRadius(7f), style = Stroke(1.2f))
                            repeat(3) { index ->
                                val spread = travel * 13f
                                drawFile(w * (.36f + index * .15f), h * (.48f + (index - 1) * spread / 22f),
                                    .55f, .55f + travel * .4f)
                            }
                        }
                        FileActionKind.RENAME -> {
                            drawFile(w * .32f, h * .50f, 1f, 1f)
                            drawLine(accent, Offset(w * .49f, h * .52f), Offset(w * .67f, h * .52f), 2f)
                            drawCircle(accent.copy(alpha = .9f), 3f, Offset(w * .72f, h * .52f))
                        }
                        else -> {
                            drawRoundRect(glass, Offset(w * .32f, h * .19f), Size(38f, 43f),
                                CornerRadius(8f), alpha = .8f)
                            drawRoundRect(edge, Offset(w * .32f, h * .19f), Size(38f, 43f),
                                CornerRadius(8f), style = Stroke(1.4f))
                            drawCircle(accent.copy(alpha = .9f), 5f, Offset(w * (.72f - phase * 5f), h * .52f))
                        }
                    }

                    // Tiny glass courier follows the real worker progress (not a timer).
                    // Canvas-only geometry keeps this lightweight on mid-range Android devices.
                    if (state.kind == FileActionKind.COPY || state.kind == FileActionKind.MOVE ||
                        state.kind == FileActionKind.DELETE || state.kind == FileActionKind.UNZIP) {
                        val robotX = w * (.12f + .69f * travel)
                        val robotY = h * .53f
                        val bob = if (state.progress == null && !state.complete)
                            kotlin.math.sin(phase * Math.PI * 2.0).toFloat() * 1.6f else 0f
                        val y = robotY + bob
                        val robotGlass = Brush.linearGradient(
                            listOf(Color.White.copy(alpha = .92f), accent.copy(alpha = .72f), accent.copy(alpha = .38f))
                        )
                        // antenna
                        drawLine(edge, Offset(robotX, y - 18f), Offset(robotX + 1f, y - 23f), 1.5f)
                        drawCircle(accent, 2.2f, Offset(robotX + 1f, y - 24f))
                        // head and glossy visor
                        drawRoundRect(robotGlass, Offset(robotX - 8f, y - 18f), Size(16f, 13f),
                            CornerRadius(5f))
                        drawRoundRect(edge.copy(alpha = .9f), Offset(robotX - 8f, y - 18f), Size(16f, 13f),
                            CornerRadius(5f), style = Stroke(1.1f))
                        drawCircle(foreground.copy(alpha = .9f), 1.35f, Offset(robotX - 3f, y - 12f))
                        drawCircle(foreground.copy(alpha = .9f), 1.35f, Offset(robotX + 3f, y - 12f))
                        // body, arms and little moving legs
                        drawRoundRect(robotGlass, Offset(robotX - 7f, y - 4f), Size(14f, 13f),
                            CornerRadius(4f))
                        drawRoundRect(edge.copy(alpha = .8f), Offset(robotX - 7f, y - 4f), Size(14f, 13f),
                            CornerRadius(4f), style = Stroke(1f))
                        drawLine(edge, Offset(robotX - 7f, y), Offset(robotX - 12f, y + 5f), 2f)
                        drawLine(edge, Offset(robotX + 7f, y), Offset(robotX + 12f, y - 3f), 2f)
                        drawLine(edge, Offset(robotX - 3f, y + 8f), Offset(robotX - 5f, y + 14f), 2f)
                        drawLine(edge, Offset(robotX + 3f, y + 8f), Offset(robotX + 5f, y + 14f), 2f)
                        if (state.kind != FileActionKind.DELETE || travel < .92f) {
                            drawRoundRect(glass, Offset(robotX + 9f, y - 7f), Size(8f, 10f),
                                CornerRadius(2f), alpha = .95f)
                            drawRoundRect(edge, Offset(robotX + 9f, y - 7f), Size(8f, 10f),
                                CornerRadius(2f), style = Stroke(.8f))
                        }
                    }
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                Text(
                    if (state.complete) "${state.title} complete" else state.title,
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Text(
                    state.detail ?: state.fileName,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1
                )
                if (state.progress == null) {
                    LinearProgressIndicator(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(4.dp)))
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        LinearProgressIndicator(
                            progress = { state.progress.coerceIn(0f, 1f) },
                            modifier = Modifier.weight(1f).height(4.dp).clip(RoundedCornerShape(4.dp))
                        )
                        Text(
                            "${(state.progress.coerceIn(0f, 1f) * 100f).toInt()}%",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }
        }
    }
}
