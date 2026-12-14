package com.kayx.manager.feature.filebrowser

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.kayx.manager.ui.glass.GlassCard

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

/**
 * Compact, video-style courier card. The 3D scene owns the moving robot and runway;
 * Compose overlays the live operation label and percentage without a second progress bar.
 */
@Composable
internal fun FileActionAnimationCard(
    state: FileActionVisualState,
    modifier: Modifier = Modifier,
    paused: Boolean = false
) {
    var sceneReady by remember(state.id) { mutableStateOf(false) }
    var sceneFailed by remember(state.id) { mutableStateOf(false) }
    val loop = rememberInfiniteTransition(label = "kayx-file-action-fallback")
    val phase by loop.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1650), RepeatMode.Reverse),
        label = "kayx-file-action-fallback-phase"
    )
    val progress = state.progress?.coerceIn(0f, 1f)
    val percent = when {
        progress != null -> "${(progress * 100f).toInt()}%"
        state.complete -> "100%"
        else -> "…"
    }
    val operationLabel = buildString {
        append(state.title)
        if (state.fileName.isNotBlank()) append(": ").append(state.fileName)
    }

    GlassCard(modifier.fillMaxWidth()) {
        Box(
            Modifier
                .fillMaxWidth()
                .height(116.dp)
                .clip(RoundedCornerShape(17.dp))
                .background(
                    Brush.linearGradient(
                        listOf(Color(0xFF174B91), Color(0xFF244C91), Color(0xFF39205F))
                    )
                )
        ) {
            if (!sceneFailed) key(state.id) {
                FileActionScene3D(
                    state = state,
                    paused = paused,
                    onReady = { sceneReady = true },
                    onFailed = { sceneFailed = true; sceneReady = false },
                    modifier = Modifier.fillMaxSize()
                )
            }

            // Native low-cost fallback while WebGL initializes or if the device cannot render it.
            // Always draw the native courier on top of WebGL. WebView may report ready
            // before its first stable frame, or lose its GL surface while progress continues.
            run {
                Canvas(Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val travel = progress ?: phase
                    val roadY = h * .79f
                    drawRoundRect(
                        color = Color.White.copy(alpha = .18f),
                        topLeft = Offset(w * .06f, roadY),
                        size = Size(w * .88f, h * .075f),
                        cornerRadius = CornerRadius(h * .04f)
                    )
                    drawRoundRect(
                        brush = Brush.horizontalGradient(
                            listOf(Color(0xFF68D8FF), Color(0xFF9D83FF))
                        ),
                        topLeft = Offset(w * .06f, roadY),
                        size = Size(w * (.04f + .88f * travel), h * .075f),
                        cornerRadius = CornerRadius(h * .04f)
                    )
                    // Source and destination pads
                    listOf(w * .12f, w * .88f).forEachIndexed { index, x ->
                        drawRoundRect(
                            color = (if (index == 0) Color(0xFF71C9FF) else Color(0xFFC1A5FF)).copy(alpha = .85f),
                            topLeft = Offset(x - 13.dp.toPx(), roadY - 16.dp.toPx()),
                            size = Size(26.dp.toPx(), 16.dp.toPx()),
                            cornerRadius = CornerRadius(4.dp.toPx())
                        )
                    }
                    val drift = if (paused) 0f else kotlin.math.sin(phase * Math.PI * 2).toFloat() * 5.dp.toPx()
                    val robotX = w * (.12f + .76f * travel) + drift
                    val bob = if (paused) 0f else kotlin.math.sin(phase * Math.PI * 2).toFloat() * 3.5f
                    val robotY = roadY - 23.dp.toPx() + bob
                    // Glossy courier head, visor, body and limbs
                    drawLine(Color.White.copy(alpha = .9f), Offset(robotX, robotY - 22.dp.toPx()), Offset(robotX, robotY - 28.dp.toPx()), 2.dp.toPx())
                    drawCircle(Color(0xFF8DEBFF), 3.dp.toPx(), Offset(robotX, robotY - 29.dp.toPx()))
                    drawRoundRect(
                        Brush.linearGradient(listOf(Color.White, Color(0xFF80CFFF), Color(0xFFB69BFF))),
                        Offset(robotX - 8.dp.toPx(), robotY - 21.dp.toPx()),
                        Size(16.dp.toPx(), 14.dp.toPx()),
                        CornerRadius(5.dp.toPx())
                    )
                    drawRoundRect(Color(0xFF233C68), Offset(robotX - 6.dp.toPx(), robotY - 17.dp.toPx()), Size(12.dp.toPx(), 6.dp.toPx()), CornerRadius(3.dp.toPx()))
                    drawRoundRect(
                        Color.White.copy(alpha = .95f),
                        Offset(robotX - 7.dp.toPx(), robotY - 5.dp.toPx()),
                        Size(14.dp.toPx(), 13.dp.toPx()),
                        CornerRadius(4.dp.toPx())
                    )
                    drawRoundRect(
                        Color(0xFFBDEBFF),
                        Offset(robotX + 8.dp.toPx(), robotY - 11.dp.toPx()),
                        Size(10.dp.toPx(), 13.dp.toPx()),
                        CornerRadius(2.dp.toPx())
                    )
                    drawLine(Color.White, Offset(robotX - 5.dp.toPx(), robotY + 7.dp.toPx()), Offset(robotX - 8.dp.toPx(), robotY + 13.dp.toPx()), 2.dp.toPx())
                    drawLine(Color.White, Offset(robotX + 5.dp.toPx(), robotY + 7.dp.toPx()), Offset(robotX + 8.dp.toPx(), robotY + 13.dp.toPx()), 2.dp.toPx())
                    drawLine(Color.White.copy(alpha = .9f), Offset(robotX - 7.dp.toPx(), robotY), Offset(robotX - 12.dp.toPx(), robotY + 4.dp.toPx()), 2.dp.toPx())
                    drawLine(Color.White.copy(alpha = .9f), Offset(robotX + 7.dp.toPx(), robotY), Offset(robotX + 12.dp.toPx(), robotY - 3.dp.toPx()), 2.dp.toPx())
                }
            }

            androidx.compose.foundation.layout.Row(
                Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopStart)
                    .padding(start = 12.dp, end = 12.dp, top = 9.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text(
                    operationLabel,
                    modifier = Modifier.weight(1f),
                    color = Color.White.copy(alpha = .96f),
                    style = MaterialTheme.typography.labelMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    percent,
                    color = when (state.kind) {
                        FileActionKind.DELETE -> Color(0xFFFF8793)
                        FileActionKind.MOVE -> Color(0xFFFFD16C)
                        FileActionKind.ZIP, FileActionKind.UNZIP -> Color(0xFFD0B4FF)
                        FileActionKind.RENAME, FileActionKind.CREATE -> Color(0xFF7AF0C5)
                        else -> Color(0xFF8FE3FF)
                    },
                    style = MaterialTheme.typography.labelMedium
                )
            }
        }
    }
}
