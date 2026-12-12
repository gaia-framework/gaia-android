package com.gaiaframework.gaia.feature.tasks

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.CallSplit
import androidx.compose.material.icons.outlined.AccountTree
import androidx.compose.material.icons.outlined.Build
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.HowToReg
import androidx.compose.material.icons.outlined.Loop
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.SmartToy
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.outlined.Transform
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

@Composable
internal fun GraphCard(
    node: GraphNode,
    selected: Boolean,
    entry: Boolean,
    modifier: Modifier,
    actions: CanvasNodeActions,
) {
    val scheme = MaterialTheme.colorScheme
    val tint = nodeTint(node.kind, scheme.surface.luminance() < 0.5f)
    val shape = RoundedCornerShape(10.dp)
    Column(
        modifier
            .canvasNodeInput(node, LocalDensity.current.density, actions)
            .size(NODE_WIDTH.dp, NODE_HEIGHT.dp)
            .background(if (selected) scheme.secondaryContainer else scheme.surface, shape)
            .border(if (selected) 2.dp else 1.dp, if (selected) scheme.primary else scheme.outlineVariant, shape)
            .clickable(role = Role.Button) { actions.select(node.id) }
            .semantics { contentDescription = "Select step " + node.id }
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.Center,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            Icon(kindIcon(node.kind), null, Modifier.size(14.dp), tint = tint)
            val type = node.groupSize?.let { stepCountLabel(it) } ?: node.kind.replaceFirstChar(Char::uppercaseChar)
            Text(if (entry) type + " · Entry" else type, maxLines = 1, style = MaterialTheme.typography.labelSmall, color = tint)
        }
        Text(node.label, maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleSmall)
    }
}

private val kindIcons =
    mapOf(
        "agent" to Icons.Outlined.SmartToy,
        "tool" to Icons.Outlined.Build,
        "device" to Icons.Outlined.Devices,
        "notification" to Icons.Outlined.Notifications,
        "timer" to Icons.Outlined.Timer,
        "decision" to Icons.Outlined.HowToReg,
        "condition" to Icons.AutoMirrored.Outlined.CallSplit,
        "parallel" to Icons.AutoMirrored.Outlined.CallSplit,
        "forEach" to Icons.Outlined.Loop,
        "subworkflow" to Icons.Outlined.AccountTree,
        "Group" to Icons.Outlined.AccountTree,
        "output" to Icons.Outlined.CheckCircle,
    )

private fun kindIcon(kind: String) = kindIcons[kind] ?: Icons.Outlined.Transform

internal fun nodeTint(
    kind: String,
    dark: Boolean,
): Color =
    when (kind) {
        "condition", "decision", "timer" -> if (dark) Color(0xFFFFC77C) else Color(0xFF805000)
        "output", "notification" -> if (dark) Color(0xFF80D8B8) else Color(0xFF086748)
        "agent", "subworkflow", "parallel", "forEach", "Group" -> if (dark) Color(0xFFD6BAFF) else Color(0xFF674490)
        else -> if (dark) Color(0xFF9FCCFF) else Color(0xFF285781)
    }
