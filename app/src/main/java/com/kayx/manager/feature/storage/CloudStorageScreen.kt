package com.kayx.manager.feature.storage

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
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.kayx.manager.ui.glass.GlassCard
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

data class CloudItem(val name: String, val id: String, val isDir: Boolean, val size: Long, val mimeType: String = "")

private enum class CloudCategory(val label: String, val glyph: String) {
    ALL("All files", "☷"), FOLDERS("Folders", "📁"), IMAGES("Images", "🖼"),
    VIDEOS("Videos", "🎬"), AUDIO("Audio", "🎵"), DOCUMENTS("Documents", "📄"),
    PDF("PDFs", "📕"), ARCHIVES("Archives", "🗜"), OTHER("Other", "📦")
}

private fun CloudItem.matches(category: CloudCategory, search: String): Boolean {
    if (search.isNotBlank() && !name.contains(search, ignoreCase = true)) return false
    val mime = mimeType.lowercase()
    val ext = name.substringAfterLast('.', "").lowercase()
    val actual = when {
        isDir -> CloudCategory.FOLDERS
        mime.startsWith("image/") || ext in setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "bmp", "svg") -> CloudCategory.IMAGES
        mime.startsWith("video/") || ext in setOf("mp4", "mkv", "mov", "webm", "avi", "3gp") -> CloudCategory.VIDEOS
        mime.startsWith("audio/") || ext in setOf("mp3", "m4a", "aac", "wav", "ogg", "flac") -> CloudCategory.AUDIO
        mime == "application/pdf" || ext == "pdf" -> CloudCategory.PDF
        mime.contains("zip") || mime.contains("compressed") || ext in setOf("zip", "rar", "7z", "tar", "gz") -> CloudCategory.ARCHIVES
        mime.startsWith("text/") || mime.contains("document") || mime.contains("spreadsheet") ||
            mime.contains("presentation") || ext in setOf("txt", "doc", "docx", "xls", "xlsx", "ppt", "pptx", "csv", "rtf") -> CloudCategory.DOCUMENTS
        else -> CloudCategory.OTHER
    }
    return category == CloudCategory.ALL || actual == category
}

interface Cloud {
    val root: String
    fun list(dir: String): List<CloudItem>
    fun quota(): Pair<Long, Long?>?
    fun downloadRequest(item: CloudItem): Request
}

private val cloudHttp = OkHttpClient()
private val cloudJson = "application/json".toMediaType()
private fun Request.readText(): String = cloudHttp.newCall(this).execute().use {
    check(it.isSuccessful) { "Cloud server error ${it.code}: ${it.body?.string()?.take(300)}" }
    it.body?.string().orEmpty()
}
private fun gb(bytes: Long) = "%.2f GB".format(bytes / 1073741824.0)

/** OAuth refresh tokens are encrypted at rest with a non-exportable Android Keystore AES key. */
class Vault(context: Context) {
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
        val packed = cipher.iv + cipher.doFinal(value.toByteArray(Charsets.UTF_8))
        prefs.edit().putString(name, Base64.encodeToString(packed, Base64.NO_WRAP)).apply()
    }
    fun get(name: String): String? = runCatching {
        val packed = Base64.decode(prefs.getString(name, null) ?: return null, Base64.NO_WRAP)
        require(packed.size > 12)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, packed, 0, 12))
        String(cipher.doFinal(packed, 12, packed.size - 12), Charsets.UTF_8)
    }.getOrNull()
    fun remove(name: String) { prefs.edit().remove(name).apply() }
}

private fun driveAuth() = AuthorizationRequest.builder()
    .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive.readonly"))).build()

class GoogleDrive(private val context: Context, initialAccessToken: String) : Cloud {
    override val root = "root"
    // Use the access token returned by the completed consent activity. Do not start a
    // second authorization flow from an IO thread immediately after the user approves.
    @Volatile private var sessionAccessToken: String = initialAccessToken

