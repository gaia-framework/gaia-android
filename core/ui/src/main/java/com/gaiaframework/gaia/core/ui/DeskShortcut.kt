package com.gaiaframework.gaia.core.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.res.stringResource
import com.gaiaframework.gaia.core.model.RunContent
import com.gaiaframework.gaia.core.model.desk.deskReviewTarget

val LocalDeskOpener = staticCompositionLocalOf<((String?) -> Unit)?> { null }

@Composable
fun DeskShortcut(
    iconOnly: Boolean = false,
    beforeOpen: () -> Unit = {},
) {
    val open = LocalDeskOpener.current ?: return
    if (iconOnly) {
        IconButton(onClick = { open(null) }) {
            Icon(Icons.Outlined.FolderOpen, stringResource(R.string.desk_open))
        }
    } else {
        TextButton(onClick = {
            beforeOpen()
            open(null)
        }) {
            Column {
                Text(stringResource(R.string.desk_name), style = MaterialTheme.typography.titleSmall)
                Text(stringResource(R.string.desk_description), style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun DeskReviews(
    content: List<RunContent>,
    voice: Boolean = false,
) {
    val open = LocalDeskOpener.current ?: return
    val targets = content.mapNotNull { it.deskReviewTarget() }.distinctBy { it.id }
    targets.forEach { target ->
        val label = if (target.awaitingReview) R.string.desk_review else R.string.desk_view_result
        TextButton(onClick = { open(target.id) }) { Text(stringResource(label)) }
    }
    if (voice && targets.isEmpty()) {
        TextButton(onClick = { open(null) }) { Text(stringResource(R.string.desk_voice)) }
    }
}
