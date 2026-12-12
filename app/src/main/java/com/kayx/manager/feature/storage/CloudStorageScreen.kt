package com.kayx.manager.feature.storage

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import android.util.Base64
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.kayx.manager.ui.glass.GlassCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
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
private fun Request.readCloudText(): String = cloudHttp.newCall(this).execute().use {
    val body = it.body?.string().orEmpty()
    check(it.isSuccessful) { "Google Drive error ${it.code}: ${body.take(240)}" }
    body
}
private fun gb(bytes: Long) = "%.2f GB".format(bytes / 1073741824.0)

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
                .setEncryptionPaddings(KeyGenParameterSpec.ENCRYPTION_PADDING_NONE).build())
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
    private fun request(url: String) = Request.Builder().url(url)
        .header("Authorization", "Bearer $accessToken").build()

    fun accountEmail(): String = JSONObject(request(api + "about?fields=user(emailAddress)").readCloudText())
        .optJSONObject("user")?.optString("emailAddress").orEmpty()

    fun list(directory: String): List<CloudItem> {
        val output = mutableListOf<CloudItem>()
        var page: String? = null
        do {
            val url = (api + "files").toHttpUrl().newBuilder()
                .addQueryParameter("q", if (directory == "root") "trashed=false" else "'$directory' in parents and trashed=false")
                .addQueryParameter("fields", "nextPageToken,files(id,name,mimeType,size)")
                .addQueryParameter("pageSize", "1000")
                .apply { page?.let { addQueryParameter("pageToken", it) } }.build().toString()
            val json = JSONObject(request(url).readCloudText())
            val files = json.getJSONArray("files")
            for (i in 0 until files.length()) files.getJSONObject(i).let {
                output += CloudItem(it.optString("name"), it.optString("id"),
                    it.optString("mimeType") == "application/vnd.google-apps.folder",
                    it.optLong("size", -1), it.optString("mimeType"))
            }
            page = json.optString("nextPageToken").takeIf { it.isNotBlank() }
        } while (page != null)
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

    fun upload(uri: Uri, displayName: String, parent: String) {
        val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
        val streamBody = object : okhttp3.RequestBody() {
            override fun contentType() = mime.toMediaType()
            override fun contentLength() = -1L
            override fun writeTo(sink: okio.BufferedSink) {
                context.contentResolver.openInputStream(uri)?.use { input ->
                    input.copyTo(sink.outputStream())
                } ?: error("Selected file could not be read")
            }
        }
        val metadata = JSONObject().put("name", displayName).put("parents", org.json.JSONArray().put(parent))
        val multipart = MultipartBody.Builder().setType("multipart/related".toMediaType())
            .addPart(metadata.toString().toRequestBody("application/json; charset=utf-8".toMediaType()))
            .addPart(streamBody).build()
        val req = Request.Builder().url("https://www.googleapis.com/upload/drive/v3/files?uploadType=multipart")
            .post(multipart).header("Authorization", "Bearer $accessToken").build()
        req.readCloudText()
    }

    fun downloadRequest(item: CloudItem): Request {
        check(item.size >= 0) { "Google Docs, Sheets and Slides need export support." }
        return request("${api}files/${Uri.encode(item.id)}?alt=media")
    }
}