    private fun token(): String = sessionAccessToken.takeIf { it.isNotBlank() }
        ?: error("Google Drive session expired. Open Google Drive and approve read-only access.")
    private fun request(url: HttpUrl) = Request.Builder().url(url)
        .header("Authorization", "Bearer ${token()}").build()
    private val api = "https://www.googleapis.com/drive/v3/"
    override fun list(dir: String): List<CloudItem> {
        val result = mutableListOf<CloudItem>()
        var page: String? = null
        do {
            val url = (api + "files").toHttpUrl().newBuilder()
                .addQueryParameter("q", if (dir == root) "trashed=false" else "'$dir' in parents and trashed=false")
                .addQueryParameter("fields", "nextPageToken,files(id,name,mimeType,size)")
                .addQueryParameter("pageSize", "1000")
                .apply { page?.let { addQueryParameter("pageToken", it) } }.build()
            val json = JSONObject(request(url).readText())
            val files = json.getJSONArray("files")
            for (i in 0 until files.length()) files.getJSONObject(i).let {
                result += CloudItem(it.getString("name"), it.getString("id"),
                    it.getString("mimeType") == "application/vnd.google-apps.folder", it.optLong("size", -1), it.optString("mimeType"))
            }
            page = json.optString("nextPageToken").takeIf(String::isNotEmpty)
        } while (page != null)
        return result
    }
    override fun quota(): Pair<Long, Long?> {
        val quota = JSONObject(request((api + "about?fields=storageQuota").toHttpUrl()).readText())
            .getJSONObject("storageQuota")
        return quota.optLong("usage") to quota.optString("limit").toLongOrNull()
    }
    override fun downloadRequest(item: CloudItem): Request {
        check(item.size >= 0) { "Google Docs/Sheets need export support and cannot be downloaded as raw files." }
        return request("${api}files/${item.id}?alt=media".toHttpUrl())
    }
}

data class OneDriveTokens(val access: String, val refresh: String, val expiresIn: Long)
data class OneDriveDeviceCode(
    val deviceCode: String, val userCode: String, val verificationUri: String,
    val expiresIn: Long, val interval: Long
)

