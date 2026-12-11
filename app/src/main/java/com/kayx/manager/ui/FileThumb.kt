package com.kayx.manager.ui

import android.content.Context
import android.app.ActivityManager
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.pdf.PdfRenderer
import android.media.MediaMetadataRetriever
import android.os.ParcelFileDescriptor
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.kayx.manager.data.settings.SettingsStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.File

/** Real preview for images, videos, APKs, PDFs and audio covers; a colored type badge for everything else. */
object Thumbs {
    private const val PX = 160
    private const val MAX_CACHE_BYTES = 32 * 1024 * 1024
    @Volatile private var bitmapCache: LruCache<String, Bitmap>? = null
    private val gate = Semaphore(2)

    private fun cache(ctx: Context): LruCache<String, Bitmap> {
        bitmapCache?.let { return it }
        return synchronized(this) {
            bitmapCache ?: run {
                val manager = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
                val budget = (manager.memoryClass.toLong() * 1024L * 1024L / 8L)
                    .coerceIn(8L * 1024L * 1024L, MAX_CACHE_BYTES.toLong()).toInt()
                object : LruCache<String, Bitmap>(budget) {
                    override fun sizeOf(key: String, value: Bitmap) = value.byteCount
                }.also { bitmapCache = it }
            }
        }
    }

    fun trimMemory(level: Int) {
        val current = bitmapCache ?: return
        when {
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> current.evictAll()
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> current.trimToSize(current.maxSize() / 2)
            level >= android.content.ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> current.trimToSize(current.maxSize() / 2)
        }
    }

    internal fun sampledSize(width: Int, height: Int, target: Int = PX): Int {
        if (width <= 0 || height <= 0 || target <= 0) return 1
        val longest = maxOf(width, height)
        var sample = 1
        while (longest / (sample * 2) >= target) sample *= 2
        return sample
    }
    private val IMG = setOf("jpg", "jpeg", "png", "gif", "webp", "bmp", "heic", "heif")
    private val VID = setOf("mp4", "mkv", "avi", "mov", "webm", "3gp", "flv", "m4v", "ts")
    private val AUD = setOf("mp3", "m4a", "flac", "ogg", "opus", "aac", "wav")

    fun hasPreview(ext: String) = ext in IMG || ext in VID || ext == "apk" || ext == "pdf" || ext in AUD || ext in setOf("apks", "apkm", "xapk")

    suspend fun load(ctx: Context, path: String, ext: String): Bitmap? {
        val file = File(path)
        val key = "${file.absolutePath}|${file.length()}|${file.lastModified()}|${ext.lowercase()}"
        cache(ctx).get(key)?.let { return it }
        val bmp = withContext(Dispatchers.IO) {
            gate.withPermit { runCatching { make(ctx, path, ext) }.getOrNull() }
        }
        if (bmp != null) cache(ctx).put(key, bmp)
        return bmp
    }

    /** Downscale decoded previews before they enter the shared cache; never upscale. */
    private fun fitPreview(source: Bitmap): Bitmap {
        val longest = maxOf(source.width, source.height).coerceAtLeast(1)
        if (longest <= PX) return source
        val scale = PX.toFloat() / longest
        val width = (source.width * scale).toInt().coerceAtLeast(1)
        val height = (source.height * scale).toInt().coerceAtLeast(1)
        return Bitmap.createScaledBitmap(source, width, height, true).also {
            if (it !== source && !source.isRecycled) source.recycle()
        }
    }

