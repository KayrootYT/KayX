package com.kayx.manager.feature.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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

/**
 * Native Filament viewport for KayX Liquid Glass.
 * The tile and speech mark are real meshes with glTF transmission, IOR and volume materials.
 * Drag to orbit and pinch to zoom. SceneView owns and releases Filament resources with composition.
 */
@Composable
fun LiquidGlassPreview(modifier: Modifier = Modifier) {
    val engine = rememberEngine()
    val modelLoader = rememberModelLoader(engine)
    val materialLoader = rememberMaterialLoader(engine)
    val environmentLoader = rememberEnvironmentLoader(engine)
    val view = rememberView(engine).apply {
        // Enable screen-space refraction for the transmissive glTF crystal materials.
        setScreenSpaceRefractionEnabled(true)
    }

    val environment = rememberEnvironment(environmentLoader) {
        environmentLoader.createHDREnvironment(
            assetFileLocation = "environments/studio_liquid_glass.hdr"
        )!!
    }
    val nodes = rememberNodes {
        add(
            ModelNode(
                modelInstance = modelLoader.createModelInstance(
                    assetFileLocation = "models/kayx_liquid_glass_icon.glb"
                ),
                scaleToUnits = 1.48f
            )
        )
    }

    Box(
        modifier = modifier
            .clip(RoundedCornerShape(28.dp))
            .background(
                Brush.linearGradient(
                    listOf(Color(0xFF18283C), Color(0xFF080F1B), Color(0xFF101B2B))
                )
            )
    ) {
        Scene(
            modifier = Modifier.fillMaxSize(),
            engine = engine,
            view = view,
            renderer = rememberRenderer(engine),
            scene = rememberScene(engine),
            modelLoader = modelLoader,
            materialLoader = materialLoader,
            environmentLoader = environmentLoader,
            collisionSystem = rememberCollisionSystem(view),
            mainLightNode = rememberMainLightNode(engine) {
                intensity = 85_000.0f
            },
            environment = environment,
            cameraNode = rememberCameraNode(engine) {
                position = Position(z = 4.1f)
            },
            cameraManipulator = rememberCameraManipulator(),
            childNodes = nodes
        )
        Column(
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(start = 17.dp, top = 14.dp)
        ) {
            Text(
                text = "LIQUID GLASS",
                color = Color.White.copy(alpha = 0.94f),
                fontSize = 11.sp,
                letterSpacing = 1.8.sp,
                fontWeight = FontWeight.Bold
            )
            Text(
                text = "Crystal, rendered live",
                color = Color.White.copy(alpha = 0.64f),
                fontSize = 11.sp
            )
        }
        Text(
            text = "DRAG TO ROTATE  ·  PINCH TO ZOOM",
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(end = 15.dp, bottom = 12.dp),
            color = Color.White.copy(alpha = 0.58f),
            fontSize = 9.sp,
            letterSpacing = 0.7.sp,
            fontWeight = FontWeight.SemiBold
        )
    }
}
