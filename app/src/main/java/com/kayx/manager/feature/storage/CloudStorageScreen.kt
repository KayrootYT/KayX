package com.kayx.manager.feature.storage

import android.content.Context
import android.content.Intent
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.google.android.gms.tasks.Tasks
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import android.net.Uri
import android.os.Environment
import android.util.Base64
import android.util.Xml
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import com.kayx.manager.ui.glass.GlassCard
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.*
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import java.io.File
import java.security.MessageDigest
import java.security.SecureRandom

// Dropbox App Console key is entered in the Cloud Storage UI and encrypted with Android Keystore.

data class CloudItem(val name: String, val id: String, val isDir: Boolean, val size: Long)

interface Cloud {
    val root: String
    fun list(dir: String): List<CloudItem>
    fun quota(): Pair<Long, Long?>? // used, total
    fun downloadRequest(item: CloudItem): Request
}

private val http = OkHttpClient()
private val JSON = "application/json".toMediaType()

private fun Request.text(): String = http.newCall(this).execute().use {
    check(it.isSuccessful) { "Server error ${it.code}" }
    it.body!!.string()
}

/* ---------- WebDAV: Nextcloud, ownCloud, Koofr आदि (ID + password) ---------- */
class WebDav(url: String, user: String, pass: String) : Cloud {
    private val base = (url.trim().trimEnd('/') + "/").toHttpUrl()
    private val auth = Credentials.basic(user, pass, Charsets.UTF_8)
    override val root = base.toString()
    private var space: Pair<Long, Long?>? = null

    init { require(base.isHttps) { "सिर्फ https URL डालें" } }

    override fun list(dir: String): List<CloudItem> {
        val body = """<?xml version="1.0"?><d:propfind xmlns:d="DAV:"><d:prop>
            <d:resourcetype/><d:getcontentlength/><d:quota-used-bytes/><d:quota-available-bytes/>
            </d:prop></d:propfind>""".toRequestBody("application/xml".toMediaType())
        val xml = Request.Builder().url(dir).header("Authorization", auth)
            .header("Depth", "1").method("PROPFIND", body).build().text()
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, true)
        parser.setInput(xml.reader())
        val self = dir.toHttpUrl().encodedPath.let(Uri::decode).trimEnd('/')
        val out = mutableListOf<CloudItem>()
        var href = ""; var isDir = false; var size = 0L; var used: Long? = null; var free: Long? = null
        while (parser.next() != XmlPullParser.END_DOCUMENT) {
            if (parser.eventType == XmlPullParser.START_TAG) when (parser.name) {
                "response" -> { href = ""; isDir = false; size = 0 }
                "href" -> href = parser.nextText()
                "collection" -> isDir = true
                "getcontentlength" -> size = parser.nextText().toLongOrNull() ?: 0
                "quota-used-bytes" -> parser.nextText().toLongOrNull()?.let { if (used == null) used = it }
                "quota-available-bytes" -> parser.nextText().toLongOrNull()?.let { if (free == null) free = it }
            } else if (parser.eventType == XmlPullParser.END_TAG && parser.name == "response") {
                val url = base.resolve(href) ?: continue
                val path = Uri.decode(url.encodedPath).trimEnd('/')
                // password किसी दूसरे server पर न जाए
                if (path != self && url.host == base.host && url.isHttps)
                    out += CloudItem(path.substringAfterLast('/'), url.toString(), isDir, size)
            }
        }
        used?.let { u -> space = u to free?.takeIf { it >= 0 }?.plus(u) }
        return out
    }

    override fun quota() = space
    override fun downloadRequest(item: CloudItem) =
        Request.Builder().url(item.id).header("Authorization", auth).build()
}

/* ---------- Login Android Keystore से encrypt होकर save रहता है ---------- */
class Vault(context: Context) {
    private val prefs = context.getSharedPreferences("kayx_cloud", Context.MODE_PRIVATE)
    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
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
        val data = cipher.iv + cipher.doFinal(value.toByteArray())
        prefs.edit().putString(name, Base64.encodeToString(data, Base64.NO_WRAP)).apply()
    }
    fun get(name: String): String? = runCatching {
        val data = Base64.decode(prefs.getString(name, null)!!, Base64.NO_WRAP)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, data, 0, 12))
        String(cipher.doFinal(data, 12, data.size - 12))
    }.getOrNull()
    fun remove(name: String) = prefs.edit().remove(name).apply()
}

private fun driveAuth() = AuthorizationRequest.builder()
    .setRequestedScopes(listOf(Scope("https://www.googleapis.com/auth/drive.readonly"))).build()

