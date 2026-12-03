package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.data.proto.GaiaState
import com.gaiaframework.gaia.core.model.AppSettings

internal fun GaiaState.withSettings(settings: AppSettings): GaiaState =
    toBuilder()
        .setDefaultModel(settings.model)
        .setDefaultVoice(settings.voice)
        .setDefaultInstructions(settings.instructions)
        .setRealtimeProvider(settings.realtimeProvider)
        .setRealtimeModel(settings.realtimeModel)
        .setRealtimeVoice(settings.realtimeVoice)
        .setShowReasoning(settings.showReasoning)
        .setShowIntermediateMessages(settings.showIntermediateMessages)
        .setShowToolInvocations(settings.showToolInvocations)
        .setHideRunStatusAndDuration(!settings.showRunStatusAndDuration)
        .setDisableProviderStreaming(!settings.providerStreamingEnabled)
        .clearSelectedToolFunctions()
        .addAllSelectedToolFunctions(settings.selectedToolFunctions.filter(String::isNotBlank).distinct())
        .clearReasoningEffortsByModel()
        .putAllReasoningEffortsByModel(settings.reasoningEffortsByModel)
        .setPushNotificationsEnabled(settings.pushNotificationsEnabled)
        .setSettingsInitialized(true)
        .setSchemaVersion(2)
        .build()

internal fun GaiaState.toAppSettings(): AppSettings {
    if (!settingsInitialized) return AppSettings()
    return AppSettings(
        model = defaultModel,
        voice = defaultVoice,
        instructions = defaultInstructions,
        realtimeProvider = realtimeProvider,
        realtimeModel = realtimeModel,
        realtimeVoice = realtimeVoice,
        showReasoning = showReasoning,
        showIntermediateMessages = showIntermediateMessages,
        showToolInvocations = showToolInvocations,
        showRunStatusAndDuration = !hideRunStatusAndDuration,
        providerStreamingEnabled = !disableProviderStreaming,
        selectedToolFunctions = selectedToolFunctionsList,
        reasoningEffortsByModel = reasoningEffortsByModelMap,
        pushNotificationsEnabled = pushNotificationsEnabled,
    )
}
