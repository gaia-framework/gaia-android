package com.gaiaframework.gaia.core.ui.voice

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.model.VoiceModel
import com.gaiaframework.gaia.core.ui.GaiaChoice
import com.gaiaframework.gaia.core.ui.GaiaChoicePicker
import com.gaiaframework.gaia.core.ui.R

@Composable
fun CallVoicePicker(
    model: VoiceModel?,
    selected: String,
    onSelect: (String) -> Unit,
) {
    val choices =
        remember(model?.voices) {
            val voices = model?.voices.orEmpty()

            voices.distinctBy { it.id }.map { voice ->
                val detail =
                    if (voices.size > 30) {
                        listOfNotNull(voice.type, voice.tone).filter(String::isNotBlank).joinToString(" · ")
                    } else {
                        ""
                    }

                GaiaChoice(voice.id, voice.displayName, detail)
            }
        }

    GaiaChoicePicker(stringResource(R.string.gaia_call_voice), selected, choices, onSelect = onSelect)
}

@Composable
fun LiveDelegationPicker(
    model: VoiceModel?,
    selected: String?,
    onSelect: (String?) -> Unit,
) {
    if (model?.isLive != true || model.delegationModes.size < 2) return

    GaiaChoicePicker(
        label = stringResource(R.string.gaia_live_tool_handling),
        selected = model.resolveDelegationMode(selected).orEmpty(),
        choices =
            listOf(
                GaiaChoice("", stringResource(R.string.gaia_live_tool_default)),
                GaiaChoice("client", stringResource(R.string.gaia_live_tool_client)),
                GaiaChoice("responses", stringResource(R.string.gaia_live_tool_responses)),
            ),
    ) { onSelect(it.takeIf(String::isNotEmpty)) }
}
