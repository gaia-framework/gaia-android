package com.gaiaframework.gaia.core.data.features

import com.gaiaframework.gaia.core.data.proto.GaiaState
import com.gaiaframework.gaia.core.model.AppSettings
import com.gaiaframework.gaia.core.model.InteractiveMode
import com.gaiaframework.gaia.core.model.PresentationTool

internal fun GaiaState.withSettings(
    settings: AppSettings,
    scope: String = "",
): GaiaState =
    toBuilder()
        .setInteractiveMode(settings.interactiveMode.name)
        .setInteractiveScope(scope)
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
        .addAllSelectedToolFunctions(
            settings.selectedToolFunctions
                .filter(String::isNotBlank)
                .filterNot(PresentationTool::reserved)
                .distinct(),
        ).clearReasoningEffortsByModel()
        .putAllReasoningEffortsByModel(settings.reasoningEffortsByModel)
        .setPushNotificationsEnabled(settings.pushNotificationsEnabled)
        .setSettingsInitialized(true)
        .setSchemaVersion(2)
        .build()

internal fun GaiaState.toAppSettings(scope: String = ""): AppSettings {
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
        selectedToolFunctions = selectedToolFunctionsList.filterNot(PresentationTool::reserved),
        interactiveMode =
            InteractiveMode.entries.firstOrNull {
                scope.isNotBlank() && scope == interactiveScope && it.name == interactiveMode
            } ?: InteractiveMode.Off,
        reasoningEffortsByModel = reasoningEffortsByModelMap,
        pushNotificationsEnabled = pushNotificationsEnabled,
    )
}
