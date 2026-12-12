package com.gaiaframework.gaia.feature.tasks

import androidx.compose.runtime.MutableState

internal enum class StudioMode {
    Embedded,
    Fullscreen,
    Immersive,
    Inspecting,
    ;

    val immersive get() = this == Immersive || this == Inspecting

    fun back(): StudioMode =
        when (this) {
            Inspecting -> Immersive
            Immersive -> Fullscreen
            else -> Embedded
        }
}

internal class StudioSession(
    val mode: MutableState<StudioMode>,
    val connection: CanvasConnection,
) {
    fun stepChoice(
        groups: List<WorkflowGroup>,
        visual: GroupedDiagram,
        pick: (String) -> Unit,
        toggle: (WorkflowGroup) -> Unit,
    ): (String) -> Unit =
        { nodeId ->
            val group = groups.firstOrNull { it.id == visual.groupByCard[nodeId] }
            if (group == null) {
                if (mode.value.immersive && connection.port == null) mode.value = StudioMode.Inspecting
                pick(nodeId)
            } else {
                toggle(group)
            }
        }
}
