package com.gaiaframework.gaia.core.ui.companion

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.BitmapFactory
import android.graphics.Color
import android.view.View
import android.view.ViewGroup
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.currentStateAsState
import com.gaiaframework.gaia.core.model.CompanionPreferences

@Composable
internal fun CompanionAvatar(
    preferences: CompanionPreferences,
    performance: Performance,
    modifier: Modifier,
    onReady: (Boolean) -> Unit = {},
) {
    if (!preferences.enabled) return
    val context = LocalContext.current
    val lifecycle by LocalLifecycleOwner.current.lifecycle.currentStateAsState()
    val animate = !preferences.still && lifecycle.allowsMotion()
    val listener by rememberUpdatedState(onReady)
    var attempt by remember(animate) { mutableIntStateOf(0) }
    val supported = remember(animate) { animate && WebView.getCurrentWebViewPackage() != null }
    Box(modifier) {
        if (supported && attempt < 2) {
            // The bundled document owns its loading poster so it never overlaps the first frame.
            DisposableEffect(Unit) { onDispose { listener(false) } }
            key(attempt) {
                AndroidView(
                    factory = {
                        AvatarWindow(it) { success, retry ->
                            if (!success) attempt = nextAttempt(attempt, retry)
                            listener(success)
                        }
                    },
                    modifier = Modifier.matchParentSize(),
                    onRelease = { it.release() },
                    update = { it.submit(performance.snapshot(preferences)) },
                )
            }
        } else {
            val poster =
                remember(context) {
                    context.assets.open("companion/voice-companion/calm.webp").use { BitmapFactory.decodeStream(it)?.asImageBitmap() }
                }
            if (poster != null) Image(poster, contentDescription = null, modifier = Modifier.matchParentSize())
        }
    }
}

internal fun nextAttempt(
    attempt: Int,
    retry: Boolean,
) = if (retry) attempt + 1 else 2

private fun Lifecycle.State.allowsMotion() = isAtLeast(Lifecycle.State.RESUMED) && ValueAnimator.areAnimatorsEnabled()

private const val ORIGIN = "https://appassets.androidplatform.net/"
private const val INDEX = ORIGIN + "index.html"

/** Local code only. No JavascriptInterface, navigation, disk access or network requests. */
@SuppressLint("SetJavaScriptEnabled")
private class AvatarWindow(
    context: Context,
    private val onReady: (Boolean, Boolean) -> Unit,
) : WebView(context) {
    private var released = false
    private var loaded = false
    private var crashed = false
    private var lastState = ""
    private var failed = false
    private val started = android.os.SystemClock.elapsedRealtime()
    private var warming = false
    private val timeout = Runnable { fail(if (warming) "first frame timeout" else "load timeout") }

    private fun fail(
        reason: String,
        retry: Boolean = true,
    ) {
        if (released || failed) return
        failed = true
        android.util.Log.d("GaiaCompanion", "Renderer unavailable, reason=$reason")
        removeCallbacks(timeout)
        removeCallbacks(probe)
        onReady(false, retry)
    }

    private val probe = Runnable { checkReady() }

    init {
        // WRAP_CONTENT makes WebView resolve a square CSS viewport to zero height in AndroidView.
        layoutParams = ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
        settings.javaScriptEnabled = true
        settings.allowFileAccess = false
        settings.allowContentAccess = false
        settings.blockNetworkLoads = true
        settings.setSupportZoom(false)
        importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        isFocusable = false
        isVerticalScrollBarEnabled = false
        isHorizontalScrollBarEnabled = false
        setBackgroundColor(Color.TRANSPARENT)
        webViewClient =
            object : WebViewClient() {
                override fun shouldOverrideUrlLoading(
                    view: WebView,
                    request: WebResourceRequest,
                ) = true

                override fun shouldInterceptRequest(
                    view: WebView,
                    request: WebResourceRequest,
                ): WebResourceResponse {
                    val path = request.url.toString()
                    return when (path) {
                        INDEX -> WebResourceResponse("text/html", "utf-8", context.assets.open("companion/index.html"))
                        ORIGIN + "voice-companion/calm.webp" ->
                            WebResourceResponse("image/webp", null, context.assets.open("companion/voice-companion/calm.webp"))
                        else -> WebResourceResponse("text/plain", "utf-8", null)
                    }
                }

                override fun onPageFinished(
                    view: WebView,
                    url: String,
                ) {
                    if (released || url != INDEX || loaded) return
                    loaded = true
                    updateSnapshot()
                    checkReady()
                }

                override fun onRenderProcessGone(
                    view: WebView,
                    detail: RenderProcessGoneDetail,
                ): Boolean {
                    crashed = true
                    fail("process gone")
                    return true
                }
            }
        postDelayed(timeout, 12000L)
        loadUrl(INDEX)
    }

    fun submit(snapshot: String) {
        if (lastState != snapshot) {
            lastState = snapshot
            updateSnapshot()
        }
    }

    private val available get() = !released && !crashed && !failed

    private fun updateSnapshot() {
        if (loaded && available && lastState.isNotEmpty()) {
            evaluateJavascript("window.gaiaCompanion?.update($lastState)", null)
        }
    }

    private fun checkReady() {
        if (!available) return
        evaluateJavascript("window.gaiaCompanion?.status()") { value ->
            if (available) {
                when (value) {
                    "\"ready\"" -> {
                        removeCallbacks(timeout)
                        val elapsed = android.os.SystemClock.elapsedRealtime() - started
                        android.util.Log.d("GaiaCompanion", "First frame ready after ${elapsed}ms")
                        onReady(true, false)
                    }
                    "\"still\"" -> fail("still", retry = false)
                    "\"failed\"" -> fail("startup failed")
                    "\"loading\"" -> waitForFrame()
                    else -> postDelayed(probe, 160L)
                }
            }
        }
    }

    // The document is responsive. Software WebGL may still be compiling shaders.
    // Allow that step its own bounded deadline once, never reset it on each poll.
    private fun waitForFrame() {
        if (!warming) {
            warming = true
            removeCallbacks(timeout)
            postDelayed(timeout, 30000L)
            android.util.Log.d("GaiaCompanion", "Waiting for first frame")
        }
        postDelayed(probe, 160L)
    }

    fun release() {
        released = true
        removeCallbacks(timeout)
        removeCallbacks(probe)
        if (!crashed) evaluateJavascript("window.gaiaCompanion?.dispose()", null)
        destroy()
    }
}
