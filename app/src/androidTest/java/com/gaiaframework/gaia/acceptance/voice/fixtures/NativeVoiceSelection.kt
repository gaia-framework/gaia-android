package com.gaiaframework.gaia

import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.ComposeContentTestRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.test.platform.app.InstrumentationRegistry
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.feature.voice.VoiceAction
import com.gaiaframework.gaia.feature.voice.VoiceViewModel

/** Keep paid acceptance bound to the requested provider even when another deployment uses the same model. */
internal fun List<VoiceModel>.acceptanceLiveModel(): VoiceModel {
    val id = InstrumentationRegistry.getArguments().getString("nativeVoiceModelId") ?: "openai:gpt-live-1.1"
    return checkNotNull(singleOrNull { it.isLive && it.configured && it.id == id }) {
        "The requested Live model must be configured on the disposable backend."
    }
}

internal fun VoiceViewModel.selectAcceptanceLive(live: VoiceModel) {
    onAction(VoiceAction.SelectProvider(live.provider))
    onAction(VoiceAction.SelectModel(live.providerModel))
    check(state.value.model?.id == live.id)
}

internal fun ComposeContentTestRule.chooseLiveModel(
    model: VoiceViewModel,
    live: VoiceModel,
) {
    if (model.state.value.selectedProvider != live.provider) {
        selectVoiceChoice("Provider", live.provider)
    }
    val currentModel = checkNotNull(model.state.value.model)
    if (currentModel.id != live.id) {
        selectVoiceChoice("Model", live.providerModel)
    }
    check(checkNotNull(model.state.value.model).id == live.id)
    InstrumentationRegistry.getArguments().getString("nativeVoiceToolHandling")?.let { mode ->
        check(live.delegationModes.size > 1 && mode in live.delegationModes)
        selectVoiceChoice("Tool handling", mode)
        check(model.state.value.delegationMode == mode)
    }
}

private fun ComposeContentTestRule.selectVoiceChoice(
    label: String,
    id: String,
) {
    onNodeWithTag("choice-picker-$label").performScrollTo().performClick()
    onNodeWithTag("choice-list-$label").performScrollToNode(hasTestTag("choice-$id"))
    onNodeWithTag("choice-$id").performClick()
}
