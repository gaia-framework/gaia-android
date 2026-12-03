package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewAction
import com.gaiaframework.gaia.core.domain.voice.VoiceReviewState
import com.gaiaframework.gaia.core.model.VoiceSessionState
import com.gaiaframework.gaia.core.ui.GaiaIconButton
import com.gaiaframework.gaia.core.ui.voice.LiveVoicePanel

/** A bounded, scrollable history surface; the caller retains media and review ownership. */
@Composable
fun VoiceHistoryDialog(
    session: VoiceSessionState,
    review: VoiceReviewState,
    onReview: (VoiceReviewAction) -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(
            modifier =
                Modifier
                    .padding(16.dp)
                    .widthIn(max = 720.dp)
                    .fillMaxWidth()
                    .fillMaxHeight(0.9f)
                    .imePadding(),
            shape = MaterialTheme.shapes.extraLarge,
        ) {
            Column(Modifier.testTag("voice.history.dialog").semantics { paneTitle = "Call details" }) {
                Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        stringResource(R.string.gaia_chats_call_details),
                        Modifier.weight(1f).semantics {
                            heading()
                        },
                        style = MaterialTheme.typography.titleLarge,
                    )
                    GaiaIconButton(stringResource(R.string.gaia_chats_close_call_details), Icons.Outlined.Close, onDismiss)
                }
                HorizontalDivider()
                if (session.sessionId == null && session.error == null) {
                    Text(stringResource(R.string.gaia_chats_loading_recordings_and_tasks), Modifier.padding(16.dp))
                }
                LiveVoicePanel(session, review, {}, onReview, Modifier.weight(1f).padding(16.dp), scrollContent = true)
            }
        }
    }
}
