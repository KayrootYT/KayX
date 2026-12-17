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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.mutableFloatStateOf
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

/** Active courier position loops independently from byte/item progress; completed actions settle at destination. */
internal fun fileActionCourierPosition(phase: Float, complete: Boolean, paused: Boolean, lastPosition: Float): Float = when {
    complete -> 1f
    paused -> lastPosition.coerceIn(0f, 1f)
    else -> phase.coerceIn(0f, 1f)
}

/**
 * Compact courier card. The runway reports actual transfer progress while the robot keeps moving
 * until the operation reaches a terminal state.
 */
@Composable
internal fun FileActionAnimationCard(
    state: FileActionVisualState,
    modifier: Modifier = Modifier,
    paused: Boolean = false
) {
    var sceneReady by remember(state.id) { mutableStateOf(false) }
    var lastCourierPosition by remember(state.id) { mutableFloatStateOf(0f) }
    var sceneFailed by remember(state.id) { mutableStateOf(false) }
    val loop = rememberInfiniteTransition(label = "kayx-file-action-fallback")
    val phase by loop.animateFloat(
        initialValue = 0f,
        targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1650), RepeatMode.Reverse),
        label = "kayx-file-action-fallback-phase"
    )
    val progress = state.progress?.coerceIn(0f, 1f)
    LaunchedEffect(phase, paused, state.complete) {
        if (!paused && !state.complete) lastCourierPosition = phase.coerceIn(0f, 1f)
    }
    // Courier motion is deliberately independent of transfer percentage and freezes on pause.
    // Slow finalization must not leave the robot parked at the edge while the operation is active.
    val courierTravel = fileActionCourierPosition(phase, state.complete, paused, lastCourierPosition)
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

            // Native courier is a complete fallback only. Once the packaged 3D scene
            // has rendered its first stable frame, hide it to prevent two robots overlapping.
            if (!sceneReady || sceneFailed) {
                Canvas(Modifier.fillMaxSize()) {
                    val w = size.width
                    val h = size.height
                    val progressTravel = progress ?: phase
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
                        size = Size(w * (.04f + .88f * progressTravel), h * .075f),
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
                    val robotX = w * (.12f + .76f * courierTravel) + drift
                    val bob = if (paused) 0f else kotlin.math.sin(phase * Math.PI * 2).toFloat() * 3.5f
                    val robotY = roadY - 23.dp.toPx() + bob
                    // Premium courier silhouette: shaded helmet, articulated limbs and a document gripped in its right hand.
                    val unit = 1.dp.toPx()
                    val gait = if (paused) 0f else kotlin.math.sin(phase * Math.PI * 2).toFloat()
                    val stride = gait * 5.5f * unit
                    val bodyBob = kotlin.math.abs(gait) * 1.6f * unit
                    val shadowY = roadY - 1.5f * unit
                    drawOval(Color.Black.copy(alpha = .24f), Offset(robotX - 13f * unit, shadowY - 1f * unit),
                        Size(26f * unit, 4f * unit))
                    // Walking legs and metallic joints.
                    drawLine(Color(0xFFB8C7DA), Offset(robotX - 4f * unit, robotY + 10f * unit),
                        Offset(robotX - 7f * unit - stride, robotY + 20f * unit), 4f * unit)
                    drawLine(Color(0xFFE8F2FF), Offset(robotX + 4f * unit, robotY + 10f * unit),
                        Offset(robotX + 7f * unit + stride, robotY + 20f * unit), 4f * unit)
                    drawCircle(Color(0xFFDAE8F8), 2.8f * unit, Offset(robotX - 7f * unit - stride, robotY + 20f * unit))
                    drawCircle(Color(0xFFDAE8F8), 2.8f * unit, Offset(robotX + 7f * unit + stride, robotY + 20f * unit))
                    drawRoundRect(Color(0xFF91A8C2), Offset(robotX - 12f * unit - stride, robotY + 21f * unit),
                        Size(10f * unit, 4f * unit), CornerRadius(2f * unit))
                    drawRoundRect(Color(0xFF91A8C2), Offset(robotX + 3f * unit + stride, robotY + 21f * unit),
                        Size(10f * unit, 4f * unit), CornerRadius(2f * unit))
                    // Left arm swings naturally; right arm stays forward to support the carried file.
                    drawLine(Color(0xFFB9CBE0), Offset(robotX - 10f * unit, robotY - 5f * unit),
                        Offset(robotX - 16f * unit, robotY + 2f * unit + stride * .45f), 4f * unit)
                    drawCircle(Color(0xFFEAF4FF), 2.4f * unit,
                        Offset(robotX - 16f * unit, robotY + 2f * unit + stride * .45f))
                    drawLine(Color(0xFFB9CBE0), Offset(robotX + 10f * unit, robotY - 5f * unit),
                        Offset(robotX + 16f * unit, robotY - 1f * unit), 4f * unit)
                    drawCircle(Color(0xFFEAF4FF), 2.4f * unit, Offset(robotX + 16f * unit, robotY - 1f * unit))
                    // Shoulder and torso have layered metallic highlights.
                    drawRoundRect(Brush.linearGradient(listOf(Color(0xFFF5FAFF), Color(0xFF8FAAC8), Color(0xFFD9E8F8))),
                        Offset(robotX - 10f * unit, robotY - 8f * unit + bodyBob), Size(20f * unit, 20f * unit),
                        CornerRadius(6f * unit))
                    drawRoundRect(Color(0xFF263B59), Offset(robotX - 6f * unit, robotY - 3f * unit + bodyBob),
                        Size(12f * unit, 7f * unit), CornerRadius(3f * unit))
                    drawRoundRect(Color(0xFF69E4F3), Offset(robotX - 3.5f * unit, robotY - 1f * unit + bodyBob),
                        Size(7f * unit, 2f * unit), CornerRadius(1f * unit))
                    // Helmet shell and dark glass visor.
                    drawCircle(Brush.radialGradient(listOf(Color.White, Color(0xFFB9D8F5), Color(0xFF627F9F)),
                        center = Offset(robotX - 2f * unit, robotY - 20f * unit), radius = 12f * unit),
                        9f * unit, Offset(robotX, robotY - 19f * unit + bodyBob))
                    drawRoundRect(Color(0xFF1C314B), Offset(robotX - 6f * unit, robotY - 22f * unit + bodyBob),
                        Size(12f * unit, 5f * unit), CornerRadius(2.5f * unit))
                    drawCircle(Color(0xFF7EF4FF), 1.2f * unit, Offset(robotX - 2.5f * unit, robotY - 19.5f * unit + bodyBob))
                    drawCircle(Color(0xFF7EF4FF), 1.2f * unit, Offset(robotX + 2.5f * unit, robotY - 19.5f * unit + bodyBob))
                    // File packet sits between the gripper fingers, not floating beside the courier.
                    val packetX = robotX + 19f * unit
                    val packetY = robotY - 3f * unit + bodyBob
                    drawRoundRect(Color(0xFF172A45), Offset(packetX - 5f * unit, packetY - 7f * unit),
                        Size(11f * unit, 15f * unit), CornerRadius(2f * unit))
                    drawRoundRect(Brush.linearGradient(listOf(Color.White, Color(0xFFD7E8FA))),
                        Offset(packetX - 4f * unit, packetY - 8f * unit), Size(9f * unit, 13f * unit),
                        CornerRadius(1.5f * unit))
                    drawRoundRect(Color(0xFF62C9F1), Offset(packetX - 2.5f * unit, packetY - 5f * unit),
                        Size(6f * unit, 1.5f * unit), CornerRadius(1f * unit))
                    repeat(3) { line ->
                        drawRoundRect(Color(0xFF9BAFC5), Offset(packetX - 2.5f * unit,
                            packetY - 2f * unit + line * 2.2f * unit), Size(5.5f * unit, .8f * unit),
                            CornerRadius(.4f * unit))
                    }
                    drawCircle(Color(0xFFEAF4FF), 2.1f * unit, Offset(packetX - 5f * unit, packetY + 1f * unit))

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
