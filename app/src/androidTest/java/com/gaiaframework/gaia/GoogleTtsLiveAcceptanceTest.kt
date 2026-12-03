package com.gaiaframework.gaia

import android.content.ContextWrapper
import android.net.Uri
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModelStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkSpeechRepository
import com.gaiaframework.gaia.core.network.SpeechApi
import com.gaiaframework.gaia.feature.speech.SpeechAction
import com.gaiaframework.gaia.feature.speech.SpeechScreen
import com.gaiaframework.gaia.feature.speech.SpeechViewModel
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.Retrofit
import retrofit2.converter.kotlinx.serialization.asConverterFactory
import java.io.File
import java.net.URI
import java.util.UUID
import java.util.concurrent.TimeUnit

/** Opt-in paid acceptance, synthetic identity only; never reads the installed account's stores. */
@RunWith(AndroidJUnit4::class)
class GoogleTtsLiveAcceptanceTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun nativeControlsGenerateReplayStopAndExportBothGoogleModels() {
        val bridge = InstrumentationRegistry.getArguments().getString("googleTtsBridge")
        assumeTrue("Requires explicit budget-guarded disposable loopback backend", bridge != null)
        val endpoint = checkNotNull(bridge)
        require(URI(endpoint).host == "127.0.0.1" && URI(endpoint).port > 0 && URI(endpoint).port != 3001)
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val real = instrumentation.targetContext
        FileProvider.getUriForFile(real, "${real.packageName}.files", File(real.filesDir, "speech/fixture.wav"))
        val id = "acceptance-${UUID.randomUUID()}"
        val files = File(real.filesDir, "speech/$id").apply { check(mkdirs()) }
        val cache = File(real.cacheDir, "speech_exports/$id").apply { check(mkdirs()) }
        val context =
            object : ContextWrapper(real) {
                override fun getApplicationContext() = this

                override fun getFilesDir() = files

                override fun getCacheDir() = cache
            }
        val client =
            OkHttpClient
                .Builder()
                .retryOnConnectionFailure(false)
                .callTimeout(130, TimeUnit.SECONDS)
                .addInterceptor { chain ->
                    chain.proceed(
                        chain
                            .request()
                            .newBuilder()
                            .header("X-GAIA-Acceptance", "synthetic-speech")
                            .build(),
                    )
                }.build()
        val api =
            Retrofit
                .Builder()
                .baseUrl("$endpoint/api/v1/")
                .client(client)
                .addConverterFactory(Json { ignoreUnknownKeys = true }.asConverterFactory("application/json".toMediaType()))
                .build()
                .create(SpeechApi::class.java)
        val exportScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        val repository = NetworkSpeechRepository(context, api, exportScope)
        val store = ViewModelStore()
        lateinit var viewModel: SpeechViewModel
        val dark = mutableStateOf(false)
        try {
            instrumentation.runOnMainSync {
                viewModel = SpeechViewModel(repository)
                store.put("speech", viewModel)
            }
            compose.setContent {
                MaterialTheme(
                    colorScheme = if (dark.value) darkColorScheme() else lightColorScheme(),
                ) { SpeechScreen(viewModel = viewModel) }
            }
            compose.waitUntil(60000) { !viewModel.state.value.isLoading }
            assertTrue("Voice discovery failed: ${viewModel.state.value.errorMessage}", viewModel.state.value.errorMessage == null)
            val voice =
                viewModel.state.value.voices
                    .first { it.provider == "google" && it.name == "Kore" }
            compose.runOnIdle { viewModel.onAction(SpeechAction.SelectVoice(voice.id)) }
            compose.onNodeWithText("Text to speak").performTextInput("The little blue robot welcomes you to Gaia.")
            compose.onNodeWithText("Delivery instructions (optional)").performTextInput("Speak warmly and clearly.")
            for ((index, name) in listOf("Gemini 3.8 Flash-Lite TTS", "Gemini 3.8 Flash TTS").withIndex()) {
                compose.onNodeWithTag("choice-picker-Speech model").performScrollTo().performClick()
                compose.onNodeWithText(name).performClick()
                compose.onNodeWithText("Generate and play").performScrollTo().performClick()
                compose.waitUntil(130000) { !viewModel.state.value.isGenerating }
                assertTrue(
                    viewModel.state.value.errorMessage
                        .orEmpty(),
                    viewModel.state.value.errorMessage == null,
                )
                assertEquals(index + 1, viewModel.state.value.clips.size)
                val clip =
                    viewModel.state.value.clips
                        .first()
                assertEquals("audio/wav", clip.mimeType)
                assertTrue(clip.fileName.endsWith(".wav"))
                compose.onNodeWithText("Stop playback").performScrollTo().performClick()
                runBlocking {
                    repository.play(clip.id)
                    repository.stop()
                    val exported = repository.export(clip.id)
                    val uri = Uri.parse(exported.exportUri)
                    assertTrue(real.contentResolver.getType(uri) in setOf("audio/x-wav", "audio/wav"))
                    val bytes = real.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    assertEquals("RIFF", bytes.take(4).toByteArray().decodeToString())
                    assertEquals("WAVE", bytes.copyOfRange(8, 12).decodeToString())
                    assertEquals(index + 1, repository.clips().size)
                }
                compose.runOnIdle { dark.value = true }
            }
        } finally {
            runBlocking { repository.stop() }
            exportScope.cancel()
            instrumentation.runOnMainSync { store.clear() }
            client.dispatcher.cancelAll()
            client.connectionPool.evictAll()
            // Request-owned fixture directories only. The retained account/files are never read or cleared.
            check(files.name == id && cache.name == id)
            files.deleteRecursively()
            cache.deleteRecursively()
        }
    }
}
