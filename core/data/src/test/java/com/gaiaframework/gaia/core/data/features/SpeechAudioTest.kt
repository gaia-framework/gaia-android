package com.gaiaframework.gaia.core.data.features

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.IOException
import java.nio.file.Files

class SpeechAudioTest {
    @Test
    fun `speech deletion can be retried and does not silently succeed while the file exists`() {
        val folder = Files.createTempDirectory("clip-delete").toFile()
        try {
            val child = File(folder, "clip").apply { writeText("fixture") }
            val failed = runCatching { removeSpeechClip(folder) }.exceptionOrNull()
            assertTrue(failed is IOException)
            assertTrue(child.exists())
            removeSpeechClip(child)
            removeSpeechClip(child)
            assertFalse(child.exists())
        } finally {
            folder.deleteRecursively()
        }
    }

    @Test
    fun `persistence failure removes the unreferenced audio file`() =
        runBlocking {
            withTemporaryClip { file ->
                val failure = runCatching { commitSpeechFile(file, byteArrayOf(1)) { throw IOException("fixture persistence failure") } }
                assertTrue(failure.exceptionOrNull() is IOException)
                assertFalse(file.exists())
            }
        }

    @Test
    fun `successful persistence keeps original audio bytes`() =
        runBlocking {
            withTemporaryClip { file ->
                assertEquals("saved", commitSpeechFile(file, byteArrayOf(1, 2, 3)) { "saved" })
                assertArrayEquals(byteArrayOf(1, 2, 3), file.readBytes())
            }
        }

    @Test
    fun `cancellation during persistence completes durable state but prevents late playback`() =
        runBlocking {
            withTemporaryClip { file ->
                val entered = CompletableDeferred<Unit>()
                val release = CompletableDeferred<Unit>()
                var committed = false
                var continuedToPlayback = false
                val task =
                    launch {
                        commitSpeechFile(file, byteArrayOf(1)) {
                            entered.complete(Unit)
                            release.await()
                            committed = true
                        }
                        continuedToPlayback = true
                    }
                entered.await()
                task.cancel()
                release.complete(Unit)
                task.join()
                assertTrue(committed)
                assertTrue(file.exists())
                assertFalse(continuedToPlayback)
            }
        }

    @Test
    fun `WAV bytes override incorrect legacy MP3 metadata`() =
        runBlocking {
            val bytes = ByteArray(48)
            "RIFF".toByteArray().copyInto(bytes)
            "WAVE".toByteArray().copyInto(bytes, 8)
            val result = readSpeechAudio(bytes.toResponseBody("audio/mpeg".toMediaType()))
            assertEquals("audio/wav", result.mimeType)
            assertEquals("wav", result.extension)
            assertArrayEquals(bytes, result.bytes)
        }

    @Test
    fun `tagless MP3 remains MP3 and unknown binary remains binary`() {
        assertEquals("mp3", speechAudio(byteArrayOf(0xff.toByte(), 0xfb.toByte(), 0x90.toByte())).extension)
        assertEquals("application/octet-stream", speechAudio(byteArrayOf(1, 2, 3)).mimeType)
    }

    @Test(expected = IllegalStateException::class)
    fun `empty responses fail instead of creating a clip`() =
        runBlocking {
            readSpeechAudio(byteArrayOf().toResponseBody())
            Unit
        }

    @Test(expected = IllegalStateException::class)
    fun `oversized responses fail before persistence`() =
        runBlocking {
            readSpeechAudio(ByteArray(32 * 1024 * 1024 + 1).toResponseBody())
            Unit
        }

    private suspend fun withTemporaryClip(block: suspend (File) -> Unit) {
        val directory = Files.createTempDirectory("gaia-tts-commit-").toFile()
        try {
            block(File(directory, "clip.wav"))
        } finally {
            directory.deleteRecursively()
        }
    }
}
