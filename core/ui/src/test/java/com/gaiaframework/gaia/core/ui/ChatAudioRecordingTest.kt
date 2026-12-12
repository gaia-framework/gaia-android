package com.gaiaframework.gaia.core.ui

import android.media.MediaRecorder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.RandomAccessFile

class ChatAudioRecordingTest {
    @get:Rule val temp = TemporaryFolder()
    private val recorder = mockk<MediaRecorder>(relaxed = true)

    @Test fun discardClosesOutputAndReleasesCaptureExactlyOnce() {
        val file = RandomAccessFile(temp.newFile(), "rw")
        val capture = ChatAudioRecording(recorder, file, 1L)
        capture.close()
        capture.close()
        assertFalse(file.fd.valid())
        verify(exactly = 1) { recorder.release() }
        verify(exactly = 0) { recorder.stop() }
    }

    @Test fun attachReturnsTheFinalizedBytesAndClosesOutput() {
        val file = RandomAccessFile(temp.newFile(), "rw")
        val bytes = byteArrayOf(1, 2, 3)
        file.write(bytes)
        val capture = ChatAudioRecording(recorder, file, 1L)
        val clip = capture.finish()
        capture.close()
        assertEquals("audio/mp4", clip.mime)
        assertArrayEquals(bytes, clip.bytes)
        assertFalse(file.fd.valid())
        verify(exactly = 1) { recorder.stop() }
        verify(exactly = 1) { recorder.release() }
    }

    @Test fun failedStopDiscardsOutputAndReleasesCapture() {
        val file = RandomAccessFile(temp.newFile(), "rw")
        val capture = ChatAudioRecording(recorder, file, 1L)
        every { recorder.stop() } throws IllegalStateException()
        assertTrue(runCatching { capture.finish() }.isFailure)
        assertFalse(file.fd.valid())
        verify(exactly = 1) { recorder.release() }
    }
}
