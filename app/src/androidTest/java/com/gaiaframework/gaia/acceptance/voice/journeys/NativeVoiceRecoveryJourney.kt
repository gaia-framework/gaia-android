package com.gaiaframework.gaia

import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue

/** Disconnect only the disposable proxy; execute no approvals or tools outside native application actions. */
internal class NativeVoiceRecoveryJourney(
    private val compose: ComposeContentTestRule,
    private val fixture: NativeVoiceLiveFixture,
    private val bridge: String,
) {
    fun verify() {
        val before = fixture.viewModel.sessionState.value

        assertTrue(before.muted)

        val id = checkNotNull(before.sessionId)
        val held =
            fixture.presentedReview.value.tasks
                .single { it.pendingApproval != null }
        val approval = checkNotNull(held.pendingApproval).approvalRequestId
        val epoch = runBlocking { fixture.voices.session(id).epoch }
        val roomLoss = InstrumentationRegistry.getArguments().getString("nativeVoiceRoomLoss") == "true"

        notify(if (roomLoss) "room-loss" else "disconnect", id)
        compose.waitUntil(45_000) {
            val state = fixture.viewModel.sessionState.value
            state.connection == VoiceConnectionState.ACTIVE && state.restoredContext
        }

        val after = fixture.viewModel.sessionState.value

        assertEquals(id, after.sessionId)
        assertTrue(after.muted)

        val saved = runBlocking { fixture.voices.session(id) }
        // Same-call opt-in is retained by GAIA. Recovery must report it, never resend the command.

        compose.waitUntil(10_000) { fixture.viewModel.sessionState.value.recordingActive == before.recordingActive }

        assertEquals(epoch + 1, saved.epoch)

        if (roomLoss) notify("room-recovered", id)

        compose.waitUntil(10_000) {
            fixture.presentedReview.value.tasks.any {
                it.run.id == held.run.id &&
                    it.pendingApproval?.approvalRequestId == approval
            }
        }
    }

    private fun notify(
        path: String,
        sessionId: String,
    ) = runBlocking {
        withContext(Dispatchers.IO) {
            fixture.connection.bare
                .newCall(
                    Request
                        .Builder()
                        .url("$bridge/$path")
                        .post(JSONObject().put("sessionId", sessionId).toString().toRequestBody("application/json".toMediaType()))
                        .build(),
                ).execute()
                .use {
                    check(it.code == 204)
                }
        }
    }
}
