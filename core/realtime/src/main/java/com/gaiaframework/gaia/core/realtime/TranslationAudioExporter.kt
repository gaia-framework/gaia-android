package com.gaiaframework.gaia.core.realtime

import android.content.Context
import androidx.core.content.FileProvider
import com.gaiaframework.gaia.core.model.MediaExport
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class TranslationAudioExporter @Inject constructor(
    @ApplicationContext private val context: Context,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    suspend fun export(pcm: ByteArray): MediaExport =
        withContext(Dispatchers.IO) {
            check(pcm.isNotEmpty()) { "No translated audio is available yet." }
            val directory = File(context.cacheDir, DIRECTORY).apply { mkdirs() }
            directory.listFiles()?.forEach(File::delete)
            val file = File(directory, "gaia-translation-${Instant.now().toEpochMilli()}.wav")
            try {
                file.outputStream().use { output ->
                    output.write(pcm16WavHeader(pcm.size))
                    output.write(pcm)
                }
            } finally {
                pcm.fill(0)
            }
            scope.launch {
                delay(EXPORT_LIFETIME_MILLIS)
                file.delete()
            }
            MediaExport(
                contentUri = FileProvider.getUriForFile(context, "${context.packageName}.files", file).toString(),
                fileName = file.name,
                mimeType = "audio/wav",
            )
        }

    private companion object {
        const val DIRECTORY = "translation_exports"
        const val EXPORT_LIFETIME_MILLIS = 10 * 60 * 1_000L
    }
}

internal fun pcm16WavHeader(pcmSize: Int): ByteArray =
    ByteBuffer.allocate(WAV_HEADER_BYTES).order(ByteOrder.LITTLE_ENDIAN).apply {
        put("RIFF".toByteArray(Charsets.US_ASCII))
        putInt(pcmSize + WAV_HEADER_BYTES - 8)
        put("WAVEfmt ".toByteArray(Charsets.US_ASCII))
        putInt(16)
        putShort(1)
        putShort(1)
        putInt(SAMPLE_RATE)
        putInt(SAMPLE_RATE * BYTES_PER_SAMPLE)
        putShort(BYTES_PER_SAMPLE.toShort())
        putShort(BITS_PER_SAMPLE.toShort())
        put("data".toByteArray(Charsets.US_ASCII))
        putInt(pcmSize)
    }.array()

private const val WAV_HEADER_BYTES = 44
private const val SAMPLE_RATE = 24_000
private const val BYTES_PER_SAMPLE = 2
private const val BITS_PER_SAMPLE = 16