    private fun make(ctx: Context, path: String, ext: String): Bitmap? = when {
        ext in IMG -> {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(path, bounds)
            BitmapFactory.decodeFile(path, BitmapFactory.Options().apply {
                inSampleSize = sampledSize(bounds.outWidth, bounds.outHeight)
                inPreferredConfig = Bitmap.Config.RGB_565
            })?.let(::fitPreview)
        }
        ext in VID -> MediaMetadataRetriever().run {
            try {
                setDataSource(path)
                val frame = if (android.os.Build.VERSION.SDK_INT >= 27) {
                    getScaledFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC, PX, PX)
                } else {
                    getFrameAtTime(1_000_000, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
                }
                frame?.let(::fitPreview)
            } finally { release() }
        }
        ext in AUD -> MediaMetadataRetriever().run {
            try {
                setDataSource(path)
                embeddedPicture?.let { bytes ->
                    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size, bounds)
                    if (bytes.size > 8 * 1024 * 1024) null else BitmapFactory.decodeByteArray(bytes, 0, bytes.size, BitmapFactory.Options().apply {
                        inSampleSize = sampledSize(bounds.outWidth, bounds.outHeight)
                        inPreferredConfig = Bitmap.Config.RGB_565
                    })?.let(::fitPreview)
                }
            } finally { release() }
        }
        ext == "apk" -> {
            val pm = ctx.packageManager
            val info = pm.getPackageArchiveInfo(path, 0)
            info?.applicationInfo?.let { ai ->
                ai.sourceDir = path; ai.publicSourceDir = path
                val d = ai.loadIcon(pm)
                val b = Bitmap.createBitmap(PX, PX, Bitmap.Config.ARGB_8888)
                d.setBounds(0, 0, PX, PX); d.draw(Canvas(b)); b
            }
        }
        ext == "pdf" -> ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY).use { fd ->
            PdfRenderer(fd).use { r ->
                r.openPage(0).use { p ->
                    val scale = minOf(1f, PX.toFloat() / maxOf(p.width, p.height).coerceAtLeast(1))
                    val w = (p.width * scale).toInt().coerceAtLeast(1)
                    val h = (p.height * scale).toInt().coerceAtLeast(1)
                    val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); b.eraseColor(android.graphics.Color.WHITE)
                    p.render(b, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY); b
                }
            }
        }
        else -> null
    }

    fun badge(ext: String): Pair<Color, String> = when (ext) {
        "doc", "docx", "odt", "rtf" -> Color(0xFF2B6CD9) to "W"
        "xls", "xlsx", "ods", "csv" -> Color(0xFF1E9E5A) to "X"
        "ppt", "pptx", "odp" -> Color(0xFFE0612A) to "P"
        "pdf" -> Color(0xFFD64545) to "PDF"
        "txt", "log" -> Color(0xFF6B7488) to "TXT"
        "md" -> Color(0xFF5B6FD8) to "MD"
        "zip", "rar", "7z", "tar", "gz", "xz", "bz2", "jar" -> Color(0xFFE0A030) to "ZIP"
        "apk" -> Color(0xFF2ECC71) to "APK"
        "apks", "apkm", "xapk" -> Color(0xFF2ECC71) to "APKS"
        "mp3", "m4a", "wav", "flac", "ogg", "aac", "opus", "amr" -> Color(0xFF5A5F6B) to "♪"
        "mp4", "mkv", "avi", "mov", "webm", "3gp" -> Color(0xFFEF5B6B) to "▶"
        "jpg", "jpeg", "png", "gif", "webp", "bmp", "heic" -> Color(0xFF4A90F5) to "IMG"
        "json", "xml", "html", "js", "kt", "java", "py", "smali", "css", "sh", "yml", "yaml" -> Color(0xFF8A5CD6) to "</>"
        "ttf", "otf" -> Color(0xFFB0507A) to "Aa"
        "epub" -> Color(0xFF2E9FA8) to "EPUB"
        "vcf" -> Color(0xFF3D7BF0) to "VCF"
        else -> Color(0xFF7A8294) to (ext.take(4).uppercase().ifEmpty { "FILE" })
    }
}

@Composable
fun FileThumb(path: String, size: Dp = 44.dp, modifier: Modifier = Modifier, square: Boolean = false) {
    val ctx = LocalContext.current
    val file = remember(path) { File(path) }
    val modified = file.lastModified()
    val length = file.length()
    val ext = path.substringAfterLast('.', "").lowercase()
    val bmp by produceState<Bitmap?>(null, path, modified, length) {
        value = if (Thumbs.hasPreview(ext)) Thumbs.load(ctx, path, ext) else null
    }
    val shape = RoundedCornerShape(if (square) 0.dp else 13.dp)
    val sz = if (size == Dp.Unspecified) modifier else modifier.size(size)
    val b = bmp
    if (b != null) {
        // Layered translucent rim and top specular sheen echo iOS Liquid Glass
        // while leaving the actual media/document thumbnail crisp and readable.
        Box(sz.clip(shape).background(Color.White.copy(alpha = .06f))) {
            Image(b.asImageBitmap(), null, Modifier.fillMaxSize().clip(shape), contentScale = ContentScale.Crop)
            Box(
                Modifier.fillMaxSize()
                    .background(Brush.verticalGradient(listOf(Color.White.copy(alpha = .20f), Color.Transparent, Color.Black.copy(alpha = .05f))))
                    .border(1.dp, Brush.linearGradient(listOf(Color.White.copy(alpha = .78f), Color.White.copy(alpha = .12f), Color.White.copy(alpha = .42f))), shape)
            )
        }
    } else {
        val (c, label) = Thumbs.badge(ext)
        if (!square) {
            Tile3D(sz, c, corner = 13.dp) {
                Text(label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = if (label.length > 2) 11.sp else 17.sp, maxLines = 1)
            }
        } else Box(
            sz.clip(shape)
                .background(Brush.linearGradient(listOf(c.copy(alpha = .34f), c.copy(alpha = .13f), Color.White.copy(alpha = .10f))))
                .border(1.dp, Color.White.copy(alpha = .32f), shape),
            Alignment.Center
        ) {
            Text(label, color = c, fontWeight = FontWeight.Bold, fontSize = if (label.length > 2) 11.sp else 17.sp, maxLines = 1)
        }
    }
}
