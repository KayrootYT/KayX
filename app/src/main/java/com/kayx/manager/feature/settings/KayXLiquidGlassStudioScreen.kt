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

private enum class GlassScene(val label: String) { BOTANICAL("Botanical"), MESH("Mesh"), AMOLED("AMOLED"), LIGHT("Light"), CUSTOM("Custom") }
private enum class GlassMaterial(val label: String) { LIGHT("Light"), DARK("Dark"), CLEAR("Clear") }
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
    var rippleToken by remember { mutableIntStateOf(0) }
    var lastRippleAt by remember { mutableLongStateOf(0L) }
    var tilt by remember { mutableStateOf(Offset.Zero) }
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
            val decoded = runCatching {
                context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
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
                    Canvas(Modifier.fillMaxSize()) {
                        val w = size.width; val h = size.height
                        when (scene) {
                            GlassScene.BOTANICAL -> {
                                drawRect(Brush.linearGradient(listOf(Color(0xFF0D4794), Color(0xFF1967C2), Color(0xFF0C3973)), Offset.Zero, Offset(w,h)))
                                val leaves = listOf(Offset(.18f,.25f),Offset(.77f,.20f),Offset(.29f,.68f),Offset(.78f,.70f),Offset(.48f,.48f))
                                leaves.forEachIndexed { index, p ->
                                    val center = Offset(w*p.x + pan.x*.35f, h*p.y + pan.y*.35f)
                                    drawOval(Brush.linearGradient(listOf(Color(0xFFFCA5A5),Color(0xFFB91C1C),Color(0xFF450A0A))), Offset(center.x-58,center.y-20), Size(116f,40f))
                                    drawLine(Color.White.copy(alpha=.25f), Offset(center.x-48,center.y), Offset(center.x+48,center.y), 1.2f)
                                }
                                drawLine(Brush.linearGradient(listOf(Color(0xFFA8A29E),Color(0xFF292524))), Offset(w*.42f,h*.04f), Offset(w*.72f,h*.95f), 20f)
                            }
                            GlassScene.MESH -> {
                                drawRect(Color(0xFF121624))
                                listOf(Offset(.2f,.28f) to Color(0xFF38BDF8),Offset(.78f,.3f) to Color(0xFFF43F5E),Offset(.45f,.78f) to Color(0xFFA855F7),Offset(.85f,.75f) to Color(0xFFF59E0B)).forEach { (p,c) ->
                                    drawCircle(Brush.radialGradient(listOf(c.copy(alpha=.9f),Color.Transparent), Offset(w*p.x+pan.x,h*p.y+pan.y), 135f), 135f, Offset(w*p.x+pan.x,h*p.y+pan.y))
                                }
                                for (x in 0..(w/28).toInt()) drawLine(Color.White.copy(alpha=.10f), Offset(x*28f,0f),Offset(x*28f,h),.7f)
                                for (y in 0..(h/28).toInt()) drawLine(Color.White.copy(alpha=.10f), Offset(0f,y*28f),Offset(w,y*28f),.7f)
                            }
                            GlassScene.AMOLED -> {
                                drawRect(Color.Black)
                                drawCircle(Brush.sweepGradient(listOf(Color(0xFF0284C7),Color(0xFF38BDF8),Color(0xFF818CF8),Color(0xFF0284C7))), 62f, Offset(w*.42f+pan.x,h*.45f+pan.y), style=Stroke(14f))
                                drawCircle(Brush.sweepGradient(listOf(Color(0xFFF43F5E),Color(0xFFFB7185),Color(0xFFFBBF24),Color(0xFFF43F5E))), 66f, Offset(w*.62f+pan.x,h*.62f+pan.y), style=Stroke(12f))
                            }
                            GlassScene.LIGHT -> {
                                drawRect(Color(0xFFF1F5F9))
                                drawLine(Color(0x990EA5E9), Offset(w*.05f,h*.8f), Offset(w*.95f,h*.18f), 20f)
                                drawLine(Color(0x99F43F5E), Offset(w*.05f,h*.18f), Offset(w*.95f,h*.82f), 17f)
                            }
                            GlassScene.CUSTOM -> {
                                val bitmap = customBitmap
                                if (bitmap != null && !bitmap.isRecycled) {
                                    val scale = max(w/bitmap.width, h/bitmap.height)
                                    val bw = bitmap.width*scale; val bh = bitmap.height*scale
                                    drawImage(bitmap.asImageBitmap(), dstOffset=IntOffset(((w-bw)/2+pan.x).toInt(),((h-bh)/2+pan.y).toInt()), dstSize=IntSize(bw.toInt(),bh.toInt()))
                                } else drawRect(Color.DarkGray)
                            }
                        }
                    }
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
                        .background(
                            when (scene) {
                                GlassScene.AMOLED -> Color.Black
                                GlassScene.LIGHT -> Color(0xFFF1F5F9)
                                else -> Color(0xFF123D70)
                            }
                        )
                        .pointerInput(reduceMotion) {
                            detectDragGestures(
                                onDragStart = { point ->
                                    if (!reduceMotion) {
                                        rippleToken++
                                        tilt = Offset(
                                            ((point.x / size.width) * 2f - 1f) * 7f,
                                            ((point.y / size.height) * 2f - 1f) * 7f
                                        )
                                    }
                                },
                                onDrag = { change, _ ->
                                    change.consume()
                                    if (!reduceMotion) {
                                        tilt = Offset(
                                            ((change.position.x / size.width) * 2f - 1f) * 7f,
                                            ((change.position.y / size.height) * 2f - 1f) * 7f
                                        )
                                        val now = android.os.SystemClock.uptimeMillis()
                                        if (now - lastRippleAt > 140L) { lastRippleAt = now; rippleToken++ }
                                    }
                                },
                                onDragEnd = { tilt = Offset.Zero },
                                onDragCancel = { tilt = Offset.Zero }
                            )
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val w=size.width; val h=size.height
                        drawRect(Brush.linearGradient(
                            when(scene) {
                                GlassScene.AMOLED -> listOf(Color.Black,Color(0xFF061426),Color.Black)
                                GlassScene.LIGHT -> listOf(Color(0xFFE2E8F0),Color(0xFFBAE6FD),Color(0xFFF8FAFC))
                                GlassScene.MESH -> listOf(Color(0xFF172554),Color(0xFF581C87),Color(0xFF111827))
                                else -> listOf(Color(0xFF0C4A6E),Color(0xFF1D4ED8),Color(0xFF172554))
                            }, Offset.Zero, Offset(w,h)
                        ))
                        if (scene == GlassScene.CUSTOM && customBitmap != null && !customBitmap!!.isRecycled) {
                            val bmp = customBitmap!!
                            val scale = max(w/bmp.width, h/bmp.height)
                            val bw = bmp.width*scale; val bh = bmp.height*scale
                            drawImage(bmp.asImageBitmap(), dstOffset=IntOffset(((w-bw)/2+pan.x*.35f).toInt(),((h-bh)/2+pan.y*.35f).toInt()), dstSize=IntSize(bw.toInt(),bh.toInt()))
                        }
                    }
                    Canvas(Modifier.size(shapeWidth, shapeHeight).graphicsLayer {
                        rotationX = -tilt.y
                        rotationY = tilt.x
                        cameraDistance = 18f * density
                    }) {
                        val alpha = when(material) { GlassMaterial.LIGHT -> .20f; GlassMaterial.DARK -> .13f; GlassMaterial.CLEAR -> if (reduceTransparency) .42f else .08f }
                        val r = when(shape) { GlassShape.SQUARE -> 34.dp.toPx(); GlassShape.CIRCLE -> size.minDimension/2; GlassShape.PILL -> size.minDimension/2 }
                        drawRoundRect(Brush.linearGradient(listOf(Color.White.copy(alpha=alpha*1.7f),Color.White.copy(alpha=alpha*.25f),Color(0xFFB8D7FF).copy(alpha=alpha))), cornerRadius=CornerRadius(r))
                        if (!reduceTransparency) {
                            val dispersionGlow = (dispersion/2.5f)*.16f
                            drawRoundRect(Brush.linearGradient(listOf(Color(0xFF7DD3FC).copy(alpha=dispersionGlow),Color.Transparent,Color(0xFFFDA4AF).copy(alpha=dispersionGlow))), cornerRadius=CornerRadius(r))
                            val refractionLine = 1.2f + (ior-.3f)/1.6f*3.5f
                            drawRoundRect(Color.White.copy(alpha=.18f+refractionLine*.025f), cornerRadius=CornerRadius(r), style=Stroke(refractionLine))
                        }
                        drawLine(Color.White.copy(alpha=.6f), Offset(size.width*.2f,size.height*.08f), Offset(size.width*.54f,size.height*.06f), 1.4f)
                        if (rippleToken>0 && !reduceMotion) {
                            val phase = rippleProgress.value
                            drawCircle(
                                Color.White.copy(alpha=.38f*(1f-phase)*(rippleStrength/2.2f)),
                                size.minDimension*(.12f+phase*.68f),
                                center=Offset(size.width/2,size.height/2),
                                style=Stroke(2.2f)
                            )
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
                    OutlinedButton(onClick={ rippleToken++; status="Manual ripple triggered." }) { Text("Ripple") }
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
                        val css = """.glass-btn{width:150px;height:150px;border-radius:34px;background:rgba(255,255,255,.16);backdrop-filter:blur(14px) saturate(180%);-webkit-backdrop-filter:blur(14px) saturate(180%);border:1px solid rgba(255,255,255,.32);box-shadow:inset 0 1px 1px rgba(255,255,255,.65),0 12px 30px rgba(0,0,0,.22);transition:transform .36s cubic-bezier(.22,1.42,.36,1)} .glass-btn:active{transform:scale(.96)}"""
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
