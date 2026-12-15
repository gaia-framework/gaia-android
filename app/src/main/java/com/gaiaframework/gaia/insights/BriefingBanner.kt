package com.gaiaframework.gaia.insights

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Button
import androidx.compose.material3.ElevatedCard
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.flow.StateFlow

@Composable
internal fun BriefingBanner(prompts: StateFlow<BriefingPrompt?>) {
    val current by prompts.collectAsStateWithLifecycle()
    val prompt = current ?: return
    Box(Modifier.fillMaxWidth().statusBarsPadding().padding(12.dp), contentAlignment = Alignment.TopCenter) {
        ElevatedCard(modifier = Modifier.widthIn(max = 480.dp)) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val count = if (prompt.count == 1) "one update" else "${prompt.count} updates"
                Text("Hear $count from Insights?", style = MaterialTheme.typography.titleMedium)
                Text("Personal updates will play aloud on this call.", style = MaterialTheme.typography.bodyMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button({ prompt.answer(true) }) { Text("Read aloud") }
                    TextButton({ prompt.answer(false) }) { Text("Not now") }
                }
            }
        }
    }
}
