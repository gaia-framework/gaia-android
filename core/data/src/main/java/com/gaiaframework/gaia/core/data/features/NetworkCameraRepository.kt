package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.domain.features.CameraRepository
import com.gaiaframework.gaia.core.model.CameraAnalysisRequest
import com.gaiaframework.gaia.core.model.CameraStartRequest
import com.gaiaframework.gaia.core.network.CameraApi
import com.gaiaframework.gaia.core.network.dto.CameraAnalysisRequestDto
import com.gaiaframework.gaia.core.network.dto.CameraRecordingRequestDto
import com.gaiaframework.gaia.core.network.dto.CameraStartRequestDto
import javax.inject.Inject

class NetworkCameraRepository
    @Inject
    constructor(
        private val api: CameraApi,
    ) : CameraRepository {
        override suspend fun capabilities() = api.capabilities().model()

        override suspend fun sessions() = api.sessions().sessions.map { it.model() }

        override suspend fun session(id: String) = api.session(id).model()

        override suspend fun start(request: CameraStartRequest) =
            api
                .start(
                    CameraStartRequestDto(
                        request.deviceId,
                        request.sourceId,
                        request.profileId,
                        request.idempotencyKey,
                        request.maximumSeconds,
                    ),
                ).model()

        override suspend fun stop(id: String) = api.stop(id).model()

        override suspend fun viewer(id: String) = api.viewer(id).model()

        override suspend fun snapshot(id: String) = api.snapshot(id).model()

        override suspend fun startRecording(
            id: String,
            durationSeconds: Int,
        ) = api.startRecording(id, CameraRecordingRequestDto(durationSeconds)).model()

        override suspend fun recordings(id: String) = api.recordings(id).recordings.map { it.model() }

        override suspend fun stopRecording(id: String) = api.stopRecording(id).model()

        override suspend fun analyze(
            id: String,
            request: CameraAnalysisRequest,
        ) = api.analyze(id, CameraAnalysisRequestDto(request.prompt, request.frameCount, request.retainEvidence)).model()

        override suspend fun analyses(id: String) = api.analyses(id).analyses.map { it.model() }
    }
