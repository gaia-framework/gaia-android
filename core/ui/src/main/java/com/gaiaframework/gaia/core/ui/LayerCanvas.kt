package com.gaiaframework.gaia.core.ui

import android.annotation.SuppressLint
import android.content.ContentResolver
import android.content.Context
import android.net.Uri
import android.util.Base64
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.WebViewCompat
import androidx.webkit.WebViewFeature
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayInputStream

private const val ORIGIN = "https://gaia-layers.invalid"
private const val DOCUMENT = "$ORIGIN/editor"
private const val DRAFT_MIME = "application/json"

private data class LayerFile(
    val format: String,
    val data: String,
    val edits: String = "{}",
)

@Composable
fun OpenLayerDraftButton(
    mediaId: String,
    loaded: (String, String) -> Unit,
) {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    var error by remember { mutableStateOf(false) }
    val picker =
        rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            if (uri != null) {
                scope.launch {
                    try {
                        val value =
                            withContext(Dispatchers.IO) {
                                requireNotNull(resolver.openInputStream(uri)).bufferedReader().use { reader ->
                                    val buffer = CharArray(8192)
                                    val draft = StringBuilder()
                                    while (true) {
                                        val count = reader.read(buffer)
                                        if (count < 0) break
                                        require(draft.length + count <= 24 * 1024 * 1024)
                                        draft.append(buffer, 0, count)
                                    }
                                    JSONObject(draft.toString())
                                }
                            }
                        require(value.getString("sourceMediaId") == mediaId)
                        loaded(value.getString("svg"), value.getJSONObject("edits").toString())
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        error = true
                    }
                }
            }
        }
    TextButton(onClick = {
        picker.launch(arrayOf(DRAFT_MIME, "application/octet-stream"))
    }) { Text("Open saved draft") }
    if (error) Text("Choose a layer draft saved for this image.")
}

data class LayerInput(
    val mediaId: String,
    val name: String,
    val svg: String,
    val edits: String,
)

@Composable
fun LayerCanvas(
    input: LayerInput,
    showOriginal: () -> Unit,
    dirty: (Boolean) -> Unit,
    saved: (String, String) -> Unit,
) {
    if (!supportsLayerEditor()) {
        Text("Update Android System WebView to use the layer editor.")
        return
    }
    val state = remember(input.mediaId) { LayerHostState() }
    val selectFile = rememberLayerExport(input, state, saved)
    val handle by rememberUpdatedState<(WebView, JSONObject) -> Unit> { view, event ->
        when (event.optString("type")) {
            "ready" -> openDocument(view, input)
            "original" -> showOriginal()
            "dirty" -> dirty(event.optBoolean("dirty"))
            "save" -> selectFile(LayerFile("draft", event.getString("svg"), event.getJSONObject("edits").toString()))
            "export" -> selectFile(LayerFile(event.getString("format"), event.getString("data")))
        }
    }
    Column(Modifier.fillMaxSize()) {
        if (state.error.isNotBlank()) Text(state.error)
        AndroidView(
            modifier = Modifier.fillMaxWidth().weight(1f),
            factory = { host -> createOfflineEditor(host) { view, event -> handle(view, event) }.also { state.web = it } },
            onRelease = {
                it.stopLoading()
                it.destroy()
                state.web = null
            },
        )
    }
}

private class LayerHostState {
    var web: WebView? = null
    var error by mutableStateOf("")
    var pending: LayerFile? = null
}

private fun openDocument(
    view: WebView,
    input: LayerInput,
) {
    view.syncEditorHeight()
    val payload = JSONObject().put("svg", input.svg).put("edits", JSONObject(input.edits)).toString()
    view.evaluateJavascript("window.gaiaDraftParts=[]", null)
    payload.chunked(64000).forEach { chunk ->
        view.evaluateJavascript("window.gaiaDraftParts.push(" + JSONObject.quote(chunk) + ")", null)
    }
    view.evaluateJavascript("window.gaiaLayers.open(JSON.parse(window.gaiaDraftParts.join(''))); delete window.gaiaDraftParts", null)
}

