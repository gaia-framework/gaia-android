package com.gaiaframework.gaia.feature.chats

import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.gaiaframework.gaia.core.model.Run
import com.gaiaframework.gaia.core.model.RunStatus
import com.gaiaframework.gaia.core.ui.companion.CompanionRunStatus
import com.gaiaframework.gaia.core.ui.companion.activeCompanionRun
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive

@Composable
fun RunStatusRow(
    run: Run,
    modifier: Modifier = Modifier,
    approval: Boolean = false,
    reconnecting: Boolean = false,
) {
    var now by remember(run.id) { mutableLongStateOf(System.currentTimeMillis()) }
    val owner = LocalLifecycleOwner.current
    val ticking = run.isActive && run.elapsedSeconds(now) != null
    LaunchedEffect(run.id, ticking, owner) {
        if (ticking) {
            owner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                while (isActive) {
                    now = System.currentTimeMillis()
                    delay(1000)
                }
            }
        }
    }
    val companion = activeCompanionRun(run.conversationId)?.id == run.id
    // Keep the same left edge and collapse only the space used by the avatar.
    Box(modifier.animateContentSize()) {
        if (companion) {
            CompanionRunStatus(
                run,
                run.statusLabel(approval, reconnecting),
                run.elapsedSeconds(now)?.let { formatRunDuration(it) },
            )
        } else {
            StandardRunStatus(run, approval, reconnecting, now)
        }
    }
}

@Composable
private fun StandardRunStatus(
    run: Run,
    approval: Boolean,
    reconnecting: Boolean,
    now: Long,
) {
    val color =
        when (run.status) {
            RunStatus.FAILED -> MaterialTheme.colorScheme.error
            RunStatus.COMPLETED, RunStatus.CANCELLED -> MaterialTheme.colorScheme.onSurfaceVariant
            else -> MaterialTheme.colorScheme.primary
        }
    Row(
        Modifier.fillMaxWidth().padding(bottom = 4.dp).semantics { contentDescription = "Run status" },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(Modifier.size(6.dp).background(color, CircleShape))
        Text(
            "${run.statusLabel(approval, reconnecting)} · ${formatRunDuration(run.elapsedSeconds(now))}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
