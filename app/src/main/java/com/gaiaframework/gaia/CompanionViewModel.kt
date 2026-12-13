package com.gaiaframework.gaia

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.gaiaframework.gaia.core.data.companion.NetworkCompanionService
import com.gaiaframework.gaia.core.domain.chat.RunRepository
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.ui.companion.CompanionController
import dagger.hilt.android.lifecycle.HiltViewModel
import javax.inject.Inject

@HiltViewModel
internal class CompanionViewModel
    @Inject
    constructor(
        service: NetworkCompanionService,
        voice: VoiceSessions,
        runs: RunRepository,
    ) : ViewModel() {
        val controller = CompanionController(service, voice, runs.started, runs::run, viewModelScope)

        override fun onCleared() = controller.release()
    }
