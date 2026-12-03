package com.gaiaframework.gaia.core.realtime.camera

import android.content.Context
import com.gaiaframework.gaia.core.domain.voice.VoiceSessions
import com.gaiaframework.gaia.core.model.EnvironmentConfiguration
import kotlinx.coroutines.CoroutineScope
import javax.inject.Inject

class CameraViewerFactory
    @Inject
    constructor(
        private val configuration: EnvironmentConfiguration,
        private val voice: VoiceSessions,
    ) {
        fun create(
            context: Context,
            scope: CoroutineScope,
            callbacks: CameraViewerCallbacks,
        ): AndroidCameraViewer = AndroidCameraViewer(context, scope, callbacks, configuration.name == "development", voice)
    }

data class CameraViewerCallbacks(
    val ready: (Boolean) -> Unit,
    val failed: () -> Unit,
    val muted: (Boolean) -> Unit = {},
)
