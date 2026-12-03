package com.gaiaframework.gaia.core.domain.voice

import com.gaiaframework.gaia.core.model.VoiceInputImage
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.mockk
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class VoiceImageInputTest {
    private val repository = mockk<VoiceRepository>()
    private val context = VoiceCallContext(repository, mockk(), mockk())
    private val images = listOf(VoiceInputImage("one", "data:one"), VoiceInputImage("two", "data:two"))

    @Test
    fun imageOnlyControlPreservesBothAttachments() =
        runTest {
            val sessions = mockk<VoiceSessions>(relaxed = true)
            sessions.control(VoiceControlAction.Text("   ", images))
            coVerify(exactly = 1) { sessions.sendInput("", images, emptyList()) }
        }

    @Test
    fun emptyControlDoesNotSubmitAnInput() =
        runTest {
            val sessions = mockk<VoiceSessions>(relaxed = true)
            sessions.control(VoiceControlAction.Text("   "))
            coVerify(exactly = 0) { sessions.sendInput(any(), any(), any()) }
        }

    @Test
    fun uploadOrderReturnsOnlyCanonicalMediaReferences() =
        runTest {
            coEvery { repository.uploadImage("session", "data:one") } returns "media-one"
            coEvery { repository.uploadImage("session", "data:two") } returns "media-two"
            assertEquals(listOf("media-one", "media-two"), context.uploadImages("session", images))
        }

    @Test
    fun aChangedCallStopsAnUploadBatchBeforeAnotherImageIsTransmitted() =
        runTest {
            val entered = CompletableDeferred<Unit>()
            val release = CompletableDeferred<Unit>()
            var current = true
            coEvery { repository.uploadImage("session", "data:one") } coAnswers {
                entered.complete(Unit)
                release.await()
                "obsolete-media"
            }

            val pending = async { runCatching { context.uploadImages("session", images) { check(current) } } }
            entered.await()
            current = false
            release.complete(Unit)

            assertTrue(pending.await().isFailure)
            coVerify(exactly = 0) { repository.uploadImage("session", "data:two") }
        }

    @Test
    fun excessiveImagesAreRejectedBeforeAnyUpload() =
        runTest {
            assertTrue(runCatching { context.uploadImages("session", List(5) { images.first() }) }.isFailure)
            coVerify(exactly = 0) { repository.uploadImage(any(), any()) }
        }
}
