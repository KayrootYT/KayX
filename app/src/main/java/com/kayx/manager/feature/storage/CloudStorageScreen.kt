package com.kayx.manager.feature.storage

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.Description
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.kayx.manager.ui.glass.GlassCard
import com.kayx.manager.ui.ios.KayXToolTopBar
import com.kayx.manager.ui.glass.glassBackground
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.CancellationException
import okhttp3.Call
import java.io.IOException
import java.util.concurrent.atomic.AtomicReference
import java.util.concurrent.atomic.AtomicLong
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.json.JSONObject
import java.io.File
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

data class CloudItem(val name: String, val id: String, val isDir: Boolean, val size: Long, val mimeType: String = "")

private enum class CloudCategory(val label: String) {
    ALL("All"), FOLDERS("Folders"), IMAGES("Images"), DOCUMENTS("Docs")
}

private fun CloudItem.matches(category: CloudCategory, search: String): Boolean {
    if (search.isNotBlank() && !name.contains(search, ignoreCase = true)) return false
    val image = mimeType.startsWith("image/") || name.substringAfterLast('.', "").lowercase() in
        setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "bmp")
    val document = mimeType.startsWith("text/") || mimeType.contains("document") ||
        mimeType.contains("spreadsheet") || mimeType.contains("presentation") ||
        name.substringAfterLast('.', "").lowercase() in setOf("pdf", "txt", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv")
    return when (category) {
        CloudCategory.ALL -> true
        CloudCategory.FOLDERS -> isDir
        CloudCategory.IMAGES -> !isDir && image
        CloudCategory.DOCUMENTS -> !isDir && document
    }
}

private val cloudHttp = OkHttpClient()

private class CloudAuthorizationExpiredException : IOException(
    "Google Drive authorization expired or was revoked. Reconnect manually to continue."
)

internal const val MAX_DRIVE_LIST_ITEMS = 50_000
internal const val INITIAL_DRIVE_LIST_ITEMS = 5_000
private const val DRIVE_LIST_PAGE_SIZE = 500

internal fun cloudPageTakeCount(currentCount: Int, receivedCount: Int, maxItems: Int = MAX_DRIVE_LIST_ITEMS): Int {
    require(currentCount >= 0 && receivedCount >= 0 && maxItems >= 0)
    return minOf(receivedCount, (maxItems - currentCount).coerceAtLeast(0))
}

private fun cloudHttpError(code: Int, body: String): IOException =
    if (code == 401) CloudAuthorizationExpiredException()
    else IOException("Google Drive error $code: ${body.take(240)}")

private fun Request.readCloudText(): String = cloudHttp.newCall(this).execute().use {
    val body = it.body?.string().orEmpty()
    if (!it.isSuccessful) throw cloudHttpError(it.code, body)
    body
}
private fun gb(bytes: Long) = "%.2f GB".format(bytes / 1073741824.0)
private fun formatCloudTransferBytes(bytes: Long): String = when {
    bytes < 1024L -> "$bytes B"
    bytes < 1024L * 1024L -> "%.1f KB".format(bytes / 1024.0)
    bytes < 1024L * 1024L * 1024L -> "%.1f MB".format(bytes / (1024.0 * 1024.0))
    else -> "%.2f GB".format(bytes / (1024.0 * 1024.0 * 1024.0))
}

/** OAuth values are encrypted at rest with a non-exportable Android Keystore key. */
private class CloudVault(context: Context) {
    private val prefs = context.getSharedPreferences("kayx_cloud", Context.MODE_PRIVATE)
    private fun key(): SecretKey {
        val store = java.security.KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey("kayx_cloud_key", null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").run {
            init(KeyGenParameterSpec.Builder("kayx_cloud_key",
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE).build())
            generateKey()
        }
    }
    fun put(name: String, value: String) {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding").apply { init(Cipher.ENCRYPT_MODE, key()) }
        prefs.edit().putString(name, Base64.encodeToString(cipher.iv + cipher.doFinal(value.toByteArray()), Base64.NO_WRAP)).apply()
    }
    fun get(name: String): String? = runCatching {
        val packed = Base64.decode(prefs.getString(name, null) ?: return null, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, packed, 0, 12))
        String(cipher.doFinal(packed, 12, packed.size - 12))
    }.getOrNull()
    fun remove(name: String) { prefs.edit().remove(name).apply() }
}

