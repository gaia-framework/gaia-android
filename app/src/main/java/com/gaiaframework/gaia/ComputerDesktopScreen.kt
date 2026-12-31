package com.gaiaframework.gaia

import android.annotation.SuppressLint
import android.net.Uri
import android.util.Base64
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.gaiaframework.gaia.core.network.desktop.ComputerDesktopTransport
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import okhttp3.Call
import okhttp3.Callback
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

private const val VIEWER_ORIGIN = "https://gaia-desktop.local"
private const val VIEWER_PAGE = "$VIEWER_ORIGIN/index.html"
private val assets =
    mapOf(
        "/index.html" to "text/html",
        "/viewer.js" to "text/javascript",
        "/viewer.css" to "text/css",
        "/theme.css" to "text/css",
    )

@EntryPoint
@InstallIn(SingletonComponent::class)
fun interface ComputerDesktopEntryPoint {
    fun desktopTransport(): ComputerDesktopTransport
}

private fun supportsDesktopViewer(): Boolean {
    val version = WebView.getCurrentWebViewPackage()?.versionName ?: return false
    val major = version.substringBefore('.').toIntOrNull() ?: return false
    return major >= 120 // The packaged viewer targets Chromium 120.
}

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun ComputerDesktopScreen(workspaceId: String) {
    val context = LocalContext.current
    val supported = remember { supportsDesktopViewer() }
    if (!supported) {
        Column(
            modifier = Modifier.fillMaxSize().padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text("Update your WebView to open the desktop", style = MaterialTheme.typography.titleLarge)
            Text("Update Android System WebView or Chrome, then reopen the desktop.")
        }
        return
    }

    val transport =
        remember(context) {
            EntryPointAccessors.fromApplication(context.applicationContext, ComputerDesktopEntryPoint::class.java).desktopTransport()
        }
    val lifecycle = LocalLifecycleOwner.current
    val holder = remember(workspaceId) { DesktopViewHolder() }

    LifecycleStartEffect(holder, lifecycleOwner = lifecycle) {
        holder.view?.onResume()
        holder.bridge?.setActive(true)
        onStopOrDispose {
            holder.bridge?.setActive(false)
            holder.view?.onPause()
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize().statusBarsPadding(),
        factory = {
            WebView(it).apply {
                settings.javaScriptEnabled = true
                settings.allowFileAccess = false
                settings.allowContentAccess = false
                settings.setSupportMultipleWindows(false)
                settings.mediaPlaybackRequiresUserGesture = false
                val bridge = ComputerDesktopBridge(this, workspaceId, transport)
                holder.view = this
                holder.bridge = bridge
                webViewClient =
                    object : WebViewClient() {
                        override fun onPageFinished(
                            view: WebView,
                            url: String,
                        ) {
                            if (url == VIEWER_PAGE) bridge.connect()
                        }

                        override fun shouldOverrideUrlLoading(
                            view: WebView,
                            request: WebResourceRequest,
                        ): Boolean = request.url.toString() != VIEWER_PAGE

                        override fun shouldInterceptRequest(
                            view: WebView,
                            request: WebResourceRequest,
                        ): WebResourceResponse? {
                            val uri = request.url
                            if (uri.scheme == "https" && uri.host == "gaia-desktop.local") {
                                val path = uri.path.orEmpty()
                                val type = assets[path] ?: return blocked()
                                return WebResourceResponse(type, "utf-8", context.assets.open("computer-viewer$path"))
                            }
                            return null
                        }
                    }
                loadUrl(VIEWER_PAGE)
            }
        },
        onRelease = { view ->
            holder.bridge?.close()
            holder.bridge = null
            holder.view = null
            view.stopLoading()
            view.destroy()
        },
    )
}

private fun blocked() = WebResourceResponse("text/plain", "utf-8", 404, "Not found", emptyMap(), ByteArrayInputStream(byteArrayOf()))

private class DesktopViewHolder {
    var view: WebView? = null
    var bridge: ComputerDesktopBridge? = null
}

private class ComputerDesktopBridge(
    private val view: WebView,
    private val workspaceId: String,
    private val transport: ComputerDesktopTransport,
) {
    private val requests = ConcurrentHashMap<String, DesktopRequest>()
    private val sockets = ConcurrentHashMap<String, WebSocket>()
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    @Volatile private var active = true

    private var port: WebMessagePort? = null

    fun connect() {
        if (!active || port != null) return

        val ports = view.createWebMessageChannel()
        port = ports[0]
        ports[0].setWebMessageCallback(
            object : WebMessagePort.WebMessageCallback() {
                override fun onMessage(
                    port: WebMessagePort,
                    message: WebMessage,
                ) {
                    if (this@ComputerDesktopBridge.port === port) message.data?.let(::send)
                }
            },
        )
        view.postWebMessage(WebMessage("gaia-desktop", arrayOf(ports[1])), Uri.parse(VIEWER_ORIGIN))
    }

    private fun send(raw: String) {
        if (!active || raw.length > 262144) return
        val message = runCatching { JSONObject(raw) }.getOrNull() ?: return
        if (message.optString("type") == "ready") {
            view.post {
                if (active) view.evaluateJavascript("globalThis.gaiaOpenDesktop(" + JSONObject.quote(workspaceId) + ")", null)
            }
            return
        }
        val id = message.optString("id")
        if (runCatching { UUID.fromString(id) }.isSuccess) dispatch(id, message)
    }

    private fun dispatch(
        id: String,
        message: JSONObject,
    ) {
        when (message.optString("type")) {
            "request" -> startRequest(id, message)
            "pull" -> requests[id]?.pulls?.trySend(Unit)
            "cancel" -> cancelTransfer(id)
            "openSocket" -> openSocket(id)
            "socketMessage" -> sendSocketMessage(id, message.optString("data"))
        }
    }

    private fun cancelTransfer(id: String) {
        requests.remove(id)?.cancel()
        sockets.remove(id)?.cancel()
        report(id, "socketClosed") { put("code", 1000) }
    }

    private fun sendSocketMessage(
        id: String,
        data: String,
    ) {
        if (sockets[id]?.send(data) != true) sockets.remove(id)?.cancel()
    }

    private fun streamResponse(
        id: String,
        transfer: DesktopRequest,
        response: Response,
    ) {
        io.launch {
            response.use {
                try {
                    report(id, "response") {
                        put("status", response.code)
                        put(
                            "headers",
                            JSONObject().apply {
                                response.header("Content-Type")?.let { put("Content-Type", it) }
                                response.header("X-GAIA-Control-Revision")?.let { put("X-GAIA-Control-Revision", it) }
                            },
                        )
                    }
                    val source = response.body.byteStream()
                    val buffer = ByteArray(32768)
                    for (ignored in transfer.pulls) {
                        val count = source.read(buffer)
                        if (count <= 0) break
                        report(id, "chunk") { put("chunk", Base64.encodeToString(buffer, 0, count, Base64.NO_WRAP)) }
                    }
                    report(id, "end")
                } catch (_: IOException) {
                    report(id, "error")
                } finally {
                    requests.remove(id, transfer)
                }
            }
        }
    }

    private fun startRequest(
        id: String,
        message: JSONObject,
    ) {
        if (requests.size >= 12) return

        val call =
            runCatching {
                transport.request(
                    workspaceId,
                    message.optString("method"),
                    message.optString("path"),
                    message.optString("accept").takeUnless { it.isBlank() || it == "null" },
                    message.optString("body").takeIf { message.has("body") && !message.isNull("body") },
                )
            }.getOrElse {
                report(id, "error")
                return
            }
        val transfer = DesktopRequest(call)
        if (requests.putIfAbsent(id, transfer) != null) return
        call.enqueue(
            object : Callback {
                override fun onFailure(
                    call: Call,
                    e: IOException,
                ) {
                    if (requests.remove(id, transfer)) report(id, "error")
                }

                override fun onResponse(
                    call: Call,
                    response: Response,
                ) {
                    if (requests[id] !== transfer) {
                        response.close()
                        return
                    }
                    streamResponse(id, transfer, response)
                }
            },
        )
    }

    private fun openSocket(id: String) {
        if (sockets.size >= 2) return

        val socket =
            runCatching {
                transport.socket(
                    object : WebSocketListener() {
                        override fun onOpen(
                            webSocket: WebSocket,
                            response: Response,
                        ) = report(id, "open")

                        override fun onMessage(
                            webSocket: WebSocket,
                            text: String,
                        ) {
                            if (text.length <= 262144) {
                                report(id, "socketMessage") { put("data", text) }
                            } else {
                                webSocket.cancel()
                            }
                        }

                        override fun onClosing(
                            webSocket: WebSocket,
                            code: Int,
                            reason: String,
                        ) {
                            webSocket.close(code, null)
                            sockets.remove(id, webSocket)
                            report(id, "socketClosed") { put("code", code) }
                        }

                        override fun onFailure(
                            webSocket: WebSocket,
                            t: Throwable,
                            response: Response?,
                        ) {
                            sockets.remove(id, webSocket)
                            response?.close()
                            report(id, "socketClosed") { put("code", 1006) }
                        }
                    },
                )
            }.getOrElse {
                report(id, "socketClosed") { put("code", 1006) }
                return
            }
        sockets[id] = socket
    }

    private fun report(
        id: String,
        type: String,
        payload: JSONObject.() -> Unit = {},
    ) {
        val message = JSONObject().put("id", id).put("type", type).apply(payload)
        view.post {
            if (active) port?.postMessage(WebMessage(message.toString()))
        }
    }

    fun setActive(value: Boolean) {
        if (value == active) return
        active = value
        if (!value) {
            port?.close()
            port = null
            requests.values.forEach(DesktopRequest::cancel)
            sockets.values.forEach(WebSocket::cancel)
            requests.clear()
            sockets.clear()
            view.loadUrl("about:blank")
        } else {
            view.loadUrl(VIEWER_PAGE)
        }
    }

    fun close() {
        setActive(false)
        io.cancel()
    }
}

private class DesktopRequest(
    private val call: Call,
) {
    val pulls = Channel<Unit>(Channel.CONFLATED)

    fun cancel() {
        pulls.close()
        call.cancel()
    }
}