/* ---------- Google Drive ---------- */
class GoogleDrive(private val context: Context) : Cloud {
    // हर बार चुपचाप ताज़ा token (IO thread पर)
    fun token(): String {
        val r = Tasks.await(Identity.getAuthorizationClient(context).authorize(driveAuth()))
        check(!r.hasResolution()) { "Google से Logout करके दोबारा login करें" }
        return r.accessToken!!
    }
    override val root = "root"
    private fun req(url: HttpUrl) = Request.Builder().url(url).header("Authorization", "Bearer ${token()}").build()
    private val api = "https://www.googleapis.com/drive/v3/"

    override fun list(dir: String): List<CloudItem> {
        val out = mutableListOf<CloudItem>()
        var page: String? = null
        do {
            val url = (api + "files").toHttpUrl().newBuilder()
                .addQueryParameter("q", "'$dir' in parents and trashed=false")
                .addQueryParameter("fields", "nextPageToken,files(id,name,mimeType,size)")
                .addQueryParameter("pageSize", "1000")
                .apply { page?.let { addQueryParameter("pageToken", it) } }.build()
            val json = JSONObject(req(url).text())
            val files = json.getJSONArray("files")
            for (i in 0 until files.length()) files.getJSONObject(i).let {
                out += CloudItem(it.getString("name"), it.getString("id"),
                    it.getString("mimeType") == "application/vnd.google-apps.folder", it.optLong("size", -1))
            }
            page = json.optString("nextPageToken").takeIf { it.isNotEmpty() }
        } while (page != null)
        return out
    }

    override fun quota(): Pair<Long, Long?> {
        val q = JSONObject(req((api + "about?fields=storageQuota").toHttpUrl()).text()).getJSONObject("storageQuota")
        return q.optLong("usage") to (if (q.has("limit")) q.getLong("limit") else null)
    }

    override fun downloadRequest(item: CloudItem): Request {
        check(item.size >= 0) { "Google Docs/Sheets सीधे download नहीं होते" }
        return req("${api}files/${item.id}?alt=media".toHttpUrl())
    }
}

/* ---------- Dropbox (OAuth PKCE) ---------- */
class Dropbox(private val refresh: String, private val appKey: String) : Cloud {
    private var token = ""
    private var expires = 0L
    @Synchronized private fun access(): String {
        if (System.currentTimeMillis() >= expires) {
            val j = tokenCall(FormBody.Builder().add("grant_type", "refresh_token")
                .add("refresh_token", refresh).add("client_id", appKey).build())
            token = j.getString("access_token")
            expires = System.currentTimeMillis() + (j.getLong("expires_in") - 60) * 1000
        }
        return token
    }
    fun revoke() { post("https://api.dropboxapi.com/2/auth/token/revoke", ByteArray(0).toRequestBody(null)).text() }
    override val root = ""
    private fun post(url: String, body: RequestBody) =
        Request.Builder().url(url).header("Authorization", "Bearer ${access()}").post(body).build()
    private fun api(path: String, body: String) =
        JSONObject(post("https://api.dropboxapi.com/2/$path", body.toRequestBody(JSON)).text())

    override fun list(dir: String): List<CloudItem> {
        val out = mutableListOf<CloudItem>()
        var json = api("files/list_folder", JSONObject().put("path", dir).toString())
        while (true) {
            val entries = json.getJSONArray("entries")
            for (i in 0 until entries.length()) entries.getJSONObject(i).let {
                out += CloudItem(it.getString("name"), it.getString("path_lower"),
                    it.getString(".tag") == "folder", it.optLong("size"))
            }
            if (!json.getBoolean("has_more")) return out
            json = api("files/list_folder/continue", JSONObject().put("cursor", json.getString("cursor")).toString())
        }
    }

    override fun quota(): Pair<Long, Long?> {
        val j = api("users/get_space_usage", "null")
        return j.getLong("used") to j.getJSONObject("allocation").optLong("allocated").takeIf { it > 0 }
    }

    override fun downloadRequest(item: CloudItem): Request {
        // header में Hindi जैसे नाम escape करने ज़रूरी हैं
        val arg = JSONObject().put("path", item.id).toString()
            .map { if (it.code < 127) it.toString() else "\\u%04x".format(it.code) }.joinToString("")
        return post("https://content.dropboxapi.com/2/files/download", ByteArray(0).toRequestBody(null))
            .newBuilder().header("Dropbox-API-Arg", arg).build()
    }