private fun driveAuth() = AuthorizationRequest.builder()
    .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive"))).build()

private class GoogleDrive(private val context: Context, private val accessToken: String) {
    private val api = "https://www.googleapis.com/drive/v3/"
    @Volatile var listingTruncated: Boolean = false
        private set
    @Volatile var hasMoreItems: Boolean = false
        private set
    @Volatile var listingLimitReached: Boolean = false
        private set
    @Volatile private var nextListPageToken: String? = null
    private fun request(url: String) = Request.Builder().url(url)
        .header("Authorization", "Bearer $accessToken").build()

    fun accountEmail(): String = JSONObject(request(api + "about?fields=user(emailAddress)").readCloudText())
        .optJSONObject("user")?.optString("emailAddress").orEmpty()

    private fun pageUrl(directory: String, pageToken: String?): String =
        (api + "files").toHttpUrl().newBuilder()
            .addQueryParameter("q", if (directory == "root") "trashed=false" else "'$directory' in parents and trashed=false")
            .addQueryParameter("fields", "nextPageToken,files(id,name,mimeType,size)")
            .addQueryParameter("pageSize", DRIVE_LIST_PAGE_SIZE.toString())
            .apply { pageToken?.let { addQueryParameter("pageToken", it) } }.build().toString()

    private fun appendPage(output: MutableList<CloudItem>, json: JSONObject, maxItems: Int): String? {
        val files = json.getJSONArray("files")
        val take = cloudPageTakeCount(output.size, files.length(), maxItems)
        for (i in 0 until take) files.getJSONObject(i).let {
            output += CloudItem(it.optString("name"), it.optString("id"),
                it.optString("mimeType") == "application/vnd.google-apps.folder",
                it.optLong("size", -1), it.optString("mimeType"))
        }
        return json.optString("nextPageToken").takeIf { it.isNotBlank() }
    }

    fun list(directory: String): List<CloudItem> {
        val output = ArrayList<CloudItem>(INITIAL_DRIVE_LIST_ITEMS)
        var page: String? = null
        nextListPageToken = null
        hasMoreItems = false
        listingTruncated = false
        listingLimitReached = false
        do {
            val json = JSONObject(request(pageUrl(directory, page)).readCloudText())
            page = appendPage(output, json, INITIAL_DRIVE_LIST_ITEMS)
            if (output.size >= INITIAL_DRIVE_LIST_ITEMS) break
        } while (page != null)
        nextListPageToken = page
        hasMoreItems = page != null
        listingTruncated = hasMoreItems
        return output.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
    }

    fun loadNextPage(directory: String, current: List<CloudItem>): List<CloudItem> {
        val token = nextListPageToken ?: return current
        if (current.size >= MAX_DRIVE_LIST_ITEMS) {
            listingLimitReached = true
            hasMoreItems = false
            listingTruncated = false
            nextListPageToken = null
            return current
        }
        val output = ArrayList<CloudItem>(current.size + DRIVE_LIST_PAGE_SIZE).apply { addAll(current) }
        val json = JSONObject(request(pageUrl(directory, token)).readCloudText())
        val next = appendPage(output, json, MAX_DRIVE_LIST_ITEMS)
        val reachedLimit = output.size >= MAX_DRIVE_LIST_ITEMS && next != null
        listingLimitReached = reachedLimit
        nextListPageToken = if (reachedLimit) null else next
        hasMoreItems = nextListPageToken != null
        listingTruncated = hasMoreItems
        return output.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
    }

    fun quota(): Pair<Long, Long?> {
        val quota = JSONObject(request(api + "about?fields=storageQuota").readCloudText()).getJSONObject("storageQuota")
        return quota.optLong("usage") to quota.optString("limit").toLongOrNull()
    }

