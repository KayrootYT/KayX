package com.kayx.manager.feature.settings

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Paint
import android.net.Uri
import android.os.Build
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.ContentScale
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.sp
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import kotlin.math.min
import kotlin.math.max
import com.kayx.manager.ui.experimental.KayXGlassShaderPrototype

private fun decodeStudioImage(context: Context, uri: Uri, maxDimension: Int = 2048): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    var sample = 1
    while (bounds.outWidth / sample > maxDimension || bounds.outHeight / sample > maxDimension) sample *= 2
    val options = BitmapFactory.Options().apply { inSampleSize = sample.coerceAtLeast(1) }
    return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
}

private enum class GlassScene(val label: String) { BOTANICAL("Botanical"), MESH("Mesh"), AMOLED("AMOLED"), LIGHT("Light"), CUSTOM("Custom") }
private enum class GlassMaterial(val label: String) { LIGHT("Light"), DARK("Dark"), CLEAR("Transparent") }
private enum class GlassShape(val label: String) { SQUARE("Square"), CIRCLE("Circle"), PILL("Pill") }

/**
 * Native Compose counterpart of the supplied Liquid Glass Button demo.
 * All controls are local, real controls; no WebView or HTML runtime is used.
 */
@Composable
fun KayXLiquidGlassStudioScreen(onBack: () -> Unit) {
    BackHandler(onBack = onBack)
    val context = LocalContext.current
    val density = androidx.compose.ui.platform.LocalDensity.current.density
    val prefs = remember(context) { context.getSharedPreferences("kayx_settings", Context.MODE_PRIVATE) }
    var scene by remember { mutableStateOf(runCatching { GlassScene.valueOf(prefs.getString("liquid_glass_scene", "BOTANICAL") ?: "BOTANICAL") }.getOrDefault(GlassScene.BOTANICAL)) }
    var material by remember { mutableStateOf(runCatching { GlassMaterial.valueOf(prefs.getString("liquid_glass_material", "LIGHT") ?: "LIGHT") }.getOrDefault(GlassMaterial.LIGHT)) }
    var shape by remember { mutableStateOf(GlassShape.SQUARE) }
    var ior by remember { mutableFloatStateOf(prefs.getFloat("liquid_glass_ior", 1.15f)) }
    var dispersion by remember { mutableFloatStateOf(prefs.getFloat("liquid_glass_dispersion", 1.1f)) }
    var rippleStrength by remember { mutableFloatStateOf(prefs.getFloat("liquid_glass_ripple", 1.2f)) }
    var active by remember { mutableStateOf(false) }
    var pointerDown by remember { mutableStateOf(false) }
    var rippleToken by remember { mutableIntStateOf(0) }
    var lastRippleAt by remember { mutableLongStateOf(0L) }
    var tilt by remember { mutableStateOf(Offset.Zero) }
    var rippleCenter by remember { mutableStateOf(Offset.Zero) }
    var reduceMotion by remember { mutableStateOf(prefs.getBoolean("liquid_glass_reduce_motion", false)) }
    var reduceTransparency by remember { mutableStateOf(prefs.getBoolean("liquid_glass_reduce_transparency", false)) }
    val rippleProgress = remember { Animatable(1f) }
    LaunchedEffect(rippleToken, reduceMotion) {
        if (rippleToken > 0 && !reduceMotion) {
            rippleProgress.snapTo(0f)
            rippleProgress.animateTo(1f, tween(900))
        } else rippleProgress.snapTo(1f)
    }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var customBitmap by remember { mutableStateOf<Bitmap?>(null) }
    var status by remember { mutableStateOf("Tap or drag the glass preview to create ripples.") }
    val shapeWidth = when (shape) { GlassShape.PILL -> 236.dp; else -> 154.dp }
    val shapeHeight = when (shape) { GlassShape.PILL -> 104.dp; GlassShape.CIRCLE -> 154.dp; GlassShape.SQUARE -> 154.dp }
    val radius = when (shape) { GlassShape.CIRCLE -> 100.dp; GlassShape.PILL -> 100.dp; GlassShape.SQUARE -> 34.dp }
    val sceneBitmap = remember(scene, customBitmap, pan) {
        createKayXGlassStudioBackdrop(scene.name, customBitmap, pan.x, pan.y)
    }
    DisposableEffect(sceneBitmap) {
        onDispose { if (!sceneBitmap.isRecycled) sceneBitmap.recycle() }
    }
    val shapeWidthPx = with(androidx.compose.ui.platform.LocalDensity.current) { shapeWidth.toPx() }
    val shapeHeightPx = with(androidx.compose.ui.platform.LocalDensity.current) { shapeHeight.toPx() }
    val runtimeShader = remember(sceneBitmap, shape, shapeWidthPx, shapeHeightPx, ior, dispersion) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) runCatching {
            KayXGlassShaderPrototype.create(
                backdrop = sceneBitmap,
                widthPx = shapeWidthPx,
                heightPx = shapeHeightPx,
                radiusPx = when (shape) {
                    GlassShape.SQUARE -> shapeHeightPx * .22f
                    else -> shapeHeightPx * .5f
                },
                symbolColor = Color.White,
                ior = ior,
                dispersion = dispersion
            )
        }.getOrNull() else null
    }
    val shaderPaint = remember(runtimeShader) {
        runtimeShader?.let { Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = it } }
    }

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            val decoded = runCatching { decodeStudioImage(context, uri) }.getOrNull()
            if (decoded != null) {
                customBitmap?.takeUnless { it.isRecycled }?.recycle()
                customBitmap = decoded
                scene = GlassScene.CUSTOM
                prefs.edit().putString("liquid_glass_scene", GlassScene.CUSTOM.name).apply()
                status = "Custom image loaded. Drag the scene to reposition it."
            } else status = "Could not open that image."
        }
    }
    DisposableEffect(Unit) {
        onDispose { customBitmap?.takeUnless { it.isRecycled }?.recycle() }
    }

    Column(
        Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()
            .verticalScroll(rememberScrollState()).navigationBarsPadding().padding(horizontal = 18.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onBack) { Text("‹  Settings") }
            Spacer(Modifier.weight(1f))
            Text("NATIVE MATERIAL", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold, letterSpacing = 1.3.sp)
        }
        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("Liquid Glass Studio", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Text("A native Android port of your supplied WebGL demo.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        // Interactive background scene: presets, custom image and pan gesture.
        Card(shape = RoundedCornerShape(26.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("BACKGROUND SCENE", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(7.dp), modifier = Modifier.fillMaxWidth()) {
                    GlassScene.values().filter { it != GlassScene.CUSTOM }.forEach { option ->
                        FilterChip(selected = scene == option, onClick = { scene = option; prefs.edit().putString("liquid_glass_scene", option.name).apply(); status = "Background: ${option.label}" }, label = { Text(option.label, fontSize = 11.sp) })
                    }
                }
                OutlinedButton(onClick = { imagePicker.launch("image/*") }, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.Image, null); Spacer(Modifier.width(8.dp)); Text("Upload custom background image")
                }
                Box(
                    Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(18.dp))
                        .pointerInput(scene, customBitmap) {
                            detectDragGestures { change, drag -> change.consume(); pan += drag }
                        }
                ) {
                    Image(
                        bitmap = sceneBitmap.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    Text("DRAG TO PAN", Modifier.align(Alignment.BottomCenter).padding(8.dp), color=Color.White.copy(alpha=.8f), style=MaterialTheme.typography.labelSmall)
                }
                Text(status, style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // Preview uses the same controls and shape state as the source demo.
        Card(shape = RoundedCornerShape(26.dp), colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text("LIVE PREVIEW", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.weight(1f))
                    AssistChip(onClick = { active = !active; status = if (active) "Active" else "Idle" }, label = { Text(if (active) "Active" else "Idle") })
                }
                Box(
                    Modifier.fillMaxWidth().height(220.dp).clip(RoundedCornerShape(18.dp))

                        .pointerInput(reduceMotion) {
                            detectDragGestures(
                                onDragStart = { point ->
                                    if (!reduceMotion) {
                                        pointerDown = true
                                        rippleToken++
                                        rippleCenter = Offset(point.x - size.width * .5f, point.y - size.height * .5f)
                                        tilt = Offset(
                                            ((point.x / size.width) * 2f - 1f) * 7f,
                                            ((point.y / size.height) * 2f - 1f) * 7f
                                        )
                                    }
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    if (!reduceMotion) {
                                        rippleCenter = Offset(change.position.x - size.width * .5f, change.position.y - size.height * .5f)
                                        tilt = Offset(
                                            ((change.position.x / size.width) * 2f - 1f) * 7f,
                                            ((change.position.y / size.height) * 2f - 1f) * 7f
                                        )
                                        val now = android.os.SystemClock.uptimeMillis()
                                        if (now - lastRippleAt > 140L) { lastRippleAt = now; rippleToken++ }
                                    }
                                },
                                onDragEnd = { pointerDown = false; tilt = Offset.Zero },
                                onDragCancel = { pointerDown = false; tilt = Offset.Zero }
                            )
                        }
                        .pointerInput(reduceMotion) {
                            detectTapGestures(onPress = { point ->
                                pointerDown = true
                                if (!reduceMotion) {
                                    rippleCenter = Offset(point.x - size.width * .5f, point.y - size.height * .5f)
                                    rippleToken++
                                }
                                val released = tryAwaitRelease()
                                pointerDown = false
                                if (released) {
                                    active = !active
                                    status = if (active) "Active" else "Idle"
                                }
                            })
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Image(
                        bitmap = sceneBitmap.asImageBitmap(),
                        contentDescription = null,
                        modifier = Modifier.fillMaxSize(),
                        contentScale = ContentScale.Crop
                    )
                    Canvas(Modifier.size(shapeWidth, shapeHeight).graphicsLayer {
                        rotationX = -tilt.y
                        rotationY = tilt.x
                        cameraDistance = 18f * density
                    }) {
                        val r = when(shape) {
                            GlassShape.SQUARE -> size.minDimension * .22f
                            GlassShape.CIRCLE, GlassShape.PILL -> size.minDimension / 2f
                        }
                        var shaderDrawn = false
                        if (runtimeShader != null && shaderPaint != null) {
                            KayXGlassShaderPrototype.updateInteraction(
                                shader = runtimeShader,
                                press = if (pointerDown && !reduceMotion) 1f else 0f,
                                rippleAge = rippleProgress.value * 2.4f,
                                rippleStrength = if (!reduceMotion && rippleToken > 0) rippleStrength else 0f,
                                rippleX = rippleCenter.x,
                                rippleY = rippleCenter.y,
                                appearance = when(material) {
                                    GlassMaterial.LIGHT -> 0f
                                    GlassMaterial.DARK -> 1f
                                    GlassMaterial.CLEAR -> 2f
                                },
                                reduceTransparency = if (reduceTransparency) 1f else 0f,
                                active = if (active) 1f else 0f
                            )
                            drawIntoCanvas { drawCanvas ->
                                if (drawCanvas.nativeCanvas.isHardwareAccelerated) {
                                    drawCanvas.nativeCanvas.drawRoundRect(
                                        0f, 0f, size.width, size.height, r, r, shaderPaint
                                    )
                                    shaderDrawn = true
                                }
                            }
                        }
                        if (!shaderDrawn) {
                            val alpha = when(material) {
                                GlassMaterial.LIGHT -> .20f
                                GlassMaterial.DARK -> .13f
                                GlassMaterial.CLEAR -> if (reduceTransparency) .42f else .08f
                            }
                            drawRoundRect(
                                Brush.linearGradient(listOf(Color.White.copy(alpha=alpha*1.7f),Color.White.copy(alpha=alpha*.25f),Color(0xFFB8D7FF).copy(alpha=alpha))),
                                cornerRadius = CornerRadius(r)
                            )
                        }
                        if (!reduceTransparency) {
                            drawRoundRect(Color.White.copy(alpha=.36f), cornerRadius=CornerRadius(r), style=Stroke(1.dp.toPx()))
                            drawLine(Color.White.copy(alpha=.65f), Offset(size.width*.2f,size.height*.08f), Offset(size.width*.54f,size.height*.06f), 1.2f.dp.toPx())
                        }
                    }
                    Canvas(
                        Modifier.size(112.dp).graphicsLayer {
                            translationX = tilt.x * .35f
                            translationY = tilt.y * .35f
                        }
                    ) {
                        val unit = size.width / 48f
                        fun pt(x: Float, y: Float) = Offset(x * unit, y * unit)
                        drawCircle(
                            Brush.linearGradient(listOf(Color(0xFFFFF1C8), Color(0xFFEAA410)), pt(28f, 7f), pt(37f, 27f)),
                            10f * unit, pt(33f, 17f)
                        )
                        drawCircle(Color.White.copy(alpha=.52f), 10f*unit, pt(33f,17f), style=Stroke(.6f*unit))
                        val cloudTop = if (material == GlassMaterial.DARK) Color(0xFFF2F2F2) else Color.White
                        val cloudBottom = if (material == GlassMaterial.DARK) Color(0xFF858585) else Color(0xFFB9D7F6)
                        val cloudBrush = Brush.linearGradient(listOf(cloudTop.copy(alpha=.98f),cloudBottom.copy(alpha=.78f)), pt(8f,26f),pt(35f,40f))
                        drawRoundRect(cloudBrush, pt(7f,28f), Size(29f*unit,11f*unit), CornerRadius(5.5f*unit))
                        drawCircle(cloudBrush, 6.5f*unit, pt(15f,29f))
                        drawCircle(cloudBrush, 9f*unit, pt(23f,26f))
                        drawCircle(cloudBrush, 6f*unit, pt(30.5f,31.5f))
                        drawOval(Color.White.copy(alpha=.58f), pt(15.3f,21.5f), Size(8.4f*unit,4f*unit))
                        drawLine(Color.White.copy(alpha=.28f),pt(10f,37.8f),pt(33f,37.8f),.6f*unit)
                    }
                    if (active) Box(Modifier.align(Alignment.TopEnd).padding(10.dp).size(8.dp).clip(CircleShape).background(Color(0xFF34C759)))
                }
                Row(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick={ rippleCenter = Offset.Zero; rippleToken++; status="Manual ripple triggered." }) { Text("Ripple") }
                    OutlinedButton(onClick={ shape=GlassShape.values()[(shape.ordinal+1)%GlassShape.values().size] }) { Text("Shape: ${shape.label}") }
                    OutlinedButton(onClick={ active=!active }) { Text(if(active) "Set Idle" else "Set Active") }
                }
            }
        }

        Card(shape=RoundedCornerShape(26.dp), colors=CardDefaults.cardColors(containerColor=MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.padding(16.dp), verticalArrangement=Arrangement.spacedBy(14.dp)) {
                Text("OPTICAL CONTROLS", style=MaterialTheme.typography.labelMedium, fontWeight=FontWeight.Bold)
                GlassSlider("Index of refraction (IOR)", ior, .3f..1.9f, " ${"%.2f".format(ior)}") { ior=it; prefs.edit().putFloat("liquid_glass_ior", it).apply() }
                GlassSlider("Chromatic dispersion", dispersion, 0f..2.5f, " ${"%.2f".format(dispersion)}") { dispersion=it; prefs.edit().putFloat("liquid_glass_dispersion", it).apply() }
                GlassSlider("Ripple intensity", rippleStrength, 0f..2.2f, " ${"%.2f".format(rippleStrength)}") { rippleStrength=it; prefs.edit().putFloat("liquid_glass_ripple", it).apply() }
                Text("MATERIAL", style=MaterialTheme.typography.labelMedium, fontWeight=FontWeight.Bold)
                SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                    GlassMaterial.values().forEachIndexed { index, option ->
                        SegmentedButton(selected=material==option,onClick={material=option; prefs.edit().putString("liquid_glass_material", option.name).apply()},shape=SegmentedButtonDefaults.itemShape(index,GlassMaterial.values().size)) { Text(option.label) }
                    }
                }
                HorizontalDivider()
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Reduce motion", fontWeight=FontWeight.Medium)
                        Text("Disable tilt and animated ripples.", style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked=reduceMotion,onCheckedChange={ reduceMotion=it; prefs.edit().putBoolean("liquid_glass_reduce_motion", it).apply() })
                }
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Reduce transparency", fontWeight=FontWeight.Medium)
                        Text("Use a more opaque, accessible glass surface.", style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Switch(checked=reduceTransparency,onCheckedChange={ reduceTransparency=it; prefs.edit().putBoolean("liquid_glass_reduce_transparency", it).apply() })
                }
                OutlinedButton(
                    onClick={
                        val css = """<button class="glass-btn" aria-label="Notifications">
  <svg width="40" height="40" viewBox="0 0 48 48" fill="currentColor">
    <path d="M24 10C18.5 10 14 14.5 14 20V26.5L11 31.5C10.5 32.3 11.1 33.4 12.1 33.4H35.9C36.9 33.4 37.5 32.3 37 31.5L34 26.5V20C34 14.5 29.5 10 24 10Z"/>
    <path d="M20.2 35.5C20.9 37.2 22.3 38.3 24 38.3C25.7 38.3 27.1 37.2 27.8 35.5H20.2Z"/>
  </svg>
</button>
<style>
.glass-btn{width:150px;height:150px;border-radius:34px;border:0;color:#fff;cursor:pointer;
  background:linear-gradient(135deg,rgba(255,255,255,.28),rgba(255,255,255,.06));
  backdrop-filter:blur(14px) saturate(180%) brightness(1.08);-webkit-backdrop-filter:blur(14px) saturate(180%) brightness(1.08);
  box-shadow:inset 1.5px 1.5px 1px rgba(255,255,255,.7),inset -1px -1px 1px rgba(255,255,255,.25),
    inset 0 0 18px rgba(255,255,255,.12),0 12px 30px rgba(0,0,0,.28);
  transition:transform .36s cubic-bezier(.22,1.42,.36,1)}
.glass-btn:active{transform:scale(.915);transition-duration:.09s}
</style>"""
                        val clipboard=context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        clipboard.setPrimaryClip(ClipData.newPlainText("Liquid Glass CSS",css))
                        Toast.makeText(context,"CSS copied",Toast.LENGTH_SHORT).show()
                    },
                    modifier=Modifier.fillMaxWidth()
                ) { Icon(Icons.Default.ContentCopy,null); Spacer(Modifier.width(8.dp)); Text("Copy CSS") }
                Text("Android uses Compose + AGSL-capable rendering where available. CSS export is a compatibility snippet for web use.", style=MaterialTheme.typography.bodySmall, color=MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun GlassSlider(title: String, value: Float, range: ClosedFloatingPointRange<Float>, trailing: String, onValue: (Float) -> Unit) {
    Column(verticalArrangement=Arrangement.spacedBy(2.dp)) {
        Row(verticalAlignment=Alignment.CenterVertically) {
            Text(title, Modifier.weight(1f), style=MaterialTheme.typography.bodyMedium)
            Text(trailing, style=MaterialTheme.typography.labelMedium, color=MaterialTheme.colorScheme.primary)
        }
        Slider(value=value, onValueChange=onValue, valueRange=range)
    }
}
