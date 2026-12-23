package com.gaiaframework.gaia.feature.chats

import com.gaiaframework.gaia.core.model.TeamChoice

internal val ChatsUiState.effectiveTeam: TeamChoice?
    get() = if (delegationEnabled != null) agentTeam else assistants.firstOrNull { it.id == selectedAssistantId }?.agentTeam