@SuppressLint("SetJavaScriptEnabled")
private fun createOfflineEditor(
    host: Context,
    onEvent: (WebView, JSONObject) -> Unit,
) = WebView(host).apply {
    layoutParams =
        android.view.ViewGroup.LayoutParams(
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
            android.view.ViewGroup.LayoutParams.MATCH_PARENT,
        )
    settings.useWideViewPort = true
    addOnLayoutChangeListener { _, _, top, _, bottom, _, oldTop, _, oldBottom ->
        if (bottom - top != oldBottom - oldTop) syncEditorHeight()
    }
    settings.javaScriptEnabled = true
    settings.allowFileAccess = false
    settings.allowContentAccess = false
    settings.domStorageEnabled = false
    settings.blockNetworkLoads = true
    settings.cacheMode = WebSettings.LOAD_NO_CACHE
    webViewClient = OfflineEditorClient()
    WebViewCompat.addWebMessageListener(this, "GaiaLayers", setOf(ORIGIN)) { view, message, origin, main, _ ->
        if (main && origin.toString().trimEnd('/') == ORIGIN) {
            runCatching { JSONObject(message.data.orEmpty()) }.getOrNull()?.let { onEvent(view, it) }
        }
    }
    loadUrl(DOCUMENT)
}

// WebView can retain its pre-layout viewport height when a detached Compose Dialog becomes visible.
private fun WebView.syncEditorHeight() {
    if (height > 0) {
        evaluateJavascript(
            "if(document.body) document.body.style.height=(" + height + "/window.devicePixelRatio)+'px'",
            null,
        )
    }
}

private class OfflineEditorClient : WebViewClient() {
    override fun shouldOverrideUrlLoading(
        view: WebView,
        request: WebResourceRequest,
    ) = true

    override fun shouldInterceptRequest(
        view: WebView,
        request: WebResourceRequest,
    ): WebResourceResponse =
        if (request.isForMainFrame && request.method == "GET" && request.url.toString() == DOCUMENT) {
            WebResourceResponse("text/html", "UTF-8", view.context.assets.open("gaia-layer-editor.html"))
        } else {
            WebResourceResponse("text/plain", "UTF-8", 403, "Blocked", emptyMap(), ByteArrayInputStream(byteArrayOf()))
        }
}

@Composable
private fun rememberLayerExport(
    input: LayerInput,
    state: LayerHostState,
    saved: (String, String) -> Unit,
): (LayerFile) -> Unit {
    val resolver = LocalContext.current.contentResolver
    val scope = rememberCoroutineScope()
    val complete: (Uri?) -> Unit = { uri ->
        val file = state.pending
        state.pending = null
        if (file != null) {
            scope.launch {
                state.finishExport(file, uri, resolver, input.mediaId, saved)
            }
        }
    }
    val draft = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument(DRAFT_MIME), complete)
    val svg = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/svg+xml"), complete)
    val png = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png"), complete)
    val name = input.name.substringBeforeLast('.')
    return { file ->
        if (state.pending == null) {
            state.pending = file
            when (file.format) {
                "draft" -> draft.launch(name + "-layers.json")
                "svg" -> svg.launch(name + "-edited.svg")
                "png" -> png.launch(name + "-edited.png")
            }
        }
    }
}

private suspend fun writeLayer(
    resolver: ContentResolver,
    uri: Uri,
    id: String,
    file: LayerFile,
): Boolean =
    withContext(Dispatchers.IO) {
        try {
            requireNotNull(resolver.openOutputStream(uri, "wt")).use { out ->
                val bytes =
                    when (file.format) {
                        "draft" ->
                            JSONObject()
                                .put(
                                    "sourceMediaId",
                                    id,
                                ).put("svg", file.data)
                                .put("edits", JSONObject(file.edits))
                                .toString()
                                .toByteArray()
                        "png" -> Base64.decode(file.data, Base64.DEFAULT)
                        else -> file.data.toByteArray()
                    }
                out.write(bytes)
            }
            true
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }

fun supportsLayerEditor() =
    WebView.getCurrentWebViewPackage() != null && WebViewFeature.isFeatureSupported(WebViewFeature.WEB_MESSAGE_LISTENER)

private suspend fun LayerHostState.finishExport(
    file: LayerFile,
    uri: Uri?,
    resolver: ContentResolver,
    mediaId: String,
    saved: (String, String) -> Unit,
) {
    val success = uri != null && writeLayer(resolver, uri, mediaId, file)
    if (uri != null && !success) error = "Could not save the selected file."
    if (file.format == "draft") {
        if (success) saved(file.data, file.edits)
        web?.evaluateJavascript(if (success) "window.gaiaLayers.saved()" else "window.gaiaLayers.saveFailed()", null)
    }
}