private fun saveDownload(context: Context, name: String, request: Request): Uri {
    val safeName = File(name).name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(180).ifBlank { "download" }
    val values = android.content.ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, safeName)
        put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/KayX")
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ?: error("Android could not create Downloads/KayX")
    try {
        cloudHttp.newCall(request).execute().use { response ->
            check(response.isSuccessful) { "Download failed: HTTP ${response.code}" }
            val body = response.body ?: error("Google Drive returned an empty file")
            context.contentResolver.openOutputStream(uri, "w")!!.use { output ->
                body.byteStream().copyTo(output)
            }
        }
        context.contentResolver.update(uri, android.content.ContentValues().apply {
            put(MediaStore.Downloads.IS_PENDING, 0)
        }, null, null)
        return uri
    } catch (e: Exception) {
        context.contentResolver.delete(uri, null, null)
        throw e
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
    var connected by remember { mutableStateOf(vault.get("google_connected") == "1") }
    var folderDialog by remember { mutableStateOf(false) }
    var newFolderName by remember { mutableStateOf("") }

    fun runTask(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block() } catch (e: Exception) { status = e.message ?: "Google Drive operation failed" }
            finally { busy = false }
        }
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
        connected = true
        vault.put("google_connected", "1")
        status = "Synced just now"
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
            connected = true
            status = "Synced just now"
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

    LaunchedEffect(Unit) {
        val saved = vault.get("google_access_token")
        val savedAt = vault.get("google_token_saved_at")?.toLongOrNull() ?: 0L
        if (connected && !saved.isNullOrBlank() && System.currentTimeMillis() - savedAt < 50 * 60 * 1000L) {
            val provider = GoogleDrive(context.applicationContext, saved)
            runTask {
                val data = withContext(Dispatchers.IO) { Triple(provider.list("root"), provider.quota(), provider.accountEmail()) }
                account = data.third
                vault.put("google_account", data.third)
                drive = provider; items = data.first; used = data.second.first; total = data.second.second
                status = "Synced just now"
            }
        } else if (connected) {
            // Re-authorize through the existing Google grant; this normally refreshes silently.
            authorize()
        }
    }

    val uploadPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) runTask {
            val provider = drive ?: error("Connect Google Drive first")
            val name = context.contentResolver.query(uri, null, null, null, null)?.use { c ->
                val index = c.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                if (index >= 0 && c.moveToFirst()) c.getString(index) else null
            } ?: "Upload"
            withContext(Dispatchers.IO) { provider.upload(uri, name, folderStack.last()) }
            val refreshed = withContext(Dispatchers.IO) { provider.list(folderStack.last()) to provider.quota() }
            items = refreshed.first; used = refreshed.second.first; total = refreshed.second.second
            status = "Uploaded $name"
        }
    }

    fun backFolder() {
        if (folderStack.size > 1) {
            folderStack = folderStack.dropLast(1)
            folderNames = folderNames.dropLast(1)
            val provider = drive ?: return
            runTask {
                val data = withContext(Dispatchers.IO) { provider.list(folderStack.last()) to provider.quota() }
                items = data.first; used = data.second.first; total = data.second.second
            }
        } else onBack()
    }
    BackHandler { backFolder() }

    val visible = items.filter { it.matches(category, search) }
    Column(
        Modifier.fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF07111F), Color(0xFF050914), Color(0xFF061C1B))))
            .statusBarsPadding().navigationBarsPadding().padding(horizontal = 18.dp, vertical = 10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            IconButton(onClick = { backFolder() }) { Icon(Icons.Default.ArrowBack, "Back", tint = Color(0xFFB8E9F5)) }
            Column(Modifier.weight(1f)) {
                Text("KayX Manager", style = MaterialTheme.typography.titleLarge, color = Color.White, fontWeight = FontWeight.Bold)
                Text(if (connected) "● Google Drive • ${status.ifBlank { "Connected" }}" else "Google Drive • Not connected",
                    style = MaterialTheme.typography.bodySmall, color = Color(0xFF8EA8B8))
            }
            OutlinedButton(onClick = { if (drive != null) load(drive!!, folderStack.last()) else authorize() }, enabled = !busy) {
                Icon(Icons.Default.Refresh, null); Spacer(Modifier.width(5.dp)); Text("Sync")
            }
        }

        if (drive == null) {
            Spacer(Modifier.height(14.dp))
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text("Google Drive", style = MaterialTheme.typography.headlineSmall)
                    Text("Connect your Google account once. KayX keeps the encrypted session and restores it when you return.")
                    Button(onClick = { authorize() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                        Text(if (connected) "Continue with Google" else "Connect Google Drive")
                    }
                }
            }
        } else {
            Spacer(Modifier.height(12.dp))
            GlassCard(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(58.dp).clip(RoundedCornerShape(18.dp))
                            .background(Brush.linearGradient(listOf(Color(0xFF20C6A4), Color(0xFF1676D2)))),
                            contentAlignment = Alignment.Center) {
                            Text("G", color = Color.White, style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(14.dp))
                        Column(Modifier.weight(1f)) {
                            Text("Google Drive", color = Color.White, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            Text(account.ifBlank { "Connected Google account" }, color = Color(0xFFB7C9D8))
                        }
                        AssistChip(onClick = {}, label = { Text("● Connected") })
                    }
                    val quotaText = used?.let { gb(it) } ?: "—"
                    val totalText = total?.let { gb(it) } ?: "15 GB"
                    Text("$quotaText used                         $totalText quota", color = Color(0xFFB9EAF4), fontWeight = FontWeight.SemiBold)
                    val progress = if (total != null && total!! > 0) (used!!.toFloat() / total!!.toFloat()).coerceIn(0f, 1f) else 0f
                    LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(8.dp)))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("${items.size} items in this folder", color = Color(0xFFB8C6D7), modifier = Modifier.weight(1f))
                        TextButton(onClick = { vault.remove("google_access_token"); vault.remove("google_token_saved_at"); vault.remove("google_connected"); connected = false; drive = null; items = emptyList(); status = "Google Drive disconnected" }) {
                            Text("Disconnect")
                        }
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            OutlinedTextField(value = search, onValueChange = { search = it }, modifier = Modifier.fillMaxWidth(),
                singleLine = true, placeholder = { Text("Search in Google Drive…") },
                leadingIcon = { Icon(Icons.Default.Search, null) }, shape = RoundedCornerShape(28.dp))
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CloudCategory.values().forEach { cat ->
                    FilterChip(selected = category == cat, onClick = { category = cat }, label = { Text(cat.label) })
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(folderNames.last().uppercase(), color = Color(0xFF9EADBF), style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
                Text("Tap item to open", color = Color(0xFF8396A8), style = MaterialTheme.typography.labelSmall)
            }
            if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
            LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(10.dp), contentPadding = PaddingValues(vertical = 10.dp)) {
                items(visible, key = { it.id }) { item ->
                    GlassCard(Modifier.fillMaxWidth().clickable(enabled = !busy) {
                        val provider = drive ?: return@clickable
                        if (item.isDir) {
                            folderStack = folderStack + item.id
                            folderNames = folderNames + item.name
                            category = CloudCategory.ALL; search = ""
                            runTask {
                                val data = withContext(Dispatchers.IO) { provider.list(item.id) to provider.quota() }
                                items = data.first; used = data.second.first; total = data.second.second
                            }
                        } else runTask {
                            status = "Downloading ${item.name}…"
                            withContext(Dispatchers.IO) { saveDownload(context, item.name, provider.downloadRequest(item)) }
                            status = "Saved to Downloads/KayX: ${item.name}"
                        }
                    }) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(56.dp).clip(RoundedCornerShape(17.dp))
                                .background(if (item.isDir) Brush.linearGradient(listOf(Color(0xFFFFC46A), Color(0xFFEC7C18)))
                                    else Brush.linearGradient(listOf(Color(0xFF5BD9EF), Color(0xFF315DE8))),
                                    ), contentAlignment = Alignment.Center) {
                                Icon(if (item.isDir) Icons.Default.Folder else if (item.mimeType.startsWith("image/")) Icons.Default.Image else Icons.Default.Description,
                                    null, tint = Color.White, modifier = Modifier.size(29.dp))
                            }
                            Spacer(Modifier.width(14.dp))
                            Column(Modifier.weight(1f)) {
                                Text(item.name, color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                Text(if (item.isDir) "Folder" else if (item.size >= 0) "${item.size / 1024} KB" else "Google document",
                                    color = Color(0xFF9EB2C4), style = MaterialTheme.typography.bodySmall)
                            }
                            Text("›", color = Color(0xFF9EDFEB), style = MaterialTheme.typography.headlineMedium)
                        }
                    }
                }
                if (visible.isEmpty()) item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(22.dp)) {
                            Text(if (items.isEmpty()) "This folder is empty" else "No matching files", color = Color.White)
                            Text("Your Google Drive files and folders will appear here.", color = Color(0xFF9EB2C4))
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(28.dp))
                .background(Color(0xCC172538)).padding(8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = { uploadPicker.launch(arrayOf("*/*")) }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.Upload, null); Spacer(Modifier.width(7.dp)); Text("Upload File")
                }
                OutlinedButton(onClick = { folderDialog = true }, enabled = !busy, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Default.CreateNewFolder, null); Spacer(Modifier.width(7.dp)); Text("New Folder")
                }
            }
        }
        if (status.isNotBlank() && drive != null) {
            Text(status, color = Color(0xFF8EDFE8), style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(top = 5.dp))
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
                    status = "Folder created: $name"
                    newFolderName = ""; folderDialog = false
                }
            }, enabled = newFolderName.isNotBlank() && !busy) { Text("Create") }
        },
        dismissButton = { TextButton(onClick = { folderDialog = false }) { Text("Cancel") } }
    )
}