    fun createFolder(name: String, parent: String) {
        val metadata = JSONObject().put("name", name)
            .put("mimeType", "application/vnd.google-apps.folder")
            .put("parents", org.json.JSONArray().put(parent))
        val body = metadata.toString().toRequestBody("application/json; charset=utf-8".toMediaType())
        val req = Request.Builder().url(api + "files").post(body).header("Authorization", "Bearer $accessToken").build()
        req.readCloudText()
    }

    fun upload(
        uri: Uri,
        displayName: String,
        parent: String,
        onCall: (Call?) -> Unit,
        onProgress: (Long, Long) -> Unit
    ) {
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        val length = runCatching {
            context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        }.getOrDefault(-1L)
        val streamBody = object : okhttp3.RequestBody() {
            override fun contentType() = mime.toMediaType()
            override fun contentLength() = length
            override fun writeTo(sink: okio.BufferedSink) {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    val buffer = ByteArray(128 * 1024)
                    var transferred = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        sink.write(buffer, 0, count)
                        transferred += count
                        onProgress(transferred, length)
                    }
                    if (length >= 0L) check(transferred == length) {
                        "Selected file changed or ended before the upload completed"
                    }
                } ?: error("Selected file could not be read")
            }
        }
        val metadata = JSONObject().put("name", displayName).put("parents", org.json.JSONArray().put(parent))
        val multipart = MultipartBody.Builder().setType("multipart/related".toMediaType())
            .addPart(metadata.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .addPart(streamBody).build()
        val req = Request.Builder().url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart")
            .post(multipart).header("Authorization", "Bearer $accessToken").build()
        val call = cloudHttp.newCall(req)
        onCall(call)
        try {
            call.execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) throw cloudHttpError(response.code, body)
            }
        } finally {
            onCall(null)
        }
    }

    fun downloadRequest(item: CloudItem): Request {
        check(item.size >= 0) { "Google Docs, Sheets and Slides need export support." }
        return request("${api}files/${Uri.encode(item.id)}?alt=media")
    }
}

private fun saveDownload(
    context: Context,
    name: String,
    request: Request,
    onCall: (Call?) -> Unit,
    onProgress: (Long, Long) -> Unit
): Uri {
    val safeName = File(name).name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(180).ifBlank { "download" }
    val values = android.content.ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, safeName)
        put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/KayX")
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ?: error("Android could not create Downloads/KayX")
    val call = cloudHttp.newCall(request)
    onCall(call)
    try {
        call.execute().use { response ->
            if (!response.isSuccessful) {
                val message = response.body?.string().orEmpty()
                throw cloudHttpError(response.code, message)
            }
            val body = response.body ?: error("Google Drive returned an empty file")
            val total = body.contentLength()
            context.contentResolver.openOutputStream(uri, "w")!!.use { output ->
                body.byteStream().use { input ->
                    val buffer = ByteArray(128 * 1024)
                    var transferred = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        output.write(buffer, 0, count)
                        transferred += count
                        onProgress(transferred, total)
                    }
                    if (total >= 0L) check(transferred == total) {
                        "Google Drive download ended before the expected file size"
                    }
                }
            }
        }
        check(!call.isCanceled()) { "Google Drive download was cancelled before it could be published" }
        context.contentResolver.update(uri, android.content.ContentValues().apply {
            put(MediaStore.Downloads.IS_PENDING, 0)
        }, null, null)
        return uri
    } catch (e: Exception) {
        context.contentResolver.delete(uri, null, null)
        throw e
    } finally {
        onCall(null)
    }
}

