package com.gaiaframework.gaia.feature.devices

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.ui.GaiaExpandableTextField

@Composable
internal fun RuleCameraEffectFields(
    form: DeviceRuleEffectEditor,
    capabilities: RuleEffectCapabilities,
    enabled: Boolean,
    change: (DeviceRuleEffectEditor) -> Unit,
) {
    RuleEffectTargetFields(form, capabilities, enabled, change)
    RuleChoice(
        stringResource(R.string.rule_camera_operation),
        form.operation,
        listOf(
            "start_stream" to stringResource(R.string.camera_start),
            "start_recording" to stringResource(R.string.camera_record),
            "analyze_stream" to stringResource(R.string.camera_analyze),
        ),
        enabled,
    ) { change(form.copy(operation = it)) }
    val sources = capabilities.sources(form)
    RuleChoice(stringResource(R.string.camera_source), form.sourceId, sources.map { it.sourceId to (it.label ?: it.sourceId) }, enabled) {
        change(form.copy(sourceId = it, profileId = ""))
    }
    val profiles =
        sources
            .firstOrNull { it.sourceId == form.sourceId }
            ?.profiles
            .orEmpty()
            .filter { it.kind == "video" }
    RuleChoice(
        stringResource(R.string.camera_quality),
        form.profileId,
        profiles.map {
            it.id to it.id
        },
        enabled,
    ) { change(form.copy(profileId = it)) }
    if (sources.isEmpty()) Text(stringResource(R.string.rule_camera_unavailable))
    RuleNumber(stringResource(R.string.rule_camera_maximum), form.maximumSeconds, enabled) { change(form.copy(maximumSeconds = it)) }
    if (form.operation == "analyze_stream") {
        GaiaExpandableTextField(
            form.prompt,
            { change(form.copy(prompt = it)) },
            stringResource(R.string.camera_analysis_prompt),
            enabled = enabled,
        )
        RuleChoice(stringResource(R.string.camera_frames), form.frameCount, (1..5).map { it.toString() to it.toString() }, enabled) {
            change(form.copy(frameCount = it))
        }
        RuleEffectSwitch(
            stringResource(R.string.camera_retain_evidence),
            form.retainEvidence,
            enabled,
        ) { change(form.copy(retainEvidence = it)) }
    }
}
