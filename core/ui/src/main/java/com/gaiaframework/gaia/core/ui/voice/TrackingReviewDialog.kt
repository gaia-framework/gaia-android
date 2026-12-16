package com.gaiaframework.gaia.core.ui.voice

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.domain.voice.VoiceControlAction
import com.gaiaframework.gaia.core.model.VoiceConnectionState
import com.gaiaframework.gaia.core.model.VoiceSessionState

@Composable
fun TrackingReviewDialog(
    session: VoiceSessionState,
    conversationId: String? = session.conversationId,
    control: (VoiceControlAction) -> Unit,
) {
    val request = session.trackingReview ?: return
    if (conversationId.isNullOrBlank() || conversationId != session.conversationId) return
    if (session.live || session.connection != VoiceConnectionState.ACTIVE || request.submitting) return
    key(request.requestId) {
        AlertDialog(
            onDismissRequest = {},
            title = { Text("${request.command.replaceFirstChar(Char::uppercase)} tracking?") },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("This changes read-only monitoring for one assignment. It cannot approve a release or make external changes.")
                    if (request.command == "stop") Text("A stopped assignment cannot resume.", color = MaterialTheme.colorScheme.error)
                    Text("Assignment · Revision ${request.revision}", style = MaterialTheme.typography.labelLarge)
                    Text(request.assignmentId, fontFamily = FontFamily.Monospace)
                }
            },
            confirmButton = {
                Button({ control(VoiceControlAction.TrackingDecision(request.requestId, true)) }) { Text("Approve") }
            },
            dismissButton = {
                TextButton({ control(VoiceControlAction.TrackingDecision(request.requestId, false)) }) { Text("Reject") }
            },
        )
    }
}