@Composable
fun CloudStorageScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val vault = remember { CloudVault(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var drive by remember { mutableStateOf<GoogleDrive?>(null) }
    var account by remember { mutableStateOf(vault.get("google_account").orEmpty()) }
    var items by remember { mutableStateOf(emptyList<CloudItem>()) }
    var folderStack by remember { mutableStateOf(listOf("root")) }
    var folderNames by remember { mutableStateOf(listOf("Google Drive")) }
    var used by remember { mutableStateOf<Long?>(null) }
    var total by remember { mutableStateOf<Long?>(null) }
    var search by remember { mutableStateOf("") }
    var category by remember { mutableStateOf(CloudCategory.ALL) }
    var status by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var transferActive by remember { mutableStateOf(false) }
    var transferLabel by remember { mutableStateOf("") }
    var transferBytes by remember { mutableStateOf(0L) }
    var transferTotal by remember { mutableStateOf(-1L) }
    var cancelRequested by remember { mutableStateOf(false) }
    var activeCallAvailable by remember { mutableStateOf(false) }
    val activeCloudCall = remember { AtomicReference<Call?>(null) }
    val lastProgressUpdateAt = remember { AtomicLong(0L) }
    DisposableEffect(activeCloudCall) {
        onDispose { activeCloudCall.getAndSet(null)?.cancel() }
    }
    var folderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }

    fun runTask(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                block()
            } catch (cancelled: CancellationException) {
                activeCloudCall.getAndSet(null)?.cancel()
                throw cancelled
            } catch (expired: CloudAuthorizationExpiredException) {
                drive = null
                items = emptyList()
                status = "Google Drive authorization expired. Reconnect manually to continue."
            } catch (e: Exception) {
                status = if (cancelRequested) "Cloud transfer cancelled. Incomplete temporary data was discarded."
                    else e.message ?: "Google Drive operation failed"
            } finally {
                activeCloudCall.getAndSet(null)?.cancel()
                activeCallAvailable = false
                transferActive = false
                cancelRequested = false
                busy = false
            }
        }
    }

    fun reportTransferProgress(done: Long, totalBytes: Long) {
        val now = SystemClock.elapsedRealtime()
        val previous = lastProgressUpdateAt.get()
        if (now - previous < 120L && !(totalBytes > 0L && done >= totalBytes)) return
        if (!lastProgressUpdateAt.compareAndSet(previous, now)) return
        scope.launch {
            transferBytes = done
            transferTotal = totalBytes
        }
    }

    fun startCloudTransfer(label: String) {
        transferActive = true
        transferLabel = label
        transferBytes = 0L
        transferTotal = -1L
        lastProgressUpdateAt.set(0L)
        cancelRequested = false
    }
    fun load(provider: GoogleDrive, folder: String, resetStack: Boolean = false) = runTask {
        val data = withContext(Dispatchers.IO) { provider.list(folder) to provider.quota() }
        drive = provider
        items = data.first
        used = data.second.first
        total = data.second.second
        if (resetStack) {
            folderStack = listOf("root")
            folderNames = listOf("Google Drive")
        }
        status = if (provider.listingTruncated) "Showing first $INITIAL_DRIVE_LIST_ITEMS items. Use Load more to continue."
            else "Synced just now"
    }
    fun finishAuthorization(token: String) {
        if (token.isBlank()) { status = "Google did not return an access token."; return }
        val provider = GoogleDrive(context.applicationContext, token)
        runTask {
            val data = withContext(Dispatchers.IO) { Triple(provider.list("root"), provider.quota(), provider.accountEmail()) }
            vault.put("google_account", data.third)
            account = data.third
            vault.put("google_access_token", token)
            vault.put("google_token_saved_at", System.currentTimeMillis().toString())
            drive = provider
            items = data.first
            used = data.second.first
            total = data.second.second
            folderStack = listOf("root")
            folderNames = listOf("Google Drive")
            status = if (provider.listingTruncated) "Showing first $INITIAL_DRIVE_LIST_ITEMS items. Use Load more to continue."
                else "Synced just now"
        }
    }

    val authLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        val authorization = runCatching {
            Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(result.data)
        }
        val token = authorization.getOrNull()?.accessToken
        if (!token.isNullOrBlank()) finishAuthorization(token)
        else {
            val error = authorization.exceptionOrNull()
            status = error?.message ?: if (result.resultCode == Activity.RESULT_CANCELED)
                "Google authorization was cancelled. Your saved connection is unchanged."
            else "Google authorization returned no access token."
        }
    }

    fun authorize() {
        Identity.getAuthorizationClient(context).authorize(driveAuth())
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    val pending = result.pendingIntent
                    if (pending != null) authLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                    else status = "Google requires consent but did not provide a consent screen."
                } else result.accessToken?.let(::finishAuthorization)
                    ?: run { status = "Google did not return an access token." }
            }
            .addOnFailureListener { e -> status = "Google sign-in failed: ${e.message ?: "Unknown error"}" }
    }

    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runTask {
            val provider = drive ?: error("Connect Google Drive first")
            val name = context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val index = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && c.moveToFirst()) c.getString(index) else null
            } ?: "Upload"
            startCloudTransfer("Uploading $name")
            withContext(Dispatchers.IO) {
                provider.upload(
                    uri, name, folderStack.last(),
                    onCall = { call ->
                        activeCloudCall.set(call)
                        scope.launch { activeCallAvailable = call != null }
                    },
                    onProgress = ::reportTransferProgress
                )
            }
            val refreshed = withContext(Dispatchers.IO) { provider.list(folderStack.last()) to provider.quota() }
            items = refreshed.first; used = refreshed.second.first; total = refreshed.second.second
            status = if (provider.listingTruncated) "Uploaded $name. Use Load more to see the rest of the folder."
                else "Uploaded $name"
        }
    }

    fun backFolder() {
        when {
            search.isNotBlank() -> search = ""
            category != CloudCategory.ALL -> category = CloudCategory.ALL
            folderStack.size > 1 -> {
                folderStack = folderStack.dropLast(1)
                folderNames = folderNames.dropLast(1)
                val provider = drive ?: return
                runTask {
                    val data = withContext(Dispatchers.IO) { provider.list(folderStack.last()) to provider.quota() }
                    items = data.first; used = data.second.first; total = data.second.second
                    status = if (provider.listingTruncated) "Showing first $INITIAL_DRIVE_LIST_ITEMS items. Use Load more to continue."
                        else "Synced just now"
                }
            }
            else -> onBack()
        }
    }
    BackHandler { backFolder() }

    val visible = items.filter { it.matches(category, search) }
    val palette = com.kayx.manager.ui.theme.LocalPalette.current
    Column(
        Modifier.fillMaxSize()
            .glassBackground()
            .statusBarsPadding().navigationBarsPadding()
            .padding(horizontal = 18.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(13.dp)
    ) {
        KayXToolTopBar(
            title = if (drive == null) "Cloud storage" else folderNames.lastOrNull() ?: "Google Drive",
            onBack = { backFolder() },
            actions = {
                if (drive != null) {
                    OutlinedButton(
                        onClick = { load(drive!!, folderStack.last()) },
                        enabled = !busy,
                        shape = RoundedCornerShape(16.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(5.dp))
                        Text("Sync", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        )
        Text(
            if (drive != null) "Google Drive • ${status.ifBlank { "Connected" }}" else "Google Drive • Not connected",
            modifier = Modifier.padding(start = 8.dp, top = 1.dp),
            style = MaterialTheme.typography.labelSmall,
            color = com.kayx.manager.ui.theme.TextMuted,
            maxLines = 1
        )

        if (drive == null) {
            Spacer(Modifier.height(4.dp))
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(28.dp)) {
                Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(14.dp),
                    horizontalAlignment = Alignment.CenterHorizontally) {
                    com.kayx.manager.ui.Icon3D(Icons.Default.Cloud, com.kayx.manager.ui.theme.Accent, size = 76.dp,
                        contentDescription = "Google Drive")
                    Text("Google Drive", style = MaterialTheme.typography.headlineSmall,
                        color = com.kayx.manager.ui.theme.Fg, fontWeight = FontWeight.Bold)
                    Text(
                        status.ifBlank {
                            if (account.isNotBlank()) "Saved account: $account. Reconnect manually whenever you want to use Drive."
                            else "Connect your Google account to browse, upload and manage Drive files."
                        },
                        style = MaterialTheme.typography.bodyMedium, color = com.kayx.manager.ui.theme.TextMuted
                    )
                    Button(onClick = { authorize() }, enabled = !busy, modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(18.dp)) {
                        Text(if (account.isNotBlank()) "Reconnect Google Drive" else "Connect Google Drive")
                    }
                }
            }
        } else {
            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(26.dp)) {
                Column(Modifier.fillMaxWidth().padding(17.dp), verticalArrangement = Arrangement.spacedBy(13.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        com.kayx.manager.ui.Icon3D(Icons.Default.Cloud, Color(0xFF36A8F4), size = 58.dp,
                            contentDescription = "Google Drive")
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                            Text("Google Drive", style = MaterialTheme.typography.titleMedium,
                                color = com.kayx.manager.ui.theme.Fg, fontWeight = FontWeight.Bold)
                            Text(account.ifBlank { "Connected Google account" }, style = MaterialTheme.typography.bodySmall,
                                color = com.kayx.manager.ui.theme.TextMuted, maxLines = 1)
                        }
                        Surface(shape = RoundedCornerShape(50), color = Color(0xFF39C99A).copy(alpha = .13f),
                            contentColor = Color(0xFF45D6A8)) {
                            Text("Connected", modifier = Modifier.padding(horizontal = 11.dp, vertical = 7.dp),
                                style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    val quotaText = used?.let { gb(it) } ?: "—"
                    val totalText = total?.let { gb(it) } ?: "15 GB"
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("$quotaText used", color = com.kayx.manager.ui.theme.Fg,
                            style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.weight(1f))
                        Text("$totalText free quota", color = com.kayx.manager.ui.theme.Accent,
                            style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold)
                    }
                    val progress = if (total != null && total!! > 0) (used!!.toFloat() / total!!.toFloat()).coerceIn(0f, 1f) else 0f
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth()
                        .height(7.dp).clip(RoundedCornerShape(50)),
                        color = com.kayx.manager.ui.theme.Accent,
                        trackColor = palette.separator.copy(alpha = .45f))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${items.size} items in this folder", modifier = Modifier.weight(1f),
                            color = com.kayx.manager.ui.theme.TextMuted, style = MaterialTheme.typography.bodySmall)
                        TextButton(onClick = {
                            vault.remove("google_access_token"); vault.remove("google_token_saved_at")
                            vault.remove("google_connected"); drive = null
                            items = emptyList(); status = "Google Drive disconnected"
                        }) { Text("Disconnect") }
                    }
                }
            }

            OutlinedTextField(
                value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(),
                singleLine = true, placeholder = { Text("Search in Google Drive…") },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                shape = RoundedCornerShape(20.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = palette.surface.copy(alpha = .28f),
                    unfocusedContainerColor = palette.surface.copy(alpha = .18f),
                    focusedBorderColor = com.kayx.manager.ui.theme.Accent.copy(alpha = .65f),
                    unfocusedBorderColor = palette.separator,
                    focusedTextColor = com.kayx.manager.ui.theme.Fg,
                    unfocusedTextColor = com.kayx.manager.ui.theme.Fg,
                    focusedPlaceholderColor = com.kayx.manager.ui.theme.TextMuted,
                    unfocusedPlaceholderColor = com.kayx.manager.ui.theme.TextMuted,
                    focusedLeadingIconColor = com.kayx.manager.ui.theme.TextMuted,
                    unfocusedLeadingIconColor = com.kayx.manager.ui.theme.TextMuted
                )
            )

            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CloudCategory.values().forEach { cat ->
                    FilterChip(
                        selected = category == cat, onClick = { category = cat },
                        label = { Text(cat.label) },
                        shape = RoundedCornerShape(15.dp),
                        colors = FilterChipDefaults.filterChipColors(
                            selectedContainerColor = com.kayx.manager.ui.theme.Accent.copy(alpha = .18f),
                            selectedLabelColor = com.kayx.manager.ui.theme.Accent,
                            containerColor = palette.surface.copy(alpha = .18f),
                            labelColor = com.kayx.manager.ui.theme.TextMuted
                        ),
                        border = FilterChipDefaults.filterChipBorder(
                            enabled = true, selected = category == cat,
                            borderColor = palette.separator,
                            selectedBorderColor = com.kayx.manager.ui.theme.Accent.copy(alpha = .55f)
                        )
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(folderNames.last(), color = com.kayx.manager.ui.theme.Fg,
                        style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                    Text("GOOGLE DRIVE", color = com.kayx.manager.ui.theme.TextMuted,
                        style = MaterialTheme.typography.labelSmall, letterSpacing = 1.1.sp)
                }
                Text("${visible.size} items", color = com.kayx.manager.ui.theme.TextMuted,
                    style = MaterialTheme.typography.labelSmall)
            }
            if (transferActive) {
                GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(18.dp)) {
                    Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(transferLabel, modifier = Modifier.weight(1f), color = com.kayx.manager.ui.theme.Fg,
                                style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                            TextButton(
                                onClick = {
                                    cancelRequested = true
                                    status = "Cancelling cloud transfer…"
                                    activeCloudCall.getAndSet(null)?.cancel()
                                    activeCallAvailable = false
                                },
                                enabled = activeCallAvailable
                            ) { Text("Cancel") }
                        }
                        if (transferTotal > 0L) {
                            val fraction = (transferBytes.toFloat() / transferTotal.toFloat()).coerceIn(0f, 1f)
                            LinearProgressIndicator(progress = { fraction }, modifier = Modifier.fillMaxWidth(),
                                color = com.kayx.manager.ui.theme.Accent)
                            Text("${formatCloudTransferBytes(transferBytes)} / ${formatCloudTransferBytes(transferTotal)}",
                                color = com.kayx.manager.ui.theme.TextMuted, style = MaterialTheme.typography.labelSmall)
                        } else {
                            LinearProgressIndicator(Modifier.fillMaxWidth(), color = com.kayx.manager.ui.theme.Accent)
                            Text("${formatCloudTransferBytes(transferBytes)} transferred",
                                color = com.kayx.manager.ui.theme.TextMuted, style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
            } else if (busy) {
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = com.kayx.manager.ui.theme.Accent)
            }

            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(9.dp),
                contentPadding = PaddingValues(top = 2.dp, bottom = 8.dp)) {
                items(visible, key = { it.id }) { item ->
                    GlassCard(Modifier.fillMaxWidth().animateContentSize().clickable(enabled = !busy) {
                        val provider = drive ?: return@clickable
                        if (item.isDir) {
                            folderStack = folderStack + item.id
                            folderNames = folderNames + item.name
                            category = CloudCategory.ALL; search = ""
                            runTask {
                                val data = withContext(Dispatchers.IO) { provider.list(item.id) to provider.quota() }
                                items = data.first; used = data.second.first; total = data.second.second
                                status = if (provider.listingTruncated) "Showing first $INITIAL_DRIVE_LIST_ITEMS items. Use Load more to continue."
                                    else "Synced just now"
                            }
                        } else runTask {
                            status = "Downloading ${item.name}…"
                            startCloudTransfer("Downloading ${item.name}")
                            withContext(Dispatchers.IO) {
                                saveDownload(
                                    context, item.name, provider.downloadRequest(item),
                                    onCall = { call ->
                                        activeCloudCall.set(call)
                                        scope.launch { activeCallAvailable = call != null }
                                    },
                                    onProgress = ::reportTransferProgress
                                )
                            }
                            status = "Saved to Downloads/KayX: ${item.name}"
                        }
                    }, shape = RoundedCornerShape(22.dp)) {
                        Row(Modifier.fillMaxWidth().padding(horizontal = 13.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(13.dp)) {
                            val glyph = if (item.isDir) Icons.Default.Folder
                                else if (item.mimeType.startsWith("image/")) Icons.Default.Image
                                else Icons.Default.Description
                            val tint = if (item.isDir) Color(0xFFFFB85C)
                                else if (item.mimeType.startsWith("image/")) Color(0xFF55BFEA)
                                else Color(0xFF9C91F2)
                            com.kayx.manager.ui.Icon3D(glyph, tint, size = 52.dp,
                                contentDescription = if (item.isDir) "Folder" else "File")
                            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(item.name, color = com.kayx.manager.ui.theme.Fg,
                                    fontWeight = FontWeight.SemiBold, maxLines = 1,
                                    overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis)
                                Text(if (item.isDir) "Folder" else if (item.size >= 0) "${item.size / 1024} KB" else "Google document",
                                    color = com.kayx.manager.ui.theme.TextMuted, style = MaterialTheme.typography.bodySmall)
                            }
                            Icon(Icons.Default.ChevronRight, contentDescription = "Open",
                                tint = com.kayx.manager.ui.theme.TextMuted, modifier = Modifier.size(21.dp))
                        }
                    }
                }
                if (drive?.hasMoreItems == true) item(key = "cloud-load-more") {
                    OutlinedButton(
                        onClick = {
                            val provider = drive ?: return@OutlinedButton
                            runTask {
                                val more = withContext(Dispatchers.IO) {
                                    provider.loadNextPage(folderStack.last(), items)
                                }
                                items = more
                                status = when {
                                    provider.listingLimitReached -> "Reached the $MAX_DRIVE_LIST_ITEMS item safety limit. Open a subfolder; search covers only loaded items."
                                    provider.hasMoreItems -> "Loaded more files. Continue with Load more."
                                    else -> "All files in this folder are loaded."
                                }
                            }
                        },
                        enabled = !busy,
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp)
                    ) { Text("Load 500 more files") }
                }
                if (visible.isEmpty()) item {
                    GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(22.dp)) {
                        Column(Modifier.fillMaxWidth().padding(22.dp), verticalArrangement = Arrangement.spacedBy(7.dp),
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            com.kayx.manager.ui.Icon3D(Icons.Default.CloudOff, com.kayx.manager.ui.theme.TextMuted,
                                size = 48.dp, contentDescription = "No files")
                            Text(if (items.isEmpty()) "This folder is empty" else "No matching files",
                                color = com.kayx.manager.ui.theme.Fg, fontWeight = FontWeight.SemiBold)
                            Text("Your Google Drive files and folders will appear here.",
                                color = com.kayx.manager.ui.theme.TextMuted, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            }

            GlassCard(Modifier.fillMaxWidth(), shape = RoundedCornerShape(25.dp)) {
                Row(Modifier.fillMaxWidth().padding(8.dp), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Button(onClick = { uploadPicker.launch(arrayOf("*/*")) }, enabled = !busy,
                        modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(18.dp)) {
                        Icon(Icons.Default.Upload, contentDescription = null, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(7.dp)); Text("Upload File", fontWeight = FontWeight.SemiBold)
                    }
                    OutlinedButton(onClick = { folderDialog = true }, enabled = !busy,
                        modifier = Modifier.weight(1f).height(52.dp), shape = RoundedCornerShape(18.dp)) {
                        Icon(Icons.Default.CreateNewFolder, contentDescription = null, modifier = Modifier.size(19.dp))
                        Spacer(Modifier.width(7.dp)); Text("New Folder", fontWeight = FontWeight.SemiBold)
                    }
                }
            }
        }
        if (status.isNotBlank() && drive != null) {
            Text(status, color = com.kayx.manager.ui.theme.TextMuted,
                style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 4.dp))
        }
    }

    if (folderDialog) AlertDialog(
        onDismissRequest = { folderDialog = false },
        title = { Text("Create folder") },
        text = { OutlinedTextField(value = newFolderName, onValueChange = { newFolderName = it }, singleLine = true, label = { Text("Folder name") }) },
        confirmButton = {
            TextButton(onClick = {
                val name = newFolderName.trim()
                if (name.isNotBlank()) runTask {
                    val provider = drive ?: error("Connect Google Drive first")
                    withContext(Dispatchers.IO) { provider.createFolder(name, folderStack.last()) }
                    val refreshed = withContext(Dispatchers.IO) { provider.list(folderStack.last()) to provider.quota() }
                    items = refreshed.first; used = refreshed.second.first; total = refreshed.second.second
                    status = if (provider.listingTruncated) "Folder created: $name. Use Load more to see the rest of the folder."
                        else "Folder created: $name"
                    newFolderName = ""; folderDialog = false
                }
            }, enabled = newFolderName.isNotBlank() && !busy) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = { folderDialog = false }) { Text("Cancel") } }
    )
}
