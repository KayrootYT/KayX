package com.kayx.manager.ui.icons

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoAwesome
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kayx.manager.ui.theme.LocalPalette
import io.github.sceneview.Scene
import io.github.sceneview.rememberCameraManipulator
import io.github.sceneview.rememberCameraNode
import io.github.sceneview.rememberCollisionSystem
import io.github.sceneview.rememberEngine
import io.github.sceneview.rememberEnvironment
import io.github.sceneview.rememberEnvironmentLoader
import io.github.sceneview.rememberMainLightNode
import io.github.sceneview.rememberMaterialLoader
import io.github.sceneview.rememberModelLoader
import io.github.sceneview.rememberNodes
import io.github.sceneview.rememberRenderer
import io.github.sceneview.rememberScene
import io.github.sceneview.rememberView
import io.github.sceneview.math.Position
import io.github.sceneview.node.ModelNode

/** One opt-in Filament viewport; never instantiate this inside a scrolling icon grid. */
@Composable
fun LiquidGlassIconPreview(
    modifier: Modifier = Modifier,
    icon: ImageVector = Icons.Default.AutoAwesome,
    accent: Color = Color(0xFF83B3FF)
) {
    val palette = LocalPalette.current
    var gradientBackground by remember { mutableStateOf(!palette.dark) }
    val engine = rememberEngine()
    val modelLoader = rememberModelLoader(engine)
    val materialLoader = rememberMaterialLoader(engine)
    val environmentLoader = rememberEnvironmentLoader(engine)
    val view = rememberView(engine).apply { setScreenSpaceRefractionEnabled(true) }
    val environment = rememberEnvironment(environmentLoader) {
        environmentLoader.createHDREnvironment(
            assetFileLocation = "environments/kayx_studio.hdr",
            createSkybox = false
        )!!
    }
    val nodes = rememberNodes {
        add(ModelNode(
            modelInstance = modelLoader.createModelInstance(assetFileLocation = "models/kayx_crystal_housing.gltf"),
            scaleToUnits = 1.48f
        ))
    }

    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("3D ICON PREVIEW", color = palette.fg, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            FilterChip(selected = !gradientBackground, onClick = { gradientBackground = false }, label = { Text("Clear") })
            FilterChip(selected = gradientBackground, onClick = { gradientBackground = true }, label = { Text("Gradient") })
        }
        Box(
            Modifier.fillMaxWidth().weight(1f).clip(RoundedCornerShape(25.dp))
                .background(if (gradientBackground) Brush.linearGradient(
                    listOf(Color(0xFF101A2B), Color(0xFF263F64), Color(0xFF111827))
                ) else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent)))
        ) {
            Scene(
                modifier = Modifier.fillMaxSize(),
                engine = engine,
                view = view,
                isOpaque = false,
                renderer = rememberRenderer(engine),
                scene = rememberScene(engine),
                modelLoader = modelLoader,
                materialLoader = materialLoader,
                environmentLoader = environmentLoader,
                collisionSystem = rememberCollisionSystem(view),
                mainLightNode = rememberMainLightNode(engine) { intensity = 85_000.0f },
                environment = environment,
                cameraNode = rememberCameraNode(engine) { position = Position(z = 4.1f) },
                cameraManipulator = rememberCameraManipulator(),
                childNodes = nodes
            )
            Icon(icon, null, Modifier.align(Alignment.Center).size(68.dp), tint = accent)
            Text("DRAG TO ROTATE · PINCH TO ZOOM",
                Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                color = Color.White.copy(alpha = .72f), fontSize = 9.sp, letterSpacing = 1.sp,
                fontWeight = FontWeight.SemiBold)
        }
    }
}
