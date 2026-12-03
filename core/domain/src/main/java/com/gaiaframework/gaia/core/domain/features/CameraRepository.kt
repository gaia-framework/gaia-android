package com.gaiaframework.gaia.core.domain.features

import com.gaiaframework.gaia.core.model.CameraAnalysis
import com.gaiaframework.gaia.core.model.CameraAnalysisRequest
import com.gaiaframework.gaia.core.model.CameraCapabilities
import com.gaiaframework.gaia.core.model.CameraRecording
import com.gaiaframework.gaia.core.model.CameraSession
import com.gaiaframework.gaia.core.model.CameraSnapshot
import com.gaiaframework.gaia.core.model.CameraStartRequest
import com.gaiaframework.gaia.core.model.CameraViewerGrant

interface CameraRepository {
    suspend fun capabilities(): CameraCapabilities

    suspend fun sessions(): List<CameraSession>

    suspend fun session(id: String): CameraSession

    suspend fun start(request: CameraStartRequest): CameraSession

    suspend fun stop(id: String): CameraSession

    suspend fun viewer(id: String): CameraViewerGrant

    suspend fun snapshot(id: String): CameraSnapshot

    suspend fun startRecording(
        id: String,
        durationSeconds: Int,
    ): CameraRecording

    suspend fun recordings(id: String): List<CameraRecording>

    suspend fun stopRecording(id: String): CameraRecording

    suspend fun analyze(
        id: String,
        request: CameraAnalysisRequest,
    ): CameraAnalysis

    suspend fun analyses(id: String): List<CameraAnalysis>
}
