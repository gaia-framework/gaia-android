package com.gaiaframework.gaia.feature.chats

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard

/** A durable parent can own children without ever producing an assistant result message. */
@Composable
internal fun UnanchoredSubagentActivity(
    state: ChatsUiState,
    parentRunId: String,
    onOpenLink: (String) -> Unit,
    model: SubagentsViewModel? = null,
) {
    val conversation = state.selectedConversationId ?: return
    GaiaCard(Modifier.fillMaxWidth().padding(top = 4.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text("GAIA task activity", style = MaterialTheme.typography.labelLarge)
            SubagentsLauncher(
                conversation,
                parentRunId,
                onOpenLink,
                viewModel = model,
                displayState = state,
                observeWhenClosed = false,
            )
        }
    }
}
