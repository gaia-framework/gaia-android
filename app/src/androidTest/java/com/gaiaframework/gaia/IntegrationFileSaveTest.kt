package com.gaiaframework.gaia

import android.app.Activity
import android.content.Intent
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkIntegrationFiles
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import com.gaiaframework.gaia.core.model.IntegrationDownload
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.feature.chats.ChatIntegrationFiles
import com.gaiaframework.gaia.feature.chats.LocalIntegrationFiles
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

class IntegrationFileSaveTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun androidDocumentPickerSavesTheGoogleFileUnchanged() {
        MockWebServer().use { server ->
            val endpoint =
                server
                    .url("/v1/")
                    .newBuilder()
                    .host("127.0.0.1")
                    .build()
                    .toString()
            val files = NetworkIntegrationFiles(EnvironmentConfiguration("fixture", endpoint, "", "", "", "", ""), OkHttpClient())
            val file = IntegrationDownload("google", "d".repeat(32))
            val bytes = "Document picker fixture".toByteArray()
            server.enqueue(
                MockResponse()
                    .setHeader("Content-Type", "text/plain")
                    .setHeader("Content-Disposition", "attachment; filename=fixture.txt")
                    .setBody(okio.Buffer().write(bytes)),
            )
            compose.setContent {
                MaterialTheme {
                    CompositionLocalProvider(LocalIntegrationFiles provides files) {
                        ChatIntegrationFiles(listOf(RunContent("text", text = file.path)), {}) {}
                    }
                }
            }
            compose.onNodeWithText("Download Google file").performClick()
            saveFixtureToDownloads(compose, bytes, "txt")
        }
    }

    @Test
    fun downloadsRejectRedirectsAndOversizedBodies() {
        MockWebServer().use { server ->
            MockWebServer().use { other ->
                val endpoint =
                    server
                        .url("/v1/")
                        .newBuilder()
                        .host("127.0.0.1")
                        .build()
                        .toString()
                val files = NetworkIntegrationFiles(EnvironmentConfiguration("fixture", endpoint, "", "", "", "", ""), OkHttpClient())
                val ref = IntegrationDownload("microsoft", "r".repeat(32))
                server.enqueue(MockResponse().setResponseCode(302).setHeader("Location", other.url("/elsewhere")))
                assertThrows(IOException::class.java) { runBlocking { files.fetch(ref) } }
                assertEquals(0, other.requestCount)
                server.enqueue(MockResponse().setChunkedBody("x".repeat(10 * 1024 * 1024 + 1), 32768))
                assertThrows(IOException::class.java) { runBlocking { files.fetch(ref) } }
            }
        }
    }

    @Test
    fun googleAndMicrosoftSaveReturnedBytesAndExpiredLinksCanRetry() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val directory = File(context.cacheDir, "media_exports").apply { mkdirs() }
        val destination = File.createTempFile("integration-fixture-", ".txt", directory)
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", destination)
        val names = mutableListOf<String?>()
        val owner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry =
                    object : ActivityResultRegistry() {
                        override fun <I, O> onLaunch(
                            requestCode: Int,
                            contract: ActivityResultContract<I, O>,
                            input: I,
                            options: ActivityOptionsCompat?,
                        ) {
                            val intent = contract.createIntent(context, input)
                            assertEquals(Intent.ACTION_CREATE_DOCUMENT, intent.action)
                            assertEquals("text/plain", intent.type)
                            names.add(intent.getStringExtra(Intent.EXTRA_TITLE))
                            dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(uri))
                        }
                    }
            }
        try {
            MockWebServer().use { server ->
                val endpoint =
                    server
                        .url("/api/v1/")
                        .newBuilder()
                        .host("127.0.0.1")
                        .build()
                        .toString()
                val config = EnvironmentConfiguration("fixture", endpoint, "", "", "", "", "")
                val client =
                    OkHttpClient
                        .Builder()
                        .addInterceptor { chain ->
                            chain.proceed(
                                chain
                                    .request()
                                    .newBuilder()
                                    .header("Authorization", "Bearer fixture")
                                    .build(),
                            )
                        }.build()
                val files = NetworkIntegrationFiles(config, client)
                val providers = listOf("google", "microsoft")
                val refs = providers.map { IntegrationDownload(it, "x".repeat(32)) }
                val items = refs.map { RunContent("text", text = it.path) }
                compose.setContent {
                    MaterialTheme {
                        CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner, LocalIntegrationFiles provides files) {
                            Column { ChatIntegrationFiles(items, { error("Unexpected external link") }) {} }
                        }
                    }
                }
                server.enqueue(MockResponse().setResponseCode(410))
                compose.onNodeWithText("Download Google file").performClick()
                compose.waitUntil(
                    5000,
                ) { compose.onAllNodes(hasText("Couldn’t save the file.", substring = true)).fetchSemanticsNodes().isNotEmpty() }
                assertEquals(0L, destination.length())
                assertEquals("/api/v1" + refs.first().path, checkNotNull(server.takeRequest(5, TimeUnit.SECONDS)).path)
                refs.forEach { ref ->
                    val expected = ref.provider
                    server.enqueue(
                        MockResponse()
                            .setHeader("Content-Type", "text/plain")
                            .setHeader(
                                "Content-Disposition",
                                "attachment; filename=\"fallback.txt\"; filename*=UTF-8''r%C3%A9sum%C3%A9%20%2B%20notes.txt",
                            ).setBody(expected),
                    )
                    val label = if (expected == "google") "Download Google file" else "Download Microsoft file"
                    compose.onNodeWithText(label).performClick()
                    compose.waitUntil(5000) { destination.readText() == expected }
                    val request = checkNotNull(server.takeRequest(5, TimeUnit.SECONDS))
                    assertEquals("/api/v1" + ref.path, request.path)
                    assertEquals("Bearer fixture", request.getHeader("Authorization"))
                }
                assertEquals(listOf("résumé + notes.txt", "résumé + notes.txt"), names)
            }
        } finally {
            destination.delete()
        }
    }
}
