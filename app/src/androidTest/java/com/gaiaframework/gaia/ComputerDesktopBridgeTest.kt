package com.gaiaframework.gaia

import android.annotation.SuppressLint
import android.net.Uri
import android.view.ViewGroup
import android.webkit.WebMessage
import android.webkit.WebMessagePort
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.descendants
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit

@RunWith(AndroidJUnit4::class)
class ComputerDesktopBridgeTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Before
    fun requireSupportedWebView() {
        val version =
            WebView
                .getCurrentWebViewPackage()
                ?.versionName
                ?.substringBefore('.')
                ?.toIntOrNull()
        assumeTrue(version != null && version >= 120)
    }

    @Test
    fun nativeScreenExchangesMessagesAndRendersDesktopControls() {
        // Invalid ID makes the transport report an error locally without contacting the selected server.
        compose.setContent { ComputerDesktopScreen("offline/fixture") }
        val web =
            compose.runOnIdle {
                (compose.activity.window.decorView as ViewGroup).descendants.filterIsInstance<WebView>().single()
            }
        compose.waitUntil(20_000) { evaluate(web, "document.body.innerText.includes('Desktop access could not be verified')") == "true" }
        evaluate(web, "document.querySelector('[aria-label=\"Expand desktop\"]').click()")
        compose.waitUntil(5_000) { evaluate(web, "!!document.querySelector('[aria-label=\"Exit expanded view\"]')") == "true" }
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Test
    fun onlyNativePortCanClaimThePackagedViewer() {
        // Hold back the real Android channel until a page-originated message has had a chance to claim it.
        val origin = Uri.parse("https://gaia-desktop.local")
        lateinit var web: WebView
        compose.setContent {
            AndroidView(
                factory = { context ->
                    WebView(context).apply {
                        web = this
                        settings.javaScriptEnabled = true
                        webViewClient =
                            object : WebViewClient() {
                                override fun shouldInterceptRequest(
                                    view: WebView,
                                    request: WebResourceRequest,
                                ): WebResourceResponse {
                                    val file = request.url.lastPathSegment
                                    val type =
                                        when (file) {
                                            "index.html" -> "text/html"
                                            "viewer.js" -> "text/javascript"
                                            "viewer.css", "theme.css" -> "text/css"
                                            else -> return WebResourceResponse("text/plain", "utf-8", null)
                                        }
                                    return WebResourceResponse(type, "utf-8", context.assets.open("computer-viewer/$file"))
                                }
                            }
                        loadUrl("$origin/index.html")
                    }
                },
                onReset = null,
                onRelease = { it.destroy() },
            )
        }
        compose.waitUntil(20_000) { evaluate(web, "typeof gaiaOpenDesktop === 'function'") == "true" }
        evaluate(
            web,
            """
            window.dispatchEvent(new MessageEvent('message', {data: 'gaia-desktop', ports: [new MessageChannel().port2]}));
            const forged = new MessageChannel();
            window.addEventListener('message', () => { window.received = true; }, { once: true });
            window.postMessage('gaia-desktop', location.origin, [forged.port2]);
            """.trimIndent(),
        )
        compose.waitUntil(5_000) { evaluate(web, "window.received") == "true" }
        val replies = LinkedBlockingQueue<String>()
        val port =
            compose.runOnIdle {
                val channel = web.createWebMessageChannel()
                channel[0].setWebMessageCallback(
                    object : WebMessagePort.WebMessageCallback() {
                        override fun onMessage(
                            port: WebMessagePort,
                            message: WebMessage,
                        ) {
                            message.data?.let(replies::offer)
                        }
                    },
                )
                web.postWebMessage(WebMessage("gaia-desktop", arrayOf(channel[1])), origin)
                channel[0]
            }
        try {
            val ready = checkNotNull(replies.poll(5, TimeUnit.SECONDS)) { "The genuine native port did not receive ready" }
            assertEquals("ready", JSONObject(ready).getString("type"))
        } finally {
            compose.runOnIdle { port.close() }
        }
    }

    private fun evaluate(
        web: WebView,
        script: String,
    ): String {
        val result = LinkedBlockingQueue<String>()
        compose.runOnIdle { web.evaluateJavascript(script) { result.offer(it ?: "null") } }
        return checkNotNull(result.poll(5, TimeUnit.SECONDS))
    }
}
