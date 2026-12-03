package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.model.CameraAnalysis
import com.gaiaframework.gaia.core.model.CameraCapabilities
import com.gaiaframework.gaia.core.model.CameraProfile
import com.gaiaframework.gaia.core.model.CameraRecording
import com.gaiaframework.gaia.core.model.CameraSession
import com.gaiaframework.gaia.core.model.CameraSnapshot
import com.gaiaframework.gaia.core.model.CameraSource
import com.gaiaframework.gaia.core.model.CameraViewerGrant
import com.gaiaframework.gaia.core.network.dto.CameraAnalysisDto
import com.gaiaframework.gaia.core.network.dto.CameraCapabilitiesDto
import com.gaiaframework.gaia.core.network.dto.CameraProfileDto
import com.gaiaframework.gaia.core.network.dto.CameraRecordingDto
import com.gaiaframework.gaia.core.network.dto.CameraSessionDto
import com.gaiaframework.gaia.core.network.dto.CameraSnapshotDto
import com.gaiaframework.gaia.core.network.dto.CameraSourceDto
import com.gaiaframework.gaia.core.network.dto.CameraViewerGrantDto

internal fun CameraCapabilitiesDto.model() = CameraCapabilities(enabled, ready, visionEnabled, reason)

internal fun CameraSessionDto.model() =
    CameraSession(
        id,
        deviceId,
        sourceId,
        profileId,
        state,
        revision,
        leaseExpiresAt,
        maximumEndsAt,
        createdAt,
        updatedAt,
        failureCode,
    )

internal fun CameraRecordingDto.model() =
    CameraRecording(id, sessionId, state, revision, interrupted, createdAt, updatedAt, mediaId, failureCode)

internal fun CameraAnalysisDto.model() =
    CameraAnalysis(
        id,
        sessionId,
        state,
        prompt,
        frameCount,
        retainEvidence,
        createdAt,
        updatedAt,
        conversationId,
        runId,
        failureCode,
    )

internal fun CameraSnapshotDto.model() = CameraSnapshot(mediaId, mimeType, fileSize, width, height)

internal fun CameraViewerGrantDto.model() = CameraViewerGrant(websocketUrl, token, expiresAt)

internal fun CameraSourceDto.model() = CameraSource(sourceId, label, kinds, profiles.map { it.model() }, publisherModes, interactive)

private fun CameraProfileDto.model() = CameraProfile(id, kind, codec, width, height, framesPerSecond, bitrateBps, sampleRate, channels)
