package com.gaiaframework.gaia

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.data.companion.NetworkCompanionService
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.features.UserEventRepository
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.model.deletedConversationId
import com.gaiaframework.gaia.core.ui.companion.CompanionController
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.launch
import javax.inject.Inject

@HiltViewModel
internal class CompanionViewModel
    @Inject
    constructor(
        service: NetworkCompanionService,
        voice: VoiceSessions,
        runs: RunRepository,
        userEvents: UserEventRepository,
    ) : ViewModel() {
        val controller = CompanionController(service, voice, runs::run, viewModelScope)

        init {
            viewModelScope.launch {
                userEvents.events.collect { it.deletedConversationId?.let(controller::forgetConversation) }
            }
        }

        override fun onCleared() = controller.release()
    }
