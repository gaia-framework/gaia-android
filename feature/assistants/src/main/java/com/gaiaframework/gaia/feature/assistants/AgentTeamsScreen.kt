package com.gaiaframework.gaia.feature.assistants

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.gaiaframework.gaia.core.ui.TeamManager
import com.gaiaframework.gaia.core.ui.TeamOptions

@Composable
fun AgentTeamsScreen(model: AssistantsViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    TeamManager(
        TeamOptions(
            state.teams,
            state.items,
            true,
            null,
            !state.loading && !state.busy,
            models = state.catalog.chatModels,
            requestModels = { model.onAction(AssistantsAction.RetryCatalog) },
        ),
        refresh = { model.onAction(AssistantsAction.Refresh) },
        change = { model.onAction(AssistantsAction.ChangeTeam(it)) },
    )
}