/** Microsoft Graph OAuth 2.0 device-code flow for public-client apps; no redirect URI or secret. */
class OneDrive(
    private val clientId: String,
    private val refreshToken: String,
    private val onRefresh: (String) -> Unit = {}
) : Cloud {
    override val root = "root"
    @Volatile private var accessToken = ""
    @Volatile private var expiresAt = 0L
    private fun token(): String {
        if (accessToken.isNotBlank() && System.currentTimeMillis() < expiresAt) return accessToken
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("scope", SCOPES)
            .build()
        val json = JSONObject(Request.Builder().url(TOKEN_URL).post(form).build().readText())
        accessToken = json.getString("access_token")
        json.optString("refresh_token").takeIf { it.isNotBlank() }?.let(onRefresh)
        expiresAt = System.currentTimeMillis() + (json.optLong("expires_in", 3600) - 60).coerceAtLeast(60) * 1000
        return accessToken
    }
    private fun graph(url: String) = Request.Builder().url(url)
        .header("Authorization", "Bearer ${token()}").build()
    private fun itemUrl(id: String) = if (id == "root") "https://graph.microsoft.com/v1.0/me/drive/root"
        else "https://graph.microsoft.com/v1.0/me/drive/items/${Uri.encode(id)}"
    override fun list(dir: String): List<CloudItem> {
        var url: String? = "${itemUrl(dir)}/children?\$select=id,name,size,folder,file&\$top=200"
        val out = mutableListOf<CloudItem>()
        while (url != null) {
            val json = JSONObject(graph(url).readText())
            val values = json.getJSONArray("value")
            for (i in 0 until values.length()) values.getJSONObject(i).let {
                out += CloudItem(it.getString("name"), it.getString("id"), it.has("folder"), it.optLong("size", -1), it.optJSONObject("file")?.optString("mimeType").orEmpty())
            }
            url = json.optString("@odata.nextLink").takeIf(String::isNotEmpty)
        }
        return out
    }
    override fun quota(): Pair<Long, Long?> {
        val quota = JSONObject(graph("https://graph.microsoft.com/v1.0/me/drive?\$select=quota").readText())
            .getJSONObject("quota")
        return quota.optLong("used") to quota.optLong("total").takeIf { it > 0 }
    }
    override fun downloadRequest(item: CloudItem) =
        graph("https://graph.microsoft.com/v1.0/me/drive/items/${Uri.encode(item.id)}/content")

    companion object {
        private const val BASE = "https://login.microsoftonline.com/common/oauth2/v2.0/"
        private const val TOKEN_URL = BASE + "token"
        private const val SCOPES = "offline_access User.Read Files.Read"
        fun requestDeviceCode(clientId: String): OneDriveDeviceCode {
            val form = FormBody.Builder().add("client_id", clientId).add("scope", SCOPES).build()
            val json = JSONObject(Request.Builder().url(BASE + "devicecode").post(form).build().readText())
            return OneDriveDeviceCode(
                json.getString("device_code"), json.getString("user_code"),
                json.optString("verification_uri").ifBlank { "https://microsoft.com/devicelogin" },
                json.optLong("expires_in", 900), json.optLong("interval", 5).coerceAtLeast(5)
            )
        }
        suspend fun pollDeviceCode(clientId: String, device: OneDriveDeviceCode): OneDriveTokens =
            withContext(Dispatchers.IO) {
                val deadline = System.currentTimeMillis() + device.expiresIn * 1000
                var interval = device.interval
                while (System.currentTimeMillis() < deadline) {
                    delay(interval * 1000)
                    val form = FormBody.Builder()
                        .add("grant_type", "urn:ietf:params:oauth:grant-type:device_code")
                        .add("client_id", clientId)
                        .add("device_code", device.deviceCode)
                        .build()
                    cloudHttp.newCall(Request.Builder().url(TOKEN_URL).post(form).build()).execute().use { response ->
                        val raw = response.body?.string().orEmpty()
                        val json = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
                        if (response.isSuccessful) {
                            return@withContext OneDriveTokens(
                                json.getString("access_token"), json.getString("refresh_token"),
                                json.optLong("expires_in", 3600)
                            )
                        }
                        when (json.optString("error")) {
                            "authorization_pending" -> Unit
                            "slow_down" -> interval += 5
                            "authorization_declined" -> error("Microsoft sign-in was declined. Start OneDrive connection again and approve KayX.")
                            "expired_token" -> error("Microsoft sign-in code expired. Start OneDrive connection again.")
                            "bad_verification_code" -> error("Microsoft rejected the device code. Start OneDrive connection again.")
                            else -> error(json.optString("error_description").ifBlank {
                                "Microsoft sign-in failed (HTTP ${response.code}). Check the Entra Client ID and public-client setting."
                            })
                        }
                    }
                }
                error("Microsoft sign-in timed out. Start OneDrive connection again.")
            }
    }
}

private fun saveDownload(context: Context, cloud: Cloud, item: CloudItem): Uri {
    val safeName = File(item.name).name.replace(Regex("[\\\\/:*?\"<>|]"), "_").take(180).ifBlank { "download" }
    val values = android.content.ContentValues().apply {
        put(MediaStore.Downloads.DISPLAY_NAME, safeName)
        put(MediaStore.Downloads.MIME_TYPE, "application/octet-stream")
        put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS + "/KayX")
        put(MediaStore.Downloads.IS_PENDING, 1)
    }
    val uri = context.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
        ?: error("Android could not create a file in Downloads/KayX")
    try {
        cloudHttp.newCall(cloud.downloadRequest(item)).execute().use { response ->
            check(response.isSuccessful) { "Download failed: HTTP ${response.code}" }
            val body = response.body ?: error("Cloud returned an empty file")
            context.contentResolver.openOutputStream(uri, "w")!!.use { output -> body.byteStream().copyTo(output) }
        }
        val done = android.content.ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }
        context.contentResolver.update(uri, done, null, null)
        return uri
    } catch (error: Exception) {
        context.contentResolver.delete(uri, null, null)
        throw error
    }
}