    companion object {
        private const val FLAGS = Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING
        fun newVerifier(): String =
            Base64.encodeToString(ByteArray(48).also { SecureRandom().nextBytes(it) }, FLAGS)
        fun authUrl(verifier: String, appKey: String): String {
            val challenge = Base64.encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()), FLAGS)
            return "https://www.dropbox.com/oauth2/authorize?client_id=$appKey" +
                "&response_type=code&code_challenge=$challenge&code_challenge_method=S256&token_access_type=offline"
        }
        private fun tokenCall(form: FormBody) = JSONObject(
            Request.Builder().url("https://api.dropboxapi.com/oauth2/token").post(form).build().text())
        fun exchange(code: String, verifier: String, appKey: String): String =
            tokenCall(FormBody.Builder().add("code", code.trim()).add("grant_type", "authorization_code")
                .add("client_id", appKey).add("code_verifier", verifier).build())
                .getString("refresh_token")
    }
}

private fun save(cloud: Cloud, item: CloudItem): File {
    val dir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).apply { mkdirs() }
    val name = File(item.name).name
    var target = File(dir, name)
    var n = 1
    while (target.exists()) target = File(dir, "(${n++}) $name")
    val part = File.createTempFile("kayx", ".part", dir)
    try {
        http.newCall(cloud.downloadRequest(item)).execute().use { res ->
            check(res.isSuccessful) { "Download error ${res.code}" }
            part.outputStream().use { res.body!!.byteStream().copyTo(it) }
        }
        check(part.renameTo(target)) { "File save नहीं हुई" }
    } finally { part.delete() }
    return target
}

private fun gb(b: Long) = "%.2f GB".format(b / 1073741824.0)

