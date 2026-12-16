package com.gaiaframework.gaia.core.data.chat

import com.gaiaframework.gaia.core.model.ChatUploadSource
import com.gaiaframework.gaia.core.network.ChatUploadApi
import com.gaiaframework.gaia.core.network.dto.ChatUploadSessionDto
import com.gaiaframework.gaia.core.network.dto.MediaDto
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class ResumableChatUploadTest {
    private val api = mockk<ChatUploadApi>()
    private val uploads = NetworkChatMediaUploads(api)

    @Test fun musicReferenceResumesMissingPartsAndKeepsTheServerMediaRecord() =
        runTest {
            val source = ChatUploadSource("trio.wav", 6, "audio/wav") { "abcdef".byteInputStream() }
            val saved =
                MediaDto(
                    "instrumental",
                    "audio",
                    "audio/wav",
                    "trio.wav",
                    "",
                    "",
                    fileSize = 6,
                    origin = "uploaded",
                    status = "ready",
                    createdAt = "now",
                    updatedAt = "now",
                )
            coEvery {
                api.beginUpload(match { it.mimeType == "audio/wav" && it.size == 6L && it.partHashes.size == 2 })
            } returns ChatUploadSessionDto("upload", listOf(1))
            coEvery { api.uploadPart("upload", 1, any()) } returns Unit
            coEvery { api.completeUpload("upload", any()) } returns saved
            val receipt = ResumableChatUpload(api, source, 6, 3) {}.saveMedia()
            assertEquals(saved, receipt)
            coVerify(exactly = 0) { api.uploadPart("upload", 0, any()) }
            coVerify(exactly = 1) { api.completeUpload(any(), any()) }
        }

    @Test fun aMalformedManifestOrChangingSourceNeverCompletes() =
        runTest {
            val source = ChatUploadSource("clip.mp4", 3) { "abc".byteInputStream() }
            coEvery { api.beginUpload(any()) } returns ChatUploadSessionDto("upload", listOf(1))
            assertTrue(runCatching { uploads.uploadParts(source, 3, 3) {} }.isFailure)

            var reads = 0
            val changed = ChatUploadSource("clip.mp4", 3) { (if (reads++ == 0) "abc" else "xyz").byteInputStream() }
            coEvery { api.beginUpload(any()) } returns ChatUploadSessionDto("upload", listOf(0))
            assertTrue(runCatching { uploads.uploadParts(changed, 3, 3) {} }.isFailure)
            assertEquals(2, reads)
            coVerify(exactly = 0) { api.uploadPart(any(), any(), any()) }
            coVerify(exactly = 0) { api.completeUpload(any(), any()) }
        }

    @Test fun invalidSizeOrPartBudgetFailsBeforeRequestingASession() =
        runTest {
            val never = ChatUploadSource("clip.mp4", 20) { error("Must not open this file") }
            val short = ChatUploadSource("clip.mp4", 10) { "abc".byteInputStream() }
            val unknown = ChatUploadSource("clip.mp4", null) { "abcdefghijk".byteInputStream() }
            listOf(never, short, unknown).forEach { source ->
                assertTrue(runCatching { uploads.uploadParts(source, 10, 2) {} }.isFailure)
            }
            assertTrue(runCatching { uploads.uploadParts(never, 30, Int.MAX_VALUE) {} }.isFailure)
            coVerify(exactly = 0) { api.beginUpload(any()) }
        }

    @Test fun cancellationStopsBeforeSendingTheNextPartAndNeverCompletes() =
        runTest {
            val source = ChatUploadSource("clip.mp4", 6) { "abcdef".byteInputStream() }
            coEvery { api.beginUpload(any()) } returns ChatUploadSessionDto("upload", listOf(0, 1))
            coEvery { api.uploadPart("upload", 0, any()) } throws CancellationException("Cancel")
            val result = runCatching { uploads.uploadParts(source, 6, 3) {} }
            assertTrue(result.exceptionOrNull() is CancellationException)
            coVerify(exactly = 0) { api.uploadPart("upload", 1, any()) }
            coVerify(exactly = 0) { api.completeUpload(any(), any()) }
        }
}
