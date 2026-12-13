package com.kayx.manager.feature.filebrowser

import android.annotation.SuppressLint
import android.graphics.Color
import android.webkit.JavascriptInterface
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.viewinterop.AndroidView

/** Local-only 3D scene; receives presentation state only and never accesses user files. */
@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun FileActionScene3D(
    state: FileActionVisualState,
    paused: Boolean,
    onReady: () -> Unit,
    onFailed: () -> Unit,
    modifier: Modifier = Modifier
) {
    var ready by remember(state.id) { mutableStateOf(false) }
    val readyCallback by rememberUpdatedState(onReady)
    val failedCallback by rememberUpdatedState(onFailed)

    AndroidView(
        modifier = modifier,
        factory = { context ->
            runCatching<android.view.View> {
                WebView(context).apply {
                    setBackgroundColor(Color.TRANSPARENT)
                    isVerticalScrollBarEnabled = false
                    isHorizontalScrollBarEnabled = false
                    settings.javaScriptEnabled = true
                    // Load only packaged assets; prohibit file-to-file and network access.
                    settings.allowFileAccess = true
                    settings.allowFileAccessFromFileURLs = false
                    settings.allowUniversalAccessFromFileURLs = false
                    settings.allowContentAccess = false
                    settings.blockNetworkLoads = true
                    settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
                    addJavascriptInterface(object {
                        @JavascriptInterface
                        fun ready() { post { ready = true; readyCallback() } }
                        @JavascriptInterface
                        fun failed() { post { failedCallback() } }
                    }, "KayX")
                    webViewClient = object : WebViewClient() {
                        override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?) = true
                        override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                            failedCallback()
                            return true
                        }
                    }
                    loadUrl("file:///android_asset/fileop/index.html")
                }
            }.getOrElse {
                android.view.View(context).also { view -> view.post { failedCallback() } }
            }
        },
        update = { view ->
            if (ready && view is WebView) {
                val kind = when (state.kind) {
                    FileActionKind.DELETE -> "delete"
                    FileActionKind.COPY, FileActionKind.DUPLICATE, FileActionKind.CREATE, FileActionKind.OTHER -> "copy"
                    FileActionKind.MOVE, FileActionKind.RESTORE, FileActionKind.UNDO -> "move"
                    FileActionKind.RENAME -> "rename"
                    FileActionKind.ZIP -> "zip"
                    FileActionKind.UNZIP -> "unzip"
                }
                val progress = state.progress?.coerceIn(0f, 1f) ?: -1f
                val succeeded = state.complete && !state.title.endsWith(" failed")
                view.evaluateJavascript("setState(\'$kind\',$progress,${state.complete},$succeeded,$paused)", null)
            }
        },
        onRelease = { view -> (view as? WebView)?.destroy() }
    )
}
