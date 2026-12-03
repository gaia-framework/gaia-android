package com.gaiaframework.gaia

import android.Manifest
import android.os.Build
import android.view.ViewGroup
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.model.CameraViewerGrant
import com.gaiaframework.gaia.core.realtime.camera.AndroidCameraViewer
import com.gaiaframework.gaia.core.realtime.camera.CameraViewerCallbacks
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.net.Proxy
import java.net.URI

/** Opt-in synthetic LiveKit feed: real Android decoding, first frame and local close/reopen. No capture or audio. */
class CameraTransportAcceptanceTest {
    @Test fun receivesVideoFramesAgainAfterClosingOnlyTheLocalViewer() =
        runBlocking {
            val bridge = InstrumentationRegistry.getArguments().getString("gaiaCameraBridge")
            assumeTrue("Requires an isolated synthetic room and loopback grant fixture.", bridge != null)
            val endpoint = checkNotNull(bridge)
            val uri = URI(endpoint)
            require(uri.scheme == "http" && uri.host in setOf("127.0.0.1", "10.0.2.2") && uri.port > 0 && uri.port != 3001)
            if (Build.VERSION.SDK_INT >= 37) {
                val instrumentation = InstrumentationRegistry.getInstrumentation()
                for (owner in listOf(instrumentation.targetContext.packageName, instrumentation.context.packageName).distinct()) {
                    instrumentation.uiAutomation.grantRuntimePermission(owner, Manifest.permission.ACCESS_LOCAL_NETWORK)
                }
            }
            val client =
                OkHttpClient
                    .Builder()
                    .proxy(Proxy.NO_PROXY)
                    .retryOnConnectionFailure(false)
                    .build()
            val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
            try {
                ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                    repeat(2) {
                        val grant = withContext(Dispatchers.IO) { grant(client, endpoint) }
                        val frame = CompletableDeferred<Unit>()
                        lateinit var viewer: AndroidCameraViewer
                        scenario.onActivity { activity ->
                            viewer =
                                activity.cameraViewerFactory.create(
                                    activity,
                                    scope,
                                    CameraViewerCallbacks(
                                        ready = { if (it) frame.complete(Unit) },
                                        failed = {
                                            frame.completeExceptionally(
                                                IllegalStateException("The synthetic viewer disconnected."),
                                            )
                                        },
                                    ),
                                )
                            activity.findViewById<ViewGroup>(android.R.id.content).addView(
                                viewer.view,
                                ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
                            )
                        }
                        try {
                            withContext(Dispatchers.Main) { viewer.connect(grant) }
                            withTimeout(40_000) { frame.await() }
                            scenario.onActivity {
                                assertTrue(viewer.view.isShown)
                                assertTrue(viewer.setMuted(true))
                            }
                        } finally {
                            scenario.onActivity {
                                viewer.close()
                                (viewer.view.parent as? ViewGroup)?.removeView(viewer.view)
                            }
                        }
                    }
                }
            } finally {
                scope.cancel()
                client.dispatcher.cancelAll()
                client.connectionPool.evictAll()
            }
        }

    private fun grant(
        client: OkHttpClient,
        endpoint: String,
    ): CameraViewerGrant =
        client.newCall(Request.Builder().url("$endpoint/grant").build()).execute().use { response ->
            check(response.isSuccessful)
            val source = response.body.source()
            check(!source.request(16_385)) { "The grant fixture exceeded its limit." }
            val body = Json.parseToJsonElement(source.readUtf8()).jsonObject
            CameraViewerGrant(
                checkNotNull(body["websocketUrl"]).jsonPrimitive.content,
                checkNotNull(body["token"]).jsonPrimitive.content,
                checkNotNull(body["expiresAt"]).jsonPrimitive.content,
            )
        }
}