@Composable
fun CloudStorageScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var cloud by remember { mutableStateOf<Cloud?>(null) }
    var path by remember { mutableStateOf(listOf<String>()) }
    var items by remember { mutableStateOf(listOf<CloudItem>()) }
    var info by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var url by remember { mutableStateOf("") }
    var user by remember { mutableStateOf("") }
    var pass by remember { mutableStateOf("") }
    var code by remember { mutableStateOf("") }
    val vault = remember { Vault(context.applicationContext) }
    var dropboxKey by remember { mutableStateOf(vault.get("dropbox_app_key").orEmpty()) }
    var version by remember { mutableIntStateOf(0) } // login/logout पर UI refresh
    val logged = remember(version) { listOf("google", "dropbox", "webdav").filter { vault.get(it) != null } }
    val verifier = androidx.compose.runtime.saveable.rememberSaveable { Dropbox.newVerifier() }

    fun run(block: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { block() } catch (e: Exception) { info = e.message ?: "Error" } finally { busy = false }
        }
    }
    fun open(c: Cloud, newPath: List<String>, onOk: () -> Unit = {}) = run {
        val (list, q) = withContext(Dispatchers.IO) { c.list(newPath.last()) to c.quota() }
        onOk(); cloud = c; path = newPath
        items = list.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
        info = q?.let { "Used ${gb(it.first)}" + (it.second?.let { t -> " / ${gb(t)}" } ?: "") } ?: ""
    }
    fun connected(c: Cloud, key: String? = null, secret: String = "") = open(c, listOf(c.root)) {
        if (key != null) { vault.put(key, secret); version++ }
    }
    fun googleConnected() = connected(GoogleDrive(context.applicationContext), "google", "1")
    fun resume(key: String) {
        val saved = vault.get(key) ?: return
        try {
            connected(when (key) {
                "google" -> GoogleDrive(context.applicationContext)
                "dropbox" -> Dropbox(saved, vault.get("dropbox_app_key").orEmpty())
                else -> JSONObject(saved).let { WebDav(it.getString("url"), it.getString("user"), it.getString("pass")) }
            })
        } catch (e: Exception) { info = e.message ?: "Error" }
    }
    fun logout(key: String) {
        val saved = vault.get(key)
        vault.remove(key); version++; info = "Logged out"
        scope.launch(Dispatchers.IO) {
            runCatching {
                if (key == "dropbox" && saved != null) Dropbox(saved, vault.get("dropbox_app_key").orEmpty()).revoke()
                if (key == "google") {
                    val form = FormBody.Builder().add("token", GoogleDrive(context.applicationContext).token()).build()
                    Request.Builder().url("https://oauth2.googleapis.com/revoke").post(form).build().text()
                }
            }
        }
    }

    val google = rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { r ->
        try {
            Identity.getAuthorizationClient(context).getAuthorizationResultFromIntent(r.data)
                .accessToken?.let { googleConnected() }
        } catch (e: Exception) { info = "Google login failed: ${e.message}" }
    }
    fun googleLogin() {
        Identity.getAuthorizationClient(context).authorize(driveAuth())
            .addOnSuccessListener { r ->
                val pending = r.pendingIntent
                if (r.hasResolution() && pending != null)
                    google.launch(IntentSenderRequest.Builder(pending.intentSender).build())
                else googleConnected()
            }
            .addOnFailureListener { info = "Google login failed: ${it.message}" }
    }

    BackHandler(enabled = true) {
        if (cloud != null) {
            if (path.size > 1) open(cloud!!, path.dropLast(1)) else { cloud = null; info = "" }
        } else onBack()
    }

    Column(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding().padding(16.dp)) {
        Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
            IconButton(onClick = {
                if (cloud != null) {
                    if (path.size > 1) open(cloud!!, path.dropLast(1)) else { cloud = null; info = "" }
                } else onBack()
            }) { Icon(Icons.Default.ArrowBack, contentDescription = "Back") }
            Text(if (cloud == null) "Cloud Storage" else path.lastOrNull().orEmpty().ifBlank { "Cloud files" },
                style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
        }
        if (info.isNotEmpty()) Text(info)
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        val current = cloud
        if (current == null) LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                logged.forEach { key ->
                    Row {
                        Button(onClick = { resume(key) }, modifier = Modifier.weight(1f)) {
                            Text("✓ ${key.replaceFirstChar { it.uppercase() }} खोलें")
                        }
                        TextButton(onClick = { logout(key) }, enabled = !busy) { Text("Logout") }
                    }
                }
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Google Drive", style = MaterialTheme.typography.titleMedium)
                        Text("Sign in with Google to browse and download Drive files.", style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button(onClick = { googleLogin() }, modifier = Modifier.fillMaxWidth()) { Text("Connect Google Drive") }
                    }
                }
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Dropbox · OAuth PKCE", style = MaterialTheme.typography.titleMedium)
                        OutlinedTextField(dropboxKey, { dropboxKey = it }, Modifier.fillMaxWidth(),
                            label = { Text("Dropbox App Key") }, singleLine = true)
                        TextButton(onClick = { vault.put("dropbox_app_key", dropboxKey.trim()); info = "Dropbox App Key saved securely" },
                            enabled = dropboxKey.isNotBlank()) { Text("Save App Key") }
                        Button(enabled = dropboxKey.isNotBlank(), onClick = {
                            vault.put("dropbox_app_key", dropboxKey.trim())
                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(Dropbox.authUrl(verifier, dropboxKey.trim()))))
                        }, modifier = Modifier.fillMaxWidth()) { Text("Open Dropbox authorization") }
                        OutlinedTextField(code, { code = it }, Modifier.fillMaxWidth(), label = { Text("Paste Dropbox authorization code") })
                        Button(enabled = dropboxKey.isNotBlank() && code.isNotBlank() && !busy, onClick = {
                            vault.put("dropbox_app_key", dropboxKey.trim())
                            run {
                                val appKey = dropboxKey.trim()
                                val refreshToken = withContext(Dispatchers.IO) {
                                    Dropbox.exchange(code, verifier, appKey)
                                }
                                val account = Dropbox(refreshToken, appKey)
                                val (remoteItems, quota) = withContext(Dispatchers.IO) {
                                    account.list(account.root) to account.quota()
                                }
                                vault.put("dropbox", refreshToken)
                                version++
                                cloud = account
                                path = listOf(account.root)
                                items = remoteItems.sortedWith(compareBy({ !it.isDir }, { it.name.lowercase() }))
                                info = quota?.let { "Used ${gb(it.first)}" + (it.second?.let { total -> " / ${gb(total)}" } ?: "") } ?: ""
                                code = ""
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text("Connect Dropbox") }
                    }
                }
                HorizontalDivider()
                GlassCard(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Other cloud · WebDAV", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("https:// WebDAV URL") })
                OutlinedTextField(user, { user = it }, Modifier.fillMaxWidth(), label = { Text("Login ID") })
                OutlinedTextField(pass, { pass = it }, Modifier.fillMaxWidth(), label = { Text("Password") },
                    visualTransformation = PasswordVisualTransformation())
                Button(onClick = {
                    try {
                        val secret = JSONObject().put("url", url).put("user", user).put("pass", pass).toString()
                        connected(WebDav(url, user, pass), "webdav", secret)
                    } catch (e: Exception) { info = e.message ?: "Error" }
                }) { Text("Connect WebDAV") }
                    }
                }
            }
        } else LazyColumn {
            items(items, key = { it.id }) { f ->
                ListItem(
                    headlineContent = { Text((if (f.isDir) "📁 " else "📄 ") + f.name) },
                    supportingContent = { if (!f.isDir && f.size >= 0) Text("${f.size / 1024} KB") },
                    modifier = Modifier.clickable(enabled = !busy) {
                        if (f.isDir) open(current, path + f.id) else run {
                            info = "Downloading…"
                            val file = withContext(Dispatchers.IO) { save(current, f) }
                            info = "Saved: ${file.path}"
                        }
                    }
                )
            }
        }
    }
}