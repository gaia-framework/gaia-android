package com.gaiaframework.gaia.feature.chats

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.ui.GaiaDialogContent
import java.text.DateFormat
import java.util.Date

@Composable
internal fun VoiceCallHistoryDialog(
    viewModel: ChatsViewModel,
    close: () -> Unit,
) {
    val state by viewModel.callHistoryState.collectAsStateWithLifecycle()
    LaunchedEffect(viewModel) { viewModel.loadCallHistory(false) }
    AlertDialog(onDismissRequest = close, title = { Text(stringResource(R.string.gaia_chats_call_history)) }, text = {
        GaiaDialogContent {
            state.error?.let { Text(it) }
            TextButton(enabled = !state.loading, onClick = {
                viewModel.loadCallHistory(false)
            }) { Text(stringResource(R.string.gaia_chats_refresh_calls)) }
            if (state.loading) Text(stringResource(R.string.gaia_chats_loading_calls))
            if (!state.loading && state.calls.isEmpty()) Text(stringResource(R.string.gaia_chats_no_saved_live_calls_in_this_conversation))
            for (call in state.calls) {
                TextButton(onClick = {
                    close()
                    viewModel.openCallHistory(call.sessionId)
                }) {
                    Text(
                        stringResource(
                            R.string.gaia_chats_value_value,
                            DateFormat.getDateTimeInstance().format(Date(call.startedAt)),
                            call.status,
                        ),
                    )
                }
            }

            if (state.nextCursor != null) {
                TextButton(enabled = !state.loading, onClick = {
                    viewModel.loadCallHistory(true)
                }) { Text(stringResource(R.string.gaia_chats_older_calls)) }
            }
        }
    }, confirmButton = { TextButton(onClick = close) { Text(stringResource(R.string.gaia_chats_close)) } })
}
