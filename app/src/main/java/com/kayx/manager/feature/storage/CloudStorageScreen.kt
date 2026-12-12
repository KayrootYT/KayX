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
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties

data class CloudItem(val name: String, val id: String, val isDir: Boolean, val size: Long)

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
        ?: error("Google Drive session expired. Reconnect Google Drive and approve read-only access.")
    private fun request(url: HttpUrl) = Request.Builder().url(url)
        .header("Authorization", "Bearer ${token()}").build()
    private val api = "https://www.googleapis.com/drive/v3/"
    override fun list(dir: String): List<CloudItem> {
        val result = mutableListOf<CloudItem>()
        var page: String? = null
        do {
            val url = (api + "files").toHttpUrl().newBuilder()
                .addQueryParameter("q", "'$dir' in parents and trashed=false")
                .addQueryParameter("fields", "nextPageToken,files(id,name,mimeType,size)")
                .addQueryParameter("pageSize", "1000")
                .apply { page?.let { addQueryParameter("pageToken", it) } }.build()
            val json = JSONObject(request(url).readText())
            val files = json.getJSONArray("files")
            for (i in 0 until files.length()) files.getJSONObject(i).let {
                result += CloudItem(it.getString("name"), it.getString("id"),
                    it.getString("mimeType") == "application/vnd.google-apps.folder", it.optLong("size", -1))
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

/** Microsoft Graph OAuth 2.0 authorization-code + PKCE public-client flow; no client secret is embedded. */
class OneDrive(private val clientId: String, private val refreshToken: String, private val onRefresh: (String) -> Unit = {}) : Cloud {
    override val root = "root"
    private var accessToken = ""
    private var expiresAt = 0L
    private val redirectUri = "https://login.microsoftonline.com/common/oauth2/nativeclient"
    private fun token(): String {
        if (accessToken.isNotBlank() && System.currentTimeMillis() < expiresAt) return accessToken
        val form = FormBody.Builder()
            .add("client_id", clientId)
            .add("grant_type", "refresh_token")
            .add("refresh_token", refreshToken)
            .add("redirect_uri", redirectUri)
            .add("scope", "offline_access User.Read Files.Read")
            .build()
        val json = JSONObject(Request.Builder().url("https://login.microsoftonline.com/common/oauth2/v2.0/token")
            .post(form).build().readText())
        accessToken = json.getString("access_token")
        json.optString("refresh_token").takeIf { it.isNotBlank() }?.let(onRefresh)
        expiresAt = System.currentTimeMillis() + (json.optLong("expires_in", 3600) - 60) * 1000
        return accessToken
    }
    private fun graph(url: String) = Request.Builder().url(url)
        .header("Authorization", "Bearer ${token()}").build()
    private fun itemUrl(id: String) = if (id == "root") "https://graph.microsoft.com/v1.0/me/drive/root" else
        "https://graph.microsoft.com/v1.0/me/drive/items/${Uri.encode(id)}"
    override fun list(dir: String): List<CloudItem> {
        var url: String? = "${itemUrl(dir)}/children?\$select=id,name,size,folder,file&\$top=200"
        val out = mutableListOf<CloudItem>()
        while (url != null) {
            val json = JSONObject(graph(url).readText())
            val values = json.getJSONArray("value")
            for (i in 0 until values.length()) values.getJSONObject(i).let {
                out += CloudItem(it.getString("name"), it.getString("id"), it.has("folder"), it.optLong("size", -1))
            }
            url = json.optString("@odata.nextLink").takeIf(String::isNotEmpty)
        }
        return out
    }
    override fun quota(): Pair<Long, Long?> {
        val drive = JSONObject(graph("https://graph.microsoft.com/v1.0/me/drive?\$select=quota").readText())
            .getJSONObject("quota")
        return drive.optLong("used") to drive.optLong("total").takeIf { it > 0 }
    }
    override fun downloadRequest(item: CloudItem) =
        graph("https://graph.microsoft.com/v1.0/me/drive/items/${Uri.encode(item.id)}/content")
    companion object {
        private const val FLAGS = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        fun verifier(): String = Base64.encodeToString(ByteArray(48).also { SecureRandom().nextBytes(it) }, FLAGS)
        fun challenge(verifier: String): String = Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()), FLAGS)
        fun authUrl(clientId: String, verifier: String, state: String): String =
            "https://login.microsoftonline.com/common/oauth2/v2.0/authorize".toHttpUrl().newBuilder()
                .addQueryParameter("client_id", clientId)
                .addQueryParameter("response_type", "code")
                .addQueryParameter("redirect_uri", "https://login.microsoftonline.com/common/oauth2/nativeclient")
                .addQueryParameter("response_mode", "query")
                .addQueryParameter("scope", "offline_access User.Read Files.Read")
                .addQueryParameter("code_challenge", challenge(verifier))
                .addQueryParameter("code_challenge_method", "S256")
                .addQueryParameter("state", state).build().toString()
        fun exchange(clientId: String, code: String, verifier: String): OneDriveTokens {
            val form = FormBody.Builder().add("client_id", clientId).add("grant_type", "authorization_code")
                .add("code", code.trim()).add("redirect_uri", "https://login.microsoftonline.com/common/oauth2/nativeclient")
                .add("code_verifier", verifier).add("scope", "offline_access User.Read Files.Read").build()
            val json = JSONObject(Request.Builder().url("https://login.microsoftonline.com/common/oauth2/v2.0/token")
                .post(form).build().readText())
            return OneDriveTokens(json.getString("access_token"), json.getString("refresh_token"), json.optLong("expires_in", 3600))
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
    var oneDriveCode by remember { mutableStateOf("") }
    val verifier = androidx.compose.runtime.saveable.rememberSaveable { OneDrive.verifier() }
    val state = androidx.compose.runtime.saveable.rememberSaveable { OneDrive.verifier().take(24) }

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
            vault.put("google_connected", "1"); version++
            cloud = provider; path = listOf("root")
            items = found.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
            info = quota?.let { "Connected to Google Drive. Storage used ${gb(it.first)} / ${it.second?.let(::gb) ?: "—"}" }
                ?: "Connected to Google Drive."
        }
    }

    val googleLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK) {
            runCatching {
                Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(result.data)
                    .accessToken ?: error("Google consent completed but no access token was returned.")
            }.onSuccess(::finishGoogleConnect)
                .onFailure { info = "Google authorization result error: ${it.message ?: "Unknown error"}" }
        } else {
            info = when (result.resultCode) {
                android.app.Activity.RESULT_CANCELED ->
                    "Google consent was cancelled or denied. Tap Connect with Google, choose your account, and allow KayX read-only Drive access."
                else -> "Google authorization did not complete (result ${result.resultCode}). Try again; if it repeats, verify the Google OAuth Android client configuration."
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
            } else { cloud = null; info = "" }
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
                            Button(onClick = ::connectGoogle, enabled = !busy, modifier = Modifier.fillMaxWidth()) {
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
                            Text("Connect with a Microsoft account. A Microsoft Entra app Client ID is required; no client secret is stored in KayX.")
                            OutlinedTextField(oneDriveClientId, { oneDriveClientId = it }, Modifier.fillMaxWidth(),
                                label = { Text("Microsoft app Client ID") }, singleLine = true)
                            Button(enabled = oneDriveClientId.isNotBlank() && !busy, onClick = {
                                vault.put("onedrive_client_id", oneDriveClientId.trim())
                                val url = OneDrive.authUrl(oneDriveClientId.trim(), verifier, state)
                                runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
                                    .onFailure { info = "Could not open Microsoft sign-in: ${it.message}" }
                            }, modifier = Modifier.fillMaxWidth()) { Text("Open Microsoft sign-in") }
                            OutlinedTextField(oneDriveCode, { oneDriveCode = it }, Modifier.fillMaxWidth(),
                                label = { Text("Paste authorization code from redirect URL") })
                            Button(enabled = oneDriveClientId.isNotBlank() && oneDriveCode.isNotBlank() && !busy,
                                onClick = {
                                    runCloud {
                                        val id = oneDriveClientId.trim()
                                        val redirect = Uri.parse(oneDriveCode.trim())
                                        val returnedState = redirect.getQueryParameter("state")
                                        check(returnedState == state) { "Microsoft sign-in state mismatch. Copy the complete redirect URL from the same sign-in attempt." }
                                        val authCode = redirect.getQueryParameter("code") ?: error("The redirect URL does not contain an authorization code.")
                                        val tokens = withContext(Dispatchers.IO) { OneDrive.exchange(id, authCode, verifier) }
                                        val provider = OneDrive(id, tokens.refresh) { refreshed -> vault.put("onedrive_refresh", refreshed) }
                                        val (found, quota) = withContext(Dispatchers.IO) { provider.list("root") to provider.quota() }
                                        vault.put("onedrive_refresh", tokens.refresh)
                                        vault.put("onedrive_client_id", id)
                                        version++; cloud = provider; path = listOf("root")
                                        items = found.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
                                        info = quota?.let { "Storage used ${gb(it.first)} / ${it.second?.let(::gb) ?: "—"}" }.orEmpty()
                                        oneDriveCode = ""
                                    }
                                }, modifier = Modifier.fillMaxWidth()) { Text("Verify code & connect OneDrive") }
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
            LazyColumn {
                items(items, key = { it.id }) { item ->
                    ListItem(
                        headlineContent = { Text((if (item.isDir) "📁 " else "📄 ") + item.name) },
                        supportingContent = { if (!item.isDir && item.size >= 0) Text("${item.size / 1024} KB") },
                        modifier = Modifier.clickable(enabled = !busy) {
                            if (item.isDir) {
                                path = path + item.id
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
