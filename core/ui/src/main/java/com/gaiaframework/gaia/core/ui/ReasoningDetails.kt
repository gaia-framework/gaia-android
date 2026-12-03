package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import com.gaiaframework.gaia.core.designsystem.GaiaCard

/** Reasoning is opt-in to read; streaming text changes never reset the disclosure. */
@Composable
fun ReasoningDetails(
    content: String,
    onOpenLink: ((String) -> Unit)? = null,
) {
    if (content.isBlank()) return

    val pauseFollowing = LocalChatContentInteraction.current
    var expanded by rememberSaveable { mutableStateOf(false) }
    val state = stringResource(if (expanded) R.string.gaia_ui_expanded else R.string.gaia_ui_collapsed)
    val action = stringResource(if (expanded) R.string.gaia_ui_hide_reasoning else R.string.gaia_ui_show_reasoning)
    GaiaCard(Modifier.fillMaxWidth()) {
        Row(
            Modifier
                .fillMaxWidth()
                .semantics { stateDescription = state }
                .clickable(role = Role.Button, onClickLabel = action) {
                    pauseFollowing()
                    expanded = !expanded
                }.heightIn(min = 48.dp)
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                stringResource(R.string.gaia_ui_reasoning),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.titleSmall,
            )
            Icon(if (expanded) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore, contentDescription = null)
        }
        if (expanded) {
            HorizontalDivider()
            Column(Modifier.padding(14.dp)) {
                GaiaMarkdown(content, style = MaterialTheme.typography.bodySmall, onOpenLink = onOpenLink)
            }
        }
    }
}
