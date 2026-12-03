package com.gaiaframework.gaia

import android.content.ContextWrapper
import android.net.Uri
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.data.features.NetworkSpeechRepository
import com.gaiaframework.gaia.core.network.SpeechApi
import com.gaiaframework.gaia.core.network.dto.ModelCatalogDto
import com.gaiaframework.gaia.core.network.dto.SpeechPlatformListDto
import com.gaiaframework.gaia.core.network.dto.SynthesizeSpeechDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.UUID

/** No provider calls or retained account access. Suitable for API 26 and API 37. */
@RunWith(AndroidJUnit4::class)
class SpeechFormatCompatibilityTest {
    @Test
    fun nativePlaybackAndOriginalFileExportPreserveWaveAndTaglessMp3() =
        runBlocking {
            val instrumentation = InstrumentationRegistry.getInstrumentation()
            val real = instrumentation.targetContext
            // FileProvider caches one strategy per authority. Anchor it to the real
            // application roots before this fixture supplies isolated directories.
            androidx.core.content.FileProvider.getUriForFile(
                real,
                "${real.packageName}.files",
                File(real.filesDir, "speech/fixture-root.wav"),
            )
            val id = "tts-format-${UUID.randomUUID()}"
            val files = File(real.filesDir, "speech/$id").apply { check(mkdirs()) }
            val cache = File(real.cacheDir, "speech_exports/$id").apply { check(mkdirs()) }
            val context =
                object : ContextWrapper(real) {
                    override fun getApplicationContext() = this

                    override fun getFilesDir() = files

                    override fun getCacheDir() = cache
                }
            var audio = wave()
            val api =
                object : SpeechApi {
                    override suspend fun voices(): SpeechPlatformListDto = error("Not used")

                    override suspend fun models(): ModelCatalogDto = error("Not used")

                    override suspend fun synthesize(body: SynthesizeSpeechDto): okhttp3.ResponseBody {
                        assertEquals("  Synthetic fixture  ", body.text)
                        return audio.toResponseBody("application/octet-stream".toMediaType())
                    }
                }
            val exportScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
            val repository = NetworkSpeechRepository(context, api, exportScope)
            try {
                for ((extension, mime) in listOf("wav" to "audio/wav", "mp3" to "audio/mpeg")) {
                    if (extension == "mp3") {
                        audio =
                            instrumentation.context.assets
                                .open("tts/tone-no-id3.mp3")
                                .use { it.readBytes() }
                    }
                    val clip = repository.synthesize("  Synthetic fixture  ", "Kore", "google", null, null)
                    assertEquals(mime, clip.mimeType)
                    assertTrue(clip.fileName.endsWith(".$extension"))
                    repository.stop()
                    repository.play(clip.id)
                    repository.stop()
                    val exported = repository.export(clip.id)
                    val uri = Uri.parse(exported.exportUri)
                    val saved = real.contentResolver.openInputStream(uri)!!.use { it.readBytes() }
                    assertArrayEquals(audio, saved)
                    assertTrue(real.contentResolver.getType(uri) in setOf(mime, "audio/x-wav"))
                }
                assertEquals(2, repository.clips().size)
            } finally {
                repository.stop()
                exportScope.cancel()
                check(files.name == id && cache.name == id)
                files.deleteRecursively()
                cache.deleteRecursively()
            }
        }

    private fun wave(): ByteArray {
        val samples = ByteArray(3200)
        return ByteBuffer
            .allocate(44 + samples.size)
            .order(ByteOrder.LITTLE_ENDIAN)
            .apply {
                put("RIFF".toByteArray()).putInt(36 + samples.size).put("WAVEfmt ".toByteArray())
                putInt(16)
                    .putShort(1)
                    .putShort(1)
                    .putInt(16000)
                    .putInt(32000)
                    .putShort(2)
                    .putShort(16)
                put("data".toByteArray()).putInt(samples.size).put(samples)
            }.array()
    }
}