@Composable
fun CloudStorageScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val vault = remember { Vault(context.applicationContext) }
    val scope = rememberCoroutineScope()
    var cloud by remember { mutableStateOf<Cloud?>(null) }
    var path by remember { mutableStateOf(listOf("root")) }
    var items by remember { mutableStateOf(emptyList<CloudItem>()) }
    var info by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    var oneDriveClientId by remember { mutableStateOf(vault.get("onedrive_client_id").orEmpty()) }
    var oneDriveDeviceMessage by remember { mutableStateOf("") }
    var cloudSearch by remember { mutableStateOf("") }
    var selectedCategory by remember { mutableStateOf(CloudCategory.ALL) }

    fun runCloud(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block() } catch (e: Exception) { info = e.message ?: "Cloud operation failed" }
            finally { busy = false }
        }
    }
    fun openCloud(provider: Cloud, directory: String = provider.root) = runCloud {
        val (found, quota) = withContext(Dispatchers.IO) { provider.list(directory) to provider.quota() }
        cloud = provider
        path = if (directory == provider.root) listOf(directory) else path + directory
        items = found.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
        info = quota?.let { "Storage used ${gb(it.first)}" + (it.second?.let { total -> " / ${gb(total)}" } ?: "") }.orEmpty()
    }
    fun finishGoogleConnect(accessToken: String) {
        runCloud {
            check(accessToken.isNotBlank()) { "Google did not return an access token. Try connecting again." }
            val provider = GoogleDrive(context.applicationContext, accessToken)
            val (found, quota) = withContext(Dispatchers.IO) { provider.list("root") to provider.quota() }
            vault.put("google_connected", "1")
            vault.put("google_access_token", accessToken)
            vault.put("google_token_saved_at", System.currentTimeMillis().toString())
            version++
            cloud = provider; path = listOf("root")
            items = found.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
            info = quota?.let { "Connected to Google Drive. Storage used ${gb(it.first)} / ${it.second?.let(::gb) ?: "—"}" }
                ?: "Connected to Google Drive."
        }
    }

    val googleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        // Some Google account/consent resolution activities return a non-OK result code
        // while still attaching the AuthorizationResult to the returned Intent. Always
        // inspect the Intent first; do not label every non-OK result as user denial.
        val authorization = runCatching {
            Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(result.data)
        }
        val accessToken = authorization.getOrNull()?.accessToken
        if (!accessToken.isNullOrBlank()) {
            finishGoogleConnect(accessToken)
        } else {
            val error = authorization.exceptionOrNull()
            val status = (error as? com.google.android.gms.common.api.ApiException)?.statusCode
            info = when {
                // Prefer the exception from Google's returned Intent. RESULT_CANCELED alone
                // does not explain why Play services ended the authorization flow.
                status == 10 -> "Google OAuth configuration error (DEVELOPER_ERROR 10). The installed APK package/SHA-1 does not match an Android OAuth client, or the OAuth project is misconfigured. Package: com.kayx.manager. Check the release APK signing SHA-1."
                status == 7 -> "Google network error (NETWORK_ERROR 7). Check internet access and Google Play services, then retry."
                error != null -> "Google authorization failed${status?.let { " (status $it)" } ?: ""}: ${error.message ?: error.javaClass.simpleName}. Activity result: ${result.resultCode}; result data present: ${result.data != null}. No Drive access token was returned."
                result.resultCode == android.app.Activity.RESULT_CANCELED ->
                    "Google authorization activity returned CANCELED without an error detail or access token. This is not proof that you denied permission. Verify Google OAuth Android client package/SHA-1 and OAuth consent configuration; then retry."
                else -> "Google authorization returned no access token (activity result ${result.resultCode}, data present: ${result.data != null}). Verify Drive API and Android OAuth configuration."
            }
        }
    }

    fun connectGoogle() {
        val auth = Identity.getAuthorizationClient(context)
        auth.authorize(driveAuth()).addOnSuccessListener { result ->
            val pending = result.pendingIntent
            if (result.hasResolution()) {
                if (pending != null) googleLauncher.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                else info = "Google requires consent, but did not provide a consent screen. Check the OAuth Android client and Drive API configuration."
            } else {
                val accessToken = result.accessToken
                if (accessToken.isNullOrBlank()) info = "Google did not return an access token. Check Drive API and OAuth consent configuration."
                else finishGoogleConnect(accessToken)
            }
        }.addOnFailureListener { error ->
            val status = (error as? com.google.android.gms.common.api.ApiException)?.statusCode
            info = when (status) {
                10 -> "Google OAuth configuration error: verify KayX package name com.kayx.manager and the SHA-1 certificate of the installed APK in the Android OAuth client."
                4 -> "Google sign-in is required. Choose a Google account and approve Drive access."
                else -> "Google sign-in failed${status?.let { " (code $it)" } ?: ""}: ${error.message ?: "Unknown error"}"
            }
        }
    }

    fun openSavedGoogle() {
        val savedToken = vault.get("google_access_token")
        val savedAt = vault.get("google_token_saved_at")?.toLongOrNull() ?: 0L
        val tokenStillFresh = !savedToken.isNullOrBlank() &&
            System.currentTimeMillis() - savedAt < 50L * 60L * 1000L
        if (tokenStillFresh) openCloud(GoogleDrive(context.applicationContext, savedToken!!))
        else connectGoogle()
    }

    BackHandler {
        val current = cloud
        if (current != null) {
            if (path.size > 1) {
                val parent = path.dropLast(1).last()
                path = path.dropLast(1)
                runCloud {
                    val (found, quota) = withContext(Dispatchers.IO) { current.list(parent) to current.quota() }
                    items = found.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
                    info = quota?.let { "Storage used ${gb(it.first)}" }.orEmpty()
                }
            } else { cloud = null; info = ""; cloudSearch = ""; selectedCategory = CloudCategory.ALL }
        } else onBack()
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            IconButton(onClick = { if (cloud != null) { cloud = null; info = "" } else onBack() }) {
                Icon(Icons.Default.ArrowBack, contentDescription = "Back")
            }
            Text(if (cloud == null) "Cloud Storage" else "Cloud files",
                style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        }
        if (info.isNotBlank()) Text(info, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (cloud == null) {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Google Drive", style = MaterialTheme.typography.titleLarge)
                            Text("Sign in securely with your Google / Gmail account. KayX requests read-only Drive access for browsing and downloading files.")
                            Button(onClick = { if (vault.get("google_connected") != null) openSavedGoogle() else connectGoogle() }, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
                                Text(if (vault.get("google_connected") != null) "Reconnect Google Drive" else "Connect with Google")
                            }
                            if (vault.get("google_connected") != null) TextButton(onClick = {
                                vault.remove("google_connected"); version++; info = "Google Drive disconnected from KayX"
                            }) { Text("Disconnect Google Drive") }
                        }
                    }
                }
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Text("Microsoft OneDrive", style = MaterialTheme.typography.titleLarge)
                            Text("Connect with a Microsoft account. Enter your Microsoft Entra Application (client) ID. The app registration must allow public-client/device-code flows and delegated User.Read + Files.Read permissions. No client secret is stored in KayX.")
                            OutlinedTextField(oneDriveClientId, { oneDriveClientId = it }, Modifier.fillMaxWidth(),
                                label = { Text("Microsoft app Client ID") }, singleLine = true)
                            Button(enabled = oneDriveClientId.isNotBlank() && !busy, onClick = {
                                val id = oneDriveClientId.trim()
                                vault.put("onedrive_client_id", id)
                                oneDriveDeviceMessage = ""
                                runCloud {
                                    val device = withContext(Dispatchers.IO) { OneDrive.requestDeviceCode(id) }
                                    oneDriveDeviceMessage = "On your phone or another device, open ${device.verificationUri} and enter code ${device.userCode}. Waiting for Microsoft approval…"
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(device.verificationUri)))
                                    }.onFailure { info = "Open ${device.verificationUri} manually. Code: ${device.userCode}" }
                                    val tokens = OneDrive.pollDeviceCode(id, device)
                                    val provider = OneDrive(id, tokens.refresh) { refreshed -> vault.put("onedrive_refresh", refreshed) }
                                    val (found, quota) = withContext(Dispatchers.IO) { provider.list("root") to provider.quota() }
                                    vault.put("onedrive_refresh", tokens.refresh)
                                    vault.put("onedrive_client_id", id)
                                    version++; cloud = provider; path = listOf("root")
                                    items = found.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
                                    oneDriveDeviceMessage = ""
                                    info = quota?.let { "Connected to OneDrive. Storage used ${gb(it.first)} / ${it.second?.let(::gb) ?: "—"}" }
                                        ?: "Connected to OneDrive."
                                }
                            }, modifier = Modifier.fillMaxWidth()) { Text("Connect OneDrive") }
                            if (oneDriveDeviceMessage.isNotBlank()) {
                                Text(oneDriveDeviceMessage, style = MaterialTheme.typography.bodyMedium)
                                Text("Keep KayX open until Microsoft confirms the sign-in.", style = MaterialTheme.typography.bodySmall)
                            }
                            if (vault.get("onedrive_refresh") != null) {
                                Button(onClick = {
                                    val refresh = vault.get("onedrive_refresh")
                                    if (refresh != null) {
                                        val provider = OneDrive(oneDriveClientId.trim(), refresh) { updated -> vault.put("onedrive_refresh", updated) }
                                        openCloud(provider)
                                    }
                                }, enabled = !busy, modifier = Modifier.fillMaxWidth()) { Text("Open connected OneDrive") }
                                TextButton(onClick = {
                                    vault.remove("onedrive_refresh"); version++; info = "OneDrive disconnected from KayX"
                                }) { Text("Disconnect OneDrive") }
                            }
                        }
                    }
                }
                item {
                    Text("Cloud access uses provider OAuth permissions. No Android all-files permission is requested for cloud downloads; downloaded files are saved using Android Downloads storage access.")
                }
            }
        } else {
            val visibleItems = items.filter { it.matches(selectedCategory, cloudSearch) }
            LazyColumn {
                item {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(
                            value = cloudSearch,
                            onValueChange = { cloudSearch = it },
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true,
                            label = { Text("Search in this folder") },
                            leadingIcon = { Text("⌕") }
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            CloudCategory.values().forEach { category ->
                                val count = items.count { it.matches(category, "") }
                                FilterChip(
                                    selected = selectedCategory == category,
                                    onClick = { selectedCategory = category },
                                    label = { Text("${category.glyph} ${category.label} · $count") }
                                )
                            }
                        }
                        Text("${visibleItems.size} items", style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (visibleItems.isEmpty()) {
                    item {
                        GlassCard(Modifier.fillMaxWidth()) {
                            Column(Modifier.fillMaxWidth().padding(24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                Text(if (items.isEmpty()) "This folder is empty" else "No matching files")
                                Text(if (items.isEmpty()) "Files and folders in this Drive location will appear here."
                                    else "Try another category or search term.", style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                items(visibleItems, key = { it.id }) { item ->
                    ListItem(
                        headlineContent = { Text((if (item.isDir) "📁 " else "📄 ") + item.name) },
                        supportingContent = { if (!item.isDir && item.size >= 0) Text("${item.size / 1024} KB") },
                        modifier = Modifier.clickable(enabled = !busy) {
                            if (item.isDir) {
                                path = path + item.id
                                selectedCategory = CloudCategory.ALL
                                cloudSearch = ""
                                runCloud {
                                    val (found, quota) = withContext(Dispatchers.IO) { cloud!!.list(item.id) to cloud!!.quota() }
                                    items = found.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
                                    info = quota?.let { "Storage used ${gb(it.first)}" }.orEmpty()
                                }
                            } else runCloud {
                                info = "Downloading ${item.name}…"
                                val uri = withContext(Dispatchers.IO) { saveDownload(context, cloud!!, item) }
                                info = "Saved to Downloads/KayX: ${item.name}"
                            }
                        }
                    )
                }
            }
        }
    }
}
