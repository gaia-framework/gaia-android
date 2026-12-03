package com.gaiaframework.gaia.feature.devices

sealed interface CameraAction {
    sealed interface Local : CameraAction

    sealed interface Write : CameraAction

    sealed interface SessionWrite : Write

    sealed interface RecordingWrite : Write

    data class Enter(
        val deviceId: String?,
    ) : Local

    data class Edit(
        val form: CameraStartForm,
    ) : Local

    data class Select(
        val id: String,
    ) : Local

    data object Back : Local

    data object Resume : Local

    data object Pause : Local

    data object Refresh : CameraAction

    data object Start : SessionWrite

    data class RequestStop(
        val id: String,
    ) : Local

    data object DismissStop : Local

    data object ConfirmStop : SessionWrite

    data object Watch : SessionWrite

    data object Snapshot : SessionWrite

    data object CloseViewer : Local

    data object ViewerFailed : Local

    data class RecordingDuration(
        val value: String,
    ) : Local

    data object Record : RecordingWrite

    data class FinishRecording(
        val id: String,
    ) : RecordingWrite

    data object OpenAnalysis : Local

    data class EditAnalysis(
        val form: CameraAnalysisForm,
    ) : Local

    data object DismissAnalysis : Local

    data object Analyze : Write
}
